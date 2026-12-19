package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.settlement.HabitatLife.Task;
import org.junit.jupiter.api.Test;

class HabitatDeadlineTest {
    @Test void winterRestCanApproachAgainAfterTheFirstDay() {
        assertFalse(Task.STAY.expired(24000));
        long later = Task.STAY.travelDeadline(25000, 24000);
        assertTrue(later > 25000 && later < Long.MAX_VALUE);
        assertEquals(Task.STAY.travelDeadline(1000, 0) + 24000, later);
    }

    @Test void changingStandsCannotExtendATimedTask() {
        for (var task : new Task[]{Task.DIG, Task.ROAM, Task.RELOCATE, Task.SIESTA, Task.NEST_BUILD, Task.FOOD}) {
            long deadline = task.travelDeadline(1000, 0);
            assertEquals(deadline, task.travelDeadline(1100, 100));
            int limit = (int) (deadline - 1000);
            assertFalse(task.expired(limit - 1));
            assertTrue(task.expired(limit));
        }
    }
}
