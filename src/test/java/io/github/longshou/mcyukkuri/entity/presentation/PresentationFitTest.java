package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit.Misfit;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit.Rules;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit.Watch;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The `[presentation] fit` trace over the exported table: each rule flags its own counter-example and passes the legal path. */
class PresentationFitTest {
    private static final Rules R = PresentationFit.RULES;

    private static List<String> reasons(List<Misfit> misfits) {
        return misfits.stream().map(m -> m.text().split(" ")[0]).toList();
    }

    /** Shows the faces in order on one clip, `gap` ticks apart, and returns the reasons of the last one. */
    private static List<String> after(int gap, String clip, String... faces) {
        var watch = new Watch();
        List<Misfit> last = List.of();
        for (int i = 0; i < faces.length; i++) last = watch.observe(R, faces[i], clip, 0, "reimu", true, null, "NONE", (long) i * gap);
        return reasons(last);
    }

    @Test void theTableCarriesEveryClassifiedFace() {
        assertTrue(R.faces().size() >= 100);
        assertEquals("anger", R.faces().get("angry_stare").family());
        assertEquals(4, R.faces().get("frozen").intensity());
    }

    @Test void aFaceFitsTheClipThatCarriesItsFeeling() {
        assertTrue(PresentationFit.fits(R, "happy", R.faces().get("happy"), R.clips().get("greet")));
        assertTrue(PresentationFit.fits(R, "teary", R.faces().get("teary"), R.clips().get("idle")));
        assertFalse(PresentationFit.fits(R, "angry", R.faces().get("angry"), R.clips().get("tremble")), "trembling is fear or cold");
        assertFalse(PresentationFit.fits(R, "hmph", R.faces().get("hmph"), R.clips().get("puff")), "a puff is a threat, not a sulk");
        assertFalse(PresentationFit.fits(R, "cheek_puff", R.faces().get("cheek_puff"), R.clips().get("sing")), "singing only relaxed joy");
        assertTrue(PresentationFit.fits(R, "closed_smile", R.faces().get("closed_smile"), R.clips().get("sing")));
    }

    @Test void theExtremeNeedsAStepBelowIt() {
        assertTrue(after(40, "idle", "neutral", "frozen").contains("reason=rise"), "plain to frozen skips the shiver");
        assertFalse(after(40, "idle", "neutral", "cold", "frozen").contains("reason=rise"), "the shivering cold face is the step");
    }

    @Test void oppositePolesNeedABridge() {
        assertTrue(after(40, "idle", "cry", "happy").contains("reason=cross"));
        assertFalse(after(40, "idle", "cry", "teary_smile", "happy").contains("reason=cross"), "the tearful smile is the bridge");
        assertFalse(after(40, "idle", "happy", "surprise").contains("reason=cross"), "a fright may follow joy at once");
        assertFalse(after(400, "idle", "cry", "happy").contains("reason=cross"), "outside the window the swing is history");
    }

    @Test void aFaceHoldsBeforeAnotherFamilyReplacesIt() {
        assertTrue(after(5, "idle", "angry", "teary").contains("reason=hold"));
        assertFalse(after(40, "idle", "angry", "teary").contains("reason=hold"));
        assertFalse(after(5, "idle", "angry", "surprise").contains("reason=hold"), "a fright replaces anything");
    }

    @Test void anEmotionCourseLimitsTheOppositePole() {
        var watch = new Watch();
        assertTrue(reasons(watch.observe(R, "happy", "idle", 0, "reimu", true, "GRIEF", "PEAK", 0)).contains("reason=course"));
        assertFalse(reasons(new Watch().observe(R, "closed_smile", "idle", 0, "reimu", true, "GRIEF", "FADING", 0)).contains("reason=course"));
        assertFalse(reasons(new Watch().observe(R, "teary", "idle", 0, "reimu", true, "GRIEF", "PEAK", 0)).contains("reason=course"));
    }

    @Test void aOneShotDropStartedAgainSoonKeepsItsFinishedPose() {
        var watch = new Watch();
        var out = new java.util.ArrayList<Misfit>();
        assertEquals(0, watch.repeatStart(R, "droop", 0, 0, 30, out));
        assertEquals(80 - 30, watch.repeatStart(R, "droop", 80, 80, 30, out), "a head dropped again within its repeat holds instead of bowing");
        assertEquals("reason=repeat", reasons(out).get(0));
        assertEquals(50, watch.repeatStart(R, "droop", 50, 81, 30, out), "the held start is kept");
        assertEquals(400, watch.repeatStart(R, "droop", 400, 400, 30, out), "outside the repeat time it plays again");
        assertEquals(5, watch.repeatStart(R, "idle", 5, 5, 30, out), "a clip with no repeat is never held");
    }

