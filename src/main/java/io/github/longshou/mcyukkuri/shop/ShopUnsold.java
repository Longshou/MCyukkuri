package io.github.longshou.mcyukkuri.shop;

/**
 * Pure decision for removing an unsold adult stock body at restock.
 * Never removes while a player is buying, holding a reservation, viewing it on the live shop roster,
 * or watching the very body at arm's length.
 */
final class ShopUnsold {
    /** Arm's-length distance (blocks) at which a watching player keeps the stock animal in place until they look away or step back. */
    static final double WATCH_RANGE = 5.0;
    /** Cosine of the player's gaze half-angle (60 degrees): matches Sight.HUMAN_FACING. */
    static final double WATCH_FACING = 0.5;

    private ShopUnsold() {}

    static boolean mayRemoveNow(boolean adult, boolean reserved, boolean ordered, boolean busy,
                                boolean watchedAtArmsLength, boolean buyerViewing) {
        return adult && !reserved && !ordered && !busy && !watchedAtArmsLength && !buyerViewing;
    }

    static boolean watchedAtArmsLength(boolean awake, double distanceSq, double facingDot, boolean visible) {
        return awake && visible && distanceSq <= WATCH_RANGE * WATCH_RANGE && facingDot >= WATCH_FACING;
    }
}
