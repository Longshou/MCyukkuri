package io.github.longshou.mcyukkuri.pose;

import org.joml.Vector3f;

/**
 * Shared squeeze deformation and elastic rebound spring ported directly from {@code hand-sketch-1227/engine.js}
 * (the sketch the user approved on 12-28). Used by {@code YukkuriModel}, {@code WoundRenderer}, {@code PropModels}
 * and {@code HandArmMath} so body, face, hair, ornaments, headwear, wounds, wraps and player arm contacts share one
 * continuous curve across every species and body size. No Minecraft imports.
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
    private static final float DEADBAND = 0.004f;
    private static final float SETTLED_VEL = 0.02f;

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
     * Single deformation function for all body parts, faces, hair, ornaments, headwear, wraps and wounds in model units.
     * At {@link Frame#STANDARD} every constant and falloff matches {@code hand-sketch-1227/engine.js}'s {@code warp()}.
     */
    public static Vector3f warp(Mode mode, float p, Frame frame, Vector3f point) {
        if (p == 0f) return point;
        float w = frame.halfWidth;
        float cy = frame.halfHeight;
        float sx = w / REF_W;
        float sy = cy / REF_CY;
        float x = point.x;
        float y = point.y;
        float z = point.z;
        float dy = y - cy;
        float inX = Math.clamp(x, -w, w);
        if (mode == Mode.GRIP) {
            float nx = x / sx;
            float near = (float) Math.exp(-(nx * nx) / 11.0);
            float c = Math.clamp(dy, -cy, cy);
            float xFrac = Math.clamp(x / w, -1f, 1f);
            float cFrac = c / cy;
            point.x = inX * (1f + 0.30f * p) + (x - inX) + p * 1.5f * sx * xFrac * (1f - cFrac * cFrac);
            point.y = cy + c * (1f - p * (0.54f * near + 0.02f) + p * 0.12f * (1f - near)) + (dy - c);
            point.z = z * (1f + 0.08f * p);
        } else {
            float ny = dy / sy;
            float near = (float) Math.exp(-(ny * ny) / 17.0);
            float yFrac = Math.clamp(dy / cy, -1f, 1f);
            float xFrac = inX / w;
            point.x = inX * (1f - p * (0.44f * near + 0.02f)) + (x - inX) * (1f - 0.35f * p);
            point.y = cy + dy * (1f + 0.22f * p) + p * 1.9f * sy * yFrac * (1f - xFrac * xFrac);
            point.z = z * (1f + 0.13f * p);
        }
        return point;
    }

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
