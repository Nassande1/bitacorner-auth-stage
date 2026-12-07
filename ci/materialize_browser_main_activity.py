#!/usr/bin/env python3
"""Assemble only the pinned browser OAuth MainActivity from bounded upload chunks."""
import base64
from hashlib import sha256
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXPECTED = "573dd8cfcdaffc6a3dd1110ee0466eef79277a752150f30598566220fa074e86"
chunk_dir = ROOT / "ci/browser_java_chunks"
parts = sorted(chunk_dir.glob("main_activity.part*"))
if not parts or [p.name for p in parts] != [f"main_activity.part{i:02d}" for i in range(len(parts))]:
    raise SystemExit("FAIL: pinned MainActivity chunks missing or out of order")
try:
    source = base64.b64decode("".join(p.read_text(encoding="ascii").strip() for p in parts), validate=True)
except Exception as exc:
    raise SystemExit(f"FAIL: MainActivity chunks invalid ({type(exc).__name__})")
if sha256(source).hexdigest() != EXPECTED:
    raise SystemExit("FAIL: assembled MainActivity hash mismatch")
target = ROOT / "app/src/main/java/ug/futubiz/bitacorner/MainActivity.java"
if target.exists():
    if target.read_bytes() != source:
        raise SystemExit("FAIL: refusing to overwrite a different checked-out MainActivity")
else:
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(source)
print(f"PASS: assembled exact pinned MainActivity ({len(parts)} chunks; SHA-256 verified)")
