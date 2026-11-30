# Python worker (Ayoub)

YOLOv8n detection and targeted adversarial attack. Java launches `worker.py` and reads one JSON object from stdout. Logs go to stderr. Exit code 0 means success, 1 means failure (the JSON then has `"success": false` and an `error` message).

## Setup (Python 3.11)

```
py -3.11 -m venv python_code/.venv
.\python_code\.venv\Scripts\Activate.ps1
pip install -r python_code/requirements.txt
```

The first run downloads `yolov8n.pt` (about 6 MB). Weights are not committed.

## Commands (run from the repository root)

Detect:
```
python python_code/worker.py detect --input docs/attack_examples/car.jpg [--conf 0.25]
```
Result: `success`, `input`, `model`, `detections` (`label`, `confidence`, `bbox` as `[x1, y1, x2, y2]` pixels), `error`.

Attack:
```
python python_code/worker.py attack --input docs/attack_examples/car.jpg --target "potted plant" --out-dir attack_output [--epsilon 4] [--steps 50] [--seed 0] [--threshold 0.5] [--method pgd|fgsm]
```
Result adds: `attack`, `original_label`, `target_label`, `method`, `eps` (in /255 units), `steps`, `seed`, `candidates_attacked`, `attack_success`, `success_threshold`, `detections_after`, `linf`, `psnr`, `ssim`, `images` (`clean`, `poisoned`, `difference` paths), `timestamp` (UTC) and `versions` (torch, ultralytics).

`success` means the command ran. `attack_success` means the target label is the top detection with confidence at or above the threshold, checked by running the real detector on the saved PNG.

## Method

Targeted L-infinity attack on the raw YOLOv8n network. The loss is a binary cross-entropy that raises the target class score and lowers the original class score on the candidate boxes that detect the original object. Each step moves against the gradient sign and is projected back into the epsilon bound. Pixels stay in [0, 255].

- `--method pgd` (default): `--steps` steps of size epsilon/8.
- `--method fgsm`: the one-step special case, a single step of size epsilon. It is kept for comparison. On the test image it did not reach the target at any tested epsilon (1, 2, 4, 8).
- `--reference <image>`: the target guide. The worker finds the target object in the reference (YOLOv8n's best box with the target label), mean-pools the detector's P4 features (`model.18`) over it, and adds `ref_weight * (1 - cos(f_src, f_ref))` to the loss, where `f_src` is the source object's pooled P4 features. `--ref-weight` (default 1.0) sets λ; 0 gives the label-only attack. See `docs/decisions.md`, D1.

## Limits

- The target must be one of the 80 COCO labels (`tree` is not one).
- Images are resized to 640x640, so the saved `*_clean640.png` is the parent of the poisoned image.
- The reference guides the attack in the detector's feature space, not in pixels: the poisoned image does not look like the reference. A reference without a target detection is rejected.
- Results are reproducible for the same command, reference and environment. The seed is logged but does not change the result, because the attack starts from the clean image.
- Evaluated on the five source images in `images/` (label-only, `docs/attack_examples/ATTACKS.md`) and on one car image with two references (`test_worker.py`) plus one in-app guided run.

## Tests

```
python python_code/test_worker.py
```
Takes about a minute because it runs one real attack on `docs/attack_examples/car.jpg` (skipped if that file is missing).