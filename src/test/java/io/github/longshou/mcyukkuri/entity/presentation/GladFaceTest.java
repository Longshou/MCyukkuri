package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Ask;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Gate;
import io.github.longshou.mcyukkuri.mind.MindMood;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The swallow of a good meal (user 11-29 丧亲之后吃到好吃的应该是比较平淡或者比较开心，不应该欣喜若狂；没心没肺的、食物太好吃可以): a low body shows a
 * mild face that fits its mood, a body near rest a small content smile, a carefree body or exceptionally good food the full delight,
 * through the real face data and the same admission every beat starts with.
 */
class GladFaceTest {
    private static final MindMood.Traits CAREFREE = new MindMood.Traits(100, 100, 0, 100, 0, false, 0x8000),
            CLINGING = new MindMood.Traits(0, 0, 100, 0, 100, false, 0x8000);

    private static MindMood mood(float comfort, float activation, String low, MindMood.Traits traits) {
        var mood = new MindMood();
        mood.restore(comfort, activation, low);
        if (traits != null) mood.advance(new MindMood.Pulls(), traits);
        return mood;
    }

    private static Gate showing(String face, long at) {
        var gate = new Gate();
        gate.show(face, new Ask(false, false, true, false, ""), at, mood(0, 1, null, null));
        return gate;
    }

    private static String glad(String want, Gate gate, MindMood mood, long now) {
        return FaceRules.glad(want, face -> FaceRules.lead(face, gate, mood, now, false).isEmpty() && FaceRules.reaches(face, mood));
    }

    @Test void aGrievingBodyEatingGoodFoodShowsTheTearfulSmileNotDelight() {
        var grieving = mood(-.8f, 1, "sad", CLINGING);
        var gate = showing("teary", 0);
        for (var want : new String[] {"sparkle", "happy"})
            assertEquals("teary_smile", glad(want, gate, grieving, 40), want + " out of reach and crossing from the tears");
        // Deep in the low, long after the tears were last seen: still out of reach, so still the bittersweet face.
        assertEquals("teary_smile", glad("sparkle", new Gate(), grieving, 4000));
    }

    @Test void theSameBodyNearRestShowsASmallContentSmile() {
        var gate = showing("teary", 0);
        // The tears were over 20 ticks of calm ago: no crossing left; comfort is back at rest.
        for (long at : new long[] {10, 40}) gate.show("neutral", new Ask(false, false, true, false, ""), at, mood(0, .5f, null, null));
        var resting = mood(0, .5f, null, CLINGING);
        assertEquals("closed_smile", glad("sparkle", gate, resting, 60));
        assertEquals("closed_smile", glad("happy", new Gate(), resting, 60));
    }

    @Test void justAfterTheTearsTheWayBackIsTheTearfulSmileEvenAtRest() {
        assertEquals("teary_smile", glad("sparkle", showing("teary", 0), mood(0, .5f, null, CLINGING), 30));
    }

    @Test void aCarefreeBodyAtHighComfortStillShowsTheFullDelight() {
        var lively = mood(.4f, .5f, null, CAREFREE);
        assertEquals("sparkle", glad("sparkle", new Gate(), lively, 100));
        assertEquals("happy", glad("happy", new Gate(), lively, 100));
    }

    @Test void theCarefreeReachFurtherThanTheClinging() {
        var carefree = mood(-.05f, .5f, null, CAREFREE);
        var clinging = mood(-.05f, .5f, null, CLINGING);
        assertEquals("sparkle", glad("sparkle", new Gate(), carefree, 100));
        assertNotEquals("sparkle", glad("sparkle", new Gate(), clinging, 100));
        assertEquals("closed_smile", glad("sparkle", new Gate(), clinging, 100));
    }

    @Test void exceptionallyGoodFoodWidensTheReachOfAnyBody() {
        var plain = mood(-.2f, 1, "sad", CLINGING);
        assertEquals("teary_smile", glad("sparkle", new Gate(), plain, 100), "the clinging body, no relish: bittersweet");
        var treat = mood(-.2f, 1, "sad", CLINGING);
        treat.relish(.4f);
        assertEquals("sparkle", glad("sparkle", new Gate(), treat, 100), "a treat lifts the reach");
        var fine = mood(-.2f, 1, "sad", CLINGING);
        fine.relish(.2f);
        assertEquals("closed_smile", glad("sparkle", new Gate(), fine, 100), "fine food lifts it less");
    }

