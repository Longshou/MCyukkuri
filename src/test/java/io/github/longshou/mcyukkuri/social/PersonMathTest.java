package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.social.PersonMath.Answer;
import io.github.longshou.mcyukkuri.social.PersonMath.Attitude;
import io.github.longshou.mcyukkuri.social.PersonMath.Reading;
import org.junit.jupiter.api.Test;
import static io.github.longshou.mcyukkuri.social.PersonMath.*;
import static org.junit.jupiter.api.Assertions.*;

class PersonMathTest {
    private static Attitude judge(double wary, double quiet, double familiar, double bold, double care, double offered) {
        return attitude(new Reading(wary, quiet, familiar, bold, bold, care, offered, 5), null);
    }

    @Test void theSamePersonIsMetByWhatEachBodyIs() {
        assertEquals(Attitude.KEEP_OFF, judge(.85, 0, 0, .1, 0, 0));
        assertEquals(Attitude.WARY, judge(.55, 0, 0, .6, 0, 0));
        assertEquals(Attitude.CURIOUS, judge(.2, 0, 0, .8, 0, 0));
        assertEquals(Attitude.EASY, judge(.1, 0, 1, .5, 0, 0));
        assertEquals(Attitude.GUARD, judge(.6, 0, 0, .7, .9, 0));
        assertEquals(Attitude.KEEP_OFF, judge(.9, 0, 0, .1, .4, 0));
        assertEquals(Attitude.INGRATIATE, judge(.4, 0, 0, .4, 0, .9));
    }

    @Test void aPersonWhoDoesNothingIsGrownUsedTo() {
        assertTrue(room(.85, 1) < room(.85, 0) / 2 + 1);
        assertTrue(alert(.85, 1, 3) < alert(.85, 0, 3));
        assertNotEquals(Attitude.KEEP_OFF, judge(.7, 1, 0, .5, 0, 0));
        assertTrue(settling(.1) > settling(.9));
    }

    @Test void quietOnlyGrowsWhilePerceivedAwakeAndCoolsWhenAway() {
        int settle = settling(.5);
        long grown = advanceQuiet(0, 300, true, settle);
        assertEquals(300, grown);
        assertEquals(settle, advanceQuiet(settle - 10, 50, true, settle));
        assertTrue(advanceQuiet(grown, 120, false, settle) < grown);
        assertEquals(0, advanceQuiet(grown, 500, false, settle));
        assertEquals(grown, advanceQuiet(grown, 0, false, settle));
    }

    @Test void itFadesWithDistanceAndLeavesTheTrustedAlone() {
        assertEquals(0, room(.2, 0));
        assertTrue(alert(.8, 0, 2) > alert(.8, 0, 8));
        assertEquals(0, alert(.8, 0, 30));
        assertEquals(1, ease(0, .9));
        assertTrue(ease(.9, .8) < .4);
    }

    /** On the edge between two attitudes the one it takes holds. */
    @Test void anAttitudeDoesNotFlicker() {
        Attitude held = null;
        int turns = 0;
        for (int i = 0; i < 40; i++) {
            var next = attitude(new Reading(.62 + (i % 2) * .02, 0, 0, .45, .45, 0, 0, 5), held);
            if (held != null && next != held) turns++;
            held = next;
        }
        assertTrue(turns <= 1);
    }

    @Test void fearOfAPersonBlocksPlayUntilUsedToThemOrCalm() {
        assertTrue(afraid(Attitude.KEEP_OFF, .8, 0, .2));
        assertTrue(afraid(Attitude.WARY, .6, 0, 0));
        assertTrue(afraid(Attitude.WARY, .4, 0, .1));
        assertFalse(afraid(Attitude.WARY, .35, 0, 0));
        assertFalse(afraid(Attitude.WARY, .6, 1, 0));
        assertFalse(afraid(Attitude.EASY, .8, 0, 0));
        assertFalse(afraid(Attitude.GUARD, .7, 0, 0));
    }

    @Test void habituationEndsKnownHarmUntilStirredAgain() {
        int settle = settling(.5);
        assertTrue(activeHarm(true, 0));
        long partial = advanceQuiet(0, settle - 1, true, settle);
        assertTrue(activeHarm(true, (double) partial / settle));
        long full = advanceQuiet(partial, 1, true, settle);
        assertEquals(settle, full);
        assertFalse(activeHarm(true, (double) full / settle));
        // Losing sight/hearing of the harmer or cooling quiet below 1 ends/reopens harm accordingly.
        assertFalse(activeHarm(false, 0));
        long cooled = advanceQuiet(full, 10, false, settle);
        assertTrue(activeHarm(true, (double) cooled / settle));
        // A fresh blow or rush resets quietTicks to 0.
        assertTrue(activeHarm(true, 0));
    }

