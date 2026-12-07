from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/ug/futubiz/bitacorner"
profile = (JAVA / "PrivateProfileBridge.java").read_text(encoding="utf-8")
posts = (JAVA / "BitacornerPostsBridge.java").read_text(encoding="utf-8")

def require(condition, message):
    if not condition:
        raise SystemExit(f"FAIL: {message}")

# Deployed web contract: owner-only users/{uid}, Google displayName (<=100),
# bio (<=300), createdAt and updatedAt. Writes merge only those profile fields.
require('collection("users").document(uid)' in profile,
        "profile path must be users/{authenticated uid}")
require('collection("privateProfiles")' not in profile,
        "obsolete privateProfiles collection must not be used")
require('"displayName", "bio", "createdAt", "updatedAt"' in profile,
        "profile allowlist must match the web document schema")
require("MAX_DISPLAY_NAME_CODEPOINTS = 100" in profile and
        "MAX_BIO_CODEPOINTS = 300" in profile,
        "profile limits must not exceed the deployed Firestore rules")
require("user.getDisplayName()" in profile and
        "String ignoredDisplayName" in profile,
        "displayName must come from the authenticated Google user")
require("SetOptions.merge()" in profile and
        'existing.get("createdAt")' in profile and
        "FieldValue.serverTimestamp()" in profile,
        "profile saves must preserve createdAt and merge only allowed fields")
require("!PrivateProfileReleaseGate.isEnabled()" in profile,
        "profile access must remain gated until verification")

# Web posts are exactly authorId, authorDisplayName, text, createdAt. Reads are
# authenticated, server-only, newest-first and capped at 50.
require('collection("posts")' in posts and
        '.orderBy("createdAt", Query.Direction.DESCENDING)' in posts and
        '.limit(MAX_POSTS)' in posts and '.get(Source.SERVER)' in posts,
        "timeline must read newest posts from Firestore server with a fixed limit")
require('"authorId", "authorDisplayName", "text", "createdAt"' in posts,
        "post allowlist must match the web document schema")
require("MAX_TEXT_CODEPOINTS = 280" in posts and
        "MAX_DISPLAY_NAME_CODEPOINTS = 100" in posts,
        "post limits must match the deployed Firestore rules")
require('post.put("authorId", uid)' in posts and
        'post.put("authorDisplayName", authorDisplayName)' in posts and
        'post.put("text", text)' in posts and
        'post.put("createdAt", FieldValue.serverTimestamp())' in posts,
        "post writes must use the exact web schema and authenticated author")
require('post.put("body",' not in posts and 'post.put("authorUid",' not in posts,
        "legacy post fields must never be written")
require("!PostsReleaseGate.isEnabled()" in posts,
        "feed access must remain gated until verification")
print("PASS: Android profile/posts bridges match the web Firestore schema; release gates remain closed.")
