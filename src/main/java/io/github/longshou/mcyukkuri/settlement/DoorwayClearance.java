package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Push;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Clears a {@link RemainsEntity} plugging the one-wide way into a burrow by walking up to it and driving it away with the
 * shared {@link Push} action, always from the side this resident is on: from inside out of the door, from outside aside on
 * the open threshold or, deeper in the way, on into the burrow to where it can be walked round. A peer the remains would slide
 * into is asked to step aside first. Never disturbs remains while this resident is in active grief onset or peak over them, and
 * never before it has taken in whose they are.
 */
final class DoorwayClearance implements MotorOwner {
    private static final double STAND_GAP = .10;
    private static final double ARRIVAL = .25;
    /** Extra momentum glide beyond the clearance line (three contact shoves at 0.8 drag travel ~1.5 blocks). */
    private static final double GLIDE_CUSHION = 1.50;
    private static final double SLIDE_STEP = .5;
    /** Whoever is this near ahead of the remains is asked to step aside; one farther in is asked when they come to it. */
    private static final double ASK_AHEAD = 2;
    private static final int APPROACH_LIMIT = 160;
    private static final int BACKOFF_TICKS = 200;

    private record Attempt(UUID remains, Direction dir) {}

    private final YukkuriEntity entity;
    private final Map<Attempt, Long> retryAfter = new HashMap<>();
    private RemainsEntity target;
    private Direction pushDir;
    private DoorwayThroat throat;
    private Push push;
    private int ticks;

    DoorwayClearance(YukkuriEntity entity) { this.entity = entity; }

    @Override public String ownerId() { return "settlement:doorway_clearance"; }

    @Override public boolean active() { return target != null; }

    private static DoorwayThroat throat(ShelterBlockEntity home) {
        BlockPos entrance = home.entrance();
        Direction facing = home.facing();
        return new DoorwayThroat(entrance.getX() + .5, entrance.getZ() + .5, facing.getStepX(), facing.getStepZ(), firstWideCell(home));
    }

    /** How many cells in from the entrance the floor first opens to a side: 1 behind a mere notch, more where a passage was dug. */
    private static int firstWideCell(ShelterBlockEntity home) {
        Direction side = home.facing().getClockWise();
        BlockPos cell = home.getBlockPos();
        int cells = 1;
        while (cells < NaturalShelter.RADIUS && walled(home.getLevel(), cell.relative(side))
                && walled(home.getLevel(), cell.relative(side.getOpposite()))) {
            cell = cell.relative(home.facing().getOpposite());
            cells++;
        }
        return cells;
    }

    private static boolean walled(Level level, BlockPos cell) {
        return level.getBlockState(cell).isCollisionShapeFullBlock(level, cell);
    }

    private static boolean blocks(DoorwayThroat throat, AABB box, double clearance) {
        return throat.blocks(box.minX, box.minZ, box.maxX, box.maxZ, clearance);
    }

    private static double remaining(DoorwayThroat throat, AABB box, Direction dir, double clearMargin) {
        return throat.remaining(dir.getStepX(), dir.getStepZ(), box.minX, box.minZ, box.maxX, box.maxZ, clearMargin);
    }

    /** This resident is in the burrow or its doorway, deeper in than {@code remains}: out is the way to push them. */
    private boolean behind(ShelterBlockEntity home, DoorwayThroat throat, RemainsEntity remains) {
        return (home.holds(entity) || entity.blockPosition().equals(home.entrance()))
                && throat.along(entity.getX(), entity.getZ()) < throat.along(remains.getX(), remains.getZ());
    }

