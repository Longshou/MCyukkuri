package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.particles.ParticleTypes;

/** The breath that bursts out of a puffed-up body: a small white cloud to each side of the mouth as the drawn clip passes its {@code burst} marker. */
final class PuffBreath {
    /** Clouds to each side, their speed (blocks per tick for a full-grown body) and the height of the mouth in the body's box. */
    private static final int CLOUDS = 3;
    private static final double SPEED = .09, MOUTH = .28;
    private static final Map<YukkuriView, Float> drawn = new WeakHashMap<>();

    static void drawn(YukkuriView body, String clip, float seconds) {
        if (!YukkuriAction.puffClip(clip)) {
            drawn.remove(body);
            return;
        }
        Float before = drawn.put(body, seconds), burst = ClipMarkers.of(clip).markers().get("burst");
        if (before == null || burst == null || before >= burst || seconds < burst) return;
        double yaw = Math.toRadians(body.bodyYaw()), aheadX = -Math.sin(yaw), aheadZ = Math.cos(yaw), sideX = Math.cos(yaw), sideZ = Math.sin(yaw);
        double half = body.getBbWidth() * .5, speed = SPEED * Math.sqrt(body.getBbWidth());
        for (int side = -1; side <= 1; side += 2)
            for (int i = 0; i < CLOUDS; i++) {
                double out = side * (.35 + .12 * i), ahead = 1.05 - .1 * i, push = speed * (1 + .5 * i);
                body.level().addParticle(ParticleTypes.POOF,
                        body.getX() + (aheadX * ahead + sideX * out) * half, body.getY() + body.getBbHeight() * MOUTH, body.getZ() + (aheadZ * ahead + sideZ * out) * half,
                        (sideX * side * .8 + aheadX * .6) * push, .01, (sideZ * side * .8 + aheadZ * .6) * push);
            }
    }

    private PuffBreath() {}
}
