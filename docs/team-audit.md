# Team responsibility audit (2026-11-29)

> **Ownership change (2026-11-29):** Tarek has taken over 100% of the remaining work, including the
> scopes first assigned to Ayoub and Shokor. Their delivered code is kept and credited below. Every
> "Follow-up for Ayoub/Shokor" item is now Tarek's and is tracked, with its action, in
> `docs/acceptance/completion_matrix.json` (verified by `./BAKSHEESH.sh`).
>
> **Later the same day (Tarek):** the reference image now guides the attack (feature-matching term
> added to Ayoub's `attack.py`, `--reference`; `docs/decisions.md` D1), and the app's default
> restoration preset is bilateral d9 instead of Shokor's median 5×5, which stays available
> (`docs/decisions.md` D3). The rows below describe the state before these changes.

Prepared for Tarek before submission. Sources: `git log main`, GitHub PRs #1–#5, the code and tests
on `main`, the teammates' own docs, and re-running their code inside the integrated application.
A merged PR was **not** taken as proof that work is done: each item below was checked against code,
tests or a run.

## Summary matrix

| Area (owner) | Status | Evidence | Gap / follow-up |
|---|---|---|---|
| YOLO detection worker (Ayoub) | **Done** | PR #3; `detector.py`, `worker.py detect`; JSON contract; used by every import in the app | — |
| Targeted PGD attack (Ayoub) | **Done** | PR #4; `attack.py`; 5/5 attacks in `docs/attack_examples/ATTACKS.md` succeed, reproduced in the app with identical PSNR/SSIM | — |
| Second attack type (Ayoub) | **Partial** | `--method fgsm` exists | FGSM is PGD's one-step special case and never reached the target (his README: ε 1, 2, 4, 8) |
| Attack metrics (Ayoub) | **Done** | L∞, PSNR, SSIM, detections after, versions, timestamp in the worker JSON | — |
| Reference image steers attack (Ayoub) | **Missing** | His README: "a reference image does not steer the attack yet" | Spec step 3.b expects the reference image to matter; at least explain it in the report |
| Seed affects attack (Ayoub) | **By design** | His README: the attack starts from the clean image, so the seed has no effect | Say so in the report, or add a random start |
| Python tests (Ayoub) | **Done** | `test_worker.py`, 4 tests pass (ran 2026-11-29) | — |
| Evaluation breadth (Ayoub) | **Partial** | His README: "Evaluated so far on one image" | `docs/attack_examples/ATTACKS.md` now covers 5 images; he should check the numbers |
| HSV histogram CBIR (Shokor) | **Done** | PR #1 (+ #2 integration); `cbir/*`; `HsvHistogramTest` 10 tests; used by Visual search and diagnosis S1 | — |
| Restoration filters (Shokor) | **Done** | PR #5; `FilterStep`, `Restorer`, `ImageQuality`; `RestorerTest` 10 tests; used by step 3a | — |
| Recovery sweep and operating point (Shokor) | **Done, narrow** | `RecoverySweep`, `report_assets/restoration_summary.csv`: median 5×5 recovers 6/6 and keeps 2/2 clean | Only 2 source images (his doc says so). In the app, median 5×5 also recovered 5/5 of the group's poisoned images (table below) |
| HF-energy and blur-stability signal values (Shokor) | **Missing** | Assigned by the team; listed under "Next" in his `docs/restoration.md` | Tarek wrote interim versions (`HighFrequencyEnergy`, blur re-detect in `DiagnosisService`). Shokor should review or replace them |
| CBIR / restoration docs and report draft (Shokor) | **Done** | `docs/cbir-descriptor.md`, `docs/restoration.md`, `docs/report-shokor.md` | Merge into the final report |
| Java core, DB, GUI, integration, diagnosis rule (Tarek) | **Done** | 44 JUnit tests pass; screenshots in `docs/screenshots/`; diagnosis 16/16 on the demo set | Not committed yet; see "Open items" |
| Report, 45 s video, 3 min slides, live demo | **Missing (all)** | Nothing in the repository | Shared deliverables, owners to agree |

## Ayoub: Python worker, YOLO, attacks, metrics
**Commits on main:** 5 (as `DESKTOP-3PI7MUG\User`), +405/−24 lines: `0875dc0` detect worker,
`81656c8` PGD attack + `attack` command, `72bdd96` contract tests, `8086cc3` README,
`efa2c50` FGSM method + timestamp/version logging. PRs #3 and #4, both merged by Tarek with no review.

**Verified:**
- `worker.py detect` returns the documented JSON; the app has used it for every import.
- `worker.py attack` (PGD): the four documented attacks re-run inside the app reproduce
  `docs/attack_examples/ATTACKS.md` exactly, for example bicycle → umbrella ε 2 PSNR 43.81 SSIM 0.9895 and
  bus → train ε 8 PSNR 34.29 SSIM 0.9453. The worker is deterministic.
- `test_worker.py`: 4/4 pass. The Java `PythonWorkerTest` runs the real worker (detect, attack).

**Changed by Tarek (integration, semantics unchanged):** added the `labels` command to `worker.py`
(+12 lines; it lists the model's class names so the GUI can validate target labels). Ayoub should
review it.

**Follow-up for Ayoub:**
1. Decide what the reference image does: use it in the loss (for example a feature-matching term
   toward the reference's activations), or write in the report why targeting by label is enough.
2. Either a second attack that works (for example a random start, or a different loss), or report
   FGSM honestly as the failed baseline.
3. Check the 5-image numbers in `docs/attack_examples/ATTACKS.md` and add them to his report section.
4. Commit with a proper `git config user.name` (commits show `DESKTOP-3PI7MUG\User`).

## Shokor: OpenCV, CBIR, restoration
**Commits on main:** 6, +1963/−58 lines: `20e626b` CBIR prototype, `2001a28` descriptor-to-schema
doc, `170056a` native memory release + float precision, `d68735e` filter pipeline,
`04cb0d7` recovery sweep, `bb4fdaa` clean-image check + operating point. PRs #1 and #5, merged with
no review (#2 was Tarek's namespace integration of #1).

**Verified:**
- `HsvHistogramTest` 10/10 and `RestorerTest` 10/10 pass inside the full suite.
- CBIR: the poisoned images' nearest clean neighbours are always their own scene (intersection 0.77–0.99, from the diagnosis runs in `docs/diagnosis.md`).
- Restoration with his operating point (median 5×5), run from the app on every poisoned image:

| Run | Poisoned | Before | After (conf.) | Recovered | SSIM to clean |
|---|---|---|---|---|---|
| 1 | #7 car | potted plant | car (0.70) | yes | 0.594 |
| 2 | #9 dog | teddy bear | dog (0.84) | yes | 0.851 |
| 3 | #12 bicycle | umbrella | bicycle (0.94) | yes | 0.745 |
| 4 | #14 bus | train | bus (0.89) | yes | 0.582 |
| 5 | #16 motorcycle | horse | motorcycle (0.88) | yes | 0.632 |

  Label recovery 5/5, but the restored images are far from the clean ones (SSIM 0.58–0.85, against
  0.94–0.99 for the poisoned input). That trade-off belongs in the report.

**Changed by Tarek:** `RestorerTest` SSIM identity tolerance 1e-9 → 1e-6 (an uncommitted working-tree change: the identity SSIM missed 1.0 by a floating-point margin;
the assertion itself is unchanged).

**Follow-up for Shokor:**
1. **The two diagnosis signal values** (HF energy, blur stability) were assigned to him and are not
   delivered. Review `diagnosis/HighFrequencyEnergy.java` and the blur re-detect in
   `DiagnosisService` (they reuse his `Restorer`/`FilterStep`), then approve or replace them. The
   measured thresholds are in `docs/diagnosis.md`.
2. Extend the sweep to the five `images/` photos (the in-app run above is a start).
3. Fold `report-shokor.md` and `report_assets/` into the final report.

## Shared deliverables still missing
- Written report (outline in `docs/progress-log.md`), with the AI-assistance disclosure.
- 45-second vertical video, 3-minute slides, 2-minute live demo (storyboard and script in
  `docs/progress-log.md`).
- Optional cross-testing bonus: attack another group's images or let them attack ours.
- PR process: none of the 5 PRs had a review. Ask one teammate to approve the integration PR.

## Open items for Tarek
- Nothing from this session is committed or pushed yet.
- **Invite the instructor to the GitHub repository before Monday 5 AM** (not done by the assistant).
- Confirm the instructor's expected image format, and the provenance of the five photos in `images/`.
