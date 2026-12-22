package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class WallCutTest {
    private final WallCut cut = new WallCut();

    /** A level quad from -.6 to .6 whose u follows x. */
    private static float[] brim(float y) {
        float[][] corners = {{-.6f, -.6f}, {.6f, -.6f}, {.6f, .6f}, {-.6f, .6f}};
        var out = new float[4 * WallCut.STRIDE];
        for (int i = 0; i < 4; i++) {
            int k = i * WallCut.STRIDE;
            out[k] = corners[i][0]; out[k + 1] = y; out[k + 2] = corners[i][1]; out[k + 3] = corners[i][0]; out[k + 6] = 1;
        }
        return out;
    }
    private float[] left(float y) {
        float[] size = {0, Float.NEGATIVE_INFINITY};
        cut.cut(brim(y), 4, (v, n) -> {
            float area = 0;
            for (int k = 0; k < n; k++) {
                int a = k * WallCut.STRIDE, b = (k + 1) % n * WallCut.STRIDE;
                area += v[a] * v[b + 2] - v[b] * v[a + 2];
                size[1] = Math.max(size[1], v[a]);
                assertEquals(v[a], v[a + 3], 1e-6, "the texture stays where it was on the brim");
            }
            size[0] += Math.abs(area) / 2;
        });
        return size;
    }

    @Test void theBrimEndsAtTheWallAndKeepsItsShapeInFrontOfIt() {
        // A thin pane in two blocks whose seam runs under the brim.
        cut.add(.45f, 0, -.7f, .57f, 1, .3f);
        cut.add(.45f, 0, .3f, .57f, 1, 1.3f);
        var left = left(.6f);
        assertEquals(.45f, left[1], 1e-6);
        assertEquals(1.2f * 1.05f, left[0], 1e-5);
    }

    @Test void aBrimAboveALowWallOrBesideACornerIsLeftWhereItIsFree() {
        cut.add(.45f, 0, -1, 1.45f, .5f, 1);
        assertEquals(1.44f, left(.6f)[0], 1e-5);
        cut.clear();
        cut.add(.45f, 0, .45f, 1.45f, 1, 1.45f);
        assertEquals(1.44f - .15f * .15f, left(.6f)[0], 1e-5);
        cut.clear();
        var pieces = new ArrayList<float[]>();
        cut.cut(brim(.6f), 4, (v, n) -> pieces.add(v));
        assertEquals(1, pieces.size());
    }
}
