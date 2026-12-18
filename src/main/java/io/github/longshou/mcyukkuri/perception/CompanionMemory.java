package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Mode;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Observation;
import io.github.longshou.mcyukkuri.social.Bonds;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** One observer's latest located evidence. Recognition survives an empty scan, current sight never survives reload. */
public final class CompanionMemory {
    public enum Relation { CHILD, MATE }
    public record Entry(UUID id, Relation relation, boolean dependent, boolean maternal, String dimension, Vec3 lastPos, long lastTick,
                        Observation observation, long cry, long coldUntil, UUID convoy, long announced,
                        long edgeCall, long newbornCare) {
        public long age(long now) { return now - lastTick; }
    }

    private final YukkuriEntity body;
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private final Set<UUID> present = new HashSet<>();
    private final Set<UUID> vacant = new HashSet<>();

    public CompanionMemory(YukkuriEntity body) { this.body = body; }

    private String dimension() { return body.level().dimension().location().toString(); }
    private long now() { return body.level().getGameTime(); }
    public Entry entry(UUID id) { return entries.get(id); }
    public boolean local(Entry entry) { return entry != null && dimension().equals(entry.dimension()); }
    public boolean current(UUID id) { return present.contains(id) && local(entry(id)); }
    public boolean vacant(UUID id) { return vacant.contains(id); }
    public List<Entry> children() {
        return entries.values().stream().filter(e -> e.relation() == Relation.CHILD).toList();
    }
    public List<UUID> dependents() {
        return entries.values().stream().filter(Entry::dependent).map(Entry::id).toList();
    }

    /** Giving birth establishes the dependent even if she cannot see where it lands. */
    public void born(UUID id) { born(id, now()); }

    private void born(UUID id, long care) {
        entries.putIfAbsent(id, new Entry(id, Relation.CHILD, true, true, null, null, -1,
                new Observation(Mode.HEARD, 0, false, false, false, false, false, true, 0), -1, -1, null, -1, -1, care));
    }

    public void forget(UUID id) {
        entries.remove(id);
        present.remove(id);
        vacant.remove(id);
    }

    private boolean contact(YukkuriEntity other) {
        return body.hasPassenger(other) || other.hasPassenger(body)
                || body.isPassenger() && body.getRootVehicle() == other.getRootVehicle()
                || body.getLeashHolder() == other;
    }

