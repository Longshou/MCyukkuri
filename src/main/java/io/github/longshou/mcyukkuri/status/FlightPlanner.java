package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.motor.geom.FlightCourse;
import io.github.longshou.mcyukkuri.predator.PreyEyes;
import io.github.longshou.mcyukkuri.settlement.DenBarrier;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.motor.geom.FlightCourse.Direction;
import java.util.ArrayList;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.util.GoalUtils;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.ai.util.RandomPos;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Selects and holds a dry route that keeps clear of the pursuer. */
public final class FlightPlanner {
    private static final int[] FAN = {0, 25, -25, 50, -50, 80, -80, 100, -100};
    /** Wider fan for clearing a fixed smell source inside a walled pen without stepping through the source itself. */
    private static final int[] CLEAR_FAN = {0, 25, -25, 50, -50, 80, -80, 100, -100, 130, -130};
    private static final double[] STRIDES = {1, .6, .3};
    private static final double CLEARANCE = 3.8;
    private final YukkuriEntity body;
    private final FailedRetreat<Vec3> failed = new FailedRetreat<>();
    private float failedWidth, failedHeight;
    private LivingEntity source;
    private Direction heading;
    private long plannedAt = Long.MIN_VALUE / 2;
    private Path route;
    private Vec3 checkedDanger, shielded;
    private LivingEntity shieldedFrom;
    /** A body the flight keeps clear of where it is now (the young a parent drew the danger off), instead of a fixed spot. */
    private Entity shieldedBody;

    FlightPlanner(YukkuriEntity body) { this.body = body; }

    private Direction away(Vec3 danger) {
        return FlightCourse.awayUnit(body.getX(), body.getZ(), danger.x, danger.z, Math.toRadians(body.getYRot()));
    }

    private Path routeTo(Vec3 stand, Vec3 danger) {
        if (stand == null || FlightCourse.passesNearThreat(body.getX(), body.getZ(), stand.x, stand.z, danger.x, danger.z, CLEARANCE))
            return null;
        var path = body.getNavigation().createPath(BlockPos.containing(stand), 0);
        if (path == null || !path.canReach()) return null;
        return safeOrDirect(path, danger);
    }

    private Path safeOrDirect(Path path, Vec3 danger) {
        if (safeRoute(path, danger)) return path;
        // In its starting cell the runner can already be farther from danger than the node centre.
        if (path.getNextNodeIndex() != 0 || path.getNodeCount() < 2 || !path.getNodePos(0).equals(body.blockPosition())
                || !SurfaceApproach.clearLastStep(body, path.getEntityPosAtNode(body, 1))) return null;
        var direct = path.copy();
        direct.advance();
        return safeRoute(direct, danger) ? direct : null;
    }

    private boolean safeRoute(Path path, Vec3 danger) {
        return clearsThreat(path, danger) && SurfaceApproach.safeRetreatPath(body, path, null);
    }

