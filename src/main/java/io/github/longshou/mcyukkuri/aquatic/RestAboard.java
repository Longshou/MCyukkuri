package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.function.Supplier;

/**
 * Daytime rest on the hull: the water is where she rests, so a tired body asks the life layer for the same carrier rest the
 * night uses ({@code askCarrierRest}, {@link NightRest}); with no way to food either ({@code stranded}) hunger alone does not
 * refuse or cut it short. The fatigue goal then
 * lays her down on the seat and restores her energy over the real sleep, not a string of hunger-cut naps. Done when the ask
 * is made (the life layer's own rest then plays out); until the hull lies still and she is ready she waits once, to the
 * deadline ({@link MooredRest}).
 */
final class RestAboard implements Intent {
    /** One day's wait at most (ticks, as {@link NightRest}). */
    private static final int DEADLINE = 2400;

    private final YukkuriEntity body;
    private final long started;
    /** No way to food either, so hunger alone does not refuse or cut the rest. */
    private final boolean stranded;

    RestAboard(YukkuriEntity body, boolean stranded) {
        this.body = body;
        this.stranded = stranded || body.life().energy() <= 0;
        this.started = body.level().getGameTime();
    }

    @Override public String id() { return "rest_aboard"; }
    @Override public long deadline() { return started + DEADLINE; }
    @Override public boolean satisfied() { return body.life().carrierRestOpen(); }
    @Override public List<Method> methods() { return List.of(Plan.of("rest_aboard", this::derive)); }

    private List<Supplier<Step>> derive() {
        var ridden = AquaticLife.riding(body);
        var hat = ridden != null ? ridden
                : body.getRootVehicle() instanceof io.github.longshou.mcyukkuri.headwear.PlacedHatEntity root && AquaticLife.afloat(root) ? root : null;
        if (!AquaticLife.afloat(hat) || !AquaticLife.aboard(body, hat)) return null;
        return MooredRest.steps(body, hat, stranded, "rest_aboard", "", deadline(), this::satisfied);
    }

    @Override public void ended(IntentRunner.Result result) {
        if (result != IntentRunner.Result.DONE) GameplayLog.event(body, "aquatic", "rest_aboard end result={}", result);
    }
}
