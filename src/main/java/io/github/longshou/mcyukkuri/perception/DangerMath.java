package io.github.longshou.mcyukkuri.perception;

/**
 * Pure formulas for one body's lasting sense of danger: how strongly a blow, witnessed harm, death,
 * predator sighting or intrusion registers, how slowly it fades (clever forget late, bold recover
 * sooner), how long the body hides and peeps out, when a home is evacuated, and how far a dangerous
 * place is avoided. Zero Minecraft imports so every curve is unit-tested directly.
 */
public final class DangerMath {
    public enum SourceKind { HUMAN, PREDATOR, PEER, POINT }

    public enum WitnessKind { HURT, FORCED }

    public enum HideStep { QUIET, PEEP, STEP_OUT }

    public static final int MAX_ACTORS = 8;
    public static final int MAX_PLACES = 4;
    /** Household and settlement ground radii (blocks) for stranger detection and home-harm scoring. */
    public static final double HOME_GROUND_RADIUS = 8.0;
    public static final double SETTLEMENT_GROUND_RADIUS = 16.0;
    /** Minimum separation (blocks) an evacuated household tries to reach from an attacked home. */
    public static final double EVACUATE_DISTANCE = 28.0;
    /** Minimum safe distance (blocks) for a player laying down food to ease distrust. */
    public static final double SAFE_FOOD_DISTANCE = 5.0;
    /** Minimum offense strength that still counts as remembered harm (no smile, guarded hand). */
    public static final float ACTIVE_FLOOR = 0.08f;
    /** Offense strength at which hand-feeding is refused outright unless starving. */
    public static final float HAND_REFUSE_FLOOR = 0.25f;
    /** Minimum ticks a body hides after real harm (never four seconds). */
    public static final int MIN_HARM_HIDE = 240;

    private static final long ONE_DAY = 24_000L;

    private DangerMath() {}

    public static double ramp(double value, double low, double high) {
        if (high <= low) return value >= high ? 1.0 : 0.0;
        return Math.clamp((value - low) / (high - low), 0.0, 1.0);
    }

    /** Higher intelligence remembers longer; higher boldness recovers sooner. */
    public static double retentionScale(int intelligence, int boldness) {
        double clever = 0.75 + 0.65 * Math.clamp(intelligence, 0, 100) / 100.0;
        double nerve = 1.30 - 0.60 * Math.clamp(boldness, 0, 100) / 100.0;
        return clever * nerve;
    }

    /** Lasting memory span (ticks) from cause, repeat count, death witness, and temperament. */
    public static long fadeTicks(SourceKind kind, int blows, boolean lethal, boolean heardOnly,
                                 int intelligence, int boldness) {
        double base;
        if (lethal) {
            base = 36_000.0;
        } else if (kind == SourceKind.PEER) {
            if (blows <= 0) base = 400.0;
            else if (blows == 1) base = 900.0;
            else if (blows == 2) base = 2_400.0;
            else base = Math.min(ONE_DAY, 2_400.0 + (blows - 2) * 3_600.0);
        } else {
            if (blows <= 0) base = 1_200.0;
            else if (blows == 1) base = 3_600.0;
            else if (blows == 2) base = 8_400.0;
            else base = Math.min(ONE_DAY * 2.0, 8_400.0 + (blows - 2) * 9_600.0);
        }
        if (heardOnly && !lethal) base *= 0.65;
        return Math.max(200L, Math.round(base * retentionScale(intelligence, boldness)));
    }

    /** Remaining danger strength after {@code sinceTicks}, decaying smoothly to 0 at {@code fadeTicks}. */
    public static float remaining(float peak, long sinceTicks, long fadeTicks) {
        if (peak <= 0f || fadeTicks <= 0L) return 0f;
        long age = Math.max(0L, sinceTicks);
        if (age >= fadeTicks) return 0f;
        return (float) (peak * (1.0 - (double) age / fadeTicks));
    }

    /** Strength added by a single harm event, scaled by relationship to the victim and injury loss. */
    public static float harmGain(float loss, String victimKind, boolean lethal) {
        double base = switch (victimKind == null ? "" : victimKind) {
            case "struck_me" -> 0.90;
            case "struck_kin", "killed_kin" -> 0.72;
            case "struck_friend" -> 0.55;
            case "struck_known" -> 0.42;
            case "struck_peer" -> 0.26;
            case "predator" -> 0.70;
            default -> 0.35;
        };
        double lossScale = lethal ? 1.15 : 0.52 + 0.58 * ramp(loss, 0.25, 1.5);
        return (float) Math.clamp(base * lossScale, 0.15, 1.0);
    }

