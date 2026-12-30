package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.BodySigns;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.life.UrinePuddleMath;
import io.github.longshou.mcyukkuri.mind.ExcitedLeak;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.network.BodyEffectPayload;
import io.github.longshou.mcyukkuri.network.PuddlePayload;
import io.github.longshou.mcyukkuri.pose.BodyEffectLook;
import io.github.longshou.mcyukkuri.pose.BodyEffectLook.Kind;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Short-lived client shards and merged sticky traces for an already-completed body event. */
public final class BodyEffectsRenderer {
    private static final int MAX_TRACES = 128, MAX_PER_CHUNK = 32, MAX_DISSOLVES = 32, DISSOLVE_STEP = 5, DISSOLVE_PUFFS = 3;
    private static final ArrayDeque<Fragment> FRAGMENTS = new ArrayDeque<>();
    /** In insertion order so pressure evicts the least recently refreshed trace first. */
    private static final ArrayDeque<Trace> TRACES = new ArrayDeque<>();
    /** Visual mirror of ground urine puddles owned by the server ({@code life/UrinePuddles}). */
    private static final Map<Integer, PuddleMirror> PUDDLES = new LinkedHashMap<>();
    private static final ArrayDeque<DissolvePuff> DISSOLVES = new ArrayDeque<>();
    private static final ArrayDeque<GushStream> STREAMS = new ArrayDeque<>();
    private static final RenderType STREAM_LAYER = RenderType.entityCutoutNoCull(MCYukkuri.id("textures/props/body_cavity_white.png"));
    private static final EnumMap<Kind, RenderType> LAYERS = new EnumMap<>(Kind.class);
    static {
        for (var kind : Kind.values()) LAYERS.put(kind, RenderType.entityTranslucent(MCYukkuri.id(kind.texture)));
    }
    /** Urine is drawn in its own pale yellow texture, untinted. */
    private static final int URINE_TINT = 0xFFFFFF;
    private static ClientLevel clientLevel;

    private static final class Fragment {
        Vec3 position;
        Vec velocity;
        final float size;
        /** Prop look of the lump: the leaking species' filling. */
        final String look;
        /** Packed RGB the splat this shard leaves is tinted with. */
        final int tint;
        final int airTicks;
        final boolean vomit;
        final float maxTrace;
        long lastTick;
        int age;
        Fragment(Vec3 position, Vec velocity, float size, String look, int tint, int airTicks, boolean vomit, float maxTrace, long bornTick) {
            this.position = position; this.velocity = velocity; this.size = size; this.look = look; this.tint = tint;
            this.airTicks = airTicks; this.vomit = vomit; this.maxTrace = maxTrace; this.lastTick = bornTick;
        }
    }
    private static final class GushStream {
        final int sourceId;
        final Vec3 origin, forward;
        final float scale, width;
        final boolean small;
        final long born;
        final int maxAge, deepRgb, baseRgb, glossRgb;
        GushStream(int sourceId, Vec3 origin, Vec3 forward, float scale, float width, boolean small,
                   long born, int maxAge, int deepRgb, int baseRgb, int glossRgb) {
            this.sourceId = sourceId; this.origin = origin; this.forward = forward; this.scale = scale;
            this.width = width; this.small = small; this.born = born; this.maxAge = maxAge;
            this.deepRgb = deepRgb; this.baseRgb = baseRgb; this.glossRgb = glossRgb;
        }
    }
    private static final class Trace {
        final Kind kind;
        /** Packed RGB multiplied into the splat texture: white for urine, the species' filling for a filling splat. */
        final int tint;
        Vec3 position;
        float size, yaw;
        long born;
        Trace(Kind kind, int tint, Vec3 position, float size, float yaw, long born) {
            this.kind = kind; this.tint = tint; this.position = position; this.size = size; this.yaw = yaw; this.born = born;
        }
    }

