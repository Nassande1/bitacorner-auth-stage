# Bitacorner isolated full-UI auth candidate

This source is built only as a debug test APK on a new private GitHub Actions branch. The cloud build uses the distinct package ID `ug.futubiz.bitacorner.cloudbuildtest`; it is not the production package and is not intended to update either installed Bitacorner app. The runner Android debug signing certificate is not a production or previously verified test signing key.

## Stage boundary
- Native Credential Manager/Firebase sign-in code is present, but bundled Firebase and OAuth values are placeholders. Sign-in is therefore not configured or live.
- The full interface is retained; Search, Chat, Requests, Wallet and notifications show unavailable states rather than pretending to be online.
- Profile/Timeline adapters remain mocked; there is no live social backend, database, payment processing or deployment.
- No Firebase config, OAuth client ID, keystore, signing password, account, or production rules are included or changed.

## Cloud build and checks
The isolated workflow runs source checks, JUnit debug unit tests, builds `assembleDebug`, verifies the unique package and debug APK signature, and stores a short-lived test artifact. It does not access repository secrets or deploy a backend. The APK remains an unverified test build until installed and exercised on a phone.
