package io.github.longshou.mcyukkuri.predator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.predator.PredatorHuntChoice.RecoveryPlan;
import io.github.longshou.mcyukkuri.predator.PredatorHuntChoice.RoofContext;
import io.github.longshou.mcyukkuri.predator.PredatorHuntChoice.RoofOpening;
import io.github.longshou.mcyukkuri.predator.PredatorHuntChoice.RoofTactic;
import io.github.longshou.mcyukkuri.predator.PredatorHuntChoice.StruckOutcome;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class PredatorHuntChoiceTest {
    @Test
    void boldOrHungryWithLightWoundShakesOff() {
        assertEquals(StruckOutcome.SHAKE_OFF,
                PredatorHuntChoice.afterBlow(75, .85, 1, 0, 25, 55, true));
        assertEquals(StruckOutcome.SHAKE_OFF,
                PredatorHuntChoice.afterBlow(58, .85, 1, 0, 15, 55, true));
    }

    @Test
    void timidSeverelyWoundedOrBurnedBreaksOff() {
        assertEquals(StruckOutcome.BREAK_OFF,
                PredatorHuntChoice.afterBlow(30, .80, 1, 0, 50, 55, true));
        assertEquals(StruckOutcome.BREAK_OFF,
                PredatorHuntChoice.afterBlow(85, .55, 2, 0, 25, 55, true));
        assertEquals(StruckOutcome.BREAK_OFF,
                PredatorHuntChoice.afterBlow(95, .90, 0, 1, 10, 55, true));
        assertEquals(StruckOutcome.BREAK_OFF,
                PredatorHuntChoice.afterBlow(95, .90, 0, 0, 10, 55, false));
    }

    @Test
    void recoveryPrefersHomeWhenBadlyHurtElsePerchOrGround() {
        assertEquals(RecoveryPlan.GO_HOME,
                PredatorHuntChoice.pickRecovery(true, true, true, true, .60, 2, 60));
        assertEquals(RecoveryPlan.PERCH_LICK,
                PredatorHuntChoice.pickRecovery(true, true, true, true, .85, 1, 60));
        assertEquals(RecoveryPlan.GROUND_LICK,
                PredatorHuntChoice.pickRecovery(false, false, false, true, .80, 1, 50));
    }

    @Test
    void breakOffTicksLongerWhenHurtOrTimid() {
        int lightBoldHungry = PredatorHuntChoice.breakOffTicks(85, 1, .9, 10, 55);
        int hurtTimidFed = PredatorHuntChoice.breakOffTicks(25, 2, .5, 50, 55);
        assertTrue(hurtTimidFed > lightBoldHungry);
        assertTrue(lightBoldHungry >= 160 && hurtTimidFed <= 600);
    }

    @Test
    void openShedFavorsFlyInWhenHungry() {
        var openShed = new RoofOpening(5, 3, true, true);
        var ctx = new RoofContext(.85, 55, 50, 80, openShed, 1, 0, true, false, false);
        assertEquals(RoofTactic.FLY_IN, PredatorHuntChoice.chooseRoofTactic(ctx, t -> false));
    }

    @Test
    void closedHutDoorGapFavorsWalkInWhenHungryAndClever() {
        var hutDoor = new RoofOpening(1, 2, false, true);
        var ctx = new RoofContext(.90, 80, 40, 80, hutDoor, 1, 0, true, false, false);
        assertEquals(RoofTactic.LAND_WALK_IN, PredatorHuntChoice.chooseRoofTactic(ctx, t -> false));
    }

    @Test
    void patientPredatorWithArmedDefenderWaitsOnPerch() {
        var hutDoor = new RoofOpening(1, 2, false, true);
        var ctx = new RoofContext(.45, 75, 95, 80, hutDoor, 2, 1, true, false, false);
        assertEquals(RoofTactic.WAIT_PERCH, PredatorHuntChoice.chooseRoofTactic(ctx, t -> false));
    }

    @Test
    void cleverLessHungryPredatorWithOtherPreySwitchesTarget() {
        var hutDoor = new RoofOpening(1, 2, false, true);
        var ctx = new RoofContext(.25, 80, 40, 80, hutDoor, 1, 1, true, true, false);
        assertEquals(RoofTactic.OTHER_PREY, PredatorHuntChoice.chooseRoofTactic(ctx, t -> false));
    }

    @Test
    void excludedTacticsFallThroughToNextAndEventuallyGiveUp() {
        var openShed = new RoofOpening(5, 3, true, true);
        var ctx = new RoofContext(.85, 70, 75, 80, openShed, 1, 0, true, false, false);
        var first = PredatorHuntChoice.chooseRoofTactic(ctx, Set.of()::contains);
        assertEquals(RoofTactic.FLY_IN, first);
        var second = PredatorHuntChoice.chooseRoofTactic(ctx, Set.of(RoofTactic.FLY_IN)::contains);
        assertTrue(second != RoofTactic.FLY_IN && second != RoofTactic.GIVE_UP);
        var noneLeft = PredatorHuntChoice.chooseRoofTactic(ctx,
                Set.of(RoofTactic.FLY_IN, RoofTactic.LAND_WALK_IN, RoofTactic.WAIT_PERCH, RoofTactic.OTHER_PREY)::contains);
        assertEquals(RoofTactic.GIVE_UP, noneLeft);
    }

    @Test
    void tiredPredatorGivesUpAtRoof() {
        var openShed = new RoofOpening(5, 3, true, true);
        var ctx = new RoofContext(.5, 50, 50, 12, openShed, 1, 0, true, false, true);
        assertEquals(RoofTactic.GIVE_UP, PredatorHuntChoice.chooseRoofTactic(ctx, t -> false));
    }

    @Test
    void waitPerchTicksScaleWithPatienceAndHunger() {
        int impatient = PredatorHuntChoice.waitPerchTicks(15, .1, 80);
        int patientHungry = PredatorHuntChoice.waitPerchTicks(90, .9, 80);
        assertTrue(patientHungry > impatient);
    }
}
