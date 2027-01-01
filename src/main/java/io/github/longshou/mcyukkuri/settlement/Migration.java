package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.random.ModRandom;
import io.github.longshou.mcyukkuri.social.FarewellBalance;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;

import java.util.Map;
import java.util.WeakHashMap;
import io.github.longshou.mcyukkuri.world.SearchBudget.Result;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.ThermalComfort;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.rare.RareForms;
import io.github.longshou.mcyukkuri.season.Season;
import io.github.longshou.mcyukkuri.season.SeasonClimate;
import io.github.longshou.mcyukkuri.season.Seasons;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.family.FamilyLife;

/**
 * Group-owned migration after member deaths, sustained cold or foraging failure.
 *
 * <p>Every size of household (lone ones, strays, families, unled bands and led villages) shares one weighing
 * ({@link MigrationBalance#evaluate}): lived push (empty trips, hunger/famine checks, dwindling stores, bare ground,
 * lived cold days/turnbacks/frostbite, home danger, member deaths, leaking/destroyed/lost dens, worn-out hunts,
 * crowding) against real hold (stored food days, a warm stocked den in cold weather, a winter that will really pass,
 * newborns/eggs, sick share, attachment/tenure). Clever and bold decision-makers leave earlier; attached and timid
 * stay later. Permanent cold biomes do not earn a free winter hold, and neither settlements nor weak bodies are
 * flatly blocked from trying to leave. Non-urgent departures wait for daylight.
 *
 * <p>Led villages keep the council ({@value #DISCUSS_TICKS} ticks) and vanguard head start ({@value #VANGUARD_HEAD_START}
 * ticks); families and unled bands look back, pack real rations (at most {@value #FAMILY_PREPARE_TICKS} ticks), call
 * out, pause at night unless fleeing deaths/predators, wait for lagging companions and settle opportunistically on the
 * road. When no viable site is known or found within the survey, travellers head out along the escape/non-cold bearing
 * and look as they go instead of sitting at home.
 *
 * <p>Lecture and wiki basis: TM03/TM04 (a community takes a red-eyed visitor for a predator's omen and, on Patchouli's
 * judgement, leaves its nest); komicolle 40720 No.11518794 (without rules they use up the stores). The causes, weights
 * and phases are project design.
 */
public final class Migration {
    static final int SIGHT_REPEAT = 2400;
    private static final int SIGHT_RANGE = 12, OMEN_REPEAT = 12000, ATTACK_REPEAT = 200, ARRIVE_RANGE = 8; // [original] pacing
    /** The leader reviews the pressure once a minute (families review every 20 seconds); a failed site search waits two minutes. */
    private static final int REVIEW_TICKS = 1200, FAMILY_REVIEW_TICKS = 400, NO_SITE_TICKS = 2400;
    static final float REAL_PORTIONS_PER_MOUTH_DAY = 6f;
    static final int DISCUSS_TICKS = 600, PREPARE_TICKS = 600, FAMILY_PREPARE_TICKS = 400, SETTLE_TICKS = 48000;
    /** The others leave the old centre this long after the march begins, so the scout is really ahead. */
    static final int VANGUARD_HEAD_START = 160;
    static final long DEATH_WINDOW = 72000;

    private static final int REGROUP_TICKS = 600;
    enum Phase { NONE, DISCUSS, PREPARE, MARCH, REGROUP, PICK_SITE }
    enum Leg { DIRECT, REGROUP, DETOUR, PICK_SITE, REPLACEMENT, PICK_NEARBY, NEARBY }
    private record LoggedPhase(long startedAt, Phase phase) {}
    private static final Map<SettlementData.Group, LoggedPhase> LOGGED_PHASES = new WeakHashMap<>();

    static boolean isSettlement(SettlementData.Group group) { return group != null && group.kind == SettlementData.Kind.FOREST; }
    static boolean isSimple(SettlementData.Group group) { return group != null && group.kind == SettlementData.Kind.FAMILY; }
    /** Led communities keep council, vanguard and leader-only authority; families and unled bands decide by bold/clever adult. */
    static boolean hasLeader(SettlementData.Group group) { return group != null && group.hasLeaderOffice; }
    static int discussTicks(SettlementData.Group group) { return hasLeader(group) ? DISCUSS_TICKS : 0; }
    static int prepareTicks(SettlementData.Group group) { return hasLeader(group) ? PREPARE_TICKS : FAMILY_PREPARE_TICKS; }
    static int vanguardHeadStart(SettlementData.Group group) { return hasLeader(group) ? VANGUARD_HEAD_START : 0; }
    private static int reviewInterval(SettlementData.Group group) { return hasLeader(group) ? REVIEW_TICKS : FAMILY_REVIEW_TICKS; }
    static double householdEndureTicks(List<YukkuriEntity> members) {
        double min = Double.POSITIVE_INFINITY;
        for (var m : members) {
            var mt = m.life().temperature();
            min = Math.min(min, Math.min(m.life().starveTicksLeft(), mt.weakestColdTicksLeft(mt.feltReading())));
        }
        return min;
    }
    static boolean nightPause(ServerLevel level, SettlementData.Group group) {
        if (!level.isNight()) return false;
        String cause = group.commons.migrateCause != null && !group.commons.migrateCause.isEmpty()
                ? group.commons.migrateCause : group.commons.migrateReason;
        if (MigrationBalance.nightUrgentCause(cause, "")) return false;
        long darkTicks = MigrationBalance.darknessTicks(Math.floorMod(level.getDayTime(), 24000L));
        return MigrationBalance.waitsForDaylight(cause, true, householdEndureTicks(members(level, group)), darkTicks, 50);
    }

    static boolean moving(SettlementData.Group group) { return group != null && group.migrateTo != null; }
    static Phase phase(SettlementData.Group group, long now) {
        if (!moving(group)) return searching(group) ? Phase.PICK_SITE : Phase.NONE;
        long t = now - group.migrateSince;
        if (t < discussTicks(group)) return Phase.DISCUSS;
        if (now < marchAt(group)) return Phase.PREPARE;
        return switch (group.migrateLeg) {
            case REGROUP -> Phase.REGROUP;
            case PICK_SITE, PICK_NEARBY -> Phase.PICK_SITE;
            default -> Phase.MARCH;
        };
    }

    static boolean onJourney(SettlementData.Group group, long now) {
        return moving(group) && now >= marchAt(group);
    }

    /** When the march begins: once every joiner has packed (or has nothing to pack), never later than the preparation limit. */
    static long marchAt(SettlementData.Group group) {
        long limit = group.migrateSince + discussTicks(group) + prepareTicks(group);
        return group.migrateMarchAt > 0 ? Math.min(limit, group.migrateMarchAt) : limit;
    }

    /** Called by the group's ticker: the march starts as soon as the discussion is over and every joining adult has packed or skipped. */
    private static void readyToMarch(SettlementData.Group group, List<YukkuriEntity> members, long now) {
        if (group.migrateMarchAt > 0 || now < group.migrateSince + discussTicks(group)) return;
        for (var m : members) if (joins(m, group) && m.family().adult() && !m.settlement().packedFor(group.migrateSince)) return;
        group.migrateMarchAt = now;
    }

    static BlockPos walkTarget(SettlementData.Group group) {
        return switch (group.migrateLeg) {
            case REGROUP -> group.migrateRegroupAt;
            case PICK_SITE, PICK_NEARBY -> null;
            default -> group.migrateTo;
        };
    }

