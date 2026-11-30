package com.mdib.service;

import com.mdib.database.DatabaseManager;
import com.mdib.database.ImageRepository.ImageRecord;
import com.mdib.diagnosis.DiagnosisService.Diagnosis;
import com.mdib.processing.OpenCvSupport;
import com.mdib.restoration.FilterStep;
import com.mdib.service.AttackService.AttackOutcome;
import com.mdib.service.LibraryService.ImportResult;
import com.mdib.service.RestorationService.RestorationOutcome;
import com.mdib.service.RetrievalService.Hit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.core.CvType;
import org.opencv.imgproc.Imgproc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The tool workflow end to end on real SQLite, real OpenCV and a scripted detector. */
class WorkflowTest {

    @TempDir
    Path root;

    private FakeWorker worker;
    private Workbench wb;

    @BeforeEach
    void setUp() throws Exception {
        OpenCvSupport.ensureLoaded();
        Files.createDirectories(root.resolve("python_code"));
        Files.writeString(root.resolve("python_code/worker.py"), "# placeholder\n");
        AppPaths paths = new AppPaths(root);
        paths.createDirectories();
        worker = new FakeWorker();
        wb = new Workbench(paths, new DatabaseManager(paths.database()), worker, null);
    }

    private Path photo(String name, Scalar background, Scalar shape) throws Exception {
        // Smooth gradients like a real photo, so bounded noise only moves pixels near bin edges.
        Mat m = new Mat(480, 640, CvType.CV_8UC3);
        byte[] row = new byte[640 * 3];
        for (int y = 0; y < 480; y++) {
            for (int x = 0; x < 640; x++) {
                double t = x / 640.0;
                double u = y / 480.0;
                row[3 * x] = (byte) Math.min(255, background.val[0] * (0.6 + 0.8 * t));
                row[3 * x + 1] = (byte) Math.min(255, background.val[1] * (0.6 + 0.8 * u));
                row[3 * x + 2] = (byte) Math.min(255, background.val[2] * (1.4 - 0.8 * t));
            }
            m.put(y, 0, row);
        }
        Imgproc.rectangle(m, new Point(120, 100), new Point(420, 360), shape, -1);
        Imgproc.circle(m, new Point(500, 120), 60, new Scalar(250, 250, 250), -1);
        Path p = root.resolve("in").resolve(name);
        Files.createDirectories(p.getParent());
        OpenCvSupport.write(p, m);
        return p;
    }

    @Test
    void importCopiesDetectsIndexesAndDeduplicates() throws Exception {
        Path src = photo("car.png", new Scalar(40, 90, 160), new Scalar(20, 20, 200));
        byte[] before = Files.readAllBytes(src);
        ImportResult r = wb.library.importImage(src);
        assertFalse(r.alreadyPresent());
        assertEquals("original", r.image().imageType());
        assertTrue(r.image().filePath().startsWith("data/library/"), "stored path is relative with forward slashes");
        assertTrue(Files.exists(wb.paths().resolve(r.image().filePath())));
        assertArrayEquals(before, Files.readAllBytes(src), "the source file is never modified");
        assertEquals(1, wb.detections.findByImage(r.image().id()).size());
        assertEquals(1, wb.descriptors.count());

        ImportResult again = wb.library.importImage(src);
        assertTrue(again.alreadyPresent());
        assertEquals(r.image().id(), again.image().id());
        assertEquals(1, wb.images.count());
        assertThrows(java.io.IOException.class, () -> wb.library.importImage(root.resolve("python_code/worker.py")),
                "non-image files are rejected");
    }

