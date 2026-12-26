package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FetchOrderTest {
    @Test
    void newbornsPreferLiftAndFallBackWhenUnliftable() {
        assertTrue(FamilyDutyMath.assistFirst(true, true), "newborn with able catcher is lifted first");
        assertFalse(FamilyDutyMath.assistFirst(true, false), "newborn falls back to self-exit when nobody can lift it");
        assertFalse(FamilyDutyMath.assistFirst(false, true), "older young keep hopping out first");
        assertFalse(FamilyDutyMath.assistFirst(false, false));
    }

    @Test
    void unattendedWaitShiftsWithTemper() {
        int bold = FamilyDutyMath.unattendedExitTicks(1, 0), even = FamilyDutyMath.unattendedExitTicks(.5, .5),
                timid = FamilyDutyMath.unattendedExitTicks(0, 1);
        assertTrue(bold < even && even < timid);
        assertTrue(bold >= 100 && timid <= 360);
    }

    @Test
    void homelessErrandCarriesNewbornUnlessHomeOrOtherParentCoversOrMouthBlocksMeal() {
        assertTrue(FamilyDutyMath.carriesOnErrand(false, true, false, false, true, false),
                "homeless parent going beyond newborn reach takes it along");
        assertFalse(FamilyDutyMath.carriesOnErrand(true, true, false, false, true, false),
                "homed families use normal home retrieval instead");
        assertFalse(FamilyDutyMath.carriesOnErrand(false, false, false, false, true, false),
                "older young follow on their own");
        assertFalse(FamilyDutyMath.carriesOnErrand(false, true, true, false, true, false),
                "already fetched by the other parent");
        assertFalse(FamilyDutyMath.carriesOnErrand(false, true, false, true, true, false),
                "another awake parent stays nearby");
        assertFalse(FamilyDutyMath.carriesOnErrand(false, true, false, false, false, false),
                "short errands stay within the newborn's reach");
        assertFalse(FamilyDutyMath.carriesOnErrand(false, true, false, false, true, true),
                "hungry parent with only a mouth hold does not block its own meal");
    }

    @Test
    void onlyNewbornsKeepFollowLimitOnCallsAndOnlyPermittedParentsCountForHats() {
        assertTrue(FamilyDutyMath.followsCall(false, true), "older young follow calls beyond tether reach");
        assertTrue(FamilyDutyMath.followsCall(false, false));
        assertTrue(FamilyDutyMath.followsCall(true, false), "newborn within reach still follows");
        assertFalse(FamilyDutyMath.followsCall(true, true), "newborn beyond reach answers in place and waits to be fetched");

        assertTrue(FamilyDutyMath.mayEmptyHat(false, false, false), "non-hat host has no hat-owner restriction");
        assertTrue(FamilyDutyMath.mayEmptyHat(true, true, false), "hat owner may empty its own hat");
        assertTrue(FamilyDutyMath.mayEmptyHat(true, false, true), "mate may empty a dead owner's hat");
        assertFalse(FamilyDutyMath.mayEmptyHat(true, false, false), "mate may not empty a living owner's hat");
    }
}
