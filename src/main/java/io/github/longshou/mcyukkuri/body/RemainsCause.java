package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.family.LeafSwaddle;
import io.github.longshou.mcyukkuri.life.Consumables;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;

/**
 * The cause category a death leaves on its remains snapshot (project design). It is decided once at death from the real
 * killing damage and, when that damage is only a generic carrier, from the internal cause that ended the body (old age,
 * terminal mould, poison, the non-yukkuri syndrome, an offering ...). The category picks the remains form; the original
 * {@code Cause} damage ID is kept unchanged beside it.
 */
public final class RemainsCause {
    public static final String CATEGORY = "CauseCategory", INTERNAL = "InternalCause";
    public static final String NATURAL = "natural", STARVED = "starved", BURNED = "burned", CRUSHED = "crushed", VIOLENT = "violent",
            DROWNED = "drowned", FROZEN = "frozen", SICK = "sick", RETAINED = "retained", UNKNOWN = "unknown",
            /** An offered body (social/SelfOffering) cleaved in two halves; each holds half the food (CorpseFood.LEFT). */
            OFFERED = "offered";
    /** The remains of an offered body are this much wider than the living body (both halves lie side by side): the art contract's {@code split.width_scale}. */
    public static final float SPLIT_WIDTH_SCALE = 1.6f;
    /** How far each half's centre lies from the middle, in blocks at render scale 1 (the art contract's {@code split.half_dx}). */
    public static final float HALF_OFFSET = .22f;
    private RemainsCause() {}

    /** Server side, at the death snapshot. {@code internal} is the body's own cause string, empty when none. */
    public static String category(DamageSource source, String internal, boolean stemDepletion, boolean sukkiriExhaustion) {
        if (stemDepletion) return STARVED;
        if (source != null && !generic(source)) {
            if (source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypeTags.IS_LIGHTNING)) return BURNED;
            if (source.is(DamageTypes.STARVE) || source.is(DamageTypes.DRY_OUT)) return STARVED;
            if (source.is(DamageTypeTags.IS_DROWNING) || YukkuriLife.isSoaking(source)) return DROWNED;
            if (source.is(DamageTypeTags.IS_FREEZING)) return FROZEN;
            if (InjuryModel.crush(source) || source.is(DamageTypes.FALLING_STALACTITE) || source.is(DamageTypeTags.IS_FALL)
                    || source.is(DamageTypes.CRAMMING) || source.is(DamageTypes.FLY_INTO_WALL) || source.is(DamageTypes.IN_WALL)) return CRUSHED;
            if (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC) || source.is(DamageTypes.WITHER)
                    || source.is(DamageTypes.DRAGON_BREATH) || source.is(Consumables.SPICE_DAMAGE)) return SICK;
            return VIOLENT;
        }
        String detail = internal == null ? "" : internal;
        if (detail.startsWith("core_")) return VIOLENT;
        switch (detail) {
            case "old_age" -> { return NATURAL; }
            case "poison", "mold", "non_yukkuri", "toxin" -> { return SICK; }
            // A neglected leaf swaddle that hardened and held the stool in (family/LeafSwaddle): the swollen body in its leaf.
            case LeafSwaddle.RETENTION -> { return RETAINED; }
            case "leak" -> { return VIOLENT; }
            case "burn" -> { return BURNED; }
            default -> { }
        }
        // 1.12 すっき死: the body spent itself and withers.
        if (sukkiriExhaustion) return STARVED;
        return UNKNOWN;
    }

    private static boolean generic(DamageSource source) {
        return source.is(DamageTypes.GENERIC) || source.is(DamageTypes.GENERIC_KILL);
    }

    /** Whether a body of this category can still be cleaved in two when it was offered: fire, water and crushing leave no clean halves. */
    public static boolean cleaves(String category) {
        return !category.equals(BURNED) && !category.equals(DROWNED) && !category.equals(CRUSHED) && !category.equals(RETAINED);
    }

    /** The stored category; remains made before categories existed read as unknown. */
    public static String of(CompoundTag remains) {
        String value = remains.getString(CATEGORY);
        return value.isEmpty() ? UNKNOWN : value;
    }

    /** The visual form of a category; unknown and natural deaths share the quiet form. */
    public static String form(String category) {
        return category.equals(UNKNOWN) ? NATURAL : category;
    }
}
