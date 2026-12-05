from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
html = (ROOT / 'app/src/main/assets/bitacorner-prototype.html').read_text(encoding='utf-8')
java = (ROOT / 'app/src/main/java/ug/futubiz/bitacorner/MainActivity.java').read_text(encoding='utf-8')
manifest = (ROOT / 'app/src/main/AndroidManifest.xml').read_text(encoding='utf-8')
config = (ROOT / 'app/src/main/res/values/auth_config.xml').read_text(encoding='utf-8')

def require(ok, message):
    if not ok:
        raise SystemExit('FAIL: ' + message)
    print('PASS:', message)

# The product's existing full-screen information architecture and key controls remain present.
for token in ['data-tab="Search"', 'data-tab="Timeline"', 'data-tab="Chat"', 'data-tab="Wallet"', 'data-tab="Requests"', 'data-tab="Account"', 'id="login-screen"', 'id="content"']:
    require(token in html, 'full UI retained: ' + token)
require('firebase-auth.js' not in html and 'signInWithPopup' not in html and 'firebase-firestore.js' not in html,
        'old web auth / Firestore code removed from this auth-only stage')
require('bitacorner-auth://google' in html and 'bitacorner-auth://signout' in html,
        'full UI auth actions route to native sign-in/sign-out')
require('window.bitacornerNativeAuthState' in html and 'bc_demo_signed_in' not in html,
        'UI accepts native auth state and cannot bypass sign-in via demo localStorage')
require('<div class="account-chooser"' not in html and 'chooseDemoAccount' not in html,
        'fake account chooser removed')
require("android:label=\"Bitacorner\"" in manifest and 'ug.futubiz.bitacorner' in (ROOT / 'app/build.gradle').read_text(),
        'package identity and non-Demo app label retained')
require('addJavascriptInterface' not in java and 'removeJavascriptInterface' in java,
        'no JavaScript bridge exposed')
require('request.isForMainFrame()' in java and 'request.hasGesture()' in java and 'isAuthAction(uri)' in java,
        'native actions require main-frame user gesture')
require('appassets.androidplatform.net' in java and 'return !isTrustedPage(uri)' in java,
        'top-level navigation limited to trusted local app page')
require('return new WebResourceResponse' in java and 'isTrustedAsset(uri)' in java,
        'remote WebView requests are denied')
require('getIdToken()' in java and 'sendPageState("signed_in", "")' in java,
        'Google token is used only natively; only state is sent to UI')
gate = (ROOT / 'app/src/main/java/ug/futubiz/bitacorner/AuthOperationGate.java').read_text(encoding='utf-8')
gate_test = (ROOT / 'app/src/test/java/ug/futubiz/bitacorner/AuthOperationGateTest.java').read_text(encoding='utf-8')
require('AUTH_GATE.invalidate()' in java and 'AUTH_GATE.finishFirebaseMutation(operation)' in java and
        'addOnCompleteListener(task -> runOnUiThread' in java and 'addOnCompleteListener(this' not in java,
        'sign-out and Activity teardown invalidate native callbacks without Activity-bound task listeners')
require('AUTH_GATE.startFirebaseMutation(operation)' in java and 'isFirebaseMutationPending()' in java and
        'signInPending' not in java,
        'only one Firebase auth mutation can be pending and stale state is suppressed')
require(all(token in gate for token in ['begin()', 'invalidate()', 'finishFirebaseMutation(long operation)', 'finishBeforeFirebaseMutation(long operation)']) and
        all(token in gate_test for token in ['signOutInvalidatesLateFirebaseResultAndBlocksOverlap',
             'staleCredentialCallbackCannotClearNewOperation', 'signOutDuringPickerReleasesSlotButRejectsOldResult',
             'duplicateSignInIsRejectedUntilFirebaseTaskCompletes']),
        'unit tests cover late picker/task callbacks, sign-out, and overlapping attempts')
require(all('REPLACE_WITH_' + x in config for x in ['FIREBASE_APP_ID','FIREBASE_API_KEY','FIREBASE_PROJECT_ID','GOOGLE_WEB_CLIENT_ID']),
        'only safe Firebase/OAuth placeholders included')
require('firebaseConfig = {' not in html and 'YOUR_API_KEY' not in html,
        'no web Firebase configuration or account data bundled')

visible = re.sub(r'<script\b.*?</script>|<style\b.*?</style>', '', html, flags=re.S|re.I)
visible = re.sub(r'<[^>]+>', ' ', visible)
require(not re.search(r'\bDemo\b|\bGemini\b', visible, flags=re.I),
        'no Demo or model name in visible page text')
print('All full-UI auth-stage source checks passed.')
