package io.github.longshou.mcyukkuri.pose;

import org.joml.Vector3f;

/**
 * Shared squeeze deformation and elastic rebound spring ported directly from {@code hand-sketch-1227/engine.js}
 * (the sketch the user approved on 12-28). Used by {@code YukkuriModel}, {@code WoundRenderer}, {@code PropModels},
 * {@code RenderPose} and {@code HandArmMath} so body, face, hair, ornaments, headwear, wounds, wraps, raincoats and
 * player arm contacts share one continuous curve across every species and body size. Coarse body skin and wide face
 * cards are subdivided adaptively via {@link #subdivideByEdge} while a deformation is active so their chords follow
 * the exact nonlinear pinch/barrel curve without forehead clipping or mark rings. No Minecraft imports.
 */
public final class SqueezeDeform {
    /** {@link Mode#GRIP}: one hand pressing top and bottom, bulging sides. {@link Mode#CLAMP}: two hands pressing sides, bulging top and bottom. */
    public enum Mode { GRIP, CLAMP }

    /** Model-unit reference body bounds matching {@code hand-sketch-1227/engine.js} ({@code W = 6.4}, {@code CY = 4.8}, {@code H = 9.6}). */
    public static final float REF_W = 6.4f, REF_CY = 4.8f;
    /** World render scale ({@code growthScale * getScale}) at or above which two hands clamp the flanks instead of one hand gripping top/bottom. */
    public static final double TWO_HAND_SCALE = 0.42;
    /** Frame-relative max unwarped edge fraction when adaptively subdividing active-squeeze skin, face and wide shell parts. */
    public static final float SUBDIV_SKIN_EDGE_FRAC = 0.13f;
    public static final float SUBDIV_FACE_EDGE_FRAC = 0.13f;
    public static final float SUBDIV_OTHER_EDGE_FRAC = 0.35f;
    public static final int SUBDIV_MAX_DEPTH = 5;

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
    public record State(Mode mode, float pressure, float keptGrip, float keptClamp, float heave, Wring wring, Press press) {
        public static final State NONE = new State(Mode.GRIP, 0f, 0f, 0f);
        public State {
            if (mode == null) mode = Mode.GRIP;
            pressure = Float.isFinite(pressure) ? Math.clamp(pressure, MIN_P, MAX_P) : 0f;
            keptGrip = Float.isFinite(keptGrip) ? Math.clamp(keptGrip, 0f, MAX_KEPT) : 0f;
            keptClamp = Float.isFinite(keptClamp) ? Math.clamp(keptClamp, 0f, MAX_KEPT) : 0f;
            heave = Float.isFinite(heave) ? Math.clamp(heave, 0f, 1.2f) : 0f;
        }
        public State(Mode mode, float pressure, float keptGrip, float keptClamp, float heave) { this(mode, pressure, keptGrip, keptClamp, heave, Wring.NONE, null); }
        public State(Mode mode, float pressure, float keptGrip, float keptClamp) { this(mode, pressure, keptGrip, keptClamp, 0f); }
        /** The same grip on a body that lurches ({@link Gush#heave}). */
        public State heaving(float amount) { return new State(mode, pressure, keptGrip, keptClamp, amount, wring, press); }
        /** The same grip on a body that wrings itself in it ({@link StruggleLimbs}). */
        public State wrung(Wring by) { return new State(mode, pressure, keptGrip, keptClamp, heave, by, press); }
        /** The same body with a hand lying on one place of it ({@link HandTouch}); null: none. */
        public State under(Press hand) { return new State(mode, pressure, keptGrip, keptClamp, heave, wring, hand); }
        public boolean active() { return pressure != 0f || keptGrip != 0f || keptClamp != 0f || heave != 0f || !wring.equals(Wring.NONE) || press != null; }
        public float gripTotal() { return Math.clamp(keptGrip + (mode == Mode.GRIP ? pressure : 0f), MIN_P, MAX_P); }
        public float clampTotal() { return Math.clamp(keptClamp + (mode == Mode.CLAMP ? pressure : 0f), MIN_P, MAX_P); }
        public float scaleX() { return active() ? warp(Frame.STANDARD, new Vector3f(REF_W, REF_CY, 0f)).x / REF_W : 1f; }
        public float scaleY() { return active() ? (warp(Frame.STANDARD, new Vector3f(0f, REF_CY * 2f, 0f)).y - REF_CY) / REF_CY : 1f; }
        public float scaleZ() { return active() ? warp(Frame.STANDARD, new Vector3f(0f, REF_CY, 1f)).z : 1f; }
        public Vector3f warp(Frame frame, Vector3f point) {
            if (!active()) return point;
            float g = gripTotal();
            if (g != 0f) warpSingle(Mode.GRIP, g, frame, point);
            float c = clampTotal();
            if (c != 0f) warpSingle(Mode.CLAMP, c, frame, point);
            if (heave != 0f) lurch(mode, heave, frame, point);
            if (!wring.equals(Wring.NONE)) wrench(mode, wring, frame, point);
            if (press != null) press.give(frame, point);
            return point;
        }
    }

