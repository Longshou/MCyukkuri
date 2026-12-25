package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.geom.SideProfile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Stands for two bodies pressing side by side, from the fitted runtime meshes posed by lore/side_profile.py.
 */
public final class SideContact {
    private static final double EMBRACE_BAND = SideProfile.JSON.number("embrace.height_band");
    private static final SideProfile.Table HUDDLE = SideProfile.table("", SideProfile.JSON.number("band"), 0),
            HUG = SideProfile.table("embrace.parent", EMBRACE_BAND, 9), NESTLE = SideProfile.table("embrace.young", EMBRACE_BAND, 12);
    /** Offsets in front of or behind the partner tried for the stand (blocks): up to a quarter block, so bows and hair can pass. */
    private static final double[] BEHIND = {-.25, -.1875, -.125, -.0625, 0, .0625, .125, .1875, .25};

    /**
     * The feet of {@code mover} pressed against {@code partner}'s right side ({@code right}) or left side, both facing {@code yaw}
     * (the partner holds still), on the partner's floor; the caller finds the real floor there.
     */
    public static Vec3 beside(YukkuriEntity mover, YukkuriEntity partner, float yaw, boolean right) {
        var theirs = HUDDLE.of(body(partner));
        var mine = HUDDLE.of(body(mover));
        double across, behind = 0;
        if (theirs == null || mine == null) across = (mover.getBbWidth() + partner.getBbWidth()) * .5 + .02;
        else {
            // On the partner's right, the mover has the partner on its own left.
            var stand = SideProfile.closest(right ? theirs.right() : theirs.left(), scale(partner),
                    right ? mine.left() : mine.right(), scale(mover), 0, BEHIND);
            // Walking may stop on the inside edge of its arrival envelope; that edge must still clear the posed surfaces.
            across = stand.across() + SurfaceApproach.ARRIVAL; behind = stand.behind();
        }
        return offset(partner.position(), yaw, right, across, behind);
    }

    /**
     * The feet of {@code young} squeezed against {@code parent}'s right side ({@code right}) or left side in the embrace (kin_hug and
     * kin_nestle), both facing {@code yaw}: level with her, as deep into both cheeks as they give.
     */
    public static Vec3 embrace(YukkuriEntity young, YukkuriEntity parent, float yaw, boolean right) {
        var hers = HUG.of(body(parent));
        var its = NESTLE.of(body(young));
        double across = hers == null || its == null ? (young.getBbWidth() + parent.getBbWidth()) * .5
                : SideProfile.touching(right ? hers.right() : hers.left(), scale(parent), right ? its.left() : its.right(), scale(young), 0, 0);
        return offset(parent.position(), yaw, right, across, 0);
    }

    /**
     * The feet of {@code mover} for the nuzzle at {@code partner}'s left side, both facing {@code yaw}, {@code lift} blocks above the
     * partner's: held for all of it. Off the level nothing may stand between the cheeks where they meet.
     */
    public static Vec3 nuzzle(YukkuriEntity mover, YukkuriEntity partner, float yaw, double lift) {
        var contact = SideProfile.nuzzle(body(partner), body(mover), lift);
        if (contact == null) return null;
        var stand = offset(partner.position().add(0, lift, 0), yaw, false, contact.across(), 0);
        if (lift == 0) return stand;
        var from = offset(partner.position().add(0, contact.height(), 0), yaw, false, 0, contact.depth());
        var to = offset(from, yaw, false, contact.across(), 0);
        return mover.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mover))
                .getType() == HitResult.Type.MISS ? stand : null;
    }

    private static Vec3 offset(Vec3 partner, float yaw, boolean right, double across, double behind) {
        // A body facing yaw has (-cos, -sin) on its right and (sin, -cos) behind it (x, z).
        double rad = Math.toRadians(yaw), side = right ? 1 : -1;
        return partner.add(-Math.cos(rad) * across * side + Math.sin(rad) * behind, 0,
                -Math.sin(rad) * across * side - Math.cos(rad) * behind);
    }

    /** Blocks per model unit of this body as drawn (growth and scale). */
    private static double scale(YukkuriEntity body) { return body.growthScale() * body.getScale() / 16; }

    private static SideProfile.Body body(YukkuriEntity body) {
        return new SideProfile.Body(body.subspecies().assetId(), scale(body), body.livePregnancyProgress());
    }

    private SideContact() {}
}
