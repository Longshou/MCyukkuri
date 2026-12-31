package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.headwear.PlacedHatBehavior;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.headwear.HeadTop;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.HullSurface;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.WaterEntry;
import io.github.longshou.mcyukkuri.motor.action.Beckon;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.geom.ArcSolver;
import io.github.longshou.mcyukkuri.motor.geom.GridPath;
import io.github.longshou.mcyukkuri.motor.geom.HeightGrid;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.settlement.Diet;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.status.StatusEvents;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The water a hat lives on (AQUATIC rules "沿已加载的平静水面航行，不穿岸、不走急流"): calm loaded surface cells,
 * the route a paddled hat takes over them, the bank edges beside them (where a hat is set down from or landed at), a dry stand in hop reach, and a loose stick near a body. World reads only.
 */
final class Waters {
    /** How far (blocks) a route or a landing is looked for around the hat; how many candidates get a route or path asked. */
    static final int RANGE = 24, ASKED = 8;
    /** How far (blocks) a landing is looked for before the whole route range is. */
    private static final int NEAR_BANKS = 12;
    /** Brim stands closer than this (blocks) are one stand for a landing search: the difference is invisible. */
    private static final double SAME_STAND = 0.15;
    /** A changed clearance at the lip or between riders, in blocks; sub-contact bobbing does not open a new route. */
    private static final double EXIT_CLEARANCE = .05;
    /** What a route step beside the bank costs extra (GridPath's rim weight, in cells): the hull keeps off the shore. */
    private static final double SHORE_COST = 2;

