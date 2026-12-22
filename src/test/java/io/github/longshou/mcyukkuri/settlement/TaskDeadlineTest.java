package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TaskDeadlineTest {
    @Test
    void keepsDeadlineForSameKeyAndResetsOnNewKeyOrClear() {
        var holder = new TaskDeadline<String>();
        assertEquals(500, holder.take("task-a", 100, 400));
        assertEquals(500, holder.take("task-a", 250, 400));
        assertEquals(700, holder.take("task-b", 300, 400));
        holder.clear();
        assertEquals(1200, holder.take("task-b", 800, 400));
    }

    @Test
    void aBudgetThatRanOutDuringAnInterruptionIsNotTakenUpAgain() {
        var holder = new TaskDeadline<String>();
        assertEquals(500, holder.take("task-a", 100, 400));
        assertEquals(500, holder.take("task-a", 499, 400));
        assertEquals(900, holder.take("task-a", 500, 400));
    }

    @Test
    void supportsNullKeysConsistently() {
        var holder = new TaskDeadline<String>();
        assertEquals(410, holder.take(null, 10, 400));
        assertEquals(410, holder.take(null, 50, 400));
        assertEquals(500, holder.take("other", 100, 400));
    }
}
