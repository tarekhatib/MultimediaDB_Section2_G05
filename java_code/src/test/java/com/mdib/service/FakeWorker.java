package com.mdib.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mdib.integration.MlWorker;
import com.mdib.processing.OpenCvSupport;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * In-memory stand-in for the Python worker. Attacks write real files (640x640 clean copy and a
 * bounded-noise "poisoned" copy) so the Java side runs unchanged; detections are scripted.
 */
final class FakeWorker implements MlWorker {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Label returned for any file not otherwise known. */
    String defaultLabel = "car";
    /** File name -> label for files this fake produced. */
    final Map<String, String> labels = new HashMap<>();
    /** Image ids whose diagnosis blur copy should be detected as {@link #defaultLabel} (label flip). */
    final Set<Long> blurFlips = new HashSet<>();
    int detectCalls;
    /** The last attack request, so tests can check what the service sent. */
    AttackRequest lastAttack;

    @Override
    public JsonNode detect(Path imagePath) {
        detectCalls++;
        String name = imagePath.getFileName().toString();
        String label = labels.getOrDefault(name, defaultLabel);
        if (name.startsWith("diag_")) {
            long id = Long.parseLong(name.split("_")[1]);
            label = blurFlips.contains(id) ? defaultLabel : null;
        }
        if (name.contains("_restored_")) {
            label = defaultLabel;
        }
        return result(imagePath, label);
    }

    /** For diagnosis blur copies with no flip, keep whatever label the parent had. */
    void labelBlurAs(long imageId, String label) {
        labels.put("diag_" + imageId + "_gauss5.png", label);
    }

    private ObjectNode result(Path input, String label) {
        if (label == null) {
            label = labels.getOrDefault(input.getFileName().toString(), defaultLabel);
        }
        ObjectNode r = JSON.createObjectNode();
        r.put("success", true);
        r.put("input", input.toString());
        r.put("model", "fake.pt");
        r.set("detections", detections(label, 0.9));
        return r;
    }

    private static ArrayNode detections(String label, double conf) {
        ArrayNode a = JSON.createArrayNode();
        ObjectNode d = a.addObject();
        d.put("label", label);
        d.put("confidence", conf);
        d.set("bbox", JSON.createArrayNode().add(10).add(10).add(200).add(200));
        return a;
    }

    @Override
    public JsonNode attack(AttackRequest req) throws IOException {
        lastAttack = req;
        Files.createDirectories(req.outputDirectory());
        String stem = req.input().getFileName().toString().replaceFirst("\\.[^.]+$", "");
        Path clean = req.outputDirectory().resolve(stem + "_clean640.png");
        Path poisoned = req.outputDirectory().resolve(stem + "_poisoned.png");
        Path diff = req.outputDirectory().resolve(stem + "_diff.png");

        Mat src = OpenCvSupport.readBgr(req.input());
        Mat c = new Mat();
        Imgproc.resize(src, c, new Size(640, 640), 0, 0, Imgproc.INTER_AREA);
        Mat noise = new Mat(c.size(), CvType.CV_16SC3);
        Core.randu(noise, -req.epsilon(), req.epsilon() + 1);
        Mat c16 = new Mat();
        c.convertTo(c16, CvType.CV_16SC3);
        Mat sum = new Mat();
        Core.add(c16, noise, sum);
        Mat p = new Mat();
        sum.convertTo(p, CvType.CV_8UC3);
        Mat d = new Mat();
        Core.absdiff(c, p, d);
        OpenCvSupport.write(clean, c);
        OpenCvSupport.write(poisoned, p);
        OpenCvSupport.write(diff, d);
        labels.put(poisoned.getFileName().toString(), req.target());

        ObjectNode r = result(poisoned, req.target());
        r.remove("detections");
        r.put("attack", req.method() + "_targeted");
        r.put("method", req.method());
        r.put("eps", req.epsilon());
        r.put("steps", req.steps());
        r.put("seed", req.seed());
        r.put("target_label", req.target());
        r.put("original_label", defaultLabel);
        r.put("attack_success", true);
        r.put("psnr", 40.0);
        r.put("ssim", 0.97);
        r.put("linf", req.epsilon());
        r.set("detections_after", detections(req.target(), 0.99));
        ObjectNode imgs = r.putObject("images");
        imgs.put("clean", clean.toString());
        imgs.put("poisoned", poisoned.toString());
        imgs.put("difference", diff.toString());
        return r;
    }

    @Override
    public List<String> labels() {
        return List.of("car", "dog", "horse", "potted plant");
    }
}
