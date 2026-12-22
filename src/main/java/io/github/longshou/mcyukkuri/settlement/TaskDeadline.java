package io.github.longshou.mcyukkuri.settlement;

import java.util.Objects;

/**
 * Holds a single deadline across interruptions for the same task key,
 * so re-entering the same work keeps its remaining time budget instead of resetting it.
 * A budget that ran out while the body was busy elsewhere (a camp walk broken off by rain) is spent: the work starts on a new one.
 */
final class TaskDeadline<K> {
    private boolean present;
    private K key;
    private long deadline;

    long take(K nextKey, long now, long window) {
        if (present && now < deadline && Objects.equals(key, nextKey)) return deadline;
        key = nextKey;
        deadline = now + window;
        present = true;
        return deadline;
    }

    void clear() {
        present = false;
        key = null;
        deadline = 0;
    }
}
