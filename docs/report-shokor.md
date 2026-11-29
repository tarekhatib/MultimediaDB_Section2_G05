# Report draft: image processing, CBIR and restoration (Shokor)

Draft text for the team report. Numbers come from `RecoverySweep` and `HistogramDemo` runs
on 2026-11-29 (Windows, JDK 21, OpenCV 4.9.0, YOLOv8n, Ultralytics 8.4.216).

---

## 1. Content-based image retrieval (Part 3.2)

### 1.1 Descriptor

Each image is described by a global colour histogram in HSV space.

- **Colour space: HSV.** Hue describes an object's colour independently of how bright it
  is, so a red car in sun and in shade fall in the same hue bins. In RGB, brightness changes
  move all three channels at once.
- **Quantisation: 8 × 4 × 4 = 128 bins** (hue × saturation × value). Hue gets the most bins
  because it separates object colours best. Saturation and value are coarse so that lighting
  changes, and the small perturbations of an adversarial attack (ε ≤ 8/255), rarely push a
  pixel into another bin.
- **Normalisation: L1** (bins sum to 1), so images of different sizes are comparable.
- **Storage:** `descriptor_type = HSV_HIST_8x4x4`, the bin configuration in
  `configuration_json`, the 128 values as a JSON array in `feature_vector`, written with
  9 significant digits so a stored and reloaded vector is identical.

### 1.2 Similarity metric

**Histogram intersection**, `S(a, b) = Σᵢ min(aᵢ, bᵢ)`, in [0, 1] (1 = identical).

Chosen because it is bounded and easy to threshold, needs no parameters, and only counts
the colour mass two images share, which makes it robust to background clutter and partial
occlusion (Swain & Ballard, 1991). Chi-square distance `½ Σ (aᵢ − bᵢ)² / (aᵢ + bᵢ)` is
computed alongside it for comparison and ranks images the same way in our tests.

Query-by-image ranks every stored descriptor by intersection with the query's descriptor.
Query-by-text uses the stored detection labels in the database.

### 1.3 The descriptor survives the attack

The diagnosis rule assumes that an attack fools the detector but not the colour
signature. Measured on our six poisoned images:

| Image pair | Histogram intersection | Chi-square |
|---|---|---|
| bus clean vs poisoned (ε = 4, two targets) | 0.934 – 0.936 | 0.010 |
| bus clean vs poisoned (ε = 8) | 0.858 | 0.041 |
| zidane clean vs poisoned (ε = 4, two targets) | 0.828 – 0.830 | 0.077 |
| zidane clean vs poisoned (ε = 8) | 0.770 | 0.119 |
| **bus clean vs zidane clean (different photos)** | **0.305** | **0.565** |

A poisoned image stays far closer to its own clean version (0.77–0.94) than two different
photos are to each other (0.31). So when the detector's label changes but the image still
matches its "person" neighbours in colour, that disagreement is a usable poisoning signal.
Stronger attacks (ε = 8) move the histogram more, and the darker, low-saturation zidane
photo moves more than the bus because more of its pixels sit near bin boundaries.

---

## 2. Defensive filtering (Part 2)

### 2.1 Pipelines

A restoration is an ordered list of operations; the same list is applied to the image and
stored as its filter log (`filter_operations`: sequence number, operation name, parameters
as JSON), so the log always matches what was done.

- **Gaussian blur**, kernel k ∈ {3, 5, 7, 9}, σ derived from k. Averages each pixel with
  its neighbours, which cancels small random changes but also blurs edges.
- **Median filter**, window k ∈ {3, 5, 7}. Replaces each pixel by the median of its window,
  which discards isolated outliers while keeping step edges.
- **Third baselines:** **bilateral filter** (d ∈ {5, 9}; averages only neighbours of
  similar colour, so it smooths inside regions and keeps object edges) and **JPEG
  re-compression** (quality ∈ {90, 75, 50}; drops high-frequency detail, where adversarial
  noise lives).

### 2.2 Contour reconstruction

