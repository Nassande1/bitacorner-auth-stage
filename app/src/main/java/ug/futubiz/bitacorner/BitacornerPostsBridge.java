package ug.futubiz.bitacorner;

import android.webkit.WebView;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.Source;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/** Limited authenticated feed bridge. No UID, path, query, or author data comes from JS. */
final class BitacornerPostsBridge {
    interface TrustedPage { boolean isActive(); }

    private static final int MAX_POSTS = 50;
    private static final int MAX_BODY_CODEPOINTS = 280;
    private final FirebaseAuth auth;
    private final FirebaseFirestore firestore;
    private final WebView web;
    private final TrustedPage trustedPage;

    BitacornerPostsBridge(FirebaseAuth auth, FirebaseFirestore firestore,
                          WebView web, TrustedPage trustedPage) {
        this.auth = auth;
        this.firestore = firestore;
        this.web = web;
        this.trustedPage = trustedPage;
    }

    public void loadTimeline() {
        final FirebaseUser user = ownerForCall();
        if (user == null) return;
        if (!PostsReleaseGate.isEnabled()) {
            emit(user.getUid(), "blocked_rules_unverified", "Posts are disabled until matching Firestore rules are tested and verified.", null);
            return;
        }
        final String uid = user.getUid();
        firestore.collection("posts")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(MAX_POSTS)
                .get(Source.SERVER)
                .addOnSuccessListener(snapshot -> {
                    if (!stillOwner(uid)) return;
                    JSONArray posts = new JSONArray();
                    for (DocumentSnapshot doc : snapshot.getDocuments()) {
                        Map<String, Object> data = doc.getData();
                        if (!validPost(data)) {
                            emit(uid, "invalid_document", "A post had an unexpected format; the feed was not displayed.", null);
                            return;
                        }
                        JSONObject item = new JSONObject();
                        try {
                            item.put("body", (String) data.get("body"));
                            item.put("createdAtMillis", ((Timestamp) data.get("createdAt")).toDate().getTime());
                        } catch (org.json.JSONException impossible) {
                            emit(uid, "error", "Posts could not be displayed.", null);
                            return;
                        }
                        posts.put(item);
                    }
                    emit(uid, "loaded", posts.length() == 0 ? "No posts yet." : "", posts);
                })
                .addOnFailureListener(error -> {
                    if (stillOwner(uid)) emit(uid, "error", "Posts could not be loaded. Check the connection and try again.", null);
                });
    }

    public void createPost(String body) {
        final FirebaseUser user = ownerForCall();
        if (user == null) return;
        if (!PostsReleaseGate.isEnabled()) {
            emit(user.getUid(), "blocked_rules_unverified", "Posting is disabled until matching Firestore rules are tested and verified.", null);
            return;
        }
        final String uid = user.getUid();
        final String text = body == null ? "" : body.trim();
        int length = text.codePointCount(0, text.length());
        if (length < 1 || length > MAX_BODY_CODEPOINTS) {
            emit(uid, "invalid_input", "A post must contain 1–280 characters.", null);
            return;
        }
        Map<String, Object> post = new HashMap<>();
        post.put("authorUid", uid);
        post.put("body", text);
        post.put("createdAt", FieldValue.serverTimestamp());
        firestore.collection("posts").add(post)
                .addOnSuccessListener(reference -> {
                    if (stillOwner(uid)) emit(uid, "created", "Post created.", null);
                })
                .addOnFailureListener(error -> {
                    if (stillOwner(uid)) emit(uid, "error", "Post was not created. Check the connection and try again.", null);
                });
    }

    private FirebaseUser ownerForCall() {
        if (web == null || trustedPage == null || !trustedPage.isActive() || auth == null || firestore == null) return null;
        FirebaseUser user = auth.getCurrentUser();
        if (user == null || user.getUid() == null || user.getUid().isEmpty()) {
            emit(null, "signed_out", "Sign in to view or create posts.", null);
            return null;
        }
        return user;
    }

    private boolean stillOwner(String uid) {
        if (uid == null || web == null || trustedPage == null || !trustedPage.isActive() || auth == null) return false;
        FirebaseUser current = auth.getCurrentUser();
        return current != null && uid.equals(current.getUid());
    }

    private static boolean validPost(Map<String, Object> data) {
        if (data == null || data.size() != 3 || !data.containsKey("authorUid") ||
                !data.containsKey("body") || !data.containsKey("createdAt")) return false;
        Object author = data.get("authorUid");
        Object body = data.get("body");
        Object createdAt = data.get("createdAt");
        if (!(author instanceof String) || ((String) author).isEmpty() || !(body instanceof String) || !(createdAt instanceof Timestamp)) return false;
        int length = ((String) body).codePointCount(0, ((String) body).length());
        return length > 0 && length <= MAX_BODY_CODEPOINTS;
    }

    private void emit(String uid, String status, String message, JSONArray posts) {
        if (web == null) return;
        JSONObject result = new JSONObject();
        try {
            result.put("status", status);
            result.put("message", message == null ? "" : message);
            if (posts != null) result.put("posts", posts);
        } catch (org.json.JSONException ignored) {
            return;
        }
        String js = "window.bitacornerNativePostsState&&window.bitacornerNativePostsState(" + result + ");";
        web.post(() -> {
            if (uid == null ? trustedPage != null && trustedPage.isActive() : stillOwner(uid)) {
                web.evaluateJavascript(js, null);
            }
        });
    }
}
