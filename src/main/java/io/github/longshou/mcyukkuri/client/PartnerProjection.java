package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.pose.BrimTip;
import io.github.longshou.mcyukkuri.pose.WallYield;
import org.joml.Matrix4f;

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
    /** How far this body's hat is pushed by its neighbours. */
    final BrimTip.Push push = new BrimTip.Push();
    /** The head and the hat as last drawn, rest model units to blocks from the feet; a neighbour's brim gives way to them. */
    final Matrix4f head = new Matrix4f(), hat = new Matrix4f();
    boolean posed;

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
