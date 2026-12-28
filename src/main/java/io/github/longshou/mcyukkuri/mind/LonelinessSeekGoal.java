package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.GrowthTiming;
import io.github.longshou.mcyukkuri.intent.Attempts;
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
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Self-driven company seeking for a lonely baby, juvenile or subadult (user 12-28):
 * goes toward peaceful yukkuri voices actively heard, follows visible peaceful yukkuri, kind humans or own owner,
 * or walks to briefly remembered kin in {@code CompanionMemory}. Night and distance from a safe home weigh against
 * leaving for strangers; shared {@link Attempts} tracks unreachable targets individually.
 */
public final class LonelinessSeekGoal extends DriveGoal {
    private static final double HEAR_SCAN = Cue.FAMILY_CALL.loudness;
    private static final double WALK_SPEED = .85;
    private static final int MAX_ATTEMPTS = 32;

    private final YukkuriEntity owner;
    private final GoTo.Travel travel = new GoTo.Travel();
    private Attempts attempts = new Attempts();
    private int failedEntries;
    private Entity target;
    private UUID targetId;
    private Vec3 lastKnown;
    private boolean heardOnly;
    private boolean memoryOnly;
    private boolean targetKin;
    private int ticks;

    public LonelinessSeekGoal(YukkuriEntity owner) {
        super(owner);
        this.owner = owner;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override protected boolean eligible() {
        if (!owner.mind().seekingCompany()) {
            if (failedEntries > 0) {
                attempts = new Attempts();
                failedEntries = 0;
            }
            return false;
        }
        return !owner.level().isClientSide && owner.isAlive() && !owner.inert() && !owner.isPassenger()
                && owner.family().age() < GrowthTiming.ADULT_START && !owner.family().awaitingLanding()
                && !owner.mind().nonYukkuri()
                && !owner.life().isSleeping() && !owner.life().hasUrgentNeed()
                && !owner.isPanicking() && !owner.isCommandPlaying() && !owner.operations().active()
                && !owner.family().active() && !owner.duty().claimed() && !owner.pet().care().walk().towed()
                && !owner.body().dying() && !owner.grieving() && !owner.waterDistress().active();
    }

    private record Pick(UUID id, Vec3 pos, boolean kin, boolean heardOnly, boolean memoryOnly, double score, double dist) {}

    private static String keyOf(UUID id) { return "seek:" + id; }

    private boolean isFailed(UUID id, Vec3 pos) {
        return attempts.excluded(keyOf(id), WorldSignature.of(owner.position(), pos, Set.of()));
    }

    private double homeDist() {
        BlockPos home = owner.life().homeStand();
        return home == null ? 0.0 : Math.sqrt(owner.blockPosition().distSqr(home));
    }

    private boolean hasSafeHome() { return owner.life().homeStand() != null; }

    private double scoreFor(boolean kin, boolean heardOrMem, double dist) {
        var temp = owner.life().personality().temperament();
        float aloneness = owner.mind().aloneness();
        boolean night = owner.level().isNight();
        boolean safeHome = hasSafeHome();
        double fromHome = homeDist();
        return heardOrMem ? Loneliness.seekHeardScore(kin, temp, aloneness, dist, night, fromHome, safeHome)
                : Loneliness.followScore(kin, temp, aloneness, dist, night, fromHome, safeHome);
    }

    private Pick scan() {
        if (!(owner.level() instanceof ServerLevel level)) return null;
        var mind = owner.mind();
        var temp = owner.life().personality().temperament();
        Pick best = null;
        for (Entity other : level.getEntities(owner, owner.getBoundingBox().inflate(HEAR_SCAN))) {
            var kind = mind.companyKind(other);
            if (kind == Loneliness.Company.NONE) continue;
            boolean kin = kind == Loneliness.Company.KIN;
            double dist = owner.distanceTo(other);
            boolean sees = dist <= Loneliness.SIGHT && Senses.sees(owner, other);
            boolean heard = !sees && other instanceof YukkuriEntity y && y.speaking()
                    && Senses.hears(owner, y.getEyePosition(), null, Cue.FAMILY_CALL);
            if (!sees && !heard) continue;
            double keep = sees ? Loneliness.followKeepDistance(kin, temp) + .5 : 2.5;
            if (dist <= keep || isFailed(other.getUUID(), other.position())) continue;
            double score = scoreFor(kin, !sees, dist);
            if (score <= 0 || best != null && score <= best.score) continue;
            best = new Pick(other.getUUID(), other.position(), kin, !sees, false, score, dist);
        }
        // Remembered kin: walk only to the position stored in CompanionMemory, never the unseen live body.
        for (var entry : owner.component(YukkuriComponents.COMPANION_MEMORY).recentKin(Loneliness.MEMORY_TICKS)) {
            Vec3 memPos = entry.lastPos();
            double dist = owner.position().distanceTo(memPos);
            if (dist <= 2.5 || isFailed(entry.id(), memPos)) continue;
            double score = Loneliness.followScore(true, temp, mind.aloneness(), dist,
                    owner.level().isNight(), homeDist(), hasSafeHome());
            if (score <= 0 || best != null && score <= best.score) continue;
            best = new Pick(entry.id(), memPos, true, true, true, score, dist);
        }
        return best;
    }

    @Override protected List<Desire> wants() {
        if (committed() && targetId != null && lastKnown != null) {
            if (memoryOnly) {
                double dist = owner.position().distanceTo(lastKnown);
                if (dist <= 2.5) return List.of();
                double score = scoreFor(true, true, dist);
                return score <= 0 ? List.of() : List.of(offer(targetId, lastKnown, true, true, score, dist));
            }
            if (target != null && target.isAlive()) {
                boolean seesNow = owner.distanceTo(target) <= Loneliness.SIGHT && Senses.sees(owner, target);
                boolean heardNow = !seesNow && target instanceof YukkuriEntity y && y.speaking()
                        && Senses.hears(owner, y.getEyePosition(), null, Cue.FAMILY_CALL);
                if (seesNow || heardNow) lastKnown = target.position();
                double keep = heardOnly ? 2.5 : Loneliness.followKeepDistance(targetKin, owner.life().personality().temperament()) + .5;
                double dist = owner.position().distanceTo(lastKnown);
                if (dist <= keep) return List.of();
                double score = scoreFor(targetKin, heardOnly, dist);
                return score <= 0 ? List.of() : List.of(offer(targetId, lastKnown, heardOnly, false, score, dist));
            }
        }
        var pick = scan();
        return pick == null ? List.of() : List.of(offer(pick.id, pick.pos, pick.heardOnly, pick.memoryOnly, pick.score, pick.dist));
    }

    private Desire offer(UUID id, Vec3 pos, boolean heard, boolean mem, double score, double dist) {
        String mode = mem ? "seek_memory" : heard ? "seek_heard" : "follow_company";
        return Desire.offer("mind", mode, id, score, dist, Tier.ORDINARY,
                () -> List.of(owner.blockPosition(), BlockPos.containing(pos)),
                () -> mode + " " + id);
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!(owner.level() instanceof ServerLevel level)) return false;
        UUID id = (UUID) offer.desire().target();
        String mode = offer.desire().intentId();
        memoryOnly = "seek_memory".equals(mode);
        heardOnly = !"follow_company".equals(mode);
        if (memoryOnly) {
            var entry = owner.component(YukkuriComponents.COMPANION_MEMORY).entry(id);
            if (entry == null || entry.lastPos() == null) return false;
            target = null;
            targetId = id;
            targetKin = true;
            lastKnown = entry.lastPos();
            ticks = 0;
            GameplayLog.limited(owner, "mind", "seek_company", 200, "seek company mode=memory kin=true target={} dist={} courage={}",
                    targetId, Math.round(owner.position().distanceTo(lastKnown) * 10) / 10.0, owner.life().personality().boldness());
            return true;
        }
        var found = level.getEntity(id);
        if (found == null || !found.isAlive()) return false;
        var kind = owner.mind().companyKind(found);
        if (kind == Loneliness.Company.NONE) return false;
        target = found;
        targetId = id;
        targetKin = kind == Loneliness.Company.KIN;
        lastKnown = found.position();
        ticks = 0;
        GameplayLog.limited(owner, "mind", "seek_company", 200, "seek company mode={} kin={} target={} dist={} courage={}",
                heardOnly ? "heard" : "follow", targetKin, targetId,
                Math.round(owner.distanceTo(found) * 10) / 10.0, owner.life().personality().boldness());
        return true;
    }