    private static final class PuddleMirror {
        Vec3 position;
        float size, yaw, lifeLeft, drainRate;
        PuddleMirror(Vec3 position, float size, float yaw, float lifeLeft, float drainRate) {
            this.position = position; this.size = size; this.yaw = yaw; this.lifeLeft = lifeLeft; this.drainRate = drainRate;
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
                addTrace(Kind.PUDDLE, URINE_TINT, support, payload.amount(), yaw, payload.startTick());
            }
            return;
        }
        var direction = new Vec(payload.directionX(), payload.directionY(), payload.directionZ());
        // The filling is the leaking individual's own species; a source that is already gone leaves the generic filling.
        String asset = mc.level.getEntity(payload.sourceId()) instanceof YukkuriView entity ? entity.assetId() : null;
        String look = HairWoundAssets.lumpLook(asset);
        int tint = HairWoundAssets.splatTint(asset);
        boolean vomit = BodyEffectLook.isSqueezeVomit(payload.reason());
        boolean fatal = "squeeze_death_vomit".equals(payload.reason());
        int air = BodyEffectLook.airTicks(payload.reason());
        float maxTrace = BodyEffectLook.maxTraceSize(payload.reason());
        var origin = new Vec3(payload.x(), payload.y(), payload.z());
        long nowTick = mc.level.getGameTime();
        boolean smallGripped = payload.scale() < 0.45f && PlayerHandPoseClient.activeGripArm(payload.sourceId()) != null;
        Vec3 camPos = smallGripped ? mc.gameRenderer.getMainCamera().getPosition() : Vec3.ZERO;
        Vec3 toCam = smallGripped ? camPos.subtract(origin) : Vec3.ZERO;
        double toCamLen = smallGripped ? Math.hypot(toCam.x, toCam.z) : 0.0;
        double cx = toCamLen > 1e-4 ? toCam.x / toCamLen : 0.0, cz = toCamLen > 1e-4 ? toCam.z / toCamLen : 0.0;
        for (var shard : BodyEffectLook.shards(payload.sourceId(), payload.startTick(), payload.reason(),
                payload.amount(), payload.scale(), direction, 64 - FRAGMENTS.size())) {
            var vel = shard.velocity();
            if (smallGripped && toCamLen > 1e-4) {
                // Keep baby lumps at the hand's distance or beyond — never flying toward the camera lens.
                double toward = vel.x() * cx + vel.z() * cz;
                if (toward > 0.0) vel = new Vec(vel.x() - cx * toward, vel.y(), vel.z() - cz * toward);
            }
            FRAGMENTS.addLast(new Fragment(origin, vel, shard.size(), look, tint, air, vomit, maxTrace, nowTick));
        }
        if (vomit) {
            var core = HairWoundAssets.coreColourFor(asset);
            var deep = HairWoundAssets.deepFillingFor(asset);
            int baseRgb = (Math.clamp(Math.round(core.x), 0, 255) << 16) | (Math.clamp(Math.round(core.y), 0, 255) << 8) | Math.clamp(Math.round(core.z), 0, 255);
            int deepRgb = (Math.clamp(Math.round(deep.x), 0, 255) << 16) | (Math.clamp(Math.round(deep.y), 0, 255) << 8) | Math.clamp(Math.round(deep.z), 0, 255);
            int gr = Math.min(255, Math.round(core.x) + (255 - Math.round(core.x)) / 3);
            int gg = Math.min(255, Math.round(core.y) + (255 - Math.round(core.y)) / 3);
            int gb = Math.min(255, Math.round(core.z) + (255 - Math.round(core.z)) / 3);
            int glossRgb = (Math.clamp(gr, 0, 255) << 16) | (Math.clamp(gg, 0, 255) << 8) | Math.clamp(gb, 0, 255);
            var fwd = new Vec3(payload.directionX(), 0, payload.directionZ());
            if (fwd.lengthSqr() < 1e-6) fwd = new Vec3(0, 0, 1); else fwd = fwd.normalize();
            boolean small = payload.scale() < 0.45f;
            float gScale = small ? payload.scale() : Math.max(0.55f, Math.min(1.4f, payload.scale()));
            Vec3 streamOrigin = small ? origin : origin.add(0, 0.09 * gScale, 0);
            // Baby stream starts right at her mouth and is mouth-wide in blocks (~0.024 half-width at scale 0.25).
            float streamW = small ? Math.clamp(payload.scale() * 0.095f, 0.018f, 0.036f) : (fatal ? 0.11f : 0.08f);
            int streamAge = fatal ? 34 : 24;
            STREAMS.addLast(new GushStream(payload.sourceId(), streamOrigin, fwd, gScale, streamW, small, nowTick, streamAge, deepRgb, baseRgb, glossRgb));
            if (fatal) {
                var ground = grounded(mc, origin, Kind.FILLING);
                if (ground != null) addTrace(Kind.FILLING, tint, ground.add(fwd.scale(0.18)), 0.72f, 0, payload.startTick(), 1.15f);
            }
        }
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
                    addTrace(Kind.FILLING, fragment.tint, hit.getLocation().add(0, BodyEffectLook.FLOOR_LIFT, 0),
                            fragment.vomit ? fragment.size * 1.45f : fragment.size, 0, now, fragment.maxTrace);
                it.remove();
                continue;
            }
            fragment.position = next;
            fragment.velocity = BodyEffectLook.nextVelocity(velocity, fragment.vomit);
            if (++fragment.age >= fragment.airTicks) {
                var support = grounded(mc, fragment.position, Kind.FILLING);
                if (support != null) addTrace(Kind.FILLING, fragment.tint, support,
                        fragment.vomit ? fragment.size * 1.45f : fragment.size, 0, now, fragment.maxTrace);
                it.remove();
            }
        }
        STREAMS.removeIf(s -> now - s.born >= s.maxAge);
        TRACES.removeIf(trace -> now - trace.born >= trace.kind.lifetime);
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

    private static void addTrace(Kind kind, int tint, Vec3 position, float size, float yaw, long now) {
        addTrace(kind, tint, position, size, yaw, now, 0.6f);
    }

    private static void addTrace(Kind kind, int tint, Vec3 position, float size, float yaw, long now, float maxTrace) {
        for (var it = TRACES.iterator(); it.hasNext();) {
            var trace = it.next();
            if (trace.kind != kind || trace.tint != tint || !BodyEffectLook.touches(
                    new Vec(trace.position.x, trace.position.y, trace.position.z), new Vec(position.x, position.y, position.z))) continue;
            trace.position = trace.position.scale(.5).add(position.scale(.5));
            trace.size = BodyEffectLook.mergedSize(trace.size, size, maxTrace);
            trace.born = now;
            // Refresh insertion order too, so the recently extended puddle is not pressure-evicted.
            it.remove(); TRACES.addLast(trace);
            return;
        }
        long chunk = chunk(position);
        while (tracesIn(chunk) >= MAX_PER_CHUNK) removeOldestIn(chunk);
        while (TRACES.size() >= MAX_TRACES) TRACES.removeFirst();
        TRACES.addLast(new Trace(kind, tint, position, BodyEffectLook.traceSize(size, maxTrace), yaw, now));
    }

    /** A short shard that did not hit a wall still settles on the first visible support below it. */
    private static Vec3 grounded(Minecraft mc, Vec3 position, Kind kind) {
        if (mc.level == null || mc.player == null) return null;
        boolean puddle = kind == Kind.PUDDLE;
        var hit = mc.level.clip(new ClipContext(position.add(0, .01, 0), position.add(0, puddle ? -4 : -1.5, 0),
                ClipContext.Block.COLLIDER, puddle ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE, mc.player));
        if (puddle && !mc.level.getFluidState(hit.getBlockPos()).isEmpty()) return null;
        return hit.getType() == HitResult.Type.MISS || hit.getDirection() != Direction.UP ? null
                : hit.getLocation().add(0, BodyEffectLook.FLOOR_LIFT, 0);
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
        if (mc.level == null || TRACES.isEmpty() && PUDDLES.isEmpty() && FRAGMENTS.isEmpty() && STREAMS.isEmpty()) return;
        PoseStack pose = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (Kind kind : Kind.values()) renderTraces(kind, mc.level, pose, camera, buffers);
        if (!PUDDLES.isEmpty()) renderPuddles(mc.level, pose, camera, buffers);
        if (!STREAMS.isEmpty()) renderStreams(mc.level, pose, camera, partialTick, buffers);
        for (var fragment : FRAGMENTS) {
            int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(fragment.position));
            pose.pushPose();
            pose.translate(fragment.position.x - camera.x, fragment.position.y - camera.y, fragment.position.z - camera.z);
            pose.scale(fragment.size, fragment.size, fragment.size);
            PropModels.renderAs("core_filling", fragment.look, pose, buffers, light, 0);
            pose.popPose();
        }
        buffers.endBatch();
    }

    private static void renderTraces(Kind kind, ClientLevel level, PoseStack pose, Vec3 camera, MultiBufferSource buffers) {
        VertexConsumer splats = null;
        long now = level.getGameTime();
        for (var trace : TRACES) {
            if (trace.kind != kind) continue;
            long age = now - trace.born;
            int alpha = kind.alpha(age);
            if (alpha == 0) continue;
            if (splats == null) splats = buffers.getBuffer(LAYERS.get(kind));
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(trace.position));
            pose.pushPose();
            pose.translate(trace.position.x - camera.x, trace.position.y - camera.y, trace.position.z - camera.z);
            if (kind == Kind.PUDDLE) pose.mulPose(Axis.YP.rotation(trace.yaw));
            splat(pose.last().pose(), splats, trace.size, trace.tint, alpha, light);
            pose.popPose();
        }
    }

    private static void renderPuddles(ClientLevel level, PoseStack pose, Vec3 camera, MultiBufferSource buffers) {
        VertexConsumer splats = null;
        for (var p : PUDDLES.values()) {
            int alpha = UrinePuddleMath.alpha(p.lifeLeft);
            if (alpha == 0) continue;
            if (splats == null) splats = buffers.getBuffer(LAYERS.get(Kind.PUDDLE));
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(p.position));
            pose.pushPose();
            pose.translate(p.position.x - camera.x, p.position.y - camera.y, p.position.z - camera.z);
            pose.mulPose(Axis.YP.rotation(p.yaw));
            splat(pose.last().pose(), splats, p.size, URINE_TINT, alpha, light);
            pose.popPose();
        }
    }

    private static void splat(Matrix4f matrix, VertexConsumer out, float size, int tint, int a, int light) {
        float x = BodyEffectLook.halfX(size), z = BodyEffectLook.halfZ(size);
        for (int i = 0; i < 12; i++) {
            float ax = BodyEffectLook.rimX(i), az = BodyEffectLook.rimZ(i);
            float bx = BodyEffectLook.rimX(i + 1), bz = BodyEffectLook.rimZ(i + 1);
            vertex(matrix, out, 0, 0, 0, .5f, .5f, tint, a, light);
            vertex(matrix, out, x * ax, 0, z * az, .5f + .5f * ax, .5f + .5f * az, tint, a, light);
            vertex(matrix, out, x * bx, 0, z * bz, .5f + .5f * bx, .5f + .5f * bz, tint, a, light);
            vertex(matrix, out, 0, 0, 0, .5f, .5f, tint, a, light);
        }
    }
    private static void vertex(Matrix4f matrix, VertexConsumer out, float x, float y, float z, float u, float v, int tint, int alpha, int light) {
        out.addVertex(matrix, x, y, z).setColor(tint >> 16 & 255, tint >> 8 & 255, tint & 255, alpha).setUv(u, v).setOverlay(0).setLight(light).setNormal(0, 1, 0);
    }

    public static void unload(LevelEvent.Unload event) { if (event.getLevel() == clientLevel) clear(); }
    private static void resetFor(ClientLevel level) { if (clientLevel != level) { clear(); clientLevel = level; } }
    private static void renderStreams(ClientLevel level, PoseStack pose, Vec3 camera, float partialTick, MultiBufferSource buffers) {
        var out = buffers.getBuffer(STREAM_LAYER);
        var mat = pose.last().pose();
        long now = level.getGameTime();
        for (var s : STREAMS) {
            int sAge = (int) Math.max(0L, now - s.born);
            if (s.small) {
                renderBabyStream(level, s, sAge, partialTick, mat, camera, out);
                continue;
            }
            float life = 1f - (float) sAge / s.maxAge;
            float reach = Math.min(1f, (sAge + 2f) / 6f) * (0.58f + 0.46f * s.scale);
            float drop = reach * (0.62f + 0.65f * (1f - life));
            var right = new Vec3(-s.forward.z, 0, s.forward.x);
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(s.origin));
            int segs = 7;
            for (int i = 0; i < segs; i++) {
                float u0 = (float) i / segs, u1 = (float) (i + 1) / segs;
                float w0 = s.width * life * (0.85f + 0.5f * (float) Math.sin(u0 * Math.PI));
                float w1 = s.width * life * (0.85f + 0.5f * (float) Math.sin(u1 * Math.PI));
                var p0 = s.origin.add(s.forward.scale(reach * u0)).add(0, -drop * u0 * u0, 0).subtract(camera);
                var p1 = s.origin.add(s.forward.scale(reach * u1)).add(0, -drop * u1 * u1, 0).subtract(camera);
                int rgb = (i & 1) == 0 ? s.baseRgb : s.deepRgb;
                var a0 = p0.add(right.scale(-w0)); var b0 = p0.add(right.scale(w0));
                var a1 = p1.add(right.scale(-w1)); var b1 = p1.add(right.scale(w1));
                vertex(mat, out, (float) a0.x, (float) a0.y, (float) a0.z, .5f, .5f, rgb, 255, light);
                vertex(mat, out, (float) b0.x, (float) b0.y, (float) b0.z, .5f, .5f, rgb, 255, light);
                vertex(mat, out, (float) b1.x, (float) b1.y, (float) b1.z, .5f, .5f, rgb, 255, light);
                vertex(mat, out, (float) a1.x, (float) a1.y, (float) a1.z, .5f, .5f, rgb, 255, light);
                // Cross-ribbon so the string reads solidly from front AND side views.
                var c0 = p0.add(0, -w0, 0); var d0 = p0.add(0, w0, 0);
                var c1 = p1.add(0, -w1, 0); var d1 = p1.add(0, w1, 0);
                int rgb2 = i < 2 ? s.glossRgb : s.baseRgb;
                vertex(mat, out, (float) c0.x, (float) c0.y, (float) c0.z, .5f, .5f, rgb2, 255, light);
                vertex(mat, out, (float) d0.x, (float) d0.y, (float) d0.z, .5f, .5f, rgb2, 255, light);
                vertex(mat, out, (float) d1.x, (float) d1.y, (float) d1.z, .5f, .5f, rgb2, 255, light);
                vertex(mat, out, (float) c1.x, (float) c1.y, (float) c1.z, .5f, .5f, rgb2, 255, light);
            }
        }
    }

    /** Exact rendered mouth world position matching YukkuriRenderer's warp, puff, collapse, sag, lean, scale, and yaw order. */
    private static Vec3 liveMouthWorld(YukkuriEntity y, float partialTick) {
        var model = YukkuriModel.get(y.assetId());
        var frame = model.squeezeFrame();
        var pt = new Vector3f(MouthPlacement.anchor(y));
        var st = SqueezeClient.state(y, partialTick);
        if (st.active()) st.warp(frame, pt);
        float cheek = y.squeezeCheekFill();
        if (cheek > 0.02f) SqueezeDeform.applyCheekPuff(frame, cheek, pt);
        boolean dyingGrip = (y.visibleSigns() & BodySigns.DYING) != 0 && y.contactPose().equals("GRIP");
        if (dyingGrip) SqueezeDeform.applyCollapse(frame, pt);
        // Step slightly outside the mouth opening along model -Z so lip triangles never clip the start of the stream.
        pt.z -= 0.35f;
        pt.mul(1f / 16f);
        boolean open = false;
        if (!y.profile().houseBody()) {
            for (var w : y.visibleWounds()) if (BodySigns.open(w)) { open = true; break; }
        }
        float health = y.getMaxHealth() <= 0 ? 1f : y.getHealth() / y.getMaxHealth();
        pt.mul(BodySigns.sagWidth(health, open), BodySigns.sagHeight(health, open), BodySigns.sagWidth(health, open));
        boolean held = y.contactPose().equals("LIFT") || y.contactPose().equals("GRIP");
        float maxLean = held ? LookUp.MOST : model.maxLean(y.hasVisibleAccessory(), y.visibleHairLoss());
        float lean = LookUp.lean(y, held, maxLean, partialTick);
        if (lean != 0f) {
            float mid = held ? model.bodyCenterY() : 0f;
            pt.y -= mid;
            new Quaternionf().rotationX((float) Math.toRadians(lean)).transform(pt);
            pt.y += held ? mid : model.leanLift(lean);
        }
        pt.mul(y.growthScale() * y.getScale());
        float bodyYaw = Mth.lerp(partialTick, y.yBodyRotO, y.yBodyRot);
        new Quaternionf().rotationY((float) Math.toRadians(180f - bodyYaw)).transform(pt);
        return y.getPosition(partialTick).add(pt.x, pt.y, pt.z);
    }

    /** Smooth Catmull-Rom interpolation along the arm-draped baby gush control points (no sharp piecewise elbows). */
    private static Vec3 samplePath(Vec3[] pts, float u) {
        int n = pts.length - 1;
        float f = Math.clamp(u, 0f, 1f) * n;
        int i = Math.min(n - 1, (int) f);
        float t = f - i;
        Vec3 p0 = pts[Math.max(0, i - 1)];
        Vec3 p1 = pts[i];
        Vec3 p2 = pts[i + 1];
        Vec3 p3 = pts[Math.min(n, i + 2)];
        double t2 = t * t, t3 = t2 * t;
        double x = 0.5 * ((2 * p1.x) + (-p0.x + p2.x) * t + (2 * p0.x - 5 * p1.x + 4 * p2.x - p3.x) * t2 + (-p0.x + 3 * p1.x - 3 * p2.x + p3.x) * t3);
        double y = 0.5 * ((2 * p1.y) + (-p0.y + p2.y) * t + (2 * p0.y - 5 * p1.y + 4 * p2.y - p3.y) * t2 + (-p0.y + 3 * p1.y - 3 * p2.y + p3.y) * t3);
        double z = 0.5 * ((2 * p1.z) + (-p0.z + p2.z) * t + (2 * p0.z - 5 * p1.z + 4 * p2.z - p3.z) * t2 + (-p0.z + 3 * p1.z - 3 * p2.z + p3.z) * t3);
        return new Vec3(x, y, z);
    }

    /** Keep a falling point strictly clear of the gripping forearm cross-section along the chosen outward edge axis. */
    private static Vec3 pushClearOfArm(Vec3 worldPt, PlayerHandPoseClient.GripArm arm, Quaternionf invTurn,
                                       int edgeAxis, float edgeSign, float clearance) {
        var rel = worldPt.subtract(arm.origin);
        var loc = invTurn.transform(new Vector3f((float) rel.x, (float) rel.y, (float) rel.z));
        if (loc.y <= arm.tipY + clearance) {
            boolean inX = Math.abs(loc.x) < arm.halfX + clearance;
            boolean inZ = Math.abs(loc.z) < arm.halfZ + clearance;
            if (inX && inZ) {
                if (edgeAxis == 0) loc.x = edgeSign * (arm.halfX + clearance);
                else loc.z = edgeSign * (arm.halfZ + clearance);
                arm.turn.transform(loc);
                return arm.origin.add(loc.x, loc.y, loc.z);
            }
        }
        return worldPt;
    }

    /**
     * Baby mouth stream in true block scale: anchored live at the exact warped mouth, drapes across the supporting hand's
     * upper cap and over its viewer-facing edge before falling down clear of the forearm across ~1.2s with deep/base/gloss shading.
     */
    private static void renderBabyStream(ClientLevel level, GushStream s, int sAge, float partialTick,
                                         Matrix4f mat, Vec3 camera, VertexConsumer out) {
        Vec3 mouth = s.origin;
        if (level.getEntity(s.sourceId) instanceof YukkuriEntity y && y.isAlive()) {
            mouth = liveMouthWorld(y, partialTick);
        }
        float t = Math.clamp((float) sAge / s.maxAge, 0f, 1f);
        float widthCurve = t < 0.20f ? (0.65f + 0.60f * (t / 0.20f))
                : t < 0.58f ? (1.25f - 0.30f * ((t - 0.20f) / 0.38f) + 0.08f * (float) Math.sin(sAge * 1.4f))
                : t < 0.85f ? (0.95f - 0.67f * ((t - 0.58f) / 0.27f))
                : Math.max(0f, 0.28f * (1f - (t - 0.85f) / 0.15f));
        float pour = Math.min(1f, (sAge + 1f) / 6f);
        var gripArm = PlayerHandPoseClient.activeGripArm(s.sourceId);
        Vec3[] path;
        if (gripArm != null) {
            var invTurn = new Quaternionf(gripArm.turn).conjugate();
            var toEye = camera.subtract(mouth);
            var toEyeHoriz = new Vec3(toEye.x, 0, toEye.z);
            if (toEyeHoriz.lengthSqr() > 1e-6) toEyeHoriz = toEyeHoriz.normalize();
            // Pick the wrist cap side facing the viewer/downward so the stream runs across the visible top edge and drops clear.
            int[][] cands = {{0, 1}, {0, -1}, {2, 1}, {2, -1}};
            int edgeAxis = 2; float edgeSign = 1f; double best = Double.NEGATIVE_INFINITY;
            for (var c : cands) {
                var lv = c[0] == 0 ? new Vector3f(c[1], 0f, 0f) : new Vector3f(0f, 0f, c[1]);
                gripArm.turn.transform(lv);
                double score = (lv.x * toEyeHoriz.x + lv.z * toEyeHoriz.z) * 0.72 + (-lv.y) * 0.28;
                if (score > best) { best = score; edgeAxis = c[0]; edgeSign = c[1]; }
            }
            var mRel = mouth.subtract(gripArm.origin);
            var mLoc = invTurn.transform(new Vector3f((float) mRel.x, (float) mRel.y, (float) mRel.z));
            float lift = 0.009f;
            float edgeOut = 0.011f;
            float capX = Math.clamp(mLoc.x, -gripArm.halfX + 0.015f, gripArm.halfX - 0.015f);
            float capZ = Math.clamp(mLoc.z, -gripArm.halfZ + 0.015f, gripArm.halfZ - 0.015f);
            float eX = edgeAxis == 0 ? edgeSign * (gripArm.halfX + edgeOut) : capX;
            float eZ = edgeAxis == 2 ? edgeSign * (gripArm.halfZ + edgeOut) : capZ;
            // Land on the upper hand surface near mouth, slide along it to the outer edge, curl over, and fall clear.
            float midX = (capX + eX) * 0.5f;
            float midZ = (capZ + eZ) * 0.5f;
            var pLandLoc = new Vector3f(capX, gripArm.tipY + lift, capZ);
            var pMidLoc = new Vector3f(midX, gripArm.tipY + lift, midZ);
            var pEdgeLoc = new Vector3f(eX, gripArm.tipY + lift * 0.6f, eZ);
            var pBendLoc = new Vector3f(eX, gripArm.tipY - 0.022f, eZ);
            var pLand = gripArm.origin.add(gripArm.turn.transform(pLandLoc).x, pLandLoc.y, pLandLoc.z);
            var pMid = gripArm.origin.add(gripArm.turn.transform(pMidLoc).x, pMidLoc.y, pMidLoc.z);
            var pEdge = gripArm.origin.add(gripArm.turn.transform(pEdgeLoc).x, pEdgeLoc.y, pEdgeLoc.z);
            var pBend = gripArm.origin.add(gripArm.turn.transform(pBendLoc).x, pBendLoc.y, pBendLoc.z);
            float dropTail = 0.24f + 0.14f * t;
            var pDrop1 = pushClearOfArm(pBend.add(0, -dropTail * 0.35, 0), gripArm, invTurn, edgeAxis, edgeSign, edgeOut);
            var pDrop2 = pushClearOfArm(pBend.add(0, -dropTail * 0.70, 0), gripArm, invTurn, edgeAxis, edgeSign, edgeOut);
            var pDrop3 = pushClearOfArm(pBend.add(0, -dropTail, 0), gripArm, invTurn, edgeAxis, edgeSign, edgeOut);
            var pArch = mouth.lerp(pLand, 0.5).add(0, 0.004, 0);
            path = new Vec3[]{mouth, pArch, pLand, pMid, pEdge, pBend, pDrop1, pDrop2, pDrop3};
        } else {
            float drop = (0.44f + 0.26f * t) * pour;
            var toEye = camera.subtract(mouth);
            double eyeHoriz = Math.hypot(toEye.x, toEye.z);
            double fwdDotEye = eyeHoriz < 1e-4 ? 0.0 : (s.forward.x * toEye.x + s.forward.z * toEye.z) / eyeHoriz;
            float maxFwd = fwdDotEye > 0.25 ? 0.015f : 0.055f;
            path = new Vec3[9];
            for (int i = 0; i < 9; i++) {
                float u = i / 8f;
                path[i] = mouth.add(s.forward.scale(maxFwd * Math.min(1f, u * 2.5f))).add(0, -drop * Math.pow(u, 1.15), 0);
            }
        }
        int light = LevelRenderer.getLightColor(level, BlockPos.containing(mouth));
        int segs = 16;
        if (widthCurve > 0.02f) {
            for (int i = 0; i < segs; i++) {
                float u0 = (float) i / segs * pour, u1 = (float) (i + 1) / segs * pour;
                if (u1 - u0 < 1e-4f) continue;
                float f0 = (float) i / segs, f1 = (float) (i + 1) / segs;
                float taper0 = i == 0 ? 0.85f : (0.94f + 0.16f * (float) Math.sin(f0 * Math.PI) - 0.26f * f0);
                float taper1 = 0.94f + 0.16f * (float) Math.sin(f1 * Math.PI) - 0.26f * f1;
                float w0 = s.width * widthCurve * Math.max(0.25f, taper0);
                float w1 = s.width * widthCurve * Math.max(0.25f, taper1);
                var p0 = samplePath(path, u0).subtract(camera);
                var p1 = samplePath(path, u1).subtract(camera);
                var tan = p1.subtract(p0);
                var toCam = p0.add(p1).scale(-0.5);
                var side = tan.cross(toCam);
                if (side.lengthSqr() < 1e-8) side = new Vec3(-s.forward.z, 0, s.forward.x);
                else side = side.normalize();
                var toward = toCam.lengthSqr() < 1e-8 ? s.forward : toCam.normalize();
                // Cylindrical shading across the width (deep edges, base mid, gloss highlight) without horizontal zebra bands.
                var a0 = p0.add(side.scale(-w0)); var b0 = p0.add(side.scale(w0));
                var a1 = p1.add(side.scale(-w1)); var b1 = p1.add(side.scale(w1));
                vertex(mat, out, (float) a0.x, (float) a0.y, (float) a0.z, .5f, .5f, s.deepRgb, 255, light);
                vertex(mat, out, (float) b0.x, (float) b0.y, (float) b0.z, .5f, .5f, s.baseRgb, 255, light);
                vertex(mat, out, (float) b1.x, (float) b1.y, (float) b1.z, .5f, .5f, s.baseRgb, 255, light);
                vertex(mat, out, (float) a1.x, (float) a1.y, (float) a1.z, .5f, .5f, s.deepRgb, 255, light);
                float gw0 = w0 * 0.42f, gw1 = w1 * 0.42f;
                int rgb2 = i < 6 ? s.glossRgb : s.baseRgb;
                var lift = toward.scale(0.002);
                var c0 = p0.add(lift).add(side.scale(-gw0)); var d0 = p0.add(lift).add(side.scale(gw0));
                var c1 = p1.add(lift).add(side.scale(-gw1)); var d1 = p1.add(lift).add(side.scale(gw1));
                vertex(mat, out, (float) c0.x, (float) c0.y, (float) c0.z, .5f, .5f, rgb2, 255, light);
                vertex(mat, out, (float) d0.x, (float) d0.y, (float) d0.z, .5f, .5f, rgb2, 255, light);
                vertex(mat, out, (float) d1.x, (float) d1.y, (float) d1.z, .5f, .5f, rgb2, 255, light);
                vertex(mat, out, (float) c1.x, (float) c1.y, (float) c1.z, .5f, .5f, rgb2, 255, light);
            }
        }
        if (t >= 0.58f) {
            float dt = (t - 0.58f) / 0.42f;
            for (int k = 0; k < 2; k++) {
                float u = Math.min(1f, 0.30f + dt * (0.70f + 0.14f * k) - k * 0.18f);
                float r = s.width * (0.55f - 0.20f * k) * (1f - dt * 0.4f);
                var pc = samplePath(path, u).subtract(camera);
                var pNext = samplePath(path, Math.min(1f, u + 0.04f)).subtract(camera);
                var tan = pNext.subtract(pc);
                if (tan.lengthSqr() < 1e-8) tan = new Vec3(0, -1, 0); else tan = tan.normalize();
                var side = tan.cross(pc.scale(-1));
                if (side.lengthSqr() < 1e-8) side = new Vec3(-s.forward.z, 0, s.forward.x); else side = side.normalize();
                var l = pc.add(side.scale(-r)); var ri = pc.add(side.scale(r));
                var upD = tan.scale(-r * 1.2); var dnD = tan.scale(r * 1.2);
                vertex(mat, out, (float) (l.x + upD.x), (float) (l.y + upD.y), (float) (l.z + upD.z), .5f, .5f, s.glossRgb, 255, light);
                vertex(mat, out, (float) (ri.x + upD.x), (float) (ri.y + upD.y), (float) (ri.z + upD.z), .5f, .5f, s.baseRgb, 255, light);
                vertex(mat, out, (float) (ri.x + dnD.x), (float) (ri.y + dnD.y), (float) (ri.z + dnD.z), .5f, .5f, s.deepRgb, 255, light);
                vertex(mat, out, (float) (l.x + dnD.x), (float) (l.y + dnD.y), (float) (l.z + dnD.z), .5f, .5f, s.deepRgb, 255, light);
            }
        }
    }

    private static void clear() { FRAGMENTS.clear(); TRACES.clear(); PUDDLES.clear(); DISSOLVES.clear(); STREAMS.clear(); clientLevel = null; }
    private BodyEffectsRenderer() {}
}
