package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.social.FarewellBalance.Choice;
import io.github.longshou.mcyukkuri.social.FarewellBalance.Inputs;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FarewellBalanceTest {
    private static Inputs base() {
        return new Inputs(
                0.6f, 70f, 70f,
                true, false, false,
                50, 50, 50,
                0.5f, 0, 0.1f,
                false, false,
                true, true, true);
    }

    @Test void weakBabyOrHungryCannotAct() {
        assertEquals(Choice.NONE, FarewellBalance.weigh(new Inputs(0.9f, 70f, 70f, true, false, true, 50, 80, 50, 0.2f, 0, 0.1f, false, false, true, true, true)).choice());
        assertEquals(Choice.NONE, FarewellBalance.weigh(new Inputs(0.9f, 70f, 70f, false, true, false, 50, 80, 50, 0.2f, 0, 0.1f, false, false, true, true, true)).choice());
        assertEquals(Choice.NONE, FarewellBalance.weigh(new Inputs(0.9f, 70f, 15f, true, false, false, 50, 80, 50, 0.2f, 0, 0.1f, false, false, true, true, true)).choice());
        assertEquals(Choice.NONE, FarewellBalance.weigh(new Inputs(0.9f, 10f, 70f, true, false, false, 50, 80, 50, 0.2f, 0, 0.1f, false, false, true, true, true)).choice());
        assertEquals(Choice.NONE, FarewellBalance.weigh(new Inputs(0.9f, 70f, 70f, true, false, false, 50, 80, 50, 0.2f, 0, 0.85f, false, false, true, true, true)).choice());
    }

    @Test void stoicWithGoodHomeAndKidsClears() {
        var in = new Inputs(0.45f, 80f, 80f, true, false, false, 85, 30, 50, 0.9f, 2, 0.05f, false, false, true, true, true);
        var d = FarewellBalance.weigh(in);
        assertEquals(Choice.CLEAR, d.choice());
        assertTrue(d.clearScore() > d.buryScore());
    }

    @Test void deeplyBondedWithPoorHomeOrDangerBuriesAndLeaves() {
        var in = new Inputs(0.95f, 70f, 70f, true, false, false, 35, 85, 60, 0.2f, 1, 0.45f, false, false, true, true, true);
        var d = FarewellBalance.weigh(in);
        assertEquals(Choice.BURY_AND_LEAVE, d.choice());
        assertFalse(d.waitMigration());
        assertTrue(d.buryScore() > d.clearScore());
    }

    @Test void newbornAndDeadlyColdFlagWaitMigration() {
        var withBaby = new Inputs(0.95f, 70f, 70f, true, false, false, 35, 90, 60, 0.15f, 1, 0.3f, true, false, true, true, true);
        var dBaby = FarewellBalance.weigh(withBaby);
        assertEquals(Choice.BURY_AND_LEAVE, dBaby.choice());
        assertTrue(dBaby.waitMigration());

        var cold = new Inputs(0.95f, 70f, 70f, true, false, false, 35, 90, 60, 0.15f, 0, 0.3f, false, true, true, true, true);
        var dCold = FarewellBalance.weigh(cold);
        assertEquals(Choice.BURY_AND_LEAVE, dCold.choice());
        assertTrue(dCold.waitMigration());
    }

    @Test void nonFreeCannotMigrateAway() {
        var pet = new Inputs(0.95f, 80f, 80f, true, false, false, 50, 90, 50, 0.1f, 0, 0.1f, false, false, true, true, false);
        var d = FarewellBalance.weigh(pet);
        assertNotEquals(Choice.BURY_AND_LEAVE, d.choice());
        assertEquals(0.0, d.buryScore());
    }

    @Test void actsBreakOffForHungerWarmthDangerAndNight() {
        assertTrue(FarewellBalance.canActNow(50f, 50f, 0.1f, false, false, false, false));
        assertFalse(FarewellBalance.canActNow(10f, 50f, 0.1f, false, false, false, false));
        assertFalse(FarewellBalance.canActNow(50f, 8f, 0.1f, false, false, false, false));
        assertFalse(FarewellBalance.canActNow(50f, 50f, 0.6f, false, false, false, false));
        assertFalse(FarewellBalance.canActNow(50f, 50f, 0.1f, true, false, false, false));
        assertFalse(FarewellBalance.canActNow(50f, 50f, 0.1f, false, true, false, false));
    }

    @Test void juvenileCanHelpBurialButNotBaby() {
        assertTrue(FarewellBalance.childCanHelp(true, false, true, false, 50f, 50f, 0.1f));
        assertFalse(FarewellBalance.childCanHelp(false, true, true, false, 50f, 50f, 0.1f));
        assertFalse(FarewellBalance.childCanHelp(true, false, true, false, 10f, 50f, 0.1f));
    }

    @Test void childNeverBuriesByItself() {
        assertFalse(FarewellBalance.childCanHelp(true, false, false, false, 80f, 80f, 0f));
    }

    @Test void leavingAloneGoesByAbilityNotAge() {
        // A newborn's size never gets away, however bold; a nearly grown young one does, however timid.
        assertFalse(FarewellBalance.canLeaveAlone(0.2, 100f, 100f, 100, 1.0, false));
        assertTrue(FarewellBalance.canLeaveAlone(0.7, 80f, 80f, 0, 1.0, false));
        // In between it is nerve and wounds that tip it.
        assertTrue(FarewellBalance.canLeaveAlone(0.42, 85f, 90f, 90, 1.0, false));
        assertFalse(FarewellBalance.canLeaveAlone(0.42, 85f, 90f, 20, 1.0, false));
        assertFalse(FarewellBalance.canLeaveAlone(0.42, 85f, 90f, 90, 0.4, false));
    }

    @Test void tooHungryTiredOrWeakCannotSetOut() {
        assertFalse(FarewellBalance.canLeaveAlone(0.7, 10f, 80f, 90, 1.0, false));
        assertFalse(FarewellBalance.canLeaveAlone(0.7, 80f, 5f, 90, 1.0, false));
        assertFalse(FarewellBalance.canLeaveAlone(0.7, 80f, 80f, 90, 1.0, true));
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
        // Facing south (yaw 0) what lies before her is at +Z, and model +X comes out toward -X.
        double[] south = FarewellBalance.clipOffset(0.5, 2.0, 0);
        assertEquals(-0.5, south[0], 1e-9);
        assertEquals(2.0, south[1], 1e-9);
        // Facing west (yaw 90): before her is -X.
        double[] west = FarewellBalance.clipOffset(0.5, 2.0, 90);
        assertEquals(-2.0, west[0], 1e-9);
        assertEquals(-0.5, west[1], 1e-9);
    }

    @Test void stickWayFollowsTemperAndBodyBeforeChance() {
        for (double roll : new double[] {0, 0.5, 0.999}) {
            // Quick, strong and bold: tossed. Patient, worn out, clumsy or small: planted.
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
