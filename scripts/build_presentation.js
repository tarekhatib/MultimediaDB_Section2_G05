// Builds the 3-minute MDIB deck (main + appendix). usage: node build.js <repoRoot> <out.pptx> [--singles dir]
const PptxGenJS = require("pptxgenjs");
const path = require("path");
const fs = require("fs");

const ROOT = process.argv[2];
const OUT = process.argv[3];
const SINGLES = process.argv[4] === "--singles" ? process.argv[5] : null;
const R = (p) => path.join(ROOT, p);

const C = {
  bg: "FFFFFF", card: "F2F4F7", card2: "E6EAF0", text: "1A1F26", muted: "566170",
  accent: "C8560A", green: "1B7F4E", red: "C42B2B", line: "C9D1DB", code: "EEF1F5",
};
const F = "Arial";
const W = 13.333, H = 7.5;

function base(p, opts = {}) {
  const s = p.addSlide();
  s.background = { color: C.bg };
  return s;
}
function title(s, t, kicker) {
  if (kicker) s.addText(kicker, { x: 0.6, y: 0.35, w: 9, h: 0.35, fontFace: F, fontSize: 13, bold: true, color: C.accent, charSpacing: 2, margin: 0, isTextBox: true });
  s.addText(t, { x: 0.6, y: 0.68, w: 12.1, h: 0.75, fontFace: F, fontSize: 32, bold: true, color: C.text, margin: 0, isTextBox: true });
}
function footer(s, n, appendix) {
  s.addText((appendix ? "Appendix · " : "") + "MDIB · MDIP Group 05", { x: 0.6, y: 7.0, w: 6, h: 0.3, fontFace: F, fontSize: 10, color: C.muted, margin: 0, isTextBox: true });
  s.addText(String(n), { x: 12.2, y: 7.0, w: 0.55, h: 0.3, fontFace: F, fontSize: 10, color: C.muted, align: "right", margin: 0, isTextBox: true });
}
function card(s, x, y, w, h, fill) {
  s.addShape("roundRect", { x, y, w, h, fill: { color: fill || C.card }, line: { color: fill || C.card }, rectRadius: 0.12 });
}
function badge(s, x, y, label, color, d = 0.62) {
  s.addShape("ellipse", { x, y, w: d, h: d, fill: { color: color || C.accent }, line: { color: color || C.accent } });
  s.addText(label, { x, y, w: d, h: d, fontFace: F, fontSize: label.length > 1 ? 14 : 18, bold: true, color: C.bg, align: "center", valign: "middle", margin: 0, isTextBox: true });
}
function txt(s, t, x, y, w, h, o = {}) {
  s.addText(t, Object.assign({ x, y, w, h, fontFace: F, fontSize: 16, color: C.text, valign: "top", margin: 0, isTextBox: true }, o));
}
function mono(s, t, x, y, w, h, size = 15) {
  card(s, x, y, w, h, C.code);
  s.addText(t, { x: x + 0.25, y: y + 0.15, w: w - 0.5, h: h - 0.3, fontFace: "Courier New", fontSize: size, color: C.text, valign: "middle", margin: 0, isTextBox: true });
}
function bullets(s, items, x, y, w, h, size = 16) {
  s.addText(items.map((t, i) => ({ text: t, options: { bullet: true, breakLine: i < items.length - 1 } })),
    { x, y, w, h, fontFace: F, fontSize: size, color: C.text, valign: "top", paraSpaceAfter: 8, margin: 0, isTextBox: true });
}
function stat(s, big, small, x, y, w, color) {
  txt(s, big, x, y, w, 0.85, { fontSize: 44, bold: true, color: color || C.accent });
  txt(s, small, x, y + 0.85, w, 0.6, { fontSize: 14, color: C.muted });
}

// ------------------------------------------------------------------ slides
const slides = [];

