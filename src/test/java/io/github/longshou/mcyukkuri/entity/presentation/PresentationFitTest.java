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
        assertEquals("anger", R.faces().get("fierce").family());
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

    @Test void aOneShotDropDoesNotRepeatSoon() {
        var watch = new Watch();
        watch.observe(R, "teary", "droop", 0, "reimu", true, null, "NONE", 0);
        watch.observe(R, "teary", "idle", 40, "reimu", true, null, "NONE", 40);
        assertTrue(reasons(watch.observe(R, "teary", "droop", 80, "reimu", true, null, "NONE", 80)).contains("reason=repeat"));
        assertFalse(reasons(watch.observe(R, "teary", "droop", 400, "reimu", true, null, "NONE", 400)).contains("reason=repeat"));
    }

    @Test void anExclusiveFaceStaysWithItsForms() {
        assertTrue(reasons(new Watch().observe(R, "fierce", "idle", 0, "reimu", true, null, "NONE", 0)).contains("reason=scope"));
        assertFalse(reasons(new Watch().observe(R, "fierce", "idle", 0, "reimu_deibu", true, null, "NONE", 0)).contains("reason=scope"));
        assertTrue(reasons(new Watch().observe(R, "sukkiri_grin", "idle", 0, "reimu", false, null, "NONE", 0)).contains("reason=scope"));
    }

    @Test void anEntryOpensWithAFaceThatFitsItsCause() {
        var r = new Rules(R.faces(), R.situations(), R.clips(), R.tagFamily(), R.tagFits(), Map.of("sad.street_warning", "yield"), R.poles(),
                R.sudden(), R.minHold(), R.riseInto(), R.riseFrom(), R.riseWindow(), R.crossFrom(), R.crossWindow(), R.bridgeMax(),
                R.bridgeHold(), R.courseKinds(), R.course(), R.cites());
        assertTrue(reasons(PresentationFit.entry(r, "sad.street_warning", "row", "cry", "idle", "reimu", true)).contains("reason=cause"),
                "nobody cries for giving way");
        assertTrue(PresentationFit.entry(r, "sad.street_warning", "row", "neutral", "idle", "reimu", true).isEmpty());
    }

    @Test void aLineCitesTheRuleItsReasonChecks() {
        assertEquals("reason=cross rule=T1 face=happy after=cry", PresentationFit.line(R, new Misfit("k", "reason=cross face=happy after=cry")));
        assertEquals("reason=scope rule=E2 face=fierce", PresentationFit.line(R, new Misfit("k", "reason=scope face=fierce")));
    }

    @Test void aHeldFaceIsJudgedOnce() {
        var watch = new Watch();
        watch.observe(R, "neutral", "idle", 0, "reimu", true, null, "NONE", 0);
        assertFalse(watch.observe(R, "frozen", "idle", 0, "reimu", true, null, "NONE", 40).isEmpty());
        assertTrue(watch.observe(R, "frozen", "idle", 0, "reimu", true, null, "NONE", 41).isEmpty());
    }
}
