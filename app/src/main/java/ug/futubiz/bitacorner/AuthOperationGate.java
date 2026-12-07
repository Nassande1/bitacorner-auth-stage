package ug.futubiz.bitacorner;

/** Serializes sign-in work and invalidates callbacks after sign-out or Activity destruction. */
final class AuthOperationGate {
    enum Completion { CURRENT, STALE, NOT_OWNED }

    private long generation;
    private boolean active;
    private boolean firebaseMutationPending;
    private long firebaseMutationOperation = -1L;

    synchronized long begin() {
        // A stale Firebase Task remains a barrier until its SDK session is reconciled.
        if (active || firebaseMutationPending) return -1L;
        active = true;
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
        firebaseMutationOperation = operation;
        return true;
    }

    /** Classifies an owned completion without releasing the barrier yet. */
    synchronized Completion completionFor(long operation) {
        if (!firebaseMutationPending || operation != firebaseMutationOperation) return Completion.NOT_OWNED;
        return active && operation == generation ? Completion.CURRENT : Completion.STALE;
    }

    /** Release only after the caller has reconciled Firebase's possibly-mutated session. */
    synchronized boolean releaseFirebaseMutation(long operation) {
        if (!firebaseMutationPending || operation != firebaseMutationOperation) return false;
        firebaseMutationPending = false;
        firebaseMutationOperation = -1L;
        active = false;
        return true;
    }

    /**
     * Consumes exactly one Firebase completion and tells the caller whether it is
     * authorized, stale-but-owned, or merely a duplicate/unowned callback.
     */
    synchronized Completion consumeFirebaseMutation(long operation) {
        Completion completion = completionFor(operation);
        if (completion != Completion.NOT_OWNED) releaseFirebaseMutation(operation);
        return completion;
    }

    /** Compatibility helper for callers that only need an authorization boolean. */
    synchronized boolean finishFirebaseMutation(long operation) {
        return consumeFirebaseMutation(operation) == Completion.CURRENT;
    }

    /** Releases a credential-picker operation if current; stale callbacks cannot affect a newer one. */
    synchronized boolean finishBeforeFirebaseMutation(long operation) {
        if (firebaseMutationPending || !active || operation != generation) return false;
        active = false;
        return true;
    }

    /** Invalidates callbacks immediately; an in-flight Firebase mutation remains a barrier only. */
    synchronized void invalidate() {
        generation++;
        active = false;
    }

    synchronized boolean isFirebaseMutationPending() {
        return firebaseMutationPending;
    }
}
