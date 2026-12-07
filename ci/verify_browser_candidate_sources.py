#!/usr/bin/env python3
"""Fail-closed integrity check for the isolated browser-auth candidate.

This check never restores or writes source files. The legacy source chunks in
this repository are intentionally not consulted because they predate browser
OAuth and would overwrite this candidate if restored.
"""
from hashlib import sha256
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXPECTED = {
    "app/src/main/assets/bitacorner-prototype.html": "be97db17b36f1e16fef5edc75846ba847179a068014a418ef7138a657ffd33e8",
    "app/src/main/java/ug/futubiz/bitacorner/MainActivity.java": "573dd8cfcdaffc6a3dd1110ee0466eef79277a752150f30598566220fa074e86",
}
workflow = (ROOT / ".github/workflows/profile-candidate.yml").read_text(encoding="utf-8")
if "python3 ci/restore_candidate_sources.py" in workflow or "python3 ci/restore_ui_asset.py" in workflow:
    raise SystemExit("FAIL: workflow must not invoke a source restorer.")
if "ci/verify_browser_candidate_sources.py" not in workflow:
    raise SystemExit("FAIL: workflow is missing the in-place source integrity check.")
for name in ("restore_candidate_sources.py", "restore_ui_asset.py"):
    legacy = (ROOT / "ci" / name).read_text(encoding="utf-8")
    if "FAIL CLOSED" not in legacy or "write_bytes(" in legacy:
        raise SystemExit(f"FAIL: legacy restorer is not disabled: {name}")
for relative, expected in EXPECTED.items():
    path = ROOT / relative
    if not path.is_file():
        raise SystemExit(f"FAIL: candidate source missing: {relative}")
    actual = sha256(path.read_bytes()).hexdigest()
    if actual != expected:
        raise SystemExit(f"FAIL: candidate source hash mismatch: {relative}")
    print(f"PASS: checked-in browser source hash {relative}")
print("PASS: source check is read-only; no restore step can overwrite candidate files")
