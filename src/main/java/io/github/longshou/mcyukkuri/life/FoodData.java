package io.github.longshou.mcyukkuri.life;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure data model, parser, resolver, and daily-budget arithmetic for {@code data/mcyukkuri/food/foods.json}.
 * Zero Minecraft runtime dependencies so unit tests can verify every entry, fallback, preference, and sum directly.
 */
public final class FoodData {
    public static final int COARSE_MAX = 29, ORDINARY_MAX = 54, FINE_MAX = 79;
    public static final int DEFAULT_LIKE_BONUS = 12;
    public static final Entry DEFAULT_FALLBACK = new Entry(12f, 30, 0.7f, 0, DietKind.PLANT, "other", Set.of(), 0, 0);

    public enum DietKind {
        PLANT, WATER, MEAT, SCRAP, WASTE, ANY;

        static DietKind parse(String raw) {
            return switch (raw.toLowerCase(Locale.ROOT)) {
                case "water" -> WATER;
                case "meat" -> MEAT;
                case "scrap" -> SCRAP;
                case "waste" -> WASTE;
                case "any" -> ANY;
                default -> PLANT;
            };
        }
    }

    public enum Effect {
        SWEET, CALM, HEAL, SPICY, BITTER, TOXIC, SPOILT, RAW_MEAT, WARM, JUICY, SOFT, WASTE, STEM;

        static Effect parse(String raw) {
            return switch (raw.toLowerCase(Locale.ROOT)) {
                case "sweet" -> SWEET;
                case "calm" -> CALM;
                case "heal" -> HEAL;
                case "spicy" -> SPICY;
                case "bitter" -> BITTER;
                case "toxic" -> TOXIC;
                case "spoilt" -> SPOILT;
                case "raw_meat" -> RAW_MEAT;
                case "warm" -> WARM;
                case "juicy" -> JUICY;
                case "soft" -> SOFT;
                case "waste" -> WASTE;
                case "stem" -> STEM;
                default -> null;
            };
        }
    }

    public record Entry(
            float nutrition,
            int taste,
            float filling,
            int dryness,
            DietKind diet,
            String category,
            Set<Effect> effects,
            int stressDelta,
            int boredomDelta
    ) {
        public Taste.Grade grade() {
            if (taste <= COARSE_MAX) return Taste.Grade.COARSE;
            if (taste <= ORDINARY_MAX) return Taste.Grade.ORDINARY;
            if (taste <= FINE_MAX) return Taste.Grade.FINE;
            return Taste.Grade.TREAT;
        }

        public boolean has(Effect effect) { return effects.contains(effect); }
        public boolean sweet() { return has(Effect.SWEET); }
        public boolean bitter() { return has(Effect.BITTER); }
        public boolean toxic() { return has(Effect.TOXIC); }
        public boolean spoilt() { return has(Effect.SPOILT); }
        public boolean spicy() { return has(Effect.SPICY); }
        public boolean waste() { return has(Effect.WASTE); }
        public boolean soft() { return has(Effect.SOFT); }
        public boolean calm() { return has(Effect.CALM); }
        public boolean heal() { return has(Effect.HEAL); }
        public boolean warm() { return has(Effect.WARM); }
        public boolean juicy() { return has(Effect.JUICY); }
        public boolean grassLike() {
            return "grass".equals(category) || "fern".equals(category) || "leaves".equals(category);
        }

        /** Poison dose matching {@code Toxins}: toxic and spoilt = 4, bitter = 1; spicy stays on its own burn channel. */
        public int toxinDose() {
            return toxic() || spoilt() ? 4 : bitter() ? 1 : 0;
        }

        public Entry withTasteBonus(int bonus) {
            if (bonus == 0) return this;
            return new Entry(nutrition, clamp(taste + bonus, 0, 100), filling, dryness, diet, category, effects, stressDelta, boredomDelta);
        }

        public Entry withNutrition(float value) {
            return new Entry(Math.max(0f, value), taste, filling, dryness, diet, category, effects, stressDelta, boredomDelta);
        }

        public Entry withSoft() {
            if (soft()) return this;
            EnumSet<Effect> copy = effects.isEmpty() ? EnumSet.noneOf(Effect.class) : EnumSet.copyOf(effects);
            copy.add(Effect.SOFT);
            return new Entry(nutrition, taste, filling, dryness, diet, category, Collections.unmodifiableSet(copy), stressDelta, boredomDelta);
        }
    }

