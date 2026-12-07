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

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

/** Limited authenticated feed bridge. No UID, path, query, or author data comes from JS. */
final class BitacornerPostsBridge {
    interface TrustedPage { boolean isActive(); }

    private static final int MAX_POSTS = 50;
    private static final int MAX_TEXT_CODEPOINTS = 280;
    private static final int MAX_DISPLAY_NAME_LENGTH = 100;

    private final FirebaseAuth auth;
    private final FirebaseFirestore firestore;
    private final WebView web;
    private final TrustedPage trustedPage;

    BitacornerPostsBridge(FirebaseAuth auth, FirebaseFirestore firestore, WebView web, TrustedPage trustedPage) {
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
                            item.put("authorId", (String) data.get("authorId"));
                            item.put("authorDisplayName", (String) data.get("authorDisplayName"));
                            item.put("text", (String) data.get("text"));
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

    public void createPost(String textFromPage) {
        final FirebaseUser user = ownerForCall();
        if (user == null) return;
        if (!PostsReleaseGate.isEnabled()) {
            emit(user.getUid(), "blocked_rules_unverified", "Posting is disabled until matching Firestore rules are tested and verified.", null);
            return;
        }
        final String uid = user.getUid();
        final String text = textFromPage == null ? "" : textFromPage.trim();
        final String displayName = user.getDisplayName();
        int length = text.codePointCount(0, text.length());
        if (length < 1 || length > MAX_TEXT_CODEPOINTS) {
            emit(uid, "invalid_input", "A post must contain 1–280 characters.", null);
            return;
        }
        if (displayName == null || displayName.trim().isEmpty() || displayName.length() > MAX_DISPLAY_NAME_LENGTH) {
            emit(uid, "invalid_profile", "Your signed-in display name is unavailable or invalid; the post was not created.", null);
            return;
        }
        Map<String, Object> post = new HashMap<>();
        post.put("authorId", uid);
        post.put("authorDisplayName", displayName);
        post.put("text", text);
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

    static boolean validPost(Map<String, Object> data) {
        if (data == null || data.size() != 4 || !data.keySet().equals(new HashSet<>(Arrays.asList(
                "authorId", "authorDisplayName", "text", "createdAt")))) return false;
        Object authorId = data.get("authorId");
        Object displayName = data.get("authorDisplayName");
        Object text = data.get("text");
        Object createdAt = data.get("createdAt");
        if (!(authorId instanceof String) || ((String) authorId).isEmpty()
                || !(displayName instanceof String) || ((String) displayName).trim().isEmpty()
                || ((String) displayName).length() > MAX_DISPLAY_NAME_LENGTH
                || !(text instanceof String) || !(createdAt instanceof Timestamp)) return false;
        int length = ((String) text).codePointCount(0, ((String) text).length());
        return length > 0 && length <= MAX_TEXT_CODEPOINTS;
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
