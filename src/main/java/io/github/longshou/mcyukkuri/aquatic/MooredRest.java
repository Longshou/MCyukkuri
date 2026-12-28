package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The one moored-rest request of a body aboard a hull ({@link NightRest}, {@link RestAboard}): once the hull lies still and the body
 * is ready it asks the life layer for the carrier rest; until then it waits once, to the intent's own absolute deadline, for exactly
 * that. There is no periodic look, so a wait is never re-entered.
 */
final class MooredRest {
    /** Brief settle window (ticks) for a hull gliding down from a stroke; never waits a whole day (2400 ticks). */
    private static final int SETTLE_WAIT = 80;

    private MooredRest() {}

    /** {@code strandedHunger}: hunger alone does not refuse or cut the rest (she cannot reach food either). */
    static List<Supplier<Step>> steps(YukkuriEntity body, PlacedHatEntity hat, boolean strandedHunger, String id, String detail,
            long deadline, BooleanSupplier asked) {
        boolean skipHunger = strandedHunger || body.life().energy() <= 0;
        BooleanSupplier ready = () -> Waters.restable(hat) && body.life().readyForCarrierRest(skipHunger);
        if (ready.getAsBoolean()) {
            body.life().askCarrierRest(strandedHunger);
            GameplayLog.event(body, "aquatic", "{} asked {}hat={} at={} energy={}", id, detail, hat.getUUID(), GameplayLog.at(hat.position()),
                    Math.round(body.life().energy()));
            return List.of(() -> new Step.Wait(asked, 40, Behaviors.BOAT_DRIFT));
        }
        // Only wait briefly when the hull is gliding down; if her own body cannot rest now, end cleanly instead of hanging 2400 ticks.
        if (!body.life().readyForCarrierRest(skipHunger) || Waters.floatCell(hat) == null) {
            GameplayLog.limited(body, "aquatic", id + ".hold", 400, "{} declined {}restable={} hold={}", id, detail, Waters.restable(hat),
                    String.valueOf(body.life().carrierRestHold(skipHunger)));
            return null;
        }
        GameplayLog.limited(body, "aquatic", id + ".wait", 400, "{} waiting {}restable={} hold={}", id, detail, Waters.restable(hat),
                String.valueOf(body.life().carrierRestHold(skipHunger)));
        int wait = (int) Math.min(SETTLE_WAIT, Math.max(1, deadline - body.level().getGameTime()));
        return List.of(() -> new Step.Wait(ready, wait, Behaviors.BOAT_DRIFT));
    }
}
