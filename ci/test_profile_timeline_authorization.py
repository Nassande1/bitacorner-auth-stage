from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'app/src/main/java/ug/futubiz/bitacorner'

def require(ok, label):
    if not ok:
        raise SystemExit('FAIL: ' + label)
    print('PASS:', label)

profile = (JAVA / 'PrivateProfileBridge.java').read_text()
posts = (JAVA / 'BitacornerPostsBridge.java').read_text()
activity = (JAVA / 'MainActivity.java').read_text()
policy = (JAVA / 'BridgeOwnerPolicy.java').read_text()
generated_html = ROOT / 'app/build/generated/browserAuthAssets/bitacorner-prototype.html'
html = (generated_html if generated_html.is_file() else ROOT / 'app/src/main/assets/bitacorner-prototype.html').read_text()
require('BridgeOwnerPolicy.isAuthorized(session, uid)' in profile and 'BridgeOwnerPolicy.isAuthorized(session,uid)' in posts,
        'profile and every Timeline operation require captured UID to match approved current owner')
require('authMutationPending()' in policy and 'authMutationPending()' in activity,
        'shared Firebase mutation barrier is checked by bridge owner policy')
require('if (!stillOwner(uid)) throw new FirebaseFirestoreException' in profile,
        'profile transaction rechecks owner immediately before read/write work')
require('if(!stillOwner(uid))return;' in posts and 'if(stillOwner(uid))emit' in posts,
        'Timeline callbacks and pre-write path recheck owner after account changes')
require('requestId' in profile and 'requestId' in posts and 'result.put("requestId",requestId)' in posts,
        'native profile and posts results carry per-operation correlation IDs')
require('case "posts.load"' in activity and 'case "posts.create"' in activity
        and 'hasExactKeys(request, "action", "requestId", "body")' in activity,
        'native dispatcher exposes only exact fixed Timeline message schemas')
require('RULES_DEPLOYED_AND_TESTED = false' in (JAVA / 'PrivateProfileReleaseGate.java').read_text()
        and 'RULES_DEPLOYED_AND_TESTED = false' in (JAVA / 'PostsReleaseGate.java').read_text()
        and 'const RELEASE_ENABLED = false;' in html,
        'profile, posts and page release gates remain disabled')
require(html.index('function renderTimeline(){const posts=JSON.parse(localStorage.getItem(\'bc_posts\')')
        < html.index('/* Isolated Timeline adapter for the exact staged Bitacorner page.'),
        'fixture renderer precedes the staged fail-closed Timeline override')

node = shutil.which('node')
require(node is not None, 'Node.js is available for local Timeline regression tests')
js = subprocess.run([node, str(ROOT / 'ci/test_timeline_auth_correlation.js')], cwd=ROOT, text=True, capture_output=True)
require(js.returncode == 0, 'Timeline adapter regression tests: ' + (js.stdout + js.stderr).strip())

javac, java = shutil.which('javac'), shutil.which('java')
require(javac is not None and java is not None, 'JDK is available for JVM-only owner policy tests')
with tempfile.TemporaryDirectory(prefix='bitacorner-owner-policy-') as out:
    compile_result = subprocess.run([javac, '-d', out, str(JAVA / 'BridgeOwnerPolicy.java'),
                                     str(ROOT / 'ci/BridgeOwnerPolicyTest.java')], text=True, capture_output=True)
    require(compile_result.returncode == 0, 'owner policy test harness compiles without Android dependencies: ' + compile_result.stderr.strip())
    run = subprocess.run([java, '-cp', out, 'ug.futubiz.bitacorner.BridgeOwnerPolicyTest'], text=True, capture_output=True)
    require(run.returncode == 0, 'owner policy state matrix: ' + (run.stdout + run.stderr).strip())
print('All staged profile/Timeline authorization checks passed.')