    /** Accumulates a new event onto the already-decayed level without letting weak reports erase hard blows. */
    public static float grow(float decayedCurrent, float gain) {
        return (float) Math.clamp(Math.max(decayedCurrent, 0f) + Math.max(gain, 0f) * (1.0 - 0.35 * Math.clamp(decayedCurrent, 0f, 1f)), 0.0, 1.0);
    }

    /** Severity rank so a stranger witness never overwrites a direct self or kin injury from the same actor. */
    public static int harmRank(String kind) {
        return switch (kind == null ? "" : kind) {
            case "killed_kin" -> 6;
            case "struck_me" -> 5;
            case "struck_kin" -> 4;
            case "struck_friend" -> 3;
            case "struck_known" -> 2;
            case "struck_peer" -> 1;
            case "predator" -> 1;
            default -> 0;
        };
    }

    /** How long after the last harm or sighting the danger stays acutely alarming (suppresses peaceful acts). */
    public static long acuteWindow(float strength, int blows, boolean lethal, int boldness) {
        if (strength <= ACTIVE_FLOOR) return 0L;
        double base = lethal ? 3_600.0 : 800.0 + 1_000.0 * Math.clamp(strength, 0f, 1f) + 300.0 * Math.min(4, Math.max(0, blows));
        double nerve = 1.25 - 0.45 * Math.clamp(boldness, 0, 100) / 100.0;
        return Math.max(200L, Math.round(base * nerve));
    }

    /** Acute alarm level (0..1) from the current danger record while its acute window holds. */
    public static float acuteAlert(float strength, long sinceStimulus, long acuteWindow) {
        if (strength <= ACTIVE_FLOOR || acuteWindow <= 0L) return 0f;
        long age = Math.max(0L, sinceStimulus);
        if (age >= acuteWindow) return 0f;
        double hold = 1.0 - Math.max(0.0, (double) age / acuteWindow - 0.35) / 0.65;
        return (float) Math.clamp(strength * Math.clamp(hold, 0.0, 1.0), 0.0, 1.0);
    }

    /** Duration (ticks) a body stays hidden after losing sight of the danger. */
    public static int hideTicks(float strength, int blows, boolean nearHome, boolean adult,
                              boolean peerOnly, boolean cornered, int boldness, int selfControl) {
        if (blows <= 0 && strength <= ACTIVE_FLOOR || peerOnly && blows <= 1) {
            return (int) Math.round(200 + 120 * (1.0 - Math.clamp(boldness, 0, 100) / 100.0));
        }
        double base = 420.0 + 820.0 * Math.clamp(strength, 0f, 1f) + 220.0 * Math.min(4, Math.max(0, blows - 1));
        if (nearHome) base *= 1.15;
        double temper = (1.25 - 0.50 * Math.clamp(boldness, 0, 100) / 100.0)
                * (0.85 + 0.30 * Math.clamp(selfControl, 0, 100) / 100.0);
        if (!adult) temper *= 1.35;
        double ticks = base * temper;
        double cap = cornered ? 520.0 : 2_600.0;
        return (int) Math.round(Math.clamp(ticks, MIN_HARM_HIDE, cap));
    }

    /** Sub-step within hiding: silent cower first, then peeping out toward the last seen point, then stepping out. */
    public static HideStep hideStep(int ticksHidden, int targetHideTicks) {
        if (targetHideTicks <= 0) return HideStep.STEP_OUT;
        double fraction = (double) Math.max(0, ticksHidden) / targetHideTicks;
        if (fraction < 0.65) return HideStep.QUIET;
        if (fraction < 0.85) return HideStep.PEEP;
        return HideStep.STEP_OUT;
    }

