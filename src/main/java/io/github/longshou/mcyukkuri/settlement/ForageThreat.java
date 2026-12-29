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
    /** The group's latest sighting or this body's own remembered danger excludes plant and forage sites. */
    public static boolean threatZone(YukkuriEntity forager, BlockPos site) {
        if (forager.danger().placeExcludes(site, forager.life().nutrition(), HungerDrive.URGENT)) return true;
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
        long fade = PlantSites.fadeTicks(group.threat, YukkuriConfig.THREAT_DECAY_TICKS.get());
        return age >= fade ? Threat.NONE : new Threat(group.threatPos, group.threat, age, fade);
    }

    private static boolean threatZone(YukkuriEntity forager, BlockPos site, BlockPos sighting, int strength, long ageTicks, long fadeTicks) {
        if (sighting == null || !PlantSites.excludes(strength, site.getX() - sighting.getX(), site.getZ() - sighting.getZ(),
                forager.life().nutrition(), HungerDrive.URGENT, ageTicks, fadeTicks, forager.life().personality().boldness())) return false;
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
                pos -> !threat.excludes(forager, pos)
                        && !forager.danger().placeExcludes(pos, forager.life().nutrition(), HungerDrive.URGENT));
    }
    private ForageThreat() {}
}
