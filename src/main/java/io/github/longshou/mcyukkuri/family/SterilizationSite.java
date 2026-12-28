package io.github.longshou.mcyukkuri.family;

import org.joml.Vector3f;

/**
 * Pure classification of a crosshair hit on a posed body in model space (face toward {@code -z}):
 * forehead stalk root ends stalk births; navel/birth opening ends belly births; the rear is neither.
 */
public final class SterilizationSite {
    public enum Site { NONE, STALK, BELLY }

    /** Margin past the body's z-midpoint so front-quarter views work while the rear anus never matches. */
    private static final float REAR_MARGIN = 0.15f;
    /** Max ray-miss distance (fraction of body height) for picking the forehead stalk root slightly above the crown. */
    private static final float MISS_RADIUS = 0.35f;

    private SterilizationSite() {}

    public static Site classifyHit(Vector3f hit, Vector3f stalkRoot, Vector3f birthOpening,
                                   boolean hasStalkWay, float minZ, float maxZ) {
        if (hit == null) return Site.NONE;
        float depth = Math.max(maxZ - minZ, 1e-4f);
        float midZ = (minZ + maxZ) * 0.5f;
        if (hit.z > midZ + depth * REAR_MARGIN) return Site.NONE;
        float dStalk = hit.distanceSquared(stalkRoot);
        float dBelly = hit.distanceSquared(birthOpening);
        if (dStalk <= dBelly) return hasStalkWay ? Site.STALK : Site.NONE;
        return Site.BELLY;
    }

    /** Fallback when the ray clipped the bounding box near the protruding stalk root or navel without hitting skin. */
    public static Site classifyRay(Vector3f origin, Vector3f direction, Vector3f stalkRoot, Vector3f birthOpening,
                                   boolean hasStalkWay, float minZ, float maxZ, float height) {
        if (origin == null || direction == null || direction.lengthSquared() < 1e-8f) return Site.NONE;
        float limit = Math.max(height, 1e-4f) * MISS_RADIUS;
        float limitSqr = limit * limit;
        float dStalk = hasStalkWay ? rayDistanceSqr(origin, direction, stalkRoot) : Float.POSITIVE_INFINITY;
        float dBelly = rayDistanceSqr(origin, direction, birthOpening);
        float depth = Math.max(maxZ - minZ, 1e-4f);
        float midZ = (minZ + maxZ) * 0.5f;
        if (origin.z > midZ + depth * REAR_MARGIN && direction.z <= 0) {
            // Viewer stands behind the body looking forward: reject unless the ray genuinely grazes the forehead root.
            return hasStalkWay && dStalk <= limitSqr && dStalk < dBelly ? Site.STALK : Site.NONE;
        }
        if (dStalk <= dBelly && dStalk <= limitSqr) return hasStalkWay ? Site.STALK : Site.NONE;
        if (dBelly <= limitSqr) return Site.BELLY;
        return Site.NONE;
    }

    private static float rayDistanceSqr(Vector3f origin, Vector3f direction, Vector3f point) {
        float dirLenSqr = direction.lengthSquared();
        float t = Math.max(0f, ((point.x - origin.x) * direction.x + (point.y - origin.y) * direction.y + (point.z - origin.z) * direction.z) / dirLenSqr);
        float cx = origin.x + direction.x * t - point.x;
        float cy = origin.y + direction.y * t - point.y;
        float cz = origin.z + direction.z * t - point.z;
        return cx * cx + cy * cy + cz * cz;
    }
}
