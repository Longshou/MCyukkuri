package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.perception.DangerMath;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

/** Food and bedding use the same order and admission rule before testing their own harvest stands. */
final class PlantSites {
    private static final int THREAT_RADIUS = 10;

    static boolean threatened(int strength, double dx, double dz) {
        return strength > 0 && dx * dx + dz * dz <= THREAT_RADIUS * THREAT_RADIUS;
    }

    /** Memory span over which a sighting fades: longer for repeated sightings (capped at 6x decay ticks). */
    static long fadeTicks(int strength, int decayTicks) {
        return Math.max(1L, (long) decayTicks * Math.clamp(strength, 1, 6));
    }

    /** Pure weighing of hunger, boldness and sighting age against the remembered threat radius (timid dares later, fresh sightings keep a small floor until near death). */
    static boolean excludes(int strength, double dx, double dz, float nutrition, float urgentNutrition,
                            long ageTicks, long fadeTicks, int boldness) {
        if (strength <= 0) return false;
        double hungerNerve = DangerMath.hungerRelief(nutrition, urgentNutrition, boldness);
        double ageWeight = fadeTicks <= 0 ? 1.0 : Math.clamp(1.0 - (double) Math.max(0L, ageTicks) / fadeTicks, 0.0, 1.0);
        double fresh = nutrition <= 2.0f ? 0.0 : DangerMath.freshFloor(ageTicks, fadeTicks, boldness);
        double nerve = Math.max(hungerNerve * ageWeight, fresh);
        return nerve > 0 && threatened(strength, dx / nerve, dz / nerve);
    }

    static <T> Stream<T> nearest(List<T> candidates, ToDoubleFunction<T> distance, Predicate<T> available) {
        return candidates.stream().sorted(Comparator.comparingDouble(distance)).filter(available);
    }

    private PlantSites() {}
}
