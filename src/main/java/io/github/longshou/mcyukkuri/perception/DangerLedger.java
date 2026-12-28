package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * Pure, Minecraft-free danger state and rules backing {@link DangerMemory}. Every lasting danger,
 * non-harm sighting/alarm, point hazard, home-attack counter, food easing and quiet habituation
 * lives here so {@code DangerLedgerTest} verifies all invariants directly without Minecraft.
 */
final class DangerLedger {
    record Offense(boolean known, String victimKind, float strength, float freshness,
                   int blows, boolean lethal, long sinceHarmTicks) {
        static final Offense NONE = new Offense(false, "", 0f, 0f, 0, false, Long.MAX_VALUE);
        boolean active() { return known && strength > DangerMath.ACTIVE_FLOOR; }
    }

    record PlaceEntry(int x, int y, int z, UUID actor, float intensity, long lastAt, long fadeTicks) {
        float strengthAt(long now) { return DangerMath.remaining(intensity, now - lastAt, fadeTicks); }
    }

    static final class Entry {
        final UUID id;
        SourceKind kind;
        double x, y, z;
        long lastSeenAt;
        long lastHarmAt;
        long fadeTicks;
        float strength;
        int blows;
        boolean direct;
        boolean lethal;
        boolean heardOnly;
        String victimKind = "";

        Entry(UUID id, SourceKind kind, double x, double y, double z, long now) {
            this.id = id;
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.z = z;
            this.lastSeenAt = now;
            this.lastHarmAt = Long.MIN_VALUE / 4;
            this.fadeTicks = 0L;
        }

        void setAt(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        long harmAnchor() { return lastHarmAt > Long.MIN_VALUE / 8 ? lastHarmAt : lastSeenAt; }

        long stimulusAt() { return Math.max(lastSeenAt, lastHarmAt); }

        float strengthAt(long now) {
            return DangerMath.remaining(strength, now - harmAnchor(), fadeTicks);
        }

        float freshnessAt(long now, int boldness) {
            float s = strengthAt(now);
            long acute = DangerMath.acuteWindow(s, blows, lethal, boldness);
            return DangerMath.acuteAlert(s, now - stimulusAt(), acute);
        }

        boolean activeSighting(long now) {
            return strength <= 0f && fadeTicks > 0L && now - lastSeenAt < fadeTicks;
        }

        /** Adjusts the linear peak so strengthAt(now) equals {@code target} without resetting lastHarmAt. */
        void rescaleTo(float target, long now) {
            if (target <= 0f || fadeTicks <= 0L) {
                strength = 0f;
                return;
            }
            double factor = 1.0 - (double) Math.max(0L, now - harmAnchor()) / fadeTicks;
            strength = factor <= 0.01 ? 0f : (float) Math.clamp(target / factor, 0.0, 1.0);
        }
    }

    private final LongSupplier clock;
    private final IntSupplier intelFn, boldFn, controlFn;
    final Map<UUID, Entry> actors = new LinkedHashMap<>();
    final List<PlaceEntry> places = new ArrayList<>();
    UUID focusedId;
    int homeBlows;
    long lastHomeHarmAt = Long.MIN_VALUE / 4;
    boolean hasHomeHarmPos;
    int homeX, homeY, homeZ;
    long evacuateUntil;
    long scoutAt;
    boolean scoutReturned;

    DangerLedger(LongSupplier clock, IntSupplier intelFn, IntSupplier boldFn, IntSupplier controlFn) {
        this.clock = clock;
        this.intelFn = intelFn;
        this.boldFn = boldFn;
        this.controlFn = controlFn;
    }

    long now() { return clock.getAsLong(); }
    int intel() { return intelFn.getAsInt(); }
    int bold() { return boldFn.getAsInt(); }
    int control() { return controlFn.getAsInt(); }

    void clear() {
        actors.clear();
        places.clear();
        focusedId = null;
        homeBlows = 0;
        lastHomeHarmAt = Long.MIN_VALUE / 4;
        hasHomeHarmPos = false;
        evacuateUntil = 0;
        scoutAt = 0;
        scoutReturned = false;
    }

    void prune(long now, Predicate<UUID> isLive) {
        actors.values().removeIf(e -> {
            if (isLive.test(e.id)) return false;
            if (e.strength > 0f) return e.strengthAt(now) <= 0.01f;
            return now - e.lastSeenAt >= e.fadeTicks;
        });
        if (focusedId != null && !actors.containsKey(focusedId)) focusedId = null;
        places.removeIf(p -> p.strengthAt(now) <= 0.02f);
        if (evacuateUntil > 0 && now >= evacuateUntil && scoutReturned) evacuateUntil = 0;
    }

