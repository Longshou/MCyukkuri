package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.BanditMath;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Current-tick participation, not another membership ledger. Registered explicitly by MCYukkuri. */
public final class SettlementTicker {
    private record Submission(YukkuriEntity entity, boolean sampled, boolean migration) {}
    private static final class Batch {
        final ServerLevel level;
        final SettlementData.Group group;
        final List<Submission> members = new ArrayList<>();
        final Set<YukkuriEntity> identities = Collections.newSetFromMap(new IdentityHashMap<>());
        Batch(ServerLevel level, SettlementData.Group group) { this.level = level; this.group = group; }
    }
    private static final class Frame {
        final int tick;
        final List<Batch> groups = new ArrayList<>();
        final Map<ServerLevel, Map<SettlementData.Group, Batch>> byLevel = new IdentityHashMap<>();
        boolean drained;
        Frame(int tick) { this.tick = tick; }
        Batch batch(ServerLevel level, SettlementData.Group group) {
            var batches = byLevel.computeIfAbsent(level, unused -> new IdentityHashMap<>());
            var batch = batches.get(group);
            if (batch != null) return batch;
            batch = new Batch(level, group);
            batches.put(group, batch);
            groups.add(batch);
            return batch;
        }
        void remove(ServerLevel level) {
            if (byLevel.remove(level) != null) groups.removeIf(batch -> batch.level == level);
        }
        void clear() { groups.clear(); byLevel.clear(); }
    }
    private static final Map<MinecraftServer, Frame> FRAMES = new IdentityHashMap<>();

    static void submit(YukkuriEntity entity, SettlementData.Group group) {
        if (!(entity.level() instanceof ServerLevel level)) return;
        if (!current(level, group, entity)) return;
        var server = level.getServer();
        var frame = FRAMES.get(server);
        if (frame == null || frame.tick != server.getTickCount()) {
            frame = new Frame(server.getTickCount());
            FRAMES.put(server, frame);
        }
        if (frame.drained) return;
        var batch = frame.batch(level, group);
        if (batch.identities.add(entity)) batch.members.add(new Submission(entity, entity.tickCount % 100 == 0,
                !entity.wintering().active() && !entity.independence().householdOuting()));
    }

    private static boolean current(ServerLevel level, SettlementData.Group group, YukkuriEntity entity) {
        return level.getServer().getLevel(level.dimension()) == level && entity.level() == level
                && entity.isAlive() && !entity.isRemoved() && !entity.inert()
                && level.getEntity(entity.getUUID()) == entity && entity.settlement().group() == group;
    }

    /** Use the roster only to filter identities; its map order never becomes scheduling order. */
    private static List<Submission> members(Batch batch) {
        var submitted = new ArrayList<Submission>(batch.members.size());
        AABB box = null;
        for (var submission : batch.members) {
            if (!current(batch.level, batch.group, submission.entity())) continue;
            submitted.add(submission);
            box = box == null ? submission.entity().getBoundingBox() : box.minmax(submission.entity().getBoundingBox());
        }
        if (submitted.isEmpty()) return List.of();
        Set<YukkuriEntity> visible = Collections.newSetFromMap(new IdentityHashMap<>());
        visible.addAll(LoadedGroupMembers.query(batch.level, batch.group.id, box, batch.identities::contains));
        int kept = 0;
        for (var submission : submitted) if (visible.contains(submission.entity())) submitted.set(kept++, submission);
        if (kept == 0) return List.of();
        submitted.subList(kept, submitted.size()).clear();
        return submitted;
    }

    private static Submission bestFamilyDecider(List<Submission> migrants, Batch batch, SettlementData.Group group) {
        return migrants.stream()
                .filter(s -> migrationSample(batch, s) && Migration.joins(s.entity(), group) && s.entity().family().adult())
                .max(Comparator.comparingInt((Submission s) -> {
                    var p = s.entity().life().personality();
                    return p.boldness() + p.intelligence();
                }).thenComparing(s -> s.entity().getUUID().toString(), Comparator.reverseOrder()))
                .orElse(null);
    }

