from pathlib import Path
import json
import unittest

ROOT = Path(__file__).resolve().parents[1]
RULES = (ROOT / 'firebase/firestore.rules').read_text()
REPO = (ROOT / 'app/src/main/java/ug/futubiz/bitacorner/social/BitacornerSocialRepository.java').read_text()

class SocialFoundationGuards(unittest.TestCase):
    def test_composed_rules_retain_features_and_unique_match_blocks(self):
        for name in ('profiles/{uid}', 'profileHandles/{handleKey}', 'directoryProfiles/{uid}', 'timelinePosts/{postId}', 'friendRequests/{requestId}', 'chatRequests/{requestId}', 'chats/{chatId}', 'memberPresence/{uid}'):
            with self.subTest(name=name): self.assertIn(f'match /{name}', RULES)
        self.assertEqual(RULES.count('match /chatRequests/{requestId}'), 1)
        self.assertEqual(RULES.count('match /chats/{chatId}'), 1)

    def test_profile_is_private_by_default_and_no_pii_allowlist(self):
        self.assertIn('request.resource.data.discoverable == false', RULES)
        self.assertIn('allow read: if false;', RULES)
        self.assertIn('data.keys().hasOnly', RULES)
        for field in ("'email'", "'phone'", "'wallet'", "'token'", "'location'"):
            self.assertNotIn(field, RULES)

    def test_all_public_lists_are_limited_and_owner_writes_are_bound(self):
        self.assertGreaterEqual(RULES.count('request.query.limit <= 50'), 4)
        self.assertIn('request.resource.data.authorUid == request.auth.uid', RULES)
        self.assertIn('resource.data.toUid == request.auth.uid', RULES)
        self.assertIn("request.resource.data.status in ['accepted','declined']", RULES)
        self.assertIn("hasOnly(['body','updatedAt'])", RULES)

    def test_repository_uses_real_firebase_calls_and_bounded_queries(self):
        for token in ('FieldValue.serverTimestamp()', '.limit(PAGE_SIZE)', '.whereEqualTo("handle", handle)', 'startAfter(after)', '.collection(REQUESTS)'):
            with self.subTest(token=token): self.assertIn(token, REPO)
        self.assertNotIn('mock', REPO.lower())
        self.assertNotIn('google-services.json', REPO)

    def test_indexes_and_emulator_config_are_valid_json_demo_only(self):
        indexes = json.loads((ROOT / 'firebase/firestore.indexes.json').read_text())
        firebase = json.loads((ROOT / 'firebase.json').read_text())
        self.assertEqual(len(indexes['indexes']), 6)
        self.assertEqual(firebase['emulators']['firestore']['port'], 8080)
        self.assertIn('demo-bitacorner-social-tests', (ROOT / 'package.json').read_text())

if __name__ == '__main__': unittest.main()
