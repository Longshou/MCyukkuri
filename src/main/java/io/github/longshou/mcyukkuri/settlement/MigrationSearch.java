package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.settlement.site.SiteBuilder;
import io.github.longshou.mcyukkuri.settlement.site.SiteSlot;
import io.github.longshou.mcyukkuri.world.SearchBudget;
import io.github.longshou.mcyukkuri.world.SearchBudget.Cost;
import io.github.longshou.mcyukkuri.world.SearchBudget.Purpose;
import io.github.longshou.mcyukkuri.world.SearchBudget.Result;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

/** Each ground is surveyed once, from the centre with the weakest walking body. */
final class MigrationSearch {
    static final int SEARCH_TICKS = 1200;
    private static final int COLUMNS = 24, BEARINGS = 12;
    // Covers worst-case Homes.nestable (Burrowing.faces r=6 + 13x3x13 probes) + hasCover (Burrowing.hasFace r=8) + route check.
    private static final Cost SITE_SLICE = new Cost(6144, 0, 2);

    private final WeakReference<YukkuriEntity> owner;
    private final WeakReference<ServerLevel> world;
    private final BlockPos from;
    private final long generation = SearchBudget.generation();
    private final long deadline;
    final String reason;
    final boolean forced;
    private final boolean led;
    private final List<BlockPos> sites;
    private final Set<BlockPos> knownSites;
    private final boolean nearby;
    private final Set<BlockPos> tried;
    private final UUID weakest;
    private final int households;
    private final BlockPos threatPos;
    private final double baseAngle;
    private int siteIndex, columns;
    private BlockPos candidate;
    private boolean scouting;
    private double bestScore = Double.NEGATIVE_INFINITY;
    private long lastSlice = Long.MIN_VALUE;
    private String failure = "no_dry_site";

    MigrationSearch(ServerLevel level, YukkuriEntity leader, SettlementData.Group group, boolean forced, String reason,
                    Set<BlockPos> excluded, List<BlockPos> nearbySites) {
        owner = new WeakReference<>(leader);
        world = new WeakReference<>(level);
        from = group.center;
        deadline = level.getGameTime() + SEARCH_TICKS;
        this.forced = forced;
        this.reason = reason;
        led = Migration.hasLeader(group);
        tried = new HashSet<>(excluded);
        nearby = nearbySites != null;
        knownSites = new HashSet<>();
        var members = Migration.members(level, group);
        threatPos = Migration.threatPos(group, members);
        sites = nearby ? nearbySites : preferredSites(level, group, threatPos, knownSites);
        Double threatX = threatPos != null ? (double) threatPos.getX() : null;
        Double threatZ = threatPos != null ? (double) threatPos.getZ() : null;
        Double bareX = !nearby && group.commons.bareGround > 0.3f ? (double) from.getX() : null;
        Double bareZ = !nearby && group.commons.bareGround > 0.3f ? (double) from.getZ() : null;
        BlockPos cold = !nearby ? group.commons.coldPos : null;
        Double coldX = cold != null ? (double) cold.getX() : null;
        Double coldZ = cold != null ? (double) cold.getZ() : null;
        baseAngle = MigrationBalance.escapeAngle(from.getX(), from.getZ(), threatX, threatZ, bareX, bareZ,
                coldX, coldZ, leader.getRandom().nextDouble() * 2 * Math.PI);
        weakest = members.stream().filter(member -> Migration.walks(member, group))
                .min(Comparator.<YukkuriEntity>comparingDouble(member -> BodyAbility.of(member).stepUp())
                        .thenComparingDouble(member -> BodyAbility.of(member).walkSpeed()))
                .orElse(leader).getUUID();
        households = Homes.migrationHouseholds(members, group);
    }

