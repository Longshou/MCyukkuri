package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * The last steps of depositing at or withdrawing from a forage pile: walk to the feeding side, face the heap and keep the
 * mouth on it for {@link #TICKS}. Only one animal stands at the pile at a time; the others wait a little way off. One that is done
 * there and only stands about is in the way like any other idle body: the next one walks up and it steps aside.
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
    public boolean tick(ForagePileBlockEntity pile) { return tick(pile, null) == SurfaceApproach.Result.ARRIVED; }
    /** The same on {@code way}, the walk of a caller that has no time of its own for this; {@code ARRIVED} only when it has stayed long enough. */
    public SurfaceApproach.Result tick(ForagePileBlockEntity pile, GoTo.Travel way) {
        var at = approach(pile, .65, way);
        contact = at == SurfaceApproach.Result.ARRIVED ? contact + 1 : 0;
        return contact > 0 && contact < TICKS ? SurfaceApproach.Result.MOVING : at;
    }

    /** A timed action must still hold the feeding side, on the ground and facing the heap, at impact. */
    public SurfaceApproach.Result approach(ForagePileBlockEntity pile, double speed) { return approach(pile, speed, null); }
    private SurfaceApproach.Result approach(ForagePileBlockEntity pile, double speed, GoTo.Travel way) {
        Vec3 stand = pile.standPoint(entity);
        if (near(stand)) {
            // The feeding side is held by whoever physically stands on it; the others wait a little way off.
            var other = SurfaceApproach.occupant(entity, stand);
            if (other != null && atStand(other, pile.standPoint(other)) && atWork(other)) {
                if (way != null) way.stop();
                SurfaceApproach.halt(entity);
                SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), pile.touchPoint()));
                return SurfaceApproach.Result.WAITING;
            }
        }
        if (way != null) switch (way.tick("pile_contact", entity, stand, speed, () -> atStand(entity, stand))) {
            case DONE -> {}
            case RUNNING -> { return SurfaceApproach.Result.MOVING; }
            default -> { return SurfaceApproach.Result.BLOCKED; }
        }
        else if (!atStand(entity, stand)) {
            var route = SurfaceApproach.walkResult(entity, stand, null, speed);
            return route == SurfaceApproach.Result.ARRIVED ? SurfaceApproach.Result.BLOCKED : route;
        }
        SurfaceApproach.halt(entity);
        Vec3 touch = pile.touchPoint();
        float yaw = SurfaceApproach.yaw(entity.position(), touch);
        SurfaceApproach.face(entity, yaw);
        if (Math.abs(Mth.wrapDegrees(yaw - entity.getYRot())) > 15) return SurfaceApproach.Result.MOVING;
        return ItemContact.clear(entity, MouthPlacement.position(entity), touch)
                ? SurfaceApproach.Result.ARRIVED : SurfaceApproach.Result.BLOCKED;
    }

    private static boolean atWork(YukkuriEntity body) {
        var task = body.moveOwner();
        return task != null && !body.isIdleMoveOwner(task);
    }

    private static boolean atStand(YukkuriEntity body, Vec3 stand) {
        return body.onGround() && Math.abs(body.getY() - stand.y) < .6
                && body.position().subtract(stand).horizontalDistanceSqr() < .09;
    }
}
