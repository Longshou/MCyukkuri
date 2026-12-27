package io.github.longshou.mcyukkuri.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Pure selection, filtering, cycling and direction helpers for the yukkuri compass. No Minecraft classes. */
public final class FinderLogic {
    public static final int RANGE = 500;
    public static final double NEAR_DISTANCE = 16.0;
    public static final int MAX_SKIPPED_KEYS = 8;

    /** How a household, settlement or individual lives, matching the mod's real world structures. */
    public enum LivingForm {
        ANY("any", false),
        SETTLEMENT("settlement", true),
        BAND("band", true),
        VILLAGE("village", true),
        VILLAGE_LED("village_led", true),
        CAVE("cave", true),
        BANDITS("bandits", true),
        FAMILY("family", false),
        AQUATIC("aquatic", false),
        SOLO("solo", false),
        PREDATOR_NEST("predator_nest", false);

        public final String id;
        public final boolean settlementCategory;

        LivingForm(String id, boolean settlementCategory) {
            this.id = id;
            this.settlementCategory = settlementCategory;
        }

        public static LivingForm byId(String id) {
            if (id == null || id.isEmpty()) return ANY;
            for (var form : values()) {
                if (form.id.equalsIgnoreCase(id) || form.name().equalsIgnoreCase(id)) return form;
            }
            return ANY;
        }

        /** Whether an ungenerated worldgen settlement structure could match this filter. */
        public boolean wantsStructures() {
            return this == ANY || this == SETTLEMENT || this == BAND || this == VILLAGE;
        }
    }

    /** Combined filter persisted on the compass item. Empty strings mean "any". */
    public record Filter(String species, String subspecies, LivingForm living) {
        public static final Filter ANY = new Filter("", "", LivingForm.ANY);

        public Filter {
            species = species == null ? "" : species.toLowerCase(Locale.ROOT);
            subspecies = subspecies == null ? "" : subspecies.toLowerCase(Locale.ROOT);
            living = living == null ? LivingForm.ANY : living;
        }

        public boolean hasSpecies() { return !species.isEmpty(); }
        public boolean hasSubspecies() { return !subspecies.isEmpty(); }
    }

    /**
     * One discoverable target in the current dimension.
     * {@code generated == false} means a predicted worldgen settlement whose chunk has not yet been created.
     */
    public record Entry(
            String key,
            LivingForm form,
            boolean hasLeader,
            boolean generated,
            boolean aquatic,
            int count,
            List<String> species,
            List<String> subspecies,
            int x,
            int y,
            int z
    ) {
        public Entry {
            species = species == null ? List.of() : List.copyOf(species);
            subspecies = subspecies == null ? List.of() : List.copyOf(subspecies);
        }

        public double distance(int ox, int oz) {
            return Math.hypot(x - ox, z - oz);
        }

        public boolean alive() {
            return !generated || count >= 0;
        }

        public boolean matches(Filter filter) {
            if (filter.living() != LivingForm.ANY) {
                switch (filter.living()) {
                    case SETTLEMENT -> {
                        if (!form.settlementCategory) return false;
                    }
                    case VILLAGE -> {
                        if (form != LivingForm.VILLAGE && form != LivingForm.VILLAGE_LED) return false;
                    }
                    case VILLAGE_LED -> {
                        if (form != LivingForm.VILLAGE_LED && !(form == LivingForm.CAVE && hasLeader)) return false;
                    }
                    case AQUATIC -> {
                        if (!aquatic && form != LivingForm.AQUATIC) return false;
                    }
                    default -> {
                        if (form != filter.living()) return false;
                    }
                }
            }
            if (filter.hasSpecies()) {
                // An ungenerated settlement does not yet have rolled residents; hide it when asking for a specific kind.
                if (!generated) return false;
                if (!species.contains(filter.species())) return false;
            }
            if (filter.hasSubspecies()) {
                if (!generated) return false;
                if (!subspecies.contains(filter.subspecies())) return false;
            }
            return generated ? count > 0 : true;
        }
    }

