package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.GrowthTiming;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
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
import io.github.longshou.mcyukkuri.perception.CompanionMath;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Self-driven reunion and company seeking for a lonely or separated baby, juvenile or subadult:
 * follows seen or heard kin, checks remembered kin spots, follows peaceful calls, walks home,
 * and falls back to any visible peaceful adult or non-hostile person by age, courage and need.
 * Resolves dry shore/adjacent stands for waterborne or tight-ledge targets via {@link SurfaceApproach#lookStand},
 * and keys {@link Attempts} and {@link GoTo.Travel} on the resolved stand so minor target drift never spams retries.
 */
public final class LonelinessSeekGoal extends DriveGoal {
    private static final double HEAR_SCAN = Cue.FAMILY_CALL.loudness;
    private static final double WALK_SPEED = .85;
    private static final int MAX_ATTEMPTS = 32;
    private static final int MAX_STAND_PROBES = 4;
    private static final double STATIC_ARRIVE = 2.5;
    private static final double STATIC_START = STATIC_ARRIVE + 0.75;
    private static final double HOME_MIN_DIST = 6.0;
    private static final double RETARGET_DRIFT_SQ = 0.75 * 0.75;
    private static final String HOME_KEY = "seek:home";

    private final YukkuriEntity owner;
    private final GoTo.Travel travel = new GoTo.Travel();
    private Attempts attempts = new Attempts();
    private int failedEntries;
    private Entity target;
    private UUID targetId;
    private Vec3 lastKnown;
    private Vec3 lastStand;
    private boolean heardOnly;
    private boolean memoryOnly;
    private boolean homeOnly;
    private boolean targetKin;
    private boolean personOnly;
    private int ticks;

    public LonelinessSeekGoal(YukkuriEntity owner) {
        super(owner);
        this.owner = owner;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean wantsSeeking() {
        return owner.mind().seekingCompany() || owner.family().isLost();
    }

    @Override protected boolean eligible() {
        if (!wantsSeeking()) {
            if (failedEntries > 0) {
                attempts = new Attempts();
                failedEntries = 0;
            }
            return false;
        }
        return !owner.level().isClientSide && owner.isAlive() && !owner.inert() && !owner.isPassenger()
                && owner.family().age() < GrowthTiming.ADULT_START && !owner.family().awaitingLanding()
                && (!owner.mind().nonYukkuri() || owner.mind().seeksInFrenzy())
                && !owner.life().isSleeping() && (owner.mind().inFrenzy() || !owner.life().hasUrgentNeed())
                && !owner.isPanicking() && !owner.isCommandPlaying() && !owner.operations().active()
                && !owner.family().active() && !owner.duty().claimed() && !owner.pet().care().walk().towed()
                && !owner.body().dying() && !owner.grieving() && !owner.waterDistress().active();
    }

    private record Pick(String mode, UUID id, Entity live, Vec3 pos, Vec3 stand, boolean kin, boolean heardOnly, boolean memoryOnly,
                        boolean homeOnly, boolean personOnly, double score, double dist) {}

    private static String keyOf(UUID id) { return "seek:" + id; }

    private String currentKey() { return homeOnly ? HOME_KEY : keyOf(targetId); }

    private static boolean isWaterborne(Entity e) {
        return e != null && (e.isInWaterOrBubble() || e instanceof YukkuriEntity y && y.isPassenger() && y.getVehicle() instanceof PlacedHatEntity);
    }

    private Vec3 resolveStand(Entity live, Vec3 pos) {
        if (pos == null) return null;
        if (isWaterborne(live)) return SurfaceApproach.lookStand(owner, pos);
        var stand = SurfaceApproach.floor(owner, pos);
        if (stand != null && SurfaceApproach.canApproach(owner, stand)) return stand;
        return SurfaceApproach.lookStand(owner, pos);
    }

    private boolean isFailed(String key, Vec3 stand) {
        if (stand == null) return true;
        return attempts.excluded(key, WorldSignature.of(owner.position(), stand, Set.of()))
                || travel.refusedOrFailed(owner, stand)
                || travel.failedNear(owner, stand, 1.5);
    }

    private void recordFailure(String key, Vec3 stand, double dist) {
        if (++failedEntries > MAX_ATTEMPTS) {
            attempts = new Attempts();
            failedEntries = 1;
        }
        if (stand != null) {
            attempts.exclude(key, Reason.NO_PATH, dist, WorldSignature.of(owner.position(), stand, Set.of()));
        }
    }

    private double homeDist() {
        BlockPos home = owner.life().homeStand();
        return home == null ? 0.0 : Math.sqrt(owner.blockPosition().distSqr(home));
    }

    private boolean hasSafeHome() { return owner.life().homeStand() != null; }

    private boolean nonHostilePerson(Entity other) {
        if (!(other instanceof Player || other instanceof HumanNpc) || !other.isAlive()) return false;
        if (other instanceof Player p && (p.isSpectator() || owner.person().shuns(p))) return false;
        if (other instanceof HumanNpc npc && owner.person().shuns(npc)) return false;
        return !owner.danger().isHostile(other.getUUID())
                && owner.life().personality().fear(other.getUUID()) < BondLevels.AFFECTION_FEAR_LIMIT;
    }

    private boolean validTargetEntity(Entity found) {
        return owner.mind().companyKind(found) != Loneliness.Company.NONE || nonHostilePerson(found);
    }

    private double scoreFor(boolean kin, boolean heardOrMem, boolean isPersonFallback, double dist) {
        var temp = owner.life().personality().temperament();
        float aloneness = owner.mind().aloneness();
        float ageWeight = Loneliness.ageWeight(owner.family().age());
        boolean night = owner.level().isNight();
        boolean safeHome = hasSafeHome();
        double fromHome = homeDist();
        if (isPersonFallback) return Loneliness.strangerPersonScore(temp, ageWeight, aloneness, dist, night, fromHome, safeHome);
        return heardOrMem ? Loneliness.seekHeardScore(kin, temp, aloneness, dist, night, fromHome, safeHome)
                : Loneliness.followScore(kin, temp, aloneness, dist, night, fromHome, safeHome);
    }

    private Pick scan() {
        if (!(owner.level() instanceof ServerLevel level)) return null;
        var mind = owner.mind();
        var personality = owner.life().personality();
        var temp = personality.temperament();
        float aloneness = mind.aloneness();
        float ageWeight = Loneliness.ageWeight(owner.family().age());
        var candidates = new ArrayList<Pick>();
        for (Entity other : level.getEntities(owner, owner.getBoundingBox().inflate(HEAR_SCAN))) {
            var kind = mind.companyKind(other);
            boolean personFallback = kind == Loneliness.Company.NONE && nonHostilePerson(other);
            if (kind == Loneliness.Company.NONE && !personFallback) continue;
            boolean kin = kind == Loneliness.Company.KIN;
            double dist = owner.distanceTo(other);
            boolean sees = dist <= Loneliness.SIGHT && Senses.sees(owner, other);
            boolean heard = !sees && !personFallback && other instanceof YukkuriEntity y && y.speaking()
                    && Senses.hears(owner, y.getEyePosition(), null, Cue.FAMILY_CALL);
            if (!sees && !heard) continue;
            double keep = sees ? Loneliness.followKeepDistance(kin, temp) + .5 : STATIC_START;
            if (dist <= keep) continue;
            double score = scoreFor(kin, !sees, personFallback, dist);
            if (score <= 0) continue;
            String mode = heard ? "seek_heard" : personFallback ? "follow_person" : "follow_company";
            candidates.add(new Pick(mode, other.getUUID(), other, other.position(), null, kin, !sees, false, false, personFallback, score, dist));
        }
        // Remembered kin: walk only to the stored CompanionMemory spot, never the unseen live body.
        long retention = CompanionMath.retentionTicks(personality.intelligence(), personality.attachment());
        for (var entry : owner.component(YukkuriComponents.COMPANION_MEMORY).recentKin(retention)) {
            Vec3 memPos = entry.lastPos();
            double dist = owner.position().distanceTo(memPos);
            if (dist <= STATIC_START) continue;
            double score = Loneliness.seekMemoryScore(temp, aloneness, dist);
            if (score <= 0) continue;
            candidates.add(new Pick("seek_memory", entry.id(), null, memPos, null, true, true, true, false, false, score, dist));
        }
        // Way home when kin are not seen, heard or remembered closer.
        BlockPos home = owner.life().homeStand();
        if (home != null) {
            Vec3 homePos = Vec3.atBottomCenterOf(home);
            double dist = owner.position().distanceTo(homePos);
            if (dist > HOME_MIN_DIST) {
                double score = Loneliness.homeSeekScore(temp, ageWeight, aloneness, dist, owner.family().isLost());
                if (score > 0) {
                    candidates.add(new Pick("seek_home", null, null, homePos, null, false, true, false, true, false, score, dist));
                }
            }
        }
        candidates.sort(Comparator.comparingDouble(Pick::score).reversed());
        int probed = 0;
        for (var pick : candidates) {
            if (probed >= MAX_STAND_PROBES) break;
            String key = pick.homeOnly ? HOME_KEY : keyOf(pick.id);
            Vec3 rawStand = SurfaceApproach.floor(owner, pick.pos);
            // Skip clearly already-failed raw stands without burning a path probe.
            if (rawStand != null && !isWaterborne(pick.live) && isFailed(key, rawStand)) continue;
            probed++;
            Vec3 stand = resolveStand(pick.live, pick.pos);
            if (isFailed(key, stand)) continue;
            boolean shoreOrStatic = pick.homeOnly || pick.memoryOnly || isWaterborne(pick.live);
            double keep = shoreOrStatic || pick.heardOnly ? STATIC_START : Loneliness.followKeepDistance(pick.kin, temp) + .5;
            double checkDistSq = owner.position().distanceToSqr(shoreOrStatic ? stand : pick.pos);
            if (!Loneliness.shouldSeekResolved(checkDistSq, keep)) continue;
            return new Pick(pick.mode, pick.id, pick.live, pick.pos, stand, pick.kin, pick.heardOnly, pick.memoryOnly,
                    pick.homeOnly, pick.personOnly, pick.score, pick.dist);
        }
        return null;
    }

    @Override protected List<Desire> wants() {
        if (committed() && lastKnown != null) {
            if (homeOnly) {
                double dist = owner.position().distanceTo(lastStand != null ? lastStand : lastKnown);
                if (dist <= STATIC_START) return List.of();
                var temp = owner.life().personality().temperament();
                double score = Loneliness.homeSeekScore(temp, Loneliness.ageWeight(owner.family().age()),
                        owner.mind().aloneness(), dist, owner.family().isLost());
                return score <= 0 ? List.of() : List.of(offer("seek_home", null, lastKnown, score, dist));
            }
            if (memoryOnly && targetId != null) {
                double dist = owner.position().distanceTo(lastStand != null ? lastStand : lastKnown);
                if (dist <= STATIC_START) return List.of();
                double score = Loneliness.seekMemoryScore(owner.life().personality().temperament(), owner.mind().aloneness(), dist);
                return score <= 0 ? List.of() : List.of(offer("seek_memory", targetId, lastKnown, score, dist));
            }
            if (target != null && target.isAlive() && targetId != null) {
                boolean seesNow = owner.distanceTo(target) <= Loneliness.SIGHT && Senses.sees(owner, target);
                boolean heardNow = !seesNow && !personOnly && target instanceof YukkuriEntity y && y.speaking()
                        && Senses.hears(owner, y.getEyePosition(), null, Cue.FAMILY_CALL);
                if (seesNow || heardNow) lastKnown = target.position();
                boolean shore = isWaterborne(target);
                double keep = shore || heardOnly ? STATIC_START : Loneliness.followKeepDistance(targetKin, owner.life().personality().temperament()) + .5;
                double dist = owner.position().distanceTo(shore && lastStand != null ? lastStand : lastKnown);
                if (dist <= keep) return List.of();
                double score = scoreFor(targetKin, heardOnly, personOnly, dist);
                String mode = heardOnly ? "seek_heard" : personOnly ? "follow_person" : "follow_company";
                return score <= 0 ? List.of() : List.of(offer(mode, targetId, lastKnown, score, dist));
            }
        }
        var pick = scan();
        return pick == null ? List.of() : List.of(offer(pick.mode, pick.id, pick.pos, pick.score, pick.dist));
    }

    private Desire offer(String mode, UUID id, Vec3 pos, double score, double dist) {
        Object tgt = id != null ? id : BlockPos.containing(pos);
        return Desire.offer("mind", mode, tgt, score, dist, Tier.ORDINARY,
                () -> List.of(owner.blockPosition(), BlockPos.containing(pos)),
                () -> mode + " " + tgt);
    }

    @Override public boolean refusesWhenDeclined() { return true; }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!(owner.level() instanceof ServerLevel level)) return false;
        String mode = offer.desire().intentId();
        homeOnly = "seek_home".equals(mode);
        memoryOnly = "seek_memory".equals(mode);
        personOnly = "follow_person".equals(mode);
        heardOnly = "seek_heard".equals(mode) || memoryOnly || homeOnly;
        if (homeOnly) {
            BlockPos home = owner.life().homeStand();
            if (home == null) return false;
            Vec3 homePos = Vec3.atBottomCenterOf(home);
            Vec3 stand = resolveStand(null, homePos);
            if (stand == null || !Loneliness.shouldSeekResolved(owner.position().distanceToSqr(stand), STATIC_START)) return false;
            target = null;
            targetId = null;
            targetKin = false;
            lastKnown = homePos;
            lastStand = stand;
            ticks = 0;
            GameplayLog.limited(owner, "mind", "seek_company", 200, "seek company mode=home kin=false target=home dist={} courage={}",
                    Math.round(owner.position().distanceTo(stand) * 10) / 10.0, owner.life().personality().boldness());
            return true;
        }
        UUID id = (UUID) offer.desire().target();
        if (memoryOnly) {
            var entry = owner.component(YukkuriComponents.COMPANION_MEMORY).entry(id);
            if (entry == null || entry.lastPos() == null) return false;
            Vec3 stand = resolveStand(null, entry.lastPos());
            if (stand == null || !Loneliness.shouldSeekResolved(owner.position().distanceToSqr(stand), STATIC_START)) return false;
            target = null;
            targetId = id;
            targetKin = true;
            lastKnown = entry.lastPos();
            lastStand = stand;
            ticks = 0;
            GameplayLog.limited(owner, "mind", "seek_company", 200, "seek company mode=memory kin=true target={} dist={} courage={}",
                    targetId, Math.round(owner.position().distanceTo(stand) * 10) / 10.0, owner.life().personality().boldness());
            return true;
        }
        var found = level.getEntity(id);
        if (found == null || !found.isAlive() || !validTargetEntity(found)) return false;
        Vec3 stand = resolveStand(found, found.position());
        if (stand == null) return false;
        var kind = owner.mind().companyKind(found);
        boolean kin = kind == Loneliness.Company.KIN;
        boolean shore = isWaterborne(found);
        double keep = shore || heardOnly ? STATIC_START : Loneliness.followKeepDistance(kin, owner.life().personality().temperament()) + .5;
        double checkDistSq = owner.position().distanceToSqr(shore ? stand : found.position());
        if (!Loneliness.shouldSeekResolved(checkDistSq, keep)) return false;
        target = found;
        targetId = id;
        targetKin = kin;
        personOnly = kind == Loneliness.Company.NONE;
        lastKnown = found.position();
        lastStand = stand;
        ticks = 0;
        GameplayLog.limited(owner, "mind", "seek_company", 200, "seek company mode={} kin={} target={} dist={} courage={}",
                heardOnly ? "heard" : personOnly ? "person" : "follow", targetKin, targetId,
                Math.round(owner.distanceTo(found) * 10) / 10.0, owner.life().personality().boldness());
        return true;
    }

    @Override public boolean stillValid() {
        if (!wantsSeeking() || ticks >= 400 || lastKnown == null || lastStand == null) return false;
        if (homeOnly || memoryOnly) return true;
        return targetId != null && target != null && target.isAlive() && target.level() == owner.level()
                && validTargetEntity(target);
    }

    @Override public Step advance() {
        if (!stillValid()) return Step.DONE;
        ticks++;
        var temp = owner.life().personality().temperament();
        boolean staticGoal = memoryOnly || homeOnly;
        boolean sees = !staticGoal && target != null && owner.distanceTo(target) <= Loneliness.SIGHT && Senses.sees(owner, target);
        if (sees) {
            heardOnly = false;
            Vec3 livePos = target.position();
            if (livePos.distanceToSqr(lastKnown) > RETARGET_DRIFT_SQ) {
                Vec3 nextStand = resolveStand(target, livePos);
                if (nextStand == null) {
                    recordFailure(currentKey(), lastStand, owner.position().distanceTo(livePos));
                    return Step.FAILED;
                }
                lastStand = nextStand;
            }
            lastKnown = livePos;
        }
        Vec3 aim = sees && target != null ? target.position() : lastKnown;
        Vec3 stand = lastStand;
        if (aim == null || stand == null) return Step.DONE;
        boolean shoreOrStatic = staticGoal || isWaterborne(target);
        double keep = shoreOrStatic || heardOnly ? STATIC_ARRIVE : Loneliness.followKeepDistance(targetKin, temp);
        Vec3 checkPoint = shoreOrStatic ? stand : aim;
        if (owner.position().distanceToSqr(checkPoint) <= keep * keep) {
            if (memoryOnly) recordFailure(currentKey(), stand, 0.0);
            return Step.DONE;
        }
        if (sees && target instanceof YukkuriEntity adult && adult.family().adult() && owner.family().orphaned()
                && Senses.sees(adult, owner)) {
            Vec3 toChild = owner.position().subtract(adult.position()).multiply(1, 0, 1);
            Vec3 adultFwd = Vec3.directionFromRotation(0, adult.yBodyRot).multiply(1, 0, 1);
            if (toChild.lengthSqr() > 1e-4 && adultFwd.lengthSqr() > 1e-4
                    && adultFwd.normalize().dot(toChild.normalize()) > 0.7) {
                owner.component(YukkuriComponents.ORPHAN).onFollowedLookedAt(adult);
            }
        }
        double lookY = sees && target != null ? aim.y + target.getBbHeight() * .5 : aim.y + .3;
        owner.getLookControl().setLookAt(aim.x, lookY, aim.z, 25, 25);
        Entity avoid = sees && !isWaterborne(target) ? target : null;
        var result = travel.tick("loneliness_seek", owner, stand, WALK_SPEED,
                () -> owner.position().distanceToSqr(checkPoint) <= keep * keep, avoid);
        if (result == IntentRunner.Result.EXHAUSTED) {
            recordFailure(currentKey(), stand, owner.position().distanceTo(stand));
            return Step.FAILED;
        }
        return Step.RUNNING;
    }

    @Override public void end(String reason) {
        travel.stop();
        target = null;
        targetId = null;
        lastKnown = null;
        lastStand = null;
        heardOnly = false;
        memoryOnly = false;
        homeOnly = false;
        personOnly = false;
        ticks = 0;
    }
}
