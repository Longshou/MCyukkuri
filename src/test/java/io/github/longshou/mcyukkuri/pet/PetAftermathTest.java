package io.github.longshou.mcyukkuri.pet;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PetAftermathTest {
    @Test
    void shamelessLowControlPetShrugsOffToiletAccidentWithoutWithdrawing() {
        var shameless = new PetAftermath.Subject(15, 20, 40, 80, 101L);
        var res = PetAftermath.assess(PetAftermath.Kind.TOILET, shameless);
        assertTrue(res.shameless());
        assertFalse(res.withdraws());
        assertTrue(res.lengthTicks() <= 450, "shameless shrug should be short, got " + res.lengthTicks());
        assertEquals(2, res.startRung());
    }

    @Test
    void selfControlledAttachedPetWithdrawsInShameAfterToiletAccident() {
        var ashamed = new PetAftermath.Subject(75, 80, 65, 30, 202L);
        var res = PetAftermath.assess(PetAftermath.Kind.TOILET, ashamed);
        assertFalse(res.shameless());
        assertTrue(res.withdraws());
        assertTrue(res.lengthTicks() >= 1200, "ashamed aftermath should linger, got " + res.lengthTicks());
        assertEquals(1, res.startRung());
        assertTrue(res.power() >= 0.25f);
    }

    @Test
    void pickyRefusalSplitsSulkingTemperamentFromGentlePet() {
        var huffy = new PetAftermath.Subject(20, 50, 15, 75, 303L);
        var gentle = new PetAftermath.Subject(85, 30, 85, 45, 303L);
        var huffyRes = PetAftermath.assess(PetAftermath.Kind.PICKY, huffy);
        var gentleRes = PetAftermath.assess(PetAftermath.Kind.PICKY, gentle);
        assertTrue(huffyRes.sulk());
        assertTrue(huffyRes.withdraws());
        assertTrue(huffyRes.lengthTicks() > gentleRes.lengthTicks());
        assertFalse(gentleRes.sulk());
        assertFalse(gentleRes.withdraws());
    }

    @Test
    void intervalCutoffsStayWithinBoundsAcrossSeeds() {
        for (long seed = 0; seed < 30; seed++) {
            var mid = new PetAftermath.Subject(45, 35, 50, 50, seed);
            var toilet = PetAftermath.assess(PetAftermath.Kind.TOILET, mid);
            assertTrue(toilet.power() > 0f && toilet.power() <= 0.5f);
            assertTrue(toilet.lengthTicks() >= 320 && toilet.lengthTicks() <= 2200);
        }
    }

    @Test
    void teaseMissStartsMildSideTearyGriefWithoutWithdrawal() {
        var subject = new PetAftermath.Subject(15, 80, 60, 75, 404L);
        var res = PetAftermath.assess(PetAftermath.Kind.TEASE_MISS, subject);
        assertFalse(res.shameless());
        assertFalse(res.withdraws());
        assertFalse(res.sulk());
        assertEquals(1, res.startRung());
        assertTrue(res.power() >= 0.24f && res.power() <= 0.42f);
        assertTrue(res.lengthTicks() >= 600 && res.lengthTicks() <= 1100);
    }
}
