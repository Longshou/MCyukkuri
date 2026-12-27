package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence.Fix;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The one lasting, saved memory of danger on each body: who harmed or frightened it, where, how
 * badly, how often, when, and whether seen, felt or heard from a kin's cry. Humans, hunters, hostile
 * kin and point hazards all enter through here. ThreatReaction, PersonAwareness, SocialDisposition,
 * ForageThreat, greeting hooks ({@link #offenseOf}) and migration hooks ({@link #homeDanger}) all
 * read this single source.
 */
public final class DangerMemory {
    /** Public read-only snapshot for sibling packages (e.g. reluctant greeting replies in wp-greet-1227). */
    public record Offense(boolean known, String victimKind, float strength, float freshness,
                          int blows, boolean lethal, long sinceHarmTicks) {
        public static final Offense NONE = new Offense(false, "", 0f, 0f, 0, false, Long.MAX_VALUE);
        public boolean active() { return known && strength > DangerMath.ACTIVE_FLOOR; }
    }

    /** One remembered dangerous spot where harm occurred, avoided until it fades or hunger wins. */
    public record Place(BlockPos pos, UUID actor, float intensity, long lastAt, long fadeTicks) {
        public float strengthAt(long now) {
            return DangerMath.remaining(intensity, now - lastAt, fadeTicks);
        }
    }

    private static final class Entry {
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
        LivingEntity liveRef;

        Entry(UUID id, SourceKind kind, Vec3 at, long now) {
            this.id = id;
            this.kind = kind;
            this.x = at.x;
            this.y = at.y;
            this.z = at.z;
            this.lastSeenAt = now;
            this.lastHarmAt = Long.MIN_VALUE / 4;
            this.fadeTicks = 1200;
        }

        Vec3 at() { return new Vec3(x, y, z); }

        void setAt(Vec3 at) {
            this.x = at.x;
            this.y = at.y;
            this.z = at.z;
        }

        long stimulusAt() { return Math.max(lastSeenAt, lastHarmAt); }

        float strengthAt(long now) {
            long anchor = lastHarmAt > Long.MIN_VALUE / 8 ? lastHarmAt : lastSeenAt;
            return DangerMath.remaining(strength, now - anchor, fadeTicks);
        }

        float freshnessAt(long now, int boldness) {
            float s = strengthAt(now);
            long acute = DangerMath.acuteWindow(s, blows, lethal, boldness);
            return DangerMath.acuteAlert(s, now - stimulusAt(), acute);
        }

        boolean live(long now, YukkuriEntity body) {
            if (liveRef == null) return false;
            if (liveRef.isRemoved() || !liveRef.isAlive() || liveRef.level() != body.level()
                    || liveRef.isSpectator() || liveRef.isInvisible()) {
                liveRef = null;
                return false;
            }
            return now - lastSeenAt <= ThreatEvidence.LIVE_TICKS;
        }

        Fix toFix(long now, YukkuriEntity body) {
            boolean perceived = live(now, body);
            Vec3 pos = perceived ? liveRef.position() : at();
            return new Fix(id, pos, lastSeenAt, perceived ? liveRef : null,
                    kind == SourceKind.HUMAN, kind == SourceKind.PREDATOR);
        }
    }

    private final YukkuriEntity body;
    private final Map<UUID, Entry> actors = new LinkedHashMap<>();
    private final List<Place> places = new ArrayList<>();
    private UUID focusedId;
    private int homeBlows;
    private long lastHomeHarmAt = Long.MIN_VALUE / 4;
    private BlockPos lastHomeHarmPos;
    private long evacuateUntil;
    private long scoutAt;
    private boolean scoutReturned;

    public DangerMemory(YukkuriEntity body) {
        this.body = body;
    }

    private long now() { return body.level() == null ? 0L : body.level().getGameTime(); }
    private int intel() { return body.life().personality().intelligence(); }
    private int bold() { return body.life().personality().boldness(); }
    private int control() { return body.life().personality().selfControl(); }

    private void prune(long now) {
        actors.values().removeIf(e -> {
            if (e.liveRef != null && !e.liveRef.isAlive()) e.liveRef = null;
            if (e.strength > 0f) return e.strengthAt(now) <= 0.01f && !e.live(now, body);
            return now - e.lastSeenAt > e.fadeTicks && !e.live(now, body);
        });
        if (focusedId != null && !actors.containsKey(focusedId)) focusedId = null;
        places.removeIf(p -> p.strengthAt(now) <= 0.02f);
        if (evacuateUntil > 0 && now >= evacuateUntil && scoutReturned) evacuateUntil = 0;
    }

    private Entry entry(UUID id, SourceKind kind, Vec3 at, long now) {
        Entry e = actors.get(id);
        if (e != null) {
            e.kind = kind;
            return e;
        }
        if (actors.size() >= DangerMath.MAX_ACTORS) {
            actors.entrySet().stream()
                    .min(Comparator.comparingDouble(en -> en.getValue().strengthAt(now) + (en.getValue().live(now, body) ? 2.0 : 0.0)))
                    .map(Map.Entry::getKey)
                    .ifPresent(actors::remove);
        }
        e = new Entry(id, kind, at, now);
        actors.put(id, e);
        return e;
    }

    private void recordPlace(BlockPos pos, UUID actor, float intensity, long fade, long now) {
        BlockPos imm = pos.immutable();
        for (int i = 0; i < places.size(); i++) {
            Place p = places.get(i);
            if (p.pos.distSqr(imm) <= 36) {
                float next = Math.max(p.strengthAt(now), intensity);
                places.set(i, new Place(imm, actor, Math.min(1f, next), now, Math.max(p.fadeTicks, fade)));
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
        places.add(new Place(imm, actor, Math.min(1f, intensity), now, fade));
    }

    /** Records a sighting, hearing or alarm report of an entity (never overwrites a stronger harm history). */
    public void recordSighting(LivingEntity actor, SourceKind kind, int memoryTicks, boolean perceivedLive) {
        if (actor == null || actor == body) return;
        long now = now();
        prune(now);
        Entry e = entry(actor.getUUID(), kind, actor.position(), now);
        e.setAt(actor.position());
        e.lastSeenAt = now;
        e.liveRef = perceivedLive ? actor : null;
        if (e.strength <= 0f) {
            e.fadeTicks = Math.max(memoryTicks, DangerMath.fadeTicks(kind, 0, false, !perceivedLive, intel(), bold()));
        } else {
            // Re-sighting an existing harmer refreshes lastSeenAt without erasing its fade or blows.
            e.fadeTicks = Math.max(e.fadeTicks, memoryTicks);
        }
        if (focusedId == null || !actors.containsKey(focusedId) || e.strengthAt(now) >= focusedStrength(now)) {
            focusedId = e.id;
        }
    }

    /** Records a cry from kin warning of {@code actor} (no live entity reference unless already seen). */
    public void recordCry(LivingEntity actor, SourceKind kind, int memoryTicks, boolean hurt) {
        if (actor == null || actor == body) return;
        long now = now();
        prune(now);
        Entry e = entry(actor.getUUID(), kind, actor.position(), now);
        if (!e.live(now, body)) {
            e.setAt(actor.position());
            e.liveRef = null;
        }
        e.lastSeenAt = now;
        if (hurt) {
            float decayed = e.strengthAt(now);
            String victim = "struck_kin";
            if (DangerMath.harmRank(victim) > DangerMath.harmRank(e.victimKind)) e.victimKind = victim;
            if (e.blows == 0 || now - e.lastHarmAt >= 20) e.blows++;
            e.heardOnly = e.blows == 1 && !e.direct;
            e.strength = DangerMath.grow(decayed, DangerMath.harmGain(0.5f, victim, false) * 0.6f);
            e.lastHarmAt = now;
            e.fadeTicks = Math.max(e.fadeTicks, DangerMath.fadeTicks(kind, e.blows, e.lethal, e.heardOnly, intel(), bold()));
            focusedId = e.id;
        } else {
            e.fadeTicks = Math.max(e.fadeTicks, memoryTicks);
            if (focusedId == null) focusedId = e.id;
        }
    }

    /** Records a blow or witnessed harm by {@code actor} (human, predator, or hostile peer). */
    public void recordHarm(LivingEntity actor, SourceKind kind, float loss, String victimKind, boolean direct, boolean perceivedLive) {
        if (actor == null || actor == body) return;
        long now = now();
        prune(now);
        Entry e = entry(actor.getUUID(), kind, actor.position(), now);
        float decayed = e.strengthAt(now);
        if (perceivedLive) {
            e.setAt(actor.position());
            e.liveRef = actor;
            e.lastSeenAt = now;
        } else if (!e.live(now, body)) {
            e.setAt(actor.position());
            e.liveRef = null;
            e.lastSeenAt = now;
        }
        // Only increment blows on distinct hits (avoids double-counting victim + witness paths on the same tick).
        boolean newHit = now - e.lastHarmAt >= 8 || direct && !e.direct;
        if (newHit) {
            e.blows++;
            e.strength = DangerMath.grow(decayed, DangerMath.harmGain(loss, victimKind, false));
        } else {
            e.strength = Math.max(e.strength, DangerMath.grow(decayed, DangerMath.harmGain(loss, victimKind, false)));
        }
        e.direct |= direct;
        e.heardOnly = false;
        if (DangerMath.harmRank(victimKind) > DangerMath.harmRank(e.victimKind)) e.victimKind = victimKind;
        e.lastHarmAt = now;
        e.fadeTicks = Math.max(e.fadeTicks, DangerMath.fadeTicks(kind, e.blows, e.lethal, false, intel(), bold()));
        focusedId = e.id;
        recordPlace(body.blockPosition(), e.id, e.strength, e.fadeTicks, now);
    }

    /** Records witnessing a kin's death (by {@code killer}, or unknown hazard if null). */
    public void recordDeath(LivingEntity killer, SourceKind kind, BlockPos at, boolean nearHome) {
        long now = now();
        prune(now);
        UUID id = killer != null ? killer.getUUID() : new UUID(at.asLong(), 1L);
        SourceKind srcKind = killer != null ? kind : SourceKind.POINT;
        Vec3 pos = killer != null ? killer.position() : Vec3.atBottomCenterOf(at);
        Entry e = entry(id, srcKind, pos, now);
        e.setAt(pos);
        e.liveRef = killer != null && killer.isAlive() ? killer : null;
        e.lastSeenAt = now;
        e.lastHarmAt = now;
        e.lethal = true;
        e.heardOnly = false;
        e.blows = Math.max(e.blows + 1, 2);
        e.victimKind = "killed_kin";
        e.strength = 1.0f;
        e.fadeTicks = DangerMath.fadeTicks(srcKind, e.blows, true, false, intel(), bold());
        focusedId = e.id;
        recordPlace(at, id, 1.0f, e.fadeTicks, now);
        if (nearHome) recordHomeHarm(at, 4f, true);
    }

    /** Records a harm with no entity behind it (collapse, falling block). */
    public void recordPoint(UUID source, Vec3 at, int memoryTicks) {
        long now = now();
        prune(now);
        Entry e = entry(source, SourceKind.POINT, at, now);
        e.setAt(at);
        e.liveRef = null;
        e.lastSeenAt = now;
        e.lastHarmAt = now;
        e.direct = true;
        e.strength = Math.max(e.strengthAt(now), 0.55f);
        e.blows = Math.max(e.blows, 1);
        e.victimKind = "struck_me";
        e.fadeTicks = Math.max(memoryTicks, DangerMath.fadeTicks(SourceKind.POINT, e.blows, false, false, intel(), bold()));
        focusedId = e.id;
        recordPlace(BlockPos.containing(at), source, e.strength, e.fadeTicks, now);
    }

    /** Records a harm suffered at or near the body's home or settlement (feeds temporary evacuation and migration hook). */
    public void recordHomeHarm(BlockPos at, float loss, boolean lethal) {
        long now = now();
        // Reset counter if the previous home incident faded out entirely.
        if (homeBlows > 0 && DangerMath.homeDanger(homeBlows, now - lastHomeHarmAt, intel(), bold()) <= 0.05f) {
            homeBlows = 0;
        }
        if (now - lastHomeHarmAt >= 12 || lethal) {
            homeBlows += lethal ? 2 : (loss >= 1.5f ? 2 : 1);
        }
        lastHomeHarmAt = now;
        lastHomeHarmPos = at.immutable();
        long evac = DangerMath.evacuationTicks(homeBlows, bold());
        if (evac > 0) {
            boolean newlyEvac = evacuateUntil <= now;
            evacuateUntil = Math.max(evacuateUntil, now + evac);
            scoutAt = now + Math.max(600L, evac / 2);
            scoutReturned = false;
            if (newlyEvac) GameplayLog.event(body, "threat", "home evacuated blows={} ticks={} at={}", homeBlows, evac, at.toShortString());
        }
    }

    /** Quietly refreshes the memory of a danger already known (never refreshes position or live reference). */
    public void remember(UUID actor, int ticks) {
        if (actor == null) return;
        long now = now();
        Entry e = actors.get(actor);
        if (e != null) e.fadeTicks = Math.max(e.fadeTicks, (now - Math.max(e.lastSeenAt, e.lastHarmAt)) + ticks);
    }

    /** Clears one actor's non-harm sighting (e.g. a peer yielding in a quarrel), keeping permanent memory if lethal/harmed. */
    public void forget(UUID actor) {
        if (actor == null) return;
        Entry e = actors.get(actor);
        if (e == null) return;
        if (e.lethal || e.blows >= 2) {
            e.liveRef = null;
            return;
        }
        actors.remove(actor);
        if (actor.equals(focusedId)) focusedId = null;
    }

    /** A giver laid food down on the ground and kept their distance while this body ate it: eases distrust slowly. */
    public void easedByFood(UUID giver, double giverDistance) {
        if (giver == null || giverDistance < DangerMath.SAFE_FOOD_DISTANCE) return;
        long now = now();
        Entry e = actors.get(giver);
        if (e == null || e.lethal) return;
        float current = e.strengthAt(now);
        if (current <= 0f) return;
        e.strength = DangerMath.afterSafeFood(current);
        e.lastHarmAt = now;
        if (e.strength <= DangerMath.ACTIVE_FLOOR) e.blows = Math.max(0, e.blows - 1);
    }

    // ---- public reads ----

    /** One clear call for wp-greet-1227 and interaction gates: what this person has done and how fresh it is. */
    public Offense offenseOf(UUID actor) {
        if (actor == null) return Offense.NONE;
        long now = now();
        Entry e = actors.get(actor);
        if (e == null || e.blows <= 0 && !e.lethal) return Offense.NONE;
        float s = e.strengthAt(now);
        if (s <= DangerMath.ACTIVE_FLOOR) return Offense.NONE;
        return new Offense(true, e.victimKind, s, e.freshnessAt(now, bold()), e.blows, e.lethal, Math.max(0L, now - e.lastHarmAt));
    }

    /** Whether {@code actor} is an active danger/harmer in memory right now. */
    public boolean isHostile(UUID actor) {
        return offenseOf(actor).active();
    }

    /** Clears only the live reference when the actor leaves sight or becomes invalid (never forgets harm). */
    public void dropLive(UUID actor) {
        Entry e = actor == null ? null : actors.get(actor);
        if (e != null) e.liveRef = null;
    }

    /** Whether this body remembers harm from any human that is still active. */
    public boolean hasActiveHumanHarm() {
        long now = now();
        for (Entry e : actors.values()) {
            if (e.kind == SourceKind.HUMAN && (e.blows > 0 || e.lethal) && e.strengthAt(now) > DangerMath.ACTIVE_FLOOR)
                return true;
        }
        return false;
    }

    /** Strongest currently remembered or perceived danger (any kind: human, predator, peer, point). */
    public Fix activeFix() {
        long now = now();
        Entry best = pickBest(now, false);
        return best == null ? null : best.toFix(now, body);
    }

    /** Strongest active danger, filtered to acute/perceived ones suitable for driving ThreatReaction. */
    public Fix threatFix() {
        long now = now();
        Entry best = pickBest(now, true);
        return best == null ? null : best.toFix(now, body);
    }

    /** Fix for one specific actor if known (never leaks a live entity when out of sight). */
    public Fix fixOf(UUID actor) {
        if (actor == null) return null;
        long now = now();
        Entry e = actors.get(actor);
        if (e == null) return null;
        if (e.strength > 0f && e.strengthAt(now) <= 0.01f && !e.live(now, body)) return null;
        if (e.strength <= 0f && now - e.lastSeenAt > e.fadeTicks && !e.live(now, body)) return null;
        return e.toFix(now, body);
    }

    /** Living entity reference for re-sighting checks ONLY (never exposed to flight steering). */
    public LivingEntity lastPerceived(UUID actor) {
        Entry e = actor == null ? null : actors.get(actor);
        return e == null ? null : e.liveRef;
    }

    /** Living entity of the focused danger for re-sighting checks ONLY. */
    public LivingEntity focusedEntity() {
        Entry e = focusedId == null ? null : actors.get(focusedId);
        return e == null ? null : e.liveRef;
    }

    /** Current acute alert level (0..1) driving Drive suppression of peaceful acts. */
    public float acuteAlert() {
        long now = now();
        float best = 0f;
        for (Entry e : actors.values()) {
            best = Math.max(best, e.freshnessAt(now, bold()));
        }
        return best;
    }

    /** Combined alert (0..1) for Drive: max of acute danger memory and immediate PersonAwareness proximity. */
    public double alert() {
        return Math.max(acuteAlert(), body.person().alert());
    }

    /** Whether the body remembers this actor having struck it directly or is fleeing an acute peer/predator hit. */
    public boolean struckBy(UUID actor) {
        Entry e = actor == null ? null : actors.get(actor);
        return e != null && e.direct && e.strengthAt(now()) > DangerMath.ACTIVE_FLOOR;
    }

    public boolean struckPerceived() {
        long now = now();
        Entry e = focusedId == null ? null : actors.get(focusedId);
        return e != null && e.direct && e.live(now, body);
    }

    public boolean perceivedNow() {
        long now = now();
        for (Entry e : actors.values()) if (e.live(now, body)) return true;
        return false;
    }

    public boolean knows(UUID actor) { return fixOf(actor) != null; }

    public int blowsFrom(UUID actor) {
        Entry e = actor == null ? null : actors.get(actor);
        return e == null || e.strengthAt(now()) <= DangerMath.ACTIVE_FLOOR ? 0 : e.blows;
    }

    public long lastHarmAt(UUID actor) {
        Entry e = actor == null ? null : actors.get(actor);
        return e == null ? Long.MIN_VALUE / 4 : e.lastHarmAt;
    }

    /** Hide duration (ticks) appropriate for what this body just went through. */
    public int hideTicks(UUID actor, boolean nearHome, boolean cornered) {
        long now = now();
        Entry e = actor == null ? pickBest(now, true) : actors.get(actor);
        if (e == null) return DangerMath.MIN_HARM_HIDE;
        boolean peerOnly = e.kind == SourceKind.PEER && !e.lethal;
        return DangerMath.hideTicks(e.strengthAt(now), e.blows, nearHome, body.family().adult(),
                peerOnly, cornered, bold(), control());
    }

    // ---- home danger & evacuation (read by wp-migrate-1227 and FlightPlanner) ----

    /** Current danger score against this body's home (0..1.5), fading slowly over days. */
    public float homeDanger() {
        return DangerMath.homeDanger(homeBlows, now() - lastHomeHarmAt, intel(), bold());
    }

    public int homeBlows() {
        return homeDanger() <= 0.05f ? 0 : homeBlows;
    }

    public BlockPos homeDangerPos() {
        return homeDanger() <= 0.05f ? null : lastHomeHarmPos;
    }

    /** True while this household should stay away from its repeatedly attacked home. */
    public boolean homeEvacuated() {
        long now = now();
        return homeBlows() >= 2 && evacuateUntil > now;
    }

    /** True when the evacuation wait is ready for one adult scout to check whether home is safe. */
    public boolean scoutDue() {
        long now = now();
        return homeBlows() >= 2 && !scoutReturned && evacuateUntil > 0 && now >= scoutAt;
    }

    /** Marks the home as safe after a scout checked and saw no attacker. */
    public void homeScoutedSafe() {
        scoutReturned = true;
        evacuateUntil = 0;
    }

    /** Renews evacuation stay-away time after a scout spotted the attacker still there. */
    public void homeScoutedDanger() {
        long now = now();
        scoutReturned = false;
        long evac = Math.max(1200L, DangerMath.evacuationTicks(homeBlows, bold()) / 2);
        evacuateUntil = now + evac;
        scoutAt = now + evac;
    }

    /** Whether {@code site} falls inside a remembered dangerous spot given current hunger. */
    public boolean placeExcludes(BlockPos site, float nutrition, float urgentNutrition) {
        if (site == null) return false;
        long now = now();
        for (Place p : places) {
            if (DangerMath.placeExcludes(p.strengthAt(now), site.getX() - p.pos.getX(), site.getZ() - p.pos.getZ(),
                    nutrition, urgentNutrition, now - p.lastAt, p.fadeTicks)) return true;
        }
        return false;
    }

    /** Nearest remembered dangerous spot within {@code range} blocks (for cautious looking when passing). */
    public BlockPos nearbyDangerSpot(double range) {
        long now = now();
        BlockPos best = null;
        double bestSq = range * range;
        for (Place p : places) {
            if (p.strengthAt(now) <= 0.15f) continue;
            double d2 = body.blockPosition().distSqr(p.pos);
            if (d2 <= bestSq) { bestSq = d2; best = p.pos; }
        }
        return best;
    }

    private float focusedStrength(long now) {
        Entry e = focusedId == null ? null : actors.get(focusedId);
        return e == null ? 0f : e.strengthAt(now);
    }

    private Entry pickBest(long now, boolean acuteOnly) {
        Entry best = null;
        double bestScore = -1.0;
        for (Entry e : actors.values()) {
            boolean live = e.live(now, body);
            float s = e.strengthAt(now);
            if (s <= 0.01f && !live) continue;
            if (acuteOnly) {
                long acute = DangerMath.acuteWindow(s, e.blows, e.lethal, bold());
                boolean fresh = s > DangerMath.ACTIVE_FLOOR && now - e.stimulusAt() < acute;
                boolean immediate = live && (e.kind == SourceKind.PREDATOR || e.blows > 0 || e.lethal);
                if (!fresh && !immediate) continue;
            }
            double score = s + (live ? 0.6 : 0.0) + (e.direct ? 0.25 : 0.0) + (e.id.equals(focusedId) ? 0.05 : 0.0);
            if (score > bestScore) { bestScore = score; best = e; }
        }
        return best;
    }

    // ---- persistence ----

    public void save(CompoundTag root) {
        long now = now();
        prune(now);
        float hd = homeDanger();
        if (actors.isEmpty() && places.isEmpty() && (homeBlows == 0 || hd <= 0.02f) && evacuateUntil <= now) return;
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (Entry e : actors.values()) {
            float s = e.strengthAt(now);
            if (s <= 0.02f) continue;
            CompoundTag item = new CompoundTag();
            item.putUUID("Id", e.id);
            item.putByte("Kind", (byte) e.kind.ordinal());
            item.putDouble("X", e.x);
            item.putDouble("Y", e.y);
            item.putDouble("Z", e.z);
            item.putLong("SeenAt", e.lastSeenAt);
            item.putLong("HarmAt", e.lastHarmAt);
            item.putLong("Fade", e.fadeTicks);
            item.putFloat("Str", e.strength);
            item.putInt("Blows", e.blows);
            item.putBoolean("Direct", e.direct);
            item.putBoolean("Lethal", e.lethal);
            item.putBoolean("Heard", e.heardOnly);
            if (!e.victimKind.isEmpty()) item.putString("Victim", e.victimKind);
            list.add(item);
        }
        if (!list.isEmpty()) tag.put("Actors", list);
        ListTag placeList = new ListTag();
        for (Place p : places) {
            if (p.strengthAt(now) <= 0.02f) continue;
            CompoundTag item = new CompoundTag();
            item.putLong("Pos", p.pos.asLong());
            if (p.actor != null) item.putUUID("Actor", p.actor);
            item.putFloat("Str", p.intensity);
            item.putLong("At", p.lastAt);
            item.putLong("Fade", p.fadeTicks);
            placeList.add(item);
        }
        if (!placeList.isEmpty()) tag.put("Places", placeList);
        if (focusedId != null && actors.containsKey(focusedId)) tag.putUUID("Focus", focusedId);
        if (homeBlows > 0 && hd > 0.02f) {
            tag.putInt("HomeBlows", homeBlows);
            tag.putLong("HomeAt", lastHomeHarmAt);
            if (lastHomeHarmPos != null) tag.putLong("HomePos", lastHomeHarmPos.asLong());
            if (evacuateUntil > now) tag.putLong("EvacUntil", evacuateUntil);
            if (scoutAt > 0) tag.putLong("ScoutAt", scoutAt);
            tag.putBoolean("ScoutDone", scoutReturned);
        }
        if (!tag.isEmpty()) root.put("YukkuriDanger", tag);
    }

    public void load(CompoundTag root) {
        actors.clear();
        places.clear();
        focusedId = null;
        homeBlows = 0;
        lastHomeHarmAt = Long.MIN_VALUE / 4;
        lastHomeHarmPos = null;
        evacuateUntil = 0;
        scoutAt = 0;
        scoutReturned = false;
        if (!root.contains("YukkuriDanger", Tag.TAG_COMPOUND)) return;
        CompoundTag tag = root.getCompound("YukkuriDanger");
        for (Tag raw : tag.getList("Actors", Tag.TAG_COMPOUND)) {
            CompoundTag item = (CompoundTag) raw;
            if (!item.hasUUID("Id") || actors.size() >= DangerMath.MAX_ACTORS) continue;
            SourceKind kind = SourceKind.values()[Math.clamp(item.getByte("Kind"), 0, SourceKind.values().length - 1)];
            Entry e = new Entry(item.getUUID("Id"), kind, new Vec3(item.getDouble("X"), item.getDouble("Y"), item.getDouble("Z")), item.getLong("SeenAt"));
            e.lastHarmAt = item.getLong("HarmAt");
            e.fadeTicks = Math.max(200L, item.getLong("Fade"));
            e.strength = Math.clamp(item.getFloat("Str"), 0f, 1f);
            e.blows = Math.max(0, item.getInt("Blows"));
            e.direct = item.getBoolean("Direct");
            e.lethal = item.getBoolean("Lethal");
            e.heardOnly = item.getBoolean("Heard");
            e.victimKind = item.getString("Victim");
            actors.put(e.id, e);
        }
        for (Tag raw : tag.getList("Places", Tag.TAG_COMPOUND)) {
            CompoundTag item = (CompoundTag) raw;
            if (!item.contains("Pos", Tag.TAG_LONG) || places.size() >= DangerMath.MAX_PLACES) continue;
            places.add(new Place(BlockPos.of(item.getLong("Pos")),
                    item.hasUUID("Actor") ? item.getUUID("Actor") : null,
                    Math.clamp(item.getFloat("Str"), 0f, 1f),
                    item.getLong("At"), Math.max(200L, item.getLong("Fade"))));
        }
        if (tag.hasUUID("Focus")) focusedId = tag.getUUID("Focus");
        homeBlows = Math.max(0, tag.getInt("HomeBlows"));
        if (homeBlows > 0) {
            lastHomeHarmAt = tag.getLong("HomeAt");
            if (tag.contains("HomePos", Tag.TAG_LONG)) lastHomeHarmPos = BlockPos.of(tag.getLong("HomePos"));
            evacuateUntil = tag.getLong("EvacUntil");
            scoutAt = tag.getLong("ScoutAt");
            scoutReturned = tag.getBoolean("ScoutDone");
        }
    }
}
