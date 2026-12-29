package io.github.longshou.mcyukkuri.rare;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Pure geometry and ray test for the stew pot drawn on a kotatsu Marisa's table (no Minecraft imports).
 * Shared by the renderer ({@code KotatsuTable}), the crosshair pick, and standalone tests so the clickable
 * region matches the drawn pot across stages, table yaw, body size, and hat fit.
 */
public final class KotatsuPotAim {
    /** Foot of the pot on the board in model units, matching {@code KotatsuTable} (16 units = 1 block). */
    public static final float POT_Y = 12.42f, POT_Z = -3.9f;
    /** Model units the broth sinks from full to empty as it is eaten. */
    public static final float BROTH_DEPTH = 1.15f;
    /** Rest seat center of {@code hat_base}'s lowest vertices in {@code marisa_kotatsu} (model units). */
    public static final float SEAT_X = 0f, SEAT_Y = 10.65f, SEAT_Z = 0.65f;
    /** Bounds of {@code kotatsu_stew_pot} in its own model units (handles stick out on X). */
    public static final float POT_RADIUS = 2.94f, POT_TOP = 2.52f;
    public static final float HANDLE_HALF_X = 3.78f, HANDLE_MIN_Y = 1.68f, HANDLE_MAX_Y = 2.10f, HANDLE_HALF_Z = 0.84f;
    public static final float STEW_HALF = 2.10f, STEW_MIN_Y = 1.68f, STEW_MAX_Y = 4.62f;
    /** Extra picking margin on sides and top only (never below y=0, so clicking the quilt or face still talks). */
    public static final float MARGIN = 0.25f;

    private static final double EPS = 1e-12;

    private KotatsuPotAim() {}

    /** Drawn pot scale for a synced pot stage ({@link KotatsuRules#POT_NONE}..{@link KotatsuRules#POT_EMPTY}). */
    public static float size(int stage) {
        return switch (stage) {
            case KotatsuRules.POT_NONE -> 0f;
            case 1 -> 0.5f;
            case 2 -> 0.75f;
            default -> 1f;
        };
    }

    /** Drawn broth height ratio (0..1) for a synced pot stage. */
    public static float broth(int stage) {
        return switch (stage) {
            case KotatsuRules.POT_NONE, KotatsuRules.POT_EMPTY -> 0f;
            case 1 -> 0.35f;
            case 2 -> 0.7f;
            case KotatsuRules.POT_FULL -> 1f;
            case 4 -> 0.62f;
            default -> 0.3f;
        };
    }

    /**
     * Transform from pot-local model units to entity-relative world blocks, matching {@code YukkuriRenderer},
     * {@code YukkuriModel.kotatsuBoard}, and {@code KotatsuTable.render}.
     */
    public static Matrix4f potToEntity(float bodyYawDeg, float entityScale, float growthScale, float fit,
                                       Matrix4f hatBoneWorld, float potScale) {
        var m = new Matrix4f()
                .rotateY((float) Math.toRadians(180f - bodyYawDeg))
                .scale(entityScale * growthScale / 16f);
        if (fit < 0.999f) {
            var seat = hatBoneWorld.transformPosition(SEAT_X, SEAT_Y, SEAT_Z, new Vector3f());
            m.translate(seat).scale(fit).translate(-seat.x, -seat.y, -seat.z);
        }
        return m.mul(hatBoneWorld).translate(0f, POT_Y, POT_Z).scale(potScale);
    }