    /** How long (ticks) an answer is kept for the same question from the same cell; how many answers are kept. */
    private static final int KEEP = 20, KEPT = 256;
    private record Kept(long tick, Object value) {}
    /** Recent answers by question (purpose, dimension, cells, sizes): bounded, never saved, no entity kept (sticks by UUID). */
    private static final Map<List<Object>, Kept> CACHE = new LinkedHashMap<>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<List<Object>, Kept> eldest) { return size() > KEPT; }
    };

    private Waters() {}

    /** The answer to {@code key} asked within {@link #KEEP} ticks, else {@code compute}'s (null answers are kept too). */
    private static <T> T kept(Level level, List<Object> key, Supplier<T> compute) {
        return kept(level, key, KEEP, compute);
    }

    @SuppressWarnings("unchecked")
    private static <T> T kept(Level level, List<Object> key, int ticks, Supplier<T> compute) {
        long now = level.getGameTime();
        synchronized (CACHE) {
            var k = CACHE.get(key);
            if (k != null && now >= k.tick() && now - k.tick() < ticks) return (T) k.value();
        }
        T value = compute.get();
        synchronized (CACHE) { CACHE.put(key, new Kept(now, value)); }
        return value;
    }

    /** Package-visible cache helper delegating to {@link #kept} (store value types/UUIDs only, never live entities). */
    static <T> T cached(Level level, List<Object> key, int ticks, Supplier<T> compute) {
        return kept(level, key, ticks, compute);
    }

    private static List<Object> key(Level level, Object... parts) {
        return WatersKeys.key(level.dimension(), parts);
    }

    /** Loaded still water open to the sky above: a source cell with no flow (no rapids), nothing solid or wet over it. */
    static boolean calm(Level level, BlockPos p) {
        if (!level.hasChunkAt(p) || !level.hasChunkAt(p.above())) return false;
        var water = level.getFluidState(p);
        return water.is(FluidTags.WATER) && water.isSource() && water.getFlow(level, p).lengthSqr() < 1e-4
                && level.getFluidState(p.above()).isEmpty() && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty();
    }

    /** Loaded non-falling water open above: a floating hull stays upright here and may rest or route back out to calm water. */
    private static boolean openWater(Level level, BlockPos p) {
        if (!level.hasChunkAt(p) || !level.hasChunkAt(p.above())) return false;
        var water = level.getFluidState(p);
        return water.is(FluidTags.WATER)
                && (!water.hasProperty(FlowingFluid.FALLING) || !water.getValue(FlowingFluid.FALLING))
                && level.getFluidState(p.above()).isEmpty()
                && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty();
    }

    /** The water's top over a cell's centre. */
    static Vec3 surface(Level level, BlockPos p) {
        return new Vec3(p.getX() + .5, p.getY() + level.getFluidState(p).getHeight(level, p), p.getZ() + .5);
    }

    /** The calm cell a floating body or point is in (just under it, or the one above), or null. */
    static BlockPos cell(Level level, Vec3 at) {
        var p = BlockPos.containing(at.x, at.y - .2, at.z);
        return calm(level, p) ? p : calm(level, p.above()) ? p.above() : null;
    }

    /** The calm cell a hat floats in (its origin rides at the surface), or null. */
    static BlockPos cell(PlacedHatEntity hat) {
        var p = BlockPos.containing(hat.getX(), hat.getY() - .2, hat.getZ());
        return calm(hat.level(), p) ? p : calm(hat.level(), p.above()) ? p.above() : null;
    }

    /** The calm cell a hat floats in, else its non-falling open water cell so it can rest or route back out to calm water. */
    static BlockPos floatCell(PlacedHatEntity hat) {
        var calmCell = cell(hat);
        if (calmCell != null) return calmCell;
        var p = BlockPos.containing(hat.getX(), hat.getY() - .2, hat.getZ());
        return openWater(hat.level(), p) ? p : openWater(hat.level(), p.above()) ? p.above() : null;
    }

    static List<Object> bodyKey(YukkuriEntity body) {
        var ability = BodyAbility.of(body);
        return WatersKeys.bodyKey(body.getUUID(), body.getBbWidth(), HatScale.of(body), ability.canJump(), ability.hopReach(), ability.hopHeight());
    }

    /**
     * The route from the hat's cell to {@code goal} over calm cells of the same water level only (GridPath on a one-block grid,
     * cells beside the bank cost more, another set-down hull's brim is no water at all), as surface points without the start
     * cell; empty when there is none. Callers ask again for each leg, so a way that got blocked is planned around.
     */
    static List<Vec3> route(PlacedHatEntity hat, BlockPos goal) {
        var level = hat.level();
        var from = floatCell(hat);
        if (from == null || goal == null || goal.getY() != from.getY() || !calm(level, goal)) return List.of();
        return kept(level, WatersKeys.routeKey(level.dimension(), hat.getUUID(), hat.hullScale(), from, goal.immutable()), () -> plan(hat, from, goal));
    }

    private static List<Vec3> plan(PlacedHatEntity hat, BlockPos from, BlockPos goal) {
        if (from.equals(goal)) return List.of(surface(hat.level(), goal));
        var level = hat.level();
        int y = from.getY();
        var taken = hulls(hat, from, RANGE);
        double x0 = from.getX() - RANGE, z0 = from.getZ() - RANGE;
        boolean escaping = !calm(level, from);
        var grid = new HeightGrid(x0, z0, x0 + 2 * RANGE + 1, z0 + 2 * RANGE + 1, 1, (x, z) -> {
            var p = BlockPos.containing(x, y, z);
            if (!(p.getX() == from.getX() && p.getZ() == from.getZ() || !hullIn(taken, p))) return Double.NaN;
            boolean c = calm(level, p);
            return WatersKeys.waterPassable(c, !c && escaping && openWater(level, p), escaping) ? 0 : Double.NaN;
        });
        var path = GridPath.find(grid, from.getX() + .5, from.getZ() + .5, goal.getX() + .5, goal.getZ() + .5, .5, SHORE_COST);
        var out = new ArrayList<Vec3>();
        for (int i = 1; i < path.size(); i++) out.add(surface(level, BlockPos.containing(path.get(i)[0], y, path.get(i)[1])));
        return List.copyOf(out);
    }

    /** The brims of the other set-down hulls near {@code at}, widened by {@code hat}'s own brim: the water its hull cannot paddle through. */
    private static List<AABB> hulls(PlacedHatEntity hat, BlockPos at, int range) {
        double room = HullBounds.RADIUS * hat.hullScale() / HullBounds.SCALE;
        var centre = Vec3.atCenterOf(at);
        return hat.level().getEntitiesOfClass(PlacedHatEntity.class, new AABB(centre, centre).inflate(range + 2), other -> other != hat)
                .stream().map(other -> other.getBoundingBox().inflate(room, 0, room)).toList();
    }

    private static boolean hullIn(List<AABB> hulls, BlockPos p) {
        return hulls.stream().anyMatch(box -> box.minX <= p.getX() + 1 && box.maxX >= p.getX() && box.minZ <= p.getZ() + 1 && box.maxZ >= p.getZ());
    }

    /** The next leg a paddler aims at: up to three cells along a straight stretch from {@code hat}'s cell, never cutting a bend. */
    static Vec3 leg(PlacedHatEntity hat, List<Vec3> route) {
        var from = floatCell(hat);
        if (from == null || route.size() <= 1) return route.get(0);
        int limit = Math.min(route.size(), 3);
        var steps = new ArrayList<int[]>(limit);
        for (int i = 0; i < limit; i++) {
            var p = BlockPos.containing(route.get(i));
            steps.add(new int[]{p.getX(), p.getZ()});
        }
        return route.get(WatersKeys.straightStretchEnd(from.getX(), from.getZ(), steps));
    }

    /**
     * A bank edge: a dry stand, the middle of its face toward calm water, the outward normal, and the calm cell
     * in front. {@code stand(w)} is where a body of width {@code w} stands at the edge; {@code out(d)} is {@code d} blocks out
     * over the water from the edge.
     */
    record Edge(BlockPos stand, Vec3 edge, Vec3 normal, BlockPos water) {
        Vec3 stand(double width) { return edge.subtract(normal.scale(width / 2 + .05)); }
        /** The stand at the brink: her centre just far enough inside the lip that every sole sample ({@code supportRadius}) is still on the block. */
        Vec3 brink(double supportRadius) { return edge.subtract(normal.scale(supportRadius + .02)); }
        Vec3 out(double d) { return edge.add(normal.scale(d)); }
        /** {@code d} blocks out over the water, inside the water cell: where a hat is set down. */
        Vec3 onWater(double d) { var at = out(d); return new Vec3(at.x, water.getY() + .5, at.z); }
        /** The yaw that faces the water from the stand. */
        float yaw() { return (float) (Mth.atan2(normal.z, normal.x) * Mth.RAD_TO_DEG) - 90; }
    }

    /** Every bank edge in the box around {@code at} (horizontal {@code range}, two up and down) for {@code body}, nearest first;
     *  {@code roomy} also wants the cells beside and beyond the water calm, room for a hull set down there. */
    static List<Edge> edges(YukkuriEntity body, Vec3 at, int range, boolean roomy) {
        return edges(body, at, range, roomy, p -> calm(body.level(), p));
    }

    /** {@link #edges(YukkuriEntity, Vec3, int, boolean)} along the water {@code wet} admits. */
    static List<Edge> edges(YukkuriEntity body, Vec3 at, int range, boolean roomy, Predicate<BlockPos> wet) {
        var level = body.level();
        var out = new ArrayList<Edge>();
        var centre = BlockPos.containing(at);
        for (var p : BlockPos.betweenClosed(centre.offset(-range, -2, -range), centre.offset(range, 2, range))) {
            if (!level.hasChunkAt(p) || !body.life().dryStand(p)) continue;
            for (var d : Direction.Plane.HORIZONTAL) {
                var front = p.relative(d);
                var water = wet.test(front) ? front : wet.test(front.below()) ? front.below() : null;
                if (water == null || !level.getBlockState(front).getCollisionShape(level, front).isEmpty()) continue;
                if (roomy && !(wet.test(water.relative(d)) && wet.test(water.relative(d.getClockWise()))
                        && wet.test(water.relative(d.getCounterClockWise())))) continue;
                var n = new Vec3(d.getStepX(), 0, d.getStepZ());
                out.add(new Edge(p.immutable(), Vec3.atBottomCenterOf(p).add(n.scale(.5)), n, water.immutable()));
            }
        }
        out.sort(Comparator.comparingDouble(e -> e.edge().distanceToSqr(at)));
        return out;
    }

    /** True when no solid block or glass stands between {@code body}'s eye and the bank lip of {@code edge}. */
    static boolean edgeSeen(YukkuriEntity body, Edge edge) {
        return body.level().clip(new ClipContext(body.getEyePosition(), edge.edge().add(0, .15, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body)).getType() == HitResult.Type.MISS;
    }

    /** Cached bank edges around {@code from}'s 4-block region (40 ticks) so hungry bare-bank checks never rescan every tick. */
    private static List<Edge> bankEdges(YukkuriEntity body, Vec3 from, int range) {
        var at = BlockPos.containing(from);
        return kept(body.level(), key(body.level(), "bank_edges", at.getX() >> 2, at.getY(), at.getZ() >> 2, range), 40,
                () -> edges(body, from, range, false));
    }

    /** Horizontal distance from {@code from} to the nearest dry bank cell within {@link #RANGE}, or {@link #RANGE} (expanding ring scan). */
    static double nearestBankDist(PlacedHatEntity hat, YukkuriEntity body, Vec3 from) {
        var at = BlockPos.containing(from);
        var level = body.level();
        return kept(level, key(level, "bank_dist", at.getX() >> 1, at.getY(), at.getZ() >> 1), 40, () -> {
            int cx = at.getX(), cy = at.getY(), cz = at.getZ();
            for (int r = 1; r <= RANGE; r++) {
                double best = Double.POSITIVE_INFINITY;
                for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    int x = cx + dx, z = cz + dz;
                    if (!level.hasChunkAt(x, z)) continue;
                    for (int dy = 0; dy <= 1; dy++) {
                        var p = new BlockPos(x, cy + dy, z);
                        if (body.life().dryStand(p)) {
                            double dist = Math.hypot(x + .5 - from.x, z + .5 - from.z);
                            if (dist < best) best = dist;
                            break;
                        }
                    }
                }
                if (best < Double.POSITIVE_INFINITY) return best;
            }
            return (double) RANGE;
        });
    }

    /** A reachable bank stand within {@link #RANGE} of {@code hat} not marked bare by {@code isBare}, or null. */
    static BlockPos unbareBank(PlacedHatEntity hat, YukkuriEntity body, Predicate<BlockPos> isBare) {
        if (!AquaticLife.afloat(hat)) return null;
        int asked = 0;
        for (var e : bankEdges(body, hat.position(), RANGE)) {
            if (isBare.test(e.stand())) continue;
            if (asked++ >= ASKED) break;
            if (!route(hat, e.water()).isEmpty()) return e.stand();
        }
        return null;
    }

    /** Whether any bank stand within {@link #RANGE} of {@code body} (when wearing her hat ashore) lies outside {@code isBare}. */
    static boolean unbareShore(YukkuriEntity body, Predicate<BlockPos> isBare) {
        for (var e : bankEdges(body, body.position(), RANGE))
            if (!isBare.test(e.stand())) return true;
        return false;
    }

    /** The nearest free berth the parent can approach and hop aboard from; children are loaded from the bank. */
    static Edge berth(YukkuriEntity body) {
        return berth(body, Set.of());
    }

    /** A refused berth cached with the local scene hash so it is not re-evaluated or re-logged until something changes. */
    private record RefusedBerth(int scene) {}

    /** As {@link #berth(YukkuriEntity)}, skipping any bank stands in {@code skip}. */
    static Edge berth(YukkuriEntity body, Set<BlockPos> skip) {
        var skipCopy = Set.copyOf(skip);
        var key = key(body.level(), "berth", body.blockPosition(), bodyKey(body), skipCopy);
        long now = body.level().getGameTime();
        int scene = berthScene(body, skipCopy);
        synchronized (CACHE) {
            var k = CACHE.get(key);
            if (k != null) {
                if (k.value() instanceof RefusedBerth refused && refused.scene() == scene) return null;
                if (k.value() instanceof Edge edge && now >= k.tick() && now - k.tick() < KEEP) return edge;
            }
        }
        var found = findBerth(body, skipCopy);
        synchronized (CACHE) { CACHE.put(key, new Kept(now, found != null ? found : new RefusedBerth(scene))); }
        return found;
    }

    /** Lightweight hash of the local blocks, fluids, hats, and nearby bodies affecting berth admission. */
    private static int berthScene(YukkuriEntity body, Set<BlockPos> skip) {
        var level = body.level();
        var at = body.blockPosition();
        int h = java.util.Objects.hash(at, bodyKey(body), skip);
        for (var p : BlockPos.betweenClosed(at.offset(-2, -1, -2), at.offset(2, 1, 2))) {
            if (!level.hasChunkAt(p)) continue;
            h = 31 * h + level.getBlockState(p).hashCode();
        }
        for (var hat : level.getEntitiesOfClass(PlacedHatEntity.class, body.getBoundingBox().inflate(9, 3, 9)))
            h += java.util.Objects.hash(hat.getId(), hat.blockPosition(), Math.round(hat.getYRot() / 5));
        for (var other : level.getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(3, 2, 3), e -> e != body && e.isAlive() && !e.isPassenger()))
            h += java.util.Objects.hash(other.getId(), other.blockPosition());
        return h;
    }

    private static Edge findBerth(YukkuriEntity body, Set<BlockPos> skip) {
        String refused = null;
        Edge taken = null;
        for (var e : freeEdges(body, body.position())) {
            if (skip.contains(e.stand())) continue;
            var stand = boardingStand(e, body);
            // A stand she already keeps is admitted as arrived: planning a route to where she stands is no approach.
            boolean approach = SurfaceApproach.arrived(body, stand) || SurfaceApproach.canApproach(body, stand);
            boolean fits = approach && PlacedHatBehavior.waterFits(body.level(), hatAt(e, body),
                    HatGeometry.wornForm(body), HatScale.of(body));
            // Boarding itself takes off from the bank lip when the stand a body width back cannot reach the brim (Ferry's
            // board approach); a berth is judged the same way, so a tired or hurt parent is not left without one.
            var frame = HullAfloat.frame(body.level(), hatAt(e, body), HatScale.of(body), e.yaw() + (float) HullBounds.BOARDING_YAW);
            var stops = HullSurface.hopStops(body, HatScale.of(body));
            boolean entry = fits && (Hop.entry(body, stand, frame, stops) != null
                    || Hop.entry(body, Hop.bankStand(e.edge(), e.normal(), hatAt(e, body)), frame, stops) != null);
            // A stand another body is sitting on is taken only with no free one: a walk onto it goes nowhere. Young of hers in the
            // way she lifts (SetOut).
            if (entry && !occupied(body, stand)) return e;
            if (entry && taken == null) taken = e;
            if (refused == null) refused = "stand=%s approach=%s fits=%s entry=%s".formatted(GameplayLog.at(stand), approach, fits, entry);
        }
        if (taken != null) return taken;
        if (refused != null) GameplayLog.limited(body, "aquatic", "berth.no_edge", 200, "berth none refused {} at={}",
                refused, GameplayLog.at(body.position()));
        return null;
    }

    /** Whether a body that is not one of her young sits where she would stand. */
    private static boolean occupied(YukkuriEntity body, Vec3 stand) {
        if (SurfaceApproach.arrived(body, stand)) return false;
        var box = body.getBoundingBox().move(stand.subtract(body.position())).deflate(.05);
        var young = body.family().headcount().perceivedNow();
        return !body.level().getEntitiesOfClass(YukkuriEntity.class, box,
                other -> other != body && other.isAlive() && !other.isPassenger() && !young.contains(other)).isEmpty();
    }

    /** Whether {@code body} has a way aboard {@code hat} (the answer of {@code compute}), kept per hat cell and body cell. */
    static boolean boardable(YukkuriEntity body, PlacedHatEntity hat, Supplier<Boolean> compute) {
        return kept(body.level(), key(body.level(), "boardable", body.blockPosition(), hat.blockPosition(), body.getBbWidth(), hat.getUUID()), compute);
    }

    /** The nearest roomy bank edge {@code body} can walk to and hop out from over the water, nothing placed there, or null (the
     *  swim fallback of a reclaim, which needs no hop to a seat). */
    static Edge shore(YukkuriEntity body) {
        return kept(body.level(), key(body.level(), "shore", body.blockPosition(), bodyKey(body)), () -> findShore(body));
    }

    private static Edge findShore(YukkuriEntity body) {
        for (var e : freeEdges(body, body.position())) if (SurfaceApproach.canApproach(body, e.stand(body.getBbWidth()))) return e;
        return null;
    }

    /** How far (blocks) an owner ashore looks for water to set out from when none is within her berth reach. */
    static final int FAR = 32;

    /** The nearest roomy bank edge within {@link #FAR} blocks that {@code body} can walk to, whose water carries a hull,
     *  that is not known bare and from which she can actually board — never walking to a barren spit or unboardable shore. */
    static Edge farShore(YukkuriEntity body, Set<BlockPos> tried, Predicate<BlockPos> isBare) {
        var at = body.blockPosition();
        var cached = kept(body.level(), key(body.level(), "far", at.getX() >> 3, at.getZ() >> 3, bodyKey(body), Set.copyOf(tried)), 200,
                () -> findFarShore(body, tried, isBare));
        if (cached != null && isBare.test(cached.stand())) return findFarShore(body, tried, isBare);
        return cached;
    }

    private static Edge findFarShore(YukkuriEntity body, Set<BlockPos> tried, Predicate<BlockPos> isBare) {
        int asked = 0;
        var stops = HullSurface.hopStops(body, HatScale.of(body));
        var form = HatGeometry.wornForm(body);
        float scale = HatScale.of(body);
        for (var e : edges(body, body.position(), FAR, true)) {
            var stand = e.stand(body.getBbWidth());
            if (tried.contains(e.stand()) || isBare.test(e.stand()) || stand.distanceToSqr(body.position()) < 9 || !floats(e, body)) continue;
            if (asked++ >= ASKED) break;
            if (!SurfaceApproach.canApproach(body, stand)) continue;
            var hatPos = hatAt(e, body);
            if (!PlacedHatBehavior.waterFits(body.level(), hatPos, form, scale)) continue;
            var frame = HullAfloat.frame(body.level(), hatPos, scale, e.yaw() + (float) HullBounds.BOARDING_YAW);
            if (Hop.entry(body, boardingStand(e, body), frame, stops) != null
                    || Hop.entry(body, Hop.bankStand(e.edge(), e.normal(), hatPos), frame, stops) != null)
                return e;
        }
        return null;
    }

    /** The roomy edges round {@code body} with no other hat over the water they front, nearest first, up to {@link #ASKED}. */
    private static List<Edge> freeEdges(YukkuriEntity body, Vec3 at) {
        var out = new ArrayList<Edge>();
        for (var e : edges(body, at, 8, true)) {
            if (out.size() >= ASKED) break;
            if (!hatOver(body, hatAt(e, body), HatGeometry.wornForm(body).brim()[1] * HatScale.of(body) / 16)) out.add(e);
        }
        return out;
    }

    /** A brim place of the hull a body rides to set its own hat down from: {@code stop} in the hull's local units, {@code edge} the
     *  hull's rim there, as the bank edge the hat is set down beside. */
    record Launch(Vec3 stop, Edge edge) {}

    /** Under this speed (blocks per tick) a hull lies still enough for a hat to be set beside it and a hop to plan from it. */
    private static final double MOORED = .005;

    /** The hull lies still: a young leaves it for the bank only then, not while it still glides into the bank under the hop. */
    static boolean moored(PlacedHatEntity hat) { return hat.getDeltaMovement().horizontalDistanceSqr() <= MOORED * MOORED; }

    /** Calm or gently drifting open non-falling water where a tired rider can rest without waiting indefinitely for strict mooring. */
    static boolean restable(PlacedHatEntity hat) {
        return AquaticLife.afloat(hat) && floatCell(hat) != null
                && hat.getDeltaMovement().horizontalDistanceSqr() <= WaterHome.GENTLE_DRIFT * WaterHome.GENTLE_DRIFT;
    }

    /** Cached offer check for whether a starving grown passenger may wade one shallow block to a visible bank. */
    static boolean hasWadeExit(PlacedHatEntity hat, YukkuriEntity body) {
        return kept(body.level(), key(body.level(), "wade_exit", hat.getUUID(), hat.blockPosition(), body.getUUID(), body.blockPosition()), 20,
                () -> wadeExit(hat, body) != null);
    }

    /** Last-resort 1-block-deep water hop directly beside a visible dry bank (starving adult with no dry exit or boat food only). */
    static Hop wadeExit(PlacedHatEntity hat, YukkuriEntity body) {
        if (!AquaticLife.jumper(body) || !body.family().adult() || body.getVehicle() != hat
                || body.life().nutrition() >= HungerDrive.STARVING) return null;
        var larder = HullLarder.of(hat);
        if (larder != null && larder.has(body.life()::seeksFood)) return null;
        var level = body.level();
        var at = BlockPos.containing(hat.position());
        var search = Hop.Search.admission();
        for (var local : hat.hopStops(body)) {
            var from = hat.toWorld(local);
            for (var p : BlockPos.betweenClosed(at.offset(-2, -1, -2), at.offset(2, 0, 2))) {
                if (!level.hasChunkAt(p) || !level.getFluidState(p).is(FluidTags.WATER)) continue;
                if (level.getFluidState(p.below()).is(FluidTags.WATER) || level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()) continue;
                if (!level.getFluidState(p.above()).isEmpty() || !level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) continue;
                boolean bankAdjacent = false;
                for (var d : Direction.Plane.HORIZONTAL) {
                    var same = p.relative(d);
                    var upper = same.above();
                    if (level.hasChunkAt(same) && body.life().dryStand(same) && Senses.sees(body, Vec3.atBottomCenterOf(same), same, null)
                            || level.hasChunkAt(upper) && body.life().dryStand(upper) && Senses.sees(body, Vec3.atBottomCenterOf(upper), upper, null)) {
                        bankAdjacent = true;
                        break;
                    }
                }
                if (!bankAdjacent) continue;
                var target = new Vec3(p.getX() + .5, p.getY() + level.getFluidState(p).getHeight(level, p), p.getZ() + .5);
                if (from.subtract(target).horizontalDistanceSqr() > 4.0 || !WaterEntry.check(body, target).ok()) continue;
                var hop = Hop.off(hat, local, target);
                if (hop.check(body, search).ok()) return hop;
            }
        }
        return null;
    }

    /**
     * Where {@code body}, standing on the hull {@code ride}, can set its own hat down on calm water beside the hull and hop onto it,
     * or null: a brim place it stands on or hops to whose rim fronts water that carries a hat of its size with no other hull over
     * it, a supported turn there to face the water, and a hop from there onto the brim of the hat set down (as a berth is judged).
     */
    static Launch brimLaunch(YukkuriEntity body, PlacedHatEntity ride) {
        return kept(body.level(), key(body.level(), "launch", ride.getUUID(), ride.blockPosition(), body.getUUID()), () -> findLaunch(body, ride));
    }

    private static Launch findLaunch(YukkuriEntity body, PlacedHatEntity ride) {
        var water = cell(ride);
        if (water == null || body.getVehicle() != ride || !moored(ride)) return null;
        var level = body.level();
        float scale = HatScale.of(body);
        var form = HatGeometry.wornForm(body);
        var stops = HullSurface.hopStops(body, scale);
        var here = ride.riders().local(body.getUUID());
        int asked = 0;
        for (var stop : ride.hopStops(body).stream().sorted(Comparator.comparingDouble(p -> p.distanceToSqr(here))).toList()) {
            var from = ride.toWorld(stop);
            var away = from.subtract(ride.position()).multiply(1, 0, 1).normalize();
            var rim = ride.position().add(away.scale(HullAfloat.brimToward(ride, from)));
            var edge = new Edge(BlockPos.containing(from), new Vec3(rim.x, from.y, rim.z), away, water);
            var at = hatAt(edge, body);
            if (!calm(level, BlockPos.containing(at)) || !PlacedHatBehavior.waterFits(level, at, form, scale)
                    || hatOver(body, at, form.brim()[1] * scale / 16)) continue;
            if (asked++ >= ASKED) break;
            if (Floor.turnHeight(ride, body, stop, body.yBodyRot - ride.getYRot(), edge.yaw() - ride.getYRot()).isEmpty()
                    || !standsAt(ride, body, stop) && !Hop.reaches(body, ride, stop)) continue;
            var frame = HullAfloat.frame(level, at, scale, edge.yaw() + (float) HullBounds.BOARDING_YAW);
            if (Hop.entry(body, from, frame, stops) != null) return new Launch(stop, edge);
        }
        return null;
    }

    /** {@code body} already stands on the brim place {@code stop} of the hull it rides. */
    static boolean standsAt(PlacedHatEntity ride, YukkuriEntity body, Vec3 stop) {
        return stop.subtract(ride.riders().local(body.getUUID())).multiply(1, 0, 1).lengthSqr() < 1e-3;
    }

    /** The bank edge nearest {@code hat} from which {@code body} could really reach it: a stand it can walk to and either touch the
     *  hat from (mouth or braid, sight free) or stroke its water (the action's own check, facing it). One scan for admission and for
     *  the steps that run from the stand. */
    static Edge bankEdge(YukkuriEntity body, PlacedHatEntity hat) {
        int asked = 0;
        // As far out as this body's stroke reaches: a bigger body stirs a stream that carries from farther than the old fixed four.
        int range = Math.max(4, (int) Math.ceil(Beckon.reach(body)));
        for (var e : edges(body, hat.position(), range, false)) {
            var stand = e.stand(body.getBbWidth());
            if (!bankReach(body, stand, hat)) continue;
            if (asked++ >= ASKED) break;
            if (SurfaceApproach.arrived(body, stand) || SurfaceApproach.canApproach(body, stand)) return e;
        }
        return null;
    }

    /** The bank's actual closing methods: take the hat directly or draw it in with a reachable braid stroke. */
    private static boolean bankReach(YukkuriEntity body, Vec3 stand, PlacedHatEntity hat) {
        float yaw = SurfaceApproach.yaw(stand, hat.position());
        return ContactGeometry.reachesHullFrom(body, stand, yaw, hat, true, true) || new Beckon(hat).checkFrom(body, stand, yaw).ok();
    }

    /** The bank edge nearest the hat a body ashore can walk to (to reach over to it from the bank), or null. */
    static Edge beside(PlacedHatEntity hat, YukkuriEntity body) {
        return kept(body.level(), key(body.level(), "beside", hat.getUUID(), hat.blockPosition(), body.blockPosition(), bodyKey(body)), () -> findBeside(hat, body));
    }

    private static Edge findBeside(PlacedHatEntity hat, YukkuriEntity body) {
        int asked = 0;
        for (var e : edges(body, hat.position(), 4, false)) {
            if (asked++ >= ASKED) break;
            var stand = boardingStand(e, body);
            if (SurfaceApproach.arrived(body, stand) || SurfaceApproach.canApproach(body, stand)) return e;
        }
        return null;
    }

    /** The bank edge nearest the hat whose calm cell in front the hat can be paddled to, not one of {@code tried}, or null (a
     *  landing, ComeAshore). */
    static Edge landing(PlacedHatEntity hat, YukkuriEntity owner, Set<BlockPos> tried, BlockPos toward) {
        var from = floatCell(hat);
        return kept(owner.level(), WatersKeys.landingKey(owner.level().dimension(), hat.getUUID(), hat.hullScale(), owner.getUUID(),
                        from == null ? hat.blockPosition() : from, tried, toward),
                () -> findLanding(hat, owner, tried, toward));
    }

    /** The edges within reach of the hull, the ones nearest {@code toward} (the food she is hungry for, the child she means to fetch)
     *  first, or the nearest to the hull when she has no bank in mind. */
    private static Edge findLanding(PlacedHatEntity hat, YukkuriEntity owner, Set<BlockPos> tried, BlockPos toward) {
        // Land worth the paddle first; a bare islet only when she has no other bank left to try.
        var better = findLanding(hat, owner, tried, toward, true);
        return better != null ? better : findLanding(hat, owner, tried, toward, false);
    }

    private static Edge findLanding(PlacedHatEntity hat, YukkuriEntity owner, Set<BlockPos> tried, BlockPos toward, boolean worthIt) {
        // the near banks first; drifted out on open water with none of them in reach, as far as a route can be planned
        var at = hat.blockPosition();
        double pace = Paddle.pace(owner, hat), cost = Paddle.cost(owner, hat);
        for (int range : new int[]{NEAR_BANKS, RANGE}) {
            var edges = edges(owner, hat.position(), range, false);
            if (range > NEAR_BANKS) edges.removeIf(e -> Math.max(Math.abs(e.stand().getX() - at.getX()), Math.abs(e.stand().getZ() - at.getZ())) <= NEAR_BANKS);
            if (toward != null) edges.sort(Comparator.comparingDouble(e -> e.stand().distSqr(toward)));
            int asked = 0;
            for (var e : edges) {
                if (tried.contains(e.stand())) continue;
                if (worthIt && (bareIslet(owner, e.stand(), toward)
                        || WaterHome.paddleCost(surface(owner.level(), e.water()).subtract(hat.position()).horizontalDistance(), pace, cost)
                                > owner.life().energy())) continue;
                if (asked++ >= ASKED) break;
                if (!route(hat, e.water()).isEmpty()) return e;
            }
        }
        return null;
    }

    /** The bank edge she can walk to with water all the way from it to the hat, the nearest the hat first, or null. */
    static Edge swimEdge(PlacedHatEntity hat, YukkuriEntity body) {
        return kept(body.level(), key(body.level(), "swim", hat.getUUID(), hat.blockPosition(), body.blockPosition(), bodyKey(body)), () -> {
            int asked = 0;
            for (var e : edges(body, hat.position(), RANGE, false)) {
                if (!openWater(body.level(), e.water(), hat.position())) continue;
                if (asked++ >= ASKED) break;
                var stand = boardingStand(e, body);
                if (SurfaceApproach.arrived(body, stand) || SurfaceApproach.canApproach(body, stand)) return e;
            }
            return null;
        });
    }

    /** Water all the way from the {@code entry} cell to {@code at}: a straight swim over land climbs out on it half way. */
    static boolean openWater(Level level, BlockPos entry, Vec3 at) {
        return WatersKeys.clearLine(entry.getX() + .5, entry.getZ() + .5, at.x, at.z,
                (x, z) -> level.getFluidState(new BlockPos(x, entry.getY(), z)).is(FluidTags.WATER));
    }

    /** Dry cells a patch of land needs to be more than an islet. */
    private static final int ISLET = 24;

    /** Dry ground cut off on every side, small and with nothing to eat on it, {@code toward} not on it: a short rest at most, never
     *  the landing to choose while other land is within her paddle. A roof over it does not give her a way off. */
    static boolean bareIslet(YukkuriEntity body, BlockPos stand, @Nullable BlockPos toward) {
        return kept(body.level(), key(body.level(), "islet", stand, toward == null ? stand : toward, toward == null), 200,
                () -> findBareIslet(body, stand, toward));
    }

    private static boolean findBareIslet(YukkuriEntity body, BlockPos stand, @Nullable BlockPos toward) {
        var level = body.level();
        var ground = WatersKeys.enclosed(stand, p -> {
            var next = new ArrayList<BlockPos>(4);
            for (var d : Direction.Plane.HORIZONTAL) for (int dy : new int[]{0, 1, -1}) {
                var q = p.relative(d).above(dy);
                if (body.life().dryStand(q)) { next.add(q); break; }
            }
            return next;
        }, ISLET);
        if (ground == null || toward != null && ground.contains(toward)) return false;
        AABB around = new AABB(stand);
        for (var p : ground) around = around.minmax(new AABB(p));
        return level.getEntitiesOfClass(ItemEntity.class, around.inflate(.5), item -> item.getItem().is(YukkuriEntity.FOOD)).isEmpty();
    }

    /** A dry stand by the edges near {@code body}, under no other hat's brim, that a hop from where it is lands on (world), or null. */
    static Vec3 ashore(YukkuriEntity body) { return ashore(body, body.position()); }

    record Exit(Vec3 brim, Vec3 bank) {}

    private record Held(UUID id, ParentCarry.Hold hold) {}

    record Occupant(UUID id, Vec at, float yaw, double width, List<Held> carried) {
        boolean sameRoom(Occupant other) {
            var shift = at.sub(other.at);
            return id.equals(other.id) && Math.hypot(shift.hlen(), shift.y()) < EXIT_CLEARANCE
                    && Math.abs(Math.toRadians(Math.IEEEremainder(yaw - other.yaw, 360))) * width / 2 < EXIT_CLEARANCE
                    && Math.abs(width - other.width) < EXIT_CLEARANCE && carried.equals(other.carried);
        }
    }

    record ExitPose(UUID hat, Vec origin, double brimRadius, float yawRad, Vec velocity, boolean moored, boolean sails,
                    boolean canJump, double hopReach, double hopHeight, List<Occupant> riders, List<Occupant> blockers,
                    double load, boolean rain) {
        boolean sameBerth(ExitPose other) {
            if (!hat.equals(other.hat) || moored != other.moored || sails != other.sails || canJump != other.canJump
                    || rain != other.rain || Math.abs(load - other.load) >= .01
                    || Math.abs(hopReach - other.hopReach) >= EXIT_CLEARANCE || Math.abs(hopHeight - other.hopHeight) >= EXIT_CLEARANCE)
                return false;
            var shift = origin.sub(other.origin);
            double turn = Math.IEEEremainder(yawRad - other.yawRad, 2 * Math.PI);
            return shift.hlen() < SAME_STAND && Math.abs(shift.y()) < EXIT_CLEARANCE
                    && velocity.sub(other.velocity).hlen() < MOORED && Math.abs(turn) * brimRadius < SAME_STAND
                    && Math.abs(brimRadius - other.brimRadius) < EXIT_CLEARANCE
                    && sameRoom(riders, other.riders) && sameRoom(blockers, other.blockers);
        }

        private static boolean sameRoom(List<Occupant> previous, List<Occupant> current) {
            if (previous.size() != current.size()) return false;
            for (int i = 0; i < previous.size(); i++) if (!previous.get(i).sameRoom(current.get(i))) return false;
            return true;
        }
    }

    record Tilt(float roll, float pitch) {
        boolean sameClearance(Tilt other, double radius) {
            return Math.toRadians(Math.hypot(roll - other.roll, pitch - other.pitch)) * radius < EXIT_CLEARANCE;
        }
    }

    /** {@code KNOWN}: this very take-off was refused with nothing changed since, or lies outside the hop budget, so it is skipped unasked. */
    enum Landing { ACCEPT, NEXT_BANK, NEXT_BRIM, KNOWN }

    /** Log throttle (ticks) for shore refusal lines and max remembered refusals per body. */
    private static final int REFUSED_FOR = 200, REFUSED_KEPT = 128;
    /** A take-off is the same one while both its ends stay within this (blocks): well above the rocking of a hull at rest. */
    private static final double SAME_TAKEOFF = .3;
    record BankCell(int x, int y, int z) {}
    private static BankCell bankCell(Vec3 p) { var b = BlockPos.containing(p); return new BankCell(b.getX(), b.getY(), b.getZ()); }
    /** Condition-keyed refusal with no wall-clock expiry: stays refused until the boat moves closer/away, load, weather, riders,
     *  blockers, jump ability or bank blocks change. {@code brimLocal} is null when a stand is set aside for any brim spot. */
    record RefusedBank(UUID hat, BankCell bank, Vec brimLocal, Vec hatPos, double dist, int bankBlocks, double load, boolean rain,
                       boolean canJump, double hopReach, double hopHeight, List<Occupant> riders, List<Occupant> blockers,
                       boolean tooFar) {
        boolean matches(BankCell target, Vec local, ExitPose pose, int blocks, double liveDist) {
            if (!hat.equals(pose.hat()) || !bank.equals(target) || bankBlocks != blocks
                    || rain != pose.rain() || canJump != pose.canJump()
                    || Math.abs(load - pose.load()) >= .01
                    || Math.abs(hopReach - pose.hopReach()) >= EXIT_CLEARANCE
                    || Math.abs(hopHeight - pose.hopHeight()) >= EXIT_CLEARANCE
                    || !ExitPose.sameRoom(riders, pose.riders())
                    || !ExitPose.sameRoom(blockers, pose.blockers())) return false;
            if (brimLocal != null && brimLocal.sub(local).hlen() >= SAME_STAND) {
                return tooFar && liveDist >= dist - 2 * EXIT_CLEARANCE;
            }
            return tooFar ? liveDist >= dist - 2 * EXIT_CLEARANCE : pose.origin().sub(hatPos).hlen() < SAME_TAKEOFF;
        }
        static boolean anyMatch(List<RefusedBank> list, BankCell bank, Vec local, ExitPose pose, int bankBlocks, double dist) {
            for (var r : list) if (r.matches(bank, local, pose, bankBlocks, dist)) return true;
            return false;
        }
    }
    private static final Map<YukkuriEntity, List<RefusedBank>> REFUSED = new WeakHashMap<>();

    private static boolean refusedBefore(YukkuriEntity body, Vec3 from, Vec3 bank, Vec brimLocal, ExitPose pose, int bankBlocks) {
        double dist = Floor.vec(from).sub(Floor.vec(bank)).hlen();
        var cell = bankCell(bank);
        synchronized (REFUSED) {
            var list = REFUSED.get(body);
            return list != null && RefusedBank.anyMatch(list, cell, brimLocal, pose, bankBlocks, dist);
        }
    }

    /** Record a refusal until boat position/distance, load, weather, riders, blockers, ability or bank blocks change. */
    private static void remember(YukkuriEntity body, Vec3 brim, Vec3 bank, Vec brimLocal, ExitPose pose, int bankBlocks, boolean tooFar) {
        var entry = new RefusedBank(pose.hat(), bankCell(bank), brimLocal, pose.origin(),
                Floor.vec(brim).sub(Floor.vec(bank)).hlen(), bankBlocks, pose.load(), pose.rain(),
                pose.canJump(), pose.hopReach(), pose.hopHeight(), pose.riders(), pose.blockers(), tooFar);
        synchronized (REFUSED) {
            var list = REFUSED.computeIfAbsent(body, b -> new ArrayList<>());
            list.removeIf(r -> r.hat().equals(entry.hat()) && r.bank().equals(entry.bank())
                    && (r.brimLocal() == null || entry.brimLocal() == null || r.brimLocal().sub(entry.brimLocal()).hlen() < SAME_STAND));
            if (list.size() >= REFUSED_KEPT) list.removeFirst();
            list.add(entry);
        }
        GameplayLog.limited(body, "aquatic", "shore.remembered", REFUSED_FOR,
                "hop shore take-off set aside brim={} stand={} too_far={}", GameplayLog.at(brim), GameplayLog.at(bank), tooFar);
    }

    /** An off-hop reports TOO_FAR on the hull-local leg. Its bank handoff can fail independently for each stand and tilt. */
    record BrimStops(Edge edge, List<Vec> remaining) {
        Landing check(Vec local, Feasibility hop) {
            if (hop.reason() == Reason.TOO_FAR) {
                remaining.remove(local);
                return Landing.NEXT_BRIM;
            }
            // A rider blocking this brim take-off fails for every bank stand from this stop; skip to the next stop without dropping it.
            if (hop.reason() == Reason.NO_ROOM) return Landing.NEXT_BRIM;
            return hop.ok() ? Landing.ACCEPT : Landing.NEXT_BANK;
        }
    }

    record ExitSearch(ExitPose berth, Tilt tilt, BrimStops stops, Exit exit, int bank, long tick) {
        static ExitSearch observe(ExitSearch last, ExitPose live, Tilt tilt, long now, ToIntFunction<ExitPose> bankBlocks,
                                  Supplier<BrimStops> brim, Function<BrimStops, Exit> search) {
            // A body that cannot jump has no hop off the brim: return empty without probing stops or bank stands.
            if (!live.canJump()) return last != null && !last.berth.canJump() && last.exit == null ? last
                    : new ExitSearch(live, tilt, null, null, 0, now);
            // A search that found no exit is not repeated for a berth that merely drifts on (a hull being paddled, riders shifting):
            // within one KEEP the same answer stands, so a refusal is not re-derived every tick of a moving hull.
            boolean sameBerth = last != null && (last.berth.sameBerth(live)
                    || last.exit == null && last.berth.canJump() && last.berth.hat().equals(live.hat()) && now - last.tick < KEEP);
            var berth = sameBerth ? last.berth : live;
            boolean sampleBank = !sameBerth || now - last.tick >= KEEP;
            int bank = sampleBank ? bankBlocks.applyAsInt(berth) : last.bank;
            long sampled = sampleBank ? now : last.tick;
            BrimStops stops;
            if (sameBerth && bank == last.bank) {
                if (last.stops == null || last.stops.remaining().isEmpty() || last.tilt.sameClearance(tilt, berth.brimRadius())) {
                    return sampleBank ? new ExitSearch(berth, last.tilt, last.stops, last.exit, bank, sampled) : last;
                }
                stops = new BrimStops(last.stops.edge(), new ArrayList<>(last.stops.remaining()));
            } else {
                stops = brim.get();
            }
            return new ExitSearch(berth, tilt, stops, stops == null ? null : search.apply(stops), bank, sampled);
        }
    }
    /** One observation per live body. Values contain only snapshots and never keep a rider or its hull alive. */
    private static final Map<YukkuriEntity, ExitSearch> EXITS = new WeakHashMap<>();

    /** The local brim spot of {@code hat} and dry stand one hop away for {@code body}, or null: the ring spot nearest
     *  the bank first, then the ones beside it, so a hull whose brim reaches over the bank still has a way off. */
    static Exit brimAshore(PlacedHatEntity hat, YukkuriEntity body) {
        if (body.getVehicle() != hat || !hat.steady()) return null;
        if (!BodyAbility.of(body).canJump()) {
            synchronized (EXITS) { EXITS.remove(body); }
            return null;
        }
        ExitSearch last;
        synchronized (EXITS) { last = EXITS.get(body); }
        var level = body.level();
        var pose = exitPose(hat, body);
        int[] sampledBank = {last == null ? 0 : last.bank()};
        var next = ExitSearch.observe(last, pose, new Tilt(hat.roll(), hat.pitch()), level.getGameTime(),
                p -> sampledBank[0] = bankBlocks(level, p), () -> brimStops(hat, body),
                stops -> timed(body, "brim_ashore", () -> findBrimAshore(hat, body, stops, pose, sampledBank[0])));
        if (next != last) synchronized (EXITS) { EXITS.put(body, next); }
        return next.exit();
    }

    /** The cached choice is a planning read. Launch admission and execution still use the live hull and arc. */
    static Hop shoreHop(PlacedHatEntity hat, YukkuriEntity body) {
        var exit = brimAshore(hat, body);
        if (exit == null) return null;
        var check = Hop.off(hat, exit.brim(), exit.bank()).check(body, new Hop.Search());
        if (check.ok())
            return Hop.off(hat, exit.brim(), exit.bank(), (rider, reason) -> refuseExit(hat, rider, exit, reason, false));
        refuseExit(hat, body, exit, check.reason(), check.detail().contains("TOO_FAR"));
        return null;
    }

    /** Give up this approach when the chosen hop is refused: a geometry refusal is not asked again at this take-off. A different
     *  position, crew, weather, load or bank can still open a way. */
    /** The chosen take-off is held by another body: it is set aside like a refused one, so the next search lands
     *  on another stand (or finds none and the hull is paddled to another landing). */
    static void setAside(PlacedHatEntity hat, YukkuriEntity body, Exit exit) { refuseExit(hat, body, exit, Reason.NO_CONTACT, false); }

    private static void refuseExit(PlacedHatEntity hat, YukkuriEntity body, Exit exit, Reason reason, boolean tooFar) {
        if (body.getVehicle() != hat) return;
        if (reason != Reason.NO_ROOM) {
            var pose = exitPose(hat, body);
            int bank;
            synchronized (EXITS) {
                var last = EXITS.get(body);
                bank = last != null && last.berth().sameBerth(pose) ? last.bank() : bankBlocks(body.level(), pose);
            }
            remember(body, hat.toWorld(exit.brim()), exit.bank(), reason == Reason.NO_CONTACT ? null : Floor.vec(exit.brim()), pose, bank, tooFar);
        }
        synchronized (EXITS) {
            var last = EXITS.get(body);
            if (last != null && last.exit() == exit)
                EXITS.put(body, new ExitSearch(last.berth(), last.tilt(), last.stops(), null, last.bank(), last.tick()));
        }
    }

    private static ExitPose exitPose(PlacedHatEntity hat, YukkuriEntity body) {
        var riders = new ArrayList<Occupant>();
        for (var rider : hat.getPassengers()) {
            var carried = new ArrayList<Held>();
            if (rider instanceof YukkuriEntity carrier) {
                for (var passenger : carrier.getPassengers()) if (passenger instanceof YukkuriEntity child)
                    carried.add(new Held(child.getUUID(), ParentCarry.hold(carrier, child)));
            }
            riders.add(new Occupant(rider.getUUID(), Floor.vec(hat.riders().local(rider.getUUID())).scale(hat.unit()),
                    hat.riders().yaw(rider.getUUID()), rider.getBbWidth(), carried));
        }
        var blockers = body.level().getEntities(body, hat.getBoundingBox().inflate(3),
                entity -> entity.getRootVehicle() != hat && (entity.canBeCollidedWith() || entity instanceof PlacedHatEntity))
                .stream().map(entity -> new Occupant(entity.getUUID(), Floor.vec(entity.position()), entity.getYRot(), entity.getBbWidth(), List.of()))
                .sorted(Comparator.comparing(Occupant::id)).toList();
        var ability = BodyAbility.of(body);
        return new ExitPose(hat.getUUID(), Floor.vec(hat.position()), HullBounds.RADIUS * hat.unit() / HullBounds.UNIT,
                hat.turn(), Floor.vec(hat.getDeltaMovement()), moored(hat), body.childhood().canSail(),
                ability.canJump(), ability.hopReach(), ability.hopHeight(), riders, blockers,
                hat.loadRatio(), AquaticLife.rain(body));
    }

    /** The block states around the brim, the two-cell bank scan and the clearance above its stands. */
    private static int bankBlocks(Level level, ExitPose pose) {
        var at = BlockPos.containing(pose.origin().x(), pose.origin().y(), pose.origin().z());
        int radius = 3 + Mth.ceil(pose.brimRadius());
        int above = 3 + Mth.ceil(pose.hopHeight());
        int result = 1;
        for (var p : BlockPos.betweenClosed(at.offset(-radius, -3, -radius), at.offset(radius, above, radius)))
            result = 31 * result + (level.hasChunkAt(p) ? 1 + Block.getId(level.getBlockState(p)) : 0);
        return result;
    }

    private static BrimStops brimStops(PlacedHatEntity hat, YukkuriEntity body) {
        var edge = edges(body, hat.position(), 4, false).stream().findFirst().orElse(null);
        if (edge == null) return null;
        // Choose one representative per stand at this berth. Rocking preserves the spacing between them.
        var stops = new ArrayList<Vec>();
        var stands = new ArrayList<Vec3>();
        for (var local : hat.hopStops(body).stream()
                .sorted(Comparator.comparingDouble(p -> hat.toWorld(p).distanceToSqr(edge.edge()))).toList()) {
            var from = hat.toWorld(local);
            if (stands.stream().anyMatch(at -> at.distanceToSqr(from) < SAME_STAND * SAME_STAND)) continue;
            stands.add(from);
            stops.add(Floor.vec(local));
        }
        return new BrimStops(edge, stops);
    }

    private static Exit findBrimAshore(PlacedHatEntity hat, YukkuriEntity body, BrimStops stops, ExitPose pose, int bankBlocks) {
        var edge = stops.edge();
        Vec3 nearest = null;
        var search = Hop.Search.admission();
        var anyInBudget = new boolean[1];
        for (var stop : List.copyOf(stops.remaining())) {
            var local = Floor.point(stop);
            var from = hat.toWorld(local);
            var fromSoon = hat.frameAfter(Hop.takeoffTicks() - 1).toWorld(local);
            if (nearest == null) nearest = from;
            var bank = findAshore(body, from, at -> {
                var toVec = Floor.vec(at);
                // One shared reach budget between planning and takeoff (zero slack leaves ArcSolver.REACH_SLACK as launch margin).
                // Banks out across open water are simply not in reach yet, never refused hops.
                if (!ArcSolver.withinBudget(Floor.vec(from), toVec, pose.hopHeight(), pose.hopReach(), 0)
                        && !ArcSolver.withinBudget(Floor.vec(fromSoon), toVec, pose.hopHeight(), pose.hopReach(), 0))
                    return Landing.KNOWN;
                if (refusedBefore(body, from, at, stop, pose, bankBlocks)) return Landing.KNOWN;
                anyInBudget[0] = true;
                var hop = Hop.off(hat, local, at).check(body, search);
                var landing = stops.check(stop, hop);
                if (!hop.ok()) GameplayLog.limited(body, "aquatic", "shore.offhop." + BlockPos.containing(from).asLong() + "." + BlockPos.containing(at).asLong(),
                        REFUSED_FOR, "hop off refused brim={} stand={} reason={} detail={}", GameplayLog.at(from), GameplayLog.at(at), hop.reason(), hop.detail());
                // a geometry refusal stands until boat/load/weather/bank change; a crowded brim (NO_ROOM) is the riders' to change
                if (landing == Landing.NEXT_BANK && hop.reason() != Reason.NO_ROOM)
                    remember(body, from, at, stop, pose, bankBlocks, hop.detail().contains("TOO_FAR"));
                return landing;
            });
            if (bank != null) return new Exit(local, bank);
        }
        if (anyInBudget[0]) {
            int suppressed = GameplayLog.admit(body, "aquatic", "hop.ashore", 200);
            if (suppressed >= 0) GameplayLog.limitedEvent(body, "aquatic", suppressed,
                    "hop ashore unavailable hat={} at={} edge={} brim={} stand={} exit_stops=0 width={} ability={}",
                    hat.getUUID(), GameplayLog.at(hat.position()), GameplayLog.at(edge.edge()), GameplayLog.at(nearest),
                    GameplayLog.at(boardingStand(edge, body)), body.getBbWidth(), BodyAbility.of(body).detail());
        }
        return null;
    }

    /** A dry stand within one hop. An unsailed owner must also be able to collect her hat without swimming after it. */
    static Vec3 ashore(YukkuriEntity body, Vec3 from) {
        return kept(body.level(), key(body.level(), "ashore", body.getUUID(), body.position(), from, body.getBbWidth()), 1,
                () -> timed(body, "ashore", () -> findAshore(body, from)));
    }

    private static <T> T timed(YukkuriEntity body, String operation, Supplier<T> search) {
        long started = System.nanoTime();
        T result = search.get();
        double millis = (System.nanoTime() - started) / 1_000_000.0;
        if (StatusEvents.trace() && millis >= 50) GameplayLog.event(body, "aquatic",
                "landing search operation={} millis={} found={}", operation, millis, result != null);
        return result;
    }

    private static Vec3 findAshore(YukkuriEntity body, Vec3 from) {
        return findAshore(body, from, at -> Hop.reaches(body, from, at) ? Landing.ACCEPT : Landing.NEXT_BANK);
    }

    private static Vec3 findAshore(YukkuriEntity body, Vec3 from, Function<Vec3, Landing> hop) {
        var own = body.getVehicle() instanceof PlacedHatEntity hat && hat.owner() == body ? hat : null;
        int asked = 0;
        for (var e : edges(body, from, 2, false)) {
            var at = Hop.bankStand(e.edge(), e.normal(), from);
            if (asked++ >= ASKED) break;
            String refusal = !Hop.ground(body, at) ? "no_support" : hatOver(body, at, 0) ? "other_hat"
                    : own != null && !body.childhood().canSail() && !bankReach(body, e.stand(body.getBbWidth()), own) ? "reclaim_reach" : null;
            if (refusal == null) {
                var landing = hop.apply(at);
                if (landing == Landing.ACCEPT) return at;
                if (landing == Landing.NEXT_BRIM) return null;
                if (landing == Landing.KNOWN) continue;
                refusal = "hop_arc";
            }
            int suppressed = GameplayLog.admit(body, "aquatic", "shore." + refusal, 200);
            if (suppressed >= 0) GameplayLog.limitedEvent(body, "aquatic", suppressed,
                    "hop shore stand refused reason={} from={} stand={}", refusal, GameplayLog.at(from), GameplayLog.at(at));
        }
        return null;
    }

    /** Some set-down hat other than the one {@code body} rides has its brim over {@code at}, or within {@code margin} of it: a hop
     *  there comes down on that hat, a hat set down there would lie in it. */
    private static boolean hatOver(YukkuriEntity body, Vec3 at, double margin) {
        return !body.level().getEntitiesOfClass(PlacedHatEntity.class, new AABB(at, at).inflate(2 + margin), h -> h != body.getVehicle()
                && h.position().subtract(at).horizontalDistance() < HullAfloat.brimToward(h, at) + margin).isEmpty();
    }

    /** Land around a calm cell (sides that are not calm water) plus two for a roof over it. */
    static int shelter(Level level, BlockPos p) {
        int sides = 0;
        for (var d : Direction.Plane.HORIZONTAL) if (!calm(level, p.relative(d))) sides++;
        return sides + (level.canSeeSky(p.above()) ? 0 : 2);
    }

    /** True when a body seated aboard this floating hat at calm cell {@code p} sits dry under overhanging leaves, a bank or a roof. */
    static boolean shelteredWater(PlacedHatEntity hat, YukkuriEntity body, BlockPos p) {
        var level = hat.level();
        if (!calm(level, p)) return false;
        double seatY = surface(level, p).y + Math.max(0.0, body.getY() - hat.getY());
        double topY = seatY + HeadTop.height(body);
        double half = body.getBbWidth() * 0.5;
        double cx = p.getX() + 0.5, cz = p.getZ() + 0.5;
        return Sky.roofCoversFootprint(level, cx - half, cz - half, cx + half, cz + half, seatY, topY);
    }

    /** Nearest reachable calm water cell under overhead cover (leaves, bank overhang, roof) within {@code range}, or null. */
    static BlockPos rainShelter(PlacedHatEntity hat, YukkuriEntity body, int range) {
        return rainShelter(hat, body, range, p -> true);
    }

    /** Same as {@link #rainShelter(PlacedHatEntity, YukkuriEntity, int)}, skipping berths excluded by {@code allowed}. */
    static BlockPos rainShelter(PlacedHatEntity hat, YukkuriEntity body, int range, Predicate<BlockPos> allowed) {
        var from = floatCell(hat);
        if (from == null) return null;
        boolean skipFrom = body.life().rainOnBody()
                && surface(hat.level(), from).subtract(hat.position()).horizontalDistance() <= ShelterAfloat.ARRIVE_DRY;
        if (!skipFrom && shelteredWater(hat, body, from) && allowed.test(from)) return from;
        var found = new ArrayList<BlockPos>();
        for (var p : BlockPos.betweenClosed(from.offset(-range, 0, -range), from.offset(range, 0, range))) {
            if (skipFrom && p.equals(from) || !shelteredWater(hat, body, p)) continue;
            var imm = p.immutable();
            if (allowed.test(imm)) found.add(imm);
        }
        found.sort(Comparator.comparingDouble(p -> p.distSqr(from)));
        int asked = 0;
        for (var p : found) {
            if (asked++ >= ASKED) break;
            if (!route(hat, p).isEmpty()) return p;
        }
        return null;
    }

    /** Still water a hull lies on through the night: a calm cell whose eight neighbours are all calm too (room for the hull, no current
     *  or falling water beside it). */
    static boolean quiet(Level level, BlockPos p) {
        if (!calm(level, p)) return false;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if ((dx != 0 || dz != 0) && !calm(level, p.offset(dx, 0, dz))) return false;
        return true;
    }

    /** Whether dry land lies within {@code reach} cells of {@code p} at its level: a bank the family sleeps within sight of. */
    private static boolean bankNear(Level level, BlockPos p, int reach) {
        for (int dx = -reach; dx <= reach; dx++) for (int dz = -reach; dz <= reach; dz++) {
            var at = p.offset(dx, 0, dz);
            if (level.hasChunkAt(at) && level.getFluidState(at).isEmpty() && !level.getBlockState(at.below()).isAir()
                    && !level.getFluidState(at.below()).is(FluidTags.WATER)) return true;
        }
        return false;
    }

    /**
     * Where a hull lies for the night: its own cell when that is still water, else the nearest still-water cell within reach
     * that it can be paddled to, one with a bank within four cells first (the shore it came from stays close, a land
     * animal cannot step onto the hull); null when there is none, so she does not lie down on water that moves.
     */
    static BlockPos mooring(PlacedHatEntity hat) {
        var level = hat.level();
        var from = floatCell(hat);
        if (from == null) return null;
        if (quiet(level, from)) return from;
        var found = new ArrayList<BlockPos>();
        for (var p : BlockPos.betweenClosed(from.offset(-RANGE, 0, -RANGE), from.offset(RANGE, 0, RANGE)))
            if (quiet(level, p)) found.add(p.immutable());
        found.sort(Comparator.comparingDouble(p -> (bankNear(level, p, 4) ? 0 : 4096) + p.distSqr(from)));
        int asked = 0;
        for (var p : found) {
            if (asked++ >= ASKED) break;
            if (!route(hat, p).isEmpty()) return p;
        }
        return null;
    }

    /** A calm cell {@code min}..{@code max} blocks from the hat that it can be paddled to, picked at random among the open water
     *  on that ring, or null. */
    static BlockPos wander(PlacedHatEntity hat, int min, int max) {
        return ring(hat, floatCell(hat), min, max);
    }

    /** Water a few blocks off that lies farther from {@code danger} than the hull does, the farthest she can paddle to; null when there is none. */
    static BlockPos away(PlacedHatEntity hat, Vec3 danger, int min, int max) {
        var from = floatCell(hat);
        if (from == null) return null;
        var level = hat.level();
        var open = new ArrayList<BlockPos>();
        for (int r = min; r <= max; r += 2) for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            var p = BlockPos.containing(from.getX() + .5 + Math.cos(a) * r, from.getY(), from.getZ() + .5 + Math.sin(a) * r);
            if (!open.contains(p) && calm(level, p) && surface(level, p).distanceTo(danger) > hat.position().distanceTo(danger) + 1) open.add(p);
        }
        open.sort(Comparator.comparingDouble(p -> -surface(level, p).distanceTo(danger)));
        for (int i = 0; i < Math.min(8, open.size()); i++) if (!route(hat, open.get(i)).isEmpty()) return open.get(i);
        return null;
    }

    /** {@link #wander} on the ring round another hat's cell (the water a convoying hat keeps alongside its parent's), or null. */
    static BlockPos around(PlacedHatEntity hat, PlacedHatEntity anchor, int min, int max) {
        var from = floatCell(hat);
        var centre = cell(anchor);
        return from == null || centre == null || from.getY() != centre.getY() ? null : ring(hat, centre, min, max);
    }

    private static BlockPos ring(PlacedHatEntity hat, BlockPos from, int min, int max) {
        if (from == null) return null;
        var level = hat.level();
        var random = hat.getRandom();
        var open = new ArrayList<BlockPos>();
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8, r = min + random.nextDouble() * (max - min);
            var p = BlockPos.containing(from.getX() + .5 + Math.cos(a) * r, from.getY(), from.getZ() + .5 + Math.sin(a) * r);
            if (!open.contains(p) && calm(level, p) && shelter(level, p) == 0) open.add(p);
        }
        while (!open.isEmpty()) {
            var p = open.remove(random.nextInt(open.size()));
            if (!route(hat, p).isEmpty()) return p;
        }
        return null;
    }

    /** The loose stick nearest {@code body} within {@code range} that it can take from where it stands: lying on dry ground or, for a
     *  body on foot ({@code walk}: one it can walk to now), afloat beside a bank stand within its reach. An owner afloat looks
     *  for sticks on the water with {@link #floatingStick}. */
    /** Open water at the level of the hull's own surface stretching {@code clear} blocks past the outer rim along {@code dir}. */
    static boolean openBeyondRim(PlacedHatEntity hat, Vec3 dir, double clear) {
        var at = hat.position();
        double rim = HullBounds.RADIUS * hat.hullScale() / HullBounds.SCALE;
        for (double reach = rim; reach <= rim + clear + 1e-6; reach += .09) {
            double y = HullAfloat.surface(hat.level(), at.x + dir.x * reach, at.y - 2, at.z + dir.z * reach);
            if (Double.isNaN(y) || Math.abs(y - at.y) > 1) return false;
        }
        return true;
    }

    /** Nearest outward direction whose open water extends {@code clear} blocks beyond the rim (from the brim, straight out; from the
     *  hollow, least turn first). */
    static Vec3 rimWaterDir(YukkuriEntity body, PlacedHatEntity hat, double clear) {
        if ("brim".equals(PlayAboard.place(body, hat))) {
            var away = body.position().subtract(hat.position()).multiply(1, 0, 1);
            return away.lengthSqr() < 1e-8 || !openBeyondRim(hat, away.normalize(), clear) ? null : away.normalize();
        }
        return java.util.stream.IntStream.range(0, 16)
                .mapToObj(k -> new Vec3(Math.cos(k * Math.PI / 8), 0, Math.sin(k * Math.PI / 8)))
                .sorted(Comparator.comparingDouble(dir -> Math.abs(Mth.wrapDegrees((float) (Math.toDegrees(Math.atan2(dir.z, dir.x)) - 90) - body.yBodyRot))))
                .filter(dir -> openBeyondRim(hat, dir, clear)).findFirst().orElse(null);
    }

    static ItemEntity stick(YukkuriEntity body, double range, boolean walk) {
        // The answer rests on where she stands and where the sticks lie, so it is kept as long as the far-shore search is (200 ticks):
        // an afloat stick no bank stand reaches is refused once per stand she takes, not on every refresh of a cache that cannot change.
        UUID id = kept(body.level(), key(body.level(), "stick", body.blockPosition(), bodyKey(body), range, walk), 200, () -> {
            var found = findStick(body, range, walk);
            return found == null ? null : found.getUUID();
        });
        return id != null && body.level() instanceof ServerLevel server && server.getEntity(id) instanceof ItemEntity item && item.isAlive()
                && !item.getItem().isEmpty() ? item : null;
    }

    private static ItemEntity findStick(YukkuriEntity body, double range, boolean walk) {
        var search = new AABB(body.blockPosition()).inflate(range);
        // Observe one extra search-width outside the pickup box, without admitting those sticks as candidates.
        var sticks = body.level().getEntitiesOfClass(ItemEntity.class, search.inflate(range), item -> {
            if (!item.isAlive() || !item.getItem().is(Items.STICK)) return false;
            String reason = !search.intersects(item.getBoundingBox()) ? "out_of_range" : item.isInWater() && !walk ? "wet" : null;
            if (reason == null) return true;
            rejectStick(body, item, reason, null, range, walk);
            return false;
        });
        sticks.sort(Comparator.comparingDouble(body::distanceToSqr));
        for (int i = 0; i < sticks.size() && i < 3; i++) {
            var stick = sticks.get(i);
            boolean afloat = stick.isInWater();
            var at = afloat ? SurfaceApproach.beside(body, stick, body.getBbWidth() / 2 + .2, 1.2) : SurfaceApproach.floor(body, stick.position());
            if (at != null && (!walk || SurfaceApproach.canApproach(body, at))) return stick;
            rejectStick(body, stick, at == null ? "no_dry_floor" : "unreachable", at, range, walk);
        }
        return null;
    }

    private static void rejectStick(YukkuriEntity body, ItemEntity stick, String reason, Vec3 floor, double range, boolean walk) {
        int suppressed = GameplayLog.admit(body, "aquatic", "stick_" + reason + "_" + stick.getId(), 200);
        if (suppressed >= 0) GameplayLog.limitedEvent(body, "aquatic", suppressed,
                "stick rejected id={} uuid={} at={} reason={} floor={} range={} walk={} pickupDelayed={}", stick.getId(), stick.getUUID(),
                GameplayLog.at(stick.position()), reason, GameplayLog.at(floor), range, walk, stick.hasPickUpDelay());
    }

    /**
     * Food to fetch from the hat (AQUATIC 补给: 先寻找可达漂浮食物和岸缘食源): an item {@code body} would eat, afloat in calm water or
     * lying at the edge of it, within {@code range} of the hat, whose water the hat can be paddled to; nearest first, or null.
     */
    static ItemEntity food(PlacedHatEntity hat, YukkuriEntity body, int range) {
        return loose(hat, "food", body.getUUID(), range, item -> item.getItem().is(YukkuriEntity.FOOD) && body.life().acceptsFood(item.getItem()));
    }

    /** A stick afloat in calm water or lying at the edge of it within {@code range} of the hat, whose water the hat can be paddled to:
     *  what an owner with no stick (never had one, or lost it) goes for. Nearest first, or null. */
    static ItemEntity floatingStick(PlacedHatEntity hat, int range) {
        return loose(hat, "stick", hat.getUUID(), range, item -> item.getItem().is(Items.STICK));
    }

    private static ItemEntity loose(PlacedHatEntity hat, String what, Object who, int range, Predicate<ItemEntity> wanted) {
        var level = hat.level();
        // the item she chose stays her target while it still exists in sight, even bobbing under the surface or drifting off its cell
        var chosenKey = WatersKeys.looseChosenKey(level.dimension(), what, hat.getUUID(), who);
        UUID chosen;
        synchronized (CACHE) { var k = CACHE.get(chosenKey); chosen = k == null ? null : (UUID) k.value(); }
        if (chosen != null && level instanceof ServerLevel server && server.getEntity(chosen) instanceof ItemEntity item && item.isAlive()
                && !item.getItem().isEmpty() && wanted.test(item) && hat.getBoundingBox().inflate(range, 3, range).intersects(item.getBoundingBox())) return item;
        var from = floatCell(hat);
        UUID id = kept(level, WatersKeys.looseKey(level.dimension(), what, hat.getUUID(), hat.hullScale(), who, from == null ? hat.blockPosition() : from, range), () -> {
            var found = findLoose(hat, range, wanted);
            return found == null ? null : found.getUUID();
        });
        synchronized (CACHE) { if (id == null) CACHE.remove(chosenKey); else CACHE.put(chosenKey, new Kept(level.getGameTime(), id)); }
        return id != null && level instanceof ServerLevel server && server.getEntity(id) instanceof ItemEntity item && item.isAlive()
                && !item.getItem().isEmpty() ? item : null;
    }

    private static ItemEntity findLoose(PlacedHatEntity hat, int range, Predicate<ItemEntity> wanted) {
        var level = hat.level();
        var from = floatCell(hat);
        var items = level.getEntitiesOfClass(ItemEntity.class, hat.getBoundingBox().inflate(range, 3, range),
                item -> item.isAlive() && !item.hasPickUpDelay() && wanted.test(item));
        items.sort(Comparator.comparingDouble(hat::distanceToSqr));
        int asked = 0;
        for (var item : items) {
            var water = foodCell(level, item);
            if (water == null) continue;
            if (asked++ >= ASKED) break;
            if (water.equals(from) || !route(hat, water).isEmpty()) return item;
        }
        return null;
    }

    /** The calm water surface cell directly at {@code plant}, or beside a floating lily pad; null when none is calm loaded water. */
    static BlockPos surfaceCell(Level level, BlockPos plant) {
        if (!level.hasChunkAt(plant)) return null;
        if (level.getBlockState(plant).is(Blocks.LILY_PAD)) {
            var under = plant.below();
            for (var d : Direction.Plane.HORIZONTAL) {
                var beside = under.relative(d);
                if (calm(level, beside)) return beside;
            }
            return null;
        }
        int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, plant.getX(), plant.getZ());
        var cell = new BlockPos(plant.getX(), top - 1, plant.getZ());
        return cell.equals(plant) && calm(level, cell) ? cell : null;
    }

    /** Horizontal reach (blocks) from the hat centre within which a body aboard bites a surface water plant without paddling. */
    static final double GRAZE_REACH = 1.4;

    static boolean inGrazeReach(PlacedHatEntity hat, BlockPos plant) {
        var plantSpot = new Vec3(plant.getX() + .5, hat.getY(), plant.getZ() + .5);
        return plantSpot.subtract(hat.position()).horizontalDistance() <= GRAZE_REACH;
    }

    /**
     * Nearest calm, surface-reachable water plant matching {@code body}'s diet within {@code range} of {@code hat}, so an owner
     * aboard can graze straight from the hull instead of starving when landing keeps failing. When she cannot paddle, only plants
     * already inside {@link #inGrazeReach} are offered so she never starts a paddle she will refuse.
     */
    static BlockPos waterPlant(PlacedHatEntity hat, YukkuriEntity body, int range) {
        var diet = body.profile().diet();
        if (!diet.picks() || !body.life().seeksFood(diet.sample())) return null;
        var level = hat.level();
        var from = floatCell(hat);
        var centre = hat.blockPosition();
        boolean canRow = Paddle.canRow(body, hat).ok();
        return kept(level, WatersKeys.key(level.dimension(), "water_plant", hat.getUUID(), hat.hullScale(), body.getUUID(), from == null ? centre : from, range, canRow), () -> {
            var found = new ArrayList<BlockPos>();
            for (int dx = -range; dx <= range; dx++) for (int dz = -range; dz <= range; dz++) {
                int x = centre.getX() + dx, z = centre.getZ() + dz;
                if (!level.hasChunkAt(x, z)) continue;
                diet.column(level, x, z, level.getSeaLevel(), plant -> {
                    var surf = from == null ? null : surfaceCell(level, plant);
                    if (surf != null && surf.getY() == from.getY() && diet.mouthReaches(level, plant))
                        found.add(plant);
                });
            }
            found.sort(Comparator.comparingDouble(p -> p.distSqr(centre)));
            int asked = 0;
            for (var p : found) {
                if (asked++ >= ASKED) break;
                var surf = surfaceCell(level, p);
                if (surf != null && (inGrazeReach(hat, p) || canRow && (surf.equals(from) || !route(hat, surf).isEmpty()))) return p;
            }
            return null;
        });
    }

    /** The calm cell a food item floats in, or one beside the dry stand it lies on; null when it is nowhere near calm water. */
    static BlockPos foodCell(Level level, ItemEntity item) {
        var p = item.blockPosition();
        if (calm(level, p)) return p;
        if (calm(level, p.below())) return p.below();
        for (var d : Direction.Plane.HORIZONTAL) {
            var q = p.relative(d);
            if (calm(level, q)) return q;
            if (calm(level, q.below())) return q.below();
        }
        return null;
    }

    /** The hull's collision box clears the bank while its brim reaches over the edge. */
    static Vec3 hatAt(Edge edge, YukkuriEntity owner) {
        return edge.onWater(HullBounds.RADIUS * HatScale.of(owner) / HullBounds.SCALE + .05);
    }

    static Vec3 boardingStand(Edge edge, YukkuriEntity body) {
        return edge.edge().subtract(edge.normal().scale(body.getBbWidth() / 2 + .025));
    }

    /** Whether the water in front of {@code edge} is deep enough to carry a hull of {@code body}'s size (never set one down where it
     *  would rest on the floor and become its item). */
    static boolean floats(Edge edge, YukkuriEntity body) {
        return HullAfloat.floats(body.level(), hatAt(edge, body), HatScale.of(body));
    }

    /** {@code [aquatic] route} once a leg is planned (limited) or refused. */
    static void log(PlacedHatEntity hat, YukkuriEntity owner, BlockPos goal, List<Vec3> route, String purpose) {
        var from = hat.blockPosition();
        if (route.isEmpty()) GameplayLog.limited(owner, "aquatic", "route.none." + purpose, 200, "route none purpose={} from={} to={} reason=no_calm_water_path",
                purpose, from, goal == null ? "none" : goal);
        else {
            int suppressed = GameplayLog.admit(owner, "aquatic", "route." + purpose, 100);
            if (suppressed >= 0) GameplayLog.limitedEvent(owner, "aquatic", suppressed,
                    "route purpose={} from={} to={} cells={} leg={}", purpose, from, goal, route.size(), leg(hat, route));
        }
    }
}
