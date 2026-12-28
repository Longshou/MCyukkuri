package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.KinProtection;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Closing in on another body to strike it: a walk against that body where this one last perceived it, until the two touch and the breath
 * for a blow is back. Who is gone after, how fast, and what the blow is stay with the drive that owns the act; so does what it makes of an end.
 */
public final class CloseIn {
    /** {@code CLOSING}: on its way, or in touch and out of breath. {@code READY}: a blow lands now. {@code NO_WAY}: no walk gets there now; an owner that stays asks again. {@code GONE}: it lost the other. */
    public enum Result { CLOSING, READY, NO_WAY, GONE }

    /** How long the other's last perceived place is kept in mind (ticks), and how far apart two bodies still are in touch (blocks). */
    private static final int MEMORY = 80;
    /** Ticks between two looks for the place to wait at: the one it waits beside runs. */
    private static final int POST_LOOK = 10;
    private static final double TOUCH = .18;

    private final YukkuriEntity entity;
    private final ThreatEvidence evidence = new ThreatEvidence();
    private final GoTo.Travel travel = new GoTo.Travel();
    private long breathAt;
    /** Its place beside the prey while the other is in the air, and when it looks for one again. */
    private Vec3 post;
    private long postAt;

    public CloseIn(YukkuriEntity entity) { this.entity = entity; }

    private long now() { return entity.level().getGameTime(); }

    /** The other makes itself known (a blow, a cry, a sighting): it is where it stands now. */
    public void perceive(LivingEntity other) {
        evidence.perceive(other, now(), MEMORY, false, other instanceof YukkuriEntity y && y.profile().dangerToYukkuri(), false);
    }

    /** What this body knows of the one it has in mind, or null. */
    public ThreatEvidence.Fix known() { return evidence.fix(now()); }

    /** The same after a look for {@code other}. */
    public ThreatEvidence.Fix see(LivingEntity other) {
        if (Senses.sees(entity, other)) perceive(other);
        return known();
    }

    /** The same with its eyes on the other, or on the place it was last at; on its way to the prey's side it looks where it goes. */
    public ThreatEvidence.Fix watch(LivingEntity other) {
        var fix = see(other);
        // A body that stands turns to where its head looks: with its eyes on a hunter overhead it would never turn to walk.
        if (post != null && travel.active()) return fix;
        if (fix != null && fix.perceived()) entity.getLookControl().setLookAt(fix.live(), 30, 30);
        else if (fix != null) entity.getLookControl().setLookAt(fix.at().x, fix.at().y, fix.at().z, 30, 30);
        return fix;
    }

    /** No blow for {@code ticks} from now. */
    public void breathe(int ticks) { breathAt = now() + ticks; }

    /** Ticks until the next blow. */
    public int breath() { return (int) Math.max(0, breathAt - now()); }

    public double reach(LivingEntity other) { return (entity.getBbWidth() + other.getBbWidth()) * .5 + TOUCH; }

    /** Near enough for a blow or a bite. */
    public boolean reaches(LivingEntity other) { return entity.distanceToSqr(other) <= reach(other) * reach(other) || against(other); }

    /** Target lies in the front hemisphere of this body's facing. */
    public boolean inFront(LivingEntity other) {
        return StrikeCheck.inFront(other.getX() - entity.getX(), other.getZ() - entity.getZ(), entity.yBodyRot);
    }

    /** Their boxes meet: a walk gets no nearer, though corner to corner the feet are farther apart than face to face. */
    private boolean against(LivingEntity other) { return entity.getBoundingBox().inflate(Occupancy.MARGIN).intersects(other.getBoundingBox()); }

    /** One tick of it. */
    public Result tick(ThreatEvidence.Fix fix, double speed) { return tick(fix, speed, null); }

    /** The same; while the other is in the air after {@code prey} (or null), it shields that one: the other has to come down to it. */
    public Result tick(ThreatEvidence.Fix fix, double speed, YukkuriEntity prey) {
        if (fix == null) return ended(Result.GONE, null);
        var other = fix.live();
        boolean near = other != null && reaches(other) && entity.hasLineOfSight(other);
        // A walk under way goes on until the two meet; a body that stands steps after the other only once that is out of reach.
        if (near && (breath() == 0 || !travel.active())) {
            travel.stop();
            if (!inFront(other)) {
                SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), other.position()));
                return Result.CLOSING;
            }
            return breath() == 0 ? Result.READY : Result.CLOSING;
        }
        // One thrown or hopping comes down first: the way is judged from the ground.
        if (falling(entity) || other != null && falling(other)) return Result.CLOSING;
        // The place under one in the air is no way to it, however low it flies.
        if (prey != null && (other == null || !other.onGround()) && shield(prey, fix, speed)) return Result.NO_WAY;
        var at = SurfaceApproach.floor(entity, fix.at());
        if (at != null && travel.admits(entity, at)) {
            post = null;
            var walk = other == null ? travel.tick("close_in", entity, at, speed, () -> SurfaceApproach.arrived(entity, at))
                    : travel.tickAgainst("close_in", entity, at, speed, () -> against(other), other);
            if (walk != IntentRunner.Result.EXHAUSTED && walk != IntentRunner.Result.LOST) return Result.CLOSING;
        }
        return near ? Result.CLOSING : ended(Result.NO_WAY, fix);
    }

    /** Goes to the prey's side the other is on, or stands there; false when no way leads there. */
    private boolean shield(YukkuriEntity prey, ThreatEvidence.Fix fix, double speed) {
        if (now() >= postAt) {
            post = KinProtection.shieldStand(entity, prey, fix.at());
            postAt = now() + POST_LOOK;
        }
        // The walk keeps its own test of arrival: a later look may find no place.
        var at = post;
        return at != null && travel.tick("shield", entity, at, speed, () -> SurfaceApproach.arrived(entity, at), prey) != IntentRunner.Result.EXHAUSTED;
    }

    private Result ended(Result why, ThreatEvidence.Fix fix) {
        travel.stop();
        GameplayLog.limited(entity, "social", "close_in_" + why, 100, "close in ended why={} other={} at={} distance={}", why, fix == null ? null : fix.id(),
                fix == null ? null : GameplayLog.at(fix.at()), fix == null ? null : fix.distance(entity));
        return why;
    }

    private static boolean falling(LivingEntity body) {
        return !body.onGround() && !body.isNoGravity() && !body.isInWaterOrBubble() && !body.isPassenger();
    }

    /** The act is over: it stands still and has nobody in mind. */
    public void stop() {
        travel.stop();
        evidence.clear();
    }
}
