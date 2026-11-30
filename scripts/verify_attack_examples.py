"""Verifies the attacked examples in images/ and writes docs/attack_examples/ATTACKS.md.

Run from the repository root with the project venv:
    python_code/.venv/bin/python scripts/verify_attack_examples.py

For every worker result JSON in docs/attack_examples/attack_details/ it checks that the poisoned PNG
exists, is 8-bit 3-channel, stays within L-inf <= epsilon of its clean 640x640 parent, and
re-runs the detector on the file in images/ (independently of the worker's own check).
"""
import json
import sys
from pathlib import Path

import cv2
import numpy as np

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "python_code"))
from detector import detect  # noqa: E402

DETAILS = ROOT / "docs" / "attack_examples" / "attack_details"
SOURCES = ["car.jpg", "bicycle.jpg", "bus.jpg", "dog.jpg", "motorcycle.jpg"]


def main():
    rows, failures = [], 0
    for jf in sorted(DETAILS.glob("*.json")):
        r = json.loads(jf.read_text())
        name = jf.stem
        if not r.get("success"):
            print(f"{name}: worker error {r.get('error')}")
            failures += 1
            continue
        poisoned_name = Path(r["images"]["poisoned"]).name
        deliverable = ROOT / "docs" / "attack_examples" / poisoned_name
        is_deliverable = deliverable.exists()
        poisoned_path = deliverable if is_deliverable else DETAILS / poisoned_name
        clean_path = DETAILS / Path(r["images"]["clean"]).name
        clean = cv2.imread(str(clean_path), cv2.IMREAD_UNCHANGED)
        # baseline: the original label's confidence on the clean 640x640 parent the attack started from
        before = [d for d in detect(str(clean_path)) if d["label"] == r["original_label"]]
        orig_conf = max((d["confidence"] for d in before), default=0.0)
        adv = cv2.imread(str(poisoned_path), cv2.IMREAD_UNCHANGED)
        ok_format = adv is not None and adv.dtype == np.uint8 and adv.ndim == 3 and adv.shape[2] == 3
        linf = int(np.abs(adv.astype(int) - clean.astype(int)).max()) if ok_format else -1
        dets = detect(str(poisoned_path))
        top = max(dets, key=lambda d: d["confidence"]) if dets else {"label": "(none)", "confidence": 0.0}
        verified = (ok_format and linf <= r["eps"] and top["label"] == r["target_label"]
                    and top["confidence"] >= r["success_threshold"])
        if is_deliverable and not verified:
            failures += 1
        src = Path(r["input"]).name
        rows.append((name, src, r["original_label"], orig_conf, r["method"].upper(), r["eps"], r["steps"], r["seed"],
                     r["target_label"], top["label"], top["confidence"], r["psnr"], r["ssim"], linf,
                     poisoned_name if is_deliverable else f"attack_details/{poisoned_name}",
                     "yes" if verified else "no", is_deliverable))
        print(f"{name}: format_ok={ok_format} linf={linf} top={top['label']} {top['confidence']:.4f} "
              f"verified={verified} deliverable={is_deliverable}")

    lines = [
        "# Attacked image examples",
        "",
        "Five distinct source photos, each attacked with a different configuration and a different",
        "target label by the project's Python worker (`python_code/worker.py attack`, YOLOv8n,",
        "targeted L-inf attack). Every poisoned file is a 640x640 8-bit RGB PNG, the size the attack",
        "works at. Its clean parent and the x20 difference map are in `attack_details/`, together",
        "with the worker's full JSON result (all parameters, metrics, versions and timestamp).",
        "",
        "Regenerate: `bash scripts/generate_attack_examples.sh`; verify and rebuild this table:",
        "`python_code/.venv/bin/python scripts/verify_attack_examples.py`.",
        "",
        "Success rule: the target label must be the detector's top detection with confidence >= 0.5,",
        "measured by re-running the detector on the saved PNG. epsilon is in /255 units.",
        "",
        "| # | Source | Original label | Orig. conf. (clean 640) | Method | eps | Steps | Seed | Target | Top label after | Conf. | PSNR (dB) | SSIM | L-inf | Poisoned file | Verified |",
        "|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|",
    ]
    for i, row in enumerate([r for r in rows if r[16]], 1):
        (_, src, orig, oconf, method, eps, steps, seed, target, top, conf, psnr, ssim, linf, out, ver, _) = row
        lines.append(f"| {i} | `{src}` | {orig} | {oconf:.4f} | {method} | {eps} | {steps} | {seed} | **{target}** | {top} | "
                     f"{conf:.4f} | {psnr:.2f} | {ssim:.4f} | {linf} | `{out}` | {ver} |")
    extra = [r for r in rows if not r[16]]
    if extra:
        lines += ["", "## Comparison runs (not deliverables)", "",
                  "| Source | Method | eps | Target | Top label after | Conf. | PSNR (dB) | SSIM | Result |",
                  "|---|---|---|---|---|---|---|---|---|"]
        for row in extra:
            (_, src, orig, oconf, method, eps, steps, seed, target, top, conf, psnr, ssim, linf, out, ver, _) = row
            lines.append(f"| `{src}` | {method} | {eps} | {target} | {top} | {conf:.4f} | {psnr:.2f} | {ssim:.4f} | "
                         f"{'reached target' if ver == 'yes' else 'did not reach target'} |")
        lines += ["", "One-step FGSM at the largest budget did not move the motorcycle to the target, while "
                  "iterative PGD at eps = 3 did (top label horse, 0.9999). This matches the worker README: "
                  "PGD's many small projected steps find a perturbation that a single gradient-sign step misses."]
    lines += ["", "## Source images", ""]
    lines.append("Format rule (assignment PDF p. 1) and how the outputs meet it: `docs/acceptance/image_format.md`. "
                 "Clean originals are never modified.")
    lines.append("")
    for src in SOURCES:
        lines.append(f"- `docs/attack_examples/{src}`")
    (ROOT / "docs" / "attack_examples" / "ATTACKS.md").write_text("\n".join(lines) + "\n")
    print("wrote docs/attack_examples/ATTACKS.md")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
