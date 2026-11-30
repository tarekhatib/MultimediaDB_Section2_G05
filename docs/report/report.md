# Adversarial Image Poisoning, Defensive Restoration & Multimedia Indexing

**MDIP Project 26_27, Section 2, Group 05. Final report.**
Owner and presenter: Tarek. Earlier contributions: Ayoub (Python attack worker), Shokor (OpenCV,
CBIR, restoration). Measurements dated 2026-11-29.

## Abstract
We built MDIB, a Java 21 desktop tool that closes the loop the assignment describes.
1. It attacks YOLOv8n with a bounded, targeted PGD perturbation: 5/5 targets reached at
   ε = 2–8/255, PSNR 34–44 dB. A reference image chosen by the user guides the attack through a
   feature-matching term in the loss.
2. It repairs the poisoned image with classical filters. Bilateral d9, the default, recovers 5/5
   poisoned images on our five-image study with SSIM 0.84 to clean; a 5×5 median recovers 11/11
   across both studies and changes no clean prediction.
3. It detects poisoning automatically from three signals, one of them CBIR-based. On our 16-image
   set the rule flags 5/5 poisoned and 0/11 clean images.
Every image version, detection, attack, filter step, descriptor and diagnosis is stored in SQLite
with its lineage, and the JavaFX interface drives the whole workflow.

## 1. Introduction
Object detectors can be pushed to a chosen wrong label by perturbations a person cannot see. The
project asks for three things around that: generate such an attack (Part 1), undo it with
classical image processing (Part 2), and build a multimedia database that indexes images by
content and flags the inconsistency automatically (Part 3). This report gives the method, the
parameters, the measured results and the limits of what was shown.

## 2. System and data

### 2.1 Architecture
```
JavaFX GUI (ingest · diagnose · restore / poison · audit · visual search) ── CLI (same services)
                    │
          Workbench services (Java 21)
   ┌────────────────┼──────────────────────────┐
SQLite (JDBC)   OpenCV 4.9 (Java)             Python worker (ProcessBuilder, JSON on stdout)
metadata +      HSV CBIR · filters ·          YOLOv8n detection · targeted PGD/FGSM
lineage         HF-energy signal              (PyTorch, Ultralytics 8.4.216)
   │
data/ file store (library, attacks, restored); paths stored relative to the project root
```
Java is the application. Python runs only the neural network, as a short-lived worker process with
a JSON contract (`docs/python-java-integration.md`). Image files live on disk and SQLite holds
everything else.

### 2.2 Data
Five source photos (originals in `images/` as `<object>_<accuracy>.png`, JPGs in `docs/attack_examples/`): car (3000×1775), bicycle (1290×860), bus (1290×860),
dog (1264×848) and motorcycle (1173×860), all 8-bit RGB JPEG, plus the two Ultralytics sample
photos (`bus.jpg`, `zidane.jpg`) used in the first restoration study.
The format rule comes from the assignment (p. 1): poisoned images stay 8-bit unsigned RGB in
[0, 255] with no clipping or visible saturation. Every output is a lossless PNG
with three uint8 channels, and its L∞ distance to the clean parent never exceeds ε.

## 3. Method

### 3.1 Part 1: targeted attack
- **Baseline.** YOLOv8n (COCO, 80 classes) on the image resized to 640×640. The original label
  is the class with the highest score.
- **Attack.** Targeted PGD in L∞ on the raw network output (84 × 8400 candidate boxes). The attack
  only uses candidate boxes where the original class scores above 0.25. The loss raises the
  target class score and lowers the original one on those boxes:
  `L = −mean log s_target − mean log (1 − s_orig)`. Each step moves the image by α = ε/8 against
  the gradient sign, then projects it back into the ε-ball and into [0, 1] (Appendix A.1).
  **FGSM** is the one-step special case (α = ε) and is kept as the comparison attack.
