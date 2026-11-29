package com.mdib.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Restoration attempts ({@code filter_runs}) and their ordered filter log
 * ({@code filter_operations}). A run and its operations are written in one transaction.
 */
public class FilterRunRepository {

    /** One logged step: what {@code com.mdib.restoration.FilterStep} records. */
    public record Operation(String name, String parametersJson) {
    }

    public record OperationRecord(long id, long filterRunId, int sequenceNumber, String name,
                                  String parametersJson) {
    }

    public record FilterRunRecord(long id, long sourceImageId, Long outputImageId, String recoveredLabel,
                                  boolean recoverySuccess, String metricsJson, String createdAt) {
    }

    private final DatabaseManager databaseManager;

    public FilterRunRepository(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    /** Inserts the run and its operations; sequence numbers start at 1 in list order. */
    public long insert(long sourceImageId, Long outputImageId, String recoveredLabel, boolean recoverySuccess,
                       String metricsJson, List<Operation> operations) throws SQLException {
        return databaseManager.inTransaction(() -> {
            long runId = Sql.insert(databaseManager, """
                    INSERT INTO filter_runs (source_image_id, output_image_id, recovered_label,
                                             recovery_success, metrics_json)
                    VALUES (?, ?, ?, ?, ?)
                    """, sourceImageId, outputImageId, recoveredLabel, recoverySuccess, metricsJson);
            for (int i = 0; i < operations.size(); i++) {
                Operation op = operations.get(i);
                Sql.insert(databaseManager, """
                        INSERT INTO filter_operations (filter_run_id, sequence_number, operation_name, parameters_json)
                        VALUES (?, ?, ?, ?)
                        """, runId, i + 1, op.name(), op.parametersJson());
            }
            return runId;
        });
    }

    public List<FilterRunRecord> findAll() throws SQLException {
        return runs("SELECT * FROM filter_runs ORDER BY id DESC");
    }

    /** Runs where the image was the input or the output. */
    public List<FilterRunRecord> findInvolving(long imageId) throws SQLException {
        return runs("SELECT * FROM filter_runs WHERE source_image_id = ? OR output_image_id = ? ORDER BY id DESC",
                imageId, imageId);
    }

    public List<OperationRecord> findOperations(long filterRunId) throws SQLException {
        List<OperationRecord> rows = new ArrayList<>();
        try (Connection c = databaseManager.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "SELECT * FROM filter_operations WHERE filter_run_id = ? ORDER BY sequence_number")) {
            s.setLong(1, filterRunId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    rows.add(new OperationRecord(rs.getLong("id"), rs.getLong("filter_run_id"),
                            rs.getInt("sequence_number"), rs.getString("operation_name"),
                            rs.getString("parameters_json")));
                }
            }
        }
        return rows;
    }

    public int count() throws SQLException {
        return Sql.count(databaseManager, "SELECT COUNT(*) FROM filter_runs");
    }

    public int countRecovered() throws SQLException {
        return Sql.count(databaseManager, "SELECT COUNT(*) FROM filter_runs WHERE recovery_success = 1");
    }

    private List<FilterRunRecord> runs(String sql, Object... params) throws SQLException {
        List<FilterRunRecord> rows = new ArrayList<>();
        try (Connection c = databaseManager.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            Sql.bind(s, params);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    rows.add(new FilterRunRecord(rs.getLong("id"), rs.getLong("source_image_id"),
                            Sql.nullableLong(rs, "output_image_id"), rs.getString("recovered_label"),
                            rs.getInt("recovery_success") == 1, rs.getString("metrics_json"),
                            rs.getString("created_at")));
                }
            }
        }
        return rows;
    }
}