    static List<YukkuriEntity> members(ServerLevel level, SettlementData.Group group) {
        var area = new AABB(group.center);
        if (moving(group)) area = area.minmax(new AABB(group.migrateTo));
        return LoadedGroupMembers.query(level, group.id, area.inflate(96), e -> e.isAlive()
                && (joins(e, group) || e.childhood().shouldStayWithParents()));
    }

    static boolean walks(YukkuriEntity entity, SettlementData.Group group) {
        return !entity.isPassenger() && (joins(entity, group) || !ParentCarry.needsCarry(entity));
    }

    static boolean readyToPlan(YukkuriEntity entity) {
        return ((YukkuriGroundNavigation)entity.getNavigation()).canPlanApproach();
    }

    /** The second leg asks for a different approach to the same ground. */
    static Set<BlockPos> approaches(YukkuriEntity entity, BlockPos site, boolean detour) {
        var stands = new LinkedHashSet<BlockPos>();
        if (!detour && entity.life().dryStand(site)) stands.add(site);
        int radius = detour ? 5 : 2;
        for (var direction : Direction.Plane.HORIZONTAL) for (int dy = -1; dy <= 1; dy++) {
            var pos = site.relative(direction, radius).above(dy);
            if (entity.life().dryStand(pos)) stands.add(pos);
        }
        return stands;
    }

    /** The red-eyed visitor of plan 4.2 (a red-eyed Myon seen by a member, see sight): an omen weighs like an attack on a member. */
    static void omen(ServerLevel level, SettlementData.Group group, BlockPos pos) {
        SettlementData.get(level).reportThreat(group, pos, level.getGameTime(), 2);
    }

    /** A member was hurt (weight 2) or killed (weight 3) by a predator: evidence for the threat counter. */
    static void attacked(YukkuriEntity victim, DamageSource source, boolean fatal) {
        if (!(victim.level() instanceof ServerLevel level) || !(source.getEntity() instanceof YukkuriEntity attacker)
                || !attacker.profile().dangerToYukkuri() || victim.profile().dangerToYukkuri()) return;
        var group = victim.settlement().group();
        if (group == null || group.kind == SettlementData.Kind.BANDITS) return;
        long now = level.getGameTime();
        if (!fatal && now - group.attackedAt < ATTACK_REPEAT) return;
        group.attackedAt = now;
        SettlementData.get(level).reportThreat(group, attacker.blockPosition(), now, fatal ? 3 : 2);
    }

    /** Records a kin leaf grave burial so the shared migration weighing pushes the household to leave this place of grief. */
    public static void recordBurial(ServerLevel level, YukkuriEntity leader, BlockPos gravePos, float bond) {
        if (leader == null || gravePos == null || !leader.status().identity().free()) return;
        var data = SettlementData.get(level);
        var group = leader.settlement().group();
        if (group == null) {
            var center = leader.habitat().address() != null ? leader.habitat().address() : gravePos;
            group = new SettlementData.Group(ModRandom.identity(leader.getRandom()), SettlementData.Kind.FAMILY, center, null);
            group.commons.settledAt = level.getGameTime();
            data.add(group);
            leader.settlement().join(group);
            for (var childId : FamilyData.get(level).children(leader.getUUID())) {
                if (level.getEntity(childId) instanceof YukkuriEntity child && child.isAlive()
                        && child.settlement().group() == null && child.childhood().shouldStayWithParents() && child.status().identity().free()) {
                    child.settlement().join(group);
                }
            }
            var partnerId = leader.family().partner();
            if (partnerId != null && level.getEntity(partnerId) instanceof YukkuriEntity partner && partner.isAlive()
                    && partner.settlement().group() == null && partner.status().identity().free()) {
                partner.settlement().join(group);
            }
        }
        if (group.kind == SettlementData.Kind.BANDITS) return;
        long now = level.getGameTime();
        float push = FarewellBalance.griefMigrationBonus(bond, leader.life().personality().attachment());
        group.commons.recordBurial(gravePos, now, push);
        group.commons.settledUntil = Math.min(group.commons.settledUntil, now);
        group.migrateRetry = Math.min(group.migrateRetry, now);
        data.setDirty();
        GameplayLog.world(level, "settlement", "burial grief recorded group={} grave={} leader={} push={}",
                group.id, gravePos.toShortString(), leader.getUUID(), String.format(Locale.ROOT, "%.2f", push));
    }

    /** Any member death (called once per death from YukkuriEntity.die): recorded with its cause; the leader reviews soon after. */
    static void died(YukkuriEntity victim, DamageSource source) {
        if (!(victim.level() instanceof ServerLevel level)) return;
        var group = victim.settlement().group();
        if (group == null || group.kind == SettlementData.Kind.BANDITS) return;
        if (victim.getUUID().equals(group.leader)) {
            CommonStore.remember(level, group);
            LeaderSuccession.died(victim, group);
        }
        String cause;
        if (source.getEntity() instanceof YukkuriEntity killer && killer.profile().dangerToYukkuri()) cause = "predator";
        else if (source.getEntity() instanceof YukkuriEntity killer && group.id.equals(killer.settlement().groupId())) cause = "kin";
        else if (source.getEntity() instanceof Player) cause = "player";
        else if (source.is(DamageTypes.STARVE)) cause = "starve";
        else if (source.is(DamageTypes.FREEZE)) cause = "freeze";
        else cause = "other";
        long now = level.getGameTime();
        group.commons.death(now, cause);
        if ("freeze".equals(cause)) group.commons.recordColdTrip(1.0f, victim.blockPosition());
        group.migrateRetry = Math.min(group.migrateRetry, now + 200);
        SettlementData.get(level).setDirty();
    }
    private static float deathWeight(String cause) {
        return switch (cause) { case "predator" -> 1.5f; case "starve", "freeze" -> 1.2f; case "kin" -> .5f; default -> 1f; };
    }

    static void observe(SettlementData data, YukkuriEntity caller, SettlementData.Group group, long now) {
        if (!caller.profile().dangerToYukkuri() && !caller.profile().houseBody()) sight(data, caller, group, now);
    }

    /** Called once per sampled group by its ticker; the caller supplies a real loaded participant. */
    static void advance(ServerLevel level, SettlementData data, YukkuriEntity caller, SettlementData.Group group, long now) {
        boolean led = hasLeader(group);
        boolean decider = led ? caller.getUUID().equals(group.leader) : joins(caller, group) && caller.family().adult();
        if (moving(group)) {
            var phase = phase(group, now);
            if (led && (phase == Phase.DISCUSS || phase == Phase.PREPARE || vanguard(level, group) == null)) refreshVanguard(level, group);
            boolean startedMarch = logPhase(level, group, phase, now);
            if (startedMarch && group.migrateTo != null) {
                var speaker = caller.family().adult() && joins(caller, group) ? caller
                        : members(level, group).stream().filter(m -> m.family().adult() && joins(m, group)).findFirst().orElse(caller);
                SurfaceApproach.face(speaker, SurfaceApproach.yaw(speaker.position(), Vec3.atBottomCenterOf(group.migrateTo)));
                Performances.play(speaker, "sad.migrate_set_out", Facts.of("migrate_set_out"));
            }
            if (phase == Phase.PREPARE) readyToMarch(group, members(level, group), now);
            if (!onJourney(group, now) || phase == Phase.PICK_SITE) return;
            var members = members(level, group);
            if (phase == Phase.REGROUP) {
                if (now - group.migrateLegAt >= REGROUP_TICKS || members.stream().filter(m -> walks(m, group))
                        .allMatch(m -> near(m, group.migrateRegroupAt))) setLeg(data, group, Leg.DETOUR, now, "alternate_approach");
                return;
            }
            if (nightPause(level, group)) {
                group.migrateLegAt = now;
                return;
            }
            var site = SiteLife.bySpot(data, group.migrateTo);
            if (!level.hasChunkAt(group.migrateTo) || site != null && !group.migrateTo.equals(group.center)
                    && (!group.id.equals(site.group) || !site.reservable())) {
                recover(level, data, group, caller, members, now, "destination_unavailable");
                return;
            }
            if (led) trackPioneer(level, group, phase, now);
            checkOpportunisticSettle(level, data, group, caller, members, now);
            if (arrived(level, members, group)) {
                if (continueScouting(level, data, group, caller, members, now)) return;
                complete(data, group, caller, now, Homes.migrationHouseholds(members, group));
                return;
            }
            if (expired(group, now)) recover(level, data, group, caller, members, now, "march_deadline");
            return;
        }
        sampleExperience(level, group, Rations.members(level, group), now);
        if (decider) review(caller, group, now, true);
    }