    /** Push directions to try, best first. From inside: out of the walled notch, aside on the open threshold. From outside: aside while
     *  the remains lie at the mouth, else further in. */
    private static Direction[] candidateDirections(DoorwayThroat throat, Direction facing, boolean inside, Vec3 remainsPos, Vec3 actorPos) {
        double u = throat.along(remainsPos.x, remainsPos.z);
        Direction cw = facing.getClockWise();
        Direction ccw = facing.getCounterClockWise();
        boolean cwFirst = throat.preferClockwise(remainsPos.x, remainsPos.z, actorPos.x, actorPos.z);
        Direction firstSide = cwFirst ? cw : ccw;
        Direction secondSide = cwFirst ? ccw : cw;
        if (!inside) return u > -.5
                ? new Direction[] { firstSide, secondSide, facing.getOpposite() }
                : new Direction[] { facing.getOpposite() };
        return u < 1.35
                ? new Direction[] { facing, firstSide, secondSide }
                : new Direction[] { firstSide, secondSide, facing };
    }

    /** One pushable remains in the doorway throat and the way to push it. */
    record Clearance(RemainsEntity remains, Direction dir, double travel, Vec3 stand) {}

    /** Read-only: the remains plugging {@code home}'s doorway that this body could push clear now, or null. */
    Clearance peek(ShelterBlockEntity home) {
        if (home == null || home.kind() != ShelterBlock.Kind.BURROW || !(entity.level() instanceof ServerLevel level)) return null;
        if (!entity.onGround() || entity.isCrawling() || entity.isPassenger() || entity.isInWaterOrBubble()
                || entity.motor().current() != null) return null;
        long now = level.getGameTime();
        BlockPos entrance = home.entrance();
        Direction facing = home.facing();
        DoorwayThroat throat = throat(home);
        double foot = foot(), clearMargin = foot + DoorwayThroat.CLEAR_BUFFER;
        var area = new AABB(entrance).inflate(4, 1, 4);
        for (var remains : level.getEntitiesOfClass(RemainsEntity.class, area)) {
            if (!remains.isAlive() || !remains.onGround()) continue;
            if (remains.getY() < entrance.getY() - .5 || remains.getY() >= entrance.getY() + 1.0) continue;
            if (entity.getBbWidth() < remains.getBbWidth() * .75) continue;
            if (grievingActively(remains)) continue;
            var box = remains.getBoundingBox();
            if (!blocks(throat, box, foot)) continue;
            for (var dir : candidateDirections(throat, facing, behind(home, throat, remains), remains.position(), entity.position())) {
                if (now < retryAfter.getOrDefault(new Attempt(remains.getUUID(), dir), 0L)) continue;
                double travel = remaining(throat, box, dir, clearMargin);
                if (travel <= 0) continue;
                Vec3 stand = pushStand(home, remains, dir);
                if (stand == null || !clearSlide(level, throat, remains, away(stand, remains, dir), travel, foot)) continue;
                return new Clearance(remains, dir, travel, stand);
            }
        }
        return null;
    }

    /** Starts clearing a remains plugging {@code home}'s doorway when one is reachable and pushable. */
    boolean begin(ShelterBlockEntity home) {
        if (active()) return true;
        var found = peek(home);
        return found != null && begin(home, found);
    }

    /** Starts the push {@link #peek} found. */
    boolean begin(ShelterBlockEntity home, Clearance found) {
        if (active()) return true;
        retryAfter.values().removeIf(until -> until <= entity.level().getGameTime());
        target = found.remains();
        pushDir = found.dir();
        throat = throat(home);
        push = null;
        ticks = 0;
        GameplayLog.event(entity, "habitat", "doorway clearance started home={} remains={} dir={} travel={} stand={}",
                home.getBlockPos(), found.remains().getUUID(), found.dir().getName(),
                String.format(java.util.Locale.ROOT, "%.2f", found.travel()), GameplayLog.at(found.stand()));
        return true;
    }

