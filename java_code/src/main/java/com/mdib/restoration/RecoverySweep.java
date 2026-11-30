package com.mdib.restoration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mdib.processing.OpenCvSupport;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Part 2 parameter study: runs every candidate filter on every poisoned image, re-feeds
 * the result to the YOLO worker, and reports recovery rate vs. SSIM to the clean image.
 *
 * <p>Input: a folder of attack result JSON files, each the stdout of
 * {@code worker.py attack} (gives clean/poisoned paths, original label, threshold).
 * Output in {@code outDir}: restored PNGs, {@code recovery.csv} (one row per image x
 * filter), {@code summary.csv} (one row per filter) and one {@code grid_<case>.png}
 * per image (clean | poisoned | best setting of each filter family).
 *
 * <pre>
 * mvnw -f java_code/pom.xml compile exec:java -Dexec.mainClass=com.mdib.restoration.RecoverySweep
 *      -Dexec.args="sweep_output/attacks sweep_output/results"
 * </pre>
 * Run from the repository root. Recovery = the original label is the top detection with
 * confidence at or above the attack's own success threshold.
 */
public final class RecoverySweep {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Candidate settings: small to aggressive within each family. */
    static final Map<String, List<FilterStep>> CANDIDATES = new LinkedHashMap<>();

    static {
        for (int k : new int[] {3, 5, 7, 9}) {
            CANDIDATES.put("gaussian_k" + k, List.of(FilterStep.gaussian(k, 0)));
        }
        // sigma study at a fixed 5x5 kernel (sigma 0 above = derived from the kernel, about 1.1 for k5)
        for (double s : new double[] {0.5, 1.0, 1.5, 2.0}) {
            CANDIDATES.put(String.format(Locale.ROOT, "gaussian_k5_s%.1f", s), List.of(FilterStep.gaussian(5, s)));
        }
        for (int k : new int[] {3, 5, 7}) {
            CANDIDATES.put("median_k" + k, List.of(FilterStep.median(k)));
        }
        CANDIDATES.put("bilateral_d5", List.of(FilterStep.bilateral(5, 50, 50)));
        CANDIDATES.put("bilateral_d9", List.of(FilterStep.bilateral(9, 75, 75)));
        for (int q : new int[] {90, 75, 50}) {
            CANDIDATES.put("jpeg_q" + q, List.of(FilterStep.jpeg(q)));
        }
    }

    record Detection(String label, double confidence) {
        static final Detection NONE = new Detection("(none)", 0);
    }

    record Row(String caseName, String filter, String steps, Detection top,
               boolean recovered, double ssim, double psnr) {
    }

