package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriView;
import net.minecraft.core.particles.ParticleTypes;

/** Tears and sweat of a body in the hand: they fly off to both sides of the eyes in the moment it throws itself against the hand, and at no other. */
final class StruggleDrops {
    private StruggleDrops() {}

    /** @param hard how hard it has just thrown itself (0..1), 0 in every other frame */
    static void fling(YukkuriView body, float hard) {
        if (hard < .2f) return;
        var random = body.level().random;
        double yaw = Math.toRadians(body.bodyYaw()), aheadX = -Math.sin(yaw), aheadZ = Math.cos(yaw), sideX = Math.cos(yaw), sideZ = Math.sin(yaw);
        double half = body.getBbWidth() * .5, speed = .16 * Math.sqrt(body.getBbWidth());
        int each = hard > .7f ? 2 : 1;
        for (int side = -1; side <= 1; side += 2)
            for (int i = 0; i < each; i++) {
                double out = side * (.55 + .5 * random.nextDouble()), ahead = 1.05 - .35 * random.nextDouble();
                body.level().addParticle(ParticleTypes.SPLASH, body.getX() + (aheadX * ahead + sideX * out) * half,
                        body.getY() + body.getBbHeight() * (.5 + .3 * random.nextDouble()), body.getZ() + (aheadZ * ahead + sideZ * out) * half,
                        (sideX * side + aheadX * .3) * speed, 0, (sideZ * side + aheadZ * .3) * speed);
            }
    }
}
