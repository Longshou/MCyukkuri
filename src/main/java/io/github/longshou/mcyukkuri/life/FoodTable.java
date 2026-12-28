package io.github.longshou.mcyukkuri.life;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.DetachedItems;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.registry.ModItems;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Reload-listener facade over {@code data/mcyukkuri/food/foods.json}.
 * Lazy-loads the bundled resource if queried before the first server reload, and lets {@code /reload} swap values live.
 */
public final class FoodTable extends SimpleJsonResourceReloadListener {
    public static final String DIRECTORY = "food", FILE = "foods";
    private static final Gson GSON = new Gson();
    private static volatile FoodData.Table table;

    public FoodTable() { super(GSON, DIRECTORY); }

    public static FoodData.Table current() {
        FoodData.Table cached = table;
        if (cached != null) return cached;
        synchronized (FoodTable.class) {
            if (table == null) table = loadBundled();
            return table;
        }
    }

    private static FoodData.Table loadBundled() {
        try (var stream = FoodTable.class.getResourceAsStream("/data/mcyukkuri/" + DIRECTORY + "/" + FILE + ".json")) {
            if (stream == null) {
                MCYukkuri.LOGGER.warn("[meal] food table resource missing {}/{}.json; using defaults", DIRECTORY, FILE);
                return FoodData.Table.EMPTY;
            }
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return FoodData.parse(GSON.fromJson(reader, com.google.gson.JsonObject.class));
            }
        } catch (RuntimeException | java.io.IOException broken) {
            MCYukkuri.LOGGER.warn("[meal] bundled food table broken {}; using defaults", broken.toString());
            return FoodData.Table.EMPTY;
        }
    }

    @Override protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        JsonElement element = files.get(ResourceLocation.fromNamespaceAndPath(MCYukkuri.MOD_ID, FILE));
        if (element == null) {
            MCYukkuri.LOGGER.warn("[meal] food table missing {}/{}.json; keeping bundled table", DIRECTORY, FILE);
            table = loadBundled();
            return;
        }
        try {
            FoodData.Table parsed = FoodData.parse(element.getAsJsonObject());
            table = parsed;
            MCYukkuri.LOGGER.info("[meal] food table loaded items={} tags={} species={}",
                    parsed.items().size(), parsed.tags().size(), parsed.speciesLikes().size());
        } catch (RuntimeException broken) {
            MCYukkuri.LOGGER.warn("[meal] food table broken {}; keeping previous/bundled table", broken.toString());
            if (table == null) table = loadBundled();
        }
    }

    public static FoodData.Entry entry(ItemStack stack) { return entry(stack, (String) null); }

    public static FoodData.Entry entry(ItemStack stack, YukkuriEntity eater) {
        return entry(stack, eater == null ? null : eater.getVariant().dialogueSpecies());
    }

    public static FoodData.Entry entry(ItemStack stack, String speciesId) {
        if (stack.isEmpty()) return FoodData.DEFAULT_FALLBACK;
        var bite = InfantFood.preyBite(stack);
        if (!bite.isEmpty()) {
            int biteTaste = "foul".equals(bite.taste()) ? 5 : "stale".equals(bite.taste()) ? 24 : 68;
            return new FoodData.Entry(bite.nutrition(), biteTaste, 1.0f, -2,
                    FoodData.DietKind.MEAT, "prey", Set.of(FoodData.Effect.RAW_MEAT, FoodData.Effect.SOFT), 0, 0);
        }
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        List<String> tagIds = new ArrayList<>();
        stack.getTags().forEach(tag -> tagIds.add(tag.location().toString()));
        FoodProperties props = stack.get(DataComponents.FOOD);
        int vanillaNutrition = props == null ? 0 : props.nutrition();
        float vanillaSaturation = props == null ? 0f : props.saturation();
        FoodData.Entry resolved = current().resolve(itemId, tagIds, vanillaNutrition, vanillaSaturation, speciesId);
        if (stack.is(ModItems.WASTE.get())) {
            resolved = resolved.withNutrition(resolved.nutrition() * (float) DetachedItems.volume(stack));
        }
        if (InfantFood.isMash(stack)) resolved = resolved.withSoft();
        return resolved;
    }

    /** True when the item is explicitly listed in the food table (item or tag) or carries a vanilla FOOD component. */
    public static boolean recognized(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (!InfantFood.preyBite(stack).isEmpty() || InfantFood.isMash(stack)) return true;
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        List<String> tagIds = new ArrayList<>();
        stack.getTags().forEach(tag -> tagIds.add(tag.location().toString()));
        return current().isListed(itemId, tagIds) || stack.has(DataComponents.FOOD);
    }

    /** True when a bowl may store and serve this stack to any diet (ordinary, water, carnivore, scrap). */
    public static boolean bowlFood(ItemStack stack) {
        if (stack.isEmpty() || Consumables.oral(stack) || stack.is(ModItems.WASTE.get())) return false;
        if (stack.is(YukkuriEntity.FOOD) || stack.is(YukkuriEntity.WATER_FOOD)) return true;
        if (!InfantFood.preyBite(stack).isEmpty() || InfantFood.isMash(stack)) return true;
        return recognized(stack) && entry(stack).toxinDose() == 0;
    }

    /** True when a player right-click or hold-out can offer this stack as food to {@code eater}. */
    public static boolean feedableTo(ItemStack stack, YukkuriEntity eater) {
        if (stack.isEmpty() || Consumables.oral(stack)) return false;
        if (InfantFood.isMash(stack) || Consumables.kind(stack) == Consumables.Kind.SPICY) return true;
        if (stack.is(ModItems.WASTE.get())) return eater.level().isClientSide || eater.life().acceptsFood(stack);
        FoodData.Entry entry = entry(stack, eater);
        if (entry.toxinDose() > 0) return true;
        if (eater.profile().diet().eats(stack)) return true;
        if (eater.profile().houseBody() && stack.is(ModItems.FOOD_SCRAP.get())) return true;
        if (!eater.profile().diet().plants()) return entry.diet() == FoodData.DietKind.ANY || entry.diet() == FoodData.DietKind.MEAT;
        return switch (entry.diet()) {
            case PLANT, ANY -> recognized(stack) || stack.is(YukkuriEntity.FOOD);
            case WATER, MEAT, SCRAP, WASTE -> false;
        };
    }

    /** Container item returned when a serving is consumed (honey bottle -> glass bottle, stew/soup -> bowl). */
    public static ItemStack containerAfter(ItemStack stack) {
        if (stack.is(Items.HONEY_BOTTLE)) return new ItemStack(Items.GLASS_BOTTLE);
        if (stack.is(Items.MUSHROOM_STEW) || stack.is(Items.BEETROOT_SOUP) || stack.is(Items.RABBIT_STEW)) {
            // The serving says itself what it leaves: a stew still in its table's dish leaves no bowl.
            var food = stack.get(DataComponents.FOOD);
            return food == null ? ItemStack.EMPTY : food.usingConvertsTo().map(ItemStack::copy).orElse(ItemStack.EMPTY);
        }
        return ItemStack.EMPTY;
    }

    /** True for soft foods that a weak, injured, or slumped body can easily swallow when hand-fed. */
    public static boolean easyForWeak(ItemStack stack) {
        if (InfantFood.isMash(stack)) return true;
        FoodData.Entry e = entry(stack);
        return e.toxinDose() == 0 && !e.spicy() && !e.waste() && (e.soft() || e.sweet() || e.juicy() || e.taste() >= 55);
    }
}
