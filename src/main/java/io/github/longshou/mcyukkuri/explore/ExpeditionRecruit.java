package io.github.longshou.mcyukkuri.explore;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Pure choice of the companion an explorer walks toward before speaking the rally call. */
final class ExpeditionRecruit {
    /** How long a sighting stays in mind (ticks). */
    static final long RECENT = 240;

    /**
     * One remembered companion: who, squared distance to where she was last seen (or is now), ticks since that sighting, and whether
     * the call would reach her from here right now (within hearing and line of sight).
     */
    record Sighting(UUID id, double distanceSq, long age, boolean inCall) {}

    private ExpeditionRecruit() {}

    /** The companion to rally: one already in earshot first, else the nearest recent sighting, ties to the fresher one. */
    static Sighting choose(List<Sighting> sightings) {
        return sightings.stream()
                .filter(s -> s.age() >= 0 && s.age() <= RECENT)
                .min(Comparator.comparing((Sighting s) -> !s.inCall())
                        .thenComparingDouble(Sighting::distanceSq)
                        .thenComparingLong(Sighting::age))
                .orElse(null);
    }
}
