package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Push;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
 * the open threshold or, deeper in the way, on into the burrow to where it can be walked round. Never disturbs remains while
 * this resident is in active grief onset or peak over them.
 */
final class DoorwayClearance implements MotorOwner {
    private static final double STAND_GAP = .10;
    private static final double ARRIVAL = .25;
    /** Extra momentum glide beyond the clearance line (three contact shoves at 0.8 drag travel ~1.5 blocks). */
    private static final double GLIDE_CUSHION = 1.50;
    private static final int APPROACH_LIMIT = 160;
    private static final int BACKOFF_TICKS = 200;

    private record Attempt(UUID remains, Direction dir) {}

    private final YukkuriEntity entity;
    private final Map<Attempt, Long> retryAfter = new HashMap<>();
    private RemainsEntity target;
    private Direction pushDir;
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
        double foot = Occupancy.foot(entity.getBbWidth());
        double clearMargin = foot + DoorwayThroat.CLEAR_BUFFER;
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
        if (home == null || !(entity.level() instanceof ServerLevel level)) { stop(); return false; }
        DoorwayThroat throat = throat(home);
        double foot = Occupancy.foot(entity.getBbWidth());
        double clearMargin = foot + DoorwayThroat.CLEAR_BUFFER;
        if (push != null) {
            if (grievingActively(target)) { stop(); return false; }
            if (entity.motor().current() == push) return true;
            var done = target;
            boolean cleared = !done.isAlive() || !blocks(throat, done.getBoundingBox(), foot);
            if (!cleared) retryAfter.put(new Attempt(done.getUUID(), pushDir), level.getGameTime() + BACKOFF_TICKS);
            GameplayLog.event(entity, "habitat", "doorway clearance finished home={} remains={} cleared={} at={}",
                    home.getBlockPos(), done.getUUID(), cleared, GameplayLog.at(done.position()));
            push = null;
            target = null;
            pushDir = null;
            ticks = 0;
            return false;
        }
        if (!target.isAlive() || !target.onGround() || !entity.onGround() || entity.isCrawling()
                || entity.isPassenger() || entity.isInWaterOrBubble() || grievingActively(target)) {
            stop();
            return false;
        }
        var box = target.getBoundingBox();
        if (!blocks(throat, box, foot)) {
            stop();
            return false;
        }
        if (++ticks > APPROACH_LIMIT) {
            retryAfter.put(new Attempt(target.getUUID(), pushDir), level.getGameTime() + BACKOFF_TICKS);
            GameplayLog.event(entity, "habitat", "doorway clearance abandoned home={} remains={} dir={} reason=approach_timeout",
                    home.getBlockPos(), target.getUUID(), pushDir.getName());
            stop();
            return false;
        }
        Vec3 stand = pushStand(home, target, pushDir);
        if (stand == null) {
            retryAfter.put(new Attempt(target.getUUID(), pushDir), level.getGameTime() + BACKOFF_TICKS);
            stop();
            return false;
        }
        if (entity.position().subtract(stand).horizontalDistance() <= ARRIVAL
                && ContactGeometry.inMouthReach(entity, target)) {
            SurfaceApproach.halt(entity);
            float yaw = SurfaceApproach.yaw(entity.position(), target.position());
            SurfaceApproach.face(entity, yaw);
            if (Math.abs(Mth.wrapDegrees(yaw - entity.bodyYaw())) > 25) return true;
            double travel = remaining(throat, box, pushDir, clearMargin);
            if (!clearSlide(level, throat, target, away(entity.position(), target, pushDir), travel, foot)) {
                retryAfter.put(new Attempt(target.getUUID(), pushDir), level.getGameTime() + BACKOFF_TICKS);
                stop();
                return false;
            }
            var body = target;
            var dir = pushDir;
            var action = new Push(body, () -> remaining(throat, body.getBoundingBox(), dir, clearMargin));
            if (entity.motor().run(this, action)) {
                push = action;
                return true;
            }
            retryAfter.put(new Attempt(target.getUUID(), pushDir), level.getGameTime() + BACKOFF_TICKS);
            stop();
            return false;
        }
        if (SurfaceApproach.walkToContact(entity, stand, target, .85) == SurfaceApproach.Result.BLOCKED) {
            retryAfter.put(new Attempt(target.getUUID(), pushDir), level.getGameTime() + BACKOFF_TICKS);
            GameplayLog.event(entity, "habitat", "doorway clearance abandoned home={} remains={} dir={} reason=stand_blocked",
                    home.getBlockPos(), target.getUUID(), pushDir.getName());
            stop();
            return false;
        }
        return true;
    }

    void stop() {
        if (push != null && entity.motor().current() == push) entity.motor().cancel(this, "doorway_clear_stopped");
        push = null;
        target = null;
        pushDir = null;
        ticks = 0;
    }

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
        if (!SurfaceApproach.stands(entity, stand) || !SurfaceApproach.roomAt(entity, stand, remains)
                || !ContactGeometry.inMouthReach(entity, stand, remains)) return null;
        return stand;
    }

    /** The horizontal way a shove from {@code stand} sends the remains ({@code dir} when it stands right over them). */
    private static Vec3 away(Vec3 stand, RemainsEntity remains, Direction dir) {
        Vec3 way = remains.position().subtract(stand).multiply(1, 0, 1);
        return way.lengthSqr() < 1e-8 ? new Vec3(dir.getStepX(), 0, dir.getStepZ()) : way.normalize();
    }

    /** Slid {@code travel} along {@code unitDir} the remains leave the way clear, on dry floor all the way and into nobody. */
    private boolean clearSlide(ServerLevel level, DoorwayThroat throat, RemainsEntity remains, Vec3 unitDir, double travel, double clearance) {
        AABB box = remains.getBoundingBox();
        Vec3 slid = Entity.collideBoundingBox(remains, unitDir.scale(travel + .05), box, level, List.of());
        if (blocks(throat, box.move(slid), clearance)) return false;
        // Account for post-shove momentum glide (plus any residual velocity) up to the first solid wall or GLIDE_CUSHION.
        double residual = remains.getDeltaMovement().horizontalDistance() * 5.0;
        Vec3 glideStep = unitDir.scale(travel + GLIDE_CUSHION + residual);
        Vec3 actualGlide = Entity.collideBoundingBox(remains, glideStep, box, level, List.of());
        double glideDist = actualGlide.horizontalDistance();
        for (double d = .5; d < glideDist; d += .5) {
            if (!supportedDry(level, remains.position().add(unitDir.scale(d)))) return false;
        }
        if (!supportedDry(level, remains.position().add(actualGlide))) return false;
        return level.getEntities(remains, box.expandTowards(actualGlide),
                other -> other != entity && (other instanceof LivingEntity || other instanceof RemainsEntity)).isEmpty();
    }

    private static boolean supportedDry(ServerLevel level, Vec3 at) {
        BlockPos cell = BlockPos.containing(at);
        if (!level.hasChunkAt(cell) || !level.getFluidState(cell).isEmpty()) return false;
        BlockPos below = cell.below();
        return level.getFluidState(below).isEmpty() && !level.getBlockState(below).getCollisionShape(level, below).isEmpty();
    }
}
