package ug.futubiz.bitacorner;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.firebase.Timestamp;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class BitacornerPostsBridgeSchemaTest {
    @Test
    public void acceptsTheWebsitePostSchema() {
        assertTrue(BitacornerPostsBridge.validPost(validPost("Hello timeline")));
    }

    @Test
    public void rejectsTheLegacyNativePostSchema() {
        Map<String, Object> legacy = new HashMap<>();
        legacy.put("authorUid", "user-1");
        legacy.put("body", "Hello timeline");
        legacy.put("createdAt", Timestamp.now());
        assertFalse(BitacornerPostsBridge.validPost(legacy));
    }

    @Test
    public void rejectsUnexpectedFieldsAndMissingAuthorData() {
        Map<String, Object> unexpected = validPost("Hello timeline");
        unexpected.put("privateEmail", "not-allowed@example.test");
        assertFalse(BitacornerPostsBridge.validPost(unexpected));

        Map<String, Object> missingName = validPost("Hello timeline");
        missingName.remove("authorDisplayName");
        assertFalse(BitacornerPostsBridge.validPost(missingName));
    }

    @Test
    public void enforcesPostLengthInUnicodeCodePoints() {
        assertTrue(BitacornerPostsBridge.validPost(validPost(repeat("😀", 280))));
        assertFalse(BitacornerPostsBridge.validPost(validPost(repeat("😀", 281))));
    }

    private static Map<String, Object> validPost(String text) {
        Map<String, Object> post = new HashMap<>();
        post.put("authorId", "user-1");
        post.put("authorDisplayName", "Test User");
        post.put("text", text);
        post.put("createdAt", Timestamp.now());
        return post;
    }

    private static String repeat(String value, int count) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < count; i++) result.append(value);
        return result.toString();
    }
}
