package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.motor.CarrierSlot;
import io.github.longshou.mcyukkuri.settlement.EmptyNestBalance.InspectAction;
import io.github.longshou.mcyukkuri.settlement.EmptyNestBalance.InspectInputs;
import io.github.longshou.mcyukkuri.settlement.EmptyNestBalance.SealInputs;
import org.junit.jupiter.api.Test;

final class EmptyNestBalanceTest {
    @Test
    void scoundrelScoreFollowsAxesOnly() {
        assertTrue(EmptyNestBalance.isScoundrel(15, 20, 85));
        assertTrue(EmptyNestBalance.isScoundrel(25, 30, 70));
        assertFalse(EmptyNestBalance.isScoundrel(80, 70, 30));
        assertFalse(EmptyNestBalance.isScoundrel(50, 50, 50));
        assertFalse(EmptyNestBalance.isScoundrel(25, 30, 20)); // timid mean is not a bold evictor
    }

    @Test
    void onlyScoundrelTakesNestWithBabies() {
        assertEquals(InspectAction.SKIP, EmptyNestBalance.inspectDen(
                new InspectInputs(true, false, false, false, false, true, true, true, 15f, 30, 50, 90, true)));
        assertEquals(InspectAction.SKIP, EmptyNestBalance.inspectDen(
                new InspectInputs(true, true, true, true, false, false, false, false, 70f, 85, 80, 25, false)));
        assertEquals(InspectAction.ENTER, EmptyNestBalance.inspectDen(
                new InspectInputs(true, true, true, true, false, false, false, false, 70f, 10, 15, 90, false)));
    }

    @Test
    void tracesMakeKindAndTimidDoubtWhileBareDenLetsEveryoneIn() {
        assertEquals(InspectAction.ENTER, EmptyNestBalance.inspectDen(
                new InspectInputs(false, false, false, false, false, false, false, false, 80f, 95, 90, 10, false)));

        // Kind yukkuri seeing stores + warm bed waits first, then skips.
        assertEquals(InspectAction.WAIT, EmptyNestBalance.inspectDen(
                new InspectInputs(false, true, true, false, false, false, false, false, 80f, 85, 70, 35, false)));
        assertEquals(InspectAction.SKIP, EmptyNestBalance.inspectDen(
                new InspectInputs(false, true, true, false, false, false, false, false, 80f, 85, 70, 35, true)));

        // Timid yukkuri seeing treasures + food + bed waits, then skips.
        assertEquals(InspectAction.WAIT, EmptyNestBalance.inspectDen(
                new InspectInputs(false, true, true, true, false, false, false, false, 80f, 50, 60, 15, false)));
        assertEquals(InspectAction.SKIP, EmptyNestBalance.inspectDen(
                new InspectInputs(false, true, true, true, false, false, false, false, 80f, 50, 60, 15, true)));

        // Bold homeless ordinary yukkuri enters despite stores and warm bed.
        assertEquals(InspectAction.ENTER, EmptyNestBalance.inspectDen(
                new InspectInputs(false, true, true, false, false, true, false, false, 60f, 40, 40, 75, false)));

        // Ordinary yukkuri with mild traces waits once and then enters when desperate for a lost home.
        assertEquals(InspectAction.WAIT, EmptyNestBalance.inspectDen(
                new InspectInputs(false, true, true, false, false, true, false, false, 60f, 50, 50, 50, false)));
        assertEquals(InspectAction.ENTER, EmptyNestBalance.inspectDen(
                new InspectInputs(false, true, true, false, false, true, false, false, 60f, 50, 50, 50, true)));
    }

    @Test
    void sealingChanceLearnsFromLossAndForgetsWhenHurriedOrSimple() {
        double base = EmptyNestBalance.sealBeforeLeaveChance(
                new SealInputs(0.8, 60, 70, 0.0, 0.0, false, 80f, 0.0, false));
        double afterNeighbor = EmptyNestBalance.sealBeforeLeaveChance(
                new SealInputs(0.8, 60, 70, 0.0, 1.0, false, 80f, 0.0, false));
        double afterOwn = EmptyNestBalance.sealBeforeLeaveChance(
                new SealInputs(0.8, 60, 70, 1.0, 0.0, false, 80f, 0.0, false));
        double hurried = EmptyNestBalance.sealBeforeLeaveChance(
                new SealInputs(0.8, 60, 70, 0.0, 0.0, true, 25f, 0.8, true));
        double simple = EmptyNestBalance.sealBeforeLeaveChance(
                new SealInputs(0.8, 60, 20, 0.0, 0.0, false, 80f, 0.0, false));
        assertTrue(afterOwn > afterNeighbor);
        assertTrue(afterNeighbor > base);
        assertTrue(hurried < base);
        assertTrue(simple < base * 0.4);
        assertEquals(0.5, EmptyNestBalance.memoryWeight(12000L, 24000L), 1e-6);
        assertEquals(0.0, EmptyNestBalance.memoryWeight(24000L, 24000L), 1e-6);
    }

