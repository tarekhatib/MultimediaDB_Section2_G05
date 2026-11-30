# MultimediaDB_Section2_G05: MDIB

**Adversarial Image Poisoning, Defensive Restoration & Multimedia Indexing**:
Multimedia Databases & Image Processing, Section 2, Group 05
(Tarek, Ayoub and Shokor).

A Java 21 / JavaFX desktop application that:

1. **ingests** images into a managed library, runs YOLOv8n object detection and indexes an HSV
   colour histogram for content-based retrieval;
2. **diagnoses** whether an image is adversarially poisoned from three signals (CBIR cluster vs
   detector, stability under blur, high-frequency energy);
3. **poisons** a clean image with a bounded, targeted PGD/FGSM attack toward a label you choose,
   guided by a reference image found by text search (its object features are part of the loss);
4. **restores** a poisoned image with an OpenCV filter chain and checks that the original label
   comes back;
5. keeps every version, detection, attack, filter step and diagnosis in **SQLite** with its
   lineage, and lets you browse, audit and search it.

![Overview](docs/screenshots/12_overview_latest_attack.png)

## Repository layout
| Path | What |
|---|---|
| `java_code/` | Maven project, the application (`com.mdib.*`) and its tests |
| `python_code/` | `worker.py` (detect / attack / labels), YOLO detector, attacks, tests |
| `images/` | Submission set in the instructor's naming format: 5 originals, 7 attacked, 7 repaired PNGs, no boxes drawn (see [Submission images](#submission-images)) |
| `docs/attack_examples/` | Earlier example set (source JPGs, poisoned PNGs, worker JSONs, difference maps), [`ATTACKS.md`](docs/attack_examples/ATTACKS.md) |
| `scripts/` | `build_submission_images.py`, `generate_attack_examples.sh`, `verify_attack_examples.py` |
| `docs/` | architecture, schema, integration, diagnosis, CBIR, restoration, screenshots, team audit |
| `data/` | created at runtime: `mdib.db` + copied/generated images (git-ignored) |

## Prerequisites
| | Version | Notes |
|---|---|---|
| JDK | 21 | Temurin/Oracle/Zulu. Maven itself is not needed: use the wrapper `mvnw` |
| Python | 3.11 | for the worker venv |
| Disk / network | ~2 GB, one-time | PyTorch + Ultralytics wheels; `yolov8n.pt` (~6 MB) downloads on first detection |

JavaFX 21, OpenCV 4.9 (openpnp, bundles native libraries for macOS/Windows/Linux), SQLite JDBC,
Jackson and JUnit 5 come from Maven Central on the first build. No GPU is needed.

## Setup

### macOS
```bash
git clone https://github.com/tarekhatib/MultimediaDB_Section2_G05.git
cd MultimediaDB_Section2_G05
python3.11 -m venv python_code/.venv
python_code/.venv/bin/pip install -r python_code/requirements.txt
```
If `java -version` is not 21: `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`.

### Windows (PowerShell)
```powershell
git clone https://github.com/tarekhatib/MultimediaDB_Section2_G05.git
cd MultimediaDB_Section2_G05
py -3.11 -m venv python_code\.venv
python_code\.venv\Scripts\pip install -r python_code\requirements.txt
```
Set `JAVA_HOME` to the JDK 21 folder if several JDKs are installed.

The application finds the venv itself (`python_code/.venv/bin/python` or
`python_code\.venv\Scripts\python.exe`). **Settings** in the app shows a check for each prerequisite.

## Run

### GUI
```bash
cd java_code
./mvnw javafx:run          # Windows: .\mvnw.cmd javafx:run
```
Suggested first session:
1. **Ingest**: *Import images*, select the five originals in `images/` (`car_0.86.png`, `bicycle_0.93.png`, `bus_0.88.png`, `dog_0.93.png`,
   `motorcycle_0.87.png`).
