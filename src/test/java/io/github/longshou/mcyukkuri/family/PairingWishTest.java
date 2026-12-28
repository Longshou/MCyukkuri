package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PairingWishTest {
    private static final Temperament WARM_BOLD = new Temperament(50, 85, 80, 85, 40);
    private static final Temperament SHY_PATIENT = new Temperament(50, 45, 15, 50, 85);

    @Test
    void pairedAdultsKeepExactBaseWeightWhileSingleAdultsGetAStrongOrdinaryWeight() {
        assertEquals(PairingWish.BASE_COURT_DESIRE, PairingWish.courtDesire(false, false, true, 100f, WARM_BOLD, 80), 1e-6);
        assertEquals(0.0, PairingWish.greetBonus(false, false, true, 100f, WARM_BOLD), 1e-6);
        assertEquals(0.0, PairingWish.stayNearScore(false, false, true, 100f, WARM_BOLD, 80), 1e-6);

        double singleCool = PairingWish.courtDesire(true, false, false, 10f, SHY_PATIENT, 12);
        double singleKeen = PairingWish.courtDesire(true, false, true, 90f, WARM_BOLD, 60);
        assertTrue(singleCool > PairingWish.BASE_COURT_DESIRE);
        assertTrue(singleKeen > singleCool);
        // Always strictly below parental feeding (68) / urgent needs.
        assertTrue(singleKeen < 68.0);
        // Night dwellers (no pentUp/heat) still carry the pairing wish.
        assertTrue(PairingWish.courtDesire(true, false, false, 0f, WARM_BOLD, 20) > PairingWish.BASE_COURT_DESIRE);
        assertTrue(PairingWish.greetBonus(true, false, false, 0f, WARM_BOLD) > 0.0);
        assertTrue(PairingWish.stayNearScore(true, false, false, 0f, WARM_BOLD, 20) > 0.0);
    }

    @Test
    void widowedParentWithDependentYoungStaysUnderCareOffers() {
        double parentCourt = PairingWish.courtDesire(true, true, true, 100f, WARM_BOLD, 100);
        assertTrue(parentCourt < 50.0 && parentCourt < 40.0, "parentCourt=" + parentCourt);
        assertEquals(0.0, PairingWish.stayNearScore(true, true, true, 100f, WARM_BOLD, 100), 1e-6);
        assertTrue(PairingWish.greetBonus(true, true, true, 100f, WARM_BOLD)
                < PairingWish.greetBonus(true, false, true, 100f, WARM_BOLD));
    }

    @Test
    void greetAndStayNearScaleWithWishAndStayBelowGreetingReply() {
        double greet = PairingWish.greetBonus(true, false, true, 80f, WARM_BOLD);
        double stay = PairingWish.stayNearScore(true, false, true, 80f, WARM_BOLD, 40);
        assertTrue(greet > 18.0 && greet <= 34.0);
        assertTrue(stay > 26.0 && stay <= 44.0);
        // Base greet (<= 30) + bonus stays below answerWant() (72).
        assertTrue(30.0 + greet < 72.0);
    }

    @Test
    void refusalPauseLastsDaysAndShiftsWithCharacter() {
        long eager = PairingWish.refusalPauseTicks(WARM_BOLD);
        long shy = PairingWish.refusalPauseTicks(SHY_PATIENT);
        assertTrue(eager >= PairingWish.REFUSAL_MIN_TICKS && eager < shy);
        assertTrue(shy <= PairingWish.REFUSAL_MAX_TICKS);
        assertTrue(PairingWish.refusalSorrow(WARM_BOLD) > PairingWish.refusalSorrow(SHY_PATIENT));
    }
}
