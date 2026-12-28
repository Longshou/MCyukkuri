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
        assertEquals(PairingWish.BASE_COURT_DESIRE, PairingWish.courtDesire(false, true, 100f, WARM_BOLD, 80), 1e-6);
        assertEquals(0.0, PairingWish.greetBonus(false, true, 100f, WARM_BOLD), 1e-6);
        assertEquals(0.0, PairingWish.stayNearScore(false, true, 100f, WARM_BOLD, 80), 1e-6);

        double singleCool = PairingWish.courtDesire(true, false, 10f, SHY_PATIENT, 12);
        double singleKeen = PairingWish.courtDesire(true, true, 90f, WARM_BOLD, 60);
        assertTrue(singleCool > PairingWish.BASE_COURT_DESIRE);
        assertTrue(singleKeen > singleCool);
        // Always strictly below parental feeding (68) / urgent needs.
        assertTrue(singleKeen < 68.0);
    }

    @Test
    void greetAndStayNearScaleWithWishAndStayBelowGreetingReply() {
        double greet = PairingWish.greetBonus(true, true, 80f, WARM_BOLD);
        double stay = PairingWish.stayNearScore(true, true, 80f, WARM_BOLD, 40);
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
