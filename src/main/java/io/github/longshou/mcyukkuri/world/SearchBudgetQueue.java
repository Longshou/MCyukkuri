package io.github.longshou.mcyukkuri.world;

import java.util.LinkedHashMap;
import java.util.function.BiPredicate;

/**
 * Pure FIFO ticket queue for {@link SearchBudget}: keeps no Minecraft references so refusal, cancellation, and
 * non-enqueueing weather probes can be verified directly in unit tests.
 */
final class SearchBudgetQueue<K, T> {
    static final long HEAD_WINDOW = 120, IDLE_TTL = 240;

    static final class Entry<T> {
        final T identity;
        long lastRequested, upper, headSince = -1;
        Entry(T identity, long now, long upper) {
            this.identity = identity;
            this.lastRequested = now;
            this.upper = upper;
        }
    }

    private final LinkedHashMap<K, Entry<T>> waiting = new LinkedHashMap<>();

    boolean isEmpty() { return waiting.isEmpty(); }
    int size() { return waiting.size(); }
    boolean contains(K key) { return waiting.containsKey(key); }
    Entry<T> get(K key) { return waiting.get(key); }
    Entry<T> first() { return waiting.isEmpty() ? null : waiting.firstEntry().getValue(); }
    K firstKey() { return waiting.isEmpty() ? null : waiting.firstEntry().getKey(); }

    void touchHead(long now) {
        if (!waiting.isEmpty()) {
            var first = waiting.firstEntry().getValue();
            if (first.headSince < 0) first.headSince = now;
        }
    }

    void remove(K key, long now) {
        waiting.remove(key);
        touchHead(now);
    }

    void removeIf(BiPredicate<K, Entry<T>> predicate, long now) {
        waiting.entrySet().removeIf(e -> predicate.test(e.getKey(), e.getValue()));
        touchHead(now);
    }

    void pruneHead(long now, BiPredicate<K, Entry<T>> valid) {
        while (!waiting.isEmpty()) {
            var front = waiting.firstEntry();
            var entry = front.getValue();
            if (valid.test(front.getKey(), entry)
                    && now - entry.lastRequested < IDLE_TTL
                    && !(entry.headSince >= 0 && now - entry.headSince >= HEAD_WINDOW)) break;
            waiting.remove(front.getKey());
            touchHead(now);
        }
    }

    void enqueueIfAbsent(K key, T identity, long now, long upper) {
        if (!waiting.containsKey(key)) waiting.put(key, new Entry<>(identity, now, upper));
        touchHead(now);
    }

    boolean isFirstOrEmpty(K key) {
        return waiting.isEmpty() || waiting.firstEntry().getKey().equals(key);
    }
}