    /** Position to steer away from: highest remembered home danger among loaded members, else active sighting. */
    static BlockPos threatPos(SettlementData.Group group, List<YukkuriEntity> members) {
        float best = 0.05f;
        BlockPos bestPos = null;
        for (var m : members) {
            float d = m.danger().homeDanger();
            var pos = m.danger().homeDangerPos();
            if (d > best && pos != null) { best = d; bestPos = pos; }
        }
        if (bestPos != null) return bestPos;
        return group.threat > 0 ? group.threatPos : null;
    }

    /** While walking into unknown ground, travellers settle early once the place underfoot meets their relaxing standard. */
    private static void checkOpportunisticSettle(ServerLevel level, SettlementData data, SettlementData.Group group,
                                                 YukkuriEntity caller, List<YukkuriEntity> members, long now) {
        if (group.migrateLeg != Leg.DIRECT || SiteLife.bySpot(data, group.migrateTo) != null
                || "found_good_ground".equals(group.commons.migrateReason)
                || members.stream().anyMatch(m -> m.settlement().reached(group))) return;
        for (var known : group.commons.goodSites) if (known.closerThan(group.migrateTo, 16)) return;
        var here = caller.blockPosition();
        double walked = Math.sqrt(here.distSqr(group.center));
        if (walked < MigrationBalance.SCOUT_MIN_SETTLE_DIST || here.closerThan(group.migrateTo, 12)) return;
        var threatPos = threatPos(group, members);
        if (threatPos != null && here.distSqr(threatPos) < MigrationBalance.MIN_THREAT_GAP * MigrationBalance.MIN_THREAT_GAP) return;
        double hunger01 = Math.clamp((60.0 - caller.life().nutrition()) / 60.0, 0.0, 1.0);
        int households = Homes.migrationHouseholds(members, group);
        if (!Homes.nestable(level, here, null, households, caller)) return;
        if (group.commons.isBadSite(here, now)) return;
        int grass = MigrationSearch.countGrass(level, here, 10);
        double originAmb = ambientAt(level, group.center);
        double hereAmb = ambientAt(level, here);
        double tempDelta = hereAmb - originAmb;
        boolean siteCold = hereAmb < caller.life().temperature().coldThreshold();
        boolean warmer = tempDelta >= 0.35;
        if (siteCold && tempDelta <= 0.1 && grass < 10) return;
        double score = MigrationSearch.assessGround(level, here, group.center, threatPos, false, true);
        if (!(warmer && grass >= MigrationBalance.MIN_SITE_GRASS)
                && score < MigrationBalance.acceptThreshold(walked, hunger01)) return;
        group.migrateTo = here.immutable();
        setLeg(data, group, Leg.DIRECT, now, "found_good_ground");
        GameplayLog.world(level, "settlement", "migration settled early group={} site={} walked={} score={} warmer={}",
                group.id, here.toShortString(), Math.round(walked), String.format(Locale.ROOT, "%.1f", score), warmer);
    }

    /** After reaching a scouting waypoint that is still barren/cold, keep walking onward while loaded ground remains. */
    private static boolean continueScouting(ServerLevel level, SettlementData data, SettlementData.Group group,
                                            YukkuriEntity caller, List<YukkuriEntity> members, long now) {
        if (!"heading_out".equals(group.commons.migrateReason) || group.migrateTo == null
                || SiteLife.bySpot(data, group.migrateTo) != null) return false;
        double totalWalked = Math.sqrt(group.migrateTo.distSqr(group.center));
        if (totalWalked >= 160.0 || caller.life().nutrition() < 15f) return false;
        var threatPos = threatPos(group, members);
        int grass = MigrationSearch.countGrass(level, group.migrateTo, 10);
        double originAmb = ambientAt(level, group.center);
        double siteAmb = ambientAt(level, group.migrateTo);
        double tempDelta = siteAmb - originAmb;
        boolean siteCold = siteAmb < caller.life().temperature().coldThreshold();
        boolean warmer = tempDelta >= 0.35;
        double score = MigrationSearch.assessGround(level, group.migrateTo, group.center, threatPos, false, true);
        boolean enoughHere = warmer && grass >= MigrationBalance.MIN_SITE_GRASS
                || (!siteCold || tempDelta > 0.1 || grass >= 10)
                && MigrationBalance.viableHouseholdSite(grass, score)
                && score >= MigrationBalance.acceptThreshold(totalWalked, Math.clamp((60.0 - caller.life().nutrition()) / 60.0, 0.0, 1.0));
        if (enoughHere) return false;
        double heading = Math.atan2(group.migrateTo.getZ() - group.center.getZ(), group.migrateTo.getX() - group.center.getX());
        BlockPos next = MigrationSearch.scoutWaypoint(level, caller, group.migrateTo, threatPos, group.commons, heading);
        if (next == null || next.distSqr(group.center) <= group.migrateTo.distSqr(group.center) + 16 * 16) return false;
        group.migrateTo = next;
        group.migrateLegAt = now;
        LOGGED_PHASES.remove(group);
        data.setDirty();
        GameplayLog.world(level, "settlement", "migration scouting onward group={} next={} walked={} grass={} score={}",
                group.id, next.toShortString(), Math.round(totalWalked), grass, String.format(Locale.ROOT, "%.1f", score));
        return true;
    }

    /** Ambient biome+season temperature without shelter insulation so warm burrows never disguise cold terrain. */
    static double ambientAt(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return 0.8;
        return SeasonClimate.ambient(level.getBiome(pos).value().getBaseTemperature(),
                SeasonClimate.offset(level, pos), level.dimensionType().hasSkyLight(), false, false, false);
    }

