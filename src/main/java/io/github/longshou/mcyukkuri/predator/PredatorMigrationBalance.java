package io.github.longshou.mcyukkuri.predator;

import java.util.Locale;

/**
 * Pure prey-scarcity relocation rules for wild predators (zero Minecraft imports).
 * A hunter stays on its perch as long as the ground feeds it, never leaving right after a kill.
 */
final class PredatorMigrationBalance {
    /** After a real meal or kill, hold ground for half a game day so a hunter never leaves just because it hunted here. */
    static final long RECENT_MEAL_COOLDOWN = 12000;
    /** Minimum horizontal jump between an abandoned perch and its replacement (flying is short). */
    static final double MIN_SHIFT = 28.0, MAX_SHIFT = 96.0;

    record Inputs(
            double hungryNights,
            int emptyFlights,
            long ticksSinceMeal,
            boolean hasNestling,
            boolean hasFledgling,
            boolean winter,
            int boldness,
            int intelligence,
            int attachment,
            double nutrition,
            double energy,
            double healthRatio
    ) {}

    record Score(double push, double hold, double threshold, double total, boolean leave, String blockedReason) {
        String text() {
            return String.format(Locale.ROOT, "total %.2f/%.2f (push %.2f hold %.2f)%s",
                    total, threshold, push, hold, blockedReason.isEmpty() ? "" : " blocked=" + blockedReason);
        }
    }

    static Score evaluate(Inputs in) {
        int bold = Math.clamp(in.boldness(), 0, 100);
        int intel = Math.clamp(in.intelligence(), 0, 100);
        int attach = Math.clamp(in.attachment(), 0, 100);
        double cleverNorm = intel / 100.0;
        double attachNorm = attach / 100.0;

        String blocked = "";
        if (in.ticksSinceMeal() < RECENT_MEAL_COOLDOWN) blocked = "recent_meal";
        else if (in.hasNestling()) blocked = "nestling";
        else if (in.nutrition() < 10.0 || in.energy() < 20.0 || in.healthRatio() < 0.25) blocked = "too_weak";

        double emptyPush = Math.min(0.75, Math.max(0, in.emptyFlights()) * (0.18 + 0.06 * cleverNorm));
        double nightPush = Math.min(0.75, Math.max(0.0, in.hungryNights()) * 0.45);
        double faminePush = in.ticksSinceMeal() > 24000
                ? Math.min(0.50, (in.ticksSinceMeal() - 24000) / 48000.0) : 0.0;
        double push = emptyPush + nightPush + faminePush;

        double hold = (in.hasNestling() ? 0.55 : 0.0)
                + (in.hasFledgling() ? 0.10 : 0.0)
                + (in.winter() ? 0.25 : 0.0)
                + 0.08 + 0.16 * attachNorm;

        double threshold = Math.clamp(1.0 - (bold - 50) / 250.0 - (intel - 50) / 500.0 + (attach - 50) / 400.0, 0.65, 1.45);
        double total = Math.max(0.0, push - hold);
        boolean leave = blocked.isEmpty() && total >= threshold;
        return new Score(push, hold, threshold, total, leave, blocked);
    }

    /**
     * Score a candidate perch by prey actually spotted near it, cover, distance from old perch, foreign territory,
     * armed defenders, and awake-crowd exposure right beneath the perch (ambush edges outscore dense watching crowds).
     */
    static double perchScore(int preyCount, double nearestPreyDist, double fromOldDist, boolean covered,
                             boolean foreignTerritory, int armedDefenders, int nearAwakePrey, int boldness) {
        if (preyCount <= 0 || foreignTerritory || fromOldDist < MIN_SHIFT) return Double.NEGATIVE_INFINITY;
        double prey = Math.min(60.0, preyCount * 18.0);
        double timidity = 1.0 - Math.clamp(boldness, 0, 100) / 100.0;
        double defenderRisk = Math.max(0, armedDefenders) * 40.0;
        double crowdExcess = Math.max(0, nearAwakePrey - 2);
        double exposureRisk = crowdExcess * (8.0 + 10.0 * timidity);
        double distTerm = nearAwakePrey >= 3 && nearestPreyDist < 10.0
                ? -(10.0 - Math.max(0.0, nearestPreyDist)) * 1.5
                : -0.5 * Math.min(32.0, Math.max(0.0, nearestPreyDist));
        double cover = covered ? 10.0 : 0.0;
        double move = fromOldDist <= MAX_SHIFT ? 5.0 : -0.5 * (fromOldDist - MAX_SHIFT);
        return prey + distTerm + cover + move - defenderRisk - exposureRisk;
    }

    /** Whether a follower keeps its pending target (only arrival, timeout, dead leader, or abandoned leader clears it). */
    static boolean keepFollow(boolean hasFollow, boolean arrived, boolean timedOut,
                              boolean leaderLoaded, boolean leaderAlive, boolean leaderMatchesTarget) {
        if (!hasFollow || arrived || timedOut) return false;
        if (!leaderLoaded) return true;
        return leaderAlive && leaderMatchesTarget;
    }

    private PredatorMigrationBalance() {}
}
