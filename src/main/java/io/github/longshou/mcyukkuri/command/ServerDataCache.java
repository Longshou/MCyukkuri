package io.github.longshou.mcyukkuri.command;

import java.lang.ref.WeakReference;

/**
 * Weakly holds one server's cached data instance (or confirmed absence) with zero allocation on hit.
 * Stopped servers are never strongly retained, and a new server instance always misses.
 */
final class ServerDataCache<S, D> {
    static final Object MISS = new Object();

    private record Entry<S, D>(WeakReference<S> server, WeakReference<D> data, boolean absent) {}

    private volatile Entry<S, D> entry;

    /** Returns the cached instance, {@code null} when absence is cached, or {@link #MISS}. */
    Object probe(S server) {
        Entry<S, D> current = entry;
        if (current != null && current.server.get() == server) {
            if (current.absent) return null;
            D data = current.data.get();
            if (data != null) return data;
        }
        return MISS;
    }

    void put(S server, D data) {
        entry = new Entry<>(new WeakReference<>(server), new WeakReference<>(data), false);
    }

    void putAbsent(S server) {
        entry = new Entry<>(new WeakReference<>(server), null, true);
    }

    void clear() { entry = null; }
}
