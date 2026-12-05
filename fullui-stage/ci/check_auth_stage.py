from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
html = (ROOT / 'app/src/main/assets/bitacorner-prototype.html').read_text(encoding='utf-8')
java = (ROOT / 'app/src/main/java/ug/futubiz/bitacorner/MainActivity.java').read_text(encoding='utf-8')
manifest = (ROOT / 'app/src/main/AndroidManifest.xml').read_text(encoding='utf-8')
config = (ROOT / 'app/src/main/res/values/auth_config.xml').read_text(encoding='utf-8')
css = (ROOT / 'ci/responsive_auth_layer.css').read_text(encoding='utf-8')
js = (ROOT / 'ci/responsive_auth.js').read_text(encoding='utf-8')

def require(ok, message):
    if not ok:
        raise SystemExit('FAIL: ' + message)
    print('PASS:', message)

# Protect the full app UI and ensure this remains an auth-only stage.
for token in ['data-tab="Search"', 'data-tab="Timeline"', 'data-tab="Chat"', 'data-tab="Wallet"', 'data-tab="Requests"', 'data-tab="Account"', 'id="login-screen"', 'id="content"']:
    require(token in html, 'full UI retained: ' + token)
require('firebase-auth.js' not in html and 'signInWithPopup' not in html and 'firebase-firestore.js' not in html, 'old web auth / Firestore code removed from auth-only stage')
require('bitacorner-auth://google' in html and 'bitacorner-auth://signout' in html, 'full UI auth actions route to native sign-in/sign-out')
require('window.bitacornerNativeAuthState' in html and 'bc_demo_signed_in' not in html, 'UI accepts native auth state and cannot bypass sign-in via demo localStorage')
require('<div class="account-chooser"' not in html and 'chooseDemoAccount' not in html, 'fake account chooser removed')
require('android:label="Bitacorner"' in manifest and 'ug.futubiz.bitacorner' in (ROOT / 'app/build.gradle').read_text(encoding='utf-8'), 'package identity and non-Demo app label retained')
require('addJavascriptInterface' not in java and 'removeJavascriptInterface' in java, 'no JavaScript bridge exposed')
require('request.isForMainFrame()' in java and 'request.hasGesture()' in java and 'isAuthAction(uri)' in java, 'native actions require main-frame user gesture')
require('appassets.androidplatform.net' in java and 'return !isTrustedPage(uri)' in java, 'top-level navigation limited to trusted local app page')
require('return new WebResourceResponse' in java and 'isTrustedAsset(uri)' in java, 'remote WebView requests are denied')
require('getIdToken()' in java and 'sendPageState("signed_in", "")' in java, 'Google token is used only natively; only state is sent to UI')
require(all('REPLACE_WITH_' + x in config for x in ['FIREBASE_APP_ID', 'FIREBASE_API_KEY', 'FIREBASE_PROJECT_ID', 'GOOGLE_WEB_CLIENT_ID']), 'only safe Firebase/OAuth placeholders included')
require('firebaseConfig = {' not in html and 'YOUR_API_KEY' not in html, 'no web Firebase configuration or account data bundled')
visible = re.sub(r'<script\b.*?</script>|<style\b.*?</style>', '', html, flags=re.S | re.I)
visible = re.sub(r'<[^>]+>', ' ', visible)
require(not re.search(r'\bDemo\b|\bGemini\b', visible, flags=re.I), 'no Demo or model name in visible page text')

# Verify that responsive/auth guidance is included in the generated HTML artifact.
require('id="bc-responsive-auth-styles"' in html and css in html, 'responsive CSS injected into generated app asset')
require('id="bc-responsive-auth-help"' in html and js in html, 'Google account guidance injected into generated app asset')
for token in ['max-width: min(', '@media (max-width: 360px)', '@media (min-width: 600px)', '@media (orientation: landscape) and (max-height: 480px)', 'env(safe-area-inset-top', 'font-size: max(1rem, 16px)', 'min-height: 44px', ':focus-visible', 'prefers-reduced-motion']:
    require(token in css, 'responsive/accessibility rule present: ' + token)
require('Your first successful Google sign-in creates your account' in js and 'Use the same Google account next time' in js, 'new users and returning Google users receive clear guidance')
require('setFilterByAuthorizedAccounts(false)' in java and 'signInWithCredential(firebaseCredential)' in java, 'Google picker permits new users and Firebase credential sign-in creates/signs into accounts')
require('android:windowSoftInputMode="adjustResize"' in manifest and 'android:screenOrientation' not in manifest, 'keyboard resize enabled and portrait-only orientation removed')
print('All full-UI auth-stage source and responsive-layout checks passed.')
