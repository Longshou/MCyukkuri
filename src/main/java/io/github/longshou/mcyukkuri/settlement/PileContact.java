package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * The last steps of depositing at or withdrawing from a forage pile: walk to the feeding side, face the heap and keep the
 * mouth on it for {@link #TICKS}. Only one animal holds the pile at a time; the others wait a little way off.
 */
public final class PileContact {
    public static final int TICKS = 20;
    private static final double NEAR_SQR = 2.5 * 2.5;
    private final YukkuriEntity entity;
    private int contact;
    public PileContact(YukkuriEntity entity) { this.entity = entity; }
    public void reset() { contact = 0; }
    /** Within the distance at which this animal takes (or waits for) the pile's single mouth slot. */
    public boolean near(ForagePileBlockEntity pile) { return near(pile.standPoint(entity)); }
    public boolean near(Vec3 stand) { return entity.distanceToSqr(stand) < NEAR_SQR; }
    /** One tick of the final approach and contact; true when the mouth has stayed on the pile long enough. */
    public boolean tick(ForagePileBlockEntity pile) {
        contact = approach(pile, .65) == SurfaceApproach.Result.ARRIVED ? contact + 1 : 0;
        return contact >= TICKS;
    }

    /** A timed action must still hold the feeding side, on the ground and facing the heap, at impact. */
    public SurfaceApproach.Result approach(ForagePileBlockEntity pile, double speed) {
        long now = entity.level().getGameTime();
        Vec3 stand = pile.standPoint(entity);
        if (near(stand)) {
            // The reservation expires during a meal. Its first user can still physically occupy the feeding side.
            var other = SurfaceApproach.occupant(entity, stand);
            if (other != null && atStand(other, pile.standPoint(other)) || !pile.reserve(entity.getUUID(), now)) {
                SurfaceApproach.halt(entity);
                SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), pile.touchPoint()));
                return SurfaceApproach.Result.WAITING;
            }
        }
        if (!atStand(entity, stand)) {
            var route = SurfaceApproach.walkResult(entity, stand, null, speed);
            return route == SurfaceApproach.Result.ARRIVED ? SurfaceApproach.Result.BLOCKED : route;
        }
        SurfaceApproach.halt(entity);
        Vec3 touch = pile.touchPoint();
        float yaw = SurfaceApproach.yaw(entity.position(), touch);
        SurfaceApproach.face(entity, yaw);
        if (Math.abs(Mth.wrapDegrees(yaw - entity.getYRot())) > 15) return SurfaceApproach.Result.WAITING;
        return ItemContact.clear(entity, MouthPlacement.position(entity), touch)
                ? SurfaceApproach.Result.ARRIVED : SurfaceApproach.Result.BLOCKED;
    }

    private static boolean atStand(YukkuriEntity body, Vec3 stand) {
        return body.onGround() && Math.abs(body.getY() - stand.y) < .6
                && body.position().subtract(stand).horizontalDistanceSqr() < .09;
    }
}
