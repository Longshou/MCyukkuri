package io.github.longshou.mcyukkuri.intent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Shared retry gate for {@link GoTo.Travel}: refused sources are remembered (up to {@link #MAX_FAILED}) until a physical fact
 * changes (target moved, walker moved, or blocking entity ids changed, captured in {@link WorldSignature})
 * or a periodic route recheck observes a different first leg (such as a door opening or block breaking).
 * While a world signature is unchanged, route probes run at most once every {@link #ROUTE_RECHECK_TICKS} ticks.
 */
public final class TravelRetry {
    public static final int ROUTE_RECHECK_TICKS = 20;
    /** How long (ticks) a stalled target pocket stays skipped while the walker has not moved away. */
    public static final int STALL_BACKOFF_TICKS = 200;
    /** Bounded memory of recent failed targets so two blocked targets do not ping-pong. */
    public static final int MAX_FAILED = 8;
    /** A stand or a body this far on (blocks) is at another place. */
    static final double ELSEWHERE = 1;
    /** How much farther on (blocks) a walk begun anew has to set out than the one before: what a walk's own progress is judged by. */
    private static final double FARTHER = .05;

    private record Entry(WorldSignature world, Object leg, long recheckAt, long failedAt, boolean spread) {}

    private final Deque<Entry> failed = new ArrayDeque<>();
    /** Where the first of the walks begun anew to the place in hand set out, and how far from there the latest one did. */
    private boolean begun;
    private double x, y, z, on;

    /** A walk to another place or up to another body: how the ones before it went says nothing about it. */
    public void setOut() { begun = false; }

    /**
     * Whether a walk whose stand has shifted a little may begin anew from this point. Behind a body that moves on each one sets out
     * farther on; from where one already set out, a stand that flickers to and fro across the arrival edge would begin it for ever.
     */
    public boolean leadsOn(double atX, double atY, double atZ) {
        double way = Math.sqrt((atX - x) * (atX - x) + (atY - y) * (atY - y) + (atZ - z) * (atZ - z));
        if (!begun || way >= ELSEWHERE) {
            begun = true;
            x = atX;
            y = atY;
            z = atZ;
            on = 0;
            return true;
        }
        if (way <= on + FARTHER) return false;
        on = way;
        return true;
    }

    /** Records a failed walk under its physical world signature and first leg (which may be null for no route). */
    public void failed(WorldSignature world, Object leg, long now) {
        record(world, leg, now, true);
    }

    /** Records an external failure at one stand (such as a failed harvest): skips only that stand, not a surrounding patch. */
    public void failedStand(WorldSignature world, Object leg, long now) {
        record(world, leg, now, false);
    }

    private void record(WorldSignature world, Object leg, long now, boolean spread) {
        failed.removeIf(e -> e.world().equals(world)
                || e.world().targetX() == world.targetX() && e.world().targetY() == world.targetY()
                && e.world().targetZ() == world.targetZ()
                && e.world().hostX() == world.hostX() && e.world().hostY() == world.hostY()
                && e.world().hostZ() == world.hostZ());
        while (failed.size() >= MAX_FAILED) failed.removeFirst();
        failed.addLast(new Entry(world, leg, now + ROUTE_RECHECK_TICKS, now, spread));
    }

    /** Clears recorded failures after arrival or a completed walk. */
    public void clear() { failed.clear(); }

    public boolean active() { return !failed.isEmpty(); }

    private static boolean closedAt(Entry e, long now) {
        return now < Math.max(e.recheckAt(), e.failedAt() + STALL_BACKOFF_TICKS);
    }

    /** Pure check (no route probe): true when {@code world} matches a failure whose backoff has not yet elapsed (including no-route). */
    public boolean heldClosed(WorldSignature world, long now) {
        Entry f = find(world);
        return f != null && closedAt(f, now);
    }

    /** True when a recent path/walk failure occurred within {@code radius} blocks of {@code (tx,ty,tz)} from near {@code (hx,hy,hz)}. */
    public boolean failedNear(double tx, double ty, double tz, double hx, double hy, double hz, double radius, long now) {
        double r2 = radius * radius;
        double move2 = ELSEWHERE * ELSEWHERE;
        for (var e : failed) {
            if (!e.spread() || !closedAt(e, now)) continue;
            var w = e.world();
            double dhx = w.hostX() / 2.0 - hx, dhy = w.hostY() / 2.0 - hy, dhz = w.hostZ() / 2.0 - hz;
            if (dhx * dhx + dhy * dhy + dhz * dhz > move2) continue;
            double dtx = w.targetX() / 2.0 - tx, dty = w.targetY() / 2.0 - ty, dtz = w.targetZ() / 2.0 - tz;
            if (dtx * dtx + dty * dty + dtz * dtz < r2) return true;
        }
        return false;
    }

    private Entry find(WorldSignature world) {
        for (var e : failed) if (e.world().equals(world)) return e;
        return null;
    }

    /**
     * The gate for a walk already chosen: only a failure with no route at all holds it back. A walk that stalled on a routable stand
     * starts again, as its caller decides.
     */
    public boolean allowsWalk(WorldSignature world, long now, Supplier<?> legProbe) {
        Entry f = find(world);
        return f != null && f.leg() != null || allows(world, now, legProbe);
    }

    /**
     * Returns true when a walk should be attempted now. While {@code world} matches a recorded failure,
     * {@code legProbe} is only called once every {@link #ROUTE_RECHECK_TICKS} ticks; if it still reports
     * the same leg, the gate stays closed.
     */
    public boolean allows(WorldSignature world, long now, Supplier<?> legProbe) {
        Entry f = find(world);
        if (f == null) return true;
        if (now < f.recheckAt()) return false;
        Object leg = legProbe.get();
        failed.remove(f);
        if (Objects.equals(leg, f.leg())) {
            failed.addLast(new Entry(f.world(), f.leg(), now + ROUTE_RECHECK_TICKS, f.failedAt(), f.spread()));
            return false;
        }
        return true;
    }
}
