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
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.Source;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Native bridge for the signed-in owner's private profile in users/{uid}.
 * UID and document path are always derived from FirebaseAuth, never JavaScript.
 */
final class PrivateProfileBridge {
    interface TrustedPage { boolean isActive(); }

    private static final int MAX_DISPLAY_NAME_CODEPOINTS = 100;
    private static final int MAX_BIO_CODEPOINTS = 300;
    private static final Set<String> ALLOWED_FIELDS = new HashSet<>(Arrays.asList(
            "displayName", "bio", "createdAt", "updatedAt"));

    private final FirebaseAuth auth;
    private final FirebaseFirestore firestore;
    private final WebView web;
    private final TrustedPage trustedPage;

    PrivateProfileBridge(FirebaseAuth auth, FirebaseFirestore firestore, WebView web,
                         TrustedPage trustedPage) {
        this.auth = auth;
        this.firestore = firestore;
        this.web = web;
        this.trustedPage = trustedPage;
    }

    public void readProfile(String requestId) {
        FirebaseUser user = ownerForCall(requestId);
        if (user == null) return;
        if (!PrivateProfileReleaseGate.isEnabled()) {
            emit(user.getUid(), requestId, "blocked_rules_unverified",
                    "Private profile service is not verified yet.", null, null);
            return;
        }

        final String uid = user.getUid();
        DocumentReference ref = firestore.collection("users").document(uid);
        ref.get(Source.SERVER).addOnSuccessListener(snapshot -> {
            if (!stillOwner(uid)) return;
            if (!snapshot.exists()) {
                emit(uid, requestId, "not_found", "No private profile has been created yet.", "", "");
                return;
            }
            Map<String, Object> data = snapshot.getData();
            if (!isApprovedDocument(data)) {
                emit(uid, requestId, "invalid_document",
                        "The stored profile has an unexpected format; it was not displayed.", null, null);
                return;
            }
            emit(uid, requestId, "loaded", "", (String) data.get("displayName"),
                    (String) data.get("bio"));
        }).addOnFailureListener(error -> {
            if (stillOwner(uid)) emit(uid, requestId, "error",
                    "Profile could not be loaded. Check your connection and try again.", null, null);
        });
    }

    /** The displayName argument is retained for the existing WebView contract but is never trusted. */
    public void saveProfile(String requestId, String ignoredDisplayName, String bio) {
        FirebaseUser user = ownerForCall(requestId);
        if (user == null) return;
        if (!PrivateProfileReleaseGate.isEnabled()) {
            emit(user.getUid(), requestId, "blocked_rules_unverified",
                    "Private profile service is not verified yet.", null, null);
            return;
        }

        final String uid = user.getUid();
        final String name = user.getDisplayName();
        final String safeBio = bio == null ? "" : bio.trim();
        if (!validDisplayName(name) || codePointLength(safeBio) > MAX_BIO_CODEPOINTS) {
            emit(uid, requestId, "invalid_input",
                    "Your Google display name must be 1–100 characters and bio no more than 300 characters.",
                    null, null);
            return;
        }

        final DocumentReference ref = firestore.collection("users").document(uid);
        firestore.runTransaction(transaction -> {
            DocumentSnapshot existing = transaction.get(ref);
            if (existing.exists() && !isApprovedDocument(existing.getData())) {
                throw new FirebaseFirestoreException("Stored profile format rejected",
                        FirebaseFirestoreException.Code.PERMISSION_DENIED);
            }

            // Merge only these allowed fields. Preserve the original createdAt on updates;
            // never replace or delete any other existing data as a side effect of this save.
            Map<String, Object> patch = new HashMap<>();
            patch.put("displayName", name);
            patch.put("bio", safeBio);
            patch.put("updatedAt", FieldValue.serverTimestamp());
            if (!existing.exists()) patch.put("createdAt", FieldValue.serverTimestamp());
            else patch.put("createdAt", existing.get("createdAt"));
            transaction.set(ref, patch, SetOptions.merge());
            return null;
        }).addOnSuccessListener(ignored -> {
            if (stillOwner(uid)) emit(uid, requestId, "saved", "Private profile saved.", name, safeBio);
        }).addOnFailureListener(error -> {
            if (stillOwner(uid)) emit(uid, requestId, "error",
                    "Profile was not saved. Check the service and try again.", null, null);
        });
    }

    private FirebaseUser ownerForCall(String requestId) {
        if (web == null || trustedPage == null || !trustedPage.isActive() || auth == null
                || firestore == null) return null;
        FirebaseUser user = auth.getCurrentUser();
        if (user == null || user.getUid() == null || user.getUid().isEmpty()) {
            emit(null, requestId, "signed_out", "Sign in to access your private profile.", null, null);
            return null;
        }
        return user;
    }

    private boolean stillOwner(String uid) {
        if (uid == null || web == null || trustedPage == null || !trustedPage.isActive() || auth == null)
            return false;
        FirebaseUser current = auth.getCurrentUser();
        return current != null && uid.equals(current.getUid());
    }

    private static int codePointLength(String value) {
        return value.codePointCount(0, value.length());
    }

    private static boolean validDisplayName(String name) {
        return name != null && codePointLength(name) >= 1
                && codePointLength(name) <= MAX_DISPLAY_NAME_CODEPOINTS;
    }

    private static boolean isApprovedDocument(Map<String, Object> data) {
        if (data == null || !data.keySet().equals(ALLOWED_FIELDS)) return false;
        Object name = data.get("displayName");
        Object bio = data.get("bio");
        Object createdAt = data.get("createdAt");
        Object updatedAt = data.get("updatedAt");
        return name instanceof String && validDisplayName((String) name)
                && bio instanceof String && codePointLength((String) bio) <= MAX_BIO_CODEPOINTS
                && createdAt instanceof Timestamp && updatedAt instanceof Timestamp;
    }

    private void emit(String uid, String requestId, String status, String message,
                      String displayName, String bio) {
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
        String js = "window.bitacornerNativeProfileState&&window.bitacornerNativeProfileState("
                + result + ");";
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
