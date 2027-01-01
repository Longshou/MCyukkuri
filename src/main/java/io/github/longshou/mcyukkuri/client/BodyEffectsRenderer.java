package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.life.UrinePuddleMath;
import io.github.longshou.mcyukkuri.mind.ExcitedLeak;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.network.BodyEffectPayload;
import io.github.longshou.mcyukkuri.network.DeathStainPayload;
import io.github.longshou.mcyukkuri.network.PuddlePayload;
import io.github.longshou.mcyukkuri.social.FarewellBalance;
import io.github.longshou.mcyukkuri.pose.BodyEffectLook;
import io.github.longshou.mcyukkuri.pose.BodyEffectLook.Kind;
import io.github.longshou.mcyukkuri.pose.Gush;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Vector3f;

/** Short-lived client shards and merged sticky traces for an already-completed body event. */
public final class BodyEffectsRenderer {
    private static final int MAX_TRACES = 128, MAX_PER_CHUNK = 32, MAX_DISSOLVES = 32, DISSOLVE_STEP = 5, DISSOLVE_PUFFS = 3;
    private static final ArrayDeque<Fragment> FRAGMENTS = new ArrayDeque<>();
    /** In the order they fell, the last on top; a splat that takes in another keeps its place, so nothing on the ground ever changes layers. */
    private static final ArrayDeque<Trace> TRACES = new ArrayDeque<>();
    /** Visual mirror of ground urine puddles owned by the server ({@code life/UrinePuddles}). */
    private static final Map<Integer, PuddleMirror> PUDDLES = new LinkedHashMap<>();
    /** Visual mirror of persistent ground death stains owned by the server ({@code body/DeathStains}). */
    private static final Map<Integer, DeathStainMirror> DEATH_STAINS = new LinkedHashMap<>();
    private static final ArrayDeque<DissolvePuff> DISSOLVES = new ArrayDeque<>();
    private static final RenderType URINE = RenderType.entityTranslucent(MCYukkuri.id(Kind.PUDDLE.texture));
    private static ClientLevel clientLevel;
    /** The radius of a loose bit of filling against its size. */
    private static final float BIT = .106f;
    private static final int CELLS = 9;

    private static final class Fragment {
        Vec3 position;
        Vec velocity;
        final float size;
        /** The leaking individual's body model: its filling. */
        final String asset;
        long lastTick;
        int age;
        Fragment(Vec3 position, Vec velocity, float size, String asset, long bornTick) {
            this.position = position; this.velocity = velocity; this.size = size; this.asset = asset; this.lastTick = bornTick;
        }
    }
    private static final class Trace {
        final Kind kind;
        final RenderType layer;
        /** The filling it is of; only the same fillings run into each other. */
        final String folder, asset;
        final Vec3 position;
        final float yaw;
        float size, shown, washed;
        long born;
        Trace(Kind kind, RenderType layer, String folder, String asset, Vec3 position, float size, float yaw, long born) {
            this.kind = kind; this.layer = layer; this.folder = folder; this.asset = asset; this.position = position; this.size = size; this.yaw = yaw; this.born = born;
            shown = size * .55f;
        }
    }

    private static final class PuddleMirror {
        Vec3 position, shownAt;
        float size, shown, yaw, lifeLeft, drainRate;
        PuddleMirror(Vec3 position, float size, float yaw, float lifeLeft, float drainRate) {
            this.position = shownAt = position; this.size = shown = size; this.yaw = yaw; this.lifeLeft = lifeLeft; this.drainRate = drainRate;
        }
    }

    private static final class DeathStainMirror {
        final Vec3 position;
        final String model, category;
        final float radius;
        int wipeStage;
        DeathStainMirror(Vec3 position, String model, String category, float radius, int wipeStage) {
            this.position = position; this.model = model; this.category = category; this.radius = radius; this.wipeStage = wipeStage;
        }
    }

    private static final class DissolvePuff {
        final Vec3 at;
        final float width, height;
        final String asset;
        final boolean inWater;
        int age;
        DissolvePuff(Vec3 at, float width, float height, String asset, boolean inWater) {
            this.at = at; this.width = width; this.height = height; this.asset = asset; this.inWater = inWater;
        }
    }

    /** Queues a short three-puff breakup in the body's own filling colours where remains dissolved in water. */
    static void queueDissolve(ClientLevel level, Vec3 at, float width, float height, String asset, boolean inWater) {
        resetFor(level);
        while (DISSOLVES.size() >= MAX_DISSOLVES) DISSOLVES.removeFirst();
        var burst = new DissolvePuff(at, width, height, asset, inWater);
        emitDissolvePuff(level, burst, 0);
        DISSOLVES.addLast(burst);
    }

