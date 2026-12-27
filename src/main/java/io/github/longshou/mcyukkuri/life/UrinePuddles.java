package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.mind.LeakReaction;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.network.PuddlePayload;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pose.BodyEffectLook;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.GreetingReflex;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Sky;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * The single authoritative server owner of ground urine puddles (a mark on the ground, never a block).
 * Tracks every contributor, fades in 60 s (1200 ticks), washes away fast in rain/storm, syncs to watching clients
 * including late arrivals via {@link ChunkWatchEvent}, is seen through shared {@link Senses}, steered around,
 * triggers disgust only when a non-contributor moves into it, and dispatches event vs. puddle witness reactions cleanly.
 */
public final class UrinePuddles {
    private static final int MAX_PUDDLES = 128, MAX_PER_CHUNK = 32, STEP_PERIOD = 5, WITNESS_RANGE = 8;
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final Map<ServerLevel, List<Puddle>> LEVELS = new WeakHashMap<>();
    /** Last sampled horizontal foot position per living body (used to detect moving into a puddle). */
    private static final Map<YukkuriEntity, double[]> LAST_POS = new WeakHashMap<>();

    public static final class Puddle {
        public final int id;
        public final Set<UUID> owners = new HashSet<>();
        public long createdAt;
        public boolean accident, deliberate;
        public Vec3 position;
        public BlockPos cell;
        public float size, yaw, lifeLeft, drainRate;
        final Set<UUID> puddleWitnessed = new HashSet<>();
        final Set<UUID> stepped = new HashSet<>();

        Puddle(int id, UUID owner, long createdAt, Vec3 position, float size, float yaw, boolean accident, boolean deliberate) {
            this.id = id;
            if (owner != null) this.owners.add(owner);
            this.createdAt = createdAt;
            this.position = position;
            this.cell = BlockPos.containing(position.x, position.y + 0.02, position.z);
            this.size = size;
            this.yaw = yaw;
            this.lifeLeft = UrinePuddleMath.LIFETIME;
            this.drainRate = UrinePuddleMath.DRY_DRAIN;
            this.accident = accident;
            this.deliberate = deliberate;
        }

        public boolean isOwner(UUID id) { return id != null && owners.contains(id); }

        public double radius() { return BodyEffectLook.halfX(size); }
    }

    private UrinePuddles() {}

