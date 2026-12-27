package io.github.longshou.mcyukkuri.aquatic;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** Pure cache-key builders and bounded candidate scanning shared by {@link Waters} and {@link Ashore} (no Minecraft classes). */
final class WatersKeys {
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
