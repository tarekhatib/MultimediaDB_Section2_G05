# Design decisions

## D1. The reference image guides the attack through a feature-matching term
**Decided by:** Tarek (sole owner), 2026-11-29. Replaces the earlier D1 of the same day, which
recorded the reference without using it.

**What the assignment asks (Part 3, step 3.b):** the user types a target label, the tool searches
the database by text, the user selects one reference image, and the Part 1 attack runs "using that
reference as the target guide".

**What the tool does:**
1. The user types the target label. It is validated against YOLOv8n's 80 class names
   (`worker.py labels`).
2. The tool searches the database by detected label and lists clean images that contain the target
   (*Search references* in step 3b). The user selects one. `AttackService` refuses a poisoned
   reference and passes the file to the worker (`--reference`). Its id is stored in
   `attacks.reference_image_id`.
3. The worker (`python_code/attack.py`) runs YOLOv8n on the reference, takes its highest-confidence
   box with the target label (and fails with "does not contain" if there is none), and mean-pools the
   detector's P4 feature map (`model.18`, 128 channels, stride 16) over that box: `f_ref`.
4. PGD minimises, inside the same L∞ ball of radius ε,

   `L = L_class + λ · (1 − cos(f_src(x), f_ref))`, with λ = 1 (`REF_WEIGHT`, `--ref-weight`)

   where `L_class` is the existing targeted class loss and `f_src(x)` is the P4 features pooled over
   the source's strongest original-class box. The class term makes the detector say the target. The
   feature term pulls the source object's features toward the *selected* reference object's.
5. The result's `guide` block records the reference, its box and confidence, λ, the layer, the
   source box and the cosine to the reference before and after. The attack type becomes
   `pgd_targeted_reference_guided`. With no reference (or λ = 0) the attack is exactly the earlier
   label-only one: the committed car example is reproduced pixel for pixel.

**Evidence (measured 2026-11-29):**
- `test_worker.test_the_reference_image_guides_the_attack`: car → person at ε = 4 with two
  different references (Ultralytics' public `bus.jpg` and `zidane.jpg` samples). Both attacks
  succeed with L∞ ≤ 4; the two poisoned images differ; each ends closer, in feature space, to its
  own reference than to the other (bus guide: cos to bus 0.978 vs label-only 0.885; zidane
  guide: cos to zidane 0.994 vs label-only 0.949).
- `test_worker.test_reference_without_the_target_is_rejected`: a reference with no target is refused.
- `WorkflowTest.attackDiagnoseRestoreKeepsFullLineage`: the service sends the selected reference's
  file to the worker and refuses a poisoned one.
- In-app run: `attacks` #6, car #1 → **bus** guided by the clean bus photo #3. Success (bus 0.999
  after), L∞ 4, PSNR 39.83 dB, SSIM 0.9759, cos to reference 0.978 → 0.998. Stored as image #23.

**Limitations:**
- The guide is the reference's *object features* at one detector layer, not its pixels. The
  poisoned image does not look like the reference; ε = 4/255 does not allow that.
- The two references in the test are both people and already close in feature space
  (cos 0.936 between them), so the measured difference is a few hundredths of cosine. It is
  real and repeatable but small.
- λ = 1 was chosen so both terms are of similar size; it was not tuned.
- The five earlier examples in `docs/attack_examples/` are label-only runs (made before this change) and
  stay as they are. The guided run is recorded separately.

## D2. Success threshold: target is the top detection with confidence ≥ 0.5
**Decided by:** Tarek (sole owner), 2026-11-29. Defined in `python_code/attack.py`
(`SUCCESS_THRESHOLD = 0.5`); the same value decides "recovered" after restoration.

**Rule:** an attack succeeds when, after re-running YOLOv8n on the *saved* 8-bit PNG, the target
label is the **highest-confidence** detection and its confidence is **≥ 0.5**. A restoration
recovers when the original label is again the top detection with confidence ≥ 0.5.

**Why 0.5** (measured values from `docs/attack_examples/ATTACKS.md`, 2026-11-29):
- YOLOv8n reports any box above 0.25 (`detector.py` default). A target at 0.3 could be a
  marginal box next to a stronger true one. Requiring top-1 **and** at least 0.5 means the model
  prefers the false label and is more confident than not.
- The clean images' own labels score 0.67–0.92 at 640×640, so 0.5 sits below what the detector
  gives genuine objects in this set. A success means the target is held with the confidence of a
  real detection.
- The decision is not sensitive to the exact value. Every deliverable attack reached
  0.87–0.9999 on the target, so any threshold from 0.5 up to 0.87 gives the same five successes.
  The failed FGSM run left the top label at *motorcycle* (0.63), so it fails at any threshold.
- Checking the saved PNG, not the float tensor, makes sure 8-bit rounding has not undone the attack.

## D3. Default restoration preset: bilateral d9 (median 5×5 kept as the conservative option)
**Decided by:** Tarek (sole owner), 2026-11-29. Replaces Shokor's operating point (median 5×5) as the
app's default; `RestorationService.PRESETS` lists bilateral d9 first, and the CLI's `restore <id>`
uses it when no preset index is given (`restore <id> 1` is median 5×5).

**Why** (`report_assets/sweep_group05/summary.csv`, the group's five attacked images):

| Filter | Poisoned recovered | Clean kept | Mean SSIM to clean |
|---|---|---|---|
| bilateral d9 (σ 75/75) | 5/5 | 5/5 | 0.8412 |
| median 5×5 | 5/5 | 5/5 | 0.6798 |

Both recover everything. Bilateral d9 stays much closer to the clean image, so restored images
keep more detail for retrieval and for a person looking at them.

**Run from the app on the poisoned images (2026-11-29, runs #8–#13):** label-only attacks #7, #9,
#12, #14, #16 all recovered (car 0.882, dog 0.871, bicycle 0.848, bus 0.911, motorcycle 0.854;
SSIM to clean 0.80–0.91). The reference-guided image #23 was **not** recovered (bus 0.448, car
0.347). Median 5×5 recovered it (run #14, car 0.518).

**Caveats, kept in the report:**
- In Shokor's earlier study (`report_assets/restoration_summary.csv`, 2 source images) bilateral d9
  turned one *clean* bus photo into another label, so across both studies it keeps 6/7 clean
  images; median 5×5 keeps 7/7.
- The reference-guided attack resists bilateral d9 in the one run above. One run is not a rate.
- The median preset stays in the list, so a user can switch with one click.

## D4. Image-format source and scope of the source photos
**Decided by:** Tarek (sole owner), 2026-11-30.

- The assignment PDF (p. 1, *Scope and Constraints*) is the only and authoritative source for the
  image format. There is no other instructor message. No extra format rules are assumed.
- The photos' origin and licence are not a requirement of the professor. They are not tracked and
  do not block acceptance.
- Where this is shown: `docs/acceptance/image_format.md`; the format itself is checked by
  `BAKSHEESH.sh` (uint8, 3-channel, L∞ ≤ ε) and by the visual item on the acceptance checklist.
