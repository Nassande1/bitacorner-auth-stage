#!/usr/bin/env python3
"""Assemble only the pinned browser OAuth MainActivity from bounded upload chunks."""
import base64
from hashlib import sha256
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXPECTED_SOURCE = "7c5633c0672682c3c0f302fa097891275776bbce10c0b337ba5df3f7fb167f4a"
EXPECTED_OUTPUT = "2c580ec57c4e6ed7dd34d0abfead06cbf6f2246fe1b25028e9ee2febeee9ca64"
chunk_dir = ROOT / "ci/browser_java_chunks"
parts = sorted(chunk_dir.glob("main_activity.part*"))
if not parts or [p.name for p in parts] != [f"main_activity.part{i:02d}" for i in range(len(parts))]:
    raise SystemExit("FAIL: pinned MainActivity chunks missing or out of order")
try:
    source = base64.b64decode("".join(p.read_text(encoding="ascii").strip() for p in parts), validate=True)
except Exception as exc:
    raise SystemExit(f"FAIL: MainActivity chunks invalid ({type(exc).__name__})")
if sha256(source).hexdigest() != EXPECTED_SOURCE:
    raise SystemExit("FAIL: original MainActivity chunk hash mismatch")
scope_lines = b"            provider.addScope(\"email\");\n            provider.addScope(\"profile\");\n"
if source.count(scope_lines) != 1:
    raise SystemExit("FAIL: expected single obsolete scope block missing")
source = source.replace(scope_lines, b"")
if sha256(source).hexdigest() != EXPECTED_OUTPUT:
    raise SystemExit("FAIL: patched MainActivity hash mismatch")
target = ROOT / "app/src/main/java/ug/futubiz/bitacorner/MainActivity.java"
if target.exists():
    if target.read_bytes() != source:
        raise SystemExit("FAIL: refusing to overwrite a different checked-out MainActivity")
else:
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(source)
print(f"PASS: assembled and hash-verified MainActivity ({len(parts)} source chunks; pinned minimal OAuth scopes)")