package io.github.longshou.mcyukkuri.pet;

import java.util.Locale;

/**
 * Pure aftermath decision helper for pet toilet accidents and picky food refusals (F16 chain 7).
 * Derives whether a pet withdraws in shame/sulk or shrugs off quickly from personality intervals
 * (AGENTS: 区间而非阈值) with zero Minecraft runtime dependencies.
 */
public final class PetAftermath {
    public enum Kind {
        TOILET, PICKY, TEASE_MISS;

        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    /** Per-individual interval bounds for toilet shame vs shrug-off. */
    public static final double SHAME_LO = 0.32, SHAME_HI = 0.42;
    /** Per-individual interval bounds for picky sulk vs mild embarrassment. */
    public static final double SULK_LO = 0.34, SULK_HI = 0.44;
    /** Minimum attachment above which even a non-sulking picky pet steps back briefly. */
    public static final int MILD_WITHDRAW_ATTACHMENT = 45;

    private static final int SALT_SHAME = 701;
    private static final int SALT_SULK = 702;

    /** Personality values (0-100) and deterministic per-individual seed. */
    public record Subject(int selfControl, int attachment, int friendliness, int boldness, long seed) {}

    /** Resulting aftermath intensity, duration, withdrawal flag and starting recovery ladder rung. */
    public record Assessment(Kind kind, boolean shameless, boolean withdraws, boolean sulk,
                             float power, int lengthTicks, int startRung) {}

    private PetAftermath() {}

    /** Continuous shame score for a toilet accident (0..1): self-control and attachment drive embarrassment. */
    public static double toiletShame(Subject s) {
        double control = Math.clamp(s.selfControl(), 0, 100) / 100.0;
        double attach = Math.clamp(s.attachment(), 0, 100) / 100.0;
        double friendly = Math.clamp(s.friendliness(), 0, 100) / 100.0;
        return 0.55 * control + 0.35 * attach + 0.10 * friendly;
    }

    /** Continuous picky-sulk score (0..1): low friendliness and low self-control drive huffy sulking. */
    public static double pickyFuss(Subject s) {
        double unfriend = 1.0 - Math.clamp(s.friendliness(), 0, 100) / 100.0;
        double impulse = 1.0 - Math.clamp(s.selfControl(), 0, 100) / 100.0;
        return 0.55 * unfriend + 0.45 * impulse;
    }

    /** Assesses the aftermath course parameters for a toilet accident or picky food refusal. */
    public static Assessment assess(Kind kind, Subject s) {
        return switch (kind) {
            case TOILET -> assessToilet(s);
            case PICKY -> assessPicky(s);
            case TEASE_MISS -> assessTeaseMiss(s);
        };
    }

    private static Assessment assessTeaseMiss(Subject s) {
        double sensitivity = PetSweetTease.sweetTooth(s.selfControl(), s.attachment(), 50);
        float power = (float) (0.24 + 0.16 * sensitivity);
        int ticks = 600 + (int) Math.round(500 * sensitivity);
        return new Assessment(Kind.TEASE_MISS, false, false, false, power, ticks, 1);
    }

    private static Assessment assessToilet(Subject s) {
        double shame = toiletShame(s);
        double boldShift = (Math.clamp(s.boldness(), 0, 100) - 50) / 100.0;
        double cutoff = cutoff(SHAME_LO, SHAME_HI, s.seed(), SALT_SHAME, boldShift);
        if (shame < cutoff) {
            int ticks = 320 + (int) Math.round(100 * Math.clamp(shame / Math.max(0.01, cutoff), 0.0, 1.0));
            return new Assessment(Kind.TOILET, true, false, false, 0.16f, ticks, 2);
        }
        double excess = Math.clamp((shame - cutoff) / Math.max(0.01, 1.0 - cutoff), 0.0, 1.0);
        float power = (float) (0.25 + 0.20 * excess);
        int ticks = 900 + (int) Math.round(1300 * excess);
        return new Assessment(Kind.TOILET, false, true, false, power, ticks, 1);
    }

    private static Assessment assessPicky(Subject s) {
        double fuss = pickyFuss(s);
        double boldShift = (50 - Math.clamp(s.boldness(), 0, 100)) / 100.0;
        double cutoff = cutoff(SULK_LO, SULK_HI, s.seed(), SALT_SULK, boldShift);
        boolean sulk = fuss >= cutoff;
        if (sulk) {
            double excess = Math.clamp((fuss - cutoff) / Math.max(0.01, 1.0 - cutoff), 0.0, 1.0);
            float power = (float) (0.22 + 0.16 * excess);
            int ticks = 700 + (int) Math.round(800 * excess);
            return new Assessment(Kind.PICKY, false, true, true, power, ticks, 1);
        }
        boolean withdraws = s.attachment() >= MILD_WITHDRAW_ATTACHMENT;
        int ticks = 450 + (int) Math.round(250 * Math.clamp(s.attachment() / 100.0, 0.0, 1.0));
        return new Assessment(Kind.PICKY, false, withdraws, false, 0.20f, ticks, 1);
    }

    private static double cutoff(double lo, double hi, long seed, int salt, double shift) {
        double half = (hi - lo) * 0.5;
        double mix = 0.5 * domainOffset(seed, salt) + 0.5 * Math.clamp(shift, -1.0, 1.0);
        return Math.clamp(lo + half + half * mix, lo, hi);
    }

    private static double domainOffset(long seed, int salt) {
        long z = seed ^ (salt * 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        double u = (z >>> 11) * (1.0 / (1L << 53));
        return u * 2.0 - 1.0;
    }
}