    /** Emits or merges a ground urine puddle under {@code outlet}. Returns null on water, air, or closed swaddle. */
    public static Puddle emit(YukkuriEntity source, float widthHint, Vec3 outlet, Vec3 forward,
                              boolean accident, boolean deliberate) {
        if (source == null || !(source.level() instanceof ServerLevel level) || source.leafSwaddle().catchesRelease())
            return null;
        if (outlet == null || !Double.isFinite(outlet.x) || !Double.isFinite(outlet.y) || !Double.isFinite(outlet.z))
            return null;
        var hit = level.clip(new ClipContext(outlet.add(0, .05, 0), outlet.add(0, -4, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, source));
        if (hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != Direction.UP
                || !level.getFluidState(hit.getBlockPos()).isEmpty()) return null;
        Vec3 pos = hit.getLocation().add(0, BodyEffectLook.FLOOR_LIFT, 0);
        float yaw = forward == null || forward.lengthSqr() < 1e-6 ? 0f : (float) Math.atan2(forward.x, forward.z);
        return place(level, source, pos, widthHint, yaw, accident, deliberate);
    }

    /** Places or merges a puddle at a verified dry ground position (used by voluntary/accident urination and leaks). */
    public static Puddle place(ServerLevel level, YukkuriEntity source, Vec3 pos, float widthHint, float yaw,
                               boolean accident, boolean deliberate) {
        var list = LEVELS.computeIfAbsent(level, ignored -> new ArrayList<>());
        long now = level.getGameTime();
        var sky = Sky.at(level, BlockPos.containing(pos.x, pos.y + 0.02, pos.z));
        float rate = UrinePuddleMath.drainRate(sky.wet(), sky == Sky.STORM);
        Vec posVec = new Vec(pos.x, pos.y, pos.z);
        Puddle existing = null;
        for (var p : list) {
            if (BodyEffectLook.touches(new Vec(p.position.x, p.position.y, p.position.z), posVec)) {
                existing = p;
                break;
            }
        }
        Puddle puddle;
        if (existing != null) {
            existing.position = existing.position.scale(.5).add(pos.scale(.5));
            existing.cell = BlockPos.containing(existing.position.x, existing.position.y + 0.02, existing.position.z);
            existing.size = BodyEffectLook.mergedSize(existing.size, widthHint);
            if (source != null) existing.owners.add(source.getUUID());
            existing.createdAt = now;
            existing.accident |= accident;
            existing.deliberate |= deliberate;
            existing.lifeLeft = UrinePuddleMath.LIFETIME;
            existing.drainRate = rate;
            puddle = existing;
        } else {
            long chunk = chunkOf(pos);
            evictIfFull(level, list, chunk);
            puddle = new Puddle(NEXT_ID.getAndIncrement(), source == null ? null : source.getUUID(),
                    now, pos, BodyEffectLook.traceSize(widthHint), yaw, accident, deliberate);
            puddle.drainRate = rate;
            list.add(puddle);
        }
        sendToWatchers(level, payloadOf(puddle), puddle.position);
        if (source != null) {
            GameplayLog.event(source, "needs", "puddle placed id={} at={} size={} accident={} deliberate={} rain={}",
                    puddle.id, GameplayLog.at(puddle.position), puddle.size, accident, deliberate, sky.wet());
            if (accident || deliberate) notifyEventWitnesses(level, puddle, source, accident, deliberate);
        } else {
            GameplayLog.world(level, "needs", "puddle placed id={} at={} size={} accident={} deliberate={} rain={}",
                    puddle.id, GameplayLog.at(puddle.position), puddle.size, accident, deliberate, sky.wet());
        }
        return puddle;
    }

    /** Late-arriving or returning players receive live puddles for every chunk sent to their client. */
    public static void onChunkSent(ChunkWatchEvent.Sent event) {
        ServerPlayer player = event.getPlayer();
        if (event.getLevel() != player.serverLevel()) return;
        var list = LEVELS.get(event.getLevel());
        if (list == null || list.isEmpty()) return;
        long chunk = event.getPos().toLong();
        ServerPlayer player = event.getPlayer();
        for (var p : list) {
            if (chunkOf(p.position) == chunk)
                player.connection.send(new ClientboundCustomPayloadPacket(payloadOf(p)));
        }
    }

    /** Drop client mirrors when a player stops watching a chunk so wiped puddles never linger stale. */
    public static void onChunkUnwatch(ChunkWatchEvent.UnWatch event) {
        ServerPlayer player = event.getPlayer();
        if (event.getLevel() != player.serverLevel()) return;
        var list = LEVELS.get(event.getLevel());
        if (list == null || list.isEmpty()) return;
        long chunk = event.getPos().toLong();
        for (var p : list) {
            if (chunkOf(p.position) == chunk)
                player.connection.send(new ClientboundCustomPayloadPacket(removePayload(p.id)));
        }
    }

    private static void evictIfFull(ServerLevel level, List<Puddle> list, long chunk) {
        int inChunk = 0;
        for (var p : list) if (chunkOf(p.position) == chunk) inChunk++;
        while (inChunk >= MAX_PER_CHUNK) {
            for (int i = 0; i < list.size(); i++) {
                if (chunkOf(list.get(i).position) == chunk) {
                    removeAndBroadcast(level, list.remove(i));
                    inChunk--;
                    break;
                }
            }
        }
        while (list.size() >= MAX_PUDDLES) removeAndBroadcast(level, list.removeFirst());
    }

    private static long chunkOf(Vec3 at) {
        return ChunkPos.asLong(((int) Math.floor(at.x)) >> 4, ((int) Math.floor(at.z)) >> 4);
    }

    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        if (now % STEP_PERIOD != 0) return;
        var list = LEVELS.get(level);
        if (list == null || list.isEmpty()) return;
        boolean scanWitnesses = now % 40 == 0;
        Map<YukkuriEntity, double[]> seenPositions = new HashMap<>();
        for (int i = list.size() - 1; i >= 0; i--) {
            var p = list.get(i);
            var sky = Sky.at(level, p.cell);
            boolean rain = sky.wet(), storm = sky == Sky.STORM;
            float rate = UrinePuddleMath.drainRate(rain, storm);
            p.lifeLeft = UrinePuddleMath.nextLife(p.lifeLeft, STEP_PERIOD, rain, storm);
            if (p.lifeLeft <= 0f) {
                list.remove(i);
                removeAndBroadcast(level, p);
                GameplayLog.world(level, "needs", "puddle removed id={} reason={} at={}",
                        p.id, rain ? "rain" : "faded", GameplayLog.at(p.position));
                continue;
            }
            if (rate != p.drainRate) {
                p.drainRate = rate;
                sendToWatchers(level, payloadOf(p), p.position);
            }
            checkStepped(level, p, seenPositions);
            if (scanWitnesses) notifyPuddleWitnesses(level, p);
        }
        LAST_POS.putAll(seenPositions);
    }

