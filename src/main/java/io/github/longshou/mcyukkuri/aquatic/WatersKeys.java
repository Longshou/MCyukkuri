package io.github.longshou.mcyukkuri.aquatic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Function;

/** Pure cache-key builders, aquatic gating decisions, and bounded candidate scanning shared across aquatic/care (no Minecraft classes). */
public final class WatersKeys {
    private WatersKeys() {}

    static List<Object> key(Object dim, Object... parts) {
        var out = new ArrayList<Object>(parts.length + 1);
        out.add(dim);
        out.addAll(List.of(parts));
        return out;
    }

    static List<Object> routeKey(Object dim, UUID hatId, float hullScale, Object from, Object goal) {
        return key(dim, "route", hatId, hullScale, from, goal);
    }

    static List<Object> bodyKey(UUID id, float width, float hatScale, boolean canJump, double hopReach, double hopHeight) {
        return List.of(id, width, hatScale, canJump, hopReach, hopHeight);
    }

    static List<Object> landingKey(Object dim, UUID hatId, float hullScale, UUID ownerId, Object from, Set<?> tried, Object toward) {
        return key(dim, "landing", hatId, hullScale, ownerId, from, Set.copyOf(tried), toward == null ? "" : toward);
    }

    static List<Object> looseChosenKey(Object dim, String what, UUID hatId, Object who) {
        return key(dim, "chosen", what, hatId, who);
    }

    static List<Object> looseKey(Object dim, String what, UUID hatId, float hullScale, Object who, Object from, int range) {
        return key(dim, what, hatId, hullScale, who, from, range);
    }

    /** Picks the nearer perceived danger between a pressing person and a tracked predator. */
    enum EscapeSource { NONE, PERSON, PREDATOR }

    static EscapeSource escapeSource(boolean personActive, double personDistSq, boolean predatorActive, double predatorDistSq) {
        if (personActive && predatorActive) return predatorDistSq <= personDistSq ? EscapeSource.PREDATOR : EscapeSource.PERSON;
        return predatorActive ? EscapeSource.PREDATOR : personActive ? EscapeSource.PERSON : EscapeSource.NONE;
    }

    /** Last index (capped at 2) along a straight cardinal/diagonal step stretch from {@code (fromX, fromZ)}, never cutting a bend. */
    static int straightStretchEnd(int fromX, int fromZ, List<int[]> route) {
        if (route.size() <= 1) return 0;
        int dx = route.get(0)[0] - fromX, dz = route.get(0)[1] - fromZ;
        int end = 0;
        for (int i = 1; i < Math.min(route.size(), 3); i++) {
            int[] prev = route.get(i - 1), cur = route.get(i);
            if (cur[0] - prev[0] != dx || cur[1] - prev[1] != dz) break;
            end = i;
        }
        return end;
    }

    /** Next boarding step when approaching a floating hat: never wait 40 ticks for a hop that is simply too far. */
    public enum BoardStep { READY, APPROACH, BECKON, WAIT_BODY, FAIL }

    public static BoardStep boardStep(boolean readyOk, boolean hasMove, boolean canBeckon, boolean blockedByBody) {
        if (readyOk) return BoardStep.READY;
        if (hasMove) return BoardStep.APPROACH;
        if (canBeckon) return BoardStep.BECKON;
        return blockedByBody ? BoardStep.WAIT_BODY : BoardStep.FAIL;
    }

    /** What a parent setting out does when her own child stands on the berth cell. */
    public enum BerthBlock { LIFT_CHILD, USE_ALT, FAR_SHORE, GIVE_UP }

    public static BerthBlock berthBlock(boolean carriable, boolean hasAltBerth, boolean hasFarShore) {
        if (carriable) return BerthBlock.LIFT_CHILD;
        if (hasAltBerth) return BerthBlock.USE_ALT;
        return hasFarShore ? BerthBlock.FAR_SHORE : BerthBlock.GIVE_UP;
    }

    /** Offer gate for boat_toilet: require usable open water beyond the rim (or a reachable brim hop over it) before starting. */
    public static boolean boatToiletAllowed(boolean adult, boolean onBrim, boolean hasOutward, boolean hasBrimHop) {
        return adult || onBrim ? hasOutward : hasBrimHop;
    }

