package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.pet.SpoilSteps.Step;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpoilStepsTest {

    @Test void escalatesMonotonicallyThroughAllVisibleSteps() {
        var calm = SpoilSteps.step(65, 65, 70, 40);
        var demanding = SpoilSteps.step(50, 50, 50, 50);
        var picky = SpoilSteps.step(40, 40, 38, 62);
        var defiant = SpoilSteps.step(34, 35, 32, 68);
        var bully = SpoilSteps.step(15, 18, 12, 85);

        assertEquals(Step.NONE, calm);
        assertEquals(Step.DEMANDING, demanding);
        assertEquals(Step.PICKY, picky);
        assertEquals(Step.DEFIANT, defiant);
        assertEquals(Step.BULLY, bully);
    }

    @Test void demandCooldownAndTasteShiftTrackSpoilingLevel() {
        double noneLvl = SpoilSteps.level(70, 70, 75, 35);
        double highLvl = SpoilSteps.level(18, 20, 15, 85);
        assertEquals(1.0, SpoilSteps.requestCooldownFactor(noneLvl), 1e-6);
        assertTrue(SpoilSteps.requestCooldownFactor(highLvl) < 0.70);

        assertEquals(0, SpoilSteps.tasteShift(70, 70, 75, 35));
        assertTrue(SpoilSteps.tasteShift(20, 20, 20, 80) >= 12);
    }

    @Test void statusKeyAndRecoveryRulesWorkWithoutExtraMeter() {
        assertEquals("", SpoilSteps.statusKey(Step.NONE));
        assertEquals("status.mcyukkuri.spoil.demanding", SpoilSteps.statusKey(Step.DEMANDING));
        assertEquals("status.mcyukkuri.spoil.bully", SpoilSteps.statusKey(Step.BULLY));

        assertTrue(SpoilSteps.recoversToday(0, 3));
        assertTrue(SpoilSteps.recoversToday(3, 3));
        assertFalse(SpoilSteps.recoversToday(4, 3));
        assertEquals(58, SpoilSteps.pickinessAfterCalmDay(60, 40));
        assertEquals(40, SpoilSteps.pickinessAfterCalmDay(40, 40));
        assertEquals(30, SpoilSteps.pickinessAfterCalmDay(30, 40));
    }
}
