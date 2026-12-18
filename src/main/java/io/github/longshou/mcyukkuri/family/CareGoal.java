package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;

/** Each care provider executes only the offer chosen for this body. The receiver has its own goal. */
public final class CareGoal extends Goal implements Drive.Executor {
    public interface Work {
        List<Desire> offers();
        boolean startCare(String need, YukkuriEntity target);
        boolean canContinue();
        boolean inContact();
        void tickGoal();
        void stop();
    }

    private final YukkuriEntity body;
    private final Supplier<Work> work;
    private long fullPassTick = Long.MIN_VALUE;

    public CareGoal(YukkuriEntity body, Supplier<Work> work) {
        this.body = body;
        this.work = work;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public static Desire offer(YukkuriEntity actor, YukkuriEntity target, String need, double pressure, boolean urgent) {
        return Desire.offer("care", need, target.getUUID(), pressure, actor.distanceTo(target),
                urgent ? Tier.URGENT : Tier.ORDINARY,
                () -> List.of(actor.blockPosition(), target.blockPosition(), target.getVehicle() == null ? -1 : target.getVehicle().getId()),
                () -> need + " target=" + target.getUUID());
    }

    @Override public Goal goal() { return this; }
    @Override public List<Desire> offers() {
        var held = body.drive().held();
        if (held != null && held.executor() == this && stillValid()) return List.of(held.desire());
        return work.get().offers();
    }
    @Override public boolean stillValid() { return work.get().canContinue(); }
    @Override public boolean busy() { return work.get().inContact() && !BehaviorContinuity.emergency(body); }
    @Override public boolean isInterruptable() { return !busy(); }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    @Override public boolean canUse() {
        fullPassTick = body.level().getGameTime();
        return body.drive().selected(this);
    }
    @Override public boolean canContinueToUse() {
        fullPassTick = body.level().getGameTime();
        return body.drive().continues(this);
    }
    private void startWinner() {
        if (body.motor().current() != null) return;
        var offer = body.drive().nextToStart(this);
        if (offer == null) return;
        var target = ((ServerLevel) body.level()).getEntity((UUID) offer.desire().target());
        if (target instanceof YukkuriEntity peer && work.get().startCare(offer.desire().intentId(), peer)) {
            body.drive().commit(this, offer);
            GameplayLog.event(body, "care", "start need={} target={}", offer.desire().intentId(), peer.getUUID());
        } else body.drive().urgent();
    }
    @Override public void tick() {
        if (body.drive().activeGoal() == this && (!stillValid() || body.drive().shouldRelease(this) != null)) stop();
        if (body.drive().held() == null && fullPassTick == body.level().getGameTime()) startWinner();
        if (body.drive().activeGoal() == this) work.get().tickGoal();
    }
    @Override public void stop() {
        if (body.drive().activeGoal() != this) return;
        work.get().stop();
        body.drive().released(this);
    }
}
