# Progress log and presentation material

## Log
| Date | Who | What |
|---|---|---|
| 2026-11-22 | Tarek | Maven/JavaFX project, wrapper, architecture and team docs, `mdib` namespace |
| 2026-11-22 | Shokor | OpenCV setup, HSV histogram CBIR prototype + tests (PR #1, integrated via #2) |
| 2026-11-23 | Ayoub | YOLOv8n detect worker with JSON output (PR #3) |
| 2026-11-28 | Ayoub | Targeted PGD attack, FGSM, worker `attack` command, tests, README (PR #4) |
| 2026-11-29 | Shokor | Restoration filter pipeline, recovery sweep, operating point (PR #5) |
| 2026-11-29 | Tarek (+ AI assistant) | Five attacked examples in `images/`; repositories, schema v2 + migration; services; diagnosis rule; JavaFX application (lab console UI); CLI; tests 44/44; screenshots; docs; team audit |

Measured on 2026-11-29 (details in `diagnosis.md` and `team-audit.md`):
- 5/5 targeted PGD attacks succeed (ε 2–8, PSNR 34–44 dB, SSIM 0.93–0.99).
- Diagnosis: 5/5 poisoned images flagged, 11/11 clean images clean.
- Restoration (median 5×5): 5/5 poisoned images back to the original label.

## AI-assistance disclosure
Tarek used Claude Code (Anthropic) as a coding assistant on the integration branch. Under his
direction it wrote and he reviewed: the Java repositories, services, diagnosis rule and interim
HF/blur measurements, the JavaFX GUI and theme, the CLI and screenshot tour, the Java tests, the
attack-example scripts and documentation, and these docs. It also ran the application and recorded
the measurements quoted here. It did not write Ayoub's attack/detector code or Shokor's CBIR and
restoration code, apart from the two small changes listed in `team-audit.md`. Ayoub and Shokor
should add their own disclosure if they used AI tools. Put a short version of this paragraph in
the report.

## Report outline (suggested)
1. Introduction: adversarial poisoning of detectors and why a multimedia database needs lineage.
2. System overview: architecture diagram, technologies, the Java/Python split (`architecture.md`).
3. Database design: schema, lineage, derived status, transactions (`database-schema.md`).
4. Part 1, attack (Ayoub): PGD/FGSM on YOLOv8n, ε bound, metrics, the 5 examples, failures (FGSM).
5. Part 2, restoration (Shokor): filters, edge/morphology chains, the sweep, the operating point,
   the SSIM trade-off.
6. CBIR (Shokor): HSV 8×4×4 histogram, intersection, retrieval examples.
7. Diagnosis (Tarek): three signals, rule, evaluation table, limitations (`diagnosis.md`).
8. Application: the workflow with screenshots (`docs/screenshots/`).
9. Testing: unit, integration, real-worker tests; how to reproduce.
10. Limitations and future work: tiny dataset, non-adaptive attacker, reference image unused.
11. Team contributions and AI disclosure.

## Live demo script (2 minutes)
| Time | Action | Say |
|---|---|---|
| 0:00 | Overview page with the latest attack triplet | "Clean, poisoned, difference ×20: ε = 4/255, invisible, but YOLO now says potted plant." |
| 0:15 | Ingest → select the car; show boxes and the filmstrip | "Every version is a row linked to its parent." |
| 0:30 | Diagnose the poisoned car → *poisoned 3/3* | "CBIR cluster says car, blur flips it back, extra high-frequency energy." |
| 0:50 | Diagnose the original → *clean* | "Same rule, no signal fires." |
| 1:00 | Restore → Median 5×5 → *car* recovered | "The filter chain and metrics are logged." |
| 1:20 | Poison → dog, target `teddy bear`, search references, run (prepared ε 4 / 50 steps, ~20 s) | "A targeted attack chosen from the GUI." |
| 1:45 | Audit log, then Visual search by image | "Everything is queryable: attacks, filters, diagnoses, similar images." |

Back-up: if the live attack is slow, open the existing dog attack (#9) from the Audit log.

## 45-second vertical video (storyboard, 9:16)
| Sec | Shot | Caption |
|---|---|---|
| 0–5 | Car photo, YOLO box "car" | "An AI sees a car." |
| 5–12 | Poisoned car, box "potted plant", then the ×20 difference | "We change pixels by at most 4/255…" |
| 12–20 | Diagnose page: three signals fire | "…our system notices." |
| 20–28 | Restore: median filter, box "car" again | "One filter brings the car back." |
| 28–38 | Filmstrip and Audit log | "Every step is stored with its lineage." |
| 38–45 | Overview + team names | "MDIB · Group 05" |
Record at 1080×1920: crop the 1440×900 window, or set a 900×1600 window and use F12 stills for B-roll.

## 3-minute presentation (slides)
1. Title, team, roles (10 s)
2. Problem: adversarial examples against detectors (20 s)
3. Architecture and database (30 s)
4. Attack results: triplet + table (30 s, Ayoub)
5. Restoration results: sweep + operating point (30 s, Shokor)
6. Diagnosis rule + evaluation table (30 s, Tarek)
7. Application screenshots / workflow (20 s)
8. Limitations, what we learned (10 s)