// 1 Title + hook
slides.push((p, n) => {
  const s = base(p);
  txt(s, "MDIP PROJECT 26_27 · SECTION 2 · GROUP 05", 0.6, 0.6, 7, 0.35, { fontSize: 13, bold: true, color: C.accent, charSpacing: 2 });
  txt(s, "Adversarial Image Poisoning, Defensive Restoration & Multimedia Indexing", 0.6, 1.1, 6.4, 2.3, { fontSize: 34, bold: true });
  txt(s, "MDIB: a desktop tool that attacks an object detector, repairs the image, and catches poisoned images automatically", 0.6, 3.55, 6.2, 1.1, { fontSize: 17, color: C.muted });
  txt(s, "Presented by Tarek, Ayoub and Shokor", 0.6, 6.4, 6, 0.4, { fontSize: 14, color: C.muted });
  const iy = 1.25, iw = 2.75;
  s.addImage({ path: R("docs/attack_examples/attack_details/car_clean640.png"), x: 7.3, y: iy, w: iw, h: iw });
  s.addImage({ path: R("docs/attack_examples/car_poisoned_pgd_potted_plant_eps4.png"), x: 10.2, y: iy, w: iw, h: iw });
  card(s, 7.3, iy + iw + 0.15, iw, 0.95, C.card);
  card(s, 10.2, iy + iw + 0.15, iw, 0.95, C.card);
  txt(s, [{ text: "Clean", options: { bold: true, breakLine: true } }, { text: "YOLOv8n: car 0.67", options: { color: C.green } }], 7.45, iy + iw + 0.25, iw - 0.3, 0.8, { fontSize: 15 });
  txt(s, [{ text: "Poisoned (ε = 4/255)", options: { bold: true, breakLine: true } }, { text: "YOLOv8n: potted plant 0.999", options: { color: C.red } }], 10.35, iy + iw + 0.25, iw - 0.3, 0.8, { fontSize: 15 });
  txt(s, "Same picture to us. A different object to the model.", 7.3, 5.4, 5.65, 0.5, { fontSize: 15, italic: true, color: C.muted });
  s.addNotes("About 15 s. These two images look identical, but the detector sees a car on the left and a potted plant on the right. The difference is noise of at most 4 out of 255 per pixel. Our project builds the full loop around this: attack the detector, repair the image, and detect poisoned images automatically inside a multimedia database.");
});

// 2 Architecture
slides.push((p, n) => {
  const s = base(p); title(s, "Architecture: Java tool, Python neural network", "HOW IT IS BUILT");
  const box = (x, y, w, h, head, body, color) => {
    card(s, x, y, w, h);
    txt(s, head, x + 0.25, y + 0.2, w - 0.5, 0.4, { fontSize: 17, bold: true, color: color || C.accent });
    txt(s, body, x + 0.25, y + 0.62, w - 0.5, h - 0.75, { fontSize: 14, color: C.text });
  };
  box(0.6, 1.75, 12.13, 0.95, "User interface", "JavaFX desktop GUI (bonus) and a command-line interface over the same services");
  box(0.6, 3.0, 12.13, 0.95, "Workbench services (Java 21)", "Ingest · Diagnose · Restore · Poison · Audit · Visual search: each step is one service call");
  box(0.6, 4.25, 3.85, 2.45, "SQLite + file store", "Every image version, detection, attack, filter step, descriptor and diagnosis, with lineage (parent → child)", C.green);
  box(4.74, 4.25, 3.85, 2.45, "OpenCV (Java)", "HSV histogram for CBIR, filters (Gaussian, median, bilateral, JPEG), Sobel/Laplacian + morphology, high-frequency energy", C.green);
  box(8.88, 4.25, 3.85, 2.45, "Python worker", "YOLOv8n detection and the targeted PGD/FGSM attack (PyTorch). Short process, answers in JSON", C.green);
  [2.7, 3.95].forEach((y) => s.addShape("line", { x: 6.66, y, w: 0, h: 0.3, line: { color: C.muted, width: 2, endArrowType: "triangle" } }));
  s.addNotes("About 20 s. The tool is a Java 21 application. The interface calls one service per workflow step. Data goes to SQLite plus a folder of image files. Image processing and CBIR are done in Java with OpenCV. Only the neural network runs in Python: Java starts a short worker process and reads its JSON answer. That keeps the heavy deep-learning part isolated.");
  footer(s, n);
});

