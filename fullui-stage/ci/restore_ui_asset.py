from pathlib import Path
import base64
import gzip
import re

root = Path(__file__).resolve().parents[1]
parts = sorted((root / 'ci').glob('ui.part*'))
expected = [f'ui.part{i:02d}' for i in range(4)]
if [part.name for part in parts] != expected:
    raise SystemExit('Expected four ordered compressed UI source chunks')
encoded = ''.join(part.read_text(encoding='ascii') for part in parts)
asset = gzip.decompress(base64.b64decode(encoded, validate=True)).decode('utf-8')
css = (root / 'ci' / 'responsive_auth_layer.css').read_text(encoding='utf-8')
js = (root / 'ci' / 'responsive_auth.js').read_text(encoding='utf-8')
head_end = re.search(r'</head\s*>', asset, flags=re.IGNORECASE)
if not head_end:
    raise SystemExit('Full UI HTML is missing a head close tag; refusing to write an unverified injection')
injected = (
    '<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">\n'
    '<style id="bc-responsive-auth-styles">\n' + css + '\n</style>\n'
    '<script id="bc-responsive-auth-help">\n' + js + '\n</script>\n'
)
asset = asset[:head_end.start()] + injected + asset[head_end.start():]
out = root / 'app/src/main/assets/bitacorner-prototype.html'
out.parent.mkdir(parents=True, exist_ok=True)
out.write_bytes(asset.encode('utf-8'))
print(f'Restored responsive full UI asset ({len(asset.encode("utf-8"))} bytes) from {len(parts)} sanitized source chunks.')