    private Entry entry(UUID id, SourceKind kind, double x, double y, double z, long now, Predicate<UUID> isLive) {
        Entry e = actors.get(id);
        if (e != null) {
            // Never downgrade a real actor (HUMAN/PREDATOR/PEER) into a POINT hazard.
            if (kind != SourceKind.POINT) e.kind = kind;
            return e;
        }
        if (actors.size() >= DangerMath.MAX_ACTORS) {
            actors.entrySet().stream()
                    .min(Comparator.comparingDouble(en -> en.getValue().strengthAt(now) + (isLive.test(en.getKey()) ? 2.0 : 0.0)))
                    .map(Map.Entry::getKey)
                    .ifPresent(actors::remove);
        }
        e = new Entry(id, kind, x, y, z, now);
        actors.put(id, e);
        return e;
    }

    void recordPlace(int x, int y, int z, UUID actor, float intensity, long fade, long now) {
        for (int i = 0; i < places.size(); i++) {
            PlaceEntry p = places.get(i);
            int dx = p.x - x, dy = p.y - y, dz = p.z - z;
            if (dx * dx + dy * dy + dz * dz <= 36) {
                float next = Math.max(p.strengthAt(now), intensity);
                places.set(i, new PlaceEntry(x, y, z, actor, Math.min(1f, next), now, Math.max(p.fadeTicks, fade)));
                return;
            }
        }
        if (places.size() >= DangerMath.MAX_PLACES) {
            int weakest = 0;
            float low = Float.MAX_VALUE;
            for (int i = 0; i < places.size(); i++) {
                float s = places.get(i).strengthAt(now);
                if (s < low) { low = s; weakest = i; }
            }
            places.remove(weakest);
        }
        places.add(new PlaceEntry(x, y, z, actor, Math.min(1f, intensity), now, fade));
    }

    void recordSighting(UUID id, SourceKind kind, double x, double y, double z, int memoryTicks, Predicate<UUID> isLive) {
        if (id == null) return;
        long now = now();
        prune(now, isLive);
        Entry e = entry(id, kind, x, y, z, now, isLive);
        e.setAt(x, y, z);
        e.lastSeenAt = now;
        if (e.strength <= 0f) e.fadeTicks = Math.max(e.fadeTicks, Math.max(1L, memoryTicks));
        else e.fadeTicks = Math.max(e.fadeTicks, memoryTicks);
        if (focusedId == null || !actors.containsKey(focusedId) || e.strengthAt(now) >= focusedStrength(now)) {
            focusedId = e.id;
        }
    }

    void recordSightingPoint(UUID id, double x, double y, double z, int memoryTicks, Predicate<UUID> isLive) {
        if (id == null) return;
        long now = now();
        prune(now, isLive);
        Entry e = actors.get(id);
        if (e == null) e = entry(id, SourceKind.POINT, x, y, z, now, isLive);
        if (!isLive.test(id)) e.setAt(x, y, z);
        e.lastSeenAt = now;
        e.fadeTicks = Math.max(e.fadeTicks, Math.max(1L, memoryTicks));
        if (focusedId == null) focusedId = e.id;
    }

    void recordCry(UUID id, SourceKind kind, double x, double y, double z, int memoryTicks, boolean hurt, Predicate<UUID> isLive) {
        if (id == null) return;
        long now = now();
        prune(now, isLive);
        Entry e = entry(id, kind, x, y, z, now, isLive);
        if (!isLive.test(id)) e.setAt(x, y, z);
        e.lastSeenAt = now;
        if (!hurt) {
            e.fadeTicks = Math.max(e.fadeTicks, Math.max(1L, memoryTicks));
            if (focusedId == null) focusedId = e.id;
            return;
        }
        // Relayed harm cries are weaker than witnessed blows and never stack on further relays.
        if (e.heardOnly && e.blows >= 1 && !e.direct) {
            e.fadeTicks = Math.max(e.fadeTicks, Math.max(1L, memoryTicks));
            return;
        }
        float decayed = e.strengthAt(now);
        String victim = "struck_kin";
        if (DangerMath.harmRank(victim) > DangerMath.harmRank(e.victimKind)) e.victimKind = victim;
        if (e.blows == 0 && !e.direct) {
            e.blows = 1;
            e.heardOnly = true;
            float cryGain = DangerMath.harmGain(0.5f, victim, false) * 0.45f;
            e.strength = Math.max(decayed, cryGain);
            e.lastHarmAt = now;
            e.fadeTicks = Math.max(e.fadeTicks, Math.max(memoryTicks, DangerMath.fadeTicks(kind, 1, e.lethal, true, intel(), bold())));
        } else {
            e.fadeTicks = Math.max(e.fadeTicks, Math.max(1L, memoryTicks));
        }
        if (focusedId == null || !actors.containsKey(focusedId) || e.strengthAt(now) >= focusedStrength(now)) {
            focusedId = e.id;
        }
    }

