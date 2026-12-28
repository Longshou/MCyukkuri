package io.github.longshou.mcyukkuri.client.capture;

/** Pure geometry helpers for capture cameras (no Minecraft imports, tested directly via JUnit). */
public final class CaptureCameraMath {
    public record Vec3d(double x, double y, double z) {
        public Vec3d add(double dx, double dy, double dz) { return new Vec3d(x + dx, y + dy, z + dz); }
        public double horizDist(Vec3d o) { return Math.hypot(x - o.x, z - o.z); }
        public double dist(Vec3d o) { return Math.sqrt((x - o.x) * (x - o.x) + (y - o.y) * (y - o.y) + (z - o.z) * (z - o.z)); }
    }

    private CaptureCameraMath() {}

    /** Unit forward direction on the XZ plane for Minecraft yaw in degrees (0 = +Z, 90 = -X). */
    public static Vec3d forward(double yawDeg) {
        double r = Math.toRadians(yawDeg);
        return new Vec3d(-Math.sin(r), 0.0, Math.cos(r));
    }

    /** Exact Minecraft camera pose {@code {x, y, z, yawDeg, pitchDeg}} looking from {@code pos} at {@code aim}. */
    public static double[] tripodPose(Vec3d pos, Vec3d aim) {
        double dx = aim.x - pos.x;
        double dy = aim.y - pos.y;
        double dz = aim.z - pos.z;
        double yaw = Math.toDegrees(Math.atan2(-dx, dz));
        double pitch = -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        return new double[]{pos.x, pos.y, pos.z, yaw, pitch};
    }

    /** True when a third living body stands in front of the lens close enough to clutter or photobomb the sightline. */
    public static boolean crowdsSightline(Vec3d from, Vec3d to, Vec3d otherCenter, double otherRadius) {
        double vx = to.x - from.x, vy = to.y - from.y, vz = to.z - from.z;
        double lenSq = vx * vx + vy * vy + vz * vz;
        if (lenSq < 1e-6) return false;
        double t = ((otherCenter.x - from.x) * vx + (otherCenter.y - from.y) * vy + (otherCenter.z - from.z) * vz) / lenSq;
        if (t <= -0.05 || t >= 1.05) return false;
        double ct = clamp(t, 0.0, 1.0);
        double qx = from.x + vx * ct, qy = from.y + vy * ct, qz = from.z + vz * ct;
        double lateral = Math.sqrt(sq(otherCenter.x - qx) + sq(otherCenter.y - qy) + sq(otherCenter.z - qz));
        if (lateral < otherRadius + 0.65) return true;
        // A passer-by standing directly beside/in front of the lens cone (close to camera) gets distracting even slightly off-axis.
        double distLens = from.dist(otherCenter);
        return t > 0.0 && t < 0.6 && distLens < 1.8 + otherRadius && lateral < otherRadius + 1.05;
    }

    /**
     * Rank tripod candidate quality: higher is better.
     * {@code tier}: 2 = clear of walls, foliage and third bodies; 1 = blocked only by foliage/third bodies (fewer hits win);
     * 0 = solid wall or lens embedded in block/foliage.
     */
    public static int tripodRank(boolean lensBlocked, boolean solidHit, int foliageHits, int bodyHits, boolean crowded) {
        if (lensBlocked || solidHit) return -1_000_000 - foliageHits * 100 - bodyHits * 10;
        if (foliageHits == 0 && bodyHits == 0 && !crowded) return 200_000;
        return 100_000 - foliageHits * 100 - bodyHits * 500 - (crowded ? 50 : 0);
    }

    private static double sq(double v) { return v * v; }
    private static double clamp(double v, double lo, double hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
