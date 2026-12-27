package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.mind.LeakReaction;
import io.github.longshou.mcyukkuri.network.PuddlePayload;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pose.BodyEffectLook;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.util.ArrayList;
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
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * The single authoritative server owner of ground urine puddles (a mark on the ground, never a block).
 * Fades within a minute (1200 ticks), washes away rapidly in rain, can be wiped with a wet cloth,
 * is seen and steered around when visible, causes disgust if stepped into, and triggers bystander reactions.
 */
public final class UrinePuddles {
    private static final int MAX_PUDDLES = 128, MAX_PER_CHUNK = 32, STEP_PERIOD = 10, WITNESS_RANGE = 8;
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final Map<ServerLevel, List<Puddle>> LEVELS = new WeakHashMap<>();

    public static final class Puddle {
        public final int id;
        public final UUID owner;
        public long createdAt;
        public boolean accident, deliberate;
        public Vec3 position;
        public BlockPos cell;
        public float size, yaw, lifeLeft, drainRate;
        final Set<UUID> witnessed = new HashSet<>();
        final Set<UUID> stepped = new HashSet<>();

        Puddle(int id, UUID owner, long createdAt, Vec3 position, float size, float yaw, boolean accident, boolean deliberate) {
            this.id = id;
            this.owner = owner;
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

    /** Places a puddle directly at a verified dry ground position (used by voluntary ground urination). */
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
            existing.createdAt = now;
            existing.accident |= accident;
            existing.deliberate |= deliberate;
            existing.lifeLeft = UrinePuddleMath.LIFETIME;
            existing.drainRate = rate;
            puddle = existing;
        } else {
            long chunk = ChunkPos.asLong(((int) Math.floor(pos.x)) >> 4, ((int) Math.floor(pos.z)) >> 4);
            evictIfFull(level, list, chunk);
            puddle = new Puddle(NEXT_ID.getAndIncrement(), source == null ? null : source.getUUID(),
                    now, pos, BodyEffectLook.traceSize(widthHint), yaw, accident, deliberate);
            puddle.drainRate = rate;
            list.add(puddle);
        }
        send(level, new PuddlePayload(puddle.id, false, puddle.position.x, puddle.position.y, puddle.position.z,
                puddle.size, puddle.yaw, puddle.lifeLeft, puddle.drainRate), puddle.position);
        if (source != null) {
            GameplayLog.event(source, "needs", "puddle placed id={} at={} size={} accident={} deliberate={} rain={}",
                    puddle.id, GameplayLog.at(puddle.position), puddle.size, accident, deliberate, sky.wet());
            if (puddle.accident || puddle.deliberate) notifyWitnesses(level, puddle, source);
        } else {
            GameplayLog.world(level, "needs", "puddle placed id={} at={} size={} accident={} deliberate={} rain={}",
                    puddle.id, GameplayLog.at(puddle.position), puddle.size, accident, deliberate, sky.wet());
        }
        return puddle;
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
                send(level, new PuddlePayload(p.id, false, p.position.x, p.position.y, p.position.z,
                        p.size, p.yaw, p.lifeLeft, p.drainRate), p.position);
            }
            checkStepped(level, p, now);
            if (scanWitnesses) notifyWitnesses(level, p, null);
        }
    }

    private static void checkStepped(ServerLevel level, Puddle p, long now) {
        double reach = p.radius() + 0.45;
        var box = new AABB(p.position.x - reach, p.position.y - 0.25, p.position.z - reach,
                p.position.x + reach, p.position.y + 0.35, p.position.z + reach);
        for (var walker : level.getEntitiesOfClass(YukkuriEntity.class, box,
                y -> y.isAlive() && y.onGround() && !y.isPassenger() && !y.life().isSleeping())) {
            if (walker.getUUID().equals(p.owner) && now - p.createdAt < 200) continue;
            if (!UrinePuddleMath.insideFootprint(p.position.x, p.position.z, p.radius(),
                    walker.getX(), walker.getZ(), walker.getBbWidth() * 0.5)) continue;
            if (!p.stepped.add(walker.getUUID())) continue;
            walker.life().changeHygiene(-5);
            walker.mind().add(walker.getVariant().isPredator() ? 0.5f : 1.5f, "puddle_step");
            Performances.play(walker, "disgust.puddle_step", Facts.of("pee_puddle_disgust"));
            GameplayLog.event(walker, "needs", "puddle stepped id={} owner={} accident={} deliberate={}",
                    p.id, p.owner, p.accident, p.deliberate);
        }
    }

    private static void notifyWitnesses(ServerLevel level, Puddle p, YukkuriEntity leaker) {
        if (!p.accident && !p.deliberate) return;
        YukkuriEntity source = leaker;
        if (source == null && p.owner != null && level.getEntity(p.owner) instanceof YukkuriEntity found && found.isAlive())
            source = found;
        var area = new AABB(p.position, p.position).inflate(WITNESS_RANGE, 3, WITNESS_RANGE);
        for (var witness : level.getEntitiesOfClass(YukkuriEntity.class, area,
                y -> y.isAlive() && !y.life().isSleeping() && !y.isPassenger() && !y.isPanicking())) {
            if (witness.getUUID().equals(p.owner)) continue;
            if (!p.witnessed.add(witness.getUUID())) continue;
            if (!canSee(witness, p.position, source)) continue;
            if (source == null) {
                Performances.play(witness, "disgust.puddle_step", Facts.of("pee_puddle_disgust"));
                GameplayLog.event(witness, "leak", "puddle seen id={} role=stranger reaction=disgust", p.id);
                continue;
            }
            var role = classifyRole(witness, source);
            var pers = witness.life().personality();
            var action = LeakReaction.bystander(role, pers.friendliness(), pers.boldness(),
                    pers.selfControl(), pers.attachment(), p.deliberate, source.newbornStage());
            applyBystander(witness, source, p, role, action);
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
                                       LeakReaction.BystanderRole role, LeakReaction.BystanderAction action) {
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
                p.id, leaker.getUUID(), role, action, p.deliberate, p.accident);
    }

    private static boolean canSee(YukkuriEntity viewer, Vec3 point, YukkuriEntity target) {
        if (target != null && Senses.sees(viewer, target)) return true;
        if (viewer.distanceToSqr(point) > WITNESS_RANGE * WITNESS_RANGE) return false;
        var eye = viewer.getEyePosition();
        return viewer.level().clip(new ClipContext(eye, point.add(0, 0.05, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer)).getType() == HitResult.Type.MISS;
    }

    /** Cells holding puddles that {@code walker} can currently see (for navigation detour). */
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
            if (walker.distanceToSqr(p.position) > WITNESS_RANGE * WITNESS_RANGE) continue;
            if (canSee(walker, p.position, null)) out.add(p.cell);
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

    private static void removeAndBroadcast(ServerLevel level, Puddle p) {
        send(level, new PuddlePayload(p.id, true, 0, 0, 0, 0, 0, 0, 0), p.position);
    }

    private static void send(ServerLevel level, PuddlePayload payload, Vec3 at) {
        var packet = new ClientboundCustomPayloadPacket(payload);
        for (var player : level.players()) if (player.distanceToSqr(at) <= 64 * 64)
            player.connection.send(packet);
    }
}
