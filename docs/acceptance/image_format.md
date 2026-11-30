# Image format requirement

## Authoritative source
MDIP_2026_2027_project.pdf, p. 1, *Scope and Constraints* (SHA-256 in
`docs/acceptance/completion_matrix.json` → `assignment_source`). Poisoned images must "stay within
the standard RGB dynamic range [0, 255], 8-bit unsigned". The same bullet also requires no clipping
artifacts and no visible saturation.

Per Tarek (2026-11-30), there is no other instructor message about image formats, so this PDF is
the only source. No further format rules (file type, resolution, naming, folder) are assumed.
The photos' origin and licence are not a requirement of the professor and are not tracked
(`docs/decisions.md`, D4).

## Source photos (measured 2026-11-29 with `sips`)

| File | Size (px) | Format | Colour | Bits |
|---|---|---|---|---|
| car.jpg | 3000×1775 | JPEG | RGB | 8 |
| bicycle.jpg | 1290×860 | JPEG | RGB | 8 |
| bus.jpg | 1290×860 | JPEG | RGB | 8 |
| dog.jpg | 1264×848 | JPEG | RGB | 8 |
| motorcycle.jpg | 1173×860 | JPEG | RGB | 8 |

## How the poisoned outputs meet the rule
- **8-bit unsigned RGB in [0, 255]:** checked automatically. `scripts/verify_attack_examples.py`
  and `BAKSHEESH.sh` (on every run) re-measure every poisoned file: 640×640, 3-channel, uint8 PNG,
  and its L∞ distance to the clean 640×640 parent equals the ε it was attacked with (2–8/255).
- **No clipping artifacts, no visible saturation:** the attack pushes some channel values to exactly
  0 or 255 that were not there in the clean parent (car 0.06%, dog 0.16%, bus 0.33%, bicycle 1.63%,
  motorcycle 1.84% of channel values). Whether that is *visible* is a visual judgement, made by
  Tarek on the manual checklist (`acceptance_checklist.md`, *Images*; matrix row P1.FMT).
