#!/usr/bin/env python3
"""Materialize the verified browser UI only under app/build, never app/src."""
import base64
import gzip
from hashlib import sha256
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXPECTED = "be97db17b36f1e16fef5edc75846ba847179a068014a418ef7138a657ffd33e8"
parts = sorted((ROOT / "ci/browser_ui_chunks").glob("ui.part*"))
if not parts or [p.name for p in parts] != [f"ui.part{i:02d}" for i in range(len(parts))]:
    raise SystemExit("FAIL: browser UI source chunks missing or out of order")
try:
    data = gzip.decompress(base64.b64decode("".join(p.read_text(encoding="ascii").strip() for p in parts), validate=True))
except Exception as exc:
    raise SystemExit(f"FAIL: invalid browser UI chunks ({type(exc).__name__})")
if sha256(data).hexdigest() != EXPECTED:
    raise SystemExit("FAIL: browser UI source digest mismatch")
out = ROOT / "app/build/generated/browserAuthAssets/bitacorner-prototype.html"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_bytes(data)
print(f"PASS: verified UI materialized only in build output ({len(data)} bytes)")
