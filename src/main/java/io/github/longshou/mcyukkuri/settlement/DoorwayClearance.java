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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Clears a {@link RemainsEntity} plugging a burrow's one-wide doorway throat by walking to the open
 * push side and driving it aside with the shared {@link Push} action. Never pushes inward into the
 * burrow and never disturbs remains while this resident is in active grief onset or peak over them.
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

    static boolean blocksThroat(BlockPos entrance, Direction facing,
                                double minX, double minZ, double maxX, double maxZ, double clearance) {
        return DoorwayThroat.blocks(entrance.getX() + .5, entrance.getZ() + .5,
                facing.getStepX(), facing.getStepZ(), minX, minZ, maxX, maxZ, clearance);
    }

    static double remaining(BlockPos entrance, Direction facing, Direction pushDir,
                            double minX, double minZ, double maxX, double maxZ, double clearMargin) {
        return DoorwayThroat.remaining(entrance.getX() + .5, entrance.getZ() + .5,
                facing.getStepX(), facing.getStepZ(), pushDir.getStepX(), pushDir.getStepZ(),
                minX, minZ, maxX, maxZ, clearMargin);
    }

    /** Candidate push directions (never inward): outward first inside the walled notch, lateral first on the open threshold. */
    static Direction[] candidateDirections(BlockPos entrance, Direction facing, Vec3 remainsPos, Vec3 actorPos) {
        double u = DoorwayThroat.along(entrance.getX() + .5, entrance.getZ() + .5,
                facing.getStepX(), facing.getStepZ(), remainsPos.x, remainsPos.z);
        Direction cw = facing.getClockWise();
        Direction ccw = facing.getCounterClockWise();
        boolean cwFirst = DoorwayThroat.preferClockwise(facing.getStepX(), facing.getStepZ(),
                remainsPos.x, remainsPos.z, actorPos.x, actorPos.z);
        Direction firstSide = cwFirst ? cw : ccw;
        Direction secondSide = cwFirst ? ccw : cw;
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
        double foot = Occupancy.foot(entity.getBbWidth());
        double clearMargin = foot + DoorwayThroat.CLEAR_BUFFER;
        var area = new AABB(entrance).inflate(4, 1, 4);
        for (var remains : level.getEntitiesOfClass(RemainsEntity.class, area)) {
            if (!remains.isAlive() || !remains.onGround()) continue;
            if (remains.getY() < entrance.getY() - .5 || remains.getY() >= entrance.getY() + 1.0) continue;
            if (entity.getBbWidth() < remains.getBbWidth() * .75) continue;
            if (grievingActively(remains)) continue;
            var box = remains.getBoundingBox();
            if (!blocksThroat(entrance, facing, box.minX, box.minZ, box.maxX, box.maxZ, foot)) continue;
            for (var dir : candidateDirections(entrance, facing, remains.position(), entity.position())) {
                if (now < retryAfter.getOrDefault(new Attempt(remains.getUUID(), dir), 0L)) continue;
                double travel = remaining(entrance, facing, dir, box.minX, box.minZ, box.maxX, box.maxZ, clearMargin);
                if (travel <= 0 || !Double.isFinite(travel)) continue;
                Vec3 stand = pushStand(remains, dir);
                if (stand == null || !clearSlide(level, remains, dir, travel)) continue;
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
        BlockPos entrance = home.entrance();
        Direction facing = home.facing();
        double foot = Occupancy.foot(entity.getBbWidth());
        double clearMargin = foot + DoorwayThroat.CLEAR_BUFFER;
        if (push != null) {
            if (grievingActively(target)) { stop(); return false; }
            if (entity.motor().current() == push) return true;
            var done = target;
            boolean cleared = !done.isAlive()
                    || !blocksThroat(entrance, facing, done.getBoundingBox().minX, done.getBoundingBox().minZ,
                            done.getBoundingBox().maxX, done.getBoundingBox().maxZ, foot);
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
        if (!blocksThroat(entrance, facing, box.minX, box.minZ, box.maxX, box.maxZ, foot)) {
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
        Vec3 stand = pushStand(target, pushDir);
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
            double travel = remaining(entrance, facing, pushDir, box.minX, box.minZ, box.maxX, box.maxZ, clearMargin);
            Vec3 contactDir = target.position().subtract(entity.position()).multiply(1, 0, 1);
            Vec3 actualDir = contactDir.lengthSqr() < 1e-8 ? new Vec3(pushDir.getStepX(), 0, pushDir.getStepZ()) : contactDir.normalize();
            if (!clearSlide(level, target, actualDir, travel)) {
                retryAfter.put(new Attempt(target.getUUID(), pushDir), level.getGameTime() + BACKOFF_TICKS);
                stop();
                return false;
            }
            var body = target;
            var dir = pushDir;
            var action = new Push(body, () -> remaining(entrance, facing, dir,
                    body.getBoundingBox().minX, body.getBoundingBox().minZ,
                    body.getBoundingBox().maxX, body.getBoundingBox().maxZ, clearMargin));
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

    private Vec3 pushStand(RemainsEntity remains, Direction dir) {
        double spacing = (entity.getBbWidth() + remains.getBbWidth()) * .5 + STAND_GAP;
        Vec3 raw = remains.position().subtract(dir.getStepX() * spacing, 0, dir.getStepZ() * spacing);
        Vec3 stand = SurfaceApproach.floor(entity, raw);
        if (stand == null || Math.abs(stand.y - remains.getY()) > .5) return null;
        if (!SurfaceApproach.stands(entity, stand) || !SurfaceApproach.roomAt(entity, stand, remains)
                || !ContactGeometry.inMouthReach(entity, stand, remains)) return null;
        return stand;
    }

    private boolean clearSlide(ServerLevel level, RemainsEntity remains, Direction dir, double travel) {
        return clearSlide(level, remains, new Vec3(dir.getStepX(), 0, dir.getStepZ()), travel);
    }

    private boolean clearSlide(ServerLevel level, RemainsEntity remains, Vec3 unitDir, double travel) {
        double needed = travel + .05;
        Vec3 clearStep = unitDir.scale(needed);
        AABB box = remains.getBoundingBox();
        if (Entity.collideBoundingBox(remains, clearStep, box, level, List.of()).distanceToSqr(clearStep) > 1e-6) return false;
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
