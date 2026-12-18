package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.function.Supplier;

/**
 * Daytime rest on a hull she cannot leave (AGENTS 失败要真实: a tired body needs a real, visible way out). She has no grounded
 * rest by day and her shore way is closed (the bank refused her, or she has none to try), so she asks the life layer for the
 * same carrier rest the night uses ({@code askCarrierRest}, {@link NightRest}), with hunger alone not refusing or cutting it
 * short (she cannot reach food either, {@code readyForCarrierRest(true)}/{@code askCarrierRest(true)}); the fatigue goal then
 * lays her down on the seat and restores her energy over the real sleep, not a string of hunger-cut naps. Done when the ask
 * is made (the life layer's own rest then plays out); with the hull not lying still, a bounded look ends the wait (not a
 * failure) and the next one asks again.
 */
final class RestAboard implements Intent {
    /** One day's wait at most (ticks, as {@link NightRest}); one look at whether the hull has settled. */
    private static final int DEADLINE = 2400, LOOK = 200;

    private final YukkuriEntity body;
    private final long started;

    RestAboard(YukkuriEntity body) {
        this.body = body;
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
        if (Waters.moored(hat) && body.life().readyForCarrierRest(true)) {
            body.life().askCarrierRest(true);
            GameplayLog.event(body, "aquatic", "rest_aboard asked hat={} at={} energy={}", hat.getUUID(), GameplayLog.at(hat.position()),
                    Math.round(body.life().energy()));
            return List.of(() -> new Step.Wait(this::satisfied, 40, Behaviors.BOAT_DRIFT));
        }
        // she waits for the hull to lie still and the body to be ready; a look that finds neither ends the wait (not a failure), the
        // next one asks again, exactly as the night rest does
        GameplayLog.limited(body, "aquatic", "rest_aboard.wait", 400, "rest_aboard waiting moored={} hold={}", Waters.moored(hat),
                String.valueOf(body.life().carrierRestHold()));
        long until = body.level().getGameTime() + LOOK;
        return List.of(() -> new Step.Wait(() -> body.level().getGameTime() >= until || Waters.moored(hat) && body.life().readyForCarrierRest(true),
                LOOK + 20, Behaviors.BOAT_DRIFT));
    }

    @Override public void ended(IntentRunner.Result result) {
        if (result != IntentRunner.Result.DONE) GameplayLog.event(body, "aquatic", "rest_aboard end result={}", result);
    }
}
