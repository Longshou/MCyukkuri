package io.github.longshou.mcyukkuri.motor.geom;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.pose.WallYield;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Side-by-side equivalence tests between the previous Box/Rect/Stream algorithm and the primitive BedSpace.fits. */
class BedSpaceEquivalenceTest {
    private record OldRect(double x0, double z0, double x1, double z1) {
        void subtract(BedSpace.Box b, List<OldRect> remainder) {
            double left = Math.max(x0, b.x0()), right = Math.min(x1, b.x1());
            double near = Math.max(z0, b.z0()), far = Math.min(z1, b.z1());
            if (left >= right || near >= far) { remainder.add(this); return; }
            if (x0 < left) remainder.add(new OldRect(x0, z0, left, z1));
            if (right < x1) remainder.add(new OldRect(right, z0, x1, z1));
            if (z0 < near) remainder.add(new OldRect(left, z0, right, near));
            if (far < z1) remainder.add(new OldRect(left, far, right, z1));
        }
    }

    private static boolean oldFits(List<BedSpace.Box> boxes, double x, double z, double width, double height,
            double reach, double brim, double top, boolean yieldingBrim) {
        double r = width * .5;
        List<OldRect> unsupported = List.of(new OldRect(x - r, z - r, x + r, z + r));
        for (var b : boxes) {
            if (Math.abs(b.y1()) <= OccupancyMath.MARGIN && !unsupported.isEmpty()) {
                var rest = new ArrayList<OldRect>();
                for (var area : unsupported) area.subtract(b, rest);
                unsupported = rest;
            }
            if (b.y1() <= OccupancyMath.MARGIN) continue;
            if (b.y0() < height && b.x0() < x + r && b.x1() > x - r && b.z0() < z + r && b.z1() > z - r) return false;
            if (b.y0() < top && b.y1() > brim) {
                double nearX = Math.clamp(x, b.x0(), b.x1()), nearZ = Math.clamp(z, b.z0(), b.z1());
                double dx = x - nearX, dz = z - nearZ;
                if (dx * dx + dz * dz >= reach * reach) continue;
                if (!yieldingBrim || !WallYield.pressesSide(x, z, nearX, nearZ, b.y0(), height,
                        (px, pz, bodyTop) -> boxes.stream().anyMatch(wall -> wall.supportsSide(px, pz, bodyTop)))) return false;
            }
        }
        return unsupported.isEmpty();
    }

    private static double[] pack(List<BedSpace.Box> boxes) {
        double[] flat = new double[boxes.size() * 6];
        for (int i = 0; i < boxes.size(); i++) {
            var b = boxes.get(i);
            flat[i * 6] = b.x0(); flat[i * 6 + 1] = b.y0(); flat[i * 6 + 2] = b.z0();
            flat[i * 6 + 3] = b.x1(); flat[i * 6 + 4] = b.y1(); flat[i * 6 + 5] = b.z1();
        }
        return flat;
    }

    private static List<BedSpace.Box> rotate90(List<BedSpace.Box> boxes, int turns) {
        if ((turns & 3) == 0) return boxes;
        var out = new ArrayList<BedSpace.Box>(boxes.size());
        for (var b : boxes) {
            double x0 = b.x0(), z0 = b.z0(), x1 = b.x1(), z1 = b.z1();
            for (int t = 0; t < (turns & 3); t++) {
                double nx0 = -z1, nz0 = x0, nx1 = -z0, nz1 = x1;
                x0 = nx0; z0 = nz0; x1 = nx1; z1 = nz1;
            }
            out.add(new BedSpace.Box(x0, b.y0(), z0, x1, b.y1(), z1));
        }
        return out;
    }

    private static List<BedSpace.Box> loadBed(String mesh) {
        var reader = new InputStreamReader(BedSpaceEquivalenceTest.class.getResourceAsStream(
                "/assets/mcyukkuri/yukkuri_presentation/care_collision.json"));
        var rawBoxes = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject(mesh).getAsJsonArray("boxes");
        var shell = new ArrayList<BedSpace.Box>();
        for (var raw : rawBoxes) {
            var b = raw.getAsJsonArray();
            shell.add(new BedSpace.Box(b.get(0).getAsDouble() / 16, 0, b.get(1).getAsDouble() / 16,
                    b.get(2).getAsDouble() / 16, b.get(4).getAsDouble() / 16, b.get(3).getAsDouble() / 16));
        }
        double floor = shell.stream().filter(b -> b.x0() <= 0 && b.x1() >= 0 && b.z0() <= 0 && b.z1() >= 0)
                .mapToDouble(BedSpace.Box::y1).max().orElseThrow();
        return shell.stream().map(b -> new BedSpace.Box(b.x0(), -floor, b.z0(), b.x1(), b.y1() - floor, b.z1())).toList();
    }

