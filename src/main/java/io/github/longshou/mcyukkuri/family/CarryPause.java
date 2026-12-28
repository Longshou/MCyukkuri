package io.github.longshou.mcyukkuri.family;

/**
 * Pure policy for remembering why a parent just set a child down, so re-lift suppression lasts while that reason still holds
 * instead of expiring blindly on a flat cooldown. No {@code net.minecraft.*} imports so unit tests can exercise it directly.
 */
final class CarryPause {
    /** Distance (blocks) a child or parent must move from the set-down spot before a place-bound reason reopens. */
    static final double MOVED_AWAY = 1.5;

    /** The world facts read right now for deciding whether the remembered set-down reason still holds. */
    record Facts(
            long now,
            double childX, double childY, double childZ,
            double carrierX, double carrierY, double carrierZ,
            boolean hasHome, int homeX, int homeY, int homeZ,
            float childNutrition,
            boolean feedingThisChild,
            boolean carrierNeedsBlock,
            boolean carrierEating,
            boolean carrierSleeping,
            boolean carrierBroken,
            boolean dangerPresent,
            boolean marching,
            boolean hasErrand
    ) {}

    private final long settleUntil;
    private final String reason;
    private final double childX, childY, childZ;
    private final double carrierX, carrierY, carrierZ;
    private final boolean hasHome;
    private final int homeX, homeY, homeZ;

    CarryPause(long settleUntil, String reason,
               double childX, double childY, double childZ,
               double carrierX, double carrierY, double carrierZ,
               boolean hasHome, int homeX, int homeY, int homeZ) {
        this.settleUntil = settleUntil;
        this.reason = reason == null ? "" : reason;
        this.childX = childX;
        this.childY = childY;
        this.childZ = childZ;
        this.carrierX = carrierX;
        this.carrierY = carrierY;
        this.carrierZ = carrierZ;
        this.hasHome = hasHome;
        this.homeX = homeX;
        this.homeY = homeY;
        this.homeZ = homeZ;
    }

    String reason() { return reason; }
    long settleUntil() { return settleUntil; }

    /** Whether the reason this child was just set down here still holds now. */
    boolean stillHolds(Facts f) {
        return switch (reason) {
            case "feeding" -> f.childNutrition() < 40
                    && (f.feedingThisChild() || childNear(f) || f.now() < settleUntil);
            case "arrived_home" -> !f.marching() && !f.dangerPresent() && sameHome(f) && childNear(f);
            case "reached_nest", "reached_cover" -> !f.marching() && !f.dangerPresent() && childNear(f);
            case "carrier_need" -> f.carrierNeedsBlock();
            case "carrier_eating" -> f.carrierEating();
            case "carrier_sleeping" -> f.carrierSleeping();
            case "carrier_broken" -> f.carrierBroken();
            case "no_home" -> !f.hasHome();
            case "errand_ended" -> !f.hasErrand() && childNear(f) && carrierNear(f);
            case "migration_ended" -> !f.marching() && childNear(f) && carrierNear(f);
            case "seat_blocked", "timeout", "release", "predator_set_down" ->
                    (f.now() < settleUntil) || (childNear(f) && carrierNear(f) && (!hasHome || sameHome(f)));
            default -> f.now() < settleUntil;
        };
    }

    private boolean childNear(Facts f) {
        return near(f.childX(), f.childY(), f.childZ(), childX, childY, childZ);
    }

    private boolean carrierNear(Facts f) {
        return near(f.carrierX(), f.carrierY(), f.carrierZ(), carrierX, carrierY, carrierZ);
    }

    private boolean sameHome(Facts f) {
        return hasHome && f.hasHome() && f.homeX() == homeX && f.homeY() == homeY && f.homeZ() == homeZ;
    }

    private static boolean near(double ax, double ay, double az, double bx, double by, double bz) {
        double dx = ax - bx, dy = ay - by, dz = az - bz;
        return dx * dx + dy * dy + dz * dz < MOVED_AWAY * MOVED_AWAY;
    }
}
