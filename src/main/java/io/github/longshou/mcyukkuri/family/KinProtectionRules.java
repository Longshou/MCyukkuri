package io.github.longshou.mcyukkuri.family;

/**
 * Pure occlusion and pose/face rules for {@link KinProtection}.
 * {@code GlassSight.glassBetween == null} holds for both clear air and opaque solid walls, so clear sight is checked separately.
 */
final class KinProtectionRules {
    enum Response { SHIELD, PRESS, TURN_AWAY, FREEZE }

    static Response pick(boolean guardWins, boolean selfishWins, boolean hasGlass, boolean clearAir) {
        if (guardWins) return hasGlass ? Response.PRESS : clearAir ? Response.SHIELD : Response.FREEZE;
        return selfishWins ? Response.TURN_AWAY : Response.FREEZE;
    }

    static boolean guarding(Response response) { return response == Response.SHIELD || response == Response.PRESS; }

    static String faceFor(Response response, boolean puffed) {
        return guarding(response) ? (puffed ? "puff_open" : "guard_tremble")
                : response == Response.FREEZE ? "horrified" : "pursed";
    }

    static boolean braces(Response response) { return response == Response.FREEZE; }

    private KinProtectionRules() {}
}
