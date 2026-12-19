package io.github.longshou.mcyukkuri.predator;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FoundingFrameTest {
    private final FoundingFrame frame = new FoundingFrame("minecraft:overworld", 17, 5, 2624);

    @Test void aHomelessFounderChoosesItsFrameOverPatrolOrIdle() {
        assertTrue((frame.pressure(2624, true, false) > 0));
        assertFalse((frame.pressure(2624, false, false) > 0));
    }

    @Test void hungerCompetesWithTimeSpentWithoutANest() {
        assertFalse((frame.pressure(2624, true, false) > PredatorNeeds.hunger(45)));
        assertTrue((frame.pressure(3824, true, false) > PredatorNeeds.hunger(45)));
        assertFalse((frame.pressure(5024, true, true) > PredatorNeeds.hunger(10)));
    }

    @Test void theSameFrameYieldsToSleepAndWinsOnWaking() {
        assertFalse((frame.pressure(3352, true, true) > 0));
        assertTrue((frame.pressure(4021, true, false) > 0));
    }

    @Test void reloadedFieldsAndThePhysicalCountGiveTheSameDecision() {
        var restored = new FoundingFrame(frame.dimension(), frame.pos(), 3, frame.since()).observed(5);
        assertEquals(frame, restored);
        assertEquals(frame.pressure(4021, true, false), restored.pressure(4021, true, false));
        assertTrue(restored.pressure(4021, true, false) > PredatorNeeds.hunger(85));
    }

    @Test void absenceMustLastOneGameDayFromTheFirstObservation() {
        assertFalse(FoundingFrame.abandoned(26531, 2532));
        assertTrue(FoundingFrame.abandoned(26532, 2532));
    }
}
