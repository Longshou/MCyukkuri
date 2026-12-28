package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

final class SqueezeDeformTest {
    private static Vector3f warp(SqueezeDeform.Mode mode, float p, float x, float y, float z) {
        return SqueezeDeform.warp(mode, p, SqueezeDeform.Frame.STANDARD, new Vector3f(x, y, z));
    }

    @Test void modeSwitchesAtSketchThreshold() {
        assertEquals(SqueezeDeform.Mode.GRIP, SqueezeDeform.modeFor(0.15));
        assertEquals(SqueezeDeform.Mode.GRIP, SqueezeDeform.modeFor(0.26));
        assertEquals(SqueezeDeform.Mode.GRIP, SqueezeDeform.modeFor(0.419));
        assertEquals(SqueezeDeform.Mode.CLAMP, SqueezeDeform.modeFor(0.42));
        assertEquals(SqueezeDeform.Mode.CLAMP, SqueezeDeform.modeFor(0.58));
        assertEquals(SqueezeDeform.Mode.CLAMP, SqueezeDeform.modeFor(1.0));
    }

    @Test void gripMatchesSketchNumbersAndDirection() {
        // Young body: pressed from above and below, bulging out at the sides.
        var zero = warp(SqueezeDeform.Mode.GRIP, 0f, 6.4f, 4.8f, 3.0f);
        assertEquals(6.4f, zero.x, 1e-5f);
        assertEquals(4.8f, zero.y, 1e-5f);
        assertEquals(3.0f, zero.z, 1e-5f);

        var side = warp(SqueezeDeform.Mode.GRIP, 1f, 6.4f, 4.8f, 0f);
        assertEquals(6.4f * 1.30f + 1.5f, side.x, 1e-4f);
        assertEquals(4.8f, side.y, 1e-5f);

        var top = warp(SqueezeDeform.Mode.GRIP, 1f, 0f, 9.6f, 0f);
        var bottom = warp(SqueezeDeform.Mode.GRIP, 1f, 0f, 0f, 0f);
        assertEquals(4.8f + 4.8f * (1f - 0.56f), top.y, 1e-4f);
        assertEquals(4.8f - 4.8f * (1f - 0.56f), bottom.y, 1e-4f);
        assertTrue(top.y < 9.6f && bottom.y > 0f);

        var front = warp(SqueezeDeform.Mode.GRIP, 1f, 0f, 4.8f, -4.83f);
        assertEquals(-4.83f * 1.08f, front.z, 1e-4f);
    }