    /** Tracks lived food, cold and leak experience for every non-bandit group (no offline catch-up). */
    static void sampleExperience(ServerLevel level, SettlementData.Group group, List<YukkuriEntity> members, long now) {
        var c = group.commons;
        if (c.settledAt == 0L) c.settledAt = now;
        long dt = c.lastSampleAt == 0L ? 0L : Math.min(400L, Math.max(0L, now - c.lastSampleAt));
        c.lastSampleAt = now;
        if (dt == 0L) return;
        c.emptyTrips = MigrationBalance.decayCounter(c.emptyTrips, dt, 0.4f);
        c.bareGround = MigrationBalance.decayCounter(c.bareGround, dt, 0.2f);
        c.coldTrips = MigrationBalance.decayCounter(c.coldTrips, dt, 0.5f);
        int totalFood = 0;
        boolean hungryUrgent = false, hungry = false, leaking = false;
        float coldSum = 0f, coldMax = 0f;
        int counted = 0;
        double centerAmbient = ambientAt(level, group.center);
        var seenHomes = new HashSet<BlockPos>();
        var seenPiles = new HashSet<BlockPos>();
        for (var m : members) {
            float n = m.life().nutrition();
            if (n < 30f) hungryUrgent = true;
            else if (n < 45f) hungry = true;
            var temp = m.life().temperature();
            double deficit = Math.max(0.0, temp.coldThreshold() - temp.feltReading());
            float memberCold = temp.stiff() ? 2.5f
                    : temp.shivering() ? (float) Math.max(1.2, deficit)
                    : deficit > ThermalComfort.EPS ? (float) Math.max(0.6, Math.min(1.5, deficit)) : 0f;
            coldSum += memberCold;
            coldMax = Math.max(coldMax, memberCold);
            counted++;
            var shelter = m.habitat().shelter();
            if (shelter != null && seenHomes.add(shelter.getBlockPos())) {
                var pile = shelter.pile();
                if (pile != null && seenPiles.add(pile.getBlockPos())) totalFood += pile.food();
                if (shelter.moisture() >= 75) leaking = true;
            }
            if (m.blockPosition().distSqr(group.center) >= 20 * 20
                    && (shelter == null || !shelter.contains(m.blockPosition()))
                    && ambientAt(level, m.blockPosition()) >= centerAmbient + 0.35) {
                c.rememberGoodSite(m.blockPosition());
            }
        }
        if (isSettlement(group)) {
            for (var pile : CommonStore.piles(level, group))
                if (seenPiles.add(pile.getBlockPos())) totalFood += pile.food();
        }
        c.updatePeakStore(totalFood, now);
        if (hungryUrgent) c.hungryDays = Math.min(4f, c.hungryDays + (dt / 24000f) * 2.0f);
        else if (hungry) c.hungryDays = Math.min(4f, c.hungryDays + (dt / 24000f) * 0.8f);
        else c.hungryDays = MigrationBalance.decayCounter(c.hungryDays, dt, 0.8f);
        float coldRate = counted == 0 ? 0f : 0.5f * (coldSum / counted + coldMax);
        if (coldRate > 0f) c.coldDays = Math.min(4f, c.coldDays + (dt / 24000f) * coldRate);
        else c.coldDays = MigrationBalance.decayCounter(c.coldDays, dt, 0.35f);
        if (leaking) c.leakingDays = Math.min(4f, c.leakingDays + dt / 24000f);
        else c.leakingDays = MigrationBalance.decayCounter(c.leakingDays, dt, 1.0f);
        SettlementData.get(level).setDirty();
    }

    private static boolean logPhase(ServerLevel level, SettlementData.Group group, Phase phase, long now) {
        var logged = new LoggedPhase(group.migrateSince, phase);
        var previous = LOGGED_PHASES.put(group, logged);
        if (logged.equals(previous)) return false;
        GameplayLog.world(level, "settlement", "migration phase={} group={} origin={} destination={} reason={} elapsed={}",
                phase, group.id, group.center, group.migrateTo, reason(group), moving(group) ? now - group.migrateSince : 0);
        return previous != null && previous.startedAt == group.migrateSince
                && previous.phase == Phase.PREPARE && phase == Phase.MARCH;
    }

    static boolean expired(SettlementData.Group group, long now) {
        long deadline = Math.max(group.migrateLegAt, marchAt(group)) + YukkuriConfig.MIGRATE_TIMEOUT.get();
        return now >= deadline;
    }

    private static boolean near(YukkuriEntity member, BlockPos point) {
        return member.distanceToSqr(Vec3.atBottomCenterOf(point)) <= ARRIVE_RANGE * ARRIVE_RANGE;
    }

    private static void setLeg(SettlementData data, SettlementData.Group group, Leg leg, long now, String reason) {
        group.migrateLeg = leg;
        group.migrateLegAt = now;
        group.migrateArrivedAt = 0;
        group.commons.migrateReason = reason;
        LOGGED_PHASES.remove(group);
        data.setDirty();
    }

    private static void recover(ServerLevel level, SettlementData data, SettlementData.Group group, YukkuriEntity caller,
                                List<YukkuriEntity> members, long now, String reason) {
        GameplayLog.world(level, "settlement", "migration leg ended group={} leg={} destination={} reason={}",
                group.id, group.migrateLeg, group.migrateTo, reason);
        switch (group.migrateLeg) {
            case DIRECT -> {
                var last = members.stream().filter(m -> walks(m, group) && !m.settlement().reached(group))
                        .max(Comparator.comparingDouble(m -> m.distanceToSqr(Vec3.atBottomCenterOf(group.migrateTo)))).orElse(caller);
                group.migrateRegroupAt = last.blockPosition();
                setLeg(data, group, Leg.REGROUP, now, reason);
                Performances.play(caller, "sad.migrate_wait_family", Facts.of("wait_family_regroup"));
            }
            case DETOUR -> setLeg(data, group, Leg.PICK_SITE, now, reason);
            case REPLACEMENT -> setLeg(data, group, Leg.PICK_NEARBY, now, reason);
            case NEARBY -> abandon(data, group, caller, now, reason);
            default -> throw new IllegalStateException("No march to recover from " + group.migrateLeg);
        }
    }

    // ---- vanguard ---------------------------------------------------------------------------------------------------

    /** The scout or own-hat captain of the current move, still loaded, living and participating. */
    static YukkuriEntity vanguard(ServerLevel level, SettlementData.Group group) {
        if (group.migrateVanguard == null) return null;
        return level.getEntity(group.migrateVanguard) instanceof YukkuriEntity scout && scout.isAlive()
                && group.id.equals(scout.settlement().groupId()) && joins(scout, group) ? scout : null;
    }
    static boolean isVanguard(YukkuriEntity entity, SettlementData.Group group) {
        return group.migrateVanguard != null && group.migrateVanguard.equals(entity.getUUID());
    }

    /** A physical captain can take the route, never another member's hat or the vacant office. */
    /** Marisa goes first (bold, sturdy, not frail); without one the sturdiest healthy adult; a frail Patchouli only if nobody else can. */
    private static double scoutScore(YukkuriEntity member, SettlementData.Group group) {
        var traits = member.species().traits();
        double score = member.getVariant() == YukkuriVariant.MARISA ? 100 : 0;
        score += 10 * traits.might() - 10 * traits.fatigue() + 20 * member.getHealth() / Math.max(1f, member.getMaxHealth());
        if (traits.fatigue() > 1.1f) score -= 40;
        if (member.life().nutrition() >= 30) score += 5;
        if (member.life().energy() >= 40) score += 5;
        if (member.getUUID().equals(group.leader)) score -= 5;
        // A scout without a partner or young to wait for can really go ahead.
        score -= 4 * Math.max(0, member.habitat().householdNeed() - 1);
        return score;
    }

