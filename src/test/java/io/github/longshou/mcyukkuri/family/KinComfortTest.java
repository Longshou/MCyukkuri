package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class KinComfortTest {
    @Test void aYoungThatDoesNotClingNeverComes() {
        assertEquals(0f, KinComfort.eagerness(25, 90, 0), 1e-6);
        assertEquals(-1, KinComfort.hesitation(KinComfort.eagerness(25, 90, 0), 1, 1));
    }

    @Test void theClingingBoldYoungComesSoonestAndTheTimidOneSlower() {
        float bold = KinComfort.eagerness(90, 60, .2f), timid = KinComfort.eagerness(90, 20, .2f);
        assertTrue(bold > timid && timid > 0);
        int soon = KinComfort.hesitation(bold, 0, .35f), late = KinComfort.hesitation(timid, 0, .35f);
        assertTrue(soon < late, soon + " vs " + late);
        assertTrue(soon >= 20 && late <= 1000);
    }

    @Test void theOlderTheYoungTheLessItClings() {
        assertTrue(KinComfort.eagerness(90, 60, 0) > KinComfort.eagerness(90, 60, 1));
    }

    @Test void aParentThatDreadsTheOwnerAndAHarderDisciplineDrawTheYoungInSooner() {
        float e = KinComfort.eagerness(80, 40, .3f);
        assertTrue(KinComfort.hesitation(e, .9, .35f) < KinComfort.hesitation(e, 0, .35f));
        assertTrue(KinComfort.hesitation(e, 0, .8f) < KinComfort.hesitation(e, 0, .3f));
    }

    @Test void aWaitServedIsNotServedAgainAndAShutWayOpensOnlyWithAChange() {
        assertTrue(KinComfort.holdsBack(-1, 9999, false, () -> true));
        assertTrue(KinComfort.holdsBack(400, 399, false, () -> true));
        assertFalse(KinComfort.holdsBack(400, 400, false, () -> false));
        // However long it is shut in, time alone does not send it again; the change does, at once.
        assertTrue(KinComfort.holdsBack(400, 100_000, true, () -> false));
        assertFalse(KinComfort.holdsBack(400, 401, true, () -> true));
    }

    @Test void theCloserTheParentAndYoungTheFasterTheEmbraceHealsTheParent() {
        assertEquals(3, KinComfort.rate(KinComfort.warmth(30, 30)));
        assertEquals(5, KinComfort.rate(KinComfort.warmth(95, 85)));
        assertTrue(KinComfort.rate(KinComfort.warmth(90, 40)) < KinComfort.rate(KinComfort.warmth(90, 90)));
    }
}
