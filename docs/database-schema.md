# Database schema

SQLite (`sqlite-jdbc`) stores metadata and relationships only. Image files live on disk under
`data/` and `images.file_path` holds a path **relative to the project root**, with forward slashes,
so a database copied between macOS and Windows still resolves.

- Location: `<project root>/data/mdib.db` (the root is the folder that contains
  `python_code/worker.py`; override with `-Dmdib.root=<path>`). `data/` is git-ignored.
- Created and upgraded by `DatabaseInitializer` on start. `PRAGMA user_version` = **2**.
- Every connection runs `PRAGMA foreign_keys = ON` (`DatabaseManager`).
- All SQL goes through `PreparedStatement` in the repositories under `com.mdib.database`.
- Multi-row workflows (attack, restoration, diagnosis, import) run in one transaction and roll
  back together (`RepositoriesTest.failedTransactionRollsBackEverything`).

## Tables

### images: one row per file, original or derived
| Column | Type | Notes |
|---|---|---|
| id | INTEGER PK AUTOINCREMENT | |
| parent_id | INTEGER NULL → images(id) ON DELETE RESTRICT | lineage self-reference |
| file_path | TEXT NOT NULL UNIQUE | relative path, e.g. `data/library/6cc001d436_car.jpg` (checksum prefix + name) |
| image_type | TEXT NOT NULL CHECK IN ('original','resized','poisoned','restored') | |
| source_name | TEXT | original file name |
| checksum | TEXT | SHA-256 of the file; import de-duplicates on it |
| created_at | TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP | |

`resized` is the 640×640 clean copy the worker attacks. It is stored so the poisoned image has a
pixel-aligned clean parent: original → resized → poisoned → restored.

**Status is derived, not stored**, so it can never disagree with the evidence
(`ImageRepository.STATUS_EXPR`):

| Condition | Status |
|---|---|
| image_type = 'restored' | restored |
| image_type = 'poisoned' | poisoned |
| latest diagnosis decision = 'poisoned' | flagged |
| otherwise | clean |

### detections: YOLO outputs per image
id, image_id → images ON DELETE CASCADE, model_name, detected_label, confidence REAL,
bounding_boxes_json (`[x1,y1,x2,y2]` in file pixels), created_at.
A detection run that found nothing stores one sentinel row (label `(none)`, confidence 0) so
"detected nothing" is distinguishable from "never detected". Re-detection replaces the image's rows.

### attacks: one row per poisoning run
id, source_image_id → images RESTRICT, output_image_id → images RESTRICT,
reference_image_id → images ON DELETE SET NULL, attack_type (`pgd_targeted` / `fgsm_targeted`),
target_label, epsilon REAL NOT NULL (in /255), seed, parameters_json (the worker's full JSON:
method, steps, PSNR, SSIM, L∞, detections after, output paths, library versions), created_at.

### filter_runs and filter_operations: one restoration attempt and its ordered steps
`filter_runs`: id, source_image_id, output_image_id, recovered_label,
recovery_success INTEGER CHECK IN (0,1), metrics_json (label/confidence before and after,
expected label, PSNR/SSIM vs the poisoned input and vs the clean parent), created_at.

`filter_operations`: id, filter_run_id → filter_runs ON DELETE CASCADE, sequence_number,
operation_name, parameters_json, **UNIQUE(filter_run_id, sequence_number)**, so the order of the
pipeline is part of the data.

### descriptors: CBIR features
id, image_id → images CASCADE, descriptor_type (`HSV_HIST_8x4x4`), configuration_json (colour space, bins 8×4×4,
L1 normalisation, OpenCV ranges), feature_vector (JSON array of 128 floats, see `cbir-descriptor.md`), created_at.

### diagnoses: one row per diagnosis run
id, image_id → images CASCADE, decision CHECK IN ('clean','suspicious','poisoned'), score REAL,
detector_label, cluster_label, reason, signals_json (rule, thresholds and every signal's value,
threshold, weight and explanation), created_at. See `diagnosis.md`.

## Indexes
`images(parent_id)`, `images(image_type)`, `images(checksum)`, `detections(image_id)`,
`detections(detected_label)` (text search), `attacks(source_image_id)`, `attacks(output_image_id)`,
`filter_runs(source_image_id)`, `descriptors(image_id)`, `diagnoses(image_id)`.

## Migration
Version 1 (the first proposal) allowed only original/poisoned/restored and had no `diagnoses`
table. On start, `DatabaseInitializer.migrateImagesTable` rebuilds `images` with the new CHECK
inside a transaction (foreign keys off, copy, swap, foreign keys on) and creates the missing
tables. `RepositoriesTest.migratesVersionOneSchemaAndKeepsRows` covers it.

## Typical queries
- Lineage: `ImageRepository.findRootId` walks `parent_id` up, `findDescendants` uses a recursive
  CTE down.
- Search by label: case-insensitive exact match `lower(detected_label) = ?`, joined to the derived status (optionally
  clean only).
- Audit: attacks, filter runs (with operations in `sequence_number` order) and diagnoses, newest first.
