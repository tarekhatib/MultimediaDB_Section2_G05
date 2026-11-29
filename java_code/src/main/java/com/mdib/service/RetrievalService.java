package com.mdib.service;

import com.mdib.cbir.HistogramRetriever;
import com.mdib.cbir.HistogramSimilarity;
import com.mdib.cbir.HsvHistogram;
import com.mdib.cbir.HsvHistogramExtractor;
import com.mdib.database.DescriptorRepository;
import com.mdib.database.DescriptorRepository.DescriptorRecord;
import com.mdib.database.ImageRepository;
import com.mdib.database.ImageRepository.ImageSummary;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CBIR over the indexed collection, built on Shokor's HSV histogram, histogram intersection
 * ranking ({@link HistogramRetriever}) and chi-square distance; plus query-by-text over the
 * stored detection labels.
 */
public class RetrievalService {

    public record Hit(ImageSummary image, double similarity, double chiSquare) {
    }

    private final AppPaths paths;
    private final ImageRepository images;
    private final DescriptorRepository descriptors;
    private final HsvHistogramExtractor extractor;

    public RetrievalService(AppPaths paths, ImageRepository images, DescriptorRepository descriptors,
                            HsvHistogramExtractor extractor) {
        this.paths = paths;
        this.images = images;
        this.descriptors = descriptors;
        this.extractor = extractor;
    }

    /** Query-by-image using a stored record; the query itself is excluded from the results. */
    public List<Hit> queryByImage(long imageId, int limit) throws IOException, SQLException {
        return queryByHistogram(histogramOf(imageId), Set.of(imageId), limit);
    }

    /** Query-by-image with any file (it is not imported). */
    public List<Hit> queryByFile(Path file, int limit) throws IOException, SQLException {
        return queryByHistogram(extractor.extract(file), Set.of(), limit);
    }

    public List<Hit> queryByHistogram(HsvHistogram query, Set<Long> exclude, int limit) throws SQLException {
        Map<Long, HsvHistogram> collection = collection();
        exclude.forEach(collection::remove);
        List<HistogramRetriever.Match> ranked = HistogramRetriever.rank(query, collection, limit);
        Map<Long, ImageSummary> byId = new LinkedHashMap<>();
        for (ImageSummary s : images.findSummaries()) {
            byId.put(s.id(), s);
        }
        List<Hit> hits = new ArrayList<>();
        for (HistogramRetriever.Match m : ranked) {
            ImageSummary s = byId.get(m.imageId());
            if (s != null) {
                hits.add(new Hit(s, m.similarity(), HistogramSimilarity.chiSquare(query, collection.get(m.imageId()))));
            }
        }
        return hits;
    }

    /** Query-by-text over detected labels. */
    public List<ImageSummary> queryByLabel(String label, boolean cleanOnly) throws SQLException {
        if (label == null || label.isBlank()) {
            return List.of();
        }
        return images.findSummariesByLabel(label, cleanOnly);
    }

    /** The stored descriptor of an image, computing and storing it first if missing. */
    public HsvHistogram histogramOf(long imageId) throws IOException, SQLException {
        String type = extractor.descriptorType();
        var stored = descriptors.find(imageId, type);
        if (stored.isPresent()) {
            return decode(stored.get());
        }
        var image = images.findById(imageId).orElseThrow(() -> new SQLException("No image with id " + imageId));
        HsvHistogram h = extractor.extract(paths.resolve(image.filePath()));
        descriptors.save(imageId, h.type(), LibraryService.configurationJson(h), h.toJsonArray());
        return h;
    }

    private Map<Long, HsvHistogram> collection() throws SQLException {
        Map<Long, HsvHistogram> map = new LinkedHashMap<>();
        for (DescriptorRecord r : descriptors.findAllOfType(extractor.descriptorType())) {
            map.put(r.imageId(), decode(r));
        }
        return map;
    }

    private HsvHistogram decode(DescriptorRecord r) {
        return HsvHistogram.fromJsonArray(HsvHistogramExtractor.DEFAULT_H_BINS, HsvHistogramExtractor.DEFAULT_S_BINS,
                HsvHistogramExtractor.DEFAULT_V_BINS, r.featureVector());
    }
}
