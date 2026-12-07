package ug.futubiz.bitacorner;

/**
 * Fail-closed release switch. Leave disabled until the matching Firestore rules
 * have passed emulator authorization tests and have been independently verified
 * as deployed to the intended Firebase project.
 */
final class PrivateProfileReleaseGate {
    // Deliberately false: no profile document read or write is permitted by this build.
    static final boolean RULES_DEPLOYED_AND_TESTED = false;

    private PrivateProfileReleaseGate() { }

    static boolean isEnabled() {
        return RULES_DEPLOYED_AND_TESTED;
    }
}
