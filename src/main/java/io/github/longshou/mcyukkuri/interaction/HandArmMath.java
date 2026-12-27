package io.github.longshou.mcyukkuri.interaction;

import java.util.List;

/**
 * Pure arm-pose geometry for vanilla player arms (no fingers) while holding, squeezing or pointing at a yukkuri in first and third person.
 * Single-handed below {@link #ONE_HAND_SCALE} (babies and small young); both arms from there up; pointing always uses the main arm.
 * No Minecraft imports, so unit tests run directly.
 */
public final class HandArmMath {
    public enum Mode { NONE, HOLD, SQUEEZE, POINT }

    /** World render scale ({@code growthScale * getScale}) below which one hand carries or squeezes the body comfortably. */
    public static final double ONE_HAND_SCALE = 0.42;
    /** Distance from a vanilla PlayerModel arm pivot to its wrist tip, in blocks (10 / 16). */
    public static final float ARM_TIP_BLOCKS = 10f / 16f;

    private HandArmMath() {}

    public static boolean twoHands(Mode mode, double worldScale) {
        return (mode == Mode.HOLD || mode == Mode.SQUEEZE) && worldScale >= ONE_HAND_SCALE;
    }

    /** Vanilla HumanoidModel Euler rotations in radians; {@code active == false} leaves that arm untouched. */
    public record ArmAngles(boolean active, float xRot, float yRot, float zRot) {
        public static final ArmAngles OFF = new ArmAngles(false, 0f, 0f, 0f);
    }

    public record ThirdPerson(ArmAngles right, ArmAngles left) {
        public static final ThirdPerson NONE = new ThirdPerson(ArmAngles.OFF, ArmAngles.OFF);
    }

    public record Vec(float x, float y, float z) {}

    /** Camera-space (+X right, +Y up, -Z forward) arm placement whose +Y axis points along {@code dir} from {@code pivot}. */
    public record FirstPersonArm(boolean right, float pivotX, float pivotY, float pivotZ, float dirX, float dirY, float dirZ) {}

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    public static ThirdPerson thirdPerson(Mode mode, double worldScale, boolean leftMain, float headYawRad, float headPitchRad, float ageInTicks) {
        if (mode == Mode.NONE) return ThirdPerson.NONE;
        if (mode == Mode.POINT) {
            float x = clamp((float) (-Math.PI / 2) + headPitchRad, -2.75f, -0.08f);
            float y = clamp(headYawRad, -1.2f, 1.2f);
            var arm = new ArmAngles(true, x, y, 0f);
            return leftMain ? new ThirdPerson(ArmAngles.OFF, arm) : new ThirdPerson(arm, ArmAngles.OFF);
        }
        boolean squeeze = mode == Mode.SQUEEZE;
        float wobble = squeeze ? (float) Math.sin(ageInTicks * 0.9f) * 0.025f : 0f;
        float pitchFollow = clamp(headPitchRad * 0.55f, -0.5f, 0.5f);
        if (!twoHands(mode, worldScale)) {
            // In HumanoidModel rightArm inward is -yRot and leftArm inward is +yRot.
            float side = leftMain ? -1f : 1f;
            float x = clamp((squeeze ? -1.32f : -1.16f) + pitchFollow + wobble, -2.5f, -0.2f);
            float y = clamp(headYawRad - side * (squeeze ? 0.24f : 0.16f), -1.3f, 1.3f);
            float z = side * ((squeeze ? 0.12f : 0.06f) + wobble);
            var arm = new ArmAngles(true, x, y, z);
            return leftMain ? new ThirdPerson(ArmAngles.OFF, arm) : new ThirdPerson(arm, ArmAngles.OFF);
        }
        float spread = clamp(0.28f - 0.10f * ((float) worldScale - (float) ONE_HAND_SCALE), 0.10f, 0.28f) + (squeeze ? 0.15f : 0f);
        float x = clamp((squeeze ? -1.35f : -1.25f) + pitchFollow, -2.5f, -0.2f);
        var right = new ArmAngles(true, x + wobble, clamp(headYawRad - spread, -1.3f, 1.3f), (squeeze ? 0.10f : 0.04f) + wobble);
        var left = new ArmAngles(true, x - wobble, clamp(headYawRad + spread, -1.3f, 1.3f), -(squeeze ? 0.10f : 0.04f) - wobble);
        return new ThirdPerson(right, left);
    }

    public static List<FirstPersonArm> firstPerson(Mode mode, double worldScale, boolean leftMain,
            Vec heldCamCenter, float halfWidth, float halfHeight, float ageInTicks) {
        if (mode == Mode.NONE) return List.of();
        if (mode == Mode.POINT) {
            float s = leftMain ? -1f : 1f;
            return List.of(aim(!leftMain, new Vec(s * 0.42f, -0.36f, -0.12f), new Vec(0f, -0.02f, -1.0f)));
        }
        boolean squeeze = mode == Mode.SQUEEZE;
        float press = squeeze ? (float) Math.sin(ageInTicks * 0.9f) * 0.014f : 0f;
        float cz = Math.min(heldCamCenter.z, -0.65f);
        if (!twoHands(mode, worldScale)) {
            float s = leftMain ? -1f : 1f;
            var target = new Vec(heldCamCenter.x, heldCamCenter.y - halfHeight * (squeeze ? 0.45f : 0.70f) + press, cz);
            return List.of(aim(!leftMain, new Vec(s * 0.42f, -0.45f, -0.18f), target));
        }
        float sideOffset = Math.max(0.12f, halfWidth * (squeeze ? 0.68f : 0.88f) - press);
        float ty = heldCamCenter.y - halfHeight * 0.10f;
        return List.of(
                aim(true, new Vec(0.48f, -0.42f, -0.18f), new Vec(heldCamCenter.x + sideOffset, ty, cz)),
                aim(false, new Vec(-0.48f, -0.42f, -0.18f), new Vec(heldCamCenter.x - sideOffset, ty, cz)));
    }

    private static FirstPersonArm aim(boolean right, Vec shoulderHint, Vec target) {
        float dx = target.x - shoulderHint.x, dy = target.y - shoulderHint.y, dz = target.z - shoulderHint.z;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4f) {
            dx = 0f; dy = 0f; dz = -1f;
        } else {
            dx /= len; dy /= len; dz /= len;
        }
        return new FirstPersonArm(right,
                target.x - dx * ARM_TIP_BLOCKS,
                target.y - dy * ARM_TIP_BLOCKS,
                target.z - dz * ARM_TIP_BLOCKS,
                dx, dy, dz);
    }
}
