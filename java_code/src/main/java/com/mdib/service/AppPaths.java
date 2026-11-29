package com.mdib.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Where everything lives. All stored paths are relative to the project root (the folder
 * holding {@code python_code/worker.py}) and use forward slashes, so a database built on
 * macOS opens on Windows and vice versa.
 *
 * <pre>
 * data/mdib.db        SQLite metadata
 * data/library/       imported originals (immutable copies)
 * data/attacks/       worker outputs: clean 640x640 parent, poisoned image, difference map
 * data/restored/      restoration outputs
 * data/work/          temporary files for diagnosis (blurred copies)
 * </pre>
 */
public final class AppPaths {

    private final Path root;

    public AppPaths(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    /**
     * Finds the project root: the {@code mdib.root} system property if set, otherwise the
     * first folder at or above the working directory that contains {@code python_code/worker.py}.
     */
    public static AppPaths discover() {
        String override = System.getProperty("mdib.root");
        if (override != null && !override.isBlank()) {
            return new AppPaths(Path.of(override));
        }
        Path dir = Path.of("").toAbsolutePath();
        for (Path p = dir; p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("python_code").resolve("worker.py"))) {
                return new AppPaths(p);
            }
        }
        return new AppPaths(dir);
    }

    public Path root() {
        return root;
    }

    public Path dataDir() {
        return root.resolve("data");
    }

    public Path database() {
        return dataDir().resolve("mdib.db");
    }

    public Path libraryDir() {
        return dataDir().resolve("library");
    }

    public Path attacksDir() {
        return dataDir().resolve("attacks");
    }

    public Path restoredDir() {
        return dataDir().resolve("restored");
    }

    public Path workDir() {
        return dataDir().resolve("work");
    }

    public void createDirectories() throws IOException {
        for (Path p : new Path[] {libraryDir(), attacksDir(), restoredDir(), workDir()}) {
            Files.createDirectories(p);
        }
    }

    /** Absolute file for a stored relative path. */
    public Path resolve(String storedPath) {
        return root.resolve(storedPath).normalize();
    }

    /** Stored form of a file inside the project: relative, forward slashes. */
    public String relativize(Path file) {
        Path abs = file.toAbsolutePath().normalize();
        if (!abs.startsWith(root)) {
            throw new IllegalArgumentException("File is outside the project folder: " + file);
        }
        return root.relativize(abs).toString().replace('\\', '/');
    }

    public boolean isInside(Path file) {
        return file.toAbsolutePath().normalize().startsWith(root);
    }
}
