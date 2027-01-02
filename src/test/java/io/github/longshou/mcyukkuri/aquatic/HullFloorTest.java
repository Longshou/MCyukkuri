package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.HullProfile;
import io.github.longshou.mcyukkuri.motor.geom.BodyFootprint;
import io.github.longshou.mcyukkuri.motor.geom.FloorSearch;
import io.github.longshou.mcyukkuri.motor.geom.FloorShape;
import io.github.longshou.mcyukkuri.motor.geom.OccupancyMath;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HullFloorTest {
    static final double UNIT = HullBounds.UNIT, GAP = .02;
    static final HullProfile HULL = HullProfile.of(HullProfile.BASIN);
    static BodyFootprint body(double size, double belly, double yaw) {
        return BodyFootprint.of("marisa", .8*size*(1+.26*belly)*(1+.16*belly)/UNIT,
                .6*size*(1+.26*belly)/UNIT, Math.toRadians(yaw));
    }
    static Vec home(BodyFootprint captain) {
        var p = HullBounds.HOME.scale(1/UNIT);
        return new Vec(p.x(), HULL.support(p.x(),p.z(),captain), p.z());
    }
    static Vec lap(BodyFootprint young) {
        var captain = body(1,0,0);
        return home(captain).add(new Vec(0,0,-FloorSearch.extent(captain,0,-1)-FloorSearch.extent(young,0,1)-GAP));
    }
    static Vec rest(double size, boolean captainAboard) {
        var shape = body(size,0,0); var captain = body(1,0,0);
        return search(shape, size==1?home(shape):lap(shape), captainAboard?List.of(new FloorSearch.Placed(captain,home(captain))):List.of(),
                2*HullBounds.MOUTH/UNIT,true).scale(UNIT);
    }
    static Vec search(BodyFootprint shape, Vec anchor, List<FloorSearch.Placed> others, double within, boolean floorFirst) {
        var spots = FloorSearch.spots(HULL::support,HULL.floor(),.02/UNIT,shape,others,anchor,within,floorFirst,GAP,1);
        assertFalse(spots.isEmpty());
        return spots.getFirst();
    }
    static Vec brim(double size, double bearing) {
        double r=HullBounds.DATA.number("brim_ring.radius")/UNIT,x=r*Math.cos(bearing),z=r*Math.sin(bearing);
        return new Vec(x,HULL.support(x,z,body(size,0,0)),z).scale(UNIT);
    }
    static List<Vec> brimStops(double size) {
        return HullBounds.brimStops().stream().map(p -> brim(size,Math.atan2(p.z(),p.x()))).toList();
    }
    /** rescue_child: turned toward the water by the grab, the captain finds the middle of her floor taken by the child already
     *  set down, but not her own seat, and she can turn there. So the way back through the middle is no condition for sitting
     *  back down (Hop turns where she stands). */
    @Test void aSeatedYoungTakesTheFloorMiddleButNotTheCaptainSeat() {
        var captain = body(1,0,-70);
        var young = body(.35,0,0);
        var child = new Vec(-4.4225,-1.4365,-2.7623);
        var seat = home(captain);
        assertTrue(captain.overlaps(0,HULL.support(0,0,captain),0,young,child.x(),child.y(),child.z(),GAP));
        assertFalse(captain.overlaps(seat.x(),seat.y(),seat.z(),young,child.x(),child.y(),child.z(),GAP));
        assertTrue(HULL.turnable(seat.x(),seat.z(),captain,BodyFootprint.envelope("marisa",.8/UNIT,.6/UNIT,0),.02/UNIT));
    }

    @Test void clearAnchorIsKeptBeforeSearchingRings() {
        var shape=body(.2,0,0); var anchor=new Vec(.1/UNIT,0,-.2/UNIT);
        var p=search(shape,anchor,List.of(),HullBounds.MOUTH/UNIT,true);
        assertEquals(anchor.x(),p.x()); assertEquals(anchor.z(),p.z());
    }
    @Test void supportedHollowRidersRestAwayFromTheLapAndOnTheWall() {
        var infant = body(.2,0,0);
        double margin = .02 / UNIT;
        for (double x : new double[]{0, HullBounds.MOUTH - .01}) {
            var at = new Vec(x / UNIT, HULL.support(x / UNIT,0,infant), 0);
            assertTrue(HULL.resting(at,infant,margin));
            assertFalse(HULL.resting(at.add(new Vec(0,2*margin,0)),infant,margin));
            if (x > 0) {
                // This supported wall point was previously misclassified as a reason to hop back in.
                assertNotEquals(OccupancyMath.Result.INSIDE_SUPPORTED,
                        OccupancyMath.classify(x,0,at.y()*UNIT,.10,new FloorShape.Circle(HullBounds.RADIUS),
                                HullBounds.FLOOR,HullBounds.BRIM,true));
            }
        }
        var swollen = body(1,1,0);
        assertTrue(HULL.resting(home(swollen),swollen,margin));
        assertFalse(HULL.resting(brim(.2,0).scale(1/UNIT),infant,margin));
    }
    @Test void youngRestsNearItsLapFormula() {
        var young=body(.38,0,0); var at=rest(.38,true); var anchor=lap(young).scale(UNIT);
        double step = Math.min(young.radius(),FloorSearch.GRID_CELL)*UNIT;
        // Independent design acceptance point; the authored grid and room gap explain its tolerance.
        assertEquals(0,at.x(),step);
        assertEquals(-.249,at.y(),step);
        assertEquals(-.40,at.z(),step);
        assertEquals(anchor.x(),at.x(),step);
        assertEquals(anchor.z(),at.z(),step);
    }
    @Test void twoInfantsRestOnFloorAndCanYieldToEveryCaptainYaw() {
        var captain=body(1,0,0); var home=home(captain);
        var riders=new ArrayList<FloorSearch.Placed>();riders.add(new FloorSearch.Placed(captain,home));
        var infant=body(.2,0,0);
        for(int i=0;i<2;i++) {
            var p=search(infant,lap(infant),riders,2*HullBounds.MOUTH/UNIT,true);
            assertEquals(HullBounds.FLOOR,p.y()*UNIT,.002);
            assertTrue(p.z()*UNIT < -.30, "infant must start in front of the yaw-0 captain");
            assertTrue(FloorSearch.clear(infant,p,riders,GAP));
            riders.add(new FloorSearch.Placed(infant,p));
        }
        for(int yaw=15;yaw<=180;yaw+=15) {
            var turned=body(1,0,yaw);
            var proposed=new ArrayList<FloorSearch.Placed>();
            proposed.add(new FloorSearch.Placed(turned,new Vec(home.x(),HULL.support(home.x(),home.z(),turned),home.z())));
            for(int i=1;i<riders.size();i++) {
                var p=search(infant,riders.get(i).at(),proposed,HullBounds.RADIUS/UNIT,false);
                assertTrue(FloorSearch.clear(infant,p,proposed,GAP),"yaw="+yaw);
                assertTrue(Double.isFinite(HULL.support(p.x(),p.z(),infant)));
                proposed.add(new FloorSearch.Placed(infant,p));
            }
        }
    }
    @Test void searchNeverExceedsOneTickPushRadius() {
        var b=body(.2,0,0); var start=lap(b); double within=.01/UNIT;
        var spots=FloorSearch.spots(HULL::support,HULL.floor(),.02/UNIT,b,List.of(),start,within,false,GAP,32);
        assertTrue(spots.size()>1);
        for(var p:spots) assertTrue(p.sub(start).hlen()<=within+1e-9);
    }
    @Test void swollenCaptainAndOverhangingBrimUseRealUndersides() {
        assertEquals(-.1475,home(body(1,1,0)).y()*UNIT,.002);
        assertEquals(-.0095,brim(.3,0).y(),.003);
        assertEquals(-.0033,brim(.45,0).y(),.003);
        assertTrue(Double.isNaN(HULL.support((HullBounds.RADIUS+.01)/UNIT,0,body(.2,0,0))));
    }
    @Test void capacityAndLoadIgnoreCaptainAndIncludeEveryYoungPosition() {
        double limit=HullBounds.youngLimit(1);
        assertEquals(.38,limit);
        assertEquals(HullBounds.weight(1.05*limit),HullBounds.capacity(1),1e-12);
        assertEquals(HullBounds.weight(1.05*HullBounds.youngLimit(1.2)),HullBounds.capacity(1.2),1e-12);
        assertEquals(0,HullBounds.loadRatio(1,List.of()));
        double single=HullBounds.loadRatio(1,List.of(limit));
        assertEquals(Math.pow(1/1.05,3),single,1e-12);
        assertTrue(single>HullPresentation.number("load_warning") && single<1);
        assertTrue(HullBounds.loadRatio(1,List.of(limit,limit))>1);
    }
    @Test void brimPlacesKeepTheSameAuthoredColumnsWhenBodyAndHatScaleTogether() {
        var adult = HullBounds.brimPlaces("marisa", .8, .6, HullBounds.SCALE, 0);
        for (double scale : new double[]{.2, .35, .72, 1.2}) {
            var stops = HullBounds.brimPlaces("marisa", .8 * scale, .6 * scale, HullBounds.SCALE * scale, 0);
            for (int i = 0; i < adult.size(); i++) {
                assertEquals(adult.get(i).x(), stops.get(i).x(), 1e-9);
                assertEquals(adult.get(i).y(), stops.get(i).y(), 1e-9);
                assertEquals(adult.get(i).z(), stops.get(i).z(), 1e-9);
                assertTrue(Double.isFinite(stops.get(i).y()));
            }
        }
    }

    /** The one brim place set serves a seat taken, every hop leg and landing, and a carry put down: whatever a body stands on the
     *  brim after is a resting place, so its collision box and its eye box end inside the hull's own footprint. */
    @Test void brimPlacesKeepTheCollisionBoxAndTheEyeBoxInsideTheHull() {
        for (double scale : new double[]{.19, .25, .35, 1}) {
            double width = .8 * scale;
            var body = BodyFootprint.of("marisa", width / scale / UNIT, .6 / UNIT, 0);
            var stops = HullBounds.brimPlaces("marisa", width, .6 * scale, HullBounds.SCALE * scale, 0);
            assertFalse(stops.isEmpty());
            for (var at : stops) {
                double edge = Math.max(FloorSearch.extent(body, at.x() / at.hlen(), at.z() / at.hlen()), HullBounds.EYE_BOX * width / scale / UNIT);
                assertTrue((at.hlen() + edge) * UNIT * scale <= (HullBounds.RADIUS - HullBounds.EPSILON) * scale + 1e-9,
                        "a resting rider's boxes end inside the hull footprint");
            }
        }
    }

    @Test void fullYoungBrimStillHasSupportedCaptainFootingInsideTheRiders() {
        double scale = 1.2, unit = UNIT * scale;
        var small = BodyFootprint.of("marisa", .08 / unit, .06 / unit, 0);
        var captain = BodyFootprint.of("marisa", .96 / unit, .72 / unit, 0);
        var young = HullBounds.brimPlaces("marisa", .08, .06, HullBounds.SCALE * scale, 0);
        for (var at : young) assertEquals(HullBounds.DATA.number("brim_ring.radius") / UNIT, at.hlen(), 1e-9,
                "small riders already fit on the preferred ring; moving them inward breaks the full-boat fixture");
        var home = new Vec(HullBounds.HOME.x() / unit, HULL.support(HullBounds.HOME.x() / unit, HullBounds.HOME.z() / unit, captain),
                HullBounds.HOME.z() / unit);
        for (var at : young) assertFalse(captain.overlaps(home.x(), home.y(), home.z(), small, at.x(), at.y(), at.z(), .02),
                "a brim rider does not stand in the captain on her seat");
        var child = BodyFootprint.of("marisa", .8 * .19 / unit, .6 * .19 / unit, 0);
        assertTrue(HullBounds.brimPlaces("marisa", .8 * .19, .6 * .19, HullBounds.SCALE * scale, 0).stream()
                .allMatch(at -> young.stream().anyMatch(p -> child.overlaps(at.x(), at.y(), at.z(), small, p.x(), p.y(), p.z(), .02))));
    }

    @Test void captainSeatLineAcceptsHomeAndRejectsOriginAndBrim() {
        double homeX = HullBounds.HOME.x() / UNIT, homeZ = HullBounds.HOME.z() / UNIT;
        for (double scale : new double[]{.5, 1.0, 1.2}) {
            double unit = UNIT * scale;
            assertTrue(HullBounds.onCaptainSeat(homeX, homeZ, unit, .02), "scale=" + scale);
            assertFalse(HullBounds.onCaptainSeat(0, 0, unit, .02), "origin must not satisfy captain seat at scale=" + scale);
            assertFalse(HullBounds.onCaptainSeat(0, -HullBounds.RADIUS / UNIT, unit, .02), "brim must not satisfy captain seat");
        }
    }

    @Test void twinNewbornsOnBirthSpotsBothFindRearCareRoutesWithCaptainAtHome() {
        var captain = body(1, 0, 0);
        var motherAt = home(captain);
        double halfAngle = Math.toRadians(.8 * Math.toDegrees(Math.acos(.97)));
        var spots = HullBounds.birthSpots(2);
        var n0Start = spots.get(0).scale(1 / UNIT);
        var n1Start = spots.get(1).scale(1 / UNIT);
        double[] sizes = {.12, .125};
        for (boolean reverse : new boolean[]{false, true}) {
            int first = reverse ? 1 : 0, second = 1 - first;
            Vec[] pos = {
                    new Vec(n0Start.x(), HULL.support(n0Start.x(), n0Start.z(), body(sizes[0], 0, 180)) + HullBounds.SEAT_LIFT, n0Start.z()),
                    new Vec(n1Start.x(), HULL.support(n1Start.x(), n1Start.z(), body(sizes[1], 0, 180)) + HullBounds.SEAT_LIFT, n1Start.z())
            };
            for (int idx : new int[]{first, second}) {
                int other = 1 - idx;
                var actor = body(sizes[idx], 0, 180);
                var others = List.of(new FloorSearch.Placed(captain, motherAt), new FloorSearch.Placed(body(sizes[other], 0, 0), pos[other]));
                double inner = ((.8 + .8 * sizes[idx]) * .5 - .10) / UNIT;
                double outer = ((.8 + .8 * sizes[idx]) * .5 + .10) / UNIT;
                var route = FloorSearch.coneRoute(pos[idx], motherAt, -Math.PI / 2, inner, outer, halfAngle, at -> {
                    double raw = HULL.support(at.x(), at.z(), actor);
                    if (!Double.isFinite(raw) || !HULL.inOpening(at.x(), at.z()) || raw - HULL.floor() > .02 / UNIT) return List.of();
                    var target = new Vec(at.x(), raw + HullBounds.SEAT_LIFT, at.z());
                    return FloorSearch.clear(actor, target, others, GAP) ? List.of(target) : List.of();
                });
                assertFalse(route.isEmpty(), "reverse=" + reverse + " newborn=" + idx);
                pos[idx] = route.getLast();
            }
        }
    }
}
