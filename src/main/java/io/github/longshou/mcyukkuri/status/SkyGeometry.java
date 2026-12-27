package io.github.longshou.mcyukkuri.status;

import java.util.function.BiPredicate;

/** Pure geometry helpers for rain exposure checks (no Minecraft types). */
public final class SkyGeometry {
    private SkyGeometry() {}

    /** True when a non-empty bottom-anchored partial block (dirt path, bottom slab, carpet, farmland) sits at or below the body's sole. */
    public static boolean isFloorShape(double minY, double maxY, double blockY, double soleY) {
        return minY < 0.01 && maxY > 0.0 && maxY < 1.0 && blockY + maxY <= soleY + 1e-4;
    }

    /** True when any sample across the horizontal footprint (center + four inset corners) is hit by rain. */
    public static boolean rainOnColumns(double minX, double minZ, double maxX, double maxZ, BiPredicate<Double, Double> hits) {
        double cx = (minX + maxX) * 0.5, cz = (minZ + maxZ) * 0.5;
        if (hits.test(cx, cz)) return true;
        double ix = Math.min(0.02, Math.max(0.0, (maxX - minX) * 0.25));
        double iz = Math.min(0.02, Math.max(0.0, (maxZ - minZ) * 0.25));
        double x0 = minX + ix, x1 = maxX - ix, z0 = minZ + iz, z1 = maxZ - iz;
        return hits.test(x0, z0) || hits.test(x0, z1) || hits.test(x1, z0) || hits.test(x1, z1);
    }
}
