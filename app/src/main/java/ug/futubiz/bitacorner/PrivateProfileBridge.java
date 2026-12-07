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

/** Owner-only profile bridge. The caller cannot select a UID, path, or token. */
final class PrivateProfileBridge {
    interface TrustedPage { boolean isActive(); }
    private static final Set<String> ALLOWED_FIELDS = new HashSet<>(Arrays.asList(
            "uid", "displayName", "bio", "createdAt", "updatedAt"));
    private final FirebaseAuth auth;
    private final FirebaseFirestore firestore;
    private final WebView web;
    private final TrustedPage trustedPage;
    private final BridgeOwnerPolicy.Session session;

    PrivateProfileBridge(FirebaseAuth auth, FirebaseFirestore firestore, WebView web,
                         TrustedPage trustedPage, BridgeOwnerPolicy.Session session) {
        this.auth = auth; this.firestore = firestore; this.web = web;
        this.trustedPage = trustedPage; this.session = session;
    }

    public void readProfile(String requestId) {
        FirebaseUser user = ownerForCall(requestId);
        if (user == null) return;
        if (!PrivateProfileReleaseGate.isEnabled()) {
            emit(user.getUid(), requestId, "blocked_rules_unverified", "Private profile service is not verified yet.", null, null); return;
        }
        final String uid = user.getUid();
        firestore.collection("privateProfiles").document(uid).get(Source.SERVER).addOnSuccessListener(snapshot -> {
            if (!stillOwner(uid)) return;
            if (!snapshot.exists()) { emit(uid, requestId, "not_found", "No private profile has been created yet.", "", ""); return; }
            Map<String, Object> data = snapshot.getData();
            if (!isApprovedDocument(uid, data)) { emit(uid, requestId, "invalid_document", "The stored profile has an unexpected format; it was not displayed.", null, null); return; }
            emit(uid, requestId, "loaded", "", (String) data.get("displayName"), (String) data.get("bio"));
        }).addOnFailureListener(error -> { if (stillOwner(uid)) emit(uid, requestId, "error", "Profile could not be loaded. Check your connection and try again.", null, null); });
    }

    public void saveProfile(String requestId, String displayName, String bio) {
        FirebaseUser user = ownerForCall(requestId);
        if (user == null) return;
        if (!PrivateProfileReleaseGate.isEnabled()) {
            emit(user.getUid(), requestId, "blocked_rules_unverified", "Private profile service is not verified yet.", null, null); return;
        }
        final String uid = user.getUid();
        final String name = displayName == null ? "" : displayName.trim();
        final String safeBio = bio == null ? "" : bio;
        if (codePointLength(name) < 1 || codePointLength(name) > 80 || codePointLength(safeBio) > 500) {
            emit(uid, requestId, "invalid_input", "Name must be 1–80 characters and bio no more than 500 characters.", null, null); return;
        }
        final DocumentReference ref = firestore.collection("privateProfiles").document(uid);
        firestore.runTransaction(transaction -> {
            // Recheck at transaction execution; server rules remain the final authorization boundary.
            if (!stillOwner(uid)) throw new FirebaseFirestoreException("Owner session changed", FirebaseFirestoreException.Code.PERMISSION_DENIED);
            DocumentSnapshot existing = transaction.get(ref);
            Map<String, Object> record = new HashMap<>();
            record.put("uid", uid); record.put("displayName", name); record.put("bio", safeBio);
            if (existing.exists()) {
                Map<String, Object> old = existing.getData();
                if (!isApprovedDocument(uid, old)) throw new FirebaseFirestoreException("Stored profile format rejected", FirebaseFirestoreException.Code.PERMISSION_DENIED);
                record.put("createdAt", old.get("createdAt")); record.put("updatedAt", FieldValue.serverTimestamp());
            } else { record.put("createdAt", FieldValue.serverTimestamp()); record.put("updatedAt", FieldValue.serverTimestamp()); }
            transaction.set(ref, record, SetOptions.merge()); return null;
        }).addOnSuccessListener(ignored -> { if (stillOwner(uid)) emit(uid, requestId, "saved", "Private profile saved.", name, safeBio); })
          .addOnFailureListener(error -> { if (stillOwner(uid)) emit(uid, requestId, "error", "Profile was not saved. Check the service and try again.", null, null); });
    }

    private FirebaseUser ownerForCall(String requestId) {
        if (!validRequest(requestId) || web == null || trustedPage == null || auth == null || firestore == null || session == null || !trustedPage.isActive()) return null;
        FirebaseUser user = auth.getCurrentUser();
        if (user == null || user.getUid() == null || user.getUid().isEmpty()) {
            if (BridgeOwnerPolicy.mayReportSignedOut(session)) emit(null, requestId, "signed_out", "Sign in to access your private profile.", null, null);
            return null;
        }
        return stillOwner(user.getUid()) ? user : null;
    }

    private boolean stillOwner(String uid) {
        if (auth == null || trustedPage == null || !trustedPage.isActive() || auth.getCurrentUser() == null) return false;
        return uid.equals(auth.getCurrentUser().getUid()) && BridgeOwnerPolicy.isAuthorized(session, uid);
    }
    private static boolean validRequest(String id) { return id != null && id.matches("[A-Za-z0-9_-]{1,64}"); }
    private static int codePointLength(String value) { return value.codePointCount(0, value.length()); }
    private static boolean isApprovedDocument(String uid, Map<String, Object> data) {
        if (data == null || !data.keySet().equals(ALLOWED_FIELDS)) return false;
        Object actualUid=data.get("uid"), name=data.get("displayName"), bio=data.get("bio"), created=data.get("createdAt"), updated=data.get("updatedAt");
        return uid.equals(actualUid) && name instanceof String && bio instanceof String && ((String)name).length()>0
                && codePointLength((String)name)<=80 && codePointLength((String)bio)<=500 && created instanceof Timestamp && updated instanceof Timestamp;
    }
    private void emit(String uid, String requestId, String status, String message, String displayName, String bio) {
        if (web == null || !validRequest(requestId)) return;
        JSONObject result = new JSONObject();
        try { result.put("requestId", requestId); result.put("status", status); result.put("message", message == null ? "" : message);
            if (displayName != null) result.put("displayName", displayName); if (bio != null) result.put("bio", bio);
        } catch (org.json.JSONException ignored) { return; }
        String js = "window.bitacornerNativeProfileState&&window.bitacornerNativeProfileState(" + result + ");";
        web.post(() -> { if (uid == null ? BridgeOwnerPolicy.mayReportSignedOut(session) : stillOwner(uid)) web.evaluateJavascript(js, null); });
    }
}
