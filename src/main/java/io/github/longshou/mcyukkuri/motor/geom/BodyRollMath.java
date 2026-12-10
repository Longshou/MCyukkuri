package io.github.longshou.mcyukkuri.motor.geom;

/**
 * Pure geometry and dynamics for axis-aligned body rolling and knock-tumbles (no Minecraft dependencies).
 *
 * <p>Coordinate convention:
 * <ul>
 *   <li>Minecraft horizontal yaw: {@code 0} faces {@code +Z}, {@code +90} faces {@code -X}, {@code -90} faces {@code +X},
 *       {@code 180} faces {@code -Z}; unit travel vector is {@code (-sin(yaw), 0, cos(yaw))}.</li>
 *   <li>Model local frame (after {@code Y(180 - bodyYaw)}): face points along {@code -Z}, right side along {@code +X}, up along {@code +Y}.</li>
 *   <li>For relative travel yaw {@code relYaw = wrapDegrees(headingYaw - bodyYaw)}, the travel direction in model space is
 *       {@code d = (sin(relYaw), 0, -cos(relYaw))}.</li>
 *   <li>Rolling forward along {@code +d} by {@code forwardAngle > 0} degrees applies
 *       {@code Y(-relYaw) * X(-forwardAngle) * Y(+relYaw)}, which pitches the top of the body toward {@code +d}.</li>
 * </ul>
 */
public final class BodyRollMath {
    private static final double DEG = Math.PI / 180.0;

    private BodyRollMath() {}

