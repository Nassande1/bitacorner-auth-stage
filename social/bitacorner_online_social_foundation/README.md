# Bitacorner online-social foundation (isolated proposal)

New workspace: `work/bitacorner_online_social_foundation`. This is a proposed backend/client-code foundation only. It does not edit the original app, earlier profile/chat/presence workspaces, production Firebase rules/data, Firebase configuration, signing material, or UI. No production project was opened, no live records were read or written, and nothing was deployed. The Java repository is not wired into the app and the feature is not live.

## Scope implemented

- **Profiles/search first:** private `profiles/{uid}` and write-only permanent `profileHandles/{handle}`; default undiscoverable. A separate `directoryProfiles/{uid}` mirror appears only through an explicit owner opt-in, exposing only handle, chosen display name and publication time. Current discovery APIs support exact handle lookup (`limit(1)`) and optional pages capped at 50.
- **Timeline:** authenticated users can read pages capped at 50, but only posts intentionally published as public are readable. Posting requires an existing opted-in directory profile. Each post is text-only, max 1,000 characters, owner-attributed, and exposes Firebase UID (as well as handle/name). Owner can edit body only and may delete; identity, visibility, and creation time cannot be changed. Posts remain public if profile directory visibility is later switched off; author must delete posts individually. This is intentionally stated rather than implying opt-out erases old content.
- **Requests:** `friendRequests/{randomId}` is distinct from existing `chatRequests`. Only a signed-in sender can request a currently discoverable recipient. Only the addressed recipient can transition pending to accepted/declined; participants alone can read, requests cannot be retargeted or deleted. This is a request/consent record, not a separate synchronized friends graph. Existing consent-gated text-chat collections and their rules remain in the composed candidate ruleset.
- **Compatibility:** `firebase/firestore.rules` is a complete proposed ruleset combining the existing chat match blocks and minimal presence match with the profile, directory, timeline, and friend-request blocks. Matching collection schemas and index definitions are included. This file is **not approved for deployment**; compare against latest authoritative rules and run every existing chat/presence suite against this exact combined file before any review/merge. No production rules were accessed.
- **Android code:** standalone Java repository uses Firebase Auth/Firestore SDK calls for profile setup/visibility, bounded profile search/listing, paged timeline and create/edit/delete, and incoming/outgoing friend requests and recipient responses. No fake/demo app responses or sample data are included. It is not integrated, Gradle-compiled, UI-tested, or live-auth-tested.

## Privacy and security boundaries

Schemas are strict allowlists: profiles do not accept email, phone, location, wallet, or tokens; handles are 3–20 lowercase ASCII alphanumerics/underscore; names 1–40; post body 1–1,000. New profile is private. Directory reads and post/request queries require Firebase sign-in and page limits no larger than 50. Handle reservation and profile creation are atomic and rule-checked. Profile deletion/handle reuse are denied; account deletion still needs a separately designed and reviewed cleanup/retention path. Client checks are convenience only; rules are authoritative.

The profile search document ID and timeline author UID expose Firebase Auth UIDs to signed-in readers. Public profile opt-out removes directory visibility, but data already fetched/cached is not retractable and existing public posts remain visible. Authenticated bounded reads are not anti-scraping: Firestore Rules cannot rate-limit abuse. Before real users, add server-side abuse controls, block/report/moderation, safe cache clearing, account-deletion/retention processes, privacy/consent UX, and security/legal review. Posts must be rendered as text (escape HTML in any WebView). No attachments, DMs from this feature, identity verification, notifications, payment, or real-money function is included.

## Testing

Offline tests:

```sh
node --check tests/firestore.rules.test.mjs
python3 -m unittest discover -s tests -v
```

Rules Emulator suite (local demo-only project; does not deploy):

```sh
npm install --no-audit --no-fund
npm run test:rules
```

`.github/workflows/social-firestore.yml` is a branch-scoped CI workflow that runs the emulator suite using `demo-bitacorner-social-tests`. Emulator test fixtures are synthetic and are created only in the local emulator; they are not app seed content or production records.

## Status and fail conditions

The local sandbox has Node 20.19.2 but no `npm` or Firebase CLI, and the filesystem is nearly full (~172 MiB free). Avoiding package installation/emulator downloads is deliberate. Therefore this workspace's Rules Emulator suite and Java/Android compilation are **not verified locally**. Python/Node static checks cannot prove Firestore Rules compile or authorize correctly. The emulator test count should be taken from the CI run, not inferred from static tests. A CI failure or missing check is a stop condition; do not merge/deploy. No real Firebase configuration, credentials, production access, or deployment is part of this work.
