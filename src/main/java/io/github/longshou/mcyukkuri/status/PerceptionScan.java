package io.github.longshou.mcyukkuri.status;

import java.util.ArrayList;
import java.util.List;

public final class PerceptionScan {
    private static final int INTERVAL = 5;

    private PerceptionScan() {}

    /** Entity ticks keep the five-tick bound when a loaded section stops and resumes ticking. */
    static boolean due(int entityTick, int entityId) {
        return Math.floorMod(entityTick, INTERVAL) == Math.floorMod(entityId, INTERVAL);
    }

    /**
     * A body that has just become active (scene hold released, spawned, born) scans on that first tick, before any
     * behaviour paints or the arbiter publishes, so it never shows an ambient face for a threat it is already looking at.
     */
    static boolean due(int entityTick, int entityId, boolean justActive) {
        return justActive || due(entityTick, entityId);
    }

    /** Holds only current section members, in the section's insertion order. */
    public static final class Section<T> {
        private final ArrayList<T> candidates = new ArrayList<>();

        public void enter(T entity) { candidates.add(entity); }
        public void leave(T entity) { candidates.remove(entity); }
        public List<T> candidates() { return candidates; }
    }
}
