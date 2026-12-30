package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** TEMPORARY in-game check of wp-leap-1230; never committed. */
@EventBusSubscriber(modid = "mcyukkuri")
public final class ZzLeapHarness {
    private static final class Trial implements MotorOwner {
        IntentRunner walk;
        WaysOver.Way way;
        Action action;
        YukkuriEntity body;
        int until;

        @Override public String ownerId() { return "leaptest"; }
        @Override public boolean active() { return body.tickCount < until; }
    }

    private static final Map<UUID, Trial> TRIALS = new HashMap<>();

    @SubscribeEvent
    public static void tick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof YukkuriEntity body) || body.level().isClientSide || !body.getTags().contains("scn_leaptest")) return;
        var trial = TRIALS.computeIfAbsent(body.getUUID(), id -> new Trial());
        trial.body = body;
        BodyDriver.deciding(true);
        try {
            if (trial.way == null) {
                if (body.tickCount % 40 != 0) return;
                var food = body.level().getEntitiesOfClass(ItemEntity.class, body.getBoundingBox().inflate(16)).stream().findFirst().orElse(null);
                if (food == null) return;
                var ways = WaysOver.find(body, food.position());
                var charge = BodyAbility.charge(body);
                GameplayLog.event(body, "leaptest", "charge={}..{} reach={} courage={} refusal={}", charge.low(), charge.high(), charge.reach(), BodyAbility.courage(body), BodyAbility.chargeRefusal(body));
                GameplayLog.event(body, "leaptest", "ways={} at={} food={} energy={}", ways.stream().map(w -> w.kind() + "@" + w.stand() + "/" + w.cost()).toList(),
                        body.position(), food.position(), body.life().energy());
                if (ways.isEmpty()) return;
                trial.way = ways.getFirst();
                trial.until = body.tickCount + 400;
                trial.walk = new IntentRunner(body, new GoTo("leaptest", body, trial.way.stand(), body.level().getGameTime() + 400), "leaptest");
                trial.walk.start();
            }
            if (trial.walk != null) {
                trial.walk.tick();
                var result = trial.walk.result();
                if (result == IntentRunner.Result.RUNNING) return;
                GameplayLog.event(body, "leaptest", "walk {} at={} stand={}", result, body.position(), trial.way.stand());
                trial.walk = null;
                if (result != IntentRunner.Result.DONE) { trial.way = null; return; }
            }
            if (trial.action == null) {
                var action = trial.way.action().get();
                if (body.motor().run(trial, action)) trial.action = action;
                else { GameplayLog.event(body, "leaptest", "refused {}", trial.way.kind()); trial.way = null; }
                return;
            }
            if (body.motor().current() != trial.action) {
                GameplayLog.event(body, "leaptest", "over {} at={}", trial.way.kind(), body.position());
                trial.way = null;
                trial.action = null;
            }
        } finally {
            BodyDriver.deciding(false);
        }
    }
}
