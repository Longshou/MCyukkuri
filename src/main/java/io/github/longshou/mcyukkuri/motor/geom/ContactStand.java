package io.github.longshou.mcyukkuri.motor.geom;

/** Nominal clear-floor stands shared by gameplay and the pose review. Distances are in blocks. */
public final class ContactStand {
    public static final double MOUTH_CLEARANCE = .10;

    private ContactStand() {}

    public static double feeding(double width, double peerWidth) {
        return (width + peerWidth) * .5 + MOUTH_CLEARANCE - MOUTH_CLEARANCE * .5;
    }

    public static double courtRear(double width, double peerWidth) {
        return (width + peerWidth) * .5 * .9;
    }

    /** Tangency of the square collision footprints along the given horizontal bearing. */
    public static double tangent(double width, double peerWidth, double x, double z) {
        return (width + peerWidth) * .5 / Math.max(Math.abs(x), Math.abs(z));
    }

    /**
     * Half-width of a partner's core obstacle box for a contact stand at horizontal offset ({@code dx}, {@code dz}) from the
     * partner: keeps the partner's middle off the route while guaranteeing the stand itself lies outside the box inflated by
     * {@code actorWidth * .5 + clearance} at every bearing (cardinal or diagonal). Returns negative when even a point core at
     * the partner's centre would enclose the stand.
     */
    public static double coreHalf(double actorWidth, double peerWidth, double dx, double dz, double clearance) {
        double reach = Math.max(Math.abs(dx), Math.abs(dz));
        double cap = reach - actorWidth * .5 - clearance - .02;
        return cap < 0 ? -1 : Math.min(peerWidth * .5, cap);
    }
}
