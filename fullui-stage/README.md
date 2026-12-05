# Bitacorner full-UI auth stage

An isolated Android build adapting the user's existing full Bitacorner screen, not the standalone sign-in-only screen. It preserves the original `ug.futubiz.bitacorner` application ID but builds **unsigned** and uses placeholder-only Firebase/OAuth configuration.

## Stage boundary
- Google sign-in is native Credential Manager + Firebase Authentication.
- Google ID tokens remain native and are never sent into the WebView. The page receives only a small state string and a generic status message.
- The previous Web Firebase/Firestore module was removed for this stage so it cannot create profiles, write app records, or imply other features are online.
- Existing local UI interactions remain prototypes. Chat, feeds, follow, wallet, AI, and profile sync are not connected by this stage.
- No Firebase config, OAuth client ID, keystore, signing password, account, or production rules are included or changed.
- Before any first live sign-in, configure the app locally, confirm Firebase's Google provider and application/certificate setup, and warn the user that authentication may create a Firebase account.

## Checks and build
Run `python3 ci/check_auth_stage.py`, then `gradle --no-daemon assembleRelease`. The expected artifact is `app/build/outputs/apk/release/app-release-unsigned.apk`. The app has not been tested on a phone.
