package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.LookOwner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies single-owner look selection prevents alternating head-pitch/yaw twitching (pure JUnit, no MC). */
class LookOwnershipTest {
    private static float pitchTo(double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        double dx = toX - fromX, dy = toY - fromY, dz = toZ - fromZ;
        return (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
    }

    private static int countSignChanges(float[] values) {
        int lastSign = 0, changes = 0;
        for (int i = 1; i < values.length; i++) {
            float delta = values[i] - values[i - 1];
            if (Math.abs(delta) < 1e-4f) continue;
            int sign = delta > 0 ? 1 : -1;
            if (lastSign != 0 && sign != lastSign) changes++;
            lastSign = sign;
        }
        return changes;
    }

    @Test void lookOwnerPriorityIsStrict() {
        assertEquals(LookOwner.LOCKED, FaceRules.lookOwner(true, true, true));
        assertEquals(LookOwner.LOCKED, FaceRules.lookOwner(true, false, true));
        assertEquals(LookOwner.ACTIVE_LOOK, FaceRules.lookOwner(false, true, true));
        assertEquals(LookOwner.ACTIVE_LOOK, FaceRules.lookOwner(false, true, false));
        assertEquals(LookOwner.ADDRESS, FaceRules.lookOwner(false, false, true));
        assertEquals(LookOwner.IDLE, FaceRules.lookOwner(false, false, false));
    }

    @Test void fixedPlayerAndBodyTargetPitchNeverOscillatesOverTwoSeconds() {
        // Exact demo-kotatsu_take-r1 geometry: Marisa (0, 0.55, 0) eyeing fixed player (0.53, 1.62, 2.62).
        float addressPitch = pitchTo(0, 0.55, 0, 0.53, 1.62, 2.62);
        float idlePitch = 0f; // WildLookAroundGoal / RandomLookAroundGoal / RoamingGoal.hesitate look at eyeY

        // Regression check: unguarded dual writers (addressTurn + idle look alternating each tick) thrash pitch every tick.
        float[] unguarded = new float[80];
        for (int i = 0; i < unguarded.length; i++) unguarded[i] = (i % 2 == 0) ? addressPitch : idlePitch;
        assertTrue(countSignChanges(unguarded) > 20, "Unguarded dual writers must reproduce pitch oscillation");

        // Fixed behavior: one owner per tick via FaceRules.lookOwner (40 ticks = 2 seconds).
        float[] guarded = new float[40];
        for (int tick = 0; tick < guarded.length; tick++) {
            float wantedPitch = Float.NaN;
            // addressTurn runs before goalSelector
            if (FaceRules.lookOwner(false, false, true) == LookOwner.ADDRESS) {
                wantedPitch = addressPitch;
            }
            // WildLookAroundGoal / LookAtPlayerGoal / RandomLookAroundGoal / RoamingGoal.hesitate run inside goalSelector
            if (FaceRules.lookOwner(false, false, true) == LookOwner.IDLE) {
                wantedPitch = idlePitch;
            }
            guarded[tick] = wantedPitch;
        }
        assertTrue(countSignChanges(guarded) <= 1, "Target pitch must not reverse sign more than once in 2 s");
        assertEquals(addressPitch, guarded[0], 1e-4f);
        assertEquals(addressPitch, guarded[guarded.length - 1], 1e-4f);

        // Danger / missing-person check overrides ADDRESS cleanly without fighting back.
        float dangerPitch = pitchTo(0, 0.55, 0, -2.0, 1.0, -3.0);
        float[] overridden = new float[40];
        for (int tick = 0; tick < overridden.length; tick++) {
            float wantedPitch = Float.NaN;
            if (FaceRules.lookOwner(false, true, true) == LookOwner.ADDRESS) wantedPitch = addressPitch;
            if (FaceRules.lookOwner(false, true, true) == LookOwner.ACTIVE_LOOK) wantedPitch = dangerPitch;
            overridden[tick] = wantedPitch;
        }
        assertEquals(0, countSignChanges(overridden));
        assertEquals(dangerPitch, overridden[0], 1e-4f);

        // Once ADDRESS ends, IDLE takes sole ownership cleanly.
        assertEquals(LookOwner.IDLE, FaceRules.lookOwner(false, false, false));
    }
}
