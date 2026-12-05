package ug.futubiz.bitacorner.chat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Transaction;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Small client repository for consent-gated, text-only 1:1 chat.
 * Construct with FirebaseAuth/FirebaseFirestore from the same FirebaseApp.
 * Firestore Security Rules are the authority; client checks are only UX safeguards.
 */
public final class FirestoreChatRepository {
    public static final int MAX_MESSAGE_CHARS = 2000;
    private static final String REQUESTS = "chatRequests";
    private static final String CHATS = "chats";
    private static final String MESSAGES = "messages";

    private final FirebaseAuth auth;
    private final FirebaseFirestore db;

    public FirestoreChatRepository(@NonNull FirebaseAuth auth, @NonNull FirebaseFirestore db) {
        this.auth = auth;
        this.db = db;
    }

    /** A request is not a chat; the recipient must accept before a conversation can be created. */
    @NonNull
    public Task<String> requestChat(@Nullable String recipientUid) {
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) return failed("Sign in before requesting a chat.");
        if (recipientUid == null || recipientUid.trim().isEmpty() || recipientUid.equals(user.getUid())) {
            return failed("Choose another valid account.");
        }
        DocumentReference ref = db.collection(REQUESTS).document();
        Map<String, Object> data = new HashMap<>();
        data.put("fromUid", user.getUid());
        data.put("toUid", recipientUid.trim());
        data.put("status", "pending");
        data.put("createdAt", FieldValue.serverTimestamp());
        return ref.set(data).continueWith(task -> {
            if (!task.isSuccessful()) throw task.getException() != null ? task.getException() : new Exception("Request failed.");
            return ref.getId();
        });
    }

    /** Only the addressed recipient can accept; enforced again by firestore.rules. */
    @NonNull
    public Task<Void> acceptChatRequest(@NonNull String requestId) {
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) return failed("Sign in before accepting a chat request.");
        DocumentReference ref = db.collection(REQUESTS).document(requestId);
        return db.runTransaction(transaction -> {
            DocumentSnapshot snapshot = transaction.get(ref);
            if (!snapshot.exists() || !user.getUid().equals(snapshot.getString("toUid"))
                    || !"pending".equals(snapshot.getString("status"))) {
                throw new IllegalStateException("This request is unavailable or cannot be accepted.");
            }
            Map<String, Object> updates = new HashMap<>();
            updates.put("status", "accepted");
            updates.put("acceptedAt", FieldValue.serverTimestamp());
            transaction.update(ref, updates);
            return null;
        });
    }

    /** Creates exactly one thread for an accepted request; its request ID is also the chat ID. */
    @NonNull
    public Task<String> createConversation(@NonNull String requestId) {
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) return failed("Sign in before opening a chat.");
        DocumentReference requestRef = db.collection(REQUESTS).document(requestId);
        DocumentReference chatRef = db.collection(CHATS).document(requestId);
        return db.runTransaction((Transaction.Function<String>) transaction -> {
            // Do not read a missing chat document: member-only rules deny that read.
            // An existing chat cannot be overwritten because the rules deny updates.
            DocumentSnapshot request = transaction.get(requestRef);
            String fromUid = request.getString("fromUid");
            String toUid = request.getString("toUid");
            if (!request.exists() || !"accepted".equals(request.getString("status"))
                    || !user.getUid().equals(fromUid) || toUid == null) {
                throw new IllegalStateException("The recipient must accept before this chat can open.");
            }
            Map<String, Object> chat = new HashMap<>();
            chat.put("participants", Arrays.asList(fromUid, toUid));
            chat.put("createdBy", fromUid);
            chat.put("createdAt", FieldValue.serverTimestamp());
            transaction.set(chatRef, chat);
            return requestId;
        });
    }

    /** Sends plain text only; messages are immutable after creation. */
    @NonNull
    public Task<Void> sendMessage(@NonNull String chatId, @Nullable String rawBody) {
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) return failed("Sign in before sending a message.");
        String body = rawBody == null ? "" : rawBody.trim();
        if (body.isEmpty() || body.length() > MAX_MESSAGE_CHARS) {
            return failed("Messages must contain 1–2000 characters.");
        }
        Map<String, Object> message = new HashMap<>();
        message.put("senderId", user.getUid());
        message.put("body", body);
        message.put("sentAt", FieldValue.serverTimestamp());
        return db.collection(CHATS).document(chatId).collection(MESSAGES).add(message).continueWith(task -> {
            if (!task.isSuccessful()) throw task.getException() != null ? task.getException() : new Exception("Message failed.");
            return null;
        });
    }

    /** Caller should query only its own rows; Firestore Rules reject non-member reads. */
    @NonNull
    public ListenerRegistration listenToMyConversations(@NonNull QuerySnapshotListener listener) {
        String uid = requireUid();
        return db.collection(CHATS).whereArrayContains("participants", uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .addSnapshotListener((snapshot, error) -> listener.onResult(snapshot, error));
    }

    @NonNull
    public ListenerRegistration listenToIncomingRequests(@NonNull QuerySnapshotListener listener) {
        String uid = requireUid();
        return db.collection(REQUESTS).whereEqualTo("toUid", uid).whereEqualTo("status", "pending")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .addSnapshotListener((snapshot, error) -> listener.onResult(snapshot, error));
    }

    @NonNull
    public ListenerRegistration listenToMessages(@NonNull String chatId, @NonNull QuerySnapshotListener listener) {
        requireUid();
        return db.collection(CHATS).document(chatId).collection(MESSAGES)
                .orderBy("sentAt", Query.Direction.ASCENDING)
                .addSnapshotListener((snapshot, error) -> listener.onResult(snapshot, error));
    }

    private String requireUid() {
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) throw new IllegalStateException("Sign in before using chat.");
        return user.getUid();
    }

    private static boolean containsUid(Object value, String uid) {
        return value instanceof java.util.List && ((java.util.List<?>) value).contains(uid);
    }

    private static <T> Task<T> failed(String message) {
        return Tasks.forException(new IllegalArgumentException(message));
    }

    public interface QuerySnapshotListener {
        void onResult(@Nullable QuerySnapshot snapshot, @Nullable Exception error);
    }
}