    /** Offer gate for comfort_young: require an eligible safe dry pair and a reachable meeting route on the same host. */
    public static boolean comfortAllowed(boolean mayTry, boolean safe, boolean dry, boolean sameHost, boolean hasFloorRoute) {
        return mayTry && safe && dry && (!sameHost || hasFloorRoute);
    }

    /** Pure reuse check for a cached host-local care floor route: stays valid until the host moves materially in world space
     *  (1.0 block for a refused route, 0.25 blocks for a found one) or host-local geometry, riders, body size, or kind changes. */
    public static boolean meetCacheValid(UUID cachedHost, UUID liveHost, String cachedKind, String liveKind,
                                         boolean othersSame, double hostMoveSqr,
                                         double parentLocalMoveSqr, double childLocalMoveSqr, double localMoveTolSqr,
                                         double parentYawDeltaDeg, double childYawDeltaDeg,
                                         double parentSizeDelta, double childSizeDelta, boolean cachedOk) {
        if (!cachedHost.equals(liveHost) || !cachedKind.equals(liveKind) || !othersSame) return false;
        double hostTolSqr = cachedOk ? 0.0625 : 1.0;
        return hostMoveSqr < hostTolSqr
                && parentLocalMoveSqr < localMoveTolSqr
                && childLocalMoveSqr < localMoveTolSqr
                && Math.abs(parentYawDeltaDeg) < 5.0
                && Math.abs(childYawDeltaDeg) < 5.0
                && parentSizeDelta < 0.02
                && childSizeDelta < 0.02;
    }

    /** Whether a route cell may be crossed: calm always, non-falling open water only while escaping non-calm water. */
    static boolean waterPassable(boolean calm, boolean openWater, boolean escaping) {
        return calm || escaping && openWater;
    }

    /** Whether a captain holds her hull still instead of paddling: any rider visibly toileting, or during leisure cruising
     *  a frail/tired captain or a rider hopping, placing its own hat, or waiting beside its settling hat. */
    static boolean holdCruise(boolean frail, boolean danger, boolean riderOverboard,
                              boolean riderHopping, boolean riderPlacing, boolean riderHatSettling) {
        return riderOverboard || !danger && (frail || riderHopping || riderPlacing || riderHatSettling);
    }

    /** Whether an unfinished launch/hop ends {@code first_voyage} at once: falling in water always ends it; while still dry
     *  aboard the parent's hat with no own hat placed, the normal attempt budget applies so one drifted takeoff can re-evaluate. */
    static boolean firstVoyageAborts(boolean inWater, boolean wandering, boolean stillOnParentHat, int attemptsUsed) {
        return inWater || !wandering && !stillOnParentHat && attemptsUsed > 0;
    }

    /** Whether every cell under the straight line from (x0,z0) to (x1,z1) satisfies {@code open}, sampled each half block. */
    static boolean clearLine(double x0, double z0, double x1, double z1, BiPredicate<Integer, Integer> open) {
        int steps = (int) Math.ceil(Math.hypot(x1 - x0, z1 - z0) / .5);
        for (int i = 0; i <= steps; i++) {
            double f = steps == 0 ? 0 : (double) i / steps;
            if (!open.test((int) Math.floor(x0 + (x1 - x0) * f), (int) Math.floor(z0 + (z1 - z0) * f))) return false;
        }
        return true;
    }

    /** Everything connected to {@code start} over {@code next}, or null once it numbers {@code limit} or more (open ground). */
    static <T> Set<T> enclosed(T start, Function<T, ? extends Iterable<T>> next, int limit) {
        var seen = new HashSet<T>();
        var open = new ArrayDeque<T>();
        seen.add(start);
        open.add(start);
        while (!open.isEmpty()) {
            for (var n : next.apply(open.poll())) if (seen.add(n)) {
                if (seen.size() >= limit) return null;
                open.add(n);
            }
        }
        return seen;
    }

    /** Scans up to {@code limit} new candidates beyond {@code skip}, independent of how many entries {@code skip} already held. */
    static <K, T> T pickNew(Set<K> skip, int limit, Function<Set<K>, K> find, Function<K, T> accept) {
        for (int checked = 0; checked < limit; checked++) {
            var stand = find.apply(skip);
            if (stand == null) return null;
            skip.add(stand);
            var picked = accept.apply(stand);
            if (picked != null) return picked;
        }
        return null;
    }
}
