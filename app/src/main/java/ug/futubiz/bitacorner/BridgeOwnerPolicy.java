package ug.futubiz.bitacorner;

/** Small fail-closed predicate shared by Firebase bridges and JVM regression tests. */
final class BridgeOwnerPolicy {
    interface Session {
        String currentUid();
        String approvedUid();
        boolean authMutationPending();
        boolean trustedPageActive();
    }

    private BridgeOwnerPolicy() { }

    static boolean isAuthorized(Session session, String capturedUid) {
        if (session == null || capturedUid == null || capturedUid.isEmpty()) return false;
        if (session.authMutationPending() || !session.trustedPageActive()) return false;
        String current = session.currentUid();
        String approved = session.approvedUid();
        return capturedUid.equals(current) && capturedUid.equals(approved);
    }

    static boolean mayReportSignedOut(Session session) {
        return session != null && !session.authMutationPending() && session.trustedPageActive()
                && (session.currentUid() == null || session.currentUid().isEmpty());
    }
}
