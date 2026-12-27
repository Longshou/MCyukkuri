package io.github.longshou.mcyukkuri.settlement;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationBalanceTest {
    @Test void goodHomeAndSingleBadDayStayPut() {
        var good = MigrationBalance.Inputs.household(
                1f, 0.1f, 0f, 0.15f, 0, 9, false, 0, 3, false, false,
                1.5f, false, false, 0, 3, false, false, false, false, 50, 50, 50, 2.0);
        var badDay = MigrationBalance.Inputs.household(
                1f, 0.3f, 0.3f, 0.3f, 0, 9, false, 0, 3, false, false,
                0f, false, false, 0, 3, false, false, false, false, 50, 50, 50, 1.0);
        var oneFarTrip = MigrationBalance.Inputs.household(
                1f, 0f, 0f, 0.45f, 0, 9, false, 0, 3, false, false,
                1.4f, false, false, 0, 3, false, false, false, true, 82, 78, 28, 0.0);
        assertFalse(MigrationBalance.evaluate(good, 0).leave());
        assertFalse(MigrationBalance.evaluate(badDay, 0).leave());
        assertFalse(MigrationBalance.evaluate(oneFarTrip, 0).leave());
    }

    @Test void knownRichMeadowMakesBareHomeEasierToLeave() {
        var twoFarUnknown = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0f, 0f, 0.90f, 0, 9, false, 0, 3, false, false,
                2.2f, false, false, 0, 3, false, false, false, false, 82, 78, 28, 0.0), 0);
        var twoFarKnown = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0f, 0f, 0.90f, 0, 9, false, 0, 3, false, false,
                2.2f, false, false, 0, 3, false, false, false, true, 82, 78, 28, 0.0), 0);
        var timidKnown = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0f, 0f, 0.90f, 0, 9, false, 0, 3, false, false,
                2.2f, false, false, 0, 3, false, false, false, true, 15, 25, 85, 2.0), 0);
        assertFalse(twoFarUnknown.leave());
        assertTrue(twoFarKnown.leave(), twoFarKnown.text());
        assertFalse(timidKnown.leave(), timidKnown.text());
    }

    @Test void sustainedScarcityDrivesFamilyToLeave() {
        var scarce = MigrationBalance.Inputs.household(
                3f, 0.6f, 1.0f, 0.9f, 0, 9, false, 0, 3, false, false,
                0f, false, false, 0, 3, false, false, false, false, 50, 50, 50, 1.0);
        var score = MigrationBalance.evaluate(scarce, 0);
        assertTrue(score.leave(), score.text());
        assertTrue(score.total() >= score.threshold());
    }

    @Test void boldAndCleverLeaveEarlierThanTimidAndAttached() {
        var boldClever = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0.3f, 0.7f, 0.6f, 0, 9, false, 0, 3, false, false,
                0f, false, false, 0, 3, false, false, false, false, 85, 85, 25, 0.5), 0);
        var neutral = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0.3f, 0.7f, 0.6f, 0, 9, false, 0, 3, false, false,
                0f, false, false, 0, 3, false, false, false, false, 50, 50, 50, 0.5), 0);
        var timidAttached = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0.3f, 0.7f, 0.6f, 0, 9, false, 0, 3, false, false,
                0f, false, false, 0, 3, false, false, false, false, 15, 25, 85, 2.0), 0);
        assertTrue(boldClever.threshold() < neutral.threshold());
        assertTrue(neutral.threshold() < timidAttached.threshold());
        assertTrue(boldClever.total() > neutral.total());
        assertTrue(neutral.total() > timidAttached.total());
        assertTrue(boldClever.leave());
        assertFalse(timidAttached.leave());
    }

    @Test void holdFactorsAndWeaknessResistLeaving() {
        var base = MigrationBalance.Inputs.household(
                3f, 0.4f, 0.8f, 0.7f, 0, 9, false, 0, 3, false, false,
                0f, false, false, 0, 3, false, false, false, false, 50, 50, 50, 1.0);
        assertTrue(MigrationBalance.evaluate(base, 0).leave());

        var stocked = MigrationBalance.Inputs.household(
                3f, 0.4f, 0.8f, 0.7f, 0, 9, false, 0, 3, false, false,
                2.5f, false, false, 0, 3, false, false, false, false, 50, 50, 50, 1.0);
        var newborn = MigrationBalance.Inputs.household(
                3f, 0.4f, 0.8f, 0.7f, 0, 9, false, 0, 3, false, false,
                0f, true, false, 0, 3, false, false, false, false, 50, 50, 50, 1.0);
        var winter = MigrationBalance.Inputs.household(
                3f, 0.4f, 0.8f, 0.7f, 0, 9, false, 0, 3, false, false,
                0f, false, true, 0, 3, false, false, false, false, 50, 50, 50, 1.0);
        var sick = MigrationBalance.Inputs.household(
                3f, 0.4f, 0.8f, 0.7f, 0, 9, false, 0, 3, false, false,
                0f, false, false, 3, 3, false, false, false, false, 50, 50, 50, 1.0);
        var weak = MigrationBalance.Inputs.household(
                5f, 1.0f, 1.0f, 1.0f, 0, 9, false, 0, 3, false, false,
                0f, false, false, 0, 3, false, false, true, false, 80, 80, 20, 1.0);

        assertFalse(MigrationBalance.evaluate(stocked, 0).leave());
        assertFalse(MigrationBalance.evaluate(newborn, 0).leave());
        assertFalse(MigrationBalance.evaluate(winter, 0).leave());
        assertFalse(MigrationBalance.evaluate(sick, 0).leave());
        assertEquals("too_weak", MigrationBalance.evaluate(weak, 0).blockedReason());
        assertFalse(MigrationBalance.evaluate(weak, 0).leave());
    }

    @Test void strayDriftsMoreEasilyThanSettledFamily() {
        var family = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0.25f, 0f, 0.6f, 0, 9, false, 0, 1, false, false,
                0f, false, false, 0, 1, false, false, false, false, 50, 50, 60, 1.0), 0);
        var stray = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0.25f, 0f, 0.6f, 0, 9, false, 0, 1, false, false,
                0f, false, false, 0, 1, true, false, false, false, 50, 50, 60, 1.0), 0);
        assertFalse(family.leave());
        assertTrue(stray.leave());
        assertTrue(stray.hold() < family.hold());
        assertTrue(stray.threshold() < family.threshold());
    }

    @Test void predatorDeathAndLeakingDenCombine() {
        var leakyHunted = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0.2f, 0f, 0f, 3, 9, false, 1.5f, 3, true, false,
                0.5f, false, false, 0, 2, false, false, false, false, 50, 50, 50, 1.0), 1);
        assertTrue(leakyHunted.leave(), leakyHunted.text());
        assertTrue(leakyHunted.leaking() > 0f);
        assertTrue(leakyHunted.predators() > 0f);
        assertTrue(leakyHunted.deaths() > 0f);
    }

    @Test void settlementRulesKeepWinterBlockAndBoldnessOrder() {
        var winter = MigrationBalance.evaluate(MigrationBalance.Inputs.settlement(
                4f, 6, 2, 2, 2, 0, 9, false, 0f, 0, false, false, true, 0, 6, false, false, 50, 50, 50, 2.0), 3);
        assertFalse(winter.leave());
        assertEquals("winter", winter.blockedReason());

        var bold = MigrationBalance.evaluate(MigrationBalance.Inputs.settlement(
                0f, 10, 0, 0, 0, 9, 9, true, 0f, 0, false, false, false, 0, 10, false, false, 90, 80, 30, 1.0), 0);
        var timid = MigrationBalance.evaluate(MigrationBalance.Inputs.settlement(
                0f, 10, 0, 0, 0, 9, 9, true, 0f, 0, false, false, false, 0, 10, false, false, 10, 30, 80, 1.0), 0);
        assertTrue(bold.threshold() < timid.threshold());
        assertTrue(bold.leave());
        assertFalse(timid.leave());
    }

    @Test void siteChoicePrefersKnownRichSafeCoverAndRelaxesOnLongHungryRoad() {
        assertEquals(Double.NEGATIVE_INFINITY, MigrationBalance.siteScore(20, true, true, 50, 40, true, false));
        double knownGood = MigrationBalance.siteScore(16, true, true, 50, 60, true, true);
        double unknownGood = MigrationBalance.siteScore(16, true, true, 50, 60, false, true);
        double nearThreat = MigrationBalance.siteScore(16, true, true, 10, 40, true, true);
        double bare = MigrationBalance.siteScore(1, false, false, 50, 40, false, true);
        assertTrue(knownGood > unknownGood);
        assertTrue(unknownGood > nearThreat);
        assertTrue(unknownGood > bare);

        double fresh = MigrationBalance.acceptThreshold(0, 0);
        double tired = MigrationBalance.acceptThreshold(64, 0.8);
        assertTrue(fresh > tired);
        assertTrue(tired >= 10.0);

        double awayFromEastThreat = MigrationBalance.escapeAngle(0, 0, 30.0, 0.0, null, null, 0.0);
        assertTrue(Math.cos(awayFromEastThreat) < -0.9);
    }
}
