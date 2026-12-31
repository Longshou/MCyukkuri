package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The body-state override table against the literal mapping the arbiter carried before it. The old mapping below exists only here:
 * the arbiter reads the table, so this test is what keeps the visible face and clip of every state exactly what they were.
 */
class StateOverridesTest {
    private static final List<String> POSES = List.of("NONE", "LIFT", "GRIP", "SLIDE", "RUB", "ROLL", "SUPINE", "PIN",
            "FIXED", "WRAPPED", "HOOK", "RUMP", "VIBRATE", "BOX", "ASSIST", "HAT_REMOVE", "HAT_RETURN");

    // ---- the old mapping, kept only as the oracle ----

    /** The face of an operation pose with no answer showing (the arbiter's old switch; its reaction branches are unchanged code). */
    private static String oldOperationFace(String pose) {
        return switch (pose) {
            case "HAT_REMOVE" -> "teary";
            case "HAT_RETURN", "RUB" -> "closed_smile";
            case "FIXED" -> "squeezed_frown";
            case "WRAPPED", "HOOK" -> "open_cry";
            case "VIBRATE", "BOX" -> "surprise";
            case "GRIP" -> "squeezed_sob";
            case "ASSIST" -> "cry";
            case "SLIDE" -> "impact_teary";
            case "ROLL" -> "flick_dull";
            default -> "surprise";
        };
    }

    private static String oldCarriedFace(boolean owned, double dread, float unease, double tie) {
        if (!owned) return "surprise";
        if (dread >= .60) return "open_cry";
        if (dread >= .12 || unease >= 50) return "teary_frown";
        return tie >= .5 && unease < 30 ? "closed_smile" : "neutral";
    }

    private static String oldPinnedFace(float held) {
        return held < 0 ? "" : held < 10 ? "impact_teary" : "open_cry";
    }

    private static String oldWaterFace(boolean aquatic, String phase) {
        if (aquatic) return switch (phase) {
            case "IMPACT" -> "surprise";
            case "EXHAUSTED" -> "teary_pant";
            case "RECOVER" -> "closed_smile";
            default -> "neutral";
        };
        return switch (phase) {
            case "IMPACT", "STRUGGLE" -> "horrified";
            case "EXHAUSTED" -> "open_cry";
            case "RECOVER" -> "teary";
            default -> "horrified";
        };
    }

    // ---- the table against the oracle ----

    @Test void everyOperationPoseKeepsItsOldFace() {
        for (var pose : POSES) if (!pose.equals("LIFT") && !pose.equals("RUMP"))
            assertEquals(oldOperationFace(pose), StateOverrides.face(StateOverrides.operationState(pose)), pose);
    }

    @Test void theRumpCriesWhenHurtAndIsShyOtherwise() {
        assertEquals("cry", StateOverrides.face("operation.rump_hurting"));
        assertEquals("ashamed", StateOverrides.face("operation.rump_shy"));
    }

    @Test void everyCarriedHandKeepsItsOldAnswer() {
        double[] dreads = {-0.1, 0, .119, .12, .3, .599, .60, 1};
        float[] uneases = {0, 29.9f, 30, 49.9f, 50, 100};
        double[] ties = {0, .499, .5, 1};
        for (boolean owned : new boolean[] {false, true})
            for (double dread : dreads)
                for (float unease : uneases)
                    for (double tie : ties) {
                        String state = StateOverrides.carriedState(owned, dread, unease, tie);
                        assertEquals(oldCarriedFace(owned, dread, unease, tie), StateOverrides.face(state),
                                "owned=" + owned + " dread=" + dread + " unease=" + unease + " tie=" + tie);
                    }
    }

    @Test void everyHoldClockKeepsItsOldFaceAndClip() {
        for (float held : new float[] {-1, 0, 9.9f, 10, 10.1f, 400}) {
            String state = StateOverrides.pinnedState(held);
            assertTrue(state.isEmpty() || state.startsWith("pinned."));
            assertEquals(oldPinnedFace(held), state.isEmpty() ? "" : StateOverrides.face(state), "held=" + held);
            assertEquals(state.isEmpty() ? "" : "struggle", state.isEmpty() ? "" : StateOverrides.clip(state), "held=" + held);
        }
    }

    @Test void deliberateSwimKeepsItsOldFaces() {
        for (boolean aquatic : new boolean[] {false, true})
            for (var phase : List.of("IDLE", "IMPACT", "STRUGGLE", "EXHAUSTED", "RECOVER", "UNKNOWN"))
                assertEquals(oldWaterFace(aquatic, phase), StateOverrides.waterFace(aquatic, phase, false), aquatic + " " + phase);
    }

    @Test void startledSwimmerStrugglesAndRecoversWithoutSmiling() {
        for (boolean aquatic : new boolean[] {false, true})
            for (var phase : List.of("IDLE", "IMPACT", "STRUGGLE", "EXHAUSTED", "RECOVER", "UNKNOWN")) {
                String expected = switch (phase) {
                    case "STRUGGLE" -> "horrified";
                    case "RECOVER" -> "teary";
                    default -> oldWaterFace(aquatic, phase);
                };
                assertEquals(expected, StateOverrides.waterFace(aquatic, phase, true), aquatic + " " + phase);
            }
    }

