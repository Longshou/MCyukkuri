package io.github.longshou.mcyukkuri.intent;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Shared retry gate for {@link GoTo.Travel}: a refused walk is not retried until a physical fact
 * changes (target moved, walker moved, or blocking entity ids changed, captured in {@link WorldSignature})
 * or a periodic route recheck observes a different first leg (such as a door opening or block breaking).
 * While the world signature is unchanged, route probes run at most once every {@link #ROUTE_RECHECK_TICKS} ticks.
 */
public final class TravelRetry {
    public static final int ROUTE_RECHECK_TICKS = 20;

    private record Entry(WorldSignature world, Object leg, long recheckAt) {}

    private Entry failed;

    /** Records a failed walk under its physical world signature and first leg (which may be null for no route). */
    public void failed(WorldSignature world, Object leg, long now) {
        failed = new Entry(world, leg, now + ROUTE_RECHECK_TICKS);
    }

    /** Clears the failure after arrival or a completed walk. */
    public void clear() { failed = null; }

    public boolean active() { return failed != null; }

    /**
     * Returns true when a walk should be attempted now. While {@code world} matches the recorded failure,
     * {@code legProbe} is only called once every {@link #ROUTE_RECHECK_TICKS} ticks; if it still reports
     * the same leg, the gate stays closed.
     */
    public boolean allows(WorldSignature world, long now, Supplier<?> legProbe) {
        var f = failed;
        if (f == null) return true;
        if (!f.world().equals(world)) {
            failed = null;
            return true;
        }
        if (now < f.recheckAt()) return false;
        Object leg = legProbe.get();
        if (Objects.equals(leg, f.leg())) {
            failed = new Entry(f.world(), f.leg(), now + ROUTE_RECHECK_TICKS);
            return false;
        }
        failed = null;
        return true;
    }
}
