import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

import cv2
import numpy as np

ROOT = Path(__file__).resolve().parent.parent
WORKER = ROOT / "python_code" / "worker.py"
CAR = ROOT / "docs" / "attack_examples" / "car.jpg"


def run_worker(*args):
    """Run the worker like Java will. stdout must be exactly one JSON object."""
    p = subprocess.run([sys.executable, str(WORKER), *args],
                       capture_output=True, text=True, cwd=ROOT)
    return p.returncode, json.loads(p.stdout)


def make_gray_image(folder):
    path = Path(folder) / "gray.png"
    cv2.imwrite(str(path), np.full((200, 300, 3), 128, dtype=np.uint8))
    return str(path)


class WorkerContract(unittest.TestCase):

    def test_detect_missing_file_fails_cleanly(self):
        code, out = run_worker("detect", "--input", "does_not_exist.jpg")
        self.assertEqual(code, 1)
        self.assertFalse(out["success"])
        self.assertTrue(out["error"])

    def test_detect_valid_image_returns_the_contract_fields(self):
        with tempfile.TemporaryDirectory() as d:
            code, out = run_worker("detect", "--input", make_gray_image(d))
        self.assertEqual(code, 0)
        self.assertTrue(out["success"])
        self.assertIsInstance(out["detections"], list)
        self.assertEqual(out["model"], "yolov8n.pt")

    def test_attack_rejects_a_label_the_model_does_not_have(self):
        with tempfile.TemporaryDirectory() as d:
            code, out = run_worker("attack", "--input", make_gray_image(d),
                                   "--target", "tree", "--out-dir", d)
        self.assertEqual(code, 1)
        self.assertFalse(out["success"])
        self.assertIn("labels", out["error"])

    @unittest.skipUnless(CAR.exists(), "docs/attack_examples/car.jpg is not in the repo")
    def test_attack_on_the_car_image_succeeds_within_the_bound(self):
        with tempfile.TemporaryDirectory() as d:
            code, out = run_worker("attack", "--input", str(CAR),
                                   "--target", "potted plant",
                                   "--epsilon", "4", "--out-dir", d)
            self.assertEqual(code, 0)
            self.assertTrue(out["attack_success"])
            self.assertLessEqual(out["linf"], 4)
            self.assertGreater(out["psnr"], 36.0)   # floor for a +/-4 change
            for path in out["images"].values():
                self.assertTrue((ROOT / path).exists() or Path(path).exists())

    def test_reference_without_the_target_is_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            code, out = run_worker("attack", "--input", str(CAR), "--target", "person",
                                   "--reference", make_gray_image(d), "--out-dir", d)
        self.assertEqual(code, 1)
        self.assertIn("does not contain", out["error"])

    @unittest.skipUnless(CAR.exists(), "docs/attack_examples/car.jpg is not in the repo")
    def test_the_reference_image_guides_the_attack(self):
        """Same image, same target, two different references -> two different attacks,
        each pulled toward its own reference in the detector's feature space."""
        import ultralytics
        assets = Path(ultralytics.__file__).parent / "assets"
        refs = {"bus": str(assets / "bus.jpg"), "zidane": str(assets / "zidane.jpg")}   # public samples with people
        results = {}
        with tempfile.TemporaryDirectory() as d:
            for name, ref in refs.items():
                out_dir = str(Path(d) / name)
                code, out = run_worker("attack", "--input", str(CAR), "--target", "person",
                                       "--epsilon", "4", "--reference", ref, "--out-dir", out_dir)
                self.assertEqual(code, 0, out.get("error"))
                self.assertTrue(out["attack_success"])
                self.assertLessEqual(out["linf"], 4)
                self.assertEqual(out["attack"], "pgd_targeted_reference_guided")
                g = out["guide"]
                self.assertGreater(g["cos_to_reference_after"], g["cos_to_reference_before"])
                results[name] = cv2.imread(out["images"]["poisoned"]).astype(int)
            self.assertGreater(np.abs(results["bus"] - results["zidane"]).max(), 0)

            # cross-check in feature space: each result is closer to its own reference
            # (run from the repo root, where the worker keeps yolov8n.pt)
            import os
            self.addCleanup(os.chdir, os.getcwd())
            os.chdir(ROOT)
            sys.path.insert(0, str(ROOT / "python_code"))
            import torch
            import attack as A
            net, _ = A._get_net()
            f_ref = {k: A.reference_features(v, "person")[0] for k, v in refs.items()}
            x0, _ = A._load_640(str(CAR))
            with torch.no_grad():
                p0 = A._predict(net, x0)
                s = p0[4:]
                cx, cy, bw, bh = p0[:4, int(s[int(s.max(1).values.argmax())].argmax())].tolist()
                box = [cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2]
                cos = {}
                for name, img in results.items():
                    rgb = cv2.cvtColor(img.astype(np.uint8), cv2.COLOR_BGR2RGB)
                    A._predict(net, torch.from_numpy(rgb).permute(2, 0, 1).float().unsqueeze(0) / 255)
                    f = A._region_mean(A._feats["p4"], box)
                    cos[name] = {k: float(torch.nn.functional.cosine_similarity(f, v, dim=0))
                                 for k, v in f_ref.items()}
            self.assertGreater(cos["bus"]["bus"], cos["zidane"]["bus"])
            self.assertGreater(cos["zidane"]["zidane"], cos["bus"]["zidane"])


if __name__ == "__main__":
    unittest.main(verbosity=2)