    @Test void stagesAdvanceStepwiseUnlessUrgentAndSettlingScalesByIdentity() {
        assertEquals(Stage.NOTICED, advanceStage(null, Attitude.KEEP_OFF, .5, false, 0));
        assertEquals(Attitude.WARY, stagedAttitude(Attitude.KEEP_OFF, Stage.NOTICED));
        assertEquals(Stage.NOTICED, advanceStage(Stage.NOTICED, Attitude.KEEP_OFF, .5, false, 4));
        assertEquals(Stage.LOOKED, advanceStage(Stage.NOTICED, Attitude.KEEP_OFF, .5, false, STAGE_BEAT));
        assertEquals(Attitude.WARY, stagedAttitude(Attitude.KEEP_OFF, Stage.LOOKED));
        assertEquals(Stage.WARY, advanceStage(Stage.LOOKED, Attitude.KEEP_OFF, .5, false, STAGE_BEAT));
        assertEquals(Attitude.WARY, stagedAttitude(Attitude.KEEP_OFF, Stage.WARY));
        assertEquals(Stage.DRAW_BACK, advanceStage(Stage.WARY, Attitude.KEEP_OFF, .5, false, STAGE_BEAT));
        assertEquals(Attitude.KEEP_OFF, stagedAttitude(Attitude.KEEP_OFF, Stage.DRAW_BACK));
        assertEquals(Stage.DRAW_BACK, advanceStage(Stage.NOTICED, Attitude.KEEP_OFF, .5, true, 0));

        assertTrue(settling(.5, Disposition.Group.WILD) > settling(.5, Disposition.Group.STRAY));
        assertTrue(settling(.5, Disposition.Group.STRAY) > settling(.5, Disposition.Group.OWNED));

        var timidEmpty = new Reading(.45, 0, 0, .15, .15, 0, 0, 4, 1.0, 0, false, false);
        assertEquals(Attitude.INGRATIATE, attitude(timidEmpty, null));
        var ownedEmpty = new Reading(.45, 0, 0, .15, .15, 0, 0, 4, 1.0, 0, false, true);
        assertNotEquals(Attitude.INGRATIATE, attitude(ownedEmpty, null));
        var harmed = new Reading(.30, 0, 0, .80, .80, 0, 0, 4, .10, 0, true, false);
        assertNotEquals(Attitude.CURIOUS, attitude(harmed, null));

        assertTrue(harmRank("struck_me") > harmRank("struck_kin"));
        assertTrue(harmRank("struck_kin") > harmRank("struck_friend"));
        assertTrue(harmRank("struck_friend") > harmRank("struck_known"));
        assertTrue(harmRank("struck_known") > harmRank("struck_peer"));
        assertTrue(harmRank("struck_peer") > harmRank("stranger_near"));
    }

    @Test void everyBodyAnswersAPersonByWhatItIs() {
        assertEquals(Answer.SLIP, answer(Attitude.KEEP_OFF, true, true, false));
        assertEquals(Answer.BEG, answer(Attitude.WARY, true, false, true));
        assertEquals(Answer.SHOW_OFF, answer(Attitude.EASY, false, true, false));
        assertEquals(Answer.SLIP, answer(Attitude.WARY, false, false, true));
        assertEquals(Answer.CURIOUS, answer(Attitude.CURIOUS, false, false, false));
        assertEquals(Answer.WARY, answer(Attitude.GUARD, false, false, false));
        assertEquals(Answer.GREET, answer(Attitude.EASY, false, false, false));
    }

    @Test void followingIsBeingWalkedAfterForAWhile() {
        assertTrue(trails(3, 1.5, 1.5));
        assertFalse(trails(3, 0, 4.3), "standing about while somebody comes up");
        assertFalse(trails(3, 1.5, 0), "walking off from somebody who stays");
        assertFalse(trails(9, 1.5, 1.5));
        assertEquals(200, followPatience(0));
        assertEquals(400, followPatience(1));
    }

    @Test void fewStrikeAPersonAndSoonLeaveOff() {
        assertFalse(PersonAttack.dares(55, false));
        assertTrue(PersonAttack.dares(88, false));
        assertTrue(PersonAttack.dares(30, true));
        assertEquals(1, PersonAttack.blows(70));
        assertEquals(2, PersonAttack.blows(92));
    }
}