    @Test void everyClipFallbackKeepsItsOldFace() {
        var old = Map.ofEntries(
                Map.entry("sumo_ready", "smug"), Map.entry("sumo_win", "smug"), Map.entry("cough_mukyu", "teary"),
                Map.entry("sneeze_c", "neutral"), Map.entry("cold_thaw", "cold"), Map.entry("cold_curl", "cold"),
                Map.entry("stamp", "angry"), Map.entry("reject_or_spit", "distaste_grimace"), Map.entry("spit_alone", "distaste_grimace"),
                Map.entry("braid_eat", "look_down"), Map.entry("braid_eat_bin", "look_down"),
                Map.entry("bin_sniff", "neutral"), Map.entry("bin_nose_in", "neutral"), Map.entry("bin_nose_in_tail", "neutral"),
                Map.entry("home_declare", "smug"), Map.entry("home_declare_timid", "smug"), Map.entry("proud", "smug"), Map.entry("boat_cargo_fetch", "pursed"));
        for (var entry : old.entrySet()) assertEquals(entry.getValue(), StateOverrides.clipFace(entry.getKey()), entry.getKey());
        assertThrows(IllegalStateException.class, () -> StateOverrides.clipFace("waddle"));
    }

    @Test void exemptionFollowsTheOldPhysicalAndTakeoverSources() {
        for (var state : List.of("stiff", "seizure", "breathless", "death", "pain", "spicy", "chilled")) assertTrue(StateOverrides.bypass(state), state);
        for (var state : StateOverrides.order())
            if (state.startsWith("operation.") || state.startsWith("carried.") || state.startsWith("pinned."))
                assertTrue(StateOverrides.bypass(state), state);
        for (var state : List.of("panic", "panic.flight", "panic.cornered", "shell", "agitation",
                "water.impact", "water.struggle", "water.exhausted", "water.other")) assertTrue(StateOverrides.bypass(state), state);
        assertFalse(StateOverrides.bypass("water.recover"), "a recovering body is not a takeover");
        for (var state : List.of("aftermath.teary", "aftermath.blank", "weak", "tired.sleepy", "tired.teary", "rest"))
            assertFalse(StateOverrides.bypass(state), state);
        assertFalse(StateOverrides.bypass("goal.someone"), "a source that is not a state is never exempt");
    }

    @Test void theChainHeadsAreTheOldOnes() {
        var order = StateOverrides.order();
        assertEquals(List.of("stiff", "seizure"), order.subList(0, 2), "the cold and the broken mind still come before every hold");
        assertEquals(60, order.size());
        assertEquals("mouth_full_worried", StateOverrides.face("operation.cheeks_full"));
        assertEquals("squeezed_sob", StateOverrides.face("operation.gushing"), "the pool of filling is laid in this mouth (YukkuriRenderer)");
        assertEquals("teary_frown", StateOverrides.face("operation.gushed"));
        assertEquals("teary_pant", StateOverrides.face("operation.grip_spent"), "between two bursts of a struggle (YukkuriRenderer)");
        assertEquals("sleep", StateOverrides.face("sleep"));
        assertEquals("teary_sleep", StateOverrides.face("sleep.teary"));
        assertTrue(StateOverrides.bypass("sleep"));
        assertTrue(StateOverrides.bypass("sleep.teary"));
        var full = order.indexOf("mouth.full");
        var fullWorried = order.indexOf("mouth.full_worried");
        for (var above : List.of("pain", "spicy", "chilled", "water.flight", "water.other")) assertTrue(order.indexOf(above) < full, above + " outranks the full mouth");
        for (var below : List.of("aftermath.teary", "weak", "tired.sleepy", "rest")) {
            assertTrue(full < order.indexOf(below), "the full mouth outranks " + below);
            assertTrue(fullWorried < order.indexOf(below), "the worried full mouth outranks " + below);
            assertTrue(order.indexOf("mouth.full_ashamed") < order.indexOf(below) && order.contains("mouth.full_ashamed"), "the caught full mouth outranks " + below);
            assertTrue(order.indexOf("mouth.grip") < order.indexOf(below), "holding food outranks " + below);
        }
        assertEquals("mouth_full", StateOverrides.face("mouth.full"));
        assertEquals("mouth_full_worried", StateOverrides.face("mouth.full_worried"));
        assertEquals("pursed", StateOverrides.face("mouth.grip"));
        assertTrue(StateOverrides.bypass("mouth.grip"));
        assertEquals("horrified", StateOverrides.face("mouth.open_troubled"));
        assertEquals("open_smile", StateOverrides.face("mouth.open_calm"));
        assertFalse(StateOverrides.bypass("mouth.full"));
        assertFalse(StateOverrides.bypass("mouth.full_worried"));
        assertFalse(StateOverrides.bypass("mouth.open_troubled"));
        assertFalse(StateOverrides.bypass("mouth.open_calm"));
        assertEquals("winded_heavy", StateOverrides.face("breathless"), "a calm body out of breath pants without tears, never the work face (E3)");
        // The instant of a hit (E12) outranks effort, a held reaction and every body state below the hold of a pin, and passes the gate.
        assertEquals("impact_teary", StateOverrides.face("struck.wound"));
        assertEquals("impact", StateOverrides.face("struck.knock"));
        for (var hit : List.of("struck.wound", "struck.knock")) {
            assertTrue(StateOverrides.bypass(hit), hit);
            assertTrue(order.indexOf("pinned.held") < order.indexOf(hit) && order.indexOf(hit) < order.indexOf("breathless"), hit + " comes just before breathless");
        }
    }
}
