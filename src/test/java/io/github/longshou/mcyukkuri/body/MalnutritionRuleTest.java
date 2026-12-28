package io.github.longshou.mcyukkuri.body;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MalnutritionRuleTest {
    private static final ConditionData.Spec SPEC = new ConditionData.Spec(
            MalnutritionRule.ID, 0, 20f, 15f, 100f, 2, true, Map.of());
    private final MalnutritionRule rule = new MalnutritionRule();

    private static ConditionRule.Inputs in(float nut, boolean sleep, boolean pred, boolean def, boolean care) {
        return new ConditionRule.Inputs(nut, 80f, sleep, pred, def, care);
    }

    @Test void briefMealGapStaysHealthyWhileLongHungerCrossesOnset() {
        float fiveMin = rule.deltaPerMinute(in(20f, false, false, false, false)) * 5f;
        assertEquals(4.5f, fiveMin, 1e-4f);
        assertTrue(fiveMin < SPEC.begins());

        float oneDayLow = rule.deltaPerMinute(in(20f, false, false, false, false)) * 20f;
        assertEquals(18f, oneDayLow, 1e-4f);
        assertTrue(oneDayLow + fiveMin > SPEC.begins());

        float starvingHalfDay = rule.deltaPerMinute(in(5f, false, false, false, false)) * 10f;
        assertEquals(20f, starvingHalfDay, 1e-4f);
        assertEquals(starvingHalfDay * 0.5f, rule.deltaPerMinute(in(5f, true, false, false, false)) * 10f, 1e-4f);
    }

    @Test void predatorsAccumulateOnlyBelowTwentyFiveAndIgnorePoorFood() {
        assertEquals(0f, rule.deltaPerMinute(in(30f, false, true, false, false)));
        assertEquals(0.45f, rule.deltaPerMinute(in(20f, false, true, false, false)), 1e-5f);
        assertEquals(1.0f, rule.deltaPerMinute(in(5f, false, true, false, false)), 1e-5f);
        assertEquals(0f, rule.foodDelta(0f, new ConditionRule.FoodEvent(true, true, true, false),
                in(40f, false, true, false, false), SPEC));
    }

    @Test void poorFoodCapsJustPastOnsetAndNeverSpiralsDeeper() {
        var grass = new ConditionRule.FoodEvent(true, false, false, false);
        var scrap = new ConditionRule.FoodEvent(false, true, false, false);
        var waste = new ConditionRule.FoodEvent(false, false, true, false);
        var ordinary = in(60f, false, false, false, false);

        assertEquals(0.35f, rule.foodDelta(0f, grass, ordinary, SPEC), 1e-5f);
        assertEquals(0.8f, rule.foodDelta(0f, scrap, ordinary, SPEC), 1e-5f);
        assertEquals(2.0f, rule.foodDelta(0f, waste, ordinary, SPEC), 1e-5f);
        assertEquals(1.0f, rule.foodDelta(24f, waste, ordinary, SPEC), 1e-5f);
        assertEquals(0f, rule.foodDelta(25f, waste, ordinary, SPEC), 1e-5f);
        assertEquals(0f, rule.foodDelta(40f, grass, ordinary, SPEC), 1e-5f);
    }

    @Test void grassFedMeadowAdultStaysBelowOnsetAcrossFiveDays() {
        float load = 0f;
        var grass = new ConditionRule.FoodEvent(true, false, false, false);
        for (int day = 0; day < 5; day++) {
            // 12 grass bites/day, roughly half time >=50 recovering and half time 35..50 neutral, 1/3 asleep.
            for (int bite = 0; bite < 12; bite++) {
                load = Math.clamp(load + rule.foodDelta(load, grass, in(55f, false, false, false, false), SPEC), 0f, 100f);
            }
            load = Math.clamp(load + rule.deltaPerMinute(in(60f, false, false, false, false)) * 7f, 0f, 100f);
            load = Math.clamp(load + rule.deltaPerMinute(in(60f, true, false, false, false)) * 4f, 0f, 100f);
            assertFalse(ConditionData.nextActive(SPEC, load, false), "day " + day + " load=" + load);
        }
    }

    @Test void birthSpikesCrossOnsetAndStemDeficitHitsHarder() {
        assertTrue(MalnutritionRule.AFTERMATH_SPIKE >= SPEC.begins());
        assertEquals(0f, MalnutritionRule.stemDrawSpike(20f, 0f, 60f), 1e-5f);
        assertEquals(8f, MalnutritionRule.stemDrawSpike(20f, 0f, 40f), 1e-5f);
        assertEquals(18f, MalnutritionRule.stemDrawSpike(20f, 10f, 0f), 1e-5f);

        assertTrue(MalnutritionRule.liveBirthSpike(1, 100f) >= SPEC.begins());
        assertTrue(MalnutritionRule.liveBirthSpike(3, 10f) > MalnutritionRule.liveBirthSpike(1, 100f));
        assertTrue(MalnutritionRule.EARLY_FALL_SPIKE >= SPEC.begins());
        assertTrue(MalnutritionRule.crowdedStalkSpike(4, 4) >= SPEC.begins());
        assertTrue(MalnutritionRule.crowdedStalkSpike(5, 5) > MalnutritionRule.crowdedStalkSpike(4, 4));
        assertTrue(MalnutritionRule.crowdedStalkSpike(3, 9) <= SPEC.max());
        assertTrue(MalnutritionRule.persistentCause(MalnutritionRule.CAUSE_EARLY_FALL));
        assertTrue(MalnutritionRule.persistentCause(MalnutritionRule.CAUSE_CROWDED_STALK));
        assertFalse(MalnutritionRule.persistentCause("hunger"));
    }

    @Test void recoveryRequiresFedStateAndRespectsSleepCareAndDeficiency() {
        assertEquals(0f, rule.deltaPerMinute(in(49f, false, false, false, true)));
        assertEquals(-0.5f, rule.deltaPerMinute(in(60f, false, false, false, false)), 1e-5f);
        assertEquals(-1.0f, rule.deltaPerMinute(in(80f, false, false, false, false)), 1e-5f);
        assertEquals(-1.0f * 1.4f, rule.deltaPerMinute(in(80f, true, false, false, false)), 1e-5f);
        assertEquals(-1.0f * 1.5f, rule.deltaPerMinute(in(80f, false, false, false, true)), 1e-5f);
        assertEquals(-1.0f * 0.7f, rule.deltaPerMinute(in(80f, false, false, true, false)), 1e-5f);
    }
}
