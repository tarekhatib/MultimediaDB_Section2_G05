import datetime
import os

import cv2
import numpy as np
import torch
import ultralytics
from skimage.metrics import peak_signal_noise_ratio, structural_similarity
from ultralytics import YOLO

from detector import MODEL_NAME, detect

SIZE = 640
CAND_THRESHOLD = 0.25       # a candidate box "detects" a class above this score
SUCCESS_THRESHOLD = 0.5     # target must be the top detection with confidence >= this
DIFF_AMPLIFICATION = 20     # difference map is multiplied by this, for viewing only
METHODS = ("pgd", "fgsm")
FEATURE_LAYER = 18          # YOLOv8n neck output P4 (128 x 40 x 40, stride 16), an input of the Detect head
FEATURE_STRIDE = 16
REF_WEIGHT = 1.0            # lambda: weight of the reference feature-matching term

_net = None
_names = None
_feats = {}


def _get_net():
    """Load the raw YOLO network once, frozen (we need gradients for the image only)."""
    global _net, _names
    if _net is None:
        yolo = YOLO(MODEL_NAME)
        _names = yolo.names
        _net = yolo.model.eval()
        for p in _net.parameters():
            p.requires_grad_(False)
        # keep the P4 feature map of every forward pass (used to compare with the reference)
        _net.model[FEATURE_LAYER].register_forward_hook(lambda m, i, o: _feats.__setitem__("p4", o))
    return _net, _names


def class_id(label):
    _, names = _get_net()
    for k, v in names.items():
        if v == label:
            return k
    raise ValueError(f"'{label}' is not one of the detector's {len(names)} labels")


def _predict(net, x):
    out = net(x)
    return (out[0] if isinstance(out, (list, tuple)) else out)[0]   # (84, 8400)


def _load_640(path):
    """Image file -> (1, 3, 640, 640) RGB float tensor in [0, 1], plus its original (w, h)."""
    bgr = cv2.imread(path)
    if bgr is None:
        raise ValueError(f"cannot read image: {path}")
    h, w = bgr.shape[:2]
    rgb = cv2.cvtColor(cv2.resize(bgr, (SIZE, SIZE)), cv2.COLOR_BGR2RGB)
    return torch.from_numpy(rgb).permute(2, 0, 1).float().unsqueeze(0) / 255.0, (w, h)


def _region_mean(fmap, box):
    """Mean feature vector of the P4 cells covered by an [x1, y1, x2, y2] box in 640x640 pixels."""
    n = fmap.shape[-1]
    x1, y1, x2, y2 = (int(round(v / FEATURE_STRIDE)) for v in box)
    x1, y1 = max(0, min(x1, n - 1)), max(0, min(y1, n - 1))
    x2, y2 = max(x1 + 1, min(x2, n)), max(y1 + 1, min(y2, n))
    return fmap[0, :, y1:y2, x1:x2].mean(dim=(1, 2))


def reference_features(reference_path, target_label):
    """Locate the target object in the reference image and return its pooled P4 features.

    The reference must contain the target label: its highest-confidence box with that label
    (YOLOv8n, conf >= 0.25) is the object the attack is guided toward.
    """
    net, _ = _get_net()
    boxes = [d for d in detect(reference_path) if d["label"] == target_label]
    if not boxes:
        raise ValueError(f"the reference image does not contain a '{target_label}' detection")
    best = max(boxes, key=lambda d: d["confidence"])
    xr, (w, h) = _load_640(reference_path)
    sx, sy = SIZE / w, SIZE / h
    box640 = [best["bbox"][0] * sx, best["bbox"][1] * sy, best["bbox"][2] * sx, best["bbox"][3] * sy]
    with torch.no_grad():
        _predict(net, xr)
        f = _region_mean(_feats["p4"], box640).clone()
    return f, {"bbox": best["bbox"], "confidence": best["confidence"]}


def _to_uint8_bgr(x):
    a = (x.squeeze(0).permute(1, 2, 0).numpy() * 255).round().astype(np.uint8)
    return cv2.cvtColor(a, cv2.COLOR_RGB2BGR)


