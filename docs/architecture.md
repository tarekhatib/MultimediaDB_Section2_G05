# System architecture

A Java 21 desktop application (JavaFX) for image ingestion, object detection, adversarial
diagnosis, targeted poisoning, defensive restoration and content-based retrieval. Python is used
only as a worker process for the neural network.

```
┌──────────────────────── JavaFX GUI (com.mdib.ui) ────────────────────────┐
│ Overview · 1 Ingest · 2 Diagnose · 3a Restore / 3b Poison · 4 Audit ·    │
│ Visual search · Settings          + lineage filmstrip, status bar         │
└───────────────┬───────────────────────────────────────────────────────────┘
                │ AppContext (background tasks, selection, refresh)
┌───────────────▼────────────── Workbench (com.mdib.service) ───────────────┐
│ LibraryService  AttackService  RestorationService  RetrievalService        │
│ DiagnosisService (com.mdib.diagnosis)                                      │
└──────┬──────────────────┬──────────────────────┬──────────────────────────┘
       │                  │                      │
┌──────▼─────────┐ ┌──────▼──────────────┐ ┌─────▼──────────────────────────┐
│ Repositories   │ │ OpenCV (Java)       │ │ MlWorker → PythonWorker        │
│ com.mdib.      │ │ cbir: HSV histogram │ │ ProcessBuilder → worker.py     │
│ database       │ │ restoration: filters│ │ detect · attack · labels (JSON)│
│ SQLite (JDBC)  │ │ diagnosis: HF energy│ │ YOLOv8n, PGD/FGSM (PyTorch)    │
└──────┬─────────┘ └─────────────────────┘ └────────────────────────────────┘
       │
  data/mdib.db (metadata)      data/library · attacks · restored · work (files)
```

## Packages
| Package | Contents | Owner |
|---|---|---|
| `app` | `Main` (GUI entry, F12 screenshot, tour mode), `Cli` (headless commands), `Tour` (scripted screenshot run) | Tarek |
| `ui`, `ui.views` | `MainWindow`, `AppContext`, `LineageStrip`, `ImagePreview`, `ImagePicker`, one `View` per page, `theme.css` | Tarek |
| `service` | `Workbench` (wiring, stats, environment checks), library/attack/restoration/retrieval services, `AppPaths`, `Checksums` | Tarek |
| `database` | `DatabaseManager`, `DatabaseInitializer` (schema v2 + migration), one repository per table | Tarek |
| `integration` | `MlWorker` interface, `PythonWorker` process client | Tarek |
| `diagnosis` | `DiagnosisService`, `DiagnosisRule`, `Signal`, `HighFrequencyEnergy` | Tarek (rule); HF/blur values interim, see `team-audit.md` |
| `cbir` | `HsvHistogram`, `HsvHistogramExtractor`, `HistogramSimilarity`, `HistogramRetriever`, `HistogramDemo` | Shokor |
| `restoration` | `FilterStep`, `Restorer`, `ImageQuality`, `RecoverySweep` | Shokor |
| `processing` | `OpenCvSupport` (native loading, read/write) | Shokor |
| `python_code` | `worker.py`, `detector.py`, `attack.py`, `test_worker.py` | Ayoub |

## Workflows (Part 3 of the specification)
1. **Ingest** (`LibraryService.importImage`): copy into `data/library/` with a checksum-prefixed name,
   skip duplicates by SHA-256, insert `images` (original), run `detect`, store the HSV descriptor.
2. **Diagnose** (`DiagnosisService.diagnose`): three signals, decision, `diagnoses` row
   (`diagnosis.md`).
3. **If clean → poison** (`AttackService.attack`): search clean images by the target label to pick a
   reference, call `worker attack`, store resized + poisoned images, detections, and the `attacks` row.
4. **If poisoned → restore** (`RestorationService.restore`): run a filter chain with Shokor's
   `Restorer`, save the output under `data/restored/`, re-detect, compare with the clean parent's
   label, store `filter_runs` + ordered `filter_operations`.
5. **Browse and audit**: status filter, lineage filmstrip (root → all descendants), detections with
   boxes, attack/filter/diagnosis logs.
6. **Retrieve**: query by example image (histogram intersection, top k) or by detected label.

Every derived file is a new `images` row pointing to its parent; originals are never modified.

## Threading
JDBC, OpenCV and worker calls never run on the JavaFX thread. `AppContext.run` and `AppContext.load`
execute them on a single background executor and deliver results with `Platform.runLater`; while a
job runs, a busy overlay names it and blocks input, so two jobs never overlap. `Workbench` is shared by GUI and
CLI, so both behave the same.

## Principles
- Java is the substantive application; Python is a replaceable worker behind `MlWorker`.
- SQLite holds metadata; image binaries are files referenced by relative paths (no BLOBs).
- Paths are resolved from the project root, so the same checkout runs on macOS and Windows.
- Everything needed to reproduce a result (seed, ε, steps, filter parameters, model and library
  versions) is persisted as JSON with the record.
