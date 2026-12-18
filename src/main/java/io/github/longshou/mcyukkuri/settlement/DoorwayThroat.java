package io.github.longshou.mcyukkuri.settlement;

/** Pure 2D geometry for a burrow's one-wide doorway throat (entrance cell through two cells outward along facing). */
final class DoorwayThroat {
    static final double CLEAR_BUFFER = .15;
    private static final double THROAT_LENGTH = 2.0;

    private DoorwayThroat() {}

    /**
     * Whether an axis-aligned box [minX,maxX]x[minZ,maxZ] encroaches within {@code clearance} of the
     * throat centreline segment from (ex + 0.5, ez + 0.5) to (ex + 0.5 + 2*fx, ez + 0.5 + 2*fz).
     */
    static boolean blocks(double cx, double cz, int fx, int fz,
                          double minX, double minZ, double maxX, double maxZ, double clearance) {
        int rx = -fz, rz = fx;
        double uA = (minX - cx) * fx + (minZ - cz) * fz;
        double uB = (maxX - cx) * fx + (maxZ - cz) * fz;
        double uMin = Math.min(uA, uB), uMax = Math.max(uA, uB);
        double vA = (minX - cx) * rx + (minZ - cz) * rz;
        double vB = (maxX - cx) * rx + (maxZ - cz) * rz;
        double vMin = Math.min(vA, vB), vMax = Math.max(vA, vB);
        double du = Math.max(0, Math.max(uMin - THROAT_LENGTH, -uMax));
        double dv = Math.max(0, Math.max(vMin, -vMax));
        // Matches Detour.Box.gap (Chebyshev / max-axis distance) used by YukkuriGroundNavigation.
        return Math.max(du, dv) < clearance;
    }

    /**
     * Remaining distance (blocks) the box must slide along cardinal push unit (px, pz) before clearing
     * the burrow throat by {@code clearMargin}. Zero once clear; infinity for inward pushes (-fx, -fz).
     */
    static double remaining(double cx, double cz, int fx, int fz, int px, int pz,
                            double minX, double minZ, double maxX, double maxZ, double clearMargin) {
        if (px == -fx && pz == -fz) return Double.POSITIVE_INFINITY;
        if (!blocks(cx, cz, fx, fz, minX, minZ, maxX, maxZ, clearMargin)) return 0;
        int rx = -fz, rz = fx;
        double uA = (minX - cx) * fx + (minZ - cz) * fz;
        double uB = (maxX - cx) * fx + (maxZ - cz) * fz;
        double uMin = Math.min(uA, uB);
        double vA = (minX - cx) * rx + (minZ - cz) * rz;
        double vB = (maxX - cx) * rx + (maxZ - cz) * rz;
        double vMin = Math.min(vA, vB), vMax = Math.max(vA, vB);
        if (px == fx && pz == fz) return Math.max(0, THROAT_LENGTH + clearMargin - uMin);
        if (px == rx && pz == rz) return Math.max(0, clearMargin - vMin);
        return Math.max(0, vMax + clearMargin);
    }

    /** Longitudinal coordinate along outward facing (0 = entrance centre, 1 = notch, 2 = outside threshold). */
    static double along(double cx, double cz, int fx, int fz, double x, double z) {
        return (x - cx) * fx + (z - cz) * fz;
    }

    /** True when the actor stands on the counter-clockwise side of the remains, so pushing clockwise moves away from the actor. */
    static boolean preferClockwise(int fx, int fz, double rx, double rz, double ax, double az) {
        int cwx = -fz, cwz = fx;
        return (rx - ax) * cwx + (rz - az) * cwz >= 0;
    }
}
