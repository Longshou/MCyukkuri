package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.Locale;

/**
 * How a pet reacts to being wrapped in a cloth swaddle, derived from its growth stage, style, warmth,
 * relationship wariness and five-axis temperament (wp-swaddle-1227). Pure helper with no Minecraft types.
 */
public final class SwaddleReaction {
    /** Score threshold separating warm contentment from proud display or embarrassed squirming. */
    public static final double THRESHOLD = 0.55;
    /** Extra embarrassment score for the pink lace frill style ("above all with the frills"). */
    public static final double FRILL_SHAME = 0.30;
    /** Extra embarrassment score when the pet is wary of its owner. */
    public static final double WARY_SHAME = 0.15;
    /** Rare probability per check that an ashamed grown pet shrinks again when a kin or stranger approaches. */
    public static final float SHRINK_CHANCE = 0.25f;

    public enum Feeling {
        WARM("swaddle_on", ""),
        ASHAMED("swaddle_ashamed", "swaddle_shrink"),
        PROUD("swaddle_proud", "swaddle_show");

        public final String line;
        public final String laterLine;

        Feeling(String line, String laterLine) {
            this.line = line;
            this.laterLine = laterLine;
        }

        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    public static double shameScore(Temperament t, boolean frill, boolean ownerWary) {
        return 0.35 * t.clever() + 0.35 * t.patient() + 0.30 * t.timid()
                + (frill ? FRILL_SHAME : 0.0)
                + (ownerWary ? WARY_SHAME : 0.0);
    }

    public static double prideScore(Temperament t) {
        return 0.45 * (1.0 - t.timid()) + 0.35 * t.cocky() + 0.20 * (1.0 - t.patient());
    }

    /**
     * Selects the pet's reaction when wrapped. Babies and young children, cold pets, and simple pets
     * (intelligence &lt;= 25) snuggle warmly; other grown pets feel ashamed or proud when their score crosses
     * {@link #THRESHOLD}, with shame winning ties (especially in frills).
     */
    public static Feeling choose(boolean grown, String styleId, Temperament t, boolean cold, boolean ownerWary) {
        if (!grown || cold || t.intelligence() <= 25) return Feeling.WARM;
        boolean frill = "frill".equals(styleId);
        double shame = shameScore(t, frill, ownerWary);
        double pride = prideScore(t);
        if (shame >= THRESHOLD && shame >= pride) return Feeling.ASHAMED;
        if (pride >= THRESHOLD) return Feeling.PROUD;
        return Feeling.WARM;
    }

    /** Whether an ashamed grown pet shrinks once more when a kin or stranger approaches later. */
    public static boolean wantsShrink(boolean grown, Feeling feeling, boolean isKinOrStranger, int shrinksDone) {
        return grown && feeling == Feeling.ASHAMED && isKinOrStranger && shrinksDone == 0;
    }

    /** Pure snapshot of the conditions required to start or continue a cloth swaddle performance beat. */
    public record BeatState(boolean alive, boolean wrapped, boolean awake, boolean calm, boolean free,
                            boolean hurt, boolean dying, boolean birthing, boolean carried) {
        public boolean canPerform() {
            return alive && wrapped && awake && calm && free && !hurt && !dying && !birthing && !carried;
        }
    }

    /** Whether a chained swaddle beat may play its next row: body still eligible, same wrap, and prior row still showing. */
    public static boolean canContinue(BeatState state, int chainWrapId, int currentWrapId, String expectedRow, String showingRow) {
        return state.canPerform() && chainWrapId == currentWrapId
                && expectedRow != null && !expectedRow.isEmpty() && expectedRow.equals(showingRow);
    }

    /** Whether a proud grown pet shows off its cloth to a friend who has not seen this wrapping yet. */
    public static boolean wantsShow(boolean grown, Feeling feeling, boolean isFriend, boolean alreadyShown) {
        return grown && feeling == Feeling.PROUD && isFriend && !alreadyShown;
    }

    private SwaddleReaction() {}
}
