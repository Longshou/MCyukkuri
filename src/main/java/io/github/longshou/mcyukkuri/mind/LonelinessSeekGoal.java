package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.GrowthTiming;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Self-driven company seeking for a lonely baby, juvenile or subadult (user 12-28):
 * goes toward peaceful voices it hears and follows a visible peaceful yukkuri, kind human or owner, shifted by courage.
 * Competes as an ordinary Drive offer below parental follow and urgent needs; exhausts cleanly on a walled hollow.
 */
public final class LonelinessSeekGoal extends DriveGoal {
    private static final double HEAR_SCAN = Cue.FAMILY_CALL.loudness;
    private static final double WALK_SPEED = .85;

    private final YukkuriEntity owner;
    private final GoTo.Travel travel = new GoTo.Travel();
    private Entity target;
    private UUID targetId;
    private Vec3 lastHeard;
    private boolean heardOnly;
    private boolean targetKin;
    private WorldSignature failed;
    private UUID failedId;
    private int ticks;

    public LonelinessSeekGoal(YukkuriEntity owner) {
        super(owner);
        this.owner = owner;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override protected boolean eligible() {
        return !owner.level().isClientSide && owner.isAlive() && !owner.inert() && !owner.isPassenger()
                && owner.family().age() < GrowthTiming.ADULT_START && !owner.family().awaitingLanding()
                && !owner.mind().nonYukkuri() && owner.mind().seekingCompany()
                && !owner.life().isSleeping() && !owner.life().hasUrgentNeed()
                && !owner.isPanicking() && !owner.isCommandPlaying() && !owner.operations().active()
                && !owner.family().active() && !owner.duty().claimed() && !owner.pet().care().walk().towed()
                && !owner.body().dying() && !owner.grieving() && !owner.waterDistress().active();
    }

    private record Pick(Entity entity, boolean kin, boolean heardOnly, double score, double dist) {}

    private boolean isFailed(Entity e) {
        if (failed == null || failedId == null || !failedId.equals(e.getUUID())) return false;
        return failed.equals(WorldSignature.of(owner.position(), e.position(), Set.of()));
    }

    private Pick scan() {
        if (!(owner.level() instanceof ServerLevel level)) return null;
        var mind = owner.mind();
        var temp = owner.life().personality().temperament();
        float aloneness = mind.aloneness();
        Pick best = null;
        for (Entity other : level.getEntities(owner, owner.getBoundingBox().inflate(HEAR_SCAN))) {
            var kind = mind.companyKind(other);
            if (kind == Loneliness.Company.NONE) continue;
            boolean kin = kind == Loneliness.Company.KIN;
            double dist = owner.distanceTo(other);
            boolean sees = dist <= Loneliness.SIGHT && Senses.sees(owner, other);
            boolean heard = false;
            if (!sees) {
                var cue = other instanceof YukkuriEntity y && y.speaking() ? Cue.FAMILY_CALL
                        : kin ? Cue.OWNER_CALL : null;
                heard = cue != null && Senses.hears(owner, other.getEyePosition(), null, cue);
            }
            if (!sees && !heard) continue;
            double keep = sees ? Loneliness.followKeepDistance(kin, temp) + .5 : 2.5;
            if (dist <= keep || isFailed(other)) continue;
            double score = sees ? Loneliness.followScore(kin, temp, aloneness, dist)
                    : Loneliness.seekHeardScore(temp, aloneness, dist);
            if (score <= 0 || best != null && score <= best.score) continue;
            best = new Pick(other, kin, !sees, score, dist);
        }
        return best;
    }

    @Override protected List<Desire> wants() {
        if (committed() && target != null && target.isAlive()) {
            double keep = heardOnly ? 2.5 : Loneliness.followKeepDistance(targetKin, owner.life().personality().temperament()) + .5;
            double dist = owner.distanceTo(target);
            if (dist <= keep) return List.of();
            var temp = owner.life().personality().temperament();
            double score = heardOnly ? Loneliness.seekHeardScore(temp, owner.mind().aloneness(), dist)
                    : Loneliness.followScore(targetKin, temp, owner.mind().aloneness(), dist);
            return List.of(offer(target, heardOnly, score, dist));
        }
        var pick = scan();
        return pick == null ? List.of() : List.of(offer(pick.entity, pick.heardOnly, pick.score, pick.dist));
    }

    private Desire offer(Entity e, boolean heard, double score, double dist) {
        return Desire.offer("mind", heard ? "seek_heard" : "follow_company", e.getUUID(), score, dist, Tier.ORDINARY,
                () -> List.of(owner.blockPosition(), e.blockPosition()),
                () -> (heard ? "heard " : "follow ") + e.getUUID());
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!(owner.level() instanceof ServerLevel level)) return false;
        var found = level.getEntity((UUID) offer.desire().target());
        if (found == null || !found.isAlive()) return false;
        var kind = owner.mind().companyKind(found);
        if (kind == Loneliness.Company.NONE) return false;
        target = found;
        targetId = found.getUUID();
        targetKin = kind == Loneliness.Company.KIN;
        heardOnly = "seek_heard".equals(offer.desire().intentId());
        lastHeard = found.position();
        ticks = 0;
        GameplayLog.limited(owner, "mind", "seek_company", 200, "seek company mode={} kin={} target={} dist={} courage={}",
                heardOnly ? "heard" : "follow", targetKin, targetId,
                Math.round(owner.distanceTo(found) * 10) / 10.0, owner.life().personality().boldness());
        return true;
    }

    @Override public boolean stillValid() {
        return target != null && target.isAlive() && target.level() == owner.level()
                && owner.mind().companyKind(target) != Loneliness.Company.NONE
                && owner.mind().seekingCompany() && ticks < 400;
    }

    @Override public Step advance() {
        if (!stillValid()) return Step.DONE;
        ticks++;
        var temp = owner.life().personality().temperament();
        boolean sees = owner.distanceTo(target) <= Loneliness.SIGHT && Senses.sees(owner, target);
        if (sees) {
            heardOnly = false;
            lastHeard = target.position();
        }
        Vec3 aim = sees ? target.position() : lastHeard;
        if (aim == null) return Step.DONE;
        double keep = heardOnly ? 2.5 : Loneliness.followKeepDistance(targetKin, temp);
        if (owner.position().distanceToSqr(aim) <= keep * keep) return Step.DONE;
        owner.getLookControl().setLookAt(aim.x, aim.y + target.getBbHeight() * .5, aim.z, 25, 25);
        var stand = SurfaceApproach.floor(owner, aim);
        var result = travel.tickAgainst("loneliness_seek", owner, stand == null ? aim : stand, WALK_SPEED,
                () -> owner.position().distanceToSqr(aim) <= keep * keep, target);
        if (result == IntentRunner.Result.EXHAUSTED) {
            failed = WorldSignature.of(owner.position(), target.position(), Set.of());
            failedId = targetId;
            return Step.FAILED;
        }
        return Step.RUNNING;
    }

    @Override public void end(String reason) {
        travel.stop();
        target = null;
        targetId = null;
        lastHeard = null;
        heardOnly = false;
        ticks = 0;
    }
}
