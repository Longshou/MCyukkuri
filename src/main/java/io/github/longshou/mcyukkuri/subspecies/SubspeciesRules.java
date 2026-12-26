package io.github.longshou.mcyukkuri.subspecies;

import io.github.longshou.mcyukkuri.entity.YukkuriVariant;

/** Pure lineage rules (no Minecraft entity references) shared by {@link SubspeciesLife}. */
final class SubspeciesRules {
    private SubspeciesRules() {}

    /** Two aquatic Marisa parents, or an assisted aquatic Marisa mother with no father, keep the brood aquatic. */
    static boolean guaranteedAquatic(YukkuriVariant variant, boolean motherAquatic, boolean hasFather, boolean fatherAquatic) {
        return variant == YukkuriVariant.MARISA && motherAquatic && (!hasFather || fatherAquatic);
    }
}