2. **Poison** (3b): pick the car, type the target `bus`, *Search references*, choose the bus photo
   as the target guide, ε = 4, *Run attack*. The clean, poisoned and ×20 difference images appear with PSNR/SSIM.
3. **Diagnose** (2): pick the new poisoned image, *Run diagnosis*: 3 of 3 signals fire, decision
   *poisoned*. Do the same on the original car: *clean*.
4. **Restore** (3a): pick the poisoned image, keep the default *Bilateral d9*, *Run restoration*,
   and read the label after. A label-only attack comes back to *car*; the reference-guided one
   resisted bilateral d9 in our run and needs *Median 5x5 (conservative)*. The filter log and metrics
   are stored either way.
5. **Audit** (4) and **Visual search**: read every record; query by example image or by label.
   The filmstrip at the bottom always shows the lineage of the selected image.

Press **F12** anywhere to save a screenshot of the window to `docs/screenshots/`.

### Command line (same services, no GUI)
```bash
cd java_code
./mvnw -q exec:java -Dexec.mainClass=com.mdib.app.Cli -Dexec.args="import ../images/car_0.86.png"
./mvnw -q exec:java -Dexec.mainClass=com.mdib.app.Cli -Dexec.args="attack 1 'potted plant' pgd 4 50 0"
./mvnw -q exec:java -Dexec.mainClass=com.mdib.app.Cli -Dexec.args="diagnose 3"
./mvnw -q exec:java -Dexec.mainClass=com.mdib.app.Cli -Dexec.args="restore 3 0"
./mvnw -q exec:java -Dexec.mainClass=com.mdib.app.Cli -Dexec.args="lineage 3"
```
Commands: `import <files…>`, `list`, `diagnose <id>`, `search-text <label>`,
`search-image <id> [k]`, `attack <id> <target> [method eps steps seed refId]`,
`restore <id> [presetIndex]`, `lineage <id>`.

### Screenshot tour
`MDIB_TOUR=1 ./mvnw javafx:run` drives the GUI through every page on the current database and
writes the 12 screenshots in [`docs/screenshots/`](docs/screenshots/README.md) at 1440×900.

### Python worker alone
```bash
python_code/.venv/bin/python python_code/worker.py detect --input docs/attack_examples/car.jpg
python_code/.venv/bin/python python_code/worker.py attack --input docs/attack_examples/car.jpg --target "potted plant" --out-dir attack_output --epsilon 4
```
`scripts/generate_attack_examples.sh` regenerates the five examples in `images/`;
`scripts/verify_attack_examples.py` re-detects them and checks the ε bound.

## Submission images

`images/` holds only the instructor-format PNGs. No boxes or labels are drawn on any image. Every accuracy in a
file name is YOLOv8n's top-1 confidence, measured again on that exact file and rounded to two decimals
(so 0.9989 shows as 1.00); multi-word labels use hyphens. Attacked and repaired images are 640×640, the
resolution the attack works at; originals are the full-resolution photos saved losslessly as PNG.
All rows come from the app's own database records (attack and filter-run ids in
[`docs/attack_examples/images_manifest.json`](docs/attack_examples/images_manifest.json)) and are rebuilt with
`scripts/build_submission_images.py`.

