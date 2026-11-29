package com.mdib.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * CBIR feature vectors. Encoding follows {@code docs/cbir-descriptor.md}: the type tag
 * (e.g. {@code HSV_HIST_8x4x4}), the bin configuration as JSON and the vector as a JSON array.
 * An image keeps at most one vector per descriptor type; saving again replaces it.
 */
public class DescriptorRepository {

    public record DescriptorRecord(long id, long imageId, String descriptorType, String configurationJson,
                                   String featureVector, String createdAt) {
    }

    private final DatabaseManager databaseManager;

    public DescriptorRepository(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    public long save(long imageId, String descriptorType, String configurationJson, String featureVector)
            throws SQLException {
        return databaseManager.inTransaction(() -> {
            Sql.update(databaseManager, "DELETE FROM descriptors WHERE image_id = ? AND descriptor_type = ?",
                    imageId, descriptorType);
            return Sql.insert(databaseManager, """
                    INSERT INTO descriptors (image_id, descriptor_type, configuration_json, feature_vector)
                    VALUES (?, ?, ?, ?)
                    """, imageId, descriptorType, configurationJson, featureVector);
        });
    }

    public Optional<DescriptorRecord> find(long imageId, String descriptorType) throws SQLException {
        return query("SELECT * FROM descriptors WHERE image_id = ? AND descriptor_type = ?",
                imageId, descriptorType).stream().findFirst();
    }

    public List<DescriptorRecord> findByImage(long imageId) throws SQLException {
        return query("SELECT * FROM descriptors WHERE image_id = ? ORDER BY id", imageId);
    }

    /** Every stored vector of one type: the indexed collection for query-by-image. */
    public List<DescriptorRecord> findAllOfType(String descriptorType) throws SQLException {
        return query("SELECT * FROM descriptors WHERE descriptor_type = ? ORDER BY image_id", descriptorType);
    }

    public int count() throws SQLException {
        return Sql.count(databaseManager, "SELECT COUNT(*) FROM descriptors");
    }

    private List<DescriptorRecord> query(String sql, Object... params) throws SQLException {
        List<DescriptorRecord> rows = new ArrayList<>();
        try (Connection c = databaseManager.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            Sql.bind(s, params);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    rows.add(new DescriptorRecord(rs.getLong("id"), rs.getLong("image_id"),
                            rs.getString("descriptor_type"), rs.getString("configuration_json"),
                            rs.getString("feature_vector"), rs.getString("created_at")));
                }
            }
        }
        return rows;
    }
}