    public record SpeciesLean(int tasteBonus, Set<String> items, Set<String> tags) {
        public boolean likes(String itemId, Collection<String> itemTags) {
            if (items.contains(itemId)) return true;
            for (String tag : itemTags) if (tags.contains(tag)) return true;
            return false;
        }
    }

    public record Table(
            Map<String, Entry> items,
            Map<String, Entry> tags,
            Map<String, SpeciesLean> speciesLikes,
            int likeBonus,
            Entry fallback
    ) {
        public static final Table EMPTY = new Table(Map.of(), Map.of(), Map.of(), DEFAULT_LIKE_BONUS, DEFAULT_FALLBACK);

        public boolean isListed(String itemId, Collection<String> itemTags) {
            if (items.containsKey(itemId)) return true;
            for (String tag : tags.keySet()) if (itemTags.contains(tag)) return true;
            return false;
        }

        public Entry resolve(String itemId, Collection<String> itemTags, int vanillaNutrition, float vanillaSaturation, String speciesId) {
            Entry base = items.get(itemId);
            if (base == null) {
                for (var tagEntry : tags.entrySet()) {
                    if (itemTags.contains(tagEntry.getKey())) {
                        base = tagEntry.getValue();
                        break;
                    }
                }
            }
            if (base == null) base = vanillaFallback(vanillaNutrition, vanillaSaturation, fallback);
            if (speciesId != null && !speciesId.isEmpty()) {
                SpeciesLean lean = speciesLikes.get(speciesId.toLowerCase(Locale.ROOT));
                if (lean != null && lean.likes(itemId, itemTags)) base = base.withTasteBonus(lean.tasteBonus());
            }
            return base;
        }
    }

    public static Entry vanillaFallback(int vanillaNutrition, float vanillaSaturation, Entry plainFallback) {
        if (vanillaNutrition <= 0) return plainFallback;
        float nutrition = Math.clamp(vanillaNutrition * 5f, 6f, 35f);
        int taste = clamp(Math.round(25f + vanillaNutrition * 6f + vanillaSaturation * 12f), 20, 80);
        float filling = Math.clamp(0.4f + vanillaSaturation * 0.8f, 0.3f, 1.8f);
        int dryness = vanillaSaturation < 0.3f ? 4 : 0;
        return new Entry(nutrition, taste, filling, dryness, DietKind.PLANT, "other", Set.of(), 0, 0);
    }

    /**
     * Preference score when a body chooses among reachable portions: a hungry body weights nutrition more heavily,
     * a peckish body favors taste and species likes, while toxins, spice, and waste are pushed to the bottom.
     */
    public static double preferenceScore(Entry entry, float nutrition) {
        double hunger = Math.clamp((75.0 - nutrition) / 75.0, 0.0, 1.0);
        return entry.taste() * (1.0 - 0.45 * hunger)
                + entry.nutrition() * (1.2 + 1.4 * hunger)
                - entry.toxinDose() * 40.0
                - (entry.waste() ? 80.0 : 0.0)
                - (entry.spicy() ? 60.0 : 0.0);
    }

    /** Exact nutrition burned in one 24,000-tick Minecraft day given awake fraction, stage demand, and hunger interval. */
    public static float dailyBurn(double awakeFraction, float demand, int hungerIntervalTicks, int intervalMultiplier) {
        double cyclesPerDay = 24000.0 / Math.max(20, hungerIntervalTicks * Math.max(1, intervalMultiplier));
        double perCycle = (awakeFraction * 2.0 + (1.0 - awakeFraction) * 1.0) * demand;
        return (float) (cyclesPerDay * perCycle);
    }

