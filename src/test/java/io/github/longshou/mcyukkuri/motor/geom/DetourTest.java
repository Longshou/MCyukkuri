package io.github.longshou.mcyukkuri.motor.geom;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Steering round footprints on the shorter side, clearance, hysteresis, neighbours, and moving a target out of a footprint. */
class DetourTest {
    /** An adult's foot radius (0.75 wide) and a land hat's brim at size 1 (7.21 x 10.13 hat units of 1/16 block). */
    private static final double FOOT = .395, A = .45, B = .63, STEP = .1;

    private static Detour.Box hat(double x, double z, double yawRad) {
        return new Detour.Box(1, x, z, A, B, Math.cos(yawRad), -Math.sin(yawRad));
    }

    /** Walks from (fx, fz) toward the target a fixed step a tick, re-steering each tick; returns {ticks, side changes, closest gap,
     *  most the way left ever grew in a tick}. */
    private static double[] walk(double fx, double fz, double tx, double tz, List<Detour.Box> boxes) {
        double x = fx, z = fz, closest = Double.POSITIVE_INFINITY, way = Double.POSITIVE_INFINITY, grew = 0;
        long id = 0;
        int side = 0, changes = 0;
        for (int tick = 1; tick <= 400; tick++) {
            var turn = Detour.steer(x, z, tx, tz, FOOT, boxes, id, side);
            if (Double.isFinite(way)) grew = Math.max(grew, turn.way() - way);
            way = turn.way();
            if (turn.side() != 0) {
                if (side != 0 && (turn.id() == id && turn.side() != side)) changes++;
                id = turn.id();
                side = turn.side();
            }
            double dx = turn.x() - x, dz = turn.z() - z, d = Math.hypot(dx, dz), step = Math.min(STEP, d);
            if (d > 1e-9) { x += dx / d * step; z += dz / d * step; }
            for (var b : boxes) closest = Math.min(closest, b.gap(x, z));
            if (Math.hypot(tx - x, tz - z) < 1e-6) return new double[]{tick, changes, closest, grew};
        }
        return new double[]{Double.NaN, changes, closest, grew};
    }

    @Test void nothingInTheWayHeadsStraight() {
        var turn = Detour.steer(0, 0, 3, 0, FOOT, List.of(hat(1.5, 3, 0)), 0, 0);
        assertEquals(0, turn.side());
        assertEquals(3, turn.x(), 1e-12);
        assertEquals(0, turn.z(), 1e-12);
    }

    @Test void aHatAcrossTheLineIsPassedByACornerOnTheShorterSide() {
        // the hat sits a little to +z of the line: going round its -z side is shorter
        var turn = Detour.steer(-2, 0, 2, 0, FOOT, List.of(hat(0, .2, 0)), 0, 0);
        assertTrue(turn.side() != 0);
        assertTrue(turn.z() < 0, "turns to the -z side");
        assertEquals(-(B - .2 + FOOT + Detour.PAST), turn.z(), 1e-9);
        assertEquals(-(A + FOOT + Detour.PAST), turn.x(), 1e-9);
    }

    @Test void aWalkRoundTheHatKeepsTheFootClearAndArrives() {
        // the father reaching a stand behind a turned hat (yaw 113 degrees, as in the 470bc06e take_hat walk)
        var boxes = List.of(hat(0, 0, Math.toRadians(113.4)));
        var result = walk(1.5, .5, -1.4, -.3, boxes);
        assertTrue(Double.isFinite(result[0]), "arrives");
        assertTrue(result[2] >= FOOT - 2e-3, "foot never over the brim: " + result[2]);
        assertTrue(result[0] < 60, "no wandering: " + result[0]);
        // the way left (a walk's metric while it steers round) never grows from one tick to the next
        assertTrue(result[3] <= 1e-6, "the way round never grows: " + result[3]);
    }

    @Test void aTargetRightBehindTheMiddleCommitsToOneSide() {
        var result = walk(-2, 0, 2, 0, List.of(Detour.Box.aligned(7, -.3, -.3, .3, .3)));
        assertTrue(Double.isFinite(result[0]));
        assertEquals(0, result[1], "never swaps sides");
    }

    @Test void theSideTakenIsKeptUntilTheOtherIsClearlyShorter() {
        var box = List.of(Detour.Box.aligned(7, -.3, -.3, .3, .3));
        // a little shorter by -z; having taken +z (side 1) it keeps it
        var fresh = Detour.steer(-2, -.05, 2, -.05, FOOT, box, 0, 0);
        var kept = Detour.steer(-2, -.05, 2, -.05, FOOT, box, 7, 1);
        assertEquals(-1, fresh.side());
        assertEquals(1, kept.side());
        assertTrue(kept.z() > 0);
        // much shorter by -z: it changes
        assertEquals(-1, Detour.steer(-2, -.5, 2, -.5, FOOT, box, 7, 1).side());
    }

