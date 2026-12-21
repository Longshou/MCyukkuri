package io.github.longshou.mcyukkuri.settlement;

import java.util.Objects;

/**
 * Holds a single deadline across interruptions for the same task key,
 * so re-entering the same work keeps its remaining time budget instead of resetting it.
 */
final class TaskDeadline<K> {
    private boolean present;
    private K key;
    private long deadline;

    long take(K nextKey, long now, long window) {
        if (present && Objects.equals(key, nextKey)) return deadline;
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
