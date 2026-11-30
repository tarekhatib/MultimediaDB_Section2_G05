#!/usr/bin/env bash
# MDIP final completeness audit.
# Run from the repository root: ./BAKSHEESH.sh
#
# Prints exactly BAKSHEESH (and nothing else) only when every required item is verified.
# Otherwise prints the verified completion percentage, overall and per category, and every
# missing item with the evidence or action needed and who is responsible.
#
# The script verifies evidence itself wherever it can (files, tests, image format, video length
# and orientation, slide content, report sections). Statuses written in the completion matrix are
# never enough on their own. Things only a human can judge (usability, visual quality, a live
# demo in class) require Tarek's explicit sign-off in the matrix and checklist.

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

TMP_DIR="${TMPDIR:-/tmp}"
JAVA_LOG="$TMP_DIR/mdip-java-verify.log"
PY_LOG="$TMP_DIR/mdip-python-tests.log"

fail_fast() {
  printf 'MDIP COMPLETION AUDIT\n'
  printf 'Overall: NOT COMPLETE (0%% verified until the audit can run)\n\n'
  printf 'MISSING / BLOCKED\n- %s\n' "$1"
  exit 1
}

PYTHON="$ROOT/python_code/.venv/bin/python"
[[ -x "$PYTHON" ]] || fail_fast "Python environment missing at python_code/.venv/bin/python. Responsible: Tarek. Create it as described in README.md."

[[ -x "$ROOT/java_code/mvnw" ]] || fail_fast "Java Maven Wrapper missing at java_code/mvnw. Responsible: Tarek."

if ! (cd "$ROOT/java_code" && ./mvnw --batch-mode --no-transfer-progress clean verify) >"$JAVA_LOG" 2>&1; then
  printf 'MDIP COMPLETION AUDIT\nOverall: NOT COMPLETE\n\nJAVA BUILD / TESTS FAILED (Responsible: Tarek)\n'
  tail -n 80 "$JAVA_LOG"
  exit 1
fi

if [[ -f "$ROOT/python_code/test_worker.py" ]]; then
  if ! "$PYTHON" "$ROOT/python_code/test_worker.py" >"$PY_LOG" 2>&1; then
    printf 'MDIP COMPLETION AUDIT\nOverall: NOT COMPLETE\n\nPYTHON TESTS FAILED (Responsible: Tarek)\n'
    cat "$PY_LOG"
    exit 1
  fi
else
  fail_fast "Python test suite not found (expected python_code/test_worker.py). Responsible: Tarek."
fi

MATRIX=""
for f in docs/acceptance/completion_matrix.json docs/completion_matrix.json completion_matrix.json; do
  if [[ -f "$ROOT/$f" ]]; then MATRIX="$ROOT/$f"; break; fi
done
if [[ -z "$MATRIX" ]]; then
  printf 'MDIP COMPLETION AUDIT\nOverall: NOT COMPLETE\nJava tests: PASS\nPython tests: PASS\n\n'
  printf 'MISSING REQUIREMENTS MATRIX\n- No docs/acceptance/completion_matrix.json. Responsible: Tarek.\n'
  exit 1
fi

"$PYTHON" -I - "$ROOT" "$MATRIX" <<'PY'
import json, re, sys, zipfile, datetime
from pathlib import Path

root = Path(sys.argv[1]).resolve()
matrix_path = Path(sys.argv[2]).resolve()

def header_fail(msg):
    print("MDIP COMPLETION AUDIT\nOverall: NOT COMPLETE\n")
    print(msg)
    sys.exit(1)

try:
    matrix = json.loads(matrix_path.read_text(encoding="utf-8"))
except Exception as exc:
    header_fail(f"Invalid completion matrix ({exc}). Responsible: Tarek.")

def inside(rel):
    """Resolve a repository-relative path; None if it escapes the repository."""
    if not isinstance(rel, str) or not rel.strip():
        return None
    p = (root / rel).resolve()
    try:
        p.relative_to(root)
    except ValueError:
        return None
    return p

