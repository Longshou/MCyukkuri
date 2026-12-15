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

/** The `[presentation] fit` trace over the exported table (FaceRulesTest has the transition rules): each rule flags its own counter-example and passes the legal path. */
class PresentationFitTest {
    private static final Rules R = PresentationFit.RULES;

    /** A crying face (transitions.json entry.tears: the sad and bittersweet families from intensity 2 up). */
    private static boolean cries(String face) {
        var f = R.faces().get(face);
        return (f.family().equals("sad") || f.family().equals("bittersweet")) && f.intensity() >= 2;
    }

    private static List<String> reasons(List<Misfit> misfits) {
        return misfits.stream().map(m -> m.text().split(" ")[0]).toList();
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

    @Test void anEmotionCourseLimitsTheOppositePole() {
        var watch = new Watch();
        assertTrue(reasons(watch.observe(R, "happy", "idle", 0, "reimu", true, "GRIEF", "PEAK")).contains("reason=course"));
        assertFalse(reasons(new Watch().observe(R, "closed_smile", "idle", 0, "reimu", true, "GRIEF", "FADING")).contains("reason=course"));
        assertFalse(reasons(new Watch().observe(R, "teary", "idle", 0, "reimu", true, "GRIEF", "PEAK")).contains("reason=course"));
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
        assertTrue(reasons(new Watch().observe(R, "biting", "idle", 0, "reimu", true, null, "NONE")).contains("reason=scope"));
        assertFalse(reasons(new Watch().observe(R, "biting", "idle", 0, "remilia", true, null, "NONE")).contains("reason=scope"));
        assertTrue(reasons(new Watch().observe(R, "sukkiri_grin", "idle", 0, "reimu", false, null, "NONE")).contains("reason=scope"));
    }

    private static Rules withCauses(Map<String, String> causes) {
        return new Rules(R.faces(), R.situations(), R.clips(), R.tagFamily(), R.tagFits(), causes, R.poles(), R.courseKinds(), R.course(),
                R.cites());
    }

    @Test void anEntryOpensWithAFaceThatFitsItsCause() {
        var r = withCauses(Map.of("sad.street_warning", "yield"));
        assertTrue(reasons(PresentationFit.entry(r, "sad.street_warning", "row", "cry", "idle", "reimu", true)).contains("reason=cause"),
                "nobody cries for giving way");
        assertTrue(PresentationFit.entry(r, "sad.street_warning", "row", "neutral", "idle", "reimu", true).isEmpty());
    }

    @Test void aHeldFaceIsJudgedOnce() {
        var watch = new Watch();
        watch.observe(R, "neutral", "idle", 0, "reimu", true, null, "NONE");
        assertFalse(watch.observe(R, "angry", "tremble", 0, "reimu", true, null, "NONE").isEmpty(), "trembling is fear or cold");
        assertTrue(watch.observe(R, "angry", "tremble", 0, "reimu", true, null, "NONE").isEmpty());
    }

    @Test void aLineCitesTheRuleItsReasonChecks() {
        assertEquals("reason=cross rule=T1 face=happy after=cry", PresentationFit.line(R, new Misfit("k", "reason=cross face=happy after=cry")));
        assertEquals("reason=scope rule=E2 face=biting", PresentationFit.line(R, new Misfit("k", "reason=scope face=biting")));
    }

    // ---- rules 1-5 and the pa-1215a shared faults ----

    @Test void rule3_weaknessTearsOnlyForARealHurt() {
        assertEquals("tired.teary", BodyStateRules.weaknessState(false, true), "a hurt weak body may cry");
        assertEquals("tired.dry", BodyStateRules.weaknessState(false, false), "fatigue, wetness or hunger alone gives a dry tired face");
        assertEquals("tired.sleepy", BodyStateRules.weaknessState(true, true), "low energy always drowses");
        assertEquals("teary", StateOverrides.face("tired.teary"));
        assertEquals("confused_small", StateOverrides.face("tired.dry"), "the dry baseline is a no-tear face");
        assertFalse(cries(StateOverrides.face("tired.dry")), "the dry baseline never cries");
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
            assertFalse(FaceRules.Mood.of(face) == FaceRules.Mood.JOY, "exposure " + band + " is never a comfort face: " + face);
        }
        assertEquals("confused_small", StateOverrides.activity("exposure.damp", ""), "the closing row is the concerned adult");
        assertFalse(cries("cold") && FaceRules.Mood.of("cold") == FaceRules.Mood.JOY);
    }

    @Test void rule4_reactionsWaitWhileTheirLineSounds() {
        assertTrue(FaceRules.replaces(FaceRules.Tier.MEDIUM, FaceRules.Tier.MEDIUM), "an equal tier replaces a running hold");
        assertFalse(FaceRules.replaces(FaceRules.Tier.MEDIUM, FaceRules.Tier.SHORT), "a lower tier never replaces a running hold");
        assertFalse(FaceRules.displaces(false, false, false, false, true, false, FaceRules.Tier.MEDIUM, FaceRules.Tier.MEDIUM),
                "a plain reaction does not displace a face whose line is speaking");
        assertFalse(FaceRules.displaces(false, false, false, false, true, false, FaceRules.Tier.SHORT, FaceRules.Tier.LONG),
                "even a higher tier waits for the line to end (dropped, not queued)");
        assertTrue(FaceRules.displaces(false, false, true, false, true, false, FaceRules.Tier.MEDIUM, FaceRules.Tier.MEDIUM),
                "a performance row owns its face and line");
        assertTrue(FaceRules.displaces(false, false, false, true, true, false, FaceRules.Tier.MEDIUM, FaceRules.Tier.MEDIUM),
                "a deferred beat that waits for its turn keeps its slot");
        assertTrue(FaceRules.displaces(true, false, false, false, true, false, FaceRules.Tier.SHORT, FaceRules.Tier.SHORT),
                "an urgent event still interrupts");
        assertTrue(FaceRules.displaces(false, true, false, false, false, false, FaceRules.Tier.SHORT, FaceRules.Tier.SHORT),
                "an open slot takes any tier");
        assertFalse(FaceRules.displaces(false, false, true, false, false, true, FaceRules.Tier.SHORT, FaceRules.Tier.LONG),
                "a bound beat is never replaced");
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

}
