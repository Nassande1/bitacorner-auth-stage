package ug.futubiz.bitacorner;

/** Fail-closed decision for Firebase's process-restored pending OAuth task. */
final class AuthResumePolicy {
    enum PendingDisposition { NONE, RESUME_AUTHORIZED, DRAIN_AND_DISCARD }

    private AuthResumePolicy() { }

    static PendingDisposition decide(boolean hasPendingTask, boolean durableUserIntent) {
        if (!hasPendingTask) return PendingDisposition.NONE;
        return durableUserIntent ? PendingDisposition.RESUME_AUTHORIZED : PendingDisposition.DRAIN_AND_DISCARD;
    }
}
