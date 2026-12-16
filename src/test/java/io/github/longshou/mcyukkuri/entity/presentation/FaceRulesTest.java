package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Ask;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Gate;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Mood;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Temper;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Tier;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class FaceRulesTest {
    @Test void aLiteralKeepsTheTierItAlreadySatIn() {
        assertEquals(Tier.SHORT, Tier.ofTicks(14));
        assertEquals(Tier.SHORT, Tier.ofTicks(60));
        assertEquals(Tier.MEDIUM, Tier.ofTicks(61));
        assertEquals(Tier.MEDIUM, Tier.ofTicks(130));
        assertEquals(Tier.LONG, Tier.ofTicks(131));
    }

    @Test void holdStaysInItsRangeAndGrowsWithTheLean() {
        for (var tier : Tier.values()) for (int seed : new int[] {0, 1, 12345, 0xFFFF, -77}) {
            int last = 0;
            for (int i = 0; i <= 10; i++) {
                int hold = FaceRules.hold(tier, i / 10f, seed);
                assertTrue(hold >= tier.lo && hold <= tier.hi, tier + " " + hold);
                assertTrue(hold >= last, "monotone in the lean: " + tier + " seed " + seed);
                last = hold;
            }
        }
    }

    @Test void theHitFaceStaysInItsBandAboveTheReadingFloorAndGrowsWithTheLean() {
        for (int seed : new int[] {0, 1, 12345, 0xFFFF, -77}) {
            int last = 0;
            for (int i = 0; i <= 10; i++) {
                int beat = FaceRules.struckSpan(i / 10f, seed);
                assertTrue(beat >= 12 && beat <= 24, "beat " + beat);
                assertTrue(beat >= last, "monotone in the lean, seed " + seed);
                last = beat;
            }
        }
    }

    @Test void theBandsAreTheValuesOfHoldsJson() {
        assertEquals(30, Tier.SHORT.lo); assertEquals(60, Tier.SHORT.hi); assertEquals(20, Tier.SHORT.tail());
        assertEquals(70, Tier.MEDIUM.lo); assertEquals(130, Tier.MEDIUM.hi); assertEquals(20, Tier.MEDIUM.tail());
        assertEquals(160, Tier.LONG.lo); assertEquals(320, Tier.LONG.hi); assertEquals(30, Tier.LONG.tail());
    }

    @Test void theTiersDoNotOverlap() {
        assertTrue(Tier.SHORT.hi < Tier.MEDIUM.lo && Tier.MEDIUM.hi < Tier.LONG.lo);
    }

    @Test void theLeanFollowsTheTraitsOfTheFacesMood() {
        assertTrue(FaceRules.lean(FaceRules.Mood.SAD, 90, 20, 50, 50) > FaceRules.lean(FaceRules.Mood.SAD, 10, 90, 50, 50));
        assertTrue(FaceRules.lean(FaceRules.Mood.ANGRY, 50, 10, 50, 50) > FaceRules.lean(FaceRules.Mood.ANGRY, 50, 90, 50, 50));
        assertTrue(FaceRules.lean(FaceRules.Mood.FEAR, 50, 50, 10, 50) > FaceRules.lean(FaceRules.Mood.FEAR, 50, 50, 90, 50));
        assertTrue(FaceRules.lean(FaceRules.Mood.JOY, 50, 50, 50, 90) > FaceRules.lean(FaceRules.Mood.JOY, 50, 50, 50, 10));
        assertEquals(.5f, FaceRules.lean(FaceRules.Mood.NEUTRAL, 0, 0, 0, 0));
    }

    @Test void aRowsLeanReproducesTheFormulaOfItsMood() {
        var sad = JsonParser.parseString("{\"attachment\":0.6,\"self_control\":-0.4}").getAsJsonObject();
        var fear = JsonParser.parseString("{\"boldness\":-1}").getAsJsonObject();
        var angry = JsonParser.parseString("{\"self_control\":-1}").getAsJsonObject();
        var joy = JsonParser.parseString("{\"friendliness\":1}").getAsJsonObject();
        for (int a = 0; a <= 100; a += 25) for (int s = 0; s <= 100; s += 25) for (int b = 0; b <= 100; b += 25) for (int f = 0; f <= 100; f += 25) {
            assertEquals(FaceRules.lean(FaceRules.Mood.SAD, a, s, b, f), FaceRules.lean(sad, a, s, b, f), 1e-4f);
            assertEquals(FaceRules.lean(FaceRules.Mood.FEAR, a, s, b, f), FaceRules.lean(fear, a, s, b, f), 1e-4f);
            assertEquals(FaceRules.lean(FaceRules.Mood.ANGRY, a, s, b, f), FaceRules.lean(angry, a, s, b, f), 1e-4f);
            assertEquals(FaceRules.lean(FaceRules.Mood.JOY, a, s, b, f), FaceRules.lean(joy, a, s, b, f), 1e-4f);
        }
    }

    @Test void anUnknownLeanTraitIsRejected() {
        var lean = JsonParser.parseString("{\"courage\":1}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> FaceRules.lean(lean, 50, 50, 50, 50));
    }

    @Test void theFaceHoldsToTheEndOfItsLineAndTheTail() {
        for (var tier : Tier.values()) {
            assertEquals(1000 + 300 + tier.tail(), FaceRules.holdEnd(1000, 50, 1300, tier), "a long line extends the hold");
            assertEquals(1000 + 200, FaceRules.holdEnd(1000, 200, 1010, tier), "a short line leaves the tier hold");
            assertTrue(FaceRules.holdEnd(5, 40, 90, tier) >= 90 + tier.tail());
        }
        assertEquals(20, Tier.MEDIUM.tail());
        assertEquals(30, Tier.LONG.tail());
    }

    @Test void aNewcomerReplacesOnlyATierNotLower() {
        assertTrue(FaceRules.replaces(Tier.SHORT, Tier.SHORT));
        assertTrue(FaceRules.replaces(Tier.SHORT, Tier.LONG));
        assertFalse(FaceRules.replaces(Tier.MEDIUM, Tier.SHORT));
        assertFalse(FaceRules.replaces(Tier.LONG, Tier.MEDIUM));
        assertTrue(FaceRules.replaces(Tier.LONG, Tier.LONG));
    }

    @Test void theCalmingWindowIsClamped() {
        assertEquals(20, FaceRules.fade(30));
        assertEquals(40, FaceRules.fade(100));
        assertEquals(100, FaceRules.fade(320));
    }

    @Test void calmingNeverCrossesTheMoodAndEveryFaceExistsOnEveryModel() throws Exception {
        List<String> faces = new ArrayList<>();
        try (var in = FaceRulesTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/face_library.json")) {
            var root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var face : root.getAsJsonArray("faces")) faces.add(face.getAsString());
            var models = root.getAsJsonObject("models");
            for (var tier : Tier.values()) for (var face : faces) for (var calmer : FaceRules.calming(face, tier)) {
                assertNotEquals(FaceRules.Mood.NEUTRAL, FaceRules.Mood.of(calmer), calmer);
                assertEquals(FaceRules.Mood.of(face), FaceRules.Mood.of(calmer), face + " calms into " + calmer);
                for (var model : models.entrySet()) {
                    boolean has = false;
                    for (var id : model.getValue().getAsJsonObject().getAsJsonArray("selectable")) has |= id.getAsString().equals(calmer);
                    assertTrue(has, model.getKey() + " lacks " + calmer);
                }
            }
        }
    }

    @Test void angerSulksOnlyAfterALongHold() {
        assertEquals(List.of("down_angry"), FaceRules.calming("angry", Tier.MEDIUM));
        assertEquals(List.of("down_angry", "hmph"), FaceRules.calming("angry", Tier.LONG));
        assertTrue(FaceRules.calming("hmph", Tier.LONG).isEmpty());
        assertTrue(FaceRules.calming("teary_smile", Tier.LONG).isEmpty(), "the mixed face has no calming path");
        assertEquals(FaceRules.Mood.BITTERSWEET, FaceRules.Mood.of("teary_smile"));
    }

    @Test void aStartleFlinchesInItsOwnBandTheTimidLonger() {
        for (int seed : new int[] {0, 1, 12345, 0xFFFF, -77}) {
            int last = 0;
            for (int i = 0; i <= 10; i++) {
                int span = FaceRules.flinchSpan(i / 10f, seed);
                assertTrue(span >= 20 && span <= 40, "a second or two: " + span);
                assertTrue(span >= last, "monotone in the lean, seed " + seed);
                last = span;
            }
        }
        assertTrue(FaceRules.flinchSpan(FaceRules.lean(Mood.FEAR, 50, 50, 10, 50), 7) > FaceRules.flinchSpan(FaceRules.lean(Mood.FEAR, 50, 50, 95, 50), 7),
                "a timid body holds still longer than a bold one");
    }

    // ---- the ceiling of one body (T1) ----

    /** The usual temper; a clinging, impulsive one (slowest to recover); a detached, composed one (fastest), per the F 6.1 ruling. */
    private static final Temper TYPICAL = new Temper(50, 50, 0), ATTACHED = new Temper(90, 10, 0), CAREFREE = new Temper(5, 95, 0);

    /** A felt face asked through the ceiling alone: a physical takeover's ask skips the hold and the bridge. */
    private static String show(Gate gate, String want, long now, Temper t) { return gate.show(want, new Ask(true, false, true, false, FaceRules.sudden(null, want)), now, t).face(); }

    private static String ask(Gate gate, String want, boolean feeds, boolean exempt, long now, Temper t) {
        return gate.show(want, new Ask(feeds, exempt, true, false, FaceRules.sudden(null, want)), now, t).face();
    }

    /** The first tick at which a requested smile is let through after the body cried at tick 0. */
    private static long passes(Temper t, String want) {
        var gate = new Gate();
        show(gate, "cry", 0, t);
        for (long now = 1; now < 6000; now++) if (show(gate, want, now, t).equals(want)) return now;
        return Long.MAX_VALUE;
    }

    /** How far a treat raises the ceiling of a body that has just cried. */
    private static float lift(Temper t) {
        var plain = new Gate();
        show(plain, "cry", 0, t);
        var fed = new Gate();
        show(fed, "cry", 0, t);
        fed.boost(.4f, 1, t);
        return fed.ceiling(2, t) - plain.ceiling(2, t);
    }

    @Test void aBodyThatFeltNothingShowsWhatItWants() {
        var gate = new Gate();
        for (var face : new String[] {"happy", "sparkle", "smug", "closed_smile", "neutral", "teary"}) assertEquals(face, show(gate, face, 10, TYPICAL));
    }

    @Test void peekShowsWhatTheCeilingWouldWithoutRemembering() {
        var gate = new Gate();
        show(gate, "cry", 0, TYPICAL);
        var asked = new Gate();
        show(asked, "cry", 0, TYPICAL);
        assertEquals(ask(asked, "happy", false, false, 1, TYPICAL), gate.peek("happy", 1, TYPICAL));
        assertEquals("neutral", gate.peek("neutral", 1, TYPICAL), "a plain face passes");
        assertEquals("happy", new Gate().peek("happy", 1, TYPICAL), "nothing remembered: every face passes");
    }

    @Test void aCryIsNotFollowedByBeaming() {
        var gate = new Gate();
        show(gate, "cry", 100, TYPICAL);
        String shown = show(gate, "happy", 101, TYPICAL);
        assertNotEquals("happy", shown);
        assertTrue(FaceRules.valence(shown) < 0, "a plain or sad face, not a smile: " + shown);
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
        assertTrue(Math.abs(FaceRules.recovery(50, 50, 0) - 1) < 1e-6, "the usual temper recovers in the usual time");
        assertTrue(Math.abs(FaceRules.recovery(0, 100, 0) - FaceRules.FASTEST) < 1e-6 && Math.abs(FaceRules.recovery(100, 0, 100) - FaceRules.SLOWEST) < 1e-6);
        assertTrue(passes(new Temper(50, 50, 90), "closed_smile") > passes(TYPICAL, "closed_smile"), "an uneasy body is slower than a calm one");
    }

    @Test void aLadderStepLiftsTheLowSoTheNextRungShowsAtOnce() {
        var gate = new Gate();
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

    @Test void theLadderRisesOneRungAtATimeAndEachRungHolds() {
        var gate = new Gate();
        show(gate, "cry", 0, TYPICAL);
        float last = -2;
        String rung = null;
        long since = 0;
        var seen = new HashSet<String>();
        for (long now = 1; now < 3000; now++) {
            String shown = show(gate, "happy", now, TYPICAL);
            float v = FaceRules.valence(shown);
            assertTrue(v >= last, "never back down while nothing new lowers it: " + shown + " at " + now);
            if (!shown.equals(rung)) {
                assertTrue(rung == null || now - since >= FaceRules.RUNG_HOLD, "a rung holds its minimum: " + rung + " " + (now - since));
                rung = shown;
                since = now;
            }
            last = v;
            seen.add(shown);
        }
        assertTrue(seen.size() >= 3, "it passes through the rungs: " + seen);
        assertEquals("happy", show(gate, "happy", 3000, TYPICAL), "and ends on the face it wanted");
    }

    @Test void onlyUpwardJumpsAreLimited() {
        var gate = new Gate();
        show(gate, "closed_smile", 0, TYPICAL);
        assertEquals("cry", show(gate, "cry", 1, TYPICAL));
        assertEquals("horrified", show(gate, "horrified", 2, TYPICAL));
    }

    @Test void aDampedSmileFallsToAPlainFaceNotTheWorkFace() {
        var gate = new Gate();
        show(gate, "teary", 0, TYPICAL);
        assertEquals("neutral", show(gate, "closed_smile", 1, TYPICAL), "the nearest calmer look, never pursed (E3)");
        assertEquals("neutral", gate.peek("closed_smile", 1, TYPICAL));
    }

    @Test void aPlainFaceAlwaysPassesEvenWhileTheCeilingActs() {
        var gate = new Gate();
        show(gate, "cry", 0, ATTACHED);
        assertNotEquals("closed_smile", show(gate, "closed_smile", 1, ATTACHED));
        for (var plain : new String[] {"sleep", "yawn", "neutral", "mouth_full", "pursed"})
            assertEquals(plain, show(gate, plain, 2, ATTACHED), plain);
    }

    @Test void aPhysicalStatePassesAndStillFeedsTheMemory() {
        var gate = new Gate();
        assertEquals("cry", ask(gate, "cry", true, true, 0, TYPICAL));
        assertEquals("happy", ask(gate, "happy", true, true, 1, TYPICAL), "exempt faces pass");
        assertNotEquals("happy", show(gate, "happy", 2, TYPICAL), "the memory of the pain stays");
    }

    @Test void aBodyStateOrAPantIsNotAFeeling() {
        var hungry = new Gate();
        ask(hungry, "teary", false, false, 0, TYPICAL);
        assertEquals("happy", show(hungry, "happy", 1, TYPICAL), "a hungry face leaves no low");
        var panting = new Gate();
        assertEquals("teary_pant", ask(panting, "teary_pant", false, true, 0, TYPICAL), "a calm body out of breath shows the exhaust face");
        assertEquals("happy", show(panting, "happy", 1, TYPICAL), "the pant is a body state and leaves no low (T1)");
    }

    @Test void veryGoodFoodLiftsTheCeilingForAWhileLessForTheComposed() {
        var plain = new Gate();
        show(plain, "teary", 0, TYPICAL);
        String without = show(plain, "happy", 5, TYPICAL);
        var fed = new Gate();
        show(fed, "teary", 0, TYPICAL);
        fed.boost(.4f, 4, TYPICAL);
        String with = show(fed, "happy", 5, TYPICAL);
        assertTrue(FaceRules.valence(with) > FaceRules.valence(without), with + " over " + without);
        var composed = new Temper(50, 100, 0);
        assertTrue(lift(composed) < lift(TYPICAL) && lift(TYPICAL) < lift(new Temper(50, 0, 0)), "less for the self-controlled");
        assertEquals("happy", show(fed, "happy", 4 + FaceRules.BOOST_TICKS + 4000, TYPICAL), "and it wears off into the normal recovery");
    }

    @Test void theMemoryNeverSinksBelowItsCapAndTheCeilingStaysInRange() {
        var gate = new Gate();
        show(gate, "cry", 0, ATTACHED);
        assertTrue(gate.low(0, ATTACHED) >= FaceRules.LOW_CAP - 1e-6);
        for (var t : new Temper[] {TYPICAL, ATTACHED, CAREFREE}) {
            assertTrue(gate.ceiling(0, t) <= 1 && gate.ceiling(0, t) > -1);
            assertEquals(1f, gate.ceiling(1_000_000, t));
        }
    }

    @Test void theLowMoodPicksTheLowestRung() {
        var angry = new Gate();
        var slowest = new Temper(100, 0, 100);
        show(angry, "angry_stare", 0, slowest);
        assertEquals("hmph", show(angry, "happy", 1, slowest), "the angry stare is a shallower low than the mildest to recover cannot rise from at once");
        var afraid = new Gate();
        show(afraid, "horrified", 0, ATTACHED);
        assertEquals("confused_small", show(afraid, "happy", 1, ATTACHED));
        var sad = new Gate();
        show(sad, "cry", 0, ATTACHED);
        assertEquals("side_teary", show(sad, "happy", 1, ATTACHED));
    }

    @Test void theTriumphOfAQuarrelAndAFirstSmallJoyAreNamed() {
        assertTrue(FaceRules.resolves(Mood.ANGRY, "smug"), "the winner of the quarrel it was angry about may gloat");
        assertFalse(FaceRules.resolves(Mood.SAD, "smug"), "a cry is not resolved by a gloat");
        assertFalse(FaceRules.resolves(Mood.ANGRY, "happy"));
        assertTrue(FaceRules.firstStep("closed_smile"), "a forgiven pet's closed smile is the first step up (T1)");
        assertTrue(FaceRules.firstStep("satisfied"));
        assertFalse(FaceRules.firstStep("happy"), "a stronger joy still climbs the ladder");
        assertFalse(FaceRules.firstStep("pursed"), "only the joy family");
    }

    @Test void everyRungIsAnExistingFaceOfEveryModelAndTheLadderRises() throws Exception {
        var ladder = new HashSet<>(FaceRules.UPPER);
        ladder.addAll(FaceRules.FLOOR.values());
        ladder.add(StateOverrides.face("seizure"));
        try (var in = FaceRulesTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/face_library.json")) {
            var root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var model : root.getAsJsonObject("models").entrySet()) {
                var selectable = new HashSet<String>();
                for (var id : model.getValue().getAsJsonObject().getAsJsonArray("selectable")) selectable.add(id.getAsString());
                for (var rung : ladder) assertTrue(selectable.contains(rung), model.getKey() + " lacks " + rung);
            }
        }
        float last = -1;
        for (var face : FaceRules.UPPER) {
            assertTrue(FaceRules.valence(face) >= last, face);
            last = FaceRules.valence(face);
        }
        for (var floor : FaceRules.FLOOR.values()) assertTrue(FaceRules.valence(floor) <= FaceRules.valence(FaceRules.UPPER.getFirst()), floor);
        String held = StateOverrides.face("seizure");
        assertEquals(Mood.NEUTRAL, Mood.of(held), "the broken mind's held face reads as no mood: never a smile, never a rung");
        assertEquals(0f, FaceRules.valence(held));
        assertTrue(FaceRules.calming(held, Tier.LONG).isEmpty());
    }

    // ---- the transitions where the face is shown (T1, T2, T3) ----

    /** A face shown as it is (nothing else on the ceiling): the history the transition rules judge the next face against. */
    private static Gate shown(String... faces) {
        var gate = new Gate();
        for (int i = 0; i < faces.length; i++) gate.show(faces[i], new Ask(false, true, true, false, false), i * 40L, TYPICAL);
        return gate;
    }

    /** The face shown for {@code want} at {@code now}: {@code override} a physical takeover, {@code fresh} a new beat. */
    private static FaceRules.Shown next(Gate gate, String want, boolean override, boolean fresh, long now) {
        return gate.show(want, new Ask(false, true, override, fresh, FaceRules.sudden(null, want)), now, TYPICAL);
    }

    @Test void theExtremeShowsItsStepFirstEvenForAPhysicalState() {
        var gate = shown("neutral");
        var step = next(gate, "frozen", true, false, 40);
        assertEquals("cold", step.face(), "plain to frozen shivers first (T2)");
        assertEquals("rise", step.rule());
        assertEquals("cold", next(gate, "frozen", true, false, 60).face());
        assertEquals("frozen", next(gate, "frozen", true, false, 40 + FaceRules.RISE_HOLD).face());
        var longShiver = shown("cold");
        assertEquals("frozen", next(longShiver, "frozen", true, false, FaceRules.RISE_WINDOW + 500).face(), "a long shiver is still the step");
    }

    @Test void aFaceThatHasBegunToReadFinishesItsHold() {
        var held = shown("angry");
        assertEquals("angry", next(held, "teary", false, false, 5).face(), "a face that has begun to read finishes its hold (T3)");
        assertEquals("hold", next(held, "teary", false, false, 6).rule());
        assertEquals("angry", next(held, "surprise", false, false, 7).face(), "a fright waits for the floor too");
        assertEquals("angry", next(held, "teary", false, true, 9).face(), "a fresh beat keeps the 10-tick floor");
        assertEquals("teary", next(held, "teary", false, true, 10).face(), "after the floor the new beat passes");
        var flash = shown("angry");
        assertEquals("angry", next(flash, "teary", false, false, 1).face(), "a 1-tick flash is held to the readable floor");
        assertEquals("angry", next(flash, "teary", false, false, 19).face(), "the intensity-2 hold still runs to 20 ticks");
        assertEquals("teary", next(flash, "teary", false, false, 20).face());
        for (String[] pair : List.of(new String[]{"angry", "down_angry"}, new String[]{"happy", "satisfied"},
                new String[]{"hmph", "angry"}, new String[]{"horrified", "afraid"}, new String[]{"confused_small", "afraid"})) {
            var same = shown(pair[0]);
            assertEquals(pair[0], next(same, pair[1], false, false, 7).face(), "same-family changes still read: " + pair[0]);
            assertEquals(pair[1], next(same, pair[1], false, false, 10).face());
        }
        var hurt = shown("angry");
        assertEquals("impact_teary", next(hurt, "impact_teary", true, false, 1).face(), "a hit shows at once (E12)");
    }

    @Test void oppositePolesAndExitsPassTheBridge() {
        var swing = shown("cry");
        var bridged = next(swing, "happy", false, false, 40);
        assertEquals(FaceRules.BRIDGE, bridged.face(), "a cry calms before a laugh (T1)");
        assertEquals("cross", bridged.rule());
        assertEquals("happy", next(swing, "happy", false, false, 40 + FaceRules.BRIDGE_HOLD).face());
        assertEquals("happy", next(shown("cry", "teary_smile"), "happy", false, false, 80).face(), "the tearful smile is the bridge");
        assertEquals("surprise", next(shown("happy"), "surprise", false, false, 40).face(), "a fright may follow joy at once");
        assertEquals("happy", next(shown("cry"), "happy", false, false, 400).face(), "outside the window the swing is history");
        assertEquals("neutral", next(shown("teary"), "closed_smile", false, false, 41).face(), "leaving a tear for any smile passes the bridge");
        assertEquals("neutral", next(shown("confused_small"), "closed_smile", false, false, 41).face(), "any negative state face ends through it");
        assertEquals("smug", next(shown("angry"), "smug", false, false, 41).face(), "the quarrel won is not bridged");
    }

    @Test void aSmileSettlesBeforeABlankLook() {
        // User 12-16 (bandit_roam): a smile dropped straight to the blank vacant look; it settles through the plain face first.
        var smile = shown("closed_smile");
        assertEquals(FaceRules.BRIDGE, next(smile, "dull", false, false, 41).face());
        assertEquals("dull", next(smile, "dull", false, false, 41 + FaceRules.BRIDGE_HOLD).face());
        assertEquals("closed_smile", next(shown("dull"), "closed_smile", false, false, 41).face(), "coming out of the blank look needs no step");
        assertEquals("dull", next(shown("closed_smile"), "dull", true, false, 41).face(), "a physical state takes over at once");
    }

    @Test void aLongHeldFaceStillCountsAsHistoryWhenItEnds() {
        // pa-1215a: teary held 25 s in sunshine, then closed_smile: the swing used to age out by its start tick and jump in one frame.
        var gate = new Gate();
        for (int t = 0; t <= 500; t++) gate.show("teary", new Ask(false, true, true, false, false), t, TYPICAL);
        assertEquals("neutral", next(gate, "closed_smile", false, false, 501).face(), "the history window counts from the face's last tick");
    }

    @Test void theEyesOpenPartwayBetweenAShiverAndAStartle() {
        var thunder = shown("cold");
        for (int t = 100; t < 110; t++) {
            assertEquals("neutral", next(thunder, "surprise", false, false, t).face(), "the generated eye bridge between the two");
            assertEquals(100, thunder.pairSince(), "the recoil waits for the eyes");
        }
        assertEquals("surprise", next(thunder, "surprise", false, false, 110).face());
        assertEquals(-1, thunder.pairSince());
    }

    @Test void aSuddenEventComesFromTheEventNotASecondaryTagOfItsFace() {
        assertFalse(FaceRules.sudden(null, "cry"), "the pain on a cry does not make a grief sudden");
        assertFalse(FaceRules.sudden("sorrow", "cry"), "a separation is not a blow");
        assertTrue(FaceRules.sudden("pain", "impact_teary"));
        assertTrue(FaceRules.sudden(null, "surprise"), "a face with no entry is its own leading tag");
        assertEquals("neutral", next(shown("happy"), "cry", false, false, 40).face(), "a grief after a smile is not a jump");
        assertEquals("cry", shown("happy").show("cry", new Ask(false, true, false, false, true), 40, TYPICAL).face(), "a blow may be");
    }

    @Test void aNewBeatStillKeepsTheFloorAndAWonQuarrelIsNotBridged() {
        // pa-1215a: satisfied -> crooked_sneer(1 tick) -> smug: smug is a fresh beat but cannot cut the face before the floor.
        var gate = shown("crooked_sneer");
        for (int t = 1; t < 10; t++) assertEquals("crooked_sneer", next(gate, "smug", false, true, t).face(), "held at tick " + t);
        assertEquals("smug", next(gate, "smug", false, true, 10).face());
    }

    @Test void hungerCannotHoldOverAWatchedOrConfrontingPose() {
        assertTrue(PresentationFit.carries("open_drool", "waddle"));
        for (String[] pair : List.of(new String[]{"crouch_watch", "thinking"}, new String[]{"stand_ground", "angry_stare"})) {
            assertFalse(PresentationFit.carries("open_drool", pair[0]), "a clip that cannot carry the face before starts a new beat");
            assertEquals(pair[1], next(shown("open_drool"), pair[1], false, true, 10).face());
            assertTrue(PresentationFit.fits(pair[1], pair[0]));
        }
    }

    @Test void anOnsetFaceLastsOnlyAShortOpening() {
        assertTrue(FaceRules.onset("surprise"), "surprise is an onset face");
        assertTrue(FaceRules.onset("leak_startle"), "the leak startle is an onset face");
        assertFalse(FaceRules.onset("afraid"), "dread is a sustained face, not an onset");
        assertFalse(FaceRules.onset("horrified"));
        assertTrue(FaceRules.ONSET_TICKS >= 10 && FaceRules.ONSET_TICKS <= 20, "a genuine surprise opens 10-20 ticks: " + FaceRules.ONSET_TICKS);
        assertEquals("surprise", FaceRules.afterOnset("surprise", 0));
        assertEquals("surprise", FaceRules.afterOnset("surprise", FaceRules.ONSET_TICKS));
        assertEquals("", FaceRules.afterOnset("surprise", FaceRules.ONSET_TICKS + 1), "an onset never holds for seconds");
        assertEquals("afraid", FaceRules.afterOnset("afraid", 500), "a sustained reaction face keeps its hold");
    }
}