# Every check is one row: (category, title, responsible, ok, needed)
checks = []
optional = []
def check(category, title, ok, needed, responsible="Tarek", author=None):
    who = responsible if not author or author == responsible else f"{responsible} (original author: {author})"
    checks.append((category, title, who, bool(ok), needed))

team = matrix.get("team") if isinstance(matrix.get("team"), dict) else {}
sole_owner = team.get("sole_owner")
allowed_owners = {"Tarek", "Ayoub", "Shokor"}

# ---------- test references must resolve to real tests ----------
java_tests = {p.stem: p.read_text(encoding="utf-8", errors="ignore")
              for p in (root / "java_code/src/test").rglob("*.java")}
py_test_file = root / "python_code/test_worker.py"
py_tests = py_test_file.read_text(encoding="utf-8", errors="ignore") if py_test_file.is_file() else ""

def test_exists(ref):
    if not isinstance(ref, str) or not ref.strip():
        return False
    cls, _, method = ref.partition(".")
    if cls == "test_worker":
        return bool(method) and re.search(rf"def {re.escape(method)}\(", py_tests) is not None
    src = java_tests.get(cls)
    if src is None:
        return False
    return not method or re.search(rf"void {re.escape(method)}\(", src) is not None

# ---------- 1. requirement rows from the professor's specification ----------
requirements = matrix.get("requirements")
if not isinstance(requirements, list) or not requirements:
    header_fail("Completion matrix has no 'requirements' array. Responsible: Tarek.")

req_ids = set()
for i, req in enumerate(requirements, 1):
    if not isinstance(req, dict):
        check("matrix", f"Requirement #{i} is malformed", False, "Fix the matrix entry.")
        continue
    rid = str(req.get("id", f"#{i}"))
    req_ids.add(rid)
    title = f"{rid} {req.get('title', '')}".strip()
    category = str(req.get("category", "uncategorised"))
    owner = str(req.get("owner", "Tarek"))
    author = req.get("original_author")
    status = str(req.get("status", "missing")).lower()
    evidence = req.get("evidence") if isinstance(req.get("evidence"), list) else []
    tests = req.get("tests") if isinstance(req.get("tests"), list) else []

    problems = []
    if owner not in allowed_owners:
        problems.append(f"unknown owner '{owner}'")
    if sole_owner and owner != sole_owner:
        problems.append(f"owner is {owner} but the sole owner is {sole_owner}")
    if status not in {"done", "complete", "passed"}:
        problems.append(req.get("blocker") or f"status is '{status}'")
    if not evidence:
        problems.append("no evidence listed")
    for item in evidence:
        p = inside(item)
        if p is None:
            problems.append(f"evidence path invalid or outside the repository ({item})")
        elif not p.exists():
            problems.append(f"evidence missing on disk ({item})")
    if req.get("requires_test") and not tests:
        problems.append("requires_test but no tests referenced")
    for t in tests:
        if not test_exists(t):
            problems.append(f"referenced test not found ({t})")
    needed = "; ".join(problems)
    if req.get("action") and problems:
        needed += f". Action: {req['action']}"
    if req.get("required", True) is False:
        optional.append((title, not problems, needed))
    else:
        check(category, title, not problems, needed, owner, author)

# ---------- 2. the five academic deliverables, verified from the files themselves ----------
D = matrix.get("deliverables") if isinstance(matrix.get("deliverables"), dict) else {}
def d(name):
    v = D.get(name)
    return v if isinstance(v, dict) else {}

def signed(entry):
    return str(entry.get("status", "")).lower() == "complete" and entry.get("signed_off_by") == "Tarek"

# 2.1 written report
rep = d("report")
rp = inside(rep.get("path", "docs/report/report.md"))
probs = []
if rp is None or not rp.is_file():
    probs.append(f"report file missing ({rep.get('path', 'docs/report/report.md')})")
