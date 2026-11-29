package com.mdib.service;

import com.mdib.cbir.HsvHistogramExtractor;
import com.mdib.database.AttackRepository;
import com.mdib.database.DatabaseInitializer;
import com.mdib.database.DatabaseManager;
import com.mdib.database.DescriptorRepository;
import com.mdib.database.DetectionRepository;
import com.mdib.database.DiagnosisRepository;
import com.mdib.database.FilterRunRepository;
import com.mdib.database.ImageRepository;
import com.mdib.diagnosis.DiagnosisRule;
import com.mdib.diagnosis.DiagnosisService;
import com.mdib.integration.MlWorker;
import com.mdib.integration.PythonWorker;
import com.mdib.processing.OpenCvSupport;

import java.io.IOException;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Wires repositories, the ML worker and the services together. The UI talks only to this
 * class and the services it exposes, never to SQL or ProcessBuilder directly.
 */
public final class Workbench {

    public record Stats(int images, int originals, int detections, int attacks, int filterRuns, int recovered,
                        int diagnoses, int flagged, int descriptors) {
    }

    public record EnvironmentCheck(String name, boolean ok, String detail) {
    }

    private final AppPaths paths;
    private final DatabaseManager db;
    private final MlWorker worker;
    private final String workerProblem;

    public final ImageRepository images;
    public final DetectionRepository detections;
    public final AttackRepository attacks;
    public final FilterRunRepository filterRuns;
    public final DescriptorRepository descriptors;
    public final DiagnosisRepository diagnoses;

    public final LibraryService library;
    public final RetrievalService retrieval;
    public final DiagnosisService diagnosis;
    public final AttackService attack;
    public final RestorationService restoration;

    private List<String> cachedLabels;

    public Workbench(AppPaths paths, DatabaseManager db, MlWorker worker, String workerProblem) throws SQLException {
        this.paths = paths;
        this.db = db;
        this.worker = worker;
        this.workerProblem = workerProblem;
        new DatabaseInitializer(db).initialize();

        images = new ImageRepository(db);
        detections = new DetectionRepository(db);
        attacks = new AttackRepository(db);
        filterRuns = new FilterRunRepository(db);
        descriptors = new DescriptorRepository(db);
        diagnoses = new DiagnosisRepository(db);

        HsvHistogramExtractor extractor = new HsvHistogramExtractor();
        library = new LibraryService(paths, db, images, detections, descriptors, worker, extractor);
        retrieval = new RetrievalService(paths, images, descriptors, extractor);
        diagnosis = new DiagnosisService(paths, images, detections, diagnoses, retrieval, library, worker,
                DiagnosisRule.Thresholds.defaults());
        attack = new AttackService(paths, db, images, attacks, library, worker);
        restoration = new RestorationService(paths, db, images, filterRuns, diagnoses, library, worker);
    }

    /** Opens the application's database under the discovered project root with the real Python worker. */
    public static Workbench open() throws SQLException, IOException {
        AppPaths paths = AppPaths.discover();
        paths.createDirectories();
        MlWorker worker;
        String problem = null;
        try {
            worker = new PythonWorker(paths.root());
        } catch (IllegalStateException e) {
            problem = e.getMessage();
            worker = new UnavailableWorker(problem);
        }
        return new Workbench(paths, new DatabaseManager(paths.database()), worker, problem);
    }

    public AppPaths paths() {
        return paths;
    }

    public DatabaseManager database() {
        return db;
    }

    public MlWorker worker() {
        return worker;
    }

    public boolean workerAvailable() {
        return workerProblem == null;
    }

    public Stats stats() throws SQLException {
        int originals = (int) images.findAll().stream().filter(i -> "original".equals(i.imageType())).count();
        return new Stats(images.count(), originals, detections.count(), attacks.count(), filterRuns.count(),
                filterRuns.countRecovered(), diagnoses.count(), diagnoses.countLatestWithDecision("poisoned"),
                descriptors.count());
    }

    /** Detector class names (valid attack targets), asked from the worker once and cached. */
    public synchronized List<String> labels() throws IOException, InterruptedException {
        if (cachedLabels == null) {
            cachedLabels = List.copyOf(worker.labels());
        }
        return cachedLabels;
    }

    /** Checks for the Settings screen; never throws. */
    public List<EnvironmentCheck> environment() {
        List<EnvironmentCheck> checks = new ArrayList<>();
        checks.add(new EnvironmentCheck("Project root", Files.isRegularFile(paths.root().resolve("python_code/worker.py")),
                paths.root().toString()));
        checks.add(new EnvironmentCheck("Java runtime", true,
                System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")"));
        try {
            checks.add(new EnvironmentCheck("OpenCV (Java)", true, OpenCvSupport.version()));
        } catch (Throwable t) {
            checks.add(new EnvironmentCheck("OpenCV (Java)", false, t.getMessage()));
        }
        checks.add(new EnvironmentCheck("SQLite database", Files.exists(paths.database()), paths.database().toString()));
        if (worker instanceof PythonWorker pw) {
            checks.add(new EnvironmentCheck("Python virtual environment", true, pw.getPythonExecutable()));
        } else {
            checks.add(new EnvironmentCheck("Python virtual environment", false, workerProblem));
        }
        boolean weights = Files.isRegularFile(paths.root().resolve("yolov8n.pt"));
        checks.add(new EnvironmentCheck("YOLOv8n weights", weights,
                weights ? "yolov8n.pt present" : "yolov8n.pt is downloaded automatically on the first detection"));
        return checks;
    }

    /** Stand-in when the Python environment is missing: every call explains how to fix it. */
    static final class UnavailableWorker implements MlWorker {
        private final String problem;

        UnavailableWorker(String problem) {
            this.problem = problem;
        }

        private IOException error() {
            return new IOException(problem + ". Create it with: python3.11 -m venv python_code/.venv && "
                    + "python_code/.venv/bin/pip install -r python_code/requirements.txt");
        }

        @Override
        public com.fasterxml.jackson.databind.JsonNode detect(java.nio.file.Path imagePath) throws IOException {
            throw error();
        }

        @Override
        public com.fasterxml.jackson.databind.JsonNode attack(AttackRequest request) throws IOException {
            throw error();
        }

        @Override
        public List<String> labels() throws IOException {
            throw error();
        }
    }
}
