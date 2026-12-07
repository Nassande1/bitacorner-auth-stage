package ug.futubiz.bitacorner;

/** Serializes sign-in work and invalidates callbacks after sign-out or Activity destruction. */
final class AuthOperationGate {
    private long generation;
    private boolean active;
    private boolean firebaseMutationPending;

    synchronized long begin() {
        if (active) return -1L;
        active = true;
        firebaseMutationPending = false;
        return ++generation;
    }

    synchronized boolean isCurrent(long operation) {
        return active && operation == generation;
    }

    /** Existing operation id lets a recreated Activity reattach to Firebase's pending OAuth task. */
    synchronized long currentOperation() {
        return active ? generation : -1L;
    }

    synchronized boolean startFirebaseMutation(long operation) {
        if (!active || operation != generation || firebaseMutationPending) return false;
        firebaseMutationPending = true;
        return true;
    }

    /** Returns true only when the Firebase result still belongs to the current sign-in. */
    synchronized boolean finishFirebaseMutation(long operation) {
        if (!firebaseMutationPending) return false;
        firebaseMutationPending = false;
        boolean current = active && operation == generation;
        active = false;
        return current;
    }

    /** Releases a credential-picker operation if current; stale callbacks cannot affect a newer one. */
    synchronized boolean finishBeforeFirebaseMutation(long operation) {
        if (firebaseMutationPending || !active || operation != generation) return false;
        active = false;
        return true;
    }

    /** Invalidates callbacks. A Firebase mutation remains a barrier until its completion is handled. */
    synchronized void invalidate() {
        generation++;
        if (!firebaseMutationPending) active = false;
    }

    synchronized boolean isFirebaseMutationPending() {
        return firebaseMutationPending;
    }
}
