package com.mdib.database;

import com.mdib.database.DetectionRepository.Detection;
import com.mdib.database.FilterRunRepository.Operation;
import com.mdib.database.FilterRunRepository.OperationRecord;
import com.mdib.database.ImageRepository.ImageRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RepositoriesTest {

    @TempDir
    Path tempDir;

    private DatabaseManager db;
    private ImageRepository images;
    private DetectionRepository detections;
    private DiagnosisRepository diagnoses;

    @BeforeEach
    void setUp() throws Exception {
        db = new DatabaseManager(tempDir.resolve("t.db"));
        new DatabaseInitializer(db).initialize();
        images = new ImageRepository(db);
        detections = new DetectionRepository(db);
        diagnoses = new DiagnosisRepository(db);
    }

    @Test
    void lineageAncestryAndDescendants() throws Exception {
        long o = images.insert("data/library/a.jpg", "original", null, "a.jpg", "c1");
        long r = images.insert("data/attacks/a_clean640.png", "resized", o, "a.jpg", "c2");
        long p = images.insert("data/attacks/a_poisoned.png", "poisoned", r, "a.jpg", "c3");
        long x = images.insert("data/restored/a_restored.png", "restored", p, "a.jpg", "c4");

        List<Long> up = images.findAncestry(x).stream().map(ImageRecord::id).toList();
        assertEquals(List.of(x, p, r, o), up, "ancestry runs from the image up to the original");
        assertEquals(o, images.findRootId(x));
        assertEquals(4, images.findDescendants(o).size());
        assertEquals(List.of(r), images.findChildren(o).stream().map(ImageRecord::id).toList());
        assertEquals(p, images.findByChecksum("c3", "poisoned").orElseThrow().id());
        assertTrue(images.findByFilePath("data/library/a.jpg").isPresent());
    }

    @Test
    void statusIsDerivedFromTypeAndLatestDiagnosis() throws Exception {
        long o = images.insert("o.jpg", "original", null, "o.jpg", "c1");
        long p = images.insert("p.png", "poisoned", o, "o.jpg", "c2");
        long x = images.insert("x.png", "restored", p, "o.jpg", "c3");
        assertEquals("clean", images.findSummary(o).orElseThrow().status());
        assertEquals("poisoned", images.findSummary(p).orElseThrow().status());
        assertEquals("restored", images.findSummary(x).orElseThrow().status());

        diagnoses.insert(o, "poisoned", 0.85, "dog", "car", "test", "[]");
        assertEquals("flagged", images.findSummary(o).orElseThrow().status());
        diagnoses.insert(o, "clean", 0.0, "car", "car", "test", "[]");
        assertEquals("clean", images.findSummary(o).orElseThrow().status(), "only the latest diagnosis counts");
        assertEquals(1, images.countByStatus("clean"));
        assertEquals(1, diagnoses.countLatestWithDecision("clean"));
        assertEquals(0, diagnoses.countLatestWithDecision("poisoned"));
    }

    @Test
    void detectionRunReplacesPreviousAndRecordsEmptyRuns() throws Exception {
        long o = images.insert("o.jpg", "original", null, "o.jpg", "c1");
        detections.replaceRun(o, "yolov8n.pt", List.of(new Detection("car", 0.9, "[1,2,3,4]"),
                new Detection("person", 0.4, "[5,6,7,8]")));
        assertEquals(2, detections.findByImage(o).size());
        assertEquals("car", images.findSummary(o).orElseThrow().topLabel());

        detections.replaceRun(o, "yolov8n.pt", List.of());
        var rows = detections.findByImage(o);
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).isEmptyRun(), "an empty run is kept as a sentinel so the image counts as analysed");
        assertFalse(detections.findDistinctLabels().contains("car"));
    }

    @Test
    void labelSearchIsCaseInsensitiveAndCanFilterClean() throws Exception {
        long o = images.insert("o.jpg", "original", null, "o.jpg", "c1");
        long p = images.insert("p.png", "poisoned", o, "o.jpg", "c2");
        detections.replaceRun(o, "m", List.of(new Detection("car", 0.9, null)));
        detections.replaceRun(p, "m", List.of(new Detection("car", 0.2, null)));
        assertEquals(2, images.findSummariesByLabel("CAR", false).size());
        assertEquals(List.of(o), images.findSummariesByLabel("car", true).stream().map(s -> s.id()).toList());
    }

    @Test
    void filterRunKeepsOperationOrder() throws Exception {
        long o = images.insert("o.jpg", "original", null, "o.jpg", "c1");
        long x = images.insert("x.png", "restored", o, "o.jpg", "c2");
        FilterRunRepository runs = new FilterRunRepository(db);
        long id = runs.insert(o, x, "car", true, "{}", List.of(new Operation("MEDIAN", "{\"ksize\":5}"),
                new Operation("GAUSSIAN", "{\"ksize\":3}")));
        List<OperationRecord> ops = runs.findOperations(id);
        assertEquals(List.of(1, 2), ops.stream().map(OperationRecord::sequenceNumber).toList());
        assertEquals("MEDIAN", ops.get(0).name());
        assertEquals(1, runs.countRecovered());
        assertEquals(1, runs.findInvolving(x).size());
    }

    @Test
    void attacksAndDescriptors() throws Exception {
        long o = images.insert("o.jpg", "original", null, "o.jpg", "c1");
        long p = images.insert("p.png", "poisoned", o, "o.jpg", "c2");
        AttackRepository attacks = new AttackRepository(db);
        long a = attacks.insert(o, p, null, "pgd_targeted", "dog", 4, 0, "{\"steps\":50}");
        assertEquals(a, attacks.findByOutput(p).orElseThrow().id());
        assertEquals(0, attacks.findByOutput(p).orElseThrow().seed());
        assertNull(attacks.findByOutput(p).orElseThrow().referenceImageId());
        assertEquals(1, attacks.findInvolving(o).size());

        DescriptorRepository d = new DescriptorRepository(db);
        d.save(o, "HSV_HIST_8x4x4", "{}", "[0.5,0.5]");
        d.save(o, "HSV_HIST_8x4x4", "{}", "[1.0,0.0]");
        assertEquals(1, d.count(), "saving the same descriptor type again replaces it");
        assertEquals("[1.0,0.0]", d.find(o, "HSV_HIST_8x4x4").orElseThrow().featureVector());
    }

    @Test
    void failedTransactionRollsBackEverything() throws Exception {
        assertThrows(SQLException.class, () -> db.inTransaction(() -> {
            images.insert("a.jpg", "original", null, "a.jpg", "c1");
            images.insert("a.jpg", "original", null, "a.jpg", "c1");   // UNIQUE(file_path) violation
            return null;
        }));
        assertEquals(0, images.count());
    }

    @Test
    void imageTypeIsChecked() {
        assertThrows(SQLException.class, () -> images.insert("z.png", "bogus", null, "z", "c"));
    }

    @Test
    void migratesVersionOneSchemaAndKeepsRows() throws Exception {
        DatabaseManager old = new DatabaseManager(tempDir.resolve("v1.db"));
        try (Connection c = old.getConnection(); Statement s = c.createStatement()) {
            s.execute("""
                    CREATE TABLE images (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        parent_id INTEGER,
                        file_path TEXT NOT NULL UNIQUE,
                        image_type TEXT NOT NULL CHECK (image_type IN ('original', 'poisoned', 'restored')),
                        source_name TEXT,
                        checksum TEXT,
                        created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        FOREIGN KEY (parent_id) REFERENCES images(id) ON DELETE RESTRICT)""");
            s.execute("INSERT INTO images (file_path, image_type, source_name) VALUES ('images/car.jpg', 'original', 'car.jpg')");
        }
        new DatabaseInitializer(old).initialize();
        ImageRepository repo = new ImageRepository(old);
        assertEquals(1, repo.count(), "existing rows survive the table rebuild");
        long id = repo.findAll().get(0).id();
        assertDoesNotThrow(() -> repo.insert("r.png", "resized", id, "car.jpg", "x"));
        try (Connection c = old.getConnection(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("PRAGMA user_version")) {
            assertEquals(DatabaseInitializer.SCHEMA_VERSION, rs.getInt(1));
        }
        new DatabaseInitializer(old).initialize();   // idempotent
        assertEquals(2, repo.count());
    }
}
