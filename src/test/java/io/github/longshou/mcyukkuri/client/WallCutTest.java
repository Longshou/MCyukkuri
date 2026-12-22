package io.github.longshou.mcyukkuri.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class WallCutTest {
    private final WallCut cut = new WallCut();

    private static float[] quad(float[]... corners) {
        var out = new float[4 * WallCut.STRIDE];
        for (int i = 0; i < 4; i++) {
            System.arraycopy(corners[i], 0, out, i * WallCut.STRIDE, 3);
            out[i * WallCut.STRIDE + 3] = corners[i][0];
        }
        return out;
    }
    /** A level quad from -.6 to .6 whose u follows x. */
    private static float[] brim(float y) {
        return quad(new float[] {-.6f, y, -.6f}, new float[] {.6f, y, -.6f}, new float[] {.6f, y, .6f}, new float[] {-.6f, y, .6f});
    }
    private List<float[]> pieces(float[] polygon) {
        var out = new ArrayList<float[]>();
        cut.cut(polygon, polygon.length / WallCut.STRIDE, (v, n) -> out.add(java.util.Arrays.copyOf(v, n * WallCut.STRIDE)));
        return out;
    }
    private static float size(float[] v, int p, int q) {
        float area = 0;
        int n = v.length / WallCut.STRIDE;
        for (int k = 0; k < n; k++) {
            int a = k * WallCut.STRIDE, b = (k + 1) % n * WallCut.STRIDE;
            area += v[a + p] * v[b + q] - v[b + p] * v[a + q];
        }
        return Math.abs(area) / 2;
    }
    private static float most(float[] v, int axis) {
        float most = Float.NEGATIVE_INFINITY;
        for (int k = axis; k < v.length; k += WallCut.STRIDE) most = Math.max(most, v[k]);
        return most;
    }
    /** The level area that kept its place, seen by its texture still following x. */
    private float kept(float y) {
        float area = 0;
        for (var piece : pieces(brim(y))) {
            boolean moved = false;
            for (int k = 0; k < piece.length; k += WallCut.STRIDE) moved |= Math.abs(piece[k] - piece[k + 3]) > 1e-6;
            if (!moved) area += size(piece, 0, 2);
        }
        return area;
    }

    @Test void theBrimEndsAtTheWallAndKeepsItsShapeInFrontOfIt() {
        // A thin pane in two blocks whose seam runs under the brim.
        cut.add(.45f, 0, -.7f, .57f, 1, .3f);
        cut.add(.45f, 0, .3f, .57f, 1, 1.3f);
        assertEquals(1.2f * 1.05f, kept(.6f), 1e-5);
        for (var piece : pieces(brim(.6f))) assertEquals(.45f, Math.max(.45f, most(piece, 0)), 1e-3);
    }

    @Test void itsOuterEdgeClosesTheCut() {
        cut.add(.45f, 0, -.7f, 1.45f, 1, .3f);
        cut.add(.45f, 0, .3f, 1.45f, 1, 1.3f);
        // Deeper behind the wall than the second block's seam is from the body.
        var edge = quad(new float[] {.9f, .5f, -.6f}, new float[] {.9f, .5f, .6f}, new float[] {.9f, .6f, .6f}, new float[] {.9f, .6f, -.6f});
        var pressed = pieces(edge);
        assertEquals(1, pressed.size());
        assertEquals(.45f, most(pressed.getFirst(), 0), 1e-3);
        assertEquals(1.2f * .1f, size(pressed.getFirst(), 2, 1), 1e-5);
    }

    @Test void aBrimAboveALowWallOrBesideACornerIsLeftWhereItIsFree() {
        cut.add(.45f, 0, -1, 1.45f, .5f, 1);
        assertEquals(1.44f, kept(.6f), 1e-5);
        cut.clear();
        cut.add(.45f, 0, .45f, 1.45f, 1, 1.45f);
        assertEquals(1.44f - .15f * .15f, kept(.6f), 1e-5);
        cut.clear();
        assertEquals(1, pieces(brim(.6f)).size());
    }
}