    private static void emitDissolvePuff(ClientLevel level, DissolvePuff burst, int puff) {
        Vector3f core = HairWoundAssets.coreColourFor(burst.asset);
        Vector3f deep = HairWoundAssets.deepFillingFor(burst.asset);
        float size = 1.05f - .15f * puff;
        var lightDust = new DustParticleOptions(new Vector3f(core.x / 255f, core.y / 255f, core.z / 255f), size);
        var darkDust = new DustParticleOptions(new Vector3f(deep.x / 255f, deep.y / 255f, deep.z / 255f), size * .9f);
        var rng = level.random;
        double h = Math.max(.2, burst.height), r = Math.max(.2, burst.width * .45);
        for (int i = 0; i < 8; i++) {
            double x = burst.at.x + (rng.nextDouble() * 2 - 1) * r;
            double y = burst.at.y + h * (.1 + .8 * rng.nextDouble());
            double z = burst.at.z + (rng.nextDouble() * 2 - 1) * r;
            level.addParticle((i & 1) == 0 ? lightDust : darkDust, x, y, z, 0, .01, 0);
        }
        if (burst.inWater) for (int i = 0; i < 3; i++) {
            double x = burst.at.x + (rng.nextDouble() * 2 - 1) * r;
            double y = burst.at.y + h * (.15 + .5 * rng.nextDouble());
            double z = burst.at.z + (rng.nextDouble() * 2 - 1) * r;
            level.addParticle(ParticleTypes.BUBBLE, x, y, z, 0, .04, 0);
        }
    }

