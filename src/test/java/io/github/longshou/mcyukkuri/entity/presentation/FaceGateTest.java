package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.entity.presentation.FaceGate.Temper;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import org.junit.jupiter.api.Test;

class FaceGateTest {
    /** The usual temper; a clinging, impulsive one (slowest to recover); a detached, composed one (fastest), per the F 6.1 ruling. */
    private static final Temper TYPICAL = new Temper(50, 50, 0), ATTACHED = new Temper(90, 10, 0), CAREFREE = new Temper(5, 95, 0);

    private static String show(FaceGate gate, String want, long now, Temper t) { return gate.limit(want, true, false, now, t); }

    /** The first tick at which a requested smile is let through after the body cried at tick 0. */
    private static long passes(Temper t, String want) {
        var gate = new FaceGate();
        show(gate, "cry", 0, t);
        for (long now = 1; now < 6000; now++) if (show(gate, want, now, t).equals(want)) return now;
        return Long.MAX_VALUE;
    }

    /** How far a treat raises the ceiling of a body that has just cried. */
    private static float lift(Temper t) {
        var plain = new FaceGate();
        show(plain, "cry", 0, t);
        var fed = new FaceGate();
        show(fed, "cry", 0, t);
        fed.boost(.4f, 1, t);
        return fed.ceiling(2, t) - plain.ceiling(2, t);
    }

    @Test void aBodyThatFeltNothingShowsWhatItWants() {
        var gate = new FaceGate();
        for (var face : new String[] {"happy", "sparkle", "smug", "closed_smile", "neutral", "teary"}) assertEquals(face, show(gate, face, 10, TYPICAL));
    }

    @Test void peekShowsWhatTheGateWouldWithoutRemembering() {
        var gate = new FaceGate();
        show(gate, "cry", 0, TYPICAL);
        assertEquals(gate.limit("happy", false, false, 1, TYPICAL), gate.peek("happy", 1, TYPICAL));
        assertEquals("neutral", gate.peek("neutral", 1, TYPICAL), "a plain face passes");
        assertEquals("happy", new FaceGate().peek("happy", 1, TYPICAL), "nothing remembered: every face passes");
    }

    @Test void aCryIsNotFollowedByBeaming() {
        var gate = new FaceGate();
        show(gate, "cry", 100, TYPICAL);
        String shown = show(gate, "happy", 101, TYPICAL);
        assertNotEquals("happy", shown);
        assertTrue(FaceMood.valence(shown) < 0, "a plain or sad face, not a smile: " + shown);
    }

    @Test void theCeilingRisesWithTimeUntilTheSmileComes() {
        long closed = passes(TYPICAL, "closed_smile"), happy = passes(TYPICAL, "happy");
        assertTrue(closed > 100 && closed < happy, closed + " then " + happy);
        assertTrue(happy < 6000, "it recovers");
    }

    @Test void theAttachedAndImpulsiveRecoverSlowerThanTheCarefree() {
        assertTrue(passes(ATTACHED, "closed_smile") > passes(TYPICAL, "closed_smile"));
        assertTrue(passes(TYPICAL, "closed_smile") > passes(CAREFREE, "closed_smile"));
        assertTrue(passes(CAREFREE, "happy") < passes(ATTACHED, "happy"), "the carefree beam sooner than the attached");
    }

    @Test void selfControlShortensTheRecoveryAndAttachmentAndUneaseLengthenIt() {
        assertTrue(passes(new Temper(50, 90, 0), "closed_smile") < passes(new Temper(50, 10, 0), "closed_smile"), "self-control shortens");
        assertTrue(passes(new Temper(90, 50, 0), "closed_smile") > passes(new Temper(10, 50, 0), "closed_smile"), "attachment lengthens");
        assertTrue(Math.abs(FaceGate.recovery(50, 50, 0) - 1) < 1e-6, "the usual temper recovers in the usual time");
        assertTrue(Math.abs(FaceGate.recovery(0, 100, 0) - FaceGate.FASTEST) < 1e-6 && Math.abs(FaceGate.recovery(100, 0, 100) - FaceGate.SLOWEST) < 1e-6);
    }