    @Test void aTargetBesideAFootprintIsReachedWithLessClearance() {
        // a stand 0.2 from a body's box, approached from its far side
        var body = List.of(Detour.Box.aligned(3, -.3, -.3, .3, .3));
        var result = walk(-2, 0, .5, 0, body);
        assertTrue(Double.isFinite(result[0]), "arrives");
        assertTrue(result[2] >= .2 - 2e-3, "never closer than the stand itself: " + result[2]);
    }

    @Test void aBodyAlreadyInsideAFootprintIsLeftToCollision() {
        var turn = Detour.steer(0, 0, 3, 0, FOOT, List.of(Detour.Box.aligned(3, -.3, -.3, .3, .3)), 0, 0);
        assertEquals(0, turn.side());
    }

    @Test void aCornerInsideANeighbourIsClosed() {
        // a body standing at the hat's near -z corner: the way round goes by +z even though -z is a little shorter
        var boxes = List.of(hat(0, .05, 0), Detour.Box.aligned(9, -1.2, -1.4, -.6, -.8));
        assertEquals(-1, Detour.steer(-2, 0, 2, 0, FOOT, boxes.subList(0, 1), 0, 0).side());
        var turn = Detour.steer(-2, 0, 2, 0, FOOT, boxes, 0, 0);
        assertEquals(1, turn.id());
        assertTrue(turn.z() > 0, "takes the open side");
        assertTrue(Double.isFinite(walk(-2, 0, 2, 0, boxes)[0]));
    }

    @Test void aPassageAsWideAsTheBodyIsNotClosedByTheCornerBeyondIt() {
        // the carrion eater at a corpse with a mourner beside it: 0.865 between the two, 0.84 needed, its stand in the passage
        var corpse = Detour.Box.aligned(1, -167.9, 500.1, -167.1, 500.9);
        var mourner = Detour.Box.aligned(2, -166.235, 499.99, -165.435, 500.79);
        var turn = Detour.steer(-165.37, 501.45, -166.669, 500.844, .42, List.of(corpse, mourner), 0, 0);
        assertEquals(2, turn.id());
        assertTrue(turn.x() < -166.6 && turn.z() > 501.2, "goes in between the two, not back round the mourner: " + turn);
    }

    @Test void aPassageNoWiderThanItsStandIsEnteredFromAfar() {
        // the starving eater, its stand between the corpse and the mourner (0.838 apart, 0.84 with a full foot on both sides): it came as far
        // as the mourner's north side, turned back for the way round the east, was sent again, and danced there for 400 ticks
        var boxes = List.of(Detour.Box.aligned(1, -147.9002, 480.3264, -147.1002, 481.1264), Detour.Box.aligned(2, -146.2618, 480.6252, -145.4618, 481.4252));
        double x = -145.2, z = 479.96;
        long id = 0;
        int side = 0;
        for (int tick = 0; tick < 100 && Math.hypot(x + 146.6687, z - 480.382) > .03; tick++) {
            var turn = Detour.steer(x, z, -146.6687, 480.382, .42, boxes, id, side);
            assertTrue(!turn.shut() && turn.x() < -146.6, "goes in between the two, never back: " + turn);
            id = turn.id(); side = turn.side();
            double far = Math.hypot(turn.x() - x, turn.z() - z), step = Math.min(.03, far);
            x += (turn.x() - x) / far * step;
            z += (turn.z() - z) / far * step;
        }
        assertEquals(480.382, z, .03);
    }

    @Test void bodiesOverlappingBothNearCornersLeaveNoWayRoundInSight() {
        // two bodies pressed against the hat's near corners (their boxes overlap the brim): neither corner is open
        var boxes = List.of(hat(0, 0, 0), Detour.Box.aligned(6, -1.2, .55, -.35, 1.4), Detour.Box.aligned(7, -1.2, -1.4, -.35, -.55));
        var turn = Detour.steer(-2, 0, 2, 0, FOOT, boxes, 0, 0);
        assertTrue(turn.shut(), "no way round in sight: a planned route has to find one");
        assertEquals(1, turn.id());
        // with one of them gone the open side is taken
        var pair = boxes.subList(0, 2);
        var round = Detour.steer(-2, 0, 2, 0, FOOT, pair, 0, 0);
        assertTrue(!round.shut() && round.z() < 0, "goes round the side the neighbour leaves open");
        assertTrue(Double.isFinite(walk(-2, 0, 2, 0, pair)[0]));
    }