    /** Server-driven puddle mirror update (adds, merges, updates rain drain rate, or removes). */
    public static void acceptPuddle(PuddlePayload payload) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        resetFor(mc.level);
        if (payload.remove()) {
            PUDDLES.remove(payload.id());
            return;
        }
        var existing = PUDDLES.get(payload.id());
        var pos = new Vec3(payload.x(), payload.y(), payload.z());
        if (existing != null) {
            existing.position = pos;
            existing.size = payload.size();
            existing.yaw = payload.yaw();
            existing.lifeLeft = payload.lifeLeft();
            existing.drainRate = payload.drainRate();
        } else {
            PUDDLES.put(payload.id(), new PuddleMirror(pos, payload.size(), payload.yaw(), payload.lifeLeft(), payload.drainRate()));
        }
    }

    /** Server-driven persistent death stain mirror update (adds, shrinks on wipe, or removes at clean). */
    public static void acceptDeathStain(DeathStainPayload payload) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        resetFor(mc.level);
        if (payload.remove() || payload.wipeStage() >= 3) {
            DEATH_STAINS.remove(payload.id());
            return;
        }
        var existing = DEATH_STAINS.get(payload.id());
        if (existing != null) {
            existing.wipeStage = payload.wipeStage();
        } else {
            DEATH_STAINS.put(payload.id(), new DeathStainMirror(
                    new Vec3(payload.x(), payload.y(), payload.z()),
                    payload.model(), payload.category(), payload.radius(), payload.wipeStage()));
        }
    }

    /** Called on the client work queue after packet validation. No world mutation occurs here. */
    public static void accept(BodyEffectPayload payload) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        resetFor(mc.level);
        if (ExcitedLeak.PUDDLE.equals(payload.reason()) || "urine_puddle".equals(payload.reason())) {
            var outlet = new Vec3(payload.x(), payload.y(), payload.z());
            var support = grounded(mc, outlet, Kind.PUDDLE);
            if (support != null) {
                float yaw = (float) Math.atan2(payload.directionX(), payload.directionZ());
                addPuddle(support, payload.amount(), yaw, payload.startTick());
            }
            return;
        }
        var direction = new Vec(payload.directionX(), payload.directionY(), payload.directionZ());
        // The filling is the leaking individual's own species; a source that is already gone leaves the generic filling.
        String asset = mc.level.getEntity(payload.sourceId()) instanceof YukkuriView entity ? entity.assetId() : null;
        if (BodyEffectLook.isGush(payload.reason())) {
            FillingLumps.start(mc.level, payload, asset);
            return;
        }
        var origin = new Vec3(payload.x(), payload.y(), payload.z());
        long nowTick = mc.level.getGameTime();
        var shards = BodyEffectLook.shards(payload.sourceId(), payload.startTick(), payload.reason(),
                payload.amount(), payload.scale(), direction, 64 - FRAGMENTS.size());
        // Out of a body held in the hands it does not burst: it is pressed out as one drop.
        if (mc.level.getEntity(payload.sourceId()) instanceof YukkuriEntity held && held.contactOperator() >= 0) {
            float all = 0;
            for (var shard : shards) all = Gush.together(all, shard.size() * BIT);
            FillingLumps.drop(mc.level, payload, asset, Math.min(all, .055f * payload.scale()));
            return;
        }
        for (var shard : shards) FRAGMENTS.addLast(new Fragment(origin, shard.velocity(), shard.size(), asset, nowTick));
    }

    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        resetFor(mc.level);
        long now = mc.level.getGameTime();
        for (Iterator<Fragment> it = FRAGMENTS.iterator(); it.hasNext();) {
            var fragment = it.next();
            if (now <= fragment.lastTick) continue;
            fragment.lastTick = now;
            var velocity = fragment.velocity;
            Vec3 next = fragment.position.add(velocity.x(), velocity.y(), velocity.z());
            HitResult hit = mc.player == null ? null : mc.level.clip(new ClipContext(fragment.position, next,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit != null && hit.getType() != HitResult.Type.MISS) {
                if (hit instanceof BlockHitResult block && block.getDirection() == Direction.UP)
                    splat(fragment.asset, hit.getLocation(), fragment.size, now);
                it.remove();
                continue;
            }
            fragment.position = next;
            fragment.velocity = BodyEffectLook.nextVelocity(velocity);
            if (++fragment.age >= BodyEffectLook.AIR_TICKS) {
                var support = grounded(mc, fragment.position, Kind.FILLING);
                if (support != null) splat(fragment.asset, support, fragment.size, now);
                it.remove();
            }
        }
        FillingLumps.tick(mc, now);
        HandStains.tick(mc.level, now);
        for (var trace : TRACES) {
            float wash = trace.kind == Kind.FILLING ? washing(mc.level, trace.position.add(0, .03, 0)) : 0;
            if (wash > .01f && now % 9 == (trace.position.hashCode() & 3)) puff(mc.level, trace.position.add(0, .08, 0), trace.shown * .8f, trace.asset);
            trace.washed += wash;
        }
        TRACES.removeIf(trace -> trace.washed >= 1 || now - trace.born >= trace.kind.lifetime);
        for (var trace : TRACES) trace.shown += (trace.size - trace.shown) * .12f;
        for (var puddle : PUDDLES.values()) {
            puddle.shown += (puddle.size - puddle.shown) * .12f;
            puddle.shownAt = puddle.shownAt.lerp(puddle.position, .12);
        }
        PUDDLES.values().removeIf(p -> (p.lifeLeft -= p.drainRate) <= 0f);
        for (Iterator<DissolvePuff> it = DISSOLVES.iterator(); it.hasNext();) {
            var burst = it.next();
            if (++burst.age % DISSOLVE_STEP == 0) {
                int puff = burst.age / DISSOLVE_STEP;
                if (puff < DISSOLVE_PUFFS) emitDissolvePuff(mc.level, burst, puff);
                if (puff >= DISSOLVE_PUFFS - 1) it.remove();
            }
        }
        emitUnderwaterBubbles(mc.level, now);
    }

    /** The share of filling lying at {@code at} that comes off in a tick: soon gone under water, slowly in the rain. */
    static float washing(ClientLevel level, Vec3 at) {
        var block = BlockPos.containing(at);
        var fluid = level.getFluidState(block);
        if (fluid.is(FluidTags.WATER) && at.y < block.getY() + fluid.getHeight(level, block)) return 1 / 45f;
        return level.isRainingAt(block.above()) ? 1 / 500f : 0;
    }
    /** When in 0..1 of its going this bit of a picture comes off. */
    static float holds(int seed, int cell) {
        int h = (seed * 31 + cell) * 0x9E3779B9;
        h ^= h >>> 15; h *= 0x85EBCA6B; h ^= h >>> 13;
        return (h & 0xFFFF) / 65536f;
    }
    /** A little filling of {@code asset} let go into the water. */
    static void puff(ClientLevel level, Vec3 at, float width, String asset) {
        var colour = HairWoundAssets.coreColourFor(asset);
        var dust = new DustParticleOptions(new Vector3f(colour).div(255), .45f);
        var rng = level.random;
        for (int i = 0; i < 2; i++) level.addParticle(dust, at.x + (rng.nextDouble() - .5) * width, at.y + rng.nextDouble() * .06,
                at.z + (rng.nextDouble() - .5) * width, 0, .01, 0);
    }

    /** Soft rising bubbles for amphibious bodies living underwater (faster bursts while speaking muffled lines). */
    private static void emitUnderwaterBubbles(ClientLevel level, long now) {
        var rng = level.random;
        for (var entity : level.entitiesForRendering()) {
            if (!(entity instanceof YukkuriEntity y) || !y.isAlive() || y.isPassenger()
                    || !y.profile().amphibious() || !y.isInWaterOrBubble()) continue;
            boolean speaking = now >= y.speechStart() && now < y.speechEnd();
            boolean sleeping = Behaviors.SLEEP.equals(y.getBehaviorId());
            int period = speaking ? 6 : sleeping ? 36 : 18;
            if ((now + y.getId()) % period != 0) continue;
            int count = speaking ? 2 : 1;
            double rad = Math.toRadians(y.getYRot());
            double front = Math.max(.18, y.getBbWidth() * .38);
            double bx = y.getX() - Math.sin(rad) * front;
            double bz = y.getZ() + Math.cos(rad) * front;
            double by = y.getY() + Math.max(.16, y.getBbHeight() * .55);
            for (int i = 0; i < count; i++) {
                level.addParticle(ParticleTypes.BUBBLE,
                        bx + (rng.nextDouble() - .5) * .16,
                        by + (rng.nextDouble() - .5) * .08,
                        bz + (rng.nextDouble() - .5) * .16,
                        0, .035, 0);
            }
        }
    }

    /** Filling of this body model falls on the ground at {@code at}: over what lies there, or into the middle of a splat at least as wide. */
    static void splat(String asset, Vec3 at, float width, long now) {
        float size = BodyEffectLook.traceSize(width);
        var place = new Vec(at.x, at.y, at.z);
        var folder = HairWoundAssets.lumpLook(asset);
        int hash = Double.hashCode(at.x * 31 + at.z);
        for (var trace : TRACES) if (trace.kind == Kind.FILLING && trace.folder.equals(folder)
                && BodyEffectLook.absorbs(new Vec(trace.position.x, trace.position.y, trace.position.z), trace.size, place, size)) {
            trace.size = BodyEffectLook.absorbedSize(trace.size, size);
            trace.born = now;
            trace.washed = 0;
            return;
        }
        var picture = HairWoundAssets.filling(asset, BodyEffectLook.splat(size, (hash & 1) == 0));
        add(new Trace(Kind.FILLING, RenderType.entityCutoutNoCull(picture), folder, asset, at, size, (hash >> 1 & 255) * Mth.TWO_PI / 256, now));
    }

    private static void addPuddle(Vec3 at, float width, float yaw, long now) {
        for (var trace : TRACES) if (trace.kind == Kind.PUDDLE && BodyEffectLook.touches(
                new Vec(trace.position.x, trace.position.y, trace.position.z), new Vec(at.x, at.y, at.z))) {
            trace.size = BodyEffectLook.mergedSize(trace.size, width);
            trace.born = now;
            return;
        }
        add(new Trace(Kind.PUDDLE, URINE, "", null, at, BodyEffectLook.traceSize(width), yaw, now));
    }

    private static void add(Trace trace) {
        long chunk = chunk(trace.position);
        while (tracesIn(chunk) >= MAX_PER_CHUNK) removeOldestIn(chunk);
        while (TRACES.size() >= MAX_TRACES) TRACES.removeFirst();
        TRACES.addLast(trace);
    }

    /** A short shard that did not hit a wall still settles on the first visible support below it. */
    private static Vec3 grounded(Minecraft mc, Vec3 position, Kind kind) {
        if (mc.level == null || mc.player == null) return null;
        boolean puddle = kind == Kind.PUDDLE;
        var hit = mc.level.clip(new ClipContext(position.add(0, .01, 0), position.add(0, puddle ? -4 : -1.5, 0),
                ClipContext.Block.COLLIDER, puddle ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE, mc.player));
        if (puddle && !mc.level.getFluidState(hit.getBlockPos()).isEmpty()) return null;
        return hit.getType() == HitResult.Type.MISS || hit.getDirection() != Direction.UP ? null
                : hit.getLocation();
    }

    private static int tracesIn(long chunk) {
        int count = 0;
        for (var trace : TRACES) if (chunk(trace.position) == chunk) count++;
        return count;
    }
    private static void removeOldestIn(long chunk) {
        for (var it = TRACES.iterator(); it.hasNext();) if (chunk(it.next().position) == chunk) { it.remove(); return; }
    }
    private static long chunk(Vec3 at) { return ChunkPos.asLong(((int) Math.floor(at.x)) >> 4, ((int) Math.floor(at.z)) >> 4); }

    public static void renderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || TRACES.isEmpty() && PUDDLES.isEmpty() && DEATH_STAINS.isEmpty() && FRAGMENTS.isEmpty() && FillingLumps.isEmpty()) return;
        PoseStack pose = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        renderGround(mc.level, pose, camera, buffers);
        FillingLumps.render(mc.level, pose, camera, partialTick, buffers);
        for (var fragment : FRAGMENTS) {
            int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(fragment.position));
            pose.pushPose();
            pose.translate(fragment.position.x - camera.x, fragment.position.y - camera.y, fragment.position.z - camera.z);
            FillingLumps.bit(fragment.asset, (int) (fragment.size * 4096), fragment.size * BIT, pose.last(), light, buffers);
            pose.popPose();
        }
        buffers.endBatch();
    }

    /**
     * Everything lying on the ground, one after another in the order it came, each a hair above the last: neither the camera nor
     * another splat growing or drying beside it can change which is on top.
     */
    private static void renderGround(ClientLevel level, PoseStack pose, Vec3 camera, MultiBufferSource.BufferSource buffers) {
        int rank = 0;
        for (var p : PUDDLES.values())
            lay(URINE, p.shownAt, rank++, BodyEffectLook.halfX(p.shown), BodyEffectLook.halfZ(p.shown), p.yaw, UrinePuddleMath.alpha(p.lifeLeft), 0, level, pose, camera, buffers);
        for (var s : DEATH_STAINS.values()) {
            float frac = FarewellBalance.stainFraction(s.wipeStage);
            if (frac <= 0f) continue;
            var picture = HairWoundAssets.filling(s.model, BodyEffectLook.splat(s.radius * 2f, false));
            float half = s.radius * frac;
            lay(RenderType.entityCutoutNoCull(picture), s.position, rank++, half, half, 0f, 255, 0, level, pose, camera, buffers);
        }
        long now = level.getGameTime();
        for (var trace : TRACES) {
            long age = now - trace.born;
            boolean filling = trace.kind == Kind.FILLING;
            float size = filling ? trace.shown * BodyEffectLook.dried(age) : trace.shown, half = BodyEffectLook.halfX(size);
            lay(trace.layer, trace.position, rank++, half, filling ? half : BodyEffectLook.halfZ(size), trace.yaw, filling ? 255 : trace.kind.alpha(age), trace.washed, level, pose, camera, buffers);
        }
    }

    private static void lay(RenderType layer, Vec3 at, int rank, float halfX, float halfZ, float yaw, int alpha, float washed, ClientLevel level,
                            PoseStack pose, Vec3 camera, MultiBufferSource.BufferSource buffers) {
        if (alpha == 0 || halfX < .005f) return;
        int light = LevelRenderer.getLightColor(level, BlockPos.containing(at.x, at.y + .02, at.z));
        pose.pushPose();
        pose.translate(at.x - camera.x, at.y + BodyEffectLook.FLOOR_LIFT + rank * BodyEffectLook.LAYER_STEP - camera.y, at.z - camera.z);
        pose.mulPose(Axis.YP.rotation(yaw));
        var out = buffers.getBuffer(layer);
        // Washed, it comes apart: bit after bit is gone, and what is left drifts from the middle.
        int cells = washed > 0 ? CELLS : 1, seed = Double.hashCode(at.x) ^ Double.hashCode(at.z);
        for (int cell = 0; cell < cells * cells; cell++) for (int corner = 0; corner < 4; corner++) {
            if (washed > 0 && holds(seed, cell) < washed) break;
            float u = (cell % cells + (corner < 2 ? 0 : 1)) / (float) cells, v = (cell / cells + (corner == 0 || corner == 3 ? 0 : 1)) / (float) cells;
            float x = 2 * u - 1 + washed * .5f * (2 * (cell % cells + .5f) / cells - 1), z = 2 * v - 1 + washed * .5f * (2 * (cell / cells + .5f) / cells - 1);
            out.addVertex(pose.last().pose(), x * halfX, 0, z * halfZ).setColor(255, 255, 255, alpha).setUv(u, v)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose.last(), 0, 1, 0);
        }
        pose.popPose();
        buffers.endBatch(layer);
    }

    public static void unload(LevelEvent.Unload event) { if (event.getLevel() == clientLevel) clear(); }
    private static void resetFor(ClientLevel level) { if (clientLevel != level) { clear(); clientLevel = level; } }
    private static void clear() { FRAGMENTS.clear(); TRACES.clear(); PUDDLES.clear(); DEATH_STAINS.clear(); DISSOLVES.clear(); FillingLumps.clear(); HandStains.clear(); clientLevel = null; }
    private BodyEffectsRenderer() {}
}