    void recordHarm(UUID id, SourceKind kind, double x, double y, double z, boolean hasPlace, int px, int py, int pz,
                    float loss, String victimKind, boolean direct, boolean perceivedLive, Predicate<UUID> isLive) {
        if (id == null) return;
        long now = now();
        prune(now, isLive);
        Entry e = entry(id, kind, x, y, z, now, isLive);
        float decayed = e.strengthAt(now);
        if (perceivedLive || !isLive.test(id)) {
            e.setAt(x, y, z);
            e.lastSeenAt = now;
        }
        boolean upgradeFromCry = e.heardOnly && !direct;
        boolean newHit = now - e.lastHarmAt >= 8 || direct && !e.direct || upgradeFromCry;
        if (newHit) {
            e.blows = upgradeFromCry ? Math.max(1, e.blows) : e.blows + 1;
            e.strength = DangerMath.grow(upgradeFromCry ? 0f : decayed, DangerMath.harmGain(loss, victimKind, false));
        } else {
            e.strength = Math.max(e.strength, DangerMath.grow(decayed, DangerMath.harmGain(loss, victimKind, false)));
        }
        e.direct |= direct;
        e.heardOnly = false;
        if (DangerMath.harmRank(victimKind) > DangerMath.harmRank(e.victimKind)) e.victimKind = victimKind;
        e.lastHarmAt = now;
        e.fadeTicks = Math.max(e.fadeTicks, DangerMath.fadeTicks(kind, e.blows, e.lethal, false, intel(), bold()));
        focusedId = e.id;
        if (hasPlace) recordPlace(px, py, pz, e.id, e.strength, e.fadeTicks, now);
    }

    /** Returns true if a home-evacuation state was newly entered. */
    boolean recordDeath(UUID killerId, SourceKind kind, double kx, double ky, double kz,
                        int ax, int ay, int az, boolean nearHome, Predicate<UUID> isLive) {
        // Deaths with no attacker (hunger, age, cold, illness) are grief, never a lethal danger.
        if (killerId == null) return false;
        long now = now();
        prune(now, isLive);
        Entry e = entry(killerId, kind, kx, ky, kz, now, isLive);
        e.setAt(kx, ky, kz);
        e.lastSeenAt = now;
        e.lastHarmAt = now;
        e.lethal = true;
        e.heardOnly = false;
        e.blows = Math.max(e.blows + 1, 2);
        e.victimKind = "killed_kin";
        e.strength = 1.0f;
        e.fadeTicks = DangerMath.fadeTicks(kind, e.blows, true, false, intel(), bold());
        focusedId = e.id;
        recordPlace(ax, ay, az, killerId, 1.0f, e.fadeTicks, now);
        return nearHome && recordHomeHarm(ax, ay, az, 4f, true);
    }

    /** Records a genuine hazard point (collapse, falling debris); never overwrites an actor or fabricates struck_me. */
    void recordPoint(UUID source, double x, double y, double z, int memoryTicks, Predicate<UUID> isLive) {
        if (source == null) return;
        long now = now();
        prune(now, isLive);
        Entry existing = actors.get(source);
        if (existing != null && existing.kind != SourceKind.POINT) {
            recordSightingPoint(source, x, y, z, memoryTicks, isLive);
            return;
        }
        Entry e = entry(source, SourceKind.POINT, x, y, z, now, isLive);
        e.setAt(x, y, z);
        e.lastSeenAt = now;
        e.lastHarmAt = now;
        e.strength = Math.max(e.strengthAt(now), 0.55f);
        e.fadeTicks = Math.max(memoryTicks, DangerMath.fadeTicks(SourceKind.POINT, 1, false, false, intel(), bold()));
        focusedId = e.id;
        recordPlace((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z), source, e.strength, e.fadeTicks, now);
    }

