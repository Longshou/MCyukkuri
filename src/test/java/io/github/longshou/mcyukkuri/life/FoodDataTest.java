package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FoodDataTest {
    private static FoodData.Table load() {
        try (var stream = FoodDataTest.class.getResourceAsStream("/data/mcyukkuri/food/foods.json")) {
            assertNotNull(stream, "foods.json must be on the test classpath");
            return FoodData.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test void nutritionAndTasteAreSeparateAxes() {
        var table = load();
        var grass = table.resolve("minecraft:short_grass", List.of(), 0, 0f, "reimu");
        var candy = table.resolve("mcyukkuri:sweet_candy", List.of(), 0, 0f, "reimu");
        var pudding = table.resolve("mcyukkuri:custard_pudding", List.of(), 0, 0f, "alice");
        var spicy = table.resolve("mcyukkuri:spicy_grain", List.of(), 0, 0f, "reimu");
        var rotten = table.resolve("minecraft:rotten_flesh", List.of(), 4, 0.1f, "reimu");
        assertTrue(grass.nutrition() > candy.nutrition(), "grass feeds better than candy");
        assertTrue(candy.taste() > grass.taste() + 50, "candy tastes far better than grass");
        assertEquals(Taste.Grade.COARSE, grass.grade());
        assertEquals(Taste.Grade.TREAT, candy.grade());
        assertEquals(Taste.Grade.TREAT, pudding.grade());
        assertTrue(spicy.spicy() && spicy.dryness() > 30);
        assertTrue(rotten.spoilt() && rotten.toxinDose() == 4);
    }

    @Test void budgetGrainPreservesExistingTasteVerdicts() {
        var table = load();
        var budget = table.resolve("mcyukkuri:oil_grain_budget", List.of(), 0, 0f, "reimu");
        assertEquals(Taste.Grade.ORDINARY, budget.grade());
        assertEquals(12f, budget.nutrition());
        assertEquals(Taste.Verdict.SAVOUR, Taste.judge(12, budget.grade(), 56));
        assertEquals(Taste.Verdict.PLAIN, Taste.judge(45, budget.grade(), 56));
        assertEquals(Taste.Verdict.GRUMBLE, Taste.judge(64, budget.grade(), 56));
        assertEquals(Taste.Verdict.RELUCTANT, Taste.judge(95, budget.grade(), 22));
        assertEquals(Taste.Verdict.REFUSE, Taste.judge(95, budget.grade(), 56));
    }

    @Test void unknownAndModdedFoodsFallBackSensibly() {
        var table = load();
        var leaves = table.resolve("modded:magic_leaves", Set.of("minecraft:leaves"), 0, 0f, "reimu");
        var moddedDish = table.resolve("modded:berry_pie", Set.of(), 6, 0.6f, "reimu");
        var plain = table.resolve("modded:mystery_morsel", Set.of(), 0, 0f, "reimu");
        assertEquals("leaves", leaves.category());
        assertEquals(8f, leaves.nutrition());
        assertEquals(30f, moddedDish.nutrition());
        assertTrue(moddedDish.taste() >= 55 && moddedDish.taste() <= 80);
        assertEquals(FoodData.DEFAULT_FALLBACK.nutrition(), plain.nutrition());
    }

    @Test void speciesLikesShiftTasteAndPreference() {
        var table = load();
        var mushroomMarisa = table.resolve("minecraft:brown_mushroom", List.of(), 0, 0f, "marisa");
        var mushroomAlice = table.resolve("minecraft:brown_mushroom", List.of(), 0, 0f, "alice");
        assertEquals(mushroomAlice.taste() + 12, mushroomMarisa.taste());

        var beefRemilia = table.resolve("minecraft:cooked_beef", List.of(), 8, 0.8f, "remilia");
        assertEquals(FoodData.DietKind.MEAT, beefRemilia.diet());
        assertEquals(Taste.Grade.TREAT, beefRemilia.grade());
    }

    @Test void hungerShiftsPreferenceFromTasteToNutrition() {
        var table = load();
        var candy = table.resolve("mcyukkuri:sweet_candy", List.of(), 0, 0f, null);
        var apple = table.resolve("minecraft:apple", List.of(), 4, 0.3f, null);
        var grass = table.resolve("minecraft:short_grass", List.of(), 0, 0f, null);
        var waste = table.resolve("mcyukkuri:yukkuri_waste", List.of(), 0, 0f, null);
        assertTrue(FoodData.preferenceScore(apple, 10f) > FoodData.preferenceScore(candy, 10f), "starving prefers filling apple over candy");
        assertTrue(FoodData.preferenceScore(candy, 65f) > FoodData.preferenceScore(apple, 65f), "peckish prefers sweet candy over apple");
        assertTrue(FoodData.preferenceScore(apple, 30f) > FoodData.preferenceScore(grass, 30f));
        assertTrue(FoodData.preferenceScore(grass, 30f) > FoodData.preferenceScore(waste, 30f));
    }

    @Test void dailyBurnAndWildMeadowSumsHold() {
        var table = load();
        float awakeDay = FoodData.dailyBurn(1.0, 1.0f, 240, 1);
        float mixedDay = FoodData.dailyBurn(0.5, 1.0f, 240, 1);
        float childDay = FoodData.dailyBurn(0.5, 0.18f, 240, 1);
        float houseDay = FoodData.dailyBurn(0.5, 1.0f, 240, 4);
        assertEquals(200f, awakeDay, 1e-4f);
        assertEquals(150f, mixedDay, 1e-4f);
        assertEquals(27f, childDay, 1e-4f);
        assertEquals(37.5f, houseDay, 1e-4f);

        var shortGrass = table.resolve("minecraft:short_grass", List.of(), 0, 0f, null);
        var apple = table.resolve("minecraft:apple", List.of(), 4, 0.3f, null);
        var berries = table.resolve("minecraft:sweet_berries", List.of(), 2, 0.1f, null);
        var regular = table.resolve("mcyukkuri:oil_grain_regular", List.of(), 0, 0f, null);
        var bread = table.resolve("minecraft:bread", List.of(), 5, 0.6f, null);
        double grassMixed = FoodData.servingsFor(shortGrass, mixedDay);
        assertTrue(grassMixed >= 8 && grassMixed <= 14, "mixed day on short_grass=" + grassMixed);
        // Forest edge combo: 1 apple + 4 sweet berries + 6 tufts of grass >= 150
        float forestCombo = apple.nutrition() + 4 * berries.nutrition() + 6 * shortGrass.nutrition();
        assertTrue(forestCombo >= mixedDay, "forest edge combo=" + forestCombo);
        // Family of 2 adults + 2 children on stores
        float familyDay = 2 * mixedDay + 2 * childDay;
        assertTrue(64 * regular.nutrition() / familyDay >= 3.5, "1 stack regular grain lasts family >= 3.5 days");
        assertTrue(64 * bread.nutrition() / familyDay >= 4.0, "1 stack bread lasts family >= 4 days");
    }

    @Test void coversRequiredCategoriesAndWaterAndPreyEntries() {
        var table = load();
        for (String id : List.of(
                "minecraft:short_grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
                "minecraft:sweet_berries", "minecraft:glow_berries", "minecraft:brown_mushroom", "minecraft:red_mushroom",
                "minecraft:wheat", "minecraft:carrot", "minecraft:potato", "minecraft:baked_potato", "minecraft:beetroot",
                "minecraft:wheat_seeds", "minecraft:apple", "minecraft:golden_apple", "minecraft:seagrass", "minecraft:kelp",
                "minecraft:dried_kelp", "minecraft:honey_bottle", "minecraft:egg", "minecraft:beef", "minecraft:cooked_beef",
                "minecraft:cod", "minecraft:cooked_cod", "minecraft:bread", "minecraft:cake", "minecraft:pumpkin_pie",
                "minecraft:cookie", "mcyukkuri:sweet_candy", "mcyukkuri:custard_pudding", "mcyukkuri:oil_grain_budget",
                "mcyukkuri:oil_grain_regular", "mcyukkuri:oil_grain_premium", "mcyukkuri:spicy_grain",
                "mcyukkuri:food_scrap", "mcyukkuri:yukkuri_waste", "mcyukkuri:yukkuri_stem",
                "minecraft:rotten_flesh", "minecraft:poisonous_potato", "minecraft:spider_eye")) {
            assertTrue(table.items().containsKey(id), "missing item in foods.json: " + id);
        }
        assertTrue(table.tags().containsKey("minecraft:leaves"));
        assertTrue(table.tags().containsKey("minecraft:small_flowers"));
        assertTrue(table.tags().containsKey("minecraft:meat"));
        assertTrue(table.tags().containsKey("minecraft:fishes"));
    }
}
