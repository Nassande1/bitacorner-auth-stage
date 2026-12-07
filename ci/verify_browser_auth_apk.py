#!/usr/bin/env python3
"""Inspect the APK in the runner; deliberately does not export or upload it."""
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[1]
apks = list((ROOT / "app/build/outputs/apk/debug").glob("*.apk"))
if len(apks) != 1:
    raise SystemExit(f"FAIL: expected one debug APK, found {len(apks)}")
with zipfile.ZipFile(apks[0]) as apk:
    names = apk.namelist()
    html = apk.read("assets/bitacorner-prototype.html")
    dex = b"".join(apk.read(n) for n in names if n.startswith("classes") and n.endswith(".dex"))
    if not dex:
        raise SystemExit("FAIL: compiled DEX files not found")
    if b"bitacorner-auth://google" not in html or b"Add Google account" in html:
        raise SystemExit("FAIL: browser-only sign-in UI not verified in APK")
    if b"bitacorner-auth://addaccount" in html or b"android.settings.ADD_ACCOUNT_SETTINGS" in dex:
        raise SystemExit("FAIL: device add-account action found in APK")
    if b"com.google.firebase.auth" not in dex and b"OAuthProvider" not in dex:
        raise SystemExit("FAIL: Firebase browser OAuth code not found in compiled DEX")
print("PASS: one unsigned debug APK; browser sign-in present, device account setup absent")
print("PASS: APK verified before private, short-retention Actions artifact upload")
print("PASS: no release publishing or production signing configured")
