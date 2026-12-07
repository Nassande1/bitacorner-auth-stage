package ug.futubiz.bitacorner;

final class AuthRaceGateSmoke {
    public static void main(String[] args) {
        AuthOperationGate gate = new AuthOperationGate();
        long old = gate.begin();
        check(gate.startFirebaseMutation(old), "start old task");
        gate.invalidate();
        check(gate.completionFor(old) == AuthOperationGate.Completion.STALE, "stale classification");
        check(gate.begin() < 0, "barrier blocks replacement");
        check(gate.releaseFirebaseMutation(old), "release after cleanup");
        check(gate.completionFor(old) == AuthOperationGate.Completion.NOT_OWNED, "duplicate ignored");
        long replacement = gate.begin();
        check(replacement > old, "replacement generation");
        check(AuthResumePolicy.decide(true, true) == AuthResumePolicy.PendingDisposition.RESUME_AUTHORIZED,
                "authorized process resume");
        check(AuthResumePolicy.decide(true, false) == AuthResumePolicy.PendingDisposition.DRAIN_AND_DISCARD,
                "unauthorized process resume discarded");
        check(AuthResumePolicy.decide(false, true) == AuthResumePolicy.PendingDisposition.NONE,
                "marker alone does not authorize absent task");
        System.out.println("PASS: stale barrier, duplicate rejection, and process-resume policy");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
