package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.List;

/**
 * Pure arm-pose geometry for vanilla player arms (no fingers) while holding, squeezing or pointing at a yukkuri in first and third person.
 * Single source of truth for where a held body sits relative to its operator's eyes ({@link #heldBodyOffset}), so {@code OperationLife} and
 * the posed vanilla arms always meet across sizes, handedness, crouch states and pitches. No Minecraft imports, so unit tests run directly.
 */
public final class HandArmMath {
    public enum Mode { NONE, HOLD, SQUEEZE, POINT, BECKON }

    /** World render scale ({@code growthScale * getScale}) below which one hand carries or squeezes the body comfortably. */
    public static final double ONE_HAND_SCALE = SqueezeDeform.TWO_HAND_SCALE;
    /** Vanilla {@code PlayerRenderer} scale factor (15 / 16). */
    public static final float PLAYER_SCALE = 0.9375f;
    /** Distance from a vanilla PlayerModel arm pivot to its wrist tip in model blocks (10 / 16). */
    public static final float ARM_TIP_BLOCKS = 10f / 16f;
    /** World-space distance from a player's shoulder pivot to the end of the vanilla arm (10 / 16 * 0.9375). */
    public static final float ARM_REACH = ARM_TIP_BLOCKS * PLAYER_SCALE;
    /** Half the thickness of the arm: what it holds lies on its skin, not on its middle. */
    private static final float ARM_HALF = 2f / 16f;
    /** World-space lateral offset of either shoulder pivot from the player's midline (5 / 16 * 0.9375). */
    public static final float SHOULDER_X = 5f / 16f * PLAYER_SCALE;
    /** World-space eye-to-shoulder vertical offsets (standing and crouching). */
    public static final float SHOULDER_DY_STAND = -0.33f;
    public static final float SHOULDER_DY_CROUCH = -0.17f;
    /** World-space distance from the player's midline to the front face of the torso (2 / 16 * 0.9375). */
    public static final float CHEST_FRONT = 2f / 16f * PLAYER_SCALE;
    /** How far the hand stands from the shoulder while pointing (camera space). */
    private static final float POINT_STRETCH = 0.72f;
    /** Radians a waving hand goes per tick (about two waves a second). */
    private static final float WAVE_RATE = 0.65f;
    /** Ticks a wave of the hand lasts. */
    public static final int WAVE_TICKS = 26;

    private HandArmMath() {}

    public static boolean twoHands(Mode mode, double worldScale) {
        return (mode == Mode.HOLD || mode == Mode.SQUEEZE) && worldScale >= ONE_HAND_SCALE;
    }

    public static float shoulderOffsetY(boolean crouching) {
        return crouching ? SHOULDER_DY_CROUCH : SHOULDER_DY_STAND;
    }

    /** Vanilla HumanoidModel Euler rotations in radians; {@code active == false} leaves that arm untouched. */
    public record ArmAngles(boolean active, float xRot, float yRot, float zRot) {
        public static final ArmAngles OFF = new ArmAngles(false, 0f, 0f, 0f);
    }

    public record ThirdPerson(ArmAngles right, ArmAngles left) {
        public static final ThirdPerson NONE = new ThirdPerson(ArmAngles.OFF, ArmAngles.OFF);
    }

    public record Vec(float x, float y, float z) {}

    /**
     * Head-frame (+X right, +Y up, +Z forward) centre of the held body relative to the operator's eye position, plus the un-rotated
     * shoulder-relative depth/height and near-flank grip setback used to keep oversized bodies clear of the chest and still in reach.
     */
    public record HeldOffset(float x, float y, float z, float forward, float shoulderRelY, float gripBack, boolean twoHands) {}

    /** Camera-space (+X right, +Y up, -Z forward) arm placement whose +Y axis points along {@code dir} from {@code pivot}. */
    public record FirstPersonArm(boolean right, float pivotX, float pivotY, float pivotZ, float dirX, float dirY, float dirZ) {}

