package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence.Fix;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The one lasting, saved memory of danger on each body: delegates pure danger state and decay rules
 * to {@link DangerLedger} (tested directly by {@code DangerLedgerTest}) while tracking live entity
 * references and {@code YukkuriDanger} NBT persistence.
 */
public final class DangerMemory {
    /** Public read-only snapshot for sibling packages (e.g. reluctant greeting replies in wp-greet-1227). */
    public record Offense(boolean known, String victimKind, float strength, float freshness,
                          int blows, boolean lethal, long sinceHarmTicks) {
        public static final Offense NONE = new Offense(false, "", 0f, 0f, 0, false, Long.MAX_VALUE);
        public boolean active() { return known && strength > DangerMath.ACTIVE_FLOOR; }
    }

    private final YukkuriEntity body;
    private final DangerLedger ledger;
    private final Map<UUID, LivingEntity> liveRefs = new HashMap<>();

    public DangerMemory(YukkuriEntity body) {
        this.body = body;
        this.ledger = new DangerLedger(
                () -> body.level() == null ? 0L : body.level().getGameTime(),
                () -> body.life().personality().intelligence(),
                () -> body.life().personality().boldness(),
                () -> body.life().personality().selfControl());
    }

    private long now() { return ledger.now(); }

    private boolean isLive(UUID id) {
        LivingEntity ref = liveRefs.get(id);
        DangerLedger.Entry e = ledger.actors.get(id);
        if (ref == null || e == null) return false;
        if (ref.isRemoved() || !ref.isAlive() || ref.level() != body.level()
                || ref.isSpectator() || ref.isInvisible()) {
            liveRefs.remove(id);
            return false;
        }
        return now() - e.lastSeenAt <= ThreatEvidence.LIVE_TICKS;
    }

    private Fix toFix(DangerLedger.Entry e) {
        boolean perceived = isLive(e.id);
        LivingEntity ref = perceived ? liveRefs.get(e.id) : null;
        Vec3 pos = ref != null ? ref.position() : new Vec3(e.x, e.y, e.z);
        return new Fix(e.id, pos, e.lastSeenAt, ref, e.kind == SourceKind.HUMAN, e.kind == SourceKind.PREDATOR);
    }

    private void pruneLive() {
        liveRefs.keySet().removeIf(id -> !ledger.actors.containsKey(id));
    }

    /** Records a sighting, hearing or alarm report of an entity (never overwrites a stronger harm history). */
    public void recordSighting(LivingEntity actor, SourceKind kind, int memoryTicks, boolean perceivedLive) {
        if (actor == null || actor == body) return;
        UUID id = actor.getUUID();
        Vec3 at = actor.position();
        ledger.recordSighting(id, kind, at.x, at.y, at.z, memoryTicks, this::isLive);
        if (perceivedLive) liveRefs.put(id, actor);
        else liveRefs.remove(id);
        pruneLive();
    }

    /** Records a cry from kin warning of {@code actor} (no live entity reference unless already seen). */
    public void recordCry(LivingEntity actor, SourceKind kind, int memoryTicks, boolean hurt) {
        if (actor == null || actor == body) return;
        UUID id = actor.getUUID();
        Vec3 at = actor.position();
        ledger.recordCry(id, kind, at.x, at.y, at.z, memoryTicks, hurt, this::isLive);
        if (!isLive(id)) liveRefs.remove(id);
        pruneLive();
    }

    /** Records a last-seen or heard position without fabricating harm or overwriting actor kind. */
    public void recordSightingPoint(UUID source, Vec3 at, int memoryTicks) {
        if (source == null || at == null) return;
        ledger.recordSightingPoint(source, at.x, at.y, at.z, memoryTicks, this::isLive);
        pruneLive();
    }