    @Test void anExclusiveFaceStaysWithItsForms() {
        assertTrue(reasons(new Watch().observe(R, "biting", "idle", 0, "reimu", true, null, "NONE", 0)).contains("reason=scope"));
        assertFalse(reasons(new Watch().observe(R, "biting", "idle", 0, "remilia", true, null, "NONE", 0)).contains("reason=scope"));
        assertTrue(reasons(new Watch().observe(R, "sukkiri_grin", "idle", 0, "reimu", false, null, "NONE", 0)).contains("reason=scope"));
    }

    private static Rules withEntries(Map<String, PresentationFit.Entry> entries) {
        return new Rules(R.faces(), R.situations(), R.clips(), R.tagFamily(), R.tagFits(), entries, R.poles(), R.sudden(), R.minHold(),
                R.holdFrom(), R.riseInto(), R.riseFrom(), R.riseWindow(), R.riseSteps(), R.riseHold(), R.crossFrom(), R.crossWindow(),
                R.bridgeMax(), R.bridgeHold(), R.courseKinds(), R.course(), R.cites(), R.tearFamilies(), R.tearsFrom(), R.floor(), R.bridge(),
                R.gateResolves(), R.firstStepFamily(), R.firstStepIntensity());
    }

    @Test void anEntryOpensWithAFaceThatFitsItsCause() {
        var r = withEntries(Map.of("sad.street_warning", new PresentationFit.Entry("yield", "downcast", 1)));
        assertTrue(reasons(PresentationFit.entry(r, "sad.street_warning", "row", "cry", "idle", "reimu", true)).contains("reason=cause"),
                "nobody cries for giving way");
        assertTrue(PresentationFit.entry(r, "sad.street_warning", "row", "neutral", "idle", "reimu", true).isEmpty());
    }

    @Test void aFaceStepsDownToWhatTheEntrySaysIsFelt() {
        var yield = new PresentationFit.Entry("yield", "downcast", 1);
        assertEquals("neutral", PresentationFit.cap(R, "teary", yield), "giving way does not cry (E1)");
        assertEquals("neutral", PresentationFit.cap(R, "neutral", yield));
        assertEquals("envy", PresentationFit.cap(R, "side_teary", new PresentationFit.Entry("rival_gain", "envy", 2)),
                "envy at a housemate's permission is envy, not tears");
        assertEquals("open_smile", PresentationFit.cap(R, "happy", new PresentationFit.Entry("greeting", "glad", 2)), "a glad hello does not beam");
        assertEquals("cry", PresentationFit.cap(R, "cry", new PresentationFit.Entry("loss", "grief", 4)), "a real loss keeps its wail");
        assertEquals("open_cry", PresentationFit.cap(R, "cry", new PresentationFit.Entry("loss", "sorrow", 3)),
                "intensity-3 sorrow cries openly, never the spicy teary_tongue or vacant glazed_teary");
        assertEquals("teary", PresentationFit.cap(R, "cry", new PresentationFit.Entry("loss", "sorrow", 2)), "a smaller loss cries less");
        assertEquals("closed_smile", PresentationFit.cap(R, "closed_smile", yield), "a face as mild as the entry stays");
        assertEquals("cold", PresentationFit.cap(R, "cry", new PresentationFit.Entry("cold", "chilled", 3)), "a cold complaint shivers, it does not wail");
    }

    @Test void theTriumphOfAQuarrelIsNotHeldBackByItsAnger() {
        assertTrue(PresentationFit.resolves(R, "ANGRY", "smug"), "the winner of the quarrel it was angry about may gloat");
        assertFalse(PresentationFit.resolves(R, "SAD", "smug"), "a cry is not resolved by a gloat");
        assertFalse(PresentationFit.resolves(R, "ANGRY", "happy"));
    }

