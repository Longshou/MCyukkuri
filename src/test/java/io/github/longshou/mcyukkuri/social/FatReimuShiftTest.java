package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.dialogue.DialogueStyle;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.status.Identity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FatReimuShiftTest {
    private static Temperament shifted(int i, int f, int b, int a, int sc, double fatness) {
        return new Temperament(
                FatReimuShift.apply(Trait.INTELLIGENCE, i, fatness, f),
                FatReimuShift.apply(Trait.FRIENDLINESS, f, fatness, f),
                FatReimuShift.apply(Trait.BOLDNESS, b, fatness, f),
                FatReimuShift.apply(Trait.ATTACHMENT, a, fatness, f),
                FatReimuShift.apply(Trait.SELF_CONTROL, sc, fatness, f));
    }

    @Test
    void zeroFatnessLeavesEveryAxisUnchanged() {
        var t = shifted(60, 85, 35, 80, 70, 0.0);
        assertEquals(new Temperament(60, 85, 35, 80, 70), t);
        assertEquals(0.0, FatReimuShift.strength(0.0, 50));
        assertEquals(0.0, FatReimuShift.strength(-0.5, 50));
    }

    @Test
    void temperShiftsGraduallyWithFatness() {
        var prev = shifted(50, 50, 50, 50, 50, 0.0);
        for (double fat : new double[]{0.25, 0.5, 0.75, 1.0}) {
            var cur = shifted(50, 50, 50, 50, 50, fat);
            assertEquals(50, cur.intelligence());
            assertTrue(cur.friendliness() <= prev.friendliness(), "friendliness at " + fat);
            assertTrue(cur.selfControl() <= prev.selfControl(), "selfControl at " + fat);
            assertTrue(cur.attachment() <= prev.attachment(), "attachment at " + fat);
            assertTrue(cur.boldness() >= prev.boldness(), "boldness at " + fat);
            assertTrue(cur.selfish() >= prev.selfish(), "selfish at " + fat);
            assertTrue(cur.caring() <= prev.caring(), "caring at " + fat);
            prev = cur;
        }
        assertTrue(prev.friendliness() < 20);
        assertTrue(prev.selfControl() < 20);
        assertTrue(prev.is(Gate.HARSH));
        assertTrue(prev.is(Gate.SELFISH));
        assertTrue(prev.is(Gate.GREEDY));
        assertTrue(prev.cocky() >= 0.9);
        assertTrue(DialogueStyle.preferences(prev, Identity.WILD_FAMILY, false, false, false, 10f, "reimu").contains("cocky"));
    }

    @Test
    void kindReimuShiftsLessThanAverageButClearlyShows() {
        var kindThin = shifted(50, 85, 50, 85, 70, 0.0);
        var kindFat = shifted(50, 85, 50, 85, 70, 1.0);
        var avgThin = shifted(50, 50, 50, 50, 50, 0.0);
        var avgFat = shifted(50, 50, 50, 50, 50, 1.0);

        int kindDrop = kindThin.friendliness() - kindFat.friendliness();
        int avgDrop = avgThin.friendliness() - avgFat.friendliness();
        assertTrue(kindDrop >= 20, "kind drop should show: " + kindDrop);
        assertTrue(kindDrop < avgDrop, "kind drop should stay smaller than average: " + kindDrop + " vs " + avgDrop);
        assertTrue(kindFat.caring() < kindThin.caring());
        assertTrue(kindFat.selfish() > kindThin.selfish());
        assertTrue(kindFat.boldness() > kindThin.boldness());
        assertTrue(kindFat.patient() < kindThin.patient());
        assertFalse(kindFat.is(Gate.GREEDY), "tender fat Reimu stays softer than average");
    }

    @Test
    void shiftedHelpProbabilityMakesFatMotherWorseYetStillNotZero() {
        var avgFat = shifted(50, 50, 50, 50, 50, 1.0);
        double normalUrgent = Math.clamp(0.10 + 0.008 * 50 + 0.20, 0.05, 0.95);
        double fatUrgent = Math.clamp(0.10 + 0.008 * avgFat.friendliness() + 0.20, 0.05, 0.95);
        assertTrue(fatUrgent < normalUrgent - 0.25);
        assertTrue(fatUrgent >= 0.30, "floor leaves occasional urgent feeding");
    }

    @Test
    void clampsInsideFormBoundsAndLeavesThinRestoreExact() {
        assertEquals(0, FatReimuShift.apply(Trait.FRIENDLINESS, 5, 1.0, 5));
        assertEquals(0, FatReimuShift.apply(Trait.SELF_CONTROL, 10, 1.0, 5));
        assertEquals(100, FatReimuShift.apply(Trait.BOLDNESS, 90, 1.0, 5));
        assertEquals(85, FatReimuShift.apply(Trait.FRIENDLINESS, 85, 0.0, 85));
        assertEquals(70, FatReimuShift.apply(Trait.SELF_CONTROL, 70, 0.0, 85));
    }

    @Test
    void resolvedNonDeibuAdultNeverKeepsFatTemperAndPendingHoldsFull() {
        assertEquals(0.0, FatReimuShift.fatness(false, true, true, true, true, 24_000, 24_000));
        assertEquals(1.0, FatReimuShift.fatness(true, true, false, true, false, 0, 24_000));
        assertEquals(1.0, FatReimuShift.fatness(true, false, true, true, false, 0, 24_000));
        assertEquals(0.0, FatReimuShift.fatness(true, false, false, true, false, 24_000, 24_000));
        assertEquals(0.0, FatReimuShift.fatness(true, false, false, true, true, 24_000, 24_000));
        assertEquals(0.0, FatReimuShift.fatness(true, false, false, false, false, 12_000, 24_000));
        assertEquals(0.5, FatReimuShift.fatness(true, false, false, false, true, 12_000, 24_000), 1e-9);
    }

    @Test
    void singleDipResetsQualificationExposureButFadesTemperGradually() {
        int max = 24_000;
        int exposure = FatReimuShift.stepExposure(max - 1, true, max);
        int temper = FatReimuShift.stepTemper(max - 1, true, max);
        assertEquals(max, exposure);
        assertEquals(max, temper);

        exposure = FatReimuShift.stepExposure(exposure, false, max);
        temper = FatReimuShift.stepTemper(temper, false, max);
        assertEquals(0, exposure);
        assertEquals(max - 1, temper);
        assertEquals((max - 1) / (double) max, FatReimuShift.fatness(true, false, false, false, true, temper, max), 1e-9);

        temper = FatReimuShift.stepTemper(1, false, max);
        assertEquals(0, temper);
        assertEquals(0, FatReimuShift.stepTemper(0, false, max));
    }
}
