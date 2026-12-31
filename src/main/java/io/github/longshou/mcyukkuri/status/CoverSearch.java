package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.settlement.FoundShelter;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Chosen cover stand with its depth under the roof, this body's preferred depth and crowding score. */
record CoverChoice(BlockPos pos, int depth, double preferred, double crowd) {}

/** Shared ground rules for reactions: the one cover query and the local retreat stand. */
public final class CoverSearch {
    /**
     * The one cover query: reachable covered dry stands scored by a personality/state-shifted depth interval plus physical
     * crowding from {@link Encounter#standFree}, and farther from the danger than the body itself when a danger is given.
     * No claim table or reservation. The weather goal and flight/outing paths share it.
     */
    public static BlockPos findCover(YukkuriEntity y, Vec3 danger, int offset) {
        return findCover(y, danger, offset, pos -> true);
    }

    /** As above, over the stands {@code allowed} lets through (a caller leaves out those it was just refused). */
    public static BlockPos findCover(YukkuriEntity y, Vec3 danger, int offset, Predicate<BlockPos> allowed) {
        var choice = chooseCover(y, danger, offset, allowed, true);
        return choice == null ? null : choice.pos();
    }

    /** Direct covered-home check with no distance cap (threat flight, outing, and rain fallback share this). */
    static CoverChoice homeCover(YukkuriEntity y, Vec3 danger, Predicate<BlockPos> allowed) {
        var level = (ServerLevel) y.level();
        var life = y.life();
        var home = life.homeStand();
        if (home != null && allowed.test(home) && life.covered(home) && !Sky.rainOnStand(y, home)
                && !Encounter.occupied(y, Vec3.atBottomCenterOf(home)) && life.reachable(home, false)
                && farther(home, y, danger) && RemainsRot.feltPressure(y, Vec3.atBottomCenterOf(home)) <= 0)
            return new CoverChoice(home, coverDepth(level, home), preferredDepth(y, level), 0);
        return null;
    }

    /** Shared cover query: home is preferred at any distance so fled or roaming bodies run to their den; a frail body out of the
     *  weather takes the nearest cover that helps at all instead, and goes home only when it sees none. */
    static CoverChoice chooseCover(YukkuriEntity y, Vec3 danger, int offset, Predicate<BlockPos> allowed, boolean allowOccupied) {
        if (danger == null && BodyAbility.frail(y)) {
            var near = nearestCover(y, allowed, allowOccupied);
            return near != null ? near : homeCover(y, danger, allowed);
        }
        var homeChoice = homeCover(y, danger, allowed);
        if (homeChoice != null) return homeChoice;
        return scanCover(y, danger, offset, allowed, allowOccupied);
    }

    /** Rain-only cover query for callers outside this package: prefers nearby dry roofs, falling back to a far home. */
    public static BlockPos findCoverForRain(YukkuriEntity y, Vec3 danger, int offset) {
        var choice = chooseCoverForRain(y, danger, offset, pos -> true, true);
        return choice == null ? null : choice.pos();
    }

    /** Rain-only cover query: scores nearby roofs (including home when inside scan range) so wet bodies duck under close cover, falling back to a far home. */
    static CoverChoice chooseCoverForRain(YukkuriEntity y, Vec3 danger, int offset, Predicate<BlockPos> allowed, boolean allowOccupied) {
        var scanned = scanCover(y, danger, offset, allowed, allowOccupied);
        if (scanned != null) return scanned;
        return homeCover(y, danger, allowed);
    }

    private static CoverChoice scanCover(YukkuriEntity y, Vec3 danger, int offset, Predicate<BlockPos> allowed, boolean allowOccupied) {
        var found = scanCover(y, danger, offset, allowed, allowOccupied, 1);
        return found != null ? found : scanCover(y, danger, offset, allowed, allowOccupied, 6);
    }

    /** How many covers a frail body plans a walk to, and how far below its feet it looks: off a canopy or a bank the nearest
     *  roof lies underneath. */
    private static final int FRAIL_ROUTES = 12, FRAIL_BELOW = 8;