    @Test void clampMatchesSketchNumbersAndDirection() {
        // Half-grown / grown body: pressed from left and right, bulging above and below.
        var right = warp(SqueezeDeform.Mode.CLAMP, 1f, 6.4f, 4.8f, 0f);
        var left = warp(SqueezeDeform.Mode.CLAMP, 1f, -6.4f, 4.8f, 0f);
        assertEquals(6.4f * (1f - 0.46f), right.x, 1e-4f);
        assertEquals(-6.4f * (1f - 0.46f), left.x, 1e-4f);

        var top = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 9.6f, 0f);
        var bottom = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 0f, 0f);
        assertEquals(4.8f + 4.8f * 1.22f + 1.9f, top.y, 1e-4f);
        assertEquals(4.8f - 4.8f * 1.22f - 1.9f, bottom.y, 1e-4f);

        var front = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 4.8f, -4.83f);
        assertEquals(-4.83f * 1.13f, front.z, 1e-4f);

        // Continuous monotonicity across pressure [0, 1].
        float prevX = 6.4f;
        for (int i = 1; i <= 10; i++) {
            float curX = warp(SqueezeDeform.Mode.CLAMP, i * 0.1f, 6.4f, 4.8f, 0f).x;
            assertTrue(curX < prevX, "clamp width must decrease monotonically with pressure");
            prevX = curX;
        }
    }

    @Test void customFrameScalesProportionallyForHouseAndBeanBodies() {
        var house = new SqueezeDeform.Frame(2.16f, 1.91f);
        var stdSide = warp(SqueezeDeform.Mode.GRIP, 1f, 6.4f, 4.8f, 0f);
        var houseSide = SqueezeDeform.warp(SqueezeDeform.Mode.GRIP, 1f, house, new Vector3f(2.16f, 1.91f, 0f));
        assertEquals(stdSide.x / 6.4f, houseSide.x / 2.16f, 1e-4f);
        assertEquals(1.91f, houseSide.y, 1e-4f);

        var bean = new SqueezeDeform.Frame(4.45f, 6.57f);
        var stdTop = warp(SqueezeDeform.Mode.CLAMP, 1f, 0f, 9.6f, 0f);
        var beanTop = SqueezeDeform.warp(SqueezeDeform.Mode.CLAMP, 1f, bean, new Vector3f(0f, 13.14f, 0f));
        assertEquals((stdTop.y - 4.8f) / 4.8f, (beanTop.y - 6.57f) / 6.57f, 1e-4f);
    }

    @Test void springOvershootsOnReleaseLeavesDentAndSettlesCleanly() {
        var spring = new SqueezeDeform.Spring();
        assertTrue(spring.settled());
        assertEquals(0f, spring.pressure(), 1e-6f);

        float peakHold = 0f;
        for (int i = 0; i < 60; i++) {
            spring.step(1f / 30f, 1f);
            peakHold = Math.max(peakHold, spring.pressure());
        }
        assertTrue(peakHold > 1.0f && peakHold <= 1.08f, "hold should reach slight overshoot: " + peakHold);
        assertTrue(spring.dent() > 0.08f, "held squeeze should build lingering dent");

        // Release: underdamped spring rebounds sharply below zero before relaxing through the dent back to zero.
        float minRebound = 1f;
        for (int i = 0; i < 45; i++) {
            spring.step(1f / 30f, 0f);
            minRebound = Math.min(minRebound, spring.rawX());
        }
        assertTrue(minRebound < -0.15f, "release should overshoot negative: " + minRebound);

        for (int i = 0; i < 600; i++) spring.step(1f / 30f, 0f);
        assertTrue(spring.settled(), "spring should settle cleanly to rest");
        assertEquals(0f, spring.pressure(), 1e-6f);
    }

    @Test void contactHelpersNeverAllowSkinToPierceArm() {
        for (float p : new float[]{-0.3f, -0.1f, 0f, 0.25f, 0.5f, 0.8f, 1f, 1.08f}) {
            float halfW = 0.375f, halfH = 0.325f, armHalf = 0.125f;
            float outer = SqueezeDeform.clampContactHalfWidth(p, halfW, halfH, armHalf);
            float scaleX = halfW / SqueezeDeform.REF_W;
            float scaleY = halfH / SqueezeDeform.REF_CY;
            for (int i = -10; i <= 10; i++) {
                float dy = (armHalf * i / 10f) / scaleY;
                float skinX = SqueezeDeform.warp(SqueezeDeform.Mode.CLAMP, p, SqueezeDeform.Frame.STANDARD,
                        new Vector3f(SqueezeDeform.REF_W, SqueezeDeform.REF_CY + dy, 0f)).x * scaleX;
                assertTrue(outer + 1e-4f >= skinX,
                        "clamped skin pierced arm at p=" + p + " dy=" + dy + " skinX=" + skinX + " outer=" + outer);
            }
            float bottom = SqueezeDeform.gripBottomOffsetY(p, halfH);
            float skinBottom = (SqueezeDeform.warp(SqueezeDeform.Mode.GRIP, p, SqueezeDeform.Frame.STANDARD,
                    new Vector3f(0f, 0f, 0f)).y - SqueezeDeform.REF_CY) * scaleY;
            assertEquals(skinBottom, bottom, 1e-4f);
        }
    }
}
