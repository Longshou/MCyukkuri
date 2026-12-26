package io.github.longshou.mcyukkuri.perception;

import java.util.UUID;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * What one body knows of the danger it is aware of: who it is, where it was last perceived and when. The danger's live entity is
 * handed out only while it is being perceived ({@link Fix#live()}); once it steps out of sight the record keeps the last perceived
 * point and nothing else, so a flight, a hide or a chase runs from that point and never follows the danger through cover.
 *
 * <p>Writers are the body's own senses: {@link #perceive} for a sighting, a cry, or a blow it took. Readers ask {@link #fix} and use
 * the point and the age. A body holds one record (the danger it is aware of now); a second danger replaces it only when the first
 * is no longer perceived or the new one is the one that struck. A second body that also needs "pursue from the last perceived
 * point" (predators, hunters) keeps its own {@code ThreatEvidence} and reads the same {@link Fix}.
 */
public final class ThreatEvidence {
    /** A perception counts as live for this many ticks (one scan period and a tick of slack). */
    public static final int LIVE_TICKS = 6;

    /**
     * The danger as known now. {@code live} is non-null only while perceived; {@code human} and {@code predator} are what the body
     * made of it when it last perceived it.
     */
    public record Fix(UUID id, Vec3 at, long seenAt, LivingEntity live, boolean human, boolean predator) {
        public boolean perceived() { return live != null; }
        public long age(long now) { return now - seenAt; }
        public double distanceSqr(LivingEntity from) { return at.distanceToSqr(from.position()); }
        public double distance(LivingEntity from) { return Math.sqrt(distanceSqr(from)); }
        /** A danger perceived (or in contact) right now: for callers that hold the live entity themselves (a blow, a stance). */
        public static Fix of(LivingEntity danger, long now, boolean human, boolean predator) {
            return new Fix(danger.getUUID(), danger.position(), now, danger, human, predator);
        }
    }

    private LivingEntity ref;
    private UUID id;
    private Vec3 at;
    private long seenAt, until;
    private boolean human, predator, struck;

    public void clear() { ref = null; id = null; at = null; }

    /** The body took in {@code danger} where it stands now and keeps it in mind for {@code memory} ticks. */
    public void perceive(LivingEntity danger, long now, int memory, boolean human, boolean predator, boolean struck) {
        boolean same = danger.getUUID().equals(id);
        ref = danger;
        id = danger.getUUID();
        at = danger.position();
        seenAt = now;
        until = same ? Math.max(until, now + memory) : now + memory;
        this.human = human;
        this.predator = predator;
        this.struck = same ? this.struck || struck : struck;
    }

    /**
     * The body took in a harm with no body behind it (a collapse, falling debris) at {@code at}: the record holds the point and never
     * a live entity, so the flight runs from that point.
     */
    public void perceivePoint(UUID source, Vec3 at, long now, int memory) {
        ref = null;
        id = source;
        this.at = at;
        seenAt = now;
        until = now + memory;
        human = false;
        predator = false;
        struck = true;
    }

    /** The danger the body knows of at {@code now} (perceived, or within its memory), or null. */
    public Fix fix(long now) {
        if (id == null) return null;
        // Logged off or unloaded: the body cannot know that, so the last perceived point stays.
        if (ref != null && ref.isRemoved() && !ref.isDeadOrDying() && !ref.getRemovalReason().shouldDestroy()) ref = null;
        if (now >= until || ref != null && !ref.isAlive()) { clear(); return null; }
        if (ref == null) return new Fix(id, at, seenAt, null, human, predator);
        // While perceived the point is where the danger is now (a sighting a few ticks old would lag a fast mover); after that it is kept.
        boolean live = now - seenAt <= LIVE_TICKS;
        return new Fix(id, live ? ref.position() : at, seenAt, live ? ref : null, human, predator);
    }

    /**
     * The body keeps the danger it knows in mind: its memory runs {@code memory} ticks from {@code now} at least. Nothing it
     * perceives changes: the point and the last-perceived time stay, so no one reads the danger's live position from this.
     */
    public void remember(UUID danger, long now, int memory) {
        if (knows(danger) && now < until) until = Math.max(until, now + memory);
    }

    /** Whether the record holds a danger that is perceived right now (a second danger does not displace it unless it struck). */
    public boolean perceivedNow(long now) {
        return id != null && ref != null && now < until && now - seenAt <= LIVE_TICKS && ref.isAlive();
    }

    /** Whether the held danger struck this body and is perceived now (a sighted second danger does not displace it). */
    public boolean struckPerceived(long now) { return struck && perceivedNow(now); }

    /** Whether the held danger is the one that struck this body. */
    public boolean struckBy(UUID danger) { return struck && knows(danger); }

    /** The entity this record last perceived, for the body's own re-sighting test (never handed to other readers). */
    public LivingEntity lastPerceived() { return ref; }

    public boolean knows(UUID danger) { return danger != null && danger.equals(id); }

    public void forget(UUID danger) { if (knows(danger)) clear(); }
}
