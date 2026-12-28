package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.motor.geom.FlightCourse;
import io.github.longshou.mcyukkuri.perception.DangerMath;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence.Fix;
import io.github.longshou.mcyukkuri.predator.PreyEyes;
import io.github.longshou.mcyukkuri.settlement.DenBarrier;
import io.github.longshou.mcyukkuri.settlement.HomeGround;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.motor.geom.FlightCourse.Direction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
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
    private static final double CLEARANCE = 3.8;
    private final YukkuriEntity body;
    private final FailedRetreat<Vec3> failed = new FailedRetreat<>();
    private float failedWidth, failedHeight;
    private UUID source;
    private Direction heading;
    private long plannedAt = Long.MIN_VALUE / 2;
    private Path route;
    private Vec3 checkedDanger, shielded;
    private UUID shieldedFrom;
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
        return fan(danger, reach, direction, stalled, home, FlightCourse.FAN, 0);
    }

    private Path fan(Vec3 danger, double reach, Direction direction, BlockPos stalled, Vec3 home, int[] angles, double minClear) {
        return FlightCourse.pickFan(body.getX(), body.getZ(), danger.x, danger.y, danger.z, reach, direction, angles, minClear,
                (nearX, nearZ) -> {
                    var stand = SurfaceApproach.retreatFloor(body, new Vec3(nearX, body.getY(), nearZ));
                    if (stand == null || BlockPos.containing(stand).equals(stalled)) return null;
                    return new FlightCourse.Stand(stand.x, stand.y, stand.z);
                },
                stand -> {
                    var at = new Vec3(stand.x(), stand.y(), stand.z());
                    var path = routeTo(at, danger);
                    if (path == null) return null;
                    if (home != null && (FlightCourse.passesNearThreat(body.getX(), body.getZ(),
                            at.x, at.z, home.x, home.z, CLEARANCE) || !clearsThreat(path, home))) return null;
                    var target = Vec3.atBottomCenterOf(path.getTarget());
                    return new FlightCourse.Routed<>(path, target.x, target.y, target.z);
                });
    }

    public Vec3 destination(Vec3 danger, double reach) {
        var path = retreatRoute(danger, reach);
        return path == null ? null : Vec3.atBottomCenterOf(path.getTarget());
    }

    public Path retreatRoute(Vec3 danger, double reach) {
        return fan(danger, reach, away(danger), null, null);
    }

    /** A dry retreat route that keeps clear of {@code danger} and ends at least {@code clear} blocks away from it,
     *  so a short dead-end against a nearby wall does not outscore a longer open exit along the enclosure.
     *  Used for fixed smell sources: when boxed in so no straight-line-clear ray reaches {@code clear}, falls back
     *  to a safe walkable path curving around the smell to reach at least {@code clear} blocks away, and with no such place
     *  to about the farthest it can walk to. Null when the body already stands as far off as it can get. */
    public Path retreatClear(Vec3 danger, double clear, double reach) {
        var direct = fan(danger, reach, away(danger), null, null, FlightCourse.CLEAR_FAN, clear);
        return direct != null ? direct : clearAround(danger, clear, reach);
    }

    private static final int UNSAFE_TRIES = 12;

    /** Second pass for fixed smells when walls box in the body against the side facing away from the smell: picks the shortest safe path reaching
     *  {@code clear} blocks from {@code danger}, else goes out from it a body's width at a time as long as there is a place to walk to. */
    private Path clearAround(Vec3 danger, double clear, double reach) {
        double reachSq = reach * reach;
        var origin = body.blockPosition();
        int span = (int) Math.ceil(reach);
        var stands = new ArrayList<Vec3>();
        for (int dx = -span; dx <= span; dx++)
            for (int dz = -span; dz <= span; dz++) {
                double d2 = dx * dx + dz * dz;
                if (d2 < 4 || d2 > reachSq) continue;
                var candidate = new Vec3(origin.getX() + .5 + dx, body.getY(), origin.getZ() + .5 + dz);
                var floor = SurfaceApproach.retreatFloor(body, candidate);
                if (floor != null) stands.add(floor);
            }
        var out = nearestWalkable(stands, danger, clear);
        if (out != null) return out;
        double least = body.position().distanceTo(danger) + body.getBbWidth();
        for (Path farther; (farther = nearestWalkable(stands, danger, least)) != null; out = farther)
            least = Math.max(least, Vec3.atBottomCenterOf(farther.getTarget()).distanceTo(danger)) + body.getBbWidth();
        if (out != null) return out;
        // Boxed in tightly against the smell (e.g. a narrow riverbank): allow adjacent 1-block steps and ±1..+2 vertical banks
        // strictly farther from the source than where the body stands now.
        var nearStands = new ArrayList<Vec3>();
        for (int dx = -span; dx <= span; dx++)
            for (int dz = -span; dz <= span; dz++) {
                double d2 = dx * dx + dz * dz;
                if (d2 < 1 || d2 > reachSq) continue;
                for (int dy = -1; dy <= 2; dy++) {
                    if (dy == 0 && d2 >= 4) continue;
                    var candidate = new Vec3(origin.getX() + .5 + dx, origin.getY() + dy, origin.getZ() + .5 + dz);
                    var floor = SurfaceApproach.retreatFloor(body, candidate);
                    if (floor != null) nearStands.add(floor);
                }
            }
        double hereDist = body.position().distanceTo(danger);
        return nearestWalkable(nearStands, danger, hereDist + 0.5);
    }

    /** A safe path to the nearest on foot of the {@code stands} at least {@code least} blocks from {@code danger}, or null. One search asks for
     *  all of them: the places behind a fence are many, and tried one by one they crowd out those inside it. */
    private Path nearestWalkable(List<Vec3> stands, Vec3 danger, double least) {
        var cells = new HashSet<BlockPos>();
        for (var stand : stands) if (stand.distanceToSqr(danger) >= least * least) cells.add(BlockPos.containing(stand));
        for (int tries = 0; tries < UNSAFE_TRIES; tries++) {
            var path = body.getNavigation().createPath(cells, 0);
            if (path == null || !path.canReach()) return null;
            if (SurfaceApproach.safeRetreatPath(body, path, null)) return path;
            cells.remove(path.getTarget());
        }
        return null;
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

    private String nestBlock;

    /**
     * A route to the body's own nest (a sealed den's doorway, else its home stand) when that is within {@code reach} blocks, no
     * closer than {@code minimum} and the way there keeps clear of {@code danger}; null otherwise (no nest, too far or too near, or
     * the danger stands in the way), when the caller keeps its ordinary short bolt.
     */
    public Path nestRoute(Vec3 danger, double reach, double minimum) {
        var stand = refugeStand(true);
        if (stand == null) return noNestRoute("no_nest");
        double distance = Math.hypot(stand.x - body.getX(), stand.z - body.getZ());
        if (distance < minimum) return noNestRoute("too_close");
        if (distance > reach) return noNestRoute("too_far");
        if (FlightCourse.passesNearThreat(body.getX(), body.getZ(), stand.x, stand.z, danger.x, danger.z, CLEARANCE))
            return noNestRoute("owner_in_way");
        // A nest cell is no walk node: the route may end beside it, which is as near as the walk needs.
        var path = body.getNavigation().createPath(BlockPos.containing(stand), 1);
        if (path == null || path.getNodeCount() == 0
                || path.getNodeCount() < 2 && body.position().distanceTo(stand) >= 2.6
                || Vec3.atBottomCenterOf(path.getNodePos(path.getNodeCount() - 1)).distanceTo(stand) > 1.6)
            return noNestRoute("no_path");
        var safe = safeOrDirect(path, danger);
        return safe != null ? safe : noNestRoute("path_near_owner");
    }

    /** Why the latest {@link #nestRoute} call returned null, for the retreat logs. */
    String nestBlock() { return nestBlock; }

    private Path noNestRoute(String why) {
        nestBlock = why;
        return null;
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
        if (path == null || !SurfaceApproach.startRetreat(body, path, 1)) { noExit(null, danger, anchor); return; }
        route = body.getNavigation().getPath();
    }

    private Path refuge(Fix danger) {
        if (shieldsHomeFrom(danger.id())) return null;
        var parent = ParentCarry.flightEscort(body, danger);
        if (parent != null) {
            var path = routeTo(parent.position(), danger.at());
            if (path != null) return path;
        }
        var keeper = keeper(danger);
        if (keeper != null) {
            var path = routeTo(keeper.position(), danger.at());
            if (path != null) return path;
        }
        if (body.danger().homeEvacuated()) return null;
        return routeTo(refugeStand(), danger.at());
    }

    private LivingEntity keeper(Fix danger) {
        var owner = body.pet().owner();
        return owner != null && ((ServerLevel) body.level()).getEntity(owner) instanceof LivingEntity keeper
                && keeper.isAlive() && !keeper.isSpectator() && keeper.distanceToSqr(body) <= 256 && keeper.position().distanceToSqr(danger.at()) > 36
                && SocialDisposition.ownerDread(body, owner) < OwnerFear.REFUGE_DREAD
                ? keeper : null;
    }

    private Vec3 refugeStand() { return refugeStand(false); }

    private Vec3 refugeStand(boolean approach) {
        var shelter = body.habitat().shelter();
        if (shelter != null && !shelter.holds(body) && DenBarrier.sealed(shelter))
            return Vec3.atBottomCenterOf(shelter.entrance().relative(shelter.facing()));
        var home = body.life().homeStand();
        if (home == null) return null;
        // A nest bed cell has no vanilla walk node; a carrier fleeing home routes to its supported doorway stand.
        return approach || body.family().carry().carrying() ? body.life().homeApproach(home) : Vec3.atBottomCenterOf(home);
    }

    boolean hasExit(Fix danger) {
        if (body.getNavigation() instanceof YukkuriGroundNavigation ground && !ground.canPlanApproach()) {
            var landing = SurfaceApproach.landingStand(body);
            if (landing == null) return false;
            var away = away(danger.at());
            for (int angle : FlightCourse.FAN) {
                var ray = away.rotate(angle);
                var step = SurfaceApproach.retreatFloor(body, landing.add(ray.x(), 0, ray.z()));
                if (step != null && !FlightCourse.passesNearThreat(landing.x, landing.z, step.x, step.z,
                        danger.at().x, danger.at().z, CLEARANCE) && SurfaceApproach.clearLastStep(body, landing, step)
                        && SurfaceApproach.safeRetreatStep(body, landing, step)) return true;
            }
            return false;
        }
        return refuge(danger) != null || destination(danger.at(), 5) != null;
    }

    /** The body draws {@code danger} away from {@code den} (its den's mouth, or the spot of the young it drew the danger off): its flight does not pass there. */
    public void shield(UUID danger, Vec3 den) {
        shieldedFrom = danger;
        shielded = den;
        shieldedBody = null;
        source = null; // Discard a cached route home as soon as the parent chooses the decoy.
    }

    /** The body draws {@code danger} away from {@code young}: its flight keeps clear of where the young is at each plan (it may move). */
    public void shield(UUID danger, Entity young) {
        shield(danger, young.position());
        shieldedBody = young;
    }

    public boolean shieldsHomeFrom(UUID danger) { return danger != null && danger.equals(shieldedFrom); }

    public void lead(Fix danger, Vec3 den) { run(danger, den); }

    /** Flee from where {@code danger} was last perceived. */
    public boolean flee(Fix danger) {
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
        for (double stride : FlightCourse.STRIDES) {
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
        noExit(null, null, null);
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

    public boolean cornered(Fix danger) {
        if (!sameFailedConditions(danger)) return false;
        return danger == null ? failed.cornered(null, body.position(), null)
                : danger.distanceSqr(body) <= 576 && failed.cornered(danger.id(), body.position(), danger.at());
    }

    boolean fleeBlocked(Fix danger) {
        return holdsFailure(danger, danger.at(), null);
    }

    private boolean holdsFailure(Fix threat, Vec3 danger, Vec3 destination) {
        return sameFailedConditions(threat) && failed.holds(threat == null ? null : threat.id(), body.position(), danger, destination);
    }

    private boolean sameFailedConditions(Fix threat) {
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

    private void noExit(Fix threat, Vec3 danger, Vec3 destination) {
        failedWidth = body.getBbWidth();
        failedHeight = body.getBbHeight();
        var keeper = threat == null ? null : keeper(threat);
        failed.remember(threat == null ? null : threat.id(), body.position(), danger, destination,
                body.level().getGameTime(), keeper == null ? null : keeper.getUUID(), threat == null ? null : refugeStand(),
                threat == null && danger == null && destination == null ? FailedRetreat.SOURCELESS_RETRY_TICKS : FailedRetreat.RETRY_TICKS);
        route = null;
        SurfaceApproach.halt(body);
        GameplayLog.limited(body, "threat", "flight.cornered", 100, "flight cornered danger={}", threat == null ? null : threat.id());
    }

    private void run(Fix danger, Vec3 den) {
        long now = body.level().getGameTime();
        var dangerAt = danger.at();
        var navigation = body.getNavigation();
        if (!danger.id().equals(shieldedFrom)) { shieldedFrom = null; shielded = null; shieldedBody = null; }
        else if (shieldedBody != null && shieldedBody.isAlive() && shieldedBody.level() == body.level()) shielded = shieldedBody.position();
        if (holdsFailure(danger, dangerAt, den)) return;
        boolean changed = !danger.id().equals(source);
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
        // Knockback can leave a grounded runner airborne between deciding to flee and starting the goal, or lift it off this very tick:
        // it runs once it has landed, instead of spending its sprint in the air on a way out it is thrown off.
        if (navigation instanceof YukkuriGroundNavigation ground && (!ground.canPlanApproach() || body.getDeltaMovement().y > 0)) return;
        failed.clear();
        if (changed || heading.dot(away) < .25) heading = away;
        var stalled = !changed && route != null && navigation.isStuck() ? route.getTarget() : null;
        source = danger.id();
        checkedDanger = dangerAt;
        plannedAt = now;
        route = den == null ? refuge(danger) : null;
        if (den == null && body.danger().homeEvacuated() && route == null) {
            var home = HomeGround.anchor(body);
            var evacOrigin = home != null ? Vec3.atBottomCenterOf(home) : dangerAt;
            var awayHome = away(evacOrigin);
            for (double reach : new double[]{DangerMath.EVACUATE_DISTANCE, 18, 12}) {
                route = fan(dangerAt, reach, awayHome, stalled, shielded);
                if (route != null && !route.getTarget().equals(stalled)) break;
            }
        }
        if (den == null && route == null && body.danger().isHostile(danger.id())) {
            var cover = coverStand(dangerAt, 18);
            if (cover != null) route = routeTo(cover, dangerAt);
            if (route == null || route.getTarget().equals(stalled)) route = fan(dangerAt, 18, heading, stalled, shielded);
        }
        if (route == null || route.getTarget().equals(stalled)) route = fan(dangerAt, 9, heading, stalled, shielded);
        if (route == null && heading.dot(away) < .99) route = fan(dangerAt, 9, away, stalled, shielded);
        if (route == null || !SurfaceApproach.startRetreat(body, route, body.newbornStage() ? .8 : 1.2)) { noExit(danger, dangerAt, den); return; }
        var end = Vec3.atBottomCenterOf(route.getTarget());
        heading = FlightCourse.awayUnit(end.x, end.z, body.getX(), body.getZ(), Math.toRadians(body.getYRot()));
        route = navigation.getPath();
        GameplayLog.limited(body, "threat", "flight.away", 100, "flight away stand={} danger={} distance={}", () -> new Object[]{
                    BlockPos.containing(end), danger.id(), Math.round(danger.distance(body))});
    }
}