    @Test
    void attackDiagnoseRestoreKeepsFullLineage() throws Exception {
        long car = wb.library.importImage(photo("car.png", new Scalar(40, 90, 160), new Scalar(20, 20, 200))).image().id();
        long other = wb.library.importImage(photo("dog.png", new Scalar(200, 200, 30), new Scalar(10, 160, 10))).image().id();
        worker.labels.put(Path.of(wb.images.findById(other).orElseThrow().filePath()).getFileName().toString(), "dog");
        wb.library.detect(other);

        AttackOutcome a = wb.attack.attack(car, "dog", "pgd", 4, 10, 0, 0.5, other);
        assertTrue(a.attackSucceeded());
        assertEquals(wb.paths().resolve(wb.images.findById(other).orElseThrow().filePath()),
                worker.lastAttack.reference(), "the selected reference image is sent to the worker as the guide");
        ImageRecord poisoned = wb.images.findById(a.poisonedImageId()).orElseThrow();
        ImageRecord clean = wb.images.findById(a.cleanImageId()).orElseThrow();
        assertEquals("poisoned", poisoned.imageType());
        assertEquals("resized", clean.imageType());
        assertEquals(clean.id(), poisoned.parentId());
        assertEquals(car, clean.parentId());
        var row = wb.attacks.findByOutput(poisoned.id()).orElseThrow();
        assertEquals(car, row.sourceImageId());
        assertEquals(other, row.referenceImageId());
        assertEquals("dog", row.targetLabel());
        assertEquals("dog", wb.images.findSummary(poisoned.id()).orElseThrow().topLabel());

        assertThrows(IllegalArgumentException.class,
                () -> wb.attack.attack(poisoned.id(), "horse", "pgd", 4, 5, 0, 0.5, null),
                "a poisoned image cannot be attacked again");
        assertThrows(IllegalArgumentException.class,
                () -> wb.attack.attack(other, "dog", "pgd", 4, 5, 0, 0.5, poisoned.id()),
                "a poisoned image cannot be the reference guide");

        // Diagnosis: the detector says dog, its clean near-duplicate says car, and blurring flips it back.
        worker.blurFlips.add(poisoned.id());
        Diagnosis dPoisoned = wb.diagnosis.diagnose(poisoned.id());
        assertEquals("poisoned", dPoisoned.record().decision(), dPoisoned.signals().toString());
        assertTrue(dPoisoned.signals().stream().filter(s -> s.isFired()).count() >= 2);
        assertEquals("car", dPoisoned.record().clusterLabel());

        worker.labelBlurAs(car, "car");
        Diagnosis dClean = wb.diagnosis.diagnose(car);
        assertNotEquals("poisoned", dClean.record().decision(), dClean.record().reason());

        RestorationOutcome r = wb.restoration.restore(poisoned.id(), "Median 5x5", List.of(FilterStep.median(5)));
        assertTrue(r.recovered());
        assertEquals("car", r.expectedLabel());
        ImageRecord restored = wb.images.findById(r.restoredImageId()).orElseThrow();
        assertEquals("restored", restored.imageType());
        assertEquals(poisoned.id(), restored.parentId());
        assertEquals(1, wb.filterRuns.findOperations(r.filterRunId()).size());
        assertTrue(r.metrics().has("ssim_to_clean"));

        List<Long> chain = wb.images.findAncestry(restored.id()).stream().map(ImageRecord::id).toList();
        assertEquals(List.of(restored.id(), poisoned.id(), clean.id(), car), chain);
        assertEquals("restored", wb.images.findSummary(restored.id()).orElseThrow().status());

        // A second attack on the same source reuses the identical 640x640 clean copy.
        AttackOutcome b = wb.attack.attack(car, "horse", "fgsm", 4, 1, 1, 0.5, null);
        assertNull(worker.lastAttack.reference(), "no reference: label-only attack");
        assertEquals(a.cleanImageId(), b.cleanImageId());
    }

    @Test
    void retrievalRanksNearDuplicatesFirst() throws Exception {
        long a = wb.library.importImage(photo("a.png", new Scalar(40, 90, 160), new Scalar(20, 20, 200))).image().id();
        long b = wb.library.importImage(photo("b.png", new Scalar(42, 92, 158), new Scalar(22, 20, 198))).image().id();
        wb.library.importImage(photo("c.png", new Scalar(200, 200, 30), new Scalar(10, 160, 10)));
        List<Hit> hits = wb.retrieval.queryByImage(a, 5);
        assertEquals(2, hits.size(), "the query image itself is excluded");
        assertEquals(b, hits.get(0).image().id());
        assertTrue(hits.get(0).similarity() > hits.get(1).similarity());
        assertEquals(3, wb.retrieval.queryByLabel("car", false).size());
    }

    @Test
    void bilateralD9IsTheDefaultRestorationPreset() {
        var first = RestorationService.PRESETS.entrySet().iterator().next();
        assertTrue(first.getKey().startsWith("Bilateral d9"), first.getKey());
        assertEquals(List.of(FilterStep.bilateral(9, 75, 75)), first.getValue());
        assertTrue(RestorationService.PRESETS.containsValue(List.of(FilterStep.median(5))), "median 5x5 is still offered");
    }
}
