
package com.mdib.database;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ImageRepositoryTest {

    @TempDir
    Path tempDir;

    @Test
    void insertsAndRetrievesImagesWithParentRelationship() throws Exception {
        DatabaseManager databaseManager =
                new DatabaseManager(tempDir.resolve("mdib-test.db"));

        new DatabaseInitializer(databaseManager).initialize();

        ImageRepository repository = new ImageRepository(databaseManager);

        long originalId = repository.insert(
                "images/car.jpg",
                "original",
                null,
                "car.jpg",
                "original-checksum"
        );

        long poisonedId = repository.insert(
                "attack_output/car_poisoned.png",
                "poisoned",
                originalId,
                "car.jpg",
                "poisoned-checksum"
        );

        var original = repository.findById(originalId);
        var poisoned = repository.findById(poisonedId);

        assertTrue(original.isPresent());
        assertTrue(poisoned.isPresent());

        assertEquals("original", original.get().imageType());
        assertNull(original.get().parentId());

        assertEquals("poisoned", poisoned.get().imageType());
        assertEquals(originalId, poisoned.get().parentId());

        List<ImageRepository.ImageRecord> images = repository.findAll();

        assertEquals(2, images.size());
    }
}