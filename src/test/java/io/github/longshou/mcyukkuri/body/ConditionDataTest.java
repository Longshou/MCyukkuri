package io.github.longshou.mcyukkuri.body;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConditionDataTest {
    private static ConditionData.Table loadBundled() throws Exception {
        try (var stream = ConditionDataTest.class.getResourceAsStream("/data/mcyukkuri/yukkuri_body/conditions.json")) {
            assertNotNull(stream, "conditions.json must exist on test classpath");
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return ConditionData.parse(JsonParser.parseReader(reader).getAsJsonObject());
            }
        }
    }

    @Test void bundledTableDefinesUngradedMalnutritionWithDryGradeTwo() throws Exception {
        ConditionData.Table table = loadBundled();
        ConditionData.Spec spec = table.get(MalnutritionRule.ID);
        assertNotNull(spec);
        assertEquals(20f, spec.begins());
        assertEquals(15f, spec.ends());
        assertEquals(100f, spec.max());
        assertEquals(2, spec.dryGrade());
        assertTrue(spec.blocksConception());
        assertEquals(ConditionData.Effects.NONE, table.compose(Map.of(MalnutritionRule.ID, 19.5f), 0));
    }

    @Test void hysteresisPreventsFlickerBetweenEndsAndBegins() throws Exception {
        ConditionData.Spec spec = loadBundled().get(MalnutritionRule.ID);
        assertFalse(ConditionData.nextActive(spec, 19.99f, false));
        assertTrue(ConditionData.nextActive(spec, 20.0f, false));
        assertTrue(ConditionData.nextActive(spec, 15.0f, true));
        assertFalse(ConditionData.nextActive(spec, 14.99f, true));
    }

    @Test void effectsLerpSmoothlyFromMildestToWorstWhileActive() throws Exception {
        ConditionData.Table table = loadBundled();
        int mask = table.maskOf(MalnutritionRule.ID);

        var mild = table.compose(Map.of(MalnutritionRule.ID, 20f), mask);
        assertEquals(0.95f, mild.walk(), 1e-5f);
        assertEquals(1.10f, mild.energyDrain(), 1e-5f);
        assertEquals(0.85f, mild.growth(), 1e-5f);
        assertEquals(1.00f, mild.heal(), 1e-5f);
        assertEquals(0.70f, mild.regen(), 1e-5f);
        assertEquals(0.00f, mild.unease(), 1e-5f);
        assertEquals(-0.05f, mild.mood(), 1e-5f);
        assertEquals(0.00f, mild.hungerBonus(), 1e-5f);
        assertEquals(2, mild.dryGrade());
        assertTrue(mild.blocksConception());

        var mid = table.compose(Map.of(MalnutritionRule.ID, 60f), mask);
        assertEquals(0.875f, mid.walk(), 1e-5f);
        assertEquals(1.275f, mid.energyDrain(), 1e-5f);
        assertEquals(0.60f, mid.growth(), 1e-5f);
        assertEquals(0.665f, mid.heal(), 1e-5f);
        assertEquals(0.35f, mid.regen(), 1e-5f);
        assertEquals(0.60f, mid.unease(), 1e-5f);
        assertEquals(-0.10f, mid.mood(), 1e-5f);
        assertEquals(5.00f, mid.hungerBonus(), 1e-5f);

        var worst = table.compose(Map.of(MalnutritionRule.ID, 100f), mask);
        assertEquals(0.80f, worst.walk(), 1e-5f);
        assertEquals(1.45f, worst.energyDrain(), 1e-5f);
        assertEquals(0.35f, worst.growth(), 1e-5f);
        assertEquals(0.33f, worst.heal(), 1e-5f);
        assertEquals(0.00f, worst.regen(), 1e-5f);
        assertEquals(1.20f, worst.unease(), 1e-5f);
        assertEquals(-0.15f, worst.mood(), 1e-5f);
        assertEquals(10.00f, worst.hungerBonus(), 1e-5f);
    }

    @Test void multipleConditionsComposeCleanly() {
        String json = """
                {
                  "format": 1,
                  "conditions": [
                    {"id": "a", "begins": 20, "ends": 15, "max": 100, "look": {"dry_grade": 2}, "blocks_conception": true,
                     "effects": {"walk": [0.9, 0.8], "unease": [0.5, 1.0]}},
                    {"id": "b", "begins": 10, "ends": 5, "max": 100, "look": {"dry_grade": 0}, "blocks_conception": false,
                     "effects": {"walk": [0.9, 0.5], "unease": [0.2, 0.6]}}
                  ]
                }
                """;
        var table = ConditionData.parse(JsonParser.parseString(json).getAsJsonObject());
        int mask = table.maskOf("a") | table.maskOf("b");
        var composed = table.compose(Map.of("a", 100f, "b", 100f), mask);
        assertEquals(0.40f, composed.walk(), 1e-5f);
        assertEquals(1.60f, composed.unease(), 1e-5f);
        assertEquals(2, composed.dryGrade());
        assertTrue(composed.blocksConception());
    }
}