    /** Records a blow or witnessed harm by {@code actor} (human, predator, or hostile peer). */
    public void recordHarm(LivingEntity actor, SourceKind kind, float loss, String victimKind, boolean direct, boolean perceivedLive) {
        if (actor == null || actor == body) return;
        UUID id = actor.getUUID();
        Vec3 at = actor.position();
        BlockPos place = body.blockPosition();
        ledger.recordHarm(id, kind, at.x, at.y, at.z, true, place.getX(), place.getY(), place.getZ(),
                loss, victimKind, direct, perceivedLive, this::isLive);
        if (perceivedLive) liveRefs.put(id, actor);
        else if (!isLive(id)) liveRefs.remove(id);
        pruneLive();
    }

    /** Records witnessing a kin's death by an attacker ({@code killer == null} is grief only and ignored). */
    public void recordDeath(LivingEntity killer, SourceKind kind, BlockPos at, boolean nearHome) {
        if (killer == null || at == null) return;
        Vec3 kp = killer.position();
        boolean newlyEvac = ledger.recordDeath(killer.getUUID(), kind, kp.x, kp.y, kp.z,
                at.getX(), at.getY(), at.getZ(), nearHome, this::isLive);
        if (killer.isAlive()) liveRefs.put(killer.getUUID(), killer);
        if (newlyEvac) GameplayLog.event(body, "threat", "home evacuated blows={} ticks={} at={}",
                ledger.homeBlows, Math.max(0L, ledger.evacuateUntil - now()), at.toShortString());
        pruneLive();
    }

    /** Records a genuine point hazard with no entity behind it (collapse, falling block). */
    public void recordPoint(UUID source, Vec3 at, int memoryTicks) {
        if (source == null || at == null) return;
        ledger.recordPoint(source, at.x, at.y, at.z, memoryTicks, this::isLive);
        pruneLive();
    }

    /** Records a harm suffered at or near the body's home or settlement. */
    public void recordHomeHarm(BlockPos at, float loss, boolean lethal) {
        if (at == null) return;
        boolean newlyEvac = ledger.recordHomeHarm(at.getX(), at.getY(), at.getZ(), loss, lethal);
        if (newlyEvac) GameplayLog.event(body, "threat", "home evacuated blows={} ticks={} at={}",
                ledger.homeBlows, Math.max(0L, ledger.evacuateUntil - now()), at.toShortString());
    }

    public void remember(UUID actor, int ticks) { ledger.remember(actor, ticks); }

    public void forget(UUID actor) {
        ledger.forget(actor);
        if (!ledger.actors.containsKey(actor)) liveRefs.remove(actor);
    }

    public void easedByFood(UUID giver, double giverDistance) { ledger.easedByFood(giver, giverDistance); }

    public void easedByQuiet(UUID actor, long quietTicks) { ledger.easedByQuiet(actor, quietTicks); }

    // ---- public reads ----

    public Offense offenseOf(UUID actor) {
        var o = ledger.offenseOf(actor);
        return o == DangerLedger.Offense.NONE ? Offense.NONE
                : new Offense(o.known(), o.victimKind(), o.strength(), o.freshness(), o.blows(), o.lethal(), o.sinceHarmTicks());
    }

    public boolean isHostile(UUID actor) { return ledger.offenseOf(actor).active(); }

    /** True only when an active remembered harm warrants emergency threat flight (self, kin, or close friend). */
    public boolean isHostileThreat(UUID actor) {
        var o = ledger.offenseOf(actor);
        return o.active() && DangerMath.warrantsThreatFlight(o.victimKind());
    }

    public boolean isHeardOnly(UUID actor) { return ledger.isHeardOnly(actor); }

    public void dropLive(UUID actor) { if (actor != null) liveRefs.remove(actor); }

    public boolean hasActiveHumanHarm() { return ledger.hasActiveHumanHarm(); }

    public Fix activeFix() {
        var best = ledger.pickBest(now(), false, this::isLive);
        return best == null ? null : toFix(best);
    }

    public Fix threatFix() {
        var best = ledger.pickBest(now(), true, this::isLive);
        return best == null ? null : toFix(best);
    }

