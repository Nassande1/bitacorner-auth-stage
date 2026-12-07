from pathlib import Path
import re
ROOT = Path(__file__).resolve().parents[1]
HTML = ROOT/'app/build/generated/browserAuthAssets/bitacorner-prototype.html'
if not HTML.is_file():
    HTML = ROOT/'app/src/main/assets/bitacorner-prototype.html'
html=HTML.read_text(encoding='utf-8')
java=(ROOT/'app/src/main/java/ug/futubiz/bitacorner/MainActivity.java').read_text(encoding='utf-8')
manifest=(ROOT/'app/src/main/AndroidManifest.xml').read_text(encoding='utf-8')
gradle=(ROOT/'app/build.gradle').read_text(encoding='utf-8')
def require(ok,msg):
    if not ok: raise SystemExit('FAIL: '+msg)
    print('PASS:',msg)
for t in ['data-tab="Search"','data-tab="Timeline"','data-tab="Chat"','data-tab="Wallet"','data-tab="Requests"','data-tab="Account"','id="login-screen"','id="content"']:
    require(t in html,'full interface retained: '+t)
require('bitacorner-auth://google' in html and 'bitacorner-auth://addaccount' not in html and 'Add Google account' not in html,'only browser sign-in button remains')
require('OAuthProvider.newBuilder("google.com", auth)' in java and 'startActivityForSignInWithProvider(this' in java,'Firebase Google OAuth uses browser provider flow')
require('auth.getPendingAuthResult()' in java and 'completeBrowserSignIn(pending, operation)' in java,'pending auth result is resumed after Activity recreation')
require('startActivityForSignInWithProvider' in java and 'google.com' in java,'Google provider ID is used')
require('AUTH_GATE.startFirebaseMutation(operation)' in java and 'AUTH_GATE.finishFirebaseMutation(operation)' in java and 'AUTH_GATE.invalidate()' in java,'auth state is serialized and stale results are rejected')
require('Settings.ACTION_ADD_ACCOUNT' not in java and 'CredentialManager' not in java and 'GetGoogleIdOption' not in java,'no device-account setup or credential picker remains')
require('request.isForMainFrame()' in java and 'request.hasGesture()' in java and 'isAuthAction(uri)' in java,'native auth action requires main-frame gesture')
require('appassets.androidplatform.net' in java and 'return !isTrustedPage(uri)' in java and 'return new WebResourceResponse' in java,'WebView remains local-only')
require('setPersistenceEnabled(false)' in java and 'PrivateProfileReleaseGate.isEnabled()' in (ROOT/'app/src/main/java/ug/futubiz/bitacorner/PrivateProfileBridge.java').read_text(),'profile remains nonpersistent and gated')
require('ug.futubiz.bitacorner.profiletest' in gradle and 'android:label="Bitacorner"' in manifest,'isolated package identity retained')
require('firebase-auth.js' not in html and 'bc_demo_signed_in' not in html,'no web Firebase auth or demo auth bypass')
visible=re.sub(r'<script\b.*?</script>|<style\b.*?</style>','',html,flags=re.S|re.I)
visible=re.sub(r'<[^>]+>',' ',visible)
require(not re.search(r'\bDemo\b|\bGemini\b',visible,re.I),'no Demo or model branding visible')
print('All browser-auth source checks passed.')
