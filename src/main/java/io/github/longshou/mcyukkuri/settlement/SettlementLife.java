package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.ThermalComfort;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.geom.FlightCourse;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.season.Season;
import io.github.longshou.mcyukkuri.season.Seasons;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.PlacedTreasureEntity;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.List;
import javax.annotation.Nullable;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.status.StatusEvents;
import io.github.longshou.mcyukkuri.status.YukkuriStatus;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import net.minecraft.world.damagesource.DamageSource;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** Membership is independent of kinship, personality and accessory recognition. */
public final class SettlementLife {
    static final int FAMILY_HOME_RANGE = 7, COLONY_HOME_RANGE = 14;
    private final YukkuriEntity entity;
    private final SettlementSociety society;
    private final SettlementDuties duties;
    private UUID groupId;
    private GlobalPos origin;
    private long arrivedFor = -1;
    private long lastFreedAt = -1;
    private BlockPos arrivalHomeSearch;
    private boolean arrivalHomeStarted;
    private boolean pendingNatural;
    private final GoTo.Travel travel = new GoTo.Travel();
    private long startedAt;
    private int wait;
    private long greeted = -1;
    private final March march;
    /** The centre from which this member actually began the current march; retained until it has a settled outcome. */
    private GlobalPos migrationDeparture;
    /** The move (its start time) this member has already heard out at the gathering, and packed its mouthful for. */
    private long discussedFor = -1, packedFor = -1;
    private long lastWaitLook = Long.MIN_VALUE / 2;
    /** Lived-experience tracker for free individuals with no group yet; saved in optional SoloExp tag and moved into group.commons on group creation. */
    private float soloEmptyTrips, soloHungryDays, soloBareGround, soloLeakingDays, soloColdDays, soloColdTrips;
    private BlockPos soloColdPos;
    private int soloPeakStore;
    private long soloLastSample, soloReviewAt, soloPeakDecayAt, soloLastFedAt;
    private BlockPos soloGoodSite;

    public SettlementLife(YukkuriEntity entity) {
        this.entity = entity;
        march = new March(entity);
        wait = entity.getRandom().nextInt(80);
        society = new SettlementSociety(entity);
        duties = new SettlementDuties(entity);
    }

    public SettlementSociety society() { return society; }
    public long lastFreedAt() { return lastFreedAt; }
    void freedFromPit(long now) { lastFreedAt = now; }
    public SettlementDuties duties() { return duties; }
    public SettlementData.Role role() {
        var group = group();
        return group == null ? SettlementData.Role.FREE : SettlementData.get(level()).role(group, entity.getUUID());
    }
    private ServerLevel level() { return (ServerLevel)entity.level(); }
    public UUID groupId() { return groupId; }
    private ServerLevel membershipLevel() {
        return entity.level() instanceof ServerLevel level && origin != null
                ? level.getServer().getLevel(origin.dimension()) : null;
    }
    public boolean settlementMember() {
        var group = recordedGroup();
        if (group == null || group.kind == SettlementData.Kind.FAMILY) return false;
        var role = group.role(entity.getUUID());
        return role != SettlementData.Role.FREE && role != SettlementData.Role.OUTCAST;
    }
    public SettlementData.Group recordedGroup() {
        var homeLevel = membershipLevel();
        return homeLevel == null ? null : SettlementData.get(homeLevel).group(groupId);
    }
    public SettlementData.Group group() {
        return entity.level().isClientSide || origin == null || !origin.dimension().equals(entity.level().dimension())
                ? null : SettlementData.get(level()).group(groupId);
    }

    public void join(SettlementData.Group group) {
        if (leaveRecordedGroup(group)) {
            stop();
            duties.cancelAssignment();
        }
        groupId = group.id;
        origin = GlobalPos.of(entity.level().dimension(), group.center);
        arrivedFor = -1;
        arrivalHomeSearch = null;
        migrationDeparture = null;
        pendingNatural = false;
        entity.setPersistenceRequired();
        if (!entity.level().isClientSide) SettlementData.get(level()).member(group, entity.getUUID());
        LoadedGroupMembers.changed(entity);
    }

    public boolean inherit(YukkuriEntity parent) {
        if (!parent.status().identity().wild()) return false;
        var group = parent.settlement().group();
        if (group == null) return false;
        join(group);
        if (group.kind != SettlementData.Kind.FAMILY) entity.pet().leaveTownLife();
        return true;
    }

    /** Called only after a completed shelter has accepted this same resident. */
    public void establishHousehold(ShelterBlockEntity home) {
        if (!home.owns(entity.getUUID()) || !home.usable(entity)) {
            throw new IllegalStateException("New household requires an occupied usable shelter");
        }
        var data = SettlementData.get(level());
        stop();
        duties.stop();
        var household = new SettlementData.Group(ModRandom.identity(entity.getRandom()), SettlementData.Kind.FAMILY, home.getBlockPos(), null);
        data.add(household);
        join(household);
    }

    public void naturalSpawn() { pendingNatural = true; }
    public String kind() {
        var group = group();
        return group == null ? (groupId == null ? "wanderer" : "away") : group.kind.name().toLowerCase(Locale.ROOT);
    }
    public boolean active() { return running != null && !running.act(); }
    March march() { return march; }
    public String activity() { return Behaviors.SETTLEMENT_RETURN; }
    /** Read-only migration diagnosis for the status command; the destination is committed only after {@code FOUND}. */
    public String settlementDetail() {
        var group = group();
        String phase = group == null ? "none" : Migration.phase(group, entity.level().getGameTime()).name().toLowerCase(Locale.ROOT);
        var member = group == null ? null : SettlementData.get(level()).existingMember(group, entity.getUUID());
        return "origin=" + position(origin) + " phase=" + phase + " reason=" + (group == null ? "none" : Migration.reason(group))
                + " vanguard=" + (group != null && Migration.isVanguard(entity, group)) + " migration_care=" + entity.family().migrationCareActive()
                + " succession_meeting=" + meeting()
                + " leader_loss_known=" + (group != null && group.leaderDied && member != null && member.knownLeaderLoss >= group.leaderLossAt);
    }
    private static String position(GlobalPos value) {
        return value == null ? "none" : value.dimension().location() + "@" + value.pos().toShortString();
    }
    /** The community has selected a destination, including members still at the old settlement. */
    public boolean migrating() { return Migration.moving(group()); }
    /** This member is a participating migrant still travelling to the selected destination. */
    public boolean underway() { return Migration.underway(entity); }
    /** This member has packed (or found nothing to pack) for the move that began at {@code since}. */
    public boolean packedFor(long since) { return packedFor == since; }
    /**
     * Family movement may use this while a group is truly marching, including a baby which deliberately has no independent
     * migrating SettlementGoal. A failed move keeps departed parents and dependents with a different settled address on the return path.
     */
    public boolean familyMarching() {
        var group = group();
        if (group == null) return false;
        if (Migration.moving(group)) return Migration.onJourney(group, entity.level().getGameTime()) && needsMarch(group);
        return entity.childhood().shouldStayWithParents() && !settledAt(group.center)
                || (entity.family().adult() || entity.family().stage() == FamilyLife.Stage.JUVENILE) && straggler(group);
    }

    /** Destination of a moving household whose ground was chosen for food and safety, while this member has not yet arrived. */
    @Nullable public BlockPos migrationForageTarget() {
        var group = group();
        if (group == null || !Migration.moving(group) || group.migrateTo == null
                || group.migrateLeg == Migration.Leg.PICK_SITE || group.migrateLeg == Migration.Leg.PICK_NEARBY
                || !Migration.joins(entity, group) && !canCatchUpOnFoot()
                || reached(group) || !level().hasChunkAt(group.migrateTo)) return null;
        return group.migrateTo;
    }

    public boolean migrationLanded() {
        var group = group();
        if (group == null) return false;
        return Migration.moving(group) ? reached(group) : settledAt(group.center) && !straggler(group);
    }

    boolean reached(SettlementData.Group group) {
        return arrivedFor == group.migrateSince && settledAt(group.migrateTo);
    }
    /** One that has arrived is on the march again while it fetches a young it could not bring along, and until it is back from there. */
    boolean needsMarch(SettlementData.Group group) {
        if (!reached(group)) return true;
        var carry = entity.family().carry();
        if (carry.purpose() == ParentCarry.Purpose.MIGRATE && carry.carrying()) return !standsOnNewGround();
        var trip = entity.forageTrip();
        return (trip == null || trip.phase() == ForageTrip.Phase.NONE) && !entity.blockPosition().closerThan(group.migrateTo, FamilyLife.FAMILY_SEARCH_RANGE)
                || entity.family().youngLeftBehind() != null;
    }

    /** Where this member's march leads: back toward the young it could not bring along, else to the group's ground. */
    private BlockPos marchTarget(SettlementData.Group group) {
        var young = entity.family().youngLeftBehind();
        return young != null ? young : Migration.walkTarget(group);
    }

    private boolean canMoveWithFamily(SettlementData.Group group) {
        return entity.status().identity().wild() || Migration.isSimple(group) && entity.status().identity().free();
    }

