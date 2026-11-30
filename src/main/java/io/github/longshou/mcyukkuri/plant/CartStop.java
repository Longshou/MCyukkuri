package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Geometry and the vehicle writes of a stop cell (a plain rail cell): which cart is there, holding it, launching it. The writes are on the
 * cart (a vehicle), never on a body. A stop never creates a cart: a vanilla empty minecart resting on a stop cell is adopted.
 */
public final class CartStop {
    /** A cart is held while its centre is within this of the cell centre along the rail; it counts as at the stop within {@link #AT_ALONG}. */
    public static final double HOLD_ALONG = .45, AT_ALONG = .55, AT_ACROSS = .6;
    /** A cart is at rest below this horizontal speed squared. */
    public static final double REST_SPEED_SQR = 1e-3;
    /** Launch speeds (blocks per tick): a hop of up to {@link #SHORT_HOP} blocks, and a longer one. The cart's own slowdown is 0.997 per tick. */
    public static final double SHORT_SPEED = .28, LONG_SPEED = .40, SHORT_HOP = 4;

    private CartStop() {}

    /** The horizontal offset of a point from a cell centre is inside the stop window ({@code along} the rail direction, else across). */
    public static boolean inWindow(double dx, double dz, double alongX, double alongZ, double along) {
        double a = Math.abs(dx * alongX + dz * alongZ);
        double c = Math.abs(dx * alongZ - dz * alongX);
        return a <= along && c <= AT_ACROSS;
    }

    public static double launchSpeed(double hop) { return hop <= SHORT_HOP ? SHORT_SPEED : LONG_SPEED; }

    /** The minecart whose centre is within the stop window of this cell, or null; a resting vanilla minecart there is adopted into the plant. */
    public static Minecart cartAt(ServerLevel level, BlockPos cell, double along) {
        var centre = Vec3.atBottomCenterOf(cell);
        var box = new AABB(centre.x - 1.2, cell.getY() - .2, centre.z - 1.2, centre.x + 1.2, cell.getY() + 1.5, centre.z + 1.2);
        for (Minecart cart : level.getEntitiesOfClass(Minecart.class, box, Minecart::isAlive)) {
            double dx = cart.getX() - centre.x, dz = cart.getZ() - centre.z;
            if (Math.max(Math.abs(dx), Math.abs(dz)) > along) continue;
            if (!cart.getTags().contains(PlantKeys.CART)) {
                if (!resting(cart)) continue;
                cart.addTag(PlantKeys.CART);
                GameplayLog.event(cart, PlantKeys.LOG, "cart_adopted cell={}", cell.toShortString());
            }
            return cart;
        }
        return null;
    }

    public static Minecart cartAt(ServerLevel level, BlockPos cell) { return cartAt(level, cell, AT_ALONG); }

    public static boolean resting(Minecart cart) { return cart.getDeltaMovement().horizontalDistanceSqr() < REST_SPEED_SQR; }

    /** Any minecart at all on or next to this cell: the stop is not free. */
    public static boolean occupied(ServerLevel level, BlockPos cell) {
        return !level.getEntitiesOfClass(Minecart.class, new AABB(cell).inflate(.9, .5, .9), Minecart::isAlive).isEmpty();
    }

    public static boolean hasRider(Minecart cart) { return !cart.getPassengers().isEmpty(); }

    public static void hold(Minecart cart) { cart.setDeltaMovement(Vec3.ZERO); }

    /** Sends the cart along the unit direction toward {@code to}. */
    public static void launch(Minecart cart, BlockPos from, BlockPos to) {
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double hop = Math.abs(dx) + Math.abs(dz);
        double speed = launchSpeed(hop);
        cart.setDeltaMovement(Math.signum(dx) * speed, 0, Math.signum(dz) * speed);
        GameplayLog.event(cart, PlantKeys.LOG, "cart_depart from={} to={} speed={}", from.toShortString(), to.toShortString(), speed);
    }

    public static List<String> doneTags(Minecart cart) { return cart.getTags().stream().filter(t -> t.startsWith("plant_done_")).toList(); }
}
