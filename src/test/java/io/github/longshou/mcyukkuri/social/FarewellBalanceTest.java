package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.social.FarewellBalance.Choice;
import io.github.longshou.mcyukkuri.social.FarewellBalance.Inputs;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FarewellBalanceTest {
    @Test void weakHungryTiredOrInDangerGetsNone() {
        assertEquals(Choice.NONE, FarewellBalance.weigh(new Inputs(0.9f, 70f, 70f, 1.0, 1.0, 1.0, true, 50, 80, 50, 0.2f, 0, 0.1f, 0, 0.65, 0, false, false, false, true, true, true)).choice());
        assertEquals(Choice.NONE, FarewellBalance.weigh(new Inputs(0.9f, 70f, 15f, 1.0, 1.0, 1.0, false, 50, 80, 50, 0.2f, 0, 0.1f, 0, 0.65, 0, false, false, false, true, true, true)).choice());
        assertEquals(Choice.NONE, FarewellBalance.weigh(new Inputs(0.9f, 10f, 70f, 1.0, 1.0, 1.0, false, 50, 80, 50, 0.2f, 0, 0.1f, 0, 0.65, 0, false, false, false, true, true, true)).choice());
        assertEquals(Choice.NONE, FarewellBalance.weigh(new Inputs(0.9f, 70f, 70f, 1.0, 1.0, 1.0, false, 50, 80, 50, 0.2f, 0, 0.85f, 0, 0.65, 0, false, false, false, true, true, true)).choice());
        assertEquals(Choice.NONE, FarewellBalance.weigh(new Inputs(0.05f, 70f, 70f, 1.0, 1.0, 1.0, false, 50, 80, 50, 0.2f, 0, 0.1f, 0, 0.65, 0, false, false, false, true, true, true)).choice());
    }

    @Test void stoicWithGoodHomeAndKidsClears() {
        var in = new Inputs(0.45f, 80f, 80f, 1.0, 1.0, 1.0, false, 85, 30, 50, 0.9f, 2, 0.05f, 0, 0.30, 0, false, false, false, true, true, true);
        var d = FarewellBalance.weigh(in);
        assertEquals(Choice.CLEAR, d.choice());
        assertTrue(d.clearScore() > d.buryScore());
    }

    @Test void deeplyBondedWithPoorHomeOrDangerBuriesAndLeaves() {
        var in = new Inputs(0.95f, 70f, 70f, 1.0, 1.0, 1.0, false, 35, 85, 60, 0.2f, 1, 0.45f, 0, 0.65, 0, false, false, false, true, true, true);
        var d = FarewellBalance.weigh(in);
        assertEquals(Choice.BURY_AND_LEAVE, d.choice());
        assertFalse(d.waitMigration());
        assertTrue(d.buryScore() > d.clearScore());
    }

    @Test void leavingWithoutBuryingWinsWhenPoorHomeSmellAndNoLeaves() {
        var in = new Inputs(0.25f, 70f, 70f, 1.0, 1.0, 1.0, false, 20, 20, 80, 0.1f, 0, 0.50f, 1.2, 0.20, 0.5, false, false, false, false, false, true);
        var d = FarewellBalance.weigh(in);
        assertEquals(Choice.LEAVE, d.choice());
        assertTrue(d.leaveScore() >= FarewellBalance.MIN_CHOICE_SCORE);
    }

    @Test void smallTimidOrphanDrawsNearWithoutBeingAbleToDragOrBury() {
        var in = new Inputs(0.90f, 85f, 85f, 0.40, 1.0, 1.0, false, 40, 85, 20, 0.25f, 0, 0.05f, 0.0, 0.65, 0.6, true, false, false, true, true, true);
        var d = FarewellBalance.weigh(in);
        assertEquals(0.0, d.clearScore());
        assertEquals(0.0, d.buryScore());
        assertEquals(Choice.DRAW_NEAR, d.choice());
        assertTrue(FarewellBalance.drawNearWeight(d.drawNearScore()) <= 50.0);
    }

    @Test void newbornAndDeadlyColdFlagWaitMigration() {
        var withBaby = new Inputs(0.95f, 70f, 70f, 1.0, 1.0, 1.0, false, 35, 90, 60, 0.15f, 1, 0.3f, 0, 0.65, 0, false, true, false, true, true, true);
        var dBaby = FarewellBalance.weigh(withBaby);
        assertEquals(Choice.BURY_AND_LEAVE, dBaby.choice());
        assertTrue(dBaby.waitMigration());

        var cold = new Inputs(0.95f, 70f, 70f, 1.0, 1.0, 1.0, false, 35, 90, 60, 0.15f, 0, 0.3f, 0, 0.65, 0, false, false, true, true, true, true);
        var dCold = FarewellBalance.weigh(cold);
        assertEquals(Choice.BURY_AND_LEAVE, dCold.choice());
        assertTrue(dCold.waitMigration());
    }

    @Test void nonFreeCannotBuryOrLeaveHome() {
        var pet = new Inputs(0.95f, 80f, 80f, 1.0, 1.0, 1.0, false, 50, 90, 50, 0.1f, 0, 0.1f, 0, 0.65, 0, false, false, false, true, true, false);
        var d = FarewellBalance.weigh(pet);
        assertNotEquals(Choice.BURY_AND_LEAVE, d.choice());
        assertNotEquals(Choice.LEAVE, d.choice());
        assertEquals(0.0, d.buryScore());
        assertEquals(0.0, d.leaveScore());
    }

    @Test void abilityDeterminesDragAndCoverWithoutAgeBan() {
        assertTrue(FarewellBalance.canDrag(1.0, 1.0, 80f, 1.0, false));
        assertFalse(FarewellBalance.canDrag(0.45, 1.0, 100f, 1.0, false));
        assertFalse(FarewellBalance.canDrag(0.20, 0.20, 100f, 1.0, false));
        assertFalse(FarewellBalance.canDrag(0.80, 1.15, 20f, 0.3, false));
        assertFalse(FarewellBalance.canDrag(1.0, 1.0, 80f, 1.0, true));

        assertTrue(FarewellBalance.canCover(1.0, 1.0));
        assertTrue(FarewellBalance.canCover(0.85, 1.15));
        assertFalse(FarewellBalance.canCover(0.45, 1.0));
        assertFalse(FarewellBalance.canCover(0.20, 0.15));
    }

    @Test void actsBreakOffForHungerWarmthDangerAndNight() {
        assertTrue(FarewellBalance.canActNow(50f, 50f, 0.1f, false, false, false));
        assertFalse(FarewellBalance.canActNow(10f, 50f, 0.1f, false, false, false));
        assertFalse(FarewellBalance.canActNow(50f, 8f, 0.1f, false, false, false));
        assertFalse(FarewellBalance.canActNow(50f, 50f, 0.6f, false, false, false));
        assertFalse(FarewellBalance.canActNow(50f, 50f, 0.1f, true, false, false));
        assertFalse(FarewellBalance.canActNow(50f, 50f, 0.1f, false, true, false));
        assertFalse(FarewellBalance.canActNow(50f, 50f, 0.1f, false, false, true));
    }

    @Test void drawNearPullFadesWithGriefSmellAndHungerAndVisitCoolsDown() {
        var fresh = FarewellBalance.weigh(new Inputs(0.90f, 85f, 85f, 0.40, 1.0, 1.0, false, 40, 85, 20, 0.25f, 0, 0.05f, 0.0, 0.65, 0.6, true, false, false, true, true, true));
        var faded = FarewellBalance.weigh(new Inputs(0.90f, 85f, 25f, 0.40, 1.0, 1.0, false, 40, 85, 20, 0.25f, 0, 0.05f, 1.0, 0.10, 0.6, true, false, false, true, true, true));
        assertTrue(fresh.drawNearScore() > faded.drawNearScore());
        assertTrue(FarewellBalance.drawCooldownTicks(85, 0.65, 0.0) < FarewellBalance.drawCooldownTicks(85, 0.10, 1.0));
        assertTrue(FarewellBalance.drawVisitTicks(85, 0.65) > FarewellBalance.drawVisitTicks(20, 0.10));
    }

    @Test void boldLargerOrphanWantsToLeaveMoreThanSmallTimidOne() {
        var smallTimid = FarewellBalance.weigh(new Inputs(0.90f, 85f, 85f, 0.35, 1.0, 1.0, false, 40, 85, 20, 0.25f, 0, 0.05f, 0.0, 0.65, 0.4, true, false, false, true, true, true));
        var largerBold = FarewellBalance.weigh(new Inputs(0.60f, 80f, 45f, 0.68, 1.0, 1.0, false, 40, 35, 85, 0.20f, 0, 0.10f, 0.9, 0.25, 0.9, true, false, false, true, true, true));
        assertTrue(largerBold.leaveScore() > smallTimid.leaveScore());
        assertEquals(Choice.LEAVE, largerBold.choice());
    }

    @Test void leadershipIsDeterministic() {
        UUID a = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID b = UUID.fromString("00000000-0000-0000-0000-000000000002");
        double mate = FarewellBalance.leadScore(0.9f, 50, 50, false, true, false);
        double kin = FarewellBalance.leadScore(0.9f, 50, 50, false, false, false);
        assertTrue(FarewellBalance.leadsOver(mate, b, kin, a));
        assertTrue(FarewellBalance.leadsOver(kin, a, kin, b));
        assertFalse(FarewellBalance.leadsOver(kin, b, kin, a));
    }

    @Test void conservationLeafLoadsAndStainWipe() {
        assertEquals(4, FarewellBalance.remainingLeafLoads(0));
        assertEquals(3, FarewellBalance.remainingLeafLoads(1));
        assertEquals(0, FarewellBalance.remainingLeafLoads(4));
        assertEquals(0, FarewellBalance.remainingLeafLoads(6));

        assertEquals(4, FarewellBalance.expectedMaterials(4, false));
        assertEquals(5, FarewellBalance.expectedMaterials(4, true));
        assertEquals(5, FarewellBalance.expectedMaterials(7, true));

        assertEquals(1.0f, FarewellBalance.stainFraction(0), 1e-4f);
        assertEquals(2f / 3f, FarewellBalance.stainFraction(1), 1e-4f);
        assertEquals(1f / 3f, FarewellBalance.stainFraction(2), 1e-4f);
        assertEquals(0.0f, FarewellBalance.stainFraction(3), 1e-4f);

        int s = 0;
        s = FarewellBalance.nextWipeStage(s, true, false, false);
        assertEquals(1, s);
        s = FarewellBalance.nextWipeStage(s, false, true, false);
        assertEquals(2, s);
        s = FarewellBalance.nextWipeStage(s, false, false, true);
        assertEquals(3, s);
    }

    @Test void griefMigrationBonusAndWait() {
        assertTrue(FarewellBalance.griefMigrationBonus(0.9f, 80) > 1.2f);
        assertTrue(FarewellBalance.griefMigrationBonus(0.2f, 20) < FarewellBalance.griefMigrationBonus(0.9f, 80));
        assertTrue(FarewellBalance.migrationMayDepart(false, false));
        assertFalse(FarewellBalance.migrationMayDepart(true, false));
        assertFalse(FarewellBalance.migrationMayDepart(false, true));
    }

    @Test void clipOffsetTurnsWithTheBodyAsTheModelDoes() {
        double[] south = FarewellBalance.clipOffset(0.5, 2.0, 0);
        assertEquals(-0.5, south[0], 1e-9);
        assertEquals(2.0, south[1], 1e-9);
        double[] west = FarewellBalance.clipOffset(0.5, 2.0, 90);
        assertEquals(-2.0, west[0], 1e-9);
        assertEquals(-0.5, west[1], 1e-9);
    }

    @Test void stickWayFollowsTemperAndBodyBeforeChance() {
        for (double roll : new double[] {0, 0.5, 0.999}) {
            assertTrue(FarewellBalance.tossesStick(0.1, 85, 70, 60, 1.0, roll));
            assertFalse(FarewellBalance.tossesStick(0.9, 85, 50, 60, 1.0, roll));
            assertFalse(FarewellBalance.tossesStick(0.4, 25, 40, 60, 1.0, roll));
            assertFalse(FarewellBalance.tossesStick(0.3, 70, 50, 10, 1.0, roll));
            assertFalse(FarewellBalance.tossesStick(0.1, 85, 70, 60, 0.6, roll));
        }
        assertTrue(FarewellBalance.tossFits(1.0, 1.0));
        assertFalse(FarewellBalance.tossFits(0.5, 1.0));
    }
}
