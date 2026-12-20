package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import net.minecraft.world.entity.LivingEntity;

/** One tick-by-tick player-operated ground roll driven through the motor owner. */
public final class OperationRoll implements Action {
    public static final String ID = "operation_roll";
    private final LivingEntity operator;

    public OperationRoll(LivingEntity operator) {
        this.operator = operator;
    }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        if (!body.isAlive() || body.isPassenger() || body.isInWaterOrBubble() || body.isOnFire())
            return Feasibility.of(Reason.NO_SUPPORT, 0, "roll_unsupported");
        if (!operator.isAlive() || operator.level() != body.level())
            return Feasibility.of(Reason.TARGET_GONE, 0, "operator_gone");
        return Feasibility.pass();
    }

    @Override public void start(YukkuriEntity body) {
        body.getNavigation().stop();
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (!body.isAlive() || body.isPassenger() || body.isInWaterOrBubble() || body.isOnFire())
            return Outcome.of(Reason.NO_SUPPORT, 0, "roll_unsupported");
        if (!operator.isAlive() || operator.level() != body.level())
            return Outcome.of(Reason.TARGET_GONE, 0, "operator_gone");
        if (!body.operations().rolling())
            return new Outcome.Done("operation_ended");
        var forward = body.position().subtract(operator.position()).multiply(1, 0, 1);
        if (forward.lengthSqr() < 1e-6) forward = operator.getLookAngle().multiply(1, 0, 1);
        if (forward.lengthSqr() > 1e-6) forward = forward.normalize();
        Motor.move(body, forward.scale(.045).add(0, -.04, 0), ID);
        return new Running(body.operations().rollRemaining(), TravelMode.PASS);
    }

    @Override public String startDetail() { return "operator=" + operator.getUUID(); }
}
