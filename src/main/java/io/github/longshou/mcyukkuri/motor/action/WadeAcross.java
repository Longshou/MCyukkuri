package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.WaterEntry;
import io.github.longshou.mcyukkuri.settlement.EgressPolicy;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Wade step by step across a planned shallow-water strip to a dry landing on the far bank, turning back to the starting bank
 * if the water ahead turns deep/unsafe or the body's wetness reaches its hunger-shifted ceiling. All movement stays inside {@code motor/}.
 */
public final class WadeAcross implements Action {
    public static final String ID = "wade_across";
    private static final double LEAP_OVER = 0.6, LEAP = 0.3;
    private static final int MAX_TICKS = 260;

    private final List<BlockPos> route;
    private final BlockPos farBank;
    private final BlockPos startBank;
    private final float maxWetness;
    private int stepIndex;
    private int ticks;
    private boolean returning;
    private String turnReason = "";
    private double pace;

    public WadeAcross(List<BlockPos> route, BlockPos farBank, BlockPos startBank, float maxWetness) {
        if (route == null || route.isEmpty() || farBank == null || startBank == null) {
            throw new IllegalArgumentException("WadeAcross needs shallow route, far bank, and start bank");
        }
        this.route = List.copyOf(route);
        this.farBank = farBank.immutable();
        this.startBank = startBank.immutable();
        this.maxWetness = maxWetness;
    }

    /** A body starts only a wade its strength lasts through: spent in the water, it stays there. */
    public static boolean lasts(YukkuriEntity body, int steps) {
        return body.profile().amphibious() || body.life().energy() >= WaterDistress.SPENT_ENERGY + steps;
    }

    public boolean returning() { return returning; }
    public String turnReason() { return turnReason; }
    public BlockPos farBank() { return farBank; }

    @Override public String id() { return ID; }

    @Override public int progressWindow() { return MAX_TICKS; }

    @Override public Feasibility check(YukkuriEntity body) {
        if (!(Attach.of(body) instanceof AttachState.Free free) || free.inWater() || !body.onGround()) {
            return Feasibility.of(Reason.NO_SUPPORT, 0, "not_ashore");
        }
        if (!lasts(body, route.size())) return Feasibility.of(Reason.EXHAUSTED, 0, "wade_too_long");
        var level = body.level();
        for (var cell : route) {
            if (!isShallow(level, cell)) {
                return Feasibility.of(Reason.NO_PATH, 0, "not_shallow at=" + GameplayLog.at(Vec3.atCenterOf(cell)));
            }
            var entry = WaterEntry.check(body, Vec3.atCenterOf(cell));
            if (!entry.ok()) return entry;
        }
        if (!dryStand(level, farBank)) {
            return Feasibility.of(Reason.NO_PATH, 0, "far_bank_unsafe");
        }
        return Feasibility.pass();
    }

    @Override public void start(YukkuriEntity body) {
        body.waterDistress().wade();
        pace = BodyAbility.of(body).walkSpeed() * BodyAbility.carrying(body);
        stepIndex = 0;
        ticks = 0;
        returning = false;
        turnReason = "";
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (++ticks > MAX_TICKS) {
            return Outcome.of(Reason.NO_PROGRESS, body.position().distanceTo(Vec3.atBottomCenterOf(farBank)), "wade_timeout");
        }
        var level = body.level();
        var pos = body.position();
        if (!returning) {
            var farCenter = Vec3.atBottomCenterOf(farBank);
            double farDist = horizontalDist(pos, farCenter);
            if (farDist <= 0.72 && body.onGround() && !body.isInWaterOrBubble()) {
                return new Outcome.Done("crossed to=" + GameplayLog.at(farCenter));
            }
            if (stepIndex < route.size()) {
                var cell = route.get(stepIndex);
                if (horizontalDist(pos, Vec3.atCenterOf(cell)) <= 0.55) {
                    stepIndex++;
                }
            }
            boolean nextShallow = stepIndex >= route.size() || isShallow(level, route.get(stepIndex));
            float wetness = body.life().wetness();
            if (EgressPolicy.wadeShouldTurnBack(nextShallow, wetness, maxWetness)) {
                returning = true;
                turnReason = !nextShallow ? "deep_water" : "wetness=" + Math.round(wetness);
                stepIndex = Math.max(0, Math.min(stepIndex - 1, route.size() - 1));
                GameplayLog.event(body, "egress", "wade turn_back reason={} wetness={} max={} step={}/{}",
                        turnReason, Math.round(wetness), Math.round(maxWetness), stepIndex, route.size());
            } else {
                var goal = stepIndex < route.size() ? Vec3.atCenterOf(route.get(stepIndex)) : farCenter;
                drive(body, goal, stepIndex >= route.size());
                return new Running(farDist, TravelMode.PASS);
            }
        }
        var startCenter = Vec3.atBottomCenterOf(startBank);
        double backDist = horizontalDist(pos, startCenter);
        if (backDist <= 0.85 && body.onGround() && !body.isInWaterOrBubble()) {
            return Outcome.of(Reason.NO_SUPPORT, 0, "turned_back:" + turnReason);
        }
        if (stepIndex >= 0 && stepIndex < route.size()) {
            var cell = route.get(stepIndex);
            if (horizontalDist(pos, Vec3.atCenterOf(cell)) <= 0.55) stepIndex--;
        }
        var goal = stepIndex >= 0 && stepIndex < route.size() ? Vec3.atCenterOf(route.get(stepIndex)) : startCenter;
        drive(body, goal, stepIndex < 0);
        return new Running(backDist, TravelMode.PASS);
    }

    private void drive(YukkuriEntity body, Vec3 target, boolean climbingBank) {
        var to = target.subtract(body.position()).multiply(1, 0, 1);
        double distance = to.length();
        double speed = body.isInWaterOrBubble()
                ? Math.max(pace, BodyAbility.of(body).swimSpeed() * BodyAbility.carrying(body))
                : pace;
        Vec3 v = distance > 1E-4 ? to.scale(Math.min(speed, distance) / distance) : Vec3.ZERO;
        if (distance > 1E-4) Motor.face(body, SurfaceApproach.yaw(body.position(), target));
        boolean leap = (climbingBank || body.horizontalCollision) && body.isInWaterOrBubble()
                && (body.getFluidHeight(FluidTags.WATER) < LEAP_OVER || climbingBank && body.horizontalCollision)
                && body.level().noCollision(body, body.getBoundingBox().move(v.x, 1.05, v.z));
        double vy = leap ? (climbingBank && body.onGround() ? 0.42 : LEAP) : body.getDeltaMovement().y;
        Motor.velocity(body, new Vec3(v.x, vy, v.z), "wade_across");
    }

    private static double horizontalDist(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static boolean isShallow(Level level, BlockPos cell) {
        if (!level.hasChunkAt(cell) || !level.getFluidState(cell).is(FluidTags.WATER)) return false;
        var above = cell.above();
        var below = cell.below();
        return level.hasChunkAt(above) && level.getFluidState(above).isEmpty()
                && level.getBlockState(above).getCollisionShape(level, above).isEmpty()
                && level.hasChunkAt(below) && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    private static boolean dryStand(Level level, BlockPos pos) {
        var below = pos.below();
        return level.hasChunkAt(pos) && level.hasChunkAt(below)
                && level.getFluidState(pos).isEmpty() && level.getFluidState(below).isEmpty()
                && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    @Override public String startDetail() {
        return "steps=" + route.size() + " far=" + GameplayLog.at(Vec3.atBottomCenterOf(farBank))
                + " maxWet=" + Math.round(maxWetness);
    }
}
