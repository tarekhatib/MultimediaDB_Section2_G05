package com.mdib.app;

import com.mdib.database.ImageRepository.ImageSummary;
import com.mdib.diagnosis.DiagnosisService.Diagnosis;
import com.mdib.diagnosis.Signal;
import com.mdib.restoration.FilterStep;
import com.mdib.service.RestorationService;
import com.mdib.service.RetrievalService.Hit;
import com.mdib.service.Workbench;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Command-line front end to the same services the GUI uses. Run from the repository root:
 *
 * <pre>
 * java_code/mvnw -f java_code/pom.xml -q compile exec:java -Dexec.mainClass=com.mdib.app.Cli -Dexec.args="list"
 *   import &lt;file&gt;...            ingest: copy, detect, index
 *   list [status]                 browse (status: clean|poisoned|restored|flagged)
 *   diagnose &lt;id&gt;                 run the three-signal diagnosis
 *   search-text &lt;label&gt;           query-by-text over detected labels
 *   search-image &lt;id&gt; [k]         query-by-image (HSV histogram intersection)
 *   attack &lt;id&gt; &lt;target&gt; [method eps steps seed refId]
 *   restore &lt;id&gt; [preset-index]   restoration with a preset pipeline (0 = bilateral d9, the default; 1 = median 5x5)
 *   lineage &lt;id&gt;                  ancestry and descendants
 * </pre>
 */
public final class Cli {

    private Cli() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("Commands: import, list, diagnose, search-text, search-image, attack, restore, lineage");
            return;
        }
        Workbench wb = Workbench.open();
        switch (args[0]) {
            case "import" -> {
                for (int i = 1; i < args.length; i++) {
                    var r = wb.library.importImage(Path.of(args[i]));
                    System.out.printf("#%d %s %s (%d detections)%n", r.image().id(), r.image().filePath(),
                            r.alreadyPresent() ? "already in library" : "imported", r.detections());
                }
            }
            case "list" -> {
                List<ImageSummary> rows = wb.images.findSummariesByStatus(args.length > 1 ? args[1] : null);
                for (ImageSummary s : rows) {
                    System.out.printf(Locale.ROOT, "#%-4d %-9s %-9s parent=%-5s %-16s %.3f  %s%n", s.id(),
                            s.image().imageType(), s.status(), s.image().parentId() == null ? "-" : s.image().parentId(),
                            s.topLabel(), s.topConfidence() == null ? 0 : s.topConfidence(), s.image().filePath());
                }
            }
            case "diagnose" -> {
                Diagnosis d = wb.diagnosis.diagnose(Long.parseLong(args[1]));
                System.out.printf(Locale.ROOT, "Decision: %s (score %.2f)%nReason: %s%n", d.record().decision(),
                        d.record().score(), d.record().reason());
                for (Signal s : d.signals()) {
                    System.out.printf("  [%s] %s: %s%n", s.fired() == null ? "n/a" : s.fired() ? "FIRED" : "ok",
                            s.title(), s.detail());
                }
            }
            case "search-text" -> {
                for (ImageSummary s : wb.retrieval.queryByLabel(args[1], false)) {
                    System.out.printf("#%d %s %s %s%n", s.id(), s.status(), s.topLabel(), s.image().filePath());
                }
            }
            case "search-image" -> {
                int k = args.length > 2 ? Integer.parseInt(args[2]) : 5;
                for (Hit h : wb.retrieval.queryByImage(Long.parseLong(args[1]), k)) {
                    System.out.printf(Locale.ROOT, "#%-4d intersection=%.4f chi2=%.4f %s %s%n", h.image().id(),
                            h.similarity(), h.chiSquare(), h.image().topLabel(), h.image().image().filePath());
                }
            }
            case "attack" -> {
                String method = args.length > 3 ? args[3] : "pgd";
                int eps = args.length > 4 ? Integer.parseInt(args[4]) : 4;
                int steps = args.length > 5 ? Integer.parseInt(args[5]) : 50;
                int seed = args.length > 6 ? Integer.parseInt(args[6]) : 0;
                Long ref = args.length > 7 ? Long.parseLong(args[7]) : null;
                var o = wb.attack.attack(Long.parseLong(args[1]), args[2], method, eps, steps, seed, 0.5, ref);
                var r = o.result();
                System.out.printf(Locale.ROOT, "Attack #%d: %s -> %s success=%b PSNR=%.2f SSIM=%.4f Linf=%d; "
                                + "clean #%d, poisoned #%d%n", o.attackId(), r.path("original_label").asText(),
                        r.path("target_label").asText(), o.attackSucceeded(), r.path("psnr").asDouble(),
                        r.path("ssim").asDouble(), r.path("linf").asInt(), o.cleanImageId(), o.poisonedImageId());
            }
            case "restore" -> {
                int idx = args.length > 2 ? Integer.parseInt(args[2]) : 0;
                var entry = List.copyOf(RestorationService.PRESETS.entrySet()).get(idx);
                List<FilterStep> steps = entry.getValue();
                var o = wb.restoration.restore(Long.parseLong(args[1]), entry.getKey(), steps);
                System.out.printf(Locale.ROOT, "Run #%d (%s): %s %.3f -> %s %.3f, expected %s, recovered=%b, "
                                + "restored #%d, metrics %s%n", o.filterRunId(), entry.getKey(), o.labelBefore(),
                        o.confidenceBefore(), o.labelAfter(), o.confidenceAfter(), o.expectedLabel(), o.recovered(),
                        o.restoredImageId(), o.metrics());
            }
            case "lineage" -> {
                long id = Long.parseLong(args[1]);
                for (var r : wb.images.findDescendants(wb.images.findRootId(id))) {
                    System.out.printf("#%d %s parent=%s %s%n", r.id(), r.imageType(), r.parentId(), r.filePath());
                }
            }
            default -> System.out.println("Unknown command: " + args[0]);
        }
    }
}
