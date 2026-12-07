package ug.futubiz.bitacorner;

/** Keep the new feed inert until matching rules are emulator-tested and deployment is verified. */
final class PostsReleaseGate {
    // Deliberately false: candidate rules are not deployed or runtime-tested.
    static final boolean RULES_DEPLOYED_AND_TESTED = false;
    private PostsReleaseGate() { }
    static boolean isEnabled() { return RULES_DEPLOYED_AND_TESTED; }
}
