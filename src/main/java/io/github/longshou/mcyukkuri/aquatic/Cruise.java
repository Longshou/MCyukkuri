package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.action.PlaceProp;
import io.github.longshou.mcyukkuri.social.PersonMath;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Out on the water (水上生活): one stretch of the afloat routine. With a stick or braid and the energy for it
 * she paddles ({@code Paddle}, paying energy each stroke) to calm open water a few blocks off over the loaded calm surface, then
 * drifts and rests ({@code boat_drift}); without the energy she only drifts. She does not set off while a young of hers is out on
 * the brim relieving itself ({@link BoatToilet#overboard}), and stops for a young she sees falling behind on its own hat
 * ({@link Convoy#straggler}), once for each time it falls behind. Done when the rest is over; the drive then weighs her wants again.
 */
final class Cruise implements Intent {
    /** One stretch at most; one rest (ticks); the least energy she paddles on; the open water she heads for (blocks off). */
    private static final int DEADLINE = 900, REST = 200, MIN = 4, MAX = 10;
    /** The longest she drifts for one young that has fallen behind. */
    private static final int WAIT_BEHIND = 200;
    private static final double ARRIVE = .8, ENERGY_AWAY = 8;
    private static final int MAX_AWAY = 14, REST_AWAY = 60;

    private final YukkuriEntity owner;
    /** Where the danger was that she paddles off from, or null on an ordinary stretch. */
    private final Vec3 danger;
    private final Runnable onCornered;
    private final long started;
    private BlockPos goal;
    private boolean planned;
    private long restEnd;
    private YukkuriEntity waitedFor;

    Cruise(YukkuriEntity owner) { this(owner, null, () -> {}); }
    /** She paddles her hull, and whoever sits in it, away from {@code danger}. */
    static Cruise off(YukkuriEntity owner, Vec3 danger, Runnable onCornered) { return new Cruise(owner, danger, onCornered); }
    private Cruise(YukkuriEntity owner, Vec3 danger, Runnable onCornered) {
        this.owner = owner;
        this.danger = danger;
        this.onCornered = onCornered;
        this.started = owner.level().getGameTime();
    }

    @Override public String id() { return danger == null ? "cruise" : "paddle_off"; }
    boolean getsAway() { return danger != null; }
    @Override public long deadline() { return started + DEADLINE; }
    @Override public boolean satisfied() { return restEnd > 0 && owner.level().getGameTime() >= restEnd; }
    @Override public List<Method> methods() { return List.of(Plan.of("paddle_and_drift", this::derive)); }

    private List<Supplier<Step>> derive() {
        var hat = AquaticLife.hat(owner);
        if (!AquaticLife.aboard(owner, hat) || !AquaticLife.afloat(hat)) return null;
        var reseat = Ferry.reseat(owner, hat);
        if (reseat != null) return reseat;
        var seat = Ferry.seat(owner, hat);
        if (seat != null) return seat;
        boolean leisure = danger == null;
        if (!planned) {
            planned = true;
            if (Paddle.canRow(owner, hat).ok()) {
                if (!leisure) {
                    if (owner.life().energy() >= ENERGY_AWAY) goal = Waters.away(hat, danger, MIN, MAX_AWAY);
                } else if (!WatersKeys.holdCruise(BodyAbility.frail(owner), false, false, false, false, false)) {
                    var candidate = cruiseGoal(hat);
                    if (candidate != null) {
                        double speed = Paddle.pace(owner, hat), cost = Paddle.cost(owner, hat);
                        double legDist = Waters.surface(owner.level(), candidate).subtract(hat.position()).horizontalDistance();
                        double bankDist = Waters.nearestBankDist(hat, owner, Waters.surface(owner.level(), candidate));
                        double legCost = WaterHome.paddleCost(legDist, speed, cost);
                        double reserve = WaterHome.shoreReserve(bankDist, speed, cost);
                        if (WaterHome.cruiseWant(100, owner.life().energy(), legCost, reserve) > 0) goal = candidate;
                    }
                }
            }
        }
        if (goal != null && (!Paddle.canRow(owner, hat).ok() || leisure && BodyAbility.frail(owner))) goal = null;
        if (goal != null && Waters.surface(owner.level(), goal).subtract(hat.position()).horizontalDistance() > ARRIVE) {
            // Do not paddle out from under a young relieving itself over the rim, hopping off, or launching its own hat.
            if (holdForRider(hat)) {
                GameplayLog.limited(owner, "aquatic", "cruise.hold", 100, "cruise hold reason=rider_busy hat={}", hat.getUUID());
                return List.of(() -> new Step.Wait(() -> !holdForRider(hat), REST, Behaviors.BOAT_DRIFT));
            }
            var behind = leisure ? Convoy.straggler(owner, hat) : null;
            if (behind != null && behind != waitedFor) {
                waitedFor = behind;
                GameplayLog.event(owner, "aquatic", "convoy wait child={} distance={}", behind.getUUID(),
                        String.format(Locale.ROOT, "%.1f", AquaticLife.hat(behind).distanceTo(hat)));
                long end = owner.level().getGameTime() + WAIT_BEHIND;
                return List.of(() -> new Step.Wait(() -> !Convoy.behind(waitedFor, hat) || owner.level().getGameTime() >= end,
                        WAIT_BEHIND + 20, Behaviors.BOAT_DRIFT));
            }
            if (behind == null) waitedFor = null;
            var route = Waters.route(hat, goal);
            Waters.log(hat, owner, goal, route, id());
            if (!route.isEmpty()) {
                var leg = Waters.leg(hat, route);
                return List.of(() -> new Step.Do(new Paddle(() -> leg,
                        distance -> distance <= ARRIVE || leisure && BodyAbility.frail(owner) || holdForRider(hat))));
            }
            goal = null;
        }
        if (goal == null && danger != null) {
            if (restEnd == 0) {
                restEnd = owner.level().getGameTime() + REST_AWAY;
                if (onCornered != null) onCornered.run();
                GameplayLog.event(owner, "aquatic", "paddle_off cornered energy={} distance={} danger={}",
                        Math.round(owner.life().energy()), String.format(Locale.ROOT, "%.1f", owner.position().distanceTo(danger)), GameplayLog.at(danger));
            }
            owner.getLookControl().setLookAt(danger.x, owner.getEyeY(), danger.z);
            return List.of(() -> new Step.Wait(this::satisfied, REST_AWAY + 20, Behaviors.BOAT_DRIFT));
        }
        if (restEnd == 0) restEnd = owner.level().getGameTime() + (danger == null ? REST : REST_AWAY);
        return List.of(() -> new Step.Wait(() -> satisfied() || danger != null && owner.person().press() >= PersonMath.URGENT_PRESS,
                REST + 20, Behaviors.BOAT_DRIFT));
    }

    /** True while a rider visibly toileting, hopping, placing its own hat, or waiting beside its settling hat needs the hull held. */
    private boolean holdForRider(PlacedHatEntity hat) {
        boolean overboard = BoatToilet.overboard(owner, hat);
        boolean hopping = false, placing = false, hatSettling = false;
        if (danger == null) {
            for (var rider : AquaticLife.riders(owner, hat)) {
                var action = rider.motor().current();
                if (action instanceof Hop) hopping = true;
                if (action instanceof PlaceProp) placing = true;
                var own = AquaticLife.hat(rider);
                if (own != null && own != hat && AquaticLife.afloat(own) && !own.steady() && own.distanceTo(hat) <= 3.0)
                    hatSettling = true;
            }
        }
        return WatersKeys.holdCruise(false, danger != null, overboard, hopping, placing, hatSettling);
    }

    /** Near-term mate afloat: cruise within an attachment-weighted ring around her hull so an attached mate hears labour. */
    private BlockPos cruiseGoal(PlacedHatEntity hat) {
        if (owner.family().partner() instanceof UUID id && owner.level() instanceof ServerLevel level
                && level.getEntity(id) instanceof YukkuriEntity mother && mother != owner && mother.isAlive()
                && mother.family().nearTerm() && mother.distanceTo(owner) <= AquaticLife.FAMILY_RANGE
                && owner.life().canRecognize(mother) && owner.hasLineOfSight(mother)
                && AquaticLife.hat(mother) instanceof PlacedHatEntity her
                && AquaticLife.afloat(her) && AquaticLife.aboard(mother, her)) {
            int far = (int) Math.round(3 + 8 * (1 - owner.life().personality().attachment() / 100.0));
            var near = Waters.around(hat, her, 2, far);
            if (near != null) return near;
        }
        return Waters.wander(hat, MIN, MAX);
    }
}