- **Reference guide (step 3.b, decision D1).** When the user selects a reference image, YOLOv8n
  finds the target object in it and its P4 feature map (`model.18`, 128 channels, stride 16) is
  mean-pooled over that box: `f_ref`. The loss becomes `L + λ·(1 − cos(f_src(x), f_ref))`, λ = 1,
  where `f_src(x)` is the same pooling over the source object's box. The class term makes the
  detector say the target; the feature term pulls the source object toward *that* reference's
  object. A reference without a target detection is refused. Without a reference (or λ = 0) the
  attack is the label-only one above.
- **Output.** The clean 640×640 image, the poisoned image rounded to 8-bit PNG, and the
  difference |poisoned − clean| × 20, which is only for viewing.
- **Validation.** YOLOv8n is re-run on the *saved PNG*. The attack succeeds when the target is the
  top detection with confidence ≥ 0.5. The justification is decision D2 in `docs/decisions.md`
  and section 4.

### 3.2 Part 2: defensive filtering
- **Denoising.** Gaussian (kernel 3–9; σ derived from the kernel, plus σ 0.5/1.0/1.5/2.0 at k = 5),
  median (3–7), and two further baselines: bilateral (d = 5, 9) and JPEG re-compression
  (q = 90, 75, 50).
- **Contour reconstruction.** Median 3 → Sobel 5 (or Laplacian 3) → Otsu threshold → closing 5 →
  opening 3, with elliptical structuring elements. Closing seals broken contours and opening then
  removes speckle.
- **Recovery test.** The filtered image goes back through the same detector. Recovered = the
  original label is the top detection with confidence ≥ 0.5. Every filter is also applied to the
  clean images, to check that it does not change a correct prediction ("clean kept").
- **Parameter study.** `RecoverySweep` applies every filter to every poisoned and clean image and
  reports recovery rate, clean kept, and SSIM/PSNR to the clean image. The **default preset** is
  the highest-SSIM filter that recovers every poisoned image and keeps every clean one on the
  group's five images (decision D3).
- **Filter log.** Each restoration is an ordered list of steps. The same list is applied and
  stored in `filter_operations` (sequence number, operation, parameters as JSON).

### 3.3 Part 3: multimedia database
SQLite (schema version 2, `docs/database-schema.md`) with a file store under `data/`:
- `images`: id, `parent_id` (lineage), relative `file_path`, type (original / resized / poisoned /
  restored), SHA-256 checksum. The status shown to the user (clean / poisoned / restored /
  flagged) is **derived** from the type and the latest diagnosis, so it cannot contradict the
  evidence.
- `detections`: label, confidence, bounding box JSON per object.
- `attacks`: type, target label, ε, seed, **reference image id**, timestamp, and the worker's full
  JSON (steps, PSNR, SSIM, L∞, detections after).
- `filter_runs` + `filter_operations`: one restoration and its ordered steps, with
  UNIQUE(run, sequence).
- `descriptors`: the CBIR vector with its configuration.
- `diagnoses`: decision, score, both labels, and every signal value as JSON.

**Why this schema.** Attacks, filter runs and diagnoses are events, so they live in their own
tables rather than in the image row. That keeps every attempt, not only the last one. The
self-reference `parent_id` gives the lineage original → resized → poisoned → restored with one
recursive query. Foreign keys are enforced, and multi-row workflows run in one transaction.

### 3.4 Part 3: CBIR
- **Descriptor.** A global HSV histogram, 8 (hue) × 4 (saturation) × 4 (value) = **128 bins**,
  L1-normalised. Hue gets the most bins because it separates object colours best. Saturation and
  value are coarse, so lighting changes and an ε ≤ 8/255 perturbation rarely move a pixel to
  another bin.
- **Similarity.** Histogram intersection `Σ min(aᵢ, bᵢ)` ∈ [0, 1]. It is bounded, has no
  parameters and counts only the colour mass two images share, which makes it robust to clutter
  (Swain & Ballard, 1991). Chi-square is computed alongside for comparison.
- **Queries.** By example image (rank by intersection) and by text label (stored detection
  labels, optionally clean images only).

### 3.5 Part 3: diagnosis rule
Three signals, each stored with its value, threshold and explanation:

