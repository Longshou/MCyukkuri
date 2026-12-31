package io.github.longshou.mcyukkuri.cognition;

import java.util.Locale;

public enum Ability {
    WAIT(true, true, true), TOILET(true, true), FOOD_GUARD(true, true), GREETING(true, true),
    COUNTING(true, true), DEN_SEAL(false, true), SAILING(false, false), MOLD_LORE(false, false),
    PAPER_COVER(false, false), LEAF_SWADDLE(false, false),
    /** A predator's eye for prey in cover, and a prey's craft of using cover; wild, graded, set once from the body's own traits (predator/PreySight). */
    HUNTING(false, true), WILD_SURVIVAL(false, true),
    /** Reading the owner's pointing finger (pets-and-shop: taught with praise and sweets; untaught pets look at the hand). */
    READ_HAND(true, true, true),
    /** Carrying what lies about to the box it was shown (pet/Tidying). Appended last to preserve ordinals. */
    TIDYING(true, true, true);

    public static final int READOUT_PROGRESS = 8;
    public final boolean domestic;
    public final boolean graded;
    /** Doing it means understanding what someone wants: a dull mind gets less of it, however often it practised. */
    public final boolean told;
    private final String key = name().toLowerCase(Locale.ROOT);

    Ability(boolean domestic, boolean graded) { this(domestic, graded, false); }

    Ability(boolean domestic, boolean graded, boolean told) {
        this.domestic = domestic;
        this.graded = graded;
        this.told = told;
    }

    public String key() { return key; }
    public String translationKey() { return "pet.mcyukkuri.skill." + key; }
}
