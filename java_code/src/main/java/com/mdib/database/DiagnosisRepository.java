package com.mdib.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Diagnosis results: decision, score, labels compared, explanation and every signal value. */
public class DiagnosisRepository {

    public record DiagnosisRecord(long id, long imageId, String decision, double score, String detectorLabel,
                                  String clusterLabel, String reason, String signalsJson, String createdAt) {
    }

    private final DatabaseManager databaseManager;

    public DiagnosisRepository(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    public long insert(long imageId, String decision, double score, String detectorLabel, String clusterLabel,
                       String reason, String signalsJson) throws SQLException {
        return Sql.insert(databaseManager, """
                INSERT INTO diagnoses (image_id, decision, score, detector_label, cluster_label, reason, signals_json)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, imageId, decision, score, detectorLabel, clusterLabel, reason, signalsJson);
    }

    public Optional<DiagnosisRecord> findLatest(long imageId) throws SQLException {
        return query("SELECT * FROM diagnoses WHERE image_id = ? ORDER BY id DESC LIMIT 1", imageId)
                .stream().findFirst();
    }

    public List<DiagnosisRecord> findByImage(long imageId) throws SQLException {
        return query("SELECT * FROM diagnoses WHERE image_id = ? ORDER BY id DESC", imageId);
    }

    public List<DiagnosisRecord> findAll() throws SQLException {
        return query("SELECT * FROM diagnoses ORDER BY id DESC");
    }

    public int count() throws SQLException {
        return Sql.count(databaseManager, "SELECT COUNT(*) FROM diagnoses");
    }

    /** Images whose latest diagnosis is {@code decision}. */
    public int countLatestWithDecision(String decision) throws SQLException {
        return Sql.count(databaseManager, """
                SELECT COUNT(*) FROM diagnoses g
                 WHERE g.decision = ? AND g.id = (SELECT MAX(id) FROM diagnoses WHERE image_id = g.image_id)
                """, decision);
    }

    private List<DiagnosisRecord> query(String sql, Object... params) throws SQLException {
        List<DiagnosisRecord> rows = new ArrayList<>();
        try (Connection c = databaseManager.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            Sql.bind(s, params);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    rows.add(new DiagnosisRecord(rs.getLong("id"), rs.getLong("image_id"),
                            rs.getString("decision"), rs.getDouble("score"), rs.getString("detector_label"),
                            rs.getString("cluster_label"), rs.getString("reason"),
                            rs.getString("signals_json"), rs.getString("created_at")));
                }
            }
        }
        return rows;
    }
}
