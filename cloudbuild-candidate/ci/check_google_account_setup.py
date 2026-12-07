#!/usr/bin/env python3
"""Fail-closed static checks for the Google account setup fallback."""
from pathlib import Path
import sys

activity = Path(sys.argv[1]).read_text()
policy = Path(sys.argv[2]).read_text()
checks = {
    "NoCredential is handled separately": "shouldOfferSystemAccountSetup(e.getClass())" in activity,
    "operation is released before prompting": activity.index("clearOperation(operation);", activity.index("onError(@NonNull GetCredentialException e)")) < activity.index("showGoogleAccountSetupPrompt();"),
    "page returns to retryable state": "sendPageState(\"error\", \"No usable Google sign-in option was available." in activity,
    "system add-account action is used": "new Intent(Settings.ACTION_ADD_ACCOUNT)" in activity,
    "system flow is Google-only": "new String[]{GoogleAccountSetupPolicy.GOOGLE_ACCOUNT_TYPE}" in activity and 'GOOGLE_ACCOUNT_TYPE = "com.google"' in policy,
    "retry remains an explicit user action": "tap sign in again" in policy and "beginGoogleSignIn();" not in activity[activity.index("private void showGoogleAccountSetupPrompt()"):activity.index("private void signOut()")],
    "language does not claim no account exists": "does not prove you have no Google account" in policy,
    "no in-app password collection is added": "password" not in activity[activity.index("private void showGoogleAccountSetupPrompt()"):activity.index("private void signOut()")].lower(),
}
for name, ok in checks.items():
    print(("PASS" if ok else "FAIL") + " - " + name)
if not all(checks.values()):
    raise SystemExit(1)
