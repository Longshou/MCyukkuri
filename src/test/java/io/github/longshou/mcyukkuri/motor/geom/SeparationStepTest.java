package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeparationStepTest {
    private final SeparationStep body = new SeparationStep();

    @Test void stackedRestingBodiesPartByTheirOwnWidthsAndStop() {
        var other = new SeparationStep();
        for (double width : new double[]{.16, (.16 + .8) / 2, .8, 1.6}) {
            double x = 0;
            for (int tick = 0; tick < 150; tick++) {
                var first = body.crowd(x, 0, width, tick > 0, -1, .6, Vec.ZERO, step -> true);
                var second = other.crowd(-x, 0, width, tick > 0, 1, 1, Vec.ZERO, step -> true);
                assertTrue(first.x() <= 0 && second.x() >= 0);
                assertTrue(first.hlen() <= SeparationStep.SHOVE * .6 && second.hlen() <= SeparationStep.SHOVE);
                x += first.x() - second.x();
            }
            assertTrue(-x >= width + SeparationStep.RELEASE_GAP);
            assertSame(Vec.ZERO, body.crowd(x, 0, width, false, -1, 1, Vec.ZERO, step -> true));
        }
    }

    @Test void aReleasedPairDoesNotStartMovingInsideTheDaylightBand() {
        double x = .8 + SeparationStep.RELEASE_GAP / 2;
        assertSame(Vec.ZERO, body.crowd(x, 0, .8, false, 1, 1, Vec.ZERO, step -> true));
        var finishing = body.crowd(x, 0, .8, true, 1, 1, Vec.ZERO, step -> true);
        assertEquals(.8 + SeparationStep.RELEASE_GAP, x + finishing.x(), 1e-12);
    }

    @Test void roamingStepCannotEnterTheBodyAndAnIdleBodyOnlyStepsOntoOpenGround() {
        Vec inbound = new Vec(-.1, -.08, 0);
        var pass = body.crowd(.85, 0, .8, false, 1, 1, inbound, step -> true);
        assertTrue(.85 + pass.x() >= .8 && pass.hlen() <= inbound.hlen());
        var resting = new Vec(0, -.08, 0);
        var slide = body.crowd(.1, .02, .8, false, 1, 1, resting, s -> s.x() == 0 && s.z() > 0);
        assertEquals(new Vec(0, -.08, SeparationStep.SHOVE), slide);
        assertEquals(resting, body.crowd(.1, .02, .8, false, 1, 1, resting, s -> false));
    }

    @Test void opensTheGapFromTheArchivedPeerRubStandWhenAStandTurnsInward() {
        double x = -.9443758;
        double clearance = .8 + .6 * .5;
        Vec turnIn = new Vec(.0335, -.0784, -.1116);
        for (int step = 0; step < 5; step++) {
            Vec moved = SeparationStep.away(x, -.1, clearance, turnIn, stepAt -> true);
            assertTrue(x + moved.x() <= -Math.min(-x, clearance));
            assertTrue(moved.hlen() <= turnIn.hlen() + 1e-12);
            assertEquals(turnIn.y(), moved.y());
            x += moved.x();
        }
        assertTrue(-x >= clearance);
    }

    @Test void persistentInwardSteeringHoldsAtEitherBoxedFlankAndResumesWhenItOpens() {
        for (int side : new int[]{-1, 1}) {
            double z = 0;
            for (int tick = 0; tick < 100; tick++) {
                double current = side * z;
                var step = body.crowd(.86, z, .8, tick > 0, 1, 1, new Vec(-.1, -.08, 0),
                        candidate -> current + side * candidate.z() >= 0 && current + side * candidate.z() <= .1);
                assertEquals(0, step.x(), 1e-12);
                assertEquals(tick == 0 ? side * .1 : 0, step.z(), 1e-12);
                z += step.z();
            }
            var open = body.crowd(.86, z, .8, true, 1, 1, new Vec(-.1, -.08, 0), candidate -> true);
            assertEquals(side * .1, open.z());
        }
    }

    @Test void aSupportedDiagonalCannotCarryTheBodyOntoItsUnsupportedClippedAxis() {
        double sole = .16 * .42;
        var scan = new ContactScan<>(peer -> true, (x, y, z) -> y == 0 && (x + sole <= .09 || z - sole >= .01));
        var step = body.crowd(.10, .02, .16, false, 1, 1, new Vec(.11, -.08, .15),
                candidate -> scan.test(candidate.x(), 0, candidate.z()));
        scan.guard();
        assertTrue(scan.permitsResolved(step.x(), 0, step.z()));
        assertFalse(scan.permitsResolved(step.x(), 0, 0)); // Vanilla clipped Z against the west wall.
        assertTrue(scan.permitsResolved(0, 0, step.z()));
        assertFalse(scan.permitsResolved(0, .5, step.z()));
        assertTrue(scan.permitsResolved(0, -.08, 0));
    }

    @Test void offCentreSteeringTakesTheOpenFlankUntilItPassesThePeer() {
        for (int side : new int[]{-1, 1}) for (double offset : new double[]{.002, .31}) {
            double z = side * offset;
            for (int tick = 0; tick < 100; tick++) {
                double start = z;
                var step = body.crowd(.86, z, .8, tick > 0, 1, 1, new Vec(-.1, -.08, 0),
                        candidate -> side * (start + candidate.z()) < offset + .001);
                if (-side * z < .8 + SeparationStep.RELEASE_GAP) assertEquals(-side * .1, step.z());
                else assertEquals(-.1, step.x());
                z += step.z();
            }
            assertTrue(-side * z >= .8 + SeparationStep.RELEASE_GAP);
        }
    }

    @Test void aWalkSteeringRoundASleeperKeepsTheSideItChose() {
        // den_mold_keep: the father walked west round a baby by its north face, and the contact pushed him back east each time.
        double width = .424, x = .309, z = -.438;
        for (int tick = 0; tick < 40 && x > -width - .01; tick++) {
            var wanted = new Vec(-.042, -.08, .018);
            var step = body.step(SeparationStep.Turn.AROUND, x, z, width, tick > 0, 1, 1, wanted, s -> true);
            assertTrue(step.x() < 0, "tick " + tick + " " + step);
            x += step.x();
            z += step.z();
            assertTrue(Math.max(Math.abs(x), Math.abs(z)) >= width - 1e-9);
        }
        assertTrue(x <= -width);
    }

    @Test void aBoxedBodyCanReverseWhenThePreviouslyClosedSideOpens() {
        var inward = new Vec(-.1, 0, 0);
        assertEquals(.1, body.crowd(.86, 0, .8, false, 1, 1, inward, s -> s.z() >= 0).z());
        assertEquals(0, body.crowd(.86, .1, .8, true, 1, 1, inward, s -> .1 + s.z() >= 0 && s.z() <= 0).z());
        assertEquals(-.1, body.crowd(.86, .1, .8, true, 1, 1, inward, s -> s.z() <= 0).z());
        assertEquals(-.1, body.crowd(.86, 0, .8, true, 1, 1, inward, s -> true).z());
    }

    @Test void eachMoveReusesTheNeighbourBufferAndProbesEachConsecutiveFootingOnce() {
        int[] probes = {0};
        var scan = new ContactScan<String>(s -> !s.isEmpty(), (x, y, z) -> ++probes[0] > 0);
        var neighbours = scan.neighbours;
        for (int i = 0; i < 1_000; i++) {
            scan.accept("");
            scan.accept("peer");
            assertSame(neighbours, scan.neighbours);
            assertEquals(1, neighbours.size());
            assertTrue(scan.test(.1, 0, .12));
            scan.guard();
            assertTrue(scan.permitsResolved(.1, 0, .12));
            assertEquals(i + 1, probes[0]);
            scan.clear();
            assertTrue(neighbours.isEmpty());
            assertTrue(scan.permitsResolved(.07, 0, .03)); // Unconstrained travel skips the probe.
        }
    }

    @Test void aSweepCannotCrossThePartnerEvenIfItsEndpointIsClear() {
        Vec moved = SeparationStep.away(1.04, 0, 1, new Vec(-2.1, 0, 0), step -> true);
        assertEquals(0, moved.x());
        assertTrue(Math.abs(moved.z()) > 0);
    }

    @Test void passesTangentAndOutwardTravelThroughUnchangedOnceClear() {
        Vec wanted = new Vec(-.1, -.08, .01);
        assertSame(wanted, SeparationStep.away(-1.04, .5, 1, wanted, step -> true));
        assertSame(wanted, SeparationStep.away(.6, 1.04, 1, wanted, step -> true));
    }

    @Test void slidesAlongTheOpenSideOfABrinkAndKeepsGravityWhenBoxedIn() {
        Vec wanted = new Vec(-.1, -.08, 0);
        Vec slide = SeparationStep.away(.9, 0, 1, wanted, step -> step.x() == 0 && step.z() < 0);
        assertEquals(0, slide.x(), 0);
        assertEquals(-.1, slide.z());
        assertEquals(wanted.y(), slide.y());
        assertEquals(new Vec(0, -.08, 0), SeparationStep.away(.9, 0, 1, wanted, step -> false));
    }

    @Test void aBodyUnderNewRemainsIsEasedOutAtTheShovePaceAndNeverMovesIn() {
        double width = (.75 + .75) / 2, x = .1, z = 0;
        int ticks = 0;
        while (Math.max(Math.abs(x), Math.abs(z)) < width + SeparationStep.RELEASE_GAP) {
            var step = body.step(SeparationStep.Turn.ORDINARY, x, z, width, ticks > 0, 1, SeparationStep.MAX_YIELD, Vec.ZERO, s -> true);
            assertTrue(step.x() > 0 && step.hlen() <= SeparationStep.SHOVE * SeparationStep.MAX_YIELD + 1e-12, "tick " + ticks);
            x += step.x();
            z += step.z();
            assertTrue(++ticks < 40);
        }
        // a coincident centre still leaves, and a body walking at the remains from outside stays outside
        assertTrue(body.step(SeparationStep.Turn.ORDINARY, 0, 0, width, false, 1, SeparationStep.MAX_YIELD, Vec.ZERO, s -> true).hlen() > 0);
        var in = body.step(SeparationStep.Turn.ORDINARY, width + .02, 0, width, false, 1, SeparationStep.MAX_YIELD, new Vec(-.1, 0, 0), s -> true);
        assertTrue(width + .02 + in.x() >= width);
    }

    @Test void aStrideOutOfAPressIsTheWalkersOwnAndAStrideIntoItOrAPushIsNot() {
        // Walker minus the body it presses, as two stood corner to corner on a one-block ledge (village t=45000).
        double x = -.5, z = .51;
        assertTrue(SeparationStep.leaves(x, z, -.027, 0), "west, away from the young one");
        assertTrue(SeparationStep.leaves(x, z, -.02, .02));
        assertFalse(SeparationStep.leaves(x, z, .03, -.03), "into it");
        assertFalse(SeparationStep.leaves(x, z, 0, 0), "a body that is not walking is the crowd's to move");
    }

    @Test void netEscapeCancelsBalancedSandwichAndEscapesTowardOpenSide() {
        var balanced = SeparationStep.netEscape(new double[]{0.3, -0.3}, new double[]{0, 0}, new double[]{0.1, 0.1}, 2, SeparationStep.SHOVE);
        assertEquals(0, balanced.hlen(), 1e-12);

        // Two peers pinning along X and slightly on -Z push outward toward +Z, bounded by maxStep.
        var diagonal = SeparationStep.netEscape(new double[]{0.3, -0.3, 0.0}, new double[]{0.2, 0.2, 0.1},
                new double[]{0.08, 0.08, 0.04}, 3, SeparationStep.SHOVE);
        assertEquals(0, diagonal.x(), 1e-9);
        assertTrue(diagonal.z() > 0 && diagonal.hlen() <= SeparationStep.SHOVE + 1e-12);
    }
}