// 3 Workflow
slides.push((p, n) => {
  const s = base(p); title(s, "The required workflow, step by step", "WHAT THE USER DOES");
  const steps = [
    ["1", "Ingest", "Add an image. The tool detects objects (YOLOv8n), computes the CBIR descriptor and stores everything"],
    ["2", "Diagnose", "Three signals decide: clean, suspicious or poisoned"],
    ["3a", "If poisoned: restore", "Run the filter pipeline, show labels before and after, store the restored child and its filter log"],
    ["3b", "If clean: poison", "Type a target (“dog”), search the database by text, pick a reference image, run the attack"],
    ["4", "Browse and audit", "List records, filter by status, view lineage, attack logs and filter logs. Plus visual search by image or label"],
  ];
  steps.forEach(([b, h, d], i) => {
    const y = 1.75 + i * 1.02;
    badge(s, 0.6, y + 0.08, b, i === 2 ? C.green : i === 3 ? C.red : C.accent);
    txt(s, h, 1.45, y, 3.2, 0.45, { fontSize: 18, bold: true });
    txt(s, d, 1.45, y + 0.42, 6.3, 0.55, { fontSize: 14, color: C.muted });
  });
  s.addImage({ path: R("docs/screenshots/11_library_lineage.png"), x: 8.05, y: 1.85, w: 4.68, h: 2.925 });
  txt(s, "Library page. The strip at the bottom is the lineage: original → resized → poisoned → restored.", 8.05, 4.9, 4.68, 0.8, { fontSize: 13, color: C.muted });
  s.addNotes("About 25 s. This is the workflow the assignment asks for. Ingest computes descriptors, runs the detector and stores everything. Diagnose decides if the image is poisoned. If it is, the tool offers to repair it. If it is clean, the tool offers to poison it: the user types a target, the tool finds reference images by text, the user picks one and the attack runs with it as the guide. Finally the user can browse and audit every record and its lineage.");
  footer(s, n);
});

// 4 Attack
slides.push((p, n) => {
  const s = base(p); title(s, "Part 1 · Targeted PGD attack", "THE ATTACK");
  txt(s, "Loss on the boxes that carry the original object", 0.6, 1.7, 7.2, 0.4, { fontSize: 15, bold: true, color: C.muted });
  mono(s, "L = −mean log s_target − mean log(1 − s_orig)", 0.6, 2.12, 7.3, 0.75);
  txt(s, "One step, repeated 30–100 times (α = ε/8)", 0.6, 3.05, 7.2, 0.4, { fontSize: 15, bold: true, color: C.muted });
  mono(s, "x ← clip( x0 + clip(x − α·sign(∇L) − x0, ±ε), 0, 1 )", 0.6, 3.47, 7.3, 0.75);
  txt(s, "With a reference image (step 3b)", 0.6, 4.4, 7.2, 0.4, { fontSize: 15, bold: true, color: C.muted });
  mono(s, "L' = L + λ·(1 − cos(f_src, f_ref)),  λ = 1", 0.6, 4.82, 7.3, 0.75);
  txt(s, "f = YOLOv8n P4 features pooled over the object box. Success = target is the top detection with confidence ≥ 0.5 on the saved 8-bit PNG.", 0.6, 5.75, 7.3, 0.9, { fontSize: 14, color: C.muted });
  card(s, 8.4, 1.7, 4.33, 4.95);
  stat(s, "5 / 5", "targets reached (car → potted plant, bus → train, …)", 8.7, 1.9, 3.8);
  stat(s, "2–8 /255", "perturbation bound ε (L∞)", 8.7, 3.4, 3.8);
  stat(s, "34–44 dB", "PSNR, SSIM 0.93–0.99", 8.7, 4.9, 3.8);
  s.addNotes("About 25 s. We use PGD, the iterative version of FGSM. The loss pushes the target class score up and the original class score down. Each step moves every pixel by a small amount in the direction of the gradient sign, then clips the change back to plus or minus epsilon, so the noise never exceeds epsilon. In step 3b the reference image adds a second term that pulls the object's internal features toward the reference object. All five targets were reached with epsilon between 2 and 8 out of 255, and the images stay above 34 dB PSNR. FGSM, the one-step version, is weaker: it failed on the motorcycle at epsilon 8.");
  footer(s, n);
});

