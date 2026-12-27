package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.action.Swim;
import io.github.longshou.mcyukkuri.motor.geom.AbilityMath;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.phys.Vec3;

/** Locomotion clip time follows rendered body or ridden hull distance; a bare-braid stroke keeps the stick's beat at its slower pace. */
final class WaterMotionClock {
    private static final class Sample {
        long start;
        double x, y, z;
        float seconds;
        void set(long start, Vec3 at, float seconds) {
            this.start = start;
            this.x = at.x;
            this.y = at.y;
            this.z = at.z;
            this.seconds = seconds;
        }
    }
    private static final Map<YukkuriView, Sample> samples = new WeakHashMap<>();

    static float seconds(YukkuriView body, float partial, float ordinary) {
        String action = body.motorAction();
        String clip = body.getAnimationId();
        boolean swimming = action.equals(Swim.ID)
                && (clip.equals(YukkuriAction.WATER_FLAIL.id()) || clip.equals(YukkuriAction.WATER_FLAIL_TAIL.id()))
                && body.profile().aquatic();
        boolean paddling = action.equals(Paddle.ID) && (clip.equals(Paddle.CLIP) || clip.equals(Paddle.BRAID_CLIP));
        if (!swimming && !paddling) {
            samples.remove(body);
            return ordinary;
        }
        var hat = body.vehicleHat();
        Vec3 at = hat == null ? body.getPosition(partial) : hat.getPosition(partial);
        long start = body.motorStart();
        var previous = samples.get(body);
        if (previous == null) {
            previous = new Sample();
            previous.set(start, at, 0);
            samples.put(body, previous);
            return 0;
        }
        float seconds;
        if (previous.start != start) {
            seconds = 0;
        } else {
            double dx = at.x - previous.x, dz = at.z - previous.z;
            seconds = previous.seconds
                    + (float) (Math.sqrt(dx * dx + dz * dz) / (20 * AbilityMath.Coefficients.DEFAULTS.swimSpeed() * Paddle.clipPace(clip)));
        }
        previous.set(start, at, seconds);
        return seconds;
    }

    private WaterMotionClock() {}
}
