package io.github.longshou.mcyukkuri.settlement;

/**
 * Pure 2D geometry of the one-wide way into a burrow: the centre line from two cells outside the entrance cell to the middle of the
 * first cell inside whose floor opens to a side. A body on that line shuts the way for everybody who has to walk it.
 *
 * @param cx    middle of the entrance cell
 * @param cz    middle of the entrance cell
 * @param fx    outward facing
 * @param fz    outward facing
 * @param inner how many cells in from the entrance the first wide cell lies
 */
record DoorwayThroat(double cx, double cz, int fx, int fz, int inner) {
    static final double CLEAR_BUFFER = .15;
    private static final double OUTER = 2.0;

    /** Whether an axis-aligned box [minX,maxX]x[minZ,maxZ] comes within {@code clearance} of the centre line. */
    boolean blocks(double minX, double minZ, double maxX, double maxZ, double clearance) {
        double uMin = Math.min(along(minX, minZ), along(maxX, maxZ)), uMax = Math.max(along(minX, minZ), along(maxX, maxZ));
        double vMin = Math.min(across(minX, minZ), across(maxX, maxZ)), vMax = Math.max(across(minX, minZ), across(maxX, maxZ));
        double du = Math.max(0, Math.max(uMin - OUTER, -inner - uMax));
        double dv = Math.max(0, Math.max(vMin, -vMax));
        // Matches Detour.Box.gap (Chebyshev / max-axis distance) used by YukkuriGroundNavigation.
        return Math.max(du, dv) < clearance;
    }

    /** How far (blocks) the box must slide along the cardinal push unit (px, pz) to leave the way clear by {@code clearMargin}; zero once clear. */
    double remaining(int px, int pz, double minX, double minZ, double maxX, double maxZ, double clearMargin) {
        if (!blocks(minX, minZ, maxX, maxZ, clearMargin)) return 0;
        double uMin = Math.min(along(minX, minZ), along(maxX, maxZ)), uMax = Math.max(along(minX, minZ), along(maxX, maxZ));
        double vMin = Math.min(across(minX, minZ), across(maxX, maxZ)), vMax = Math.max(across(minX, minZ), across(maxX, maxZ));
        if (px == fx && pz == fz) return Math.max(0, OUTER + clearMargin - uMin);
        if (px == -fx && pz == -fz) return Math.max(0, uMax + inner + clearMargin);
        if (px == -fz && pz == fx) return Math.max(0, clearMargin - vMin);
        return Math.max(0, vMax + clearMargin);
    }

    /** Longitudinal coordinate along the outward facing (0 = middle of the entrance cell, negative = into the burrow). */
    double along(double x, double z) { return (x - cx) * fx + (z - cz) * fz; }

    private double across(double x, double z) { return (z - cz) * fx - (x - cx) * fz; }

    /** True when the actor stands on the counter-clockwise side of the remains, so pushing clockwise moves away from the actor. */
    boolean preferClockwise(double rx, double rz, double ax, double az) { return across(rx, rz) >= across(ax, az); }
}
