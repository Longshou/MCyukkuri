package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.human.HumanCommerce;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.life.EcologyRoutines;
import io.github.longshou.mcyukkuri.season.Season;
import io.github.longshou.mcyukkuri.season.Seasons;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Prey-scarcity relocation for wild predators, kept beside {@link PredatorLife} behind a narrow hook.
 * A predator keeps its perch as long as prey feeds it, and moves with mate and fledgling young to a new perch
 * where prey is actually present when hungry nights and empty flights accumulate.
 */
final class PredatorMigration {
    private static final int BEARINGS = 12;
    private static final int PREY_SCAN_RADIUS = 28;
    private static final long AVOID_OLD_TICKS = 24000;
    private static final long FLIGHT_TIMEOUT = 750;

    private final YukkuriEntity animal;
    private final PredatorLife life;
    private double hungryNights;
    private int emptyFlights;
    private long lastMealAt;
    private long lastSampleAt;
    private long lastNightDay = -1;
    private long nextReviewAt;
    private BlockPos abandonedHome;
    private long avoidHomeUntil;
    private Vec3 relocatingTo;
    private Vec3 pendingFollow;
    private java.util.UUID followLeader;
    private Vec3 lastRelocatedTo;
    private Vec3 offeredTarget;
    private String offeredReason;
    private long offeredUntil;
    private long relocatingSince;

    PredatorMigration(YukkuriEntity animal, PredatorLife life) {
        this.animal = animal;
        this.life = life;
    }

    private ServerLevel level() { return (ServerLevel) animal.level(); }

    private boolean eligibleForFollow() {
        return EcologyRoutines.predator(animal) && animal.isAlive() && !animal.inert()
                && animal.status().identity().wild() && !animal.childhood().nestling()
                && !HumanCommerce.protectedAnimal(animal) && !animal.pet().isPet()
                && life.order() != PredatorLife.Order.PEACEFUL && life.order() != PredatorLife.Order.RETURN;
    }

    private boolean eligible() {
        return eligibleForFollow() && animal.family().adult();
    }

    void clock() {
        if (!eligibleForFollow() || animal.tickCount % 100 != 0) return;
        long now = level().getGameTime();
        if (lastMealAt == 0L) lastMealAt = now;
        long dt = lastSampleAt == 0L ? 0L : Math.min(400L, Math.max(0L, now - lastSampleAt));
        lastSampleAt = now;
        if (abandonedHome != null && now >= avoidHomeUntil) { abandonedHome = null; lastRelocatedTo = null; }
        checkCancelFollow();
        checkLateFollow();
        if (!eligible() || dt == 0L || relocatingTo != null) return;
        long dayTime = level().getDayTime();
        long day = dayTime / 24000L;
        if (level().isNight() && dayTime % 24000L >= 14500L && day != lastNightDay
                && animal.life().nutrition() < life.huntLine()) {
            lastNightDay = day;
            hungryNights = Math.min(6.0, hungryNights + 1.0);
        } else if (animal.life().nutrition() >= 70f) {
            hungryNights = Math.max(0.0, hungryNights - 0.5 * (dt / 24000.0));
        }
    }

    void noteMeal() {
        if (!(animal.level() instanceof ServerLevel level)) return;
        lastMealAt = level.getGameTime();
        hungryNights = 0.0;
        emptyFlights = 0;
        offeredTarget = null;
        offeredReason = null;
        offeredUntil = 0L;
    }

    void noteEmptyFlight() {
        if (!eligible() || relocatingTo != null) return;
        emptyFlights = Math.min(12, emptyFlights + 1);
    }

    double avoidPenalty(BlockPos site) {
        if (abandonedHome == null || !(animal.level() instanceof ServerLevel level)) return 0.0;
        if (level.getGameTime() >= avoidHomeUntil) { abandonedHome = null; return 0.0; }
        return abandonedHome.closerThan(site, PredatorMigrationBalance.MIN_SHIFT - 4) ? 100.0 : 0.0;
    }

    private Vec3 activeTarget() { return relocatingTo != null ? relocatingTo : lastRelocatedTo; }

    private void checkCancelFollow() {
        if (pendingFollow == null) return;
        boolean leaderLoaded = false, leaderAlive = false, leaderMatches = false;
        if (followLeader != null && level().getEntity(followLeader) instanceof YukkuriEntity leader) {
            leaderLoaded = true;
            leaderAlive = leader.isAlive();
            if (leaderAlive) {
                var target = leader.predator().migration().activeTarget();
                leaderMatches = target != null && target.distanceToSqr(pendingFollow) <= 1.0;
            }
        }
        if (!PredatorMigrationBalance.keepFollow(true, false, false, leaderLoaded, leaderAlive, leaderMatches)) {
            GameplayLog.event(animal, "predator", "relocation follow cancelled target={} leaderAlive={} matches={}",
                    pendingFollow, leaderAlive, leaderMatches);
            pendingFollow = null;
            followLeader = null;
            if (relocatingTo != null) relocatingTo = null;
        }
    }

