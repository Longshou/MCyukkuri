package io.github.longshou.mcyukkuri.motor;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;

/**
 * Shared flight steering with a bounded yaw turn. Vanilla FlyingMoveControl yaws to its wanted point at 90 deg/tick, so a
 * flier that changes heading (circling back after a pass, pulling out of a stoop, hovering in beside a prey) whips round
 * within two or three ticks; this control keeps every commanded turn to {@link #TURN_RATE} instead. A flier that wants its
 * body held on a watched target while it drifts, hovers or backs off commands {@link #holdFacing}; one that only wants
 * its turns smoothed commands {@link #limitTurn}. Both are per-tick commands, never stale state; a tick with neither
 * behaves like vanilla.
 */
public final class FlightMoveControl extends FlyingMoveControl {
    /** Degrees per tick: a half turn takes 12 ticks (0.6 s), slow enough to read as banking and quick enough to follow a
     *  crawling or walking prey. */
    static final float TURN_RATE = 15.0F;

    private int facingTick = -1, limitTick = -1;
    private float facingYaw;

    public FlightMoveControl(Mob mob, int maxTurn, boolean hoversInPlace) {
        super(mob, maxTurn, hoversInPlace);
    }

    /** Hold the body's yaw on {@code yaw} for this tick's flight step. */
    void holdFacing(float yaw) {
        this.facingYaw = yaw;
        this.facingTick = mob.tickCount;
    }

    /** Bound this tick's turn toward the flight goal to {@link #TURN_RATE}. */
    void limitTurn() {
        this.limitTick = mob.tickCount;
    }

    boolean holdingFacing() {
        return facingTick == mob.tickCount;
    }

    float heldFacing() {
        return facingYaw;
    }

    @Override
    public void tick() {
        float previous = mob.getYRot();
        super.tick();
        // The body yaw is written once per tick, by Motor.flightBodyTurn from the same held facing.
        if (holdingFacing()) {
            mob.setYRot(rotlerp(previous, facingYaw, TURN_RATE));
        } else if (limitTick == mob.tickCount) {
            mob.setYRot(rotlerp(previous, mob.getYRot(), TURN_RATE));
        }
    }
}