    @Test void aFaceThatIsNoSmileIsLeftAlone() {
        var grieving = mood(-.8f, 1, "sad", CLINGING);
        assertEquals("teary", glad("teary", new Gate(), grieving, 100));
        assertEquals("teary_smile", glad("teary_smile", new Gate(), grieving, 100));
    }

    private static String opening(String semantic, Facts facts) {
        return Moments.face(Moments.performanceRow(semantic, facts), 0, Moments.familyFace(Moments.performanceFamily(semantic)));
    }

    @Test void theMealRowsHaveAQuieterAuthoredAlternativeChosenByTheMoodFact() {
        for (var semantic : new String[] {"joy.meal_tasty", "joy.meal_swallow"}) {
            var facts = Facts.of("fed").state("swallow");
            assertEquals(semantic.equals("joy.meal_tasty") ? "sparkle" : "happy", opening(semantic, facts), semantic + " opens on its own glad face");
            assertEquals("teary_smile", opening(semantic, facts.mood("teary_smile")), semantic);
            assertEquals("closed_smile", opening(semantic, facts.mood("closed_smile")), semantic);
        }
    }

    @Test void milestonesAreNotDecorativeAndAdaptToLowSpirits() {
        for (var semantic : new String[] {"joy.child_grown", "joy.lesson_learned", "joy.skill_shine", "joy.meal_joy",
                "joy.birth_done", "joy.home_match", "joy.meal_tasty"}) {
            var defaultRow = Moments.performanceRow(semantic, Facts.of(""));
            assertEquals(false, Moments.decorative(defaultRow), semantic + " must not be decorative: " + defaultRow);
            assertEquals("teary_smile", opening(semantic, Facts.of("").mood("teary_smile")), semantic + " shows tearful joy in low spirits");
            assertEquals("closed_smile", opening(semantic, Facts.of("").mood("closed_smile")), semantic + " shows a small smile near rest");
            assertEquals(true, Moments.milestone(semantic), semantic + " retries when busy");
        }
        assertEquals("achievement", PresentationFit.RULES.causes().get("joy.child_grown"));
        assertEquals("achievement", PresentationFit.RULES.causes().get("joy.lesson_learned"));
        assertEquals("achievement", PresentationFit.RULES.causes().get("joy.skill_shine"));
        assertEquals("birth", PresentationFit.RULES.causes().get("joy.birth_done"));
        assertEquals("pairing", PresentationFit.RULES.causes().get("joy.home_match"));
        assertEquals("meal_content", Moments.clip("behavior_meal_content"));
        assertFalse(Moments.milestone("joy.food_notice"), "food_notice is not a milestone");
        assertFalse(Moments.milestone("joy.meal_swallow"), "meal_swallow is not a milestone");
        for (var mood : new String[] {"", "closed_smile", "teary_smile"}) {
            var noticeFacts = mood.isEmpty() ? Facts.of("take_food") : Facts.of("take_food").mood(mood);
            var swallowFacts = (mood.isEmpty() ? Facts.of("fed") : Facts.of("fed").mood(mood)).state("swallow");
            assertEquals(true, Moments.decorative(Moments.performanceRow("joy.food_notice", noticeFacts)),
                    "joy.food_notice stays decorative for mood=" + mood);
            assertEquals(true, Moments.decorative(Moments.performanceRow("joy.meal_swallow", swallowFacts)),
                    "joy.meal_swallow stays decorative for mood=" + mood);
        }
        assertNull(Moments.row("condition_lonely"), "unused condition_lonely row removed");
        assertEquals("", Moments.select("conditions", "lonely", ""), "unused conditions.lonely mapping removed");
    }

