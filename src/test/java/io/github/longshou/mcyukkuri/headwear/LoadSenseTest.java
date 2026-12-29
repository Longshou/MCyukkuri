package io.github.longshou.mcyukkuri.headwear;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LoadSenseTest {
    private static final double WARNING = .85;

    @Test void theReadErrorShrinksSmoothlyWithIntelligence() {
        assertEquals(.30, LoadSense.sigma(0), 1e-9);
        assertEquals(.19, LoadSense.sigma(25), .005);
        assertEquals(.105, LoadSense.sigma(50), .005);
        assertEquals(.056, LoadSense.sigma(75), .005);
        assertEquals(.04, LoadSense.sigma(100), 1e-9);
        for (int i = 1; i <= 100; i++) assertTrue(LoadSense.sigma(i) < LoadSense.sigma(i - 1));
    }

    @Test void aParentKeepsWhatASurvivedOverloadTaughtHer() {
        var parent = UUID.randomUUID();
        assertEquals(0, LoadSense.misses(parent));
        assertEquals(1, LoadSense.nearMiss(parent));
        assertEquals(2, LoadSense.nearMiss(parent));
        assertEquals(2, LoadSense.misses(parent));
        assertNotEquals(LoadSense.seed(parent, 0, List.of()), LoadSense.seed(parent, LoadSense.misses(parent), List.of()));
        LoadSense.forget(parent);
        assertEquals(0, LoadSense.misses(parent));
    }

    @Test void aSurvivedOverloadHalvesTheErrorDownToTheFloor() {
        assertEquals(LoadSense.sigma(10) / 2, LoadSense.sigma(10, 1), 1e-12);
        assertEquals(LoadSense.sigma(10) / 4, LoadSense.sigma(10, 2), 1e-12);
        assertEquals(LoadSense.MIN_SIGMA, LoadSense.sigma(80, 5), 1e-12);
        assertEquals(LoadSense.sigma(40), LoadSense.sigma(40, 0), 1e-12);
    }

    @Test void theMarginGrowsWithBoldnessAndAttachmentAndIsCappedForTheClever() {
        assertEquals(0, LoadSense.margin(50, 20, 20), 1e-12);
        assertEquals(.15, LoadSense.margin(50, 50, 50), 1e-12);
        assertEquals(.30, LoadSense.margin(50, 100, 100), 1e-12);
        assertEquals(.30, LoadSense.margin(74, 80, 80), 1e-12);
        assertEquals(.25, LoadSense.margin(75, 100, 100), 1e-12);
        assertEquals(.20, LoadSense.margin(90, 60, 60), 1e-12);
        assertTrue(LoadSense.margin(50, 70, 50) > LoadSense.margin(50, 40, 50));
        assertTrue(LoadSense.margin(50, 50, 70) > LoadSense.margin(50, 50, 40));
    }

    @Test void thePerceivedLoadStaysWithinSigmaOfTheRealOne() {
        var parent = UUID.fromString("00000000-0000-0000-0000-000000000001");
        for (int intelligence : new int[]{0, 10, 25, 50, 75, 100}) for (int n = 0; n < 500; n++) {
            var hull = new UUID(n, 7);
            var read = LoadSense.read(1.1, WARNING, intelligence, 50, 50, 0, LoadSense.seed(parent, 0, List.of(hull, new UUID(n, 3))));
            double sigma = LoadSense.sigma(intelligence);
            assertEquals(sigma, read.sigma(), 1e-12);
            assertTrue(Math.abs(read.perceived() / read.real() - 1) <= sigma + 1e-12, "intelligence " + intelligence);
        }
    }

    @Test void theErrorIsSpreadBothWaysAndFixedForOneRiderSet() {
        var parent = UUID.randomUUID();
        var hull = UUID.randomUUID();
        var a = UUID.randomUUID(); var b = UUID.randomUUID();
        int low = 0, high = 0;
        for (int n = 0; n < 1000; n++) {
            double e = LoadSense.unit(LoadSense.seed(parent, 0, List.of(new UUID(n, 1), hull)));
            assertTrue(e >= -1 && e <= 1);
            if (e < -.5) low++;
            if (e > .5) high++;
        }
        assertTrue(low > 150 && high > 150, "low " + low + " high " + high);
        long seed = LoadSense.seed(parent, 0, List.of(a, b));
        assertEquals(seed, LoadSense.seed(parent, 0, List.of(b, a)), "rider order does not matter");
        assertEquals(LoadSense.unit(seed), LoadSense.unit(seed));
        assertNotEquals(seed, LoadSense.seed(parent, 1, List.of(a, b)), "a near miss is a new read");
        assertNotEquals(seed, LoadSense.seed(parent, 0, List.of(a, b, hull)), "a new rider is a new read");
        assertEquals(seed, LoadSense.seed(parent, 0, List.of(b, a)), "growth alone is no new read");
    }

    @Test void theSeedMatchesTheSceneScriptsMirror() {
        // scripts/museum_scenarios_parts picks scene uuids with a Python copy of this arithmetic; both must give these numbers
        var parent = new UUID(1, 2);
        var riders = List.of(new UUID(3, 4), new UUID(-5, 6));
        assertEquals(-4354685564936813631L, LoadSense.seed(parent, 0, riders));
        assertEquals(0.41939654559866457, LoadSense.unit(LoadSense.seed(parent, 0, riders)), 1e-15);
        assertEquals(-4354685564936813569L, LoadSense.seed(parent, 2, riders));
        assertEquals(0.8246093027464307, LoadSense.unit(LoadSense.seed(parent, 2, riders)), 1e-15);
    }

    @Test void aDimBoldAttachedParentAcceptsWhatACleverCautiousOneRefuses() {
        double dimLimit = WARNING + LoadSense.margin(10, 85, 85), cleverLimit = WARNING + LoadSense.margin(90, 20, 20);
        assertEquals(1.15, dimLimit, 1e-9);
        assertEquals(.85, cleverLimit, 1e-9);
        // at the worst error for each: the dim one still accepts a hull at 1.3 x when her read is low, the clever one refuses 0.95
        var dim = new LoadSense.Read(1.3, 1.3 * (1 - LoadSense.sigma(10)), LoadSense.sigma(10), dimLimit - WARNING, WARNING);
        assertTrue(dim.accepts());
        var clever = new LoadSense.Read(.95, .95 * (1 - LoadSense.sigma(90)), LoadSense.sigma(90), cleverLimit - WARNING, WARNING);
        assertFalse(clever.accepts());
    }

    @Test void survivedNearMissesShrinkRiskMarginForABoldAttachedParent() {
        // PD #1781 (int=68, boldness=84, attachment=90): constant 0.30 margin accepted 1.099 even after 10 near misses.
        assertEquals(.30, LoadSense.margin(68, 84, 90, 0), 1e-12);
        assertEquals(.15, LoadSense.margin(68, 84, 90, 1), 1e-12);
        assertEquals(.075, LoadSense.margin(68, 84, 90, 2), 1e-12);
        var before = LoadSense.read(1.126, WARNING, 68, 84, 90, 0, LoadSense.seed(new UUID(1, 2), 0, List.of()));
        var afterOne = new LoadSense.Read(1.126, 1.099, LoadSense.sigma(68, 1), LoadSense.margin(68, 84, 90, 1), WARNING);
        var afterTwo = new LoadSense.Read(1.126, 1.099, LoadSense.sigma(68, 2), LoadSense.margin(68, 84, 90, 2), WARNING);
        assertTrue(before.margin() == .30);
        assertFalse(afterOne.accepts(), "limit drops to 1.000 after first near miss, rejecting 1.099");
        assertFalse(afterTwo.accepts(), "limit drops to 0.925 after second near miss");
    }
}
