package com.mdib.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.mdib.cbir.HsvHistogram;
import com.mdib.cbir.HsvHistogramExtractor;
import com.mdib.database.DatabaseManager;
import com.mdib.database.DescriptorRepository;
import com.mdib.database.DetectionRepository;
import com.mdib.database.DetectionRepository.Detection;
import com.mdib.database.ImageRepository;
import com.mdib.database.ImageRepository.ImageRecord;
import com.mdib.integration.MlWorker;
import com.mdib.processing.OpenCvSupport;
import org.opencv.core.Mat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Step 1 of the tool workflow (Ingest): validate, copy into managed storage, record, run the
 * detector and index the CBIR descriptor. Also registers images produced by attacks and
 * restorations so that every version goes through the same analysis.
 */
public class LibraryService {

    public static final Set<String> SUPPORTED_EXTENSIONS = Set.of("jpg", "jpeg", "png", "bmp", "tif", "tiff", "webp");

    public record ImportResult(ImageRecord image, boolean alreadyPresent, int detections) {
    }

    private final AppPaths paths;
    private final DatabaseManager db;
    private final ImageRepository images;
    private final DetectionRepository detections;
    private final DescriptorRepository descriptors;
    private final MlWorker worker;
    private final HsvHistogramExtractor extractor;

    public LibraryService(AppPaths paths, DatabaseManager db, ImageRepository images, DetectionRepository detections,
                          DescriptorRepository descriptors, MlWorker worker, HsvHistogramExtractor extractor) {
        this.paths = paths;
        this.db = db;
        this.images = images;
        this.detections = detections;
        this.descriptors = descriptors;
        this.worker = worker;
        this.extractor = extractor;
    }

    /**
     * Imports one file as an original. The same content (by SHA-256) is not imported twice;
     * the existing record is returned instead. The source file is never modified.
     */
    public ImportResult importImage(Path file) throws IOException, InterruptedException, SQLException {
        if (!Files.isRegularFile(file)) {
            throw new IOException("Not a file: " + file);
        }
        String name = file.getFileName().toString();
        String ext = extension(name);
        if (!SUPPORTED_EXTENSIONS.contains(ext)) {
            throw new IOException("Unsupported image type ." + ext + " (use " + SUPPORTED_EXTENSIONS + ")");
        }
        Mat probe = OpenCvSupport.readBgr(file);   // throws if the file is not a decodable image
        probe.release();

        String checksum = Checksums.sha256(file);
        var existing = images.findByChecksum(checksum, "original");
        if (existing.isPresent()) {
            return new ImportResult(existing.get(), true, detections.findByImage(existing.get().id()).size());
        }

        Files.createDirectories(paths.libraryDir());
        Path target = paths.libraryDir().resolve(checksum.substring(0, 10) + "_" + safeName(name));
        if (!Files.exists(target)) {
            Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES);
        }
        long id = images.insert(paths.relativize(target), "original", null, name, checksum);
        int found = analyse(id);
        return new ImportResult(images.findById(id).orElseThrow(), false, found);
    }

    /** Runs the detector and indexes the descriptor; returns the number of objects found. */
    public int analyse(long imageId) throws IOException, InterruptedException, SQLException {
        int found = detect(imageId);
        describe(imageId);
        return found;
    }

    /** Runs the worker's detector on the stored file and replaces this model's detections. */
    public int detect(long imageId) throws IOException, InterruptedException, SQLException {
        ImageRecord image = require(imageId);
        JsonNode result = worker.detect(paths.resolve(image.filePath()));
        List<Detection> rows = Detections.parse(result.path("detections"));
        detections.replaceRun(imageId, result.path("model").asText("unknown"), rows);
        return rows.size();
    }

    /** Stores worker detections that were already computed (e.g. {@code detections_after}). */
    public void storeDetections(long imageId, String model, JsonNode detectionArray) throws SQLException {
        detections.replaceRun(imageId, model, Detections.parse(detectionArray));
    }

    /** Computes and stores Shokor's HSV histogram (8x4x4, L1) for the image. */
    public HsvHistogram describe(long imageId) throws IOException, SQLException {
        ImageRecord image = require(imageId);
        HsvHistogram h = extractor.extract(paths.resolve(image.filePath()));
        descriptors.save(imageId, h.type(), configurationJson(h), h.toJsonArray());
        return h;
    }

    /** Registers a file produced by the application (it must already be inside the project). */
    public long registerDerived(Path file, String imageType, Long parentId, String sourceName)
            throws IOException, SQLException {
        String stored = paths.relativize(file);
        var existing = images.findByFilePath(stored);
        if (existing.isPresent()) {
            return existing.get().id();
        }
        return images.insert(stored, imageType, parentId, sourceName, Checksums.sha256(file));
    }

    public static String configurationJson(HsvHistogram h) {
        return String.format(Locale.ROOT,
                "{\"color_space\":\"HSV\",\"h_bins\":%d,\"s_bins\":%d,\"v_bins\":%d,"
                        + "\"normalisation\":\"L1\",\"layout\":\"h-major\",\"opencv_ranges\":\"H[0,180) S[0,256) V[0,256)\"}",
                h.hBins(), h.sBins(), h.vBins());
    }

    public List<com.mdib.database.DetectionRepository.DetectionRecord> detectionsOf(long imageId) throws SQLException {
        return detections.findByImage(imageId);
    }

    public DatabaseManager database() {
        return db;
    }

    private ImageRecord require(long id) throws SQLException {
        return images.findById(id).orElseThrow(() -> new SQLException("No image with id " + id));
    }

    static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static String safeName(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }
}