else:
    text = rp.read_text(encoding="utf-8", errors="ignore")
    low = text.lower()
    heads = " ".join(l.lower() for l in text.splitlines() if l.startswith("#"))
    for label, pats in [("method", ["method"]), ("parameters", ["parameter"]), ("results", ["result"]),
                        ("evaluation metrics", ["evaluation", "metric"]), ("cross-testing", ["cross-test", "cross test"]),
                        ("limitations", ["limitation"]), ("appendix", ["appendix"]),
                        ("AI-assistance disclosure", ["ai assist", "ai-assist", "disclosure"])]:
        if not any(p in heads for p in pats):
            probs.append(f"no '{label}' section heading")
    if len(re.findall(r"^\|\s*-{3}", text, flags=re.M)) < 3:
        probs.append("fewer than 3 results tables")
    figs = re.findall(r"!\[[^\]]*\]\(([^)\s]+)\)", text)
    if len(figs) < 3:
        probs.append("fewer than 3 figures")
    for f in figs:
        fp = (rp.parent / f).resolve()
        if not fp.is_file():
            probs.append(f"figure not found ({f})")
    for marker in ("todo", "tbd", "unknown", "lorem"):
        if re.search(rf"\b{marker}\b", low):
            probs.append(f"placeholder text '{marker.upper()}' still present")
if not signed(rep):
    probs.append("not signed off (deliverables.report.status 'complete' and signed_off_by 'Tarek')")
check("academic_deliverables", "Written report", not probs,
      "; ".join(probs) + (f". Action: {rep['action']}" if probs and rep.get("action") else ""))

# 2.2 45-second vertical video
vid = d("video")
vp = inside(vid.get("path", "45sec_video.mp4"))
probs = []
if vp is None or not vp.is_file() or vp.stat().st_size == 0:
    probs.append(f"video file missing ({vid.get('path', 'docs/deliverables/video/mdib_45s.mp4')})")
else:
    try:
        import cv2
        cap = cv2.VideoCapture(str(vp))
        fps = cap.get(cv2.CAP_PROP_FPS) or 0
        frames = cap.get(cv2.CAP_PROP_FRAME_COUNT) or 0
        w = cap.get(cv2.CAP_PROP_FRAME_WIDTH); h = cap.get(cv2.CAP_PROP_FRAME_HEIGHT)
        cap.release()
        if fps <= 0 or frames <= 0:
            probs.append("video cannot be decoded")
        else:
            secs = frames / fps
            if not 40 <= secs <= 50:
                probs.append(f"duration {secs:.1f}s, expected about 45s (40-50)")
            if not h > w:
                probs.append(f"not vertical ({int(w)}x{int(h)})")
    except Exception as exc:
        probs.append(f"video check failed ({exc})")
if not signed(vid):
    probs.append("not signed off: Tarek confirms it shows the real tool covering ingest, diagnosis, poisoning with reference selection, de-poisoning and retrieval")
check("academic_deliverables", "45-second vertical video", not probs,
      "; ".join(probs) + (f". Action: {vid['action']}" if probs and vid.get("action") else ""))

# 2.3 three-minute presentation
pre = d("presentation")
pp = inside(pre.get("path", "docs/deliverables/presentation/mdib_presentation.pptx"))
probs = []
if pp is None or not pp.is_file():
    probs.append(f"deck missing ({pre.get('path', 'docs/deliverables/presentation/mdib_presentation.pptx')})")
else:
    try:
        with zipfile.ZipFile(pp) as z:
            slides = [n for n in z.namelist() if re.fullmatch(r"ppt/slides/slide\d+\.xml", n)]
            alltext = " ".join(z.read(n).decode("utf-8", "ignore") for n in slides).lower()
        if len(slides) < 5:
            probs.append(f"only {len(slides)} slides")
        if "appendix" not in alltext:
            probs.append("no Appendix section (the brief asks for one)")
    except zipfile.BadZipFile:
        probs.append("not a valid .pptx")
rehearsed = [r for r in pre.get("rehearsals", []) if isinstance(r, dict)
             and isinstance(r.get("duration_seconds"), (int, float)) and r["duration_seconds"] <= 180]