    @Test void aSmallJoyIsTheFirstStepUpAfterAHurt() {
        assertTrue(PresentationFit.firstStep(R, "closed_smile"), "a forgiven pet's closed smile is the first step up (T1)");
        assertTrue(PresentationFit.firstStep(R, "satisfied"));
        assertFalse(PresentationFit.firstStep(R, "happy"), "a stronger joy still climbs the ladder");
        assertFalse(PresentationFit.firstStep(R, "pursed"), "only the joy family");
    }

    @Test void aJoyClipDoesNotPlayOverAFaceTheGateHeldDown() {
        assertEquals("joy_hop", PresentationFit.clipFor(R, "joy_hop", "pursed"), "asked for, the face alone does not stop a hop");
        assertEquals("idle", PresentationFit.clipFor(R, "joy_hop", "pursed", true), "a joy held down to the work face does not hop (FACE-MOTION #5)");
        assertEquals("joy_hop", PresentationFit.clipFor(R, "joy_hop", "closed_smile", true), "a held-down joy that still reads as joy keeps its hop");
    }

    @Test void aClipThatCannotCarryTheFaceGivesWay() {
        assertEquals("puff", PresentationFit.clipFor(R, "puff", "cheek_puff"), "cheek_puff is a threat display (M1)");
        assertEquals("sulk", PresentationFit.clipFor(R, "puff", "hmph"), "a sulk is not a puff (M1)");
        assertEquals("puff", PresentationFit.clipFor(R, "puff", "puff"));
        assertEquals("puff", PresentationFit.clipFor(R, "puff", "smug"), "no swap where the other clip cannot carry it either");
        assertEquals("idle", PresentationFit.clipFor(R, "sing", "confused_small"), "a worried body does not sing (M2)");
        assertEquals("sing", PresentationFit.clipFor(R, "sing", "closed_smile"));
        assertEquals("sing", PresentationFit.clipFor(R, "sing", "neutral"), "a plain face is the one the song is about to paint over");
        assertEquals("sing", PresentationFit.clipFor(R, "sing", "happy"), "a glad face never stops a song");
        assertEquals("droop", PresentationFit.clipFor(R, "droop", "happy"), "a clip with no other clip stays");
    }

    @Test void hungerCannotHoldOverAWatchedOrConfrontingPose() {
        for (String[] pair : List.of(new String[]{"crouch_watch", "thinking"}, new String[]{"stand_ground", "angry_stare"})) {
            var watch = new Watch();
            watch.observe(R, "open_drool", "run", 0, "reimu", true, null, "NONE", 0);
            assertTrue(watch.canCarry(R, "waddle"));
            assertFalse(watch.canCarry(R, pair[0]));
            String shown = watch.enforce(R, pair[1], false, !watch.canCarry(R, pair[0]), 7, new java.util.ArrayList<>());
            assertEquals(pair[1], shown);
            assertTrue(PresentationFit.fits(shown, pair[0]));
        }
    }

    @Test void aShiverAndAStartleEaseAndSameFamilyChangesStillRead() {
        var out = new java.util.ArrayList<Misfit>();
        var thunder = new Watch();
        thunder.observe(R, "cold", "rain_huddle_left", 0, "reimu", true, null, "NONE", 0);
        for (int t = 100; t < 110; t++) {
            String face = thunder.enforce(R, "surprise", false, false, t, out);
            assertEquals("confused_small", face);
            assertEquals(100, thunder.recoilLeadIn(R, "startle"));
            assertTrue(thunder.observe(R, face, "nervous", 100, "reimu", true, null, "NONE", t).isEmpty());
        }
        assertEquals("surprise", thunder.enforce(R, "surprise", false, false, 110, out));
        assertEquals(-1, thunder.recoilLeadIn(R, "startle"));
        assertTrue(thunder.observe(R, "surprise", "startle", 110, "reimu", true, null, "NONE", 110).isEmpty());
        assertTrue(PresentationFit.fits("pursed", "lunge_ram"));
        for (String[] pair : List.of(new String[]{"cold", "neutral"}, new String[]{"surprise", "neutral"})) {
            var watch = new Watch();
            watch.observe(R, pair[0], "idle", 0, "reimu", true, null, "NONE", 0);
            assertEquals("confused_small", watch.enforce(R, pair[1], false, false, 100, out));
            watch.observe(R, "confused_small", "idle", 0, "reimu", true, null, "NONE", 100);
            assertEquals("confused_small", watch.enforce(R, pair[1], false, false, 109, out));
            assertEquals(pair[1], watch.enforce(R, pair[1], false, false, 110, out));
        }
        for (String[] pair : List.of(new String[]{"angry", "down_angry"}, new String[]{"happy", "satisfied"},
                new String[]{"hmph", "angry"}, new String[]{"horrified", "afraid"}, new String[]{"confused_small", "afraid"})) {
            var watch = new Watch();
            watch.observe(R, pair[0], "idle", 0, "reimu", true, null, "NONE", 0);
            assertEquals(pair[0], watch.enforce(R, pair[1], false, false, 3, out));
            assertEquals(pair[0], watch.enforce(R, pair[1], false, false, 7, out));
            assertEquals(pair[1], watch.enforce(R, pair[1], false, false, 10, out));
        }
        assertFalse(PresentationFit.fits("open_drool", "droop"));
        assertFalse(PresentationFit.fits("hmph", "tremble"));
        assertFalse(PresentationFit.fits("closed_smile", "tremble"));
        assertTrue(PresentationFit.fits("cold", "tremble"));
    }

