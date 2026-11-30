package com.mdib.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Runs {@code python_code/worker.py} with ProcessBuilder and parses its JSON stdout. */
public class PythonWorker implements MlWorker {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long TIMEOUT_MINUTES = 5;

    private final Path projectRoot;
    private final String pythonExecutable;

    public PythonWorker(Path projectRoot) {
        this.projectRoot = projectRoot.toAbsolutePath().normalize();

        String os = System.getProperty("os.name").toLowerCase();

        Path pythonPath = os.contains("win")
                ? this.projectRoot.resolve("python_code/.venv/Scripts/python.exe")
                : this.projectRoot.resolve("python_code/.venv/bin/python");

        if (!java.nio.file.Files.isExecutable(pythonPath)) {
            throw new IllegalStateException(
                    "Python virtual environment not found: " + pythonPath
            );
        }

        this.pythonExecutable = pythonPath.toString();
    }

    @Override
    public JsonNode detect(Path imagePath)
            throws IOException, InterruptedException {

        List<String> command = new ArrayList<>();

        command.add(pythonExecutable);
        command.add("python_code/worker.py");
        command.add("detect");
        command.add("--input");
        command.add(toRelativePath(imagePath));

        return execute(command);
    }

    public JsonNode attack(
            Path imagePath,
            String target,
            Path outputDirectory,
            int epsilon
    ) throws IOException, InterruptedException {

        List<String> command = new ArrayList<>();

        command.add(pythonExecutable);
        command.add("python_code/worker.py");
        command.add("attack");
        command.add("--input");
        command.add(toRelativePath(imagePath));
        command.add("--target");
        command.add(target);
        command.add("--out-dir");
        command.add(toRelativePath(outputDirectory));
        command.add("--epsilon");
        command.add(String.valueOf(epsilon));

        return execute(command);
    }

    @Override
    public JsonNode attack(AttackRequest request) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(pythonExecutable);
        command.add("python_code/worker.py");
        command.add("attack");
        command.add("--input");
        command.add(toRelativePath(request.input()));
        command.add("--target");
        command.add(request.target());
        command.add("--out-dir");
        command.add(toRelativePath(request.outputDirectory()));
        command.add("--method");
        command.add(request.method());
        command.add("--epsilon");
        command.add(String.valueOf(request.epsilon()));
        command.add("--steps");
        command.add(String.valueOf(request.steps()));
        command.add("--seed");
        command.add(String.valueOf(request.seed()));
        command.add("--threshold");
        command.add(String.valueOf(request.threshold()));
        if (request.reference() != null) {
            command.add("--reference");
            command.add(toRelativePath(request.reference()));
        }
        return execute(command);
    }

    @Override
    public List<String> labels() throws IOException, InterruptedException {
        List<String> command = List.of(pythonExecutable, "python_code/worker.py", "labels");
        JsonNode result = execute(command);
        List<String> labels = new ArrayList<>();
        result.path("labels").forEach(node -> labels.add(node.asText()));
        return labels;
    }

    public Path getProjectRoot() {
        return projectRoot;
    }

    public String getPythonExecutable() {
        return pythonExecutable;
    }

    private JsonNode execute(List<String> command)
            throws IOException, InterruptedException {

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(projectRoot.toFile());
        builder.redirectErrorStream(false);

        Process process = builder.start();

        // Read stdout and stderr concurrently to prevent process deadlocks.
        ExecutorService executor =
                Executors.newVirtualThreadPerTaskExecutor();

        Future<String> stdoutFuture = executor.submit(
                () -> new String(
                        process.getInputStream().readAllBytes(),
                        StandardCharsets.UTF_8
                )
        );

        Future<String> stderrFuture = executor.submit(
                () -> new String(
                        process.getErrorStream().readAllBytes(),
                        StandardCharsets.UTF_8
                )
        );

        try {
            boolean finished = process.waitFor(
                    TIMEOUT_MINUTES,
                    TimeUnit.MINUTES
            );

            if (!finished) {
                process.destroyForcibly();
                process.waitFor();

                throw new IOException(
                        "Python worker timed out after "
                                + TIMEOUT_MINUTES + " minutes."
                );
            }

            String stdout = stdoutFuture.get();
            String stderr = stderrFuture.get();

            int exitCode = process.exitValue();

            JsonNode result;

            try {
                result = MAPPER.readTree(stdout);
            } catch (Exception exception) {
                throw new IOException(
                        "Could not parse Python worker JSON. "
                                + "stdout: " + stdout
                                + " stderr: " + stderr,
                        exception
                );
            }

            if (result == null || !result.isObject()) {
                throw new IOException(
                        "Python worker returned empty or invalid JSON. "
                                + "stderr: " + stderr
                );
            }

            if (exitCode != 0 || !result.path("success").asBoolean()) {
                String error = result.path("error")
                        .asText("Unknown worker error");

                throw new IOException(
                        "Python worker failed (exit " + exitCode + "): "
                                + error
                                + ". stderr: " + stderr
                );
            }

            return result;

        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw exception;

        } catch (ExecutionException exception) {
            process.destroyForcibly();

            throw new IOException(
                    "Failed to read Python worker output.",
                    exception.getCause()
            );

        } finally {
            executor.shutdownNow();
        }
    }

    private String toRelativePath(Path path) {

        Path absolute = path.isAbsolute()
                ? path.normalize()
                : projectRoot.resolve(path).normalize();

        if (!absolute.startsWith(projectRoot)) {
            throw new IllegalArgumentException(
                    "Path must be inside the project directory: " + path
            );
        }

        return projectRoot.relativize(absolute)
                .toString()
                .replace('\\', '/');
    }
}