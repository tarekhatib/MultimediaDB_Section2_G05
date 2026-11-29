package com.mdib.diagnosis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mdib.database.DetectionRepository;
import com.mdib.database.DetectionRepository.DetectionRecord;
import com.mdib.database.DiagnosisRepository;
import com.mdib.database.DiagnosisRepository.DiagnosisRecord;
import com.mdib.database.ImageRepository;
import com.mdib.database.ImageRepository.ImageRecord;
import com.mdib.database.ImageRepository.ImageSummary;
import com.mdib.diagnosis.DiagnosisRule.Thresholds;
import com.mdib.diagnosis.DiagnosisRule.Verdict;
import com.mdib.integration.MlWorker;
import com.mdib.processing.OpenCvSupport;
import com.mdib.restoration.FilterStep;
import com.mdib.restoration.Restorer;
import com.mdib.service.AppPaths;
import com.mdib.service.Detections;
import com.mdib.service.LibraryService;
import com.mdib.service.RetrievalService;
import com.mdib.service.RetrievalService.Hit;
import org.opencv.core.Mat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Step 2 of the tool workflow (Diagnose): measures the three signals of {@link DiagnosisRule}
 * for one image, applies the rule and stores decision, score, reason and every signal value.
 */
public class DiagnosisService {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** A stored diagnosis with its signals decoded, ready to display. */
    public record Diagnosis(DiagnosisRecord record, List<Signal> signals, List<Hit> neighbours) {
    }

    private final AppPaths paths;
    private final ImageRepository images;
    private final DetectionRepository detections;
    private final DiagnosisRepository diagnoses;
    private final RetrievalService retrieval;
    private final LibraryService library;
    private final MlWorker worker;
    private final Thresholds thresholds;

    public DiagnosisService(AppPaths paths, ImageRepository images, DetectionRepository detections,
                            DiagnosisRepository diagnoses, RetrievalService retrieval, LibraryService library,
                            MlWorker worker, Thresholds thresholds) {
        this.paths = paths;
        this.images = images;
        this.detections = detections;
        this.diagnoses = diagnoses;
        this.retrieval = retrieval;
        this.library = library;
        this.worker = worker;
        this.thresholds = thresholds;
    }

    public Thresholds thresholds() {
        return thresholds;
    }

    public Diagnosis diagnose(long imageId) throws IOException, InterruptedException, SQLException {
        ImageRecord image = images.findById(imageId).orElseThrow(() -> new SQLException("No image " + imageId));
        Path file = paths.resolve(image.filePath());

        List<DetectionRecord> stored = detections.findByImage(imageId);
        if (stored.isEmpty()) {
            library.detect(imageId);
            stored = detections.findByImage(imageId);
        }
        Optional<DetectionRecord> top = Detections.topRecord(stored);
        String detectorLabel = top.map(DetectionRecord::label).orElse(DetectionRepository.NO_DETECTION);

        List<Hit> neighbours = retrieval.queryByImage(imageId, 12);
        List<Hit> cleanNeighbours = neighbours.stream()
                .filter(h -> "clean".equals(h.image().status()))
                .filter(h -> h.image().topLabel() != null
                        && !DetectionRepository.NO_DETECTION.equals(h.image().topLabel()))
                .toList();

        List<Signal> signals = new ArrayList<>();
        ClusterVote vote = clusterVote(cleanNeighbours);
        signals.add(clusterSignal(detectorLabel, vote));
        signals.add(blurSignal(imageId, file, detectorLabel));
        signals.add(hfSignal(file, cleanNeighbours));

        Verdict verdict = DiagnosisRule.decide(signals);
        long id = diagnoses.insert(imageId, verdict.decision().dbValue(), verdict.score(), detectorLabel,
                vote.label(), verdict.reason(), signalsJson(signals, vote));
        return new Diagnosis(diagnoses.findLatest(imageId).filter(d -> d.id() == id).orElseThrow(),
                signals, neighbours);
    }

    /** Latest stored diagnosis of the image with decoded signals, if any. */
    public Optional<Diagnosis> latest(long imageId) throws SQLException {
        Optional<DiagnosisRecord> r = diagnoses.findLatest(imageId);
        if (r.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Diagnosis(r.get(), decodeSignals(r.get().signalsJson()), List.of()));
    }

    // --- S1: CBIR cluster vs detector label -------------------------------------------------

    record ClusterVote(String label, double support, int members, String detail) {
    }

    private ClusterVote clusterVote(List<Hit> cleanNeighbours) {
        List<Hit> members = cleanNeighbours.stream()
                .filter(h -> h.similarity() >= thresholds.clusterMinSimilarity())
                .limit(thresholds.clusterNeighbours())
                .toList();
        if (members.isEmpty()) {
            return new ClusterVote(null, 0, 0, "");
        }
        Map<String, Double> votes = new LinkedHashMap<>();
        double total = 0;
        for (Hit h : members) {
            votes.merge(h.image().topLabel(), h.similarity(), Double::sum);
            total += h.similarity();
        }
        Map.Entry<String, Double> best = votes.entrySet().stream()
                .max(Map.Entry.comparingByValue()).orElseThrow();
        StringBuilder sb = new StringBuilder();
        for (Hit h : members) {
            sb.append(String.format(Locale.ROOT, "#%d %s (%.3f), ", h.image().id(), h.image().topLabel(),
                    h.similarity()));
        }
        return new ClusterVote(best.getKey(), best.getValue() / total, members.size(),
                sb.substring(0, sb.length() - 2));
    }