// 5 Defence
slides.push((p, n) => {
  const s = base(p); title(s, "Part 2 · Repairing the image with classical filters", "THE DEFENCE");
  const cats = ["Gaussian 5×5", "Gaussian 7×7", "Median 5×5", "Median 7×7", "Bilateral d9"];
  txt(s, "Filters that bring back all 5 labels: how close the result stays to the clean image (SSIM)", 0.6, 1.7, 7.3, 0.7, { fontSize: 14, bold: true, color: C.muted });
  [["Bilateral d9", 0.841], ["Gaussian 5\u00d75", 0.795], ["Gaussian 7\u00d77", 0.713], ["Median 5\u00d75", 0.680], ["Median 7\u00d77", 0.596]].forEach(([l, v], i) => {
    const y = 2.6 + i * 0.68, best = i === 0;
    txt(s, l, 0.6, y + 0.08, 2.1, 0.4, { fontSize: 15, bold: best, color: best ? C.accent : C.text });
    s.addShape("rect", { x: 2.8, y, w: 4.2 * v, h: 0.5, fill: { color: best ? C.accent : "5B6573" }, line: { color: best ? C.accent : "5B6573" } });
    txt(s, v.toFixed(2), 2.9 + 4.2 * v, y + 0.08, 0.8, 0.4, { fontSize: 15, bold: best, color: best ? C.accent : C.text });
  });
  txt(s, "Recovery = re-run the same detector; the original label must be top-1 with confidence ≥ 0.5. Every filter was also run on clean images to check it changes nothing.", 0.6, 6.15, 7.2, 0.7, { fontSize: 13, color: C.muted });
  card(s, 8.3, 1.65, 4.43, 5.2);
  txt(s, "Operating point", 8.6, 1.85, 3.9, 0.4, { fontSize: 18, bold: true, color: C.accent });
  bullets(s, [
    "Default: bilateral d9 (σ 75/75): 5/5 recovered, 5/5 clean kept, highest SSIM 0.84",
    "Too gentle (Gaussian σ 0.5, JPEG q90): the attack survives",
    "Too strong (median 7×7, Gaussian 9×9): detail lost, no gain",
    "Contours (Sobel/Laplacian + Otsu + closing/opening) recover the silhouette, not the label",
  ], 8.6, 2.4, 3.9, 4.3, 14);
  s.addNotes("About 25 s. We tested Gaussian, median, bilateral and JPEG re-compression at several sizes, and re-ran the detector after each. The chart shows only the filters that brought back all five labels, ranked by how close the result stays to the clean image. Bilateral d9 keeps the most detail, so it is our default; median 5x5 is the conservative option. Too gentle and the attack survives; too strong and the image is destroyed. The contour pipeline recovers the object's outline, but the detector does not recognise an outline as a car.");
  footer(s, n);
});

// 6 Database + CBIR
slides.push((p, n) => {
  const s = base(p); title(s, "Part 3 · Multimedia database and content-based retrieval", "THE DATABASE");
  const t = (x, y, w, name, cols, color) => {
    card(s, x, y, w, 0.95);
    txt(s, name, x + 0.2, y + 0.12, w - 0.4, 0.35, { fontSize: 15, bold: true, color: color || C.accent });
    txt(s, cols, x + 0.2, y + 0.48, w - 0.4, 0.4, { fontSize: 12, color: C.muted });
  };
  t(0.6, 1.7, 3.6, "images", "id, parent_id (lineage), type, file, SHA-256", C.green);
  t(0.6, 2.85, 3.6, "detections", "label, confidence, bounding box");
  t(0.6, 4.0, 3.6, "attacks", "type, target, ε, seed, reference image, time");
  t(4.45, 1.7, 3.6, "filter_runs + operations", "ordered steps with parameters (filter log)");
  t(4.45, 2.85, 3.6, "descriptors", "128-value HSV histogram");
  t(4.45, 4.0, 3.6, "diagnoses", "decision, score, every signal value");
  txt(s, "Why: attacks, filter runs and diagnoses are events, so each has its own table and every attempt is kept. parent_id links original → poisoned → restored.", 0.6, 5.2, 7.45, 1.2, { fontSize: 14, color: C.muted });
  card(s, 8.4, 1.7, 4.33, 4.9);
  txt(s, "CBIR descriptor", 8.7, 1.9, 3.8, 0.4, { fontSize: 18, bold: true, color: C.accent });
  txt(s, "HSV colour histogram\n8 hue × 4 sat × 4 value = 128 bins", 8.7, 2.35, 3.8, 0.8, { fontSize: 14 });
  txt(s, "Similarity", 8.7, 3.3, 3.8, 0.4, { fontSize: 18, bold: true, color: C.accent });
  mono(s, "∩(a,b) = Σ min(aᵢ, bᵢ)", 8.7, 3.75, 3.75, 0.7, 15);
  txt(s, "In [0, 1], no parameters, counts the colour both images share. Queries by image and by text label.", 8.7, 4.6, 3.8, 1.3, { fontSize: 13, color: C.muted });
  s.addNotes("About 20 s. The database is SQLite plus a file folder. Each image row knows its parent, so a poisoned image knows its original and a restored image knows its poisoned parent. Attacks, filter runs and diagnoses are separate tables because they are events: we keep every attempt. For retrieval, each image gets a 128-bin HSV colour histogram, and similarity is histogram intersection: the sum of the minimum of each bin. It is bounded between 0 and 1 and has no parameters. Users can search by example image or by detected label.");
  footer(s, n);
});

