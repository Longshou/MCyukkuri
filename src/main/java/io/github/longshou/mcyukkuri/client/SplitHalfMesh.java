package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.pose.SplitMesh;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.slf4j.LoggerFactory;

/**
 * Cached runtime two-half baked geometry for F14/G8 self-offering bodies (living {@code 2.2-4.0 s} cleave and {@code offered} remains).
 *
 * <p>Each {@link BakeKey} is skinned (body, hair, face, and headwear together), clipped along {@code x = bodyCenterX}, capped
 * (outer dough rim, unit-depth inner cavity wall, filling annulus, and halved central core disc), and indexed with lower convex
 * ground-contact hulls ONCE and cached in a bounded LRU cache. Per-frame rendering performs zero geometry rebuilds and zero
 * allocations: only pose transforms and vertex replays.</p>
 */
final class SplitHalfMesh {
    private static final int MAX_BAKES = 64;
    private static final Map<BakeKey, SplitHalfMesh> BAKES = new BoundedRenderCache<>(MAX_BAKES);
    private static final Map<YukkuriView, Integer> PUFF_STAGE = new WeakHashMap<>();
    private static long frameNanos, windowStart, bakeNanos;
    private static int frames, bakes;

    record BakeKey(String asset, RemainsAssets.Look look, YukkuriModel.RemainsInputs shape) {}

    static void reload() {
        BAKES.clear();
        PUFF_STAGE.clear();
    }

    /** Elapsed seconds of the living F14 self-offering split beat, or negative when not splitting. */
    static float offerSplitElapsed(String action, float clock) {
        return YukkuriAction.OFFER_SPLIT.id().equals(action) ? clock : -1f;
    }

    static SplitHalfMesh get(String asset, RemainsAssets.Look look, YukkuriModel.RemainsInputs shape) {
        var key = new BakeKey(asset, look, shape);
        var hit = BAKES.get(key);
        if (hit != null) return hit;
        long start = System.nanoTime();
        hit = bake(key);
        BAKES.put(key, hit);
        bakeNanos += System.nanoTime() - start;
        bakes++;
        return hit;
    }

    private final String asset;
    private final RenderType[] leftTypes, rightTypes;
    private final SplitMesh.Track[] leftTracks, rightTracks;
    private final SplitMesh.BodySplit body;
    private final float[] contactScratch = new float[2];

    private SplitHalfMesh(String asset,
                          RenderType[] leftTypes, SplitMesh.Track[] leftTracks,
                          RenderType[] rightTypes, SplitMesh.Track[] rightTracks,
                          SplitMesh.BodySplit body) {
        this.asset = asset;
        this.leftTypes = leftTypes;
        this.leftTracks = leftTracks;
        this.rightTypes = rightTypes;
        this.rightTracks = rightTracks;
        this.body = body;
    }

    private static SplitHalfMesh bake(BakeKey key) {
        var model = YukkuriModel.get(key.asset());
        float planeX = model.bodyCenterX();
        var bodyRec = new Recorder();
        var surfaceBuf = new RawTrack();
        var surfaceWriter = new Writer(surfaceBuf);
        var origin = new PoseStack();

        model.renderRemainsSplit(key, key.shape(), key.look(), origin,
                bodyRec.getBuffer(RenderType.entityCutoutNoCull(key.look().texture())),
                bodyRec, surfaceWriter, RemainsBake.LIGHT, RemainsBake.OVERLAY);

        List<RenderType> lTypes = new ArrayList<>(), rTypes = new ArrayList<>();
        List<SplitMesh.Track> lTracks = new ArrayList<>(), rTracks = new ArrayList<>();
        for (var entry : bodyRec.tracks.entrySet()) {
            var raw = entry.getValue();
            if (raw.count == 0) continue;
            var clipped = SplitMesh.clipTrack(raw.floats, raw.ints, raw.count, planeX);
            if (clipped.left().vertexCount() > 0) {
                lTypes.add(entry.getKey());
                lTracks.add(clipped.left());
            }
            if (clipped.right().vertexCount() > 0) {
                rTypes.add(entry.getKey());
                rTracks.add(clipped.right());
            }
        }

        var bodySplit = SplitMesh.buildBodySplit(surfaceBuf.floats, surfaceBuf.count, planeX);
        return new SplitHalfMesh(key.asset(),
                lTypes.toArray(new RenderType[0]), lTracks.toArray(new SplitMesh.Track[0]),
                rTypes.toArray(new RenderType[0]), rTracks.toArray(new SplitMesh.Track[0]),
                bodySplit);
    }

