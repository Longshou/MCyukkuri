package io.github.longshou.mcyukkuri.life;

/** Temperature is measured in biome-temperature units. One unit of deficit gives the age's full reference rate. */
public final class ThermalComfort {
    static final int HEAT_RADIUS = 4, HEAT_HEIGHT = 2;
    /** Ticks a living heater must stand still before scoring equally with a standing fire or cover. */
    static final int HEATER_STILL_TICKS = 600;
    /** Score penalty applied to a living heater that just walked, falling linearly to 0 as it stands still. */
    static final double MOVING_HEATER_PENALTY = 18.0;
    /** Guards biome-temperature arithmetic against IEEE-754 rounding (e.g. 0.0 - 0.8 + 1.0 = 0.19999999999999996). */
    public static final double EPS = 1e-6;
    /** Estimated walk time in snow/open terrain (ticks per block, matching logged snow trips ~31.5 t/b) and bite/eat time. */
    public static final double TICKS_PER_BLOCK = 35.0;
    public static final double EAT_TICKS = 100.0;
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

    static double walkTicks(double distance) {
        return Math.max(0.0, distance) * TICKS_PER_BLOCK;
    }

    /** Caution margin before stiffening (ticks), shifted by boldness and self-control: bold cuts closer, cautious turns sooner. */
    public static double characterMargin(int boldness, int selfControl) {
        double caution = 0.5 * (1.0 - Math.clamp(boldness, 0, 100) / 100.0)
                + 0.5 * (Math.clamp(selfControl, 0, 100) / 100.0);
        return 160.0 + 240.0 * caution;
    }

    /** Ticks left until accumulated exposure reaches stiffening under the colder of {@code feltHere} and {@code feltOnWay}. */
    public static double timeToStiffen(double feltHere, double feltOnWay, double coldLimit, double exposure,
                                       double stiffens, double ageRate) {
        double worstFelt = Math.min(feltHere, feltOnWay);
        double rate = exposureRate(worstFelt, coldLimit, ageRate);
        if (rate <= 0.0 || stiffens <= 0.0) return Double.POSITIVE_INFINITY;
        return Math.max(0.0, stiffens - exposure) / Math.max(0.05, rate);
    }

    /** Estimated ticks until starvation kills this body from current nutrition and health. */
    public static double starveTicksLeft(float nutrition, float health, double demand, int hungerInterval) {
        double interval = Math.max(20, hungerInterval);
        double burnPerCycle = Math.max(0.06, 2.0 * Math.max(0.06, demand));
        double burnTicks = Math.max(0.0, nutrition) / burnPerCycle * interval;
        double hpTicks = Math.max(0.0, health) * Math.max(1200.0, interval * 5.0);
        return burnTicks + hpTicks;
    }

    /** True when outbound + eat + return + margin fits before stiffening, or starvation kills even sooner than the cold. */
    static boolean tripFits(double coldTicksLeft, double distOut, double distBack, double eatTicks,
                            double margin, double starveTicksLeft) {
        if (!Double.isFinite(coldTicksLeft)) return true;
        double tripTicks = walkTicks(distOut) + Math.max(0.0, eatTicks) + walkTicks(distBack) + Math.max(0.0, margin);
        if (coldTicksLeft >= tripTicks) return true;
        return starveTicksLeft < coldTicksLeft;
    }

    /** True when remaining time to stiffen only just covers returning to warmth plus margin, and cold kills before starvation. */
    static boolean mustBreakOffForWarmth(double coldTicksLeft, double distBack, double margin,
                                         double starveTicksLeft) {
        if (!Double.isFinite(coldTicksLeft)) return false;
        double returnTicks = walkTicks(distBack) + Math.max(0.0, margin);
        return coldTicksLeft <= returnTicks && coldTicksLeft < starveTicksLeft;
    }

    /**
     * On a march, going on is itself a way out of the cold when the destination (or warmer ground) is nearer in time
     * than turning back to a reachable refuge and still fits inside the remaining cold margin.
     */
    static boolean marchBeatsRefuge(double ticksToStiffen, double distToGoal, double distToRefuge,
                                    double hereAmbient, double goalAmbient, boolean hasReachableRefuge,
                                    double margin) {
        if (!Double.isFinite(distToGoal) || distToGoal < 0.0 || ticksToStiffen <= 0.0) return false;
        double goalTicks = walkTicks(distToGoal) + Math.max(0.0, margin);
        if (goalTicks > ticksToStiffen) return false;
        if (!hasReachableRefuge || !Double.isFinite(distToRefuge)) return true;
        double refugeTicks = walkTicks(distToRefuge) + Math.max(0.0, margin);
        if (goalAmbient >= hereAmbient + 0.15 && goalTicks <= refugeTicks) return true;
        return distToGoal <= Math.min(18.0, distToRefuge + 4.0);
    }

