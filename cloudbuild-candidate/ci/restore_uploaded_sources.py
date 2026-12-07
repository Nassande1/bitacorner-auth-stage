from pathlib import Path
import base64, hashlib, sys
root=Path(__file__).resolve().parents[1]
manifest={
    'ui_html': ('app/src/main/assets/bitacorner-prototype.html', '805d05178ef082ac28622f984cacc08d194d498e2c39f4b58f5a45981a0a9541', 13),
    'MainActivity': ('app/src/main/java/ug/futubiz/bitacorner/MainActivity.java', '7c639f6b6a14a7a1518e8d082d341f537ea451172dede449151149b9c7424274', 3),
}
for key,(target,digest,count) in manifest.items():
    encoded=b''.join((root/'ci'/f'uploaded_{key}_{i:02d}.b64').read_bytes().strip() for i in range(count))
    raw=base64.b64decode(encoded, validate=True)
    if hashlib.sha256(raw).hexdigest()!=digest: raise SystemExit('Source payload hash mismatch: '+key)
    out=root/target; out.parent.mkdir(parents=True,exist_ok=True); out.write_bytes(raw)
    print('Restored verified source:',target)
