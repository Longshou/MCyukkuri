package io.github.longshou.mcyukkuri.motor.geom;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContactStandSearchTest {
    @Test void findsAnAccessibleStandAtThePartnersSoleHeight() {
        var floors = Arrays.asList(null, 64.0, 65.0, 65.00001);
        var found = ContactStandSearch.firstReachable(List.of(0, 1, 2, 3), 65, floors::get, Double::doubleValue,
                height -> height == 65 ? null : height);
        assertEquals(65.00001, found);
    }

    @Test void aReachableLowerSlabDoesNotCountAsTheSameLevel() {
        var found = ContactStandSearch.firstReachable(List.of(64.875), 65, height -> height, Double::doubleValue,
                height -> height);
        assertNull(found);
    }

    @Test void lowerPeerCanLandOnTheUpperPeersShelfAcrossAGap() {
        var shelf = new Vec(.65, .5, 0);
        var plan = ContactStandSearch.firstReachable(List.of(Vec.ZERO, shelf), shelf.y(), feet -> feet, Vec::y,
                feet -> ArcSolver.lowest(Vec.ZERO, feet, .8, 1, 1,
                        points -> points.stream().noneMatch(p -> p.x() >= .45 && p.y() < shelf.y() - 1e-8),
                        true, false) instanceof ArcSolver.Plan jump ? jump : null);
        var landing = Ballistic.samples(new Vec(plan.vh(), plan.vy(), 0), plan.ticks()).getLast();
        assertEquals(shelf.x(), landing.x(), .005);
        assertEquals(shelf.y(), landing.y(), 1e-8);
    }

    @Test void aContactCorrectionBelowVanillaMovementResolutionCanSettle() {
        assertTrue(ContactStandSearch.insideMovementResolution(.000152 * .000152));
        assertFalse(ContactStandSearch.insideMovementResolution(.001818 * .001818));
    }

    @Test void aPosedPartnerDoesNotBlockItsOwnContactInsideItsWalkingPadding() {
        double x = -.277885, z = -.573917, padded = .575;
        var partner = Detour.Box.aligned(1, -padded, -padded, padded, padded);
        var bystander = Detour.Box.aligned(2, -padded, -padded, padded, padded);
        Predicate<Detour.Box> crosses = box -> box.gap(x, z) < 0;
        assertSame(partner, ContactStandSearch.blockingFootprint(List.of(partner), null, crosses));
        assertNull(ContactStandSearch.blockingFootprint(List.of(partner), partner, crosses));
        assertSame(bystander, ContactStandSearch.blockingFootprint(List.of(partner, bystander), partner, crosses));
    }

    @Test void afloatRefusalIgnoresSubCellBobbingAndReopensOnCellMove() {
        assertTrue(ContactStandSearch.noContactUnchanged(true, true, true, false));
        assertFalse(ContactStandSearch.noContactUnchanged(true, true, false, false));
        assertFalse(ContactStandSearch.noContactUnchanged(true, false, true, true));
        assertFalse(ContactStandSearch.noContactUnchanged(false, true, true, false));
        assertTrue(ContactStandSearch.noContactUnchanged(false, true, false, true));
    }
}
