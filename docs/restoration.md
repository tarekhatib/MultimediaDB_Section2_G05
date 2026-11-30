# Restoration pipeline (Part 2)

Owner: Shokor · Status: filters and contour reconstruction done; recovery sweep next.

## Idea

A restoration is an ordered list of `FilterStep`s. The same list is run on the image
**and** stored as the filter log, so the log can never disagree with what was applied.

```java
List<FilterStep> steps = List.of(FilterStep.median(3), FilterStep.gaussian(3, 0.8));
Restorer.restore(Path.of("poisoned.png"), Path.of("restored.png"), steps); // files
Mat out = Restorer.apply(bgr, steps);                                      // in memory; caller releases out
```

## Operations

| Name | Parameters | Purpose | Output |
|---|---|---|---|
| `GAUSSIAN` | `ksize` (odd ≥ 1), `sigma` (≥ 0, 0 = from ksize) | smooth Gaussian-like noise | BGR |
| `MEDIAN` | `ksize` (odd ≥ 3) | remove impulse / sparse noise | BGR |
| `BILATERAL` | `diameter`, `sigmaColor`, `sigmaSpace` | 3rd baseline: smooths but keeps edges | BGR |
| `JPEG` | `quality` (1–100) | 3rd baseline: re-compression drops high frequencies | BGR |
| `SOBEL` | `ksize` (odd) | gradient magnitude ½·\|dx\| + ½·\|dy\| | grey |
| `LAPLACIAN` | `ksize` (odd) | absolute second derivative | grey |
| `OTSU_THRESHOLD` | — | edge map → binary mask, automatic threshold | grey mask |
| `OPEN` | `ksize` | remove residual speckle (elliptical kernel) | mask |
| `CLOSE` | `ksize` | seal broken contours (elliptical kernel) | mask |

Typical silhouette pipeline: `MEDIAN 3 → SOBEL 5 → OTSU_THRESHOLD → CLOSE 5 → OPEN 3`.
Close before open, and use a Sobel kernel ≥ 5: a 3×3 Sobel edge is only 2 px wide and a
3×3 opening erases it.

## Database mapping (`docs/database-schema.md`)

For each step at list index `i`, one `filter_operations` row:
`sequence_number = i + 1`, `operation_name = step.operation()`,
`parameters_json = step.parametersJson()` (keys sorted, e.g. `{"ksize":5,"sigma":1.5}`).

## Verify

```
java_code/mvnw -f java_code/pom.xml test
```

`RestorerTest` checks: median beats Gaussian on salt-and-pepper noise, Gaussian halves
Gaussian noise, every denoiser keeps size/type and leaves the input untouched, the edge →
mask pipeline recovers a rectangle's outline, log JSON is stable, file round trip, and
invalid parameters are rejected.

## Recovery test and parameter sweep

`RecoverySweep` runs every candidate setting (Gaussian k = 3/5/7/9, median k = 3/5/7,
bilateral d = 5/9, JPEG q = 90/75/50) on every successfully poisoned image, re-feeds each
result to the YOLO worker (`worker.py detect`), and measures SSIM / PSNR to the clean image
(`ImageQuality`, SSIM per Wang et al. 2004).

**Recovered** = the original label is the top detection with confidence ≥ the attack's own
success threshold (0.5 by default), i.e. the same bar the attack had to pass.

```
# 1. poison some images with Ayoub's worker, saving each JSON result
python python_code/worker.py attack --input <img> --target <label> --out-dir sweep_output/attacks > sweep_output/attacks/<name>.json
# 2. sweep (from the repository root)
java_code/mvnw -f java_code/pom.xml compile exec:java -Dexec.mainClass=com.mdib.restoration.RecoverySweep -Dexec.args="sweep_output/attacks sweep_output/results"
```

Outputs in `sweep_output/results/` (git-ignored): `recovery.csv` (image × filter),
`summary.csv` (recovery rate, clean-image check and mean SSIM per filter) and
`grid_<image>.png` (clean | poisoned | best setting per filter family, detector label under
each; green = original label, red = wrong). Every filter is also run on each clean image
(`clean_checks/`) to check it does not change a correct prediction. The sweep prints the
operating point: the highest mean SSIM among filters that recover every poisoned image
**and** keep every clean image's label.

