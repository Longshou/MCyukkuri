package io.github.longshou.mcyukkuri.pet;

import java.util.Locale;

/**
 * Pure held-sweet attention decision helper for pets (F16 chain 8 & F2.2).
 * Splits patient waiting (trained wait + self-control + obedience) from eager lunging via an individual
 * interval cutoff (AGENTS: 区间而非阈值) with zero Minecraft runtime dependencies.
 */
public final class PetSweetTease {
    public enum Mode {
        WAIT, LUNGE;

        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    /** Per-individual interval bounds for holding back in WAIT instead of LUNGING. */
    public static final double WAIT_CUTOFF_LO = 0.42, WAIT_CUTOFF_HI = 0.56;
    /** Minimum ticks a lunging pet must watch a held sweet before withdrawal counts as a tease miss. */
    public static final int TEASE_TICKS = 16;

    private static final int SALT_MODE = 801;

    /** Trait inputs for held-sweet attention (grades 0-3, traits 0-100, deterministic per-individual seed). */
    public record Subject(int waitGrade, int selfControl, int obedience, int boldness, int pickiness, long seed) {}

    private PetSweetTease() {}

    /** Patience score (0..1) combining trained wait grade, self-control and obedience, softened by sweet tooth. */
    public static double patience(Subject s) {
        double wait = Math.clamp(s.waitGrade(), 0, 3) / 3.0;
        double control = Math.clamp(s.selfControl(), 0, 100) / 100.0;
        double obey = Math.clamp(s.obedience(), 0, 100) / 100.0;
        double picky = Math.clamp(s.pickiness(), 0, 100) / 100.0;
        return Math.clamp(0.45 * wait + 0.35 * control + 0.20 * obey - 0.08 * picky, 0.0, 1.0);
    }

    /** Sweet-tooth / emotional sensitivity (0..1) scaling how hard a tease miss stings. */
    public static double sweetTooth(int selfControl, int attachment, int pickiness) {
        double impulse = 1.0 - Math.clamp(selfControl, 0, 100) / 100.0;
        double attach = Math.clamp(attachment, 0, 100) / 100.0;
        double picky = Math.clamp(pickiness, 0, 100) / 100.0;
        return Math.clamp(0.45 * impulse + 0.35 * attach + 0.20 * picky, 0.0, 1.0);
    }

    /** Chooses WAIT vs LUNGE for an owned pet staring at a held sweet. */
    public static Mode assess(Subject s) {
        double score = patience(s);
        double boldShift = (Math.clamp(s.boldness(), 0, 100) - 50) / 100.0;
        double half = (WAIT_CUTOFF_HI - WAIT_CUTOFF_LO) * 0.5;
        double mix = 0.5 * domainOffset(s.seed(), SALT_MODE) + 0.5 * Math.clamp(boldShift, -1.0, 1.0);
        double cutoff = Math.clamp(WAIT_CUTOFF_LO + half + half * mix, WAIT_CUTOFF_LO, WAIT_CUTOFF_HI);
        // Trained WAIT (>= grade 2) uses the interval cutoff; untrained pets only hold back with exceptional composure.
        if (s.waitGrade() >= 2) return score >= cutoff ? Mode.WAIT : Mode.LUNGE;
        return score >= Math.max(cutoff, 0.52) && s.selfControl() >= 80 && s.obedience() >= 75 ? Mode.WAIT : Mode.LUNGE;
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
