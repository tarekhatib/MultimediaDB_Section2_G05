package com.mdib.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Detector output. One row per detected object: {@code detected_label}, {@code confidence}
 * and that object's box as a JSON array {@code [x1, y1, x2, y2]} in pixels of the image file
 * in {@code bounding_boxes_json}. A run that found nothing stores one row with label
 * {@link #NO_DETECTION} and confidence 0, so "detected nothing" differs from "never run".
 */
public class DetectionRepository {

    public static final String NO_DETECTION = "(none)";

    public record Detection(String label, double confidence, String bboxJson) {
    }

    public record DetectionRecord(long id, long imageId, String modelName, String label,
                                  double confidence, String bboxJson, String createdAt) {
        public boolean isEmptyRun() {
            return NO_DETECTION.equals(label);
        }
    }

    private final DatabaseManager databaseManager;

    public DetectionRepository(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    /** Replaces this model's detections for the image with a fresh run, atomically. */
    public void replaceRun(long imageId, String modelName, List<Detection> detections) throws SQLException {
        databaseManager.inTransaction(() -> {
            Sql.update(databaseManager, "DELETE FROM detections WHERE image_id = ? AND model_name = ?",
                    imageId, modelName);
            if (detections.isEmpty()) {
                insert(imageId, modelName, new Detection(NO_DETECTION, 0, null));
            }
            for (Detection d : detections) {
                insert(imageId, modelName, d);
            }
            return null;
        });
    }

    public long insert(long imageId, String modelName, Detection detection) throws SQLException {
        return Sql.insert(databaseManager, """
                INSERT INTO detections (image_id, model_name, detected_label, confidence, bounding_boxes_json)
                VALUES (?, ?, ?, ?, ?)
                """, imageId, modelName, detection.label(), detection.confidence(), detection.bboxJson());
    }

    /** All detections for the image, highest confidence first. */
    public List<DetectionRecord> findByImage(long imageId) throws SQLException {
        List<DetectionRecord> rows = new ArrayList<>();
        try (Connection c = databaseManager.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "SELECT * FROM detections WHERE image_id = ? ORDER BY confidence DESC, id")) {
            s.setLong(1, imageId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    rows.add(new DetectionRecord(rs.getLong("id"), rs.getLong("image_id"),
                            rs.getString("model_name"), rs.getString("detected_label"),
                            rs.getDouble("confidence"), rs.getString("bounding_boxes_json"),
                            rs.getString("created_at")));
                }
            }
        }
        return rows;
    }

    /** Distinct labels in the collection (excluding the empty-run marker), alphabetical. */
    public List<String> findDistinctLabels() throws SQLException {
        List<String> labels = new ArrayList<>();
        try (Connection c = databaseManager.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "SELECT DISTINCT detected_label FROM detections WHERE detected_label <> ? ORDER BY 1")) {
            s.setString(1, NO_DETECTION);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    labels.add(rs.getString(1));
                }
            }
        }
        return labels;
    }

    public int count() throws SQLException {
        return Sql.count(databaseManager, "SELECT COUNT(*) FROM detections WHERE detected_label <> ?", NO_DETECTION);
    }
}
