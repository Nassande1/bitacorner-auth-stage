#!/usr/bin/env python3
"""Restore large checked-in candidate sources from small verified gzip chunks."""
from pathlib import Path
import base64
import gzip
import hashlib

ROOT = Path(__file__).resolve().parents[1]
SOURCES = {
    "app/src/main/assets/bitacorner-prototype.html": ("ui", 8, "f5cd7862136821723a8509c3dc92b3c04aded322bf1da05d3eaf056516ce3700"),
    "app/src/main/java/ug/futubiz/bitacorner/MainActivity.java": ("main_activity", 2, "8c56c59da11efaeaa1d8e74119796d7e332199b3b4b6116fccde13fd74492782"),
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