    private static void checkStepped(ServerLevel level, Puddle p, Map<YukkuriEntity, double[]> seenPositions) {
        double reach = p.radius() + 0.6;
        var box = new AABB(p.position.x - reach, p.position.y - 0.25, p.position.z - reach,
                p.position.x + reach, p.position.y + 0.35, p.position.z + reach);
        for (var walker : level.getEntitiesOfClass(YukkuriEntity.class, box,
                y -> y.isAlive() && y.onGround() && !y.isPassenger() && !y.life().isSleeping())) {
            seenPositions.put(walker, new double[]{walker.getX(), walker.getZ()});
            double[] prev = LAST_POS.get(walker);
            double prevX = prev != null ? prev[0] : walker.xo;
            double prevZ = prev != null ? prev[1] : walker.zo;
            if (!UrinePuddleMath.steppedInto(p.position.x, p.position.z, p.radius(),
                    prevX, prevZ, walker.getX(), walker.getZ(), walker.getBbWidth() * 0.5,
                    p.isOwner(walker.getUUID()), p.stepped.contains(walker.getUUID()))) continue;
            p.stepped.add(walker.getUUID());
            walker.life().changeHygiene(-5);
            walker.mind().add(walker.getVariant().isPredator() ? 0.5f : 1.5f, "puddle_step");
            Performances.play(walker, "disgust.puddle_step", Facts.of("pee_puddle_disgust"));
            GameplayLog.event(walker, "needs", "puddle stepped id={} owners={} accident={} deliberate={}",
                    p.id, p.owners.size(), p.accident, p.deliberate);
        }
    }

    private static boolean eligibleWitness(YukkuriEntity y) {
        return UrinePuddleMath.canBeWitness(y.isAlive(), y.body().dying(), y.life().isSleeping(),
                y.isPassenger(), y.mind().nonYukkuri(), GreetingReflex.isFleeing(y), GreetingReflex.isHiding(y));
    }

    /** Once-per-event witness scan when an accidental or deliberate leak actually lands right here. */
    private static void notifyEventWitnesses(ServerLevel level, Puddle p, YukkuriEntity source,
                                             boolean accident, boolean deliberate) {
        Set<UUID> eventWitnessed = new HashSet<>();
        var area = new AABB(p.position, p.position).inflate(WITNESS_RANGE, 3, WITNESS_RANGE);
        for (var witness : level.getEntitiesOfClass(YukkuriEntity.class, area, UrinePuddles::eligibleWitness)) {
            if (witness.getUUID().equals(source.getUUID())) continue;
            if (!eventWitnessed.add(witness.getUUID())) continue;
            if (!Senses.sees(witness, source) && !seesPuddle(witness, p)) continue;
            p.puddleWitnessed.add(witness.getUUID());
            var role = classifyRole(witness, source);
            var pers = witness.life().personality();
            var action = LeakReaction.bystander(role, pers.friendliness(), pers.boldness(),
                    pers.selfControl(), pers.attachment(), deliberate, source.newbornStage());
            applyBystander(witness, source, p, role, action, accident, deliberate);
        }
    }

    /** Later discovery of an accidental/deliberate puddle reacts only to the puddle itself, never its distant owner. */
    private static void notifyPuddleWitnesses(ServerLevel level, Puddle p) {
        if (!p.accident && !p.deliberate) return;
        var area = new AABB(p.position, p.position).inflate(WITNESS_RANGE, 3, WITNESS_RANGE);
        for (var witness : level.getEntitiesOfClass(YukkuriEntity.class, area, UrinePuddles::eligibleWitness)) {
            if (p.isOwner(witness.getUUID())) continue;
            if (!p.puddleWitnessed.add(witness.getUUID())) continue;
            if (!seesPuddle(witness, p)) continue;
            Performances.play(witness, "disgust.puddle_step", Facts.of("pee_puddle_disgust"));
            GameplayLog.event(witness, "leak", "puddle seen id={} role=stranger reaction=disgust", p.id);
        }
    }

    private static LeakReaction.BystanderRole classifyRole(YukkuriEntity witness, YukkuriEntity leaker) {
        if (Bonds.parentOf(witness, leaker)) return LeakReaction.BystanderRole.MOTHER;
        if (Bonds.careKin(witness, leaker) || Bonds.biological(witness, leaker)) return LeakReaction.BystanderRole.SIBLING;
        if (witness.life().personality().trust(leaker.getUUID()) >= 20 || Bonds.eitherMate(witness, leaker))
            return LeakReaction.BystanderRole.FRIEND;
        return LeakReaction.BystanderRole.STRANGER;
    }

