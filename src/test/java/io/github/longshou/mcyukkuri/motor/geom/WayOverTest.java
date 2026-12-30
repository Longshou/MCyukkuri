package io.github.longshou.mcyukkuri.motor.geom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.motor.geom.WayOver.Cell;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class WayOverTest {
    /** A body that hops one block, drops one, and either has no charged jump or one of {@code rise} by 2.2. */
    private static WayOver.Mover mover(double rise) { return new WayOver.Mover(true, 1, rise, 2.2); }

    /** Feet cells are at y=1 on the pit floor (x and z within {@code half} of 0) and {@code depth} higher outside it. */
    private static final class Pit implements WayOver.Ground {
        final Set<Cell> solid = new HashSet<>();
        final Predicate<Cell> soft;

        Pit(int half, int depth, Predicate<Cell> soft) {
            this.soft = soft;
            for (int x = -16; x <= 16; x++)
                for (int z = -16; z <= 16; z++) {
                    int top = Math.abs(x) <= half && Math.abs(z) <= half ? 0 : depth;
                    for (int y = -3; y <= top; y++) solid.add(new Cell(x, y, z));
                }
        }

        @Override public boolean open(Cell c) { return !solid.contains(c); }
        @Override public boolean stands(Cell c) { return open(c) && !open(c.down()); }
        @Override public boolean takes(Cell c) { return !open(c) && soft.test(c); }
        @Override public boolean holds(Cell c) { return stands(c); }

        /** One block lifted and set, as the action does it; answers where the body is left standing. */
        Cell lay(WayOver.Step step) {
            assertTrue(takes(step.source()), "source " + step.source());
            assertTrue(holds(step.cell()), "cell " + step.cell());
            assertFalse(step.cell().equals(step.stand()), "buries the body");
            solid.remove(step.source());
            solid.add(step.cell());
            return step.stand();
        }
    }

    private static final Cell START = new Cell(0, 1, 0);

    private static Cell outside(int depth) { return new Cell(8, depth + 1, 0); }

    private static boolean walksTo(Pit pit, Cell from, Cell goal) {
        return WayOver.walk(pit, mover(0), from).containsKey(goal);
    }

    @Test
    void aTallBankWithAnIntermediateLedgeOffersAFirstStageUpward() {
        // Pit floor at y=1, sheer rim at y=7 (dy=6), intermediate terrace at y=3 (solid through y=2) reachable by a charged jump (rise=2.4)
        // or a 1-block earth stair even though the 3D distance to the rim shrinks by less than 2 blocks.
        var pit = new Pit(2, 6, c -> true);
        for (int x = 3; x <= 4; x++)
            for (int y = 3; y <= 6; y++) pit.solid.remove(new Cell(x, y, 0));
        var rim = new Cell(6, 7, 0);
        assertFalse(walksTo(pit, START, rim));
        var leaps = WayOver.leaps(pit, mover(2.4), START, rim);
        assertFalse(leaps.isEmpty(), "expected a first-stage leap onto the y=3 terrace toward the y=7 rim");
        assertEquals(3, leaps.getFirst().to().y());
        var stair = WayOver.stair(pit, mover(0), START, rim, false);
        assertTrue(stair.isPresent(), "expected a first-stage earth stair toward the y=3 terrace");
        assertEquals(1, stair.get().blocks());
        // With no terrace (only the flat pit floor at y=1), no flat jump is offered as upward gain.
        var flat = new Pit(2, 6, c -> true);
        assertTrue(WayOver.leaps(flat, mover(2.4), START, rim).isEmpty());
    }

    @Test
    void walkingGroundOffersNothing() {
        var step = new Pit(2, 1, c -> true);
        assertTrue(walksTo(step, START, outside(1)));
        assertTrue(WayOver.leaps(step, mover(2.4), START, outside(1)).isEmpty());
        assertTrue(WayOver.stair(step, mover(0), START, outside(1), false).isEmpty());
    }

    @Test
    void aBodyOnTheEdgeOfAStepIsNotShutIn() {
        var pit = new Pit(2, 2, c -> true);
        pit.solid.add(new Cell(2, 1, 0));
        // Its middle is over the pit floor two cells down, its side rests on the step.
        var edge = new Cell(1, 2, 0);
        assertTrue(walksTo(pit, edge, outside(2)));
        assertTrue(WayOver.leaps(pit, mover(2.4), edge, outside(2)).isEmpty());
    }

    @Test
    void chargedJumpClearsATwoBlockRimOnlyWithTheRiseForIt() {
        var pit = new Pit(2, 2, c -> true);
        assertFalse(walksTo(pit, START, outside(2)));
        var leaps = WayOver.leaps(pit, mover(2.4), START, outside(2));
        assertFalse(leaps.isEmpty());
        var first = leaps.getFirst();
        assertEquals(1, first.from().y());
        assertEquals(3, first.to().y());
        assertTrue(Math.hypot(first.to().x() - first.from().x(), first.to().z() - first.from().z()) <= 2.2);
        for (var leap : leaps)
            assertTrue(Math.hypot(leap.to().x() - leap.from().x(), leap.to().z() - leap.from().z()) >= 1.5, "beside the face " + leap);
        assertTrue(WayOver.leaps(pit, mover(1.6), START, outside(2)).isEmpty());
    }

    @Test
    void chargedJumpCrossesAGap() {
        var gap = new Pit(0, 0, c -> true);
        for (int z = -16; z <= 16; z++)
            for (int y = -3; y <= 0; y++) gap.solid.remove(new Cell(3, y, z));
        var leaps = WayOver.leaps(gap, mover(2.4), START, new Cell(8, 1, 0));
        assertFalse(leaps.isEmpty());
        assertTrue(leaps.getFirst().to().x() > 3);
    }

    @Test
    void oneStepOfEarthOpensATwoBlockPitAndMovesExactlyOneBlock() {
        var pit = new Pit(2, 2, c -> true);
        int earth = pit.solid.size();
        var step = WayOver.stair(pit, mover(0), START, outside(2), false).orElseThrow();
        assertEquals(1, step.blocks());
        assertEquals(step.stand().y(), step.cell().y());
        var at = pit.lay(step);
        assertEquals(earth, pit.solid.size());
        assertTrue(walksTo(pit, at, outside(2)));
        assertTrue(WayOver.stair(pit, mover(0), at, outside(2), false).isEmpty());
    }

    @Test
    void deeperPitsAreStairedBlockByBlockFromTheGroundAsItLies() {
        for (int depth = 3; depth <= 4; depth++) {
            var pit = new Pit(3, depth, c -> true);
            int earth = pit.solid.size(), laid = 0;
            var at = START;
            for (var step = WayOver.stair(pit, mover(0), at, outside(depth), false); step.isPresent() && laid < 12;
                    step = WayOver.stair(pit, mover(0), at, outside(depth), false)) {
                at = pit.lay(step.get());
                laid++;
            }
            assertEquals(depth * (depth - 1) / 2, laid, "depth " + depth);
            assertEquals(earth, pit.solid.size());
            assertTrue(walksTo(pit, at, outside(depth)), "depth " + depth);
        }
    }

    @Test
    void stoneRimTakesItsEarthFromTheFloor() {
        var pit = new Pit(2, 2, c -> c.y() == 0 && Math.abs(c.x()) <= 2 && Math.abs(c.z()) <= 2);
        var step = WayOver.stair(pit, mover(0), START, outside(2), false).orElseThrow();
        assertEquals(0, step.source().y());
        assertFalse(step.source().equals(step.cell().down()), "undermines the step");
        assertFalse(step.source().equals(step.stand().down()), "digs out its own footing");
        assertTrue(walksTo(pit, pit.lay(step), outside(2)));
    }

    @Test
    void aStairSheCouldNotFinishIsNotBegun() {
        // Soft floor inside stone walls: a second layer would have to be laid from a step, with no earth in reach up there.
        var pit = new Pit(3, 3, c -> c.y() == 0 && Math.abs(c.x()) <= 3 && Math.abs(c.z()) <= 3);
        assertTrue(WayOver.stair(pit, mover(0), START, outside(3), false).isEmpty());
    }

    @Test
    void noStepWithoutEarthOrWithoutRoomForIt() {
        assertTrue(WayOver.stair(new Pit(2, 2, c -> false), mover(0), START, outside(2), false).isEmpty());
        assertTrue(WayOver.stair(new Pit(0, 2, c -> true), mover(0), START, outside(2), false).isEmpty());
        assertTrue(WayOver.stair(new Pit(2, 5, c -> true), mover(0), START, outside(5), false).isEmpty());
    }

    @Test
    void aMouthfulAlreadyCarriedNeedsNoSource() {
        var pit = new Pit(2, 2, c -> false);
        var step = WayOver.stair(pit, mover(0), START, outside(2), true).orElseThrow();
        assertEquals(1, step.blocks());
    }

    @Test
    void stairSkipsBlockedStandAndPicksAnotherSide() {
        var pit = new Pit(2, 2, c -> true);
        var blocked = WayOver.stair(pit, mover(0), START, outside(2), false).orElseThrow().stand();
        var alt = WayOver.stair(pit, mover(0), START, outside(2), false, c -> !c.equals(blocked)).orElseThrow();
        assertFalse(alt.stand().equals(blocked));
        assertTrue(pit.takes(alt.source()) && pit.holds(alt.cell()));
    }
}
