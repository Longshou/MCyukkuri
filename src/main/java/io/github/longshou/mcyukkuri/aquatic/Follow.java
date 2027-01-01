package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.action.Release;
import java.util.List;
import java.util.function.Supplier;

/**
 * A young going where its family's hat goes: {@code board_parent} hops from the bank into the hollow of its
 * parent's hat (walking only to a dry stand its own hop reaches from), {@code follow_ashore} hops off it onto the nearest dry stand in
 * reach (or, only for a starving adult with nothing else left, wades one block to a visible bank). Only a young that can hop boards or leaves by itself; the others
 * are carried ({@link Ferry}).
 */
final class Follow implements Intent {
    private static final int DEADLINE = 400;

    private enum Kind { BOARD, ASHORE, ABANDON }

    private final YukkuriEntity young;
    private final PlacedHatEntity hat;
    private final Kind kind;
    private final boolean allowWade;
    private final long started;
    private boolean wading;

    private Follow(YukkuriEntity young, PlacedHatEntity hat, Kind kind, boolean allowWade) {
        this.young = young;
        this.hat = hat;
        this.kind = kind;
        this.allowWade = allowWade;
        this.started = young.level().getGameTime();
    }

    static Follow board(YukkuriEntity young, PlacedHatEntity hat) { return new Follow(young, hat, Kind.BOARD, false); }
    static Follow ashore(YukkuriEntity young, PlacedHatEntity hat) { return new Follow(young, hat, Kind.ASHORE, false); }
    /** Leave a boat whose captain is disabled (dry bank first; last-resort 1-block wade only when {@code allowWade}). */
    static Follow abandon(YukkuriEntity rider, PlacedHatEntity hat, boolean allowWade) { return new Follow(rider, hat, Kind.ABANDON, allowWade); }

    @Override public String id() { return switch (kind) { case BOARD -> "board_parent"; case ASHORE, ABANDON -> "follow_ashore"; }; }
    @Override public long deadline() { return started + DEADLINE; }

    @Override public boolean satisfied() {
        return switch (kind) {
            case BOARD -> hat.settled(young) && !(young.motor().current() instanceof Hop);
            case ASHORE -> AquaticLife.ashore(young);
            case ABANDON -> AquaticLife.ashore(young) || wading && young.getVehicle() == null && young.isInWaterOrBubble();
        };
    }

    @Override public void ended(IntentRunner.Result result) {
        if (result == IntentRunner.Result.DONE && (kind != Kind.BOARD ? AquaticLife.ashore(young) : hat.settled(young)))
            CompanionMemory.changedCompany(young, kind != Kind.BOARD);
    }

    @Override public List<Method> methods() { return List.of(Plan.of(id(), this::derive)); }

    private List<Supplier<Step>> derive() {
        if (hat.isRemoved() || kind == Kind.BOARD && hat.boardingRefusal(young) != null) return null;
        return switch (kind) {
            case BOARD -> Ferry.hopAboard(young, hat, null);
            case ASHORE -> List.of(Ferry.hopAshore(young));
            case ABANDON -> {
                var hop = Waters.shoreHop(hat, young);
                if (hop == null && allowWade) {
                    var larder = HullLarder.of(hat);
                    boolean hasBoatFood = larder != null && larder.has(young.life()::seeksFood);
                    if (WaterHome.mayWadeLastResort(young.family().adult(), AquaticLife.jumper(young),
                            young.life().nutrition() < HungerDrive.STARVING, false, hasBoatFood, true)) {
                        hop = Waters.wadeExit(hat, young);
                        if (hop != null) wading = true;
                    }
                }
                if (hop == null) yield null;
                var move = hop;
                yield List.of(() -> new Step.Do(move));
            }
        };
    }

    /** Kin fetches a stranded passenger off a boat whose captain is dead, asleep too long, mad, or stuck. */
    static final class FetchStranded implements Intent {
        private static final int FETCH_DEADLINE = 1200;
        private final YukkuriEntity helper, passenger;
        private final long started;

        FetchStranded(YukkuriEntity helper, YukkuriEntity passenger) {
            this.helper = helper;
            this.passenger = passenger;
            this.started = helper.level().getGameTime();
        }

        @Override public String id() { return "fetch_stranded"; }
        @Override public long deadline() { return started + FETCH_DEADLINE; }
        @Override public boolean satisfied() {
            if (!passenger.isAlive() || AquaticLife.ashore(passenger)) return true;
            if (passenger.getVehicle() == helper) return false;
            var own = AquaticLife.hat(helper);
            if (own != null && AquaticLife.aboard(passenger, own)) return true;
            return !(passenger.getVehicle() instanceof PlacedHatEntity h) || !AquaticLife.captainDisabled(helper, passenger, h);
        }
        @Override public List<Method> methods() { return List.of(Plan.of(id(), this::derive)); }

        private List<Supplier<Step>> derive() {
            if (!passenger.isAlive()) return null;
            if (passenger.getVehicle() == helper) {
                return AquaticLife.ashore(helper)
                        ? List.of(() -> new Step.Do(new Release(passenger, null)))
                        : List.of(() -> new Step.Sub(Ashore.come(helper)));
            }
            var own = AquaticLife.hat(helper);
            if (own != null && AquaticLife.aboard(helper, own) && AquaticLife.afloat(own)) {
                if (ContactGeometry.braidGrip(helper, passenger).ready())
                    return List.of(() -> new Step.Do(helper.family().carry().pickup(passenger, null)));
                if (!Paddle.canRow(helper, own).ok()) return null;
                return List.of(() -> new Step.Do(new Paddle(() -> passenger.isAlive() ? passenger.position() : null,
                        d -> ContactGeometry.braidGrip(helper, passenger).ready())));
            }
            if (AquaticLife.ashore(helper) && new Grab(passenger).grip(helper).possible())
                return List.of(() -> new Step.Do(helper.family().carry().pickup(passenger, null)));
            return AquaticLife.ashore(helper) && (own != null || HatProp.usable(helper) && helper.life().custody().worn())
                    ? List.of(() -> new Step.Sub(new SetOut.Launch(helper, deadline(), false))) : null;
        }
    }
}