    boolean clearsThreat(Path path, Vec3 danger) {
        var from = body.position();
        double clearance = FlightCourse.corridorClearance(Math.hypot(from.x - danger.x, from.z - danger.z), CLEARANCE);
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            var next = path.getEntityPosAtNode(body, i);
            if (FlightCourse.segmentDistance(from.x, from.z, next.x, next.z, danger.x, danger.z) < clearance) return false;
            from = next;
        }
        return true;
    }

    private Path fan(Vec3 danger, double reach, Direction direction, BlockPos stalled, Vec3 home) {
        return fan(danger, reach, direction, stalled, home, FAN, 0);
    }

    private Path fan(Vec3 danger, double reach, Direction direction, BlockPos stalled, Vec3 home, int[] angles, double minClear) {
        Path best = null;
        double score = Double.NEGATIVE_INFINITY;
        double minClearSq = minClear * minClear;
        for (int angle : angles) {
            var ray = direction.rotate(angle);
            for (double stride : STRIDES) {
                double distance = reach * stride;
                var near = body.position().add(ray.x() * distance, 0, ray.z() * distance);
                var stand = SurfaceApproach.retreatFloor(body, near);
                if (stand == null || BlockPos.containing(stand).equals(stalled)) continue;
                if (minClear > 0 && horizontalSq(stand, danger) < minClearSq) continue;
                double candidate = FlightCourse.scoreCandidate(body.getX(), body.getZ(), stand.x, stand.z,
                        danger.x, danger.z, direction);
                if (candidate <= score) continue;
                var path = routeTo(stand, danger);
                if (path != null && (minClear <= 0 || Vec3.atBottomCenterOf(path.getTarget()).distanceToSqr(danger) >= minClearSq)
                        && (home == null || !FlightCourse.passesNearThreat(body.getX(), body.getZ(),
                        stand.x, stand.z, home.x, home.z, CLEARANCE) && clearsThreat(path, home))) {
                    best = path; score = candidate;
                }
            }
        }
        return best;
    }

    public Vec3 destination(Vec3 danger, double reach) {
        var path = retreatRoute(danger, reach);
        return path == null ? null : Vec3.atBottomCenterOf(path.getTarget());
    }

    public Path retreatRoute(Vec3 danger, double reach) {
        return fan(danger, reach, away(danger), null, null);
    }

    /** A dry retreat route that keeps clear of {@code danger} and ends at least {@code clear} blocks away from it,
     *  so a short dead-end against a nearby wall does not outscore a longer open exit along the enclosure. */
    public Path retreatClear(Vec3 danger, double clear, double reach) {
        return fan(danger, reach, away(danger), null, null, CLEAR_FAN, clear);
    }

    /** Cells of cover (vegetation high enough to hide the body's own size: {@link PreyEyes#hides}) the body tries for a hiding place. */
    private static final int COVER_TRIES = 8;
    /** The depth beyond which more cover is no better: a hunter at the edge of the clump is then about at the range it still makes out a still body in cover from. */
    private static final int COVER_DEPTH = 6;
    /** Cover this deep is good enough; past it the nearer cell wins. */
    private static final int PREFERRED_DEPTH = 3;
    /** A hiding place puts at least this much more ground (blocks) between the body and the danger than it has now: a cell a step
     *  deeper into the clump she already lies in is no new refuge. */
    private static final double COVER_GAIN = 3;

    /**
     * The nearest cell of hiding cover within {@code reach} blocks that lies at least {@link #COVER_GAIN} farther from {@code danger} than the body stands and that
     * the body can walk to without passing the danger; the more fully the cell hides this body's height the better, then the deeper into a clump
     * it lies (up to {@link #PREFERRED_DEPTH} cells from the bare ground on every side), so a child set down beside her is hidden too and a hunter at the clump's edge is far from them. Null when there is none (the caller runs away in the open instead). A berry bush is cover
     * but stings whoever walks into it, so it is never chosen.
     */
    public Vec3 coverStand(Vec3 danger, double reach) {
        var origin = body.blockPosition();
        int span = (int) Math.ceil(reach);
        double least = Math.pow(Math.sqrt(horizontalSq(body.position(), danger)) + COVER_GAIN, 2);
        var found = new ArrayList<BlockPos>();
        for (int dx = -span; dx <= span; dx++)
            for (int dz = -span; dz <= span; dz++) {
                if (dx * dx + dz * dz > reach * reach) continue;
                for (int dy = -2; dy <= 2; dy++) {
                    var pos = origin.offset(dx, dy, dz);
                    if (!hidesCell(pos) || horizontalSq(Vec3.atBottomCenterOf(pos), danger) < least) continue;
                    found.add(pos);
                }
            }
        // The deepest cover the body's own height allows comes first, then depth up to a few cells: a deep clump far off must
        // not beat good cover near by while she carries the young.
        found.sort(Comparator.<BlockPos>comparingDouble(pos -> -PreyEyes.concealment(body.level().getBlockState(pos), body.getBbHeight()))
                .thenComparingInt(pos -> -Math.min(depth(pos), PREFERRED_DEPTH)).thenComparingDouble(pos -> pos.distSqr(origin)));
        for (var pos : found.stream().limit(COVER_TRIES).toList()) {
            var stand = Vec3.atBottomCenterOf(pos);
            if (routeTo(stand, danger) != null) return stand;
        }
        return null;
    }

    private boolean hidesCell(BlockPos pos) {
        var level = body.level();
        var state = level.getBlockState(pos);
        if (!PreyEyes.hides(state, body) || state.is(Blocks.SWEET_BERRY_BUSH)) return false;
        if (state.hasProperty(DoublePlantBlock.HALF) && state.getValue(DoublePlantBlock.HALF) != DoubleBlockHalf.LOWER) return false;
        return !level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty();
    }

    /** How far into a clump this cell lies: the fewest cover cells in a straight line to a bare cell over the four compass sides, at most {@link #COVER_DEPTH}. */
    private int depth(BlockPos pos) {
        int least = COVER_DEPTH;
        for (int[] side : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int run = 0;
            while (run < least && hidesCell(pos.offset(side[0] * (run + 1), 0, side[1] * (run + 1)))) run++;
            least = Math.min(least, run);
        }
        return least;
    }

    private static double horizontalSq(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    /**
     * A route to the body's own nest (a sealed den's doorway, else its home stand) when that is within {@code reach} blocks, no
     * closer than {@code minimum} and the way there keeps clear of {@code danger}; null otherwise (no nest, too far or too near, or
     * the danger stands in the way), when the caller keeps its ordinary short bolt.
     */
    public Path nestRoute(Vec3 danger, double reach, double minimum) {
        var stand = refugeStand(true);
        if (stand == null) return null;
        double distance = Math.hypot(stand.x - body.getX(), stand.z - body.getZ());
        if (distance < minimum || distance > reach
                || FlightCourse.passesNearThreat(body.getX(), body.getZ(), stand.x, stand.z, danger.x, danger.z, CLEARANCE)) return null;
        // A nest cell is no walk node: the route may end beside it, which is as near as the walk needs.
        var path = body.getNavigation().createPath(BlockPos.containing(stand), 1);
        if (path == null || path.getNodeCount() < 2 || Vec3.atBottomCenterOf(path.getNodePos(path.getNodeCount() - 1)).distanceTo(stand) > 1.6)
            return null;
        return safeOrDirect(path, danger);
    }

    public void retreatToward(Vec3 danger, Vec3 anchor) {
        double distance = body.position().distanceTo(anchor);
        if (distance < 1.5) return;
        if (holdsFailure(null, danger, anchor)) return;
        failed.clear();
        source = null;
        plannedAt = body.level().getGameTime();
        var direction = FlightCourse.awayUnit(anchor.x, anchor.z, body.getX(), body.getZ(), Math.toRadians(body.getYRot()));
        var path = fan(danger, Math.min(9, distance), direction, null, null);
        if (path == null || !SurfaceApproach.startRetreat(body, path, 1)) { noExit(danger, anchor); return; }
        route = body.getNavigation().getPath();
    }

    private Path refuge(LivingEntity danger) {
        if (shieldsHomeFrom(danger)) return null;
        var parent = ParentCarry.flightEscort(body, danger);
        if (parent != null) {
            var path = routeTo(parent.position(), danger.position());
            if (path != null) return path;
        }
        var keeper = keeper(danger);
        if (keeper != null) {
            var path = routeTo(keeper.position(), danger.position());
            if (path != null) return path;
        }
        return routeTo(refugeStand(), danger.position());
    }

    private LivingEntity keeper(LivingEntity danger) {
        var owner = body.pet().owner();
        return owner != null && ((ServerLevel) body.level()).getEntity(owner) instanceof LivingEntity keeper
                && keeper.isAlive() && !keeper.isSpectator() && keeper.distanceToSqr(body) <= 256 && keeper.distanceToSqr(danger) > 36
                && SocialDisposition.ownerDread(body, owner) < OwnerFear.REFUGE_DREAD
                ? keeper : null;
    }

    private Vec3 refugeStand() { return refugeStand(false); }

    private Vec3 refugeStand(boolean approach) {
        var shelter = body.habitat().shelter();
        if (shelter != null && !shelter.contains(body.blockPosition()) && DenBarrier.sealed(shelter))
            return Vec3.atBottomCenterOf(shelter.entrance().relative(shelter.facing()));
        var home = body.life().homeStand();
        if (home == null) return null;
        // A nest bed cell has no vanilla walk node; a carrier fleeing home routes to its supported doorway stand.
        return approach || body.family().carry().carrying() ? body.life().homeApproach(home) : Vec3.atBottomCenterOf(home);
    }

    boolean hasExit(LivingEntity danger) {
        if (body.getNavigation() instanceof YukkuriGroundNavigation ground && !ground.canPlanApproach()) {
            var landing = SurfaceApproach.landingStand(body);
            if (landing == null) return false;
            var away = away(danger.position());
            for (int angle : FAN) {
                var ray = away.rotate(angle);
                var step = SurfaceApproach.retreatFloor(body, landing.add(ray.x(), 0, ray.z()));
                if (step != null && !FlightCourse.passesNearThreat(landing.x, landing.z, step.x, step.z,
                        danger.getX(), danger.getZ(), CLEARANCE) && SurfaceApproach.clearLastStep(body, landing, step)
                        && SurfaceApproach.safeRetreatStep(body, landing, step)) return true;
            }
            return false;
        }
        return refuge(danger) != null || destination(danger.position(), 5) != null;
    }

    /** The body draws {@code danger} away from {@code den} (its den's mouth, or the spot of the young it drew the danger off): its flight does not pass there. */
    public void shield(LivingEntity danger, Vec3 den) {
        shieldedFrom = danger;
        shielded = den;
        shieldedBody = null;
        source = null; // Discard a cached route home as soon as the parent chooses the decoy.
    }

    /** The body draws {@code danger} away from {@code young}: its flight keeps clear of where the young is at each plan (it may move). */
    public void shield(LivingEntity danger, Entity young) {
        shield(danger, young.position());
        shieldedBody = young;
    }

    public boolean shieldsHomeFrom(LivingEntity danger) { return danger != null && danger == shieldedFrom; }

    public void lead(LivingEntity danger, Vec3 den) { run(danger, den); }

    public boolean flee(LivingEntity danger) {
        run(danger, null);
        return route != null && !route.isDone() && body.getNavigation().getPath() == route;
    }

    public void fleeWithoutSource() {
        var navigation = body.getNavigation();
        if (!navigation.isDone()) return;
        if (holdsFailure(null, null, null)) return;
        if (navigation instanceof YukkuriGroundNavigation ground && !ground.canPlanApproach()) return;
        failed.clear();
        source = null;
        plannedAt = body.level().getGameTime();
        // Vanilla's ten random stand candidates, with the actual escape route tested for each.
        boolean restricted = GoalUtils.mobRestricted(body, 6);
        for (int i = 0; i < 10; i++) {
            var offset = RandomPos.generateRandomDirection(body.getRandom(), 6, 3);
            var stand = LandRandomPos.generateRandomPosTowardDirection(body, 6, restricted, offset);
            if (stand == null || stand.equals(body.blockPosition()) || GoalUtils.hasMalus(body, stand)) continue;
            var path = navigation.createPath(stand, 0);
            if (path != null && path.canReach() && SurfaceApproach.startRetreat(body, path, 1.2)) {
                route = navigation.getPath();
                return;
            }
        }
        // Ten random stands can all miss in a tight yard; sweep the compass, away from a burning block when one is close.
        var hot = hotSpot();
        var origin = hot != null ? hot : body.position().add(body.getRandom().nextDouble() - .5, 0, body.getRandom().nextDouble() - .5);
        var heading = away(origin);
        for (double stride : STRIDES) {
            for (int angle = 0; angle < 360; angle += 45) {
                var ray = heading.rotate(angle);
                var stand = SurfaceApproach.retreatFloor(body, body.position().add(ray.x() * 6 * stride, 0, ray.z() * 6 * stride));
                if (stand == null || BlockPos.containing(stand).equals(body.blockPosition())
                        || hot != null && FlightCourse.passesNearThreat(body.getX(), body.getZ(), stand.x, stand.z, hot.x, hot.z, 1.5)) continue;
                var path = navigation.createPath(BlockPos.containing(stand), 0);
                if (path != null && path.canReach() && SurfaceApproach.startRetreat(body, path, 1.2)) {
                    route = navigation.getPath();
                    return;
                }
            }
        }
        noExit(null, null);
    }

    /** The nearest fire or lava cell within three blocks, which a burnt body runs away from. */
    private Vec3 hotSpot() {
        Vec3 nearest = null;
        double best = Double.MAX_VALUE;
        for (var pos : BlockPos.betweenClosed(body.blockPosition().offset(-3, -1, -3), body.blockPosition().offset(3, 2, 3))) {
            var state = body.level().getBlockState(pos);
            if (!(state.getBlock() instanceof BaseFireBlock) && !state.getFluidState().is(FluidTags.LAVA)) continue;
            var centre = Vec3.atCenterOf(pos);
            double distance = centre.distanceToSqr(body.position());
            if (distance < best) { best = distance; nearest = centre; }
        }
        return nearest;
    }

    public boolean cornered(LivingEntity danger) {
        if (!sameFailedConditions(danger)) return false;
        return danger == null ? failed.cornered(null, body.position(), null)
                : danger.isAlive() && danger.level() == body.level() && body.distanceToSqr(danger) <= 576
                    && failed.cornered(danger.getUUID(), body.position(), danger.position());
    }

    boolean fleeBlocked(LivingEntity danger) {
        return holdsFailure(danger, danger.position(), null);
    }

    private boolean holdsFailure(LivingEntity threat, Vec3 danger, Vec3 destination) {
        return sameFailedConditions(threat) && failed.holds(threat == null ? null : threat.getUUID(), body.position(), danger, destination);
    }

    private boolean sameFailedConditions(LivingEntity threat) {
        if (failed.feet() == null || body.getBbWidth() != failedWidth || body.getBbHeight() != failedHeight) return false;
        var keeper = threat == null ? null : keeper(threat);
        return failed.stillApplies(body.level().getGameTime(), keeper == null ? null : keeper.getUUID(), threat == null ? null : refugeStand());
    }

    /** Vanilla notifies even idle navigations when a block's collision changes, including opening a door. */
    public void collisionChanged(BlockPos pos) {
        var feet = failed.feet();
        if (feet != null && pos.closerToCenterThan(feet, TravelRange.PATH_RANGE)) failed.clear();
    }

    public void forgetRoute() {
        // A panic/goal handoff can still be the same pursuer. Anonymous panics and evictions end with their goal.
        if (failed.cornered(null, body.position(), null)) failed.clear();
        source = null;
        route = null;
        plannedAt = Long.MIN_VALUE / 2;
    }

    void threatLost() { failed.clear(); }

    private void noExit(Vec3 danger, Vec3 destination) {
        failedWidth = body.getBbWidth();
        failedHeight = body.getBbHeight();
        var keeper = source == null ? null : keeper(source);
        failed.remember(source == null ? null : source.getUUID(), body.position(), danger, destination,
                body.level().getGameTime(), keeper == null ? null : keeper.getUUID(), source == null ? null : refugeStand(),
                source == null && danger == null && destination == null ? FailedRetreat.SOURCELESS_RETRY_TICKS : FailedRetreat.RETRY_TICKS);
        route = null;
        SurfaceApproach.halt(body);
        GameplayLog.limited(body, "threat", "flight.cornered", 100, "flight cornered danger={}", source == null ? null : source.getUUID());
    }

    private void run(LivingEntity danger, Vec3 den) {
        long now = body.level().getGameTime();
        var dangerAt = danger.position();
        var navigation = body.getNavigation();
        if (danger != shieldedFrom) { shieldedFrom = null; shielded = null; shieldedBody = null; }
        else if (shieldedBody != null && shieldedBody.isAlive() && shieldedBody.level() == body.level()) shielded = shieldedBody.position();
        if (holdsFailure(danger, dangerAt, den)) return;
        boolean changed = source != danger;
        var away = away(den == null ? dangerAt : dangerAt.lerp(den, .5));
        if (!changed && now - plannedAt < 40 && route != null && !navigation.isDone() && route == navigation.getPath()) {
            // A young it keeps clear of may have moved onto the route: that alone makes it plan again.
            boolean youngClear = shieldedBody == null || clearsThreat(route, shielded);
            if (youngClear && dangerAt.distanceToSqr(checkedDanger) < .25) return;
            if (youngClear && !FlightCourse.shouldReplan(now - plannedAt, false, false, heading, away) && clearsThreat(route, dangerAt)) {
                checkedDanger = dangerAt;
                return;
            }
        }
        // Knockback can leave a grounded runner airborne between deciding to flee and starting the goal.
        if (navigation instanceof YukkuriGroundNavigation ground && !ground.canPlanApproach()) return;
        failed.clear();
        if (changed || heading.dot(away) < .25) heading = away;
        var stalled = !changed && route != null && navigation.isStuck() ? route.getTarget() : null;
        source = danger;
        checkedDanger = dangerAt;
        plannedAt = now;
        route = den == null ? refuge(danger) : null;
        if (route == null || route.getTarget().equals(stalled)) route = fan(dangerAt, 9, heading, stalled, shielded);
        if (route == null && heading.dot(away) < .99) route = fan(dangerAt, 9, away, stalled, shielded);
        if (route == null || !SurfaceApproach.startRetreat(body, route, body.newbornStage() ? .8 : 1.2)) { noExit(dangerAt, den); return; }
        var end = Vec3.atBottomCenterOf(route.getTarget());
        heading = FlightCourse.awayUnit(end.x, end.z, body.getX(), body.getZ(), Math.toRadians(body.getYRot()));
        route = navigation.getPath();
        GameplayLog.limited(body, "threat", "flight.away", 100, "flight away stand={} danger={} distance={}", () -> new Object[]{
                    BlockPos.containing(end), danger.getUUID(), Math.round(danger.distanceTo(body))});
    }
}
