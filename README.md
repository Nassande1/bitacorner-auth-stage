# Bitacorner isolated native chat stage

A separate Android app under `work/bitacorner_real_chat_stage`. It contains a native Google Credential Manager → Firebase Auth entry flow and a native Firestore text-chat UI backed by `FirestoreChatRepository`. It does not modify the original app or the earlier auth stage. No prototype HTML/assets, Firebase configuration, signing keys, or private credentials were copied here.

## Implemented in source

- Native Google sign-in exchanges the returned Google ID token with Firebase Auth inside Android; it is never passed into JavaScript. No WebView or JavaScript bridge is included.
- Signed-in users can copy their own Firebase UID, enter another user's Firebase UID, and send a consent-gated chat request.
- The recipient sees pending incoming requests and can accept. The original requester detects accepted requests and creates the chat. The recipient sees it once created.
- Participants see their chats and live text-message snapshots; either participant can send 1–2000-character text messages. The repository and Firestore rules enforce participant/recipient checks; client-side checks are only UX safeguards.
- Firestore rules and query indexes are included as source only; neither was deployed.
- Safe UI states cover missing local setup, sign-in failure/cancellation, empty requests/chats, and permission/network errors. No sample content or simulated actions are in the app UI.

## Local setup required before live use

`app/src/main/res/values/strings.xml` contains `REPLACE_…` placeholders, not the auth-stage Firebase values. Configure the isolated app's Firebase application ID, API key, project ID, and Google Web client ID privately before testing, and register the new application ID / signing fingerprints with Firebase as required. No configuration was downloaded, copied, committed, or uploaded by this stage. This source does not bundle a signing key.

A Firestore database must exist and the rules in `firebase/firestore.rules` plus indexes in `firebase/firestore.indexes.json` must be reviewed, tested in the Rules Emulator, and deliberately deployed before live messaging. Deployment was not performed. Confirm Google provider settings and test sign-in and message authorization on-device. The auth flow, database, queries, rules, and live chat have not been runtime-verified. The app is a staging implementation, not a production release: UID lookup is manual; no block/report, abuse throttling, retention/deletion controls, push notifications, attachments, or end-to-end encryption are provided.

## Build

`app/build.gradle` includes Firebase Auth 25.0.0 and Firestore 26.0.2 with the existing Credential Manager dependencies. Use JDK 17, Android SDK 35, and Gradle 8.9 or later (the Android Gradle Plugin is 8.7.3). The debug artifact, if built, is unsigned/debug-signed staging output, not for release or real customers.
