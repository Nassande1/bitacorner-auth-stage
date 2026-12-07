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
        assertEquals(-1L, gate.begin());
        assertFalse(gate.finishFirebaseMutation(first));
        assertFalse(gate.isFirebaseMutationPending());

        long second = gate.begin();
        assertTrue(second > first);
        assertTrue(gate.isCurrent(second));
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

    @Test public void duplicateSignInIsRejectedUntilFirebaseTaskCompletes() {
        AuthOperationGate gate = new AuthOperationGate();
        long operation = gate.begin();
        assertEquals(-1L, gate.begin());
        assertTrue(gate.startFirebaseMutation(operation));
        assertEquals(-1L, gate.begin());
        assertTrue(gate.finishFirebaseMutation(operation));
        assertTrue(gate.begin() > operation);
    }
}
