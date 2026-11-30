package com.mdib.integration;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * What the Java application needs from the machine-learning side. {@link PythonWorker}
 * implements it by launching {@code python_code/worker.py}; tests use an in-memory fake.
 * Results are the worker's JSON contract (see {@code python_code/README.md}).
 */
public interface MlWorker {

    /** {@code worker.py detect}: {@code success, input, model, detections[{label, confidence, bbox}]}. */
    JsonNode detect(Path imagePath) throws IOException, InterruptedException;

    /** {@code worker.py attack}: detection fields plus attack metrics and output image paths. */
    JsonNode attack(AttackRequest request) throws IOException, InterruptedException;

    /** The detector's class names, i.e. the valid attack targets. */
    List<String> labels() throws IOException, InterruptedException;

    /**
     * Parameters of one targeted attack; epsilon is in /255 units, as the worker expects.
     * {@code reference} is the image the user chose as the target guide (or null): the worker
     * adds a feature-matching term that pulls the source toward that image's target object.
     */
    record AttackRequest(Path input, String target, Path outputDirectory, String method,
                         int epsilon, int steps, int seed, double threshold, Path reference) {

        public static final List<String> METHODS = List.of("pgd", "fgsm");

        /** A label-only attack (no reference guide). */
        public AttackRequest(Path input, String target, Path outputDirectory, String method,
                             int epsilon, int steps, int seed, double threshold) {
            this(input, target, outputDirectory, method, epsilon, steps, seed, threshold, null);
        }

        public AttackRequest {
            if (target == null || target.isBlank()) {
                throw new IllegalArgumentException("A target label is required");
            }
            if (!METHODS.contains(method)) {
                throw new IllegalArgumentException("Unsupported attack method: " + method);
            }
            if (epsilon < 1 || epsilon > 16) {
                throw new IllegalArgumentException("epsilon must be between 1 and 16 (/255)");
            }
            if (steps < 1) {
                throw new IllegalArgumentException("steps must be >= 1");
            }
            if (threshold <= 0 || threshold >= 1) {
                throw new IllegalArgumentException("threshold must be in (0, 1)");
            }
        }
    }
}
