# Bitacorner isolated full-UI profile candidate

This isolated candidate preserves the six-screen Bitacorner interface and adds a profile-only native Firebase sign-in/profile bridge. It does not change the installed app, original Firebase project, shared source, or signing keys.

## Safety boundaries
- The test APK uses application ID `ug.futubiz.bitacorner.profiletest`, separate from the production package and matching the isolated test app registration.
- Native and page private-profile release gates remain disabled until the isolated Firestore rules and runtime access are verified.
- Firebase configuration is supplied only by the isolated CI secret `BITACORNER_PROFILETEST_JSON_B64`; the project and Android package are validated before use, and values are never printed. Without valid configuration, the build fails closed.
- CI produces a debug APK signed by its temporary runner debug key, not the installed-test certificate. It is not update-compatible as-is; signing material for the separate test certificate stays outside the repository. No release signing is used.
- Profile reads/writes are owner-scoped in native code, reads are server-only, profile data is not persisted locally, and callbacks are correlated with request IDs.
- Search, Timeline, Chat, Requests, Wallet, notifications, and other online services remain unconnected. This is not a production release or update to an installed app.

## Local checks
Run `python3 ci/check_auth_stage.py`, `python3 ci/test_auth_operation_gate_regressions.py`, `python3 ci/test_active_activity_completion_regression.py`, `python3 ci/check_google_account_setup.py app/src/main/java/ug/futubiz/bitacorner/MainActivity.java app/src/main/java/ug/futubiz/bitacorner/GoogleAccountSetupPolicy.java`, `python3 ci/check_private_profile_candidate.py`, `node ci/test_profile_message_mock.js`, `node ci/test_profile_request_correlation.js`, and `python3 ci/test_firebase_config_provisioning.py`. The JUnit lifecycle tests are in `app/src/test/java/ug/futubiz/bitacorner/AuthOperationGateTest.java`. The private GitHub Actions workflow runs the existing checks and builds unit tests plus a debug APK only when this isolated branch is updated.


## Local OAuth race hardening (isolated copy only)
- A Firebase OAuth Task may mutate `FirebaseAuth.currentUser` before its completion listener. If the operation was invalidated, the callback now clears the persisted intent and calls `signOut()` while the operation gate still blocks retries; duplicate listeners cannot act after the gate is released.
- Process-restored pending results are resumed as authorized only when a synchronous private-preferences marker records a user-authorized attempt. Otherwise the task is drained as stale. A successfully accepted Firebase UID is durably bound to the session; a restored/mismatched UID is signed out rather than shown as signed in.
- Added JUnit tests for stale/current completion barriers and process-resume policy, `ci/test_auth_operation_gate_regressions.py` static guards, and `ci/AuthRaceGateSmoke.java` for a small javac smoke run. These test local policy/source only: no Firebase emulator, provider, process-kill Android runtime, APK build or phone test was run. `profile` access remains disabled.
- The candidate is isolated to `work/bitacorner_browser_signin_racefix_hardening/` and the private test branch. It does not modify the original input/app directory, Firebase configuration/projects, signing keys, or production. The branch update is not a live-auth verification.