    /** Wrap an angle in degrees into {@code (-180, 180]}. */
    public static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped <= -180f) wrapped += 360f;
        if (wrapped > 180f) wrapped -= 360f;
        return wrapped == -0f ? 0f : wrapped;
    }

    /** Minecraft horizontal yaw (degrees) matching displacement {@code (dx, dz)}, or {@code 0} when degenerate. */
    public static float headingYaw(double dx, double dz) {
        if (dx * dx + dz * dz < 1e-12) return 0f;
        return wrapDegrees((float) Math.toDegrees(Math.atan2(-dx, dz)));
    }

    /** Travel heading relative to the entity's rendered body yaw, wrapped to {@code (-180, 180]}. */
    public static float relativeYaw(float headingYaw, float bodyYaw) {
        return wrapDegrees(headingYaw - bodyYaw);
    }

    /** No-slip ground rolling increment (degrees) for horizontal travel {@code movedBlocks} and body diameter. */
    public static float groundRollDelta(double movedBlocks, double bodyDiameter) {
        double d = Math.max(0.15, bodyDiameter);
        return (float) (Math.max(0.0, movedBlocks) * 360.0 / (Math.PI * d));
    }

    /** Mid-air tumble angular rate (degrees/tick) from horizontal toss speed and body diameter. */
    public static float airSpinRate(double horizontalSpeed, double bodyDiameter) {
        double d = Math.max(0.45, bodyDiameter);
        return clamp((float) (Math.max(0.0, horizontalSpeed) * 20.0 / d), 14f, 26f);
    }

    /** Gentle airborne angular drag per tick so the mid-air flip feels weighted rather than motorized. */
    public static float decayAirSpin(float angularVel) {
        return angularVel * 0.95f;
    }

    /** Soft-bun ground tumble roll step (degrees/tick), combining rolling and grass skid with a readable speed cap. */
    public static float tumbleGroundRollDelta(double movedBlocks, double bodyDiameter) {
        double d = Math.max(0.45, bodyDiameter);
        return clamp((float) (Math.max(0.0, movedBlocks) * 360.0 * 0.65 / (Math.PI * d)), 0f, 34f);
    }

    /** Bun-soft vertical squash factor ({@code sy} in {@code [0.76, 0.90]}) at ground landing impact. */
    public static float impactSquash(double verticalImpactSpeed) {
        float depth = clamp((float) (Math.max(0.0, verticalImpactSpeed) * 0.65), 0.10f, 0.24f);
        return 1.0f - depth;
    }

    /** First-landing small elastic rebound vertical speed, or {@code 0} after the first bounce or on gentle touch. */
    public static float bounceUpSpeed(double verticalImpactSpeed, int priorBounces) {
        if (priorBounces > 0 || verticalImpactSpeed < 0.14) return 0f;
        return clamp((float) (verticalImpactSpeed * 0.34), 0.08f, 0.18f);
    }

    /** Volume-preserving horizontal stretch {@code sx = sz = 1 / sqrt(sy)} for vertical squash {@code sy}. */
    public static float volumePreservingWidth(float squashY) {
        return (float) (1.0 / Math.sqrt(Math.max(0.5f, squashY)));
    }

    /** One damped-spring step of the soft-bun squash deformation toward neutral {@code 1.0}. */
    public record SquashStep(float squash, float velocity) {}

    public static SquashStep stepSquashSpring(float squash, float velocity) {
        float acc = (1.0f - squash) * 0.28f;
        float nextVel = (velocity + acc) * 0.62f;
        float nextSquash = clamp(squash + nextVel, 0.74f, 1.14f);
        return new SquashStep(nextSquash, nextVel);
    }

    /**
     * Upright multiple of {@code 360°} to settle onto. Forward momentum past {@code 120°} finishes the turn rather than
     * awkwardly reversing backward; slow/stopped angles take the shortest upright path.
     */
    public static float nearestUprightTarget(float angle, float angularVel) {
        double turns = Math.floor(angle / 360.0);
        double rem = angle - turns * 360.0;
        if (angularVel > 8f && rem >= 120.0) return (float) ((turns + 1.0) * 360.0);
        if (angularVel < -8f && rem <= 240.0) return (float) (turns * 360.0);
        return (float) (Math.round(angle / 360.0) * 360.0);
    }

    /** Smooth righting duration in ticks ({@code [8, 14]}), scaled by remaining angle to upright. */
    public static int settleDuration(float startAngle, float targetAngle) {
        return Math.round(clamp(8f + Math.abs(targetAngle - startAngle) / 28f, 8f, 14f));
    }

    /**
     * Smooth ease-out righting curve with subtle damped landing wobble.
     * Exact boundary values: {@code settleAngle(s, t, 0) == s} and {@code settleAngle(s, t, 1) == t}.
     */
    public static float settleAngle(float startAngle, float targetAngle, float progress) {
        float u = clamp(progress, 0f, 1f);
        float diff = targetAngle - startAngle;
        if (Math.abs(diff) < 1e-4f || u >= 1f) return targetAngle;
        if (u <= 0f) return startAngle;
        float inv = 1f - u;
        float base = startAngle + diff * (1f - inv * inv * inv);
        float amp = Math.min(11f, Math.abs(diff) * 0.12f);
        float wobble = (float) (Math.signum(diff) * amp * Math.sin(u * Math.PI * 2.0) * inv * inv * Math.exp(-2.0 * u));
        return base + wobble;
    }

    /**
     * Transformed vertical coordinate {@code y'} of model vertex {@code (x, y, z)} under
     * {@code Y(-relYaw) * X(-forwardAngle) * Y(+relYaw)}.
     */
    public static float rotatedY(float x, float y, float z, float forwardAngleDeg, float relYawDeg) {
        double a = forwardAngleDeg * DEG;
        double r = relYawDeg * DEG;
        double z1 = -x * Math.sin(r) + z * Math.cos(r);
        return (float) (y * Math.cos(a) + z1 * Math.sin(a));
    }

    /**
     * Floor lift (blocks) placing the lowest rotated vertex (model units, 16 units/block) cleanly on the ground.
     * Blends the 0.006-block anti-z-fighting clearance smoothly to zero at upright multiples of {@code 360°}
     * so finishing a roll produces zero vertical pop.
     */
    public static float rollLift(float minRotatedYUnits, float forwardAngleDeg) {
        double clear = 0.006 * Math.min(1.0, Math.abs(Math.sin(forwardAngleDeg * 0.5 * DEG)) * 4.0);
        return Math.max(0f, (float) (clear - minRotatedYUnits / 16.0));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