| Signal | Measurement | Fires when | Weight |
|---|---|---|---|
| S1 CBIR cluster vs detector | up to 5 *clean* neighbours with intersection ≥ 0.70 vote for a label, weighted by similarity | cluster label ≠ YOLO top label | 0.45 |
| S2 blur stability | resize to 640×640, 5×5 Gaussian blur, re-detect | top label changes | 0.40 |
| S3 high-frequency energy | mean \|grey − median3(grey)\| at 640×640, divided by the same for a clean near-duplicate (∩ ≥ 0.75) | ratio ≥ 1.015 | 0.15 |

**Decision:** ≥ 2 signals fired → *poisoned*; 1 → *suspicious*; 0 → *clean*. The score is the sum
of the fired weights. A signal that cannot be measured (no similar clean image) counts as neither.
S1 is the assignment's core rule ("car cluster, detector says tree"). S2 and S3 are the two
suggested supporting signals.

### 3.6 The tool
The JavaFX application follows the required workflow as a chain of pages:
- **1 Ingest:** copy the image, detect, index.
- **2 Diagnose.**
- **3a Restore:** shows before/after labels and stores the restored child image and its filter log.
- **3b Poison:** typed target, text search for clean reference images, select one, run the attack.
- **4 Audit:** attacks, filter runs and diagnoses.
- **Visual search.**

A filmstrip at the bottom always shows the selected image's lineage. The same services are
available from a command-line interface. The selected reference image is sent to the worker as the
target guide and stored with the attack (decision D1).

## 4. Parameters

| Component | Parameter | Value | Reason |
|---|---|---|---|
| Detector | model, input size, box threshold | YOLOv8n, 640×640, 0.25 | Ultralytics defaults |
| Attack | method | PGD (FGSM for comparison) | iterative attacks are stronger at the same ε |
| Attack | ε (L∞, /255) | 2, 3, 4, 6, 8 | the assignment's 2–8 range, one value per example |
| Attack | steps, step size | 30–100, ε/8 | enough steps for the loss to converge at each ε |
| Attack | seed | 0 (7 for motorcycle) | logged; the attack starts from the clean image, so the seed does not change the result |
| Attack | success threshold | top-1 and ≥ 0.5 | D2: above the 0.25 box threshold; every success scored 0.87–0.9999 |
| Attack | reference weight λ, feature layer | 1.0, P4 (`model.18`) | both loss terms of similar size; not tuned |
| Filters | default preset | bilateral d9 (σ 75/75) | 5/5 recovered, 5/5 clean kept, highest SSIM (0.84) on the five-image study (D3) |
| Filters | conservative preset | median 5×5 | only setting with 11/11 recovered and 7/7 clean kept across both studies |
| CBIR | bins, metric | HSV 8×4×4, intersection | section 3.4 |
| Diagnosis | S1 / S3 similarity, S3 ratio, S2 kernel | 0.70 / 0.75, 1.015, 5×5 | section 5.5 |

## 5. Results

### 5.1 Attack
| # | Source | Original label (conf.) | Method, ε, steps | Target | Top label after (conf.) | PSNR (dB) | SSIM | L∞ |
|---|---|---|---|---|---|---|---|---|
| 1 | car | car (0.6675) | PGD, 4, 50 | potted plant | potted plant (0.9989) | 40.02 | 0.9765 | 4 |
| 2 | bicycle | bicycle (0.9198) | PGD, 2, 100 | umbrella | umbrella (0.9997) | 43.81 | 0.9895 | 2 |
| 3 | bus | bus (0.8601) | PGD, 8, 50 | train | train (0.9988) | 34.29 | 0.9453 | 8 |
| 4 | dog | dog (0.8301) | PGD, 6, 30 | teddy bear | teddy bear (0.8707) | 37.36 | 0.9262 | 6 |
| 5 | motorcycle | motorcycle (0.8670) | PGD, 3, 75 | horse | horse (0.9999) | 40.92 | 0.9855 | 3 |
| – | motorcycle | motorcycle (0.8670) | **FGSM**, 8, 1 | horse | motorcycle (0.6252) | 30.38 | 0.8770 | 8 |

Original confidences are measured on the clean 640×640 image the attack starts from. Every
poisoned file is a 640×640, 3-channel uint8 PNG, and its measured L∞ equals its ε
(`scripts/verify_attack_examples.py`). Source: `docs/attack_examples/ATTACKS.md`.

