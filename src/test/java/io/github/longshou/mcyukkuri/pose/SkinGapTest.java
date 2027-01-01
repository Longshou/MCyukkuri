package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class SkinGapTest {
    /** A cube of ten standing on the ground, as triangles of eight floats a vertex. */
    private static SkinGap.Body cube() {
        float[][] corners = new float[8][];
        for (int i = 0; i < 8; i++) corners[i] = new float[]{(i & 1) == 0 ? -5 : 5, (i & 2) == 0 ? 0 : 10, (i & 4) == 0 ? -5 : 5};
        int[][] sides = {{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}};
        var mesh = new float[6 * 6 * 8];
        int v = 0;
        for (int[] side : sides) for (int corner : new int[]{0, 1, 2, 0, 2, 3}) System.arraycopy(corners[side[corner]], 0, mesh, v++ * 8, 3);
        return SkinGap.body(mesh, new int[]{0, v}, new int[]{0, v});
    }

    @Test void theWayIsMeasuredBetweenTheSkins() {
        var cube = cube();
        var ahead = new Vector3f(0, 0, -1);
        assertEquals(3.5f, SkinGap.between(cube, new Matrix4f(), cube, new Matrix4f().translation(0, 0, -13).scale(.9f), ahead, 0), 1e-3);
        assertEquals(3.7f, SkinGap.between(cube, new Matrix4f(), cube, new Matrix4f().translation(0, .5f, -13).scale(.9f), ahead, .2f), 1e-3);
        // A small one ends sooner: her way to it is longer by what it is thinner.
        assertEquals(5.5f, SkinGap.between(cube, new Matrix4f(), cube, new Matrix4f().translation(0, 0, -13).scale(.5f), ahead, 0), 1e-3);
        assertEquals(-1, SkinGap.between(cube, new Matrix4f(), cube, new Matrix4f().translation(0, 0, -6.5f).scale(.5f), ahead, 0), 1e-3);
    }

    @Test void aSmallOneMeetsABroadFaceBetweenItsCorners() {
        var cube = cube();
        var ahead = new Vector3f(0, 0, -1);
        var small = new Matrix4f().translation(0, 2, 0).scale(.3f);
        assertEquals(4.5f, SkinGap.between(cube, small, cube, new Matrix4f().translation(0, 0, -11), ahead, 0), 1e-3);
        // Pressed in by a fifth of its own unit.
        assertEquals(4.56f, SkinGap.between(cube, small, cube, new Matrix4f().translation(0, 0, -11), ahead, .2f), 1e-3);
    }

    @Test void theSmallOneMovesAndTheBigOneKeepsStill() {
        assertEquals(1, SkinGap.part(1), 1e-6);
        float last = 0;
        for (double size : new double[]{6.7, 3, 1.5, 1, .67, .33, .15}) {
            float part = SkinGap.part(size);
            assertTrue(part > last && part < 2);
            last = part;
        }
        assertEquals(2, SkinGap.part(.2) + SkinGap.part(5), 1e-6);
    }
}
