package io.github.longshou.mcyukkuri.explore;

import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Pure choice of the companion an explorer walks toward before speaking the rally call. */
final class ExpeditionRecruit {
    /** How long a sighting stays in mind (ticks). */
    static final long RECENT = 240;

    /**
     * One remembered companion: who, squared distance to where she was last seen (or is now), ticks since that sighting, whether
     * the call would reach her from here right now (within hearing and line of sight), and whether she is the one the explorer
     * already picked out at the start of the opening.
     */
    record Sighting(UUID id, double distanceSq, long age, boolean inCall, boolean chosen) {}

    private ExpeditionRecruit() {}

    /** The existing join rule a companion must pass: not hostile, and more curious/friendly than wary/timid. */
    static boolean willing(Temperament traits, double closeness, double wary) {
        return closeness > BondLevels.AFFINITY_HOSTILE
                && traits.curious() + traits.friendliness() / 100.0 > wary + traits.timid();
    }

    /**
     * Join want as a range (10..80) from the listener's own state and traits: boredom, boldness, curiosity, closeness to the
     * caller, and how recently she heard the rally. An eager child naturally outbids {@code roam:companion} (12) and {@code stay_home}
     * (42) over the ordinary sustain window, while a reluctant or stale listener may stay put.
     */
    static double joinWant(double boredom, double boldness, double curious, double closeness, long ageTicks, long windowTicks) {
        double bored = Math.clamp(boredom / 100.0, 0, 1);
        double bold = Math.clamp(boldness / 100.0, 0, 1);
        double cur = Math.clamp(curious, 0, 1);
        double close = Math.clamp(closeness / 30.0, 0, 1);
        double fresh = windowTicks <= 0 ? 0 : Math.clamp(1.0 - (double) Math.max(0, ageTicks) / windowTicks, 0, 1);
        return 10 + 22 * cur + 18 * bold + 12 * bored + 10 * close + 8 * fresh;
    }

    /** Candidate from the recruiter's own sight and relation only: a recognized, non-hostile juvenile Marisa. */
    static boolean candidate(boolean self, boolean alive, boolean marisa, boolean juvenile, boolean recognized, double closeness) {
        return !self && alive && marisa && juvenile && recognized && closeness > BondLevels.AFFINITY_HOSTILE;
    }

    /** The companion to rally: the one she chose at the opening first, then one already in earshot, else the nearest recent sighting. */
    static Sighting choose(List<Sighting> sightings) {
        return sightings.stream()
                .filter(s -> s.age() >= 0 && s.age() <= RECENT)
                .min(Comparator.comparing((Sighting s) -> !s.chosen())
                        .thenComparing((Sighting s) -> !s.inCall())
                        .thenComparingDouble(Sighting::distanceSq)
                        .thenComparingLong(Sighting::age))
                .orElse(null);
    }
}