    @Test void aLadderStepLiftsTheLowSoTheNextRungShowsAtOnce() {
        var gate = new FaceGate();
        show(gate, "cry", 0, ATTACHED);
        assertNotEquals("closed_smile", show(gate, "closed_smile", 1, ATTACHED));
        gate.lift("teary_smile", 2, ATTACHED);
        assertEquals("closed_smile", show(gate, "closed_smile", 3, ATTACHED));
        gate.lift("closed_smile", 4, ATTACHED);
        assertEquals("open_smile", show(gate, "open_smile", 5, ATTACHED));
        gate.lift("open_smile", 6, ATTACHED);
        assertEquals("happy", show(gate, "happy", 7, ATTACHED));
        gate.lift("cry", 8, ATTACHED);
        assertEquals("happy", show(gate, "happy", 9, ATTACHED), "a lift never lowers the memory");
    }

    @Test void anUneasyBodyIsSlowerThanACalmOne() {
        assertTrue(passes(new Temper(50, 50, 90), "closed_smile") > passes(TYPICAL, "closed_smile"));
    }

    @Test void theLadderRisesOneRungAtATime() {
        var gate = new FaceGate();
        show(gate, "cry", 0, TYPICAL);
        float last = -2;
        var seen = new HashSet<String>();
        for (long now = 1; now < 3000; now++) {
            String shown = show(gate, "happy", now, TYPICAL);
            float v = FaceMood.valence(shown);
            assertTrue(v >= last, "never back down while nothing new lowers it: " + shown + " at " + now);
            last = v;
            seen.add(shown);
        }
        assertTrue(seen.size() >= 3, "it passes through the rungs: " + seen);
        assertEquals("happy", show(gate, "happy", 3000, TYPICAL), "and ends on the face it wanted");
    }

    @Test void aSubstituteHoldsAtLeastItsMinimum() {
        var gate = new FaceGate();
        show(gate, "cry", 0, CAREFREE);
        String first = show(gate, "happy", 1, CAREFREE);
        long changed = -1;
        for (long now = 2; now < 4000 && changed < 0; now++) if (!show(gate, "happy", now, CAREFREE).equals(first)) changed = now;
        assertTrue(changed - 1 >= FaceGate.MIN_HOLD || changed < 0, "held " + (changed - 1));
    }

    @Test void onlyUpwardJumpsAreLimited() {
        var gate = new FaceGate();
        show(gate, "closed_smile", 0, TYPICAL);
        assertEquals("cry", show(gate, "cry", 1, TYPICAL));
        assertEquals("horrified", show(gate, "horrified", 2, TYPICAL));
    }

    @Test void aDampedSmileFallsToAPlainFaceNotTheWorkFace() {
        var gate = new FaceGate();
        show(gate, "teary", 0, TYPICAL);
        assertEquals("neutral", show(gate, "closed_smile", 1, TYPICAL), "the nearest calmer look, never pursed (E3)");
        assertEquals("neutral", gate.peek("closed_smile", 1, TYPICAL));
    }

    @Test void aPlainFaceAfterTheCryIsNotMadeSadButASmileIs() {
        var gate = new FaceGate();
        show(gate, "teary", 0, TYPICAL);
        assertEquals("neutral", show(gate, "neutral", 1, TYPICAL));
        assertNotEquals("closed_smile", show(gate, "closed_smile", 2, TYPICAL));
    }

    @Test void aPlainFaceAlwaysPassesEvenWhileTheGateIsActing() {
        var gate = new FaceGate();
        show(gate, "cry", 0, ATTACHED);
        assertNotEquals("closed_smile", show(gate, "closed_smile", 1, ATTACHED));
        for (var plain : new String[] {"sleep", "yawn", "neutral", "chewing_closed", "pursed"})
            assertEquals(plain, show(gate, plain, 2, ATTACHED), plain);
    }

    @Test void aPhysicalStatePassesAndStillFeedsTheMemory() {
        var gate = new FaceGate();
        assertEquals("cry", gate.limit("cry", true, true, 0, TYPICAL));
        assertEquals("happy", gate.limit("happy", true, true, 1, TYPICAL), "exempt faces pass");
        assertNotEquals("happy", show(gate, "happy", 2, TYPICAL), "the memory of the pain stays");
    }

    @Test void aBodyStateIsNotAFeeling() {
        var gate = new FaceGate();
        gate.limit("teary", false, false, 0, TYPICAL);
        assertEquals("happy", show(gate, "happy", 1, TYPICAL), "a hungry face leaves no low");
    }

    @Test void aPantIsNotAFeeling() {
        var gate = new FaceGate();
        assertEquals("teary_pant", gate.limit("teary_pant", false, true, 0, TYPICAL), "a calm body out of breath shows the exhaust face");
        assertEquals("happy", show(gate, "happy", 1, TYPICAL), "the pant is a body state and leaves no low (T1)");
    }

