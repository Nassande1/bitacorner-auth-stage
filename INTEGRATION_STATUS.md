# Isolated Bitacorner private-profile integration candidate

This candidate now uses the verified full-interface HTML asset from `work/bitacorner_unified_build/app/src/main/assets/bitacorner-prototype.html` as its exact base, preserving the six-screen interface and its embedded fail-closed overlays/profile adapter. One small, additive inline facade exposes only fixed `profile.read` and `profile.save` messages to the native bridge. The native Android auth/profile implementation was copied from the isolated `work/bitacorner_native_integrated` source and narrowed so its WebView dispatcher no longer exposes Timeline/posts actions. No original app, shared repository, signing key, or Firebase resource was changed.

## What is staged
- Native Firebase Google sign-in/sign-out and owner-derived access to `privateProfiles/{uid}` through `PrivateProfileBridge`.
- Main-frame/trusted-origin WebMessageListener; no `addJavascriptInterface`; JS cannot choose UID, Firestore path, or token.
- Profile data is fetched from server; Firestore disk persistence is disabled; profile fields are not stored in browser localStorage. Account changes/sign-out clear in-memory UI and stale-owner callbacks are suppressed.
- Both Java and page private-profile gates remain `false`. Firebase/OAuth values are placeholders only. Posts gate and other screen services remain unconnected.

## Independent review and verification
- Source review confirmed the native dispatcher remains profile-only; bridge actions are restricted to the trusted WebMessageListener main-frame origin and exact JSON schemas, with UID derived from FirebaseAuth and a fixed `privateProfiles/{uid}` path. No `addJavascriptInterface`, JS-supplied UID/path/token, or bundled secret was found. Firebase/OAuth entries remain placeholders.
- Review identified that callbacks lacked request correlation: a delayed read response could be mistaken for the currently pending save/read in the JavaScript UI. The isolated review copy now assigns per-request IDs, validates the ID format natively, echoes it in results, and ignores stale/mismatched responses. Also corrected signed-out response emission so it is delivered only while Firebase remains signed out.
- `python3 ci/check_auth_stage.py`: all 25 auth/full-interface static checks passed.
- `python3 ci/check_private_profile_candidate.py`: exact baseline asset preservation except the explicitly reviewed request-correlation changes, both closed gates, trusted-origin/main-frame constraints, fixed profile actions, owner-derived server access, non-persistent profile state, placeholder config, sign-out cleanup, correlation and six inline JS parse checks passed.
- `node ci/test_profile_message_mock.js`: fixed read/save schemas and missing-channel fail-closed behavior passed.
- `node ci/test_profile_request_correlation.js`: mocked delayed/stale response, closed release gate, and post-signout callback scenarios passed.
- These are static and local mock checks only. No live or backend security assertion is implied.

## Blockers / not verified
- No APK build: no Gradle executable/wrapper or Android SDK is configured; the sandbox filesystem is full (~156 MB free). No emulator or phone test. GitHub Actions was not dispatched; no verified workflow dispatch/run route was available, so no remote branch/build artifact was created.
- No live Google sign-in or Firestore access: Firebase/OAuth values are placeholders, both release gates remain false, and matching Firestore rules are not verified deployed or emulator-tested.
- A write already submitted to Firestore is not canceled by a subsequent sign-out; the captured owner UID and backend rules must prevent cross-user writes. Runtime authorization behavior remains unverified without the intended rules/emulator tests.
- Search, Timeline, Chat, Requests, Wallet, notifications and other online features are not connected. This profile-only source candidate is not a release or an update to any installed app.
- Before enabling profile access: validate rules on the intended isolated backend, run Android origin/auth/account-switch/sign-out tests, then complete end-to-end privacy/security review.


## Cloud-build preparation (2026-12-07)
- Added `.github/workflows/profile-candidate.yml` in this isolated copy. It is limited to manual dispatch or pushes to `ci/bitacorner-profile-cloud-*`, uses read-only repository permissions, runs the static/privacy/mock checks, builds tests plus an unsigned debug APK, and retains only that debug artifact for seven days. It references no Firebase credentials or signing secrets.
- Re-ran `ci/check_auth_stage.py`, `ci/check_private_profile_candidate.py`, `ci/test_profile_message_mock.js`, and `ci/test_profile_request_correlation.js`; all passed. No signing key or keystore is present in this copy.
- No remote branch or APK artifact was created. The existing GitHub repository is private; its known cloud branch is `ci/cloud-debug-candidate-20261207` at `c4a3e4cb9cc252685c77d25d9689829e60317fc4`. GitHub MCP exposed workflow file metadata/hashes but not workflow bodies and offers no Actions dispatch/run/artifact retrieval command; the sandbox also lacks Gradle and Android SDK and has only ~156 MB free. A safe remote build therefore could not be triggered or verified here.

## Isolated CI publication preparation (2026-12-07)
- Updated the debug application ID to `ug.futubiz.bitacorner.fulluiauthtest` so this candidate cannot replace the production-package app. The unsigned debug artifact remains a separate test build.
- Added optional CI-secret provisioning for the four isolated Firebase client values. All four must be present and match expected formats; partial/malformed input fails closed, absent config keeps placeholders. The workflow does not echo values or use signing keys.
- Verified and fixed the profile editor's Unicode character-count mismatch: HTML `maxlength` counts UTF-16 code units, so the 80/500-unit caps were removed from these profile fields; JavaScript and native validation both count code points. Emoji count consistently as one code point.
- Local static/privacy/mock checks and new config-provisioning checks pass. No Gradle executable or Android SDK is available in this sandbox, so no local APK was built.
- Created a new private-repo branch `ci/bitacorner-profile-cloud-20261207` from `ci/cloud-debug-candidate-20261207`; the existing source branch remains untouched. Firebase project/app config and CI secrets are not yet provisioned, so live auth is unverified and gates remain closed.
