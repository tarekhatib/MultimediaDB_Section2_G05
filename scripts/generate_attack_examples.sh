#!/usr/bin/env bash
# Regenerates the five mandatory attacked examples with Ayoub's worker.
# Run from the repository root:  bash scripts/generate_attack_examples.sh
# Every run writes (to docs/attack_examples/attack_details/) the clean 640x640 parent, the poisoned image, the x20 difference map
# and the worker's full JSON result (parameters, metrics, versions, timestamp).
set -euo pipefail

PY="${PYTHON:-python_code/.venv/bin/python}"
[ -x "$PY" ] || PY="python_code/.venv/Scripts/python.exe"
OUT="${OUT_DIR:-docs/attack_examples/attack_details}"
mkdir -p "$OUT"

run() {   # name source target method epsilon steps seed
  local name=$1 src=$2 target=$3 method=$4 eps=$5 steps=$6 seed=$7
  echo ">> $name: $src -> '$target' ($method, eps=$eps/255, steps=$steps, seed=$seed)" >&2
  "$PY" python_code/worker.py attack --input "$src" --target "$target" --out-dir "$OUT" \
      --method "$method" --epsilon "$eps" --steps "$steps" --seed "$seed" > "$OUT/$name.json" || true
}

run 01_car_pgd_eps4_potted_plant     docs/attack_examples/car.jpg        "potted plant" pgd  4  50  0
run 02_bicycle_pgd_eps2_umbrella     docs/attack_examples/bicycle.jpg    "umbrella"     pgd  2 100  0
run 03_bus_pgd_eps8_train            docs/attack_examples/bus.jpg        "train"        pgd  8  50  0
run 04_dog_pgd_eps6_teddy_bear       docs/attack_examples/dog.jpg        "teddy bear"   pgd  6  30  0
run 05_motorcycle_pgd_eps3_horse     docs/attack_examples/motorcycle.jpg "horse"        pgd  3  75  7
# Comparison only (not a deliverable): one-step FGSM did not reach the target.
run 06_motorcycle_fgsm_eps8_horse    docs/attack_examples/motorcycle.jpg "horse"        fgsm 8   1  0

# The five deliverables sit directly in images/ next to their clean sources.
for f in car_poisoned_pgd_potted_plant_eps4 bicycle_poisoned_pgd_umbrella_eps2 bus_poisoned_pgd_train_eps8 \
         dog_poisoned_pgd_teddy_bear_eps6 motorcycle_poisoned_pgd_horse_eps3; do
  mv "$OUT/$f.png" "images/$f.png"
done
