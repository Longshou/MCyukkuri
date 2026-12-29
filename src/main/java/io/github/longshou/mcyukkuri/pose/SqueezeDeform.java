package io.github.longshou.mcyukkuri.pose;

import org.joml.Vector3f;

/**
 * Shared squeeze deformation (positive diagonal affine squash-and-stretch) and elastic rebound spring (from
 * {@code hand-sketch-1227/engine.js}). Used by {@code YukkuriModel}, {@code WoundRenderer}, {@code PropModels}
 * and {@code HandArmMath} so body, face, hair, ornaments, headwear, wounds, wraps, raincoats and player arm contacts
 * share one continuous curve across every species and body size without hair/forehead clipping. No Minecraft imports.
 */
public final class SqueezeDeform {
    /** {@link Mode#GRIP}: one hand pressing top and bottom, bulging sides. {@link Mode#CLAMP}: two hands pressing sides, bulging top and bottom. */
    public enum Mode { GRIP, CLAMP }

    /** Model-unit reference body bounds matching {@code hand-sketch-1227/engine.js} ({@code W = 6.4}, {@code CY = 4.8}, {@code H = 9.6}). */
    public static final float REF_W = 6.4f, REF_CY = 4.8f;
    /** World render scale ({@code growthScale * getScale}) at or above which two hands clamp the flanks instead of one hand gripping top/bottom. */
    public static final double TWO_HAND_SCALE = 0.42;

    /** Spring and lingering-dent constants matching {@code hand-sketch-1227/engine.js}. */
    private static final float SUBSTEP = 0.008f;
    private static final float MAX_DT = 0.05f;
    private static final float STIFFNESS = 240f;
    private static final float DAMPING = 9f;
    private static final float DENT_TARGET = 0.32f;
    private static final float DENT_RISE = 0.22f;
    private static final float DENT_FALL = 0.28f;
    private static final float DENT_THRESHOLD = 0.5f;
    private static final float MIN_P = -0.3f;
    private static final float MAX_P = 1.08f;
    /** Maximum permanent kept compression along either axis when severely squeezed (leaves room for live squeeze). */
    public static final float MAX_KEPT = 0.55f;
    private static final float DEADBAND = 0.004f;
    private static final float SETTLED_VEL = 0.02f;

    /** Combined live squeeze + wound-backed kept deformation along both axes; one authority for mesh, props, wounds, and hitbox. */
    public record State(Mode mode, float pressure, float keptGrip, float keptClamp) {
        public static final State NONE = new State(Mode.GRIP, 0f, 0f, 0f);
        public State {
            if (mode == null) mode = Mode.GRIP;
            pressure = Float.isFinite(pressure) ? Math.clamp(pressure, MIN_P, MAX_P) : 0f;
            keptGrip = Float.isFinite(keptGrip) ? Math.clamp(keptGrip, 0f, MAX_KEPT) : 0f;
            keptClamp = Float.isFinite(keptClamp) ? Math.clamp(keptClamp, 0f, MAX_KEPT) : 0f;
        }
        public boolean active() { return pressure != 0f || keptGrip != 0f || keptClamp != 0f; }
        public float gripTotal() { return Math.clamp(keptGrip + (mode == Mode.GRIP ? pressure : 0f), MIN_P, MAX_P); }
        public float clampTotal() { return Math.clamp(keptClamp + (mode == Mode.CLAMP ? pressure : 0f), MIN_P, MAX_P); }
        public float scaleX() { return (1f + 0.45f * gripTotal()) * (1f - 0.38f * clampTotal()); }
        public float scaleY() { return (1f - 0.42f * gripTotal()) * (1f + 0.30f * clampTotal()); }
        public float scaleZ() { return (1f + 0.16f * gripTotal()) * (1f + 0.18f * clampTotal()); }
        public Vector3f warp(Frame frame, Vector3f point) {
            if (!active()) return point;
            float cy = frame.halfHeight;
            point.x *= scaleX();
            point.y = cy + (point.y - cy) * scaleY();
            point.z *= scaleZ();
            return point;
        }
    }

    /** Rest body half-width and vertical midpoint (in model units, with feet at {@code y = 0}). */
    public record Frame(float halfWidth, float halfHeight) {
        public static final Frame STANDARD = new Frame(REF_W, REF_CY);
        public Frame {
            halfWidth = Math.max(0.5f, halfWidth);
            halfHeight = Math.max(0.5f, halfHeight);
        }
    }

    private SqueezeDeform() {}

    public static Mode modeFor(double worldScale) {
        return worldScale >= TWO_HAND_SCALE ? Mode.CLAMP : Mode.GRIP;
    }