    private RecoverySweep() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: RecoverySweep <attack-json-folder> <output-folder> [python] [worker.py]");
            System.exit(2);
        }
        Path attacks = Path.of(args[0]);
        Path outDir = Path.of(args[1]);
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
        String python = args.length > 2 ? args[2]
                : windows ? "python_code/.venv/Scripts/python.exe" : "python_code/.venv/bin/python";
        String worker = args.length > 3 ? args[3] : "python_code/worker.py";

        List<Path> jsonFiles;
        try (Stream<Path> s = Files.list(attacks)) {
            jsonFiles = s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        if (jsonFiles.isEmpty()) {
            throw new IOException("No attack .json files in " + attacks);
        }
        Files.createDirectories(outDir);

        List<Row> rows = new ArrayList<>();
        // "<clean file name>|<filter>" -> does the filter keep the clean image's label?
        // Keyed by file name because cases from the same source share an identical clean image.
        Map<String, Boolean> cleanKept = new LinkedHashMap<>();
        for (Path jsonFile : jsonFiles) {
            rows.addAll(runCase(jsonFile, outDir, python, worker, cleanKept));
        }
        writeCsv(outDir.resolve("recovery.csv"), rows);
        writeSummary(outDir.resolve("summary.csv"), rows, cleanKept);
        System.out.println("Wrote " + outDir.resolve("recovery.csv") + " and summary.csv");
    }

    private static List<Row> runCase(Path jsonFile, Path outDir, String python, String worker,
                                     Map<String, Boolean> cleanKept)
            throws IOException, InterruptedException {
        JsonNode attack = JSON.readTree(jsonFile.toFile());
        if (!attack.path("attack_success").asBoolean(false)) {
            System.out.println("Skipping " + jsonFile.getFileName() + ": attack did not succeed");
            return List.of();
        }
        String caseName = jsonFile.getFileName().toString().replaceFirst("\\.json$", "");
        String original = attack.path("original_label").asText();
        double threshold = attack.path("success_threshold").asDouble(0.5);
        Path cleanPath = Path.of(attack.path("images").path("clean").asText());
        Path poisonedPath = Path.of(attack.path("images").path("poisoned").asText());
        System.out.printf("%n== %s: %s -> %s ==%n", caseName, original, attack.path("target_label").asText());

        List<Row> rows = new ArrayList<>();
        Map<String, Mat> gridImages = new LinkedHashMap<>();
        Map<String, Detection> gridLabels = new LinkedHashMap<>();
        Mat clean = OpenCvSupport.readBgr(cleanPath);
        Mat poisoned = OpenCvSupport.readBgr(poisonedPath);
        try {
            for (String[] ref : new String[][] {{"clean", cleanPath.toString()}, {"poisoned", poisonedPath.toString()}}) {
                Mat img = ref[0].equals("clean") ? clean : poisoned;
                Detection top = detect(python, worker, Path.of(ref[1]));
                rows.add(new Row(caseName, ref[0], "[]", top, isRecovered(top, original, threshold),
                        ImageQuality.ssim(clean, img), ImageQuality.psnr(clean, img)));
                gridImages.put(ref[0], img);
                gridLabels.put(ref[0], top);
                print(rows.get(rows.size() - 1));
            }

            Map<String, Row> bestPerFamily = new LinkedHashMap<>();
            Map<String, Mat> restoredByFilter = new LinkedHashMap<>();
            for (Map.Entry<String, List<FilterStep>> c : CANDIDATES.entrySet()) {
                Mat restored = Restorer.apply(poisoned, c.getValue());
                restoredByFilter.put(c.getKey(), restored);
                Path out = outDir.resolve(caseName).resolve(c.getKey() + ".png");
                OpenCvSupport.write(out, restored);
                Detection top = detect(python, worker, out);
                Row row = new Row(caseName, c.getKey(), stepsJson(c.getValue()), top,
                        isRecovered(top, original, threshold),
                        ImageQuality.ssim(clean, restored), ImageQuality.psnr(clean, restored));
                rows.add(row);
                print(row);

                // Side effect check: the same filter must not break an unpoisoned image.
                String cleanName = cleanPath.getFileName().toString();
                String key = cleanName + "|" + c.getKey();
                if (!cleanKept.containsKey(key)) {
                    Mat filteredClean = Restorer.apply(clean, c.getValue());
                    try {
                        Path cleanOut = outDir.resolve("clean_checks")
                                .resolve(cleanName.replaceFirst("\\.png$", "")).resolve(c.getKey() + ".png");
                        OpenCvSupport.write(cleanOut, filteredClean);
                        Detection d = detect(python, worker, cleanOut);
                        cleanKept.put(key, isRecovered(d, original, threshold));
                        System.out.printf(Locale.ROOT, "  %-14s on CLEAN: top=%-14s %.3f  kept=%b%n",
                                c.getKey(), d.label(), d.confidence(), cleanKept.get(key));
                    } finally {
                        filteredClean.release();
                    }
                }
                // Best per family: recovered first, then highest SSIM to the clean image.
                String family = c.getKey().substring(0, c.getKey().indexOf('_'));
                Row best = bestPerFamily.get(family);
                if (best == null || better(row, best)) {
                    bestPerFamily.put(family, row);
                }
            }
            for (Row best : bestPerFamily.values()) {
                gridImages.put(best.filter(), restoredByFilter.get(best.filter()));
                gridLabels.put(best.filter(), best.top());
            }
            writeGrid(outDir.resolve("grid_" + caseName + ".png"), gridImages, gridLabels, original);
            restoredByFilter.values().forEach(Mat::release);
        } finally {
            clean.release();
            poisoned.release();
        }
        return rows;
    }

    private static boolean better(Row a, Row b) {
        if (a.recovered() != b.recovered()) {
            return a.recovered();
        }
        return a.ssim() > b.ssim();
    }

    static boolean isRecovered(Detection top, String originalLabel, double threshold) {
        return top.label().equals(originalLabel) && top.confidence() >= threshold;
    }

    /** Runs {@code worker.py detect} and returns the highest-confidence detection. */
    static Detection detect(String python, String worker, Path image) throws IOException, InterruptedException {
        // shortcut: one Python process per image (~2 s model load each); fine for a sweep of
        // tens of images, switch to Tarek's shared ProcessBuilder adapter / a batch command later.
        Process p = new ProcessBuilder(python, worker, "detect", "--input", image.toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        String stdout;
        try (InputStream in = p.getInputStream()) {
            stdout = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        int exit = p.waitFor();
        JsonNode result = JSON.readTree(stdout);
        if (exit != 0 || !result.path("success").asBoolean(false)) {
            throw new IOException("Detector failed on " + image + ": " + result.path("error").asText(stdout));
        }
        Detection top = Detection.NONE;
        for (JsonNode d : result.path("detections")) {
            double conf = d.path("confidence").asDouble();
            if (conf > top.confidence()) {
                top = new Detection(d.path("label").asText(), conf);
            }
        }
        return top;
    }

    private static String stepsJson(List<FilterStep> steps) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < steps.size(); i++) {
            FilterStep s = steps.get(i);
            sb.append(i == 0 ? "" : ",").append("{\"operation\":\"").append(s.operation())
                    .append("\",\"parameters\":").append(s.parametersJson()).append('}');
        }
        return sb.append(']').toString();
    }

    private static void print(Row r) {
        System.out.printf(Locale.ROOT, "  %-14s top=%-14s %.3f  recovered=%-5s SSIM=%.4f PSNR=%.2f%n",
                r.filter(), r.top().label(), r.top().confidence(), r.recovered(), r.ssim(), r.psnr());
    }

    private static void writeCsv(Path file, List<Row> rows) throws IOException {
        StringBuilder sb = new StringBuilder("case,filter,steps_json,top_label,top_confidence,recovered,ssim_to_clean,psnr_to_clean\n");
        for (Row r : rows) {
            sb.append(String.format(Locale.ROOT, "%s,%s,\"%s\",%s,%.4f,%b,%.4f,%.2f%n",
                    r.caseName(), r.filter(), r.steps().replace("\"", "\"\""), r.top().label(),
                    r.top().confidence(), r.recovered(), r.ssim(), r.psnr()));
        }
        Files.writeString(file, sb.toString());
    }

    /**
     * One row per filter: recovery rate over poisoned images, how many clean images keep
     * their label, mean SSIM and PSNR to clean. Prints the operating point: the filter with
     * the highest mean SSIM among those that recover every poisoned image and keep every
     * clean one.
     */
    private static void writeSummary(Path file, List<Row> rows, Map<String, Boolean> cleanKept) throws IOException {
        Map<String, List<Row>> byFilter = new LinkedHashMap<>();
        rows.forEach(r -> byFilter.computeIfAbsent(r.filter(), k -> new ArrayList<>()).add(r));
        StringBuilder sb = new StringBuilder(
                "filter,images,recovered,recovery_rate,clean_images,clean_kept,mean_ssim,mean_psnr\n");
        System.out.println("\nfilter          images  recovered  rate   clean kept  meanSSIM  meanPSNR");
        String operatingPoint = null;
        double bestSsim = -1;
        for (Map.Entry<String, List<Row>> e : byFilter.entrySet()) {
            List<Row> rs = e.getValue();
            long rec = rs.stream().filter(Row::recovered).count();
            double ssim = rs.stream().mapToDouble(Row::ssim).average().orElse(0);
            double psnr = rs.stream().mapToDouble(r -> Math.min(r.psnr(), 99)).average().orElse(0);
            double rate = (double) rec / rs.size();
            List<Boolean> clean = cleanKept.entrySet().stream()
                    .filter(k -> k.getKey().endsWith("|" + e.getKey())).map(Map.Entry::getValue).toList();
            long kept = clean.stream().filter(b -> b).count();
            sb.append(String.format(Locale.ROOT, "%s,%d,%d,%.3f,%d,%d,%.4f,%.2f%n",
                    e.getKey(), rs.size(), rec, rate, clean.size(), kept, ssim, psnr));
            System.out.printf(Locale.ROOT, "%-14s %6d %10d  %5.2f   %5s       %.4f    %6.2f%n",
                    e.getKey(), rs.size(), rec, rate, clean.isEmpty() ? "-" : kept + "/" + clean.size(), ssim, psnr);
            if (!clean.isEmpty() && rec == rs.size() && kept == clean.size() && ssim > bestSsim) {
                operatingPoint = e.getKey();
                bestSsim = ssim;
            }
        }
        Files.writeString(file, sb.toString());
        System.out.println(operatingPoint == null
                ? "\nNo filter recovers every poisoned image while keeping every clean one."
                : String.format(Locale.ROOT, "%nOperating point: %s (recovers all, keeps all clean, mean SSIM %.4f)",
                        operatingPoint, bestSsim));
    }

    /** Side-by-side tiles with the detector's top label under each. */
    private static void writeGrid(Path file, Map<String, Mat> images, Map<String, Detection> labels,
                                  String original) throws IOException {
        final int tile = 256;
        final int caption = 48;
        List<Mat> tiles = new ArrayList<>();
        try {
            for (Map.Entry<String, Mat> e : images.entrySet()) {
                Mat resized = new Mat();
                Imgproc.resize(e.getValue(), resized, new Size(tile, tile), 0, 0, Imgproc.INTER_AREA);
                Mat t = new Mat(tile + caption, tile, CvType.CV_8UC3, new Scalar(255, 255, 255));
                resized.copyTo(t.submat(0, tile, 0, tile));
                resized.release();
                Detection d = labels.get(e.getKey());
                Scalar colour = d.label().equals(original) ? new Scalar(0, 140, 0) : new Scalar(0, 0, 200);
                Imgproc.putText(t, e.getKey(), new Point(6, tile + 18), Imgproc.FONT_HERSHEY_SIMPLEX, 0.5,
                        new Scalar(0, 0, 0), 1, Imgproc.LINE_AA);
                Imgproc.putText(t, String.format(Locale.ROOT, "%s %.2f", d.label(), d.confidence()),
                        new Point(6, tile + 40), Imgproc.FONT_HERSHEY_SIMPLEX, 0.5, colour, 1, Imgproc.LINE_AA);
                tiles.add(t);
            }
            Mat grid = new Mat();
            Core.hconcat(tiles, grid);
            OpenCvSupport.write(file, grid);
            grid.release();
        } finally {
            tiles.forEach(Mat::release);
        }
    }
}
