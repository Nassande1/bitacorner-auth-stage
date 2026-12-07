#!/usr/bin/env python3
"""Verify source in place; never write into app/src or restore source files."""
import base64
import gzip
from hashlib import sha256
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXPECTED_UI = "be97db17b36f1e16fef5edc75846ba847179a068014a418ef7138a657ffd33e8"
EXPECTED_JAVA = "573dd8cfcdaffc6a3dd1110ee0466eef79277a752150f30598566220fa074e86"
workflow = (ROOT / ".github/workflows/profile-candidate.yml").read_text(encoding="utf-8")
if "python3 ci/restore_candidate_sources.py" in workflow or "python3 ci/restore_ui_asset.py" in workflow:
    raise SystemExit("FAIL: workflow invokes a source restorer")
if "ci/verify_browser_candidate_sources.py" not in workflow or "ci/materialize_browser_asset.py" not in workflow:
    raise SystemExit("FAIL: workflow lacks safe candidate checks")
for name in ("restore_candidate_sources.py", "restore_ui_asset.py"):
    legacy = (ROOT / "ci" / name).read_text(encoding="utf-8")
    if "FAIL CLOSED" not in legacy or "write_bytes(" in legacy:
        raise SystemExit(f"FAIL: legacy restorer is not disabled: {name}")
main = ROOT / "app/src/main/java/ug/futubiz/bitacorner/MainActivity.java"
if sha256(main.read_bytes()).hexdigest() != EXPECTED_JAVA:
    raise SystemExit("FAIL: browser-auth MainActivity hash mismatch")
parts = sorted((ROOT / "ci/browser_ui_chunks").glob("ui.part*"))
if not parts or [p.name for p in parts] != [f"ui.part{i:02d}" for i in range(len(parts))]:
    raise SystemExit("FAIL: browser UI source chunks missing or out of order")
try:
    compressed = base64.b64decode("".join(p.read_text(encoding="ascii").strip() for p in parts), validate=True)
    html = gzip.decompress(compressed)
except Exception as exc:
    raise SystemExit(f"FAIL: browser UI source chunks invalid ({type(exc).__name__})")
if sha256(html).hexdigest() != EXPECTED_UI:
    raise SystemExit("FAIL: browser UI candidate hash mismatch")
text = html.decode("utf-8")
if "bitacorner-auth://google" not in text or "bitacorner-auth://addaccount" in text:
    raise SystemExit("FAIL: browser-only auth UI not confirmed")
print(f"PASS: browser UI SHA-256 verified ({len(parts)} read-only chunks)")
print("PASS: browser-auth MainActivity SHA-256 verified")
print("PASS: no source-restoration step can overwrite checked-in source")