    private static void assertSame(List<BedSpace.Box> boxes, double x, double z, double w, double h,
            double reach, double brim, double top, boolean yielding, String label) {
        boolean expected = oldFits(boxes, x, z, w, h, reach, brim, top, yielding);
        assertEquals(expected, BedSpace.fits(boxes, x, z, w, h, reach, brim, top, yielding), "list " + label);
        assertEquals(expected, BedSpace.fits(pack(boxes), boxes.size(), x, z, w, h, reach, brim, top, yielding), "flat " + label);
    }

    @Test void realBedsMatchAcrossBodySizesOffsetsAndAllRotations() {
        double[][] bodies = {
            {0.12, 0.12, 0.1031, 0.12, 0.18}, // newborn
            {0.28, 0.25, 0.24,   0.23, 0.36}, // baby
            {0.46, 0.38, 0.40,   0.35, 0.56}, // juvenile
            {0.64, 0.50, 0.549,  0.44, 0.78}, // young
            {0.704, 0.56, 0.605, 0.50, 0.90}, // adult bare/medium
            {0.80, 0.60, 0.715,  0.52, 1.33}, // tall hatted adult
            {0.92, 0.72, 0.85,   0.60, 1.40}, // wide/oversized adult
        };
        int checked = 0;
        for (String mesh : new String[]{"pet_nest_0", "large_yukkuri_nest"}) {
            var base = loadBed(mesh);
            for (int rot = 0; rot < 4; rot++) {
                var bed = rotate90(base, rot);
                for (double[] body : bodies) {
                    for (double ox : new double[]{-0.25, -0.10, 0.0, 0.10, 0.25}) {
                        for (double oz : new double[]{-0.25, 0.0, 0.25}) {
                            for (boolean yielding : new boolean[]{false, true}) {
                                assertSame(bed, ox, oz, body[0], body[1], body[2], body[3], body[4], yielding,
                                        mesh + " rot=" + (rot * 90) + " w=" + body[0] + " at=" + ox + "," + oz + " y=" + yielding);
                                checked++;
                            }
                        }
                    }
                }
            }
        }
        assertTrue(checked > 500);
    }

    @Test void randomizedSplitFloorsSlitsWallsAndOverhangsMatchOldExactly() {
        var rng = new Random(20261228L);
        for (int trial = 0; trial < 2000; trial++) {
            int count = rng.nextInt(14);
            var boxes = new ArrayList<BedSpace.Box>(count);
            for (int i = 0; i < count; i++) {
                int kind = rng.nextInt(4);
                double cx = (rng.nextDouble() - 0.5) * 2.0;
                double cz = (rng.nextDouble() - 0.5) * 2.0;
                double hx = 0.05 + rng.nextDouble() * 0.7;
                double hz = 0.05 + rng.nextDouble() * 0.7;
                double y0, y1;
                if (kind <= 1) {
                    y0 = -1.0;
                    y1 = (rng.nextInt(5) == 0 ? (rng.nextDouble() - 0.5) * 0.06 : 0.0);
                } else if (kind == 2) {
                    y0 = rng.nextDouble() * 0.4;
                    y1 = y0 + 0.2 + rng.nextDouble() * 1.2;
                } else {
                    y0 = 0.5 + rng.nextDouble() * 0.8;
                    y1 = y0 + 0.2 + rng.nextDouble() * 0.6;
                }
                boxes.add(new BedSpace.Box(cx - hx, y0, cz - hz, cx + hx, y1, cz + hz));
            }
            var rotated = rotate90(boxes, trial & 3);
            double x = (rng.nextDouble() - 0.5) * 0.6;
            double z = (rng.nextDouble() - 0.5) * 0.6;
            double w = 0.12 + rng.nextDouble() * 0.85;
            double h = 0.12 + rng.nextDouble() * 0.7;
            double reach = w * 0.5 + rng.nextDouble() * 0.35;
            double brim = h * (0.6 + rng.nextDouble() * 0.6);
            double top = Math.max(h, brim) + rng.nextDouble() * 0.6;
            assertSame(rotated, x, z, w, h, reach, brim, top, rng.nextBoolean(), "trial=" + trial);
        }
    }

    @Test void emptyAndZeroBoxEdgeCasesMatchOld() {
        assertSame(List.of(), 0, 0, 0.8, 0.6, 0.7, 0.5, 1.0, false, "empty");
        var floor = List.of(new BedSpace.Box(-1, -1, -1, 1, 0, 1));
        assertSame(floor, 0, 0, 0.8, 0.6, 0.7, 0.5, 1.0, true, "single-floor");
        assertSame(List.of(
                new BedSpace.Box(-1, -1, -1, -0.1, 0, 1),
                new BedSpace.Box(0.1, -1, -1, 1, 0, 1),
                new BedSpace.Box(-0.1, -1, -1, 0.1, 0, -0.1),
                new BedSpace.Box(-0.1, -1, 0.1, 0.1, 0, 1),
                new BedSpace.Box(-0.1, -1, -0.1, 0.1, 0, 0.1)),
                0, 0, 0.8, 0.6, 0.7, 0.5, 1.0, true, "multi-split-hole-plug");
    }
}