Sobel (gradient magnitude ½|∂x| + ½|∂y|) or Laplacian edges, Otsu's automatic threshold to
get a binary edge mask, then **closing** (seals broken contours) followed by **opening**
(removes leftover speckle), both with elliptical kernels.

The order and sizes matter: a 3×3 Sobel edge is only about 2 px wide and a 3×3 opening
erases it completely. Our working pipeline is **median 3 → Sobel 5 → Otsu → close 5 →
open 3**, verified to recover the outline of a test object under salt-and-pepper noise.

### 2.3 Recovery test and parameter study

Each of the 12 settings is applied to every poisoned image and the result is re-fed to the
same YOLOv8n detector. **Recovered** = the original label is again the top detection with
confidence ≥ 0.5 (the same bar the attack had to pass). Each filter is also applied to the
clean images to check that it does not change a correct prediction. Quality is measured as
SSIM and PSNR against the clean image.

Setup: 2 source photos, PGD attacks towards *train*, *potted plant* and *teddy bear* at
ε = 4/255 and 8/255; all 6 attacks succeeded (PSNR 34–40 dB).

| Filter | Poisoned recovered | Clean kept | Mean SSIM | Mean PSNR (dB) |
|---|---|---|---|---|
| none (poisoned) | 0/6 | – | 0.921 | 38.0 |
| Gaussian k3 / k5 / k7 / k9 | 2 / 5 / 6 / 4 | 2 / 2 / 1 / 1 | 0.875 / 0.830 / 0.778 / 0.745 | 30.8 / 28.7 / 26.9 / 26.0 |
| Median k3 / **k5** / k7 | 3 / **6** / 5 | 2 / **2** / 2 | 0.829 / **0.765** / 0.717 | 30.3 / 27.5 / 25.6 |
| Bilateral d5 / d9 | 3 / 6 | 2 / 1 | 0.937 / 0.887 | 36.8 / 33.3 |
| JPEG q90 / q75 / q50 | 0 / 3 / 5 | 2 / 2 / 1 | 0.922 / 0.908 / 0.886 | 36.7 / 34.4 / 32.3 |

_Figure: `report_assets/grid_bus_train_eps8.png` and `grid_zidane_teddy_bear_eps8.png`:
clean → poisoned → best setting of each filter, detector output under each._

### 2.4 Operating point

**Median filter, k = 5.** It is the only setting that recovers all six poisoned images
while leaving both clean images' predictions unchanged. PGD spreads its change over many
pixels by at most ε each; a 5×5 median replaces each pixel with a value from its
neighbourhood, which removes that pattern while keeping edges sharp enough for YOLO.

The trade-off the assignment asks about is visible in the table:
- **Too gentle** (Gaussian/median k3, bilateral d5, JPEG q90) keeps more detail but leaves
  the attack working, especially at ε = 8.
- **Too strong** (Gaussian k9, median k7) loses detail and starts changing the prediction
  on its own.

Bilateral d9 is the runner-up: 6/6 recovered with much higher SSIM (0.887), but on the
clean bus photo it moves the top label from *person* (0.895) to *bus* (0.899). Both
objects are really in the photo and their scores were almost tied, so with a looser success
rule (original label anywhere in the detections) bilateral d9 would be preferred.

---

## 3. Limitations

- **Few images.** The study uses 2 source photos (the Ultralytics samples `bus.jpg` and
  `zidane.jpg`) and 6 attacks, so only 2 clean checks per filter. Rates such as "6/6" are
  encouraging, not statistically strong.
- **Strict top-1 rule.** "Recovered" and "kept" require the original label to be the
  single top detection. On multi-object photos this counts a switch between two real
  objects (person ↔ bus) as a failure.
- **Global histograms ignore layout.** A red car and a red wall can match. A spatial
  descriptor (MPEG-7 Color Layout or Edge Histogram) would fix this.
- **Fixed filters against a known attack.** An attacker who knows the filter could optimise
  through it (an adaptive attack); we did not test that.
- **Detector startup dominates run time.** Each detection starts a new Python process and
  reloads the model (~10 s on our laptop), so the full sweep of 108 detections took about
  30 minutes. A detector that stays loaded would cut this to about a minute.
