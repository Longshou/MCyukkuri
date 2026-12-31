package io.github.longshou.mcyukkuri.life;

/**
 * How strongly each bodily need pulls, on the chooser's 0-100 scale (pure numbers, no Minecraft types). The same function is read by
 * every body, so two bodies in one room want different things only through their own meters: a thirsty one drinks, a full one passes
 * the same bowl by. The ladder is the old planner's order read as strengths, not a first-match list: a starving body outweighs a
 * mild thirst, a full bladder outweighs a snack.
 */
public final class NeedDesire {
    private NeedDesire() {}

    /** Hunger at the meal line (nutrition 75) up to starving: a visible serving is always worth a look, a starving body goes first. */
    public static double meal(float nutrition) {
        return 45 + 55 * span(LifeMeal.FULL - nutrition, LifeMeal.FULL);
    }

    /** Thirst from the drink line (dryness 40) to parched (90), or a plain rinse when the body only wants one. */
    public static double drink(float dryness, boolean needed) {
        return needed ? 55 + 45 * span(dryness - YukkuriLife.THIRST_THRESHOLD, 90 - YukkuriLife.THIRST_THRESHOLD) : 40;
    }

    /** A full bowel (70 and up) comes before food; a part-full one only after it. */
    public static double relief(float pressure) {
        return pressure >= 70 ? 72 + 21 * span(pressure - 70, 30) : 30 + 18 * span(pressure - 40, 30);
    }

    /** Tiredness at the drowsy line (energy 35) down to spent, or its rest time with no tiredness at all. */
    public static double rest(float energy, boolean restTime) {
        return rest(energy, restTime, 0, false);
    }

    /** Sleep desire weighed against post-wake/mood arousal (0..1) and known nearby danger. */
    public static double rest(float energy, boolean restTime, double arousal, boolean knownDanger) {
        return SleepWakeMath.restDesire(energy, restTime, arousal, knownDanger);
    }

    /** A nap is leisure: it starts at energy 25 and grows as the body runs down. */
    public static double nap(float energy) {
        return 35 + 30 * span(25 - energy, 25);
    }

    /** The work of getting food by other means (a stall, a den, a bin, a crop, a begging stance): it grows with hunger. */
    public static double errand(float nutrition) {
        return 38 + 40 * span(HungerDrive.URGENT - nutrition, HungerDrive.URGENT);
    }

    /** Raiding a stall grows with hunger, boldness and impatience (lower self-control). */
    public static double stallErrand(float nutrition, double bold, double patient) {
        return errand(nutrition) + 6 * Math.clamp(bold, 0, 1) + 6 * (1 - Math.clamp(patient, 0, 1));
    }

    /** Raiding a rival den grows with hunger, boldness and selfishness. */
    public static double raidErrand(float nutrition, double bold, double selfish) {
        return errand(nutrition) + 5 * Math.clamp(bold, 0, 1) + 5 * Math.clamp(selfish, 0, 1);
    }

    /** Picking food from a bin grows with desperation and low pickiness. */
    public static double garbageErrand(float nutrition, int pickiness) {
        return errand(nutrition) + 4 * span(HungerDrive.URGENT - nutrition, HungerDrive.URGENT)
                + 4 * (1 - span(pickiness, 100));
    }

    /** Begging a person grows with hunger, attachment and caring. */
    public static double begErrand(float nutrition, double attached, double caring) {
        return errand(nutrition) - 4 + 4 * Math.clamp(attached, 0, 1) + 4 * Math.clamp(caring, 0, 1);
    }

    /** Grazing street crops grows with hunger and boldness. */
    public static double cropErrand(float nutrition, double bold) {
        return errand(nutrition) + 4 * Math.clamp(bold, 0, 1);
    }

    /** Seeing off a departing child rises with the parent's own attachment, caring, and bond to that child. */
    public static double seeOff(double attached, double caring, double childAttachment) {
        return Math.clamp(56 + 18 * Math.clamp(attached, 0, 1) + 8 * Math.clamp(caring, 0, 1)
                + 12 * Math.clamp(childAttachment, 0, 1), 56, 92);
    }

    /** Foraging grass: searching wild tufts sits below concrete food sites (stall, den, bin) so perceived food wins cleanly. */
    public static double graze(float nutrition, boolean hasTarget, boolean running) {
        return graze(nutrition, hasTarget, running, HungerDrive.URGENT);
    }

    /** Foraging grass with this body's own proactive seek threshold: searching stays below concrete food sites and starving carrion. */
    public static double graze(float nutrition, boolean hasTarget, boolean running, float seekThreshold) {
        if (nutrition < HungerDrive.URGENT) return 24 + 26 * span(HungerDrive.URGENT - nutrition, HungerDrive.URGENT) + (hasTarget ? 4 : 0);
        double hunger = span(LifeMeal.FULL - nutrition, LifeMeal.FULL);
        if (nutrition < seekThreshold) return (running || hasTarget ? 32 : 16) + 12 * hunger;
        return (running || hasTarget ? 30 : 12) + 12 * hunger;
    }