    public Fix fixOf(UUID actor) {
        var e = ledger.entryIfActive(actor, this::isLive);
        return e == null ? null : toFix(e);
    }

    public LivingEntity lastPerceived(UUID actor) { return actor == null ? null : liveRefs.get(actor); }

    public LivingEntity focusedEntity() { return ledger.focusedId == null ? null : liveRefs.get(ledger.focusedId); }

    public float acuteAlert() { return ledger.acuteAlert(); }

    public double alert() { return Math.max(ledger.acuteAlert(), body.person().alert()); }

    public boolean struckBy(UUID actor) { return ledger.struckBy(actor); }

    public boolean struckPerceived() {
        return ledger.focusedId != null && ledger.actors.get(ledger.focusedId) != null
                && ledger.actors.get(ledger.focusedId).direct && isLive(ledger.focusedId);
    }

    public boolean perceivedNow() {
        for (UUID id : ledger.actors.keySet()) if (isLive(id)) return true;
        return false;
    }

    public boolean knows(UUID actor) { return fixOf(actor) != null; }

    public int blowsFrom(UUID actor) { return ledger.blowsFrom(actor); }

    public long lastHarmAt(UUID actor) { return ledger.lastHarmAt(actor); }

    public boolean hasHarm(UUID actor) { return ledger.hasHarm(actor); }

    public int hideTicks(UUID actor, boolean nearHome, boolean cornered) {
        return ledger.hideTicks(actor, nearHome, body.family().adult(), cornered);
    }

    // ---- home danger & evacuation (read by wp-migrate-1227 and FlightPlanner) ----

    public float homeDanger() { return ledger.homeDanger(); }

    public int homeBlows() { return ledger.homeBlows(); }

    public BlockPos homeDangerPos() {
        return ledger.homeDanger() <= 0.05f || !ledger.hasHomeHarmPos ? null : new BlockPos(ledger.homeX, ledger.homeY, ledger.homeZ);
    }

    public boolean homeEvacuated() { return ledger.homeEvacuated(); }

    public boolean scoutDue() { return ledger.scoutDue(); }

    public void homeScoutedSafe() { ledger.homeScoutedSafe(); }

    public void homeScoutedDanger() { ledger.homeScoutedDanger(); }

    public boolean placeExcludes(BlockPos site, float nutrition, float urgentNutrition) {
        return site != null && ledger.placeExcludes(site.getX(), site.getZ(), nutrition, urgentNutrition);
    }

    public BlockPos nearbyDangerSpot(double range) {
        long now = now();
        BlockPos best = null;
        double bestSq = range * range;
        BlockPos here = body.blockPosition();
        for (var p : ledger.places) {
            if (p.strengthAt(now) <= 0.15f) continue;
            BlockPos pos = new BlockPos(p.x(), p.y(), p.z());
            double d2 = here.distSqr(pos);
            if (d2 <= bestSq) { bestSq = d2; best = pos; }
        }
        return best;
    }

    // ---- persistence ----

