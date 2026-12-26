package io.github.longshou.mcyukkuri.mind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.mind.EmotionCourse.Kind;
import io.github.longshou.mcyukkuri.mind.EmotionCourse.Precedence;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class EmotionCoursePrecedenceTest {
    @Test
    void strongerAndNearerFeelingOvertakesWeakerOne() {
        // Mild grief yields to predator terror.
        assertTrue(Precedence.overtakes(Kind.GRIEF, .25f, 200, 1000, false, Kind.TERROR, .8f));
        // Tiny joy yields to parting.
        assertTrue(Precedence.overtakes(Kind.JOY, .2f, 0, 600, false, Kind.PARTING, .5f));
        // Weak terror yields to strong pile rage once rage salience clears hysteresis.
        assertTrue(Precedence.overtakes(Kind.TERROR, .2f, 400, 600, false, Kind.RAGE, .6f));
        // Deep fresh grief is not displaced by a mild fright.
        assertFalse(Precedence.overtakes(Kind.GRIEF, .9f, 50, 2000, false, Kind.TERROR, .2f));
        // A non-fading joy of high pull still holds against a near-equal rival inside hysteresis.
        float joySal = Precedence.salience(Kind.JOY, .8f, 0, 600);
        assertFalse(Precedence.overtakes(Kind.JOY, .8f, 0, 600, false, Kind.RAGE, joySal + .02f));
        // A fading course yields to anything above the fading floor, and holds against tiny noise below it.
        assertTrue(Precedence.overtakes(Kind.GRIEF, .8f, 950, 1000, true, Kind.JOY, .2f));
        assertFalse(Precedence.overtakes(Kind.GRIEF, .8f, 950, 1000, true, Kind.TERROR, .1f));
        // Firm fright (>= FIRM_FRIGHT = 0.6) bypasses hysteresis against non-terror feelings when strictly more salient.
        float griefSal = Precedence.salience(Kind.GRIEF, .8f, 0, 1000);
        float firmTerrorPower = griefSal / Precedence.weight(Kind.TERROR) + .01f;
        assertTrue(firmTerrorPower >= EmotionCourse.FIRM_FRIGHT);
        assertTrue(Precedence.overtakes(Kind.GRIEF, .8f, 0, 1000, false, Kind.TERROR, firmTerrorPower));
    }

    @Test
    void protectedAndStrongerSameKindCoursesResistWeakerEvents() {
        assertFalse(Precedence.replacesSameKind(.9f, EmotionEvent.KIN_LOST, 0, 1f, EmotionEvent.ACCESSORY_LOST, 0));
        assertFalse(Precedence.replacesSameKind(.5f, EmotionEvent.KIN_LOST, 0, .9f, EmotionEvent.SOCIAL_HURT, 0));
        assertFalse(Precedence.replacesSameKind(.5f, EmotionEvent.KIN_LOST, 0, .9f, EmotionEvent.SEPARATED, 0));
        assertFalse(Precedence.replacesSameKind(.5f, EmotionEvent.KIN_LOST, 0, .9f, EmotionEvent.KIN_DYING, 0));
        assertTrue(Precedence.replacesSameKind(.5f, EmotionEvent.KIN_LOST, 0, .8f, EmotionEvent.KIN_LOST, 0));
        assertFalse(Precedence.replacesSameKind(.4f, EmotionEvent.DISCIPLINED, 1, .9f, EmotionEvent.SOCIAL_HURT, 0));
        // Unscolded aftermath (beat == 0) is not protected.
        assertTrue(Precedence.replacesSameKind(.4f, EmotionEvent.DISCIPLINED, 0, .5f, EmotionEvent.SOCIAL_HURT, 0));
        assertFalse(Precedence.replacesSameKind(1f, EmotionEvent.WOUND_DISTRESS, 0, .2f, EmotionEvent.FRIGHTENED, 0));
        assertTrue(Precedence.replacesSameKind(.2f, EmotionEvent.FRIGHTENED, 0, .5f, EmotionEvent.WOUND_DISTRESS, 0));
    }

    @Test
    void witnessScaleAndEventIdGradeByHarmAndBondAndDedupe() {
        UUID attacker = new UUID(1, 2);
        assertNull(EmotionEvent.witnessEventId(null, 100L));
        assertEquals("witness:" + EmotionEvent.woundEventId(false, attacker, 100L), EmotionEvent.witnessEventId(attacker, 100L));

        float strangerLight = EmotionEvent.witnessScale(.5f, 0f);
        float strangerHeavy = EmotionEvent.witnessScale(3f, 0f);
        float kinLight = EmotionEvent.witnessScale(.5f, 1f);
        float kinHeavy = EmotionEvent.witnessScale(3f, 1f);
        assertTrue(strangerLight < strangerHeavy);
        assertTrue(strangerLight < kinLight);
        assertTrue(kinLight < kinHeavy);
        assertEquals(1f, kinHeavy, 1e-5f);
        assertTrue(strangerLight >= .1f && strangerLight < .25f);
    }

    @Test
    void fightBackStashesGriefAndHoldsRageWhileFighting() {
        var griefPlan = Precedence.fightBack(Kind.GRIEF, false, false);
        assertTrue(griefPlan.endActive());
        assertTrue(griefPlan.stashGrief());

        var disciplinedGrief = Precedence.fightBack(Kind.GRIEF, true, false);
        assertTrue(disciplinedGrief.endActive());
        assertTrue(disciplinedGrief.stashGrief());

        var terrorPlan = Precedence.fightBack(Kind.TERROR, false, false);
        assertTrue(terrorPlan.endActive());
        assertFalse(terrorPlan.stashGrief());

        var sameDisciplinedTerror = Precedence.fightBack(Kind.TERROR, true, false);
        assertFalse(sameDisciplinedTerror.endActive());
        assertFalse(sameDisciplinedTerror.stashGrief());

        var otherDisciplinedTerror = Precedence.fightBack(Kind.TERROR, true, true);
        assertTrue(otherDisciplinedTerror.endActive());
        assertFalse(otherDisciplinedTerror.stashGrief());

        // Deep grief does not retake the face mid-puff, and resumes once fighting ends.
        assertFalse(Precedence.canRebalance(Kind.RAGE, .6f, 10, 1000, false, true, Kind.GRIEF, .95f, false));
        assertTrue(Precedence.canRebalance(Kind.RAGE, .6f, 10, 1000, false, false, Kind.GRIEF, .95f, false));
    }

    @Test
    void twoFadingFeelingsNeverSwapPlaces() {
        float ragePull = EmotionCourse.Stage.pull(.6f, 1700, 2365);
        float terrorPull = EmotionCourse.Stage.pull(.6f, 1440, 2004);
        assertTrue(ragePull >= Precedence.FADING_FLOOR);
        assertTrue(terrorPull >= Precedence.FADING_FLOOR);
        // Sanity check: raw overtakes() would allow swapping both ways when both are fading.
        assertTrue(Precedence.overtakes(Kind.RAGE, .6f, 1700, 2365, true, Kind.TERROR, terrorPull));
        assertTrue(Precedence.overtakes(Kind.TERROR, .6f, 1440, 2004, true, Kind.RAGE, ragePull));
        // In rebalance, a fading displaced course cannot steal the front from any active course.
        assertFalse(Precedence.canRebalance(Kind.RAGE, .6f, 1700, 2365, true, false, Kind.TERROR, terrorPull, true));
        assertFalse(Precedence.canRebalance(Kind.TERROR, .6f, 1440, 2004, true, false, Kind.RAGE, ragePull, true));
        // It still resumes once the foreground ends.
        assertTrue(Precedence.canRebalance(null, 0f, 0, 0, false, false, Kind.TERROR, terrorPull, true));
    }
}