    private static List<BlockPos> preferredSites(ServerLevel level, SettlementData.Group group, BlockPos threatPos, Set<BlockPos> known) {
        var result = new ArrayList<BlockPos>();
        long now = level.getGameTime();
        if (Migration.isSettlement(group)) {
            for (var site : SettlementData.get(level).sites()) {
                if (!site.vacant() || site.id.equals(group.siteId)) continue;
                var plaza = SiteLife.anchor(site, SiteSlot.Kind.PLAZA);
                if (plaza != null && plaza.distSqr(group.center) >= 24 * 24 && plaza.distSqr(group.center) <= 80 * 80
                        && !group.commons.isBadSite(plaza, now))
                    result.add(plaza);
            }
            result.sort(Comparator.comparingDouble(group.center::distSqr));
        }
        // Remembered good/warmer spots seen on trips and walks come next (first for families and bands).
        var remembered = new ArrayList<BlockPos>();
        for (var site : group.commons.goodSites) {
            double distSqr = site.distSqr(group.center);
            if (distSqr < 24 * 24 || distSqr > 112 * 112) continue;
            if (group.commons.isBadSite(site, now)) continue;
            if (threatPos != null && site.distSqr(threatPos) < MigrationBalance.MIN_THREAT_GAP * MigrationBalance.MIN_THREAT_GAP) continue;
            if (level.hasChunkAt(site)) {
                known.add(site);
                remembered.add(site);
            }
        }
        remembered.sort(Comparator.comparingDouble(group.center::distSqr));
        result.addAll(remembered);
        return result;
    }

    boolean ownedBy(YukkuriEntity entity) { return owner.get() == entity; }
    boolean current(ServerLevel level, YukkuriEntity leader, SettlementData.Group group) {
        return world.get() == level && ownedBy(leader) && from.equals(group.center);
    }
    void cancel() {
        var level = world.get();
        var entity = owner.get();
        if (level != null && entity != null) SearchBudget.cancel(level, entity, Purpose.PICK_SITE, generation);
    }
    BlockPos result() { return candidate; }
    boolean scouting() { return scouting; }
    String failure() { return failure; }
    String progress() {
        return "planned=" + siteIndex + "/" + sites.size() + " columns=" + columns + " households=" + households;
    }

    Result advance(ServerLevel level, YukkuriEntity owner, SettlementData.Group group, long horizon) {
        long now = level.getGameTime();
        var walker = level.getEntity(weakest) instanceof YukkuriEntity member && member.isAlive() ? member : owner;
        if (now >= Math.min(deadline, horizon) || siteIndex >= sites.size() && (nearby || columns >= COLUMNS)) {
            if (candidate != null) return Result.FOUND;
            if (!nearby) {
                var waypoint = scoutWaypoint(level, walker, from, threatPos, group.commons, baseAngle);
                if (waypoint != null) {
                    candidate = waypoint;
                    scouting = true;
                    return Result.FOUND;
                }
            }
            failure = "no_dry_route";
            return Result.NOT_FOUND;
        }
        if (lastSlice == now) return Result.DEFERRED;
        var lease = SearchBudget.request(level, owner, Purpose.PICK_SITE, generation, SITE_SLICE);
        if (lease == null) return Result.DEFERRED;
        lastSlice = now;
        try (lease; var scope = lease.bind(walker)) {
            boolean fromList = siteIndex < sites.size();
            var next = fromList ? sites.get(siteIndex++) : naturalSite(level);
            if (next == null || !tried.add(next)) return Result.DEFERRED;
            var targets = Migration.approaches(walker, next, false);
            if (targets.isEmpty()) return Result.DEFERRED;
            if (!nearby && threatPos != null
                    && next.distSqr(threatPos) < MigrationBalance.MIN_THREAT_GAP * MigrationBalance.MIN_THREAT_GAP)
                return Result.DEFERRED;
            if (!nearby && group.commons.isBadSite(next, now)) return Result.DEFERRED;
            var site = SiteLife.bySpot(SettlementData.get(level), next);
            if (site != null && (!site.vacant() || !SiteBuilder.loaded(level, site.plan()))) return Result.DEFERRED;
            if (!Homes.nestable(level, next, site, households, walker) || !existingShelterAccessible(level, next, walker)) {
                failure = "no_family_homes";
                return Result.DEFERRED;
            }
            SearchBudget.path(walker);
            var start = centreStand(walker, from);
            if (start == null || !walker.life().dryRouteFrom(start, targets)) {
                failure = "no_dry_route";
                return Result.DEFERRED;
            }
            if (site != null) {
                candidate = next;
                return Result.FOUND;
            }
            boolean known = knownSites.contains(next);
            int grass = countGrass(level, next, 10);
            double hunger01 = Math.clamp((60.0 - owner.life().nutrition()) / 60.0, 0.0, 1.0);
            double threatDist = threatPos != null ? Math.sqrt(next.distSqr(threatPos)) : Double.POSITIVE_INFINITY;
            double originDist = Math.sqrt(next.distSqr(from));
            double originAmb = Migration.ambientAt(level, from);
            double siteAmb = Migration.ambientAt(level, next);
            boolean siteCold = siteAmb < owner.life().temperature().coldThreshold();
            double score = MigrationBalance.siteScore(grass, hasWater(level, next, 14), hasCover(level, next, 12),
                    threatDist, originDist, known, true, siteCold, siteAmb - originAmb);
            if (!MigrationBalance.viableHouseholdSite(grass, score)) {
                failure = "no_food_ground";
                return Result.DEFERRED;
            }
            if (score > bestScore) {
                bestScore = score;
                candidate = next;
            }
            double accept = known ? MigrationBalance.acceptThreshold(0.0, hunger01)
                    : MigrationBalance.acceptThreshold(0.0, hunger01) + (led ? 0.0 : 5.0);
            if (score >= accept) return Result.FOUND;
            return Result.DEFERRED;
        }
    }