    @Test void veryGoodFoodLiftsTheCeilingForAWhileLessForTheComposed() {
        var plain = new FaceGate();
        show(plain, "teary", 0, TYPICAL);
        String without = show(plain, "happy", 5, TYPICAL);
        var fed = new FaceGate();
        show(fed, "teary", 0, TYPICAL);
        fed.boost(.4f, 4, TYPICAL);
        String with = show(fed, "happy", 5, TYPICAL);
        assertTrue(FaceMood.valence(with) > FaceMood.valence(without), with + " over " + without);
        var composed = new Temper(50, 100, 0);
        assertTrue(lift(composed) < lift(TYPICAL) && lift(TYPICAL) < lift(new Temper(50, 0, 0)), "less for the self-controlled");
        assertEquals("happy", show(fed, "happy", 4 + FaceGate.BOOST_TICKS + 4000, TYPICAL), "and it wears off into the normal recovery");
    }

    @Test void theMemoryNeverSinksBelowItsCapAndTheCeilingStaysInRange() {
        var gate = new FaceGate();
        show(gate, "cry", 0, ATTACHED);
        assertTrue(gate.low(0, ATTACHED) >= FaceGate.LOW_CAP - 1e-6);
        for (var t : new Temper[] {TYPICAL, ATTACHED, CAREFREE}) {
            assertTrue(gate.ceiling(0, t) <= 1 && gate.ceiling(0, t) > -1);
            assertEquals(1f, gate.ceiling(1_000_000, t));
        }
    }

    @Test void theLowMoodPicksTheLowestRung() {
        var angry = new FaceGate();
        var slowest = new Temper(100, 0, 100);
        show(angry, "angry_stare", 0, slowest);
        assertEquals("hmph", show(angry, "happy", 1, slowest), "the angry stare is a shallower low than the mildest to recover cannot rise from at once");
        var afraid = new FaceGate();
        show(afraid, "horrified", 0, ATTACHED);
        assertEquals("confused_small", show(afraid, "happy", 1, ATTACHED));
        var sad = new FaceGate();
        show(sad, "cry", 0, ATTACHED);
        assertEquals("side_teary", show(sad, "happy", 1, ATTACHED));
    }

    @Test void everyRungIsAnExistingFaceOfEveryModel() throws Exception {
        var ladder = new HashSet<>(FaceGate.UPPER);
        ladder.addAll(FaceGate.FLOOR.values());
        try (var in = FaceGateTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/face_library.json")) {
            var root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var model : root.getAsJsonObject("models").entrySet()) {
                var selectable = new HashSet<String>();
                for (var id : model.getValue().getAsJsonObject().getAsJsonArray("selectable")) selectable.add(id.getAsString());
                for (var rung : ladder) assertTrue(selectable.contains(rung), model.getKey() + " lacks " + rung);
            }
        }
    }

    @Test void theLadderRisesAndFloorsSitBelowIt() {
        float last = -1;
        for (var face : FaceGate.UPPER) {
            assertTrue(FaceMood.valence(face) >= last, face);
            last = FaceMood.valence(face);
        }
        for (var floor : FaceGate.FLOOR.values()) assertTrue(FaceMood.valence(floor) <= FaceMood.valence(FaceGate.UPPER.getFirst()), floor);
    }

    /** The face a broken mind holds is exempt from the gate in the arbiter, so it must read as no mood at all (never a smile, never a rung). */
    @Test void theBrokenMindsHeldFaceIsPlainAndExistsInEveryModel() throws Exception {
        String held = StateOverrides.face("seizure");
        assertEquals(FaceMood.NEUTRAL, FaceMood.of(held));
        assertEquals(0f, FaceMood.valence(held));
        assertTrue(FaceMood.calming(held, FaceTier.Tier.LONG).isEmpty());
        assertEquals(FaceMood.NEUTRAL, FaceMood.of("blank_happy"), "the old held smile reads as nothing now: nothing shows it any more");
        try (var in = FaceGateTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/face_library.json")) {
            var root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var model : root.getAsJsonObject("models").entrySet()) {
                var selectable = new HashSet<String>();
                for (var id : model.getValue().getAsJsonObject().getAsJsonArray("selectable")) selectable.add(id.getAsString());
                assertTrue(selectable.contains(held), model.getKey() + " lacks " + held);
            }
        }
    }
}
