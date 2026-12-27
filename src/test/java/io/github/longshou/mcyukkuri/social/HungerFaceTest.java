package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.social.HungerFace.Hold;
import io.github.longshou.mcyukkuri.social.HungerFace.State;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class HungerFaceTest {
    private static final Temperament TYPICAL = new Temperament(50, 50, 50, 50, 50);
    private static final Temperament CLEVER = new Temperament(75, 50, 50, 50, 50);
    private static final Temperament STEADY_BOLD = new Temperament(45, 50, 75, 50, 70);
    private static final Temperament TIMID_IMPULSIVE = new Temperament(35, 40, 15, 65, 15);
    private static final Temperament BOLD_STOIC = new Temperament(45, 60, 85, 40, 85);

    private static State state(float nutrition, float energy, float unease, boolean perceived,
                               int searchTicks, boolean fruitless, Temperament traits) {
        return new State(nutrition, energy, unease, perceived, searchTicks, fruitless, traits);
    }

    private static int stageRank(String face) {
        return switch (face) {
            case "look_down", "neutral", "thinking" -> 0;
            case "confused_small" -> 1;
            case "teary_frown" -> 2;
            case "teary" -> 3;
            default -> throw new AssertionError("Unexpected search face: " + face);
        };
    }

    @Test void neverReturnsClosedEyeDroolAndNeverOpenDroolsWithoutPerceivedFood() {
        var traitsList = List.of(TYPICAL, CLEVER, STEADY_BOLD, TIMID_IMPULSIVE, BOLD_STOIC);
        for (var traits : traitsList)
            for (float nutrition : new float[] {0, 5, 10, 15, 18, 25, 30, 45, 70})
                for (float energy : new float[] {5, 24, 25, 50, 95})
                    for (float unease : new float[] {0, 35, 50, 60, 90})
                        for (int ticks : new int[] {0, 60, 200, 400, 600})
                            for (boolean fruitless : new boolean[] {false, true})
                                for (boolean perceived : new boolean[] {false, true}) {
                                    String face = HungerFace.resolve(state(nutrition, energy, unease, perceived, ticks, fruitless, traits));
                                    assertNotEquals("drool", face, "closed-eye smiling drool is never used for hunger");
                                    if (!perceived) assertNotEquals("open_drool", face, "open_drool requires a perceived food");
                                }
    }

    @Test void earlySearchLookFollowsIntelligenceAndTemperament() {
        assertEquals("thinking", HungerFace.resolve(state(24, 90, 0, false, 0, false, CLEVER)));
        assertEquals("neutral", HungerFace.resolve(state(24, 90, 0, false, 0, false, STEADY_BOLD)));
        assertEquals("look_down", HungerFace.resolve(state(24, 90, 0, false, 0, false, TYPICAL)));
        assertEquals("look_down", HungerFace.resolve(state(45, 90, 0, false, 0, false, TIMID_IMPULSIVE)),
                "mild hunger tell still uses the search look before strain rises");
    }

    @Test void openDroolShowsOnlyWhenSpecificFoodIsPerceivedAndEnergyIsNotLow() {
        assertEquals("open_drool", HungerFace.resolve(state(18, 90, 0, true, 120, false, TYPICAL)));
        assertEquals("open_drool", HungerFace.resolve(state(6, 90, 40, true, 300, false, TYPICAL)));
        assertEquals("starved_white", HungerFace.resolve(state(1, 90, 40, true, 300, false, TYPICAL)), "at its limit the sight of food is too much");
        assertEquals("sleepy", HungerFace.resolve(state(18, 20, 0, true, 0, false, TYPICAL)));
        assertEquals("sleepy", HungerFace.resolve(state(18, 24, 0, false, 100, false, TYPICAL)));
    }

    @Test void searchWorsensMonotonicallyAcrossStagesWithHungerAndDuration() {
        var seen = new HashSet<String>();
        int last = -1;
        for (int t = 0; t <= 500; t += 10) {
            float nutrition = Math.max(0f, 22f - t * 0.04f);
            String face = HungerFace.resolve(state(nutrition, 90, 0, false, t, false, TYPICAL));
            int rank = stageRank(face);
            assertTrue(rank >= last, "face regressed from " + last + " to " + rank + " at t=" + t);
            last = rank;
            seen.add(face);
        }
        assertTrue(seen.containsAll(List.of("look_down", "confused_small", "teary_frown", "teary")),
                "expected all four stages, saw " + seen);
    }

    @Test void fruitlessSearchAndDistressWorsenTheFace() {
        assertEquals("look_down", HungerFace.resolve(state(22, 90, 0, false, 0, false, TYPICAL)));
        assertEquals("confused_small", HungerFace.resolve(state(22, 90, 0, false, 0, true, TYPICAL)),
                "remembered empty ground moves into confused_small");
        assertEquals("teary", HungerFace.resolve(state(26, 90, 60, false, 0, false, TYPICAL)),
                "distressed unease shows teary");
        assertEquals("teary", HungerFace.resolve(state(0, 90, 0, false, 0, false, BOLD_STOIC)),
                "starvation at nutrition 0 reaches teary even for the stoicest temper");
    }

    @Test void bandsShiftByPersonalityRatherThanSingleThresholds() {
        int timidConfused = firstTickAtStage(TIMID_IMPULSIVE, 1);
        int stoicConfused = firstTickAtStage(BOLD_STOIC, 1);
        int timidFrown = firstTickAtStage(TIMID_IMPULSIVE, 2);
        int stoicFrown = firstTickAtStage(BOLD_STOIC, 2);
        int timidTeary = firstTickAtStage(TIMID_IMPULSIVE, 3);
        int stoicTeary = firstTickAtStage(BOLD_STOIC, 3);
        assertTrue(timidConfused < stoicConfused, "timid/impulsive confused sooner: " + timidConfused + " vs " + stoicConfused);
        assertTrue(timidFrown < stoicFrown, "timid/impulsive frowns sooner: " + timidFrown + " vs " + stoicFrown);
        assertTrue(timidTeary < stoicTeary, "timid/impulsive teary sooner: " + timidTeary + " vs " + stoicTeary);
    }

    private static int firstTickAtStage(Temperament traits, int targetRank) {
        for (int t = 0; t <= 600; t++) {
            float nutrition = Math.max(0f, 22f - t * 0.03f);
            if (stageRank(HungerFace.resolve(state(nutrition, 90, 0, false, t, false, traits))) >= targetRank) return t;
        }
        throw new AssertionError("Stage " + targetRank + " never reached for " + traits);
    }

    @Test void holdKeepsGradualStagesForAtLeastTenTicksAndFlipsImmediatelyOnFoodSight() {
        var hold = new Hold();
        // Start just below the confused_small boundary at t=100, then cross it 2 ticks later.
        String first = hold.update(state(16f, 90, 0, false, 0, false, TYPICAL), 100);
        assertEquals("look_down", first);
        for (long tick = 101; tick < 100 + HungerFace.MIN_HOLD; tick++) {
            assertEquals("look_down", hold.update(state(15f, 90, 0, false, 60, false, TYPICAL), tick),
                    "gradual stage must hold for at least MIN_HOLD ticks (tick " + tick + ")");
        }
        assertEquals("confused_small", hold.update(state(15f, 90, 0, false, 60, false, TYPICAL), 100 + HungerFace.MIN_HOLD));

        // Seeing food switches immediately even 1 tick after a stage change, and losing sight drops open_drool at once.
        assertEquals("open_drool", hold.update(state(15f, 90, 0, true, 0, false, TYPICAL), 100 + HungerFace.MIN_HOLD + 1));
        assertNotEquals("open_drool", hold.update(state(15f, 90, 0, false, 62, false, TYPICAL), 100 + HungerFace.MIN_HOLD + 2));
    }

    @Test void everyResolvedFaceExistsOnEveryModel() throws Exception {
        Set<String> produced = new HashSet<>();
        for (var traits : List.of(TYPICAL, CLEVER, STEADY_BOLD, TIMID_IMPULSIVE, BOLD_STOIC))
            for (float nutrition : new float[] {0, 8, 14, 24})
                for (float energy : new float[] {15, 90})
                    for (boolean perceived : new boolean[] {false, true})
                        produced.add(HungerFace.resolve(state(nutrition, energy, 0, perceived, 0, false, traits)));
        assertEquals(Set.of("look_down", "neutral", "thinking", "confused_small", "teary_frown", "teary", "sleepy", "open_drool",
                        "starved_white"),
                produced);
        try (var in = HungerFaceTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/face_library.json")) {
            var root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var model : root.getAsJsonObject("models").entrySet()) {
                var selectable = new HashSet<String>();
                for (var id : model.getValue().getAsJsonObject().getAsJsonArray("selectable")) selectable.add(id.getAsString());
                for (var face : produced) assertTrue(selectable.contains(face), model.getKey() + " lacks " + face);
            }
        }
    }
}
