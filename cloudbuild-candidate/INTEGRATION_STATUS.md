# Isolated unified Bitacorner source candidate

Based on recovered fullui-stage source from private branch fix/google-account-setup-20261207, commit bef8518bd5f529dba3e2810e1c25c40aded22345. The restored starting UI asset exactly matched the previously installed test APK. This candidate modifies a copy only; original app, repository and Firebase resources were untouched.

The staged profile and Timeline JavaScript adapters and fail-closed overlay are embedded directly in the exact HTML asset because the native WebView blocks all non-main-frame resource requests. Search, Chat, Requests, Wallet and notifications show unavailable states instead of fixtures. Other screens and flows require further review. No native profile or Timeline bridges were integrated and the release gates remain closed. Nothing is online.

Verification: profile and Timeline mocked tests passed; 18 Chromium navigation/auth-mock/overlay assertions passed on the embedded HTML; original native auth and Google setup static source checks passed. These are not actual Android authentication or device tests. Search rules candidate in work/bitacorner_discovery_candidate passed 64 local emulator tests according to its separate run, but is not deployed or connected to this candidate; discovery UID exposure and scraping, plus other safety risks, remain unresolved.

No APK built: no verified local Android SDK/Gradle setup. Production/test signing compatibility remains unverified. Firebase test configuration is not included. This source is not fit for release; do not overwrite or uninstall existing apps. Ensure future build procedures do not restore the original UI asset over the embedded candidate, as the old CI workflow does.
