package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.entity.presentation.BodyStateRules.HatRider;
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
        assertFalse(PresentationFit.fits(R, "puff_open", R.faces().get("puff_open"), R.clips().get("sing")), "singing only relaxed joy");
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
        assertTrue(after(5, "idle", "angry", "surprise").contains("reason=hold"), "a sudden face also waits for the 10-tick floor");
        assertTrue(after(9, "idle", "angry", "surprise").contains("reason=hold"));
        assertFalse(after(30, "idle", "angry", "surprise").contains("reason=hold"), "after the hold the sudden face passes");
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
                R.gateResolves(), R.firstStepFamily(), R.firstStepIntensity(), R.onsetTags(), R.onsetTicks());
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
        assertEquals("puff", PresentationFit.clipFor(R, "puff", "puff_open"), "puff_open is a threat display (M1)");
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
            String shown = watch.enforce(R, pair[1], false, !watch.canCarry(R, pair[0]), 10, new java.util.ArrayList<>());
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
        assertEquals("angry", held.enforce(R, "surprise", false, false, 5, out), "a fright waits for the floor too");
        // Rule 5 / pa-1215a: no face shows shorter than the 10-tick floor, even when a new beat (fresh) arrives before it has read.
        assertEquals("angry", held.enforce(R, "teary", false, true, 6, out), "a fresh beat keeps the 10-tick floor");
        assertEquals("teary", held.enforce(R, "teary", false, true, 10, out), "after the floor the new beat passes");
        var flash = new Watch();
        flash.observe(R, "angry", "idle", 0, "reimu", true, null, "NONE", 0);
        assertEquals("angry", flash.enforce(R, "teary", false, false, 1, out), "a 1-tick flash is held to the readable floor");
        assertEquals("angry", flash.enforce(R, "teary", false, false, 19, out), "the intensity-2 hold still runs to 20 ticks");
        assertEquals("teary", flash.enforce(R, "teary", false, false, 20, out));

        var swing = new Watch();
        swing.observe(R, "cry", "idle", 0, "reimu", true, null, "NONE", 0);
        assertEquals("neutral", swing.enforce(R, "happy", false, false, 40, out), "a cry calms before a laugh (T1)");
        swing.observe(R, "neutral", "idle", 0, "reimu", true, null, "NONE", 40);
        assertEquals("happy", swing.enforce(R, "happy", false, false, 40 + R.bridgeHold(), out));
        assertEquals(java.util.List.of("reason=rise", "reason=hold", "reason=hold", "reason=hold", "reason=hold", "reason=hold", "reason=cross"), reasons(out));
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

    // ---- rules 1-5 and the pa-1215a shared faults ----

    /** Shows one face for {@code held} ticks (observed every tick, as the arbiter does), then asks for the next one. */
    private static String afterLongHold(int held, String from, String to, int bridgeAt) {
        var watch = new Watch();
        for (int t = 0; t <= held; t++) watch.observe(R, from, "idle", 0, "reimu", true, null, "NONE", t);
        var out = new java.util.ArrayList<Misfit>();
        return watch.enforce(R, to, false, false, bridgeAt, out);
    }

    @Test void rule2_anOnsetFaceLastsOnlyAShortOpening() {
        assertTrue(PresentationFit.onset(R, "surprise"), "surprise is an onset face");
        assertTrue(PresentationFit.onset(R, "leak_startle"), "the leak startle is an onset face");
        assertFalse(PresentationFit.onset(R, "afraid"), "dread is a sustained face, not an onset");
        assertFalse(PresentationFit.onset(R, "horrified"));
        assertTrue(R.onsetTicks() >= 10 && R.onsetTicks() <= 20, "a genuine surprise opens 10-20 ticks: " + R.onsetTicks());
        assertEquals("surprise", PresentationFit.afterOnset(R, "surprise", 0));
        assertEquals("surprise", PresentationFit.afterOnset(R, "surprise", R.onsetTicks()));
        assertEquals("", PresentationFit.afterOnset(R, "surprise", R.onsetTicks() + 1), "an onset never holds for seconds");
        assertEquals("afraid", PresentationFit.afterOnset(R, "afraid", 500), "a sustained reaction face keeps its hold");
    }

    @Test void rule3_weaknessTearsOnlyForARealHurt() {
        assertEquals("tired.teary", BodyStateRules.weaknessState(false, true), "a hurt weak body may cry");
        assertEquals("tired.dry", BodyStateRules.weaknessState(false, false), "fatigue, wetness or hunger alone gives a dry tired face");
        assertEquals("tired.sleepy", BodyStateRules.weaknessState(true, true), "low energy always drowses");
        assertEquals("teary", StateOverrides.face("tired.teary"));
        assertEquals("confused_small", StateOverrides.face("tired.dry"), "the dry baseline is a no-tear face");
        assertFalse(PresentationFit.RULES.cries(R.faces().get(StateOverrides.face("tired.dry"))), "the dry baseline never cries");
    }

    @Test void rule1_exposureBandSplitsByStatsAndAge() {
        assertEquals("", BodyStateRules.exposureBand(true, 80, false, false, false, false), "a dry, calm adult is comfortable");
        assertEquals("brave", BodyStateRules.exposureBand(true, 80, false, false, true, false), "a bold adult endures the rain");
        assertEquals("brave", BodyStateRules.exposureBand(true, 70, false, true, false, false), "a bold adult endures the cold");
        assertEquals("chill", BodyStateRules.exposureBand(true, 30, false, true, true, false), "a cold timid adult shivers");
        assertEquals("scared", BodyStateRules.exposureBand(false, 90, false, false, true, false), "a young body is afraid in the rain");
        assertEquals("scared", BodyStateRules.exposureBand(true, 80, true, false, true, false), "a timid adult is afraid in the rain");
        assertEquals("scared", BodyStateRules.exposureBand(true, 50, false, false, false, true), "a frightened body is afraid");
        assertEquals("concern", BodyStateRules.exposureBand(true, 50, false, false, true, false), "an ordinary adult only looks concerned");
        assertEquals("chill", BodyStateRules.exposureBand(true, 50, false, true, false, false), "a cold ordinary adult shivers");
        assertEquals("concern", BodyStateRules.exposureBand(true, 50, false, false, true, false), "a wet ordinary adult only looks concerned");
    }

    @Test void rule1_exposureFacesAreNotCryingComfort() {
        for (String band : new String[]{"brave", "chill", "scared", "concern"}) {
            String face = StateOverrides.activity("exposure.damp", band);
            assertFalse(FaceMood.of(face) == FaceMood.JOY, "exposure " + band + " is never a comfort face: " + face);
        }
        assertEquals("confused_small", StateOverrides.activity("exposure.damp", ""), "the closing row is the concerned adult");
        assertFalse(PresentationFit.RULES.cries(R.faces().get("cold")) && FaceMood.of("cold") == FaceMood.JOY);
    }

    @Test void rule4_reactionsWaitWhileTheirLineSounds() {
        assertTrue(FaceTier.replaces(FaceTier.Tier.MEDIUM, FaceTier.Tier.MEDIUM), "an equal tier replaces a running hold");
        assertFalse(FaceTier.replaces(FaceTier.Tier.MEDIUM, FaceTier.Tier.SHORT), "a lower tier never replaces a running hold");
        assertFalse(FaceTier.displaces(false, false, false, false, true, false, FaceTier.Tier.MEDIUM, FaceTier.Tier.MEDIUM),
                "a plain reaction does not displace a face whose line is speaking");
        assertFalse(FaceTier.displaces(false, false, false, false, true, false, FaceTier.Tier.SHORT, FaceTier.Tier.LONG),
                "even a higher tier waits for the line to end (dropped, not queued)");
        assertTrue(FaceTier.displaces(false, false, true, false, true, false, FaceTier.Tier.MEDIUM, FaceTier.Tier.MEDIUM),
                "a performance row owns its face and line");
        assertTrue(FaceTier.displaces(false, false, false, true, true, false, FaceTier.Tier.MEDIUM, FaceTier.Tier.MEDIUM),
                "a deferred beat that waits for its turn keeps its slot");
        assertTrue(FaceTier.displaces(true, false, false, false, true, false, FaceTier.Tier.SHORT, FaceTier.Tier.SHORT),
                "an urgent event still interrupts");
        assertTrue(FaceTier.displaces(false, true, false, false, false, false, FaceTier.Tier.SHORT, FaceTier.Tier.SHORT),
                "an open slot takes any tier");
        assertFalse(FaceTier.displaces(false, false, true, false, false, true, FaceTier.Tier.SHORT, FaceTier.Tier.LONG),
                "a bound beat is never replaced");
    }

    @Test void rule45_tearExitAlwaysPassesABridge() {
        // teary (2) -> closed_smile (1) is below cross.from=3, yet a crying face never smiles in one frame (T1, rule 5).
        assertEquals("neutral", afterLongHold(40, "teary", "closed_smile", 41), "the tear exit steps through the bridge face");
        assertEquals("neutral", afterLongHold(40, "confused_small", "closed_smile", 41), "any negative state face ends through the bridge");
        var watch = new Watch();
        watch.observe(R, "teary", "idle", 0, "reimu", true, null, "NONE", 0);
        List<Misfit> out = watch.observe(R, "neutral", "idle", 0, "reimu", true, null, "NONE", 20);
        assertTrue(reasons(out).isEmpty(), "the bridge face itself is calm, not a jump");
        for (int t = 21; t <= 20 + R.bridgeHold(); t++) watch.observe(R, "neutral", "idle", 0, "reimu", true, null, "NONE", t);
        assertEquals("closed_smile", watch.enforce(R, "closed_smile", false, false, 20 + R.bridgeHold(), new java.util.ArrayList<>()));
    }

    @Test void rule5_aLongHeldFaceStillCountsAsHistoryWhenItEnds() {
        // pa-1215a: teary held 25 s in sunshine, then closed_smile: the swing used to age out by its start tick and jump in one frame.
        assertEquals("neutral", afterLongHold(500, "teary", "closed_smile", 501), "the history window counts from the face's last tick");
        assertEquals("neutral", afterLongHold(500, "cry", "happy", 501), "a long cry still calms through the bridge");
    }

    @Test void rule5_noSubTenTickFlashBetweenTwoEmotionalFaces() {
        // pa-1215a: satisfied -> crooked_sneer(1 tick) -> smug: smug is a fresh beat but cannot cut the face before the floor.
        var watch = new Watch();
        watch.observe(R, "crooked_sneer", "swagger_idle", 0, "reimu", true, null, "NONE", 0);
        var out = new java.util.ArrayList<Misfit>();
        for (int t = 1; t < 10; t++) assertEquals("crooked_sneer", watch.enforce(R, "smug", false, true, t, out), "held at tick " + t);
        assertEquals("smug", watch.enforce(R, "smug", false, true, 10, out));
        assertTrue(out.stream().anyMatch(m -> m.text().startsWith("reason=hold")));
    }

    @Test void rule6_anAdultRiderKeepsSleepMealAndReactionBeforeItsRest() {
        // The adult exclusion only applies to the final rest pick: an adult captain asleep, eating, in labour/postpartum,
        // hat-walking, in a toilet beat or showing its own reaction keeps that clip and is never turned into the drift.
        assertEquals(HatRider.SLEEP, BodyStateRules.hatRider(true, false, false, false, false, true, false, false, false, false, true),
                "a sleeping adult captain sleeps");
        assertEquals(HatRider.MEAL, BodyStateRules.hatRider(true, false, false, false, false, false, true, false, false, false, true));
        assertEquals(HatRider.LABOR, BodyStateRules.hatRider(true, true, false, false, false, false, false, false, false, false, true));
        assertEquals(HatRider.BOAT_LABOR, BodyStateRules.hatRider(true, true, true, false, false, false, false, false, false, false, true));
        assertEquals(HatRider.POSTPARTUM, BodyStateRules.hatRider(true, false, false, true, false, false, false, false, false, false, true));
        assertEquals(HatRider.HAT_WALK, BodyStateRules.hatRider(true, false, false, false, true, false, false, false, false, false, true));
        assertEquals(HatRider.TOILET, BodyStateRules.hatRider(true, false, false, false, false, false, false, true, false, false, true));
        assertEquals(HatRider.REACTION, BodyStateRules.hatRider(true, false, false, false, false, false, false, false, true, true, true),
                "a startled adult captain shows its startle clip, not the drift");
        assertEquals(HatRider.DRIFT, BodyStateRules.hatRider(true, false, false, false, false, false, false, false, false, true, true),
                "an adult at rest on the hull drifts, never the young-only brim or cradle");
        assertEquals(HatRider.IDLE, BodyStateRules.hatRider(true, false, false, false, false, false, false, false, false, true, false));
        assertEquals(HatRider.BRIM, BodyStateRules.hatRider(false, false, false, false, false, false, false, false, false, true, true));
        assertEquals(HatRider.CRADLE, BodyStateRules.hatRider(false, false, false, false, false, false, false, false, false, false, true));
    }

    @Test void rule5_aPhysicalStateStillCutsTheFloor() {
        var watch = new Watch();
        var out = new java.util.ArrayList<Misfit>();
        watch.observe(R, "neutral", "idle", 0, "reimu", true, null, "NONE", 0);
        assertEquals("cold", watch.enforce(R, "frozen", true, false, 1, out), "the extreme still steps through its rise");
        watch.observe(R, "cold", "idle", 0, "reimu", true, null, "NONE", 1);
        assertEquals("frozen", watch.enforce(R, "frozen", true, false, 1 + R.riseHold(), out),
                "a physical state (the freeze) takes over from the floor");
        var hurt = new Watch();
        hurt.observe(R, "angry", "idle", 0, "reimu", true, null, "NONE", 0);
        assertEquals("impact_teary", hurt.enforce(R, "impact_teary", true, false, 1, out), "a hit shows at once (E12)");
    }
}