    /** Keeps a still-fit scout; otherwise picks the best loaded adult. Logged when the choice changes. */
    private static void refreshVanguard(ServerLevel level, SettlementData.Group group) {
        var current = vanguard(level, group);
        if (current != null && current.getHealth() >= .4f * current.getMaxHealth() && current.life().nutrition() >= 20) return;
        YukkuriEntity best = null;
        double bestScore = -1e9;
        var area = new AABB(group.center).minmax(new AABB(group.migrateTo)).inflate(72);
        for (var member : LoadedGroupMembers.query(level, group.id, area,
                e -> e.isAlive() && group.id.equals(e.settlement().groupId()) && joins(e, group) && e.family().adult() && !e.isPassenger())) {
            double score = scoutScore(member, group);
            if (best == null || score > bestScore || score == bestScore && member.getUUID().compareTo(best.getUUID()) < 0) {
                best = member; bestScore = score;
            }
        }
        UUID chosen = best == null ? null : best.getUUID();
        if (Objects.equals(chosen, group.migrateVanguard)) return;
        UUID previous = group.migrateVanguard;
        group.migrateVanguard = chosen;
        SettlementData.get(level).setDirty();
        GameplayLog.world(level, "settlement", "migration vanguard group={} vanguard={} species={} score={} previous={} leader={}",
                group.id, chosen, best == null ? null : best.getVariant().assetId(), String.format(Locale.ROOT, "%.1f", bestScore),
                previous, group.leader);
    }

    /** The vanguard (leader if none) has reached destination ground. */
    private static boolean pivotAtDestination(ServerLevel level, SettlementData.Group group) {
        var pivot = vanguard(level, group);
        if (pivot == null && group.leader != null && level.getEntity(group.leader) instanceof YukkuriEntity chief && chief.isAlive()
                && group.id.equals(chief.settlement().groupId())) pivot = chief;
        if (pivot == null || group.migrateTo == null) return false;
        return pivot.settlement().reached(group);
    }

    private static void trackPioneer(ServerLevel level, SettlementData.Group group, Phase phase, long now) {
        refreshVanguard(level, group);
        if (phase != Phase.MARCH || group.migrateArrivedAt > 0 || !pivotAtDestination(level, group)) return;
        group.migrateArrivedAt = now;
        SettlementData.get(level).setDirty();
        GameplayLog.world(level, "settlement", "migration pivot arrived group={} destination={} vanguard={} leader={} elapsed={}",
                group.id, group.migrateTo, group.migrateVanguard, group.leader, now - group.migrateSince);
    }

    static void decay(SettlementData data, SettlementData.Group group, long now) {
        if (group.threat <= 0) return;
        if (now - Math.max(group.threatTime, group.decayAt) >= YukkuriConfig.THREAT_DECAY_TICKS.get()) {
            group.threat--; group.decayAt = now; data.setDirty();
        }
    }

    /**
     * One count per predator per group per {@link #SIGHT_REPEAT} ticks. The fright itself is shown by the threat
     * reaction ({@code status.Reactions}); this only counts, so a sighting no longer cries out twice.
     */
    private static void sight(SettlementData data, YukkuriEntity caller, SettlementData.Group group, long now) {
        if (group.sighted.size() > 32) group.sighted.values().removeIf(time -> now - time >= OMEN_REPEAT);
        var seen = caller.level().getEntitiesOfClass(YukkuriEntity.class, caller.getBoundingBox().inflate(SIGHT_RANGE),
                p -> p.isAlive() && (p.profile().dangerToYukkuri() || RareForms.redEye(p))
                        && !group.id.equals(p.settlement().groupId()) && Senses.sees(caller, p));
        for (YukkuriEntity predator : seen) {
            if (!predator.profile().dangerToYukkuri()) continue;
            Long last = group.sighted.get(predator.getUUID());
            if (last != null && now - last < SIGHT_REPEAT) continue;
            group.sighted.put(predator.getUUID(), now);
            data.reportThreat(group, predator.blockPosition(), now);
            GameplayLog.event(caller, "settlement", "predator sighted predator={} site={} threat={}",
                    predator.getUUID(), group.threatPos, group.threat);
            return;
        }
        // A red-eyed Myon from outside the group is taken for a bringer of disaster (wiki species/myon, L05《赤い眼のみょん》).
        for (YukkuriEntity visitor : seen) {
            if (!RareForms.redEye(visitor)) continue;
            Long last = group.sighted.get(visitor.getUUID());
            if (last != null && now - last < OMEN_REPEAT) continue;
            group.sighted.put(visitor.getUUID(), now);
            omen((ServerLevel) caller.level(), group, visitor.blockPosition());
            caller.mind().felt(EmotionEvent.FRIGHTENED); Performances.play(caller, "fear.omen", Facts.of("red_eye_omen"));
            return;
        }
    }

    // ---- pressure --------------------------------------------------------------------------------------------------

    record Pressure(float deaths, float famine, float predators, float homeless, float wornOut, float crowded,
                    float threshold, int recentDeaths, MigrationBalance.Score balance) {
        float total() { return balance.total(); }
        boolean leave() { return balance.leave(); }
        String blockedReason() { return balance.blockedReason(); }
        String main() { return balance.main(); }
        String text() { return balance.text(); }
    }

