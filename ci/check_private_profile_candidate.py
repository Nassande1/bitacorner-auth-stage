from pathlib import Path
import hashlib
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
HTML = ROOT / 'app/src/main/assets/bitacorner-prototype.html'
JAVA = ROOT / 'app/src/main/java/ug/futubiz/bitacorner/MainActivity.java'
PROFILE = ROOT / 'app/src/main/java/ug/futubiz/bitacorner/PrivateProfileBridge.java'
CONFIG = ROOT / 'app/src/main/res/values/auth_config.xml'
BASE_SHA256 = '805d05178ef082ac28622f984cacc08d194d498e2c39f4b58f5a45981a0a9541'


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
        and 'posts.load' not in java and 'posts.create' not in java,
        'native Firebase auth wired to profile-only fixed actions')
require('collection("privateProfiles").document(uid)' in profile and 'getCurrentUser()' in profile
        and 'stillOwner(uid)' in profile and 'get(Source.SERVER)' in profile,
        'owner-scoped server reads/writes and stale-owner response suppression')
require('.setPersistenceEnabled(false)' in java,
        'Firestore disk persistence disabled for reduced cross-session retention')
require(all('REPLACE_WITH_' + key in CONFIG.read_text() for key in ['FIREBASE_APP_ID','FIREBASE_API_KEY','FIREBASE_PROJECT_ID','GOOGLE_WEB_CLIENT_ID']),
        'Firebase/OAuth configuration placeholders only')
require('authEpoch++; clearProfile' in html and 'localStorage.setItem' not in html[html.find('function clearProfile'):html.find('const previousRender')],
        'profile UI clears in-memory state on auth changes and does not persist profile fields')
require('AUTH_GATE.invalidate();' in java and 'auth.signOut();' in java,
        'native sign-out invalidates pending auth operations and clears session')

scripts = re.findall(r'<script\b[^>]*>(.*?)</script\s*>', html, flags=re.S | re.I)
for i, script in enumerate(scripts):
    with tempfile.NamedTemporaryFile('w', suffix='.js', encoding='utf-8') as f:
        f.write(script)
        f.flush()
        result = subprocess.run(['node', '--check', f.name], text=True, capture_output=True)
        if result.returncode:
            raise SystemExit(f'FAIL: inline JS block {i + 1}: {result.stderr.strip()}')
print(f'PASS: all {len(scripts)} inline JavaScript blocks parse with Node')
print('All private-profile candidate checks passed.')
