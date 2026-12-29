package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;

/**
 * Sheltering from rain without leaving the hat boat: paddle to the nearest calm water cell under overhanging leaves, a bank
 * overhang or a roof, then drift dry there until the rain clears, thunder frightens her ashore, or the cover stops keeping rain off.
 */
final class ShelterAfloat implements Intent {
    private static final int DEADLINE = 2400;
    private static final double ARRIVE = .8;
    static final double ARRIVE_DRY = .10;

    private final YukkuriEntity body;
    private final BlockPos berth;
    private final long started;
    private final double startDist;

    ShelterAfloat(YukkuriEntity body, BlockPos berth) {
        this.body = body;
        this.berth = berth;
        this.started = body.level().getGameTime();
        var hat = AquaticLife.hat(body);
        this.startDist = hat == null || berth == null ? 0
                : Waters.surface(body.level(), berth).subtract(hat.position()).horizontalDistance();
    }

    BlockPos berth() { return berth; }
    @Override public String id() { return "shelter_afloat"; }
    @Override public long deadline() { return started + DEADLINE; }
    @Override public Commitment commitment() { return Commitment.SOFT; }
    @Override public double progress() {
        var hat = AquaticLife.hat(body);
        if (hat == null || berth == null) return 0;
        double dist = Waters.surface(body.level(), berth).subtract(hat.position()).horizontalDistance();
        if (!body.life().rainOnBody() && dist <= ARRIVE) return 1.0;
        return DriveMath.wayCovered(startDist, dist);
    }
    @Override public boolean satisfied() {
        return !AquaticLife.rain(body) && !body.life().rainOnBody()
                || body.status().reactions().weather().thunderFrightened(body.level().getGameTime());
    }
    @Override public List<Method> methods() { return List.of(Plan.of("paddle_to_cover", this::derive)); }

    private List<Supplier<Step>> derive() {
        var hat = AquaticLife.hat(body);
        if (!AquaticLife.aboard(body, hat) || !AquaticLife.afloat(hat) || berth == null) return null;
        var reseat = Ferry.reseat(body, hat);
        if (reseat != null) return reseat;
        var seat = Ferry.seat(body, hat);
        if (seat != null) return seat;
        if (!Waters.shelteredWater(hat, body, berth)) return null;
        double dist = Waters.surface(body.level(), berth).subtract(hat.position()).horizontalDistance();
        boolean wetNow = body.life().rainOnBody();
        double stop = wetNow ? ARRIVE_DRY : ARRIVE;
        if (dist > stop) {
            var route = Waters.route(hat, berth);
            Waters.log(hat, body, berth, route, "shelter_afloat");
            if (route.isEmpty()) return null;
            return List.of(() -> new Step.Do(new Paddle(Waters.leg(hat, route), stop)));
        }
        if (wetNow) return null;
        GameplayLog.limited(body, "aquatic", "shelter_afloat.dry", 600,
                "sheltered afloat under cover berth={} hat={} wetness={}",
                berth.toShortString(), hat.getUUID(), Math.round(body.life().wetness()));
        return List.of(() -> new Step.Wait(
                () -> satisfied() || body.life().rainOnBody() || !Waters.shelteredWater(hat, body, berth),
                DEADLINE, Behaviors.BOAT_DRIFT));
    }

    @Override public void ended(IntentRunner.Result result) {
        if (result != IntentRunner.Result.DONE) {
            GameplayLog.event(body, "aquatic", "shelter_afloat end result={} berth={}", result, berth == null ? "none" : berth.toShortString());
        }
    }
}
