package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.FloorSearch;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.List;

/** A rider moves to its own cabin place after landing or a braid set-down. */
final class TakeSeat implements Intent {
    /** Hat units: two cells of the floor search that picks the place (one cell is its resolution; the turn of a step shifts it by about one). */
    private static final double SEATED_WITHIN = 2 * FloorSearch.GRID_CELL;
    private final YukkuriEntity body;
    private final PlacedHatEntity hat;
    private final SeatTarget target;
    private final Action move;

    private TakeSeat(YukkuriEntity body, PlacedHatEntity hat, SeatTarget target, Action move) {
        this.body = body;
        this.hat = hat;
        this.target = target;
        this.move = move;
    }

    /** No offer without a real means; a wall rider is left to squeeze/settle, even while crowded. */
    static TakeSeat offer(YukkuriEntity body, PlacedHatEntity hat) {
        if (body.getVehicle() != hat || !Floor.standing(body)) return null;
        // A young on the brim is playing there or being tended; fear or a gasp sends it in (PlayAboard), not a cabin place that merely is free.
        if (PlayAboard.onBrim(body, hat)) return null;
        // While the captain's labour or aboard newborn care goes on, newborns keep their landing places: those spots were measured clear
        // of siblings, whereas marching into the lap centre in front of the captain blocks the next birth or a sibling's rear-care cone.
        var captain = hat.owner();
        if (captain != null && captain.family().birthCabin() != null && captain.family().laboring()) return null;
        if (hat.getPassengers().stream().anyMatch(p -> p instanceof YukkuriEntity y && y.childhood().needsNewbornCare())) return null;
        var at = hat.riders().local(body.getUUID());
        var ability = BodyAbility.of(body);
        if (ability.walkSpeed() <= 0 && ability.hopReach() <= 0) return null;
        var places = hat.places(body, SeatTarget.Kind.CABIN, 1);
        if (places.isEmpty()) return null;
        var target = places.getFirst();
        // The chosen place is read from this body's own footprint and yaw, so every short walk (which turns it) nudges it by about a
        // search cell: within two cells of the place is already seated, or a child that arrived would be sent on again and again.
        if (at.subtract(target.local()).horizontalDistance() <= SEATED_WITHIN) return null;
        if (ability.walkSpeed() > 0 && !hat.walkRoute(body, target.local(), true).isEmpty())
            return new TakeSeat(body, hat, target, new Walk(hat, target.local()));
        if (ability.hopReach() <= 0) return null;
        var hop = new Hop(hat, target.local());
        return hop.check(body).ok() ? new TakeSeat(body, hat, target, hop) : null;
    }
    /** A failed move is excluded until a rider has really moved: every rider's place in eighths of a block, not the drifting target. */
    Object world() {
        var places = new ArrayList<Object>(List.of(hat.getUUID(), move.id()));
        for (var rider : hat.getPassengers()) if (rider instanceof YukkuriEntity y) {
            var at = hat.riders().local(y.getUUID());
            places.add(List.of(y.getUUID(), Math.round(at.x * hat.unit() * 8), Math.round(at.z * hat.unit() * 8)));
        }
        return places;
    }
    String why() { return "rest=" + GameplayLog.at(target.world()) + " via=" + move.id(); }

    @Override public String id() { return "take_seat"; }
    @Override public long deadline() { return body.level().getGameTime() + (long) PlayAboard.number("play_deadline"); }
    /** The child reaches its chosen spot by its own movement. */
    @Override public boolean satisfied() {
        if (body.getVehicle() != hat || body.motor().current() instanceof Hop) return false;
        return hat.settled(body) && hat.riders().local(body.getUUID()).subtract(target.local()).horizontalDistance() * hat.unit() <= .02;
    }
    @Override public List<Method> methods() {
        return List.of(Plan.of(id(), () -> body.getVehicle() != hat ? null : List.of(() -> new Step.Do(move))));
    }
    @Override public void ended(IntentRunner.Result result) {
        GameplayLog.limited(body, "aquatic", "take_seat_end", 100, "take_seat end result={} hat={}", result, hat.getUUID());
    }
}
