package io.github.longshou.mcyukkuri.social;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
            assertFalse(CannibalDrive.carrion(nutrition, 0, 50, 50, false, 0, 0).willing(), "fresh at " + nutrition);
            assertFalse(CannibalDrive.carrion(nutrition, 1, 50, 50, false, 0, 0).willing(), "stale at " + nutrition);
        }
    }

    @Test
    void aStarvingLowTraitBodyEatsAFreshOneButKinAndFondnessHoldItBack() {
        // The `carrion` scene's eating group: friendliness and self-control 10, nutrition 2.
        assertTrue(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 0).willing());
        assertFalse(CannibalDrive.carrion(2, 0, 10, 10, true, 0, 0).willing());
        assertFalse(CannibalDrive.carrion(2, 0, 10, 10, false, 100, 0).willing());
        // Hunger alone moves the score: 30/30 eats only at nutrition 0.
        assertTrue(CannibalDrive.carrion(0, 0, 30, 30, false, 0, 0).willing());
        assertFalse(CannibalDrive.carrion(1, 0, 30, 30, false, 0, 0).willing());
    }

    @Test
    void aStaleBodyNeedsBothTraitsNearTheFloor() {
        assertTrue(CannibalDrive.carrion(0, 1, 10, 10, false, 0, 0).willing());
        assertFalse(CannibalDrive.carrion(0, 1, 30, 30, false, 0, 0).willing());
        assertTrue(CannibalDrive.carrion(0, 0, 30, 30, false, 0, 0).willing());
    }

    @Test
    void lowScornStillRequiresTheWillingnessFloor() {
        var traits = new Temperament(55, 20, 0, 60, 20);
        assertTrue(CannibalDrive.hunt(10, traits, 6, 0, 42).willing());
        assertFalse(CannibalDrive.hunt(10, traits, 7, 0, 42).willing());
    }

    @Test
    void aGuardsFearOfTheWatcherCanTalkAHungryEaterOutOfTheMeal() {
        // The `carrion` eater (friendliness and self-control 10, nutrition 2) scores 40.5: it eats while it fears no guard it sees,
        // still eats at one puff's fear (14, score 37) and stops at two (28, score 33.5): the return after a drive-off is bounded.
        assertTrue(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 0).willing());
        assertTrue(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 14).willing());
        assertFalse(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 28).willing());
        assertFalse(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 56).willing());
        // The penalty is a quarter of the fear.
        assertEquals(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 0).score() - 10,
                CannibalDrive.carrion(2, 0, 10, 10, false, 0, 40).score(), 1e-9);
    }

    @Test
    void theTieAndTheStatsDecideWhoGuardsAndWhoOnlyWitnesses() {
        // The `carrion` mates, nutrition 2, mate's body: bold (95/95/95, attachment 75) and timid (95/95/10, 75) guard, with or without the course of grief.
        for (boolean mourning : new boolean[]{false, true}) {
            double tie = CannibalDrive.bondBonus(true, false, mourning);
            assertTrue(CannibalDrive.guard(tie, 95, 75, 95, 95, 0, 2).willing(), "bold, mourning " + mourning);
            assertTrue(CannibalDrive.guard(tie, 95, 75, 10, 95, 0, 2).willing(), "timid, mourning " + mourning);
            // The low-friendliness mate (10/15/10, attachment 60) only witnesses, even grieving: 36.75 and 48.75.
            assertFalse(CannibalDrive.guard(tie, 10, 60, 15, 10, 0, 2).willing(), "low-friendliness, mourning " + mourning);
        }
        assertEquals(48.75, CannibalDrive.guard(CannibalDrive.bondBonus(true, false, true), 10, 60, 15, 10, 0, 2).score(), 1e-9);
        // Fondness for the dead tips the same mate into guarding: 20 is not enough, 30 is.
        double grieving = CannibalDrive.bondBonus(true, false, true);
        assertFalse(CannibalDrive.guard(grieving, 10, 60, 15, 10, 20, 2).willing());
        assertTrue(CannibalDrive.guard(grieving, 10, 60, 15, 10, 30, 2).willing());
        // Starvation itself weighs against it: the same mate, fed, guards at what it would not starving.
        assertTrue(CannibalDrive.guard(CannibalDrive.bondBonus(true, false, false), 10, 60, 15, 10, 0, 12).score()
                > CannibalDrive.guard(CannibalDrive.bondBonus(true, false, false), 10, 60, 15, 10, 0, 2).score());
        // Kin further from the dead has less behind it: a stranger's tie is 18, a mate's 28, a child's 30; grief adds 8, 12, 10.
        assertEquals(18, CannibalDrive.bondBonus(false, false, false));
        assertEquals(26, CannibalDrive.bondBonus(false, false, true));
        assertEquals(28, CannibalDrive.bondBonus(true, false, false));
        assertEquals(40, CannibalDrive.bondBonus(true, false, true));
        assertEquals(30, CannibalDrive.bondBonus(false, true, false));
        assertEquals(40, CannibalDrive.bondBonus(false, true, true));
    }

    @Test
    void theTimidGuardsPersistenceAndTheEatersWaitAreBounded() {
        // 480..720 ticks, always inside the whole guard's 900-tick limit.
        assertEquals(480, CannibalDrive.persistence(0, 0));
        assertEquals(480, CannibalDrive.persistence(30, 30));
        assertEquals(700, CannibalDrive.persistence(75, 95));
        assertEquals(720, CannibalDrive.persistence(100, 100));
        // The driven-off eater waits 120 ticks, up to 480 as its fear of the guard reaches 60: the carrion ladder 14/28/42/56 waits 204/288/372/456.
        assertEquals(120, CannibalDrive.hesitation(0));
        assertEquals(204, CannibalDrive.hesitation(14));
        assertEquals(288, CannibalDrive.hesitation(28));
        assertEquals(372, CannibalDrive.hesitation(42));
        assertEquals(456, CannibalDrive.hesitation(56));
        assertEquals(480, CannibalDrive.hesitation(60));
        assertEquals(480, CannibalDrive.hesitation(100));
    }
}
