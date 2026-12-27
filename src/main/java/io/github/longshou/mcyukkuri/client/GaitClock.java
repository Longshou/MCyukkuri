package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriView;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.phys.Vec3;

/**
 * A walking or flapping clip beats at the pace the body really travels: a worn, weak body keeps its wobble and wingbeat
 * but takes slower strokes instead of gliding on the full-speed clip. The clip keeps its own clock while the body
 * travels at its ordinary pace.
 */
final class GaitClock {
    /** A very slow body still beats its clip at half rate; a fast one never beats more than 1.3 times. */
    private static final double LOWEST = .5, HIGHEST = 1.3;
    private static final class Sample {
        long start;
        double x, y, z, time;
        float seconds;
        void set(long start, Vec3 at, double time, float seconds) {
            this.start = start;
            this.x = at.x;
            this.y = at.y;
            this.z = at.z;
            this.time = time;
            this.seconds = seconds;
        }
    }
    private static final Map<YukkuriView, Sample> samples = new WeakHashMap<>();

    static float seconds(YukkuriView body, float partial, float ordinary) {
        double reference = reference(body.getAnimationId());
        if (reference == 0 || body.isPassenger()) {
            samples.remove(body);
            return ordinary;
        }
        Vec3 at = body.getPosition(partial);
        double time = body.level().getGameTime() + partial;
        var previous = samples.get(body);
        long start = body.getAnimationStartTick();
        if (previous == null) {
            previous = new Sample();
            previous.set(start, at, time, ordinary);
            samples.put(body, previous);
            return ordinary;
        }
        if (previous.start != start || time < previous.time) {
            previous.set(start, at, time, ordinary);
            return ordinary;
        }
        double ticks = time - previous.time;
        if (ticks <= 0) return previous.seconds;
        double dx = at.x - previous.x, dz = at.z - previous.z;
        double pace = Math.sqrt(dx * dx + dz * dz) / ticks;
        float seconds = previous.seconds + (float) (ticks / 20 * Math.clamp(pace / reference, LOWEST, HIGHEST));
        previous.x = at.x;
        previous.y = at.y;
        previous.z = at.z;
        previous.time = time;
        previous.seconds = seconds;
        return seconds;
    }

    private static double reference(String clip) {
        return DrawnLog.gaitReference(clip);
    }

    private GaitClock() {}
}
