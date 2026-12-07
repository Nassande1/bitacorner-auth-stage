package ug.futubiz.bitacorner;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class AuthResumePolicyTest {
    @Test public void processDeathResumeNeedsDurableUserIntent() {
        assertEquals(AuthResumePolicy.PendingDisposition.RESUME_AUTHORIZED,
                AuthResumePolicy.decide(true, true));
        assertEquals(AuthResumePolicy.PendingDisposition.DRAIN_AND_DISCARD,
                AuthResumePolicy.decide(true, false));
    }

    @Test public void missingPendingTaskCannotAuthorizeAnOldMarker() {
        assertEquals(AuthResumePolicy.PendingDisposition.NONE,
                AuthResumePolicy.decide(false, true));
        assertEquals(AuthResumePolicy.PendingDisposition.NONE,
                AuthResumePolicy.decide(false, false));
    }
}