    /**
     * Replays both halves (body + split headwear) and their cross-section caps (outer rim, scooped inner cavity wall,
     * species-tinted filling annulus, and halved central core disc). Zero geometry rebuilds per frame.
     */
    void renderHalves(RemainsAssets.SplitLook split, float progress,
                      float rLeft, float sxLeft, float syLeft, float szLeft,
                      float rRight, float sxRight, float syRight, float szRight,
                      int rotStage, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        long start = ClientConfig.woundPerfLog() ? System.nanoTime() : 0;
        renderHalf(true, split, progress, rLeft, sxLeft, syLeft, szLeft, rotStage, pose, buffers, light, overlay);
        renderHalf(false, split, progress, rRight, sxRight, syRight, szRight, rotStage, pose, buffers, light, overlay);
        if (start != 0) report(System.nanoTime() - start);
    }

    /** Transforms a model-space point (such as a withered stem root) by the host half's exact pose. */
    Vec3 transformHostAnchor(Vec3 root, RemainsAssets.SplitLook split, boolean left, float progress,
                             float sx, float sy, float sz) {
        float sign = left ? -1f : 1f;
        float rollDeg = -sign * split.halfRollDeg() * progress;
        float shiftX = sign * split.halfDx() * progress;
        SplitMesh.contactAtRoll(left ? body.leftHullXY() : body.rightHullXY(), body.planeX(), rollDeg, contactScratch);
        float contactX = contactScratch[0], minY = contactScratch[1];
        float pivotX = contactX + shiftX;
        float pivotZ = body.centerZ();
        double rad = Math.toRadians(rollDeg);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        double dx = root.x - body.planeX();
        double rx = body.planeX() + dx * cos - root.y * sin;
        double ry = dx * sin + root.y * cos;
        double gx = rx + shiftX;
        double gy = ry - minY;
        return new Vec3(pivotX + (gx - pivotX) * sx, gy * sy, pivotZ + (root.z - pivotZ) * sz);
    }

    private void renderHalf(boolean left, RemainsAssets.SplitLook split, float progress, float r,
                            float sx, float sy, float sz, int rotStage,
                            PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        float sign = left ? -1f : 1f;
        float rollDeg = -sign * split.halfRollDeg() * progress;
        float shiftX = sign * split.halfDx() * progress;
        SplitMesh.contactAtRoll(left ? body.leftHullXY() : body.rightHullXY(), body.planeX(), rollDeg, contactScratch);
        float contactX = contactScratch[0], minY = contactScratch[1];
        float pivotX = contactX + shiftX;
        float pivotZ = body.centerZ();

        pose.pushPose();
        pose.translate(pivotX, 0f, pivotZ);
        pose.scale(sx, sy, sz);
        pose.translate(-pivotX + shiftX, -minY, -pivotZ);
        pose.translate(body.planeX(), 0f, 0f);
        pose.mulPose(Axis.ZP.rotationDegrees(rollDeg));
        pose.translate(-body.planeX(), 0f, 0f);

        replayTracks(left ? leftTypes : rightTypes, left ? leftTracks : rightTracks, pose, buffers, light, overlay);

        var cap = left ? body.leftCap() : body.rightCap();
        float clampedR = Math.clamp(r, 0f, 1f);
        float halfDepth = left ? body.leftHalfDepth() : body.rightHalfDepth();
        float recess = Math.min((1f - clampedR) * split.scoopDepth(), halfDepth * 0.55f);
        boolean empty = clampedR <= split.emptyCutoff();

        // 1. Untinted steamed-manju dough rim ring on the cut plane
        if (cap.rimVertices() > 0) {
            replayFlat(cap.rim(), cap.rimVertices(), pose,
                    buffers.getBuffer(RenderType.entityCutoutNoCull(split.rim())), light, overlay, 255, 255, 255);
        }
        // 2. Unit-depth inner cavity wall stretched to current scoop recess (zero gap between rim and filling/empty cap)
        if (recess > 0.002f && cap.wallVertices() > 0) {
            pose.pushPose();
            pose.translate(body.planeX(), 0f, 0f);
            pose.scale(recess, 1f, 1f);
            replayFlat(cap.wall(), cap.wallVertices(), pose,
                    buffers.getBuffer(RenderType.entityCutoutNoCull(empty ? split.empty() : split.rim())),
                    light, overlay, 255, 255, 255);
            pose.popPose();
        }
        // 3. Recessed interior cross-section cap: species filling annulus + halved central core (中枢馅), or empty dough peel
        if (cap.interiorVertices() > 0 || cap.coreVertices() > 0) {
            pose.pushPose();
            if (recess > 0.0005f) pose.translate(sign * recess, 0f, 0f);
            if (empty) {
                var emptyBuf = buffers.getBuffer(RenderType.entityCutoutNoCull(split.empty()));
                if (cap.interiorVertices() > 0) replayFlat(cap.interior(), cap.interiorVertices(), pose, emptyBuf, light, overlay, 255, 255, 255);
                if (cap.coreVertices() > 0) replayFlat(cap.core(), cap.coreVertices(), pose, emptyBuf, light, overlay, 255, 255, 255);
            } else {
                float rotMul = rotStage == 2 ? 0.65f : rotStage == 1 ? 0.85f : 1f;
                if (cap.interiorVertices() > 0) {
                    Vector3f fill = HairWoundAssets.coreColourFor(asset);
                    int cr = Math.clamp(Math.round(fill.x * rotMul), 0, 255);
                    int cg = Math.clamp(Math.round(fill.y * rotMul), 0, 255);
                    int cb = Math.clamp(Math.round(fill.z * rotMul), 0, 255);
                    replayFlat(cap.interior(), cap.interiorVertices(), pose,
                            buffers.getBuffer(RenderType.entityCutoutNoCull(split.filling())), light, overlay, cr, cg, cb);
                }
                if (cap.coreVertices() > 0) {
                    Vector3f deep = HairWoundAssets.deepFillingFor(asset);
                    int dr = Math.clamp(Math.round(deep.x * rotMul), 0, 255);
                    int dg = Math.clamp(Math.round(deep.y * rotMul), 0, 255);
                    int db = Math.clamp(Math.round(deep.z * rotMul), 0, 255);
                    replayFlat(cap.core(), cap.coreVertices(), pose,
                            buffers.getBuffer(RenderType.entityCutoutNoCull(split.core())), light, overlay, dr, dg, db);
                }
            }
            pose.popPose();
        }
        pose.popPose();
    }

