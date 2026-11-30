package com.mdib.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mdib.database.DatabaseManager;
import com.mdib.database.DetectionRepository.Detection;
import com.mdib.database.DetectionRepository.DetectionRecord;
import com.mdib.database.DiagnosisRepository;
import com.mdib.database.FilterRunRepository;
import com.mdib.database.FilterRunRepository.Operation;
import com.mdib.database.ImageRepository;
import com.mdib.database.ImageRepository.ImageRecord;
import com.mdib.integration.MlWorker;
import com.mdib.processing.OpenCvSupport;
import com.mdib.restoration.FilterStep;
import com.mdib.restoration.ImageQuality;
import com.mdib.restoration.Restorer;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Step 3.a (de-poison). Runs one of Shokor's {@link Restorer} pipelines, re-runs the same
 * detector on the output, compares labels before/after and SSIM/PSNR to the clean reference,
 * then stores the restored image (parent = the poisoned input), its detections and the
 * ordered filter log.
 *
 * <p><b>Recovered</b> uses the same rule as {@code RecoverySweep}: the expected label is the
 * top detection on the output with confidence at or above {@link #RECOVERY_THRESHOLD}. The
 * expected label is the top label of the nearest clean ancestor (original or 640x640 copy);
 * for an image with no lineage it falls back to the CBIR cluster label of its latest diagnosis.
 */
public class RestorationService {

    public static final double RECOVERY_THRESHOLD = 0.5;
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Pipelines offered in the UI. The first one is the app's default (docs/decisions.md, D3):
     * bilateral d9 recovered 5/5 poisoned images in the group's five-image sweep with the highest
     * SSIM to clean (0.84). Median 5x5, Shokor's earlier operating point, stays as the
     * conservative choice: it kept every clean image in both studies.
     */
    public static final Map<String, List<FilterStep>> PRESETS = new LinkedHashMap<>();

    static {
        PRESETS.put("Bilateral d9 (default, keeps detail)", List.of(FilterStep.bilateral(9, 75, 75)));
        PRESETS.put("Median 5x5 (conservative)", List.of(FilterStep.median(5)));
        PRESETS.put("Gaussian 7x7", List.of(FilterStep.gaussian(7, 0)));
        PRESETS.put("Median 3x3 (gentle)", List.of(FilterStep.median(3)));
        PRESETS.put("JPEG re-compression q50", List.of(FilterStep.jpeg(50)));
        PRESETS.put("Contour: Sobel -> Otsu -> close -> open",
                List.of(FilterStep.median(3), FilterStep.sobel(5), FilterStep.otsuThreshold(),
                        FilterStep.close(5), FilterStep.open(3)));
        PRESETS.put("Contour: Laplacian -> Otsu -> close -> open",
                List.of(FilterStep.median(3), FilterStep.laplacian(3), FilterStep.otsuThreshold(),
                        FilterStep.close(5), FilterStep.open(3)));
    }

    public record RestorationOutcome(long filterRunId, long sourceImageId, long restoredImageId, String labelBefore,
                                     double confidenceBefore, String labelAfter, double confidenceAfter,
                                     String expectedLabel, boolean recovered, JsonNode metrics) {
    }

    private final AppPaths paths;
    private final DatabaseManager db;
    private final ImageRepository images;
    private final FilterRunRepository filterRuns;
    private final DiagnosisRepository diagnoses;
    private final LibraryService library;
    private final MlWorker worker;

    public RestorationService(AppPaths paths, DatabaseManager db, ImageRepository images,
                              FilterRunRepository filterRuns, DiagnosisRepository diagnoses, LibraryService library,
                              MlWorker worker) {
        this.paths = paths;
        this.db = db;
        this.images = images;
        this.filterRuns = filterRuns;
        this.diagnoses = diagnoses;
        this.library = library;
        this.worker = worker;
    }

    public RestorationOutcome restore(long sourceImageId, String pipelineName, List<FilterStep> steps)
            throws IOException, InterruptedException, SQLException {
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("Choose at least one filter step");
        }
        ImageRecord source = images.findById(sourceImageId)
                .orElseThrow(() -> new SQLException("No image with id " + sourceImageId));
        Path input = paths.resolve(source.filePath());

        List<DetectionRecord> before = library.detectionsOf(sourceImageId);
        if (before.isEmpty()) {
            library.detect(sourceImageId);
            before = library.detectionsOf(sourceImageId);
        }
        Optional<DetectionRecord> topBefore = Detections.topRecord(before);

        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
        String stem = stripExtension(Path.of(source.filePath()).getFileName().toString());
        Path output = paths.restoredDir().resolve(stem + "_restored_" + stamp + ".png");
        Files.createDirectories(output.getParent());
        Restorer.restore(input, output, steps);

        JsonNode result = worker.detect(output);
        List<Detection> after = Detections.parse(result.path("detections"));
        Optional<Detection> topAfter = Detections.top(after);

        Optional<ImageRecord> cleanRef = cleanAncestor(sourceImageId);
        String expected = cleanRef.flatMap(this::topLabelOf)
                .or(() -> diagnosisClusterLabel(sourceImageId))
                .orElse(null);
        String labelAfter = Detections.label(topAfter);
        double confAfter = topAfter.map(Detection::confidence).orElse(0.0);
        boolean recovered = expected != null && expected.equalsIgnoreCase(labelAfter)
                && confAfter >= RECOVERY_THRESHOLD;

        ObjectNode metrics = JSON.createObjectNode();
        metrics.put("pipeline", pipelineName);
        metrics.put("label_before", topBefore.map(DetectionRecord::label).orElse("(none)"));
        metrics.put("confidence_before", topBefore.map(DetectionRecord::confidence).orElse(0.0));
        metrics.put("label_after", labelAfter);
        metrics.put("confidence_after", confAfter);
        if (expected == null) {
            metrics.putNull("expected_label");
        } else {
            metrics.put("expected_label", expected);
        }
        metrics.put("recovery_threshold", RECOVERY_THRESHOLD);
        metrics.set("detections_after", result.path("detections"));
        addQuality(metrics, input, output, cleanRef);
        metrics.put("model", result.path("model").asText(AttackService.MODEL_FALLBACK));

        String model = result.path("model").asText(AttackService.MODEL_FALLBACK);
        long[] ids = db.inTransaction(() -> {
            long restoredId = library.registerDerived(output, "restored", sourceImageId, source.sourceName());
            library.storeDetections(restoredId, model, result.path("detections"));
            List<Operation> ops = steps.stream().map(s -> new Operation(s.operation(), s.parametersJson())).toList();
            long runId = filterRuns.insert(sourceImageId, restoredId, labelAfter, recovered, metrics.toString(), ops);
            return new long[] {runId, restoredId};
        });
        library.describe(ids[1]);

        return new RestorationOutcome(ids[0], sourceImageId, ids[1],
                topBefore.map(DetectionRecord::label).orElse("(none)"),
                topBefore.map(DetectionRecord::confidence).orElse(0.0),
                labelAfter, confAfter, expected, recovered, metrics);
    }

    /** Nearest ancestor (excluding the image itself) that is an original or a resized clean copy. */
    public Optional<ImageRecord> cleanAncestor(long imageId) throws SQLException {
        List<ImageRecord> chain = images.findAncestry(imageId);
        for (int i = 1; i < chain.size(); i++) {
            String type = chain.get(i).imageType();
            if ("resized".equals(type) || "original".equals(type)) {
                return Optional.of(chain.get(i));
            }
        }
        return Optional.empty();
    }

    private Optional<String> topLabelOf(ImageRecord image) {
        try {
            return Detections.topRecord(library.detectionsOf(image.id())).map(DetectionRecord::label);
        } catch (SQLException e) {
            return Optional.empty();
        }
    }

    private Optional<String> diagnosisClusterLabel(long imageId) {
        try {
            return diagnoses.findLatest(imageId).map(d -> d.clusterLabel());
        } catch (SQLException e) {
            return Optional.empty();
        }
    }

    /** SSIM / PSNR of output vs. clean reference (resized to match if needed) and vs. the input. */
    private void addQuality(ObjectNode metrics, Path input, Path output, Optional<ImageRecord> cleanRef)
            throws IOException {
        Mat in = OpenCvSupport.readBgr(input);
        Mat out = OpenCvSupport.readBgr(output);
        try {
            if (cleanRef.isPresent()) {
                Mat ref = OpenCvSupport.readBgr(paths.resolve(cleanRef.get().filePath()));
                Mat refSized = new Mat();
                try {
                    if (!ref.size().equals(out.size())) {
                        Imgproc.resize(ref, refSized, new Size(out.cols(), out.rows()), 0, 0, Imgproc.INTER_LINEAR);
                    } else {
                        ref.copyTo(refSized);
                    }
                    metrics.put("reference_image_id", cleanRef.get().id());
                    metrics.put("ssim_to_clean", round(ImageQuality.ssim(refSized, out)));
                    metrics.put("psnr_to_clean", round(Math.min(ImageQuality.psnr(refSized, out), 99)));
                    if (refSized.size().equals(in.size())) {
                        metrics.put("ssim_input_to_clean", round(ImageQuality.ssim(refSized, in)));
                        metrics.put("psnr_input_to_clean", round(Math.min(ImageQuality.psnr(refSized, in), 99)));
                    }
                } finally {
                    ref.release();
                    refSized.release();
                }
            } else {
                metrics.putNull("reference_image_id");
            }
            if (in.size().equals(out.size())) {
                metrics.put("ssim_to_input", round(ImageQuality.ssim(in, out)));
                metrics.put("psnr_to_input", round(Math.min(ImageQuality.psnr(in, out), 99)));
            }
        } finally {
            in.release();
            out.release();
        }
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }
}
