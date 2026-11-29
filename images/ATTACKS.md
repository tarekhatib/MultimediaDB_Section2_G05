# Attacked image examples

Five distinct source photos, each attacked with a different configuration and a different
target label by the project's Python worker (`python_code/worker.py attack`, YOLOv8n,
targeted L-inf attack). Every poisoned file is a 640x640 8-bit RGB PNG, the size the attack
works at. Its clean parent and the x20 difference map are in `attack_details/`, together
with the worker's full JSON result (all parameters, metrics, versions and timestamp).

Regenerate: `bash scripts/generate_attack_examples.sh`; verify and rebuild this table:
`python_code/.venv/bin/python scripts/verify_attack_examples.py`.

Success rule: the target label must be the detector's top detection with confidence >= 0.5,
measured by re-running the detector on the saved PNG. epsilon is in /255 units.

| # | Source | Original label | Method | eps | Steps | Seed | Target | Top label after | Conf. | PSNR (dB) | SSIM | L-inf | Poisoned file | Verified |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | `car.jpg` | car | PGD | 4 | 50 | 0 | **potted plant** | potted plant | 0.9989 | 40.02 | 0.9765 | 4 | `car_poisoned_pgd_potted_plant_eps4.png` | yes |
| 2 | `bicycle.jpg` | bicycle | PGD | 2 | 100 | 0 | **umbrella** | umbrella | 0.9997 | 43.81 | 0.9895 | 2 | `bicycle_poisoned_pgd_umbrella_eps2.png` | yes |
| 3 | `bus.jpg` | bus | PGD | 8 | 50 | 0 | **train** | train | 0.9988 | 34.29 | 0.9453 | 8 | `bus_poisoned_pgd_train_eps8.png` | yes |
| 4 | `dog.jpg` | dog | PGD | 6 | 30 | 0 | **teddy bear** | teddy bear | 0.8707 | 37.36 | 0.9262 | 6 | `dog_poisoned_pgd_teddy_bear_eps6.png` | yes |
| 5 | `motorcycle.jpg` | motorcycle | PGD | 3 | 75 | 7 | **horse** | horse | 0.9999 | 40.92 | 0.9855 | 3 | `motorcycle_poisoned_pgd_horse_eps3.png` | yes |

## Comparison runs (not deliverables)

| Source | Method | eps | Target | Top label after | Conf. | PSNR (dB) | SSIM | Result |
|---|---|---|---|---|---|---|---|---|
| `motorcycle.jpg` | FGSM | 8 | horse | motorcycle | 0.6252 | 30.38 | 0.8770 | did not reach target |

One-step FGSM at the largest budget did not move the motorcycle to the target, while iterative PGD at eps = 3 did (top label horse, 0.9999). This matches the worker README: PGD's many small projected steps find a perturbation that a single gradient-sign step misses.

## Source images

- `images/car.jpg`: provided by Tarek (first test image of the project). Clean originals are never modified.
- `images/bicycle.jpg`: provided by Tarek. Clean originals are never modified.
- `images/bus.jpg`: provided by Tarek. Clean originals are never modified.
- `images/dog.jpg`: provided by Tarek. Clean originals are never modified.
- `images/motorcycle.jpg`: provided by Tarek. Clean originals are never modified.
