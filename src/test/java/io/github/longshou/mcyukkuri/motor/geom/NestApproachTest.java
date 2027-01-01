package io.github.longshou.mcyukkuri.motor.geom;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The narrow sleeper exemption (only a same-nest sleeper, inside the bed, on the final approach to the walker's own spot), and the way
 *  through a nest: over the lip, inside the rim, round the sleepers. */
class NestApproachTest {
    /** A large pet nest's level floor (2x2, half 14.6/16, corner 5.5/16 + 2.5/16 press). */
    private static final FloorShape BED = new FloorShape.RoundedRect(14.6 / 16, 5.5 / 16 + 2.5 / 16);

    @Test void ownSpotApproachInsideTheBedIgnoresASleepingNestMate() {
        assertTrue(NestApproach.passesSleepingMate(true, true, BED, .6, .5, 0));
        assertTrue(NestApproach.passesSleepingMate(true, true, BED, 1.0, 0, NestApproach.SPOT_REACH));
    }

    @Test void anotherWalkByANestMemberKeepsTheSleeperSolid() {
        assertFalse(NestApproach.passesSleepingMate(true, true, BED, .6, .5, NestApproach.SPOT_REACH + .01));
        assertFalse(NestApproach.passesSleepingMate(false, true, BED, .6, .5, 0));
        assertFalse(NestApproach.passesSleepingMate(true, false, BED, .6, .5, 0));
    }

    @Test void anApproachFromOutsideTheNestFootprintKeepsTheSleeperSolid() {
        assertFalse(NestApproach.passesSleepingMate(true, true, BED, 1.3, 0, 0));
        assertFalse(NestApproach.passesSleepingMate(true, true, null, 0, 0, 0));
    }

    /** Steps from one point to the other round these, in a large nest that opens to the south; the smallest gap kept to each, or null when it never arrives. */
    private static double[] walk(double x, double z, double tx, double tz, double foot, List<Detour.Box> sleepers) {
        return walk(NestApproach.rim(0, 0, 0, 1, 14.6 / 16, 14.6 / 16, 1.1, .75, 5.5 / 16), x, z, tx, tz, foot, sleepers);
    }

    private static double[] walk(List<Detour.Box> rim, double x, double z, double tx, double tz, double foot, List<Detour.Box> sleepers) {
        var boxes = new ArrayList<>(rim);
        boxes.addAll(sleepers);
        var gaps = boxes.stream().mapToDouble(b -> Double.POSITIVE_INFINITY).toArray();
        for (int tick = 0; tick < 200; tick++) {
            var turn = Detour.through(x, z, tx, tz, foot, boxes);
            if (turn.shut()) return null;
            double way = Math.hypot(turn.x() - x, turn.z() - z), step = Math.min(.05, way);
            if (way > 1e-9) { x += (turn.x() - x) / way * step; z += (turn.z() - z) / way * step; }
            for (int i = 0; i < gaps.length; i++) gaps[i] = Math.min(gaps[i], boxes.get(i).gap(x, z));
            if (Math.hypot(tx - x, tz - z) < 1e-6) return gaps;
        }
        return null;
    }

    @Test void aLatecomerGoesBetweenTheSleepersToItsPlaceBehindThem() {
        // Two children asleep by the opening (.52 wide, as logged), the baby's place behind them on the west side.
        var sleepers = List.of(Detour.Box.aligned(1, -.56, .07, -.04, .59), Detour.Box.aligned(2, .37, .32, .89, .84));
        double foot = .17;
        var gaps = walk(-.58, 1.3, -.64, -.58, foot, sleepers);
        assertTrue(gaps != null, "arrives");
        for (double gap : gaps) assertTrue(gap > foot - .005, "keeps its body clear of rim and sleepers: " + gap);
    }

    @Test void sleepersAcrossTheWholeOpeningLeaveNoWayIn() {
        var sleepers = List.of(Detour.Box.aligned(1, -.6, .1, -.02, .6), Detour.Box.aligned(2, .02, .1, .6, .6));
        assertTrue(walk(0, 1.4, 0, -.5, .17, sleepers) == null, "shut");
    }

    @Test void aHollowWithoutARimIsCrossedBetweenTheSleepersAndNeverLeft() {
        var edge = NestApproach.edge(0, 0, .9125);
        double foot = .17;
        var gaps = walk(edge, -.6, .7, .6, -.6, foot, List.of(Detour.Box.aligned(1, -.3, -.2, .3, .4)));
        assertTrue(gaps != null, "arrives");
        for (double gap : gaps) assertTrue(gap > foot - .005, "stays in the hollow, clear of the sleeper: " + gap);
        // Asleep on both sides of the front, less than its own width apart: no way round leads out of the hollow and back in.
        var front = List.of(Detour.Box.aligned(1, -.9, .1, -.12, .5), Detour.Box.aligned(2, .12, .1, .9, .5));
        assertTrue(walk(edge, 0, .7, 0, -.5, foot, front) == null, "shut");
    }

    @Test void aBodyOffTheOpeningGoesOutPastTheShoulder() {
        double foot = .395;
        var gaps = walk(-.5, -.3, -.3, 1.6, foot, List.of());
        assertTrue(gaps != null, "arrives");
        for (double gap : gaps) assertTrue(gap > foot - .005, "keeps its body clear of the rim: " + gap);
    }

    @Test void theRimTurnsWithTheEntrance() {
        // Opening to the east: the back lies to the west, and nothing stands in the opening.
        var rim = NestApproach.rim(10, 20, 1, 0, .9, .9, 1.1, .7, 0);
        assertEquals(.1, rim.get(0).gap(9.2, 20), 1e-9);
        for (var wall : rim) assertTrue(wall.gap(11, 20.6) >= .1 - 1e-9);
        assertTrue(rim.stream().anyMatch(wall -> wall.gap(11, 20.8) < 0));
    }

    @Test void doorstepHoldsOnTheLowLipAndReleasesOnceClearOfTheShell() {
        double opening = .70, outer = 1.0, reach = 1.0, halfWidth = .40, passFoot = .40, arrival = .02;
        double standDepth = outer + halfWidth + .05; // 1.45
        double room = opening - passFoot - arrival;  // 0.28

        assertTrue(NestApproach.onDoorstep(0.0, 0.90, opening, outer, reach, passFoot, halfWidth, arrival));
        assertTrue(NestApproach.onDoorstep(room, 1.39, opening, outer, reach, passFoot, halfWidth, arrival));

        assertFalse(NestApproach.onDoorstep(0.0, 1.40, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(room + .025, 1.425, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(room + .025, standDepth, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(0.0, standDepth + .015, opening, outer, reach, passFoot, halfWidth, arrival));
    }

    @Test void doorstepNeverOverlapsStandArrivalZoneEvenWhenReachExceedsOuter() {
        double opening = .60, outer = .50, reach = .65, halfWidth = .35, passFoot = .35, arrival = .02;
        double standDepth = outer + halfWidth + .05; // 0.90
        assertTrue(NestApproach.onDoorstep(0.0, standDepth - arrival - .001, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(0.0, standDepth - arrival, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(0.0, standDepth, opening, outer, reach, passFoot, halfWidth, arrival));
    }

    @Test void doorstepRejectsPositionsOutsideOpeningWidthOrBehindCentre() {
        double opening = .70, outer = 1.0, reach = 1.0, halfWidth = .40, passFoot = .40, arrival = .02;
        assertFalse(NestApproach.onDoorstep(0.0, 0.0, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(0.0, -0.2, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(0.35, 1.1, opening, outer, reach, passFoot, halfWidth, arrival));
    }

    @Test void sleepingNestMateClosesEveryDoorwayStandButCanExitItself() {
        // Exact large_yukkuri_nest coordinates from marks 20261227-035957 / 040150 (chen behind sleeping alice)
        // and Colab 143557-3518/life_woodland-1 (patchouli behind sleeping myon).
        double inner = 14.6 / 16, outer = 1.0, opening = 11.5 / 16, half = .40, arrival = .02;
        double room = opening - half - arrival; // 0.29875
        double passes = room + Detour.PAST;
        double standZ = outer + half + .05; // 1.45
        var rim = NestApproach.rim(0, 0, 0, 1, inner, inner, outer, passes + half, 5.5 / 16);

        double[][] cases = {
                {-0.337, -0.300, +0.3385937254131, +0.4617187164724}, // chen behind alice
                {-0.419, -0.313, -0.3385937254131, +0.4617187164724}, // patchouli behind myon
        };
        for (double[] c : cases) {
            var sleeper = Detour.Box.aligned(1, c[2] - half, c[3] - half, c[2] + half, c[3] + half);
            var blockedBoxes = new ArrayList<>(rim);
            blockedBoxes.add(sleeper);
            for (double doorX : new double[]{-room, 0, room}) {
                var turn = Detour.through(c[0], c[1], doorX, standZ, half, blockedBoxes);
                assertTrue(turn.shut(), "trapped body must see doorway closed at x=" + doorX);
            }
            var walker = Detour.Box.aligned(2, c[0] - half, c[1] - half, c[0] + half, c[1] + half);
            var exitBoxes = new ArrayList<>(rim);
            exitBoxes.add(walker);
            double sleeperDoor = Math.clamp(c[2], -room, room);
            var sleeperTurn = Detour.through(c[2], c[3], sleeperDoor, standZ, half, exitBoxes);
            assertFalse(sleeperTurn.shut(), "woken sleeper must have an open exit to doorway x=" + sleeperDoor);
        }
    }

    @Test
    void aBodyOnTheRimCornerStepsOutAlongEitherSide() {
        // The cell centre the route starts from and the feet a hair beside it may both take the same step out.
        assertTrue(NestApproach.outwardFromRim(-1.5, -1.5, -1, 0, .02));
        assertTrue(NestApproach.outwardFromRim(-1.487, -1.508, -1.013, .008, .02));
        assertTrue(NestApproach.outwardFromRim(-1.508, -1.487, .008, -1.013, .02));
        // Never inward, and on a side only the side's own axis leads out.
        assertFalse(NestApproach.outwardFromRim(-1.5, -1.5, 1, 1, .02));
        assertFalse(NestApproach.outwardFromRim(-1.45, .2, 0, 1, .02));
        assertTrue(NestApproach.outwardFromRim(-1.45, .2, -1, 0, .02));
    }
}
