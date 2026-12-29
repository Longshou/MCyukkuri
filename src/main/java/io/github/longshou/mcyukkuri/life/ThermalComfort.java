package io.github.longshou.mcyukkuri.life;

/** Temperature is measured in biome-temperature units. One unit of deficit gives the age's full reference rate. */
public final class ThermalComfort {
    static final int HEAT_RADIUS = 4, HEAT_HEIGHT = 2;
    /** Guards biome-temperature arithmetic against IEEE-754 rounding (e.g. 0.0 - 0.8 + 1.0 = 0.19999999999999996). */
    public static final double EPS = 1e-6;
    private static final double REFUGE_GAIN = .15;

    private ThermalComfort() {}

    static boolean isFreezing(double felt, double freezeLimit) {
        return felt <= freezeLimit + EPS;
    }

    static boolean isCold(double felt, double coldLimit, double freezeLimit) {
        return felt + EPS < coldLimit || isFreezing(felt, freezeLimit);
    }

    static double exposureRate(double felt, double coldLimit, double ageRate) {
        double deficit = coldLimit - felt;
        if (Math.abs(deficit) <= EPS) return 0;
        return deficit > 0 ? ageRate * deficit : Math.max(-2, 2 * deficit);
    }

    /** True when a chilled body is shivering or in freezing cold, so a baby must not stay tethered to a cold uncovered home. */
    static boolean urgentCold(double felt, double freezeLimit, double exposure, double stiffens, double shiverFrom) {
        return isFreezing(felt, freezeLimit) || exposure >= shiverFrom * stiffens;
    }

    /** Avoids lying flat in open snow sun when already urgently cold and the sunlit spot stays freezing. */
    static boolean sunBaskAllowed(boolean urgentCold, double targetFelt, double freezeLimit) {
        return !urgentCold || !isFreezing(targetFelt, freezeLimit);
    }

    /** True when remaining cold margin no longer comfortably covers walking back to warmth (plus settle buffer). */
    static boolean mustReturnForWarmth(double felt, double coldLimit, double freezeLimit, double exposure,
                                       double stiffens, double ageRate, double distance) {
        if (!isCold(felt, coldLimit, freezeLimit) || stiffens <= 0) return false;
        double share = exposure / stiffens;
        if (share >= 0.85 || (isFreezing(felt, freezeLimit) && share >= 0.55)) return true;
        double rate = Math.max(0.05, exposureRate(felt, coldLimit, ageRate));
        double ticksLeft = Math.max(0.0, stiffens - exposure) / rate;
        double neededTicks = Math.max(300.0, Math.max(0.0, distance) * 35.0 + 200.0);
        return ticksLeft <= neededTicks;
    }

    /** Estimated ticks until cold exposure stiffens this body (mild non-freezing chill is far less urgent). */
    static double coldTicksLeft(double felt, double coldLimit, double freezeLimit, double exposure,
                                double stiffens, double ageRate) {
        if (!isCold(felt, coldLimit, freezeLimit) || stiffens <= 0) return Double.POSITIVE_INFINITY;
        double rate = Math.max(0.05, exposureRate(felt, coldLimit, ageRate));
        double toStiffen = Math.max(0.0, stiffens - exposure) / rate;
        return isFreezing(felt, freezeLimit) ? toStiffen : toStiffen * 2.5 + 1200.0;
    }

    /** Estimated ticks until starvation kills this body from current nutrition and health. */
    static double starveTicksLeft(float nutrition, float health, double demand, int hungerInterval) {
        double interval = Math.max(20, hungerInterval);
        double burnPerCycle = Math.max(0.06, 2.0 * Math.max(0.06, demand));
        double burnTicks = Math.max(0.0, nutrition) / burnPerCycle * interval;
        double hpTicks = Math.max(0.0, health) * Math.max(1200.0, interval * 5.0);
        return burnTicks + hpTicks;
    }

    /** True only when freezing exposure is genuinely close to stiffening the body. */
    static boolean reallyDangerousCold(double felt, double coldLimit, double freezeLimit, double exposure,
                                       double stiffens, double ageRate) {
        if (!isFreezing(felt, freezeLimit) || stiffens <= 0) return false;
        double share = exposure / stiffens;
        return share >= 0.80 || coldTicksLeft(felt, coldLimit, freezeLimit, exposure, stiffens, ageRate) <= 500.0;
    }

    /** Compares cold exposure margin against starvation margin and lets an active food trip finish unless cold is dangerous. */
    static boolean coldUrgentAgainstHunger(double felt, double coldLimit, double freezeLimit, double exposure,
                                           double stiffens, double ageRate, double distance,
                                           float nutrition, float health, double demand, int hungerInterval,
                                           boolean foodTripActive) {
        if (!isCold(felt, coldLimit, freezeLimit)) return false;
        boolean dangerous = reallyDangerousCold(felt, coldLimit, freezeLimit, exposure, stiffens, ageRate);
        if (dangerous) return true;
        if (foodTripActive) return false;
        boolean mustReturn = mustReturnForWarmth(felt, coldLimit, freezeLimit, exposure, stiffens, ageRate, distance);
        if (!mustReturn) return false;
        if (nutrition < HungerDrive.STARVING) {
            return isFreezing(felt, freezeLimit)
                    && coldTicksLeft(felt, coldLimit, freezeLimit, exposure, stiffens, ageRate)
                    < starveTicksLeft(nutrition, health, demand, hungerInterval);
        }
        return true;
    }

