package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PairingWishTest {
    private static final Temperament WARM_BOLD = new Temperament(50, 85, 80, 85, 40);
    private static final Temperament SHY_PATIENT = new Temperament(50, 45, 15, 50, 85);

    @Test
    void pairedAdultsKeepBaseWhenParentingWhileCalmChildlessCouplesAndSinglesRise() {
        assertEquals(PairingWish.BASE_COURT_DESIRE, PairingWish.courtDesire(false, true, true, 100f, WARM_BOLD, 80), 1e-6);
        assertTrue(PairingWish.courtDesire(false, false, false, 0f, SHY_PATIENT, 30) >= 54.0);
        assertTrue(PairingWish.courtDesire(false, false, true, 100f, WARM_BOLD, 80) <= 58.0);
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
    void homelessFedPairMayPartnerWithNoBroodAndEstablishedCoupleNeverReIntros() {
        // Homeless or >8-block nests block conception under main's nest rule, while arranged/tryst/<=8 blocks allow it.
        assertFalse(PairingWish.mayConceive(false, false, false, 0.0));
        assertFalse(PairingWish.mayConceive(false, false, true, 65.0));
        assertTrue(PairingWish.mayConceive(false, false, true, 64.0));
        assertTrue(PairingWish.mayConceive(true, false, false, Double.POSITIVE_INFINITY));
        assertTrue(PairingWish.mayConceive(false, true, false, Double.POSITIVE_INFINITY));

        // Homeless unpaired singles become partners with no brood; established couples never trigger newlyPaired again.
        assertTrue(PairingWish.shouldPair(false, false, false));
        assertFalse(PairingWish.shouldPair(false, true, false));
        assertFalse(PairingWish.shouldPair(false, false, true));
        assertFalse(PairingWish.shouldPair(true, false, false));
    }

    @Test
    void pairingFocusWeighsDownLeisureJoinAndSumoWithoutBlockingOrTouchingParents() {
        assertEquals(0.0, PairingWish.focus(false, false, true, 100f, WARM_BOLD), 1e-6);
        assertEquals(0.0, PairingWish.focus(true, true, true, 100f, WARM_BOLD), 1e-6);
        assertEquals(78.0, PairingWish.dampDistraction(78.0, 0.0), 1e-6);

        double keen = PairingWish.focus(true, false, false, 5f, WARM_BOLD);
        double shy = PairingWish.focus(true, false, false, 0f, SHY_PATIENT);
        double hot = PairingWish.focus(true, false, true, 80f, WARM_BOLD);
        assertTrue(shy > 0.5 && keen > shy && hot > keen && hot <= 1.0);

        double dampedJoin = PairingWish.dampDistraction(78.0, keen);
        double dampedLeisure = PairingWish.dampDistraction(25.0, keen);
        double dampedSumo = PairingWish.dampDistraction(40.0, keen);
        assertTrue(dampedJoin > 0.0 && dampedJoin < 45.0, "dampedJoin=" + dampedJoin);
        assertTrue(dampedLeisure > 0.0 && dampedLeisure < 15.0, "dampedLeisure=" + dampedLeisure);
        assertTrue(dampedSumo > 0.0 && dampedSumo < 20.0, "dampedSumo=" + dampedSumo);
        // Even at full focus, ordinary activities remain > 0 (weighing, never a hard ban).
        assertTrue(PairingWish.dampDistraction(40.0, 1.0) > 0.0);
        // Mild boredom (30..45) waits while focused on pairing, while paired/unfocused stays at 30 and truly bored adults still sing.
        assertEquals(30.0, PairingWish.leisureBoredomFloor(30.0, 0.0), 1e-6);
        assertTrue(PairingWish.leisureBoredomFloor(30.0, keen) > 45.0);
        assertEquals(52.0, PairingWish.leisureBoredomFloor(30.0, 1.0), 1e-6);
        // Single adults warm up sooner to a suitable peer while unfocused/paired adults keep their normal affection threshold.
        assertEquals(23, PairingWish.nuzzleAffectionFloor(23, 0.0));
        assertTrue(PairingWish.nuzzleAffectionFloor(23, keen) < 16 && PairingWish.nuzzleAffectionFloor(23, keen) >= 8);
        assertTrue(PairingWish.nuzzleAffectionFloor(40, shy) < 40);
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
