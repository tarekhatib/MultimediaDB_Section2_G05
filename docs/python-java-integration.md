# Java–Python integration contract

Java owns the application; Python (`python_code/worker.py`, Ayoub) runs the YOLO detector and the
adversarial attacks. They talk through one short-lived process per request: no server, no sockets.

## How Java calls the worker
`com.mdib.integration.PythonWorker` (behind the `MlWorker` interface, so tests use `FakeWorker`):

- Interpreter: `python_code/.venv/bin/python` (macOS/Linux) or
  `python_code\.venv\Scripts\python.exe` (Windows), found under the project root.
- Working directory: the project root. Script and image paths are passed **relative** to it.
- `ProcessBuilder` gets the executable and every argument as separate strings (no shell, so spaces
  in paths such as iCloud folders are safe).
- stdout and stderr are drained on separate threads; timeout 5 minutes, then the process is killed.
- Success requires exit code 0 **and** `"success": true`. Otherwise the `error` field (or stderr)
  becomes the `IOException` message shown in the GUI.
- On the first detection, Ultralytics downloads `yolov8n.pt` (about 6 MB) into the project root.
  Weights are git-ignored.

## Commands

### detect
```
python python_code/worker.py detect --input <image> [--conf 0.25]
```
```json
{"success": true, "input": "data/library/6cc001d436_car.jpg", "model": "yolov8n.pt",
 "detections": [{"label": "car", "confidence": 0.8721, "bbox": [63.0, 223.3, 582.4, 544.9]}],
 "error": null}
```
`bbox` is `[x1, y1, x2, y2]` in pixels of the input file.

### attack
```
python python_code/worker.py attack --input <image> --target "<label>" --out-dir <dir>
       [--epsilon 4] [--steps 50] [--seed 0] [--threshold 0.5] [--method pgd|fgsm]
       [--reference <image> [--ref-weight 1.0]]
```
`--reference` is the clean image the user chose as the target guide. It must contain a detection
of the target label. The loss then gets a term `λ·(1 − cos)` that pulls the source object's
YOLOv8n P4 features toward the reference object's (λ = `--ref-weight`; `docs/decisions.md`, D1).
`--epsilon` is in /255 units (L∞ bound). The worker resizes to 640×640, runs the targeted attack
on the YOLO class scores, writes three PNGs into `--out-dir`, then re-detects the **saved** PNG to
check success. Key output fields:

| Field | Meaning |
|---|---|
| `attack` | `pgd_targeted` / `fgsm_targeted`, or `…_reference_guided` when `--reference` is given |
| `guide` | `null`, or `reference`, `reference_bbox` (pixels of the reference file), `reference_confidence`, `ref_weight`, `feature_layer`, `source_bbox_640`, `cos_to_reference_before`, `cos_to_reference_after` |
| `original_label`, `target_label` | top label before, requested label |
| `method`, `eps`, `steps`, `seed`, `candidates_attacked` | parameters actually used |
| `success_threshold`, `attack_success` | success = target is the top detection with confidence ≥ threshold |
| `detections_after` | detector output on the saved poisoned PNG |
| `linf`, `psnr`, `ssim` | distortion of poisoned vs clean 640×640 |
| `images.clean`, `images.poisoned`, `images.difference` | the 640² clean copy, the attacked image, \|Δ\| × 20 |
| `timestamp`, `versions.torch`, `versions.ultralytics` | for reproducibility |

Java (`AttackService`) stores the clean copy as a `resized` image (child of the original), the
poisoned PNG as a `poisoned` image (child of the resized one), detections for both, and an
`attacks` row whose `parameters_json` is the worker's whole JSON and whose `reference_image_id` is
the chosen reference. `PythonWorker` passes the reference's file as `--reference`.

### labels
```
python python_code/worker.py labels
```
Returns `{"success": true, "model": "yolov8n.pt", "labels": ["person", "bicycle", …]}`: the 80
COCO class names, used by the GUI to validate target labels.

## Errors
On any exception the worker prints `worker error: …` to stderr and
`{"success": false, "input": …, "error": "<message>"}` to stdout, and exits with code 1.
Library chatter during an attack is redirected to stderr so stdout stays one JSON document.

## Differences from the first proposal
- Added `--out-dir`, `--steps`, `--threshold`, `--method`, `--ref-weight` and the `labels` command.
- `--reference`, in the first proposal, was implemented on 2026-11-29 as a feature-matching guide
  (`docs/decisions.md`, D1).

## Tests
- `python_code/test_worker.py` (6 tests): missing file fails cleanly, detect contract fields,
  unknown target label rejected, a real car attack succeeds within the ε bound, a reference without
  the target is rejected, and two different references give two different attacks, each closer
  in feature space to its own reference.
- `PythonWorkerTest` (Java, 5 tests, runs the real worker): missing-image error, JSON parsing,
  real car detection, real targeted attack, label list (80 classes).
