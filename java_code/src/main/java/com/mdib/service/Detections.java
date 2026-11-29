package com.mdib.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.mdib.database.DetectionRepository.Detection;
import com.mdib.database.DetectionRepository.DetectionRecord;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Converts the worker's detection JSON into repository rows and picks the top detection. */
public final class Detections {

    private Detections() {
    }

    /** {@code [{label, confidence, bbox}]} to rows, highest confidence first. */
    public static List<Detection> parse(JsonNode detections) {
        List<Detection> rows = new ArrayList<>();
        for (JsonNode d : detections) {
            JsonNode bbox = d.path("bbox");
            rows.add(new Detection(d.path("label").asText(), d.path("confidence").asDouble(),
                    bbox.isMissingNode() || bbox.isNull() ? null : bbox.toString()));
        }
        rows.sort(Comparator.comparingDouble(Detection::confidence).reversed());
        return rows;
    }

    public static Optional<Detection> top(List<Detection> detections) {
        return detections.stream().max(Comparator.comparingDouble(Detection::confidence));
    }

    /** Top stored detection, ignoring the empty-run marker. */
    public static Optional<DetectionRecord> topRecord(List<DetectionRecord> records) {
        return records.stream().filter(r -> !r.isEmptyRun())
                .max(Comparator.comparingDouble(DetectionRecord::confidence));
    }

    /** True when the image has no stored detections yet. */
    static boolean topRecordMissing(LibraryService library, long imageId) throws java.sql.SQLException {
        return library.detectionsOf(imageId).isEmpty();
    }

    public static String label(Optional<Detection> top) {
        return top.map(Detection::label).orElse("(none)");
    }
}
