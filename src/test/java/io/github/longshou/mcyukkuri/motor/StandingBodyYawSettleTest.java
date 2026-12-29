package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.motor.geom.Effort;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies a standing body with a constant aim settles and holds its drawn body yaw (both server turn arbitration
 * and client synced-float interpolation), across start angles and aims off the 1/256-turn packet grid (pure JUnit).
 */
class StandingBodyYawSettleTest {
    private static float wrap(float deg) {
        float d = deg % 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    private static float rotLerp(float t, float a, float b) {
        return wrap(a + t * wrap(b - a));
    }

    private static float quantizeByteYaw(float deg) {
        return Math.round(deg * 256f / 360f) * 360f / 256f;
    }

    private static int countReversals(float[] samples) {
        int last = 0, reversals = 0;
        for (int i = 1; i < samples.length; i++) {
            float d = wrap(samples[i] - samples[i - 1]);
            if (Math.abs(d) < 1e-3f) continue;
            int s = d > 0 ? 1 : -1;
            if (last != 0 && s != last) reversals++;
            last = s;
        }
        return reversals;
    }

    private static final class SimBody {
        float yBodyRot, yBodyRotO, spin, yHeadRot;
        float clientYBodyRot, clientYBodyRotO, syncedBodyYaw;
        boolean planned, faceRunning, faceYields;
        float faceYaw;
        int facedAt = -1, goalTurnedAt = -2, tickCount;
        final double rate = 12.0;

        SimBody(float startYaw) {
            yBodyRot = yBodyRotO = yHeadRot = clientYBodyRot = clientYBodyRotO = syncedBodyYaw = wrap(startYaw);
        }

        private void applyFacing(float yaw) {
            facedAt = tickCount;
            yBodyRot = wrap(yaw);
            yHeadRot = yBodyRot;
        }

        private float swingYaw(float target) {
            return yBodyRotO + (float) Effort.swing(yBodyRotO, target, rate, spin);
        }

        private float turnYaw(float target) {
            return yBodyRotO + (float) Effort.turn(yBodyRotO, target, rate);
        }

        void tick(boolean guarded, float addressAim, Float goalAim, boolean idleHeadOverride) {
            tickCount++;
            yBodyRotO = yBodyRot;
            clientYBodyRotO = clientYBodyRot;

            // 1. addressTurn (before super.aiStep)
            boolean skipAddress = guarded && (tickCount - goalTurnedAt <= 1);
            if (!skipAddress && Math.abs(wrap(addressAim - yBodyRot)) > 3.0f && !faceRunning) {
                faceRunning = true;
                faceYields = true;
                faceYaw = addressAim;
            }
            if (!idleHeadOverride) yHeadRot = addressAim;

            // 2. goalSelector: e.g., PersonGoal.watchPerson() calling SurfaceApproach.glanceAt -> Motor.swing
            if (goalAim != null) {
                boolean allowed = true;
                if (guarded && faceRunning) {
                    if (!faceYields) allowed = false;
                    else faceRunning = false;
                }
                if (allowed) {
                    if (guarded) goalTurnedAt = tickCount;
                    applyFacing(swingYaw(goalAim));
                }
            }

            // 3. LookControl (idle head sweep only when unguarded in this simulation)
            if (idleHeadOverride) yHeadRot = quantizeByteYaw(addressAim - 40f);

            // 4. tickHeadTurn -> Motor.bodyTurn
            boolean bodyTurnAllowed = facedAt != tickCount && !(guarded && faceRunning);
            if (bodyTurnAllowed) yBodyRot = wrap(swingYaw(yHeadRot));
            spin = planned ? 0f : wrap(yBodyRot - yBodyRotO);
            planned = false;

            // 5. travel -> Face.tick
            if (faceRunning) {
                float left = wrap(faceYaw - yBodyRot);
                if (Math.abs(left) <= 3.0f) {
                    faceRunning = false;
                } else if (!guarded || facedAt != tickCount) {
                    float step = (float) Math.copySign(Math.min(Math.abs(left), rate), left);
                    facedAt = tickCount;
                    yBodyRot = wrap(turnYaw(yBodyRot + step));
                    planned = true;
                }
            }

            // 6. Client sync (EntityType mob updateInterval=3 ticks, BODY_YAW is EntityDataSerializers.FLOAT)
            if (tickCount % 3 == 0) syncedBodyYaw = yBodyRot;
            clientYBodyRot = syncedBodyYaw;
        }

        float drawnYaw(float partial) {
            return rotLerp(partial, clientYBodyRotO, clientYBodyRot);
        }
    }

    @Test void unguardedGlanceAtVersusAddressTurnReproducesFourTickShake() {
        var b = new SimBody(178.92f);
        float[] serverYaws = new float[60];
        for (int t = 0; t < serverYaws.length; t++) {
            b.tick(false, 178.92f, 218.92f, false);
            serverYaws[t] = b.yBodyRot;
        }
        assertTrue(countReversals(serverYaws) >= 15, "Unguarded PersonGoal.glanceAt + addressTurn must oscillate");
    }

    @Test void guardedStandingBodySettlesAndStaysAcrossStartAndOffGridAimAngles() {
        float[] aims = {0.3f, 178.92f, 181.08f, 179.95f, -179.95f, 1.40625f * 13 + 0.7f, -43.21f};
        for (float aim : aims) {
            for (int start = 0; start < 360; start += 15) {
                // Case 1: constant address aim only (no competing goal).
                var solo = new SimBody(start);
                float[] drawnTail = new float[40 * 4];
                for (int t = 0; t < 120; t++) {
                    solo.tick(true, aim, null, false);
                    if (t >= 80) for (int p = 0; p < 4; p++) drawnTail[(t - 80) * 4 + p] = solo.drawnYaw(p * 0.25f);
                }
                assertEquals(0f, Math.abs(wrap(aim - solo.yBodyRot)), 1e-3f,
                        "solo server yaw failed to settle aim=" + aim + " start=" + start);
                assertEquals(0, countReversals(drawnTail),
                        "solo drawn yaw reversed after settling aim=" + aim + " start=" + start);

                // Case 2: wary PersonGoal.watchPerson() holding glanceAt(aim + 40) against addressTurn(aim).
                float glance = wrap(aim + 40f);
                var wary = new SimBody(start);
                float[] waryTail = new float[40 * 4];
                for (int t = 0; t < 120; t++) {
                    wary.tick(true, aim, glance, false);
                    if (t >= 80) for (int p = 0; p < 4; p++) waryTail[(t - 80) * 4 + p] = wary.drawnYaw(p * 0.25f);
                }
                assertEquals(0f, Math.abs(wrap(glance - wary.yBodyRot)), 1e-3f,
                        "wary glanceAt yaw failed to settle aim=" + aim + " start=" + start);
                assertEquals(0, countReversals(waryTail),
                        "wary drawn yaw reversed after settling aim=" + aim + " start=" + start);
            }
        }
    }
}
