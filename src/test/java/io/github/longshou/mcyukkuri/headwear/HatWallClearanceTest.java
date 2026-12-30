package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.motor.geom.BodyFootprint;
import io.github.longshou.mcyukkuri.motor.geom.FloorSearch;
import io.github.longshou.mcyukkuri.motor.geom.GridPath;
import io.github.longshou.mcyukkuri.motor.geom.HeightGrid;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Reproduces the newborn wall geometry from life_woodland seed 1553958081: hat at (25.098, 69.0, -63.870), solid block at (24, 69, -64). */
class HatWallClearanceTest {
    private static final double HAT_X = 25.09836249679507, HAT_Y = 69.0, HAT_Z = -63.86979090845614;
    private static final double YAW_RAD = Math.toRadians(180 - (-246.1991));
    private static final double COS_YAW = Math.cos(YAW_RAD), SIN_YAW = Math.sin(YAW_RAD);
    private static final double UNIT = 1.0 / 16.0;
    private static final double BABY_W = 0.09848, BABY_H = 0.07386;

    private static Vec toWorld(double lx, double ly, double lz) {
        double x = lx * UNIT, y = ly * UNIT, z = lz * UNIT;
        return new Vec(HAT_X + x * COS_YAW + z * SIN_YAW, HAT_Y + y, HAT_Z + z * COS_YAW - x * SIN_YAW);
    }

    private static Vec toLocal(double wx, double wy, double wz) {
        double ox = wx - HAT_X, oy = wy - HAT_Y, oz = wz - HAT_Z;
        return new Vec((ox * COS_YAW - oz * SIN_YAW) / UNIT, oy / UNIT, (ox * SIN_YAW + oz * COS_YAW) / UNIT);
    }

    private static boolean hitsWall24(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return maxX > 24.0 && minX < 25.0 && maxY > 69.0 && minY < 70.0 && maxZ > -64.0 && minZ < -63.0;
    }

    private static boolean clearBabyAt(double lx, double ly, double lz) {
        var w = toWorld(lx, ly, lz);
        double hw = BABY_W * 0.5 - 0.001;
        return !hitsWall24(w.x() - hw, w.y() + 0.001, w.z() - hw, w.x() + hw, w.y() + BABY_H - 0.001, w.z() + hw);
    }

    @Test void landHatBrimWidthOverlapsAdjacentWallBlock() {
        var profile = HullProfile.of(HullProfile.CURRENT);
        double width = Math.max(profile.brim()[0], profile.brim()[1]) * UNIT;
        assertTrue(width > 0.5, "turned land hat brim width=" + width);
        assertTrue(hitsWall24(HAT_X - width, HAT_Y + 0.01, HAT_Z - width, HAT_X + width, HAT_Y + 0.3, HAT_Z + width));
    }

    @Test void wallAwareWalkGridNeverRoutesBabyIntoWallBlock() {
        var profile = HullProfile.of(HullProfile.CURRENT);
        float[] brim = profile.brim();
        double cell = 0.25;
        int nx = (int) Math.ceil(2 * brim[0] / cell), nz = (int) Math.ceil(2 * brim[1] / cell);
        double x0 = -nx * cell / 2, z0 = -nz * cell / 2;
        var grid = HeightGrid.lazy(x0, z0, x0 + (nx - 0.5) * cell, z0 + (nz - 0.5) * cell, cell, (x, z) -> {
            double y = profile.footprint(x, z, BABY_W * 0.5 / UNIT);
            if (!Double.isFinite(y)) return Double.NaN;
            return clearBabyAt(x, y, z) ? y : Double.NaN;
        });
        var start = toLocal(25.27, 69.11, -63.76);
        var blockedGoal = toLocal(24.78, 69.20, -63.63);
        assertFalse(clearBabyAt(blockedGoal.x(), blockedGoal.y(), blockedGoal.z()));
        var clearGoal = toLocal(25.28, 69.20, -63.41);
        int[] a = grid.nearest(start.x(), start.z()), b = grid.nearest(clearGoal.x(), clearGoal.z());
        assertNotNull(a);
        assertNotNull(b);
        var path = GridPath.find(grid, grid.centreX(a[0]), grid.centreZ(a[1]), grid.centreX(b[0]), grid.centreZ(b[1]), 1.0, 1);
        assertFalse(path.isEmpty());
        for (var pt : path) {
            double y = profile.footprint(pt[0], pt[1], BABY_W * 0.5 / UNIT);
            assertTrue(clearBabyAt(pt[0], y, pt[1]), "waypoint inside wall: " + toWorld(pt[0], y, pt[1]));
        }
    }

    @Test void blockedRiderFindsNearestClearSpotOnHatAndExitsStepByStep() {
        var profile = HullProfile.of(HullProfile.CURRENT);
        var trapped = toLocal(24.83, 69.11, -63.86);
        assertFalse(clearBabyAt(trapped.x(), trapped.y(), trapped.z()));
        var body = BodyFootprint.of("marisa", BABY_W / UNIT, BABY_H / UNIT, 0);
        double reach = 2 * Math.hypot(profile.brim()[0], profile.brim()[1]);
        var targets = FloorSearch.spots((x, z, fp) -> {
            double y = profile.support(x, z, fp);
            return Double.isFinite(y) && clearBabyAt(x, y, z) ? y : Double.NaN;
        }, profile.floor(), 0.02 / UNIT, body, List.of(), trapped, reach, false, 0.02, 1);
        assertFalse(targets.isEmpty());
        var target = targets.getFirst();
        assertTrue(clearBabyAt(target.x(), target.y(), target.z()));
        double dist = Math.hypot(target.x() - trapped.x(), target.z() - trapped.z());
        assertTrue(dist > 0.5 && dist < 8.0, "expected short escape distance in hat units, got " + dist);
    }
}
