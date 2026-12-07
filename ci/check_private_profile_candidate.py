from pathlib import Path
import hashlib
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
HTML = ROOT / 'app/build/generated/browserAuthAssets/bitacorner-prototype.html'
if not HTML.is_file():
    HTML = ROOT / 'app/src/main/assets/bitacorner-prototype.html'
JAVA = ROOT / 'app/src/main/java/ug/futubiz/bitacorner/MainActivity.java'
PROFILE = ROOT / 'app/src/main/java/ug/futubiz/bitacorner/PrivateProfileBridge.java'
CONFIG = ROOT / 'app/src/main/res/values/auth_config.xml'
BASE_SHA256 = 'a167c2a463bf324006a276f982a358284fab6bf188883f8a10998596ff6efa88'


def require(ok, label):
    if not ok:
        raise SystemExit('FAIL: ' + label)
    print('PASS:', label)

html = HTML.read_text(encoding='utf-8')
java = JAVA.read_text(encoding='utf-8')
profile = PROFILE.read_text(encoding='utf-8')
marker = '<script>\n/* Narrow profile-only native message facade;'
insert = html.find(marker)
end_body = html.find('</body>', insert)
normalized = html[:insert] + html[end_body:] if insert >= 0 and end_body >= insert else ''
# Remove only the new account-switch privacy delta for the pinned upstream hash;
# independent checks below require each security change to remain present.
legacy_purge = '''  // Legacy prototype state has no account owner marker. Purge it on every auth
  // boundary so a later signed-in user cannot inherit data from this WebView.
  const LEGACY_ACCOUNT_KEYS = ['bc_name','bc_username','bc_bio','bc_posts','bc_followed','bc_available'];
  function clearLegacyAccountData() {
    // `followed` is loaded by the legacy shell; tolerate adapter-only test hosts.
    if (typeof followed !== 'undefined') followed = [];
    try {
      const storage = root.localStorage;
      if (!storage) return;
      LEGACY_ACCOUNT_KEYS.forEach(key => storage.removeItem(key));
    } catch (_) { /* Storage may be unavailable; in-memory state still stays cleared. */ }
  }
  // Clear before any auth callback or screen redraw can expose legacy account data.
  clearLegacyAccountData();
'''
normalized = normalized.replace(legacy_purge, '')
normalized = normalized.replace('  root.bitacornerClearLegacyAccountData = clearLegacyAccountData;\n', '')
old_auth = '''    // Every non-success transition (switch start, picker cancellation/error,
    // sign-out, setup failure) invalidates the old profile epoch and data.
    clearLegacyAccountData();
    authEpoch++;
    if (stateName === 'signed_in') {
      // Treat every host sign-in as a fresh session and never retain old data.
      clearProfile('idle'); state.auth = 'signed_in';
    } else {
      clearProfile('signed_out'); state.auth = 'signed_out';
    }
'''
base_auth = '''    if (stateName === 'signed_out' || stateName === 'setup_required') {
      authEpoch++; clearProfile('signed_out'); state.auth = 'signed_out';
    } else if (stateName === 'signed_in') {
      // Treat every host sign-in as a fresh session and never retain old data.
      authEpoch++; clearProfile('idle'); state.auth = 'signed_in';
    }
'''
normalized = normalized.replace(old_auth, base_auth)
normalized = normalized.replace("else if (stateName !== 'signed_in' && onAccount()) paint('Profile');", "else if ((stateName === 'signed_out' || stateName === 'setup_required') && onAccount()) paint('Profile');")
normalized = normalized.replace("  root.logOut = function() {\n    clearLegacyAccountData();\n", "  root.logOut = function() {\n")
normalized = normalized.replace("    if (!allowed && typeof window.bitacornerClearLegacyAccountData === 'function') {\n      window.bitacornerClearLegacyAccountData();\n    }\n", '')
for newer, older in [
    ('<input id="bc-profile-name" name="displayName" required', '<input id="bc-profile-name" name="displayName" maxlength="80" required'),
    ('<textarea id="bc-profile-bio" name="bio" placeholder=', '<textarea id="bc-profile-bio" name="bio" maxlength="500" placeholder='),
    ('  let requestSequence = 0;\n', ''),
    ('  const newRequestId = () => `${authEpoch}_${++requestSequence}`;\n', ''),
    ("const request = { epoch: authEpoch, kind: 'read', requestId: newRequestId() };", "const request = { epoch: authEpoch, kind: 'read' };"),
    ('bridge.readProfile(request.requestId);', 'bridge.readProfile();'),
    ("const request = { epoch: authEpoch, kind: 'save', requestId: newRequestId() };", "const request = { epoch: authEpoch, kind: 'save' };"),
    ('bridge.saveProfile(request.requestId, name, bio);', 'bridge.saveProfile(name, bio);'),
    ("['requestId','status','message','displayName','bio']", "['status','message','displayName','bio']"),
    ("typeof result.requestId !== 'string' || ", ''),
    ('    if (result.requestId !== request.requestId) return;\n', ''),
]:
    normalized = normalized.replace(newer, older)
