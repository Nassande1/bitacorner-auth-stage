#!/usr/bin/env python3
"""Static regression guards for Firebase OAuth mutation, lifecycle and privacy."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/ug/futubiz/bitacorner"
gate = (JAVA / "AuthOperationGate.java").read_text()
activity = (JAVA / "MainActivity.java").read_text()
policy = (JAVA / "AuthResumePolicy.java").read_text()

assert "if (active || firebaseMutationPending) return -1L;" in gate
assert "return active ? generation : -1L;" in gate
assert "operation != firebaseMutationOperation" in gate
assert "Completion completionFor(long operation)" in gate
assert "boolean releaseFirebaseMutation(long operation)" in gate
assert "active = false;" in gate[gate.index("synchronized void invalidate()") :]

resume = activity[activity.index("private void resumePendingAuthResult()") : activity.index("private void completeBrowserSignIn(")]
assert "AuthResumePolicy.decide(" in resume
assert "hasAuthorizedPendingAttempt()" in resume
assert "if (!authorizedAttempt)" in resume and "AUTH_GATE.invalidate();" in resume
assert "DRAIN_AND_DISCARD" in policy

start = activity[activity.index("private void beginGoogleSignIn()") : activity.index("private void resumePendingAuthResult()")]
assert start.index("writeAuthorizedPendingAttempt(true)") < start.index("startActivityForSignInWithProvider")
assert "writeAuthorizedPendingAttempt(false)" in start

complete = activity[activity.index("private void completeBrowserSignIn(") : activity.index("private void clearOperation(")]
assert "AuthOperationGate.Completion completion = AUTH_GATE.completionFor(operation);" in complete
assert "Completion.NOT_OWNED) return;" in complete
stale = complete[complete.index("Completion.STALE") : complete.index("if (!writeAuthorizedPendingAttempt(false))")]
assert stale.index("auth.signOut()") < stale.index("releaseFirebaseMutation(operation)")
assert "resultUid.equals(currentUid)" in complete
assert "persistApprovedSession(resultUid)" in complete
page_state = activity[activity.index("@Override public void onPageFinished") : activity.index("});", activity.index("@Override public void onPageFinished"))]
assert "isApprovedCurrentUser()" in page_state
assert "writeAuthorizedPendingAttempt(false)" in page_state and "auth.signOut()" in page_state

sign_out = activity[activity.index("private void signOut()") : activity.index("private void sendPageState(")]
assert sign_out.index("writeAuthorizedPendingAttempt(false)") < sign_out.index("auth.signOut()")

destroy = activity[activity.index("@Override protected void onDestroy()") : activity.index("@Override public void onBackPressed()")]
assert "writeAuthorizedPendingAttempt(false)" in destroy

print("PASS: stale Firebase mutation is signed out before its retry barrier is released")
print("PASS: process-restored OAuth resumes only with persisted user intent")
print("PASS: sign-out and activity finish revoke pending OAuth authorization")
print("PASS: duplicate callbacks are unowned; current result UID must match Firebase user")
