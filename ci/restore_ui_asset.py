from pathlib import Path
import base64, gzip

root = Path(__file__).resolve().parents[1]
parts = sorted((root / 'ci').glob('ui.part*'))
if len(parts) != 4 or [p.name for p in parts] != [f'ui.part{i:02d}' for i in range(4)]:
    raise SystemExit('Expected four ordered compressed UI source chunks')
encoded = ''.join(p.read_text(encoding='ascii') for p in parts)
asset = gzip.decompress(base64.b64decode(encoded, validate=True))
out = root / 'app/src/main/assets/bitacorner-prototype.html'
out.parent.mkdir(parents=True, exist_ok=True)
out.write_bytes(asset)
print(f'Restored full UI asset ({len(asset)} bytes) from {len(parts)} sanitized source chunks.')