// 7 Diagnosis
slides.push((p, n) => {
  const s = base(p); title(s, "Automatic detection: three signals, one explicit rule", "THE DIAGNOSIS");
  const sig = [
    ["S1", "CBIR cluster vs detector", "Similar clean images say “car”, YOLO says “potted plant” → fires", "0.45"],
    ["S2", "Stability under mild blur", "5×5 Gaussian blur, re-detect: the label flips back → fires", "0.40"],
    ["S3", "High-frequency energy", "Residual noise vs a clean near-duplicate ≥ 1.015 → fires", "0.15"],
  ];
  sig.forEach(([b, h, d, w], i) => {
    const x = 0.6 + i * 4.1;
    card(s, x, 1.7, 3.9, 2.7);
    badge(s, x + 0.25, 1.9, b, C.accent, 0.7);
    txt(s, "weight " + w, x + 2.3, 2.05, 1.4, 0.4, { fontSize: 13, color: C.muted, align: "right" });
    txt(s, h, x + 0.25, 2.75, 3.4, 0.45, { fontSize: 17, bold: true });
    txt(s, d, x + 0.25, 3.25, 3.4, 1.05, { fontSize: 14, color: C.muted });
  });
  mono(s, "≥ 2 signals → POISONED     1 → SUSPICIOUS     0 → CLEAN", 0.6, 4.7, 12.13, 0.75, 17);
  stat(s, "5 / 5", "poisoned images flagged", 0.9, 5.65, 3.5, C.red);
  stat(s, "0 / 11", "clean or restored images flagged", 4.9, 5.65, 3.8, C.green);
  txt(s, "Thresholds were set on these same 16 images: it shows the rule works as designed, not a general accuracy.", 8.9, 5.75, 3.85, 1.1, { fontSize: 12, color: C.muted });
  s.addNotes("About 25 s. The assignment's core rule is S1: if the image looks like the car cluster but the detector says something else, it is an anomaly. We add two supporting signals: a poisoned image flips back to its true label after a light blur, and it carries more fine-grained noise than its clean twin. Two signals or more means poisoned. On our 16 images all five poisoned ones were flagged and none of the clean or restored ones. Honest limit: the thresholds were chosen on the same images.");
  footer(s, n);
});

// 8 Results
slides.push((p, n) => {
  const s = base(p); title(s, "Results on our submission images", "WHAT WE SHOWED");
  const imgs = [
    ["images/bus_0.88.png", "Original", "bus 0.88", C.green],
    ["images/bus_0.88_to_train_1.00_yolov8n_pgd.png", "Attacked (PGD, ε 8)", "train 1.00", C.red],
    ["images/bus_train_bus_0.91_bilateral-d9.png", "Repaired (bilateral d9)", "bus 0.91", C.green],
  ];
  imgs.forEach(([f, h, l, c], i) => {
    const x = 0.6 + i * 2.65;
    s.addImage({ path: R(f), x, y: 1.75, w: 2.45, h: i === 0 ? 1.63 : 2.45, sizing: i === 0 ? undefined : undefined });
    txt(s, h, x, 4.35, 2.45, 0.35, { fontSize: 14, bold: true });
    txt(s, "YOLOv8n: " + l, x, 4.7, 2.45, 0.35, { fontSize: 14, color: c });
  });
  card(s, 8.6, 1.75, 4.13, 4.95);
  stat(s, "7", "attacks: PGD, reference-guided PGD and FGSM, 7 different targets", 8.9, 1.95, 3.6);
  stat(s, "6 / 7", "repaired back to the original label", 8.9, 3.55, 3.6, C.green);
  txt(s, "Limits we found: FGSM noise survived every filter; the reference-guided attack resisted bilateral and needed median 5×5.", 8.9, 5.15, 3.6, 1.4, { fontSize: 13, color: C.muted });
  txt(s, "All images in images/ are named object_accuracy, measured again by YOLOv8n on each file.", 0.6, 5.3, 7.7, 0.8, { fontSize: 13, color: C.muted });
  s.addNotes("About 20 s. Here is one full loop: the bus, attacked into a train with confidence 1.00, then repaired back to a bus. Across our seven attacks, six were repaired. The honest findings: one-step FGSM noise was not removed by any filter, and the reference-guided attack resisted the bilateral filter but not the median.");
  footer(s, n);
});

