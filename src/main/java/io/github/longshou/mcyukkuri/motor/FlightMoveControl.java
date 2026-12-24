package io.github.longshou.mcyukkuri.motor;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;

/**
 * Shared flight steering with a bounded yaw turn. Vanilla FlyingMoveControl yaws to its wanted point at 90 deg/tick, so a
 * flier that changes heading (taking off, circling back after a pass, pulling out of a stoop, landing) whips round within
 * two or three ticks; this control keeps every turn to {@link #TURN_RATE} instead, and one that comes down on a point
 * right under it turns to no side of it. A flier that wants its body held on a watched target while it drifts, hovers or
 * backs off commands {@link #holdFacing}, a per-tick command, never stale state.
 */
public final class FlightMoveControl extends FlyingMoveControl {
    /** Degrees per tick: a half turn takes 12 ticks (0.6 s), slow enough to read as banking and quick enough to follow a
     *  crawling or walking prey. */
    static final float TURN_RATE = 15.0F;
    /** A wanted point within this many blocks of the body's middle has no side to turn to. */
    private static final double UNDER = .25;

    private int facingTick = -1;
    private float facingYaw;

    public FlightMoveControl(Mob mob, int maxTurn, boolean hoversInPlace) {
        super(mob, maxTurn, hoversInPlace);
    }

    /** Hold the body's yaw on {@code yaw} for this tick's flight step. */
    void holdFacing(float yaw) {
        this.facingYaw = yaw;
        this.facingTick = mob.tickCount;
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
        double dx = wantedX - mob.getX(), dz = wantedZ - mob.getZ();
        super.tick();
        // The body yaw is written once per tick, by Motor.flightBodyTurn from the same held facing.
        if (holdingFacing()) mob.setYRot(rotlerp(previous, facingYaw, TURN_RATE));
        else if (dx * dx + dz * dz < UNDER * UNDER) mob.setYRot(previous);
    }

    @Override protected float rotlerp(float from, float to, float maxTurn) {
        return super.rotlerp(from, to, Math.min(maxTurn, TURN_RATE));
    }
}
