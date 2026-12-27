package io.github.longshou.mcyukkuri.body;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure data model, parser, hysteresis logic, and effect blending for {@code data/mcyukkuri/yukkuri_body/conditions.json}.
 * Zero Minecraft dependencies so unit tests exercise every rule and curve directly.
 *
 * <p>Long-term conditions have no grades: each is a single load in {@code [0, max]} with one {@code begins} threshold and
 * a lower {@code ends} threshold (hysteresis). While active, every effect lerps evenly between {@code [mild, worst]}.
 */
public final class ConditionData {
    public record Range(float mild, float worst) {
        public float at(float t) {
            return mild + (worst - mild) * Math.clamp(t, 0f, 1f);
        }
    }

    public record Spec(
            String id,
            int bit,
            float begins,
            float ends,
            float max,
            int dryGrade,
            boolean blocksConception,
            Map<String, Range> effects
    ) {
        public int mask() { return 1 << bit; }

        public float effect(String name, float t, float neutral) {
            Range r = effects.get(name);
            return r == null ? neutral : r.at(t);
        }
    }

    public record Effects(
            float walk,
            float energyDrain,
            float growth,
            float heal,
            float regen,
            float unease,
            float mood,
            float hungerBonus,
            int dryGrade,
            boolean blocksConception
    ) {
        public static final Effects NONE = new Effects(1f, 1f, 1f, 1f, 1f, 0f, 0f, 0f, 0, false);
    }

    public record Table(List<Spec> specs, Map<String, Spec> byId) {
        public static final Table EMPTY = new Table(List.of(), Map.of());

        public Spec get(String id) { return byId.get(id); }

        public int maskOf(String id) {
            Spec spec = byId.get(id);
            return spec == null ? 0 : spec.mask();
        }

        public Effects compose(Map<String, Float> loads, int activeMask) {
            if (activeMask == 0 || specs.isEmpty()) return Effects.NONE;
            float walk = 1f, energyDrain = 1f, growth = 1f, heal = 1f, regen = 1f;
            float unease = 0f, mood = 0f, hungerBonus = 0f;
            int dryGrade = 0;
            boolean blocksConception = false;
            for (Spec spec : specs) {
                if ((activeMask & spec.mask()) == 0) continue;
                float t = progress(spec, loads.getOrDefault(spec.id(), 0f), true);
                walk *= spec.effect("walk", t, 1f);
                energyDrain *= spec.effect("energy_drain", t, 1f);
                growth *= spec.effect("growth", t, 1f);
                heal *= spec.effect("heal", t, 1f);
                regen *= spec.effect("regen", t, 1f);
                unease += spec.effect("unease", t, 0f);
                mood += spec.effect("mood", t, 0f);
                hungerBonus += spec.effect("hunger_bonus", t, 0f);
                dryGrade = Math.max(dryGrade, spec.dryGrade());
                blocksConception |= spec.blocksConception();
            }
            return new Effects(walk, energyDrain, growth, heal, regen, unease, mood, hungerBonus, dryGrade, blocksConception);
        }
    }

    /** Hysteresis gate: enters at {@code begins}, clears only strictly below {@code ends}. */
    public static boolean nextActive(Spec spec, float load, boolean wasActive) {
        return wasActive ? load >= spec.ends() : load >= spec.begins();
    }

    /** Normalized progression in {@code [0, 1]} across {@code [begins, max]} while active; {@code 0} when inactive. */
    public static float progress(Spec spec, float load, boolean active) {
        if (!active) return 0f;
        return Math.clamp((load - spec.begins()) / Math.max(1f, spec.max() - spec.begins()), 0f, 1f);
    }

    public static Table parse(JsonObject root) {
        if (root.has("format") && root.get("format").getAsInt() != 1) {
            throw new IllegalArgumentException("Unsupported conditions format");
        }
        JsonArray list = root.getAsJsonArray("conditions");
        List<Spec> specs = new ArrayList<>();
        Map<String, Spec> byId = new LinkedHashMap<>();
        int bit = 0;
        for (var element : list) {
            if (bit >= 32) throw new IllegalArgumentException("At most 32 conditions fit in one sync mask");
            JsonObject obj = element.getAsJsonObject();
            String id = obj.get("id").getAsString();
            float begins = obj.get("begins").getAsFloat();
            float ends = obj.get("ends").getAsFloat();
            float max = obj.has("max") ? obj.get("max").getAsFloat() : 100f;
            int dryGrade = obj.has("look") && obj.getAsJsonObject("look").has("dry_grade")
                    ? obj.getAsJsonObject("look").get("dry_grade").getAsInt() : 0;
            boolean blocksConception = obj.has("blocks_conception") && obj.get("blocks_conception").getAsBoolean();
            Map<String, Range> effects = new LinkedHashMap<>();
            if (obj.has("effects")) {
                for (var entry : obj.getAsJsonObject("effects").entrySet()) {
                    JsonArray pair = entry.getValue().getAsJsonArray();
                    effects.put(entry.getKey(), new Range(pair.get(0).getAsFloat(), pair.get(1).getAsFloat()));
                }
            }
            Spec spec = new Spec(id, bit++, begins, ends, max, dryGrade, blocksConception, Collections.unmodifiableMap(effects));
            if (byId.put(id, spec) != null) throw new IllegalArgumentException("Duplicate condition id: " + id);
            specs.add(spec);
        }
        return new Table(List.copyOf(specs), Collections.unmodifiableMap(byId));
    }

    private ConditionData() {}
}
