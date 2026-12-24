package io.github.longshou.mcyukkuri.family;

import java.util.Locale;
import java.util.function.Predicate;

/**
 * The clips of a cowed parent holding her own young against her side (MD-35; lore recipe {@code kin_hug_*} and {@code kin_nestle_*}),
 * pure. The two play once over the whole embrace on one contact clock: she leans over the young and brings the limb of that side
 * round it, it squeezes in under her cheek. {@code has} is whether the parent's form carries a clip.
 */
public final class KinEmbrace {
    private KinEmbrace() {}

    /** The side of the parent the young presses to; in front, with no room at either side, it only licks her face. */
    public enum Side {
        RIGHT, LEFT, FRONT;
        public final String id = name().toLowerCase(Locale.ROOT);
    }

    /** A young under this share of its parent's size, or over that one, is reached by the limb at another height (the recipe's small and big). */
    static final double SMALL = .38, BIG = .58;

    /** Whether her braid, side lock or wing reaches round a young on that side; without one she leans in with cheek and body. */
    public static boolean gathers(Side side, Predicate<String> has) {
        return side != Side.FRONT && has.test("kin_hug_" + side.id + "_small");
    }

    /** The parent's clip for a young of this share of her size, or null in front; {@code gathers} when a limb of hers takes it in on that side. */
    public static String hug(Side side, double size, boolean gathers) {
        if (side == Side.FRONT) return null;
        String clip = "kin_hug_" + side.id;
        return !gathers ? clip : size < SMALL ? clip + "_small" : size > BIG ? clip + "_big" : clip;
    }

    /** The young's clip, or null in front: at its parent's right it has her on its own left. */
    public static String nestle(Side side) {
        return switch (side) {
            case RIGHT -> "kin_nestle_left";
            case LEFT -> "kin_nestle_right";
            case FRONT -> null;
        };
    }
}