| Attacked | Attack | ε | PSNR / SSIM | Repaired | Recovered |
|---|---|---|---|---|---|
| `car_0.86_to_potted-plant_1.00_yolov8n_pgd.png` | pgd_targeted | 4 | 40.02 / 0.9765 | `car_potted-plant_car_0.88_bilateral-d9.png` (Bilateral d9 (default, keeps detail)) | yes |
| `dog_0.93_to_teddy-bear_1.00_yolov8n_pgd.png` | pgd_targeted | 4 | 40.12 / 0.9605 | `dog_teddy-bear_dog_0.87_bilateral-d9.png` (Bilateral d9 (default, keeps detail)) | yes |
| `bicycle_0.93_to_umbrella_1.00_yolov8n_pgd.png` | pgd_targeted | 2 | 43.81 / 0.9895 | `bicycle_umbrella_bicycle_0.85_bilateral-d9.png` (Bilateral d9 (default, keeps detail)) | yes |
| `bus_0.88_to_train_1.00_yolov8n_pgd.png` | pgd_targeted | 8 | 34.29 / 0.9453 | `bus_train_bus_0.91_bilateral-d9.png` (Bilateral d9 (default, keeps detail)) | yes |
| `motorcycle_0.87_to_horse_1.00_yolov8n_pgd.png` | pgd_targeted | 3 | 40.92 / 0.9855 | `motorcycle_horse_motorcycle_0.85_bilateral-d9.png` (Bilateral d9 (default, keeps detail)) | yes |
| `car_0.86_to_bus_1.00_yolov8n_pgd-guided.png` | pgd_targeted_reference_guided | 4 | 39.83 / 0.9759 | `car_bus_car_0.52_median-5x5.png` (Median 5x5 (conservative)) | yes |
| `bus_0.88_to_truck_0.62_yolov8n_fgsm.png` | fgsm_targeted | 4 | 36.12 / 0.9624 | `bus_truck_truck_0.79_bilateral-d9.png` (Bilateral d9 (default, keeps detail)) | **no** |

The FGSM row is kept on purpose: the one-step attack turns the bus into a truck (0.62), and none of the
app's smoothing filters brings it back (bilateral d9, median 5×5, Gaussian 7×7, median 3×3 and JPEG q50 all
still give truck). The reference-guided PGD attack resists bilateral d9 and is repaired by median 5×5.

## Tests
```bash
cd java_code && ./mvnw test                                   # 45 JUnit tests
cd python_code && .venv/bin/python -m unittest test_worker -v # 6 tests
```
The Java suite covers the repositories and migration, the diagnosis rule, the
import → attack → diagnose → restore workflow (with a scripted fake worker), CBIR, restoration and
the real Python worker.

## Documentation
- [Architecture](docs/architecture.md): packages, workflows, threading, ownership
- [Database schema](docs/database-schema.md): tables, derived status, indexes, migration
- [Java–Python contract](docs/python-java-integration.md): commands and JSON fields
- [Diagnosis](docs/diagnosis.md): the three-signal rule and its measured evaluation
- [CBIR descriptor](docs/cbir-descriptor.md) and [restoration](docs/restoration.md) (Shokor)
- [Attack examples](docs/attack_examples/ATTACKS.md) and the [Python worker README](python_code/README.md) (Ayoub)
- [Screenshots](docs/screenshots/README.md)
- [Presentation](docs/deliverables/presentation/mdib_presentation.pptx) (speaker notes in the notes pane) and the [report](report.pdf)

## Troubleshooting
| Symptom | Fix |
|---|---|
| Settings shows *Python worker: missing* | Create the venv under `python_code/.venv` as above; the app looks only there |
| `invalid target release: 21` / wrong Java | Point `JAVA_HOME` to JDK 21 (`/usr/libexec/java_home -V` lists them on macOS) |
| First detection takes a while or fails offline | Ultralytics downloads `yolov8n.pt` once; run any detect with network, or copy the file into the project root |
| `Python worker timed out after 5 minutes` | First attack on a slow CPU: lower *steps*, or run once from the terminal to warm the caches |
| `UnsatisfiedLinkError` for OpenCV | Use a 64-bit JDK 21; the openpnp jar loads its bundled native library on first use (`OpenCvSupport`) |
| Need a clean start | Close the app and move the `data/` folder away; it is recreated on start |
| Paths with spaces (iCloud, OneDrive) | Supported: every path is passed as a separate process argument |

## Academic integrity and AI assistance
Parts of the Java application, GUI, tests and documentation were written with the help of an AI
coding assistant (Claude Code) under Tarek's direction and review; see the
*AI assistance* paragraph of [`report.pdf`](report.pdf). Algorithms owned by Ayoub
(worker, attacks) and Shokor (CBIR, restoration) are their own work and are used unchanged.