    /** Ensure any free shelter near a candidate home can actually be walked out of (SiteAccess spirit, no probe entities). */
    private static boolean existingShelterAccessible(ServerLevel level, BlockPos at, YukkuriEntity walker) {
        var cores = Homes.loadedWithin(level, at.offset(-12, -3, -12), at.offset(12, 3, 12));
        boolean sawFree = false, anyExit = false;
        for (var core : cores) {
            if (!core.residentIds().isEmpty() || !core.sound() || core.moisture() >= 85 || core.dirt() >= 90) continue;
            sawFree = true;
            var beds = core.beds();
            if (beds.isEmpty()) continue;
            var exit = core.entrance();
            if (walker.life().dryStand(exit) && walker.life().dryRouteFrom(beds.getFirst(), Set.of(exit))) {
                anyExit = true;
                break;
            }
        }
        return !sawFree || anyExit;
    }

    /** Bounded habitat-quality score using real grass, water, cover and safety around {@code at}. */
    static double assessGround(ServerLevel level, BlockPos at, BlockPos origin, BlockPos threatPos, boolean known, boolean nestable) {
        if (!nestable) return Double.NEGATIVE_INFINITY;
        int grass = countGrass(level, at, 10);
        boolean water = hasWater(level, at, 14);
        boolean cover = hasCover(level, at, 12);
        double threatDist = threatPos == null ? Double.POSITIVE_INFINITY : Math.sqrt(at.distSqr(threatPos));
        double originDist = Math.sqrt(at.distSqr(origin));
        return MigrationBalance.siteScore(grass, water, cover, threatDist, originDist, known, true);
    }