    @Test void deferredMilestoneStopsForGriefPainWaterCustodyDangerOrStaleReason() {
        var ok = new Moments.MilestoneState(true, false, false, false, false, false, false, false, false,
                false, false, false, false, false, false, false, false, false, true);
        assertEquals(true, Moments.allowDeferredMilestone(ok));
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, true)), "dead");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, true, false, false, false, false, false, false, false, false, false, false, true)), "grieving");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, true, false, false, false, false, false, false, false, false, false, true)), "mourning");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, false, true, false, false, false, false, false, false, false, false, true)), "hurting");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, false, false, true, false, false, false, false, false, false, false, true)), "weak");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, false, false, false, true, false, false, false, false, false, false, true)), "inWater");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, false, false, false, false, true, false, false, false, false, false, true)), "inCustody");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, false, false, false, false, false, true, false, false, false, false, true)), "carried");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, false, false, false, false, false, false, true, false, false, false, true)), "fighting");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, false, false, false, false, false, false, false, true, false, false, true)), "hunting");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, true, false, true)), "inDanger");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, true, true)), "threatHeld");
        assertEquals(false, Moments.allowDeferredMilestone(new Moments.MilestoneState(true, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false)), "caller guard false");
    }

    // ---- the preview card: three eaters, one liked food (scripts/build_player_entries.py `meal_mood_showcase` quotes these three) ----

    /** One face step an eater showed and how many ticks it stood. */
    record Phase(String face, int ticks) {
        @Override public String toString() { return face + "x" + ticks; }
    }

    /**
     * One eater's face stream around one liked bite (FINE food, relish .2): {@code lead} ticks of what it showed before, the swallow's
     * face (the gladdest it admits, shown for SWALLOW_TICKS and at least the 10-tick floor), the melt face (satisfied) offered once at the
     * swallow's end as LifeMeal does, then the background face of a body with that mood: a sorrow's rest face or the plain one.
     */
    static List<Phase> meal(MindMood.Traits t, float comfort, String low, int calmTicks, String before) {
        var mood = mood(comfort, .5f, low, t);
        var gate = new Gate();
        var beat = new Ask(false, false, true, false, "");
        var background = new Ask(false, false, false, false, "");
        var phases = new ArrayList<Phase>();
        long now = 0;
        class Rec { void add(String face) {
            if (!phases.isEmpty() && phases.getLast().face().equals(face)) phases.set(phases.size() - 1, new Phase(face, phases.getLast().ticks() + 1));
            else phases.add(new Phase(face, 1)); } }
        var rec = new Rec();
        if (low != null) gate.show("teary", beat, now, mood);
        for (int i = 0; i < calmTicks; i++, now++) { mood.advance(new MindMood.Pulls(), t); gate.show(before, background, now, mood); }
        phases.clear();
        for (int i = 0; i < 20; i++, now++) { mood.advance(new MindMood.Pulls(), t); rec.add(gate.show(before, background, now, mood).face()); }
        mood.relish(.2f);
        final long at = now;
        final var moodNow = mood;
        String swallow = FaceRules.glad("sparkle", face -> FaceRules.lead(face, gate, moodNow, at, false).isEmpty() && FaceRules.reaches(face, moodNow));
        String rest = mood.comfort() < -.3f ? "side_teary" : "neutral";
        String melt = null;
        for (int i = 0; i < 120; i++, now++) {
            mood.advance(new MindMood.Pulls(), t);
            if (i == 8) {
                long here = now;
                if (FaceRules.lead("satisfied", gate, mood, here, false).isEmpty() && FaceRules.reaches("satisfied", mood)) melt = "satisfied";
            }
            String want = i < 8 ? swallow : melt != null && i < 60 + 8 ? melt : rest;
            boolean shown = i < 8 || melt != null && i < 60 + 8;
            rec.add(gate.show(want, shown ? beat : background, now, mood).face());
        }
        return phases;
    }

    @Test void theThreeEatersOfThePreviewCardQuotedByTheShowcase() {
        assertEquals("[tearyx20, teary_smilex20, side_tearyx100]", meal(CLINGING, -.8f, "sad", 0, "teary").toString(), "deep in the grief");
        assertEquals("[neutralx20, closed_smilex8, satisfiedx60, neutralx52]", meal(CLINGING, -.5f, "sad", 400, "neutral").toString(), "near rest");
        assertEquals("[neutralx20, sparklex8, satisfiedx60, neutralx52]", meal(CAREFREE, .4f, null, 0, "neutral").toString(), "carefree");
    }
}
