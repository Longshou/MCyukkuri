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
    /** Half the thickness of the vanilla player arm (wide 4 px -> 2/16, slim 3 px -> 1.5/16 along local X, 2/16 along local Z). */
    public static final float ARM_HALF = 2f / 16f;
    public static final float ARM_HALF_SLIM = 1.5f / 16f;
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

    /** The height of the hips and of the shoulders over them, in player model blocks. */
    private static final float HIPS = 12f / 16f, TRUNK = 10f / 16f;
    /** How far a standing player bends from the hips (radians) for something {@code ahead} blocks before it and {@code up} blocks over the ground. */
    public static float bendTo(float ahead, float up) {
        float far = (float) Math.hypot(ahead, (HIPS + TRUNK) * PLAYER_SCALE - up);
        return clamp((far / ARM_REACH - 1f) * 0.75f, 0.001f, 0.9f);
    }

    /** A shoulder of a player bent like that: to its right, over the ground and ahead (blocks). */
    public static Vec bentShoulder(float bend, boolean right) {
        return new Vec(right ? SHOULDER_X : -SHOULDER_X, (HIPS + TRUNK * (float) Math.cos(bend)) * PLAYER_SCALE, TRUNK * (float) Math.sin(bend) * PLAYER_SCALE);
    }

    /** The turn of an arm whose hand is {@code to} from its shoulder (right, up, ahead of the trunk), and how much longer than itself it has to be. */
    public static ArmAngles reaching(Vec to) {
        var d = unit(to);
        return new ArmAngles(true, (float) -Math.acos(clamp(-d.y, -1f, 1f)), (float) Math.atan2(d.x, d.z), 0f);
    }
    public static float stretch(Vec to) { return Math.max(1f, (float) Math.sqrt(dot(to, to)) / ARM_REACH); }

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

    /** Right-handed orthonormal arm frame whose {@code y} axis runs from shoulder pivot toward the wrist tip. */
    public record ArmBasis(Vec x, Vec y, Vec z) {}

    /** Camera-space (+X right, +Y up, -Z forward) arm placement whose +Y axis points along {@code dir} from {@code pivot}. */
    public record FirstPersonArm(boolean right, float pivotX, float pivotY, float pivotZ,
                                 float dirX, float dirY, float dirZ, ArmBasis basis) {}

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

    private static float pitchFollow(float pitchRad) { return clamp(pitchRad, -0.75f, 0.75f); }

    /**
     * Shared body placement for {@code OperationLife} and {@link #thirdPerson}: clears the player's chest by at least 0.05 blocks,
     * frames the whole face (brow to chin, even stretched by squeeze) across FOV 60–110 and pitch -30°..40°, and stays within
     * {@link #ARM_REACH} of the gripping shoulder(s) for third-person contact.
     */
    public static HeldOffset heldBodyOffset(float halfWidth, float halfHeight, float pitchRad,
            double worldScale, boolean leftMain, boolean crouching) {
        float shY = shoulderOffsetY(crouching);
        boolean two = worldScale >= ONE_HAND_SCALE;
        float pFollow = pitchFollow(pitchRad);
        float cosP = (float) Math.cos(pFollow);
        float sinP = (float) Math.sin(pFollow);
        float eyeRelY = 0.02f;
        if (!two) {
            float cx = leftMain ? -0.06f : 0.06f;
            float dxS = cx - (leftMain ? -SHOULDER_X : SHOULDER_X);
            float dyC = Math.min(eyeRelY - shY, 0.24f);
            float minF = CHEST_FRONT + halfWidth + 0.04f;
            float tuckBack = Math.min(halfWidth * 0.8f * 0.85f, 0.10f);
            float armHalfWorld = ARM_HALF * PLAYER_SCALE;
            // Solve body forward distance from the single rest grip point while staying clear of the chest and eye-level framed.
            float lo = minF, hi = 0.60f;
            for (int i = 0; i < 16; i++) {
                float mid = (lo + hi) * 0.5f;
                float my = dyC * cosP - mid * sinP - halfHeight;
                float mz = dyC * sinP + mid * cosP + tuckBack;
                var d = unit(new Vec(dxS, my - armHalfWorld, mz));
                float ext = armSupportAlong(d, new Vec(0f, 1f, 0f), armHalfWorld, armHalfWorld);
                float dist = (float) Math.sqrt(dxS * dxS + (my - ext) * (my - ext) + mz * mz);
                if (dist < ARM_REACH * 0.96f) lo = mid; else hi = mid;
            }
            float f = Math.max(lo, minF);
            float ry = dyC * cosP - f * sinP;
            float rz = dyC * sinP + f * cosP;
            return new HeldOffset(cx, shY + ry, rz, f, dyC, 0f, false);
        }
        float gx = Math.min(halfWidth * 0.95f, 0.52f);
        float lat = SHOULDER_X - gx;
        float dyC = eyeRelY - shY;
        float reach = ARM_REACH * 0.96f;
        float maxReachF = (float) Math.sqrt(Math.max(0.04f, reach * reach - lat * lat - dyC * dyC));
        float minFClear = CHEST_FRONT + halfWidth + 0.05f;
        // Pull back enough so brow-to-chin (stretched 1.65x vertically by CLAMP) stays cleanly above the bottom hint bar at FOV 60+.
        float minFovDist = Math.max(1.05f, 4.65f * halfHeight);
        float f = Math.max(minFClear, Math.max(minFovDist, maxReachF));
        float gripBack = Math.max(0f, f - maxReachF);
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
        float ry = off.shoulderRelY();
        if (!off.twoHands()) {
            var body = new Vec(off.x(), shY + ry * cosP - off.forward() * sinP, ry * sinP + off.forward() * cosP);
            // Head frame has +Z forward (away from eyes), so the back of the held body facing the eyes is +Z.
            var grip = singleGripPoint(body, new Vec(0f, 1f, 0f), new Vec(0f, 0f, 1f), halfHeight, halfWidth * 0.8f, p);
            float sx = rightArm ? SHOULDER_X : -SHOULDER_X;
            var sh = new Vec(sx, shY, 0f);
            var d = unit(sub(grip, sh));
            float ext = armSupportAlong(d, new Vec(0f, 1f, 0f), armHalfWorld, armHalfWorld);
            return new Vec(grip.x(), grip.y() - ext, grip.z());
        }
        float side = rightArm ? 1f : -1f;
        float flank = SqueezeDeform.clampContactHalfWidth(p, halfWidth, halfHeight, armHalfWorld);
        float tx = side * Math.max(0.02f, Math.min(flank + armHalfWorld, 0.52f));
        float gripF = off.forward() - off.gripBack();
        return new Vec(tx, shY + ry * cosP - gripF * sinP, ry * sinP + gripF * cosP);
    }

    private static Vec addScale(Vec a, Vec b, float s) { return new Vec(a.x + b.x * s, a.y + b.y * s, a.z + b.z * s); }
    private static Vec sub(Vec a, Vec b) { return new Vec(a.x - b.x, a.y - b.y, a.z - b.z); }
    private static float dot(Vec a, Vec b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
    private static Vec cross(Vec a, Vec b) {
        return new Vec(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x);
    }
    private static Vec unit(Vec v) {
        float len = (float) Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
        return len < 1e-5f ? new Vec(0f, 0f, -1f) : new Vec(v.x / len, v.y / len, v.z / len);
    }

    /**
     * Builds a right-handed arm basis around unit {@code dir} (local {@code +Y}) twisted so a flat face of the vanilla
     * rectangular arm meets the skin instead of a 45-degree corner:
     * {@code alignXFace == false} (single-hand GRIP) keeps local {@code X} perpendicular to {@code alignNormal} ({@code bodyUp}),
     * putting the broad {@code +-Z} wrist face flush under the waist;
     * {@code alignXFace == true} (two-hand CLAMP) keeps local {@code Z} perpendicular to {@code alignNormal} ({@code bodyRight}),
     * putting the flat {@code +-X} side face flush against the flank.
     */
    public static ArmBasis flatArmBasis(Vec dir, Vec alignNormal, boolean alignXFace) {
        Vec y = unit(dir);
        Vec n = unit(alignNormal);
        if (!alignXFace) {
            Vec c = cross(y, n);
            if (dot(c, c) < 1e-6f) c = cross(y, new Vec(0f, 0f, 1f));
            if (dot(c, c) < 1e-6f) c = new Vec(1f, 0f, 0f);
            Vec x = unit(c);
            Vec z = unit(cross(x, y));
            return new ArmBasis(x, y, z);
        }
        Vec c = cross(n, y);
        if (dot(c, c) < 1e-6f) c = cross(new Vec(0f, 1f, 0f), y);
        if (dot(c, c) < 1e-6f) c = new Vec(0f, 0f, 1f);
        Vec z = unit(c);
        Vec x = unit(cross(y, z));
        return new ArmBasis(x, y, z);
    }

    /** Exact support distance along unit {@code normal} of the vanilla arm cross-section oriented by {@code basis}. */
    public static float flatArmSupportAlong(ArmBasis basis, Vec normal, float armHalfX, float armHalfZ) {
        return armHalfX * Math.abs(dot(basis.x(), normal)) + armHalfZ * Math.abs(dot(basis.z(), normal));
    }

    /**
     * Computes the exact support distance along unit {@code normal} of the oriented vanilla arm cross-section
     * ({@code [-armHalfX, +armHalfX]} x {@code [-armHalfZ, +armHalfZ]}) rotated from local {@code +Y} to unit {@code dir}
     * via the same minimal-arc quaternion as {@code Quaternionf.rotationTo((0, 1, 0), dir)}.
     */
    public static float armSupportAlong(Vec dir, Vec normal, float armHalfX, float armHalfZ) {
        float qx, qz, qw;
        if (dir.y > 0.999999f) {
            return armHalfX * Math.abs(normal.x) + armHalfZ * Math.abs(normal.z);
        }
        if (dir.y < -0.999999f) {
            return armHalfX * Math.abs(normal.x) + armHalfZ * Math.abs(normal.z);
        }
        qx = dir.z;
        qz = -dir.x;
        qw = 1f + dir.y;
        float invLen = 1f / (float) Math.sqrt(qx * qx + qz * qz + qw * qw);
        qx *= invLen; qz *= invLen; qw *= invLen;
        // Rotate (1, 0, 0) and (0, 0, 1) by q = (qx, 0, qz, qw).
        Vec lx = new Vec(1f - 2f * qz * qz, 2f * qz * qw, 2f * qx * qz);
        Vec lz = new Vec(2f * qx * qz, -2f * qx * qw, 1f - 2f * qx * qx);
        return armHalfX * Math.abs(dot(lx, normal)) + armHalfZ * Math.abs(dot(lz, normal));
    }

    /** Single canonical grip point tucked under the rear underside so the wrist stays flush beneath without blocking mouth/chin. */
    public static Vec singleGripPoint(Vec bodyCenter, Vec bodyUp, Vec bodyBack, float halfHeight, float halfDepth, float pressure) {
        float bottomOffset = SqueezeDeform.gripBottomOffsetY(pressure, halfHeight);
        float tuckBack = Math.min(halfDepth * 0.85f, 0.10f);
        return addScale(addScale(bodyCenter, bodyUp, bottomOffset), bodyBack, tuckBack);
    }

    /** Single canonical grip point on a flank (rising from lower cheek while held to pinched waist while squeezed). */
    public static Vec clampGripPoint(Vec bodyCenter, Vec bodyRight, Vec bodyUp, Vec bodyBack,
                                     float halfWidth, float halfHeight, float halfDepth, boolean right, float pressure, float armHalfZ) {
        float side = right ? 1f : -1f;
        float flank = SqueezeDeform.clampContactHalfWidth(pressure, halfWidth, halfHeight, armHalfZ);
        float rise = smooth(pressure, 0.02f, 0.30f);
        float offY = -halfHeight * lerp(0.50f, 0.0f, rise);
        float tuckBack = Math.min(halfDepth * 0.12f, 0.04f);
        return addScale(addScale(addScale(bodyCenter, bodyRight, side * flank), bodyUp, offY), bodyBack, tuckBack);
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
        return firstPersonInFrame(mode, worldScale, leftMain, heldCamCenter,
                new Vec(1f, 0f, 0f), new Vec(0f, 1f, 0f), new Vec(0f, 0f, 1f),
                halfWidth, halfHeight, halfWidth * 0.8f, squeezePressure, ARM_HALF, ARM_HALF);
    }

    /**
     * Exact world/camera-space first-person arm placement computed from the body's real oriented frame and the single canonical
     * grip point on the deformed skin ({@link #singleGripPoint} / {@link #clampGripPoint}), with no hand-FOV distortion.
     */
    public static List<FirstPersonArm> firstPersonInFrame(Mode mode, double worldScale, boolean leftMain,
            Vec bodyCenter, Vec bodyRight, Vec bodyUp, Vec bodyBack,
            float halfWidth, float halfHeight, float halfDepth, float squeezePressure, float armHalfX, float armHalfZ) {
        if (mode == Mode.NONE || mode == Mode.POINT || mode == Mode.BECKON) return List.of();
        float p = squeezePressure;
        if (!twoHands(mode, worldScale)) {
            float s = leftMain ? -1f : 1f;
            var grip = singleGripPoint(bodyCenter, bodyUp, bodyBack, halfHeight, halfDepth, p);
            // Rise steeply from below so the flat wrist supports the rear underside and leaves the entire chin and mouth clear at FOV 70.
            var shoulder = new Vec(s * 0.30f, grip.y() - 0.54f, grip.z() - 0.02f);
            Vec target = grip;
            ArmBasis basis = null;
            for (int i = 0; i < 4; i++) {
                var d = unit(sub(target, shoulder));
                basis = flatArmBasis(d, bodyUp, false);
                float ext = flatArmSupportAlong(basis, bodyUp, armHalfX, armHalfZ);
                target = addScale(grip, bodyUp, -ext);
            }
            return List.of(aim(!leftMain, shoulder, target, basis));
        }
        var arms = new FirstPersonArm[2];
        for (int idx = 0; idx < 2; idx++) {
            boolean right = idx == 0;
            float side = right ? 1f : -1f;
            var shoulder = new Vec(side * 0.48f, -0.42f, -0.08f);
            var grip = clampGripPoint(bodyCenter, bodyRight, bodyUp, bodyBack, halfWidth, halfHeight, halfDepth, right, p, armHalfZ);
            Vec target = grip;
            ArmBasis basis = null;
            for (int i = 0; i < 4; i++) {
                var d = unit(sub(target, shoulder));
                basis = flatArmBasis(d, bodyRight, true);
                float ext = flatArmSupportAlong(basis, bodyRight, armHalfX, armHalfZ);
                target = addScale(grip, bodyRight, side * ext);
            }
            arms[idx] = aim(right, shoulder, target, basis);
        }
        return List.of(arms[0], arms[1]);
    }

    private static FirstPersonArm aim(boolean right, Vec shoulderHint, Vec target) {
        return aim(right, shoulderHint, target, null);
    }

    private static FirstPersonArm aim(boolean right, Vec shoulderHint, Vec target, ArmBasis basis) {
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
                dx, dy, dz, basis);
    }
}
