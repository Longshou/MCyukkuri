package io.github.longshou.mcyukkuri.motor.geom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.motor.geom.WayOver.Cell;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CellEscapeTest {
    @Test
    void floodsHollowTunnelCellsWithRealFloorHeightAndStopsAtOpenMouths() {
        var tunnel = Set.of(new Cell(0, 69, -1), new Cell(0, 69, 0), new Cell(0, 69, 1));
        var flooded = CellEscape.flood(
                new Cell(0, 69, 0), 69.1875, 16, 3,
                tunnel::contains,
                c -> 69.1875,
                (from, fromY, to, toY) -> Math.abs(toY - fromY) <= 0.5 && from.x() == to.x());
        assertEquals(tunnel, flooded.keySet());
        for (double y : flooded.values()) assertEquals(69.1875, y, 1e-9);
        assertFalse(flooded.containsKey(new Cell(0, 69, -2)));
        assertFalse(flooded.containsKey(new Cell(0, 69, 2)));
        assertFalse(flooded.containsKey(new Cell(1, 69, 0)));
    }

    @Test
    void singleCellNestReturnsStartCellOnly() {
        var start = new Cell(5, 64, 5);
        var flooded = CellEscape.flood(start, 64.0, 16, 3, start::equals, c -> 64.0, (a, ay, b, by) -> true);
        assertEquals(Set.of(start), flooded.keySet());
        assertEquals(64.0, flooded.get(start), 1e-9);
    }

    @Test
    void respectsCellAndRadiusCapsAndBlocksHighSteps() {
        var start = new Cell(0, 10, 0);
        var flooded = CellEscape.flood(start, 10.0, 5, 2, c -> true, c -> 10.0, (a, ay, b, by) -> true);
        assertEquals(5, flooded.size());
        for (var cell : flooded.keySet()) {
            assertTrue(Math.abs(cell.x()) <= 2 && Math.abs(cell.z()) <= 2 && Math.abs(cell.y() - 10) <= 1);
        }
        var blockedWall = CellEscape.flood(start, 10.0, 16, 3,
                c -> true, c -> c.equals(start) ? 10.0 : 12.0,
                (from, fromY, to, toY) -> toY - fromY <= 0.6);
        assertEquals(Set.of(start), blockedWall.keySet());
    }

    @Test
    void passesParentFloorHeightSoSteppedSlopesStayReachable() {
        var top = new Cell(0, 70, 0);
        var mid = new Cell(0, 70, 1);
        var low = new Cell(0, 69, 2);
        var slope = Set.of(top, mid, low);
        var flooded = CellEscape.flood(
                top, 70.0, 16, 3,
                slope::contains,
                (cell, curY) -> {
                    double surface = cell.equals(top) ? 70.0 : cell.equals(mid) ? 69.75 : 69.25;
                    return Math.abs(surface - curY) <= 0.5 ? surface : Double.NaN;
                },
                (from, fromY, to, toY) -> fromY - toY <= 1.0 && toY - fromY <= 0.6);
        assertEquals(slope, flooded.keySet());
        assertEquals(69.25, flooded.get(low), 1e-9);
    }
}
