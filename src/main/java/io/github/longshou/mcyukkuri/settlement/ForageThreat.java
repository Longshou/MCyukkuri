package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;

/** The group's remembered threat as a no-go zone for plant and forage sites. Nothing is reserved: the plant is rechecked at harvest. */
public final class ForageThreat {
    /** The group's latest sighting excludes plant and forage sites while the threat is remembered. */
    public static boolean threatZone(YukkuriEntity forager, BlockPos site) {
        var group = forager.settlement().group();
        return group != null && threatZone(forager, site, group.threatPos, group.threat);
    }

    record Threat(BlockPos sighting, int strength) {
        static final Threat NONE = new Threat(null, 0);
        boolean excludes(YukkuriEntity forager, BlockPos site) { return threatZone(forager, site, sighting, strength); }
    }

    static Threat threat(YukkuriEntity forager) {
        var group = forager.settlement().group();
        return group == null || group.threatPos == null || group.threat <= 0
                ? Threat.NONE : new Threat(group.threatPos, group.threat);
    }

    private static boolean threatZone(YukkuriEntity forager, BlockPos site, BlockPos sighting, int strength) {
        // Hunger weighs against the memory: the hungrier the body, the nearer to the sighting it ventures; starved, anywhere.
        double nerve = Math.min(1, forager.life().nutrition() / HungerDrive.URGENT);
        if (sighting == null || nerve <= 0 || !PlantSites.threatened(strength,
                (site.getX() - sighting.getX()) / nerve, (site.getZ() - sighting.getZ()) / nerve)) return false;
        int suppressed = GameplayLog.admit(forager, "forage", "threat_zone_" + site.asLong(), 200);
        if (suppressed >= 0) GameplayLog.limitedEvent(forager, "forage", suppressed,
                "forage skipped reason=threat_zone site={} sighting={} threat={}", site, sighting, strength);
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
