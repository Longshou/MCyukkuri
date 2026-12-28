package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Homecoming;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Landing;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Mode;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Observation;
import io.github.longshou.mcyukkuri.social.Bonds;
import java.util.ArrayList;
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
    public enum Relation { DEPENDENT, CHILD, PARENT_OR_MATE }
    /** {@code heading}: the way it faced when it was last seen, or from which it was last heard (degrees). */
    public record Entry(UUID id, Relation relation, boolean maternal, String dimension, Vec3 lastPos, float heading, long lastTick,
                        Observation observation, long cry, long coldUntil, UUID convoy, long announced,
                        long edgeCall, long newbornCare, Homecoming homecoming) {
        public long age(long now) { return now - lastTick; }
        public boolean dependent() { return relation == Relation.DEPENDENT; }
        public boolean child() { return relation != Relation.PARENT_OR_MATE; }
    }

    private final YukkuriEntity body;
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private final Set<UUID> present = new HashSet<>();
    private final Set<UUID> vacant = new HashSet<>();

    /** The captain of the expedition this body is on (itself when it leads); null off any expedition. Never saved: a trip ends on reload. */
    private UUID captain;

    public CompanionMemory(YukkuriEntity body) { this.body = body; }

    public UUID captain() { return captain; }
    /** This body set out behind {@code leader} (its own id when it leads the trip). */
    public void followCaptain(UUID leader) { captain = leader; }
    public void leaveParty() { captain = null; }
    /** Whether this body remembers {@code other} as being on its trip: the same captain, or the captain herself. */
    public boolean together(YukkuriEntity other) {
        return captain != null && captain.equals(other.component(YukkuriComponents.COMPANION_MEMORY).captain);
    }

    private String dimension() { return body.level().dimension().location().toString(); }
    private long now() { return body.level().getGameTime(); }
    public Entry entry(UUID id) { return entries.get(id); }
    public boolean local(Entry entry) { return entry != null && dimension().equals(entry.dimension()); }
    public boolean current(UUID id) { return present.contains(id) && Senses.awake(body) && local(entry(id)); }
    public boolean vacant(UUID id) { return vacant.contains(id); }
    public List<Entry> children() {
        return entries.values().stream().filter(Entry::child).toList();
    }
    public List<UUID> dependents() {
        return entries.values().stream().filter(Entry::dependent).map(Entry::id).toList();
    }
    /** Parents, foster caregivers or mates seen/heard recently in this dimension and not yet found vacant. */
    public List<Entry> recentKin(long maxAge) {
        long now = now();
        var out = new ArrayList<Entry>();
        for (var e : entries.values()) {
            if (e.relation() == Relation.PARENT_OR_MATE && local(e) && e.lastPos() != null
                    && !vacant.contains(e.id()) && e.age(now) >= 0 && e.age(now) <= maxAge) out.add(e);
        }
        return out;
    }

    /** Reading an offer never spends a witnessed return. The observer who just came home leaves the welcome to others. */
    public List<UUID> homecomings() {
        long now = now();
        if (now - body.family().cameHomeAt() <= Homecoming.WINDOW) return List.of();
        return entries.values().stream().filter(e -> local(e) && e.homecoming().arrivedAt(now) >= 0).map(Entry::id).toList();
    }

    public long takeHomecoming(UUID id) {
        var e = entry(id);
        return local(e) ? e.homecoming().take(now()) : -1;
    }

    private Homecoming homecoming(Entry old) {
        return local(old) ? old.homecoming() : new Homecoming();
    }

    /** Giving birth establishes the dependent even if she cannot see where it lands. */
    public void born(UUID id) { born(id, now()); }

    private void born(UUID id, long care) {
        entries.putIfAbsent(id, new Entry(id, Relation.DEPENDENT, true, null, null, 0, -1,
                new Observation(Mode.HEARD, 0, false, null, false, false, false, true, false, 0), -1, -1, null, -1, -1, care, new Homecoming()));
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
        if (!Senses.awake(body) || body.inert()) return;
        present.clear();
        var family = body.family();
        boolean home = family.atHome(), adult = family.adult();
        var data = FamilyData.get((ServerLevel) body.level());
        UUID selfId = body.getUUID();
        if (!entries.isEmpty()) {
            for (var it = entries.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next().getValue();
                if (e.dependent() && !data.acknowledgesChild(selfId, e.id())) {
                    it.remove();
                    present.remove(e.id());
                    vacant.remove(e.id());
                }
            }
        }
        UUID myMother = family.mother(), myFather = family.father(), myPartner = family.partner(), myFoster = adult ? family.fosterParent() : null;
        // Foster parents and older siblings may have no biological children in the ledger.
        var near = body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(Senses.sightRange(body, null)),
                y -> y != body && y.isAlive() && mayBeCompanion(selfId, myMother, myFather, myPartner, myFoster, adult, y, data));
        for (var other : near) {
            if (!adult && !Bonds.comfortFamily(body, other)) continue;
            sample(other, false);
            if (!home || !present.contains(other.getUUID())) continue;
            var e = entry(other.getUUID());
            if (!e.observation().home() || !Bonds.comfortFamily(body, other) || !family.sharesHome(other)
                    || e.observation().mode() == Mode.CONTACT && !Senses.sees(body, other)) continue;
            long now = now();
            if (e.homecoming().see(now, now - family.cameHomeAt() > Homecoming.WINDOW
                    && !other.expedition().treasureHomecoming())) body.drive().urgent();
        }
        // Seeing the place empty defeats proximity grace, but never erases a waypoint or the child's identity.
        for (var e : entries.values()) {
            if (!home) e.homecoming().observerLeft();
            if (present.contains(e.id()) || !local(e)) continue;
            float size = e.observation().size();
            if (Senses.inspects(body, e.lastPos().add(0, size > 0 ? size / 2 : .2, 0)))
                vacant.add(e.id());
        }
        if (entries.size() > 8) {
            var children = new ArrayList<Entry>();
            for (var e : entries.values()) if (e.relation() == Relation.CHILD) children.add(e);
            int extra = children.size() - 8;
            if (extra > 0) {
                // Evict absent children with the oldest lastTick first; keep present children over absent ones.
                children.sort((a, b) -> CompanionMath.evictCompare(present.contains(a.id()), a.lastTick(), present.contains(b.id()), b.lastTick()));
                for (int i = 0; i < extra; i++) {
                    var victim = children.get(i).id();
                    entries.remove(victim);
                    present.remove(victim);
                    vacant.remove(victim);
                }
            }
        }
    }

    /** Fast superset filter so strangers never enter {@code near} or hit {@code sample()}. */
    private boolean mayBeCompanion(UUID selfId, UUID myMother, UUID myFather, UUID myPartner, UUID myFoster,
                                   boolean adult, YukkuriEntity other, FamilyData data) {
        UUID otherId = other.getUUID();
        var b = other.family();
        if (selfId.equals(b.mother()) || selfId.equals(b.father())
                || otherId.equals(myPartner) || otherId.equals(myMother) || otherId.equals(myFather)) return true;
        if (!adult) return false;
        if (entries.containsKey(otherId) || otherId.equals(myFoster)
                || myMother != null && myMother.equals(b.mother())
                || myFather != null && myFather.equals(b.father())) return true;
        if (b.adult()) return false;
        var person = data.person(otherId);
        return person != null && person.foster() != null && selfId.equals(person.foster().parent());
    }

    /** An active search can keep its eyes on the same child between ordinary scans. */
    public void look(YukkuriEntity other) {
        present.remove(other.getUUID());
        if (Senses.awake(body) && other.isAlive() && other.level() == body.level()) sample(other, false);
    }

    /** A real embark, handover, birth or landing. Only a participating or witnessing parent learns anything. */
    public static void changedCompany(YukkuriEntity child, boolean landing) {
        changedCompany(child, landing, null);
    }

    /** A caregiver also feels a hold end behind her. Other caregivers still need sight or contact. */
    public static void changedCompany(YukkuriEntity child, boolean landing, YukkuriEntity releasing) {
        if (!(child.level() instanceof ServerLevel level)) return;
        for (var id : child.family().caregiverIds()) {
            if (id != null && level.getEntity(id) instanceof YukkuriEntity parent && Senses.awake(parent))
                parent.component(YukkuriComponents.COMPANION_MEMORY).sample(child, landing, parent == releasing);
        }
    }

    private void sample(YukkuriEntity other, boolean landing) {
        sample(other, landing, false);
    }

    private void sample(YukkuriEntity other, boolean landing, boolean released) {
        var id = other.getUUID();
        var old = entry(id);
        boolean cares = body.family().caresFor(other);
        boolean child = cares || body.family().careParentOf(other);
        boolean companion = child || Bonds.mutualMates(body, other) || Bonds.parentOf(other, body)
                || other.getUUID().equals(body.family().fosterParent());
        if (!companion && old == null || !body.life().canRecognize(other)) return;
        boolean touching = contact(other);
        var sight = touching || released ? Sight.Line.CLEAR : Senses.sight(body, other, null);
        if (sight == Sight.Line.HIDDEN && feltAtHome(other)) sight = Sight.Line.CLEAR; // heard where hidden; glass stays glass
        if (sight == Sight.Line.HIDDEN) return;
        var mode = touching ? Mode.CONTACT : sight == Sight.Line.GLASS ? Mode.GLASS : Mode.CLEAR;
        if (!companion) {
            body.family().headcount().forget(id);
            return;
        }
        boolean shore = !other.isPassenger() && (landing || !other.isInWaterOrBubble() && other.onGround());
        var previous = local(old) ? old.observation() : null;
        Landing bank = null;
        if (shore) {
            if (landing || previous != null && previous.mode() == Mode.CONTACT)
                bank = new Landing(other.getX(), other.getY(), other.getZ());
            else if (previous != null && previous.landing() != null)
                bank = previous.landing().near(other.getX(), other.getY(), other.getZ());
        }
        boolean dependent = cares && other.childhood().shouldStayWithParents();
        if (!dependent && old != null && old.dependent()) body.family().headcount().forget(id);
        boolean attended = dependent && !touching && attended(other);
        var observation = new Observation(mode, Math.max(3.5, 2 * other.family().followRadius()), shore, bank,
                other.family().atHome(), attended, other.isPassenger(), dependent && ParentCarry.needsCarry(other),
                other.life().isSleeping() || other.coldStiff(), other.growthScale() * other.getScale());
        present.add(id);
        vacant.remove(id);
        var relation = dependent ? Relation.DEPENDENT : child ? Relation.CHILD : Relation.PARENT_OR_MATE;
        entries.put(id, new Entry(id, relation, body.getUUID().equals(other.family().mother()), dimension(), other.position(), other.yBodyRot, now(),
                observation, -1, old == null ? -1 : old.coldUntil(), touching || old == null ? null : old.convoy(),
                old == null ? -1 : old.announced(), touching || !local(old) ? -1 : old.edgeCall(),
                dependent && other.childhood().needsNewbornCare() ? now() : -1, homecoming(old)));
    }

    /** Hearing counts as seeing: a family member in the same nest or home within a few blocks is heard and felt even where the
     *  rim or walls block the line of sight, as {@code FamilySeparation.near} already holds for shelters. Standing at the
     *  nest's edge counts as beside it, and so does a nest-mate within three blocks of the doorway outside it. */
    private boolean feltAtHome(YukkuriEntity other) {
        return Senses.awake(body) && FamilyNest.hears(body, other);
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
        boolean mate = cue == Cue.LOST_CRY && Bonds.mutualMates(body, child);
        if (!body.family().adult() || !(body.family().caresFor(child) || mate) || !body.life().canRecognize(child)) return;
        var id = child.getUUID();
        look(child);
        var old = entry(id);
        long now = now();
        var heard = old == null ? Observation.sound() : old.observation().heard();
        boolean sound = !local(old) || heard.replaces(now, old.observation(), old.lastTick());
        if (sound) vacant.remove(id);
        entries.put(id, new Entry(id, old == null ? (mate ? Relation.PARENT_OR_MATE : Relation.DEPENDENT) : old.relation(), body.getUUID().equals(child.family().mother()), dimension(),
                sound ? child.position() : old.lastPos(), sound ? SurfaceApproach.yaw(body.position(), child.position()) : old.heading(), now, sound ? heard : old.observation(),
                cue == Cue.LOST_CRY && sound ? now : -1, cue == Cue.COLD_CRY ? child.speechEnd() : old == null ? -1 : old.coldUntil(),
                hull != null ? hull : old == null ? null : old.convoy(), hull != null ? now : old == null ? -1 : old.announced(),
                cue == Cue.TETHER_CALL ? now : local(old) ? old.edgeCall() : -1, old == null ? -1 : old.newbornCare(), homecoming(old)));
    }

    public void save(CompoundTag tag) {
        var list = new ListTag();
        for (var e : entries.values()) {
            if (!e.dependent() && e.relation() != Relation.PARENT_OR_MATE) continue;
            var t = new CompoundTag();
            t.putUUID("Child", e.id());
            t.putString("Relation", e.relation().name());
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
            t.putFloat("Heading", e.heading());
            t.putLong("Tick", e.lastTick());
            var a = e.observation();
            t.putString("Mode", a.mode().name());
            t.putDouble("Side", a.side());
            t.putFloat("Size", a.size());
            t.putBoolean("Shore", a.shore());
            if (a.landing() != null) {
                t.putDouble("BankX", a.landing().x());
                t.putDouble("BankY", a.landing().y());
                t.putDouble("BankZ", a.landing().z());
            }
            t.putBoolean("Home", a.home());
            t.putBoolean("Attended", a.attended());
            t.putBoolean("Riding", a.riding());
            t.putBoolean("Carry", a.needsCarry());
            t.putBoolean("Still", a.still());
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
                    t.contains("BankX") ? new Landing(t.getDouble("BankX"), t.getDouble("BankY"), t.getDouble("BankZ")) : null,
                    t.getBoolean("Home"), t.getBoolean("Attended"), t.getBoolean("Riding"),
                    t.getBoolean("Carry"), t.getBoolean("Still"), t.getFloat("Size"));
            var relation = t.contains("Relation") ? Relation.valueOf(t.getString("Relation")) : Relation.DEPENDENT;
            entries.put(id, new Entry(id, relation, t.getBoolean("Maternal"), t.getString("Dimension"),
                    new Vec3(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z")), t.getFloat("Heading"), t.getLong("Tick"), a, t.getLong("Cry"),
                    -1, t.hasUUID("Convoy") ? t.getUUID("Convoy") : null, t.getLong("Announced"), -1, care, new Homecoming()));
            if (t.getBoolean("Vacant")) vacant.add(id);
        }
    }
}
