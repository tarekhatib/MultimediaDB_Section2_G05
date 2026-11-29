
package com.mdib.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public class ImageRepository {

    /** Every image type the schema accepts. */
    public static final List<String> IMAGE_TYPES = List.of("original", "resized", "poisoned", "restored");

    /** Status vocabulary from the specification (Part 3, step 4). */
    public static final List<String> STATUSES = List.of("clean", "poisoned", "restored", "flagged");

    /**
     * Summary columns shared by the list queries: the record plus its top detection and
     * latest diagnosis, from which {@code status} is derived:
     * restored / poisoned by image type, flagged when the latest diagnosis says poisoned,
     * otherwise clean.
     */
    private static final String SUMMARY_SELECT = """
            SELECT i.*,
                   (SELECT d.detected_label FROM detections d WHERE d.image_id = i.id
                     ORDER BY d.confidence DESC, d.id DESC LIMIT 1) AS top_label,
                   (SELECT d.confidence FROM detections d WHERE d.image_id = i.id
                     ORDER BY d.confidence DESC, d.id DESC LIMIT 1) AS top_confidence,
                   (SELECT g.decision FROM diagnoses g WHERE g.image_id = i.id
                     ORDER BY g.id DESC LIMIT 1) AS last_decision
              FROM images i
            """;

    private static final String STATUS_EXPR = """
            CASE
              WHEN s.image_type = 'restored' THEN 'restored'
              WHEN s.image_type = 'poisoned' THEN 'poisoned'
              WHEN s.last_decision = 'poisoned' THEN 'flagged'
              ELSE 'clean'
            END
            """;

    private final DatabaseManager databaseManager;

    public ImageRepository(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    public long insert(
            String filePath,
            String imageType,
            Long parentId,
            String sourceName,
            String checksum
    ) throws SQLException {

        String sql = """
            INSERT INTO images (
                parent_id, file_path, image_type, source_name, checksum
            ) VALUES (?, ?, ?, ?, ?)
        """;

        try (Connection connection = databaseManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     sql, Statement.RETURN_GENERATED_KEYS)) {

            if (parentId == null) {
                statement.setNull(1, java.sql.Types.INTEGER);
            } else {
                statement.setLong(1, parentId);
            }

            statement.setString(2, filePath.replace('\\', '/'));
            statement.setString(3, imageType);
            statement.setString(4, sourceName);
            statement.setString(5, checksum);

            statement.executeUpdate();
            return Sql.generatedId(connection, statement);
        }
    }

    public Optional<ImageRecord> findById(long id) throws SQLException {
        String sql = "SELECT * FROM images WHERE id = ?";

        try (Connection connection = databaseManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setLong(1, id);

            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return Optional.of(mapRow(result));
                }
            }
        }

        return Optional.empty();
    }

    public List<ImageRecord> findAll() throws SQLException {
        return query("SELECT * FROM images ORDER BY created_at DESC, id DESC");
    }

    public Optional<ImageRecord> findByFilePath(String filePath) throws SQLException {
        List<ImageRecord> rows = query("SELECT * FROM images WHERE file_path = ?", filePath.replace('\\', '/'));
        return rows.stream().findFirst();
    }

    /** Oldest record with this checksum and type, used to avoid importing the same file twice. */
    public Optional<ImageRecord> findByChecksum(String checksum, String imageType) throws SQLException {
        return query("SELECT * FROM images WHERE checksum = ? AND image_type = ? ORDER BY id LIMIT 1",
                checksum, imageType).stream().findFirst();
    }

    public List<ImageRecord> findChildren(long parentId) throws SQLException {
        return query("SELECT * FROM images WHERE parent_id = ? ORDER BY id", parentId);
    }

    /** The image followed by its parent, grandparent, ... up to the root original. */
    public List<ImageRecord> findAncestry(long id) throws SQLException {
        return query("""
            WITH RECURSIVE chain(id, depth) AS (
                SELECT id, 0 FROM images WHERE id = ?
                UNION ALL
                SELECT i.parent_id, c.depth + 1 FROM images i JOIN chain c ON i.id = c.id
                 WHERE i.parent_id IS NOT NULL
            )
            SELECT images.* FROM chain JOIN images ON images.id = chain.id ORDER BY chain.depth
            """, id);
    }

    /** Root id of the lineage tree containing {@code id}. */
    public long findRootId(long id) throws SQLException {
        List<ImageRecord> chain = findAncestry(id);
        if (chain.isEmpty()) {
            throw new SQLException("No image with id " + id);
        }
        return chain.get(chain.size() - 1).id();
    }

    /** Every record in the subtree rooted at {@code rootId}, root first, breadth order by id. */
    public List<ImageRecord> findDescendants(long rootId) throws SQLException {
        return query("""
            WITH RECURSIVE tree(id) AS (
                SELECT id FROM images WHERE id = ?
                UNION ALL
                SELECT i.id FROM images i JOIN tree t ON i.parent_id = t.id
            )
            SELECT images.* FROM tree JOIN images ON images.id = tree.id ORDER BY images.id
            """, rootId);
    }

    public List<ImageSummary> findSummaries() throws SQLException {
        return summaries("SELECT s.* FROM (" + SUMMARY_SELECT + ") s ORDER BY s.id DESC");
    }

    public Optional<ImageSummary> findSummary(long id) throws SQLException {
        return summaries("SELECT s.* FROM (" + SUMMARY_SELECT + " WHERE i.id = ?) s", id).stream().findFirst();
    }

    /** Status filter for Browse and audit; {@code null} returns everything. */
    public List<ImageSummary> findSummariesByStatus(String status) throws SQLException {
        if (status == null) {
            return findSummaries();
        }
        if (!STATUSES.contains(status)) {
            throw new IllegalArgumentException("Unknown status: " + status);
        }
        return summaries("SELECT s.* FROM (" + SUMMARY_SELECT + ") s WHERE " + STATUS_EXPR
                + " = ? ORDER BY s.id DESC", status);
    }

    /**
     * Query-by-text: images with at least one detection whose label matches, best
     * confidence for that label first. Matching is case-insensitive and exact on the label
     * (e.g. "car" does not match "carrot").
     */
    public List<ImageSummary> findSummariesByLabel(String label, boolean cleanOnly) throws SQLException {
        String sql = "SELECT s.*, m.best AS match_confidence FROM (" + SUMMARY_SELECT + ") s "
                + "JOIN (SELECT image_id, MAX(confidence) AS best FROM detections "
                + "       WHERE lower(detected_label) = ? GROUP BY image_id) m ON m.image_id = s.id "
                + (cleanOnly ? "WHERE " + STATUS_EXPR + " = 'clean' " : "")
                + "ORDER BY m.best DESC, s.id DESC";
        return summaries(sql, label.trim().toLowerCase(Locale.ROOT));
    }

    public int count() throws SQLException {
        return Sql.count(databaseManager, "SELECT COUNT(*) FROM images");
    }

    public int countByStatus(String status) throws SQLException {
        return findSummariesByStatus(status).size();
    }

    private List<ImageRecord> query(String sql, Object... params) throws SQLException {
        List<ImageRecord> images = new ArrayList<>();
        try (Connection connection = databaseManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            Sql.bind(statement, params);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    images.add(mapRow(result));
                }
            }
        }
        return images;
    }

    private List<ImageSummary> summaries(String sql, Object... params) throws SQLException {
        List<ImageSummary> rows = new ArrayList<>();
        try (Connection connection = databaseManager.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            Sql.bind(statement, params);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    ImageRecord record = mapRow(rs);
                    String topLabel = rs.getString("top_label");
                    double conf = rs.getDouble("top_confidence");
                    Double topConfidence = rs.wasNull() ? null : conf;
                    String decision = rs.getString("last_decision");
                    rows.add(new ImageSummary(record, topLabel, topConfidence, decision,
                            deriveStatus(record.imageType(), decision)));
                }
            }
        }
        return rows;
    }

    static String deriveStatus(String imageType, String lastDecision) {
        return switch (imageType) {
            case "restored" -> "restored";
            case "poisoned" -> "poisoned";
            default -> "poisoned".equals(lastDecision) ? "flagged" : "clean";
        };
    }

    private ImageRecord mapRow(ResultSet result) throws SQLException {
        long parentValue = result.getLong("parent_id");
        Long parentId = result.wasNull() ? null : parentValue;

        return new ImageRecord(
                result.getLong("id"),
                parentId,
                result.getString("file_path"),
                result.getString("image_type"),
                result.getString("source_name"),
                result.getString("checksum"),
                result.getString("created_at")
        );
    }

    public record ImageRecord(
            long id,
            Long parentId,
            String filePath,
            String imageType,
            String sourceName,
            String checksum,
            String createdAt
    ) {}

    /**
     * An image with what the library views need: top detection (label, confidence, both
     * null before detection runs), latest diagnosis decision (null if never diagnosed) and
     * the derived status.
     */
    public record ImageSummary(
            ImageRecord image,
            String topLabel,
            Double topConfidence,
            String lastDecision,
            String status
    ) {
        public long id() {
            return image.id();
        }
    }
}
