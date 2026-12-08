#!/usr/bin/env python3
"""Materialize pinned UI, then apply isolated staged adapters under app/build only."""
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

html = data.decode("utf-8")
def replace_once(old, new, label):
    global html
    count = html.count(old)
    if count != 1:
        raise SystemExit(f"FAIL: expected one staging anchor for {label}, found {count}")
    html = html.replace(old, new, 1)

# Document-scoped IDs prevent late callbacks from a previous WebView load from colliding.
replace_once("  let requestSequence = 0;\n  let inFlight = null;\n  const newRequestId = () => `${authEpoch}_${++requestSequence}`;",
             "  let requestSequence = 0;\n  let inFlight = null;\n  // Correlation only; this is not an identity, credential, or authorization token.\n  const requestNonce = Date.now().toString(36) + '_' + Math.random().toString(36).slice(2, 10);\n  const newRequestId = () => `${authEpoch}_${requestNonce}_${++requestSequence}`;",
             "profile request IDs")
replace_once("    const releaseEnabled = options.releaseEnabled === true;\n    const state = {",
             "    const releaseEnabled = options.releaseEnabled === true;\n    // Correlation only; scope IDs to this document to reject delayed reload callbacks.\n    const requestNonce = Date.now().toString(36) + '_' + Math.random().toString(36).slice(2, 10);\n    const state = {",
             "Timeline request nonce")
replace_once("      pending: null,\n      disposed: false\n    };\n\n    function contentNode() { return doc && doc.getElementById('content'); }",
             "      pending: null,\n      requestSequence: 0,\n      disposed: false\n    };\n\n    function newRequestId() { return 'tl_' + requestNonce + '_' + state.epoch + '_' + (++state.requestSequence); }\n    function contentNode() { return doc && doc.getElementById('content'); }",
             "Timeline request correlation state")
replace_once("      state.pending = { kind: 'load', epoch: state.epoch, stale: false };\n      state.message = 'Loading posts…';\n      render();\n      try { bridge.loadTimeline(); }",
             "      const requestId = newRequestId();\n      state.pending = { kind: 'load', epoch: state.epoch, stale: false, requestId: requestId };\n      state.message = 'Loading posts…';\n      render();\n      try { bridge.loadTimeline(requestId); }",
             "Timeline load correlation")
replace_once("      state.pending = { kind: 'create', epoch: state.epoch, stale: false, text: text };\n      state.message = 'Submitting post…';\n      render();\n      try { bridge.createPost(text); }",
             "      const requestId = newRequestId();\n      state.pending = { kind: 'create', epoch: state.epoch, stale: false, text: text, requestId: requestId };\n      state.message = 'Submitting post…';\n      render();\n      try { bridge.createPost(requestId, text); }",
             "Timeline create correlation")
replace_once("      if (state.pending) state.pending.stale = true;\n      // Remove any previously rendered private feed immediately, even behind the login screen.",
             "      // Forget the pending UI operation; correlated native completions become inert.\n      state.pending = null;\n      // Remove any previously rendered private feed immediately, even behind the login screen.",
             "account transition clears pending UI op")
replace_once("      if (result.status === 'signed_out') {\n        // This response completes the outstanding bridge call; consume it before invalidating state.\n        state.pending = null;\n        clearForSignOut();\n        return;\n      }\n      const operation = state.pending;\n      if (!operation) return;",
             "      const operation = state.pending;\n      if (!operation || typeof result.requestId !== 'string' || result.requestId !== operation.requestId) return;\n      if (result.status === 'signed_out') {\n        state.pending = null;\n        clearForSignOut();\n        return;\n      }",
             "Timeline response correlation")
replace_once("      state.visible = tab === 'Timeline';\n      if (!state.visible && state.pending) state.pending.stale = true;\n      if (state.visible) {",
             "      state.visible = tab === 'Timeline';\n      if (!state.visible && state.pending) state.pending = null;\n      if (state.visible) {",
             "Timeline navigation invalidates pending UI op")
replace_once("          state.visible = tab === 'Timeline';\n          if (!state.visible && state.pending) state.pending.stale = true;\n          return oldShowTab.apply(this, arguments);",
             "          state.visible = tab === 'Timeline';\n          if (!state.visible && state.pending) state.pending = null;\n          return oldShowTab.apply(this, arguments);",
             "Timeline showTab invalidates pending UI op")
replace_once("          posts: state.posts.map(function (post) { return { body: post.body, createdAtMillis: post.createdAtMillis }; }),\n          message: state.message, pending: state.pending && { kind: state.pending.kind, stale: state.pending.stale } };",
             "          posts: state.posts.map(function (post) { return { body: post.body, createdAtMillis: post.createdAtMillis }; }),\n          message: state.message, pending: state.pending && { kind: state.pending.kind, stale: state.pending.stale, requestId: state.pending.requestId } };",
             "Timeline test state correlation")
replace_once("  window.BitacornerProfile = Object.freeze({\n    readProfile: requestId => send({ action: 'profile.read', requestId }),\n    saveProfile: (requestId, displayName, bio) => send({ action: 'profile.save', requestId, displayName, bio })\n  });\n})();",
             "  window.BitacornerProfile = Object.freeze({\n    readProfile: requestId => send({ action: 'profile.read', requestId }),\n    saveProfile: (requestId, displayName, bio) => send({ action: 'profile.save', requestId, displayName, bio })\n  });\n  window.BitacornerPosts = Object.freeze({\n    loadTimeline: requestId => send({ action: 'posts.load', requestId }),\n    createPost: (requestId, body) => send({ action: 'posts.create', requestId, body })\n  });\n})();",
             "fixed Timeline native facade")

out = ROOT / "app/build/generated/browserAuthAssets/bitacorner-prototype.html"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(html, encoding="utf-8")
print(f"PASS: pinned UI materialized and isolated adapters staged only under app/build ({len(html.encode('utf-8'))} bytes)")
