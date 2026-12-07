# Bitacorner isolated full-UI profile candidate

This isolated candidate preserves the six-screen Bitacorner interface and adds a profile-only native Firebase sign-in/profile bridge. It does not change the installed app, original Firebase project, shared source, or signing keys.

## Safety boundaries
- The test APK uses application ID `ug.futubiz.bitacorner.fulluiauthtest`, separate from the production package.
- Native and page private-profile release gates remain disabled until the isolated Firestore rules and runtime access are verified.
- Firebase and OAuth values are placeholders unless all four CI secrets are provided together. They are injected at build time by `ci/prepare_firebase_config.py`; partial or malformed values fail closed, and the script never prints values.
- The workflow builds an unsigned debug APK only; no signing key or release credentials are used.
- Profile reads/writes are owner-scoped in native code, reads are server-only, profile data is not persisted locally, and callbacks are correlated with request IDs.
- Search, Timeline, Chat, Requests, Wallet, notifications, and other online services remain unconnected. This is not a production release or update to an installed app.

## Local checks
Run `python3 ci/check_auth_stage.py`, `python3 ci/check_private_profile_candidate.py`, `node ci/test_profile_message_mock.js`, `node ci/test_profile_request_correlation.js`, and `python3 ci/test_firebase_config_provisioning.py`. The private GitHub Actions workflow runs these checks and builds unit tests plus an unsigned debug APK on manual dispatch or candidate-branch push.