    private void checkLateFollow() {
        if (pendingFollow != null || relocatingTo != null) return;
        var myHome = animal.life().homeStand();
        var partnerId = animal.family().partner();
        if (partnerId != null && level().getEntity(partnerId) instanceof YukkuriEntity mate && mate.isAlive()) {
            var mm = mate.predator().migration();
            var target = mm.activeTarget();
            if (target != null && (myHome == null || myHome.equals(mm.abandonedHome))
                    && (lastRelocatedTo == null || target.distanceToSqr(lastRelocatedTo) > 1.0)
                    && animal.position().distanceToSqr(target) > 16.0) {
                follow(target, myHome, partnerId);
                return;
            }
        }
        if (animal.childhood().shouldStayWithParents()) {
            for (var pid : new java.util.UUID[]{animal.family().mother(), animal.family().father()}) {
                if (pid != null && level().getEntity(pid) instanceof YukkuriEntity parent && parent.isAlive()) {
                    var pm = parent.predator().migration();
                    var target = pm.activeTarget();
                    if (target != null && (myHome == null || myHome.equals(pm.abandonedHome))
                            && (lastRelocatedTo == null || target.distanceToSqr(lastRelocatedTo) > 1.0)
                            && animal.position().distanceToSqr(target) > 16.0) {
                        follow(target, myHome, pid);
                        return;
                    }
                }
            }
        }
    }

    void follow(Vec3 target, BlockPos oldHome) { follow(target, oldHome, null); }

    void follow(Vec3 target, BlockPos oldHome, java.util.UUID leaderId) {
        if (!eligibleForFollow() || target == null) return;
        long now = level().getGameTime();
        if (oldHome != null && oldHome.equals(animal.life().homeStand())) {
            abandonedHome = oldHome.immutable();
            lastRelocatedTo = target;
            avoidHomeUntil = now + AVOID_OLD_TICKS;
            animal.life().releaseHome();
        }
        pendingFollow = target;
        followLeader = leaderId;
        offeredTarget = null;
        offeredReason = null;
        offeredUntil = 0L;
        nextReviewAt = 0L;
        GameplayLog.event(animal, "predator", "relocation follow mate target={}", target);
    }

    void offer(List<Desire> out) {
        if (relocatingTo != null || !eligibleForFollow() || !life.hasAirExit()
                || animal.life().energy() < PredatorNeeds.TIRED || animal.life().isSleeping()) return;
        checkCancelFollow();
        if (pendingFollow != null) {
            Vec3 target = pendingFollow;
            life.offerRelocate(out, target, () -> beginFlight(target, "follow_mate"));
            return;
        }
        if (!eligible()) return;
        long now = level().getGameTime();
        if (offeredTarget != null && now < offeredUntil) {
            Vec3 target = offeredTarget;
            String text = offeredReason == null ? "" : offeredReason;
            life.offerRelocate(out, target, () -> beginFlight(target, text));
            return;
        }
        offeredTarget = null;
        if (now < nextReviewAt) return;
        nextReviewAt = now + 600;
        var score = assess(now);
        if (!score.leave()) return;
        Vec3 target = findPreyPerch();
        if (target == null) {
            GameplayLog.limited(animal, "predator", "relocation_no_site", 1200,
                    "relocation deferred reason=no_prey_perch {}", score.text());
            return;
        }
        offeredTarget = target;
        offeredReason = score.text();
        offeredUntil = now + 200;
        String text = offeredReason;
        life.offerRelocate(out, target, () -> beginFlight(target, text));
    }

    private PredatorMigrationBalance.Score assess(long now) {
        boolean hasNestling = false, hasFledgling = false;
        for (var childId : FamilyData.get(level()).children(animal.getUUID())) {
            if (level().getEntity(childId) instanceof YukkuriEntity child && child.isAlive()) {
                if (child.childhood().nestling()) hasNestling = true;
                else if (child.childhood().shouldStayWithParents()) hasFledgling = true;
            }
        }
        var p = animal.life().personality();
        boolean winter = Seasons.enabled() && Seasons.at(level(), animal.blockPosition()) == Season.WINTER;
        long sinceMeal = lastMealAt == 0L ? 0L : Math.max(0L, now - lastMealAt);
        return PredatorMigrationBalance.evaluate(new PredatorMigrationBalance.Inputs(
                hungryNights, emptyFlights, sinceMeal, hasNestling, hasFledgling, winter,
                p.boldness(), p.intelligence(), p.attachment(),
                animal.life().nutrition(), animal.life().energy(),
                animal.getHealth() / Math.max(1f, animal.getMaxHealth())));
    }

