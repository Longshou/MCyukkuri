package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

/**
 * The geometry of one remains look, skinned once into model space and replayed every frame. A corpse never changes pose, so the
 * key is only what shapes the mesh (species, fixed cause look, rot stage, hair and headwear); size, squash and tilt are applied by
 * the pose at replay, and light and overlay replace the sentinels recorded at bake time.
 */
final class RemainsBake {
    static final int LIGHT = 0x00ABCDEF, OVERLAY = 0x00123456;
    private static final int MAX_BAKES = 96;
    private static final Map<Object, RemainsBake> BAKES = new BoundedRenderCache<>(MAX_BAKES);
    private static boolean timing;
    private static long frameNanos, windowStart, bakeNanos;
    private static int frames, bakes;

    static void reload() { BAKES.clear(); }


    /** One frame's remains replays; the optional readout reports the per-window cost when woundPerfLog is on. */
    static RemainsBake get(Object key, java.util.function.Consumer<MultiBufferSource> builder) {
        var hit = BAKES.get(key);
        if (hit != null) return hit;
        long start = System.nanoTime();
        var recorder = new Recorder();
        builder.accept(recorder);
        hit = new RemainsBake(recorder);
        BAKES.put(key, hit);
        bakeNanos += System.nanoTime() - start;
        bakes++;
        return hit;
    }

    private final RenderType[] types;
    private final Track[] tracks;
    private RemainsBake(Recorder recorder) {
        types = recorder.tracks.keySet().toArray(new RenderType[0]);
        tracks = recorder.tracks.values().toArray(new Track[0]);
    }

    /** Emit the baked vertices under the current pose; only transforms and copies, no skinning. */
    void replay(PoseStack stack, MultiBufferSource buffers, int light, int overlay) {
        long start = ClientConfig.woundPerfLog() ? System.nanoTime() : 0;
        var last = stack.last();
        for (int t = 0; t < tracks.length; t++) {
            var track = tracks[t];
            var out = buffers.getBuffer(types[t]);
            for (int v = 0; v < track.count; v++) {
                int f = v * 8, i = v * 3;
                int color = track.ints[i], lit = track.ints[i + 1], over = track.ints[i + 2];
                out.addVertex(last.pose(), track.floats[f], track.floats[f + 1], track.floats[f + 2])
                        .setColor(color >>> 24 & 255, color >>> 16 & 255, color >>> 8 & 255, color & 255)
                        .setUv(track.floats[f + 3], track.floats[f + 4])
                        .setOverlay(over == OVERLAY ? overlay : over)
                        .setLight(lit == LIGHT ? light : lit)
                        .setNormal(last, track.floats[f + 5], track.floats[f + 6], track.floats[f + 7]);
            }
        }
        if (start != 0) report(System.nanoTime() - start);
    }

    private static void report(long nanos) {
        frameNanos += nanos;
        frames++;
        long now = System.nanoTime();
        if (windowStart == 0) windowStart = now;
        if (now - windowStart >= 5_000_000_000L) {
            org.slf4j.LoggerFactory.getLogger("MCYukkuri/render").info("[render] remains replays={} replayMs/total={} bakes={} bakeMs={}",
                    frames, String.format("%.2f", frameNanos / 1e6), bakes, String.format("%.2f", bakeNanos / 1e6));
            frameNanos = bakeNanos = 0; frames = bakes = 0; windowStart = now;
        }
    }

    private static final class Track {
        float[] floats = new float[8 * 256];
        int[] ints = new int[3 * 256];
        int count;
        void next() {
            if ((count + 1) * 8 > floats.length) { floats = Arrays.copyOf(floats, floats.length * 2); ints = Arrays.copyOf(ints, ints.length * 2); }
            count++;
        }
    }

    private static final class Recorder implements MultiBufferSource {
        final Map<RenderType, Track> tracks = new LinkedHashMap<>();
        final Map<RenderType, Writer> writers = new java.util.HashMap<>();
        @Override public VertexConsumer getBuffer(RenderType type) {
            return writers.computeIfAbsent(type, k -> new Writer(tracks.computeIfAbsent(k, x -> new Track())));
        }
    }

    private static final class Writer implements VertexConsumer {
        private final Track track;
        Writer(Track track) { this.track = track; }
        private int v() { return track.count - 1; }
        @Override public VertexConsumer addVertex(float x, float y, float z) {
            track.next();
            int f = v() * 8, i = v() * 3;
            track.floats[f] = x; track.floats[f + 1] = y; track.floats[f + 2] = z;
            track.ints[i] = -1; track.ints[i + 1] = LIGHT; track.ints[i + 2] = OVERLAY;
            return this;
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            track.ints[v() * 3] = (r & 255) << 24 | (g & 255) << 16 | (b & 255) << 8 | a & 255;
            return this;
        }
        @Override public VertexConsumer setUv(float u, float w) { track.floats[v() * 8 + 3] = u; track.floats[v() * 8 + 4] = w; return this; }
        @Override public VertexConsumer setUv1(int u, int w) { track.ints[v() * 3 + 2] = u & 0xFFFF | w << 16; return this; }
        @Override public VertexConsumer setUv2(int u, int w) { track.ints[v() * 3 + 1] = u & 0xFFFF | w << 16; return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) {
            int f = v() * 8; track.floats[f + 5] = x; track.floats[f + 6] = y; track.floats[f + 7] = z;
            return this;
        }
    }
}
