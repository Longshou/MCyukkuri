package io.github.longshou.mcyukkuri.pose;

import java.util.UUID;

/** Stable individual details, independent of the current expression, age and animation. */
public enum IndividualLook {
    ORIGINAL, WARM, COOL;

    public static final int UNCHANGED = 0xffffff;
    public static final int OMIT = 0;
    private static final int SEED_MASK = 3;

    public static IndividualLook of(String model, UUID identity) {
        return identity == null ? ORIGINAL : of(model, identity.hashCode());
    }

    public static IndividualLook of(String model, int seed) {
        if (!common(model)) return ORIGINAL;
        return switch (seed & SEED_MASK) {
            case 1 -> WARM;
            case 2 -> COOL;
            default -> ORIGINAL;
        };
    }

    private static boolean common(String model) {
        return switch (model) {
            case "chen", "reimu", "marisa", "alice", "patchouli", "myon" -> true;
            default -> false;
        };
    }

    /** The low 20 bits of the litter's Types field hold five 4-bit species.
     * Keep the matching two look bits for each child above them, in birth order. */
    public static int litterBits(int index, UUID child) {
        return child == null ? 0 : (child.hashCode() & SEED_MASK) << (20 + 2 * index);
    }

    public static IndividualLook inLitter(String model, int types, int index) {
        return of(model, types >>> (20 + 2 * index));
    }

    /** Multiply the original cloth colors. Only the optional tips of hair and trim can be omitted. */
    public int tint(String model, String part) {
        if (part.startsWith("chen_tail_")) {
            // The last two segments already carry the white tip, on all three tail shapes.
            if (part.endsWith("5") || part.endsWith("6")) return UNCHANGED;
            return part.endsWith("4") ? 0x4a79ac : 0x406998;
        }
        if (this == ORIGINAL) return UNCHANGED;
        boolean warm = this == WARM;
        switch (model) {
            case "chen" -> {
                if (part.startsWith("chen_hat_scallop_")) return warm ? 0xffb758 : 0x65ccff;
                if (part.startsWith("chen_hat_")) return warm ? 0xffd595 : 0x68dcff;
                if (part.startsWith("chen_bang_point_") && (warm || !part.endsWith("3"))) return OMIT;
                if (warm && part.startsWith("chen_bang_tip_")) return OMIT;
            }
            case "reimu" -> {
                if (part.startsWith("cuff_") || part.startsWith("bow_frill_") || part.startsWith("bow_hem_")
                        || part.startsWith("bow_tail_hem_")) return warm ? 0xffc65e : 0xe0baff;
                if (warm && (part.equals("centre_bang_tip") || part.equals("bang_tip_3"))) return OMIT;
                if (!warm && part.startsWith("bang_tip_") && !part.endsWith("3")) return OMIT;
            }
            case "marisa" -> {
                if (part.equals("hat_band") || part.startsWith("bow_") || part.startsWith("braid_lock_ribbon_")
                        || part.startsWith("braid_lock_bow_")) return warm ? 0xf58271 : 0x79c8ff;
                if (warm && (part.equals("bang_tip_2") || part.equals("bang_tip_3"))) return OMIT;
                if (!warm && part.startsWith("side_hair_loose_tip_")) return OMIT;
            }
            case "alice" -> {
                if (part.startsWith("alice_band_white_") || part.startsWith("alice_band_side_lace_")
                        || part.startsWith("alice_lace_")) return warm ? 0xff8756 : 0x83cfff;
                if (warm && part.startsWith("alice_band_red_")) return 0xd68b68;
                if (warm && (part.startsWith("alice_bang_point_") || part.startsWith("alice_bang_tip_")
                        || part.equals("alice_bang_centre_point"))) return OMIT;
                if (!warm && (part.startsWith("alice_hair_front_tip2_") || part.startsWith("alice_hair_front_tip3_"))) return OMIT;
            }
            case "patchouli" -> {
                if (part.startsWith("patchouli_frill_") || part.startsWith("patchouli_bonnet_"))
                    return warm ? 0xffdaac : 0xb4dfff;
                if (part.startsWith("patchouli_terminal_") && part.endsWith("_left"))
                    return warm ? 0xffcce5 : 0x8dffdd;
            }
            case "myon" -> {
                if (warm && (part.startsWith("alice_bang_point_") || part.startsWith("alice_bang_tip_")
                        || part.equals("alice_bang_centre_point"))) return OMIT;
                if (!warm && (part.startsWith("alice_hair_front_tip") || part.startsWith("alice_band_myon_bow_tail_"))) return OMIT;
                if (part.startsWith("alice_band_") || part.startsWith("alice_lace_")) return warm ? 0xffa182 : 0x88baff;
            }
        }
        return UNCHANGED;
    }

    /** Modulate the underlying coat without overwriting a burn or other surface shading. */
    public static int modulate(int coat, int surface) {
        if (surface == UNCHANGED) return coat;
        if (coat == UNCHANGED) return surface;
        int r = (coat >> 16 & 255) * (surface >> 16 & 255) / 255;
        int g = (coat >> 8 & 255) * (surface >> 8 & 255) / 255;
        int b = (coat & 255) * (surface & 255) / 255;
        return r << 16 | g << 8 | b;
    }
}