## Results (2026-11-29, Windows, YOLOv8n, PGD)

6 poisoned images: the Ultralytics sample photos `bus.jpg` and `zidane.jpg` (original
label `person` at 640 px), targets train / potted plant / teddy bear, ε = 4 and 8 /255.
All 6 attacks succeeded (PSNR 34–40 dB to clean).

| Filter | Poisoned recovered | Clean kept | Mean SSIM to clean | Mean PSNR (dB) |
|---|---|---|---|---|
| poisoned (no filter) | 0/6 | – | 0.921 | 38.0 |
| gaussian k3 / k5 / k7 / k9 | 2 / 5 / **6** / 4 | 2 / 2 / 1 / 1 (of 2) | 0.875 / 0.830 / 0.778 / 0.745 | 30.8 / 28.7 / 26.9 / 26.0 |
| median k3 / **k5** / k7 | 3 / **6** / 5 | 2 / **2** / 2 | 0.829 / **0.765** / 0.717 | 30.3 / 27.5 / 25.6 |
| bilateral d5 / d9 | 3 / **6** | 2 / 1 | 0.937 / 0.887 | 36.8 / 33.3 |
| JPEG q90 / q75 / q50 | 0 / 3 / 5 | 2 / 2 / 1 | 0.922 / 0.908 / 0.886 | 36.7 / 34.4 / 32.3 |

**Operating point: median filter, k = 5.** It is the only setting that recovers all 6
poisoned images *and* leaves both clean images' predictions unchanged. Median suits this
attack because PGD's perturbation is many small independent pixel changes, which a median
replaces with a neighbourhood value while keeping step edges.

**Runner-up: bilateral d = 9.** It also recovers 6/6 and keeps much more detail (SSIM 0.887
vs 0.765), but on the clean bus photo it flips the top label from `person` (0.895) to `bus`
(0.899). The bus really is in that photo and the two scores were almost tied, so this is a
switch between two genuine objects rather than a destroyed object. Gaussian k7/k9 and
JPEG q50 do the same on that photo. With a less strict success rule (original label
anywhere in the detections, not only on top), bilateral d9 would be the better choice.

Observations:
- Too gentle leaves the attack in place: Gaussian/median k3, bilateral d5, JPEG q90.
- Too strong changes the prediction: Gaussian k9 and median k7 on the poisoned bus image,
  and Gaussian k7+ / bilateral d9 / JPEG q50 on the clean bus image, make YOLO report `bus`.
- Stronger attacks (ε = 8) need stronger filters: Gaussian k3 and bilateral d5 fail there.

Limitations: only 2 source images (2 clean checks per filter); "recovered" and "kept" use
the top-1 label at confidence ≥ 0.5, which is harsh on multi-object photos like `bus.jpg`.

## Second sweep: the group's five images, and the app default (2026-11-29, Tarek)

The same sweep was run on the five earlier example attacks in `docs/attack_examples/` (car, bicycle, bus, dog,
motorcycle; ε = 2–8). Output: `report_assets/sweep_group05/`.

| Filter | Poisoned recovered | Clean kept | Mean SSIM to clean |
|---|---|---|---|
| bilateral d9 | 5/5 | 5/5 | **0.8412** |
| median k5 | 5/5 | 5/5 | 0.6798 |

On these images bilateral d9 recovers everything, keeps every clean label and stays much closer
to the clean image. It is now the **app's default preset** (`RestorationService.PRESETS`, first
entry; `docs/decisions.md`, D3). Median 5×5 is still offered as the conservative choice: across
both studies it kept 7/7 clean images, bilateral d9 6/7 (the clean bus photo above).

Run from the app with the new default (runs #8–#13): the five label-only poisoned images all
recovered (SSIM to clean 0.80–0.91). The reference-guided poisoned car (#23, target bus) did not
(bus 0.448); median 5×5 recovered it (car 0.518, run #14).

## Next

- Run the sweep on more images, and on reference-guided attacks.