    /**
     * Single deformation function for all body parts, faces, hair, ornaments, headwear, wraps, wounds and raincoats in model units.
     *
     * <p>Uses a positive diagonal affine squash-and-stretch about {@code (0, cy, 0)} for both modes so every convex chord of the
     * coarse body mesh stays in exact lockstep with the finely tessellated bangs, hair cap, bow, hat, face cards and raincoat.
     * (The former Gaussian center dip dropped fine forehead bangs 1.5-2.5 model units below the coarse body-surface chord,
     * pushing forehead skin through the fringe on babies and opening horizontal seams in stacked voxel bangs.)
     * Because all three axis factors remain strictly positive across {@code [MIN_P, MAX_P]}, every layer strictly preserves its
     * rest-space depth ordering and clearance to the skin for every species, size and spring rebound step.
     */
    public static Vector3f warp(Mode mode, float p, Frame frame, Vector3f point) {
        if (p == 0f) return point;
        return new State(mode, p, 0f, 0f).warp(frame, point);
    }

    public static float axisScaleX(float keptGrip, float keptClamp) { return new State(Mode.GRIP, 0f, keptGrip, keptClamp).scaleX(); }
    public static float axisScaleY(float keptGrip, float keptClamp) { return new State(Mode.GRIP, 0f, keptGrip, keptClamp).scaleY(); }
    public static float axisScaleZ(float keptGrip, float keptClamp) { return new State(Mode.GRIP, 0f, keptGrip, keptClamp).scaleZ(); }

    /**
     * Vertical offset (blocks) from body centre to the lowest gripped skin surface directly above a supporting hand,
     * derived from {@link #warp}. Negative means below body centre.
     */
    public static float gripBottomOffsetY(float p, float halfHeight) {
        if (p == 0f) return -halfHeight;
        var pt = warp(Mode.GRIP, p, Frame.STANDARD, new Vector3f(0f, 0f, 0f));
        return (pt.y - REF_CY) * (halfHeight / REF_CY);
    }

    /**
     * Outermost horizontal flank radius (blocks) of a clamped body over the arm's vertical contact band
     * {@code [-bandHalfHeight, +bandHalfHeight]} around body centre, derived from {@link #warp} so nothing pierces the arm
     * at any pressure (including spring rebound overshoot).
     */
    public static float clampContactHalfWidth(float p, float halfWidth, float halfHeight, float bandHalfHeight) {
        if (p == 0f) return halfWidth;
        float bandUnits = Math.clamp(bandHalfHeight * (REF_CY / Math.max(0.01f, halfHeight)), 0f, REF_CY);
        var mid = warp(Mode.CLAMP, p, Frame.STANDARD, new Vector3f(REF_W, REF_CY, 0f));
        var edge = warp(Mode.CLAMP, p, Frame.STANDARD, new Vector3f(REF_W, REF_CY + bandUnits, 0f));
        float maxX = Math.max(mid.x, edge.x);
        return maxX * (halfWidth / REF_W);
    }

    /**
     * Underdamped rebound spring plus lingering compression dent ported from {@code hand-sketch-1227/engine.js}.
     * Call {@link #step(float, float)} or {@link #stepTo(double, float)} with target pressure in {@code [0, 1]}.
     */
    public static final class Spring {
        private float x;
        private float v;
        private float dent;
        private float press;
        private double lastTick = Double.NaN;

        public void step(float dt, float targetPress) {
            float clampedDt = Math.clamp(dt, 0f, MAX_DT);
            press = Math.clamp(targetPress, 0f, 1f);
            for (float left = clampedDt; left > 0f; left -= SUBSTEP) {
                float h = Math.min(SUBSTEP, left);
                v += (STIFFNESS * (press - x) - DAMPING * v) * h;
                x += v * h;
            }
            dent += press > DENT_THRESHOLD
                    ? (DENT_TARGET - dent) * clampedDt * DENT_RISE
                    : -dent * Math.min(1f, clampedDt * DENT_FALL);
        }

        /** Advances to a game-time tick (including {@code partialTick}) without double-stepping repeated draws on one frame. */
        public void stepTo(double nowTicks, float targetPress) {
            press = Math.clamp(targetPress, 0f, 1f);
            if (Double.isNaN(lastTick) || Math.abs(nowTicks - lastTick) > 10.0) {
                lastTick = nowTicks;
                return;
            }
            if (nowTicks <= lastTick) return;
            float dt = (float) Math.min(MAX_DT, (nowTicks - lastTick) / 20.0);
            lastTick = nowTicks;
            step(dt, targetPress);
        }

        public float pressure() {
            float raw = Math.clamp(x + dent * (1f - press), MIN_P, MAX_P);
            return Math.abs(raw) < DEADBAND ? 0f : raw;
        }

        public float rawX() { return x; }
        public float dent() { return dent; }
        public float targetPress() { return press; }

        public boolean settled() {
            return press == 0f && Math.abs(x) < DEADBAND && Math.abs(v) < SETTLED_VEL && Math.abs(dent) < DEADBAND;
        }
    }
}
