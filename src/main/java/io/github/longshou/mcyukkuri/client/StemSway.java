package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.family.FamilyGeometry;
import io.github.longshou.mcyukkuri.family.StalkRules;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.util.Mth;

/**
 * How a stalk and the children on it swing: both hang behind their mother's movement on springs of their own, so that they come a little
 * late, each at its own pace, and swing on when she has stopped; and now and then a child stirs in its sleep. Display only.
 */
final class StemSway {
    private static final Map<YukkuriView, Map<Integer, StemSway>> SEEN = new WeakHashMap<>();
    private static final double STEP = .5, TURN = 2 * Math.PI / 20;
    /** The stalk, then the children from its end to the root: swings a second and how soon they die down. No two alike. */
    private static final double[] PACE = {1.5, 2, 2.26, 1.82, 2.4, 2.12};
    private static final double STALK_DAMPING = .14, CHILD_DAMPING = .11;
    /** How much of it is drawn (a stalk is no whip) and the most: blocks at the end of the stalk; tangent of a child's swing. */
    private static final double STALK_SHARE = .5, STALK_MOST = .08, CHILD_SHARE = 3.6, CHILD_MOST = .4;
    /** Her walk glides, but every step jolts what hangs on her forehead: blocks a step, up and to each side by turns. */
    private static final double STRIDE = .45, JOLT = .018, ROLL = .02;
    /** A child stirs for so many ticks, so far (tangent), and tugs the stalk along (blocks). */
    private static final float STIR = 28, STIR_WIDE = .2f, TUG = .013f;

    private final double[] off = new double[18], speed = new double[18];
    private double x, y, z, clock = Double.NaN, walked;
    private double seatRight, seatTurn, seatPitch, seatClock = Double.NaN;

    /** Smoothly eases an existing stalk's seat when another stalk sprouts or drops, avoiding instant snaps. */
    FamilyGeometry.Seat easeSeat(FamilyGeometry.Seat target, double now) {
        double dt = now - seatClock;
        if (!Double.isFinite(seatClock) || !(dt >= 0 && dt < 20)) {
            seatRight = target.right(); seatTurn = target.turn(); seatPitch = target.pitch();
            seatClock = now;
            return target;
        }
        if (dt > 0) {
            double k = 1.0 - Math.exp(-dt / 4.0);
            seatRight += (target.right() - seatRight) * k;
            seatTurn += (target.turn() - seatTurn) * k;
            seatPitch += (target.pitch() - seatPitch) * k;
            seatClock = now;
        }
        return new FamilyGeometry.Seat(seatRight, (float) seatTurn, (float) seatPitch);
    }

    static StemSway of(YukkuriView mother, int seed) {
        var map = SEEN.computeIfAbsent(mother, key -> new HashMap<>(StalkRules.MAX_STALKS));
        if (map.size() >= StalkRules.MAX_STALKS && !map.containsKey(seed)) map.clear();
        return map.computeIfAbsent(seed, key -> new StemSway());
    }

    /** Her forehead is now here in the world; {@code now} in ticks. */
    void follow(double nx, double ny, double nz, double now) {
        double time = now - clock, dx = nx - x, dy = ny - y, dz = nz - z;
        if (time == 0) return;
        x = nx; y = ny; z = nz; clock = now;
        if (!(time > 0 && time < 10) || dx * dx + dy * dy + dz * dz > 4) {
            java.util.Arrays.fill(off, 0);
            java.util.Arrays.fill(speed, 0);
            return;
        }
        int steps = (int) Math.ceil(time / STEP);
        double h = time / steps, way = Math.sqrt(dx * dx + dz * dz), pace = 2 * Math.PI / STRIDE * way / time;
        double ax = way > 1e-6 ? dx / way : 0, az = way > 1e-6 ? dz / way : 0;
        for (int s = 0; s < steps; s++) {
            walked = (walked + way / steps) % (2 * STRIDE);
            double phase = 2 * Math.PI * walked / STRIDE, aside = ROLL * pace / 2 * Math.cos(phase / 2), up = JOLT * pace * Math.cos(phase), along = -JOLT / 2 * pace * Math.sin(phase);
            for (int axis = 0; axis < 3; axis++) {
                double root = axis == 0 ? dx / time + ax * along - az * aside : axis == 1 ? dy / time + up : dz / time + az * along + ax * aside;
                double carried = root + swing(0, axis, root, STALK_DAMPING, h);
                for (int i = 1; i < 6; i++) swing(i * 3, axis, carried, CHILD_DAMPING, h);
            }
        }
    }
    /** One step of a mass on a spring at a support that moves this fast; how fast it moves against it. */
    private double swing(int at, int axis, double support, double damping, double h) {
        int k = at + axis;
        double turn = TURN * PACE[at / 3], own = speed[k] - support;
        speed[k] += (-turn * turn * off[k] - 2 * damping * turn * own) * h;
        own = speed[k] - support;
        off[k] += own * h;
        return own;
    }
    /** How far the end of the stalk is off its place (blocks, world axes). */
    double stalk(int axis) { return STALK_MOST * Math.tanh(off[axis] * STALK_SHARE / STALK_MOST); }
    /** How far a child swings (tangent, world axes). */
    double child(int index, int axis) { return CHILD_MOST * Math.tanh(off[3 + index * 3 + axis] * CHILD_SHARE / CHILD_MOST); }

    private static float since(int seed, int index, float ticks) {
        int mix = seed * 31 + index * 53;
        return Mth.positiveModulo(ticks + (mix * 17 & 255), 120 + (mix & 63));
    }
    /** How far a sleeping child turns aside as it stirs; more the riper it is. */
    static float stir(int seed, int index, float ticks, float progress) {
        float t = since(seed, index, ticks);
        if (t >= STIR) return 0;
        float swell = Mth.sin(Mth.PI * t / STIR);
        return STIR_WIDE * swell * swell * Mth.sin(t * .85f) * Math.clamp((progress - .3f) / .4f, 0, 1);
    }
    /** How far the stirring children tug the end of the stalk aside (blocks). */
    static float tug(int seed, int count, int born, float ticks, float progress) {
        float sum = 0;
        for (int i = 0; i < count; i++) if ((born & 1 << i) == 0) sum += stir(seed, i, ticks - 2, progress);
        return -TUG / STIR_WIDE * sum;
    }
}