    static Pressure pressure(ServerLevel level, SettlementData.Group group, YukkuriEntity leader) {
        long now = level.getGameTime();
        var c = group.commons;
        var members = Rations.members(level, group);
        int adults = 0, homeless = 0, sick = 0, food = 0;
        float mouthWeight = 0f, homeDanger = 0f;
        boolean newbornOrEgg = false, deadlyCold = false, leaking = c.leakingDays >= 0.25f, destroyed = false, hasPile = false, warmDen = false;
        var homes = new HashSet<BlockPos>();
        var seenPiles = new HashSet<BlockPos>();
        for (var m : members) {
            homeDanger = Math.max(homeDanger, m.danger().homeDanger());
            mouthWeight += Rations.mouth(m, group).weight();
            if (m.life().temperature().freezing() || m.life().temperature().freezingAt(m.blockPosition())) deadlyCold = true;
            if (m.getHealth() < m.getMaxHealth() * 0.6f || m.body().condition().needsExtraRation()) sick++;
            if (m.family().stage() == FamilyLife.Stage.BABY && m.family().age() < MigrationBalance.NEWBORN_TICKS) newbornOrEgg = true;
            var brood = m.family().brood();
            if (brood != null && !brood.cancelled && !brood.complete()
                    && (brood.kind == FamilyData.BirthKind.EGG || brood.progress() >= 0.65f)) newbornOrEgg = true;
            var home = m.habitat().shelter();
            if (home != null && homes.add(home.getBlockPos())) {
                var pile = home.pile();
                if (pile != null) {
                    hasPile = true;
                    if (seenPiles.add(pile.getBlockPos())) food += pile.food();
                }
                if (home.moisture() >= 75) leaking = true;
                if (!home.sound() || home.flooded()) destroyed = true;
                var bed = home.bed(m.getUUID());
                if (home.sound() && home.insulated() && !m.life().temperature().freezingAt(bed != null ? bed : home.getBlockPos()))
                    warmDen = true;
            }
            if (!joins(m, group)) continue;
            adults++;
            if (home == null || !home.usable(m)) homeless++;
        }
        if (isSettlement(group)) {
            for (var pile : CommonStore.piles(level, group)) {
                hasPile = true;
                if (seenPiles.add(pile.getBlockPos())) food += pile.food();
            }
        }
        float weighted = 0;
        int recent = 0;
        for (var d : c.deaths) {
            long age = now - d.getLong("T");
            if (age < 0 || age > DEATH_WINDOW) continue;
            recent++;
            weighted += deathWeight(d.getString("C")) * (1 - .5f * age / DEATH_WINDOW);
        }
        boolean patchouli = leader != null && "patchouli".equals(leader.getVariant().dialogueSpecies());
        boolean winter = Seasons.on(level, group.center, Season.WINTER);
        boolean winterPasses = winter && Seasons.passes(level, group.center);
        boolean settledCooldown = now < c.settledUntil;
        int bold = leader == null ? 50 : leader.life().personality().trait(Trait.BOLDNESS);
        int intel = leader == null ? 50 : leader.life().personality().trait(Trait.INTELLIGENCE);
        int attach = leader == null ? 50 : leader.life().personality().trait(Trait.ATTACHMENT);
        double tenureDays = c.settledAt > 0L ? Math.max(0.0, (now - c.settledAt) / 24000.0) : 0.0;
        float homelessShare = adults == 0 ? 0f : homeless / (float) adults;
        boolean crowded = isSettlement(group) && !homes.isEmpty() && members.size() > homes.size() * 4;
        // Adults burn ~200 nutrition/day (~6-10 real portions/mouth/day); Rations.PER_MOUTH (2) is only relief sizing.
        float needPerDay = Math.max(1f, mouthWeight * REAL_PORTIONS_PER_MOUTH_DAY);
        float storeDays = food / needPerDay;
        float storeShrunk = c.peakStore > 0 ? Math.clamp((c.peakStore - food) / (float) c.peakStore, 0f, 1f)
                : (hasPile && food == 0 && c.emptyTrips >= 1f ? 0.7f : 0f);
        boolean stray = leader != null && leader.status().identity() == Identity.STRAY;
        MigrationBalance.Score score = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                c.emptyTrips, c.hungryDays, storeShrunk, c.bareGround, c.coldDays, c.coldTrips,
                homeDanger, patchouli, weighted, members.size() + recent, homelessShare, c.huntFails, crowded,
                c.famineDays, c.shortDays, c.failDays, leaking, destroyed,
                storeDays, warmDen, newbornOrEgg, winter, winterPasses,
                sick, members.size(), stray, settledCooldown, !c.goodSites.isEmpty(),
                bold, intel, attach, tenureDays, c.buriedGrief, deadlyCold), recent);
        return new Pressure(score.deaths(), score.famine(), score.predators(), score.homeless(),
                score.wornOut(), score.crowded(), score.threshold(), recent, score);
    }

    /** The leader's review: records the pressure and decides to move when it reaches the threshold. */
    private static final Map<SettlementData.Group, MigrationSearch> SEARCHES = new WeakHashMap<>();
    static boolean searching(SettlementData.Group group) { return SEARCHES.containsKey(group); }
    static String reason(SettlementData.Group group) {
        var search = SEARCHES.get(group);
        return search == null ? group.commons.migrateReason : search.reason;
    }
    static void cancelSearch(YukkuriEntity entity, SettlementData.Group group) {
        var search = SEARCHES.get(group);
        // A leaving member must not discard the leader's in-progress search.
        if (search != null && search.ownedBy(entity)) {
            search.cancel(); SEARCHES.remove(group);
            LOGGED_PHASES.remove(group);
        }
    }
    static void continueSearch(YukkuriEntity leader, SettlementData.Group group, long now) {
        if (searching(group)) review(leader, group, now, false);
    }

    static void continueRecovery(ServerLevel level, SettlementData.Group group, YukkuriEntity caller, long now) {
        var data = SettlementData.get(level);
        boolean nearby = group.migrateLeg == Leg.PICK_NEARBY;
        logPhase(level, group, Phase.PICK_SITE, now);
        var search = SEARCHES.get(group);
        if (search != null && !search.ownedBy(caller)) {
            search.cancel();
            SEARCHES.remove(group);
            search = null;
        }
        if (search == null) {
            var excluded = new HashSet<BlockPos>();
            excluded.add(group.migrateTo);
            excluded.add(group.migrateFirstSite);
            var points = nearby ? members(level, group).stream().filter(member -> walks(member, group))
                    .map(YukkuriEntity::blockPosition).distinct().filter(point -> point.distSqr(group.center) > ARRIVE_RANGE * ARRIVE_RANGE)
                    .sorted(Comparator.comparingDouble(group.migrateTo::distSqr)).toList() : null;
            search = new MigrationSearch(level, caller, group, true, group.commons.migrateReason, excluded, points);
            SEARCHES.put(group, search);
        }
        var result = search.advance(level, caller, group, group.migrateLegAt + MigrationSearch.SEARCH_TICKS);
        if (result == Result.DEFERRED) return;
        SEARCHES.remove(group);
        search.cancel();
        if (result == Result.FOUND && reserveTarget(data, group, search.result())) {
            releaseTarget(data, group, group.migrateTo);
            group.migrateTo = search.result();
            setLeg(data, group, nearby ? Leg.NEARBY : Leg.REPLACEMENT, now, nearby ? "nearby_ground" : "replacement_site");
        } else if (nearby) abandon(data, group, caller, now, search.failure());
        else setLeg(data, group, Leg.PICK_NEARBY, now, search.failure());
    }
    private static Pressure recordPressure(ServerLevel level, SettlementData.Group group, YukkuriEntity leader) {
        var p = pressure(level, group, leader);
        group.commons.pressure100 = Math.round(p.total() * 100);
        group.commons.pressureMain = p.main();
        group.commons.pressureText = p.text();
        return p;
    }
    private static void review(YukkuriEntity leader, SettlementData.Group group, long now, boolean sampled) {
        var pending = SEARCHES.get(group);
        int interval = reviewInterval(group);
        if (pending != null) {
            if (!pending.forced && leader.level() instanceof ServerLevel level
                    && (YukkuriConfig.MIGRATE_THRESHOLD.get() <= 0 || now < group.commons.settledUntil)) {
                pending.cancel(); SEARCHES.remove(group); group.migrateRetry = now + interval;
                return;
            }
            if (sampled && !pending.forced && leader.level() instanceof ServerLevel level) {
                var p = recordPressure(level, group, leader);
                GameplayLog.world(level, "settlement", "migration review group={} kind={} leave={} main={} {}",
                        group.id, group.kind, p.leave(), p.main(), p.text());
                if (!p.leave()) {
                    pending.cancel(); SEARCHES.remove(group); group.migrateRetry = now + interval;
                    return;
                }
            }
            var result = start(leader, group, pending.forced, pending.reason);
            if (result == Result.NOT_FOUND) {
                group.migrateRetry = now + NO_SITE_TICKS;
                group.commons.note(now, "migrate_no_site", leader.getUUID(), group.commons.pressureText);
            }
            return;
        }
        if (now < group.migrateRetry || !(leader.level() instanceof ServerLevel level)) return;
        group.migrateRetry = now + interval;
        var p = recordPressure(level, group, leader);
        var c = group.commons;
        long darkTicks = MigrationBalance.darknessTicks(Math.floorMod(level.getDayTime(), 24000L));
        boolean waitDaylight = p.leave() && MigrationBalance.waitsForDaylight(p.main(), level.isNight(),
                householdEndureTicks(members(level, group)), darkTicks, leader.life().personality().boldness());
        GameplayLog.world(level, "settlement", "migration review group={} kind={} leave={} main={} {}{}",
                group.id, group.kind, p.leave(), p.main(), p.text(), waitDaylight ? " wait=daylight" : "");
        if (YukkuriConfig.MIGRATE_THRESHOLD.get() <= 0 || !p.leave() || waitDaylight) { cancelSearch(leader, group); return; }
        var result = start(leader, group, false, p.main());
        if (result == Result.DEFERRED) { group.migrateRetry = now + 1; return; }
        if (result == Result.NOT_FOUND) {
            group.migrateRetry = now + NO_SITE_TICKS;
            c.note(now, "migrate_no_site", leader.getUUID(), p.text());
        }
    }
    /** Test door and the leader's decision. {@code force} skips the pressure (the site search still applies). */
    static Result start(YukkuriEntity leader, SettlementData.Group group, boolean force) {
        String reason = "command";
        if (leader.level() instanceof ServerLevel level) {
            var p = pressure(level, group, leader);
            if (p.total() > 0) reason = p.main();
        }
        return start(leader, group, force, reason);
    }

    private static Result start(YukkuriEntity leader, SettlementData.Group group, boolean force, String reason) {
        boolean led = hasLeader(group);
        boolean authorized = leader.level() instanceof ServerLevel srv && (led
                ? leader.getUUID().equals(SettlementData.get(srv).activeLeader(group))
                : joins(leader, group) && leader.family().adult());
        if (!(leader.level() instanceof ServerLevel level) || group.kind == SettlementData.Kind.BANDITS || moving(group)
                || !authorized || !leader.isAlive() || !leader.family().adult()
                || leader.isPanicking() || leader.life().isSleeping() || !group.id.equals(leader.settlement().groupId())
                || !level.hasChunkAt(group.center)) {cancelSearch(leader,group);return Result.NOT_FOUND;}
        var search = SEARCHES.get(group);
        if (search != null && (!search.current(level, leader, group) || force && !search.forced || !search.reason.equals(reason))) {
            search.cancel(); SEARCHES.remove(group); search = null;
        }
        if (search == null) {
            search = new MigrationSearch(level, leader, group, force, reason, Set.of(), null);
            SEARCHES.put(group, search);
            logPhase(level, group, Phase.PICK_SITE, level.getGameTime());
        }
        var result = search.advance(level, leader, group, Long.MAX_VALUE);
        if (result == Result.DEFERRED) return result;
        SEARCHES.remove(group); search.cancel();
        if (result == Result.NOT_FOUND) {
            LOGGED_PHASES.remove(group);
            group.commons.migrateReason = search.failure();
            GameplayLog.world(level, "settlement", "migration site refused group={} reason={} {}", group.id, search.failure(), search.progress());
            SettlementData.get(level).setDirty();
            return result;
        }
        BlockPos site = search.result();
        reason = search.reason; force = search.forced;
        String legReason = search.scouting() ? "heading_out" : reason;
        long now = level.getGameTime();
        var data = SettlementData.get(level);
        if (!reserveTarget(data, group, site)) return Result.NOT_FOUND;
        var c = group.commons;
        c.rememberBadSite(group.center, now, ambientAt(level, group.center));
        if (c.buriedGrave != null) c.recordBurial(c.buriedGrave, now, c.buriedGrief);
        group.migrateTo = site; group.migrateSince = now; group.migrateMarchAt = 0;
        group.migrateVanguard = null;
        group.migrateFirstSite = site;
        group.migrateRegroupAt = null;
        group.migrateParty.clear();
        for (var member : members(level, group)) group.migrateParty.add(member.getUUID());
        c.migrateCause = reason;
        setLeg(data, group, Leg.DIRECT, now, legReason);
        c.note(now, "migrate_decided", leader.getUUID(), legReason + " (" + reason + ") to " + site.toShortString()
                + (force ? " (command)" : "") + " " + c.pressureText);
        data.setDirty();
        // Last look back at the old den for families and unled bands; led villages discuss first.
        if (!led) {
            var oldHome = leader.habitat().shelter() != null ? leader.habitat().shelter().getBlockPos() : group.center;
            if (!leader.blockPosition().equals(oldHome))
                SurfaceApproach.face(leader, SurfaceApproach.yaw(leader.position(), Vec3.atBottomCenterOf(oldHome)));
            Performances.play(leader, "sad.migrate_look_back", Facts.of("migrate_look_back"));
        } else {
            Performances.play(leader, "sad.migrate_discuss", Facts.of("migrate_discuss"));
            String key = switch (reason) {
                case "deaths", "famine", "predators", "cold" -> "message.mcyukkuri.settlement.migrate." + reason;
                default -> "message.mcyukkuri.settlement.migrate";
            };
            for (var player : level.players())
                if (!player.isSpectator() && player.distanceToSqr(leader) <= 24 * 24)
                    player.sendSystemMessage(Component.translatable(key, leader.getName()));
        }
        var newsBox = leader.getBoundingBox().inflate(32);
        var informed = LoadedGroupMembers.query(level, group.id, newsBox,
                e -> e != leader && e.isAlive() && !e.inert() && !e.life().isSleeping()
                        && group.id.equals(e.settlement().groupId())
                        && (Senses.sees(e, leader) || Senses.hears(e, leader.getEyePosition(), leader.blockPosition(), Cue.FAMILY_CALL)));
        boolean competing = false;
        for (int i = 0; !competing && i < informed.size(); i++)
            for (int j = i + 1; j < informed.size(); j++)
                if (informed.get(i).distanceToSqr(informed.get(j)) <= 16 * 16) { competing = true; break; }
        // Ordinary "heard" speech competes for the nearby quiet window: keep the original first speaker.
        if (competing) informed = LoadedGroupMembers.encounterOrder(level, newsBox, informed);
        for (YukkuriEntity other : informed) {
            Performances.play(other, "fear.migrate_news", Facts.of("migrate_news"));
            other.mind().add(3, "migrate_news");
            if (!led) other.settlement().hearMove();
        }
        return Result.FOUND;
    }

    /** A member at the gathering hears the leader out (once per move): the bold and attached object, the others agree. */
    static void discuss(YukkuriEntity member, SettlementData.Group group) {
        if (member.getUUID().equals(group.leader)) return;
        if (member.life().personality().temperament().is(Gate.OBJECTS_TO_MOVE)) {
            Performances.play(member, "anger.migrate_object", Facts.of("migrate_object"));
            member.mind().add(2, "migrate_object");
        } else Performances.play(member, "sad.migrate_agree", Facts.of("migrate_agree"));
    }

    /**
     * Who takes part: adults and children (子油) free of a home claim and of a human owner, not outcasts or slaves, not the
     * wild predators. Babies (赤油) remain on their existing family FOLLOW/care path and never receive an independent
     * settlement route.
     */
    static boolean joins(YukkuriEntity e, SettlementData.Group group) {
        return migrant(e,group);
    }
    private static boolean migrant(YukkuriEntity e, SettlementData.Group group) {
        var role = group.role(e.getUUID());
        boolean allowed = isSimple(group) ? e.status().identity().free() : e.status().identity().wild();
        return e.isAlive() && (e.family().adult() || e.family().stage() == FamilyLife.Stage.JUVENILE && e.family().readyForOwnNest())
                && (role == SettlementData.Role.MEMBER || role == SettlementData.Role.LEADER)
                && !e.profile().dangerToYukkuri() && !e.profile().houseBody() && !e.profile().aquatic()
                && allowed && !SettlementEvents.homeClaimHeld(e);
    }

    /** Old-home chores wait until the member has reached the destination. */
    static boolean underway(YukkuriEntity e) {
        var group = e.settlement().group();
        if (group == null) return false;
        return moving(group) ? (joins(e, group) || e.settlement().canCatchUpOnFoot()) && e.settlement().needsMarch(group)
                : e.settlement().straggler(group);
    }

    /** A living participant remains due until it reaches the ground or actually leaves the party. */
    private static boolean arrived(ServerLevel level, List<YukkuriEntity> members, SettlementData.Group group) {
        var family = FamilyData.get(level);
        for (var party = group.migrateParty.iterator(); party.hasNext();) {
            var id = party.next();
            var person = family.person(id);
            String dropped = person != null && person.status == FamilyData.Status.DEAD ? "dead"
                    : person != null && person.status == FamilyData.Status.REMOVED ? "removed"
                    : group.role(id) == SettlementData.Role.FREE ? "left_group"
                    : level.getEntity(id) instanceof YukkuriEntity member && !joins(member, group)
                    && !member.childhood().shouldStayWithParents() ? "no_longer_eligible" : null;
            if (dropped == null) continue;
            party.remove();
            SettlementData.get(level).setDirty();
            GameplayLog.world(level, "settlement", "migration party dropped group={} member={} reason={}", group.id, id, dropped);
        }
        boolean allArrived = true;
        for (var member : members) {
            if (!level.isPositionEntityTicking(member.blockPosition())) continue;
            if (member.settlement().reached(group)) continue;
            allArrived = false;
            member.settlement().logMarchDelay(group);
        }
        for (var id : group.migrateParty) {
            if (!(level.getEntity(id) instanceof YukkuriEntity member)) continue;
            if (!level.isPositionEntityTicking(member.blockPosition())) continue;
            if (member.settlement().reached(group)) continue;
            allArrived = false;
        }
        return allArrived;
    }

    /** A failed march leaves the current community and its pressure intact; time passing is not arrival. */
    private static void abandon(SettlementData data, SettlementData.Group group, YukkuriEntity caller, long now, String reason) {
        String census = "";
        if (onJourney(group, now) && caller.level() instanceof ServerLevel level) {
            var travelledArea = new AABB(group.migrateTo).minmax(new AABB(group.center)).inflate(72);
            double gx = group.migrateTo.getX() + .5, gy = group.migrateTo.getY(), gz = group.migrateTo.getZ() + .5;
            int total = 0, near = 0, settled = 0, unsettledNear = 0;
            for (YukkuriEntity member : LoadedGroupMembers.query(level, group.id, travelledArea,
                    e -> group.id.equals(e.settlement().groupId()) && joins(e, group))) {
                member.settlement().recoverDepartureForAbandon(group);
                total++;
                boolean isSettled = member.settlement().reached(group);
                boolean isNear = member.distanceToSqr(gx, gy, gz) <= (ARRIVE_RANGE + 2) * (ARRIVE_RANGE + 2);
                if (isSettled) settled++;
                if (isNear) near++;
                if (isNear && !isSettled) unsettledNear++;
            }
            var scout = vanguard(level, group);
            var chief = group.leader == null ? null : level.getEntity(group.leader);
            census = String.format(Locale.ROOT, " members %d near %d settled %d unsettled_near %d vanguard %s vanguard_dist %s leader_dist %s pivot_arrived_at %d",
                    total, near, settled, unsettledNear, group.migrateVanguard,
                    scout == null ? "-" : String.format(Locale.ROOT, "%.0f", Math.sqrt(scout.distanceToSqr(gx, gy, gz))),
                    chief == null ? "-" : String.format(Locale.ROOT, "%.0f", Math.sqrt(chief.distanceToSqr(gx, gy, gz))),
                    group.migrateArrivedAt);
        }
        group.commons.note(now, "migrate_failed", caller.getUUID(), "reason " + reason + " destination " + group.migrateTo.toShortString()
                + " phase " + phase(group,now) + " elapsed " + (now-group.migrateSince) + census);
        releaseTarget(data, group, group.migrateTo);
        LOGGED_PHASES.remove(group);
        group.migrateTo = null; group.migrateSince = 0; group.migrateMarchAt = 0; group.migrateRetry = now + NO_SITE_TICKS;
        group.migrateVanguard = null; group.migrateArrivedAt = 0;
        group.commons.migrateReason = reason;
        group.commons.migrateCause = "";
        group.migrateParty.clear();
        data.setDirty();
    }

    /** Claim an existing empty plan before announcing it; natural ground has no shared site record to reserve. */
    private static boolean reserveTarget(SettlementData data, SettlementData.Group group, BlockPos target) {
        if (target.equals(group.center)) return true;
        var site = SiteLife.bySpot(data, target);
        if (site == null) return true;
        if (group.id.equals(site.group)) return site.reservable();
        if (!site.vacant()) return false;
        site.group = group.id;
        data.setDirty();
        return true;
    }

    /** Only an empty-site reservation is released; a founded site keeps its owner. */
    private static void releaseTarget(SettlementData data, SettlementData.Group group, BlockPos target) {
        var site = SiteLife.bySpot(data, target);
        if (site != null && group.id.equals(site.group) && site.reservable()) {
            site.group = null;
            data.setDirty();
        }
    }

    /** Every remaining participant has stood on the destination ground. */
    private static void complete(SettlementData data, SettlementData.Group group, YukkuriEntity caller, long now, int households) {
        var settledMembers = caller.level() instanceof ServerLevel level
                ? LoadedGroupMembers.query(level, group.id, new AABB(group.migrateTo).inflate(16),
                        e -> e.isAlive() && group.id.equals(e.settlement().groupId()) && e.settlement().reached(group))
                : List.<YukkuriEntity>of();
        var arrived = SiteLife.bySpot(data, group.migrateTo);
        // The old ground is left to the next settlers; the new one is lived in from now on. Moving onto natural ground
        // leaves the planned site behind too: before, the group kept its old siteId and arrivals re-homed into the old burrows.
        var old = data.site(group.siteId);
        if (old != null && old != arrived) { old.state = SettlementData.SiteState.ABANDONED; old.group = null; }
        if (arrived != null) {
            arrived.state = SettlementData.SiteState.FOUNDED; arrived.group = group.id; group.siteId = arrived.id;
            if(caller.level() instanceof ServerLevel level)SiteLife.orientExistingStores(level,arrived);
        }
        else group.siteId = null;
        var c = group.commons;
        var oldCenter = group.center;
        c.note(now, "migrate_done", caller.getUUID(), c.migrateReason + " at " + group.migrateTo.toShortString()
                + " after " + (now - group.migrateSince) + " ticks households=" + households);
        LOGGED_PHASES.remove(group);
        group.center = group.migrateTo; group.migrateTo = null; group.migrateSince = 0; group.migrateMarchAt = 0;
        group.landCommons = null;
        group.migrateVanguard = null; group.migrateArrivedAt = 0;
        group.migrateParty.clear();
        group.threat = 0; group.threatPos = null; group.sighted.clear();
        group.gatherUntil = 0; group.snowing = false; group.migrateRetry = now + reviewInterval(group);
        // Settling in: the old griefs and failures belong to the old ground; a hunt may be called at once.
        c.migrateCause = "";
        c.buriedGrave = null; c.buriedGrief = 0f; c.buriedAt = 0L;
        c.deaths.clear(); c.famineDays = c.shortDays = c.failDays = c.huntFails = 0; c.outings = c.fruitful = 0;
        c.settledUntil = now + SETTLE_TICKS; c.settledAt = now; c.pressure100 = 0; c.pressureMain = ""; c.pressureText = "";
        c.clearHouseholdExperience(oldCenter);
        c.hunt.phase = Commons.HuntPhase.IDLE; c.hunt.departed = false;
        c.hunt.chief = null; c.hunt.muster = null; c.hunt.dest = null;
        c.hunt.party.clear(); c.hunt.defied.clear(); c.hunt.done.clear(); c.hunt.mustered.clear();
        c.hunt.calledAt = 0; c.hunt.departAt = 0; c.hunt.deadline = 0; c.hunt.outcome = "";
        c.clearRations();
        data.setDirty();
        Performances.play(caller, "joy.migrate_arrive", Facts.of("migrate_arrive"));
        for (YukkuriEntity m : settledMembers) m.mind().add(-4, "migrate_settled");
    }

    private Migration() {}
}
