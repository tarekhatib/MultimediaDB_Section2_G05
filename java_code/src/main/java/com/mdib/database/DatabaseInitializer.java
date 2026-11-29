
package com.mdib.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Creates the schema and upgrades older databases in place.
 *
 * <p>Schema version 2 (PRAGMA user_version) adds the {@code resized} image type, used for
 * the worker's 640x640 clean copy that is the true parent of a poisoned image, and the
 * {@code diagnoses} table. A version-1 database is migrated without losing rows.
 */
public class DatabaseInitializer {

    public static final int SCHEMA_VERSION = 2;

    private static final String IMAGES_TABLE = """
            CREATE TABLE IF NOT EXISTS images (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                parent_id INTEGER,
                file_path TEXT NOT NULL UNIQUE,
                image_type TEXT NOT NULL
                    CHECK (image_type IN ('original', 'resized', 'poisoned', 'restored')),
                source_name TEXT,
                checksum TEXT,
                created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,

                FOREIGN KEY (parent_id)
                    REFERENCES images(id)
                    ON DELETE RESTRICT
            )
        """;

    private final DatabaseManager databaseManager;

    public DatabaseInitializer(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    public void initialize() throws SQLException {

        try (Connection connection = databaseManager.getConnection();
             Statement statement = connection.createStatement()) {

            migrateImagesTable(connection, statement);

            statement.execute(IMAGES_TABLE);

            statement.execute("""
                CREATE TABLE IF NOT EXISTS detections (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    image_id INTEGER NOT NULL,
                    model_name TEXT NOT NULL,
                    detected_label TEXT NOT NULL,
                    confidence REAL NOT NULL,
                    bounding_boxes_json TEXT,
                    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,

                    FOREIGN KEY (image_id)
                        REFERENCES images(id)
                        ON DELETE CASCADE
                )
            """);

            statement.execute("""
                CREATE TABLE IF NOT EXISTS attacks (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    source_image_id INTEGER NOT NULL,
                    output_image_id INTEGER NOT NULL,
                    reference_image_id INTEGER,
                    attack_type TEXT NOT NULL,
                    target_label TEXT NOT NULL,
                    epsilon REAL NOT NULL,
                    seed INTEGER,
                    parameters_json TEXT,
                    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,

                    FOREIGN KEY (source_image_id)
                        REFERENCES images(id)
                        ON DELETE RESTRICT,

                    FOREIGN KEY (output_image_id)
                        REFERENCES images(id)
                        ON DELETE RESTRICT,

                    FOREIGN KEY (reference_image_id)
                        REFERENCES images(id)
                        ON DELETE SET NULL
                )
            """);

            statement.execute("""
                CREATE TABLE IF NOT EXISTS filter_runs (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    source_image_id INTEGER NOT NULL,
                    output_image_id INTEGER,
                    recovered_label TEXT,
                    recovery_success INTEGER NOT NULL DEFAULT 0
                        CHECK (recovery_success IN (0, 1)),
                    metrics_json TEXT,
                    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,

                    FOREIGN KEY (source_image_id)
                        REFERENCES images(id)
                        ON DELETE RESTRICT,

                    FOREIGN KEY (output_image_id)
                        REFERENCES images(id)
                        ON DELETE RESTRICT
                )
            """);

            statement.execute("""
                CREATE TABLE IF NOT EXISTS filter_operations (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    filter_run_id INTEGER NOT NULL,
                    sequence_number INTEGER NOT NULL,
                    operation_name TEXT NOT NULL,
                    parameters_json TEXT,

                    UNIQUE (filter_run_id, sequence_number),

                    FOREIGN KEY (filter_run_id)
                        REFERENCES filter_runs(id)
                        ON DELETE CASCADE
                )
            """);

            statement.execute("""
                CREATE TABLE IF NOT EXISTS descriptors (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    image_id INTEGER NOT NULL,
                    descriptor_type TEXT NOT NULL,
                    configuration_json TEXT,
                    feature_vector TEXT NOT NULL,
                    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,

                    FOREIGN KEY (image_id)
                        REFERENCES images(id)
                        ON DELETE CASCADE
                )
            """);

            statement.execute("""
                CREATE TABLE IF NOT EXISTS diagnoses (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    image_id INTEGER NOT NULL,
                    decision TEXT NOT NULL
                        CHECK (decision IN ('clean', 'suspicious', 'poisoned')),
                    score REAL NOT NULL,
                    detector_label TEXT,
                    cluster_label TEXT,
                    reason TEXT NOT NULL,
                    signals_json TEXT NOT NULL,
                    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,

                    FOREIGN KEY (image_id)
                        REFERENCES images(id)
                        ON DELETE CASCADE
                )
            """);

            statement.execute("CREATE INDEX IF NOT EXISTS idx_images_parent ON images(parent_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_images_type ON images(image_type)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_images_checksum ON images(checksum)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_detections_image ON detections(image_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_detections_label ON detections(detected_label)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_attacks_source ON attacks(source_image_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_attacks_output ON attacks(output_image_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_filter_runs_source ON filter_runs(source_image_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_descriptors_image ON descriptors(image_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_diagnoses_image ON diagnoses(image_id)");

            statement.execute("PRAGMA user_version = " + SCHEMA_VERSION);
        }
    }

    /**
     * Version 1 restricted image_type to original/poisoned/restored. SQLite cannot alter a
     * CHECK constraint, so the table is rebuilt (same ids) when the old constraint is found.
     */
    private void migrateImagesTable(Connection connection, Statement statement) throws SQLException {
        String existing = null;
        try (ResultSet rs = statement.executeQuery(
                "SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'images'")) {
            if (rs.next()) {
                existing = rs.getString(1);
            }
        }
        if (existing == null || existing.contains("'resized'")) {
            return;
        }
        statement.execute("PRAGMA foreign_keys = OFF");
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            statement.execute(IMAGES_TABLE.replace("IF NOT EXISTS images", "images_v2"));
            statement.execute("""
                INSERT INTO images_v2 (id, parent_id, file_path, image_type, source_name, checksum, created_at)
                SELECT id, parent_id, file_path, image_type, source_name, checksum, created_at FROM images
            """);
            statement.execute("DROP TABLE images");
            statement.execute("ALTER TABLE images_v2 RENAME TO images");
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(autoCommit);
            statement.execute("PRAGMA foreign_keys = ON");
        }
    }
}