    /** Returns true when evacuation is newly entered. */
    boolean recordHomeHarm(int x, int y, int z, float loss, boolean lethal) {
        long now = now();
        if (homeBlows > 0 && DangerMath.homeDanger(homeBlows, now - lastHomeHarmAt, intel(), bold()) <= 0.05f) {
            homeBlows = 0;
        }
        if (now - lastHomeHarmAt >= 12 || lethal) {
            homeBlows += lethal ? 2 : (loss >= 1.5f ? 2 : 1);
        }
        lastHomeHarmAt = now;
        hasHomeHarmPos = true;
        homeX = x;
        homeY = y;
        homeZ = z;
        long evac = DangerMath.evacuationTicks(homeBlows, bold());
        if (evac <= 0) return false;
        boolean newlyEvac = evacuateUntil <= now;
        evacuateUntil = Math.max(evacuateUntil, now + evac);
        scoutAt = now + Math.max(600L, evac / 2);
        scoutReturned = false;
        return newlyEvac;
    }

    void remember(UUID actor, int ticks) {
        if (actor == null) return;
        long now = now();
        Entry e = actors.get(actor);
        if (e != null) e.fadeTicks = Math.max(e.fadeTicks, (now - e.harmAnchor()) + ticks);
    }

    void forget(UUID actor) {
        if (actor == null) return;
        Entry e = actors.get(actor);
        if (e == null) return;
        if (e.lethal || e.blows >= 2) return;
        actors.remove(actor);
        if (actor.equals(focusedId)) focusedId = null;
    }

    void easedByFood(UUID giver, double giverDistance) {
        if (giver == null || giverDistance < DangerMath.SAFE_FOOD_DISTANCE) return;
        long now = now();
        Entry e = actors.get(giver);
        if (e == null || e.lethal || e.kind == SourceKind.POINT) return;
        float current = e.strengthAt(now);
        if (current <= 0f) return;
        float next = DangerMath.afterSafeFood(current);
        e.rescaleTo(next, now);
        if (next <= DangerMath.ACTIVE_FLOOR) e.blows = Math.max(0, e.blows - 1);
    }

    /** Slowly eases non-lethal human harm while the person remains quietly in view without harming. */
    void easedByQuiet(UUID actor, long quietTicks) {
        if (actor == null || quietTicks <= 0L) return;
        long now = now();
        Entry e = actors.get(actor);
        if (e == null || e.lethal || e.kind != SourceKind.HUMAN) return;
        float current = e.strengthAt(now);
        if (current <= 0f) return;
        float drop = (float) (quietTicks / (12_000.0 * Math.max(1, e.blows)));
        float next = Math.max(0f, current - drop);
        e.rescaleTo(next, now);
        if (next <= DangerMath.ACTIVE_FLOOR) e.blows = 0;
    }

    Offense offenseOf(UUID actor) {
        if (actor == null) return Offense.NONE;
        long now = now();
        Entry e = actors.get(actor);
        if (e == null || e.kind == SourceKind.POINT || e.blows <= 0 && !e.lethal) return Offense.NONE;
        float s = e.strengthAt(now);
        if (s <= DangerMath.ACTIVE_FLOOR) return Offense.NONE;
        return new Offense(true, e.victimKind, s, e.freshnessAt(now, bold()), e.blows, e.lethal, Math.max(0L, now - e.lastHarmAt));
    }

    boolean struckMeBy(UUID actor, boolean ownedByCaller) {
        if (actor == null || ownedByCaller) return false;
        var offense = offenseOf(actor);
        return offense.active() && "struck_me".equals(offense.victimKind());
    }

    boolean isHeardOnly(UUID actor) {
        Entry e = actor == null ? null : actors.get(actor);
        return e != null && e.heardOnly && !e.direct;
    }

    boolean hasActiveHumanHarm() {
        long now = now();
        for (Entry e : actors.values()) {
            if (e.kind == SourceKind.HUMAN && (e.blows > 0 || e.lethal) && e.strengthAt(now) > DangerMath.ACTIVE_FLOOR)
                return true;
        }
        return false;
    }