    /**
     * How a held body wrings the end of itself that is farthest from the hands: tilted by {@code roll} and turned by {@code yaw} degrees there, and
     * {@code push} -1..1 drawn in or thrust out.
     */
    public record Wring(float roll, float yaw, float push) {
        public static final Wring NONE = new Wring(0f, 0f, 0f);
    }

    /**
     * A hand that lies on the skin at {@code at} (model units, {@code out} the way off the skin): the skin goes in {@code deep} under it, stands up a little round
     * it and is taken along by {@code drag} the way it rubs.
     */
    public record Press(Vector3f at, Vector3f out, float deep, Vector3f drag, float radius) {
        /** The share of the depth that comes up round the hand. */
        private static final float WALL = .3f;
        void give(Frame frame, Vector3f point) {
            float dx = point.x - at.x, dy = point.y - at.y, dz = point.z - at.z, off = dx * out.x + dy * out.y + dz * out.z;
            // Only this side of the body feels it, less the farther under the skin.
            float inside = 1 - Math.clamp(-off / (.9f * frame.halfWidth), 0f, 1f);
            if (inside <= 0f || off > radius) return;
            float far = (float) Math.sqrt(Math.max(0f, dx * dx + dy * dy + dz * dz - off * off)) / radius;
            if (far >= 1.8f) return;
            float under = far < 1f ? (1 - far * far) * (1 - far * far) : 0f, wall = (float) Math.exp(-(far - 1.05f) * (far - 1.05f) / .07f);
            float in = inside * deep * (WALL * wall - under), along = inside * Math.max(under, .5f * wall);
            point.fma(in, out).fma(along, drag);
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

    /** Receives barycentric weights of one subdivided triangle relative to the original triangle's three corners. */
    @FunctionalInterface
    public interface SubTriConsumer {
        void accept(float a0, float a1, float a2,
                    float b0, float b1, float b2,
                    float c0, float c1, float c2);
    }

    /** Local tangent-plane principal stretches and unit directions derived from the deformation Jacobian of {@link State#warp}. */
    public record Stretch(float maxStretch, float minStretch, Vector3f maxDir, Vector3f minDir) {}

    private SqueezeDeform() {}

    /**
     * Computes local tangent-plane principal stretches of {@code state.warp} at rest point {@code point} with outward unit normal {@code normal}
     * via central finite differences (no hard-coded mode switch). {@code maxDir} aligns with the elongation/bulge axis orthogonal to greatest
     * compression {@code minDir}: on side-press {@code CLAMP} front/side skin that runs vertically, on top/bottom {@code GRIP} horizontally.
     */
    public static Stretch principalStretch(State state, Frame frame, Vector3f point, Vector3f normal) {
        var n = new Vector3f(normal);
        if (n.lengthSquared() < 1e-12f) n.set(0f, 0f, -1f);
        else n.normalize();
        var ref = Math.abs(n.y) < 0.9f ? new Vector3f(0f, 1f, 0f) : new Vector3f(1f, 0f, 0f);
        var t1 = new Vector3f(ref).cross(n).normalize();
        var t2 = new Vector3f(n).cross(t1).normalize();
        if (state == null || !state.active()) return new Stretch(1f, 1f, t1, t2);
        final float eps = 0.05f;
        var pPlus = new Vector3f();
        var pMinus = new Vector3f();
        var f1 = new Vector3f(state.warp(frame, pPlus.set(point).fma(eps, t1)))
                .sub(state.warp(frame, pMinus.set(point).fma(-eps, t1)))
                .mul(0.5f / eps);
        var f2 = new Vector3f(state.warp(frame, pPlus.set(point).fma(eps, t2)))
                .sub(state.warp(frame, pMinus.set(point).fma(-eps, t2)))
                .mul(0.5f / eps);
        float c11 = f1.dot(f1);
        float c12 = f1.dot(f2);
        float c22 = f2.dot(f2);
        float trace = c11 + c22;
        float diff = c11 - c22;
        float disc = (float) Math.sqrt(diff * diff + 4f * c12 * c12);
        float lMax = Math.max(0f, 0.5f * (trace + disc));
        float lMin = Math.max(0f, 0.5f * (trace - disc));
        float theta = (Math.abs(c12) < 1e-8f && Math.abs(diff) < 1e-8f) ? 0f : 0.5f * (float) Math.atan2(2.0 * c12, diff);
        float ct = (float) Math.cos(theta), st = (float) Math.sin(theta);
        var maxDir = new Vector3f(t1).mul(ct).fma(st, t2).normalize();
        var minDir = new Vector3f(t1).mul(-st).fma(ct, t2).normalize();
        return new Stretch((float) Math.sqrt(lMax), (float) Math.sqrt(lMin), maxDir, minDir);
    }

    public static Mode modeFor(double worldScale) {
        return worldScale >= TWO_HAND_SCALE ? Mode.CLAMP : Mode.GRIP;
    }

    /**
     * Deflated gravity-drape applied on top of the killing squeeze shape once a body bursts dead in hand or lies as
     * squeezed remains. Unclipped monotone sag in hand so chin/lower cheeks/belly hang naturally below the hands.
     */
    public static Vector3f applyCollapse(Frame frame, Vector3f point) {
        return applyCollapse(frame, point, false);
    }

    /**
     * Same deflation and sag as {@link #applyCollapse(Frame, Vector3f)}; when {@code grounded} is true (remains resting
     * on the floor), applies a smooth strictly-monotone soft floor so the bottom flattens onto {@code y >= 0} without a flat cut.
     */
    public static Vector3f applyCollapse(Frame frame, Vector3f point, boolean grounded) {
        float w = Math.max(0.5f, frame.halfWidth);
        float cy = Math.max(0.5f, frame.halfHeight);
        float xf = Math.clamp(point.x / w, -1.0f, 1.0f);
        float sy = cy / REF_CY;
        float yn = Math.clamp(point.y / (cy * 2f), 0f, 1f);
        // Gentle cohesive deflation & sag — unclipped heavy bag in hand, smooth monotone rest on the ground.
        point.x *= 1.06f + 0.06f * (1f - yn);
        float rawY = point.y * 0.72f - xf * xf * 0.35f * sy;
        if (grounded) {
            float soft = 0.7f * sy;
            point.y = 0.5f * (rawY + (float) Math.sqrt(rawY * rawY + soft * soft));
        } else {
            point.y = rawY;
        }
        point.z *= 1.06f;
        return point;
    }

    /**
     * Localized cheek pouch bulge beside the shut mouth while filling wells up right before a squeeze gush,
     * visible across both {@code GRIP} and {@code CLAMP} silhouettes for every body size.
     */
    public static Vector3f applyCheekPuff(Frame frame, float amount, Vector3f point) {
        if (amount <= 0.02f) return point;
        float a = Math.clamp(amount, 0f, 1f);
        float w = Math.max(0.5f, frame.halfWidth);
        float cy = Math.max(0.5f, frame.halfHeight);
        float dy = (point.y - 0.62f * cy) / (0.56f * cy);
        float dxL = (point.x + 0.56f * w) / (0.44f * w);
        float dxR = (point.x - 0.56f * w) / (0.44f * w);
        float left = (float) Math.exp(-(dxL * dxL + dy * dy));
        float right = (float) Math.exp(-(dxR * dxR + dy * dy));
        float pouch = Math.max(left, right);
        if (pouch < 1e-3f) return point;
        float sign = point.x < 0f ? -1f : 1f;
        float front = point.z < 0.1f * w ? 1f : 0.32f;
        point.x += sign * a * 0.30f * w * pouch * front;
        point.z -= a * 0.18f * w * pouch * front;
        return point;
    }

    /**
     * Single deformation function for all body parts, faces, hair, ornaments, headwear, wraps, wounds and raincoats in model units.
     * At {@link Frame#STANDARD} every constant and falloff matches {@code hand-sketch-1227/engine.js}'s {@code warp()} verbatim.
     */
    public static Vector3f warp(Mode mode, float p, Frame frame, Vector3f point) {
        if (p == 0f) return point;
        return warpSingle(mode, p, frame, point);
    }

    private static Vector3f warpSingle(Mode mode, float p, Frame frame, Vector3f point) {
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

    /** The most a retching body nods between the hands. */
    private static final float HEAVE_RADIANS = (float) Math.toRadians(9);

    /**
     * A retching body nods forward about its middle and rises again. The skin the hands lie on keeps its place: the flanks between
     * two hands, and all but a little of the middle under and over one.
     */
    private static void lurch(Mode mode, float amount, Frame frame, Vector3f point) {
        float across = Math.clamp(point.x / frame.halfWidth, -1f, 1f);
        float free = mode == Mode.CLAMP ? 1f - across * across : .3f + .7f * across * across;
        float angle = -HEAVE_RADIANS * amount * free, c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        float y = point.y - frame.halfHeight, z = point.z;
        point.y = frame.halfHeight + y * c - z * s;
        point.z = y * s + z * c;
    }

    /** The most a body pushes its free end out between the hands, as a share of its size there. */
    private static final float PUSHED = .07f;

    /**
     * Two hands hold the flanks: the bottom swings, more the lower. One hand holds the middle from above and below: the flanks do, more the farther out,
     * and up rather than down, where the arm is. What the hands lie on keeps its place.
     */
    private static void wrench(Mode mode, Wring by, Frame frame, Vector3f point) {
        float across = Math.clamp(point.x / frame.halfWidth, -1f, 1f), low = Math.clamp((.9f * frame.halfHeight - point.y) / (.9f * frame.halfHeight), 0f, 1f);
        float free = mode == Mode.CLAMP ? low * low * (1f - .75f * across * across) : across * across;
        float x = point.x, y = point.y - frame.halfHeight, z = point.z, end = Math.clamp(y / frame.halfHeight, -1f, 1f);
        float open = mode == Mode.CLAMP ? (1f - across * across) * end * end : across * across;
        if (mode == Mode.CLAMP) y *= 1f + PUSHED * by.push * open; else x *= 1f + PUSHED * by.push * open;
        z *= 1f + .7f * PUSHED * by.push * open;
        float roll = (float) Math.toRadians(by.roll * free) * (mode == Mode.GRIP && across * by.roll < 0f ? .1f : 1f), yaw = (float) Math.toRadians(by.yaw * free);
        float c = (float) Math.cos(roll), s = (float) Math.sin(roll), tilted = x * c - y * s;
        point.y = frame.halfHeight + x * s + y * c;
        c = (float) Math.cos(yaw);
        s = (float) Math.sin(yaw);
        point.x = tilted * c + z * s;
        point.z = z * c - tilted * s;
    }

    public static float skinSubdivEdge(Frame frame) {
        return SUBDIV_SKIN_EDGE_FRAC * Math.min(frame.halfWidth, frame.halfHeight);
    }

    public static float faceSubdivEdge(Frame frame) {
        return SUBDIV_FACE_EDGE_FRAC * Math.min(frame.halfWidth, frame.halfHeight);
    }

    public static float otherSubdivEdge(Frame frame) {
        return SUBDIV_OTHER_EDGE_FRAC * Math.min(frame.halfWidth, frame.halfHeight);
    }

    /**
     * Watertight longest-edge subdivision in unwarped posed space: adjacent triangles decide whether to split a shared edge
     * solely from its squared length vs {@code maxEdge * maxEdge}, avoiding T-junctions while keeping fine triangles untouched.
     * Winding order is preserved on every split. Zero allocation.
     */
    public static void subdivideByEdge(Vector3f p0, Vector3f p1, Vector3f p2, float maxEdge, int maxDepth, SubTriConsumer out) {
        subdivideBary(p0, p1, p2,
                1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f,
                maxEdge * maxEdge, maxDepth, out);
    }

    private static float distSq(Vector3f p0, Vector3f p1, Vector3f p2,
                                float a0, float a1, float a2, float b0, float b1, float b2) {
        float ax = p0.x * a0 + p1.x * a1 + p2.x * a2;
        float ay = p0.y * a0 + p1.y * a1 + p2.y * a2;
        float az = p0.z * a0 + p1.z * a1 + p2.z * a2;
        float bx = p0.x * b0 + p1.x * b1 + p2.x * b2;
        float by = p0.y * b0 + p1.y * b1 + p2.y * b2;
        float bz = p0.z * b0 + p1.z * b1 + p2.z * b2;
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        return dx * dx + dy * dy + dz * dz;
    }

    private static void subdivideBary(Vector3f p0, Vector3f p1, Vector3f p2,
                                      float a0, float a1, float a2,
                                      float b0, float b1, float b2,
                                      float c0, float c1, float c2,
                                      float maxEdgeSq, int depth, SubTriConsumer out) {
        if (depth <= 0) {
            out.accept(a0, a1, a2, b0, b1, b2, c0, c1, c2);
            return;
        }
        boolean s0 = distSq(p0, p1, p2, a0, a1, a2, b0, b1, b2) > maxEdgeSq;
        boolean s1 = distSq(p0, p1, p2, b0, b1, b2, c0, c1, c2) > maxEdgeSq;
        boolean s2 = distSq(p0, p1, p2, c0, c1, c2, a0, a1, a2) > maxEdgeSq;
        int cnt = (s0 ? 1 : 0) + (s1 ? 1 : 0) + (s2 ? 1 : 0);
        if (cnt == 0) {
            out.accept(a0, a1, a2, b0, b1, b2, c0, c1, c2);
            return;
        }
        if (cnt == 3) {
            float ab0 = (a0 + b0) * 0.5f, ab1 = (a1 + b1) * 0.5f, ab2 = (a2 + b2) * 0.5f;
            float bc0 = (b0 + c0) * 0.5f, bc1 = (b1 + c1) * 0.5f, bc2 = (b2 + c2) * 0.5f;
            float ca0 = (c0 + a0) * 0.5f, ca1 = (c1 + a1) * 0.5f, ca2 = (c2 + a2) * 0.5f;
            subdivideBary(p0, p1, p2, a0, a1, a2, ab0, ab1, ab2, ca0, ca1, ca2, maxEdgeSq, depth - 1, out);
            subdivideBary(p0, p1, p2, ab0, ab1, ab2, b0, b1, b2, bc0, bc1, bc2, maxEdgeSq, depth - 1, out);
            subdivideBary(p0, p1, p2, ca0, ca1, ca2, bc0, bc1, bc2, c0, c1, c2, maxEdgeSq, depth - 1, out);
            subdivideBary(p0, p1, p2, ab0, ab1, ab2, bc0, bc1, bc2, ca0, ca1, ca2, maxEdgeSq, depth - 1, out);
            return;
        }
        if (cnt == 1) {
            if (s0) {
                float m0 = (a0 + b0) * 0.5f, m1 = (a1 + b1) * 0.5f, m2 = (a2 + b2) * 0.5f;
                subdivideBary(p0, p1, p2, a0, a1, a2, m0, m1, m2, c0, c1, c2, maxEdgeSq, depth - 1, out);
                subdivideBary(p0, p1, p2, m0, m1, m2, b0, b1, b2, c0, c1, c2, maxEdgeSq, depth - 1, out);
            } else if (s1) {
                float m0 = (b0 + c0) * 0.5f, m1 = (b1 + c1) * 0.5f, m2 = (b2 + c2) * 0.5f;
                subdivideBary(p0, p1, p2, a0, a1, a2, b0, b1, b2, m0, m1, m2, maxEdgeSq, depth - 1, out);
                subdivideBary(p0, p1, p2, a0, a1, a2, m0, m1, m2, c0, c1, c2, maxEdgeSq, depth - 1, out);
            } else {
                float m0 = (c0 + a0) * 0.5f, m1 = (c1 + a1) * 0.5f, m2 = (c2 + a2) * 0.5f;
                subdivideBary(p0, p1, p2, a0, a1, a2, b0, b1, b2, m0, m1, m2, maxEdgeSq, depth - 1, out);
                subdivideBary(p0, p1, p2, m0, m1, m2, b0, b1, b2, c0, c1, c2, maxEdgeSq, depth - 1, out);
            }
            return;
        }
        // cnt == 2: rotate evenly so the unsplit edge is (c, a) and split edges are (a, b) and (b, c).
        float ra0 = a0, ra1 = a1, ra2 = a2, rb0 = b0, rb1 = b1, rb2 = b2, rc0 = c0, rc1 = c1, rc2 = c2;
        if (!s0) {
            ra0 = b0; ra1 = b1; ra2 = b2; rb0 = c0; rb1 = c1; rb2 = c2; rc0 = a0; rc1 = a1; rc2 = a2;
        } else if (!s1) {
            ra0 = c0; ra1 = c1; ra2 = c2; rb0 = a0; rb1 = a1; rb2 = a2; rc0 = b0; rc1 = b1; rc2 = b2;
        }
        float m00 = (ra0 + rb0) * 0.5f, m01 = (ra1 + rb1) * 0.5f, m02 = (ra2 + rb2) * 0.5f;
        float m10 = (rb0 + rc0) * 0.5f, m11 = (rb1 + rc1) * 0.5f, m12 = (rb2 + rc2) * 0.5f;
        subdivideBary(p0, p1, p2, m00, m01, m02, rb0, rb1, rb2, m10, m11, m12, maxEdgeSq, depth - 1, out);
        if (distSq(p0, p1, p2, m00, m01, m02, rc0, rc1, rc2) <= distSq(p0, p1, p2, ra0, ra1, ra2, m10, m11, m12)) {
            subdivideBary(p0, p1, p2, ra0, ra1, ra2, m00, m01, m02, rc0, rc1, rc2, maxEdgeSq, depth - 1, out);
            subdivideBary(p0, p1, p2, m00, m01, m02, m10, m11, m12, rc0, rc1, rc2, maxEdgeSq, depth - 1, out);
        } else {
            subdivideBary(p0, p1, p2, ra0, ra1, ra2, m00, m01, m02, m10, m11, m12, maxEdgeSq, depth - 1, out);
            subdivideBary(p0, p1, p2, ra0, ra1, ra2, m10, m11, m12, rc0, rc1, rc2, maxEdgeSq, depth - 1, out);
        }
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
