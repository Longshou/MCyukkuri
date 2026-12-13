package io.github.longshou.mcyukkuri.family;

import static io.github.longshou.mcyukkuri.family.KinSightingMath.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class KinSightingMathTest {
    @Test void aSightingInsideOrOutsideTheHomeIsAtHomeOrNot() {
        assertTrue(placesAtHome(true, false, 9, Double.NaN, false));
        assertFalse(placesAtHome(false, false, 25, 16, true), "out in the yard she is not at home, whatever she was before");
    }

    @Test void onTheDoorstepTheWayShesHeadingDecides() {
        assertTrue(placesAtHome(false, true, 1, 4, false), "outside and nearer the door than before: coming in");
        assertFalse(placesAtHome(false, true, 4, 1, true), "outside and farther from the door: going away");
        assertFalse(placesAtHome(true, true, 1, 4, true), "inside and nearer the door than before: going out");
        assertTrue(placesAtHome(true, true, 4, 1, false), "inside and farther from the door: going deeper in");
    }

    @Test void aStandStillOnTheDoorstepKeepsWhatItBelieved() {
        assertTrue(placesAtHome(false, true, 1, 1.01, true), "outside, still: the earlier belief");
        assertFalse(placesAtHome(false, true, 1, 1.01, false));
        assertTrue(placesAtHome(true, true, 1, 1.01, false), "standing inside is at home");
    }

    @Test void onTheDoorstepWithNoSightingBeforeItItIsJustInsideOrOut() {
        assertTrue(placesAtHome(true, true, 1, Double.NaN, false));
        assertFalse(placesAtHome(false, true, 1, Double.NaN, true));
    }

    @Test void aYoungNearHomeIsNotLostFromAMotherItPlacesThere() {
        assertFalse(expectsAway(false, true, true), "last saw her at home, itself at the door: it knows where she is");
        assertTrue(expectsAway(false, true, false), "far from the door the same memory does not help: it is lost");
        assertTrue(expectsAway(false, false, true), "it saw her leave: it expects her, so it is lost");
        assertFalse(expectsAway(true, false, false), "only one it knows is gone is not expected");
    }

    @Test void deathIsKnownOnlyThroughItsOwnMemory() {
        assertFalse(gone(false, false, false), "a death nobody perceived does not make her gone");
        assertTrue(gone(false, true, false), "it came upon the remains or saw her die");
        assertTrue(gone(false, false, true), "it gave up searching");
        assertFalse(gone(true, true, true), "she is in sight now");
    }

    @Test void aFatherDeadBeforeTheBirthIsSearchedForOnceTheMotherIsGone() {
        assertFalse(presumesUnseen(false, false), "while the mother is alive to its knowledge it does not look to the father it never saw");
        assertTrue(presumesUnseen(false, true), "the mother confirmed gone: the unseen father becomes the one it looks to");
        assertTrue(presumesUnseen(false, true), "a sole recorded caregiver (no others) is looked to at once");
        assertFalse(presumesUnseen(true, true), "one it already has a memory of is not created again");
        // the search that follows ends as for any kin: giving up (moved on) makes him gone, and it never needs his death in a ledger
        assertFalse(gone(false, false, false));
        assertTrue(gone(false, false, true));
        assertFalse(expectsAway(gone(false, false, true), true, false), "gone: no longer expected, so no lost cry");
    }

    @Test void waitsOnlyForKinItSawLeave() {
        assertTrue(awaiting(true, false, false, false));
        assertFalse(awaiting(true, false, false, true), "one it placed at home is not waited for");
        assertFalse(awaiting(false, false, false, false), "one it still sees is not away");
        assertFalse(awaiting(true, true, false, false));
        assertFalse(awaiting(true, false, true, false));
    }
}
