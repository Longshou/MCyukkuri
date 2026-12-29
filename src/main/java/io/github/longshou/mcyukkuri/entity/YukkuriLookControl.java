package io.github.longshou.mcyukkuri.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.LookControl;

/**
 * Shared head-look controller keeping head yaw inside {@code bodyYaw ± maxHeadYRot} before rotating
 * (preventing the back-seam snap when tracking behind the body), holding the chosen shoulder across
 * the ±180° seam, holding glances past vanilla's 2-tick snap-back, and letting explicit body turns
 * clear stale look targets from earlier ticks.
 */
public final class YukkuriLookControl extends LookControl {
    /** Degrees off straight-behind where a head already turned to one shoulder keeps that shoulder. */
    private static final float BACK_HOLD_DEG = 15f;
    private static final float SHOULDER_ENGAGED_DEG = 20f;
    /** Minimum gaze hold (ticks) so one-shot looks do not rubber-band back after vanilla's 2-tick cooldown. */
    private static final int MIN_HOLD_TICKS = 10;
    private int lastSetTick = Integer.MIN_VALUE;
    private boolean lastWriteGoal;
    private boolean writingAddress;
    private boolean writingIdle;

    public YukkuriLookControl(Mob mob) {
        super(mob);
    }

    @Override
    public void setLookAt(double x, double y, double z, float yMaxRotSpeed, float xMaxRotAngle) {
        super.setLookAt(x, y, z, yMaxRotSpeed, xMaxRotAngle);
        if (lookAtCooldown > 0 && lookAtCooldown < MIN_HOLD_TICKS) {
            lookAtCooldown = MIN_HOLD_TICKS;
        }
        lastSetTick = mob.tickCount;
        lastWriteGoal = !writingAddress && !writingIdle;
    }

    /** Writes an addressee look without claiming active goal look ownership. */
    public void setAddressLookAt(Entity target, float yMaxRotSpeed, float xMaxRotAngle) {
        writingAddress = true;
        try {
            setLookAt(target, yMaxRotSpeed, xMaxRotAngle);
        } finally {
            writingAddress = false;
        }
    }

    /** Runs an incidental idle look goal so its {@code setLookAt} does not claim non-idle goal ownership. */
    public void runAsIdle(Runnable action) {
        boolean prev = writingIdle;
        writingIdle = true;
        try {
            action.run();
        } finally {
            writingIdle = prev;
        }
    }

    /** Writes a low-priority steering/idle look without claiming non-idle goal ownership. */
    public void setIdleLookAt(double x, double y, double z) {
        runAsIdle(() -> setLookAt(x, y, z));
    }

    /** True while a live look target is still held (false while relaxing back toward body yaw). */
    public boolean hasActiveLook() {
        return lookAtCooldown > 0;
    }

    /** True while a non-address, non-idle goal look is actively held. */
    public boolean activeGoalLook() {
        return lastWriteGoal && lookAtCooldown > 0;
    }

    /** Clears a stale non-goal look left over from an earlier tick so an explicit body turn is not pulled back. */
    public void clearStaleLook() {
        // Keep active goal looks and looks refreshed within the last tick so ongoing turns do not snap pitch/yaw back mid-look.
        if (lookAtCooldown > 0 && lastSetTick < mob.tickCount - 1 && !lastWriteGoal) {
            lookAtCooldown = 0;
            lastWriteGoal = false;
        }
    }

    @Override
    public void tick() {
        if (resetXRotOnTick()) {
            mob.setXRot(0.0F);
        }
        if (lookAtCooldown > 0) {
            lookAtCooldown--;
            getYRotD().ifPresent(want -> mob.yHeadRot = rotateTowards(mob.yHeadRot, clampTargetYaw(want), yMaxRotSpeed));
            getXRotD().ifPresent(want -> mob.setXRot(rotateTowards(mob.getXRot(), want, xMaxRotAngle)));
        } else {
            lastWriteGoal = false;
            mob.yHeadRot = rotateTowards(mob.yHeadRot, mob.yBodyRot, 10.0F);
        }
        clampHeadRotationToBody();
    }

    private float clampTargetYaw(float want) {
        float max = mob.getMaxHeadYRot();
        float rel = Mth.wrapDegrees(want - mob.yBodyRot);
        float headRel = Mth.wrapDegrees(mob.yHeadRot - mob.yBodyRot);
        if (Math.abs(rel) > 180f - BACK_HOLD_DEG && Math.abs(headRel) > SHOULDER_ENGAGED_DEG) {
            rel = Math.copySign(max, headRel);
        } else {
            rel = Mth.clamp(rel, -max, max);
        }
        return mob.yBodyRot + rel;
    }
}