    /**
     * On a march, going on is itself a way out of the cold when the destination (or warmer ground) is nearer in time
     * than turning back to a reachable refuge and still fits inside the remaining cold margin.
     */
    static boolean marchBeatsRefuge(double ticksToStiffen, double distToGoal, double distToRefuge,
                                    double hereAmbient, double goalAmbient, boolean hasReachableRefuge) {
        if (!Double.isFinite(distToGoal) || distToGoal < 0.0 || ticksToStiffen <= 0.0) return false;
        double goalTicks = Math.max(0.0, distToGoal) * 25.0 + 120.0;
        if (goalTicks > ticksToStiffen) return false;
        if (!hasReachableRefuge || !Double.isFinite(distToRefuge)) return true;
        double refugeTicks = Math.max(0.0, distToRefuge) * 25.0 + 200.0;
        if (goalAmbient >= hereAmbient + 0.15 && goalTicks <= refugeTicks) return true;
        return distToGoal <= Math.min(18.0, distToRefuge + 4.0);
    }

    /** Scores warmth refuges linearly by distance so a far insulated burrow beats a nearby freezing sunbeam. */
    static double refugeScore(double dist, double hereFelt, double targetFelt, double coldLimit, double freezeLimit,
                              boolean insulated, boolean hasHeat, boolean sunBask) {
        double score = Math.max(0.0, dist) * 0.35 - 12.0 * (targetFelt - hereFelt);
        if (!isCold(targetFelt, coldLimit, freezeLimit)) score -= 18.0;
        else if (!isFreezing(targetFelt, freezeLimit)) score -= 10.0;
        if (insulated) score -= 5.0;
        if (hasHeat) score -= 4.0;
        if (sunBask && isFreezing(targetFelt, freezeLimit)) score += 30.0;
        return score;
    }

    /** Continuous pull of thermal refuge: low at full margin so hungry foraging finishes, rising steeply past 0.25 to beat errands and corpse smell. */
    static double warmthDesire(boolean unsafeSleep, boolean cold, boolean freezing, double exposureShare, boolean mustReturn) {
        return warmthDesire(unsafeSleep, cold, freezing, exposureShare, mustReturn, false);
    }

    static double warmthDesire(boolean unsafeSleep, boolean cold, boolean freezing, double exposureShare,
                               boolean mustReturn, boolean foodFirst) {
        if (!unsafeSleep) return 42;
        if (!cold) return 78;
        double s = Math.clamp(exposureShare, 0, 1);
        if (foodFirst) return Math.min(28.0, 16.0 + 16.0 * s);
        if (!mustReturn && s < 0.25) return 20.0 + 120.0 * s; // 20..50 on ordinary tier
        if (!mustReturn && !freezing && s < 0.80) return 20.0 + 40.0 * s; // mild chill stays ordinary
        double urgent = 64.0 + 31.0 * Math.clamp((s - 0.25) / 0.50, 0, 1) + (mustReturn ? 12.0 : 0.0) + (freezing ? 4.0 : 0.0);
        return Math.clamp(urgent, 64.0, 95.0);
    }

    /** Hungry bodies still seek urgent warmth instead of freezing on long errands; only food held in the mouth pauses warmth when starving. */
    static boolean warmthAvailable(float nutrition, boolean urgentCold, boolean mouthFoodReady) {
        if (!urgentCold) return nutrition >= 30;
        return nutrition >= 12 || !mouthFoodReady;
    }

    static boolean warmerRefuge(double here, double there, double hotLimit) {
        return there >= here + REFUGE_GAIN && there < hotLimit;
    }

    /** Whether a refuge candidate meets a caller's real-heat/nest/sun requirement when seeking warmth. */
    static boolean refugeAllowed(boolean requireHeatOrNest, boolean seekingWarmth, double warmth, boolean insulated, boolean sun) {
        return !requireHeatOrNest || !seekingWarmth || warmth > 0 || insulated || sun;
    }

    static double radiantWarmth(double strength, double distanceSquared, int height, int verticalReach) {
        if (distanceSquared > HEAT_RADIUS * HEAT_RADIUS || Math.abs(height) > verticalReach) return 0;
        return strength * (1 - Math.sqrt(distanceSquared) / 6);
    }

    static double preferredFireDistance(double boldness, double width, double deficit, boolean remembersBurn,
                                        boolean shieldingChild, boolean withParent) {
        // Keep a block between the family rings. A remembered burn adds room; deep cold pulls inward at most a fifth of a block.
        double preferred = shieldingChild ? 3 : withParent ? 2 : 3 - (3 * boldness + Math.min(1, width)) / 4;
        return Math.max(remembersBurn ? 3 : 2, preferred + (remembersBurn ? .6 : 0) - .2 * Math.min(1, deficit));
    }
}
