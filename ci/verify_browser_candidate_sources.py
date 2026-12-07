#!/usr/bin/env python3
"""Verify source in place; never write into app/src or restore source files."""
import base64
import gzip
from hashlib import sha256
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXPECTED_UI = "be97db17b36f1e16fef5edc75846ba847179a068014a418ef7138a657ffd33e8"
EXPECTED_SOURCE_JAVA = "7c5633c0672682c3c0f302fa097891275776bbce10c0b337ba5df3f7fb167f4a"
EXPECTED_PATCHED_JAVA = "2c580ec57c4e6ed7dd34d0abfead06cbf6f2246fe1b25028e9ee2febeee9ca64"
workflow = (ROOT / ".github/workflows/profile-candidate.yml").read_text(encoding="utf-8")
if "python3 ci/restore_candidate_sources.py" in workflow or "python3 ci/restore_ui_asset.py" in workflow:
    raise SystemExit("FAIL: workflow invokes a source restorer")
if "ci/verify_browser_candidate_sources.py" not in workflow or "ci/materialize_browser_asset.py" not in workflow:
    raise SystemExit("FAIL: workflow lacks safe candidate checks")
if "ci/test_auth_operation_gate_regressions.py" not in workflow:
    raise SystemExit("FAIL: workflow lacks serialized-auth race regression checks")
if "ci/test_active_activity_completion_regression.py" not in workflow:
    raise SystemExit("FAIL: workflow lacks the Activity-recreation auth regression")
if ("ci/AuthRaceGateSmoke.java" not in workflow or "javac -d" not in workflow
        or "AuthOperationGate.java" not in workflow or "AuthResumePolicy.java" not in workflow):
    raise SystemExit("FAIL: workflow lacks the dependency-free Java auth-gate smoke test")
for name in ("restore_candidate_sources.py", "restore_ui_asset.py"):
    legacy = (ROOT / "ci" / name).read_text(encoding="utf-8")
    if "FAIL CLOSED" not in legacy or "write_bytes(" in legacy:
        raise SystemExit(f"FAIL: legacy restorer is not disabled: {name}")
main = ROOT / "app/src/main/java/ug/futubiz/bitacorner/MainActivity.java"
main_bytes = main.read_bytes()
if sha256(main_bytes).hexdigest() != EXPECTED_PATCHED_JAVA:
    raise SystemExit("FAIL: patched browser-auth MainActivity hash mismatch")
java_parts = sorted((ROOT / "ci/browser_java_chunks").glob("main_activity.part*"))
if not java_parts or [p.name for p in java_parts] != [f"main_activity.part{i:02d}" for i in range(len(java_parts))]:
    raise SystemExit("FAIL: pinned MainActivity chunks missing or out of order")
try:
    java_source = base64.b64decode("".join(p.read_text(encoding="ascii").strip() for p in java_parts), validate=True)
except Exception as exc:
    raise SystemExit(f"FAIL: MainActivity source chunks invalid ({type(exc).__name__})")
scope_lines = b"            provider.addScope(\"email\");\n            provider.addScope(\"profile\");\n"
if (sha256(java_source).hexdigest() != EXPECTED_SOURCE_JAVA or java_source.count(scope_lines) != 1
        or java_source.replace(scope_lines, b"") != main_bytes):
    raise SystemExit("FAIL: original pinned Java source or exact reviewed patch mismatch")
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
print("PASS: original MainActivity SHA-256 and exact compile compatibility patch verified")
print("PASS: no source-restoration step can overwrite checked-in source")