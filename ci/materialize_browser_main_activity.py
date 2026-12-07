#!/usr/bin/env python3
"""Prove MainActivity is the pinned browser-auth baseline plus reviewed Timeline hunks."""
import base64
from hashlib import sha256
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXPECTED_BASELINE = "7c5633c0672682c3c0f302fa097891275776bbce10c0b337ba5df3f7fb167f4a"
parts = sorted((ROOT / "ci/browser_java_chunks").glob("main_activity.part*"))
if not parts or [p.name for p in parts] != [f"main_activity.part{i:02d}" for i in range(len(parts))]:
    raise SystemExit("FAIL: pinned browser-auth chunks missing or out of order")
try:
    baseline_bytes = base64.b64decode("".join(p.read_text(encoding="ascii").strip() for p in parts), validate=True)
except Exception as exc:
    raise SystemExit(f"FAIL: invalid browser-auth chunks ({type(exc).__name__})")
if sha256(baseline_bytes).hexdigest() != EXPECTED_BASELINE:
    raise SystemExit("FAIL: original browser-auth baseline digest mismatch")
baseline = baseline_bytes.decode("utf-8")

# Reproduce only the additions observed in the reviewed unified diff. The pinned
# baseline hash remains unchanged; no file is restored or silently re-pinned.
def once(text, old, new, label):
    count = text.count(old)
    if count != 1:
        raise SystemExit(f"FAIL: {label} anchor count was {count}, expected 1")
    return text.replace(old, new, 1)

expected = once(
    baseline,
    """    private PrivateProfileBridge profileBridge;
    private boolean webMessageListenerInstalled;""",
    """    private PrivateProfileBridge profileBridge;
    private BitacornerPostsBridge postsBridge;
    private boolean webMessageListenerInstalled;""",
    "Timeline bridge field")
expected = once(
    expected,
    """        profileBridge = new PrivateProfileBridge(auth, firestore, web, this::isTrustedPageActive);""",
    """        BridgeOwnerPolicy.Session bridgeSession = new BridgeOwnerPolicy.Session() {
            @Override public String currentUid() {
                FirebaseUser user = auth == null ? null : auth.getCurrentUser();
                return user == null ? null : user.getUid();
            }
            @Override public String approvedUid() {
                return getSharedPreferences(AUTH_PREFS, MODE_PRIVATE).getString(AUTH_APPROVED_UID_KEY, null);
            }
            @Override public boolean authMutationPending() { return AUTH_GATE.isFirebaseMutationPending(); }
            @Override public boolean trustedPageActive() { return isTrustedPageActive(); }
        };
        profileBridge = new PrivateProfileBridge(auth, firestore, web, this::isTrustedPageActive, bridgeSession);
        postsBridge = new BitacornerPostsBridge(auth, firestore, web, this::isTrustedPageActive, bridgeSession);""",
    "shared owner-session policy for profile and Timeline")
expected = once(
    expected,
    """                default:
                    // Unknown actions are deliberately ignored; no generic method/path/query is exposed.""",
    """                case "posts.load": {
                    Object requestId = request.opt("requestId");
                    if (!hasExactKeys(request, "action", "requestId") || !(requestId instanceof String) ||
                            !((String) requestId).matches("[A-Za-z0-9_-]{1,64}") || postsBridge == null) return;
                    postsBridge.loadTimeline((String) requestId);
                    break;
                }
                case "posts.create": {
                    Object requestId = request.opt("requestId");
                    if (!hasExactKeys(request, "action", "requestId", "body") || !(requestId instanceof String) ||
                            !((String) requestId).matches("[A-Za-z0-9_-]{1,64}") || postsBridge == null) return;
                    Object body = request.opt("body");
                    if (body instanceof String) postsBridge.createPost((String) requestId, (String) body);
                    break;
                }
                default:
                    // Unknown actions are deliberately ignored; no generic method/path/query is exposed.""",
    "fixed Timeline actions and request schemas")
target = ROOT / "app/src/main/java/ug/futubiz/bitacorner/MainActivity.java"
if target.exists() and target.read_bytes() != expected.encode("utf-8"):
    raise SystemExit("FAIL: refusing to overwrite a different MainActivity")
target.parent.mkdir(parents=True, exist_ok=True)
target.write_bytes(expected.encode("utf-8"))
print(f"PASS: pinned OAuth baseline SHA-256 {EXPECTED_BASELINE} verified")
print("PASS: assembled exact browser-auth + reviewed profile/Timeline MainActivity")