// 9 Close
slides.push((p, n) => {
  const s = base(p);
  txt(s, "Attack → repair → detect, in one tool", 0.6, 2.2, 12.1, 0.9, { fontSize: 38, bold: true });
  txt(s, "YOLOv8n · PyTorch PGD · OpenCV · SQLite · JavaFX", 0.6, 3.15, 12.1, 0.5, { fontSize: 18, color: C.accent });
  txt(s, "Questions? The appendix has the algorithms, formulas, parameter study, schema and diagnosis results.", 0.6, 4.1, 10, 0.8, { fontSize: 16, color: C.muted });
  s.addNotes("About 10 s. To sum up: one tool that attacks a detector, repairs the image with classical processing and flags poisoned images automatically. Thank you. I can go into any algorithm in the appendix if you have questions.");
});

// ---------------- Appendix
slides.push((p, n) => {
  const s = base(p); title(s, "A1 · Targeted PGD, full algorithm", "APPENDIX");
  mono(s, [
    "x0 ← resize(image, 640×640) / 255           # RGB in [0, 1]",
    "o  ← original class (top YOLOv8n score)",
    "B  ← candidate boxes where s_o > 0.25",
    "α  ← ε / 8        (FGSM: α ← ε, one step)",
    "x  ← x0",
    "repeat steps times:",
    "    L ← −mean_B log s_t(x) − mean_B log(1 − s_o(x))",
    "    if reference R:  L ← L + λ·(1 − cos(f_src(x), f_ref))",
    "    x ← x − α·sign(∇x L)",
    "    x ← clip(x0 + clip(x − x0, −ε, ε), 0, 1)",
    "poisoned ← round(255·x) as uint8 PNG; re-detect the saved file",
  ].join("\n"), 0.6, 1.7, 12.13, 4.6, 15);
  txt(s, "f_ref: YOLOv8n P4 feature map (layer 18, 128 channels, stride 16) averaged over the reference's target box. FGSM is kept as the comparison attack.", 0.6, 6.4, 12.1, 0.55, { fontSize: 13, color: C.muted });
  s.addNotes("Use if asked how the attack works in detail.");
  footer(s, n, true);
});

slides.push((p, n) => {
  const s = base(p); title(s, "A2 · Image-quality metrics and the bound", "APPENDIX");
  const m = [
    ["L∞ bound", "‖x − x0‖∞ ≤ ε,  ε ∈ {2, 3, 4, 6, 8} / 255", "No pixel channel moves by more than ε. Checked on the saved PNG."],
    ["PSNR", "PSNR = 10·log₁₀( 255² / MSE )", "Higher is closer. Ours: 34.3–43.8 dB."],
    ["SSIM", "SSIM = (2μₓμᵧ+c₁)(2σₓᵧ+c₂) / ((μₓ²+μᵧ²+c₁)(σₓ²+σᵧ²+c₂))", "Structural similarity in [0, 1]. Ours: 0.93–0.99 (scikit-image)."],
  ];
  m.forEach(([h, f, d], i) => {
    const y = 1.7 + i * 1.65;
    txt(s, h, 0.6, y + 0.15, 2.2, 0.5, { fontSize: 18, bold: true, color: C.accent });
    mono(s, f, 2.9, y, 9.83, 0.75, 15);
    txt(s, d, 2.9, y + 0.85, 9.8, 0.5, { fontSize: 13, color: C.muted });
  });
  s.addNotes("Formulas for the metrics the assignment asks for.");
  footer(s, n, true);
});

