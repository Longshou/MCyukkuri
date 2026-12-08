package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.social.Bonds;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * What one body remembers of its own child or mate travelling with or near it: who, where it last perceived them, and when. This
 * is common-sense inference, not foresight (AGENTS.md §3 目击原则): an entry is written or refreshed only by real sight
 * ({@link Senses#sees}) or physical contact (shared vehicle, leash), never by reading another entity's unseen live position or
 * internal target. Transient like {@link FixtureBelief}: not saved, a reloaded body perceives its companions again.
 */
public final class CompanionMemory {
    public enum Relation { CHILD, MATE }
    public record Entry(UUID id, Relation relation, Vec3 lastPos, long lastTick) {}

    /** Bounded like {@code FixtureBelief}/{@code Headcount}. */
    private static final int CAPACITY = 8;

    private final YukkuriEntity body;
    private final Map<UUID, Entry> entries = new LinkedHashMap<>(CAPACITY, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<UUID, Entry> eldest) { return size() > CAPACITY; }
    };

    public CompanionMemory(YukkuriEntity body) { this.body = body; }

    private static Relation relation(YukkuriEntity me, YukkuriEntity other) {
        if (Bonds.parentOf(me, other) || me.family().caresFor(other)) return Relation.CHILD;
        if (Bonds.eitherMate(me, other)) return Relation.MATE;
        return null;
    }

    private boolean contact(YukkuriEntity other) {
        return body.hasPassenger(other) || other.hasPassenger(body)
                || body.isPassenger() && body.getRootVehicle() == other.getRootVehicle()
                || body.getLeashHolder() == other;
    }

    /**
     * Ambient observation: the caller ({@code StatusLife}) staggers the cadence. Only an adult with a real relation candidate
     * (a partner or a recorded child) scans at all, so an idle body or a childless adult never pays this cost.
     */
    public void tickObserve() {
        if (!Senses.awake(body) || body.inert() || !body.family().adult()) return;
        if (body.family().partner() == null && FamilyData.get((ServerLevel) body.level()).children(body.getUUID()).isEmpty()) return;
        double range = Sight.range(body.life().personality().intelligence(), false);
        for (var other : body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(range),
                o -> o != body && o.isAlive())) {
            var relation = relation(body, other);
            if (relation == null || !body.life().canRecognize(other)) continue;
            if (contact(other) || Senses.sees(body, other)) remember(other, relation);
        }
    }

    private void remember(YukkuriEntity other, Relation relation) {
        entries.put(other.getUUID(), new Entry(other.getUUID(), relation, other.position(), body.level().getGameTime()));
    }

    /** The nearest remembered, not-yet-expired companion of this relation, or null. */
    public Entry nearest(Relation relation) {
        var all = all(relation);
        return all.isEmpty() ? null : all.getFirst();
    }

    /** Every remembered, not-yet-expired companion of this relation, nearest to where it was last perceived first (a parent of several young remembers each). */
    public List<Entry> all(Relation relation) {
        long now = body.level().getGameTime();
        var personality = body.life().personality();
        long retention = CompanionMath.retentionTicks(personality.intelligence(), personality.attachment());
        return entries.values().stream().filter(e -> e.relation() == relation && now - e.lastTick() < retention)
                .sorted(Comparator.comparingDouble(e -> body.distanceToSqr(e.lastPos()))).toList();
    }
}