    /** Filter, range-bound, deduplicate by key, and sort nearest-first (tie-broken by key for determinism). */
    public static List<Entry> select(List<Entry> candidates, Filter filter, int ox, int oz, double maxRange) {
        double maxSq = maxRange * maxRange;
        var seen = new HashSet<String>();
        var out = new ArrayList<Entry>();
        for (var entry : candidates) {
            double dx = entry.x() - ox;
            double dz = entry.z() - oz;
            if (dx * dx + dz * dz > maxSq) continue;
            if (!entry.matches(filter)) continue;
            if (!seen.add(entry.key())) continue;
            out.add(entry);
        }
        out.sort(Comparator.comparingDouble((Entry e) -> distSq(e, ox, oz)).thenComparing(Entry::key));
        return List.copyOf(out);
    }

    private static double distSq(Entry e, int ox, int oz) {
        double dx = e.x() - ox;
        double dz = e.z() - oz;
        return dx * dx + dz * dz;
    }

    /** Keep {@code selectedKey} if still present and not dead; otherwise return the nearest non-dead entry. */
    public static Entry chooseOrNearest(List<Entry> sorted, String selectedKey, Set<String> deadKeys) {
        if (selectedKey != null && !selectedKey.isEmpty() && !deadKeys.contains(selectedKey)) {
            for (var entry : sorted) {
                if (entry.key().equals(selectedKey)) return entry;
            }
        }
        for (var entry : sorted) {
            if (!deadKeys.contains(entry.key())) return entry;
        }
        return null;
    }

    /**
     * Advance to the next find after {@code currentKey}, wrapping around.
     * Skips keys in {@code deadKeys} so a vanished settlement/household is never picked twice in a row.
     */
    public static Entry next(List<Entry> sorted, String currentKey, Set<String> deadKeys) {
        var live = new ArrayList<Entry>();
        for (var entry : sorted) {
            if (!deadKeys.contains(entry.key())) live.add(entry);
        }
        if (live.isEmpty()) return null;
        if (currentKey == null || currentKey.isEmpty()) return live.getFirst();
        int idx = -1;
        for (int i = 0; i < live.size(); i++) {
            if (live.get(i).key().equals(currentKey)) {
                idx = i;
                break;
            }
        }
        if (idx < 0) return live.getFirst();
        return live.get((idx + 1) % live.size());
    }

    /** Append a dead/skipped key while keeping only the most recent {@link #MAX_SKIPPED_KEYS} entries. */
    public static List<String> rememberSkipped(List<String> existing, String key) {
        var out = new ArrayList<String>();
        for (var k : existing) {
            if (!k.equals(key)) out.add(k);
        }
        out.add(key);
        while (out.size() > MAX_SKIPPED_KEYS) out.removeFirst();
        return List.copyOf(out);
    }

    /** True when the target is close enough to say "right nearby". */
    public static boolean isNear(double distance) {
        return distance <= NEAR_DISTANCE;
    }

    /** Round distance to a friendly block count for display (nearest 10, minimum 10 when not near). */
    public static int roundedDistance(double distance) {
        if (distance <= NEAR_DISTANCE) return 0;
        return Math.max(10, (int) Math.round(distance / 10.0) * 10);
    }

    /**
     * Eight-point compass direction key matching Minecraft axes:
     * +X = east, -X = west, +Z = south, -Z = north.
     */
    public static String directionKey(double dx, double dz) {
        // Angle in degrees from East (+X), turning clockwise toward South (+Z).
        double angle = Math.toDegrees(Math.atan2(dz, dx));
        if (angle < 0) angle += 360.0;
        int sector = (int) Math.round(angle / 45.0) & 7;
        return switch (sector) {
            case 0 -> "east";
            case 1 -> "southeast";
            case 2 -> "south";
            case 3 -> "southwest";
            case 4 -> "west";
            case 5 -> "northwest";
            case 6 -> "north";
            default -> "northeast";
        };
    }

    /**
     * Normalized needle rotation in [0, 1) where 0 points straight ahead for a viewer facing {@code viewerYawDegrees}.
     * Matches Minecraft yaw convention: 0 = south (+Z), 90 = west (-X), 180 = north (-Z), 270 = east (+X).
     */
    public static double needleAngle(double dx, double dz, float viewerYawDegrees) {
        double targetRad = Math.atan2(dz, dx);
        double viewerFacingRad = Math.toRadians(viewerYawDegrees) + Math.PI / 2.0;
        double diff = (targetRad - viewerFacingRad) / (Math.PI * 2.0);
        double wrapped = diff % 1.0;
        return wrapped < 0 ? wrapped + 1.0 : wrapped;
    }

    private FinderLogic() {}
}