    /** Home danger score (0..1.5) rising with repeated blows at home and fading slowly over days. */
    public static float homeDanger(int homeBlows, long sinceHomeHarm, int intelligence, int boldness) {
        if (homeBlows <= 0) return 0f;
        long fade = Math.round((homeBlows >= 4 ? ONE_DAY * 3.0 : homeBlows >= 2 ? ONE_DAY * 1.5 : ONE_DAY * 0.5)
                * retentionScale(intelligence, boldness));
        float peak = Math.min(1.5f, homeBlows * 0.35f);
        return remaining(peak, sinceHomeHarm, fade);
    }

    /** Temporary evacuation duration (ticks) once a household suffers repeated blows at home. */
    public static long evacuationTicks(int homeBlows, int boldness) {
        if (homeBlows < 2) return 0L;
        double base = homeBlows == 2 ? 2_400.0 : homeBlows == 3 ? 4_800.0
                : Math.min(14_400.0, 4_800.0 + (homeBlows - 3) * 3_000.0);
        double nerve = 1.20 - 0.40 * Math.clamp(boldness, 0, 100) / 100.0;
        return Math.max(1_200L, Math.round(base * nerve));
    }

    /** Small remainder kept on the exclusion radius for a very fresh sighting (first 10% of fadeTicks), stronger for timid bodies. */
    public static double freshFloor(long ageTicks, long fadeTicks, int boldness) {
        if (fadeTicks <= 0L) return 0.0;
        long window = Math.max(1L, fadeTicks / 10L);
        long age = Math.max(0L, ageTicks);
        if (age >= window) return 0.0;
        double bold = Math.clamp(boldness, 0, 100) / 100.0;
        return (0.25 - 0.12 * bold) * (1.0 - (double) age / window);
    }

    /** Whether a remembered danger place still keeps this body away given its current hunger and boldness. */
    public static boolean placeExcludes(float intensity, double dx, double dz, float nutrition, float urgentNutrition,
                                        long ageTicks, long fadeTicks, int boldness) {
        if (intensity <= ACTIVE_FLOOR || fadeTicks <= 0L) return false;
        double hungerNerve = hungerRelief(nutrition, urgentNutrition, boldness);
        double ageWeight = Math.clamp(1.0 - (double) Math.max(0L, ageTicks) / fadeTicks, 0.0, 1.0);
        double fresh = nutrition <= 2.0f ? 0.0 : freshFloor(ageTicks, fadeTicks, boldness);
        double nerve = Math.max(hungerNerve * ageWeight, fresh);
        double radius = (8.0 + 8.0 * Math.clamp(intensity, 0f, 1f)) * nerve;
        return radius > 0.5 && dx * dx + dz * dz <= radius * radius;
    }

    /** Factor (0..1) scaling how much danger suppresses hunger-driven eating/foraging, shifted by boldness (timid dares later, yet before starving death). */
    public static double hungerRelief(float nutrition, float urgentNutrition, int boldness) {
        double bold = Math.clamp(boldness, 0, 100) / 100.0;
        double low = 3.0 + 10.0 * bold;
        double high = Math.max(low + 4.0, Math.max(12.0, urgentNutrition) - 8.0 + 14.0 * bold);
        return ramp(nutrition, low, high);
    }

    /** How much laid-down food eaten while the giver keeps distance reduces remembered strength. */
    public static float afterSafeFood(float currentStrength) {
        if (currentStrength <= 0f) return 0f;
        return Math.max(0f, currentStrength - 0.18f);
    }

    /** Only real harm writes into DangerLedger and home harm; forced calls stay outside harm memory. */
    public static boolean recordsWitnessHarm(WitnessKind kind, boolean isHuman) {
        return isHuman && kind == WitnessKind.HURT;
    }

    /** Remembered human harm that warrants emergency ThreatReaction flight (self, kin, or friend); peers/known stay in PersonGoal wariness. */
    public static boolean warrantsThreatFlight(String victimKind) {
        return harmRank(victimKind) >= harmRank("struck_friend");
    }

    /** Strength (0..100) with which a perceived living danger outweighs competing avoidance or regroup pulls. */
    public static double liveDangerPull(boolean predator, int fear, double distance) {
        double f = Math.clamp(fear, 0, 100);
        if (predator) return Math.clamp(82.0 + 18.0 * (1.0 - Math.clamp(distance, 0.0, 24.0) / 24.0) + f * 0.15, 82.0, 100.0);
        return Math.clamp(50.0 + f * 0.5, 50.0, 100.0);
    }
}