    private static boolean migrationSample(Batch batch, Submission s) {
        return s.sampled() && s.migration() && current(batch.level, batch.group, s.entity())
                && !s.entity().wintering().active() && !s.entity().independence().householdOuting();
    }

    private static boolean leaderSample(Batch batch, SettlementData data, Submission s) {
        return s != null && s.sampled() && current(batch.level, batch.group, s.entity()) && CommunityRules.ruled(batch.group)
                && s.entity().getUUID().equals(data.activeLeader(batch.group));
    }

    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var frame = FRAMES.get(server);
        if (frame == null || frame.drained) return;
        if (frame.tick != server.getTickCount()) { FRAMES.remove(server); return; }
        frame.drained = true;
        try {
            for (var batch : List.copyOf(frame.groups)) tickGroup(batch);
        } finally {
            frame.clear();
        }
    }

    private static void tickGroup(Batch batch) {
        var members = members(batch);
        if (members.isEmpty()) return;
        var level = batch.level;
        var group = batch.group;
        var data = SettlementData.get(level);
        long now = level.getGameTime();
        if (group.kind == SettlementData.Kind.BANDITS) {
            boolean bandSample = false;
            for (var member : members) if (member.sampled()) {
                bandSample = true;
                var body = member.entity();
                var predators = level.getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(12),
                        p -> p.isAlive() && p.profile().dangerToYukkuri() && Senses.sees(body, p));
                if (!predators.isEmpty()) data.reportThreat(group, predators.getFirst().blockPosition(), now);
            }
            if (bandSample) tickBandMembership(level, group, members, now);
            // Give the members their first goal selection before sending the pack away from a visible den.
            if (group.roveAt == 0) group.roveAt = now + 3;
            else if (now >= group.roveAt && !level.isRaining() && !level.isNight()
                    && members.stream().noneMatch(m -> m.entity().life().raidDen() != null)) {
                boolean hasThreat = group.threatPos != null && now - group.threatTime < 3600;
                double bestScore = -1.0;
                YukkuriEntity stayed = null;
                for (var m : members) {
                    var body = m.entity();
                    double score = body.life().perceivedRaidScore();
                    if (BanditMath.staysForFood(score, body.life().nutrition(), hasThreat) && score > bestScore) {
                        bestScore = score;
                        stayed = body;
                    }
                }
                if (stayed != null) {
                    group.roveAt = now + 240;
                    data.setDirty();
                    GameplayLog.event(stayed, "settlement",
                            "band camp stayed at={} reason=food_weighing score={} nutrition={} next={}",
                            group.center.toShortString(), Math.round(bestScore * 100) / 100.0,
                            Math.round(stayed.life().nutrition()), group.roveAt);
                } else {
                    moveCamp(members.getFirst().entity(), group, null);
                }
            }
        }
        boolean succession = LeaderSuccession.due(group, now);
        boolean sampled = false;
        for (var member : members) if (member.sampled()) { sampled = true; break; }
        if (succession || sampled) {
            CommonStore.remember(level, group);
            data.refreshLeader(level, group);
        }

        List<Submission> migrants = null;
        for (var member : members) if (migrationSample(batch, member)) {
            if (migrants == null) migrants = new ArrayList<>();
            migrants.add(member);
        }
        if (migrants != null) {
            if (!Migration.moving(group)) SettlementLife.seasonal(level, group);
            if (group.kind != SettlementData.Kind.BANDITS) {
                Migration.decay(data, group, now);
                for (var member : migrants) if (migrationSample(batch, member))
                    Migration.observe(data, member.entity(), group, now);
                Submission first = null, leader = null;
                for (var member : migrants) if (migrationSample(batch, member)) {
                    if (first == null && Migration.joins(member.entity(), group)) first = member;
                    if (leader == null && member.entity().getUUID().equals(group.leader)) leader = member;
                }
                // A real participant advances the group's existing move even while its leader is unloaded.
                // Led village leaders review pressure; in families and unled bands any eligible adult decides (bold/clever first).
                var caller = leader;
                if (!Migration.hasLeader(group)) {
                    caller = bestFamilyDecider(migrants, batch, group);
                } else if (Migration.moving(group) && (caller == null || !Migration.joins(caller.entity(), group))) {
                    caller = first;
                }
                if (caller != null) Migration.advance(level, data, caller.entity(), group, now);
            }
        }

        // Continue only an already admitted decision; pressure, sightings and seasons keep their 100-tick sample.
        if (Migration.moving(group) && Migration.phase(group, now) == Migration.Phase.PICK_SITE) {
            var participant = members.stream().map(Submission::entity).filter(entity -> Migration.joins(entity, group))
                    .min(Comparator.comparing(entity -> !entity.getUUID().equals(group.leader))).orElse(null);
            if (participant != null) Migration.continueRecovery(level, group, participant, now);
        } else if (!Migration.moving(group) && Migration.searching(group)) {
            for (var member : members) {
                var entity = member.entity();
                boolean authorized = Migration.hasLeader(group)
                        ? entity.getUUID().equals(group.leader)
                        : Migration.joins(entity, group) && entity.family().adult();
                if (member.migration() && current(level, group, entity) && authorized
                        && !entity.wintering().active() && !entity.independence().householdOuting()) {
                    Migration.continueSearch(entity, group, now);
                    break;
                }
            }
        }

        Submission leader = null;
        for (var member : members) if (leaderSample(batch, data, member)) { leader = member; break; }
        if (leaderSample(batch, data, leader)) Rations.tickLeader(leader.entity(), group);
        if (leaderSample(batch, data, leader)) CommonHunt.tickLeader(leader.entity(), group);
        if (sampled) {
            CommonHunt.advance(level, group);
            Rations.tickEmergency(level, group, members.stream().map(Submission::entity).toList());
        }

        // Succession is eligible every tick with a real participant, independently of the 100-tick sample.
        boolean current = false;
        for (var member : members) if (current(level, group, member.entity())) { current = true; break; }
        if (succession && current) {
            group.lastSuccessionSample = now;
            LeaderSuccession.sample(level, data, group, now);
        }
    }

    private static void tickBandMembership(ServerLevel level, SettlementData.Group group, List<Submission> members, long now) {
        int bandSize = members.size();
        YukkuriEntity leader = members.stream().map(Submission::entity)
                .filter(e -> e.getUUID().equals(group.leader)).findFirst().orElse(members.getFirst().entity());
        // Members leave gradually by their own numbers (friendly/self-controlled/well-fed/defeated/alone).
        for (var s : members) {
            var body = s.entity();
            if (!body.family().adult() || body.life().grippingFood() || body.life().raidDen() != null) continue;
            var p = body.life().personality();
            int defeats = body.life().avoidedFieldCount() + (group.threat >= 3 && now - group.threatTime < 3600 ? 1 : 0);
            var in = new BanditMath.LeaveInputs(body.getUUID().equals(group.leader), p.friendliness(), p.selfControl(),
                    p.boldness(), body.life().nutrition(), defeats, bandSize);
            double score = BanditMath.leaveScore(in);
            if (score >= BanditMath.LEAVE_THRESHOLD && body.tickCount >= 600 && body.getRandom().nextInt(12) == 0) {
                body.settlement().exile();
                bandSize--;
                GameplayLog.event(body, "settlement",
                        "band left group={} reason=numbers score={} bandSize={} defeats={} nutrition={} friendliness={} selfControl={}",
                        group.id, Math.round(score * 100) / 100.0, bandSize, defeats,
                        Math.round(body.life().nutrition()), p.friendliness(), p.selfControl());
            }
        }
        if (bandSize <= 0 || bandSize >= BanditMath.MAX_BAND_SIZE) return;
        // Free adult loners (including spoiled or abandoned pets) near the band may join by their own numbers.
        var box = leader.getBoundingBox().inflate(10, 3, 10);
        for (var loner : level.getEntitiesOfClass(YukkuriEntity.class, box,
                y -> y.isAlive() && !y.inert() && !y.isPassenger() && y.family().adult()
                        && y.status().identity().free() && y.settlement().groupId() == null
                        && !y.profile().dangerToYukkuri() && !y.profile().houseBody() && !y.profile().aquatic()
                        && !y.life().isSleeping() && Senses.sees(y, leader))) {
            if (bandSize >= BanditMath.MAX_BAND_SIZE) break;
            var p = loner.life().personality();
            var contact = SocialDisposition.contact(loner, leader);
            var in = new BanditMath.JoinInputs(true, true, loner.pet().abandoned(),
                    p.friendliness(), p.selfControl(), p.boldness(), loner.life().nutrition(),
                    bandSize, contact.closeness(), contact.wariness());
            double score = BanditMath.joinScore(in);
            if (score >= BanditMath.JOIN_THRESHOLD && loner.getRandom().nextInt(4) == 0) {
                loner.settlement().join(group);
                bandSize++;
                GameplayLog.event(loner, "settlement",
                        "band joined group={} score={} abandoned={} bandSize={} friendliness={} selfControl={} boldness={}",
                        group.id, Math.round(score * 100) / 100.0, loner.pet().abandoned(), bandSize,
                        p.friendliness(), p.selfControl(), p.boldness());
            }
        }
    }

    /** A fresh pack sets out along its heading. Thereafter give it two to three minutes to forage per stop. */
    public static void moveCamp(YukkuriEntity scout, SettlementData.Group group, BlockPos awayFrom) {
        var level = (ServerLevel) scout.level();
        long now = level.getGameTime();
        var from = group.center;
        var heading = awayFrom == null || from.getX() == awayFrom.getX() && from.getZ() == awayFrom.getZ() ? scout.getDirection()
                : Direction.getNearest(from.getX() - awayFrom.getX(), 0, from.getZ() - awayFrom.getZ());
        var pack = LoadedGroupMembers.query(level, group.id, new AABB(from).inflate(48), YukkuriEntity::isAlive);
        group.roveAt = now + 2400 + scout.getRandom().nextInt(1201);
        SettlementData.get(level).setDirty();
        // Probe the four bearings, keeping a whole stroll between camp and the last sighted predator.
        for (int i = 0; i < 4; i++, heading = heading.getClockWise()) {
            var aim = from.relative(heading, 20 + scout.getRandom().nextInt(13));
            if (!level.hasChunkAt(aim) || awayFrom != null && aim.distSqr(awayFrom) <= from.distSqr(awayFrom)
                    || group.threatPos != null && now - group.threatTime < 3600 && aim.distSqr(group.threatPos) <= 12 * 12
                    || pack.stream().anyMatch(y -> y.life().avoidsField(aim))) continue;
            for (int dy = 3; dy >= -3; dy--) {
                var next = aim.above(dy);
                if (!scout.life().dryStand(next) || scout.life().dryTravelPath(Set.of(next)) == null) continue;
                group.center = next;
                pack.forEach(y -> y.settlement().hearMove());
                GameplayLog.event(scout, "settlement", "band camp moved from={} to={} distance={} awayFrom={} next={}",
                        from.toShortString(), next.toShortString(), from.distManhattan(aim), awayFrom, group.roveAt);
                return;
            }
        }
        GameplayLog.event(scout, "settlement", "band camp stayed at={} reason=no_dry_route next={}", from, group.roveAt);
    }

    public static void unloaded(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var frame = FRAMES.get(level.getServer());
        if (frame != null) frame.remove(level);
    }

    public static void stopped(ServerStoppedEvent event) { FRAMES.remove(event.getServer()); }
    private SettlementTicker() {}
}