    private Signal clusterSignal(String detectorLabel, ClusterVote vote) {
        String title = "CBIR cluster vs detector label";
        double w = thresholds.weightCluster();
        double t = thresholds.clusterMinSimilarity();
        if (vote.label() == null) {
            return new Signal("cbir_cluster", title, null, Double.NaN, t, w, String.format(Locale.ROOT,
                    "No clean indexed image has HSV intersection >= %.2f, so there is no visual cluster to compare.", t));
        }
        boolean mismatch = !vote.label().equalsIgnoreCase(detectorLabel);
        String detail = String.format(Locale.ROOT,
                "Visual cluster says '%s' (%.0f%% of similarity mass from %d neighbour%s: %s); detector says '%s'.",
                vote.label(), vote.support() * 100, vote.members(), vote.members() == 1 ? "" : "s", vote.detail(),
                detectorLabel);
        return new Signal("cbir_cluster", title, mismatch, vote.support(), t, w, detail);
    }

    // --- S2: prediction stability under mild blur -------------------------------------------

    private Signal blurSignal(long imageId, Path file, String detectorLabel)
            throws IOException, InterruptedException {
        int k = thresholds.blurKernel();
        String title = "Prediction stability under mild blur";
        Files.createDirectories(paths.workDir());
        Path blurred = paths.workDir().resolve("diag_" + imageId + "_gauss" + k + ".png");
        Mat src = OpenCvSupport.readBgr(file);
        Mat resized = HighFrequencyEnergy.resizeForAnalysis(src);
        Mat out = Restorer.apply(resized, List.of(FilterStep.gaussian(k, 0)));
        try {
            OpenCvSupport.write(blurred, out);
        } finally {
            src.release();
            resized.release();
            out.release();
        }
        JsonNode result = worker.detect(blurred);
        var after = Detections.top(Detections.parse(result.path("detections")));
        String afterLabel = Detections.label(after);
        double afterConf = after.map(d -> d.confidence()).orElse(0.0);
        boolean flipped = !afterLabel.equalsIgnoreCase(detectorLabel);
        String detail = String.format(Locale.ROOT,
                "Top label '%s' before, '%s' (%.3f) after a %dx%d Gaussian blur at 640x640: %s.",
                detectorLabel, afterLabel, afterConf, k, k, flipped ? "the prediction flipped" : "the prediction is stable");
        return new Signal("blur_stability", title, flipped, afterConf, Double.NaN, thresholds.weightBlur(),
                detail + " [after_label=" + afterLabel + "]");
    }

    // --- S3: high-frequency energy excess ---------------------------------------------------

    private Signal hfSignal(Path file, List<Hit> cleanNeighbours) throws IOException {
        String title = "High-frequency energy excess";
        double t = thresholds.hfRatio();
        double w = thresholds.weightHf();
        double hf = HighFrequencyEnergy.of(file);
        Optional<Hit> twin = cleanNeighbours.stream()
                .filter(h -> h.similarity() >= thresholds.nearDuplicateSimilarity())
                .findFirst();
        if (twin.isEmpty()) {
            return new Signal("hf_energy", title, null, Double.NaN, t, w, String.format(Locale.ROOT,
                    "Residual energy %.3f; no clean near-duplicate (intersection >= %.2f) to compare against.",
                    hf, thresholds.nearDuplicateSimilarity()));
        }
        double ref = HighFrequencyEnergy.of(paths.resolve(twin.get().image().image().filePath()));
        double ratio = ref > 0 ? hf / ref : Double.NaN;
        boolean fired = ratio >= t;
        return new Signal("hf_energy", title, fired, ratio, t, w, String.format(Locale.ROOT,
                "Median-residual energy %.3f vs %.3f for clean near-duplicate #%d (similarity %.3f): ratio %.3f %s %.3f.",
                hf, ref, twin.get().image().id(), twin.get().similarity(), ratio, fired ? ">=" : "<", t));
    }

    // --- persistence ------------------------------------------------------------------------

    private String signalsJson(List<Signal> signals, ClusterVote vote) {
        ObjectNode root = JSON.createObjectNode();
        root.put("rule", "poisoned if >= 2 signals fire; suspicious if 1; clean if 0");
        ObjectNode t = root.putObject("thresholds");
        t.put("cluster_min_similarity", thresholds.clusterMinSimilarity());
        t.put("cluster_neighbours", thresholds.clusterNeighbours());
        t.put("near_duplicate_similarity", thresholds.nearDuplicateSimilarity());
        t.put("hf_ratio", thresholds.hfRatio());
        t.put("blur_kernel", thresholds.blurKernel());
        root.put("cluster_label", vote.label());
        ArrayNode arr = root.putArray("signals");
        for (Signal s : signals) {
            ObjectNode n = arr.addObject();
            n.put("key", s.key());
            n.put("title", s.title());
            if (s.fired() == null) {
                n.putNull("fired");
            } else {
                n.put("fired", s.fired());
            }
            putNumber(n, "value", s.value());
            putNumber(n, "threshold", s.threshold());
            n.put("weight", s.weight());
            n.put("detail", s.detail());
        }
        return root.toString();
    }

    private static void putNumber(ObjectNode n, String field, double v) {
        if (Double.isNaN(v)) {
            n.putNull(field);
        } else {
            n.put(field, v);
        }
    }

    public static List<Signal> decodeSignals(String json) {
        List<Signal> list = new ArrayList<>();
        try {
            for (JsonNode n : JSON.readTree(json).path("signals")) {
                JsonNode f = n.path("fired");
                list.add(new Signal(n.path("key").asText(), n.path("title").asText(),
                        f.isNull() || f.isMissingNode() ? null : f.asBoolean(),
                        n.path("value").isNumber() ? n.path("value").asDouble() : Double.NaN,
                        n.path("threshold").isNumber() ? n.path("threshold").asDouble() : Double.NaN,
                        n.path("weight").asDouble(), n.path("detail").asText()));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Corrupt signals_json", e);
        }
        return list;
    }
}
