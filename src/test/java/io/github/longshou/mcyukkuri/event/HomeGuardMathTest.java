package io.github.longshou.mcyukkuri.event;

import io.github.longshou.mcyukkuri.event.HomeGuardMath.Action;
import io.github.longshou.mcyukkuri.event.HomeGuardMath.Inputs;
import io.github.longshou.mcyukkuri.event.HomeGuardMath.IntruderAnswer;
import io.github.longshou.mcyukkuri.event.HomeGuardMath.IntruderInputs;
import io.github.longshou.mcyukkuri.event.HomeGuardMath.IntruderKind;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HomeGuardMathTest {

    private static Inputs basePet() {
        return new Inputs(
                true, false, false, false,
                true, false, true, false, true,
                50, 50, 50, 50, 50,
                30, 0.0, 0, 0,
                70f, 1.0, 1.0, 1, IntruderKind.STRAY);
    }

    @Test void boldStrongStrictPetBlocksAndPuffs() {
        var in = new Inputs(
                true, false, false, false,
                true, false, true, false, true,
                88, 35, 65, 40, 80,
                35, 0.0, 0, 0,
                80f, 1.2, 0.9, 1, IntruderKind.STRAY);
        var w = HomeGuardMath.weigh(in);
        assertEquals(Action.BLOCK_PUFF, w.choice(), () -> "expected BLOCK_PUFF got " + w);
    }

    @Test void attachedPetCallsMasterWhenOutnumberedAndHeard() {
        var in = new Inputs(
                true, false, false, false,
                true, false, true, false, true,
                45, 55, 60, 90, 65,
                45, 0.0, 0, 15,
                75f, 0.9, 2.2, 3, IntruderKind.STRAY);
        var w = HomeGuardMath.weigh(in);
        assertEquals(Action.CALL_MASTER, w.choice(), () -> "expected CALL_MASTER got " + w);
    }

    @Test void unheardMasterRemovesCallOption() {
        var in = new Inputs(
                true, false, false, false,
                true, false, false, false, true,
                40, 55, 50, 95, 65,
                45, 0.0, 0, 25,
                75f, 0.8, 2.2, 3, IntruderKind.STRAY);
        var w = HomeGuardMath.weigh(in);
        assertNotEquals(Action.CALL_MASTER, w.choice());
        assertEquals(Action.HIDE, w.choice(), () -> "expected HIDE when master cannot hear got " + w);
    }

    @Test void timidWeakOrFrightenedPetHides() {
        var in = new Inputs(
                true, true, false, false,
                true, false, false, false, true,
                15, 50, 40, 30, 40,
                10, 0.4, 0, 40,
                75f, 0.5, 1.3, 2, IntruderKind.WILD);
        var w = HomeGuardMath.weigh(in);
        assertEquals(Action.HIDE, w.choice(), () -> "expected HIDE got " + w);
    }

    @Test void hungryFriendlyLenientPetWithFormerFriendJoinsMeal() {
        var in = new Inputs(
                true, false, false, false,
                true, false, true, false, true,
                45, 85, 35, 30, 15,
                10, 0.1, 25, 0,
                20f, 0.9, 0.9, 1, IntruderKind.STRAY);
        var w = HomeGuardMath.weigh(in);
        assertEquals(Action.JOIN_MEAL, w.choice(), () -> "expected JOIN_MEAL got " + w);
    }

    @Test void banditCrewPreventsJoiningMeal() {
        var in = new Inputs(
                true, false, false, false,
                true, false, true, false, true,
                45, 85, 35, 30, 15,
                10, 0.0, 25, 0,
                20f, 0.9, 2.4, 3, IntruderKind.BANDIT);
        var w = HomeGuardMath.weigh(in);
        assertNotEquals(Action.JOIN_MEAL, w.choice(), "bandits must not invite sharing the master's food");
    }

    @Test void myonIsOverprotectiveComparedToOrdinaryPet() {
        var ordinary = new Inputs(
                true, false, false, false,
                true, false, true, false, true,
                50, 60, 50, 60, 50,
                25, 0.0, 0, 15,
                45f, 1.0, 1.3, 2, IntruderKind.STRAY);
        var myon = new Inputs(
                true, false, false, true,
                true, false, true, false, true,
                50, 60, 50, 60, 50,
                25, 0.0, 0, 15,
                45f, 1.0, 1.3, 2, IntruderKind.STRAY);
        assertTrue(HomeGuardMath.weigh(myon).blockPuff() > HomeGuardMath.weigh(ordinary).blockPuff());
        assertEquals(Action.BLOCK_PUFF, HomeGuardMath.weigh(myon).choice());
    }

    @Test void masterArrivingOrLosingCourageChangesMind() {
        var alone = new Inputs(
                true, false, false, false,
                true, false, true, false, true,
                42, 50, 50, 80, 60,
                40, 0.0, 0, 20,
                75f, 0.9, 1.4, 2, IntruderKind.STRAY);
        var before = HomeGuardMath.weigh(alone);
        var withMaster = new Inputs(
                true, false, false, false,
                true, true, true, false, true,
                42, 50, 50, 80, 60,
                40, 0.0, 0, 20,
                75f, 0.9, 1.4, 2, IntruderKind.STRAY);
        var after = HomeGuardMath.weigh(withMaster);
        assertTrue(after.blockPuff() > before.blockPuff(), "master arrival boosts courage");
        assertTrue(HomeGuardMath.shouldSwitch(before.choice(), after, true, false));

        var lost = new Inputs(
                true, false, false, false,
                true, false, false, true, true,
                65, 45, 50, 40, 65,
                30, 0.0, 0, 45,
                75f, 0.9, 1.2, 1, IntruderKind.STRAY);
        var lostW = HomeGuardMath.weigh(lost);
        assertEquals(Action.HIDE, lostW.choice());
        assertTrue(HomeGuardMath.shouldSwitch(Action.BLOCK_PUFF, lostW, false, true));
    }

    @Test void intruderAnswersByOwnNumbers() {
        assertEquals(IntruderAnswer.FLEE, HomeGuardMath.intruderAnswer(new IntruderInputs(
                80, 20, 10, 80f, 1.2, 0.8, 1, IntruderKind.STRAY, false, true, false)), "lost puff flees");
        assertEquals(IntruderAnswer.FLEE, HomeGuardMath.intruderAnswer(new IntruderInputs(
                70, 30, 10, 70f, 1.0, 1.0, 0, IntruderKind.STRAY, true, false, false)), "stray flees arriving master");
        assertEquals(IntruderAnswer.BEG, HomeGuardMath.intruderAnswer(new IntruderInputs(
                35, 65, 10, 25f, 0.8, 1.1, 0, IntruderKind.STRAY, false, false, false)), "hungry friendly stray begs");
        assertEquals(IntruderAnswer.PUFF_BACK, HomeGuardMath.intruderAnswer(new IntruderInputs(
                85, 25, 0, 80f, 1.2, 0.9, 2, IntruderKind.BANDIT, false, false, false)), "bold crew bandit puffs back");
        assertEquals(IntruderAnswer.PUFF_BACK, HomeGuardMath.intruderAnswer(new IntruderInputs(
                80, 30, 0, 70f, 1.2, 0.9, 0, IntruderKind.STRAY, false, false, false)), "bold well-fed stray puffs back");
        assertEquals(IntruderAnswer.FLEE, HomeGuardMath.intruderAnswer(new IntruderInputs(
                20, 30, 35, 80f, 0.7, 1.2, 0, IntruderKind.STRAY, false, false, false)), "timid full stray flees");
    }

    @Test void teachingDirectionMatchesAction() {
        assertTrue(HomeGuardMath.praiseWorthy(Action.BLOCK_PUFF));
        assertTrue(HomeGuardMath.praiseWorthy(Action.CALL_MASTER));
        assertFalse(HomeGuardMath.praiseWorthy(Action.JOIN_MEAL));
        assertTrue(HomeGuardMath.scoldWorthy(Action.JOIN_MEAL));
        assertFalse(HomeGuardMath.scoldWorthy(Action.BLOCK_PUFF));
    }

    @Test void basePetWeighingIsFiniteAndValid() {
        var w = HomeGuardMath.weigh(basePet());
        assertNotNull(w.choice());
        assertFalse(Double.isNaN(w.blockPuff()));
        assertFalse(Double.isNaN(w.callMaster()));
        assertFalse(Double.isNaN(w.hide()));
        assertFalse(Double.isNaN(w.joinMeal()));
    }
}