    @Test
    void riskCheckUsesBothSidesNumbersAndRespectsCap() {
        double raidNerve = EmptyNestBalance.raidNerve(0.5, 45f, 45f);
        assertEquals(0.5, raidNerve, 1e-6);
        assertTrue(EmptyNestBalance.raidTooRisky(1, 2, 4, raidNerve));
        assertFalse(EmptyNestBalance.raidTooRisky(2, 2, 4, raidNerve));
        double boldScoundrel = EmptyNestBalance.evictNerve(85, 0.8, 1.0f, false);
        assertFalse(EmptyNestBalance.raidTooRisky(1, 1, 4, boldScoundrel));
        assertTrue(EmptyNestBalance.raidTooRisky(1, 4, 4, boldScoundrel));
        assertFalse(EmptyNestBalance.raidTooRisky(3, 4, 4, boldScoundrel));
    }

    @Test
    void packAmountAndPleaRespectYoungFirstAndCharacter() {
        assertEquals(0, EmptyNestBalance.packAmount(10, 4, 4, true));
        assertEquals(4, EmptyNestBalance.packAmount(10, 4, 6, false));
        assertEquals(2, EmptyNestBalance.packAmount(2, 4, 6, false));
        assertEquals(0, EmptyNestBalance.packAmount(0, 4, 6, false));
        assertTrue(EmptyNestBalance.pleadsOnLoss(20, 85, 70));
        assertFalse(EmptyNestBalance.pleadsOnLoss(85, 20, 15));
    }

    @Test
    void finding1TakeoverDiscoveryRequiresRealCueAtDen() {
        assertFalse(EmptyNestBalance.perceivesTakeoverAtDen(false, false, false));
        assertTrue(EmptyNestBalance.perceivesTakeoverAtDen(true, false, false));
        assertTrue(EmptyNestBalance.perceivesTakeoverAtDen(false, true, false));
        assertTrue(EmptyNestBalance.perceivesTakeoverAtDen(false, false, true));
    }

    @Test
    void finding2EvictionAffectsOnlyLoserAndWitnesses() {
        // Absent partner out gathering keeps its address and is unaffected.
        assertFalse(EmptyNestBalance.evictionAffectsMember(false, false, false, false, false, false));
        assertTrue(EmptyNestBalance.evictionAffectsMember(true, false, false, false, false, false));
        assertTrue(EmptyNestBalance.evictionAffectsMember(false, true, false, false, false, false));
        assertTrue(EmptyNestBalance.evictionAffectsMember(false, false, true, false, false, false));
        assertTrue(EmptyNestBalance.evictionAffectsMember(false, false, false, true, false, false));
        assertTrue(EmptyNestBalance.evictionAffectsMember(false, false, false, false, true, false));
        assertTrue(EmptyNestBalance.evictionAffectsMember(false, false, false, false, false, true));
    }

    @Test
    void finding5AtomicSlotTransferKeepsForageLoadInMouth() {
        var mouth = new CarrierSlot<String>();
        String forageLoad = "forage:apple*4";
        String habitatLoad = "habitat:apple*4";
        assertTrue(mouth.acquire(forageLoad));
        assertTrue(mouth.replace(forageLoad, habitatLoad));
        assertFalse(mouth.isEmpty());
        assertEquals(habitatLoad, mouth.contents().orElseThrow());
        assertFalse(mouth.replace(forageLoad, "habitat:other"));
    }

