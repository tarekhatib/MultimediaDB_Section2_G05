# Diagnosis: is this image adversarially poisoned?

Part 3, step 2 of the specification asks the system to decide, using at least two signals, whether
an image is clean or poisoned. The rule lives in `java_code/src/main/java/com/mdib/diagnosis/`:

| Class | Role |
|---|---|
| `DiagnosisService` | Collects the three signals for one image and stores the result in `diagnoses` |
| `DiagnosisRule` | Pure decision function and `Thresholds` (unit-tested in `DiagnosisRuleTest`) |
| `HighFrequencyEnergy` | Median-residual energy measurement for signal S3 (OpenCV) |
| `Signal` | One measured signal: fired / not fired / not measurable, value, threshold, weight, explanation |

The rule is a documented heuristic, not a trained classifier. Every value it uses is stored in
`diagnoses.signals_json`, so a decision can always be explained after the fact.

## The three signals

**S1 · CBIR cluster vs detector label (weight 0.45).** The image's HSV 8×4×4 histogram (Shokor's
`HsvHistogramExtractor`) is compared with every other indexed image by histogram intersection. Up
to 5 neighbours with intersection ≥ 0.70 *whose own status is clean* vote for a label, each
weighted by its similarity. The signal fires when that cluster label differs from YOLO's top label
for the image. It cannot be measured when no clean neighbour is similar enough.

Intuition: an L∞-bounded perturbation (ε ≤ 8/255) barely moves the colour histogram, so the image
still sits in its "car" cluster while the detector now says "potted plant".

**S2 · Prediction stability under mild blur (weight 0.40).** The image is resized to 640×640,
blurred with a 5×5 Gaussian kernel and re-detected. The signal fires when the top label changes.
Targeted perturbations are fragile high-frequency patterns; clean predictions survive a mild blur.

**S3 · High-frequency energy excess (weight 0.15).** The image is resized to 640×640 (bilinear,
like the worker) and converted to grey; the "energy" is the mean of `|grey − median3×3(grey)|`,
using Shokor's `Restorer`/`FilterStep.median`. It is compared with the same measurement on a clean
near-duplicate (intersection ≥ 0.75). The signal
fires when the ratio is ≥ 1.015. It cannot be measured without a near-duplicate, because absolute
high-frequency energy depends mostly on scene content.

## Decision

| Signals fired | Decision |
|---|---|
| ≥ 2 | `poisoned` |
| 1 | `suspicious` |
| 0 | `clean` |

The evidence score is the sum of the weights of the fired signals (0 to 1). Signals that cannot be
measured are neither counted as fired nor as clean, and the reason text says so. An image whose
latest diagnosis is `poisoned` gets the derived status `flagged` (see `database-schema.md`).

## Measured evaluation

Every image in the demo database was diagnosed through the CLI
(`Cli diagnose <id>`) on 2026-11-29 with YOLOv8n and the thresholds above. Car, bicycle, bus and
motorcycle are the attacks documented in `docs/attack_examples/ATTACKS.md`, reproduced inside the app with the
same parameters (same PSNR/SSIM to 2 decimals). The dog attack (#9) was run live from the GUI with
ε = 4 and 50 steps, so it is milder than the ε = 6 example in `docs/attack_examples/`.

| # | Type | Detector | Cluster | S1 | S2 | S3 ratio | S3 | Decision | Score |
|---|---|---|---|---|---|---|---|---|---|
| 1 | original | car | car | – | – | 1.0000 | – | clean | 0.00 |
| 2 | original | bicycle | bicycle | – | – | 0.9980 | – | clean | 0.00 |
| 3 | original | bus | bus | – | – | 0.9986 | – | clean | 0.00 |
| 4 | original | dog | dog | – | – | 0.9961 | – | clean | 0.00 |
| 5 | original | motorcycle | motorcycle | – | – | 0.9984 | – | clean | 0.00 |
| 6 | resized | car | car | – | – | 1.0000 | – | clean | 0.00 |
| 8 | resized | dog | dog | – | – | 1.0040 | – | clean | 0.00 |
| 11 | resized | bicycle | bicycle | – | – | 1.0020 | – | clean | 0.00 |
| 13 | resized | bus | bus | – | – | 1.0014 | – | clean | 0.00 |
| 15 | resized | motorcycle | motorcycle | – | – | 1.0016 | – | clean | 0.00 |
| 10 | restored (median 5 of #7) | car | car | – | – | 0.1253 | – | clean | 0.00 |
| 7 | poisoned (PGD ε4 → potted plant) | potted plant | car | **fired** | **fired** | 1.0466 | **fired** | poisoned | 1.00 |
| 9 | poisoned (PGD ε4 → teddy bear) | teddy bear | dog | **fired** | **fired** | 1.2542 | **fired** | poisoned | 1.00 |
| 12 | poisoned (PGD ε2 → umbrella) | umbrella | bicycle | **fired** | **fired** | 1.0304 | **fired** | poisoned | 1.00 |
| 14 | poisoned (PGD ε8 → train) | train | bus | **fired** | **fired** | 1.0879 | **fired** | poisoned | 1.00 |
| 16 | poisoned (PGD ε3 → horse) | horse | motorcycle | **fired** | **fired** | 1.0185 | **fired** | poisoned | 1.00 |

Result on this set: 5 of 5 poisoned images flagged `poisoned`, 11 of 11 clean images `clean`
(no `suspicious`). After the blur in S2, every poisoned image went back to its original label
(car 0.87, dog 0.73, bicycle 0.93, bus 0.66, motorcycle 0.91).

## Limitations (say these in the report)

- **Tiny, non-independent test set.** 16 images from 5 scenes, and the thresholds were chosen
  while looking at these same images. The numbers show the rule works as designed; they are not
  an estimate of accuracy on unseen data.
- **S1 and S3 need a clean relative in the database.** Here each poisoned image has its clean
  640×640 parent indexed. A poisoned image imported with no similar clean image gets S1 and S3
  "not measurable" and can only reach `suspicious` (S2 alone).
- **S3 has a thin margin.** The highest clean ratio was 1.0040 and the lowest poisoned one 1.0185
  (#16, ε = 3). An ε = 1 attack would probably fall under 1.015. That is why S3 has the smallest
  weight and never decides on its own.
- **Adaptive attacks are out of scope.** An attacker who knows the rule could optimise for
  blur-robust perturbations (expectation over transformations), which would defeat S2.
- **Restored images have very low HF energy** (0.13 for #10) because the median filter removes
  fine texture. The rule only fires on an *excess*, so this is correct, but S3 says nothing useful
  about restored images.

## Ownership note

The specification assigns computing the high-frequency-energy and blur-stability values to Shokor
(OpenCV) and the decision rule to Tarek. Shokor's `docs/restoration.md` lists those two
measurements under "Next", so Tarek implemented `HighFrequencyEnergy` and the blur re-detection as
interim code to keep the application end to end. Shokor should review them, or replace them with
his own implementation behind the same `Signal` interface. See `docs/team-audit.md`.
