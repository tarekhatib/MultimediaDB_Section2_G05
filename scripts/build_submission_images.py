"""Builds images/ in the instructor's naming format from the app's own records.

    original:  <object>_<accuracy>.png                                       e.g. car_0.92.png
    attacked:  <object>_<acc>_to_<newObject>_<newAcc>_<model>_<attack>.png    e.g. car_0.92_to_cat_0.85_yolov8n_fgsm.png
    repaired:  <object>_<attackedObject>_<repairedObject>_<newAcc>_<repair>.png e.g. car_cat_car_0.89_bilateral-d9.png

Every accuracy in a file name is measured here by running YOLOv8n again on that exact file
(top-1 detection, two decimals). Nothing is drawn on the images. Multi-word labels use hyphens
("potted plant" -> "potted-plant") because "_" separates the fields.

Inputs are the app's database rows (attacks, filter_runs) and files under data/, which are not
in git. Run from the repository root with the Python worker's venv:

    python_code/.venv/bin/python scripts/build_submission_images.py [--data-root <folder with data/>]
"""
import argparse
import json
import shutil
import sqlite3
import sys
from pathlib import Path

import cv2

REPO = Path(__file__).resolve().parents[1]
MODEL = "yolov8n"

# (attack id, filter run id, attack name, repair name); ids are rows of data/mdib.db
CASES = [
    (1, 8, "pgd", "bilateral-d9"),
    (2, 9, "pgd", "bilateral-d9"),
    (3, 10, "pgd", "bilateral-d9"),
    (4, 11, "pgd", "bilateral-d9"),
    (5, 12, "pgd", "bilateral-d9"),
    (6, 14, "pgd-guided", "median-5x5"),
    (7, 15, "fgsm", "bilateral-d9"),
]


def tag(label):
    return label.replace(" ", "-")


def top1(path):
    from detector import detect
    dets = detect(str(path))
    if not dets:
        return None, 0.0
    d = max(dets, key=lambda x: x["confidence"])
    return d["label"], d["confidence"]


def conf_of(path, label):
    from detector import detect
    return max((d["confidence"] for d in detect(str(path)) if d["label"] == label), default=0.0)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data-root", default=str(REPO), help="folder that holds data/mdib.db")
    args = ap.parse_args()
    data_root = Path(args.data_root).resolve()
    sys.path.insert(0, str(REPO / "python_code"))

    out = REPO / "images"
    clean_dir = REPO / "docs/attack_examples/clean640"
    out.mkdir(exist_ok=True)
    clean_dir.mkdir(parents=True, exist_ok=True)
    db = sqlite3.connect(data_root / "data/mdib.db")
    path_of = lambda i: data_root / db.execute("select file_path from images where id=?", (i,)).fetchone()[0]

    originals, rows = {}, []
    for attack_id, run_id, attack_name, repair_name in CASES:
        src_id, poisoned_id, ref_id, attack_type, target, eps, params = db.execute(
            "select source_image_id, output_image_id, reference_image_id, attack_type, target_label,"
            " epsilon, parameters_json from attacks where id=?", (attack_id,)).fetchone()
        p = json.loads(params)
        run_src, restored_id, metrics = db.execute(
            "select source_image_id, output_image_id, metrics_json from filter_runs where id=?",
            (run_id,)).fetchone()
        if run_src != poisoned_id:
            raise SystemExit(f"filter run {run_id} does not restore attack {attack_id}")
        obj = p["original_label"]

        if src_id not in originals:                      # original: decoded JPG pixels saved as PNG
            tmp = out / f"_tmp_{src_id}.png"
            cv2.imwrite(str(tmp), cv2.imread(str(path_of(src_id))))
            acc = conf_of(tmp, obj)
            name = f"{tag(obj)}_{acc:.2f}.png"
            tmp.rename(out / name)
            originals[src_id] = (name, acc)
        orig_name, orig_acc = originals[src_id]

        poisoned = path_of(poisoned_id)
        new_obj, new_acc = top1(poisoned)
        att_name = f"{tag(obj)}_{orig_acc:.2f}_to_{tag(new_obj)}_{new_acc:.2f}_{MODEL}_{attack_name}.png"
        shutil.copyfile(poisoned, out / att_name)

        restored = path_of(restored_id)
        rep_obj, rep_acc = top1(restored)
        rep_name = f"{tag(obj)}_{tag(new_obj)}_{tag(rep_obj)}_{rep_acc:.2f}_{repair_name}.png"
        shutil.copyfile(restored, out / rep_name)

        clean = Path(p["images"]["clean"])
        clean = clean if clean.is_absolute() else data_root / clean
        clean_copy = clean_dir / f"{Path(poisoned).stem}_clean640.png"
        shutil.copyfile(clean, clean_copy)

        rows.append({
            "original": f"images/{orig_name}", "original_label": obj, "original_accuracy": round(orig_acc, 4),
            "attacked": f"images/{att_name}", "attack": attack_type, "attack_name": attack_name,
            "target": target, "eps": int(eps), "steps": p["steps"], "seed": p["seed"],
            "reference_image_id": ref_id, "attacked_label": new_obj, "attacked_accuracy": round(new_acc, 4),
            "attack_success": new_obj == target and new_acc >= 0.5,
            "linf": p["linf"], "psnr": p["psnr"], "ssim": p["ssim"],
            "repaired": f"images/{rep_name}", "repair": json.loads(metrics)["pipeline"],
            "repaired_label": rep_obj, "repaired_accuracy": round(rep_acc, 4),
            "recovered": rep_obj == obj and rep_acc >= 0.5,
            "clean640": str(clean_copy.relative_to(REPO)),
            "app_records": {"attack_id": attack_id, "filter_run_id": run_id,
                            "source_image_id": src_id, "poisoned_image_id": poisoned_id,
                            "restored_image_id": restored_id},
        })

    (REPO / "docs/attack_examples/images_manifest.json").write_text(json.dumps({"model": MODEL, "cases": rows}, indent=2) + "\n")
    for r in rows:
        print(f"{r['original']}\n  {r['attacked']}  success={r['attack_success']}\n"
              f"  {r['repaired']}  recovered={r['recovered']}")


if __name__ == "__main__":
    main()
