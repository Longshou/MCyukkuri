package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.season.Season;
import io.github.longshou.mcyukkuri.season.Seasons;
import net.minecraft.network.chat.Component;

/** Daily household gathering target; autumn lays in extra stores before winter. */
public final class HouseholdStores {
    private HouseholdStores() {}

    public static int target(ShelterBlockEntity home) {
        boolean autumn = home.getLevel() != null && Seasons.enabled() && Seasons.at(home.getLevel(), home.getBlockPos()) == Season.AUTUMN;
        int perHead = autumn ? 5 : 3;
        int cap = autumn ? 32 : 24;
        return Math.min(home.foodCapacity(), Math.min(cap, home.occupants() * perHead));
    }

    public static Component observation(YukkuriEntity entity) {
        var home = entity.habitat().shelter();
        if (home == null) return Component.translatable("notebook.mcyukkuri.household_stores.none");
        return Component.translatable("notebook.mcyukkuri.household_stores", home.food(), target(home), home.foodCapacity());
    }
}