    public void save(CompoundTag root) {
        long now = now();
        ledger.prune(now, this::isLive);
        pruneLive();
        float hd = ledger.homeDanger();
        if (ledger.actors.isEmpty() && ledger.places.isEmpty() && (ledger.homeBlows == 0 || hd <= 0.02f) && ledger.evacuateUntil <= now) return;
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (var e : ledger.actors.values()) {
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
        for (var p : ledger.places) {
            if (p.strengthAt(now) <= 0.02f) continue;
            CompoundTag item = new CompoundTag();
            item.putLong("Pos", new BlockPos(p.x(), p.y(), p.z()).asLong());
            if (p.actor() != null) item.putUUID("Actor", p.actor());
            item.putFloat("Str", p.intensity());
            item.putLong("At", p.lastAt());
            item.putLong("Fade", p.fadeTicks());
            placeList.add(item);
        }
        if (!placeList.isEmpty()) tag.put("Places", placeList);
        if (ledger.focusedId != null && ledger.actors.containsKey(ledger.focusedId)) tag.putUUID("Focus", ledger.focusedId);
        if (ledger.homeBlows > 0 && hd > 0.02f) {
            tag.putInt("HomeBlows", ledger.homeBlows);
            tag.putLong("HomeAt", ledger.lastHomeHarmAt);
            if (ledger.hasHomeHarmPos) tag.putLong("HomePos", new BlockPos(ledger.homeX, ledger.homeY, ledger.homeZ).asLong());
            if (ledger.evacuateUntil > now) tag.putLong("EvacUntil", ledger.evacuateUntil);
            if (ledger.scoutAt > 0) tag.putLong("ScoutAt", ledger.scoutAt);
            tag.putBoolean("ScoutDone", ledger.scoutReturned);
        }
        if (!tag.isEmpty()) root.put("YukkuriDanger", tag);
    }

    public void load(CompoundTag root) {
        liveRefs.clear();
        ledger.clear();
        if (!root.contains("YukkuriDanger", Tag.TAG_COMPOUND)) return;
        CompoundTag tag = root.getCompound("YukkuriDanger");
        for (Tag raw : tag.getList("Actors", Tag.TAG_COMPOUND)) {
            CompoundTag item = (CompoundTag) raw;
            if (!item.hasUUID("Id") || ledger.actors.size() >= DangerMath.MAX_ACTORS) continue;
            SourceKind kind = SourceKind.values()[Math.clamp(item.getByte("Kind"), 0, SourceKind.values().length - 1)];
            var e = new DangerLedger.Entry(item.getUUID("Id"), kind,
                    item.getDouble("X"), item.getDouble("Y"), item.getDouble("Z"), item.getLong("SeenAt"));
            e.lastHarmAt = item.getLong("HarmAt");
            e.fadeTicks = Math.max(200L, item.getLong("Fade"));
            e.strength = Math.clamp(item.getFloat("Str"), 0f, 1f);
            e.blows = Math.max(0, item.getInt("Blows"));
            e.direct = item.getBoolean("Direct");
            e.lethal = item.getBoolean("Lethal");
            e.heardOnly = item.getBoolean("Heard");
            e.victimKind = item.getString("Victim");
            ledger.actors.put(e.id, e);
        }
        for (Tag raw : tag.getList("Places", Tag.TAG_COMPOUND)) {
            CompoundTag item = (CompoundTag) raw;
            if (!item.contains("Pos", Tag.TAG_LONG) || ledger.places.size() >= DangerMath.MAX_PLACES) continue;
            BlockPos pos = BlockPos.of(item.getLong("Pos"));
            ledger.places.add(new DangerLedger.PlaceEntry(pos.getX(), pos.getY(), pos.getZ(),
                    item.hasUUID("Actor") ? item.getUUID("Actor") : null,
                    Math.clamp(item.getFloat("Str"), 0f, 1f),
                    item.getLong("At"), Math.max(200L, item.getLong("Fade"))));
        }
        if (tag.hasUUID("Focus")) ledger.focusedId = tag.getUUID("Focus");
        ledger.homeBlows = Math.max(0, tag.getInt("HomeBlows"));
        if (ledger.homeBlows > 0) {
            ledger.lastHomeHarmAt = tag.getLong("HomeAt");
            if (tag.contains("HomePos", Tag.TAG_LONG)) {
                BlockPos p = BlockPos.of(tag.getLong("HomePos"));
                ledger.hasHomeHarmPos = true;
                ledger.homeX = p.getX();
                ledger.homeY = p.getY();
                ledger.homeZ = p.getZ();
            }
            ledger.evacuateUntil = tag.getLong("EvacUntil");
            ledger.scoutAt = tag.getLong("ScoutAt");
            ledger.scoutReturned = tag.getBoolean("ScoutDone");
        }
    }
}
