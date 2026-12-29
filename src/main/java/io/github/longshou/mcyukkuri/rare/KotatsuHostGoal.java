package io.github.longshou.mcyukkuri.rare;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import java.util.List;

/** A kotatsu Marisa asked for her stew stands still, table towards the one that asks, until it has its answer and has got what she gave. */
public final class KotatsuHostGoal extends DriveGoal {
    private final YukkuriEntity owner;

    public KotatsuHostGoal(YukkuriEntity owner) {
        super(owner);
        this.owner = owner;
    }

    @Override protected boolean eligible() { return owner.kotatsu().guest() != null && !owner.isPassenger() && !owner.isPanicking() && !owner.life().isSleeping(); }

    @Override protected List<Desire> wants() {
        var guest = owner.kotatsu().guest();
        // The kinder she is, the less else calls her away from it.
        double want = 50 + 30 * owner.life().personality().temperament().caring();
        return List.of(Desire.offer("life", "kotatsu_host", guest.getUUID(), want, 0, Tier.ORDINARY,
                () -> List.of(guest.getUUID(), owner.kotatsu().batch()), () -> "guest=" + guest.getUUID()));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return owner.kotatsu().guest() != null; }

    @Override public boolean stillValid() { return eligible(); }

    @Override public Step advance() {
        var guest = owner.kotatsu().guest();
        SurfaceApproach.stopWalking(owner);
        owner.getLookControl().setLookAt(guest, 30, 30);
        SurfaceApproach.face(owner, SurfaceApproach.yaw(owner.position(), guest.position()));
        return Step.RUNNING;
    }

    @Override public void end(String reason) {}
}