slides.push((p, n) => {
  const s = base(p); title(s, "A3 · Parameter study: recovery vs closeness to clean", "APPENDIX");
  const rows = [
    ["Filter", "Recovered", "Clean kept", "SSIM to clean"],
    ["none (poisoned)", "0/5", "–", "0.962"], ["Gaussian 3×3", "1/5", "5/5", "0.867"], ["Gaussian 5×5", "5/5", "5/5", "0.795"],
    ["Gaussian 7×7", "5/5", "5/5", "0.713"], ["Median 3×3", "3/5", "5/5", "0.811"], ["Median 5×5", "5/5", "5/5", "0.680"],
    ["Median 7×7", "5/5", "5/5", "0.596"], ["Bilateral d5", "2/5", "5/5", "0.931"], ["Bilateral d9", "5/5", "5/5", "0.841"],
    ["JPEG q90", "0/5", "5/5", "0.944"], ["JPEG q50", "4/5", "5/5", "0.868"],
  ];
  s.addTable(rows.map((r, i) => r.map((c) => ({ text: c, options: {
    bold: i === 0 || r[0] === "Bilateral d9", color: i === 0 ? C.accent : r[0] === "Bilateral d9" ? C.accent : C.text,
    fill: { color: i === 0 ? C.code : i % 2 ? C.card : C.card2 } } }))),
    { x: 0.6, y: 1.65, w: 7.6, colW: [2.8, 1.6, 1.6, 1.6], fontFace: F, fontSize: 13, rowH: 0.38, border: { type: "solid", color: C.bg, pt: 1 }, margin: 0.06 });
  card(s, 8.6, 1.65, 4.13, 4.6);
  txt(s, "Gaussian σ at a fixed 5×5 kernel", 8.85, 1.85, 3.7, 0.4, { fontSize: 15, bold: true, color: C.accent });
  bullets(s, ["σ 0.5: 0/5 recovered, SSIM 0.95", "σ 1.0: 3/5, SSIM 0.81", "σ 1.5: 5/5, SSIM 0.73", "σ 2.0: 5/5, SSIM 0.70"], 8.85, 2.35, 3.7, 2.0, 14);
  txt(s, "Our five attacks, ε 2–8. A second study on 6 attacks gave the same picture: median 5×5 is the only setting with 11/11 recovered and 7/7 clean kept.", 8.85, 4.4, 3.7, 1.7, { fontSize: 13, color: C.muted });
  s.addNotes("The full sweep behind the operating point.");
  footer(s, n, true);
});

slides.push((p, n) => {
  const s = base(p); title(s, "A4 · Side-by-side grid and contour reconstruction", "APPENDIX");
  s.addImage({ path: R("report_assets/sweep_group05/grid_01_car_pgd_eps4_potted_plant.png"), x: 0.6, y: 1.7, w: 12.13, h: 12.13 * 304 / 1536 });
  txt(s, "Clean → poisoned → best setting of each filter family, with the detector's output under each image (car example).", 0.6, 4.25, 12.1, 0.5, { fontSize: 13, color: C.muted });
  mono(s, "median 3 → Sobel 5 (or Laplacian 3) → Otsu threshold → closing 5 → opening 3", 0.6, 5.0, 12.13, 0.75, 15);
  txt(s, "Closing seals broken contours, opening removes speckle. The silhouette comes back, but YOLOv8n reads it as “traffic light” (Sobel) or “bed” (Laplacian): it was trained on photos, not outlines.", 0.6, 5.95, 12.1, 0.8, { fontSize: 13, color: C.muted });
  s.addNotes("The required grid and the contour pipeline result.");
  footer(s, n, true);
});

slides.push((p, n) => {
  const s = base(p); title(s, "A5 · Diagnosis signals in detail", "APPENDIX");
  bullets(s, [
    "S1: up to 5 clean neighbours with histogram intersection ≥ 0.70 vote for a label, weighted by similarity. Fires if that label ≠ YOLO's top label",
    "S2: resize to 640×640, 5×5 Gaussian blur, detect again. Fires if the top label changes",
    "S3: E(I) = mean |G − median3×3(G)| on the grey image; ratio to a clean near-duplicate (∩ ≥ 0.75). Fires at ≥ 1.015",
    "Score = sum of the fired weights (0.45 / 0.40 / 0.15). A signal that cannot be measured counts as neither",
  ], 0.6, 1.75, 6.6, 4.8, 15);
  s.addImage({ path: R("docs/screenshots/03_diagnosis_poisoned.png"), x: 7.5, y: 1.75, w: 5.23, h: 5.23 * 900 / 1440 });
  txt(s, "Diagnosis page on the poisoned car: all three signals fired.", 7.5, 5.15, 5.23, 0.5, { fontSize: 13, color: C.muted });
  s.addNotes("Detail of each signal and its threshold.");
  footer(s, n, true);
});

