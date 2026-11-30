# Manual acceptance checklist

Tarek performs every step himself, on the real application, and ticks the box (`[x]`) only after
seeing the result. `BAKSHEESH.sh` fails while any box is unticked or the sign-off is empty.
Automated tests cannot judge usability or what the screen actually shows.

Run `cd java_code && ./mvnw javafx:run` on the current database (`data/`); do not delete or move it,
it holds the recorded results. A fresh install is checked separately (matrix row R.CLEAN).
What was already verified automatically for each item is in `checklist_audit.md`; the box is
ticked only for what you saw on screen.

## GUI
- [ ] gui: the window opens, every page in the top bar opens without an error, text is readable
- [ ] gui: a long job (attack) shows the busy overlay and the app stays responsive afterwards

## Ingest
- [ ] import: *Import images* with the five originals in `images/` (`<object>_<accuracy>.png`); five originals appear in the library
- [ ] detect: each original shows YOLO boxes and labels (car, bicycle, bus, dog, motorcycle)
- [ ] import: importing `car.jpg` a second time is reported as already present (no duplicate)

## Poison (step 3b)
- [ ] attack: car, type `bus`, *Search references* lists clean images containing a bus, select the bus photo
- [ ] attack: *Run attack* (PGD, ε 4) succeeds; clean, poisoned and ×20 difference are shown with PSNR/SSIM
- [ ] attack: the results show *Reference guide* with the reference id and a feature cosine that rose

## Diagnose (step 2)
- [ ] diagnos: the poisoned car is diagnosed *poisoned* and each signal shows its value
- [ ] diagnos: the original car is diagnosed *clean*

## Restore (step 3a)
- [ ] restor: the default preset is *Bilateral d9*; a label-only poisoned image restored with it gives its original label; before/after shown
- [ ] restor: *Median 5x5 (conservative)* restores the reference-guided poisoned car to *car*
- [ ] restor: one contour pipeline (Sobel or Laplacian → Otsu → close → open) runs and its step log is stored

## Retrieval (CBIR)
- [ ] cbir: *Visual search* by image returns the same scene first, with intersection scores
- [ ] cbir: search by text label `car` returns the car images

## Browse and audit (step 4)
- [ ] lineage: the filmstrip shows original → resized → poisoned → restored for the car
- [ ] lineage: the library status filter (clean / poisoned / restored / flagged) changes the list
- [ ] audit: the Audit log lists the attack, the filter run with ordered operations, and the diagnoses

## Images
Rule (assignment PDF p. 1, the only format source): 8-bit unsigned RGB in [0, 255], no clipping
artifacts, no visible saturation. The 8-bit/RGB/[0, 255] part is checked by `BAKSHEESH.sh`; this
item is the visual part.

- [ ] Each attacked PNG in `images/` looks visually convincing next to its clean
      parent at 100% zoom, with no visible saturation or clipping (see measured values in
      `docs/acceptance/image_format.md`)

## Sign-off
Reviewed by: 
Date: 
