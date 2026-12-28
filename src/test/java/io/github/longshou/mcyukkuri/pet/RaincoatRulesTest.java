package io.github.longshou.mcyukkuri.pet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.RainShelter;
import org.junit.jupiter.api.Test;

class RaincoatRulesTest {
    private static Temperament traits(int boldness, int friendliness, int selfControl, int intelligence, int attachment) {
        return new Temperament(intelligence, friendliness, boldness, attachment, selfControl);
    }

    @Test void refusesWrongStageDuplicateSwaddleAndUnsettledBody() {
        assertNull(RaincoatRules.canWear(true, false, false, false));
        assertEquals("already", RaincoatRules.canWear(true, false, true, false));
        assertEquals("swaddled", RaincoatRules.canWear(true, true, false, false));
        assertEquals("too_young", RaincoatRules.canWear(false, false, false, false));
        assertEquals("not_calm", RaincoatRules.canWear(true, false, false, true));
    }

    @Test void cleverTimidAttachedMotherAsksEarlierAndMoreOftenThanBoldStoicMother() {
        var careful = traits(15, 60, 40, 90, 90);
        var boldStoic = traits(90, 50, 90, 15, 15);
        assertTrue(RaincoatRules.askLead(careful) > RaincoatRules.askLead(boldStoic));
        assertTrue(RaincoatRules.askLead(careful) <= RaincoatRules.ASK_LEAD_MIN + RaincoatRules.ASK_LEAD_SPAN);
        assertTrue(RaincoatRules.askLead(boldStoic) >= RaincoatRules.ASK_LEAD_MIN);
        assertTrue(RaincoatRules.askEvery(careful) < RaincoatRules.askEvery(boldStoic));
        assertTrue(RaincoatRules.askEvery(careful) >= RaincoatRules.ASK_EVERY_MIN);
        assertTrue(RaincoatRules.askEvery(boldStoic) <= RaincoatRules.ASK_EVERY_MIN + RaincoatRules.ASK_EVERY_SPAN);
    }

    @Test void asksOnlyForLiveBroodWithinLeadWindowWhileWearingCoat() {
        var avg = traits(50, 50, 50, 50, 50);
        int lead = RaincoatRules.askLead(avg);
        assertFalse(RaincoatRules.shouldAskBirthHelp(false, true, 0, avg));
        assertFalse(RaincoatRules.shouldAskBirthHelp(true, false, 0, avg));
        assertFalse(RaincoatRules.shouldAskBirthHelp(true, true, lead + 1, avg));
        assertTrue(RaincoatRules.shouldAskBirthHelp(true, true, lead, avg));
        assertTrue(RaincoatRules.shouldAskBirthHelp(true, true, 0, avg));
        assertTrue(RaincoatRules.shouldAskBirthHelp(true, true, -20, avg));
    }

    @Test void rainFlightFallsAwayWithWetnessAndIgnoresDarkeningSkyInCoat() {
        float tol = RainShelter.tolerance(50, 50);
        assertFalse(RaincoatRules.fleesRain(true, 0f, tol, true));
        assertFalse(RaincoatRules.fleesRain(true, tol - 0.1f, tol, true));
        assertTrue(RaincoatRules.fleesRain(true, tol + 1f, tol, false));
        assertTrue(RaincoatRules.fleesRain(false, 0f, tol, true));
        double wetDrive = RainShelter.coverDesire(40f, tol, 1f, false, 90f, 0, 50, true);
        double dampDrive = RainShelter.coverDesire(10f, tol, 1f, false, 90f, 0, 50, true);
        assertTrue(wetDrive > dampDrive);
    }

    @Test void crushDamageHurtsNewbornWithoutKilling() {
        assertEquals(2f, RaincoatRules.crushDamage(4f, 4f));
        assertEquals(3f, RaincoatRules.crushDamage(6f, 6f));
        assertEquals(2f, RaincoatRules.crushDamage(3f, 3f));
        assertEquals(1f, RaincoatRules.crushDamage(2f, 2f));
        assertEquals(0f, RaincoatRules.crushDamage(1f, 4f));
    }

    @Test void matingIsBlockedWheneverEitherPartnerWearsRaincoat() {
        assertTrue(RaincoatRules.canMate(false, false));
        assertFalse(RaincoatRules.canMate(true, false));
        assertFalse(RaincoatRules.canMate(false, true));
        assertFalse(RaincoatRules.canMate(true, true));
    }

    @Test void urgentUncoatPreemptsCasualRequestsRepeatsWithoutResetAndDelaysReopen() {
        assertEquals(RaincoatRules.UncoatAction.OPEN, RaincoatRules.uncoatAction(false, false, false));
        assertEquals(RaincoatRules.UncoatAction.REPEAT_VOICE, RaincoatRules.uncoatAction(true, true, false));
        assertEquals(RaincoatRules.UncoatAction.PREEMPT, RaincoatRules.uncoatAction(true, false, true));
        assertEquals(RaincoatRules.UncoatAction.SKIP, RaincoatRules.uncoatAction(true, false, false));
        var careful = traits(15, 60, 40, 90, 90);
        var boldStoic = traits(90, 50, 90, 15, 15);
        long now = 1200L;
        assertEquals(now + RaincoatRules.askEvery(careful), RaincoatRules.nextUncoatAt(now, careful));
        assertTrue(RaincoatRules.nextUncoatAt(now, careful) < RaincoatRules.nextUncoatAt(now, boldStoic));
    }
}
