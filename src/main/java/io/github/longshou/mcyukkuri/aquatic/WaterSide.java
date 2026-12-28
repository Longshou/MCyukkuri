package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Missing the water with no hull to get onto it (none, or the way to it failed): she says so, asking whoever is by, looks for calm
 * water and makes do sitting at its edge. With none in reach it ends exhausted, and only moving on makes her look again.
 */
final class WaterSide implements Intent {
    private static final int DEADLINE = 1800, SIT = 600;
    /** How far (blocks) she looks for water. */
    static final int LOOK = 24;

    private final YukkuriEntity body;
    private final long started;
    private Waters.Edge edge;
    private boolean sat;
    /** Whether it is time she said it again. */
    private final BooleanSupplier speaks;

    WaterSide(YukkuriEntity body, BooleanSupplier speaks) {
        this.body = body;
        this.speaks = speaks;
        this.started = body.level().getGameTime();
    }

    @Override public String id() { return "water_side"; }
    @Override public long deadline() { return started + DEADLINE; }
    @Override public boolean satisfied() { return sat; }
    @Override public List<Method> methods() { return List.of(Plan.of("to_the_water", this::derive)); }

    private List<Supplier<Step>> derive() {
        AquaticLife.noteStranded(body);
        if (edge == null) {
            if (speaks.getAsBoolean() && Performances.play(body, "anger.request_voice", Facts.of("want_water_home").band("water")))
                GameplayLog.event(body, "aquatic", "water_side says want_water_home");
            edge = Waters.edges(body, body.position(), LOOK, false).stream()
                    .min(Comparator.comparingDouble(e -> body.distanceToSqr(e.stand(body.getBbWidth())))).orElse(null);
            GameplayLog.event(body, "aquatic", "water_side water={}", edge == null ? "none" : edge.water().toShortString());
            if (edge == null) return null;
        }
        var stand = edge.stand(body.getBbWidth());
        if (!SurfaceApproach.arrived(body, stand)) return List.of(() -> new Step.Do(new Walk(stand)));
        var water = edge.water().getCenter();
        return List.of(() -> new Step.Do(new Face(SurfaceApproach.yaw(body.position(), water))), () -> {
            long end = body.level().getGameTime() + SIT;
            return new Step.Wait(() -> sat = body.level().getGameTime() >= end, SIT + 20, "");
        });
    }

    @Override public void ended(IntentRunner.Result result) {
        if (result != IntentRunner.Result.DONE) GameplayLog.event(body, "aquatic", "water_side end result={}", result);
    }
}