    /** Advances the current doorway clearance; returns true while still active, false once finished or abandoned. */
    boolean tick(ShelterBlockEntity home) {
        if (!active()) return false;
        if (home == null || !(entity.level() instanceof ServerLevel level) || !target.isAlive() || grievingActively(target)) return ended();
        double foot = foot(), clearMargin = foot + DoorwayThroat.CLEAR_BUFFER;
        var box = target.getBoundingBox();
        if (push != null) {
            if (entity.motor().current() != push) return ended();
            askAside(level, target, away(entity.position(), target, pushDir), remaining(throat, box, pushDir, clearMargin));
            return true;
        }
        if (!target.onGround() || !entity.onGround() || entity.isCrawling() || entity.isPassenger() || entity.isInWaterOrBubble()
                || !blocks(throat, box, foot)) return ended();
        if (++ticks > APPROACH_LIMIT) return abandoned("approach_timeout");
        Vec3 stand = pushStand(home, target, pushDir);
        if (stand == null) return abandoned("no_stand");
        if (entity.position().subtract(stand).horizontalDistance() <= ARRIVAL
                && ContactGeometry.inMouthReach(entity, target)) {
            SurfaceApproach.halt(entity);
            float yaw = SurfaceApproach.yaw(entity.position(), target.position());
            SurfaceApproach.face(entity, yaw);
            if (Math.abs(Mth.wrapDegrees(yaw - entity.bodyYaw())) > 25) return true;
            // It may be one of its own that it had not missed yet: it takes that in before it lays its mouth to the body.
            if (entity.family().comeUpon(target)) return ended();
            double travel = remaining(throat, box, pushDir, clearMargin);
            Vec3 away = away(entity.position(), target, pushDir);
            if (!clearSlide(level, throat, target, away, travel, foot)) return abandoned("no_clear_slide");
            if (askAside(level, target, away, travel)) return true;
            var body = target;
            var dir = pushDir;
            var way = throat;
            var action = new Push(body, () -> remaining(way, body.getBoundingBox(), dir, clearMargin));
            if (!entity.motor().run(this, action)) return abandoned("push_refused");
            push = action;
            return true;
        }
        return SurfaceApproach.walkToContact(entity, stand, target, .85) != SurfaceApproach.Result.BLOCKED || abandoned("stand_blocked");
    }

    /** This attempt came to nothing: the same push is not tried again until its rest is over. */
    private boolean abandoned(String reason) {
        rest();
        GameplayLog.event(entity, "habitat", "doorway clearance abandoned remains={} dir={} reason={}",
                target.getUUID(), pushDir.getName(), reason);
        return ended();
    }

    private void rest() {
        retryAfter.put(new Attempt(target.getUUID(), pushDir), entity.level().getGameTime() + BACKOFF_TICKS);
    }

    private boolean ended() {
        stop();
        return false;
    }

    /** Ends the attempt; one that got to the push says whether the way is open now, whoever ended it. */
    void stop() {
        if (push != null) {
            boolean cut = entity.motor().current() == push;
            if (cut) entity.motor().cancel(this, "doorway_clear_stopped");
            boolean cleared = !target.isAlive() || !blocks(throat, target.getBoundingBox(), foot());
            if (!cleared && !cut) rest();
            GameplayLog.event(entity, "habitat", "doorway clearance finished remains={} cleared={} at={}",
                    target.getUUID(), cleared, GameplayLog.at(target.position()));
        }
        push = null;
        target = null;
        pushDir = null;
        throat = null;
        ticks = 0;
    }

    /** Half the room this resident takes up on the floor. */
    private double foot() { return Occupancy.foot(entity.getBbWidth()); }

    private boolean grievingActively(RemainsEntity remains) {
        var data = remains.data();
        if (!data.hasUUID("Identity")) return false;
        var stage = entity.mind().feeling().griefStageFor(data.getUUID("Identity"));
        return stage == EmotionCourse.Stage.ONSET || stage == EmotionCourse.Stage.PEAK;
    }

