package io.github.longshou.mcyukkuri.settlement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * One body's transient memory of outdoor food places (pure Java, unsaved): both where good food was seen or smelled
 * and where a search came up empty ({@code bare}). Seeing good food clears an overlapping bare mark.
 */
public final class FoodPlaces {
    static final int MAX_GOOD = 8;
    static final long GOOD_TTL = 48000, REGROW_WAIT = 12000, NO_WAY_WAIT = 6000;
    static final double SAME_SPOT = 6.0;

    public static final double BARE_RADIUS = 8.0;
    private static final double BARE_MIN_GAP = 6.0;
    private static final int MAX_BARE = 16;
    private static final long BARE_TTL = 2400;

    public record Place(int x, int y, int z, int kind, boolean regrows, double liking, long from, long until) {
        boolean closerThan(int ox, int oy, int oz, double dist) {
            long dx = (long) x - ox, dy = (long) y - oy, dz = (long) z - oz;
            return dx * dx + dy * dy + dz * dz < dist * dist;
        }
        double distFrom(int ox, int oy, int oz) {
            long dx = (long) x - ox, dy = (long) y - oy, dz = (long) z - oz;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }
    private record Bare(double x, double z, long until) {}

    private final List<Place> good = new ArrayList<>(MAX_GOOD);
    private final List<Bare> bare = new ArrayList<>(MAX_BARE);

    /** Remembers a good food site and clears any overlapping bare mark. */
    public void noteGood(int x, int y, int z, int kind, boolean regrows, double liking, long now) {
        good.removeIf(spot -> spot.until() <= now);
        bare.removeIf(spot -> now >= spot.until() || Math.hypot(x - spot.x(), z - spot.z()) < SAME_SPOT);
        var same = nearGood(x, y, z);
        if (same != null && same.from() > now) return;
        if (same != null) {
            if (same.liking() > liking) return;
            good.remove(same);
        } else if (good.size() >= MAX_GOOD) {
            var least = good.stream().min(Comparator.comparingDouble(Place::liking)).orElseThrow();
            if (least.liking() >= liking) return;
            good.remove(least);
        }
        good.add(new Place(x, y, z, kind, regrows, liking, now, now + GOOD_TTL));
    }

    /** Remembers ground searched and found empty (not called when edible grass was passed over). */
    public void noteBare(double x, double z, long now) {
        bare.removeIf(spot -> now >= spot.until());
        for (var spot : bare) {
            if (Math.hypot(x - spot.x(), z - spot.z()) < BARE_MIN_GAP) return;
        }
        if (bare.size() >= MAX_BARE) bare.removeFirst();
        bare.add(new Bare(x, z, now + BARE_TTL));
    }

    /** Whether {@code (x, z)} lies inside a remembered searched-empty spot (read-only). */
    public boolean isBare(double x, double z, long now) {
        for (var spot : bare) {
            if (now < spot.until() && Math.hypot(x - spot.x(), z - spot.z()) < BARE_RADIUS) return true;
        }
        return false;
    }

    /** Drops remembered empty-ground marks without forgetting good food places. */
    public void forgetBare() { bare.clear(); }

    /** Widens sweep range up to 1.75x when local ground is bare and hunger presses; fed bodies always stay at 1.0x. */
    public static double hungrySweepMultiplier(boolean localBare, float nutrition) {
        if (!localBare || nutrition >= 55f) return 1.0;
        double hunger = Math.clamp((55.0 - nutrition) / 30.0, 0.0, 1.0);
        return 1.0 + 0.75 * hunger;
    }

    /** Drops all remembered good and bare places. */
    public void forgetAll() { good.clear(); bare.clear(); }

    public Place nearGood(int x, int y, int z) {
        for (var spot : good) if (spot.closerThan(x, y, z, SAME_SPOT)) return spot;
        return null;
    }

    /** Best active remembered good place within {@code reach} satisfying {@code allowed}, or null (read-only). */
    public Place recall(int fromX, int fromY, int fromZ, double reach, double hunger, long now, Predicate<Place> allowed) {
        return recall(fromX, fromY, fromZ, reach, hunger, ForageChoice.Risk.NONE, now, allowed);
    }

    /** Best active remembered good place within {@code reach} weighing {@code risk}, or null (read-only). */
    public Place recall(int fromX, int fromY, int fromZ, double reach, double hunger, ForageChoice.Risk risk, long now, Predicate<Place> allowed) {
        Place best = null;
        double bestWorth = 0;
        for (var spot : good) {
            if (spot.from() > now || spot.until() <= now || !allowed.test(spot)) continue;
            double distance = spot.distFrom(fromX, fromY, fromZ);
            if (distance > reach || !ForageChoice.goes(spot.liking(), distance, hunger, risk)) continue;
            double worth = ForageChoice.worth(spot.liking(), distance, hunger, risk);
            if (worth > bestWorth) { bestWorth = worth; best = spot; }
        }
        return best;
    }

    /** Marks a remembered place visited or unreachable: regrowing/unreachable wait, depleted non-regrowing forgotten. */
    public void visited(int x, int y, int z, boolean reached, long now) {
        var spot = nearGood(x, y, z);
        if (spot == null) return;
        good.remove(spot);
        if (!reached || spot.regrows())
            good.add(new Place(spot.x(), spot.y(), spot.z(), spot.kind(), spot.regrows(), spot.liking(),
                    now + (reached ? REGROW_WAIT : NO_WAY_WAIT), spot.until()));
    }
}
