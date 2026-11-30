# GUI screenshots

Genuine captures of the running JavaFX application (1440×900 scene snapshots), produced by the
scripted walkthrough in `java_code/src/main/java/com/mdib/app/Tour.java`. The tour drives the real
window by firing the screens' own buttons; every step hits the SQLite database and the Python worker
(YOLOv8n). Nothing is mocked. Starting data: the five source photos (now `images/<object>_<accuracy>.png`) imported via the CLI,
plus one attack (car → potted plant, PGD ε=4/255, 50 steps), which produced images #6 (640² clean)
and #7 (poisoned).

Regenerate (macOS/Linux):

```bash
cd java_code
MDIB_TOUR=1 ./mvnw -q javafx:run
```

While using the app normally, F12 saves the current window to this folder.

| File | Screen | What it shows |
|---|---|---|
| `01_dashboard.png` | Overview | Record counts, the latest attack's clean / poisoned / ×20 difference triplet with ε, PSNR, SSIM; lineage filmstrip of #7 at the bottom |
| `02_library_detail.png` | 1 · Ingest (library) | Image grid with type/status tags; inspector for #7 with YOLO boxes, actions, diagnosis, detections |
| `03_diagnosis_poisoned.png` | 2 · Diagnose | #7 flagged poisoned: 3 of 3 signals fired (CBIR cluster 'car' vs detector 'potted plant', label flip under blur, HF energy ratio 1.047) |
| `04_diagnosis_clean.png` | 2 · Diagnose | #1 (original car) diagnosed clean: all three signals consistent |
| `05_attack_config.png` | 3b · Poison | Dog #4 as source, target 'teddy bear', reference search by text, PGD parameters |
| `06_attack_result.png` | 3b · Poison | Live PGD run: clean 640² / poisoned / ×20 difference with detections, full metrics |
| `07_restoration.png` | 3a · Restore | Median 5×5 on #7: label returns to 'car'; before/after, SSIM/PSNR, ordered filter log |
| `08_search_by_image.png` | Visual search | Query by image #1, ranked by HSV histogram intersection with χ² for comparison |
| `09_audit_log.png` | 4 · Audit | Attack table with every parameter and metric (restorations and diagnoses on the other tabs) |
| `10_settings.png` | Settings | Environment checks (Java, OpenCV, SQLite, Python venv, YOLO weights), storage layout, usage guide |
| `11_library_lineage.png` | 1 · Ingest (library) | Dog #4 selected; filmstrip shows #4 original → #8 resized → #9 poisoned |
| `12_overview_latest_attack.png` | Overview (scrolled) | Procedure list and the latest records grid |
