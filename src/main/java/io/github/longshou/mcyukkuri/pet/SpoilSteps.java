package io.github.longshou.mcyukkuri.pet;

import java.util.Locale;
import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * Pure view of how spoiled a kept pet is, derived strictly from existing values:
 * friendliness, self-control, obedience, and pickiness. Zero stored state, zero new meter.
 * Drives visible escalation (demands louder, refuses food it liked, puffs at master, brags, pushes others at bowl)
 * and smooth recovery as rules, denied shouting, praise for restraint, and time restore those same values.
 */
public final class SpoilSteps {
    public enum Step {
        NONE(0.0),
        DEMANDING(0.25),
        PICKY(0.42),
        DEFIANT(0.60),
        BULLY(0.78);

        public final double threshold;
        Step(double threshold) { this.threshold = threshold; }
        public String id() { return name().toLowerCase(Locale.ROOT); }
        public boolean atLeast(Step other) { return ordinal() >= other.ordinal(); }
    }

    private SpoilSteps() {}

    /** Continuous spoil severity in [0, 1] computed purely from the four existing values. */
    public static double level(int friendliness, int selfControl, int obedience, int pickiness) {
        double lowFriend = ramp(65 - Math.clamp(friendliness, 0, 100), 0, 45);
        double lowControl = ramp(65 - Math.clamp(selfControl, 0, 100), 0, 45);
        double lowObed = ramp(70 - Math.clamp(obedience, 0, 100), 0, 50);
        double highPick = ramp(Math.clamp(pickiness, 0, 100) - 40, 0, 45);
        return Math.clamp(0.25 * lowFriend + 0.25 * lowControl + 0.30 * lowObed + 0.20 * highPick, 0.0, 1.0);
    }

    public static Step step(double level) {
        if (level >= Step.BULLY.threshold) return Step.BULLY;
        if (level >= Step.DEFIANT.threshold) return Step.DEFIANT;
        if (level >= Step.PICKY.threshold) return Step.PICKY;
        if (level >= Step.DEMANDING.threshold) return Step.DEMANDING;
        return Step.NONE;
    }

    public static Step step(int friendliness, int selfControl, int obedience, int pickiness) {
        return step(level(friendliness, selfControl, obedience, pickiness));
    }

    /** Shortens request cooldown as spoiling escalates (down to 0.60x so demands come sooner and louder). */
    public static double requestCooldownFactor(double level) {
        return 1.0 - 0.40 * Math.clamp(level, 0.0, 1.0);
    }

    /** Extra fussiness on top of innate pickiness for a spoiled pet so it refuses ordinary food it used to accept. */
    public static int tasteShift(int friendliness, int selfControl, int obedience, int pickiness) {
        double sev = level(friendliness, selfControl, obedience, pickiness);
        return sev < Step.PICKY.threshold ? 0 : (int) Math.round(24.0 * ramp(sev, Step.PICKY.threshold, 0.90));
    }

    /** Plain status-word translation key for {@code step}, or empty string when not spoiled. */
    public static String statusKey(Step step) {
        return step == null || step == Step.NONE ? "" : "status.mcyukkuri.spoil." + step.id();
    }

    /** True when yesterday ended without exceeding the daily sweet limit (steady calm time helps recovery). */
    public static boolean recoversToday(int snacksYesterday, int dailyLimit) {
        return snacksYesterday <= dailyLimit;
    }

    /** Picks the daily pickiness step back toward a healthy baseline (40) during calm recovery days. */
    public static int pickinessAfterCalmDay(int currentPickiness, int baseline) {
        if (currentPickiness <= baseline) return currentPickiness;
        return Math.max(baseline, currentPickiness - 2);
    }
}