    private record Scored(BlockPos pos, int depth, double crowd, double score) {}

    /** The cover with the shortest walk: what a body with little strength left can still reach, however deep it lies. */
    private static CoverChoice nearestCover(YukkuriEntity y, Predicate<BlockPos> allowed, boolean allowOccupied) {
        double preferred = preferredDepth(y, (ServerLevel) y.level());
        var candidates = candidates(y, null, allowed, allowOccupied, FRAIL_BELOW, 6, preferred, false);
        Scored best = null;
        double shortest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < Math.min(FRAIL_ROUTES, candidates.size()); i++) {
            var c = candidates.get(i);
            // No walk is shorter than the straight line: nothing further down the list can beat the walk in hand.
            if (c.score() >= shortest) break;
            double walk = SurfaceApproach.routeLength(y, Vec3.atBottomCenterOf(c.pos()), null) + c.crowd();
            if (walk < shortest) {
                shortest = walk;
                best = c;
            }
        }
        return best == null ? null : new CoverChoice(best.pos(), best.depth(), preferred, best.crowd());
    }

    /** Covered dry stands between {@code below} under and {@code above} over its feet, one a column, best first: by distance alone,
     *  or also by how near each lies to the depth this body likes. */
    private static List<Scored> candidates(YukkuriEntity y, Vec3 danger, Predicate<BlockPos> allowed, boolean allowOccupied,
                                           int below, int above, double preferred, boolean byDepth) {
        var level = (ServerLevel) y.level();
        var life = y.life();
        var origin = y.blockPosition();
        // Taking cover from rain or a threat is escape, never a voluntary baby errand (TravelRange): babies search past their home tether.
        int radius = Math.max(16, TravelRange.search(y, 16));
        var nearby = level.getEntitiesOfClass(YukkuriEntity.class, new AABB(origin).inflate(radius + 2, 4, radius + 2),
                o -> o != y && o.isAlive() && !y.hasPassenger(o) && y.getVehicle() != o);
        var candidates = new ArrayList<Scored>();
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            int x = origin.getX() + dx, z = origin.getZ() + dz;
            if (!level.hasChunkAt(new BlockPos(x, origin.getY(), z))) continue;
            int roof = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            for (int ry = origin.getY() + above; ry >= origin.getY() - below; ry--) {
                if (roof <= ry) continue;                          // open sky at this height
                var pos = new BlockPos(x, ry, z);
                if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) continue;
                if (!life.dryStand(pos) || !life.covered(pos)
                        || !FoundShelter.streetCoverFree(y, pos)) continue;
                var owner = ShelterBlock.shelter(level, pos);
                if (owner != null && !owner.owns(y.getUUID())) continue;
                if (!farther(pos, y, danger) || !allowed.test(pos)) continue;
                Vec3 spot = Vec3.atBottomCenterOf(pos);
                boolean occupied = Encounter.occupied(y, spot);
                if (occupied && !allowOccupied) continue;
                if (!occupied && !Encounter.standFree(y, spot, spot)) continue;
                int depth = coverDepth(level, pos);
                double crowd = coverCrowding(y, spot, occupied, nearby);
                double stench = RemainsRot.feltPressure(y, spot);
                double diff = depth - preferred;
                double wetFactor = Math.clamp(y.life().wetness() / 50.0, 0.0, 1.0);
                double distWeight = byDepth ? 1.6 + 2.4 * wetFactor : 1;
                double diffWeight = byDepth ? 3.0 * (1.0 - 0.5 * wetFactor) : 0;
                double score = distWeight * Math.sqrt(pos.distSqr(origin)) + diffWeight * diff * diff + crowd + (stench > 0 ? 40.0 * stench : 0.0);
                candidates.add(new Scored(pos.immutable(), depth, crowd, score));
                break;
            }
        }
        candidates.sort(Comparator.comparingDouble(Scored::score));
        return candidates;
    }

    private static CoverChoice scanCover(YukkuriEntity y, Vec3 danger, int offset, Predicate<BlockPos> allowed, boolean allowOccupied, int maxDy) {
        var life = y.life();
        var origin = y.blockPosition();
        double preferred = preferredDepth(y, (ServerLevel) y.level());
        var candidates = candidates(y, danger, allowed, allowOccupied, 2, maxDy, preferred, true);
        if (candidates.isEmpty()) return null;
        int depthLimit = Math.min(24, candidates.size());
        for (int tried = 0; tried < depthLimit; tried++) {
            var c = candidates.get(Math.floorMod(offset + tried, candidates.size()));
            if (life.reachable(c.pos(), false)) return new CoverChoice(c.pos(), c.depth(), preferred, c.crowd());
        }
        // If deep-interior spots are blocked, fall back to the nearest reachable dry roof cell so nobody freezes outside in the rain.
        if (candidates.size() > depthLimit) {
            var nearest = new ArrayList<>(candidates.subList(depthLimit, candidates.size()));
            nearest.sort(Comparator.comparingDouble(c -> c.pos().distSqr(origin)));
            for (int tried = 0; tried < Math.min(8, nearest.size()); tried++) {
                var c = nearest.get(tried);
                if (life.reachable(c.pos(), false)) return new CoverChoice(c.pos(), c.depth(), preferred, c.crowd());
            }
        }
        return null;
    }

    /** Preferred cover depth (1..4.5 cells from open sky), shifted continuously by boldness, unease, wetness, storm and baby/carrying. */
    static double preferredDepth(YukkuriEntity y, ServerLevel level) {
        double bold = y.life().personality().boldness() / 100.0;
        double unease = Math.clamp(y.mind().unease() / 100.0, 0, 1);
        double wet = Math.clamp(y.life().wetness() / 100.0, 0, 1);
        boolean storm = level.isThundering();
        boolean youngOrCarrying = !y.family().adult() || y.family().carry().carrying();
        return Math.clamp(0.8 + 2.8 * (1.0 - bold) + 1.0 * unease + 0.8 * wet + (storm ? 1.0 : 0) + (youngOrCarrying ? 1.0 : 0), 1.0, 4.5);
    }

    /** Horizontal Chebyshev steps from {@code pos} to the nearest open-sky cell (1 = roof edge, capped at 5). */
    static int coverDepth(ServerLevel level, BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        for (int d = 1; d <= 4; d++) {
            for (int dx = -d; dx <= d; dx++) {
                for (int dz = -d; dz <= d; dz++) {
                    if (Math.abs(dx) != d && Math.abs(dz) != d) continue;
                    int nx = x + dx, nz = z + dz;
                    if (!level.hasChunkAt(new BlockPos(nx, y, nz))
                            || level.getHeight(Heightmap.Types.MOTION_BLOCKING, nx, nz) <= y) return d;
                }
            }
        }
        return 5;
    }

    /** Crowding term from live physical occupancy (no reservation): occupied cells are heavily penalised; adjacent kin attract, strangers keep a small gap. */
    private static double coverCrowding(YukkuriEntity y, Vec3 spot, boolean occupied, List<YukkuriEntity> nearby) {
        double crowd = occupied ? 60.0 : 0.0;
        for (var other : nearby) {
            double dist = spot.subtract(other.position()).horizontalDistance();
            double spacing = (y.getBbWidth() + other.getBbWidth()) * 0.5 + 0.55;
            if (dist > 0.01 && dist < spacing) {
                crowd += Reactions.kin(y, other) || y.life().personality().trust(other.getUUID()) > 0 ? -2.0 : 2.0;
            }
        }
        return crowd;
    }

    /** Horizontal yaw facing the nearest rain-open edge from {@code pos}, so a settled body looks out at the rain. */
    static float outwardRainYaw(ServerLevel level, BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        for (int d = 1; d <= 5; d++) {
            for (int dx = -d; dx <= d; dx++) {
                for (int dz = -d; dz <= d; dz++) {
                    if (Math.abs(dx) != d && Math.abs(dz) != d) continue;
                    int nx = x + dx, nz = z + dz;
                    if (level.hasChunkAt(new BlockPos(nx, y, nz))
                            && level.getHeight(Heightmap.Types.MOTION_BLOCKING, nx, nz) <= y)
                        return SurfaceApproach.yaw(Vec3.atBottomCenterOf(pos), new Vec3(nx + 0.5, y, nz + 0.5));
                }
            }
        }
        return 0;
    }

    /** A flight point only counts when it is clearly farther from the danger than the body is standing now. */
    private static boolean farther(BlockPos pos, YukkuriEntity y, Vec3 danger) {
        return danger == null || Math.sqrt(Vec3.atCenterOf(pos).distanceToSqr(danger))
                > Math.sqrt(y.position().distanceToSqr(danger)) + FLIGHT_GAIN;
    }
    /** Blocks of extra distance from the danger a covered stand must offer to be worth hiding in. */
    private static final double FLIGHT_GAIN = 8;

    /** A short retreat to a supported stand, with a local search for cover and side exits when the usual flee point fails. */
    public static Vec3 escapeStand(YukkuriEntity body, Entity danger, int distance, Set<BlockPos> tried) {
        return escapeStand(body,danger.position(),danger,distance,tried);
    }

    static Vec3 escapeStand(YukkuriEntity body, Vec3 dangerAt, Entity danger, int distance, Set<BlockPos> tried) {
        return escapeStand(body, dangerAt, danger, distance, tried, at -> true);
    }

    public static Vec3 escapeStand(YukkuriEntity body, Entity danger, int distance, Predicate<Vec3> acceptable) {
        return escapeStand(body, danger.position(), danger, distance, Set.of(), acceptable);
    }

    private static Vec3 escapeStand(YukkuriEntity body, Vec3 dangerAt, Entity danger, int distance, Set<BlockPos> tried, Predicate<Vec3> acceptable) {
        var obstacle = danger==null?null:danger.getBoundingBox();
        double currentDistance = body.position().distanceTo(dangerAt);
        var away = body.status().reactions().threat().flight().destination(dangerAt, distance);
        if (away != null) {
            var stand = SurfaceApproach.floor(body, away);
            if (stand != null && body.distanceToSqr(stand) >= 1 && !tried.contains(BlockPos.containing(stand))
                    && stand.distanceTo(dangerAt) > currentDistance && acceptable.test(stand)
                    && SurfaceApproach.canRetreatTo(body, stand, obstacle)) return stand;
        }

        var origin = body.blockPosition();
        var level = body.level();
        var cover = new ArrayList<Vec3>();
        var open = new ArrayList<Vec3>();
        for (var cell : BlockPos.betweenClosed(origin.offset(-distance, 0, -distance), origin.offset(distance, 0, distance))) {
            int dx = cell.getX() - origin.getX(), dz = cell.getZ() - origin.getZ();
            if (dx * dx + dz * dz > distance * distance || cell.equals(origin)) continue;
            // Resolve the actual support from the current sole height, including slabs and paths.
            var stand = SurfaceApproach.floor(body, new Vec3(cell.getX() + .5, body.getY(), cell.getZ() + .5));
            if (stand == null || tried.contains(BlockPos.containing(stand)) || body.distanceToSqr(stand) < 1
                    || !TravelRange.babyDestination(body, BlockPos.containing(stand)) || !acceptable.test(stand)) continue;
            var eye = stand.add(0, body.getEyeHeight(), 0);
            boolean screened = danger!=null&&level.clip(new ClipContext(danger.getEyePosition(), eye,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, danger)).getType() != HitResult.Type.MISS;
            double separation = stand.distanceTo(dangerAt);
            if (screened && separation >= currentDistance) cover.add(stand);
            else if (separation >= currentDistance + .5) open.add(stand);
        }
        for (var candidates : List.of(cover, open)) {
            candidates.sort(Comparator.comparingDouble(body::distanceToSqr));
            // Keep one blocked corner from consuming the whole route budget.
            for (int i = 0; i < Math.min(8, candidates.size()); i++) {
                var stand = candidates.get(i);
                if (SurfaceApproach.canRetreatTo(body, stand, obstacle)) return stand;
            }
        }
        return null;
    }
}