    @Test void theTransitionRulesAreKeptWhereTheFaceIsShown() {
        var out = new java.util.ArrayList<Misfit>();
        var watch = new Watch();
        watch.observe(R, "neutral", "idle", 0, "reimu", true, null, "NONE", 0);
        assertEquals("cold", watch.enforce(R, "frozen", true, false, 40, out), "plain to frozen shivers first (T2)");
        watch.observe(R, "cold", "idle", 0, "reimu", true, null, "NONE", 40);
        assertEquals("cold", watch.enforce(R, "frozen", true, false, 60, out));
        assertEquals("frozen", watch.enforce(R, "frozen", true, false, 40 + R.riseHold(), out));

        // A shiver held longer than the rise window is still the step: the freeze that follows must show, not step back to cold again.
        var long_ = new Watch();
        long_.observe(R, "cold", "idle", 0, "reimu", true, null, "NONE", 0);
        assertEquals("frozen", long_.enforce(R, "frozen", true, false, R.riseWindow() + 500, out), "a long shiver does not loop the step");

        var held = new Watch();
        held.observe(R, "angry", "idle", 0, "reimu", true, null, "NONE", 0);
        assertEquals("angry", held.enforce(R, "teary", false, false, 5, out), "a face that has begun to read finishes its hold (T3)");
        assertEquals("teary", held.enforce(R, "teary", false, false, 40, out));
        assertEquals("surprise", held.enforce(R, "surprise", false, false, 5, out), "a fright replaces anything");
        assertEquals("teary", held.enforce(R, "teary", false, true, 6, out), "a face a new beat declares is a new event");
        var flash = new Watch();
        flash.observe(R, "angry", "idle", 0, "reimu", true, null, "NONE", 0);
        assertEquals("teary", flash.enforce(R, "teary", false, false, 1, out), "a flash is not stretched into a readable face");

        var swing = new Watch();
        swing.observe(R, "cry", "idle", 0, "reimu", true, null, "NONE", 0);
        assertEquals("neutral", swing.enforce(R, "happy", false, false, 40, out), "a cry calms before a laugh (T1)");
        swing.observe(R, "neutral", "idle", 0, "reimu", true, null, "NONE", 40);
        assertEquals("happy", swing.enforce(R, "happy", false, false, 40 + R.bridgeHold(), out));
        assertEquals(java.util.List.of("reason=rise", "reason=hold", "reason=cross"), reasons(out));
    }

    @Test void aLineCitesTheRuleItsReasonChecks() {
        assertEquals("reason=cross rule=T1 face=happy after=cry", PresentationFit.line(R, new Misfit("k", "reason=cross face=happy after=cry")));
        assertEquals("reason=scope rule=E2 face=biting", PresentationFit.line(R, new Misfit("k", "reason=scope face=biting")));
    }

    @Test void aHeldFaceIsJudgedOnce() {
        var watch = new Watch();
        watch.observe(R, "neutral", "idle", 0, "reimu", true, null, "NONE", 0);
        assertFalse(watch.observe(R, "frozen", "idle", 0, "reimu", true, null, "NONE", 40).isEmpty());
        assertTrue(watch.observe(R, "frozen", "idle", 0, "reimu", true, null, "NONE", 41).isEmpty());
    }
}
