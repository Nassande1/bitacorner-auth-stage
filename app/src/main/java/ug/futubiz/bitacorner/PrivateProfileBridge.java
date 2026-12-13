package ug.futubiz.bitacorner;

import android.webkit.WebView;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Source;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Narrow native bridge for the signed-in owner's private profile only.
 * The UID is derived from Firebase Auth; JavaScript never selects a path.
 * The schema matches the web app's owner-only users/{uid} documents. */
final class PrivateProfileBridge {
    interface TrustedPage { boolean isActive(); }
    private static final Set<String> ALLOWED_FIELDS = new HashSet<>(Arrays.asList(
            "displayName", "bio", "createdAt", "updatedAt"));
    private final FirebaseAuth auth;
    private final FirebaseFirestore firestore;
    private final WebView web;
    private final TrustedPage trustedPage;

    PrivateProfileBridge(FirebaseAuth auth, FirebaseFirestore firestore, WebView web, TrustedPage trustedPage) {
        this.auth = auth;
        this.firestore = firestore;
        this.web = web;
        this.trustedPage = trustedPage;
    }

    public void readProfile(String requestId) {
        FirebaseUser user = ownerForCall(requestId);
        if (user == null) return;
        if (!PrivateProfileReleaseGate.isEnabled()) {
            emit(user.getUid(), requestId, "blocked_rules_unverified", "Private profile service is not verified yet.", null, null);
            return;
        }
        final String uid = user.getUid();
        final DocumentReference ref = firestore.collection("users").document(uid);
        ref.get(Source.SERVER).addOnSuccessListener(snapshot -> {
            if (!stillOwner(uid)) return;
            if (!snapshot.exists()) {
                emit(uid, requestId, "not_found", "No profile has been created yet.", "", "");
                return;
            }
            Map<String, Object> data = snapshot.getData();
            if (!isApprovedDocument(data)) {
                emit(uid, requestId, "invalid_document", "The stored profile has an unexpected format; it was not displayed.", null, null);
                return;
            }
            emit(uid, requestId, "loaded", "", (String) data.get("displayName"), (String) data.get("bio"));
        }).addOnFailureListener(error -> {
            if (stillOwner(uid)) emit(uid, requestId, "error", "Profile could not be loaded. Check your connection and try again.", null, null);
        });
    }

    public void saveProfile(String requestId, String ignoredDisplayName, String bio) {
        FirebaseUser user = ownerForCall(requestId);
        if (user == null) return;
        if (!PrivateProfileReleaseGate.isEnabled()) {
            emit(user.getUid(), requestId, "blocked_rules_unverified", "Private profile service is not verified yet.", null, null);
            return;
        }
        final String uid = user.getUid();
        // Match the website rules: displayName must be the authenticated Google name.
        final String name = user.getDisplayName();
        final String safeBio = bio == null ? "" : bio;
        if (name == null || name.trim().isEmpty()
                || name.codePointCount(0, name.length()) > 100
                || safeBio.codePointCount(0, safeBio.length()) > 300) {
            emit(uid, requestId, "invalid_input", "Your Google name must be available (up to 100 characters) and bio no more than 300 characters.", null, null);
            return;
        }
        final DocumentReference ref = firestore.collection("users").document(uid);
        firestore.runTransaction(transaction -> {
            DocumentSnapshot existing = transaction.get(ref);
            Map<String, Object> record = new HashMap<>();
            record.put("displayName", name);
            record.put("bio", safeBio);
            if (existing.exists()) {
                Map<String, Object> old = existing.getData();
                if (!isApprovedDocument(old)) {
                    throw new FirebaseFirestoreException("Stored profile format rejected", FirebaseFirestoreException.Code.PERMISSION_DENIED);
                }
                record.put("createdAt", old.get("createdAt"));
                record.put("updatedAt", FieldValue.serverTimestamp());
            } else {
                record.put("createdAt", FieldValue.serverTimestamp());
                record.put("updatedAt", FieldValue.serverTimestamp());
            }
            // Write only the exact web schema; preserve the original creation timestamp.
            transaction.set(ref, record);
            return null;
        }).addOnSuccessListener(ignored -> {
            if (stillOwner(uid)) emit(uid, requestId, "saved", "Profile saved.", name, safeBio);
        }).addOnFailureListener(error -> {
            if (stillOwner(uid)) emit(uid, requestId, "error", "Profile was not saved. Check the service and try again.", null, null);
        });
    }

    private FirebaseUser ownerForCall(String requestId) {
        if (web == null || trustedPage == null || !trustedPage.isActive() || auth == null) return null;
        FirebaseUser user = auth.getCurrentUser();
        if (user == null || user.getUid() == null || user.getUid().isEmpty()) {
            emit(null, requestId, "signed_out", "Sign in to access your private profile.", null, null);
            return null;
        }
        return user;
    }

    private boolean stillOwner(String uid) {
        if (uid == null || web == null || trustedPage == null || !trustedPage.isActive() || auth == null) return false;
        FirebaseUser current = auth.getCurrentUser();
        return current != null && uid.equals(current.getUid());
    }

    private static boolean isApprovedDocument(Map<String, Object> data) {
        if (data == null || !data.keySet().equals(ALLOWED_FIELDS)) return false;
        Object name = data.get("displayName");
        Object bio = data.get("bio");
        Object createdAt = data.get("createdAt");
        Object updatedAt = data.get("updatedAt");
        return name instanceof String && !((String) name).trim().isEmpty()
                && ((String) name).codePointCount(0, ((String) name).length()) <= 100
                && bio instanceof String
                && ((String) bio).codePointCount(0, ((String) bio).length()) <= 300
                && createdAt instanceof Timestamp && updatedAt instanceof Timestamp;
    }

    private void emit(String uid, String requestId, String status, String message, String displayName, String bio) {
        if (web == null || requestId == null || !requestId.matches("[A-Za-z0-9_-]{1,64}")) return;
        JSONObject result = new JSONObject();
        try {
            result.put("requestId", requestId);
            result.put("status", status);
            result.put("message", message == null ? "" : message);
            if (displayName != null) result.put("displayName", displayName);
            if (bio != null) result.put("bio", bio);
        } catch (org.json.JSONException ignored) {
            return;
        }
        String js = "window.bitacornerNativeProfileState&&window.bitacornerNativeProfileState(" + result.toString() + ");";
        web.post(() -> {
            if (!isCurrentOwnerOrSignedOut(uid)) return;
            web.evaluateJavascript(js, null);
        });
    }

    private boolean isCurrentOwnerOrSignedOut(String uid) {
        if (uid != null) return stillOwner(uid);
        if (web == null || trustedPage == null || !trustedPage.isActive() || auth == null) return false;
        return auth.getCurrentUser() == null;
    }
}
