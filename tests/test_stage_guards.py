from pathlib import Path
import json

ROOT = Path(__file__).resolve().parents[1]
activity = (ROOT / "app/src/main/java/ug/futubiz/bitacorner/authstage/MainActivity.java").read_text()
repo = (ROOT / "app/src/main/java/ug/futubiz/bitacorner/chat/FirestoreChatRepository.java").read_text()
gradle = (ROOT / "app/build.gradle").read_text()
rules = (ROOT / "firebase/firestore.rules").read_text()
strings = (ROOT / "app/src/main/res/values/strings.xml").read_text()
indexes = json.loads((ROOT / "firebase/firestore.indexes.json").read_text())

assert "android.webkit" not in activity and "addJavascriptInterface" not in activity
assert "prototype.html" not in activity and "Sample" not in activity
assert "FirestoreChatRepository" in activity and "requestChat(uid)" in activity
assert "acceptChatRequest(id)" in activity and "listenToMessages(chatId" in activity
assert "createConversation(id)" in activity and "sendMessage(chatId, message)" in activity
assert "firebase-firestore:26.0.2" in gradle
assert "status == 'pending'" in rules and "resource.data.toUid == request.auth.uid" in rules
assert "request.auth.uid in resource.data.participants" in rules
assert "request.resource.data.senderId == request.auth.uid" in rules
assert "request.resource.data.body.size() <= 2000" in rules
assert all(token in strings for token in ("REPLACE_WITH_FIREBASE_APP_ID", "REPLACE_WITH_FIREBASE_API_KEY", "REPLACE_WITH_FIREBASE_PROJECT_ID", "REPLACE_WITH_GOOGLE_WEB_CLIENT_ID"))
assert len(indexes["indexes"]) == 3
assert not (ROOT / "app/google-services.json").exists()
assert not (ROOT / ".private").exists()
print("PASS: native-only UI, auth token boundary, consented request flow, Firestore integration, rule guards, indexes, placeholders, and private-file exclusions")
