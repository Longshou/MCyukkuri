package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.registry.ModItems;
import net.minecraft.world.item.ItemStack;

/** Thin facade over {@link FoodTable} so all meal, taste, and ranking callers share one data table. */
public final class FoodTaste {
    public static boolean grass(ItemStack food) {
        return FoodTable.entry(food).grassLike();
    }

    /** Lower values are chosen first among reachable loose food (coarse bucket used by house scrap checks). */
    public static int rank(ItemStack food) {
        var entry = FoodTable.entry(food);
        if (entry.waste() || food.is(ModItems.WASTE.get())) return 2;
        return entry.grassLike() || food.is(ModItems.FOOD_SCRAP.get()) ? 1 : 0;
    }

    /** Higher preference wins when choosing among reachable portions (hunger shifts weight from taste to nutrition). */
    public static double preference(ItemStack food, YukkuriEntity eater) {
        return FoodData.preferenceScore(FoodTable.entry(food, eater), eater.life().nutrition());
    }

    /** What one serving of this stack gives at the swallow; the one authority the meal and the taste grade both read. */
    public static float serving(ItemStack food) {
        return FoodTable.entry(food).nutrition();
    }

    /** The species-neutral taste tier of one serving from the food table. */
    public static Taste.Grade grade(ItemStack food) {
        return FoodTable.entry(food).grade();
    }

    /** The species-aware taste tier of one serving (applies species likes bonus). */
    public static Taste.Grade grade(ItemStack food, YukkuriEntity eater) {
        return FoodTable.entry(food, eater).grade();
    }

    private FoodTaste() {}
}
