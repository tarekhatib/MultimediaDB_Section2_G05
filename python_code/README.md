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
python python_code/worker.py detect --input images/car.jpg [--conf 0.25]
```
Result: `success`, `input`, `model`, `detections` (`label`, `confidence`, `bbox` as `[x1, y1, x2, y2]` pixels), `error`.

Attack:
```
python python_code/worker.py attack --input images/car.jpg --target "potted plant" --out-dir attack_output [--epsilon 4] [--steps 50] [--seed 0] [--threshold 0.5]
```
Result adds: `original_label`, `target_label`, `eps` (in /255 units), `steps`, `seed`, `candidates_attacked`, `attack_success`, `success_threshold`, `detections_after`, `linf`, `psnr`, `ssim`, and `images` (`clean`, `poisoned`, `difference` paths).

`success` means the command ran. `attack_success` means the target label is the top detection with confidence at or above the threshold, checked by running the real detector on the saved PNG.

## Method

Targeted L-infinity PGD on the raw YOLOv8n network. The loss is a binary cross-entropy that raises the target class score and lowers the original class score on the candidate boxes that detect the original object. Each step moves against the gradient sign by epsilon/8 and is projected back into the epsilon bound. Pixels stay in [0, 255].

Limits:
- The target must be one of the 80 COCO labels (`tree` is not one).
- Images are resized to 640x640, so the saved `*_clean640.png` is the parent of the poisoned image.
- Targeting is by label only; a reference image does not steer the attack yet.
- Results are reproducible for the same command and environment. The seed is logged but does not change the result, because the attack starts from the clean image.

## Tests

```
python python_code/test_worker.py
```
Takes about a minute because it runs one real attack on `images/car.jpg` (skipped if that file is missing).