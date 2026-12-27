package io.github.longshou.mcyukkuri.world;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SearchBudgetQueueTest {
    @Test void cancellingHeadImmediatelyUnblocksNextWaiter() {
        var queue = new SearchBudgetQueue<String, Integer>();
        queue.enqueueIfAbsent("weather:a", 1, 10, 4096);
        queue.enqueueIfAbsent("forage:b", 2, 10, 4096);
        assertFalse(queue.isFirstOrEmpty("forage:b"));
        assertTrue(queue.isFirstOrEmpty("weather:a"));
        assertEquals(10, queue.first().headSince);

        queue.remove("weather:a", 11);
        assertFalse(queue.contains("weather:a"));
        assertTrue(queue.isFirstOrEmpty("forage:b"), "cancelling abandoned weather ticket must unblock forage at once");
        assertEquals(11, queue.first().headSince);
    }

    @Test void headWindowAndIdleTtlStillPruneStaleEntries() {
        var queue = new SearchBudgetQueue<String, Integer>();
        queue.enqueueIfAbsent("stale", 1, 0, 4096);
        queue.enqueueIfAbsent("fresh", 2, 50, 4096);
        queue.pruneHead(SearchBudgetQueue.HEAD_WINDOW, (k, v) -> true);
        assertEquals("fresh", queue.firstKey());
        assertEquals(SearchBudgetQueue.HEAD_WINDOW, queue.first().headSince);

        queue.pruneHead(50 + SearchBudgetQueue.IDLE_TTL, (k, v) -> true);
        assertTrue(queue.isEmpty());
    }

    @Test void weatherAndNavigateKeysDoNotCollide() {
        var queue = new SearchBudgetQueue<String, Integer>();
        queue.enqueueIfAbsent("owner:WEATHER", 0, 1, 4096);
        queue.enqueueIfAbsent("owner:NAVIGATE", 7, 1, 4096);
        assertEquals(2, queue.size());
        queue.remove("owner:WEATHER", 2);
        assertTrue(queue.contains("owner:NAVIGATE"));
    }
}
