package ug.futubiz.bitacorner;

import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;

/** Small, testable policy for the no-credential sign-in outcome. */
final class GoogleAccountSetupPolicy {
    static final String GOOGLE_ACCOUNT_TYPE = "com.google";

    private GoogleAccountSetupPolicy() { }

    static boolean shouldOfferSystemAccountSetup(Class<? extends GetCredentialException> type) {
        return type != null && NoCredentialException.class.isAssignableFrom(type);
    }

    static String guidanceMessage() {
        return "No usable Google sign-in option was found. This does not prove you have no Google account. " +
                "You can add or create one in Google's system settings, then return here and tap sign in again.";
    }
}
