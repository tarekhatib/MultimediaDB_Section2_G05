package com.mdib.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.mdib.database.AttackRepository;
import com.mdib.database.DatabaseManager;
import com.mdib.database.ImageRepository;
import com.mdib.database.ImageRepository.ImageRecord;
import com.mdib.integration.MlWorker;
import com.mdib.integration.MlWorker.AttackRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Step 3.b (poison a clean image). Runs Ayoub's targeted attack through the worker and stores
 * the full lineage: {@code source -> resized (worker's 640x640 clean) -> poisoned}, the
 * poisoned image's detections, and one {@code attacks} row with every parameter and metric.
 * The reference image the user selected is recorded as {@code reference_image_id} and passed
 * to the worker as the target guide: its target object's YOLOv8n features become part of the
 * attack loss (docs/decisions.md, D1).
 */
public class AttackService {

    public static final String MODEL_FALLBACK = "yolov8n.pt";

    public record AttackOutcome(long attackId, long sourceImageId, long cleanImageId, long poisonedImageId,
                                Path differenceImage, JsonNode result) {
        public boolean attackSucceeded() {
            return result.path("attack_success").asBoolean(false);
        }
    }

    private final AppPaths paths;
    private final DatabaseManager db;
    private final ImageRepository images;
    private final AttackRepository attacks;
    private final LibraryService library;
    private final MlWorker worker;

    public AttackService(AppPaths paths, DatabaseManager db, ImageRepository images, AttackRepository attacks,
                         LibraryService library, MlWorker worker) {
        this.paths = paths;
        this.db = db;
        this.images = images;
        this.attacks = attacks;
        this.library = library;
        this.worker = worker;
    }

    public AttackOutcome attack(long sourceImageId, String target, String method, int epsilon, int steps, int seed,
                                double threshold, Long referenceImageId)
            throws IOException, InterruptedException, SQLException {
        ImageRecord source = images.findById(sourceImageId)
                .orElseThrow(() -> new SQLException("No image with id " + sourceImageId));
        if ("poisoned".equals(source.imageType())) {
            throw new IllegalArgumentException("Image #" + sourceImageId + " is already poisoned; attack a clean image.");
        }
        Path reference = null;
        if (referenceImageId != null) {
            ImageRecord ref = images.findById(referenceImageId).orElseThrow(
                    () -> new IllegalArgumentException("Reference image #" + referenceImageId + " does not exist"));
            if ("poisoned".equals(ref.imageType())) {
                throw new IllegalArgumentException("Reference image #" + referenceImageId
                        + " is poisoned; choose a clean image that shows the target.");
            }
            reference = paths.resolve(ref.filePath());
        }
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path outDir = paths.attacksDir().resolve(stamp + "_img" + sourceImageId);
        Files.createDirectories(outDir);

        AttackRequest request = new AttackRequest(paths.resolve(source.filePath()), target.trim(), outDir, method,
                epsilon, steps, seed, threshold, reference);
        JsonNode result = worker.attack(request);

        JsonNode imgs = result.path("images");
        Path clean = paths.resolve(imgs.path("clean").asText());
        Path poisoned = paths.resolve(imgs.path("poisoned").asText());
        Path diff = paths.resolve(imgs.path("difference").asText());
        for (Path p : new Path[] {clean, poisoned}) {
            if (!Files.isRegularFile(p)) {
                throw new IOException("Worker reported an output that does not exist: " + p);
            }
        }
        String model = result.path("model").asText(MODEL_FALLBACK);
        String label = target.trim();

        long[] ids = db.inTransaction(() -> {
            long cleanId = reuseOrRegisterClean(clean, sourceImageId, source.sourceName());
            long poisonedId = library.registerDerived(poisoned, "poisoned", cleanId, source.sourceName());
            library.storeDetections(poisonedId, model, result.path("detections_after"));
            long attackId = attacks.insert(sourceImageId, poisonedId, referenceImageId,
                    result.path("attack").asText(method + "_targeted"), label,
                    result.path("eps").asDouble(epsilon), result.path("seed").asInt(seed), result.toString());
            return new long[] {attackId, cleanId, poisonedId};
        });

        // Index the new versions so they take part in retrieval and diagnosis.
        if (Detections.topRecordMissing(library, ids[1])) {
            library.detect(ids[1]);
        }
        library.describe(ids[1]);
        library.describe(ids[2]);
        return new AttackOutcome(ids[0], sourceImageId, ids[1], ids[2], diff, result);
    }

    /** The worker writes one clean 640x640 copy per run; identical content is stored once. */
    private long reuseOrRegisterClean(Path clean, long sourceImageId, String sourceName)
            throws IOException, SQLException {
        String checksum = Checksums.sha256(clean);
        for (ImageRecord child : images.findChildren(sourceImageId)) {
            if ("resized".equals(child.imageType()) && checksum.equals(child.checksum())) {
                return child.id();   // same bytes as an earlier run: reuse that record as parent
            }
        }
        return library.registerDerived(clean, "resized", sourceImageId, sourceName);
    }
}