if not rehearsed:
    probs.append("no timed rehearsal <= 180 s logged in deliverables.presentation.rehearsals")
if not signed(pre):
    probs.append("not signed off by Tarek")
check("academic_deliverables", "3-minute presentation slides", not probs,
      "; ".join(probs) + (f". Action: {pre['action']}" if probs and pre.get("action") else ""))

# 2.4 live demonstration
demo = d("live_demo")
sp = inside(demo.get("script", "docs/deliverables/demo/demo_script.md"))
probs = []
if sp is None or not sp.is_file():
    probs.append(f"demo script missing ({demo.get('script', 'docs/deliverables/demo/demo_script.md')})")
else:
    if "backup" not in sp.read_text(encoding="utf-8", errors="ignore").lower():
        probs.append("demo script has no backup plan")
ok_reh = [r for r in demo.get("rehearsals", []) if isinstance(r, dict) and r.get("succeeded") is True
          and isinstance(r.get("duration_seconds"), (int, float)) and r["duration_seconds"] <= 120]
if not ok_reh:
    probs.append("no successful rehearsal <= 120 s logged in deliverables.live_demo.rehearsals")
performed = demo.get("performed_on")
try:
    datetime.date.fromisoformat(str(performed))
except ValueError:
    probs.append("not yet performed in class (deliverables.live_demo.performed_on is empty)")
if str(demo.get("status", "")).lower() != "complete":
    probs.append("status is not 'complete'")
check("academic_deliverables", "2-minute live demonstration", not probs,
      "; ".join(probs) + (f". Action: {demo['action']}" if probs and demo.get("action") else ""))

# 2.5 image-format rule, documented from the assignment PDF (decision D4: the PDF is the only
# source; photo origin/licence is not a requirement). The rule itself is re-measured in gate 3.2
# (uint8, 3-channel, L-inf <= eps) and judged visually on the checklist (P1.FMT).
manifest = None
try:
    manifest = json.loads((root / "docs/acceptance/attack_manifest.json").read_text(encoding="utf-8"))
except Exception:
    pass
fmt = inside("docs/acceptance/image_format.md")
probs = []
if fmt is None or not fmt.is_file():
    probs.append("docs/acceptance/image_format.md missing")
else:
    ftxt = fmt.read_text(encoding="utf-8", errors="ignore")
    if "MDIP_2026_2027_project.pdf" not in ftxt or "8-bit unsigned" not in ftxt:
        probs.append("image_format.md does not quote the assignment PDF's format rule")
    for marker in ("UNKNOWN", "TBD", "TODO"):
        if marker in ftxt:
            probs.append(f"image_format.md contains '{marker}'")
check("acceptance_gates", "Image-format rule documented from the assignment PDF", not probs,
      "; ".join(probs) + (". Action: write docs/acceptance/image_format.md from PDF p.1." if probs else ""))

# ---------- 3. acceptance gates ----------
# 3.1 assignment source
srcs = matrix.get("assignment_source")
check("acceptance_gates", "Professor assignment referenced (with SHA-256)",
      isinstance(srcs, list) and any(isinstance(s, dict) and s.get("sha256") for s in srcs),
      "Add the assignment PDF with its SHA-256 to assignment_source.")

