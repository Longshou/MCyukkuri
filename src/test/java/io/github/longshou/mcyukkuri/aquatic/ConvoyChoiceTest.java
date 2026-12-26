package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.aquatic.ConvoyChoice.Choice;
import io.github.longshou.mcyukkuri.aquatic.ConvoyChoice.Refusal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConvoyChoiceTest {
    private static Choice choose(int boldness, int attachment, double energy, boolean needy, boolean convoyOk, boolean squeezeOk, Choice previous) {
        return ConvoyChoice.choose(boldness, attachment, energy, .5, needy, convoyOk, squeezeOk, previous);
    }

    @Test void aBoldDetachedRestedYoungPaddlesItsOwnHatEvenWhenMotherHasRoom() {
        assertEquals(Choice.CONVOY, choose(85, 10, 90, false, true, true, null));
    }

    @Test void anAttachedTimidTiredYoungSqueezesOntoMothersBoat() {
        assertEquals(Choice.SQUEEZE, choose(10, 90, 35, true, true, true, null));
    }

    @Test void theSameYoungChoosesByItsStatsNotByTheHull() {
        // identical hull, two young: the stats alone split them
        assertNotEquals(choose(85, 10, 90, false, true, true, null), choose(10, 90, 35, true, true, true, null));
    }

    @Test void aYoungThatCannotConvoySqueezesWhenItCanAndStaysWhenItCannot() {
        assertEquals(Choice.SQUEEZE, choose(85, 10, 90, false, false, true, null));
        assertEquals(Choice.STAY, choose(85, 10, 90, false, false, false, null));
    }

    @Test void aTimidYoungMotherCannotCarryStaysAshoreAndABoldOneConvoys() {
        assertTrue(ConvoyChoice.convoyScore(10, 90, 40, .5) < ConvoyChoice.CONVOY_MIN);
        assertEquals(Choice.STAY, choose(10, 90, 40, false, true, false, null));
        assertTrue(ConvoyChoice.convoyScore(80, 40, 80, .5) >= ConvoyChoice.CONVOY_MIN);
        assertEquals(Choice.CONVOY, choose(80, 40, 80, false, true, false, null));
    }

    @Test void aTieKeepsTheEarlierChoice() {
        // boldness 80, attachment 80, energy 55, needy: both scores are .6
        assertEquals(ConvoyChoice.convoyScore(80, 80, 55, .5), ConvoyChoice.squeezeScore(80, 80, 55, true), 1e-9);
        assertEquals(Choice.CONVOY, choose(80, 80, 55, true, true, true, Choice.CONVOY));
        assertEquals(Choice.SQUEEZE, choose(80, 80, 55, true, true, true, null));
    }

    @Test void theLeashRunsFromThreeToSixBlocksWithBoldness() {
        assertEquals(3, ConvoyChoice.leash(0), 1e-9);
        assertEquals(4.5, ConvoyChoice.leash(50), 1e-9);
        assertEquals(6, ConvoyChoice.leash(100), 1e-9);
    }

    @Test void aStayFromNotOnBankHoldsMidHopAndReopensOnTheBank() {
        assertFalse(ConvoyChoice.reopen(Choice.STAY, Refusal.NOT_ON_BANK, 1, Refusal.NOT_ON_BANK, 1));
        assertFalse(ConvoyChoice.reopen(Choice.STAY, Refusal.NOT_ON_BANK, 1, Refusal.NOT_ON_BANK, 2));
        assertTrue(ConvoyChoice.reopen(Choice.STAY, Refusal.NOT_ON_BANK, 1, Refusal.NONE, 1));
        assertTrue(ConvoyChoice.reopen(Choice.STAY, Refusal.NOT_ON_BANK, 1, Refusal.HULL_REFUSED, 1));
    }

    @Test void aStayFromHullRefusalHoldsUntilTheLoadFactChanges() {
        assertFalse(ConvoyChoice.reopen(Choice.STAY, Refusal.HULL_REFUSED, 2, Refusal.HULL_REFUSED, 2));
        assertTrue(ConvoyChoice.reopen(Choice.STAY, Refusal.HULL_REFUSED, 2, Refusal.HULL_REFUSED, 1));
        assertTrue(ConvoyChoice.reopen(Choice.STAY, Refusal.HULL_REFUSED, 2, Refusal.NONE, 2));
        assertTrue(ConvoyChoice.reopen(Choice.STAY, Refusal.HULL_REFUSED, 2, Refusal.NOT_ON_BANK, 2));
    }

    @Test void convoyAndSqueezeHoldForTheWholeOuting() {
        assertFalse(ConvoyChoice.reopen(Choice.CONVOY, Refusal.NOT_ON_BANK, 1, Refusal.NONE, 1));
        assertFalse(ConvoyChoice.reopen(Choice.SQUEEZE, Refusal.NONE, 1, Refusal.NOT_ON_BANK, 1));
        assertFalse(ConvoyChoice.reopen(Choice.SQUEEZE, Refusal.NONE, 1, Refusal.HULL_REFUSED, 2));
        assertFalse(ConvoyChoice.reopen(Choice.STAY, Refusal.NONE, 1, Refusal.NONE, 1));
    }

    @Test void calmDuskKeepsAnAfloatConvoyTogetherButStopsABankLaunchAndNonBoatSpecies() {
        assertFalse(ConvoyChoice.canStayAfloat(false, true, false, false, false, 80, 80, 30, 40));
        assertFalse(ConvoyChoice.canStayAfloat(false, true, false, false, true, 80, 80, 30, 40));
        assertFalse(ConvoyChoice.canStayAfloat(true, true, false, true, false, 80, 80, 30, 40));
        assertTrue(ConvoyChoice.canStayAfloat(true, true, false, true, true, 80, 80, 30, 40));
        assertTrue(ConvoyChoice.canStayAfloat(true, true, false, true, true, 10, 80, 30, 40));
        assertFalse(ConvoyChoice.canStayAfloat(true, true, false, false, true, 10, 80, 30, 40));
        assertFalse(ConvoyChoice.canStayAfloat(true, true, true, true, true, 80, 80, 30, 40));
        assertFalse(ConvoyChoice.canStayAfloat(true, true, false, true, true, 80, 35, 30, 40));
    }
}
