package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import java.util.Locale;

/**
 * Newcomer pet settling ladder (F16 chain 6): a newly bought or adopted pet transitions across gentle owner contacts
 * from polite forced smile -> shy peek -> relieved teary smile -> settled comfort ("sleep_ok").
 * Derived purely from existing mainline relation and trait values (closeness, OwnerFear.dread, boldness, attachment,
 * friendliness) with zero parallel settling counter; a rough contact regresses naturally through normal dread/closeness.
 */
public final class NewcomerSettling {
    /** Closeness floor beyond which a low-dread pet is completely settled and no longer plays newcomer settling beats. */
    public static final int SETTLED_CLOSENESS = 20;

    public static final double PEEK_LO = 4.5, PEEK_HI = 5.5;
    public static final double TEARY_LO = 9.0, TEARY_HI = 10.5;
    public static final double SLEEP_LO = 15.0, SLEEP_HI = 17.0;

    private static final int SALT_PEEK = 601;
    private static final int SALT_TEARY = 602;
    private static final int SALT_SLEEP = 603;

    public enum Stage {
        FORCED_SMILE(YukkuriAction.GREET, "hollow_smile"),
        PEEK(YukkuriAction.LOOK_AROUND, "shy_peek"),
        TEARY_SMILE(YukkuriAction.SWAY, "teary_smile"),
        SLEEP_OK(YukkuriAction.SWAY, "satisfied");

        public final YukkuriAction clip;
        public final String face;

        Stage(YukkuriAction clip, String face) {
            this.clip = clip;
            this.face = face;
        }

        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    /** Existing owner-relation and personality values (traits 0-100, dread 0-1). */
    public record Subject(int closeness, double dread, int boldness, int attachment, int friendliness, long seed) {}

    public record Assessment(Stage stage, double score, int attachmentGain, boolean stillNewcomer) {}

    private NewcomerSettling() {}

    /** Continuous settling comfort score derived strictly from mainline relation and personality. */
    public static double score(Subject s) {
        double boldHeadStart = 6.0 * Math.clamp((s.boldness() - 35.0) / 50.0, 0.0, 1.0);
        double attachBonus = 2.0 * Math.clamp((s.attachment() - 40.0) / 60.0, 0.0, 1.0);
        double dreadPenalty = 14.0 * Math.clamp(s.dread(), 0.0, 1.0);
        return s.closeness() + boldHeadStart + attachBonus - dreadPenalty;
    }

    /** Extra attachment experience gained on a gentle settling contact, scaled by friendliness (0..2). */
    public static int attachmentGain(int friendliness) {
        return friendliness >= 70 ? 2 : friendliness >= 35 ? 1 : 0;
    }

    /** Assesses the pet's current newcomer stage from mainline values using per-individual interval cutoffs. */
    public static Assessment assess(Subject s) {
        double value = score(s);
        double friendlyShift = (50 - Math.clamp(s.friendliness(), 0, 100)) / 100.0;
        double peekAt = cutoff(PEEK_LO, PEEK_HI, s.seed(), SALT_PEEK, friendlyShift);
        double tearyAt = cutoff(TEARY_LO, TEARY_HI, s.seed(), SALT_TEARY, friendlyShift);
        double sleepAt = cutoff(SLEEP_LO, SLEEP_HI, s.seed(), SALT_SLEEP, friendlyShift);
        Stage stage = value < peekAt ? Stage.FORCED_SMILE
                : value < tearyAt ? Stage.PEEK
                : value < sleepAt ? Stage.TEARY_SMILE
                : Stage.SLEEP_OK;
        boolean stillNewcomer = stage != Stage.SLEEP_OK || s.closeness() < SETTLED_CLOSENESS;
        return new Assessment(stage, value, attachmentGain(s.friendliness()), stillNewcomer);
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
