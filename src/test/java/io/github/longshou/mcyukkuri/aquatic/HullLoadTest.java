package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.LoadSense;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HullLoadTest {
    @Test void aFullHullReopensAdmissionOnlyWhenTheYoungMayFit() {
        var hull = UUID.randomUUID();
        var refused = new BoardingLoad(hull, .8, .3, .85, 11L);
        assertTrue(refused.stillFull(refused));
        assertTrue(refused.stillFull(new BoardingLoad(hull, .82, .31, .85, 11L)));
        assertFalse(refused.stillFull(new BoardingLoad(hull, .4, .3, .85, 11L)));
        assertFalse(refused.stillFull(new BoardingLoad(hull, .8, .2, .85, 11L)));
        assertFalse(refused.stillFull(new BoardingLoad(hull, .8, .3, Double.POSITIVE_INFINITY, 11L)));
        assertFalse(refused.stillFull(new BoardingLoad(UUID.randomUUID(), .8, .3, .85, 11L)));
        // Equal-load rider/reserved-baby identity substitution changes the LoadSense draw seed and must reopen admission.
        assertFalse(refused.stillFull(new BoardingLoad(hull, .8, .3, .85, 22L)));
    }

    @Test void shoreBabyReservationReopensWhenBabyLeavesOrSubstitutesAndStaysClosedWhenBabyBoards() {
        var hull = UUID.randomUUID();
        var carer = UUID.fromString("26a529fa-9482-4a8a-9f6b-d588d606c72b");
        var juv = UUID.fromString("47770b08-825a-4b21-a46c-15b396e032e4");
        var babyA = UUID.fromString("cd13089c-73b4-4690-9cae-efe84d2f0f2d");
        var babyB = UUID.fromString("d670d1d4-266f-4a55-8ce3-099be1042933");
        var babyC = UUID.fromString("6b95c15c-e7f4-44ad-ab91-48646e8e872d");
        double twoBabies = HullBounds.loadRatio(1, List.of(.16, .17));
        double oneBaby = HullBounds.loadRatio(1, List.of(.16));
        double juvenile = HullBounds.loadRatio(1, List.of(.35));
        long seedAB = LoadSense.seed(carer, 0, List.of(babyA, babyB, juv));
        long seedBA = LoadSense.seed(carer, 0, List.of(babyB, babyA, juv));
        long seedAC = LoadSense.seed(carer, 0, List.of(babyA, babyC, juv));
        long seedA = LoadSense.seed(carer, 0, List.of(babyA, juv));
        // Order-independent seed: once babyB boards this hull, the combined set & load stay identical (no flicker).
        assertEquals(seedAB, seedBA);
        assertNotEquals(seedAB, seedAC);
        var reserved = new BoardingLoad(hull, juvenile + twoBabies, .20, 1.038, seedAB);
        assertTrue(reserved.stillFull(new BoardingLoad(hull, juvenile + twoBabies, .20, 1.038, seedBA)));
        // If babyB leaves for the other parent, load & seed change and admission reopens.
        assertFalse(reserved.stillFull(new BoardingLoad(hull, juvenile + oneBaby, .20, 1.038, seedA)));
        // Even with equal load ratio, substituting babyC for babyB changes the seed and reopens admission.
        assertFalse(reserved.stillFull(new BoardingLoad(hull, juvenile + twoBabies, .20, 1.038, seedAC)));
    }

    @Test void eachBodyContributesItsVolumeAndGrowthChangesTheLoad() {
        double capacity = HullBounds.capacity(1);
        assertEquals((Math.pow(.15, 3) + Math.pow(.2, 3) + Math.pow(.3, 3)) / capacity,
                HullBounds.loadRatio(1, List.of(.15, .2, .3)), 1e-12);
        assertEquals(8 * HullBounds.loadRatio(1, List.of(.2)), HullBounds.loadRatio(1, List.of(.4)), 1e-12);
        assertEquals(HullBounds.loadRatio(1, List.of(.2, .3)), HullBounds.loadRatio(2, List.of(.4, .6)), 1e-12);
        assertEquals(0, HullBounds.loadRatio(1, List.of()));
    }

    @Test void aCarerOnlyPutsItsYoungDownWhileTheHullStillCarriesIt() {
        var family = List.of(.19, .19, .30, .28);
        double capacity = HullBounds.capacity(1);
        double load = HullBounds.loadRatio(1, family) * capacity;
        assertTrue(load <= capacity);
        assertFalse(HullBounds.carries(1, family, .19));
        assertEquals((load + HullBounds.weight(.19)) / capacity, HullBounds.loadRatioWith(1, family, .19), 1e-12);
        assertTrue(HullBounds.carries(1, List.of(.19), .19));
        assertTrue(HullBounds.carries(2, family, .19));
        assertTrue(HullBounds.carries(1, List.of(), .36));
        assertFalse(HullBounds.carries(1, List.of(.36), .30));
    }

    @Test void onlyExcessLoadRisksCapsizeAndTheChanceRisesWithoutBecomingCertain() {
        for (double ratio : new double[]{0, .85, 1}) assertEquals(0, HullTriggers.overloadChance(ratio));
        assertEquals(.2, HullTriggers.overloadChance(1.25), 1e-12);
        assertEquals(.5, HullTriggers.overloadChance(2), 1e-12);
        double previous = 0;
        for (double ratio : new double[]{1.001, 1.1, 1.5, 3, 100}) {
            double chance = HullTriggers.overloadChance(ratio);
            assertTrue(chance > previous && chance < 1);
            previous = chance;
        }
    }
}