    /** A walking dependent can use the group's dry route while a recognised parent is part of the move. */
    public boolean canCatchUpOnFoot() {
        var group = group();
        if (group == null || !Migration.onJourney(group, level().getGameTime()) || reached(group) || entity.isPassenger()
                || !entity.childhood().shouldStayWithParents() || entity.family().stage() != FamilyLife.Stage.JUVENILE
                || ParentCarry.needsCarry(entity) || !canMoveWithFamily(group)
                || group.role(entity.getUUID()) != SettlementData.Role.MEMBER) return false;
        var destination = Migration.walkTarget(group);
        if (destination == null) return false;
        for (var id : new UUID[]{entity.family().mother(), entity.family().father()})
            if (id != null && level().getEntity(id) instanceof YukkuriEntity parent
                    && group.id.equals(parent.settlement().groupId()) && Migration.joins(parent, group)
                    && entity.life().canRecognize(parent)) return true;
        return false;
    }

    /** A parent can be on its way back from fetching a child after it first arrived. */
    public boolean atMigrationReleaseGround() {
        var group = group();
        return group != null && (Migration.moving(group)
                ? reached(group) && standsOnNewGround() : migrationLanded());
    }

    void logMarchDelay(SettlementData.Group group) {
        GameplayLog.limited(entity, "settlement", "march.due", 600,
                "migration member still due group={} destination={} goals={} target={} refusal={} passenger={} nutrition={} energy={}", () -> new Object[]{
                    groupId, group.migrateTo, entity.runningGoalIds(), running == null ? null : running.destination, march.refusal(), entity.isPassenger(),
                    entity.life().nutrition(), entity.life().energy()});
    }
    /** Plain tiredness does not stop a marching carrier from holding its child; every other urgent need does. */
    public boolean marchTiredOnly() { return Migration.underway(entity) && tiredOnlyUrgent(); }

    /** A returning dependent may finish following a parent who has already reclaimed the real home. */
    public boolean returningToSettledParent(YukkuriEntity parent) {
        var group=group();
        if(group==null||!entity.childhood().shouldStayWithParents()||!group.id.equals(parent.settlement().groupId()))return false;
        return Migration.moving(group) ? !reached(group)&&parent.settlement().reached(group)
                : !settledAt(group.center)&&parent.settlement().settledAt(group.center);
    }

    /** A young already counted at the new ground that is off it again, seen from a parent of the same group: a parent still on
     *  the way there takes it along, for the young itself no longer marches. */
    public boolean strayedFromNewGround(YukkuriEntity parent) {
        var group = group();
        if (group == null || !group.id.equals(parent.settlement().groupId())) return false;
        var site = Migration.moving(group) ? group.migrateTo : group.center;
        return settledAt(site) && !onNewGround(entity.position()) && !parent.settlement().onNewGround(entity.position());
    }

    public void tick() {
        if (entity.level().isClientSide || entity.inert()) return;
        if (wait > 0) wait--;
        var group = group();
        if (entity.tickCount % 20 == 0 && group != null) {
            long now = level().getGameTime();
            if (EmptyNestBalance.shouldRetryEvictionMigration(
                    entity.family().adult() && entity.habitat().wildLiver() && entity.habitat().address() == null,
                    Migration.isSimple(group) && !Migration.moving(group),
                    !entity.isPanicking() && !entity.life().isSleeping(),
                    now >= group.migrateRetry && !hasUnawareAdultAtOldDen(level(), group, group.center, List.of(entity), true),
                    entity.habitat().lastDenLossAt(),
                    group.commons.settledAt,
                    now)) {
                if (Migration.start(entity, group, true) == io.github.longshou.mcyukkuri.world.SearchBudget.Result.NOT_FOUND)
                    group.migrateRetry = now + 2400L;
            }
        }
        if (group != null && canMoveWithFamily(group)) look(); else plan = null;
        if (pendingNatural) {
            pendingNatural = false;
            SettlementSpawner.discover(entity);
        }
        boolean wild = entity.status().identity().wild();
        if (wild) society.tick();
        duties.clock();
        if (group == null) {
            tickSoloExperience();
            return;
        }
        if (!wild && !Migration.isSimple(group)) return;
        SettlementTicker.submit(entity, group);
        if (group.kind == SettlementData.Kind.BANDITS) {
            if (!settledAt(group.center)) {
                origin = GlobalPos.of(level().dimension(), group.center);
                wait = 0;
            }
        } else arrive(group);
        if (wild && arrivalHomeSearch != null && entity.life().homeStand() != null) homeEstablished();
        else if (!wild && arrivalHomeSearch != null && entity.life().homeStand() != null) arrivalHomeSearch = null;
        if (wild && entity.tickCount % 100 == 0 && CommunityRules.ruled(group)) patrol(group);
    }

    /** Record an empty foraging search/trip (writes directly to group.commons when grouped, else solo memory). */
    public void noteEmptyForage(boolean bare) { noteEmptyForage(bare, 1f, 0.35f); }
    public void noteEmptyForage(boolean bare, float tripWeight, float bareWeight) {
        if (entity.level().isClientSide || !entity.status().identity().free() || entity.profile().houseBody() || entity.profile().dangerToYukkuri()) return;
        var group = group();
        if (group != null && group.kind != SettlementData.Kind.BANDITS) {
            if (Migration.moving(group)) return;
            group.commons.recordEmptyTrip(tripWeight);
            if (bare) group.commons.recordBareGround(bareWeight);
            SettlementData.get(level()).setDirty();
        } else if (group == null) {
            soloEmptyTrips = Math.min(8f, soloEmptyTrips + Math.max(0f, tripWeight));
            if (bare) soloBareGround = Math.min(1f, soloBareGround + Math.max(0f, bareWeight));
        }
    }

    /** Record fruitful foraging and remember lush ground far enough from the current home for future moves.
     *  A trip that brought food home is never an empty trip; only a very long haul ({@code tripDistance >= 48})
     *  records a modest bare-home hint while remembering the distant meadow. */
    public void noteFoundFood(BlockPos at, int nearbyGrass, int tripDistance) {
        if (entity.level().isClientSide || !entity.status().identity().free() || entity.profile().houseBody() || entity.profile().dangerToYukkuri()) return;
        var group = group();
        var home = group != null ? group.center : entity.habitat().address();
        boolean farAndRich = at != null && nearbyGrass >= 6 && (home == null || !at.closerThan(home, 24));
        int effectiveDistance = Math.max(tripDistance,
                at != null && home != null ? (int) Math.round(Math.sqrt(at.distSqr(home))) : 0);
        boolean farHaul = effectiveDistance >= 48;
        if (group != null && group.kind != SettlementData.Kind.BANDITS) {
            if (!Migration.moving(group)) {
                if (farHaul) group.commons.recordBareGround(0.25f);
                else group.commons.recordFruitfulTrip();
            }
            if (farAndRich) group.commons.rememberGoodSite(at);
            SettlementData.get(level()).setDirty();
        } else if (group == null) {
            if (farHaul) soloBareGround = Math.min(1f, soloBareGround + 0.25f);
            else {
                soloEmptyTrips = Math.max(0f, soloEmptyTrips - 1.0f);
                soloBareGround = Math.max(0f, soloBareGround - 0.5f);
            }
            if (farAndRich) soloGoodSite = at.immutable();
        }
    }

    /** Record a real non-toxic meal (garbage, begging, handout, dropped food) for a stray so town-fed strays stay rooted. */
    public void noteTownMeal() {
        if (entity.level().isClientSide || entity.status().identity() != Identity.STRAY) return;
        long now = level().getGameTime();
        soloLastFedAt = now;
        soloEmptyTrips = 0f;
        soloBareGround = 0f;
        soloHungryDays = 0f;
        var group = group();
        if (group != null && Migration.isSimple(group) && !Migration.moving(group)) {
            group.commons.emptyTrips = 0f;
            group.commons.bareGround = 0f;
            group.commons.hungryDays = 0f;
            SettlementData.get(level()).setDirty();
        }
    }

    /** Record a foraging trip broken off by cold (lived cold experience). */
    public void noteColdTrip(BlockPos at) { recordColdExperience(1.0f, at); }

    /** Record a cold-stiffening/frostbite event (lived cold experience). */
    public void noteFrostbite() { recordColdExperience(2.0f, entity.blockPosition()); }

    private void recordColdExperience(float weight, BlockPos at) {
        if (entity.level().isClientSide || !entity.status().identity().free() || entity.profile().houseBody() || entity.profile().dangerToYukkuri()) return;
        var group = group();
        if (group != null && group.kind != SettlementData.Kind.BANDITS) {
            if (Migration.moving(group)) return;
            group.commons.recordColdTrip(weight, at);
            SettlementData.get(level()).setDirty();
        } else if (group == null) {
            soloColdTrips = Math.min(6f, soloColdTrips + weight);
            if (at != null) soloColdPos = at.immutable();
        }
    }

    /** Record a repeated predator threat right at the den (group sighting memory for foraging avoidance). */
    public void noteDenThreat(BlockPos at) {
        if (entity.level().isClientSide || !entity.status().identity().free() || at == null) return;
        var group = group();
        if (group != null && group.kind != SettlementData.Kind.BANDITS) {
            SettlementData.get(level()).reportThreat(group, at, level().getGameTime(), 2);
        }
    }

