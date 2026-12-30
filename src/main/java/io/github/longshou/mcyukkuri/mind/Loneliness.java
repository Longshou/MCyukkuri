package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.family.GrowthTiming;
import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * Being left alone (docs/features/behavior-and-mind.md 情绪链): babies and juveniles with no kin, peaceful yukkuri or
 * kind human seen or heard near grow restless within a few game hours, keep growing, and seek company. Target unease levels
 * and push rates live in {@link UneaseLevels} (juveniles stop around 50-65; only the most clinging and timid few babies
 * approach the break after many days alone; grown ones suffer nothing from living alone).
 *
 * <p>Company eases unease at once and heals the accumulated loneliness more slowly than it builds, rather than clearing it
 * in a single glimpse. Pure math with no Minecraft types.
 */
public final class Loneliness {
    /** Who keeps a young one company, if anyone. */
    public enum Company { NONE, PEACEFUL, KIN }

    /** Typical grace (kept as a baseline constant): 2.75 game hours. Actual grace shifts with character. */
    public static final int GRACE = 2750;
    /** Shortest and longest grace in loaded ticks (1.5 to 4 game hours) so naps and short parent errands do not count. */
    public static final int GRACE_MIN = 1500, GRACE_MAX = 4000;
    /** Sight radius within which company counts (blocks). */
    public static final double SIGHT = 16;
    /** Recent CompanionMemory window (30 s) so a parent briefly out of sight behind a corner still counts as known nearby. */
    public static final long MEMORY_TICKS = 600L;
    /** Base juvenile/subadult loneliness rate before {@link UneaseLevels#push} scales it toward {@link UneaseLevels#lonelyLevel}. */
    public static final float JUVENILE_RATE = 6.0f;
    /** Immediate relief per minute while recovering from loneliness with a peaceful peer/human or kin/owner near. */
    public static final float EASE_PEACEFUL = 1.0f, EASE_KIN = 1.6f;
    /** How much faster company heals accumulated alone ticks (relative to elapsed sample time). */
    public static final int HEAL_PEACEFUL = 2, HEAL_KIN = 4;

    /** True when the resolved arrival stand still lies farther than {@code keep} so seeking will not complete on tick 0. */
    public static boolean shouldSeekResolved(double distToCheckSq, double keep) {
        return distToCheckSq > keep * keep;
    }

    /** Loneliness timer carried out of stage-1 frenzy recovery: halves debt and grants at least half a grace interval before relapsing. */
    public static int afterFrenzyRecovery(int aloneTicks, int grace) {
        return Math.min(Math.max(0, aloneTicks) / 2, Math.max(0, grace / 2));
    }

    private Loneliness() {}

    /** Continuous need for company in [0, 1] from attachment and timidity. */
    public static float need(Temperament temperament) {
        return Math.clamp((float) (.6 * temperament.attached() + .4 * temperament.timid()), 0f, 1f);
    }

    /** 1 for babies and juveniles, smoothly fading to 0 across the subadult span, 0 for adults. */
    public static float ageWeight(long age) {
        if (age < GrowthTiming.SUBADULT_START) return 1f;
        if (age >= GrowthTiming.ADULT_START) return 0f;
        return (GrowthTiming.ADULT_START - age) / (float) (GrowthTiming.ADULT_START - GrowthTiming.SUBADULT_START);
    }

    /** Grace before a young one grows restless, shifted by character (1.5–4 game hours). */
    public static int graceTicks(Temperament temperament) {
        return Math.round(GRACE_MAX - (GRACE_MAX - GRACE_MIN) * need(temperament));
    }

    /** Base rate per minute for non-adult loneliness (adults are always 0); actual push scales toward {@link UneaseLevels#lonelyLevel}. */
    public static float ratePerMinute(Temperament temperament) {
        return JUVENILE_RATE;
    }

    /** Effective loneliness rate per minute scaled by age weight (0 for adults). */
    public static float ratePerMinute(Temperament temperament, long age) {
        return JUVENILE_RATE * ageWeight(age);
    }

    /** Extra soothing relief per minute while recovering from prior loneliness with company near. */
    public static float easeRate(Company company, int aloneTicks) {
        if (company == Company.NONE || aloneTicks <= 0) return 0f;
        return company == Company.KIN ? EASE_KIN : EASE_PEACEFUL;
    }

    /** Accumulated alone ticks healed during one sampler step with company near (slow heal, never instant). */
    public static int healTicks(Company company, int sampleTicks) {
        if (company == Company.NONE || sampleTicks <= 0) return 0;
        return sampleTicks * (company == Company.KIN ? HEAL_KIN : HEAL_PEACEFUL);
    }

    /** Normalized restlessness past grace in [0, 1] over one game day. */
    public static float aloneness(int aloneTicks, int grace) {
        if (aloneTicks <= grace) return 0f;
        return Math.clamp((aloneTicks - grace) / 24_000f, 0f, 1f);
    }

    /** Ticks between restless looks, calls and whimpers (20–60 s), shorter for needier or longer-alone young. */
    public static int callInterval(Temperament temperament, float aloneness) {
        float urgency = Math.clamp(.5f * Math.clamp(aloneness, 0f, 1f) + .5f * need(temperament), 0f, 1f);
        return Math.round(1200f - 800f * urgency);
    }

    /** How close a young one wants to stand when following a peaceful peer/human, widened when timid around strangers. */
    public static double followKeepDistance(boolean kin, Temperament temperament) {
        double bold = 1 - temperament.timid();
        return kin ? 2.0 + .8 * (1 - bold) : 2.2 + 1.8 * (1 - bold);
    }