    @Override public boolean stillValid() {
        if (!owner.mind().seekingCompany() || ticks >= 400 || targetId == null || lastKnown == null) return false;
        if (memoryOnly) return true;
        return target != null && target.isAlive() && target.level() == owner.level()
                && owner.mind().companyKind(target) != Loneliness.Company.NONE;
    }

    @Override public Step advance() {
        if (!stillValid()) return Step.DONE;
        ticks++;
        var temp = owner.life().personality().temperament();
        boolean sees = !memoryOnly && target != null && owner.distanceTo(target) <= Loneliness.SIGHT && Senses.sees(owner, target);
        if (sees) {
            heardOnly = false;
            lastKnown = target.position();
        }
        Vec3 aim = sees ? target.position() : lastKnown;
        if (aim == null) return Step.DONE;
        double keep = heardOnly ? 2.5 : Loneliness.followKeepDistance(targetKin, temp);
        if (owner.position().distanceToSqr(aim) <= keep * keep) return Step.DONE;
        double lookY = sees && target != null ? aim.y + target.getBbHeight() * .5 : aim.y + .3;
        owner.getLookControl().setLookAt(aim.x, lookY, aim.z, 25, 25);
        var stand = SurfaceApproach.floor(owner, aim);
        var result = travel.tickAgainst("loneliness_seek", owner, stand == null ? aim : stand, WALK_SPEED,
                () -> owner.position().distanceToSqr(aim) <= keep * keep, sees ? target : null);
        if (result == IntentRunner.Result.EXHAUSTED) {
            if (++failedEntries > MAX_ATTEMPTS) {
                attempts = new Attempts();
                failedEntries = 1;
            }
            attempts.exclude(keyOf(targetId), Reason.NO_PATH, owner.position().distanceTo(aim),
                    WorldSignature.of(owner.position(), aim, Set.of()));
            return Step.FAILED;
        }
        return Step.RUNNING;
    }

    @Override public void end(String reason) {
        travel.stop();
        target = null;
        targetId = null;
        lastKnown = null;
        heardOnly = false;
        memoryOnly = false;
        ticks = 0;
    }
}
