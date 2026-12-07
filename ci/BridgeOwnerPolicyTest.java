package ug.futubiz.bitacorner;

/** JVM-only regression tests; no Android/Firebase runtime is required. */
public final class BridgeOwnerPolicyTest {
    private static final class FakeSession implements BridgeOwnerPolicy.Session {
        String current = "uid-A";
        String approved = "uid-A";
        boolean pending;
        boolean trusted = true;
        @Override public String currentUid() { return current; }
        @Override public String approvedUid() { return approved; }
        @Override public boolean authMutationPending() { return pending; }
        @Override public boolean trustedPageActive() { return trusted; }
    }

    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        System.out.println("PASS: " + label);
    }

    public static void main(String[] args) {
        FakeSession session = new FakeSession();
        check(BridgeOwnerPolicy.isAuthorized(session, "uid-A"), "approved current owner on trusted stable page is permitted");
        check(!BridgeOwnerPolicy.isAuthorized(session, "uid-B"), "captured UID cannot differ from current owner");
        session.approved = "uid-B";
        check(!BridgeOwnerPolicy.isAuthorized(session, "uid-A"), "unapproved current account is denied");
        session.approved = "uid-A";
        session.pending = true;
        check(!BridgeOwnerPolicy.isAuthorized(session, "uid-A"), "all bridge operations denied during pending Firebase auth mutation");
        check(!BridgeOwnerPolicy.mayReportSignedOut(session), "pending auth mutation cannot masquerade as signed-out state");
        session.pending = false;
        session.trusted = false;
        check(!BridgeOwnerPolicy.isAuthorized(session, "uid-A"), "untrusted page cannot use owner bridge");
        session.trusted = true;
        session.current = null;
        check(!BridgeOwnerPolicy.isAuthorized(session, "uid-A"), "signed-out session cannot use owner bridge");
        check(BridgeOwnerPolicy.mayReportSignedOut(session), "stable trusted signed-out state may report sign-in requirement");
        session.current = "uid-A";
        session.approved = "uid-A";
        check(!BridgeOwnerPolicy.isAuthorized(session, ""), "empty captured UID is rejected");
    }
}