    Entry entryIfActive(UUID actor, Predicate<UUID> isLive) {
        if (actor == null) return null;
        long now = now();
        Entry e = actors.get(actor);
        if (e == null) return null;
        boolean live = isLive.test(actor);
        if (e.strength > 0f && e.strengthAt(now) <= 0.01f && !live) return null;
        if (e.strength <= 0f && !e.activeSighting(now) && !live) return null;
        return e;
    }

    Entry pickBest(long now, boolean acuteOnly, Predicate<UUID> isLive) {
        Entry best = null;
        double bestScore = -1.0;
        for (Entry e : actors.values()) {
            boolean live = isLive.test(e.id);
            float s = e.strengthAt(now);
            boolean sighting = e.activeSighting(now);
            if (s <= 0.01f && !live && !sighting) continue;
            if (acuteOnly) {
                long acute = DangerMath.acuteWindow(s, e.blows, e.lethal, bold());
                boolean fresh = s > DangerMath.ACTIVE_FLOOR && now - e.stimulusAt() < acute;
                boolean immediate = live && (e.kind == SourceKind.PREDATOR || e.blows > 0 || e.lethal);
                if (!fresh && !immediate && !sighting) continue;
            }
            double score = (s > 0f ? s : 0.2) + (live ? 0.6 : 0.0) + (e.direct ? 0.25 : 0.0) + (e.id.equals(focusedId) ? 0.05 : 0.0);
            if (score > bestScore) { bestScore = score; best = e; }
        }
        return best;
    }

    float focusedStrength(long now) {
        Entry e = focusedId == null ? null : actors.get(focusedId);
        return e == null ? 0f : e.strengthAt(now);
    }

    float acuteAlert() {
        long now = now();
        float best = 0f;
        for (Entry e : actors.values()) best = Math.max(best, e.freshnessAt(now, bold()));
        return best;
    }

    boolean struckBy(UUID actor) {
        Entry e = actor == null ? null : actors.get(actor);
        return e != null && e.direct && e.strengthAt(now()) > DangerMath.ACTIVE_FLOOR;
    }

    int blowsFrom(UUID actor) {
        Entry e = actor == null ? null : actors.get(actor);
        return e == null || e.strengthAt(now()) <= DangerMath.ACTIVE_FLOOR ? 0 : e.blows;
    }

    long lastHarmAt(UUID actor) {
        Entry e = actor == null ? null : actors.get(actor);
        return e == null ? Long.MIN_VALUE / 4 : e.lastHarmAt;
    }

    boolean hasHarm(UUID actor) {
        long now = now();
        Entry e = actor == null ? pickBest(now, true, id -> false) : actors.get(actor);
        return e != null && (e.lethal || e.blows > 0 || e.strengthAt(now) > DangerMath.ACTIVE_FLOOR);
    }

    int hideTicks(UUID actor, boolean nearHome, boolean adult, boolean cornered) {
        long now = now();
        Entry e = actor == null ? pickBest(now, true, id -> false) : actors.get(actor);
        if (e == null) return DangerMath.hideTicks(0f, 0, nearHome, adult, false, cornered, bold(), control());
        boolean peerOnly = e.kind == SourceKind.PEER && !e.lethal;
        return DangerMath.hideTicks(e.strengthAt(now), e.blows, nearHome, adult, peerOnly, cornered, bold(), control());
    }

    float homeDanger() {
        return DangerMath.homeDanger(homeBlows, now() - lastHomeHarmAt, intel(), bold());
    }

    int homeBlows() {
        return homeDanger() <= 0.05f ? 0 : homeBlows;
    }

    boolean homeEvacuated() {
        return homeBlows() >= 2 && evacuateUntil > now();
    }

    boolean scoutDue() {
        return homeBlows() >= 2 && !scoutReturned && evacuateUntil > 0 && now() >= scoutAt;
    }

    void homeScoutedSafe() {
        scoutReturned = true;
        evacuateUntil = 0;
    }

    void homeScoutedDanger() {
        long now = now();
        scoutReturned = false;
        long evac = Math.max(1200L, DangerMath.evacuationTicks(homeBlows, bold()) / 2);
        evacuateUntil = now + evac;
        scoutAt = now + evac;
    }

    boolean placeExcludes(int sx, int sz, float nutrition, float urgentNutrition) {
        long now = now();
        int boldness = bold();
        for (PlaceEntry p : places) {
            if (DangerMath.placeExcludes(p.strengthAt(now), sx - p.x, sz - p.z,
                    nutrition, urgentNutrition, now - p.lastAt, p.fadeTicks, boldness)) return true;
        }
        return false;
    }
}
