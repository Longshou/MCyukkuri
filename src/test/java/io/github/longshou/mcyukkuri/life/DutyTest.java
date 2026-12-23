package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.life.Duty.End;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DutyTest {
    @Test
    void emergencyTakesPrecedenceOverTheDeadline() {
        assertNull(Duty.lapse(99, 100, false, false));
        assertEquals(End.DEADLINE, Duty.lapse(100, 100, false, false));
        assertEquals(End.EMERGENCY, Duty.lapse(100, 100, true, false));
        assertEquals(End.EMERGENCY, Duty.lapse(99, 100, true, true));
    }

    @Test
    void aNeedOfItsOwnEndsTheDutyBeforeTheDeadline() {
        assertEquals(End.YIELDED, Duty.lapse(1, 100, false, true));
    }

    @Test
    void cooldownDependsOnTheEnd() {
        assertEquals(40, Duty.coolUntil(End.DONE, 40, 80));
        assertEquals(40, Duty.coolUntil(End.REPLACED, 40, 80));
        assertEquals(40, Duty.coolUntil(End.YIELDED, 40, 80));
        assertEquals(120, Duty.coolUntil(End.FAILED, 40, 80));
        assertEquals(120, Duty.coolUntil(End.DEADLINE, 40, 80));
        assertEquals(40, Duty.coolUntil(End.FAILED, 40, 0));
        assertEquals(40 + Duty.EMERGENCY_SETTLE, Duty.coolUntil(End.EMERGENCY, 40, 80));
    }
}
