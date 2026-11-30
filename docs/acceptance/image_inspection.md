# Inspection of the five attacked images (2026-11-30)

Automated inspection by Claude Code for Tarek; **the visual verdict is Tarek's** (checklist item
*Images*, matrix row P1.FMT). No image was modified. Rule: assignment PDF p. 1 (8-bit unsigned RGB
in [0, 255], no clipping artifacts, no visible saturation); see `image_format.md`.

| Image | Source | Output | ε | L∞ | Pixels changed | Mean \|Δ\| | PSNR (dB) | Mean shift per channel (B,G,R) | New 0/255 values | Clean parent = resize of source | ×20 map = \|Δ\|·20 |
|---|---|---|---|---|---|---|---|---|---|---|---|
| car | 3000×1775, uint8, 3 ch | 640×640, uint8, 3 ch | 4 | 4 | 99.8% | 2.19 | 40.02 | −0.02, 0.01, 0.00 | 0.059% | exact (bilinear) | exact |
| bicycle | 1290×860, uint8, 3 ch | 640×640, uint8, 3 ch | 2 | 2 | 99.7% | 1.49 | 43.81 | 0.03, 0.05, 0.06 | 1.630% | exact | exact |
| bus | 1290×860, uint8, 3 ch | 640×640, uint8, 3 ch | 8 | 8 | 99.8% | 4.21 | 34.29 | 0.06, −0.01, 0.03 | 0.330% | exact | exact |
| dog | 1264×848, uint8, 3 ch | 640×640, uint8, 3 ch | 6 | 6 | 99.5% | 2.91 | 37.36 | 0.05, 0.05, 0.04 | 0.161% | exact | exact |
| motorcycle | 1173×860, uint8, 3 ch | 640×640, uint8, 3 ch | 3 | 3 | 99.5% | 2.01 | 40.92 | 0.13, 0.06, 0.09 | 1.844% | exact | exact |

Findings:
- **Format and bound:** every output is 640×640, 3-channel uint8, and L∞ equals its ε exactly.
  No file is blank, truncated or corrupted, and the colour balance is unchanged (mean shift per
  channel ≤ 0.13 of 255).
- **Difference maps** are exactly |poisoned − clean| × 20 and show dense, fine-grained noise with
  no blocks or bands. On the motorcycle the map faintly traces the wheel and frame edges: the attack
  spends more of its budget on the object.
- **Saturation:** every channel value newly at 0 or 255 was already within ε of that bound in the
  clean image (at most 2 levels away for bicycle, 3 for motorcycle, 8 for bus). The share is
  highest where the clean photo already has clipped areas (bicycle 2.0%, motorcycle 4.4% of values
  were 0/255 before the attack). No new clipped region was created.
- **Visible noise:** at 100% zoom car, bicycle, dog and motorcycle look identical to their clean
  parents. The **bus at ε = 8** shows a faint colour grain on flat areas (the grey road) when zoomed
  to 200%. It is the largest allowed budget, and it is a judgement call for Tarek.
- **Geometry (not an attack artifact):** the attack works at 640×640, so every output is the source
  resized without keeping its aspect ratio (car 1.69:1, bicycle and bus 1.50:1, dog 1.49:1,
  motorcycle 1.36:1 → 1:1). Objects look horizontally squeezed compared with the source photo. The
  clean 640×640 parent has the same squeeze, so clean-vs-poisoned comparisons are fair.