    /** Servings of {@code entry} needed to match {@code targetNutrition}. */
    public static double servingsFor(Entry entry, float targetNutrition) {
        return entry.nutrition() <= 0 ? Double.POSITIVE_INFINITY : targetNutrition / entry.nutrition();
    }

    public static Table parse(String json) {
        return parse(new Gson().fromJson(json, JsonObject.class));
    }

    public static Table parse(JsonObject root) {
        int likeBonus = root.has("like_bonus") ? root.get("like_bonus").getAsInt() : DEFAULT_LIKE_BONUS;
        Entry fallback = root.has("fallback") ? parseEntry(root.getAsJsonObject("fallback")) : DEFAULT_FALLBACK;
        Map<String, Entry> tags = new LinkedHashMap<>();
        if (root.has("tags")) {
            for (var e : root.getAsJsonObject("tags").entrySet()) {
                tags.put(e.getKey(), parseEntry(e.getValue().getAsJsonObject()));
            }
        }
        Map<String, Entry> items = new LinkedHashMap<>();
        if (root.has("items")) {
            for (var e : root.getAsJsonObject("items").entrySet()) {
                items.put(e.getKey(), parseEntry(e.getValue().getAsJsonObject()));
            }
        }
        Map<String, SpeciesLean> species = new LinkedHashMap<>();
        if (root.has("species_likes")) {
            for (var e : root.getAsJsonObject("species_likes").entrySet()) {
                JsonObject obj = e.getValue().getAsJsonObject();
                int bonus = obj.has("taste_bonus") ? obj.get("taste_bonus").getAsInt() : likeBonus;
                Set<String> likedItems = stringSet(obj, "items");
                Set<String> likedTags = stringSet(obj, "tags");
                species.put(e.getKey().toLowerCase(Locale.ROOT), new SpeciesLean(bonus, likedItems, likedTags));
            }
        }
        return new Table(Collections.unmodifiableMap(items), Collections.unmodifiableMap(tags),
                Collections.unmodifiableMap(species), likeBonus, fallback);
    }

    private static Entry parseEntry(JsonObject obj) {
        float nutrition = Math.max(0f, obj.get("nutrition").getAsFloat());
        int taste = clamp(obj.get("taste").getAsInt(), 0, 100);
        float filling = obj.has("filling") ? Math.clamp(obj.get("filling").getAsFloat(), 0.1f, 2.5f) : 1.0f;
        int dryness = obj.has("dryness") ? obj.get("dryness").getAsInt() : 0;
        DietKind diet = obj.has("diet") ? DietKind.parse(obj.get("diet").getAsString()) : DietKind.PLANT;
        String category = obj.has("category") ? obj.get("category").getAsString() : "other";
        EnumSet<Effect> effects = EnumSet.noneOf(Effect.class);
        if (obj.has("effects")) {
            for (JsonElement el : obj.getAsJsonArray("effects")) {
                Effect parsed = Effect.parse(el.getAsString());
                if (parsed != null) effects.add(parsed);
            }
        }
        int stress = obj.has("stress") ? obj.get("stress").getAsInt() : 0;
        int boredom = obj.has("boredom") ? obj.get("boredom").getAsInt() : 0;
        return new Entry(nutrition, taste, filling, dryness, diet, category, Collections.unmodifiableSet(effects), stress, boredom);
    }

    private static Set<String> stringSet(JsonObject obj, String key) {
        if (!obj.has(key)) return Set.of();
        JsonArray arr = obj.getAsJsonArray(key);
        Set<String> out = new LinkedHashSet<>();
        for (JsonElement el : arr) out.add(el.getAsString());
        return Collections.unmodifiableSet(out);
    }

    private static int clamp(int value, int low, int high) { return Math.max(low, Math.min(high, value)); }

    private FoodData() {}
}
