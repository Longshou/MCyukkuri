package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;

/** Each care provider executes only the offer chosen for this body. The receiver has its own goal. */
public final class CareGoal extends DriveGoal {
    public interface Work {
        List<Desire> offers();
        boolean startCare(String need, YukkuriEntity target);
        boolean canContinue();
        boolean inContact();
        default boolean refusesWhenDeclined() { return false; }
        default double progress() { return 0; }
        void tickGoal();
        void stop();
    }

    private final YukkuriEntity body;
    private final Supplier<Work> work;

    public CareGoal(YukkuriEntity body, Supplier<Work> work) {
        super(body);
        this.body = body;
        this.work = work;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public static Desire offer(YukkuriEntity actor, YukkuriEntity target, String need, double pressure, boolean urgent) {
        boolean areaSearch = "gather_leaves".equals(need);
        return Desire.offer("care", need, target.getUUID(), pressure, actor.distanceTo(target),
                urgent ? Tier.URGENT : Tier.ORDINARY,
                () -> {
                    var at = actor.blockPosition();
                    // Leaf gathering scans an 8-block radius around the parent, so refusal follows the cell rather than one step.
                    if (areaSearch) return List.of((at.getX() >> 3) + "," + (at.getZ() >> 3));
                    return List.of(at, target.blockPosition(), target.getVehicle() == null ? -1 : target.getVehicle().getId());
                },
                () -> need + " target=" + target.getUUID());
    }

    @Override protected boolean eligible() { return true; }

    @Override protected List<Desire> wants() {
        var held = body.drive().held();
        if (held != null && held.executor() == this && stillValid()) return List.of(held.desire());
        return work.get().offers();
    }

    @Override public Commitment commitment() {
        var current = work.get();
        return current.inContact() ? Commitment.HARD : committed() && current.canContinue() ? Commitment.SOFT : Commitment.NONE;
    }
    @Override public double progress() { return work.get().progress(); }
    @Override public boolean refusesWhenDeclined() { return work.get().refusesWhenDeclined(); }
    @Override public boolean stillValid() { return work.get().canContinue(); }
    @Override public boolean busy() { return work.get().inContact() && !BehaviorContinuity.emergency(body); }
    /** A body on its way somewhere can turn to one that needs it at any step; one in the middle of any other act finishes that first. */
    @Override public boolean canCommit() { return body.motor().current() == null || body.motor().current() instanceof Walk; }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var target = ((ServerLevel) body.level()).getEntity((UUID) offer.desire().target());
        if (!(target instanceof YukkuriEntity peer) || !work.get().startCare(offer.desire().intentId(), peer)) return false;
        GameplayLog.event(body, "care", "start need={} target={}", offer.desire().intentId(), peer.getUUID());
        return true;
    }

    @Override public ExecutorGate.Step advance() {
        var current = work.get();
        current.tickGoal();
        return current.canContinue() ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
    }

    @Override public void end(String reason) { work.get().stop(); }
}