    @Test void aNeighbourBehindTheSecondCornerClosesThatSide() {
        // a mother in a den's passage and a sister behind her on the one side: the young that wants past turned back at the first corner
        // and came again, circling in the doorway. The long way round is still open here, so it is taken at once and kept.
        var mother = Detour.Box.aligned(7, -.4, -.4, .4, .4);
        var sister = Detour.Box.aligned(8, .4, -.84, .72, -.52);
        double foot = .18, x = .45, z = .95;
        long id = 0;
        int side = 0, changes = 0;
        for (int tick = 0; tick < 200 && Math.hypot(x, z + 1) > .03; tick++) {
            var turn = Detour.steer(x, z, 0, -1, foot, List.of(mother, sister), id, side);
            assertTrue(!turn.shut());
            if (turn.side() != 0) {
                if (side != 0 && turn.side() != side) changes++;
                id = turn.id();
                side = turn.side();
            }
            double dx = turn.x() - x, dz = turn.z() - z, d = Math.hypot(dx, dz), step = Math.min(.03, d);
            x += dx / d * step;
            z += dz / d * step;
        }
        assertEquals(0, changes, "never turns back");
        assertTrue(Math.hypot(x, z + 1) <= .03, "arrives");
        // with a sister behind her on both sides there is no way round, seen before the first corner is reached
        assertTrue(Detour.steer(.45, .95, 0, -1, foot, List.of(mother, sister, Detour.Box.aligned(9, -.72, -.84, -.4, -.52)), 0, 0).shut());
    }

    @Test void aTargetUnderTheBrimMovesToTheNearestClearPoint() {
        var exits = Detour.outside(.2, .1, FOOT, List.of(hat(0, 0, 0)));
        var p = exits.get(0);
        // nearest exit is across the short (x) half extent
        assertEquals(A + FOOT + Detour.PAST, p[0], 1e-9);
        assertEquals(.1, p[1], 1e-9);
        assertTrue(hat(0, 0, 0).gap(p[0], p[1]) >= FOOT);
        for (int i = 1; i < exits.size(); i++)
            assertTrue(Math.hypot(exits.get(i)[0] - .2, exits.get(i)[1] - .1) >= Math.hypot(p[0] - .2, p[1] - .1));
    }

    @Test void aClearTargetStaysAndAnEnclosedOneHasNoExit() {
        var free = Detour.outside(3, 0, FOOT, List.of(hat(0, 0, 0)));
        assertEquals(1, free.size());
        assertEquals(3, free.get(0)[0], 1e-12);
        // hats on all four sides of the target: every exit lands under another brim
        var ring = List.of(hat(0, 0, 0), hat(1.3, 0, 0), hat(-1.3, 0, 0), new Detour.Box(2, 0, 1.6, A, B, 1, 0),
                new Detour.Box(3, 0, -1.6, A, B, 1, 0));
        assertTrue(Detour.outside(0, 0, FOOT, ring).isEmpty());
    }

    @Test void aTurnedFootprintMeasuresAlongItsOwnAxes() {
        var turned = hat(0, 0, Math.PI / 2);
        // its long half extent (b) now lies along world x
        assertEquals(0, turned.gap(B, 0), 1e-9);
        assertEquals(0, turned.gap(0, A), 1e-9);
        assertTrue(turned.gap(A + .01, B) > 0);
    }

    /** Somebody stands by the corner of remains, a little inside the clearance a walker keeps from them: the way to it ends at its side. */
    @Test void aTargetByTheEdgeOfRemainsIsStoodAtByThatEdgeAlsoFromAcross() {
        var kept = List.of(Detour.Box.aligned(7, -.375, -.375, .375, .375).grown(FOOT));
        for (var from : new double[][]{{-3, -3}, {-3, .6}, {.6, -3}, {3, 3}}) {
            var stand = Detour.outside(.6, .55, 0, kept, from[0], from[1]).get(0);
            assertTrue(Math.hypot(stand[0] - .6, stand[1] - .55) < .375 + FOOT, "beside it, not across the remains");
        }
    }

    /** Remains: a 0.75-square box kept clear by a 0.75 body's foot radius; the body comes from +x. */
    @Test void aTargetInTheMiddleOfRemainsIsStoodAtOnTheSideTheBodyComesFromJustOutsideContact() {
        var remains = Detour.Box.aligned(7, -.375, -.375, .375, .375);
        var kept = List.of(remains.grown(FOOT));
        var from = Detour.outside(0, 0, 0, kept, 3, .2);
        assertEquals(.375 + FOOT + Detour.PAST, from.get(0)[0], 1e-9);
        assertEquals(0, from.get(0)[1], 1e-9);
        // the other side when it comes from there; never the middle
        assertEquals(-(.375 + FOOT + Detour.PAST), Detour.outside(0, 0, 0, kept, -2, -.1).get(0)[0], 1e-9);
        for (var p : from) assertTrue(remains.gap(p[0], p[1]) >= FOOT);
        // that stand is inside the contact range a mouth reaches (sqrt(1.6 + w*w) for a carrion bite, half sum + .18 for a predator)
        double reach = Math.hypot(from.get(0)[0], from.get(0)[1]);
        assertTrue(reach < Math.sqrt(1.6 + .75 * .75) && reach < (.75 + .75) / 2 + .18);
    }
}
