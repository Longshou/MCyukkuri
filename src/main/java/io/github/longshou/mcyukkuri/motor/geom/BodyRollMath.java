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
    /** Airborne spin drag per tick. */
    private static final float AIR_SPIN_DECAY = 0.95f;
    /** Readable spin ceiling (degrees/tick) so a strong swat on a small body never becomes a buzzsaw. */
    private static final float AIR_SPIN_MAX = 26f;
    /** Supine attempts: the successful attempt plus at most four failed ones, so a knocked body always gets up. */
    public static final int KNOCKDOWN_MAX_ATTEMPTS = 5;
    /** Effective mass*might ratio band for a wing swat to flip a prey off its feet: at or below the floor (similar-sized
     *  adults) the swat only shoves horizontally; at or above the ceiling (e.g. adult vs child/baby) it always knocks down. */
    public static final double SWAT_KNOCKDOWN_RATIO_MIN = 2.0;
    public static final double SWAT_KNOCKDOWN_RATIO_FULL = 4.0;
    private static final double SWAT_KNOCKDOWN_WOUND_LIFT = 0.20;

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

    /** Effective rolling diameter (blocks) from horizontal width and body height, avoiding under-rotation of flattened buns. */
    public static float effectiveDiameter(double bbWidth, double bbHeight) {
        return (float) Math.max(0.15, (Math.max(0.0, bbWidth) + Math.max(0.0, bbHeight)) * 0.5);
    }

    /** Slope arc distance (blocks) preserving the travel sign along the roll heading; large drops/teleports keep horizontal distance only. */
    public static float slopeArcDistance(double signedHoriz, double dy) {
        if (Math.abs(signedHoriz) < 1e-6) return 0f;
        if (Math.abs(dy) >= 0.6) return (float) signedHoriz;
        return (float) Math.copySign(Math.hypot(signedHoriz, dy), signedHoriz);
    }

    /** Signed no-slip ground rolling increment (degrees) along the roll heading so rolling backward turns negative cleanly. */
    public static float signedGroundRollDelta(double signedMovedBlocks, double bodyDiameter) {
        double d = Math.max(0.15, bodyDiameter);
        return (float) (signedMovedBlocks * 360.0 / (Math.PI * d));
    }

    /** No-slip ground rolling increment (degrees) for horizontal travel {@code movedBlocks} and body diameter. */
    public static float groundRollDelta(double movedBlocks, double bodyDiameter) {
        return signedGroundRollDelta(Math.max(0.0, movedBlocks), bodyDiameter);
    }

    /** Mid-air tumble angular rate (degrees/tick) from horizontal toss speed and body diameter. */
    public static float airSpinRate(double horizontalSpeed, double bodyDiameter) {
        double d = Math.max(0.45, bodyDiameter);
        return clamp((float) (Math.max(0.0, horizontalSpeed) * 20.0 / d), 14f, AIR_SPIN_MAX);
    }

    /**
     * Starting airborne rate (degrees/tick) that arrives at a knock-down's supine angle within {@code predictedTicks}
     * under {@link #decayAirSpin}: the geometric sum of the decaying spin covers {@code remainingDegrees}.
     */
    public static float knockSpinRate(float remainingDegrees, double predictedTicks) {
        double n = Math.max(1.0, predictedTicks);
        double sum = (1.0 - Math.pow(AIR_SPIN_DECAY, n)) / (1.0 - AIR_SPIN_DECAY);
        return Math.min(AIR_SPIN_MAX, (float) (Math.max(0.0f, remainingDegrees) / sum));
    }

    /** Gentle airborne angular drag per tick so the mid-air flip feels weighted rather than motorized. */
    public static float decayAirSpin(float angularVel) {
        return angularVel * AIR_SPIN_DECAY;
    }

    /** First forward-roll angle {@code 360k + 90} (degrees, lying on the back at relative yaw 180) at or ahead of {@code angle}. */
    public static float supineTarget(float angle) {
        float turns = (float) Math.floor((angle - 90f) / 360f);
        float target = 90f + 360f * turns;
        return target < angle - 1e-3f ? target + 360f : target;
    }

    /**
     * Positive number of get-up attempts N for one knock-down, drawn once from {@code roll} in {@code [0, 1)}.
     * Strength (species might, 0.75..1.5 mapped to 0..1), health ratio and energy fraction give a hardiness in 0..1:
     * {@code hardiness = .35*strength + .35*health + .30*energy}. Timid and clingy/whiny temperament add
     * {@code softness = .5*timid + .5*whiny}. The expected failed attempts are {@code 4*(1-hardiness) + softness};
     * a uniform draw over mean +/- 1 is rounded and clamped to 0..4, so N = failed + 1 stays in 1..5.
     */
    public static int knockdownAttempts(float roll, double might, double healthRatio, double energyFraction,
                                        double timid, double whiny) {
        double strength = Math.clamp((might - 0.75) / 0.75, 0.0, 1.0);
        double hardiness = 0.35 * strength + 0.35 * Math.clamp(healthRatio, 0.0, 1.0)
                + 0.30 * Math.clamp(energyFraction, 0.0, 1.0);
        double softness = 0.5 * Math.clamp(timid, 0.0, 1.0) + 0.5 * Math.clamp(whiny, 0.0, 1.0);
        double mean = 4.0 * (1.0 - hardiness) + softness;
        double draw = Math.clamp(mean + (Math.clamp(roll, 0f, 1f) * 2.0 - 1.0), 0.0, KNOCKDOWN_MAX_ATTEMPTS - 1);
        return (int) Math.round(draw) + 1;
    }

    /**
     * Probability {@code [0, 1]} that a wing swat knocks {@code target} off its feet into a supine tumble (user 12-18:
     * only a clear size gap knocks a body down; non-swat hits never call knock-tumble). Uses the might-weighted mass
     * ratio {@code (hunterMass * hunterMight) / (targetMass * targetMight)}: at or below
     * {@link #SWAT_KNOCKDOWN_RATIO_MIN} (similar-sized adults, including a standard adult vs a 0.8 small adult) the
     * chance is always {@code 0}; at or above {@link #SWAT_KNOCKDOWN_RATIO_FULL} (adult vs baby/child/young juvenile)
     * it is always {@code 1}; between them it ramps linearly and is lifted slightly when the prey is already wounded.
     */
    public static double swatKnockdownChance(double hunterMass, double targetMass,
                                             double hunterMight, double targetMight, double targetHealthRatio) {
        if (hunterMass <= 0.0 || targetMass <= 0.0 || hunterMight <= 0.0 || targetMight <= 0.0) return 0.0;
        double ratio = (hunterMass * hunterMight) / Math.max(1e-6, targetMass * targetMight);
        if (ratio <= SWAT_KNOCKDOWN_RATIO_MIN) return 0.0;
        if (ratio >= SWAT_KNOCKDOWN_RATIO_FULL) return 1.0;
        double base = (ratio - SWAT_KNOCKDOWN_RATIO_MIN) / (SWAT_KNOCKDOWN_RATIO_FULL - SWAT_KNOCKDOWN_RATIO_MIN);
        double wound = SWAT_KNOCKDOWN_WOUND_LIFT * (1.0 - Math.clamp(targetHealthRatio, 0.0, 1.0));
        return Math.clamp(base + wound, 0.0, 1.0);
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
     * Blends the 0.006-block anti-z-fighting clearance smoothly to zero at upright multiples of {@code 360°} and at the
     * flat poses (90° multiples) so finishing a roll or handing over to a grounded supine clip has zero vertical pop.
     */
    public static float rollLift(float minRotatedYUnits, float forwardAngleDeg) {
        double clear = 0.006 * Math.min(1.0, Math.abs(Math.sin(forwardAngleDeg * 0.5 * DEG)) * 4.0)
                * Math.min(1.0, Math.abs(Math.cos(forwardAngleDeg * DEG)) * 4.0);
        return Math.max(0f, (float) (clear - minRotatedYUnits / 16.0));
    }

    /**
     * Vertical compensation (blocks) added to {@link #rollLift} when pivoting a roll about {@code (0, bodyCenterY, 0)}
     * instead of the sole origin {@code (0, 0, 0)}. Cancels the vertical shift of the center pivot so ground contact stays
     * exact while keeping the tumbling and supine body horizontally centered over the entity origin and shadow.
     */
    public static float rollCenterY(float bodyCenterYBlocks, float forwardAngleDeg) {
        return bodyCenterYBlocks * (float) Math.cos(forwardAngleDeg * DEG);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