    private void tickSoloExperience() {
        if (entity.tickCount % 100 != 0 || !entity.status().identity().free()
                || entity.profile().houseBody() || entity.profile().dangerToYukkuri() || entity.profile().aquatic()
                || !entity.family().adult() || SettlementEvents.homeClaimHeld(entity)) return;
        long now = level().getGameTime();
        long dt = soloLastSample == 0L ? 0L : Math.min(400L, Math.max(0L, now - soloLastSample));
        soloLastSample = now;
        if (dt == 0L) return;
        soloEmptyTrips = MigrationBalance.decayCounter(soloEmptyTrips, dt, 0.4f);
        soloBareGround = MigrationBalance.decayCounter(soloBareGround, dt, 0.2f);
        soloColdTrips = MigrationBalance.decayCounter(soloColdTrips, dt, 0.5f);
        float n = entity.life().nutrition();
        if (n < 30f) soloHungryDays = Math.min(4f, soloHungryDays + (dt / 24000f) * 2.0f);
        else if (n < 45f) soloHungryDays = Math.min(4f, soloHungryDays + (dt / 24000f) * 0.8f);
        else soloHungryDays = MigrationBalance.decayCounter(soloHungryDays, dt, 0.8f);
        var temp = entity.life().temperature();
        double deficit = Math.max(0.0, temp.coldThreshold() - temp.feltReading());
        float coldRate = temp.stiff() ? 2.5f
                : temp.shivering() ? (float) Math.max(1.2, deficit)
                : deficit > ThermalComfort.EPS ? (float) Math.max(0.6, Math.min(1.5, deficit)) : 0f;
        if (coldRate > 0f) soloColdDays = Math.min(4f, soloColdDays + (dt / 24000f) * coldRate);
        else soloColdDays = MigrationBalance.decayCounter(soloColdDays, dt, 0.35f);
        var shelter = entity.habitat().shelter();
        int food = shelter == null ? 0 : shelter.food();
        if (food >= soloPeakStore) {
            soloPeakStore = food;
            soloPeakDecayAt = now;
        } else if (soloPeakDecayAt == 0L) {
            soloPeakDecayAt = now;
        } else if (now - soloPeakDecayAt >= 6000L) {
            int steps = (int) Math.min(soloPeakStore - food, (now - soloPeakDecayAt) / 6000L);
            soloPeakStore -= steps;
            soloPeakDecayAt += steps * 6000L;
        }
        if (shelter != null && shelter.moisture() >= 75) soloLeakingDays = Math.min(4f, soloLeakingDays + dt / 24000f);
        else soloLeakingDays = MigrationBalance.decayCounter(soloLeakingDays, dt, 1.0f);
        if (now < soloReviewAt || YukkuriConfig.MIGRATE_THRESHOLD.get() <= 0 || entity.isPanicking() || entity.life().isSleeping()) return;
        soloReviewAt = now + 400;
        boolean stray = entity.status().identity() == Identity.STRAY;
        if (stray && VillageStrays.rooted(entity) && soloLastFedAt > 0L && now - soloLastFedAt < 24000L) return;
        var partnerId = entity.family().partner();
        var partner = partnerId != null && level().getEntity(partnerId) instanceof YukkuriEntity p && p.isAlive() ? p : null;
        if (partner != null && partner.settlement().group() != null && partner.settlement().group().kind == SettlementData.Kind.FAMILY) {
            join(partner.settlement().group());
            return;
        }
        int householdSize = partner != null ? 2 : 1;
        float mouthWeight = householdSize;
        boolean newbornOrEgg = false;
        var brood = entity.family().brood();
        if (brood != null && !brood.cancelled && !brood.complete()
                && (brood.kind == FamilyData.BirthKind.EGG || brood.progress() >= 0.65f)) newbornOrEgg = true;
        double endure = Math.min(entity.life().starveTicksLeft(), temp.weakestColdTicksLeft(temp.feltReading()));
        if (partner != null) {
            var pt = partner.life().temperature();
            endure = Math.min(endure, Math.min(partner.life().starveTicksLeft(), pt.weakestColdTicksLeft(pt.feltReading())));
        }
        for (var childId : FamilyData.get(level()).children(entity.getUUID())) {
            if (level().getEntity(childId) instanceof YukkuriEntity child && child.isAlive() && child.childhood().shouldStayWithParents()) {
                householdSize++;
                mouthWeight += 0.5f;
                if (child.family().age() < MigrationBalance.NEWBORN_TICKS) newbornOrEgg = true;
                var ct = child.life().temperature();
                endure = Math.min(endure, Math.min(child.life().starveTicksLeft(), ct.weakestColdTicksLeft(ct.feltReading())));
            }
        }
        boolean hasPile = shelter != null && shelter.pile() != null;
        float storeDays = food / Math.max(1f, mouthWeight * Migration.REAL_PORTIONS_PER_MOUTH_DAY);
        float storeShrunk = soloPeakStore > 0 ? Math.clamp((soloPeakStore - food) / (float) soloPeakStore, 0f, 1f)
                : (hasPile && food == 0 && soloEmptyTrips >= 1f ? 0.7f : 0f);
        int sick = (entity.getHealth() < entity.getMaxHealth() * 0.6f || entity.body().condition().needsExtraRation()) ? 1 : 0;
        boolean winter = Seasons.on(level(), entity.blockPosition(), Season.WINTER);
        boolean winterPasses = winter && Seasons.passes(level(), entity.blockPosition());
        boolean leaking = soloLeakingDays >= 0.25f || shelter != null && shelter.moisture() >= 75;
        boolean destroyed = shelter != null && (!shelter.sound() || shelter.flooded());
        var bed = shelter == null ? null : shelter.bed(entity.getUUID());
        boolean warmDen = shelter != null && shelter.sound() && shelter.insulated()
                && !temp.freezingAt(bed != null ? bed : shelter.getBlockPos());
        // Bonded mates sharing the same den exchange what each saw on foraging trips while still ungrouped.
        var sharePartner = partner != null && partner.settlement().group() == null && partner.status().identity().free()
                && Objects.equals(partner.habitat().address(), entity.habitat().address())
                && partner.distanceToSqr(entity) <= 32 * 32 ? partner.settlement() : null;
        float emptyTrips = Math.min(8f, soloEmptyTrips + (sharePartner != null ? sharePartner.soloEmptyTrips : 0f));
        float hungryDays = Math.min(4f, Math.max(soloHungryDays, sharePartner != null ? sharePartner.soloHungryDays : 0f));
        float bareGround = Math.min(1f, soloBareGround + (sharePartner != null ? sharePartner.soloBareGround : 0f));
        float coldDays = Math.min(4f, Math.max(soloColdDays, sharePartner != null ? sharePartner.soloColdDays : 0f));
        float coldTrips = Math.min(6f, soloColdTrips + (sharePartner != null ? sharePartner.soloColdTrips : 0f));
        BlockPos coldPos = soloColdPos != null ? soloColdPos : (sharePartner != null ? sharePartner.soloColdPos : null);
        float homeDanger = Math.max(entity.danger().homeDanger(), sharePartner != null ? partner.danger().homeDanger() : 0f);
        BlockPos goodSite = soloGoodSite != null ? soloGoodSite : (sharePartner != null ? sharePartner.soloGoodSite : null);
        int peakStore = Math.max(soloPeakStore, sharePartner != null ? sharePartner.soloPeakStore : 0);
        float leakingDays = Math.min(4f, Math.max(soloLeakingDays, sharePartner != null ? sharePartner.soloLeakingDays : 0f));
        storeShrunk = peakStore > 0 ? Math.clamp((peakStore - food) / (float) peakStore, 0f, 1f)
                : (hasPile && food == 0 && emptyTrips >= 1f ? 0.7f : 0f);
        leaking = leakingDays >= 0.25f || shelter != null && shelter.moisture() >= 75;
        var p = entity.life().personality();
        var score = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                emptyTrips, hungryDays, storeShrunk, bareGround, coldDays, coldTrips, homeDanger,
                "patchouli".equals(entity.getVariant().dialogueSpecies()), 0f, householdSize, leaking, destroyed,
                storeDays, warmDen, newbornOrEgg, winter, winterPasses, sick, householdSize, stray, false,
                goodSite != null, p.boldness(), p.intelligence(), p.attachment(), 0.0), 0);
        long darkTicks = MigrationBalance.darknessTicks(Math.floorMod(level().getDayTime(), 24000L));
        boolean waitDaylight = score.leave() && MigrationBalance.waitsForDaylight(score.main(), level().isNight(),
                endure, darkTicks, p.boldness());
        GameplayLog.world(level(), "settlement", "migration review group=solo kind=solo actor={} leave={} main={} {}{}",
                entity.getUUID(), score.leave(), score.main(), score.text(), waitDaylight ? " wait=daylight" : "");
        if (!score.leave() || waitDaylight) return;
        formHouseholdAndMigrate(partner, sharePartner, score.main(), emptyTrips, hungryDays, bareGround, coldDays,
                coldTrips, coldPos, leakingDays, peakStore, goodSite);
    }

    private void formHouseholdAndMigrate(YukkuriEntity partner, SettlementLife sharePartner, String reason,
                                         float emptyTrips, float hungryDays, float bareGround, float coldDays,
                                         float coldTrips, BlockPos coldPos, float leakingDays,
                                         int peakStore, BlockPos goodSite) {
        var data = SettlementData.get(level());
        var center = entity.habitat().address() != null ? entity.habitat().address() : entity.blockPosition();
        var household = new SettlementData.Group(ModRandom.identity(entity.getRandom()), SettlementData.Kind.FAMILY, center, null);
        household.commons.emptyTrips = emptyTrips;
        household.commons.hungryDays = hungryDays;
        household.commons.bareGround = bareGround;
        household.commons.coldDays = coldDays;
        household.commons.coldTrips = coldTrips;
        household.commons.coldPos = coldPos;
        household.commons.leakingDays = leakingDays;
        household.commons.peakStore = peakStore;
        household.commons.settledAt = level().getGameTime();
        if (goodSite != null) household.commons.rememberGoodSite(goodSite);
        data.add(household);
        join(household);
        if (partner != null && partner.settlement().group() == null && partner.status().identity().free()) partner.settlement().join(household);
        for (var childId : FamilyData.get(level()).children(entity.getUUID())) {
            if (level().getEntity(childId) instanceof YukkuriEntity child && child.isAlive()
                    && child.settlement().group() == null && child.childhood().shouldStayWithParents() && child.status().identity().free()) {
                child.settlement().join(household);
            }
        }
        clearSoloExperience();
        if (sharePartner != null) sharePartner.clearSoloExperience();
        GameplayLog.event(entity, "settlement", "household migration group formed reason={} center={} members={}",
                reason, center.toShortString(), Migration.members(level(), household).size());
        Migration.start(entity, household, false);
    }

    private static boolean kinOrMate(FamilyData families, YukkuriEntity a, YukkuriEntity b) {
        return families.socialKin(a.getUUID(), b.getUUID()) || Bonds.eitherMate(a, b);
    }

    /** True while this evicted adult waits near its lost den for an absent adult kin/mate still addressed there. */
    boolean waitingForEvictedKin() {
        var group = group();
        if (group == null || !entity.family().adult() || !entity.habitat().wildLiver() || entity.habitat().address() != null)
            return false;
        if (!Migration.isSimple(group) || Migration.moving(group)) return false;
        long now = level().getGameTime();
        long loss = entity.habitat().lastDenLossAt();
        if (loss <= 0L || loss < group.commons.settledAt || now - loss >= EmptyNestBalance.EVICTED_AVOID_TICKS) return false;
        return hasUnawareAdultAtOldDen(level(), group, group.center, List.of(entity), true);
    }

    private static boolean hasUnawareAdultAtOldDen(ServerLevel level, @Nullable SettlementData.Group group,
                                                   BlockPos oldDen, List<YukkuriEntity> aware,
                                                   boolean includeDisplaced) {
        if (oldDen == null) return false;
        var anchors = new ArrayList<YukkuriEntity>(aware);
        if (group != null) {
            for (var member : Migration.members(level, group)) {
                if (!aware.contains(member) && member.family().adult()
                        && (oldDen.equals(member.habitat().address())
                                || includeDisplaced && member.habitat().displacedAtHome(member.habitat().shelter())))
                    return true;
                if (!anchors.contains(member)) anchors.add(member);
            }
        }
        var families = FamilyData.get(level);
        var nearby = level.getEntitiesOfClass(YukkuriEntity.class, new AABB(oldDen).inflate(96, 32, 96),
                y -> y.isAlive() && y.family().adult() && y.habitat().wildLiver() && y.status().identity().free());
        for (var other : nearby) {
            boolean sameOrNoGroup = other.settlement().group() == null
                    || group != null && group.id.equals(other.settlement().groupId());
            boolean atOldDen = oldDen.equals(other.habitat().address())
                    || includeDisplaced && other.habitat().displacedAtHome(other.habitat().shelter());
            if (!atOldDen) continue;
            boolean isKinOrMate = anchors.stream().anyMatch(anchor -> anchor != other && kinOrMate(families, anchor, other));
            if (EmptyNestBalance.isUnawareKinAtOldDen(aware.contains(other), true, sameOrNoGroup, isKinOrMate, true))
                return true;
        }
        return false;
    }

    @Nullable
    private static SettlementData.Group findWaitingEvictionGroup(ServerLevel level, BlockPos oldDen, YukkuriEntity leader) {
        var families = FamilyData.get(level);
        long now = level.getGameTime();
        for (var other : level.getEntitiesOfClass(YukkuriEntity.class, new AABB(oldDen).inflate(96, 32, 96),
                y -> y != leader && y.isAlive() && y.family().adult() && y.habitat().wildLiver() && y.habitat().address() == null)) {
            var group = other.settlement().group();
            if (group == null || !Migration.isSimple(group) || Migration.moving(group) || !oldDen.equals(group.center)) continue;
            long loss = other.habitat().lastDenLossAt();
            if (loss > 0L && loss >= group.commons.settledAt && now - loss < EmptyNestBalance.EVICTED_AVOID_TICKS
                    && kinOrMate(families, leader, other)) {
                return group;
            }
        }
        return null;
    }

    /**
     * Triggers household migration after losing a burrow (never migrates a FOREST settlement or BANDITS gang).
     * When the leader is still panicking or asleep (or a search is deferred), {@link #tick()} re-evaluates from
     * persisted loss memory once calm and awake; if an absent adult kin (grouped or ungrouped) still thinks
     * {@code oldDen} is home, wait nearby before moving off together.
     */
    static void evictedAndMigrate(BlockPos oldDen, List<YukkuriEntity> household) {
        YukkuriEntity leader = null;
        for (var member : household) {
            if (member.isAlive() && member.family().adult() && member.habitat().wildLiver()) {
                leader = member;
                break;
            }
        }
        if (leader == null || !(leader.level() instanceof ServerLevel level)) return;
        var existing = leader.settlement().group();
        if (existing != null && !Migration.isSimple(existing)) return;
        if (existing == null) {
            existing = findWaitingEvictionGroup(level, oldDen, leader);
            if (existing == null) {
                var data = SettlementData.get(level);
                var group = new SettlementData.Group(ModRandom.identity(leader.getRandom()), SettlementData.Kind.FAMILY, oldDen.immutable(), null);
                group.commons.settledAt = level.getGameTime();
                data.add(group);
                existing = group;
            }
            for (var member : household) {
                if (member.isAlive() && member.settlement().group() == null && member.status().identity().free())
                    member.settlement().join(existing);
            }
        }
        if (!Migration.isSimple(existing) || Migration.moving(existing)) return;
        if (hasUnawareAdultAtOldDen(level, existing, oldDen, household, false)) {
            GameplayLog.event(leader, "settlement", "eviction migration deferred reason=unaware_kin_at_old_den group={} old={}",
                    existing.id, oldDen.toShortString());
            return;
        }
        if (!leader.isPanicking() && !leader.life().isSleeping()) {
            Migration.start(leader, existing, true);
        }
    }

    /**
     * Moves a household together to a chosen burrow through wp-migrate-1227's moving state
     * (food/treasure packing, carrying young, slowest-member pacing). The scout walks back like any
     * other member to pack and carry young from {@code oldDen} instead of marking itself arrived early.
     */
    static void moveHouseholdToDen(BlockPos oldDen, BlockPos targetDen, List<YukkuriEntity> household, String cause) {
        YukkuriEntity leader = null;
        for (var member : household) {
            if (member.isAlive() && member.family().adult() && member.habitat().wildLiver()) {
                leader = member;
                break;
            }
        }
        if (leader == null || !(leader.level() instanceof ServerLevel level)) return;
        var existing = leader.settlement().group();
        if (existing != null && !Migration.isSimple(existing)) return;
        long now = level.getGameTime();
        var data = SettlementData.get(level);
        if (existing == null) {
            existing = new SettlementData.Group(ModRandom.identity(leader.getRandom()), SettlementData.Kind.FAMILY, oldDen.immutable(), null);
            existing.commons.settledAt = now;
            data.add(existing);
        }
        if (Migration.moving(existing)) return;
        existing.center = oldDen.immutable();
        existing.migrateTo = targetDen.immutable();
        existing.migrateSince = now;
        existing.migrateMarchAt = 0;
        existing.migrateVanguard = null;
        existing.migrateArrivedAt = 0;
        existing.migrateFirstSite = targetDen.immutable();
        existing.migrateRegroupAt = null;
        existing.migrateLeg = Migration.Leg.DIRECT;
        existing.migrateLegAt = now;
        existing.migrateParty.clear();
        existing.commons.migrateCause = cause;
        for (var member : household) {
            if (!member.isAlive() || !member.status().identity().free()) continue;
            if (member.settlement().group() == null) member.settlement().join(existing);
            if (existing.id.equals(member.settlement().groupId())) {
                existing.migrateParty.add(member.getUUID());
                if (member.settlement().origin == null || targetDen.equals(member.settlement().origin.pos())) {
                    member.settlement().origin = GlobalPos.of(level.dimension(), oldDen.immutable());
                }
                if (member == leader || Senses.sees(member, leader)
                        || Senses.hears(member, leader.getEyePosition(), leader.blockPosition(), Cue.FAMILY_CALL)) {
                    member.settlement().hearMove();
                }
            }
        }
        data.setDirty();
        GameplayLog.event(leader, "settlement", "household moving to den group={} old={} target={} members={} cause={}",
                existing.id, oldDen.toShortString(), targetDen.toShortString(), existing.migrateParty.size(), cause);
    }

    private void clearSoloExperience() {
        soloEmptyTrips = soloHungryDays = soloBareGround = soloLeakingDays = soloColdDays = soloColdTrips = 0f;
        soloColdPos = null;
        soloPeakStore = 0;
        soloPeakDecayAt = soloLastFedAt = 0L;
        soloGoodSite = null;
    }

    private void patrol(SettlementData.Group group) {
        // Patrol every other sample, staggered by identity, to keep the area queries cheap.
        if (((entity.tickCount / 100) + (entity.getUUID().hashCode() & 1)) % 2 == 0) CommunityRules.patrol(entity, group);
    }

    /** Expulsion by the community rules: no longer a member (the family ledger and kinship stay). */
    public void exile() {
        var before = entity.status().identity();
        leaveRecordedGroup(null);
        stop();
        duties.cancelAssignment();
        groupId = null;
        origin = null;
        arrivedFor = -1;
        arrivalHomeSearch = null;
        migrationDeparture = null;
        pendingNatural = false;
        LoadedGroupMembers.changed(entity);
        YukkuriStatus.identityChanged(entity, before, "settlement_departure");
    }
    private boolean leaveRecordedGroup(SettlementData.Group replacement) {
        var homeLevel = membershipLevel();
        if (homeLevel == null) return false;
        var data = SettlementData.get(homeLevel);
        var previous = data.group(groupId);
        if (previous == null || previous == replacement) return false;
        data.leave(previous, entity.getUUID(), homeLevel.getGameTime());
        return true;
    }

    /** Winter: the first fair daytime after snowfall; spring: each morning. Either opens a short gathering at the centre. */
    static void seasonal(ServerLevel level, SettlementData.Group group) {
        if (!Seasons.enabled()) return;
        var season = SettlementSeasons.of(level, group);
        long time = level.getDayTime() % 24000, now = level.getGameTime();
        if (season == Season.WINTER) {
            if (level.isRaining()) group.snowing = true;
            else if (group.snowing && level.isDay()) {
                group.snowing = false;
                group.gatherUntil = now + YukkuriConfig.ASSEMBLY_TICKS.get();
            }
        } else if (season == Season.SPRING && time < 1500 && group.gatherDay != level.getDayTime() / 24000) {
            group.gatherDay = level.getDayTime() / 24000;
            group.gatherUntil = now + YukkuriConfig.ASSEMBLY_TICKS.get();
        }
    }

    // ==== the settlement walk as a chooser executor: the clock looks (pure), offers read, begin commits

    /** What this member would do about its settlement now: the intent, where, and until when the look stays fresh. */
    private record Plan(String intent, BlockPos destination, long until) {
        /** Done in place on the first step: greet, hear out, pack. */
        boolean act() { return intent.equals("hello") || intent.equals("discuss") || intent.equals("pack") || intent.equals("pack_treasure"); }
        /** Following the community's move: this walk has no 48-block return leash. */
        boolean march() { return intent.equals("march") || intent.equals("regroup"); }
        double reach() { return march() ? 8 : 1.5; }
        boolean same(Plan other) { return other != null && intent.equals(other.intent) && Objects.equals(destination, other.destination); }
    }
    private static final int LOOK_TICKS = 80;
    private static final double MIGRATION_WANT = 72, RETURN_WANT = 50;
    /** What the clock last saw it could do, and the one thing it is doing now. */
    private Plan plan, running;
    private boolean stepFailed;
    private boolean marching() { return running != null && running.march(); }
    /** Attending a selected local succession meeting. */
    private boolean meeting() { return running != null && running.intent.equals("meeting"); }

    /** Why the settlement walk is off for this body now, or null; reads only. */
    private String blockedReason() {
        return entity.independence().householdOuting() ? "independence"
                : entity.wintering().active() ? "wintering" : society.role() == SettlementData.Role.OUTCAST ? "outcast"
                : entity.isPanicking() ? "panic" : entity.isCommandPlaying() ? "command"
                : urgentBlocks() ? "urgent_need" : entity.life().mealTicks() > 0 ? "meal"
                : entity.life().isSleeping() ? "sleep" : entity.isInWaterOrBubble() ? "water" : null;
    }

    private boolean standing() {
        return !entity.mind().nonYukkuri() && canMoveWithFamily(group())
                && !(staysInFamilyNest() && !Migration.underway(entity)) && !ParentCarry.awaitsCarrier(entity);
    }

    /** The band is off to a new camp: each member looks at once, so that they set out together. */
    void hearMove() {
        wait = 0;
        look();
    }

    /** The passive clock's look (YukkuriLife.tick), paced: records what this member could do, commits nothing. */
    private void look() {
        if (active() || wait > 0) return;
        wait = LOOK_TICKS;
        plan = null;
        if (!standing()) return;
        var group = group();
        String blocked = blockedReason();
        if (blocked != null) {
            // Observe existing group/address state only; do not rerun migration eligibility or caregiver selection for logging.
            if (group != null && (Migration.moving(group)
                    || origin != null && (!origin.pos().equals(group.center) || migrationDeparture != null)))
                GameplayLog.limited(entity, "settlement", "migration.blocked." + blocked, 1200,
                        "settlement goal refused in migration context reason={} group={} origin={} destination={} marching={} nutrition={} energy={} dryness={} bladder={} carried={}",
                        blocked, groupId, origin, group.migrateTo == null ? group.center : group.migrateTo,
                        marching(), entity.life().nutrition(), entity.life().energy(), entity.life().dryness(),
                        entity.life().bowel(), entity.habitat().carrying().getCount());
            return;
        }
        clearCompletedDeparture(group);
        if (group != null && Migration.moving(group)) {
            wait = 20;
            skipPacking(group);
        }
        plan = compute(level().getGameTime());
    }

    /** A grown-up with nothing to carry (or a mouth kept for its child) is ready to leave once back beside dependents. */
    private void skipPacking(SettlementData.Group group) {
        if (Migration.phase(group, level().getGameTime()) != Migration.Phase.PREPARE || packedFor == group.migrateSince
                || !entity.family().adult() || !Migration.joins(entity, group)) return;
        if (ParentCarry.reservesMouth(entity)) {
            if (entity.distanceToSqr(Vec3.atCenterOf(group.center)) > 6 * 6 && hasDependentAt(group)) return;
            packedFor = group.migrateSince;
            GameplayLog.event(entity, "settlement", "packing skipped group={} migration={} reason=mouth_reserved_for_child", groupId, group.migrateSince);
            return;
        }
        var pile = packPile();
        var mouth = entity.component(YukkuriComponents.MOUTH);
        if (pile != null && pile.food() > 0 && mouth.freeForExternalWork()) return;
        if (mouth.freeForExternalWork() && packTreasure(group) != null) return;
        if (entity.distanceToSqr(Vec3.atCenterOf(group.center)) > 6 * 6 && hasDependentAt(group)) return;
        if (pile == null || pile.food() == 0 || !entity.habitat().carrying().isEmpty()) {
            packedFor = group.migrateSince;
            GameplayLog.event(entity, "settlement", "packing skipped group={} migration={} reason={} carried={} stock={}",
                    groupId, group.migrateSince, pile == null ? "no_store" : pile.food() == 0 ? "empty_store" : "already_carrying",
                    entity.habitat().carrying().getCount(), pile == null ? 0 : pile.food());
        }
    }

    private ForagePileBlockEntity packPile() {
        var group = group();
        if (Migration.moving(group) && Migration.isSimple(group) && level().hasChunkAt(group.center)
                && ShelterBlock.shelter(level(), group.center) instanceof ShelterBlockEntity oldHome
                && oldHome.pile() != null) {
            return oldHome.pile();
        }
        var home = entity.habitat().shelter();
        return home == null ? null : home.pile();
    }

    private PlacedTreasureEntity packTreasure(SettlementData.Group group) {
        if (group == null || !Migration.isSimple(group) || !level().hasChunkAt(group.center)) return null;
        if (!(ShelterBlock.shelter(level(), group.center) instanceof ShelterBlockEntity oldHome)) return null;
        var displays = level().getEntitiesOfClass(PlacedTreasureEntity.class, oldHome.interior().inflate(1),
                t -> t.isAlive() && !t.item().isEmpty() && t.owner() != null
                        && (t.owner().equals(entity.getUUID())
                                || group.role(t.owner()) == SettlementData.Role.MEMBER
                                || group.role(t.owner()) == SettlementData.Role.LEADER));
        displays.sort(Comparator.comparingInt((PlacedTreasureEntity t) -> t.owner().equals(entity.getUUID()) ? 0 : 1)
                .thenComparingDouble(entity::distanceToSqr));
        return displays.isEmpty() ? null : displays.getFirst();
    }

    private boolean hasDependentAt(SettlementData.Group group) {
        if (group == null || !Migration.isSimple(group) || !entity.family().adult()) return false;
        var area = new net.minecraft.world.phys.AABB(group.center).inflate(10, 4, 10);
        return !LoadedGroupMembers.query(level(), group.id, area,
                e -> e != entity && e.isAlive() && e.childhood().shouldStayWithParents()
                        && entity.family().careParentOf(e) && !e.isPassenger()).isEmpty();
    }

    /** Pure: this member's want right now, by the same order the old walk tried them. */
    private Plan compute(long now) {
        var meeting = LeaderSuccession.meetingTarget(entity);
        if (meeting != null) return plan("meeting", meeting, now);
        var group = group();
        if (Migration.moving(group) && (!SettlementSeasons.confined(entity)
                || !Sky.open(level(), entity.blockPosition()).wet() && !Migration.nightPause(level(), group)
                || MigrationBalance.nightUrgentCause(group.commons.migrateCause, group.commons.migrateReason)))
            return migrationPlan(group, now);
        if (group == null || !level().hasChunkAt(group.center)) return null;
        double distance = entity.distanceToSqr(Vec3.atBottomCenterOf(group.center));
        if (group.kind == SettlementData.Kind.BANDITS) {
            return level().isRaining() || level().isNight() || distance <= 12 * 12 || distance > 48 * 48
                    ? null : plan("camp", group.center, now);
        }
        if (straggler(group) && !SettlementSeasons.confined(entity)) return regroupPlan(group, distance, now);
        // Transporting a member never causes cross-world or long-distance forced navigation.
        if (distance > 48 * 48 || SettlementSeasons.confined(entity)) return null;
        if (SettlementSeasons.assembling(level(), group)) {
            if (entity.life().temperature().urgentWarmthTier()) return null;
            if (distance <= 6 * 6) return greeted != group.gatherUntil ? plan("hello", null, now) : null;
            return plan("assemble", group.center, now);
        }
        UUID leaderId = SettlementData.get(level()).activeLeader(group);
        int radius = group.kind == SettlementData.Kind.FAMILY ? FAMILY_HOME_RANGE : COLONY_HOME_RANGE;
        if (SettlementSeasons.is(entity, Season.WINTER)) radius /= 2;
        boolean gathering = SettlementSociety.accepted(entity) && level().getDayTime() % 24000 >= 11000 && level().getDayTime() % 24000 < 12500;
        if (distance <= radius * radius && !(gathering && leaderId != null)) return null;
        BlockPos destination = entity.life().homeStand();
        if (destination == null) {
            var raw = entity.habitat().shelter();
            if (raw != null && entity.habitat().displacedAtHome(raw))
                destination = DenBarrier.sealed(raw) ? raw.entrance() : raw.getBlockPos();
        }
        // On a planned site the evening gathering is at the speaker's stump on the plaza, leader included.
        boolean plaza = gathering && leaderId != null && SiteLife.of(level(), group) != null;
        if (plaza) destination = group.center;
        else if (gathering && leaderId != null && !leaderId.equals(entity.getUUID())) {
            var leader = level().getEntity(leaderId);
            if (!(leader instanceof YukkuriEntity y) || !y.isAlive() || y.isPanicking() || !entity.life().canRecognize(y)
                    || !entity.hasLineOfSight(y) || !SettlementSociety.sameGroup(entity, y)) return null;
            destination = y.blockPosition();
        }
        if (destination == null || entity.distanceToSqr(Vec3.atBottomCenterOf(destination)) < 4) return null;
        return plan("home", destination, now);
    }

    private static Plan plan(String intent, BlockPos destination, long now) {
        return new Plan(intent, destination == null ? null : destination.immutable(), now + LOOK_TICKS);
    }

    private boolean groupMovedSinceOrigin(SettlementData.Group group) {
        return group != null && origin != null && origin.dimension().equals(entity.level().dimension())
                && !origin.pos().equals(group.center) && (Migration.isSimple(group) || group.commons.settledAt > 0L);
    }

    private double regroupWant(BlockPos destination, double base) {
        if (destination == null) return 0.0;
        var fix = entity.danger().threatFix();
        if (fix == null || !fix.perceived() && fix.distanceSqr(entity) > 576.0) return base;
        if (fix.predator() ? entity.myon().brave()
                : !(fix.human() && entity.danger().isHostile(fix.id()) || entity.danger().hasHarm(fix.id()))) return base;
        double destX = destination.getX() + 0.5, destZ = destination.getZ() + 0.5;
        double bodyDist = fix.distance(entity);
        double destDist = Math.hypot(fix.at().x - destX, fix.at().z - destZ);
        boolean onWay = FlightCourse.passesNearThreat(entity.getX(), entity.getZ(), destX, destZ, fix.at().x, fix.at().z, 10.0);
        return MigrationBalance.regroupWant(base, true, fix.perceived(), onWay, bodyDist, destDist,
                fix.predator(), entity.life().personality().fear(fix.id()));
    }

    private Plan regroupPlan(SettlementData.Group group, double distance, long now) {
        if (distance <= 8 * 8) return null; // tick() records ground arrival.
        if (distance > 96 * 96 && !returnEligible() && !groupMovedSinceOrigin(group) || !setsOut()) return null;
        if (regroupWant(group.center, Migration.underway(entity) ? MIGRATION_WANT : RETURN_WANT) <= 0.0) return null;
        return plan("regroup", group.center, now);
    }

    /** A family moves together: a parent first takes along the young that has to be carried, then walks on. */
    private boolean setsOut() { return march.possible() && !entity.family().youngToTakeAlong(); }

    /**
     * Migration: everyone gathers at the old centre to hear the leader, packs a mouthful from its own store, then the
     * leader walks ahead, adult members follow, and arrivals give up the old burrow.
     */
    private Plan migrationPlan(SettlementData.Group group, long now) {
        BlockPos site = group.migrateTo;
        if ((!Migration.joins(entity, group) && !canCatchUpOnFoot()) || !level().hasChunkAt(site)) return null;
        var phase = Migration.phase(group, now);
        if (phase == Migration.Phase.DISCUSS) {
            if (!level().hasChunkAt(group.center)) return null;
            double d = entity.distanceToSqr(Vec3.atBottomCenterOf(group.center));
            if (d <= 6 * 6) return discussedFor != group.migrateSince ? plan("discuss", null, now) : null;
            return d > 48 * 48 ? null : plan("discuss_walk", group.center, now);
        }
        if (phase == Migration.Phase.PREPARE) {
            // Adults pack food or treasures; walking juveniles with free mouths may carry a treasure too.
            if (packedFor == group.migrateSince) return null;
            boolean reservesMouth = ParentCarry.reservesMouth(entity);
            var mouth = entity.component(YukkuriComponents.MOUTH);
            var pile = packPile();
            var packHome = Migration.isSimple(group) && level().hasChunkAt(group.center)
                    && ShelterBlock.shelter(level(), group.center) instanceof ShelterBlockEntity oldHome
                    ? oldHome : entity.habitat().shelter();
            if (entity.family().adult() && !reservesMouth && pile != null && pile.food() > 0 && mouth.freeForExternalWork()) {
                if (entity.distanceToSqr(Vec3.atCenterOf(pile.getBlockPos())) <= 3.5 * 3.5
                        || packHome != null && packHome.holds(entity) && entity.distanceToSqr(Vec3.atCenterOf(pile.getBlockPos())) <= 6 * 6)
                    return plan("pack", null, now);
                return plan("pack_walk", pile.standCell(), now);
            }
            if (!reservesMouth && mouth.freeForExternalWork() && packTreasure(group) instanceof PlacedTreasureEntity treasure) {
                if (entity.distanceToSqr(treasure.position()) <= 2.5 * 2.5
                        || packHome != null && packHome.holds(entity) && entity.distanceToSqr(treasure.position()) <= 5 * 5)
                    return plan("pack_treasure", treasure.blockPosition(), now);
                return plan("pack_walk", treasure.blockPosition(), now);
            }
            if (entity.family().adult() && entity.distanceToSqr(Vec3.atCenterOf(group.center)) > 6 * 6 && hasDependentAt(group)) {
                return plan("pack_walk", group.center, now);
            }
            return null;
        }
        var destination = marchTarget(group);
        if (destination == null) return null;
        double distance = entity.distanceToSqr(Vec3.atBottomCenterOf(destination));
        // A resident already assigned to this destination may walk to its new home outside the plaza radius.
        if (!needsMarch(group) && site.equals(destination)) return null;
        if (distance <= 8 * 8) return null;
        // The vanguard leaves first; the rest follow after a short head start. Nobody waits for the leader: a frail leader
        // trails behind as an ordinary straggler instead of holding the whole column.
        if (Migration.nightPause(level(), group)) return null;
        var scout = Migration.vanguard(level(), group);
        if (scout != null && scout != entity
                && now < Migration.marchAt(group) + Migration.vanguardHeadStart(group)
                && entity.distanceToSqr(Vec3.atBottomCenterOf(group.center)) <= 14 * 14) return null;
        return setsOut() ? plan("march", destination, now) : null;
    }

    public List<Desire> offers() {
        if (running != null) return canContinue() ? List.of(offer(running)) : List.of();
        if (plan == null || level().getGameTime() >= plan.until || !standing() || blockedReason() != null) return List.of();
        var desire = offer(plan);
        return desire.desire() <= 0.0 ? List.of() : List.of(desire);
    }

    private Desire offer(Plan p) {
        boolean migration = p.intent.equals("meeting") || Migration.underway(entity) && !p.intent.equals("home");
        double want = migration ? MIGRATION_WANT : RETURN_WANT;
        if (p.intent.equals("regroup")) want = regroupWant(p.destination, want);
        return Desire.offer("settlement", p.intent, p.destination, want, 0, Tier.ORDINARY,
                () -> List.of(p.intent, String.valueOf(p.destination), entity.blockPosition()), () -> p.intent + "@" + p.destination);
    }

    public Commitment commitment() { return running == null ? Commitment.NONE : Commitment.SOFT; }

    /** Commits the look: the one place the walk's path search and its acts happen. False leaves the look consumed. */
    public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var seen = plan;
        plan = null;
        long now = level().getGameTime();
        if (seen == null || !standing() || blockedReason() != null || !seen.same(compute(now))) { wait = 20; return false; }
        var group = group();
        switch (seen.intent) {
            case "hello" -> {
                greeted = group.gatherUntil;
                Performances.play(entity, "joy.settlement_hello", Facts.of("settlement_hello"));
            }
            case "discuss" -> {
                discussedFor = group.migrateSince;
                Migration.discuss(entity, group);
            }
            case "pack" -> {
                int packed = entity.habitat().packForMove(packPile(), Math.min(Rations.FETCH_MAX, MouthOccupancy.capacity(entity)));
                if (packed > 0) {
                    packedFor = group.migrateSince;
                    Performances.play(entity, "sad.migrate_pack", Facts.of("migrate_pack"));
                    StatusEvents.note(entity, "migrate packed " + packed);
                } else if (ParentCarry.reservesMouth(entity) || packTreasure(group) == null) {
                    packedFor = group.migrateSince;
                }
            }
            case "pack_treasure" -> {
                var mouth = entity.component(YukkuriComponents.MOUTH);
                var treasure = packTreasure(group);
                if (treasure != null && !ParentCarry.reservesMouth(entity) && mouth.freeForExternalWork()
                        && entity.distanceToSqr(treasure.position()) <= 5 * 5) {
                    var prevOwner = treasure.owner();
                    var stack = treasure.withdraw();
                    mouth.set(MouthOccupancy.Purpose.FIND, stack);
                    packedFor = group.migrateSince;
                    GameplayLog.event(entity, "settlement", "treasure packed group={} item={} owner={}", groupId, stack.getItem(), prevOwner);
                } else {
                    wait = 20;
                    return false;
                }
            }
            case "march", "regroup" -> {
                if (!march.begin(group, seen.destination)) { wait = 20; return false; }
                if (seen.intent.equals("march")) migrationDeparture = GlobalPos.of(entity.level().dimension(), group.center);
                GameplayLog.limited(entity, "settlement", seen.intent, 1200,
                        "{} route accepted group={} origin={} destination={} nutrition={} carried={}",
                        seen.intent, groupId, origin, seen.destination, entity.life().nutrition(), entity.habitat().carrying().getCount());
            }
            case "meeting" -> { }
            default -> {
                var stand = Vec3.atBottomCenterOf(seen.destination);
                if (!travel.admits(entity, stand)) {
                    if (seen.intent.equals("pack_walk")) packedFor = group.migrateSince;
                    wait = 20;
                    return false;
                }
                if (seen.intent.equals("camp")) GameplayLog.event(entity, "settlement", "band follows camp to={}", seen.destination.toShortString());
            }
        }
        startedAt = now;
        running = seen;
        stepFailed = false;
        return true;
    }

    /**
     * Plain tiredness does not stop a migrant that is still walking: it keeps going, and its life goals rest it where it stands when
     * it can (a quiet place, at energy 10) or it drops at 0 and resumes the march on waking. Hunger, a full bladder, wetness, water
     * and fire still stop it. A tired member that merely stood by had no goal at all: the march refused it for need and nothing
     * rested it.
     */
    private boolean tiredOnlyUrgent() {
        var life = entity.life();
        return life.energy() < 25 && life.energy() > 0 && life.nutrition() >= 30
                && life.toiletPressure() < 90
                && !entity.isInWaterOrBubble() && !entity.isOnFire() && life.wetness() <= 40;
    }

    private boolean marchableUrgent() {
        var life = entity.life();
        return life.energy() > 0 && life.toiletPressure() < 90
                && !entity.family().stemFoodUrgent()
                && !entity.isInWaterOrBubble() && !entity.isOnFire() && life.wetness() <= 40;
    }

    private boolean urgentBlocks() {
        return entity.life().hasUrgentNeed() && !(Migration.underway(entity) && marchableUrgent());
    }

    /** The centre moved after this member last settled: it still has to follow. */
    boolean straggler(SettlementData.Group group) {
        return group != null && group.kind != SettlementData.Kind.BANDITS && origin != null
                && (!settledAt(group.center) || departedFrom(group)) && Migration.joins(entity, group);
    }

    boolean settledAt(BlockPos center) { return origin != null && origin.pos().equals(center); }

    private boolean departedFrom(SettlementData.Group group) {
        return migrationDeparture != null && migrationDeparture.dimension().equals(entity.level().dimension()) && migrationDeparture.pos().equals(group.center);
    }

    /** The marker belongs only to a member that successfully started a march, and keeps the bounded long-distance return route. */
    private boolean returnEligible() {
        return migrationDeparture != null && migrationDeparture.dimension().equals(entity.level().dimension());
    }

    /** A completed move is evident from the new group centre; a failed one must keep the return permission until arrival. */
    private void clearCompletedDeparture(SettlementData.Group group) {
        if (migrationDeparture != null && group != null && !Migration.moving(group) && settledAt(group.center)
                && !migrationDeparture.pos().equals(group.center)) migrationDeparture = null;
    }

    private void arrive(SettlementData.Group group) {
        boolean moving = Migration.moving(group);
        var site = moving ? group.migrateTo : group.center;
        if (moving ? !Migration.onJourney(group, level().getGameTime()) || !site.equals(Migration.walkTarget(group))
                || reached(group) || !Migration.joins(entity, group) && !entity.childhood().shouldStayWithParents()
                : !straggler(group) && (!entity.childhood().shouldStayWithParents() || settledAt(site))) return;
        if (entity.isPassenger() || !entity.onGround() || entity.isInWaterOrBubble()
                || !standsOnNewGround() && !besideArrivedParent(group)) return;
        var previous = origin;
        if (!settledAt(site) && !site.equals(entity.habitat().address())) {
            entity.habitat().release();
            entity.life().releaseHome();
        }
        origin = GlobalPos.of(level().dimension(), site);
        if (moving) arrivedFor = group.migrateSince;
        else migrationDeparture = null;
        if (!entity.childhood().shouldStayWithParents()) {
            arrivalHomeSearch = site;
            arrivalHomeStarted = false;
            if (entity.life().homeStand() == null) {
                entity.habitat().seekHomeNow();
                entity.life().seekHomeNow();
            }
        }
        GameplayLog.event(entity, "settlement", "migration reached group={} origin={} destination={} dependent={}",
                groupId, previous, site, entity.childhood().shouldStayWithParents());
    }

    private boolean besideArrivedParent(SettlementData.Group group) {
        if (!entity.childhood().shouldStayWithParents()) return false;
        for (var id : new UUID[]{entity.family().mother(), entity.family().father()})
            if (id != null && level().getEntity(id) instanceof YukkuriEntity parent && parent.isAlive()
                    && group.id.equals(parent.settlement().groupId()) && parent.settlement().migrationLanded()) {
            if (entity.family().sharesHome(parent) && entity.family().atHome()) return true;
            if ((parent.settlement().standsOnNewGround() || parent.onGround() && parent.family().atHome())
                    && entity.family().withinFollowDistance(parent)) return true;
        }
        return false;
    }

    /** Whether this is on the ground its move leads to ({@link NewGround}), with the family's home there: its own, or its mate's while it
     *  has none. A young put down here is where the family was going. */
    public boolean onNewGround(Vec3 at) {
        var group = group();
        if (group == null) return false;
        var site = Migration.moving(group) ? group.migrateTo : group.center;
        var home = homeOn(site) instanceof BlockPos family ? family : site;
        return NewGround.holds(at.x, at.z, site.getX() + .5, site.getZ() + .5, home.getX() + .5, home.getZ() + .5);
    }

    private boolean standsOnNewGround() {
        return entity.onGround() && !entity.isInWaterOrBubble() && onNewGround(entity.position());
    }

    boolean allowsSharedHome(BlockPos pos) {
        var group = group();
        if (group == null) return true;
        boolean moving = Migration.moving(group);
        var site = moving ? group.migrateTo : (arrivalHomeSearch != null ? arrivalHomeSearch : group.center);
        return NewGround.allowsSharedHome(moving, arrivalHomeSearch != null,
                pos.getX() + .5, pos.getZ() + .5, site.getX() + .5, site.getZ() + .5);
    }

    private BlockPos homeOn(BlockPos site) {
        if (settledAt(site) && home() instanceof BlockPos own
                && NewGround.onDestination(own.getX() + .5, own.getZ() + .5, site.getX() + .5, site.getZ() + .5)) return own;
        var partner = entity.family().partner();
        if (partner != null && level().getEntity(partner) instanceof YukkuriEntity mate && mate.settlement().settledAt(site)) {
            var mateHome = mate.settlement().home();
            if (mateHome != null && NewGround.onDestination(mateHome.getX() + .5, mateHome.getZ() + .5, site.getX() + .5, site.getZ() + .5))
                return mateHome;
        }
        return null;
    }

    private BlockPos home() {
        var shelter = entity.habitat().shelter();
        return shelter == null ? entity.life().homeStand() : shelter.getBlockPos();
    }

    void homeSearchStarted() {
        if (arrivalHomeSearch == null || arrivalHomeStarted) return;
        arrivalHomeStarted = true;
        GameplayLog.event(entity, "settlement", "arrival home search started group={} destination={}", groupId, arrivalHomeSearch);
    }

    private void homeEstablished() {
        var home = home();
        var partnerId = entity.family().partner();
        if (partnerId == null || !(level().getEntity(partnerId) instanceof YukkuriEntity partner)
                || partner.settlement().arrivedFor != arrivedFor || partner.settlement().arrivalHomeSearch != null
                || !partner.settlement().settledAt(arrivalHomeSearch) || partner.life().homeStand() == null)
            GameplayLog.event(entity, "settlement", "migration family housed group={} destination={} home={} family={}",
                    groupId, arrivalHomeSearch, home, partnerId != null && partnerId.compareTo(entity.getUUID()) < 0 ? partnerId : entity.getUUID());
        arrivalHomeSearch = null;
    }

    /** A member was hurt or killed: predators feed the threat counter, every death the community's death record. */
    public void attackedBy(DamageSource source, boolean fatal) {
        Migration.attacked(entity, source, fatal);
        if (fatal) Migration.died(entity, source);
        CommunityRules.attacked(entity, source, fatal);
    }

    public boolean canContinue() {
        var group = group();
        if (entity.mind().nonYukkuri() || !canMoveWithFamily(group)) return false;
        if (running == null) return false;
        var target = running.destination;
        if (meeting()) return target.equals(LeaderSuccession.meetingTarget(entity));
        if (staysInFamilyNest() && !Migration.underway(entity)) return false;
        if (ParentCarry.awaitsCarrier(entity) || marching() && entity.family().youngToTakeAlong()) return false;
        if (!running.act() && group != null && group.kind == SettlementData.Kind.BANDITS && (!group.center.equals(target)
                || level().isRaining() || level().isNight() || entity.blockPosition().distSqr(target) <= 6 * 6)) return false;
        if (marching() && (group == null || Migration.nightPause(level(), group) || !(Migration.moving(group) ? target.equals(marchTarget(group)) && needsMarch(group)
                : straggler(group) && target.equals(group.center)))) return false;
        if (running.intent.equals("regroup") && regroupWant(target, Migration.underway(entity) ? MIGRATION_WANT : RETURN_WANT) <= 0.0)
            return false;
        boolean movingNow = group != null && Migration.moving(group);
        return !entity.independence().householdOuting() && !entity.wintering().active() && society.role() != SettlementData.Role.OUTCAST
                && !entity.isPanicking()
                && (!SettlementSeasons.confined(entity)
                        || movingNow && (!Sky.open(level(), entity.blockPosition()).wet() && !Migration.nightPause(level(), group)
                                || MigrationBalance.nightUrgentCause(group.commons.migrateCause, group.commons.migrateReason)))
                && !entity.isCommandPlaying()
                && !urgentBlocks() && entity.life().mealTicks() == 0
                && (running.act() || (marching() || entity.distanceToSqr(Vec3.atBottomCenterOf(target)) <= 48 * 48)
                && entity.distanceToSqr(Vec3.atBottomCenterOf(target)) > running.reach() * running.reach());
    }

    private boolean staysInFamilyNest() {
        return !entity.family().adult() && !entity.family().readyForOwnNest() && entity.life().homeStand() != null;
    }
    /** One step of committed work. An act ends at once; a march ends when its route is spent; a walk re-asks for its route. */
    public ExecutorGate.Step advance() {
        if (running.act()) return ExecutorGate.Step.DONE;
        if (marching()) {
            var group = group();
            if (group != null && !Migration.isVanguard(entity, group) && waitForSlowestFamily(group, running.destination))
                return ExecutorGate.Step.RUNNING;
            return march.advance(group);
        }
        var target = running.destination;
        var stand = Vec3.atBottomCenterOf(target);
        if (meeting() && entity.distanceToSqr(stand) <= 2.25) {
            travel.stop();
            entity.getNavigation().stop();
            return ExecutorGate.Step.RUNNING;
        }
        var result = travel.tick("settlement_walk", entity, stand, 1.0, () -> entity.distanceToSqr(stand) <= 2.25);
        if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) {
            stepFailed = true;
            GameplayLog.limited(entity, "settlement", "route_failed", 200, "route failed group={} destination={}", groupId, target);
            return ExecutorGate.Step.FAILED;
        }
        return ExecutorGate.Step.RUNNING;
    }


    /** A moving family walks together: wait and look back briefly when a walking companion lags 8..28 blocks farther behind. */
    private boolean waitForSlowestFamily(SettlementData.Group group, BlockPos destination) {
        if (group == null || destination == null) return false;
        double myDist = Math.sqrt(entity.distanceToSqr(Vec3.atBottomCenterOf(destination)));
        YukkuriEntity lagging = null;
        double worstGap = 0;
        var area = entity.getBoundingBox().inflate(32);
        for (var peer : LoadedGroupMembers.query(level(), group.id, area,
                e -> e != entity && e.isAlive() && !e.isPassenger() && !e.life().isSleeping()
                        && Migration.walks(e, group) && !e.settlement().reached(group))) {
            double peerDist = Math.sqrt(peer.distanceToSqr(Vec3.atBottomCenterOf(destination)));
            double gap = peerDist - myDist;
            if (gap > 8.0 && peer.distanceToSqr(entity) <= 28.0 * 28.0 && gap > worstGap) {
                worstGap = gap;
                lagging = peer;
            }
        }
        if (lagging == null) return false;
        entity.getNavigation().stop();
        SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), lagging.position()));
        long now = level().getGameTime();
        if (now - lastWaitLook >= 400) {
            lastWaitLook = now;
            Performances.play(entity, "sad.migrate_wait_family", Facts.of("wait_family_regroup"));
        }
        return true;
    }

    public void stop() {
        boolean marched = marching();
        boolean packReady = !stepFailed && running != null && (running.act() && (running.intent.equals("pack") || running.intent.equals("pack_treasure"))
                || running.intent.equals("pack_walk") && entity.distanceToSqr(Vec3.atBottomCenterOf(running.destination)) <= 3.5 * 3.5);
        if (marched) GameplayLog.limited(entity, "settlement", "march.stop", 1200,
                "march stopped group={} target={} origin={} elapsed={} distanceSqr={} nutrition={} energy={} panic={} mealTicks={}", () -> new Object[]{
                    groupId, running.destination, origin, level().getGameTime() - startedAt, entity.distanceToSqr(Vec3.atBottomCenterOf(running.destination)),
                    entity.life().nutrition(), entity.life().energy(), entity.isPanicking(), entity.life().mealTicks()});
        march.stop();
        travel.stop();
        running = null;
        stepFailed = false;
        startedAt = 0;
        wait = packReady ? 0 : marched ? 20 : 100;
        entity.getNavigation().stop();
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        if (groupId != null) tag.putUUID("Group", groupId);
        FamilyData.putPosition(tag, "Origin", origin);
        FamilyData.putPosition(tag, "MigrationDeparture", migrationDeparture);
        if (arrivedFor >= 0) tag.putLong("ArrivedFor", arrivedFor);
        if (lastFreedAt >= 0) tag.putLong("LastFreedAt", lastFreedAt);
        tag.putBoolean("PendingNatural", pendingNatural);
        tag.put("Duties", duties.save());
        entity.moldExile().save(tag);
        if (soloEmptyTrips > 0f || soloHungryDays > 0f || soloBareGround > 0f || soloLeakingDays > 0f
                || soloColdDays > 0f || soloColdTrips > 0f
                || soloPeakStore > 0 || soloGoodSite != null || soloLastFedAt > 0L) {
            var exp = new CompoundTag();
            if (soloEmptyTrips > 0f) exp.putFloat("EmptyTrips", soloEmptyTrips);
            if (soloHungryDays > 0f) exp.putFloat("HungryDays", soloHungryDays);
            if (soloBareGround > 0f) exp.putFloat("BareGround", soloBareGround);
            if (soloLeakingDays > 0f) exp.putFloat("LeakingDays", soloLeakingDays);
            if (soloColdDays > 0f) exp.putFloat("ColdDays", soloColdDays);
            if (soloColdTrips > 0f) exp.putFloat("ColdTrips", soloColdTrips);
            if (soloPeakStore > 0) exp.putInt("PeakStore", soloPeakStore);
            if (soloLastFedAt > 0L) exp.putLong("LastFedAt", soloLastFedAt);
            if (soloGoodSite != null) exp.putLong("GoodSite", soloGoodSite.asLong());
            tag.put("SoloExp", exp);
        }
        return tag;
    }

    public void load(CompoundTag tag) {
        groupId = tag.hasUUID("Group") ? tag.getUUID("Group") : null;
        origin = FamilyData.position(tag, "Origin");
        arrivedFor = tag.contains("ArrivedFor") ? tag.getLong("ArrivedFor") : -1;
        lastFreedAt = tag.contains("LastFreedAt") ? tag.getLong("LastFreedAt") : -1;
        arrivalHomeSearch = null;
        if (origin == null) groupId = null;
        migrationDeparture = FamilyData.position(tag, "MigrationDeparture");
        pendingNatural = tag.getBoolean("PendingNatural") && groupId == null;
        running = null;
        wait = 0;
        startedAt = 0;
        var exp = tag.getCompound("SoloExp");
        soloEmptyTrips = Math.max(0f, exp.getFloat("EmptyTrips"));
        soloHungryDays = Math.max(0f, exp.getFloat("HungryDays"));
        soloBareGround = Math.clamp(exp.getFloat("BareGround"), 0f, 1f);
        soloLeakingDays = Math.max(0f, exp.getFloat("LeakingDays"));
        soloColdDays = Math.max(0f, exp.getFloat("ColdDays"));
        soloColdTrips = Math.max(0f, exp.getFloat("ColdTrips"));
        soloColdPos = null;
        soloPeakStore = Math.max(0, exp.getInt("PeakStore"));
        soloLastFedAt = Math.max(0L, exp.getLong("LastFedAt"));
        soloGoodSite = exp.contains("GoodSite") ? BlockPos.of(exp.getLong("GoodSite")) : null;
        soloLastSample = soloReviewAt = soloPeakDecayAt = 0L;
        duties.load(tag.getCompound("Duties"));
        entity.moldExile().load(tag);
        LoadedGroupMembers.changed(entity);
    }

    /** Recovers a loaded member when the still-active MARCH is abandoned before it can reload. */
    void recoverDepartureForAbandon(SettlementData.Group group) {
        if (migrationDeparture != null || origin == null || !origin.pos().equals(group.center) || !Migration.joins(entity, group)
                || entity.distanceToSqr(Vec3.atBottomCenterOf(group.center)) <= 48 * 48) return;
        migrationDeparture = origin;
    }
}
