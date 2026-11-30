# Checklist audit (2026-11-30)

For each of the 19 items in `acceptance_checklist.md`: what code, tests, files or the database
already show (**automated**, re-checkable), and what only Tarek can confirm on screen (**manual**).
No box is ticked here; the checklist is ticked and signed by Tarek only.

Sources: JUnit (45) and Python (6) tests, `data/mdib.db`, CLI runs on 2026-11-29/30, the
GUI tour screenshots in `docs/screenshots/` (taken 2026-11-29, before the reference guide and
the bilateral default existed).

| # | Item | Automated evidence | Manual part (Tarek) |
|---|---|---|---|
| 1 | Every page opens, text readable | `MDIB_TOUR=1` drove all pages; 12 screenshots | readability, no error dialog |
| 2 | Busy overlay on attack, app responsive | – | watch it during the GUI attack |
| 3 | Import five images | DB #1–#5 originals; `WorkflowTest.importCopiesDetectsIndexesAndDeduplicates` | the GUI import dialog (only if you re-import) |
| 4 | YOLO boxes and labels on originals | DB top labels car 0.859, bicycle 0.929, bus 0.883, dog 0.930, motorcycle 0.869 | boxes drawn on the image |
| 5 | Duplicate import reported | same test asserts `alreadyPresent` | the message in the GUI |
| 6 | Text search lists bus references; select bus photo | `search-text bus` lists clean #3, #13; GUI filter is clean-only (`queryByLabel(t, true)`) | do it in the GUI |
| 7 | Guided attack succeeds, 3 images + PSNR/SSIM | CLI attack #6 (car → bus, ref #3): success, PSNR 39.83, SSIM 0.9759 | do it in the GUI |
| 8 | *Reference guide* row, cosine rose | `test_worker.test_the_reference_image_guides_the_attack`; attack #6 cos 0.978 → 0.998 | read the row in the GUI result |
| 9 | Poisoned car → *poisoned*, signal values | diagnoses #1, #9 (image #7, score 1.0); #19 (guided #23, 0.6) | values shown on the page |
| 10 | Original car → *clean* | diagnoses #2, #3 (image #1, score 0) | the page |
| 11 | Default preset bilateral d9 restores a label-only image | `WorkflowTest.bilateralD9IsTheDefaultRestorationPreset`; filter runs #8–#12 all recovered | preset pre-selected; before/after shown |
| 12 | Median 5×5 restores guided car to *car* | filter run #14: bus → car 0.518, recovered | the page |
| 13 | Contour pipeline runs, steps stored | filter runs #6, #7 with ordered steps; `RepositoriesTest.filterRunKeepsOperationOrder` | the step log on screen |
| 14 | Visual search: same scene first | `search-image 1`: #6 (same scene, 640²) first, intersection 0.9826; `WorkflowTest.retrievalRanksNearDuplicatesFirst` | the GUI result grid |
| 15 | Text search `car` returns car images | `search-text car`: #1, #6, #10, #30 (+ images that also contain a car) | the GUI |
| 16 | Filmstrip original → resized → poisoned → restored | `lineage`: #1 → #6 → #7 → #24 (and #23 → #29/#30); `RepositoriesTest.lineageAncestryAndDescendants` | the filmstrip |
| 17 | Status filter changes the list | `RepositoriesTest.statusIsDerivedFromTypeAndLatestDiagnosis` | the filter control |
| 18 | Audit log lists attack, filter run, diagnoses | DB: 6 attacks, 14 filter runs, 19 diagnoses | the Audit page |
| 19 | Five poisoned PNGs visually clean | `image_inspection.md` (format, L∞ = ε, saturation analysis, maps); BAKSHEESH gate re-measures | your visual verdict (note: bus ε = 8 grain at 200%) |

Every automated check above passed. Nothing in this table was found broken. The screenshots
predate the guided attack and the bilateral default, so items 7, 8, 11 and 12 have no screen
evidence yet.