def targeted_attack(image_path, target_label, eps=4, steps=50, seed=0, method="pgd",
                    reference_path=None, ref_weight=REF_WEIGHT):
    """Targeted L-infinity attack. eps is in /255 units.

    method "pgd":  `steps` small steps of size eps/8, projected back into the eps bound.
    method "fgsm": one step of size eps (the one-step special case).

    With a reference image the reference is the target guide: the loss also pulls the attacked
    object's P4 features (pooled over its box) toward those of the reference's target object,
        L = L_class + ref_weight * (1 - cos(f_src(x), f_ref)).
    Without a reference, or with ref_weight 0, this is the label-only attack.
    """
    if method not in METHODS:
        raise ValueError(f"method must be one of {METHODS}")
    net, names = _get_net()
    target = class_id(target_label)

    x0, _ = _load_640(image_path)
    guided = reference_path is not None and ref_weight > 0
    if guided:
        f_ref, ref_det = reference_features(reference_path, target_label)

    eps_f = eps / 255
    if method == "fgsm":
        steps, alpha = 1, eps_f
    else:
        alpha = eps_f / 8
    torch.manual_seed(seed)

    # which class does the model see, and which candidate boxes carry it?
    with torch.no_grad():
        pred0 = _predict(net, x0)
        scores = pred0[4:]                                  # (80, 8400)
        orig = int(scores.max(dim=1).values.argmax())
        idx = (scores[orig] > CAND_THRESHOLD).nonzero().squeeze(1)
        # the attacked object's box: the strongest candidate of the original class (xywh -> xyxy)
        cx, cy, bw, bh = pred0[:4, int(scores[orig].argmax())].tolist()
        src_box = [cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2]
    if orig == target:
        raise ValueError("the image is already detected as the target label")

    def cos_to_ref():
        return float(torch.nn.functional.cosine_similarity(
            _region_mean(_feats["p4"], src_box), f_ref, dim=0))

    def loss_fn(pred):
        s = pred[4:, idx]
        loss = -(s[target] + 1e-9).log().mean() - (1 - s[orig] + 1e-9).log().mean()
        if guided:
            f_src = _region_mean(_feats["p4"], src_box)
            loss = loss + ref_weight * (1 - torch.nn.functional.cosine_similarity(f_src, f_ref, dim=0))
        return loss

    if guided:
        cos_before = cos_to_ref()          # _feats holds the clean forward pass from above

    x_adv = x0.clone()
    for _ in range(steps):
        x_adv.requires_grad_(True)
        loss_fn(_predict(net, x_adv)).backward()
        with torch.no_grad():
            x_adv = x_adv - alpha * x_adv.grad.sign()
            x_adv = (x0 + (x_adv - x0).clamp(-eps_f, eps_f)).clamp(0, 1)
    x_adv = x_adv.detach()
    guide = None
    if guided:
        with torch.no_grad():
            _predict(net, x_adv)
            guide = {"reference": reference_path, "reference_bbox": ref_det["bbox"],
                     "reference_confidence": ref_det["confidence"], "ref_weight": ref_weight,
                     "feature_layer": f"model.{FEATURE_LAYER} (P4)", "source_bbox_640": [round(v, 1) for v in src_box],
                     "cos_to_reference_before": round(cos_before, 4),
                     "cos_to_reference_after": round(cos_to_ref(), 4)}

    clean_u8, adv_u8 = _to_uint8_bgr(x0), _to_uint8_bgr(x_adv)
    diff = np.abs(adv_u8.astype(int) - clean_u8.astype(int))
    return {
        "clean": clean_u8,
        "poisoned": adv_u8,
        "difference": diff,
        "original_label": names[orig],
        "target_label": target_label,
        "method": method, "eps": eps, "steps": steps, "seed": seed,
        "candidates_attacked": int(len(idx)),
        "linf": int(diff.max()),
        "psnr": float(peak_signal_noise_ratio(clean_u8, adv_u8, data_range=255)),
        "ssim": float(structural_similarity(clean_u8, adv_u8, channel_axis=2, data_range=255)),
        "guide": guide,
    }


def run_attack(image_path, target_label, out_dir, eps=4, steps=50, seed=0,
               threshold=SUCCESS_THRESHOLD, method="pgd", reference_path=None, ref_weight=REF_WEIGHT):
    """Run the attack, save the three images, verify with the real detector."""
    r = targeted_attack(image_path, target_label, eps=eps, steps=steps, seed=seed,
                        method=method, reference_path=reference_path, ref_weight=ref_weight)

    os.makedirs(out_dir, exist_ok=True)
    stem = os.path.splitext(os.path.basename(image_path))[0]
    tag = target_label.replace(" ", "_") + ("_refguided" if r["guide"] else "")
    paths = {
        "clean": os.path.join(out_dir, f"{stem}_clean640.png"),
        "poisoned": os.path.join(out_dir, f"{stem}_poisoned_{method}_{tag}_eps{eps}.png"),
        "difference": os.path.join(
            out_dir, f"{stem}_diff_{method}_eps{eps}_x{DIFF_AMPLIFICATION}.png"),
    }
    cv2.imwrite(paths["clean"], r["clean"])
    cv2.imwrite(paths["poisoned"], r["poisoned"])
    cv2.imwrite(paths["difference"],
                np.clip(r["difference"] * DIFF_AMPLIFICATION, 0, 255).astype(np.uint8))

    # validation: read the saved PNG back through the real detection pipeline
    detections = detect(paths["poisoned"])
    top = max(detections, key=lambda d: d["confidence"]) if detections else None
    attack_success = bool(top and top["label"] == target_label
                          and top["confidence"] >= threshold)

    return {
        "attack": f"{method}_targeted" + ("_reference_guided" if r["guide"] else ""),
        "original_label": r["original_label"],
        "target_label": target_label,
        "method": method, "eps": eps, "steps": r["steps"], "seed": seed,
        "candidates_attacked": r["candidates_attacked"],
        "success_threshold": threshold,
        "attack_success": attack_success,
        "detections_after": detections,
        "linf": r["linf"], "psnr": round(r["psnr"], 3), "ssim": round(r["ssim"], 4),
        "guide": r["guide"],
        "images": paths,
        "timestamp": datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
        "versions": {"torch": torch.__version__, "ultralytics": ultralytics.__version__},
    }