package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;

/** The group's remembered threat as a no-go zone for plant and forage sites. Nothing is reserved: the plant is rechecked at harvest. */
public final class ForageThreat {
    /** The group's latest sighting excludes plant and forage sites while the threat is remembered. */
    public static boolean threatZone(YukkuriEntity forager, BlockPos site) {
        var threat = threat(forager);
        return threat.strength() > 0 && threat.excludes(forager, site);
    }

    record Threat(BlockPos sighting, int strength, long ageTicks, long fadeTicks) {
        static final Threat NONE = new Threat(null, 0, 0, 0);
        boolean excludes(YukkuriEntity forager, BlockPos site) {
            return threatZone(forager, site, sighting, strength, ageTicks, fadeTicks);
        }
    }

    static Threat threat(YukkuriEntity forager) {
        var group = forager.settlement().group();
        if (group == null || group.threatPos == null || group.threat <= 0) return Threat.NONE;
        long age = Math.max(0L, forager.level().getGameTime() - group.threatTime);
        long fade = fadeTicks(group.threat, YukkuriConfig.THREAT_DECAY_TICKS.get());
        return age >= fade ? Threat.NONE : new Threat(group.threatPos, group.threat, age, fade);
    }

    /** Memory span over which a sighting fades: longer for repeated sightings (capped at 6x decay ticks). */
    static long fadeTicks(int strength, int decayTicks) {
        return Math.max(1L, (long) decayTicks * Math.clamp(strength, 1, 6));
    }

    /** Pure weighing of hunger and sighting age against the remembered threat radius. */
    static boolean excludes(int strength, double dx, double dz, float nutrition, long ageTicks, long fadeTicks) {
        if (strength <= 0) return false;
        double hungerNerve = Math.clamp(nutrition / HungerDrive.URGENT, 0.0, 1.0);
        double ageWeight = fadeTicks <= 0 ? 1.0 : Math.clamp(1.0 - (double) Math.max(0L, ageTicks) / fadeTicks, 0.0, 1.0);
        double nerve = hungerNerve * ageWeight;
        return nerve > 0 && PlantSites.threatened(strength, dx / nerve, dz / nerve);
    }

    private static boolean threatZone(YukkuriEntity forager, BlockPos site, BlockPos sighting, int strength, long ageTicks, long fadeTicks) {
        if (sighting == null || !excludes(strength, site.getX() - sighting.getX(), site.getZ() - sighting.getZ(),
                forager.life().nutrition(), ageTicks, fadeTicks)) return false;
        // One throttle bucket per forager (not per grass block) so scanning a meadow never floods the log.
        int suppressed = GameplayLog.admit(forager, "forage", "threat_zone", 200);
        if (suppressed >= 0) GameplayLog.limitedEvent(forager, "forage", suppressed,
                "forage skipped reason=threat_zone site={} sighting={} threat={} age={}", site, sighting, strength, ageTicks);
        return true;
    }

    /** Plant sites nearest first, minus those inside the remembered threat zone; several foragers may pick the same tuft and the first at the plant eats it. */
    public static Stream<BlockPos> plantSites(YukkuriEntity forager, List<BlockPos> candidates) {
        if (candidates.isEmpty()) return Stream.empty();
        var threat = threat(forager);
        var from = forager.position();
        // This stream is consumed within the search; threat checks stay live in transit.
        return PlantSites.nearest(candidates, pos -> from.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5),
                pos -> !threat.excludes(forager, pos));
    }
    private ForageThreat() {}
}
