package io.github.longshou.mcyukkuri.social;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CannibalDriveTest {
    @Test
    void hungerCanOutweighScornForTheSamePrey() {
        var harsh = new Temperament(55, 0, 20, 60, 0);
        // Fear of this opponent puts the hunt just below a harsh observer's escalation score.
        assertTrue(CannibalDrive.hunt(11, harsh, 8, 0, 0).willing());
        assertFalse(CannibalDrive.hunt(11, harsh, 8, 0, 60).willing());
        assertTrue(CannibalDrive.hunt(10, harsh, 8, 0, 60).willing());
        assertTrue(CannibalDrive.hunt(11, harsh, 6, 0, 60).willing());
    }

    @Test
    void equallyHungryHuntersCanGiveOppositeAnswers() {
        var willing = new Temperament(55, 10, 60, 60, 10);
        var reluctant = new Temperament(55, 95, 60, 60, 95);
        assertTrue(CannibalDrive.hunt(8, willing, 0, -2, 51).willing());
        assertFalse(CannibalDrive.hunt(8, reluctant, 0, -2, 0).willing());
    }

    @Test
    void anOrdinaryBodyRefusesCarrionEvenAtZeroNutrition() {
        for (float nutrition = 0; nutrition < 4; nutrition++) {
            assertFalse(CannibalDrive.carrion(nutrition, 0, 50, 50, false, 0).willing(), "fresh at " + nutrition);
            assertFalse(CannibalDrive.carrion(nutrition, 1, 50, 50, false, 0).willing(), "stale at " + nutrition);
        }
    }

    @Test
    void aStarvingLowTraitBodyEatsAFreshOneButKinAndFondnessHoldItBack() {
        // The `carrion` scene's eating group: friendliness and self-control 10, nutrition 2.
        assertTrue(CannibalDrive.carrion(2, 0, 10, 10, false, 0).willing());
        assertFalse(CannibalDrive.carrion(2, 0, 10, 10, true, 0).willing());
        assertFalse(CannibalDrive.carrion(2, 0, 10, 10, false, 100).willing());
        // Hunger alone moves the score: 30/30 eats only at nutrition 0.
        assertTrue(CannibalDrive.carrion(0, 0, 30, 30, false, 0).willing());
        assertFalse(CannibalDrive.carrion(1, 0, 30, 30, false, 0).willing());
    }

    @Test
    void aStaleBodyNeedsBothTraitsNearTheFloor() {
        assertTrue(CannibalDrive.carrion(0, 1, 10, 10, false, 0).willing());
        assertFalse(CannibalDrive.carrion(0, 1, 30, 30, false, 0).willing());
        assertTrue(CannibalDrive.carrion(0, 0, 30, 30, false, 0).willing());
    }

    @Test
    void lowScornStillRequiresTheWillingnessFloor() {
        var traits = new Temperament(55, 20, 0, 60, 20);
        assertTrue(CannibalDrive.hunt(10, traits, 6, 0, 42).willing());
        assertFalse(CannibalDrive.hunt(10, traits, 7, 0, 42).willing());
    }
}
