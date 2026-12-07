#!/usr/bin/env python3
"""Restore large checked-in candidate sources from small verified gzip chunks."""
from pathlib import Path
import base64
import gzip
import hashlib

ROOT = Path(__file__).resolve().parents[1]
SOURCES = {
    "app/src/main/assets/bitacorner-prototype.html": ("ui", 8, "be97db17b36f1e16fef5edc75846ba847179a068014a418ef7138a657ffd33e8"),
    "app/src/main/java/ug/futubiz/bitacorner/MainActivity.java": ("main_activity", 2, "418b6effea6aa4c90cd1a7c0b5e9650c16f5c2573d8c659a803b52241b735cad"),
}


def restore(target: str, name: str, count: int, expected_sha256: str) -> None:
    parts = [ROOT / "ci/source_chunks" / f"{name}.part{i:02d}" for i in range(count)]
    if any(not part.is_file() for part in parts):
        raise SystemExit(f"Missing source chunk for {name}.")
    encoded = "".join(part.read_text(encoding="ascii").strip() for part in parts)
    try:
        data = gzip.decompress(base64.b64decode(encoded, validate=True))
    except Exception as error:
        raise SystemExit(f"Invalid compressed source for {name}: {type(error).__name__}")
    actual = hashlib.sha256(data).hexdigest()
    if actual != expected_sha256:
        raise SystemExit(f"Source integrity check failed for {name}.")
    output = ROOT / target
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(data)
    print(f"PASS: restored and verified {target}")


if __name__ == "__main__":
    for output, (name, count, digest) in SOURCES.items():
        if not digest:
            raise SystemExit("Source digest not configured.")
        restore(output, name, count, digest)