slides.push((p, n) => {
  const s = base(p); title(s, "A6 · Submission images (images/)", "APPENDIX");
  const rows = [["Attack", "ε", "Attacked (top-1)", "Repair", "Repaired (top-1)"],
    ["car → potted plant, PGD", "4", "potted plant 1.00", "bilateral d9", "car 0.88"],
    ["dog → teddy bear, PGD", "4", "teddy bear 1.00", "bilateral d9", "dog 0.87"],
    ["bicycle → umbrella, PGD", "2", "umbrella 1.00", "bilateral d9", "bicycle 0.85"],
    ["bus → train, PGD", "8", "train 1.00", "bilateral d9", "bus 0.91"],
    ["motorcycle → horse, PGD", "3", "horse 1.00", "bilateral d9", "motorcycle 0.85"],
    ["car → bus, guided PGD", "4", "bus 1.00", "median 5×5", "car 0.52"],
    ["bus → truck, FGSM", "4", "truck 0.62", "bilateral d9", "truck 0.79 (not repaired)"]];
  s.addTable(rows.map((r, i) => r.map((c) => ({ text: c, options: { bold: i === 0, color: i === 0 ? C.accent : c.includes("not repaired") ? C.red : C.text, fill: { color: i === 0 ? C.code : i % 2 ? C.card : C.card2 } } }))),
    { x: 0.6, y: 1.7, w: 12.13, colW: [3.6, 0.7, 2.6, 2.1, 3.13], fontFace: F, fontSize: 14, rowH: 0.48, border: { type: "solid", color: C.bg, pt: 1 }, margin: 0.08 });
  txt(s, "Names follow the instructor's format, e.g. car_0.86_to_potted-plant_1.00_yolov8n_pgd.png. No boxes are drawn on the images. Every accuracy is measured again on that file.", 0.6, 5.85, 12.1, 0.8, { fontSize: 13, color: C.muted });
  s.addNotes("The seven attacked/repaired cases in the images folder.");
  footer(s, n, true);
});


slides.push((p, n) => {
  const s = base(p); title(s, "A7 · Limitations and AI-assistance disclosure", "APPENDIX");
  card(s, 0.6, 1.7, 5.9, 4.9);
  txt(s, "Limitations", 0.85, 1.9, 5.4, 0.4, { fontSize: 18, bold: true, color: C.accent });
  bullets(s, [
    "Small sets (5 scenes, 16 images for diagnosis); thresholds chosen on the same images",
    "Non-adaptive attacker: nobody optimised through the filters",
    "FGSM noise survived every filter; the guided attack resisted bilateral",
    "Contour reconstruction does not bring the detector's label back",
  ], 0.85, 2.45, 5.4, 4.0, 14);
  card(s, 6.83, 1.7, 5.9, 4.9);
  txt(s, "AI assistance", 7.08, 1.9, 5.4, 0.4, { fontSize: 18, bold: true, color: C.accent });
  txt(s, "AI assistants were used for parts of the code, the documentation and this deck, as the assignment allows. It is disclosed in the report (section 10). Every number comes from a recorded run of the tool.", 7.08, 2.45, 5.4, 3.0, { fontSize: 14 });
  s.addNotes("Use if asked about limits or AI use.");
  footer(s, n, true);
});

// ------------------------------------------------------------------ build
function build(fns, file) {
  const p = new PptxGenJS();
  p.layout = "LAYOUT_WIDE";
  p.title = "MDIB: Adversarial Image Poisoning, Defensive Restoration and Multimedia Indexing";
  p.author = "MDIP Group 05";
  fns.forEach(([fn, n]) => fn(p, n));
  return p.writeFile({ fileName: file });
}
(async () => {
  const all = slides.map((fn, i) => [fn, i + 1]);
  await build(all, OUT);
  if (SINGLES) {
    fs.mkdirSync(SINGLES, { recursive: true });
    for (const [fn, n] of all) await build([[fn, n]], path.join(SINGLES, `s${String(n).padStart(2, "0")}.pptx`));
  }
  console.log("slides", slides.length);
})();
