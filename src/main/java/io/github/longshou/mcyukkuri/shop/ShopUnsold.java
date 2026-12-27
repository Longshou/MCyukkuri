package io.github.longshou.mcyukkuri.shop;

/**
 * Pure decision for removing an unsold adult stock body at restock.
 * Never removes while reserved, inside the post-reservation grace window, being bought, busy, carried, ridden,
 * operated on, leashed, carrying a young one, viewed on the live shop roster, or watched at arm's length.
 */
final class ShopUnsold {
    /** Arm's-length distance (blocks) at which a watching player keeps the stock animal in place until they look away or step back. */
    static final double WATCH_RANGE = 5.0;
    /** Cosine of the player's gaze half-angle (60 degrees): matches Sight.HUMAN_FACING. */
    static final double WATCH_FACING = 0.5;

    private ShopUnsold() {}

    static boolean mayRemoveNow(boolean adult, boolean reserved, boolean ordered, boolean inGrace, boolean busy,
                                boolean passenger, boolean vehicle, boolean operating, boolean leashed,
                                boolean carryingYoung, boolean watchedAtArmsLength, boolean buyerViewing) {
        return adult && !reserved && !ordered && !inGrace && !busy && !passenger && !vehicle
                && !operating && !leashed && !carryingYoung && !watchedAtArmsLength && !buyerViewing;
    }

    /** Marks every eligible unsold adult that cannot vanish right now so it goes at the next clear moment, not next restock. */
    static boolean shouldMarkUnsold(boolean adult, boolean reserved, boolean inGrace) {
        return adult && !reserved && !inGrace;
    }

    static boolean watchedAtArmsLength(boolean awake, double distanceSq, double facingDot, boolean visible) {
        return awake && visible && distanceSq <= WATCH_RANGE * WATCH_RANGE && facingDot >= WATCH_FACING;
    }
}