    @Test
    void finding6NonScoundrelPrefersOwnSiteAndRemembersLivedInDens() {
        assertTrue(EmptyNestBalance.preferOwnSiteOverInspect(false, true));
        assertFalse(EmptyNestBalance.preferOwnSiteOverInspect(true, true));
        assertFalse(EmptyNestBalance.preferOwnSiteOverInspect(false, false));
        assertEquals(EmptyNestBalance.LIVED_IN_AVOID_TICKS, EmptyNestBalance.inspectAvoidTicks("occupied"));
        assertEquals(EmptyNestBalance.LIVED_IN_AVOID_TICKS, EmptyNestBalance.inspectAvoidTicks("babies"));
        assertEquals(EmptyNestBalance.RISK_REPEAT_AVOID_TICKS, EmptyNestBalance.inspectAvoidTicks("risk"));
        assertEquals(EmptyNestBalance.SKIP_AVOID_TICKS, EmptyNestBalance.inspectAvoidTicks("traces"));
    }

    @Test
    void finding7EvictionMigrationReevaluatesFromLossMemory() {
        assertTrue(EmptyNestBalance.shouldRetryEvictionMigration(true, true, true, true, 5000L, 4000L, 6000L));
        // Panicking/sleeping, already housed, before retry, after arriving at a new site, or expired memory all stay quiet.
        assertFalse(EmptyNestBalance.shouldRetryEvictionMigration(true, true, false, true, 5000L, 4000L, 6000L));
        assertFalse(EmptyNestBalance.shouldRetryEvictionMigration(false, true, true, true, 5000L, 4000L, 6000L));
        assertFalse(EmptyNestBalance.shouldRetryEvictionMigration(true, true, true, false, 5000L, 4000L, 6000L));
        assertFalse(EmptyNestBalance.shouldRetryEvictionMigration(true, true, true, true, 5000L, 5001L, 6000L));
        assertFalse(EmptyNestBalance.shouldRetryEvictionMigration(true, true, true, true, 5000L, 4000L, 5000L + EmptyNestBalance.EVICTED_AVOID_TICKS));
    }

    @Test
    void repairAKeepKinBedSlotAndReclaimOwnFamilyDen() {
        // Kin/mate keeps an existing valid bed slot across takeover; winner is re-claimed fresh, strangers and dead bodies are dropped.
        assertTrue(EmptyNestBalance.keepResidentOnTakeOver(false, true, false, true));
        assertFalse(EmptyNestBalance.keepResidentOnTakeOver(true, true, false, true));
        assertFalse(EmptyNestBalance.keepResidentOnTakeOver(false, false, false, true));
        assertFalse(EmptyNestBalance.keepResidentOnTakeOver(false, true, true, true));
        assertFalse(EmptyNestBalance.keepResidentOnTakeOver(false, true, false, false));

        // Displaced returning member settles again only when unsealed, non-empty, no intruder, and every resident is kin/mate.
        assertTrue(EmptyNestBalance.reclaimOwnFamilyDen(true, false, true, false, true));
        assertFalse(EmptyNestBalance.reclaimOwnFamilyDen(false, false, true, false, true));
        assertFalse(EmptyNestBalance.reclaimOwnFamilyDen(true, true, true, false, true));
        assertFalse(EmptyNestBalance.reclaimOwnFamilyDen(true, false, false, false, true));
        assertFalse(EmptyNestBalance.reclaimOwnFamilyDen(true, false, true, true, true));
        assertFalse(EmptyNestBalance.reclaimOwnFamilyDen(true, false, true, false, false));
    }

    @Test
    void coldBoostsSealingEspeciallyWithYoung() {
        var in = new SealInputs(0.8, 60, 70, 0.0, 0.0, false, 80f, 0.0, true);
        double mild = EmptyNestBalance.sealBeforeLeaveChance(in);
        double cold = EmptyNestBalance.sealBeforeLeaveChance(in, true, false);
        double coldYoung = EmptyNestBalance.sealBeforeLeaveChance(in, true, true);
        assertTrue(cold > mild);
        assertTrue(coldYoung > cold);
    }

    @Test
    void repairBUngroupedCoupleWaitsForAbsentKinAtOldDen() {
        assertTrue(EmptyNestBalance.isUnawareKinAtOldDen(false, true, true, true, true));
        assertFalse(EmptyNestBalance.isUnawareKinAtOldDen(true, true, true, true, true));
        assertFalse(EmptyNestBalance.isUnawareKinAtOldDen(false, false, true, true, true));
        assertFalse(EmptyNestBalance.isUnawareKinAtOldDen(false, true, false, true, true));
        assertFalse(EmptyNestBalance.isUnawareKinAtOldDen(false, true, true, false, true));
        assertFalse(EmptyNestBalance.isUnawareKinAtOldDen(false, true, true, true, false));
    }
}
