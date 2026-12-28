package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.EcologyMovement;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import net.minecraft.world.entity.LivingEntity;

/**
 * Shared one-shot strike wind-up for close blows (guarding, self-defense, sanction, bullying).
 * Starts a non-looping {@code lunge_ram} while holding the attacker halted and turned to its target,
 * and signals {@link StrikeCheck.Windup#IMPACT} when the clip reaches its authored {@code impact} marker.
 */
public final class StrikeWindup {
    private static final ClipMarkers.Clip RAM = ClipMarkers.of(YukkuriAction.LUNGE_RAM.id());
    public static final int IMPACT_TICKS = RAM.ticks("impact");
    /** Remaining recoil ticks after impact so the next attempt never restarts a lunge mid-recoil. */
    public static final int RECOVERY_TICKS = Math.max(1, RAM.length() - IMPACT_TICKS);

    private LivingEntity target;
    private long impactAt;
    private boolean driveOff;

    public boolean active() { return target != null; }
    public boolean isDriveOff() { return driveOff; }

    public void cancel() {
        target = null;
        impactAt = 0;
        driveOff = false;
    }

    /** Halt and face {@code victim} before starting the caller's {@code Performances.play} call (keeps semantic literal at call site). */
    public boolean prepare(YukkuriEntity attacker, LivingEntity victim) {
        if (victim == null || !victim.isAlive() || victim.isRemoved() || victim.level() != attacker.level()) return false;
        EcologyMovement.halt(attacker);
        SurfaceApproach.face(attacker, SurfaceApproach.yaw(attacker.position(), victim.position()));
        attacker.getLookControl().setLookAt(victim, 30, 30);
        return true;
    }

    /** Arm the impact timer after the caller's {@code Performances.play} call returned true. */
    public void commit(YukkuriEntity attacker, LivingEntity victim, boolean driveOff) {
        target = victim;
        impactAt = attacker.level().getGameTime() + IMPACT_TICKS;
        this.driveOff = driveOff;
    }

    /** Advance one tick while keeping the attacker halted and turned toward the target. Clears state on IMPACT or ABORTED. */
    public StrikeCheck.Windup tick(YukkuriEntity attacker, LivingEntity expected) {
        boolean valid = target != null && target == expected && target.isAlive() && !target.isRemoved()
                && target.level() == attacker.level();
        var stage = StrikeCheck.windupStage(attacker.level().getGameTime(), impactAt, valid);
        if (stage == StrikeCheck.Windup.ABORTED) {
            cancel();
            return stage;
        }
        EcologyMovement.halt(attacker);
        SurfaceApproach.face(attacker, SurfaceApproach.yaw(attacker.position(), target.position()));
        attacker.getLookControl().setLookAt(target, 30, 30);
        if (stage == StrikeCheck.Windup.IMPACT) cancel();
        return stage;
    }
}
