package com.mdib.diagnosis;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * The explicit decision rule (specification Part 3, step 2). Three signals are measured:
 *
 * <ol>
 *   <li><b>S1 CBIR cluster vs. detector label.</b> The HSV histograms of the most similar
 *       clean images (intersection &ge; {@link Thresholds#clusterMinSimilarity}) vote, weighted
 *       by similarity, for a cluster label. Fires when that label differs from the detector's
 *       top label.</li>
 *   <li><b>S2 Prediction stability under mild blur.</b> The image is resized to the attack
 *       resolution (640x640) and blurred with a 5x5 Gaussian. Fires when the detector's top
 *       label changes: a genuine image keeps its label, a poisoned one flips back.</li>
 *   <li><b>S3 High-frequency energy excess.</b> Mean absolute residual between the 640x640
 *       greyscale image and its 3x3 median, divided by the same value for the nearest clean
 *       near-duplicate (intersection &ge; {@link Thresholds#nearDuplicateSimilarity}). Fires
 *       above {@link Thresholds#hfRatio}. Only measurable when a near-duplicate exists.</li>
 * </ol>
 *
 * <p><b>Decision:</b> poisoned when at least two signals fire, suspicious when exactly one
 * fires, clean when none fires. The score is the sum of the weights of the fired signals
 * (S1 0.45, S2 0.40, S3 0.15), in [0, 1]. This is a documented heuristic calibrated on our
 * own clean/poisoned pairs, not a trained classifier.
 */
public final class DiagnosisRule {

    public enum Decision {
        CLEAN, SUSPICIOUS, POISONED;

        public String dbValue() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record Thresholds(double clusterMinSimilarity, int clusterNeighbours, double nearDuplicateSimilarity,
                             double hfRatio, int blurKernel, double weightCluster, double weightBlur,
                             double weightHf) {

        public static Thresholds defaults() {
            return new Thresholds(0.70, 5, 0.75, 1.015, 5, 0.45, 0.40, 0.15);
        }
    }

    public record Verdict(Decision decision, double score, int fired, int available, String reason) {
    }

    private DiagnosisRule() {
    }

    public static Verdict decide(List<Signal> signals) {
        List<Signal> fired = signals.stream().filter(Signal::isFired).toList();
        long available = signals.stream().filter(Signal::isAvailable).count();
        double score = Math.min(1.0, fired.stream().mapToDouble(Signal::weight).sum());
        Decision decision = fired.size() >= 2 ? Decision.POISONED
                : fired.size() == 1 ? Decision.SUSPICIOUS : Decision.CLEAN;

        String reason;
        if (fired.isEmpty()) {
            reason = available == 0
                    ? "No signal could be measured; treated as clean."
                    : "None of the " + available + " measured signals indicates poisoning.";
        } else {
            String names = fired.stream().map(Signal::title).collect(Collectors.joining(" + "));
            reason = switch (decision) {
                case POISONED -> fired.size() + " of " + signals.size() + " signals agree (" + names
                        + "): flagged as an adversarial anomaly.";
                case SUSPICIOUS -> "Only one signal fired (" + names
                        + "); at least two are required to flag the image.";
                case CLEAN -> "";
            };
        }
        return new Verdict(decision, score, fired.size(), (int) available, reason);
    }
}
