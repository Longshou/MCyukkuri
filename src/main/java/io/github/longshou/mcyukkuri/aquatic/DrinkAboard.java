package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.action.Await;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;

/**
 * Thirst on calm water: a rider in the hollow or on the brim (not on the captain's head) turns toward open water beside the rim,
 * bows over it ({@code boat_drink}), and drinks with the same relief and score as on land.
 */
final class DrinkAboard implements Intent {
    /** How far (blocks) past the outer rim open water must sit for the mouth to dip into it. */
    static final double CLEAR = .35;
    private static final int TURN_DEADLINE = 80;

    private final YukkuriEntity body;
    private final PlacedHatEntity hat;
    private final Vec3 out;
    private final long started;
    private boolean drank;

    private DrinkAboard(YukkuriEntity body, PlacedHatEntity hat, Vec3 out) {
        this.body = body;
        this.hat = hat;
        this.out = out;
        started = body.level().getGameTime();
    }

    static boolean thirsty(YukkuriEntity body) {
        var life = body.life();
        return (life.dryness() >= YukkuriLife.THIRST_THRESHOLD || life.spicyTicks() > 0)
                && body.component(YukkuriComponents.MOUTH).freeForExternalWork();
    }

    /** True when a thirsty captain aboard has no drinkable water beside her rim and must seek water ashore instead. */
    static boolean waterless(YukkuriEntity body, PlacedHatEntity hat) {
        return hat != null && thirsty(body) && Waters.rimWaterDir(body, hat, CLEAR) == null;
    }

    static void offer(List<Desire> out, YukkuriEntity body, PlacedHatEntity hat) {
        var life = body.life();
        if (!thirsty(body) || life.isSleeping() || life.mealTicks() > 0 || body.family().birthRole() != null
                || !AquaticLife.afloat(hat) || !hat.steady()) return;
        var place = PlayAboard.place(body, hat);
        if (!"cabin".equals(place) && !"brim".equals(place)) return;
        var dir = Waters.rimWaterDir(body, hat, CLEAR);
        if (dir == null) return;
        double want = NeedDesire.drink(life.dryness(), true);
        // A sip cut short is tried again from another spot, or once she is thirstier.
        out.add(Desire.of(AquaticGoal.DOMAIN, "boat_drink", want,
                () -> List.of(hat.getUUID(), Objects.requireNonNullElse(PlayAboard.place(body, hat), "none"), hat.blockPosition(),
                        (int) life.dryness() / 5),
                () -> String.format(Locale.ROOT, "dryness=%.0f spicy=%d place=%s", life.dryness(), life.spicyTicks(), place),
                () -> new DrinkAboard(body, hat, dir)));
    }

    @Override public String id() { return "boat_drink"; }
    @Override public long deadline() { return started + TURN_DEADLINE + YukkuriLife.DRINK_TICKS + 60; }
    @Override public boolean satisfied() { return drank; }
    @Override public List<Method> methods() { return List.of(Plan.of(id(), this::derive)); }

    private List<Supplier<Step>> derive() {
        var place = PlayAboard.place(body, hat);
        if (drank || place == null || "head".equals(place) || !AquaticLife.afloat(hat) || !hat.steady()
                || !body.component(YukkuriComponents.MOUTH).freeForExternalWork() || !Waters.openBeyondRim(hat, out, CLEAR)) return null;
        return List.of(this::turn, this::sip);
    }

    private Step turn() {
        float yaw = (float) (Math.toDegrees(Math.atan2(out.z, out.x)) - 90);
        if (Math.abs(Mth.wrapDegrees(yaw - body.yBodyRot)) <= Face.FACE_ARRIVED) return null;
        return "brim".equals(PlayAboard.place(body, hat))
                ? new Step.Do(new Await(() -> turned(yaw), TURN_DEADLINE, Behaviors.HAT_CRADLE, "drink_turn"))
                : new Step.Do(new Face(yaw));
    }

    private boolean turned(float yaw) {
        double left = Mth.wrapDegrees(yaw - body.yBodyRot);
        if (Math.abs(left) <= Face.FACE_ARRIVED) return true;
        Motor.face(body, body.yBodyRot + (float) Math.copySign(Math.min(Math.abs(left), BodyAbility.of(body).turnRate()), left));
        return false;
    }

    private Step sip() {
        int[] tick = {0};
        return new Step.Do(new Await(() -> {
            if (!AquaticLife.afloat(hat) || !hat.steady() || body.getVehicle() != hat
                    || !body.component(YukkuriComponents.MOUTH).freeForExternalWork()
                    || !Waters.openBeyondRim(hat, out, CLEAR)) return true;
            if (++tick[0] < YukkuriLife.DRINK_TICKS) return false;
            float before = body.life().dryness();
            body.life().drink(30);
            body.gameEvent(GameEvent.DRINK);
            drank = true;
            GameplayLog.event(body, "needs", "drink source=boat hat={} dryness={} -> {}", hat.getUUID(), before, body.life().dryness());
            return true;
        }, YukkuriLife.DRINK_TICKS + 10, Behaviors.BOAT_DRINK));
    }
}
