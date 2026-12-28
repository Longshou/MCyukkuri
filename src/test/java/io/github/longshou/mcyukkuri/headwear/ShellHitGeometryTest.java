package io.github.longshou.mcyukkuri.headwear;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.headwear.ShellHitGeometry.Target;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

final class ShellHitGeometryTest {
    private static final String MODEL = "marisa_tsumuri";
    private static final String PROP = "accessory_marisa_tsumuri";

    private static Target cast(Vector3f origin, Vector3f target, String clip, float elapsedSeconds, float scale) {
        var mesh = WoundSurface.get(MODEL);
        var shell = ShellHitGeometry.prop(PROP);
        int shellBone = mesh.boneIndex("shell");
        assertTrue(shellBone >= 0, "marisa_tsumuri must expose shell bone");
        Matrix4f[] pose = mesh.pose(clip, elapsedSeconds);
        Vector3f o = new Vector3f(origin).div(scale);
        Vector3f d = new Vector3f(target).sub(origin).normalize();
        var sHit = shell.ray(o, d, pose[shellBone]);
        var bHit = mesh.ray(o, d, pose, List.of(), 0f);
        return ShellHitGeometry.pick(
                sHit == null ? Float.POSITIVE_INFINITY : sHit.distance(),
                bHit == null ? Float.POSITIVE_INFINITY : bHit.distance());
    }

    @Test
    void pickPrefersNearestSurfaceAndBreaksTiesTowardShell() {
        assertEquals(Target.SHELL, ShellHitGeometry.pick(10f, 15f));
        assertEquals(Target.SHELL, ShellHitGeometry.pick(10f, 10f));
        assertEquals(Target.BODY, ShellHitGeometry.pick(18f, 12f));
        assertEquals(Target.SHELL, ShellHitGeometry.pick(8f, Float.POSITIVE_INFINITY));
        assertEquals(Target.BODY, ShellHitGeometry.pick(Float.POSITIVE_INFINITY, 8f));
        assertEquals(Target.MISS, ShellHitGeometry.pick(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY));
    }

    @Test
    void idleHitsMatchVisibleShellAndExposedBodyAcrossDirections() {
        // Front: low face hits body; high lip/top hits shell.
        assertEquals(Target.BODY, cast(new Vector3f(0, 3.5f, -30), new Vector3f(0, 3.5f, 0), "idle", 0f, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 12f, -30), new Vector3f(0, 12f, 0), "idle", 0f, 1f));
        // Player eye height (1.62 blocks = 25.92 px) at 1.6 blocks (25.6 px) in front.
        assertEquals(Target.BODY, cast(new Vector3f(0, 25.92f, -25.6f), new Vector3f(0, 3.0f, -4f), "idle", 0f, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 25.92f, -25.6f), new Vector3f(0, 4.2f, 0f), "idle", 0f, 1f));
        // Back: upper shell overhangs body; very low back hits body.
        assertEquals(Target.SHELL, cast(new Vector3f(0, 5.5f, 30), new Vector3f(0, 5.5f, 0), "idle", 0f, 1f));
        assertEquals(Target.BODY, cast(new Vector3f(0, 2.0f, 30), new Vector3f(0, 2.0f, 0), "idle", 0f, 1f));
        // Side: lower cheek hits body; upper shell hits shell.
        assertEquals(Target.BODY, cast(new Vector3f(30, 3.0f, 0), new Vector3f(0, 3.0f, 0), "idle", 0f, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(30, 7.5f, 0), new Vector3f(0, 7.5f, 0), "idle", 0f, 1f));
        // Above: always hits the shell first.
        assertEquals(Target.SHELL, cast(new Vector3f(0, 30, 0), new Vector3f(0, 0, 0), "idle", 0f, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 30, -4), new Vector3f(0, 0, -4), "idle", 0f, 1f));
    }

    @Test
    void drawnInProtectsAlmostEverythingAndPeekingCoversMostAngles() {
        // Shut (inside=0.4..1.6): shell drops down and pitches forward over face, sides, back and top.
        float shut = 0.8f;
        assertEquals(Target.SHELL, cast(new Vector3f(0, 3.5f, -30), new Vector3f(0, 3.5f, 0), "shell_retract", shut, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 25.92f, -25.6f), new Vector3f(0, 3.0f, -4f), "shell_retract", shut, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 25.92f, -25.6f), new Vector3f(0, 4.2f, 0f), "shell_retract", shut, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(30, 3.0f, 0), new Vector3f(0, 3.0f, 0), "shell_retract", shut, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(30, 5.0f, 0), new Vector3f(0, 5.0f, 0), "shell_retract", shut, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 2.0f, 30), new Vector3f(0, 2.0f, 0), "shell_retract", shut, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 5.5f, 30), new Vector3f(0, 5.5f, 0), "shell_retract", shut, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 30, 0), new Vector3f(0, 0, 0), "shell_retract", shut, 1f));

        // Peeking out (out=1.6..4.8): sides/back/top/high-front hit shell; a player aiming down at her face still meets the lowered shell.
        float peek = 2.5f;
        assertEquals(Target.SHELL, cast(new Vector3f(0, 25.92f, -25.6f), new Vector3f(0, 4.2f, 0f), "shell_retract", peek, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(30, 5.0f, 0), new Vector3f(0, 5.0f, 0), "shell_retract", peek, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 5.5f, 30), new Vector3f(0, 5.5f, 0), "shell_retract", peek, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 30, 0), new Vector3f(0, 0, 0), "shell_retract", peek, 1f));
        assertEquals(Target.SHELL, cast(new Vector3f(0, 6.0f, -30), new Vector3f(0, 6.0f, 0), "shell_retract", peek, 1f));
    }

    @Test
    void smallAndGrownScalesKeepIdenticalShellVsBodyAngles() {
        for (float scale : new float[]{ 0.35f, 0.70f, 1.0f }) {
            assertEquals(Target.BODY, cast(new Vector3f(0, 3.5f * scale, -30f * scale), new Vector3f(0, 3.5f * scale, 0), "idle", 0f, scale));
            assertEquals(Target.SHELL, cast(new Vector3f(0, 12f * scale, -30f * scale), new Vector3f(0, 12f * scale, 0), "idle", 0f, scale));
            assertEquals(Target.SHELL, cast(new Vector3f(0, 30f * scale, 0), new Vector3f(0, 0, 0), "idle", 0f, scale));
            assertEquals(Target.SHELL, cast(new Vector3f(0, 3.5f * scale, -30f * scale), new Vector3f(0, 3.5f * scale, 0), "shell_retract", 0.8f, scale));
        }
    }
}