    static int countGrass(ServerLevel level, BlockPos at, int radius) {
        int found = 0;
        for (int dx = -radius; dx <= radius; dx += 2) {
            for (int dz = -radius; dz <= radius; dz += 2) {
                var col = at.offset(dx, 0, dz);
                if (!level.hasChunkAt(col)) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, col.getX(), col.getZ());
                for (int dy = -1; dy <= 1; dy++) {
                    var pos = new BlockPos(col.getX(), y + dy, col.getZ());
                    var state = level.getBlockState(pos);
                    if (Grazing.edible(state) || state.is(Blocks.SWEET_BERRY_BUSH)) {
                        if (++found >= 20) return found;
                        break;
                    }
                }
            }
        }
        return found;
    }

    static boolean hasWater(ServerLevel level, BlockPos at, int radius) {
        for (int dx = -radius; dx <= radius; dx += 2) {
            for (int dz = -radius; dz <= radius; dz += 2) {
                var col = at.offset(dx, 0, dz);
                if (!level.hasChunkAt(col)) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, col.getX(), col.getZ());
                if (level.getFluidState(new BlockPos(col.getX(), y - 1, col.getZ())).is(FluidTags.WATER)
                        || level.getFluidState(new BlockPos(col.getX(), y, col.getZ())).is(FluidTags.WATER)) return true;
            }
        }
        return false;
    }

    static boolean hasCover(ServerLevel level, BlockPos at, int radius) {
        if (!Homes.loadedWithin(level, at.offset(-radius, -3, -radius), at.offset(radius, 3, radius)).isEmpty()) return true;
        if (Burrowing.hasFace(level, at, Math.min(8, radius))) return true;
        for (int dx = -radius; dx <= radius; dx += 4) {
            for (int dz = -radius; dz <= radius; dz += 4) {
                var col = at.offset(dx, 0, dz);
                if (!level.hasChunkAt(col)) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, col.getX(), col.getZ());
                if (ShelterPlacement.surfaceRoof(level, new BlockPos(col.getX(), y, col.getZ())) != HomesteadScore.Roof.NONE)
                    return true;
            }
        }
        return false;
    }

    private static BlockPos centreStand(YukkuriEntity walker, BlockPos from) {
        return Migration.approaches(walker, from, false).stream().min(Comparator.comparingDouble(from::distSqr)).orElse(null);
    }

    /**
     * When no viable site is known or found within the survey, picks the nearest loaded dry-routable waypoint along
     * the escape/non-cold bearing so travellers set out and look as they go instead of sitting at home.
     */
    static BlockPos scoutWaypoint(ServerLevel level, YukkuriEntity walker, BlockPos origin, BlockPos threatPos,
                                  Commons commons, double baseAngle) {
        var start = centreStand(walker, origin);
        if (start == null) return null;
        long now = level.getGameTime();
        double minGapSq = MigrationBalance.MIN_THREAT_GAP * MigrationBalance.MIN_THREAT_GAP;
        double minLegSq = MigrationBalance.MIN_SCOUT_LEG * MigrationBalance.MIN_SCOUT_LEG;
        double[] dists = {44.0, 36.0, 28.0, 22.0};
        for (int slot = 0; slot < BEARINGS; slot++) {
            int step = slot == 0 ? 0 : (slot % 2 == 1 ? (slot + 1) / 2 : -(slot / 2));
            double angle = baseAngle + step * (2 * Math.PI / BEARINGS);
            for (double dist : dists) {
                var col = origin.offset((int) Math.round(Math.cos(angle) * dist), 0, (int) Math.round(Math.sin(angle) * dist));
                if (!level.hasChunkAt(col)) continue;
                var spot = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, col);
                if (spot.distSqr(origin) < minLegSq) continue;
                if (commons != null && commons.isBadSite(spot, now)) continue;
                if (threatPos != null && spot.distSqr(threatPos) < minGapSq) continue;
                var targets = Migration.approaches(walker, spot, false);
                if (targets.isEmpty()) continue;
                if (walker.life().dryRouteFrom(start, targets)) return spot.immutable();
            }
        }
        return null;
    }

    private BlockPos naturalSite(ServerLevel level) {
        int index = columns++;
        int min = YukkuriConfig.MIGRATE_MIN_DISTANCE.get();
        int max = Math.max(min, YukkuriConfig.MIGRATE_MAX_DISTANCE.get() * 2);
        int ring = index / BEARINGS;
        int slot = index % BEARINGS;
        // Fan out systematically left and right from the escape bearing so good or warmer ground is not missed by chance.
        int step = slot == 0 ? 0 : (slot % 2 == 1 ? (slot + 1) / 2 : -(slot / 2));
        double angle = baseAngle + step * (2 * Math.PI / BEARINGS);
        double preferred = ring == 0 ? Math.clamp(48.0, min, max) : Math.clamp(32.0, min, max);
        var column = from.offset((int) Math.round(Math.cos(angle) * preferred), 0, (int) Math.round(Math.sin(angle) * preferred));
        return level.hasChunkAt(column) ? level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column) : null;
    }
}