    /** Client-only species-colored filling puff fired once at crack (1.5 s) and once at split handoff (2.2 s). */
    static void emitSplitPuff(YukkuriView entity, float splitElapsed) {
        int want = splitElapsed >= 2.2f ? 2 : splitElapsed >= 1.5f ? 1 : 0;
        if (want == 0) return;
        int prev = PUFF_STAGE.getOrDefault(entity, 0);
        if (prev >= want) return;
        PUFF_STAGE.put(entity, want);

        Vector3f core = HairWoundAssets.coreColourFor(entity.assetId());
        var options = new DustParticleOptions(new Vector3f(core.x / 255f, core.y / 255f, core.z / 255f),
                want == 2 ? 0.95f : 0.65f);
        var level = entity.level();
        float scale = entity.getScale() * entity.growthScale();
        double yaw = Math.toRadians(entity.bodyYaw());
        double sideX = Math.cos(yaw), sideZ = Math.sin(yaw);
        double fwdX = -Math.sin(yaw), fwdZ = Math.cos(yaw);
        double bx = entity.getX(), by = entity.getY(), bz = entity.getZ();
        double h = Math.max(0.25, entity.getBbHeight());
        int count = want == 2 ? 16 : 8;
        for (int i = 0; i < count; i++) {
            double frac = (i + 0.5) / count;
            double yOff = h * (0.15 + 0.78 * frac);
            double fOff = ((((i * 7) % 5) - 2) * 0.08) * scale;
            double sOff = want == 2 ? (((i & 1) == 0 ? 1 : -1) * (0.06 + (i % 3) * 0.04) * scale) : 0.0;
            level.addParticle(options,
                    bx + sideX * sOff + fwdX * fOff,
                    by + yOff,
                    bz + sideZ * sOff + fwdZ * fOff,
                    sideX * sOff * 0.4, 0.03, sideZ * sOff * 0.4);
        }
    }

    private static void replayTracks(RenderType[] types, SplitMesh.Track[] tracks,
                                     PoseStack stack, MultiBufferSource buffers, int light, int overlay) {
        var last = stack.last();
        var pose = last.pose();
        for (int t = 0; t < tracks.length; t++) {
            var track = tracks[t];
            var out = buffers.getBuffer(types[t]);
            float[] floats = track.floats();
            int[] ints = track.ints();
            int count = track.vertexCount();
            for (int v = 0; v < count; v++) {
                int f = v * SplitMesh.FLOATS_PER_VERTEX, i = v * SplitMesh.INTS_PER_VERTEX;
                int color = ints[i], lit = ints[i + 1], over = ints[i + 2];
                out.addVertex(pose, floats[f], floats[f + 1], floats[f + 2])
                        .setColor(color >>> 24 & 255, color >>> 16 & 255, color >>> 8 & 255, color & 255)
                        .setUv(floats[f + 3], floats[f + 4])
                        .setOverlay(over == RemainsBake.OVERLAY ? overlay : over)
                        .setLight(lit == RemainsBake.LIGHT ? light : lit)
                        .setNormal(last, floats[f + 5], floats[f + 6], floats[f + 7]);
            }
        }
    }