# 3.2 instructor-format images/ (>= 5 images, different attacks and targets), re-measured
probs = []
try:
    import cv2, numpy as np
    im = json.loads((root / "docs/acceptance/images_manifest.json").read_text(encoding="utf-8"))
    cases = im.get("cases", [])
    img_dir = root / "images"
    acc = r"\d\.\d\d"
    lab = r"[a-z]+(?:-[a-z]+)*"
    pat_o = re.compile(rf"^{lab}_{acc}\.png$")
    pat_a = re.compile(rf"^{lab}_{acc}_to_{lab}_{acc}_yolov8n_[a-z0-9-]+\.png$")
    pat_r = re.compile(rf"^{lab}_{lab}_{lab}_{acc}_[a-z0-9-]+\.png$")
    listed = set()
    origs, targets, algos, ok_attacks, ok_repairs = set(), set(), set(), 0, 0
    for n, c in enumerate(cases, 1):
        o, a, r = (inside(c[k]) for k in ("original", "attacked", "repaired"))
        for p, pat, k in ((o, pat_o, "original"), (a, pat_a, "attacked"), (r, pat_r, "repaired")):
            if p is None or not p.is_file() or p.parent != img_dir:
                raise ValueError(f"case {n}: {k} file missing from images/: {c[k]}")
            if not pat.match(p.name):
                raise ValueError(f"case {n}: {p.name} does not follow the instructor's naming format")
            listed.add(p.name)
        if not o.name.endswith(f"_{c['original_accuracy']:.2f}.png") or f"_to_{c['attacked_label'].replace(' ', '-')}_{c['attacked_accuracy']:.2f}_" not in a.name:
            raise ValueError(f"case {n}: accuracies in the file names do not match the measured values")
        x = cv2.imread(str(a), cv2.IMREAD_UNCHANGED)
        cl = cv2.imread(str(inside(c["clean640"])), cv2.IMREAD_UNCHANGED)
        if x is None or x.dtype != np.uint8 or x.ndim != 3 or cl is None or cl.shape != x.shape:
            raise ValueError(f"case {n}: attacked image or its clean 640x640 parent unreadable")
        linf = int(np.abs(x.astype(int) - cl.astype(int)).max())
        if linf > int(c["eps"]):
            raise ValueError(f"case {n}: L-inf {linf} exceeds eps {c['eps']}")
        origs.add(o.name)
        if c.get("attack_success"):
            ok_attacks += 1; targets.add(c["target"]); algos.add(c["attack_name"])
        if c.get("recovered"):
            ok_repairs += 1
    extra = sorted(p.name for p in img_dir.iterdir() if p.is_file() and p.name not in listed)
    if extra:
        raise ValueError(f"images/ has files outside the manifest: {', '.join(extra)}")
    if len(origs) < 5:
        raise ValueError(f"only {len(origs)} distinct originals (need 5)")
    if ok_attacks < 5 or len(targets) < 5:
        raise ValueError(f"{ok_attacks} successful attacks with {len(targets)} distinct targets (need 5 and 5)")
    if len(algos) < 2:
        raise ValueError("all attacks use the same algorithm")
    if ok_repairs < 5:
        raise ValueError(f"only {ok_repairs} repaired images recover the original label (need 5)")
except Exception as exc:
    probs.append(str(exc))
check("acceptance_gates", "images/ in the instructor's format: >= 5 originals, attacks with different targets and algorithms, repairs (re-measured L-inf <= eps)",
      not probs, "; ".join(probs))

# 3.3 GUI screenshots
shots_dir = root / "docs/screenshots"
shots = [p for p in shots_dir.rglob("*") if p.is_file() and p.suffix.lower() in {".png", ".jpg", ".jpeg"}
         and p.stat().st_size > 0] if shots_dir.is_dir() else []
check("acceptance_gates", "GUI screenshots from the running app (>= 3) with index",
      len(shots) >= 3 and (shots_dir / "README.md").is_file(),
      f"{len(shots)} screenshots; docs/screenshots/README.md required.")

# 3.4 manual acceptance checklist: every box ticked and signed
probs = []
cl = root / "docs/acceptance/acceptance_checklist.md"
if not cl.is_file():
    probs.append("docs/acceptance/acceptance_checklist.md missing")
else:
    body = cl.read_text(encoding="utf-8", errors="ignore")
    low = body.lower()
    for term in ("gui", "import", "detect", "attack", "cbir", "diagnos", "restor", "lineage"):
        if term not in low:
            probs.append(f"checklist does not cover '{term}'")
    unticked = len(re.findall(r"^\s*- \[ \]", body, flags=re.M))
    ticked = len(re.findall(r"^\s*- \[[xX]\]", body, flags=re.M))
    if unticked or not ticked:
        probs.append(f"{unticked} of {unticked + ticked} items not ticked")
    rb = re.search(r"Reviewed by:\s*(\S.*)", body)
    if not rb or "tarek" not in rb.group(1).lower():
        probs.append("not signed 'Reviewed by: Tarek'")
