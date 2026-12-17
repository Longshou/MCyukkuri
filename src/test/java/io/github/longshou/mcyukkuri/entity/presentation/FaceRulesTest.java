package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Ask;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Gate;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Mood;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Tier;
import io.github.longshou.mcyukkuri.mind.MindMood;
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

    // ---- admission of a beat before it starts (presentation/README.md 过渡规则) ----

    /** A mood at {@code comfort} and {@code activation}, low about {@code low} (null: never low). */
    static MindMood mood(float comfort, float activation, String low) {
        var mood = new MindMood();
        mood.restore(comfort, activation, low);
        return mood;
    }

    private static final MindMood CONTENT = mood(.2f, .3f, null);

    /** The faces shown as they are, 40 ticks apart (a beat each): the record the next one is judged against. */
    private static Gate shown(String... faces) {
        var gate = new Gate();
        for (int i = 0; i < faces.length; i++) gate.show(faces[i], new Ask(false, false, true, false, ""), i * 40L, CONTENT);
        return gate;
    }

    /** The background face shown for {@code want} at {@code now}: {@code override} a physical takeover, {@code fresh} a new beat. */
    private static FaceRules.Shown next(Gate gate, String want, boolean override, boolean fresh, long now) {
        return gate.show(want, new Ask(false, override, false, fresh, ""), now, CONTENT);
    }

    @Test void aBeatCrossingFromTheSideLastShownOpensOnItsRoute() {
        // User 12-16: 不会从极端情绪变成另一个极端情绪; the crossing shows the in-between step, carried by the row itself.
        assertEquals("confused_small+teary", FaceRules.lead("cry", shown("happy"), CONTENT, 40, false), "a smile reaches tears through worry");
        assertEquals("confused_small", FaceRules.lead("teary", shown("happy"), CONTENT, 40, false));
        assertEquals("confused_small", FaceRules.lead("afraid", shown("happy"), CONTENT, 40, false));
        assertEquals("", FaceRules.lead("confused_small", shown("happy"), CONTENT, 40, false), "worry is its own first step");
        var low = mood(-.8f, 2, "sad");
        assertEquals("teary_smile", FaceRules.lead("closed_smile", shown("cry"), low, 40, false), "a cry reaches a smile through a tearful one");
        assertEquals("teary_smile+closed_smile", FaceRules.lead("happy", shown("cry"), low, 40, false));
        assertEquals("neutral+closed_smile", FaceRules.lead("happy", shown("afraid"), low, 40, false), "a fright settles plainly first");
        assertEquals("blank_confused", FaceRules.lead("dull", shown("happy"), CONTENT, 40, false), "a smile goes blank through a blank look");
        assertEquals("", FaceRules.lead("surprise", shown("happy"), CONTENT, 40, false), "a startle is itself the in-between step");
        assertEquals("", FaceRules.lead("smug", shown("angry"), CONTENT, 40, false), "the quarrel won is no crossing");
    }

    @Test void aBeatOutOfTheMoodsReachOpensOnTheRouteOfItsLow() {
        // No smile was shown, but the body is still deep in a sorrow: a good thing first shows the tearful smile (T1).
        assertEquals("teary_smile+closed_smile", FaceRules.lead("happy", shown("neutral"), mood(-.7f, 1, "sad"), 40, false));
        assertEquals("teary_smile", FaceRules.lead("closed_smile", shown("neutral"), mood(-.7f, 1, "sad"), 40, false));
        assertEquals("", FaceRules.lead("closed_smile", shown("neutral"), mood(0, 1, "sad"), 40, false), "back at zero a small smile opens");
        // A content body does not wail at once: the wail comes through worry and tears.
        assertEquals("confused_small+teary", FaceRules.lead("cry", shown("neutral"), mood(.6f, .5f, null), 40, false));
        assertEquals("", FaceRules.lead("teary", shown("neutral"), mood(-.5f, 2, "sad"), 40, false), "already low, tears are in reach");
        assertEquals("", FaceRules.lead("happy", shown("neutral"), mood(-.3f, 1, null), 40, false), "a gloomy rest is no low to climb");
    }

    @Test void aBodyInAPhysicalStatePlaysItsBeatAsAuthored() {
        // P1 review: the dying body's last words were lost behind a lead-in; the state owns the face, the row plays at once.
        assertEquals("", FaceRules.lead("blank_cry", shown("happy"), CONTENT, 40, true));
        assertEquals("confused_small+teary", FaceRules.lead("blank_cry", shown("happy"), CONTENT, 40, false));
    }

    @Test void aCrossingIsHistoryOnceACalmFaceHasReadOrTheWindowPassed() {
        var gate = shown("cry");
        var low = mood(-.1f, 1, "sad");
        assertEquals("sad", gate.crossedFrom("happy", 40));
        for (long t = 40; t < 40 + FaceRules.BRIDGE_HOLD; t++) next(gate, "neutral", false, false, t);
        assertNull(gate.crossedFrom("happy", 40 + FaceRules.BRIDGE_HOLD), "the plain face read for the bridge's hold");
        assertEquals("", FaceRules.lead("closed_smile", gate, low, 40 + FaceRules.BRIDGE_HOLD, false));
        assertNull(shown("cry").crossedFrom("happy", 40 + FaceRules.CROSS_WINDOW + 1), "outside the window the swing is history");
        assertNull(shown("cry").crossedFrom("afraid", 41), "two faces of one side are no crossing");
    }

    // ---- the background face where it is shown ----

    @Test void aBeatsFaceIsPublishedAsAuthored() {
        // The face of an admitted row or reaction is never replaced: not by the floor, a bridge, the mood's reach or an eye bridge.
        var gate = shown("happy");
        var beat = new Ask(false, false, true, false, "");
        assertEquals("cry", gate.show("cry", beat, 41, mood(.8f, 0, null)).face(), "within the floor, across the poles, out of reach");
        assertEquals("", gate.show("cry", beat, 42, mood(.8f, 0, null)).rule());
        assertEquals("surprise", shown("cold").show("surprise", beat, 41, CONTENT).face(), "no eye bridge inside a beat");
    }

    @Test void aBackgroundCrossingShowsThePlainBridgeFirst() {
        var swing = shown("cry");
        var bridged = next(swing, "happy", false, false, 40);
        assertEquals(FaceRules.BRIDGE, bridged.face(), "a cry calms before a laugh (T1)");
        assertEquals("cross", bridged.rule());
        for (long t = 41; t < 40 + FaceRules.BRIDGE_HOLD; t++) assertEquals(FaceRules.BRIDGE, next(swing, "happy", false, false, t).face());
        assertEquals("happy", next(swing, "happy", false, false, 40 + FaceRules.BRIDGE_HOLD).face());
        assertEquals("happy", next(shown("cry", "teary_smile"), "happy", false, false, 80).face(), "the tearful smile is the bridge");
        assertEquals(FaceRules.BRIDGE, next(shown("happy"), "teary", false, false, 40).face(), "a smile does not drop into tears either");
        assertEquals("smug", next(shown("angry"), "smug", false, false, 41).face(), "the quarrel won is not bridged");
        assertEquals(FaceRules.BRIDGE, next(shown("closed_smile"), "dull", false, false, 41).face(), "a smile settles before a blank look");
        assertEquals("closed_smile", next(shown("dull"), "closed_smile", false, false, 41).face(), "out of the blank look needs no step");
        assertEquals("dull", next(shown("closed_smile"), "dull", true, false, 41).face(), "a physical state takes over at once");
    }

    @Test void aFaceThatHasBegunToReadFinishesItsHold() {
        var held = shown("angry");
        assertEquals("angry", next(held, "teary", false, false, 5).face(), "a face that has begun to read finishes its hold (T3)");
        assertEquals("hold", next(held, "teary", false, false, 6).rule());
        assertEquals("angry", next(held, "teary", false, true, 9).face(), "a fresh background beat keeps the 10-tick floor");
        assertEquals("teary", next(held, "teary", false, true, 10).face(), "after the floor the new beat passes");
        var flash = shown("angry");
        assertEquals("angry", next(flash, "teary", false, false, 19).face(), "the intensity-2 hold runs to 20 ticks");
        assertEquals("teary", next(flash, "teary", false, false, 20).face());
        for (String[] pair : List.of(new String[]{"angry", "down_angry"}, new String[]{"happy", "satisfied"},
                new String[]{"hmph", "angry"}, new String[]{"horrified", "afraid"}, new String[]{"confused_small", "afraid"})) {
            var same = shown(pair[0]);
            assertEquals(pair[0], next(same, pair[1], false, false, 7).face(), "same-family changes still read: " + pair[0]);
            assertEquals(pair[1], next(same, pair[1], false, false, 10).face());
        }
        assertEquals("impact_teary", next(shown("angry"), "impact_teary", true, false, 1).face(), "a hit shows at once (E12)");
    }

    @Test void theEyesOpenPartwayBetweenAShiverAndAStartle() {
        var thunder = shown("cold");
        for (int t = 100; t < 110; t++) assertEquals("neutral", next(thunder, "surprise", false, false, t).face(), "the generated eye bridge");
        assertEquals("surprise", next(thunder, "surprise", false, false, 110).face());
    }

    @Test void aBackgroundSmileWaitsForTheMoodToClimbBack() {
        // T1: after a strong low the smile an idle clip asks for shows plain until comfort has climbed back, then the smile itself.
        var gate = shown("neutral");
        var deep = mood(-.8f, 1, "sad");
        var reached = gate.show("closed_smile", new Ask(false, false, false, false, ""), 100, deep);
        assertEquals("neutral", reached.face(), "nearest the smile within reach");
        assertEquals("reach", reached.rule());
        assertEquals("closed_smile", gate.show("closed_smile", new Ask(false, false, false, false, ""), 200, mood(0, 1, "sad")).face());
        assertEquals("closed_smile", shown("neutral").show("closed_smile", new Ask(true, false, false, false, ""), 100, deep).face(),
                "a body state or a takeover's own face is not held to the mood");
    }

    @Test void aFreshStimulusLetsAStrongFrightOpenWithoutComfortHavingMoved() {
        // User 12-16: a sudden event raises activation at once and never flips comfort at once.
        var calm = mood(.1f, .3f, null);
        assertEquals("confused_small", FaceRules.lead("horrified", shown("neutral"), calm, 40, false), "a calm body worries first");
        var startled = mood(.1f, 3, null);
        assertEquals("", FaceRules.lead("horrified", shown("neutral"), startled, 40, false), "the activation of a real fright admits it");
        assertEquals("confused_small", FaceRules.lead("horrified", shown("happy"), startled, 40, false), "a smile still crosses through worry");
    }

    @Test void anAuthoredTimelineIsJudgedAtItsOpeningOnly() {
        // P1 review: the crossing used to put neutral into the middle of the authored home-claim sneer. Once a clip's own face has shown,
        // its later faces play as authored.
        var gate = shown("happy");
        var opening = new Ask(false, false, false, false, "clip:home_declare:100");
        assertEquals("smug", gate.show("smug", opening, 140, CONTENT).face());
        for (long t = 141; t < 160; t++) gate.show("smug", opening, t, CONTENT);
        assertEquals("sneer", gate.show("sneer", opening, 160, CONTENT).face(), "the authored sneer, not a bridge");
        assertEquals(FaceRules.BRIDGE, shown("happy").show("sneer", new Ask(false, false, false, false, "clip:home_declare:100"), 41, CONTENT).face(),
                "a timeline that opens across the poles is bridged before it shows");
    }

    @Test void theLeadsAreRoutesOfCalmFacesWithNoEyeJump() {
        for (var lead : new String[] {"confused_small+teary", "teary_smile+closed_smile", "neutral+closed_smile", "blank_confused"}) {
            var faces = FaceRules.leadFaces(lead);
            assertFalse(faces.isEmpty(), lead);
            for (var step : faces) assertTrue(step.ticks() >= 10, "every lead face reads: " + lead);
        }
        assertEquals(FaceRules.BRIDGE_HOLD, FaceRules.leadFaces("teary_smile").getFirst().ticks());
        assertTrue(FaceRules.leadFaces("").isEmpty());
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

    @Test void faceAlreadyShownDoesNotJumpBackIntoLeadIn() {
        var calm = mood(.1f, .5f, null);
        assertEquals("confused_small+teary", FaceRules.lead("cry", shown("neutral"), calm, 40, false));
        assertEquals("", FaceRules.lead("cry", shown("cry"), calm, 40, false),
                "a body already crying never jumps backwards into confused_small+teary to continue crying");
    }
}