    /** Base pull of a household chore or home meal before hunger elevates meals. */
    public static double homeWant(boolean urgent, float energy, boolean nightOrRain, double timid) {
        if (urgent) return 78 + 7 * Math.clamp(timid, 0, 1);
        double tired = Math.clamp((60 - energy) / 60.0, 0, 1);
        return 26 + 28 * tired + (nightOrRain ? 18 : 0) + 6 * Math.clamp(timid, 0, 1);
    }

    /** A couple wanting young lines a bare nest before courting (beats courtship:45, yields to urgent needs). */
    public static double nestLineWant(double base, boolean wantsYoung, float pentUp, int lining) {
        if (!wantsYoung || lining >= 2) return base;
        return Math.max(base, Math.clamp(50 + pentUp * 0.2, 50, 68));
    }

    /** Store/granary meals share the ordinary meal hunger curve once hungry, so numbers decide against shelter in rain. */
    public static double homeMealWant(double base, float nutrition) {
        return nutrition < HungerDrive.URGENT ? Math.max(base, meal(nutrition)) : base;
    }

    /** In rain, wetness and mold weigh against making another exposed trip to the store (starving keeps a dash floor). */
    public static double homeMealWant(double base, float nutrition, boolean rainExposed, float wetness, int mold) {
        double want = homeMealWant(base, nutrition);
        if (!rainExposed) return want;
        double penalty = Math.clamp(wetness, 0f, 100f) * 0.25 + Math.max(0, mold) * 8.0;
        double floor = nutrition < 8f ? 55.0 : 0.0;
        return Math.max(floor, want - penalty);
    }

    /** Whether a store/granary meal competes on the urgent tier. */
    public static io.github.longshou.mcyukkuri.intent.Tier homeMealTier(boolean isMeal, float nutrition) {
        return isMeal && nutrition < HungerDrive.URGENT
                ? io.github.longshou.mcyukkuri.intent.Tier.URGENT
                : io.github.longshou.mcyukkuri.intent.Tier.ORDINARY;
    }

    /** Claiming a bed strengthens with tiredness and bedtime. */
    public static double bedClaim(float energy, boolean restTime) {
        return 28 + 14 * span(100 - energy, 100) + (restTime ? 8 : 0);
    }

    /** Occupying an empty better bed/house drops sharply when hungry so feeding/begging beats squatting; rises when rested, homeless or at night/rain. */
    public static double homeOccupy(float nutrition, float energy, boolean restTime, boolean sheltered) {
        double hungerPenalty = 32 * span(55 - nutrition, 45);
        double tiredness = 16 * span(100 - energy, 100);
        double shelter = sheltered ? 0 : 12;
        double timing = restTime ? 10 : 0;
        return Math.clamp(36 + tiredness + shelter + timing - hungerPenalty, 12, 72);
    }

    /** Coming back from beyond its range around home, for the more attached the stronger. */
    public static double homeward(int attachment) { return 30 + .15 * attachment; }

    /** Resting during an outing grows with tiredness. */
    public static double outingRest(float energy) {
        return 38 + 20 * span(80 - energy, 80);
    }

    /** Sweet-hold temptation grows with impulsiveness (lower self-control) and pickiness. */
    public static double sweetTempt(double patient, int pickiness) {
        return 52 + 16 * (1 - Math.clamp(patient, 0, 1)) + 8 * span(pickiness, 100);
    }

    /** Warmth or shade: a body that cannot sleep as it is outweighs one that is only uncomfortable. */
    public static double warmth(boolean unsafeSleep) { return ThermalComfort.warmthDesire(unsafeSleep, false, false, 0, false); }

    /** Continuous thermal desire scaling cold urgency from 68 up to 95 so freezing beats foraging and corpse smell. */
    public static double warmth(boolean unsafeSleep, boolean cold, boolean freezing, double exposureShare, boolean mustReturn) {
        return ThermalComfort.warmthDesire(unsafeSleep, cold, freezing, exposureShare, mustReturn);
    }

    public static double warmth(boolean unsafeSleep, boolean cold, boolean freezing, double exposureShare,
                                boolean mustReturn, boolean foodFirst, boolean recovering, double caution) {
        return ThermalComfort.warmthDesire(unsafeSleep, cold, freezing, exposureShare, mustReturn, foodFirst, recovering, caution);
    }

    /** Raises nest-lining desire for cold or winter nests below insulation; nests with young go first. */
    public static double coldNestLineWant(double base, boolean coldOrWinter, boolean hasYoung, int lining) {
        return WinterPolicy.coldLineWant(base, coldOrWinter, hasYoung, lining);
    }

    private static double span(double value, double width) { return Math.clamp(value / width, 0, 1); }
}
