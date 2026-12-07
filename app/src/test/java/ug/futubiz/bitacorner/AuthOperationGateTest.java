package ug.futubiz.bitacorner;

import org.junit.Test;

import static org.junit.Assert.*;

public final class AuthOperationGateTest {
    @Test public void signOutInvalidatesLateFirebaseResultAndBlocksOverlap() {
        AuthOperationGate gate = new AuthOperationGate();
        long first = gate.begin();
        assertTrue(gate.startFirebaseMutation(first));

        gate.invalidate();
        assertTrue(gate.isFirebaseMutationPending());
        assertEquals(-1L, gate.currentOperation());
        assertEquals(-1L, gate.begin());
        assertFalse(gate.finishFirebaseMutation(first));
        assertFalse(gate.isFirebaseMutationPending());

        long second = gate.begin();
        assertTrue(second > first);
        assertTrue(gate.isCurrent(second));
    }

    @Test public void recreatedActivityCannotReattachInvalidatedPendingResult() {
        AuthOperationGate processGate = new AuthOperationGate();
        long oauth = processGate.begin();
        assertTrue(processGate.startFirebaseMutation(oauth));

        // Sign-out invalidates this process-wide operation before a recreated Activity resumes.
        processGate.invalidate();
        long operationSeenByRecreatedActivity = processGate.currentOperation();
        if (operationSeenByRecreatedActivity < 0L) {
            operationSeenByRecreatedActivity = processGate.begin();
        }
        assertEquals(-1L, operationSeenByRecreatedActivity);
        assertTrue(processGate.isFirebaseMutationPending());
        assertFalse(processGate.finishFirebaseMutation(oauth));

        long replacement = processGate.begin();
        assertTrue(replacement > oauth);
        assertTrue(processGate.isCurrent(replacement));
    }

    @Test public void staleCredentialCallbackCannotClearNewOperation() {
        AuthOperationGate gate = new AuthOperationGate();
        long stale = gate.begin();
        gate.invalidate(); // Cancellation may still deliver a late result.
        long current = gate.begin();

        assertFalse(gate.isCurrent(stale));
        assertFalse(gate.finishBeforeFirebaseMutation(stale));
        assertTrue(gate.isCurrent(current));
        assertTrue(gate.startFirebaseMutation(current));
        assertTrue(gate.finishFirebaseMutation(current));
    }

    @Test public void signOutDuringPickerReleasesSlotButRejectsOldResult() {
        AuthOperationGate gate = new AuthOperationGate();
        long old = gate.begin();
        gate.invalidate();

        long replacement = gate.begin();
        assertTrue(replacement > old);
        assertFalse(gate.finishBeforeFirebaseMutation(old));
        assertTrue(gate.isCurrent(replacement));
        assertTrue(gate.finishBeforeFirebaseMutation(replacement));
        assertFalse(gate.isCurrent(replacement));
    }

    @Test public void duplicateCallbacksCannotConsumeOrInvalidateNewOperation() {
        AuthOperationGate gate = new AuthOperationGate();
        long first = gate.begin();
        assertTrue(gate.startFirebaseMutation(first));
        assertTrue(gate.finishFirebaseMutation(first));
        assertFalse(gate.finishFirebaseMutation(first)); // duplicate completion

        long second = gate.begin();
        assertTrue(second > first);
        assertTrue(gate.startFirebaseMutation(second));
        assertFalse(gate.finishFirebaseMutation(first)); // delayed duplicate from prior task
        assertTrue(gate.isCurrent(second));
        assertTrue(gate.isFirebaseMutationPending());
        assertTrue(gate.finishFirebaseMutation(second));
    }

    @Test public void canceledFirebaseTaskReleasesOnlyItsCurrentOperationForRetry() {
        AuthOperationGate gate = new AuthOperationGate();
        long canceled = gate.begin();
        assertTrue(gate.startFirebaseMutation(canceled));

        // Gate handles task ownership, not success; a current canceled task is still consumed.
        assertTrue(gate.finishFirebaseMutation(canceled));
        assertFalse(gate.isFirebaseMutationPending());
        long retry = gate.begin();
        assertTrue(retry > canceled);
        assertTrue(gate.startFirebaseMutation(retry));

        // A late duplicate/canceled callback cannot authorize changes to the retry session.
        assertFalse(gate.finishFirebaseMutation(canceled));
        assertTrue(gate.isCurrent(retry));
        assertTrue(gate.isFirebaseMutationPending());
    }

    @Test public void duplicateSignInIsRejectedUntilFirebaseTaskCompletes() {
        AuthOperationGate gate = new AuthOperationGate();
        long operation = gate.begin();
        assertEquals(-1L, gate.begin());
        assertTrue(gate.startFirebaseMutation(operation));
        assertEquals(-1L, gate.begin());
        assertTrue(gate.finishFirebaseMutation(operation));
        assertTrue(gate.begin() > operation);
    }

    @Test public void staleCompletionKeepsBarrierUntilCallerSignsOut() {
        AuthOperationGate gate = new AuthOperationGate();
        long old = gate.begin();
        assertTrue(gate.startFirebaseMutation(old));
        gate.invalidate(); // explicit sign-out while Firebase's SDK task is still running

        assertEquals(AuthOperationGate.Completion.STALE, gate.completionFor(old));
        assertTrue(gate.isFirebaseMutationPending());
        assertEquals(-1L, gate.begin()); // cannot race stale SDK cleanup
        assertTrue(gate.releaseFirebaseMutation(old)); // caller signs out before this release
        assertEquals(AuthOperationGate.Completion.NOT_OWNED, gate.completionFor(old)); // duplicate ignored

        long replacement = gate.begin();
        assertTrue(replacement > old);
        assertTrue(gate.startFirebaseMutation(replacement));
    }

    @Test public void liveCompletionAlsoRemainsSerializedUntilValidationFinishes() {
        AuthOperationGate gate = new AuthOperationGate();
        long current = gate.begin();
        assertTrue(gate.startFirebaseMutation(current));

        assertEquals(AuthOperationGate.Completion.CURRENT, gate.completionFor(current));
        assertEquals(-1L, gate.begin());
        assertTrue(gate.releaseFirebaseMutation(current));
        assertEquals(AuthOperationGate.Completion.NOT_OWNED, gate.completionFor(current));
    }

}
