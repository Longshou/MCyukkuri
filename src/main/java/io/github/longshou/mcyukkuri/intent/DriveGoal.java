package io.github.longshou.mcyukkuri.intent;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.world.entity.ai.goal.Goal;

/** A vanilla executor. Constructed during Mob registration, before the body's Drive component exists. */
public abstract class DriveGoal extends Goal implements Drive.Executor, ExecutorGate.Body<Drive.Executor> {
    private final ExecutorGate<Drive.Executor> gate;

    protected DriveGoal(YukkuriEntity body) {
        gate = new ExecutorGate<>(this, body::drive, this);
    }

    protected abstract boolean eligible();
    protected abstract List<Desire> wants();
    protected boolean interruptible() { return true; }

    /** Whether this executor currently owns the body's committed drive choice. */
    protected final boolean committed() { return gate.committed(); }

    /** Shared rule: a running executor stays eligible while {@link #stillValid()} holds; otherwise {@code canStart}. */
    protected final boolean keepRunningOr(BooleanSupplier canStart) {
        return ExecutorGate.keepRunningOr(gate.committed(), this::stillValid, canStart);
    }

    @Override public final Goal goal() { return this; }
    @Override public final List<Desire> offers() { return eligible() ? wants() : List.of(); }
    @Override public boolean busy() { return false; }
    @Override public final boolean canUse() { return gate.canUse(eligible()); }
    @Override public final boolean canContinueToUse() { return gate.canContinueToUse(eligible()); }
    @Override public final boolean requiresUpdateEveryTick() { return true; }
    @Override public final boolean isInterruptable() { return gate.isInterruptable(interruptible()); }
    @Override public final void start() { gate.start(); }
    @Override public final void tick() { gate.tick(eligible()); }
    @Override public final void stop() { gate.stop(); }
    @Override public final Chooser.SwitchTry tryBeginForSwitch(Chooser.Offer<Drive.Executor> offer) { return gate.tryBegin(offer); }
    @Override public final void cancelPendingSwitch(String reason) { gate.cancelPending(reason); }
}
