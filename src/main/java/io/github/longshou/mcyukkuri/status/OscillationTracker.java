package io.github.longshou.mcyukkuri.status;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Pure scalar reversal tracker for observation-only trace emission (no mesh/pose math, no Minecraft imports).
 * Detects look/position axes turning direction >= {@value #MIN_REVERSALS} times within {@value #WINDOW_TICKS} ticks
 * with each swing at least {@code minSwing}.
 */
public final class OscillationTracker {
    public static final int WINDOW_TICKS = 20;
    public static final int MIN_REVERSALS = 4;
    public static final double MIN_ANGLE_DEG = 2.0;
    public static final double MIN_POS_BLOCKS = 0.03;
    private static final int EMIT_COOLDOWN_TICKS = 20;
    private static final int MAX_GAP_TICKS = 5;
    private static final double TELEPORT_BLOCKS = 2.0;
    private static final int HISTORY = 28;

    public record Sample(int dt, double value) {}
    public record Hit(String axis, int reversals, double span, List<Sample> samples) {}

    private static final class Axis {
        final String name;
        final boolean angle;
        final double minSwing;
        final double maxJump;
        final long[] ticks = new long[HISTORY];
        final double[] vals = new double[HISTORY];
        int head, count;
        boolean init;
        long lastTick = Long.MIN_VALUE;
        double unwrapped;
        double lastRaw;
        double extVal;
        long extTick;
        int dir;
        final long[] revTicks = new long[16];
        int revHead, revCount;
        long lastEmit = Long.MIN_VALUE;

        Axis(String name, boolean angle, double minSwing, double maxJump) {
            this.name = name;
            this.angle = angle;
            this.minSwing = minSwing;
            this.maxJump = maxJump;
        }

        private void reset(long tick, double raw) {
            head = count = revHead = revCount = dir = 0;
            init = true;
            lastTick = tick;
            lastRaw = raw;
            unwrapped = raw;
            extVal = raw;
            extTick = tick;
            pushSample(tick, raw);
        }

        private void pushSample(long tick, double val) {
            int idx = (head + count) % HISTORY;
            if (count == HISTORY) {
                head = (head + 1) % HISTORY;
            } else {
                count++;
            }
            ticks[idx] = tick;
            vals[idx] = val;
        }

        private void pushRev(long tick) {
            int idx = (revHead + revCount) % revTicks.length;
            if (revCount == revTicks.length) {
                revHead = (revHead + 1) % revTicks.length;
            } else {
                revCount++;
            }
            revTicks[idx] = tick;
        }

        private void pruneRevs(long tick) {
            while (revCount > 0 && tick - revTicks[revHead] > WINDOW_TICKS) {
                revHead = (revHead + 1) % revTicks.length;
                revCount--;
            }
        }

        Hit update(long tick, double raw) {
            if (!Double.isFinite(raw)) return null;
            if (!init || tick <= lastTick || tick - lastTick > MAX_GAP_TICKS) {
                reset(tick, raw);
                return null;
            }
            double delta = angle ? wrapDegrees(raw - lastRaw) : (raw - lastRaw);
            if (!angle && Math.abs(delta) > maxJump) {
                reset(tick, raw);
                return null;
            }
            lastTick = tick;
            lastRaw = raw;
            unwrapped += delta;
            pushSample(tick, unwrapped);

            if (dir == 0) {
                double d = unwrapped - extVal;
                if (Math.abs(d) >= minSwing) {
                    dir = d > 0 ? 1 : -1;
                    extVal = unwrapped;
                    extTick = tick;
                }
            } else if (dir > 0) {
                if (unwrapped > extVal) {
                    extVal = unwrapped;
                    extTick = tick;
                } else if (extVal - unwrapped >= minSwing) {
                    pushRev(extTick);
                    dir = -1;
                    extVal = unwrapped;
                    extTick = tick;
                }
            } else {
                if (unwrapped < extVal) {
                    extVal = unwrapped;
                    extTick = tick;
                } else if (unwrapped - extVal >= minSwing) {
                    pushRev(extTick);
                    dir = 1;
                    extVal = unwrapped;
                    extTick = tick;
                }
            }

            pruneRevs(tick);
            if (revCount < MIN_REVERSALS) return null;
            if (lastEmit != Long.MIN_VALUE && tick - lastEmit < EMIT_COOLDOWN_TICKS) return null;

            double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
            List<Sample> out = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int idx = (head + i) % HISTORY;
                long st = ticks[idx];
                if (tick - st > WINDOW_TICKS) continue;
                double v = vals[idx];
                if (v < min) min = v;
                if (v > max) max = v;
                out.add(new Sample((int) (st - tick), round(v, angle ? 10.0 : 1000.0)));
            }
            double span = max > min ? max - min : 0.0;
            if (span < minSwing) return null;
            lastEmit = tick;
            return new Hit(name, revCount, round(span, angle ? 10.0 : 1000.0), out);
        }

        void clear() {
            init = false;
            head = count = revHead = revCount = dir = 0;
            lastTick = Long.MIN_VALUE;
            lastEmit = Long.MIN_VALUE;
            Arrays.fill(ticks, 0L);
            Arrays.fill(revTicks, 0L);
        }
    }

    private final Axis[] axes = {
        new Axis("hy", true, MIN_ANGLE_DEG, Double.POSITIVE_INFINITY),
        new Axis("rx", false, MIN_ANGLE_DEG, Double.POSITIVE_INFINITY),
        new Axis("yaw", true, MIN_ANGLE_DEG, Double.POSITIVE_INFINITY),
        new Axis("by", true, MIN_ANGLE_DEG, Double.POSITIVE_INFINITY),
        new Axis("px", false, MIN_POS_BLOCKS, TELEPORT_BLOCKS),
        new Axis("py", false, MIN_POS_BLOCKS, TELEPORT_BLOCKS),
        new Axis("pz", false, MIN_POS_BLOCKS, TELEPORT_BLOCKS),
    };

    public List<Hit> sample(long tick, double headYaw, double pitch, double yaw, double bodyYaw,
                            double x, double y, double z) {
        double[] values = {headYaw, pitch, yaw, bodyYaw, x, y, z};
        List<Hit> hits = null;
        for (int i = 0; i < axes.length; i++) {
            Hit h = axes[i].update(tick, values[i]);
            if (h != null) {
                if (hits == null) hits = new ArrayList<>(2);
                hits.add(h);
            }
        }
        return hits == null ? List.of() : hits;
    }

    public void reset() {
        for (Axis a : axes) a.clear();
    }

    static double wrapDegrees(double deg) {
        double d = deg % 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    private static double round(double v, double scale) {
        return Math.round(v * scale) / scale;
    }
}