check("acceptance_gates", "Manual end-to-end acceptance checklist", not probs, "; ".join(probs))

# 3.5 manual validation sign-off in the matrix
mv = matrix.get("manual_validation") if isinstance(matrix.get("manual_validation"), dict) else {}
check("acceptance_gates", "Tarek's GUI-quality and end-to-end sign-off",
      mv.get("gui_review") == "passed" and mv.get("end_to_end") == "passed" and mv.get("reviewed_by") == "Tarek",
      "Set manual_validation.gui_review and end_to_end to 'passed' and reviewed_by to 'Tarek' after the checklist.")

# 3.6 README
rd = root / "README.md"
rtxt = rd.read_text(encoding="utf-8", errors="ignore").lower() if rd.is_file() else ""
check("acceptance_gates", "README describes the GUI and how to run it",
      ("javafx" in rtxt or "desktop application" in rtxt) and "mvnw" in rtxt,
      "README.md must describe the desktop GUI and the mvnw run commands.")

# 3.7 structure
st = matrix.get("structure") if isinstance(matrix.get("structure"), dict) else {}
missing_paths = [i.get("path") for i in st.get("required_paths", []) if isinstance(i, dict)
                 and (inside(i.get("path")) is None or not inside(i.get("path")).exists())]
check("acceptance_gates", "Required repository structure",
      st.get("verified") is True and st.get("required_paths") and not missing_paths,
      "Missing: " + ", ".join(map(str, missing_paths)) if missing_paths else "structure.verified must be true with required_paths.")

# 3.8 team audit: every member's delivered work audited; every gap is a tracked requirement
for member in ("Tarek", "Ayoub", "Shokor"):
    info = team.get(member) if isinstance(team.get(member), dict) else {}
    probs = []
    if info.get("status") not in {"verified", "complete", "done"}:
        probs.append("contribution not audited")
    ev = info.get("evidence") or []
    if not ev:
        probs.append("no evidence")
    for e in ev:
        p = inside(e)
        if p is None or not p.exists():
            probs.append(f"evidence missing ({e})")
    for gap in info.get("gaps_reassigned_to_Tarek", []):
        if gap not in req_ids:
            probs.append(f"reassigned gap {gap} is not a requirement row")
    check("acceptance_gates", f"{member}'s contribution audited, gaps tracked", not probs, "; ".join(probs))

# ---------- report ----------
if all(ok for _, _, _, ok, _ in checks):
    print("BAKSHEESH")
    sys.exit(0)

done = sum(ok for _, _, _, ok, _ in checks)
total = len(checks)
print("MDIP COMPLETION AUDIT")
print("Java tests: PASS   Python tests: PASS")
print(f"Overall verified completion: {round(100 * done / total)}% ({done}/{total} required items)")
if sole_owner:
    print(f"Sole owner and responsible for every open item: {sole_owner}")
print("\nBy category:")
cats = {}
for c, _, _, ok, _ in checks:
    cats.setdefault(c, [0, 0]); cats[c][0] += ok; cats[c][1] += 1
for c, (k, n) in cats.items():
    print(f"- {c}: {round(100 * k / n)}% ({k}/{n})")
print("\nMISSING / NOT VERIFIED")
for c, title, who, ok, needed in checks:
    if not ok:
        print(f"- [{c}] {title}\n    Responsible: {who}\n    Needed: {needed}")
if optional:
    print("\nOPTIONAL (bonus, not required for BAKSHEESH)")
    for title, ok, needed in optional:
        print(f"- {title}: {'done' if ok else 'not done - ' + needed}")
print("\nNOT CERTIFIED COMPLETE. Resolve every item above with real evidence, then rerun ./BAKSHEESH.sh.")
sys.exit(1)
PY