    /** Scores warmth refuges linearly by distance so a far insulated burrow beats a nearby freezing sunbeam. */
    static double refugeScore(double dist, double hereFelt, double targetFelt, double coldLimit, double freezeLimit,
                              boolean insulated, boolean hasHeat, boolean sunBask) {
        return refugeScore(dist, hereFelt, targetFelt, coldLimit, freezeLimit, insulated, hasHeat, sunBask, 0.0);
    }

    /** Same as {@link #refugeScore(double, double, double, double, double, boolean, boolean, boolean)} plus any moving-heater penalty. */
    static double refugeScore(double dist, double hereFelt, double targetFelt, double coldLimit, double freezeLimit,
                              boolean insulated, boolean hasHeat, boolean sunBask, double movingPenalty) {
        double score = Math.max(0.0, dist) * 0.35 - 12.0 * (targetFelt - hereFelt);
        if (!isCold(targetFelt, coldLimit, freezeLimit)) score -= 18.0;
        else if (!isFreezing(targetFelt, freezeLimit)) score -= 10.0;
        if (insulated) score -= 5.0;
        if (hasHeat) score -= 4.0;
        if (sunBask && isFreezing(targetFelt, freezeLimit)) score += 30.0;
        return score + Math.max(0.0, movingPenalty);
    }

    /** Penalty for picking a walking living heater over a standing fire or cover, ramping from {@link #MOVING_HEATER_PENALTY} down to 0. */
    static double movingHeaterPenalty(int stillTicks) {
        return MOVING_HEATER_PENALTY * (1.0 - Math.clamp(stillTicks / (double) HEATER_STILL_TICKS, 0.0, 1.0));
    }

    /** Continuous pull of thermal refuge: low at full margin so hungry foraging finishes, rising steeply past 0.25 and holding while recovering. */
    static double warmthDesire(boolean unsafeSleep, boolean cold, boolean freezing, double exposureShare, boolean mustReturn) {
        return warmthDesire(unsafeSleep, cold, freezing, exposureShare, mustReturn, false, false);
    }

    static double warmthDesire(boolean unsafeSleep, boolean cold, boolean freezing, double exposureShare,
                               boolean mustReturn, boolean foodFirst) {
        return warmthDesire(unsafeSleep, cold, freezing, exposureShare, mustReturn, foodFirst, false);
    }

    static double warmthDesire(boolean unsafeSleep, boolean cold, boolean freezing, double exposureShare,
                               boolean mustReturn, boolean foodFirst, boolean recovering) {
        return warmthDesire(unsafeSleep, cold, freezing, exposureShare, mustReturn, foodFirst, recovering, 0);
    }

    /** {@code caution} 0..1: a cautious temper treats freezing as urgent from almost the first chill, a bold one a quarter of the way in. */
    static double warmthDesire(boolean unsafeSleep, boolean cold, boolean freezing, double exposureShare,
                               boolean mustReturn, boolean foodFirst, boolean recovering, double caution) {
        double s = Math.clamp(exposureShare, 0, 1);
        if (recovering) return Math.clamp(86.0 + 9.0 * Math.clamp((s - 0.25) / 0.50, 0, 1), 86.0, 95.0);
        if (!unsafeSleep) return 42;
        if (!cold) return 78;
        if (foodFirst) return Math.min(28.0, 16.0 + 16.0 * s);
        double early = freezing ? 0.25 - 0.2 * Math.clamp(caution, 0, 1) : 0.25;
        if (!mustReturn && s < early) return 20.0 + 120.0 * s; // 20..50 on ordinary tier
        if (!mustReturn && !freezing) return 20.0 + 40.0 * s; // mild chill stays ordinary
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

    /** True when felt temperature is still below the cold line, so accumulated exposure keeps rising instead of warming. */
    static boolean stillChilling(double felt, double coldLimit) {
        return exposureRate(felt, coldLimit, 1.0) > 0.0;
    }

    /** True when a lost, occupied, or non-warming target should trigger an immediate replan instead of dropping the warmth drive. */
    static boolean replansAfterLoss(String gate, boolean seekingWarmth, boolean comfortable,
                                    boolean urgentWarmth, boolean waterPriority) {
        return ("lost_refuge".equals(gate) || "occupied_stand".equals(gate) || "not_warming".equals(gate))
                && seekingWarmth && !comfortable && (urgentWarmth || !waterPriority);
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
