package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.pose.WallYield;
import org.joml.Vector2f;

/** One body's projection in one direction in the current render pass. */
final class PartnerProjection {
    int lastPartner = -1;
    private long frame = Long.MIN_VALUE;
    private float partial;
    private double x, z, reach;
    private YukkuriModel model;
    private int headwear, flags;
    private boolean accessory;
    private double scale;
    private WallYield.Bounds loose;
    /** The hat's tip as last drawn, and when: a brim follows its neighbours within a few ticks, never in one frame. */
    private final Vector2f tip = new Vector2f();
    private double tipped = Double.NaN;

    /** Let the drawn tip follow {@code target} and return it there. */
    void tipHat(Vector2f target, double now) {
        double ticks = now - tipped;
        if (ticks >= 0 && ticks < 20) tip.lerp(target, (float)(1 - Math.exp(-ticks / 3)), target);
        if (target.lengthSquared() < 1e-4f) target.zero();
        tip.set(target);
        tipped = now;
    }

    WallYield.Bounds bounds(YukkuriView actor) {
        var current = YukkuriModel.get(actor.assetId());
        double size = (double)actor.getScale() * actor.growthScale();
        if (current != model || scale != size || flags != actor.subspeciesFlags()
                || headwear != actor.visibleHeadwear() || accessory != actor.hasVisibleAccessory()) {
            model = current;
            scale = size;
            flags = actor.subspeciesFlags();
            headwear = actor.visibleHeadwear();
            accessory = actor.hasVisibleAccessory();
            loose = WallClearance.bounds(actor, model);
        }
        return loose;
    }

    boolean matches(long frame, float partial, double x, double z) {
        return this.frame == frame && this.partial == partial && this.x == x && this.z == z;
    }

    double store(long frame, float partial, double x, double z, double reach) {
        this.frame = frame;
        this.partial = partial;
        this.x = x;
        this.z = z;
        return this.reach = reach;
    }

    double reach() { return reach; }
}