    private Vec3 pushStand(ShelterBlockEntity home, RemainsEntity remains, Direction dir) {
        double spacing = (entity.getBbWidth() + remains.getBbWidth()) * .5 + STAND_GAP;
        Vec3 raw = remains.position().subtract(dir.getStepX() * spacing, 0, dir.getStepZ() * spacing);
        if (dir == home.facing().getOpposite()) {
            // On the way in there is only the middle of the one-wide passage to stand on, however the remains lie before it.
            Vec3 middle = Vec3.atBottomCenterOf(home.entrance());
            raw = dir.getAxis() == Direction.Axis.X ? new Vec3(raw.x, raw.y, middle.z) : new Vec3(middle.x, raw.y, raw.z);
        }
        Vec3 stand = SurfaceApproach.floor(entity, raw);
        if (stand == null || Math.abs(stand.y - remains.getY()) > .5) return null;
        return SurfaceApproach.stands(entity, stand) && ContactGeometry.inMouthReach(entity, stand, remains) ? stand : null;
    }

    /** The horizontal way a shove from {@code stand} sends the remains ({@code dir} when it stands right over them). */
    private static Vec3 away(Vec3 stand, RemainsEntity remains, Direction dir) {
        Vec3 way = remains.position().subtract(stand).multiply(1, 0, 1);
        return way.lengthSqr() < 1e-8 ? new Vec3(dir.getStepX(), 0, dir.getStepZ()) : way.normalize();
    }

    /** Slid {@code travel} along {@code unitDir} the remains leave the way clear, on dry floor all the way and into nothing that stays put. */
    private boolean clearSlide(ServerLevel level, DoorwayThroat throat, RemainsEntity remains, Vec3 unitDir, double travel, double clearance) {
        if (blocks(throat, remains.getBoundingBox().move(slid(level, remains, unitDir, travel + .05)), clearance)) return false;
        // Account for post-shove momentum glide (plus any residual velocity) up to the first solid wall or GLIDE_CUSHION.
        double residual = remains.getDeltaMovement().horizontalDistance() * 5.0;
        Vec3 glide = slid(level, remains, unitDir, travel + GLIDE_CUSHION + residual);
        for (double d = SLIDE_STEP; d < glide.horizontalDistance(); d += SLIDE_STEP) {
            if (!supportedDry(level, remains.position().add(unitDir.scale(d)))) return false;
        }
        return supportedDry(level, remains.position().add(glide))
                && inTheWay(level, remains, unitDir, travel).stream().allMatch(DoorwayClearance::yields);
    }

    private static Vec3 slid(ServerLevel level, RemainsEntity remains, Vec3 unitDir, double distance) {
        return Entity.collideBoundingBox(remains, unitDir.scale(distance), remains.getBoundingBox(), level, List.of());
    }

    /** Whom the remains would slide over on the way. */
    private Set<Entity> inTheWay(ServerLevel level, RemainsEntity remains, Vec3 unitDir, double travel) {
        var met = new LinkedHashSet<Entity>();
        for (double d = 0; d < travel + SLIDE_STEP; d += SLIDE_STEP) {
            met.addAll(level.getEntities(remains, remains.getBoundingBox().move(slid(level, remains, unitDir, Math.min(d, travel))),
                    other -> other != entity && (other instanceof LivingEntity || other instanceof RemainsEntity)));
        }
        return met;
    }

    /** Another yukkuri yields to a push and bars no slide ({@link SurfaceApproach#beside} says the same of a stand). */
    private static boolean yields(Entity other) { return other instanceof YukkuriEntity yukkuri && yukkuri.nudgeable(); }

    /** Asks whoever stands where the remains come next to step aside; true while somebody is still there. */
    private boolean askAside(ServerLevel level, RemainsEntity remains, Vec3 unitDir, double travel) {
        var near = inTheWay(level, remains, unitDir, Math.min(travel, ASK_AHEAD));
        for (var other : near) if (other instanceof YukkuriEntity peer)
            YukkuriGroundNavigation.giveWayForContact(peer, entity, remains, remains.position());
        return !near.isEmpty();
    }

    private static boolean supportedDry(ServerLevel level, Vec3 at) {
        BlockPos cell = BlockPos.containing(at);
        if (!level.hasChunkAt(cell) || !level.getFluidState(cell).isEmpty()) return false;
        BlockPos below = cell.below();
        return level.getFluidState(below).isEmpty() && !level.getBlockState(below).getCollisionShape(level, below).isEmpty();
    }
}
