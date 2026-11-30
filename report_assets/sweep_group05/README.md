# Recovery sweep on the group's five attacked images (2026-11-29)

Inputs: the five earlier example attacks in `docs/attack_examples/` (poisoned PNG + clean 640x640 parent from
`docs/attack_examples/attack_details/`). Same detector (YOLOv8n), recovery = original label is the top
detection with confidence >= 0.5 (decision D2). Every filter is also run on the five clean
parents ("clean_kept" = label unchanged).

Filters: Gaussian k3-k9 (sigma from the kernel), Gaussian k5 with sigma 0.5/1.0/1.5/2.0,
median k3-k7, bilateral d5/d9, JPEG q90/75/50 (`RecoverySweep.CANDIDATES`).

- `summary.csv`: one row per filter (recovery rate, clean kept, mean SSIM/PSNR to the clean image)
- `recovery.csv`: one row per image x filter
- `grid_*.png`: clean | poisoned | best setting of each filter family, detector label under each

Reproduce from the repository root (the input JSONs are the files in `docs/attack_examples/attack_details/0[1-5]_*.json`
with `images.clean` / `images.poisoned` pointed at the copies in `docs/attack_examples/`):

    java_code/mvnw -f java_code/pom.xml compile exec:java \
      -Dexec.mainClass=com.mdib.restoration.RecoverySweep -Dexec.args="<attack-json-folder> <output-folder>"

Decision from this sweep: bilateral d9 (5/5 recovered, 5/5 clean kept, SSIM 0.8412) is the app's
default restoration preset; median k5 (5/5, 5/5, SSIM 0.6798) is kept as the conservative option
(`docs/decisions.md`, D3).
