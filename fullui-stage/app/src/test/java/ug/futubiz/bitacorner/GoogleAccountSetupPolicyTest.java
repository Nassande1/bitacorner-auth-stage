package ug.futubiz.bitacorner;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.NoCredentialException;

import org.junit.Test;

public final class GoogleAccountSetupPolicyTest {
    @Test public void offersSystemSetupOnlyForNoCredential() {
        assertTrue(GoogleAccountSetupPolicy.shouldOfferSystemAccountSetup(NoCredentialException.class));
        assertFalse(GoogleAccountSetupPolicy.shouldOfferSystemAccountSetup(GetCredentialCancellationException.class));
        assertFalse(GoogleAccountSetupPolicy.shouldOfferSystemAccountSetup(null));
    }

    @Test public void guidanceDoesNotAssumeTheUserHasNoAccount() {
        String message = GoogleAccountSetupPolicy.guidanceMessage();
        assertTrue(message.contains("does not prove you have no Google account"));
        assertTrue(message.contains("add or create one"));
        assertTrue(GoogleAccountSetupPolicy.GOOGLE_ACCOUNT_TYPE.equals("com.google"));
    }
}