    /**
     * Distance in world blocks along the normalized {@code lookDir} from {@code eyeRelative} (eye minus entity position)
     * to the drawn pot, or {@link Double#POSITIVE_INFINITY} on a miss. Handles non-uniform pop squash/stretch accurately
     * because the ray direction is transformed without renormalizing.
     */
    public static double hitDistance(Matrix4f potToEntity, float broth, Vector3f eyeRelative, Vector3f lookDir) {
        float dirLenSq = lookDir.lengthSquared();
        if (dirLenSq < EPS || !Float.isFinite(dirLenSq)) return Double.POSITIVE_INFINITY;
        float det = potToEntity.determinant();
        if (Math.abs(det) < EPS || !Float.isFinite(det)) return Double.POSITIVE_INFINITY;
        float invLen = (float) (1.0 / Math.sqrt(dirLenSq));
        var inv = new Matrix4f(potToEntity).invert();
        var o = inv.transformPosition(eyeRelative.x, eyeRelative.y, eyeRelative.z, new Vector3f());
        var d = inv.transformDirection(lookDir.x * invLen, lookDir.y * invLen, lookDir.z * invLen, new Vector3f());

        double best = cylinder(o, d, POT_RADIUS + MARGIN, POT_TOP + MARGIN);
        best = Math.min(best, box(o, d,
                -HANDLE_HALF_X - MARGIN, HANDLE_MIN_Y - MARGIN, -HANDLE_HALF_Z - MARGIN,
                HANDLE_HALF_X + MARGIN, HANDLE_MAX_Y + MARGIN, HANDLE_HALF_Z + MARGIN));
        if (broth > 0.02f) {
            float shift = BROTH_DEPTH * (1f - broth);
            best = Math.min(best, box(o, d,
                    -STEW_HALF - MARGIN, Math.max(0f, STEW_MIN_Y - shift), -STEW_HALF - MARGIN,
                    STEW_HALF + MARGIN, STEW_MAX_Y - shift + MARGIN, STEW_HALF + MARGIN));
        }
        return best;
    }

    private static double cylinder(Vector3f o, Vector3f d, float radius, float top) {
        double ox = o.x, oy = o.y, oz = o.z;
        double dx = d.x, dy = d.y, dz = d.z;
        double r2 = radius * (double) radius;
        if (ox * ox + oz * oz <= r2 && oy >= 0.0 && oy <= top) return 0.0;

        double tMin = Double.NEGATIVE_INFINITY, tMax = Double.POSITIVE_INFINITY;
        double a = dx * dx + dz * dz;
        double c = ox * ox + oz * oz - r2;
        if (a < EPS) {
            if (c > 0.0) return Double.POSITIVE_INFINITY;
        } else {
            double b = 2.0 * (ox * dx + oz * dz);
            double disc = b * b - 4.0 * a * c;
            if (disc < 0.0) return Double.POSITIVE_INFINITY;
            double root = Math.sqrt(disc);
            tMin = (-b - root) / (2.0 * a);
            tMax = (-b + root) / (2.0 * a);
        }

        if (Math.abs(dy) < EPS) {
            if (oy < 0.0 || oy > top) return Double.POSITIVE_INFINITY;
        } else {
            double u0 = -oy / dy;
            double u1 = (top - oy) / dy;
            tMin = Math.max(tMin, Math.min(u0, u1));
            tMax = Math.min(tMax, Math.max(u0, u1));
        }
        if (tMin > tMax || tMax < 0.0) return Double.POSITIVE_INFINITY;
        return Math.max(0.0, tMin);
    }

    private static double box(Vector3f o, Vector3f d,
                              float minX, float minY, float minZ,
                              float maxX, float maxY, float maxZ) {
        double tMin = 0.0, tMax = Double.POSITIVE_INFINITY;
        for (int axis = 0; axis < 3; axis++) {
            double origin = o.get(axis);
            double dir = d.get(axis);
            double lo = axis == 0 ? minX : axis == 1 ? minY : minZ;
            double hi = axis == 0 ? maxX : axis == 1 ? maxY : maxZ;
            if (Math.abs(dir) < EPS) {
                if (origin < lo || origin > hi) return Double.POSITIVE_INFINITY;
            } else {
                double u0 = (lo - origin) / dir;
                double u1 = (hi - origin) / dir;
                tMin = Math.max(tMin, Math.min(u0, u1));
                tMax = Math.min(tMax, Math.max(u0, u1));
                if (tMin > tMax) return Double.POSITIVE_INFINITY;
            }
        }
        return tMin;
    }
}
