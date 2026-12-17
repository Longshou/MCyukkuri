package io.github.longshou.mcyukkuri.client.capture;

import com.mojang.logging.LogUtils;

/** Wall time of a capture by phase, so a slow capture shows where its seconds go. Render thread only. */
final class CaptureProfile {
    static final int FRAME = 0, SHOT = 1, EVALUATE = 2, FINISH = 3, MODEL = 4, BODY = 5, STEP = 6;
    private static final String[] NAMES = {"frame", "shot", "evaluate", "finish", "model", "body", "step"};
    private static final long[] NANOS = new long[NAMES.length];
    private static long frames, began;

    private CaptureProfile() {}

    static void begin() {
        java.util.Arrays.fill(NANOS, 0);
        frames = 0;
        began = System.nanoTime();
    }

    static long now() { return System.nanoTime(); }

    static void add(int phase, long since) { NANOS[phase] += System.nanoTime() - since; }

    static void frame() { frames++; }

    /** One log line: seconds per phase, with the wall clock and render-frame count they sit in. */
    static void report(String scene, int ticks) {
        var line = new StringBuilder();
        for (int i = 0; i < NAMES.length; i++) line.append(' ').append(NAMES[i]).append('=').append(String.format("%.1f", NANOS[i] / 1e9));
        LogUtils.getLogger().info("[capture-profile] scene={} ticks={} render_frames={} wall={}s handler seconds:{}",
                scene, ticks, frames, String.format("%.1f", (System.nanoTime() - began) / 1e9), line);
    }
}
