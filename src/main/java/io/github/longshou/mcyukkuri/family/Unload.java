package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.HostIntent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The catch hat's cleanup as one intent (E11-1): every young this taker must unload leaves the hat,
 * then the empty hat is taken back by the caller. Run by the taker's existing FETCH_HAT duty.
 *
 * <p>Satisfaction is the vehicle fact: no live rider of this hat is left that this taker must unload, and the
 * taker holds no young either — a young grabbed out of the hat leaves the rider list while it is still in the taker's
 * mouth, so the hold is the second half of the same fact ({@code Held → Free} only by {@code Release}). A
 * capable young is expected to hop off by itself ({@link GetTo}, triggered by the host's derived
 * {@code unloadRequested()}); a dependent one is fetched by {@link Fetch}, which carries it to supported ground outside
 * the brim.
 */
public final class Unload implements HostIntent {
    /** The whole duty, from the first decision to the last young off; the caller ends the duty when it passes. */
    public static final int DEADLINE_TICKS = 1200;
    /** Ticks a capable young gets to hop off by itself before the taker fetches it. */
    static final int HOP_WAIT_TICKS = 100;

    private final PlacedHatEntity hat;
    private final YukkuriEntity taker;
    private final boolean onlyOwnYoung;
    private final long started;
    private Fetch current;

    /** @param onlyOwnYoung a surviving parent of a dead owner's hat may unload exactly their own dependent young */
    public Unload(PlacedHatEntity hat, YukkuriEntity taker, boolean onlyOwnYoung) {
        this.hat = hat;
        this.taker = taker;
        this.onlyOwnYoung = onlyOwnYoung;
        this.started = hat.level().getGameTime();
    }

    @Override public String id() { return "unload"; }

    @Override public SurfaceHost host() { return hat; }

    /** Each young's {@link Fetch} names the child it asks to hop out (fallback only for newborns). */
    @Override public java.util.UUID unloadTarget() { return null; }

    @Override public boolean satisfied() { return riders().isEmpty() && !carrying() && (current == null || current.satisfied()); }

    @Override public long deadline() { return started + DEADLINE_TICKS; }

    @Override public IntentRunner.Target worldFacts() {
        return new IntentRunner.Target(taker.position(), hat.position(), Encounter.hostBlockers(taker, hat));
    }

    @Override public List<Method> methods() { return List.of(new Disembark()); }

    /** The young still riding this hat that this taker must unload, nearest first; read from the riders, never counted. */
    List<YukkuriEntity> riders() {
        var out = new ArrayList<YukkuriEntity>();
        for (var passenger : hat.getPassengers()) {
            if (!(passenger instanceof YukkuriEntity child) || !child.isAlive()) continue;
            if (Objects.equals(child.getUUID(), hat.ownerYukkuri())) continue;
            if (onlyOwnYoung && (child.family().adult() || !Bonds.parentOf(taker, child))) continue;
            out.add(child);
        }
        out.sort(Comparator.comparingDouble(child -> child.distanceToSqr(taker)));
        return out;
    }

    private YukkuriEntity nearest() {
        var all = riders();
        return all.isEmpty() ? null : all.get(0);
    }

    /**
     * A live young in the taker's mouth is not unloaded yet: read from the vanilla passenger relation ({@code Attach.of}
     * is {@code Held} exactly when this holds), never from a stored flag.
     */
    private boolean carrying() {
        for (var passenger : taker.getPassengers()) {
            if (passenger instanceof YukkuriEntity young && young.isAlive()) return true;
        }
        return false;
    }

    /** {@code Attach.of(child)} is {@code OnHost(host)}: the vehicle fact, not a counter. */
    static boolean onHost(YukkuriEntity child, SurfaceHost host) {
        return Attach.of(child) instanceof AttachState.OnHost on && on.host() == host;
    }

    /**
     * One way of emptying the hat. Each step targets whatever young is nearest now, so the method keeps working until the
     * intent is satisfied; a method that returned early would be recorded as NO_PROGRESS while the work was still going.
     */
    private final class Disembark implements Method {
        @Override public String id() { return "disembark"; }
        @Override public Feasibility applicable() {
            return carrying() ? Feasibility.of(Reason.NO_ROOM, 0, "young_still_held") : Feasibility.pass();
        }
        @Override public Set<Reason> reduces() { return Set.of(Reason.NO_CONTACT, Reason.NO_PROGRESS); }
        @Override public Step next() {
            var child = nearest();
            if (child == null || carrying()) return null;
            current = new Fetch(child, taker, hat);
            return new Step.Sub(current);
        }
    }
}
