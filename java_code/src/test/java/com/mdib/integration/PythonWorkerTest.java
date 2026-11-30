package com.mdib.integration;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.io.IOException;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.*;

class PythonWorkerTest {

    @Test
    void detectWithMissingImageReturnsWorkerError() {

        // Maven runs from java_code, so the repository root is its parent.
        Path projectRoot = Path.of("..").toAbsolutePath().normalize();

        PythonWorker worker = new PythonWorker(projectRoot);

        Path missingImage = projectRoot.resolve(
                "this-image-does-not-exist.jpg"
        );

        IOException exception = assertThrows(
                IOException.class,
                () -> worker.detect(missingImage)
        );

        assertTrue(
                exception.getMessage().contains("Python worker failed"),
                "Expected the Python worker to report a failure."
        );
    }
    @TempDir
    Path tempProject;

    @Test
    void detectSuccessfullyReadsPythonJsonOutput() throws Exception {

        Path python = tempProject.resolve(
                "python_code/.venv/bin/python"
        );

        Files.createDirectories(python.getParent());

        String fakePython = """
            #!/bin/sh
            echo '{"success":true,"model":"test-model","detections":[],"error":null}'
            echo 'Test diagnostic output' >&2
            """;

        Files.writeString(python, fakePython);

        Files.setPosixFilePermissions(
                python,
                PosixFilePermissions.fromString("rwxr-xr-x")
        );

        PythonWorker worker = new PythonWorker(tempProject);

        JsonNode result = worker.detect(
                tempProject.resolve("test-image.jpg")
        );

        assertTrue(result.path("success").asBoolean());
        assertEquals("test-model", result.path("model").asText());
        assertTrue(result.path("detections").isArray());
    }

    @Test
    void detectRealImageReturnsCarDetection() throws Exception {

        Path projectRoot = Path.of("..")
                .toAbsolutePath()
                .normalize();

        PythonWorker worker = new PythonWorker(projectRoot);

        JsonNode result = worker.detect(
                Path.of("docs/attack_examples/car.jpg")
        );

        assertTrue(result.path("success").asBoolean());
        assertTrue(result.path("detections").isArray());
        assertFalse(result.path("detections").isEmpty());

        assertEquals(
                "car",
                result.path("detections").get(0).path("label").asText()
        );
    }

    @Test
    void attackRealImageReturnsSuccessfulTargetedAttack() throws Exception {

        Path projectRoot = Path.of("..")
                .toAbsolutePath()
                .normalize();

        PythonWorker worker = new PythonWorker(projectRoot);

        JsonNode result = worker.attack(
                Path.of("docs/attack_examples/car.jpg"),
                "potted plant",
                Path.of("attack_output"),
                4
        );

        assertTrue(result.path("success").asBoolean());
        assertEquals("pgd_targeted", result.path("attack").asText());
        assertEquals("potted plant", result.path("target_label").asText());
        assertTrue(result.path("attack_success").asBoolean());
        assertTrue(result.path("linf").asDouble() <= 4);
        assertTrue(result.path("images").isObject());
    }

    @Test
    void labelsReturnsTheDetectorClassNames() throws Exception {
        PythonWorker worker = new PythonWorker(Path.of("..").toAbsolutePath().normalize());
        java.util.List<String> labels = worker.labels();
        org.junit.jupiter.api.Assertions.assertEquals(80, labels.size(), "YOLOv8n is trained on the 80 COCO classes");
        org.junit.jupiter.api.Assertions.assertTrue(labels.contains("potted plant"));
        org.junit.jupiter.api.Assertions.assertTrue(labels.contains("car"));
    }
}