    private static void replayFlat(float[] floats, int count, PoseStack stack, VertexConsumer out,
                                   int light, int overlay, int r, int g, int b) {
        var last = stack.last();
        var pose = last.pose();
        for (int v = 0; v < count; v++) {
            int f = v * SplitMesh.FLOATS_PER_VERTEX;
            out.addVertex(pose, floats[f], floats[f + 1], floats[f + 2])
                    .setColor(r, g, b, 255)
                    .setUv(floats[f + 3], floats[f + 4])
                    .setOverlay(overlay)
                    .setLight(light)
                    .setNormal(last, floats[f + 5], floats[f + 6], floats[f + 7]);
        }
    }

    private static void report(long nanos) {
        frameNanos += nanos;
        frames++;
        long now = System.nanoTime();
        if (windowStart == 0) windowStart = now;
        if (now - windowStart >= 5_000_000_000L) {
            LoggerFactory.getLogger("MCYukkuri/render").info("[render] split-halves replays={} replayMs/total={} bakes={} bakeMs={}",
                    frames, String.format("%.2f", frameNanos / 1e6), bakes, String.format("%.2f", bakeNanos / 1e6));
            frameNanos = bakeNanos = 0;
            frames = bakes = 0;
            windowStart = now;
        }
    }

    // ---- lightweight one-shot bake recorder (same layout as RemainsBake) ---------------------------------------------------

    private static final class RawTrack {
        float[] floats = new float[SplitMesh.FLOATS_PER_VERTEX * 256];
        int[] ints = new int[SplitMesh.INTS_PER_VERTEX * 256];
        int count;

        void next() {
            if ((count + 1) * SplitMesh.FLOATS_PER_VERTEX > floats.length) {
                floats = Arrays.copyOf(floats, floats.length * 2);
                ints = Arrays.copyOf(ints, ints.length * 2);
            }
            count++;
        }
    }

    private static final class Recorder implements MultiBufferSource {
        final Map<RenderType, RawTrack> tracks = new LinkedHashMap<>();
        final Map<RenderType, Writer> writers = new java.util.HashMap<>();

        @Override public VertexConsumer getBuffer(RenderType type) {
            return writers.computeIfAbsent(type, k -> new Writer(tracks.computeIfAbsent(k, x -> new RawTrack())));
        }
    }

    private static final class Writer implements VertexConsumer {
        private final RawTrack track;

        Writer(RawTrack track) { this.track = track; }

        private int v() { return track.count - 1; }

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            track.next();
            int f = v() * SplitMesh.FLOATS_PER_VERTEX, i = v() * SplitMesh.INTS_PER_VERTEX;
            track.floats[f] = x; track.floats[f + 1] = y; track.floats[f + 2] = z;
            track.ints[i] = -1; track.ints[i + 1] = RemainsBake.LIGHT; track.ints[i + 2] = RemainsBake.OVERLAY;
            return this;
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            track.ints[v() * SplitMesh.INTS_PER_VERTEX] = (r & 255) << 24 | (g & 255) << 16 | (b & 255) << 8 | a & 255;
            return this;
        }

        @Override public VertexConsumer setUv(float u, float w) {
            int f = v() * SplitMesh.FLOATS_PER_VERTEX;
            track.floats[f + 3] = u; track.floats[f + 4] = w;
            return this;
        }

        @Override public VertexConsumer setUv1(int u, int w) {
            track.ints[v() * SplitMesh.INTS_PER_VERTEX + 2] = u & 0xFFFF | w << 16;
            return this;
        }

        @Override public VertexConsumer setUv2(int u, int w) {
            track.ints[v() * SplitMesh.INTS_PER_VERTEX + 1] = u & 0xFFFF | w << 16;
            return this;
        }

        @Override public VertexConsumer setNormal(float x, float y, float z) {
            int f = v() * SplitMesh.FLOATS_PER_VERTEX;
            track.floats[f + 5] = x; track.floats[f + 6] = y; track.floats[f + 7] = z;
            return this;
        }
    }
}