    private Vec3 findPreyPerch() {
        var level = level();
        var origin = animal.life().homeStand() != null ? animal.life().homeStand() : animal.blockPosition();
        var zones = life.foreignTerritories(origin, (int) PredatorMigrationBalance.MAX_SHIFT);
        Vec3 best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        double startAngle = animal.getRandom().nextDouble() * 2 * Math.PI;
        for (double dist : new double[]{48.0, 68.0}) {
            for (int i = 0; i < BEARINGS; i++) {
                double angle = startAngle + i * (2 * Math.PI / BEARINGS);
                var column = origin.offset((int) Math.round(Math.cos(angle) * dist), 0, (int) Math.round(Math.sin(angle) * dist));
                if (!level.hasChunkAt(column) || !level.getWorldBorder().isWithinBounds(column)) continue;
                var top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, column);
                var standPos = findCanopyPerch(level, top);
                boolean covered = standPos != null;
                Vec3 feet = covered ? life.landingFeet(standPos) : Vec3.atBottomCenterOf(top.above(4));
                if (feet == null || !level.getWorldBorder().isWithinBounds(BlockPos.containing(feet))
                        || !CanopySite.clearBody(level, animal, feet)
                        || !level.getFluidState(BlockPos.containing(feet)).isEmpty()) continue;
                var preyList = level.getEntitiesOfClass(YukkuriEntity.class,
                        new AABB(feet.x, feet.y, feet.z, feet.x, feet.y, feet.z).inflate(PREY_SCAN_RADIUS, 16, PREY_SCAN_RADIUS),
                        y -> y.isAlive() && !y.profile().dangerToYukkuri() && !y.profile().houseBody() && !HumanCommerce.protectedAnimal(y));
                int preyCount = preyList.size();
                if (preyCount == 0) continue;
                double nearest = preyList.stream().mapToDouble(y -> Math.sqrt(y.distanceToSqr(feet))).min().orElse(PREY_SCAN_RADIUS);
                int armedDefenders = 0;
                int nearAwakePrey = 0;
                for (var candidate : preyList) {
                    double d2 = candidate.distanceToSqr(feet);
                    if (d2 <= 20.0 * 20.0 && life.fightsBack(candidate)) armedDefenders++;
                    if (d2 <= 14.0 * 14.0 && !candidate.life().isSleeping()) nearAwakePrey++;
                }
                boolean foreign = !PredatorLife.outsideTerritories(zones, feet);
                double fromOld = Math.sqrt(origin.distSqr(BlockPos.containing(feet)));
                double score = PredatorMigrationBalance.perchScore(preyCount, nearest, fromOld, covered, foreign,
                        armedDefenders, nearAwakePrey, animal.life().personality().boldness());
                if (score > bestScore) {
                    bestScore = score;
                    best = feet;
                }
            }
        }
        return best;
    }

    private BlockPos findCanopyPerch(ServerLevel level, BlockPos top) {
        for (int depth = 0; depth <= PerchScore.MAX_HEIGHT; depth++) {
            var pos = top.below(depth);
            var support = level.getBlockState(pos.below());
            if (!CanopySite.tree(support)) {
                if (support.blocksMotion()) break;
                continue;
            }
            if (level.getBlockState(pos).isAir()) return pos.immutable();
        }
        return null;
    }

    private boolean beginFlight(Vec3 target, String reason) {
        long now = level().getGameTime();
        BlockPos oldHome = animal.life().homeStand();
        lastRelocatedTo = target;
        avoidHomeUntil = Math.max(avoidHomeUntil, now + AVOID_OLD_TICKS);
        if (oldHome != null) {
            abandonedHome = oldHome.immutable();
            animal.life().releaseHome();
        }
        relocatingTo = target;
        relocatingSince = now;
        offeredTarget = null;
        offeredReason = null;
        offeredUntil = 0L;
        var partnerId = animal.family().partner();
        if (pendingFollow == null && partnerId != null && level().getEntity(partnerId) instanceof YukkuriEntity mate && mate.isAlive()) {
            mate.predator().migration().follow(target, oldHome, animal.getUUID());
        }
        if (pendingFollow == null) for (var childId : FamilyData.get(level()).children(animal.getUUID())) {
            if (level().getEntity(childId) instanceof YukkuriEntity child && child.isAlive()
                    && !child.childhood().nestling() && child.childhood().shouldStayWithParents()) {
                child.predator().migration().follow(target, oldHome, animal.getUUID());
            }
        }
        GameplayLog.event(animal, "predator", "relocation begin from={} to={} reason={}",
                oldHome == null ? animal.blockPosition() : oldHome, target, reason);
        return true;
    }

    boolean tickFlight() {
        if (relocatingTo == null) return false;
        if (pendingFollow != null) {
            checkCancelFollow();
            if (relocatingTo == null) {
                life.finishRelocationFlight();
                return true;
            }
        }
        long now = level().getGameTime();
        double distSqr = animal.position().distanceToSqr(relocatingTo);
        if (distSqr <= 4.0 || now - relocatingSince > FLIGHT_TIMEOUT) {
            boolean arrived = distSqr <= 16.0;
            Vec3 goal = relocatingTo;
            boolean wasFollow = pendingFollow != null;
            relocatingTo = null;
            pendingFollow = null;
            followLeader = null;
            if (!arrived && !wasFollow) lastRelocatedTo = null;
            hungryNights = 0.0;
            emptyFlights = 0;
            nextReviewAt = now + 2400;
            GameplayLog.event(animal, "predator", "relocation end arrived={} feet={} target={} elapsed={}",
                    arrived, String.format(Locale.ROOT, "%.1f,%.1f,%.1f", animal.getX(), animal.getY(), animal.getZ()),
                    goal, now - relocatingSince);
            life.finishRelocationFlight();
            return true;
        }
        life.flyRelocation(relocatingTo);
        return true;
    }

    void stopped() {
        // Keep pendingFollow/followLeader so an interrupted follow flight resumes after the interruption.
        relocatingTo = null;
    }

    void save(CompoundTag tag) {
        if (hungryNights == 0.0 && emptyFlights == 0 && lastMealAt == 0L && abandonedHome == null
                && lastRelocatedTo == null && pendingFollow == null && lastNightDay < 0) return;
        var data = new CompoundTag();
        data.putDouble("HungryNights", hungryNights);
        data.putInt("EmptyFlights", emptyFlights);
        data.putLong("LastMealAt", lastMealAt);
        if (lastNightDay >= 0) data.putLong("LastNightDay", lastNightDay);
        if (abandonedHome != null) {
            data.putLong("AbandonedHome", abandonedHome.asLong());
            data.putLong("AvoidHomeUntil", avoidHomeUntil);
        }
        if (lastRelocatedTo != null) {
            data.putDouble("RelocatedToX", lastRelocatedTo.x);
            data.putDouble("RelocatedToY", lastRelocatedTo.y);
            data.putDouble("RelocatedToZ", lastRelocatedTo.z);
        }
        if (pendingFollow != null) {
            data.putDouble("FollowX", pendingFollow.x);
            data.putDouble("FollowY", pendingFollow.y);
            data.putDouble("FollowZ", pendingFollow.z);
            if (followLeader != null) data.putUUID("FollowLeader", followLeader);
        }
        tag.put("Migration", data);
    }

    void load(CompoundTag tag) {
        var data = tag.getCompound("Migration");
        hungryNights = Math.max(0.0, data.getDouble("HungryNights"));
        emptyFlights = Math.max(0, data.getInt("EmptyFlights"));
        lastMealAt = Math.max(0L, data.getLong("LastMealAt"));
        lastNightDay = data.contains("LastNightDay") ? data.getLong("LastNightDay") : -1;
        abandonedHome = data.contains("AbandonedHome") ? BlockPos.of(data.getLong("AbandonedHome")) : null;
        avoidHomeUntil = Math.max(0L, data.getLong("AvoidHomeUntil"));
        lastRelocatedTo = data.contains("RelocatedToX")
                ? new Vec3(data.getDouble("RelocatedToX"), data.getDouble("RelocatedToY"), data.getDouble("RelocatedToZ")) : null;
        pendingFollow = data.contains("FollowX")
                ? new Vec3(data.getDouble("FollowX"), data.getDouble("FollowY"), data.getDouble("FollowZ")) : null;
        followLeader = pendingFollow != null && data.hasUUID("FollowLeader") ? data.getUUID("FollowLeader") : null;
        lastSampleAt = 0L;
        relocatingTo = null;
    }
}
