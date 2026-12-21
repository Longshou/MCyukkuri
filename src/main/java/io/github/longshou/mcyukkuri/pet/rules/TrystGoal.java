package io.github.longshou.mcyukkuri.pet.rules;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.EnumSet;
import java.util.List;

/** Calling at the yard and responding to a real invitation compete through Drive. */
public final class TrystGoal extends DriveGoal {
    private final YukkuriEntity body;

    public TrystGoal(YukkuriEntity body) {
        super(body);
        this.body = body;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    static double trystWant(boolean active, double attached, double bold, double patient, double boredom) {
        return (active ? 60 : 48) + 12 * Math.clamp(attached, 0, 1) + 8 * Math.clamp(bold, 0, 1)
                - 6 * Math.clamp(patient, 0, 1) + 6 * Math.clamp(boredom / 100.0, 0, 1);
    }

    private Elopement departure() { return body.pet().conscience().departure; }

    @Override protected boolean eligible() {
        return !body.pet().care().walk().towed() && keepRunningOr(() -> departure().canOffer());
    }

    @Override protected List<Desire> wants() {
        if (!eligible()) return List.of();
        var t = body.life().personality().temperament();
        boolean running = !"idle".equals(departure().offerState());
        double want = trystWant(running, t.attached(), 1 - t.timid(), t.patient(), body.dailyLife().boredom());
        return List.of(Desire.offer("rules", "tryst", null, want, 0, Tier.ORDINARY,
                () -> List.of(body.blockPosition(), departure().offerState()), () -> "tryst"));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!departure().choose()) return false;
        departure().start();
        return true;
    }

    @Override public boolean stillValid() { return departure().continues(); }

    @Override public Step advance() {
        departure().tick();
        return departure().continues() ? Step.RUNNING : Step.DONE;
    }

    @Override public void end(String reason) { departure().stop(); }
}