    /** Shared by the scheduled pass and a deliberate look, including a rider looking back at the bank. */
    public void scan() {
        present.clear();
        if (!Senses.awake(body) || body.inert() || !body.family().adult()) return;
        var data = FamilyData.get((ServerLevel) body.level());
        for (var id : dependents()) if (!data.acknowledgesChild(body.getUUID(), id)) forget(id);
        if (entries.isEmpty() && body.family().partner() == null && data.children(body.getUUID()).isEmpty()) return;
        var near = body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(Senses.sightRange(body, null)),
                y -> y != body && y.isAlive());
        for (var other : near) sample(other, false);
        // Seeing the place empty defeats proximity grace, but never erases a waypoint or the child's identity.
        for (var e : entries.values()) {
            if (present.contains(e.id()) || !local(e)) continue;
            if (Senses.sees(body, e.lastPos().add(0, e.observation().size() / 2, 0), (net.minecraft.core.BlockPos) null, null))
                vacant.add(e.id());
        }
        var incidental = entries.values().stream().filter(e -> !e.dependent()).toList();
        for (int i = 0; i < incidental.size() - 8; i++) forget(incidental.get(i).id());
    }

    /** An active search can keep its eyes on the same child between ordinary scans. */
    public void look(YukkuriEntity other) {
        present.remove(other.getUUID());
        if (Senses.awake(body) && other.isAlive() && other.level() == body.level()) sample(other, false);
    }

    /** A real embark, handover, birth or landing. Only a participating or witnessing parent learns anything. */
    public static void changedCompany(YukkuriEntity child, boolean landing) {
        if (!(child.level() instanceof ServerLevel level)) return;
        for (var id : child.family().caregiverIds()) {
            if (id != null && level.getEntity(id) instanceof YukkuriEntity parent && Senses.awake(parent))
                parent.component(YukkuriComponents.COMPANION_MEMORY).sample(child, landing);
        }
    }

    private void sample(YukkuriEntity other, boolean landing) {
        boolean child = Bonds.parentOf(body, other) || body.family().caresFor(other);
        if (!child && !Bonds.eitherMate(body, other) || !body.life().canRecognize(other)) return;
        boolean touching = contact(other);
        var sight = touching ? Sight.Line.CLEAR : Senses.sight(body, other, null);
        if (sight == Sight.Line.HIDDEN) return;
        var mode = touching ? Mode.CONTACT : sight == Sight.Line.GLASS ? Mode.GLASS : Mode.CLEAR;
        var id = other.getUUID();
        var old = entry(id);
        boolean shore = !other.isInWaterOrBubble() && !other.isPassenger() && other.onGround();
        boolean landed = shore && (landing || local(old) && (old.observation().mode() == Mode.CONTACT
                || old.observation().landed() && old.lastPos().distanceToSqr(other.position()) <= 64));
        boolean dependent = child && body.family().caresFor(other) && other.childhood().shouldStayWithParents();
        boolean attended = dependent && !touching && attended(other);
        var observation = new Observation(mode, Math.max(3.5, 2 * other.family().followRadius()), shore, landed,
                dependent && other.family().atHome(), attended, other.isPassenger(), dependent && ParentCarry.needsCarry(other),
                other.growthScale() * other.getScale());
        present.add(id);
        vacant.remove(id);
        entries.put(id, new Entry(id, child ? Relation.CHILD : Relation.MATE, dependent, body.getUUID().equals(other.family().mother()), dimension(), other.position(), now(),
                observation, -1, old == null ? -1 : old.coldUntil(), touching || old == null ? null : old.convoy(),
                old == null ? -1 : old.announced(), touching || !local(old) ? -1 : old.edgeCall(),
                dependent && other.childhood().needsNewbornCare() ? now() : -1));
    }

    private boolean attended(YukkuriEntity child) {
        for (var id : child.family().caregiverIds()) {
            if (id == null || id.equals(body.getUUID())) continue;
            if (!(((ServerLevel) body.level()).getEntity(id) instanceof YukkuriEntity parent)
                    || !parent.isAlive() || !body.life().canRecognize(parent) || !parent.family().caresFor(child)) continue;
            if (Senses.sees(body, parent) && parent.distanceToSqr(child) <= 64) return true;
        }
        return false;
    }

    /** Called only by the recipient of a perceived cue. Occurrences have their own ages. */
    public void heard(YukkuriEntity child, Cue cue, UUID hull) {
        if (!body.family().adult() || !body.family().caresFor(child) || !body.life().canRecognize(child)) return;
        var id = child.getUUID();
        look(child);
        var old = entry(id);
        long now = now();
        boolean sound = !local(old) || Observation.sound().replaces(now, old.observation(), old.lastTick());
        if (sound) vacant.remove(id);
        entries.put(id, new Entry(id, Relation.CHILD, old == null || old.dependent(), body.getUUID().equals(child.family().mother()), dimension(),
                sound ? child.position() : old.lastPos(), now, sound ? Observation.sound() : old.observation(),
                cue == Cue.LOST_CRY && sound ? now : -1, cue == Cue.COLD_CRY ? child.speechEnd() : old == null ? -1 : old.coldUntil(),
                hull != null ? hull : old == null ? null : old.convoy(), hull != null ? now : old == null ? -1 : old.announced(),
                cue == Cue.TETHER_CALL ? now : local(old) ? old.edgeCall() : -1, old == null ? -1 : old.newbornCare()));
    }

    public void save(CompoundTag tag) {
        var list = new ListTag();
        for (var e : entries.values()) {
            if (!e.dependent()) continue;
            var t = new CompoundTag();
            t.putUUID("Child", e.id());
            t.putBoolean("Maternal", e.maternal());
            t.putLong("NewbornCare", e.newbornCare());
            if (e.lastPos() == null) {
                list.add(t);
                continue;
            }
            t.putString("Dimension", e.dimension());
            t.putDouble("X", e.lastPos().x);
            t.putDouble("Y", e.lastPos().y);
            t.putDouble("Z", e.lastPos().z);
            t.putLong("Tick", e.lastTick());
            var a = e.observation();
            t.putString("Mode", a.mode().name());
            t.putDouble("Side", a.side());
            t.putFloat("Size", a.size());
            t.putBoolean("Shore", a.shore());
            t.putBoolean("Landed", a.landed());
            t.putBoolean("Home", a.home());
            t.putBoolean("Attended", a.attended());
            t.putBoolean("Riding", a.riding());
            t.putBoolean("Carry", a.needsCarry());
            t.putBoolean("Vacant", vacant(e.id()));
            t.putLong("Cry", e.cry());
            if (e.convoy() != null) {
                t.putUUID("Convoy", e.convoy());
                t.putLong("Announced", e.announced());
            }
            list.add(t);
        }
        if (!list.isEmpty()) tag.put("KnownYoung", list);
    }

    public void load(CompoundTag tag) {
        entries.clear();
        present.clear();
        vacant.clear();
        for (var raw : tag.getList("KnownYoung", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) raw;
            if (!t.hasUUID("Child")) continue;
            UUID id = t.getUUID("Child");
            long care = t.contains("NewbornCare") ? t.getLong("NewbornCare") : -1;
            if (!t.contains("Dimension")) {
                born(id, care);
                continue;
            }
            var a = new Observation(Mode.valueOf(t.getString("Mode")), t.getDouble("Side"), t.getBoolean("Shore"),
                    t.getBoolean("Landed"), t.getBoolean("Home"), t.getBoolean("Attended"), t.getBoolean("Riding"),
                    t.getBoolean("Carry"), t.getFloat("Size"));
            entries.put(id, new Entry(id, Relation.CHILD, true, t.getBoolean("Maternal"), t.getString("Dimension"),
                    new Vec3(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z")), t.getLong("Tick"), a, t.getLong("Cry"),
                    -1, t.hasUUID("Convoy") ? t.getUUID("Convoy") : null, t.getLong("Announced"), -1, care));
            if (t.getBoolean("Vacant")) vacant.add(id);
        }
    }
}