    private static void applyBystander(YukkuriEntity witness, YukkuriEntity leaker, Puddle p,
                                       LeakReaction.BystanderRole role, LeakReaction.BystanderAction action,
                                       boolean accident, boolean deliberate) {
        witness.getLookControl().setLookAt(leaker, 30, 30);
        switch (action) {
            case CLEAN -> {
                Performances.play(witness, "joy.pee_parent_comfort", Facts.of("pee_parent_comfort").to(leaker));
                witness.life().queueLeakCare(leaker.getUUID(), p.cell, true);
            }
            case COMFORT -> {
                Performances.play(witness, "joy.pee_parent_comfort", Facts.of("pee_parent_comfort").to(leaker));
                witness.life().queueLeakCare(leaker.getUUID(), p.cell, false);
            }
            case ADMONISH -> Performances.play(witness, "anger.admonish_leak", Facts.of("scolded").to(leaker));
            case LAUGH -> Performances.play(witness, "joy.pee_sibling_laugh", Facts.of("pee_sibling_laugh").to(leaker));
            case SHRINK -> Performances.play(witness, "fear.pee_sibling_shrink", Facts.of("pee_sibling_shrink").to(leaker));
            case DISGUST -> Performances.play(witness, "disgust.puddle_step", Facts.of("pee_puddle_disgust").to(leaker));
            case NONE -> {}
        }
        GameplayLog.event(witness, "leak", "bystander id={} leaker={} role={} action={} deliberate={} accident={}",
                p.id, leaker.getUUID(), role, action, deliberate, accident);
    }

    /** Shared sight check via {@link Senses}; accepts the puddle's own cell or the supporting floor block directly underneath. */
    private static boolean seesPuddle(YukkuriEntity viewer, Puddle p) {
        if (viewer.distanceToSqr(p.position) > WITNESS_RANGE * WITNESS_RANGE) return false;
        BlockPos cell = p.cell, floor = p.cell.below();
        return Senses.sees(viewer, p.position, pos -> pos.equals(cell) || pos.equals(floor), null);
    }

    /** Cells holding puddles that {@code walker} can currently see via shared {@link Senses} (for navigation detour). */
    public static List<BlockPos> seenCells(YukkuriEntity walker) {
        if (!(walker.level() instanceof ServerLevel level)) return List.of();
        if (walker.isPanicking() || walker.life().isSleeping() || walker.isPassenger() || walker.predator().hunting())
            return List.of();
        var list = LEVELS.get(level);
        if (list == null || list.isEmpty()) return List.of();
        var out = new ArrayList<BlockPos>();
        var own = walker.blockPosition();
        for (var p : list) {
            if (p.cell.equals(own)) continue;
            if (seesPuddle(walker, p)) out.add(p.cell);
        }
        return out;
    }

    /** Wipes up all puddles within {@code radius} blocks of {@code pos}. Returns how many were removed. */
    public static int cleanNear(ServerLevel level, BlockPos pos, double radius) {
        var list = LEVELS.get(level);
        if (list == null || list.isEmpty()) return 0;
        var center = Vec3.atBottomCenterOf(pos);
        double maxSq = radius * radius;
        int removed = 0;
        for (int i = list.size() - 1; i >= 0; i--) {
            var p = list.get(i);
            if (p.position.distanceToSqr(center) <= maxSq) {
                list.remove(i);
                removeAndBroadcast(level, p);
                GameplayLog.world(level, "needs", "puddle cleaned id={} at={}", p.id, GameplayLog.at(p.position));
                removed++;
            }
        }
        return removed;
    }

    public static boolean hasNear(ServerLevel level, BlockPos pos, double radius) {
        var list = LEVELS.get(level);
        if (list == null || list.isEmpty()) return false;
        var center = Vec3.atBottomCenterOf(pos);
        double maxSq = radius * radius;
        for (var p : list) if (p.position.distanceToSqr(center) <= maxSq) return true;
        return false;
    }

    public static int count(ServerLevel level) {
        var list = LEVELS.get(level);
        return list == null ? 0 : list.size();
    }

    private static PuddlePayload payloadOf(Puddle p) {
        return new PuddlePayload(p.id, false, p.position.x, p.position.y, p.position.z,
                p.size, p.yaw, p.lifeLeft, p.drainRate);
    }

    private static PuddlePayload removePayload(int id) {
        return new PuddlePayload(id, true, 0, 0, 0, 0, 0, 0, 0);
    }

    private static void removeAndBroadcast(ServerLevel level, Puddle p) {
        sendToWatchers(level, removePayload(p.id), p.position);
    }

    private static void sendToWatchers(ServerLevel level, PuddlePayload payload, Vec3 at) {
        var packet = new ClientboundCustomPayloadPacket(payload);
        var chunk = new ChunkPos(BlockPos.containing(at));
        for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(chunk, false)) {
            player.connection.send(packet);
        }
    }
}
