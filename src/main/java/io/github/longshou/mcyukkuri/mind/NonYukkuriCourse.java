package io.github.longshou.mcyukkuri.mind;

import java.util.UUID;

/**
 * The numbers of the 非油症 course after onset (docs/features/behavior-and-mind.md): a body rooted where it stands, its glazed
 * raving face held, alternating tremble bouts and motionless lock-ups until it dies. Pure arithmetic with no Minecraft types;
 * {@link MindLife} feeds it the body's stats and runs the clocks.
 *
 * <p>Two phases. FRENZY: tremble-dominant (a bold, impulsive, energetic body trembles longer, a timid, self-controlled one locks
 * up longer). WITHERING: entered at {@link #frenzyTicks} or once health is down to {@link #WITHER_HEALTH}; lock-ups dominate and
 * lengthen as health falls, with brief spasms between. All inputs are 0-100 stats or a 0-1 health ratio; every output is an
 * interval in ticks that moves with them (no single threshold).
 */
public final class NonYukkuriCourse {
    /** At or below this share of full health the body is withering whatever the clock says (an adult starves into it). */
    public static final float WITHER_HEALTH = .45f;
    /** The most the per-individual draw moves a clock: plus or minus. */
    public static final float JITTER = .10f;

    private NonYukkuriCourse() {}

    private static float unit(int stat) { return Math.clamp(stat / 100f, 0f, 1f); }
    private static float lerp(float from, float to, float t) { return from + (to - from) * Math.clamp(t, 0f, 1f); }

    /** A fixed draw from this body's own UUID in [-{@link #JITTER}, +{@link #JITTER}], so two bodies of equal stats still differ. */
    public static float jitter(UUID id) {
        long h = id.getMostSignificantBits() * 0x9E3779B97F4A7C15L ^ id.getLeastSignificantBits();
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return ((h & 0xFFFF) / 65535f * 2f - 1f) * JITTER;
    }

    /** Ticks of frenzy before the withering: 10-20 minutes, longer for a timid, self-controlled body. */
    public static int frenzyTicks(int boldness, int selfControl, float jitter) {
        float t = .6f * unit(selfControl) + .4f * (1f - unit(boldness));
        return Math.round(lerp(12000, 24000, t) * (1f + jitter));
    }

    /** Ticks from onset to the body's death by the sickness itself (the core gives way): babies sooner, self-control holds out. */
    public static int fatalTicks(boolean baby, int selfControl, float jitter) {
        float t = unit(selfControl);
        return Math.round((baby ? lerp(24000, 36000, t) : lerp(36000, 54000, t)) * (1f + jitter));
    }

    /** Whether the frenzy is over: its time has run, or the body is already as weak as it will be. */
    public static boolean withering(int courseTicks, int frenzyTicks, float healthRatio) {
        return courseTicks >= frenzyTicks || healthRatio <= WITHER_HEALTH;
    }

    /** Ticks between two 0.5 health drains while withering: a healthier, self-controlled body wastes slower. */
    public static int witherInterval(int selfControl, float healthRatio) {
        return Math.round(lerp(1200, 2000, .5f * unit(selfControl) + .5f * healthRatio));
    }

    /** One tremble bout. */
    public static int trembleTicks(boolean withering, int boldness, int selfControl, float healthRatio, float energy) {
        if (withering) return Math.round(lerp(30, 70, .5f * healthRatio + .5f * unit(boldness)));
        return Math.round(lerp(60, 140, .45f * unit(boldness) + .35f * (1f - unit(selfControl)) + .20f * Math.clamp(energy / 100f, 0f, 1f)));
    }

    /** One motionless lock-up. */
    public static int rigidTicks(boolean withering, int boldness, int selfControl, float healthRatio) {
        if (withering) return Math.round(lerp(80, 180, 1f - healthRatio));
        return Math.round(lerp(25, 65, .5f * unit(selfControl) + .5f * (1f - unit(boldness))));
    }

    /** Ticks of tremble between two screams, from a draw in [0, 1): sparse and fading once withering. */
    public static int shoutInterval(boolean withering, float draw) {
        return withering ? 180 + (int) (draw * 180) : 60 + (int) (draw * 70);
    }

    /**
     * Recovery goal (in quarter-tick points) to heal out of {@code Course.FRENZY} with company or kin comfort.
     * Ranges 800..2000 ticks (40..100 s) with standing kin, ~3x faster under active comfort, ~4x slower with only a peaceful peer.
     */
    public static int frenzyRecoveryGoal(int attachment, int selfControl) {
        float t = .6f * unit(selfControl) + .4f * (1f - unit(attachment));
        return Math.round(lerp(800, 2000, t)) * 4;
    }

    /**
     * Advances {@code Course.FRENZY} recovery by one tick: hurt resets progress, active comfort heals 3x faster than standing kin,
     * a peaceful peer/kind human heals gently, and solitude decays slowly.
     */
    public static int stepFrenzyRecovery(int current, boolean hurt, boolean comforted, boolean hasKin, boolean hasPeaceful) {
        if (hurt) return 0;
        if (comforted) return current + 12;
        if (hasKin) return current + 4;
        if (hasPeaceful) return current + 1;
        return Math.max(0, current - 1);
    }

    /**
     * Probability that a peaceful non-kin adult approaches to comfort a screaming stage-1 frenzy case.
     * Driven continuously by warmth, composure, courage, whether the victim is young, affinity and fear;
     * cold, harsh, very timid, fearful or hostile adults return 0 (and kin always use their own comfort path).
     */
    public static double strangerComfortChance(int friendliness, int attachment, int boldness, int selfControl,
                                               boolean youngVictim, int affinity, int fearOfVictim) {
        if (affinity < 0 || fearOfVictim >= 40) return 0.0;
        double warm = 0.55 * unit(friendliness) + 0.25 * unit(attachment) + 0.20 * unit(selfControl);
        double brave = unit(boldness);
        double agePull = youngVictim ? 0.12 : 0.0;
        double bond = 0.18 * Math.clamp(affinity / 40.0, 0.0, 1.0) - 0.35 * Math.clamp(fearOfVictim / 40.0, 0.0, 1.0);
        double score = 0.65 * warm + 0.35 * brave + agePull + bond;
        if (score < 0.58) return 0.0;
        return Math.clamp((score - 0.58) / 0.42 * 0.70, 0.0, 0.70);
    }

    /**
     * Advances the pre-onset breakdown clock by one tick.
     *
     * <p>An acute blow (or standing pressure) at or above {@code breakpoint} advances toward onset even when only
     * baseline {@code ease} is negative. Only active relief (sleep or comfort) with a negative sampled net rate
     * eases the clock back down.
     */
    public static int stepBreakingTicks(int current, boolean blocked, float unease, float breakpoint,
                                        boolean activelyEased, float sampleRate) {
        if (blocked || unease < breakpoint) return 0;
        if (activelyEased && sampleRate < 0f) return Math.max(0, current - 1);
        return Math.max(0, current) + 1;
    }
}