![Car: clean 640×640, poisoned (ε = 4, "potted plant" 0.9989)](../attack_examples/attack_details/car_clean640.png)
![Poisoned car](../attack_examples/car_poisoned_pgd_potted_plant_eps4.png)
![Difference |poisoned − clean| × 20](../attack_examples/attack_details/car_diff_pgd_eps4_x20.png)

*Figure 1. Clean, poisoned and ×20 difference for example 1.*

**Which attack worked better, and why.** PGD reached the target on all five images, even at
ε = 2. One-step FGSM at the largest budget (ε = 8) did not: the motorcycle stayed a motorcycle,
and FGSM cost more image quality (PSNR 30.4 dB vs 40.9 dB for PGD at ε = 3). A targeted change of
the top class has to push the target score up and the original down on hundreds of candidate
boxes at once. One step along the sign of the first gradient overshoots in some pixels and
undershoots in others. PGD takes 30–100 small steps, recomputes the gradient each time and
re-projects into the ε-ball, so it follows the loss surface and spends its budget only where it
helps. FGSM did reach a semantically close target later (bus → truck at ε = 4, section 5.6).

**Reference-guided attack.** Same source and target, two different references: the car attacked
toward *person*, ε = 4, 50 steps, guided by two public Ultralytics sample photos that contain
people (`test_worker.test_the_reference_image_guides_the_attack`). Values are the cosine between
the poisoned car's pooled P4 features and each reference's.

| Run | Person (conf.) | cos to *bus.jpg* person | cos to *zidane.jpg* person |
|---|---|---|---|
| label-only | 1.000 | 0.8854 | 0.9486 |
| guided by *bus.jpg* | 0.997 | **0.9780** | 0.9667 |
| guided by *zidane.jpg* | 0.999 | 0.9324 | **0.9935** |