    /** Whether experienced relation numbers mark a non-owner human as kind (a stranger at 0 closeness is not kind). */
    public static boolean kindHuman(int closeness, int fear, int familiarMin, int fearMax) {
        return closeness >= familiarMin && fear < fearMax;
    }

    /** A pet's own owner is kin company only while not dreaded past refuge; a feared owner gives no comfort. */
    public static Company ownerCompany(double ownerDread, double refugeDread) {
        return ownerDread >= refugeDread ? Company.NONE : Company.KIN;
    }

    private static double strangerCaution(boolean night, double distFromHome, boolean hasSafeHome) {
        double pull = night ? (hasSafeHome ? 18.0 : 8.0) : 0.0;
        if (hasSafeHome) pull += 18.0 * Math.clamp((distFromHome - 4.0) / 12.0, 0.0, 1.0);
        return pull;
    }

    /**
     * Competing score for following a visible peaceful yukkuri, kind human or owner when feeling lonely.
     * Courage drives approaching strangers; night and distance from a safe home weigh against leaving for strangers.
     * Always below parental follow (58..80), answering calls (74..88), and urgent needs.
     */
    public static double followScore(boolean kin, Temperament temperament, float aloneness, double distance,
                                     boolean night, double distFromHome, boolean hasSafeHome) {
        double courage = 1 - temperament.timid();
        double near = 1 - Math.clamp(distance / SIGHT, 0, 1);
        double lonely = Math.clamp(aloneness, 0f, 1f);
        if (kin) return Math.min(54.0, 32.0 + 10.0 * temperament.attached() + 8.0 * lonely + 4.0 * near);
        double pull = 22.0 + 14.0 * courage + 10.0 * lonely + 6.0 * temperament.attached() + 3.0 * near;
        // Very timid young hold back from strangers while only mildly lonely.
        if (courage < .35 && lonely < .25) pull -= 14.0 * (.35 - courage) * (1 - 4 * lonely);
        pull -= strangerCaution(night, distFromHome, hasSafeHome);
        return Math.clamp(pull, 0.0, 52.0);
    }

    /** Competing score for walking toward a peaceful voice or call heard while alone (night/home weigh only against strangers). */
    public static double seekHeardScore(boolean kin, Temperament temperament, float aloneness, double distance,
                                        boolean night, double distFromHome, boolean hasSafeHome) {
        double courage = 1 - temperament.timid();
        double near = 1 - Math.clamp(distance / 32.0, 0, 1);
        double lonely = Math.clamp(aloneness, 0f, 1f);
        if (kin) return Math.min(50.0, 30.0 + 10.0 * temperament.attached() + 8.0 * lonely + 4.0 * near);
        double pull = 24.0 + 12.0 * courage + 10.0 * lonely + 4.0 * temperament.attached() + 4.0 * near;
        if (courage < .30 && lonely < .20) pull -= 12.0 * (.30 - courage) * (1 - 5 * lonely);
        pull -= strangerCaution(night, distFromHome, hasSafeHome);
        return Math.clamp(pull, 0.0, 50.0);
    }

    /** Competing score for walking toward where kin was last remembered (always below a live sighting or call). */
    public static double seekMemoryScore(Temperament temperament, float aloneness, double distance) {
        double near = 1 - Math.clamp(distance / 32.0, 0, 1);
        double lonely = Math.clamp(aloneness, 0f, 1f);
        return Math.clamp(28.0 + 10.0 * temperament.attached() + 7.0 * lonely + 3.0 * near, 0.0, 48.0);
    }

    /**
     * Competing score for a separated or lonely young walking home when no kin is seen, heard, or remembered.
     * Scales with maturity ({@code ageWeight} is higher for young ones needing shelter; very timid or tiny ones rely more on calling
     * until need rises), courage, and need. Always below live/heard kin.
     */
    public static double homeSeekScore(Temperament temperament, float ageWeight, float aloneness, double distance, boolean lost) {
        double courage = 1 - temperament.timid();
        double near = 1 - Math.clamp(distance / 32.0, 0, 1);
        double lonely = Math.clamp(aloneness, 0f, 1f);
        double age = Math.clamp(ageWeight, 0f, 1f);
        double need = lost ? 8.0 : 0.0;
        return Math.clamp(16.0 + 8.0 * courage + 8.0 * lonely + need + 4.0 * age + 3.0 * near, 0.0, 42.0);
    }

    /**
     * Competing score for a lonely or lost young approaching a non-hostile stranger person when no kin, call, home or peaceful peer
     * draws it more strongly. Driven by age, courage, and loneliness need; does not change {@link #kindHuman} for easing loneliness.
     */
    public static double strangerPersonScore(Temperament temperament, float ageWeight, float aloneness, double distance,
                                             boolean night, double distFromHome, boolean hasSafeHome) {
        double courage = 1 - temperament.timid();
        double near = 1 - Math.clamp(distance / SIGHT, 0, 1);
        double lonely = Math.clamp(aloneness, 0f, 1f);
        double age = Math.clamp(ageWeight, 0f, 1f);
        double pull = 6.0 + 10.0 * courage + 12.0 * lonely + 4.0 * age + 3.0 * near;
        if (courage < .35 && lonely < .30) pull -= 12.0 * (.35 - courage) * (1 - 3.3 * lonely);
        pull -= strangerCaution(night, distFromHome, hasSafeHome);
        return Math.clamp(pull, 0.0, 34.0);
    }
}
