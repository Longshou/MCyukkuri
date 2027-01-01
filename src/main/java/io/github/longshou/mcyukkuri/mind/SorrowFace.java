package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * Depth-graded resting/walking sorrow face with temperament shift and hysteresis (user 01-01):
 * below its band a body looks as usual; in the middle it shows {@code concerned} or {@code holding_tears};
 * when deep it shows {@code teary}. Faint grief traces and the first minutes alone stay {@link Band#NONE},
 * so a contented colony looks contented while a freshly orphaned child following somebody still shows its feeling.
 * Pure math with zero Minecraft imports.
 */
public final class SorrowFace {
    public enum Band {
        NONE(null),
        CONCERNED("concerned"),
        HOLDING_TEARS("holding_tears"),
        TEARY("teary");

        private final String face;
        Band(String face) { this.face = face; }
        public String face() { return face; }
        public boolean tearful() { return this == HOLDING_TEARS || this == TEARY; }
    }

    public record Inputs(
            float lossLoad,
            float aloneness,
            float unease,
            boolean orphanedWithoutCarer,
            Temperament temperament
    ) {}

    /** Hysteresis thresholds on the temperament-shifted sorrow depth (0..1). */
    public static final double CONCERNED_ENTER = 0.30, CONCERNED_EXIT = 0.22;
    public static final double HOLDING_ENTER = 0.42, HOLDING_EXIT = 0.34;
    public static final double TEARY_ENTER = 0.66, TEARY_EXIT = 0.56;
    /** Baseline pull when a non-adult truly has no living carer yet (keeps a following orphan in middle/deep). */
    public static final double ORPHAN_FLOOR = 0.55;

    private SorrowFace() {}

    /** Continuous sorrow depth in [0, 1] before temperament shift. */
    public static double rawDepth(Inputs in) {
        double loss = clamp01(in.lossLoad() / 45.0);
        double alone = clamp01(in.aloneness());
        double stress = clamp01((in.unease() - 20.0) / 55.0);
        double base = Math.max(Math.max(loss, alone), stress);
        double raw = clamp01(base + 0.15 * Math.min(loss, alone) + 0.10 * Math.min(base, stress));
        return in.orphanedWithoutCarer() ? Math.max(raw, ORPHAN_FLOOR) : raw;
    }

    /** Temperament shift: clinging shows sorrow early; self-control, boldness and cockiness hold it back. */
    public static double temperamentShift(Temperament t) {
        double attach = t.attached();
        double ctrl = t.patient();
        double bold = 1.0 - t.timid();
        double cocky = t.cocky();
        return 0.18 * attach - 0.14 * ctrl - 0.10 * bold - 0.12 * cocky;
    }

    /** Temperament-shifted sorrow depth in [0, 1]. */
    public static double effectiveDepth(Inputs in) {
        return clamp01(rawDepth(in) + temperamentShift(in.temperament()));
    }

    /** Advances {@code previous} band using hysteresis so resting faces do not flicker at thresholds. */
    public static Band nextBand(Band previous, Inputs in) {
        Band prev = previous == null ? Band.NONE : previous;
        double d = effectiveDepth(in);
        return switch (prev) {
            case NONE -> d >= TEARY_ENTER ? Band.TEARY
                    : d >= HOLDING_ENTER ? Band.HOLDING_TEARS
                    : d >= CONCERNED_ENTER ? Band.CONCERNED : Band.NONE;
            case CONCERNED -> d >= TEARY_ENTER ? Band.TEARY
                    : d >= HOLDING_ENTER ? Band.HOLDING_TEARS
                    : d < CONCERNED_EXIT ? Band.NONE : Band.CONCERNED;
            case HOLDING_TEARS -> d >= TEARY_ENTER ? Band.TEARY
                    : d < CONCERNED_EXIT ? Band.NONE
                    : d < HOLDING_EXIT ? Band.CONCERNED : Band.HOLDING_TEARS;
            case TEARY -> d < CONCERNED_EXIT ? Band.NONE
                    : d < HOLDING_EXIT ? Band.CONCERNED
                    : d < TEARY_EXIT ? Band.HOLDING_TEARS : Band.TEARY;
        };
    }

    private static double clamp01(double v) { return Math.clamp(v, 0.0, 1.0); }
}