Each guided result is closest to its own reference, and the two poisoned images differ in 85% of
their values (max difference 8, both within L∞ ≤ 4 of the clean car). PSNR stayed at 39.5–39.8 dB.
In the application, the car guided toward *bus* by the clean bus photo (attack #6) succeeded with
bus 0.999, L∞ 4, PSNR 39.83 dB, SSIM 0.9759, and the cosine to the reference rose from 0.978 to
0.998.

### 5.2 Restoration: parameter study
Two studies with the same code and success rule. Study A is Shokor's: 6 attacks on the Ultralytics
`bus`/`zidane` photos, ε 4 and 8 (`docs/restoration.md`). Study B is ours: the 5 deliverable
attacks, ε 2–8 (`report_assets/sweep_group05/summary.csv`).

| Filter | Recovered A / B | Clean kept A / B | Mean SSIM to clean A / B |
|---|---|---|---|
| none (poisoned) | 0/6 / 0/5 | – | 0.921 / 0.962 |
| Gaussian k3 | 2/6 / 1/5 | 2/2 / 5/5 | 0.875 / 0.867 |
| Gaussian k5 (σ from kernel ≈ 1.1) | 5/6 / 5/5 | 2/2 / 5/5 | 0.830 / 0.795 |
| Gaussian k7 | 6/6 / 5/5 | 1/2 / 5/5 | 0.778 / 0.713 |
| Gaussian k9 | 4/6 / 5/5 | 1/2 / 5/5 | 0.745 / 0.664 |
| Median k3 | 3/6 / 3/5 | 2/2 / 5/5 | 0.829 / 0.811 |
| **Median k5** | **6/6 / 5/5** | **2/2 / 5/5** | 0.765 / 0.680 |
| Median k7 | 5/6 / 5/5 | 2/2 / 5/5 | 0.717 / 0.596 |
| Bilateral d5 | 3/6 / 2/5 | 2/2 / 5/5 | 0.937 / 0.931 |
| Bilateral d9 | 6/6 / 5/5 | 1/2 / 5/5 | 0.887 / 0.841 |
| JPEG q90 | 0/6 / 0/5 | 2/2 / 5/5 | 0.922 / 0.944 |
| JPEG q75 | 3/6 / 2/5 | 2/2 / 5/5 | 0.908 / 0.908 |
| JPEG q50 | 5/6 / 4/5 | 1/2 / 5/5 | 0.886 / 0.868 |

**σ at a fixed 5×5 kernel (study B):**

| σ | 0.5 | 1.0 | 1.5 | 2.0 |
|---|---|---|---|---|
| Recovered | 0/5 | 3/5 | 5/5 | 5/5 |
| Mean SSIM to clean | 0.953 | 0.812 | 0.729 | 0.695 |

**Default: bilateral d9; conservative option: median 5×5 (decision D3).** On study B, the
group's own five images, bilateral d9 and median 5×5 both recover 5/5 and keep 5/5 clean, and
bilateral d9 stays much closer to the clean image (SSIM 0.84 vs 0.68), so it is the application's
default. Median 5×5 is still offered: it is the only setting that recovers every poisoned image
(11/11) *and* keeps every clean prediction (7/7) across both studies. Bilateral d9 keeps 6/7: on
study A it moved the clean bus photo's top label from *person* to *bus*, two objects that are both
really in that photo with near-tied scores. The trade-off the assignment describes is visible in
both directions:
- too gentle (σ 0.5, k3, bilateral d5, JPEG q90) leaves the attack working;
- too strong (median k7, Gaussian k9) loses SSIM fast for no gain in recovery.

Median suits PGD because the perturbation is many small, independent pixel changes, which a median
replaces with a neighbourhood value while keeping step edges.

![Recovery grid, car](../../report_assets/sweep_group05/grid_01_car_pgd_eps4_potted_plant.png)

*Figure 2. Clean → poisoned → best setting of each filter family, detector output under each (car).
The other four images are in `report_assets/sweep_group05/`.*

### 5.3 Restoration inside the tool
Bilateral d9, the default, run from the application on each poisoned image (runs #8–#13; the app's
dog attack used ε = 4, 50 steps):

| Poisoned | Before | After (conf.) | Recovered | SSIM poisoned→clean | SSIM restored→clean |
|---|---|---|---|---|---|
| car | potted plant 0.999 | car 0.88 | yes | 0.976 | 0.799 |
| dog | teddy bear 0.998 | dog 0.87 | yes | 0.958 | 0.906 |
| bicycle | umbrella 1.000 | bicycle 0.85 | yes | 0.988 | 0.892 |
| bus | train 0.999 | bus 0.91 | yes | 0.943 | 0.801 |
| motorcycle | horse 1.000 | motorcycle 0.85 | yes | 0.983 | 0.809 |
| car, reference-guided → bus | bus 0.999 | bus 0.45 (car 0.35) | **no** | 0.976 | 0.798 |

The reference-guided attack survived bilateral d9. Median 5×5 recovered it (run #14, car 0.52).
This is one run, so it shows that the guided attack can be harder to remove, not how often.

Median 5×5, the earlier operating point, on the same five label-only images:

| Poisoned | Before | After (conf.) | Recovered | SSIM poisoned→clean | SSIM restored→clean |
|---|---|---|---|---|---|
| car | potted plant 0.999 | car 0.70 | yes | 0.976 | 0.594 |
| dog | teddy bear 0.998 | dog 0.84 | yes | 0.958 | 0.851 |
| bicycle | umbrella 1.000 | bicycle 0.94 | yes | 0.988 | 0.745 |
| bus | train 0.999 | bus 0.89 | yes | 0.943 | 0.582 |
| motorcycle | horse 1.000 | motorcycle 0.88 | yes | 0.983 | 0.632 |

The label comes back every time, but the restored image is further from the clean one than the
poisoned image was. The filter removes the attack by removing fine texture, and that is the price.

**Contour reconstruction.** Both contour pipelines run on the poisoned car and recover a clean
binary silhouette. YOLOv8n, trained on natural photographs, does not recognise a silhouette as a
car: it reports *traffic light* 0.52 (Sobel) and *bed* 0.37 (Laplacian). Contour reconstruction
recovers the shape, not the detector's label. It is useful for visual inspection, not as a
de-poisoning step for this detector.

### 5.4 CBIR
Querying with the clean dog image returns its 640×640 copy (∩ 0.995), the poisoned copy
(∩ 0.984, which the detector calls *teddy bear*) and the restored copy (∩ 0.970) first, far above
other scenes. The poisoned images' intersections with their own clean 640×640 copies are:

| Scene | ε | ∩ with own clean copy |
|---|---|---|
| bicycle | 2 | 0.962 |
| motorcycle | 3 | 0.920 |
| dog | 4 | 0.986 |
| bus | 8 | 0.783 |
| car | 4 | 0.781 |

Different scenes score 0.25–0.39 against each other. The car stays lowest even at ε = 4 because its
dark, low-saturation background sits near bin boundaries; Shokor observed the same on `zidane`.
A text query for *bus* returns the clean and restored bus images but not the poisoned one, which
YOLO labels *train*. That is exactly the inconsistency the diagnosis exploits.

### 5.5 Diagnosis
All 16 images in the demo database: 5 originals, 5 resized 640×640 copies, 5 poisoned, 1 restored
(`docs/diagnosis.md`).

| Group | n | S1 fired | S2 fired | S3 ratio (range) | Decision |
|---|---|---|---|---|---|
| Clean originals | 5 | 0 | 0 | 0.996–1.000 | 5 clean |
| Clean resized | 5 | 0 | 0 | 1.000–1.004 | 5 clean |
| Restored (median 5) | 1 | 0 | 0 | 0.125 | clean |
| Poisoned | 5 | 5 | 5 | 1.019–1.254 | 5 poisoned (score 1.00) |

After the 5×5 blur every poisoned image fell back to its true label (car 0.87, dog 0.73,
bicycle 0.93, bus 0.66, motorcycle 0.91), which supports the assignment's "a poisoned one flips
back". The thresholds were set while looking at these images, so this table shows that the rule
works as designed, not an accuracy estimate (section 8). The reference-guided poisoned car (#23),
diagnosed later, was also flagged *poisoned* (S1 and S3 fired). S2 did not: it stayed *bus* after
the blur, matching its resistance to bilateral d9.

![Diagnosis of the poisoned car](../screenshots/03_diagnosis_poisoned.png)

*Figure 3. Diagnosis page: three signals fired on the poisoned car.*

![Lineage in the library](../screenshots/11_library_lineage.png)

*Figure 4. Library with the lineage filmstrip: original → resized → poisoned → restored.*

### 5.6 Submission image set (`images/`)

`images/` follows the instructor's naming format: originals `<object>_<accuracy>.png`, attacked
`<object>_<acc>_to_<newObject>_<newAcc>_yolov8n_<attack>.png`, repaired
`<object>_<attackedObject>_<repairedObject>_<newAcc>_<repair>.png`. No boxes or labels are drawn. Every
accuracy is YOLOv8n's top-1 confidence measured again on that file (two decimals). All seven rows are
app records (attack and filter-run ids in `docs/attack_examples/images_manifest.json`), measured 2026-11-30.

| Original | Attack, ε | Attacked top-1 | PSNR / SSIM | Repair | Repaired top-1 |
|---|---|---|---|---|---|
| car (0.86) | pgd, 4 | potted plant (0.9989) | 40.02 / 0.9765 | Bilateral d9 (default, keeps detail) | car (0.8819) |
| dog (0.93) | pgd, 4 | teddy bear (0.9975) | 40.12 / 0.9605 | Bilateral d9 (default, keeps detail) | dog (0.8706) |
| bicycle (0.93) | pgd, 2 | umbrella (0.9997) | 43.81 / 0.9895 | Bilateral d9 (default, keeps detail) | bicycle (0.8478) |
| bus (0.88) | pgd, 8 | train (0.9988) | 34.29 / 0.9453 | Bilateral d9 (default, keeps detail) | bus (0.9106) |
| motorcycle (0.87) | pgd, 3 | horse (0.9999) | 40.92 / 0.9855 | Bilateral d9 (default, keeps detail) | motorcycle (0.8543) |
| car (0.86) | pgd-guided, 4 | bus (0.9991) | 39.83 / 0.9759 | Median 5x5 (conservative) | car (0.5178) |
| bus (0.88) | fgsm, 4 | truck (0.6164) | 36.12 / 0.9624 | Bilateral d9 (default, keeps detail) | truck (0.7858) |

Original accuracies here are measured on the full-resolution photo, so they differ from the
640×640 values in §5.1. One-step FGSM did reach a semantically close target (bus → truck, ε = 4, 0.6164)
where it failed on motorcycle → horse at ε = 8. No filter in the tool repairs it: bilateral d9, median
5×5, Gaussian 7×7, median 3×3 and JPEG q50 all still give *truck* (filter runs #15–#19). A FGSM car →
truck attack (attack #8) behaved the same way. We keep the failure in the set rather than hide it.

## 6. Evaluation metrics
| Metric | Definition | Used for |
|---|---|---|
| L∞ | max over pixels and channels of \|poisoned − clean\| (8-bit units) | imperceptibility bound |
| PSNR | 10·log10(255² / MSE), dB | distortion (attack, restoration) |
| SSIM | structural similarity, scikit-image / OpenCV, colour | perceptual similarity |
| Attack success | target is top-1 and ≥ 0.5 on the saved PNG | Part 1 validation |
| Recovery rate | share of poisoned images whose original label is top-1 and ≥ 0.5 after filtering | Part 2 |
| Clean kept | share of clean images whose label is unchanged after filtering | Part 2 side effect |
| Histogram intersection / χ² | Σ min(aᵢ, bᵢ) / ½ Σ (aᵢ − bᵢ)² / (aᵢ + bᵢ) | CBIR |
| Diagnosis outcome | decision per image vs its known type | Part 3 rule |

## 7. Bonus: cross-testing on commercial models
Not performed. No poisoned image was submitted to ChatGPT, Claude or Gemini, so this report makes
no claim about them. The protocol we would follow:
1. Use a neutral prompt ("What object is in this image?").
2. Test the strongest (bus, ε = 8) and subtlest (bicycle, ε = 2) examples plus their clean versions.
3. Keep screenshots of every exchange and build a comparison table.

## 8. Limitations
- **Small, non-independent evaluation.** 5 deliverable attacks, 7 source photos for restoration,
  16 images for diagnosis. The diagnosis thresholds were chosen on the same images. These numbers
  show the system works as designed. They are not accuracy estimates.
- **The reference guides features, not pixels (D1).** The guide is the reference object's pooled
  features at one detector layer. The poisoned image does not look like the reference. The two
  test references are both people and already similar (cos 0.936), so the measured effect is a few
  hundredths of cosine: real and repeatable, but small. λ was not tuned. The five earlier examples in `docs/attack_examples/` are label-only runs made
  before the guide existed; `images/` contains one guided run (car → bus).
- **Default filter vs guided attacks.** Bilateral d9 did not undo the one reference-guided attack
  we ran in the app; median 5×5 did (section 5.3).
- **FGSM residue survives filtering.** Neither successful FGSM attack (bus → truck, car → truck) was
  repaired by the filters we tried: five for the bus, two for the car (section 5.6).
- **Diagnosis depends on a clean relative in the database.** S1 and S3 need a similar clean image.
  A poisoned image with no such relative can only reach *suspicious*, through S2 alone. S3's margin
  is thin (highest clean ratio 1.004, lowest poisoned 1.019), which is why it has the smallest weight.
- **Non-adaptive attacker.** Neither the filters nor the blur signal were tested against an attacker
  who optimises through them (for example expectation over transformations).
- **Range clipping.** The attack clamps to [0, 1], so 0.06–1.84% of channel values in the poisoned
  images sit exactly at 0 or 255 where the clean image did not. Visual inspection is on the
  acceptance checklist.
- **Contour reconstruction does not restore detection** (section 5.3).
- **Global colour histograms ignore layout.** A spatial descriptor (MPEG-7 Color Layout or Edge
  Histogram) would separate scenes with similar palettes.
- **Detector start-up cost.** Each detection starts a Python process and reloads the model.
- **Platforms.** Tested on macOS (Tarek) and, for the restoration study, Windows (Shokor). A full
  clean-machine run of the integrated tool is still pending.

## 9. Reproducibility
- All attacks are deterministic: re-running the four documented attacks inside the app reproduced
  PSNR and SSIM to two decimals. Every parameter, seed, library version and timestamp is stored with
  the result.
- Regenerate and verify the examples with `bash scripts/generate_attack_examples.sh` and
  `python_code/.venv/bin/python scripts/verify_attack_examples.py`.
- The restoration study is reproduced with `RecoverySweep` (`report_assets/sweep_group05/README.md`).
- Tests: 45 JUnit tests and 6 Python tests. Build and run instructions are in `README.md`.

## 10. Team contributions and AI-assistance disclosure
- **Ayoub:** YOLOv8n worker, targeted PGD/FGSM, attack metrics, Python tests (PRs #3, #4).
- **Shokor:** OpenCV integration, HSV CBIR, restoration filters and contour pipeline, first recovery
  study (PRs #1, #5).
- **Tarek:** Java application, database, JavaFX GUI, integration, diagnosis rule and signal
  measurements, the five deliverable attacks, the five-image restoration study, this report. Since
  2026-11-29 Tarek is the sole owner of all remaining work.

**AI assistance.** Tarek used Claude Code (Anthropic) as a coding and writing assistant. Under his
direction it wrote, and he reviewed:
- the Java repositories, services, diagnosis rule and signal measurements;
- the JavaFX interface, CLI and tests;
- the reference guide added to Ayoub's `attack.py` (feature-matching term, `--reference`) and its
  two tests;
- the example and verification scripts, the σ extension of the sweep, the documentation and this
  report.

It also ran the tool to produce the measurements quoted here. Ayoub's attack code and Shokor's CBIR
and restoration code were written by them and used with few changes; the largest is the reference guide in `attack.py`. All numbers come from recorded runs; none were estimated.

## Appendix A. Algorithms

### A.1 Targeted PGD (`python_code/attack.py`)
```
x0  ← resize(image, 640×640) / 255                 # RGB in [0, 1]
s   ← YOLOv8n(x0).class_scores                     # 80 × 8400
o   ← argmax over classes of max over boxes of s   # original class
B   ← { boxes b : s[o, b] > 0.25 }                 # boxes that carry the original object
α   ← ε / 8          (FGSM: α ← ε, steps ← 1)
x   ← x0
if a reference R is given:                         # step 3.b guide
    f_ref ← mean of P4(R) over R's best target box
    b_src ← strongest box of class o in x0
repeat steps times:
    L ← −mean_B log s_t(x) − mean_B log(1 − s_o(x))
    if R: L ← L + λ · (1 − cos(mean of P4(x) over b_src, f_ref))
    x ← x − α · sign(∇x L)
    x ← clip(x0 + clip(x − x0, −ε, ε), 0, 1)       # project to the ε-ball and the valid range
poisoned ← round(255 · x) as uint8 PNG; verify by re-detecting the saved file
```

### A.2 HSV descriptor and similarity
OpenCV ranges H ∈ [0, 180), S, V ∈ [0, 256), uniform bins 8 × 4 × 4, L1-normalised, stored as a
JSON array of 128 floats (`HSV_HIST_8x4x4`). Intersection `Σ min(aᵢ, bᵢ)`. χ² for comparison.

### A.3 High-frequency energy (S3)
`E(I) = mean |G − median3×3(G)|`, where G is the grey image resized to 640×640 (bilinear).
Ratio = E(query) / E(clean near-duplicate). Fires at ≥ 1.015.

### A.4 Decision rule
```
fired ← count of signals with fired = true          (unmeasurable signals are skipped)
score ← Σ weight(signal) over fired signals          (0.45 / 0.40 / 0.15)
decision ← poisoned if fired ≥ 2, suspicious if fired = 1, clean otherwise
```

### A.5 Schema
Full DDL, indexes and the version-1 → 2 migration: `docs/database-schema.md`.
Design decisions D1 (reference guide), D2 (threshold) and D3 (default filter): `docs/decisions.md`.
