package com.mdib.restoration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * One operation in a restoration pipeline, e.g. {@code MEDIAN {"ksize":3}}.
 *
 * <p>An ordered {@code List<FilterStep>} is both the pipeline to run and its filter log:
 * list index + 1 = {@code filter_operations.sequence_number}, {@link #operation()} =
 * {@code operation_name}, {@link #parametersJson()} = {@code parameters_json}.
 * Use the static factories rather than building names by hand.
 */
public record FilterStep(String operation, Map<String, Object> params) {

    private static final ObjectMapper JSON = new ObjectMapper();

    public FilterStep {
        if (operation == null || operation.isBlank()) {
            throw new IllegalArgumentException("operation is required");
        }
        // Sorted keys so the same step always logs the same JSON.
        params = Collections.unmodifiableMap(new TreeMap<>(params));
    }

    // --- Denoising (Part 2.1) ---

    /** Gaussian blur with a square odd kernel; sigma 0 lets OpenCV derive it from ksize. */
    public static FilterStep gaussian(int ksize, double sigma) {
        return new FilterStep("GAUSSIAN", Map.of("ksize", ksize, "sigma", sigma));
    }

    /** Median filter with an odd window size. */
    public static FilterStep median(int ksize) {
        return new FilterStep("MEDIAN", Map.of("ksize", ksize));
    }

    /** Edge-preserving bilateral filter (third baseline). */
    public static FilterStep bilateral(int diameter, double sigmaColor, double sigmaSpace) {
        return new FilterStep("BILATERAL",
                Map.of("diameter", diameter, "sigmaColor", sigmaColor, "sigmaSpace", sigmaSpace));
    }

    /** JPEG re-compression at the given quality 1..100 (third baseline). */
    public static FilterStep jpeg(int quality) {
        return new FilterStep("JPEG", Map.of("quality", quality));
    }

    // --- Contour reconstruction (Part 2.5): output is single-channel ---

    /** Sobel gradient magnitude, |dx|/2 + |dy|/2, on the greyscale image. */
    public static FilterStep sobel(int ksize) {
        return new FilterStep("SOBEL", Map.of("ksize", ksize));
    }

    /** Absolute Laplacian on the greyscale image. */
    public static FilterStep laplacian(int ksize) {
        return new FilterStep("LAPLACIAN", Map.of("ksize", ksize));
    }

    /** Binary mask with Otsu's automatic threshold (turns an edge map into a mask). */
    public static FilterStep otsuThreshold() {
        return new FilterStep("OTSU_THRESHOLD", Map.of());
    }

    /** Morphological opening with an elliptical kernel: removes residual speckle. */
    public static FilterStep open(int ksize) {
        return new FilterStep("OPEN", Map.of("ksize", ksize));
    }

    /** Morphological closing with an elliptical kernel: seals broken contours. */
    public static FilterStep close(int ksize) {
        return new FilterStep("CLOSE", Map.of("ksize", ksize));
    }

    /** @return the parameters as a JSON object for {@code filter_operations.parameters_json}. */
    public String parametersJson() {
        try {
            return JSON.writeValueAsString(params);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Parameters are not JSON-serialisable: " + params, e);
        }
    }

    int intParam(String name) {
        return number(name).intValue();
    }

    double doubleParam(String name) {
        return number(name).doubleValue();
    }

    private Number number(String name) {
        if (!(params.get(name) instanceof Number n)) {
            throw new IllegalArgumentException(operation + " needs a numeric '" + name + "' parameter");
        }
        return n;
    }

    @Override
    public String toString() {
        return operation + " " + parametersJson();
    }
}
