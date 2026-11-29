package com.mdib.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Attack events. {@code source_image_id} is the image the user chose, {@code output_image_id}
 * the poisoned result (whose parent is the worker's 640x640 clean copy), and
 * {@code parameters_json} the worker's complete JSON result: method, steps, threshold,
 * metrics (L-inf, PSNR, SSIM), detections after the attack, file paths, versions, timestamp.
 */
public class AttackRepository {

    public record AttackRecord(long id, long sourceImageId, long outputImageId, Long referenceImageId,
                               String attackType, String targetLabel, double epsilon, Integer seed,
                               String parametersJson, String createdAt) {
    }

    private final DatabaseManager databaseManager;

    public AttackRepository(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    public long insert(long sourceImageId, long outputImageId, Long referenceImageId, String attackType,
                       String targetLabel, double epsilon, Integer seed, String parametersJson)
            throws SQLException {
        return Sql.insert(databaseManager, """
                INSERT INTO attacks (source_image_id, output_image_id, reference_image_id, attack_type,
                                     target_label, epsilon, seed, parameters_json)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, sourceImageId, outputImageId, referenceImageId, attackType, targetLabel, epsilon,
                seed, parametersJson);
    }

    public List<AttackRecord> findAll() throws SQLException {
        return query("SELECT * FROM attacks ORDER BY id DESC");
    }

    /** Attacks that used the image as source, produced it, or used it as reference. */
    public List<AttackRecord> findInvolving(long imageId) throws SQLException {
        return query("""
                SELECT * FROM attacks
                 WHERE source_image_id = ? OR output_image_id = ? OR reference_image_id = ?
                 ORDER BY id DESC
                """, imageId, imageId, imageId);
    }

    public Optional<AttackRecord> findByOutput(long outputImageId) throws SQLException {
        return query("SELECT * FROM attacks WHERE output_image_id = ?", outputImageId).stream().findFirst();
    }

    public int count() throws SQLException {
        return Sql.count(databaseManager, "SELECT COUNT(*) FROM attacks");
    }

    private List<AttackRecord> query(String sql, Object... params) throws SQLException {
        List<AttackRecord> rows = new ArrayList<>();
        try (Connection c = databaseManager.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            Sql.bind(s, params);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    long seed = rs.getLong("seed");
                    Integer seedValue = rs.wasNull() ? null : (int) seed;
                    rows.add(new AttackRecord(rs.getLong("id"), rs.getLong("source_image_id"),
                            rs.getLong("output_image_id"), Sql.nullableLong(rs, "reference_image_id"),
                            rs.getString("attack_type"), rs.getString("target_label"),
                            rs.getDouble("epsilon"), seedValue, rs.getString("parameters_json"),
                            rs.getString("created_at")));
                }
            }
        }
        return rows;
    }
}
