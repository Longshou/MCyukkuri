package io.github.longshou.mcyukkuri.pose.cli;

import org.joml.Matrix4f;

/**
 * World-motion presets for hair previews (the inertia a body's travel and turning gives its hair, which an in-place clip lacks).
 * The simulation sees the whole frame; the drawing keeps only the turn (the camera follows travel). Times in seconds since the
 * video started; model units.
 * <ul>
 * <li>turn: still 0.5 s, 180 deg in 0.6 s, hold 1.2 s, back in 0.6 s, then still.</li>
 * <li>hop: half a block forward during each airborne window of the 0.8 s hop clip (0.17-0.64 s), still on the ground.</li>
 * <li>walk: still 0.4 s, up to 2 blocks a second in 0.3 s, walk to 2.4 s, stop in 0.3 s.</li>
 * </ul>
 */
record PreviewMotion(String kind) {
    static final float TURN_START = .5f, TURN = .6f, TURN_HOLD = 1.2f;
    static final float HOP_PERIOD = .8f, HOP_LIFT = .17f, HOP_LAND = .64f, HOP_STRIDE = 8;
    static final float WALK_START = .4f, WALK_RAMP = .3f, WALK_END = 2.4f, WALK_SPEED = 32;

    PreviewMotion {
        if (!kind.equals("turn") && !kind.equals("hop") && !kind.equals("walk")) throw new IllegalArgumentException("Unknown motion: " + kind);
    }

    private static float smooth(float x) { x = Math.clamp(x, 0, 1); return x * x * (3 - 2 * x); }

    /** Heading in degrees. */
    float yaw(float t) {
        if (!kind.equals("turn")) return 0;
        float back = TURN_START + TURN + TURN_HOLD;
        return 180 * (smooth((t - TURN_START) / TURN) - smooth((t - back) / TURN));
    }

    /** Distance travelled forward (model -Z), model units. */
    float travel(float t) {
        if (t <= 0) return 0;
        return switch (kind) {
            case "hop" -> {
                int hops = (int) (t / HOP_PERIOD);
                float phase = t - hops * HOP_PERIOD;
                yield HOP_STRIDE * (hops + Math.clamp((phase - HOP_LIFT) / (HOP_LAND - HOP_LIFT), 0, 1));
            }
            case "walk" -> {
                float up = WALK_RAMP * WALK_SPEED / 2;
                if (t < WALK_START) yield 0;
                if (t < WALK_START + WALK_RAMP) { float s = t - WALK_START; yield WALK_SPEED * s * s / (2 * WALK_RAMP); }
                if (t < WALK_END) yield up + WALK_SPEED * (t - WALK_START - WALK_RAMP);
                float cruise = up + WALK_SPEED * (WALK_END - WALK_START - WALK_RAMP);
                if (t < WALK_END + WALK_RAMP) { float s = t - WALK_END; yield cruise + WALK_SPEED * s - WALK_SPEED * s * s / (2 * WALK_RAMP); }
                yield cruise + up;
            }
            default -> 0;
        };
    }

    /** Model space to the preset's world at time t. */
    void frame(float t, Matrix4f out) {
        float t0 = Math.max(0, t);
        out.translation(0, 0, -travel(t0)).rotateY((float) Math.toRadians(yaw(t0)));
    }

    /** What the drawing keeps: the turn about the body axis. */
    Matrix4f drawn(float t) { return new Matrix4f().rotateY((float) Math.toRadians(yaw(Math.max(0, t)))); }
}