    /** Model-space ray (facing -Z, feet at y=0) where a gripping thumb, finger, or clamping palm presses the skin. */
    public record ContactRay(String slot, Vec origin, Vec target) {}

    /**
     * Derives the two opposing skin-press rays directly from the active hand pose ({@code mode}, handedness, body bounds and
     * operator pitch) so squeeze dents and bruises land where the thumb/fingers or clamping palms really meet the cheeks/skin.
     */
    public static List<ContactRay> squeezeContactRays(SqueezeDeform.Mode mode, float halfWidth, float halfHeight,
            float halfDepth, boolean leftMain, float pitchRad) {
        float w = Math.max(0.5f, halfWidth);
        float cy = Math.max(0.5f, halfHeight);
        float d = Math.max(0.5f, halfDepth);
        float pitchShift = clamp(pitchRad * 0.08f, -0.08f, 0.08f);
        if (mode == SqueezeDeform.Mode.GRIP) {
            float s = leftMain ? -1f : 1f;
            var thumb = new ContactRay("thumb",
                    new Vec(s * 0.62f * w, cy + (0.25f + pitchShift) * cy, -1.9f * d),
                    new Vec(s * 0.35f * w, cy + (0.16f + pitchShift * 0.5f) * cy, 0f));
            var finger = new ContactRay("finger",
                    new Vec(-s * 0.56f * w, cy - (0.72f - pitchShift) * cy, -1.9f * d),
                    new Vec(-s * 0.10f * w, cy - (0.35f - pitchShift * 0.5f) * cy, 0f));
            return List.of(thumb, finger);
        }
        float y = cy - (0.12f - pitchShift) * cy;
        return List.of(
                new ContactRay("right_palm", new Vec(1.25f * w, y, -1.9f * d), new Vec(0.55f * w, y, -0.3f * d)),
                new ContactRay("left_palm", new Vec(-1.25f * w, y, -1.9f * d), new Vec(-0.55f * w, y, -0.3f * d)));
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    private static float pitchFollow(float pitchRad) { return clamp(pitchRad * 0.55f, -0.45f, 0.45f); }

    /**
     * Shared body placement for {@code OperationLife} and {@link #thirdPerson}: clears the player's chest by at least 0.05 blocks and
     * stays within {@link #ARM_REACH} of the gripping shoulder(s) for every size from baby ({@code 0.10}) to deibu ({@code 1.50}).
     */
    public static HeldOffset heldBodyOffset(float halfWidth, float halfHeight, float pitchRad,
            double worldScale, boolean leftMain, boolean crouching) {
        float shY = shoulderOffsetY(crouching);
        boolean two = worldScale >= ONE_HAND_SCALE;
        float pFollow = pitchFollow(pitchRad);
        float cosP = (float) Math.cos(pFollow);
        float sinP = (float) Math.sin(pFollow);
        if (!two) {
            float cx = leftMain ? -0.06f : 0.06f;
            float lat = SHOULDER_X - Math.abs(cx);
            float dyC = -0.05f;
            float targetY = dyC - halfHeight * 0.65f;
            float reach = ARM_REACH * 0.95f;
            float maxF = (float) Math.sqrt(Math.max(0.04f, reach * reach - lat * lat - targetY * targetY));
            float minF = CHEST_FRONT + halfWidth + 0.04f;
            float f = clamp(Math.max(minF, maxF), minF, Math.max(minF, maxF));
            float ry = dyC * cosP - f * sinP;
            float rz = dyC * sinP + f * cosP;
            return new HeldOffset(cx, shY + ry, rz, f, dyC, 0f, false);
        }
        float gx = Math.min(halfWidth * 0.95f, 0.52f);
        float lat = SHOULDER_X - gx;
        float dyC = -0.10f;
        float reach = ARM_REACH * 0.96f;
        float maxReachF = (float) Math.sqrt(Math.max(0.04f, reach * reach - lat * lat - dyC * dyC));
        float minFClear = CHEST_FRONT + halfWidth + 0.05f;
        // Farther out than the hands need: tipped toward the eyes it still clears the chest, and its whole face fits into the view.
        float f = Math.max(minFClear, Math.min(maxReachF, 0.55f + halfWidth * 0.25f)) + halfWidth * 0.35f;
        float gripBack = clamp(f - maxReachF, 0f, halfWidth * 0.65f);
        float ry = dyC * cosP - f * sinP;
        float rz = dyC * sinP + f * cosP;
        return new HeldOffset(0f, shY + ry, rz, f, dyC, gripBack, true);
    }

    private static float smooth(float x, float a, float b) {
        float t = clamp((x - a) / (b - a), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    /** Contact point in head frame (+X right, +Y up, +Z forward) relative to the operator's eye position. */
    public static Vec heldContact(Mode mode, float halfWidth, float halfHeight, float pitchRad,
            double worldScale, boolean leftMain, boolean crouching, boolean rightArm, float ageInTicks) {
        return heldContact(mode, halfWidth, halfHeight, pitchRad, worldScale, leftMain, crouching, rightArm, ageInTicks,
                mode == Mode.SQUEEZE ? 1f : 0f);
    }

    /** Contact point following the deformed skin from {@link SqueezeDeform} at {@code squeezePressure} ({@code [-0.3, 1.08]}). */
    public static Vec heldContact(Mode mode, float halfWidth, float halfHeight, float pitchRad,
            double worldScale, boolean leftMain, boolean crouching, boolean rightArm, float ageInTicks, float squeezePressure) {
        var off = heldBodyOffset(halfWidth, halfHeight, pitchRad, worldScale, leftMain, crouching);
        float shY = shoulderOffsetY(crouching);
        float pFollow = pitchFollow(pitchRad);
        float cosP = (float) Math.cos(pFollow);
        float sinP = (float) Math.sin(pFollow);
        float p = squeezePressure;
        float armHalfWorld = ARM_HALF * PLAYER_SCALE;
        if (!off.twoHands()) {
            float ry = off.shoulderRelY() + (p == 0f ? -halfHeight * 0.65f : SqueezeDeform.gripBottomOffsetY(p, halfHeight) - armHalfWorld * 0.5f);
            return new Vec(off.x(), shY + ry * cosP - off.forward() * sinP, ry * sinP + off.forward() * cosP);
        }
        float side = rightArm ? 1f : -1f;
        float flank = p == 0f ? Math.min(halfWidth * 0.95f, 0.52f)
                : Math.min(SqueezeDeform.clampContactHalfWidth(p, halfWidth, halfHeight, armHalfWorld) + armHalfWorld, 0.52f);
        float tx = side * Math.max(0.02f, flank);
        float gripF = off.forward() - off.gripBack();
        float ry = off.shoulderRelY();
        return new Vec(tx, shY + ry * cosP - gripF * sinP, ry * sinP + gripF * cosP);
    }

    /** Reconstructs the world-space wrist tip relative to the operator's eye position from vanilla model angles (for testing). */
    public static Vec armTipThirdPerson(ArmAngles angles, boolean rightArm, boolean crouching) {
        float sx = rightArm ? SHOULDER_X : -SHOULDER_X;
        float sy = shoulderOffsetY(crouching);
        double sinX = Math.sin(angles.xRot()), cosX = Math.cos(angles.xRot());
        double sinY = Math.sin(angles.yRot()), cosY = Math.cos(angles.yRot());
        float dx = (float) (-sinY * sinX) * ARM_REACH;
        float dy = (float) (-cosX) * ARM_REACH;
        float dz = (float) (-cosY * sinX) * ARM_REACH;
        return new Vec(sx + dx, sy + dy, dz);
    }

    private static ArmAngles solveArm(boolean rightArm, boolean crouching, Vec targetTorso) {
        float sx = rightArm ? SHOULDER_X : -SHOULDER_X;
        float sy = shoulderOffsetY(crouching);
        float dx = targetTorso.x - sx, dy = targetTorso.y - sy, dz = targetTorso.z;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4f) return new ArmAngles(true, (float) (-Math.PI / 2), 0f, 0f);
        dx /= len; dy /= len; dz /= len;
        float xRot = (float) -Math.acos(clamp(-dy, -1f, 1f));
        float yRot = (float) Math.atan2(dx, dz);
        return new ArmAngles(true, xRot, clamp(yRot, -1.55f, 1.55f), 0f);
    }

    private static Vec rotateHeadToTorso(Vec head, float headYawRad) {
        float cos = (float) Math.cos(headYawRad);
        float sin = (float) Math.sin(headYawRad);
        return new Vec(head.x * cos + head.z * sin, head.y, -head.x * sin + head.z * cos);
    }

    public static ThirdPerson thirdPerson(Mode mode, double worldScale, float halfWidth, float halfHeight,
            boolean leftMain, boolean crouching, float headYawRad, float headPitchRad, float ageInTicks) {
        return thirdPerson(mode, worldScale, halfWidth, halfHeight, leftMain, crouching, headYawRad, headPitchRad, ageInTicks,
                mode == Mode.SQUEEZE ? 1f : 0f);
    }

    public static ThirdPerson thirdPerson(Mode mode, double worldScale, float halfWidth, float halfHeight,
            boolean leftMain, boolean crouching, float headYawRad, float headPitchRad, float ageInTicks, float squeezePressure) {
        if (mode == Mode.NONE) return ThirdPerson.NONE;
        if (mode == Mode.BECKON) {
            var arm = new ArmAngles(true, -2.25f + (float) Math.sin(ageInTicks * WAVE_RATE) * 0.28f, (leftMain ? 1 : -1) * 0.12f, 0f);
            return leftMain ? new ThirdPerson(ArmAngles.OFF, arm) : new ThirdPerson(arm, ArmAngles.OFF);
        }
        if (mode == Mode.POINT) {
            float x = clamp((float) (-Math.PI / 2) + headPitchRad, -2.75f, -0.08f);
            float y = clamp(headYawRad, -1.2f, 1.2f);
            var arm = new ArmAngles(true, x, y, 0f);
            return leftMain ? new ThirdPerson(ArmAngles.OFF, arm) : new ThirdPerson(arm, ArmAngles.OFF);
        }
        if (!twoHands(mode, worldScale)) {
            boolean right = !leftMain;
            var contact = heldContact(mode, halfWidth, halfHeight, headPitchRad, worldScale, leftMain, crouching, right, ageInTicks, squeezePressure);
            var arm = solveArm(right, crouching, rotateHeadToTorso(contact, headYawRad));
            return right ? new ThirdPerson(arm, ArmAngles.OFF) : new ThirdPerson(ArmAngles.OFF, arm);
        }
        var rightTarget = heldContact(mode, halfWidth, halfHeight, headPitchRad, worldScale, leftMain, crouching, true, ageInTicks, squeezePressure);
        var leftTarget = heldContact(mode, halfWidth, halfHeight, headPitchRad, worldScale, leftMain, crouching, false, ageInTicks, squeezePressure);
        return new ThirdPerson(
                solveArm(true, crouching, rotateHeadToTorso(rightTarget, headYawRad)),
                solveArm(false, crouching, rotateHeadToTorso(leftTarget, headYawRad)));
    }

    /** Reprojects a camera-space point (+X right, +Y up, -Z forward) from the world FOV into the hand projection FOV. */
    public static Vec projectToHandFov(Vec camPos, float worldFovDeg, float handFovDeg) {
        float w = clamp(worldFovDeg, 10f, 170f);
        float h = clamp(handFovDeg, 10f, 170f);
        float scale = (float) (Math.tan(Math.toRadians(h * 0.5)) / Math.tan(Math.toRadians(w * 0.5)));
        return new Vec(camPos.x * scale, camPos.y * scale, camPos.z);
    }

    /**
     * The arms of the first person, one or two. {@code heldCamCenter} is what the hands are at, in camera space: the middle of the held body,
     * or the place the finger is on while pointing.
     */
    public static List<FirstPersonArm> firstPerson(Mode mode, double worldScale, boolean leftMain,
            Vec heldCamCenter, float halfWidth, float halfHeight, float ageInTicks) {
        return firstPerson(mode, worldScale, leftMain, heldCamCenter, halfWidth, halfHeight, ageInTicks,
                mode == Mode.SQUEEZE ? 1f : 0f);
    }

    /** First-person arm pose meeting the deformed skin from {@link SqueezeDeform} with zero arm piercing at any {@code squeezePressure}. */
    public static List<FirstPersonArm> firstPerson(Mode mode, double worldScale, boolean leftMain,
            Vec heldCamCenter, float halfWidth, float halfHeight, float ageInTicks, float squeezePressure) {
        if (mode == Mode.NONE) return List.of();
        float side = leftMain ? -1f : 1f;
        if (mode == Mode.POINT) {
            // Stretched out from low beside the face toward the place, so the hand stays clear of what it points at.
            var from = new Vec(side * 0.32f, -0.34f, -0.10f);
            float dx = heldCamCenter.x - from.x, dy = heldCamCenter.y - from.y, dz = heldCamCenter.z - from.z;
            float len = (float) Math.max(1e-3, Math.sqrt(dx * dx + dy * dy + dz * dz));
            return List.of(aim(!leftMain, from, new Vec(from.x + dx / len * POINT_STRETCH, from.y + dy / len * POINT_STRETCH, from.z + dz / len * POINT_STRETCH)));
        }
        if (mode == Mode.BECKON) {
            float wave = ageInTicks * WAVE_RATE;
            return List.of(aim(!leftMain, new Vec(side * 0.44f, -0.66f, 0.05f),
                    new Vec(side * 0.40f, -0.12f + (float) Math.sin(wave) * 0.09f, -0.72f + (float) Math.cos(wave) * 0.05f)));
        }
        float p = squeezePressure;
        float cz = Math.min(heldCamCenter.z, -0.45f);
        if (!twoHands(mode, worldScale)) {
            float s = leftMain ? -1f : 1f;
            // It sits on the closed hand; its face is square to the eyes and the arm tracks the warped belly bottom.
            float bottomOffset = SqueezeDeform.gripBottomOffsetY(p, halfHeight);
            var target = new Vec(heldCamCenter.x, heldCamCenter.y + bottomOffset - ARM_HALF - 0.005f, cz);
            return List.of(aim(!leftMain, new Vec(s * 0.42f, -0.45f, -0.18f), target));
        }
        // Held it is carried from below at its two sides; as pressure builds it rises to clamp the cheeks at body centre,
        // staying flush outside the deformed flank across the arm's thickness (matching hand-sketch-1227/engine.js).
        float near = Math.min(cz + halfWidth * 0.9f, -0.45f);
        float sideOffset = SqueezeDeform.clampContactHalfWidth(p, halfWidth, halfHeight, ARM_HALF) + ARM_HALF + 0.005f;
        float rise = smooth(p, 0.02f, 0.30f);
        float ty = heldCamCenter.y - halfHeight * lerp(0.60f, 0.0f, rise);
        return List.of(
                aim(true, new Vec(0.48f, -0.42f, -0.18f), new Vec(heldCamCenter.x + sideOffset, ty, near)),
                aim(false, new Vec(-0.48f, -0.42f, -0.18f), new Vec(heldCamCenter.x - sideOffset, ty, near)));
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