# Browser-auth candidate intentionally removes the device account-setup action.
account_button = "<button class=\"google-login\" style=\"margin-top:10px\" onclick=\"window.location.href='bitacorner-auth://addaccount'\">Add Google account</button>"
require(account_button not in html and 'bitacorner-auth://addaccount' not in html, 'device add-account action removed')
normalized = normalized.replace(account_button, '')
require(insert >= 0 and end_body >= insert and html.count(marker) == 1
        and hashlib.sha256(normalized.encode('utf-8')).hexdigest() == BASE_SHA256,
        'full-interface asset matches pinned baseline hash plus reviewed changes')
profile_form_start = html.find('id="bc-profile-form"')
profile_form_end = html.find('</form>', profile_form_start)
profile_form = html[profile_form_start:profile_form_end]
require('maxlength=' not in profile_form and 'Array.from(name).length' in html
        and 'codePointCount(0, value.length())' in profile,
        'profile name and bio limits count Unicode code points, including emoji')
require('RULES_DEPLOYED_AND_TESTED = false' in (ROOT / 'app/src/main/java/ug/futubiz/bitacorner/PrivateProfileReleaseGate.java').read_text()
        and 'PRIVATE_PROFILE_RELEASE_ENABLED = false' in html,
        'both native and page profile gates fail closed')
require(all(x in java for x in ['WebMessageListener', 'isTrustedAssetOrigin(sourceOrigin)', 'isMainFrame', 'hasExactKeys(request, "action", "requestId")'])
        and 'addJavascriptInterface(' not in java,
        'bridge accepts constrained messages from trusted main-frame origin')
require('requestId' in java and 'requestId' in profile and 'result.put("requestId", requestId)' in profile
        and 'result.requestId !== request.requestId' in html,
        'profile callbacks are correlated to the active UI operation')
require('FirebaseAuth.getInstance(app)' in java and 'case "profile.read"' in java and 'case "profile.save"' in java
        and 'case "posts.load"' in java and 'case "posts.create"' in java
        and 'hasExactKeys(request, "action", "requestId", "body")' in java,
        'native Firebase auth wired only to fixed profile and Timeline actions')
require('collection("privateProfiles").document(uid)' in profile and 'getCurrentUser()' in profile
        and 'stillOwner(uid)' in profile and 'get(Source.SERVER)' in profile,
        'owner-scoped server reads/writes and stale-owner response suppression')
require('.setPersistenceEnabled(false)' in java,
        'Firestore disk persistence disabled for reduced cross-session retention')
require(all('REPLACE_WITH_' + key in CONFIG.read_text() for key in ['FIREBASE_APP_ID','FIREBASE_API_KEY','FIREBASE_PROJECT_ID']),
        'isolated Firebase configuration placeholders only')
require('function clearProfile' in html and 'authEpoch++;' in html[html.find('function clearProfile'):html.find('function failRequest')]
        and 'clearShellAccountData();' in html[html.find('function clearProfile'):html.find('function failRequest')]
        and 'localStorage.setItem' not in html[html.find('function clearProfile'):html.find('const previousRender')],
        'profile UI clears account state and invalidates requests on auth changes without local persistence')
require('AUTH_GATE.invalidate();' in java and 'auth.signOut();' in java,
        'native sign-out invalidates pending auth operations and clears session')
# Browser OAuth is serialized, resumed after recreation, and never invokes Android account settings.
begin = java[java.index('private void beginGoogleSignIn()'):java.index('private void resumePendingAuthResult')]
require('OAuthProvider.newBuilder("google.com", auth)' in begin
        and 'startActivityForSignInWithProvider(this' in begin
        and 'AUTH_GATE.startFirebaseMutation(operation)' in begin,
        'Google OAuth opens provider browser flow under serialized auth gate')
require('Settings.ACTION_ADD_ACCOUNT' not in java and 'credentialManager.getCredentialAsync' not in java,
        'no device account picker or add-account settings')
require('auth.getPendingAuthResult()' in java and 'completeBrowserSignIn(pending, operation)' in java,
        'pending OAuth result recovery after Activity recreation')
require("const accountStorageKeys = ['bc_name','bc_username','bc_bio','bc_posts','bc_followed','bc_available'];" in html
        and 'function clearShellAccountData()' in html
        and "stateName === 'switching_account'" in html and "stateName === 'error'" in html
        and "['signed_out','setup_required','switching_account','error'].includes(stateName)" in html,
        'account-bound storage, in-memory follows, and profile callbacks clear on switch/error boundaries')

scripts = re.findall(r'<script\b[^>]*>(.*?)</script\s*>', html, flags=re.S | re.I)
for i, script in enumerate(scripts):
    with tempfile.NamedTemporaryFile('w', suffix='.js', encoding='utf-8') as f:
        f.write(script)
        f.flush()
        result = subprocess.run(['node', '--check', f.name], text=True, capture_output=True)
        if result.returncode:
            raise SystemExit(f'FAIL: inline JS block {i + 1}: {result.stderr.strip()}')
print(f'PASS: all {len(scripts)} inline JavaScript blocks parse with Node')
switch_test = subprocess.run(['node', str(ROOT / 'ci/test_account_switch_privacy.js')],
                             cwd=ROOT, text=True, capture_output=True)
require(switch_test.returncode == 0,
        'account-switch privacy regression suite passes: ' + (switch_test.stdout + switch_test.stderr).strip())
print('All private-profile candidate checks passed.')
