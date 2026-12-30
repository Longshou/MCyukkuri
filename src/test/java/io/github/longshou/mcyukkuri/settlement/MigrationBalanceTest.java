package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.perception.DangerMath;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationBalanceTest {
    @Test void goodHomeAndSingleBadDayStayPut() {
        var good = MigrationBalance.Inputs.household(
                1f, 0.1f, 0f, 0.15f, 0f, 0f, 0f, false, 0, 3, false, false,
                1.5f, false, false, false, false, 0, 3, false, false, false, 50, 50, 50, 2.0);
        var badDay = MigrationBalance.Inputs.household(
                1f, 0.3f, 0.3f, 0.3f, 0f, 0f, 0f, false, 0, 3, false, false,
                0f, false, false, false, false, 0, 3, false, false, false, 50, 50, 50, 1.0);
        var oneFarTrip = MigrationBalance.Inputs.household(
                1f, 0f, 0f, 0.45f, 0f, 0f, 0f, false, 0, 3, false, false,
                1.4f, false, false, false, false, 0, 3, false, false, true, 82, 78, 28, 0.0);
        assertFalse(MigrationBalance.evaluate(good, 0).leave());
        assertFalse(MigrationBalance.evaluate(badDay, 0).leave());
        assertFalse(MigrationBalance.evaluate(oneFarTrip, 0).leave());
    }

    @Test void knownRichMeadowMakesBareHomeEasierToLeave() {
        var twoFarUnknown = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0f, 0f, 0.90f, 0f, 0f, 0f, false, 0, 3, false, false,
                2.2f, false, false, false, false, 0, 3, false, false, false, 82, 78, 28, 0.0), 0);
        var twoFarKnown = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0f, 0f, 0.90f, 0f, 0f, 0f, false, 0, 3, false, false,
                2.2f, false, false, false, false, 0, 3, false, false, true, 82, 78, 28, 0.0), 0);
        var timidKnown = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0f, 0f, 0.90f, 0f, 0f, 0f, false, 0, 3, false, false,
                2.2f, false, false, false, false, 0, 3, false, false, true, 15, 25, 85, 2.0), 0);
        assertFalse(twoFarUnknown.leave());
        assertTrue(twoFarKnown.leave(), twoFarKnown.text());
        assertFalse(timidKnown.leave(), timidKnown.text());
    }

    @Test void sustainedScarcityDrivesFamilyToLeave() {
        var scarce = MigrationBalance.Inputs.household(
                3f, 0.6f, 1.0f, 0.9f, 0f, 0f, 0f, false, 0, 3, false, false,
                0f, false, false, false, false, 0, 3, false, false, false, 50, 50, 50, 1.0);
        var score = MigrationBalance.evaluate(scarce, 0);
        assertTrue(score.leave(), score.text());
        assertTrue(score.total() >= score.threshold());
    }

    @Test void boldAndCleverLeaveEarlierThanTimidAndAttached() {
        var boldClever = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0.3f, 0.7f, 0.6f, 0f, 0f, 0f, false, 0, 3, false, false,
                0f, false, false, false, false, 0, 3, false, false, false, 85, 85, 25, 0.5), 0);
        var neutral = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0.3f, 0.7f, 0.6f, 0f, 0f, 0f, false, 0, 3, false, false,
                0f, false, false, false, false, 0, 3, false, false, false, 50, 50, 50, 0.5), 0);
        var timidAttached = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0.3f, 0.7f, 0.6f, 0f, 0f, 0f, false, 0, 3, false, false,
                0f, false, false, false, false, 0, 3, false, false, false, 15, 25, 85, 2.0), 0);
        assertTrue(boldClever.threshold() < neutral.threshold());
        assertTrue(neutral.threshold() < timidAttached.threshold());
        assertTrue(boldClever.total() > neutral.total());
        assertTrue(neutral.total() > timidAttached.total());
        assertTrue(boldClever.leave());
        assertFalse(timidAttached.leave());
    }

    @Test void holdFactorsResistLeavingWhileWeakStillTries() {
        var base = MigrationBalance.Inputs.household(
                3f, 0.4f, 0.8f, 0.7f, 0f, 0f, 0f, false, 0, 3, false, false,
                0f, false, false, false, false, 0, 3, false, false, false, 50, 50, 50, 1.0);
        assertTrue(MigrationBalance.evaluate(base, 0).leave());

        var stocked = MigrationBalance.Inputs.household(
                3f, 0.4f, 0.8f, 0.7f, 0f, 0f, 0f, false, 0, 3, false, false,
                2.5f, false, false, false, false, 0, 3, false, false, false, 50, 50, 50, 1.0);
        var newborn = MigrationBalance.Inputs.household(
                3f, 0.4f, 0.8f, 0.7f, 0f, 0f, 0f, false, 0, 3, false, false,
                0f, false, true, false, false, 0, 3, false, false, false, 50, 50, 50, 1.0);
        var passingWinter = MigrationBalance.Inputs.household(
                3f, 0.4f, 0.8f, 0.7f, 0f, 0f, 0f, false, 0, 3, false, false,
                0f, false, false, true, true, 0, 3, false, false, false, 50, 50, 50, 1.0);
        var sick = MigrationBalance.Inputs.household(
                3f, 0.4f, 0.8f, 0.7f, 0f, 0f, 0f, false, 0, 3, false, false,
                0f, false, false, false, false, 3, 3, false, false, false, 50, 50, 50, 1.0);
        var weak = MigrationBalance.Inputs.household(
                5f, 1.0f, 1.0f, 1.0f, 0f, 0f, 0f, false, 0, 3, false, false,
                0f, false, false, false, false, 0, 3, false, false, false, 80, 80, 20, 1.0);

        assertFalse(MigrationBalance.evaluate(stocked, 0).leave());
        assertFalse(MigrationBalance.evaluate(newborn, 0).leave());
        assertFalse(MigrationBalance.evaluate(passingWinter, 0).leave());
        assertFalse(MigrationBalance.evaluate(sick, 0).leave());
        // Weak bodies are no longer blocked from trying to leave for food or better ground.
        assertEquals("", MigrationBalance.evaluate(weak, 0).blockedReason());
        assertTrue(MigrationBalance.evaluate(weak, 0).leave());
    }

    @Test void snowDenStaysWhenStockedAndWarmLeavesEarlyWhenThinInLastingCold() {
        // Well-stocked warm snow den: winters in peacefully.
        var stockedWarmSnow = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0f, 0f, 0f, 0.1f, 0f, 0f, false, 0f, 4, false, false,
                2.5f, true, false, true, false, 0, 4, false, false, false, 50, 50, 50, 1.0), 0);
        assertFalse(stockedWarmSnow.leave(), stockedWarmSnow.text());

        // Nominal stored pile nobody is eating while actively starving does not pin a freezing household in place.
        var unreachableStoreStarving = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 1.2f, 0.1f, 0f, 0.6f, 2f, 0f, false, 0f, 4, false, false,
                2.5f, true, false, true, false, 0, 4, false, false, false, 50, 50, 50, 1.0), 0);
        assertTrue(unreachableStoreStarving.hold() < stockedWarmSnow.hold(), unreachableStoreStarving.text());
        assertTrue(unreachableStoreStarving.leave(), unreachableStoreStarving.text());

        // Even after a cold outing, deep real stores in a warm den still hold.
        var stockedAfterOuting = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0f, 0f, 0f, 0.5f, 1f, 0f, false, 0f, 4, false, false,
                2.5f, true, false, true, false, 0, 4, false, false, false, 50, 50, 50, 1.0), 0);
        assertFalse(stockedAfterOuting.leave(), stockedAfterOuting.text());

        // Thin stores in lasting cold (day 1-2): neutral leaves while still fit (hunger 0).
        var thinPermanentCold = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                1f, 0f, 1.0f, 0f, 0.6f, 2f, 0f, false, 0f, 4, false, false,
                0f, true, false, true, false, 0, 4, false, false, false, 50, 50, 50, 0.5), 0);
        assertTrue(thinPermanentCold.leave(), thinPermanentCold.text());
        assertEquals("cold", thinPermanentCold.main());
        assertEquals("", thinPermanentCold.blockedReason());

        // Same thin stores in a winter that will really pass: waits for spring.
        var thinPassingWinter = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                1f, 0f, 1.0f, 0f, 0.6f, 2f, 0f, false, 0f, 4, false, false,
                0f, true, false, true, true, 0, 4, false, false, false, 50, 50, 50, 0.5), 0);
        assertFalse(thinPassingWinter.leave(), thinPassingWinter.text());

        // Bold & clever leave earlier on thinner lived cold; timid & attached hold out longer.
        var boldEarly = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                1f, 0f, 0.7f, 0f, 0.4f, 2f, 0f, false, 0f, 4, false, false,
                0.3f, true, false, true, false, 0, 4, false, false, false, 80, 80, 25, 0.5), 0);
        var timidLate = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                1f, 0f, 0.7f, 0f, 0.4f, 2f, 0f, false, 0f, 4, false, false,
                0.3f, true, false, true, false, 0, 4, false, false, false, 20, 30, 80, 0.5), 0);
        assertTrue(boldEarly.leave(), boldEarly.text());
        assertFalse(timidLate.leave(), timidLate.text());

        // Clever/bold household leaves on Day 1 with ~0.9 days of rations still in the pile when cold lasts;
        // timid/attached waits longer, and well-stocked warm den (above) still winters in.
        var cleverDayOneRations = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0f, 0.45f, 0f, 0.8f, 1.5f, 0f, false, 0f, 4, false, false,
                0.9f, true, false, true, false, 0, 4, false, false, false, 75, 80, 35, 0.3), 0);
        var timidDayOneRations = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0f, 0.45f, 0f, 0.8f, 1.5f, 0f, false, 0f, 4, false, false,
                0.9f, true, false, true, false, 0, 4, false, false, false, 20, 30, 80, 0.3), 0);
        assertTrue(cleverDayOneRations.leave(), cleverDayOneRations.text());
        assertFalse(timidDayOneRations.leave(), timidDayOneRations.text());

        // Well-stocked warm snow den stays even after chilly nights/outing exposure.
        var stockedChilly = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0f, 0f, 0f, 0.8f, 0f, 0f, false, 0f, 4, false, false,
                2.5f, true, false, true, false, 0, 4, false, false, false, 50, 50, 50, 1.0), 0);
        assertFalse(stockedChilly.leave(), stockedChilly.text());

        // Strong departures wait for daylight; starving, freezing, deaths and predators do not.
        long nightStart = MigrationBalance.darknessTicks(12500L);
        assertTrue(MigrationBalance.waitsForDaylight("bare_ground", true, 19200, nightStart, 50));
        assertFalse(MigrationBalance.waitsForDaylight("bare_ground", false, 19200, nightStart, 50));
        assertFalse(MigrationBalance.waitsForDaylight("hunger", true, 13400, nightStart, 50));
        assertFalse(MigrationBalance.waitsForDaylight("cold", true, 2400, nightStart, 50));
        assertFalse(MigrationBalance.waitsForDaylight("predators", true, 19200, nightStart, 50));
        assertFalse(MigrationBalance.waitsForDaylight("deaths", true, 19200, nightStart, 50));
        // Bold leaves earlier before dawn than timid at the same marginal reserve.
        assertFalse(MigrationBalance.waitsForDaylight("bare_ground", true, 15000, nightStart, 100));
        assertTrue(MigrationBalance.waitsForDaylight("bare_ground", true, 15000, nightStart, 0));
    }

    @Test void strayDriftsMoreEasilyThanSettledFamily() {
        var family = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0.25f, 0f, 0.6f, 0f, 0f, 0f, false, 0, 1, false, false,
                0f, false, false, false, false, 0, 1, false, false, false, 50, 50, 60, 1.0), 0);
        var stray = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                2f, 0.25f, 0f, 0.6f, 0f, 0f, 0f, false, 0, 1, false, false,
                0f, false, false, false, false, 0, 1, true, false, false, 50, 50, 60, 1.0), 0);
        assertFalse(family.leave());
        assertTrue(stray.leave());
        assertTrue(stray.hold() < family.hold());
        assertTrue(stray.threshold() < family.threshold());
    }

    @Test void homeDangerFromDangerMathDrivesMigrationAndFadesWithoutCountingNaturalDeaths() {
        float oneBlow = DangerMath.homeDanger(1, 0, 50, 50);
        float threeBlows = DangerMath.homeDanger(3, 0, 50, 50);
        float faded = DangerMath.homeDanger(3, 39000L, 50, 50);
        var sightingOnly = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0f, 0f, 0f, 0f, 0f, 0f, false, 0f, 3, false, false,
                0.5f, false, false, false, false, 0, 2, false, false, false, 50, 50, 50, 1.0), 0);
        assertEquals(0f, sightingOnly.predators(), 1e-6f);

        // Hunger/age/cold deaths have no attacker (homeDanger = 0): they count only in deaths, never in predators.
        var naturalDeath = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0f, 0f, 0f, 0f, 0f, 0f, false, 1.2f, 3, false, false,
                0.5f, false, false, false, false, 0, 2, false, false, false, 50, 50, 50, 1.0), 1);
        assertEquals(0f, naturalDeath.predators(), 1e-6f);
        assertTrue(naturalDeath.deaths() > 0f);

        var freshOne = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0.2f, 0f, 0f, 0f, 0f, oneBlow, false, 0f, 3, true, false,
                0.5f, false, false, false, false, 0, 2, false, false, false, 50, 50, 50, 1.0), 0);
        var freshThree = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0.2f, 0f, 0f, 0f, 0f, threeBlows, false, 1.5f, 3, true, false,
                0.5f, false, false, false, false, 0, 2, false, false, false, 50, 50, 50, 1.0), 1);
        var fadedThree = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0.2f, 0f, 0f, 0f, 0f, faded, false, 0f, 3, true, false,
                0.5f, false, false, false, false, 0, 2, false, false, false, 50, 50, 50, 1.0), 0);
        assertTrue(freshThree.predators() > freshOne.predators());
        assertTrue(freshOne.predators() > fadedThree.predators());
        assertEquals(0f, fadedThree.predators(), 1e-6f);
        assertTrue(freshThree.leave(), freshThree.text());
        assertTrue(freshThree.leaking() > 0f);
        assertTrue(freshThree.deaths() > 0f);
    }

    @Test void settlementsShareOneWeighingWithoutFlatWinterBanAndWoodlandStaysPut() {
        // Woodland band: normal stores and mild climate never wander off, even after a single empty trip.
        var woodlandCalm = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                0f, 0f, 0.2f, 0f, 0f, 0f, 0f, false, 0f, 9, 0f, 0, false, 0, 0, 0, false, false,
                1.5f, false, false, false, false, 0, 9, false, false, false, 50, 50, 50, 1.0), 0);
        var woodlandOneEmpty = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                1f, 0f, 0.5f, 0.3f, 0f, 0f, 0f, false, 0f, 9, 0f, 0, false, 0, 0, 0, false, false,
                1.0f, false, false, false, false, 0, 9, false, false, false, 50, 50, 50, 1.0), 0);
        assertFalse(woodlandCalm.leave(), woodlandCalm.text());
        assertFalse(woodlandOneEmpty.leave(), woodlandOneEmpty.text());

        // Single predator kill in woodland alone does not force a healthy stocked band to flee immediately.
        var woodlandOneKill = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                0f, 0f, 0f, 0f, 0f, 0f, 0.5f, false, 1.5f, 9, 0f, 0, false, 0, 0, 0, false, false,
                1.5f, false, false, false, false, 0, 9, false, false, false, 50, 50, 50, 1.0), 1);
        assertFalse(woodlandOneKill.leave(), woodlandOneKill.text());

        // Settlement in lasting winter with severe deaths/scarcity is NOT blocked by a flat "winter" ban.
        var winterMassacre = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                0f, 0f, 1.0f, 0f, 0.8f, 2f, 0f, false, 4f, 6, 0f, 0, false, 2, 2, 2, false, false,
                0f, false, false, true, false, 0, 6, false, false, false, 50, 50, 50, 2.0), 3);
        assertEquals("", winterMassacre.blockedReason());
        assertTrue(winterMassacre.leave(), winterMassacre.text());

        // Famine and hunger combine without double-counting, and lost homes + worn out + crowded still drive departure.
        var famineOnly = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                0f, 0f, 0f, 0f, 0f, 0f, 0f, false, 0f, 10, 0f, 0, false, 2, 0, 0, false, false,
                0f, false, false, false, false, 0, 10, false, false, false, 70, 70, 20, 0.0), 0);
        assertEquals(1.0f, famineOnly.famine(), 1e-6f);
        assertTrue(famineOnly.leave(), famineOnly.text());

        var homesWornCrowded = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                0f, 0f, 0f, 0f, 0f, 0f, 0f, false, 0f, 10, 0.75f, 3, true, 0, 0, 0, false, false,
                0f, false, false, false, false, 0, 10, false, false, false, 70, 70, 30, 0.0), 0);
        assertEquals(0.4f, homesWornCrowded.homeless(), 1e-6f);
        assertEquals(0.4f, homesWornCrowded.wornOut(), 1e-6f);
        assertEquals(0.2f, homesWornCrowded.crowded(), 1e-6f);
        assertTrue(homesWornCrowded.leave(), homesWornCrowded.text());
    }

    @Test void householdSearchRejectsBareOrNegativeGround() {
        assertFalse(MigrationBalance.viableHouseholdSite(0, 15.0));
        assertFalse(MigrationBalance.viableHouseholdSite(1, 30.0));
        assertFalse(MigrationBalance.viableHouseholdSite(4, 9.9));
        assertTrue(MigrationBalance.viableHouseholdSite(2, 10.0));
    }

    @Test void successfulLongHaulsAndOneBadMinuteDoNotForceDeparture() {
        // B3: three successful >=48-block hauls (bareGround 1.0, emptyTrips 0) while stocked still stay put.
        var fedLongHauls = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0f, 0f, 0f, 1.0f, 0f, 0f, 0f, false, 0, 3, false, false,
                2.2f, false, false, false, false, 0, 3, false, false, true, 82, 78, 28, 0.0), 0);
        assertFalse(fedLongHauls.leave(), fedLongHauls.text());

        // B4: one bad minute of open-ground sweeping (+0.5 emptyTrips, +0.25 bareGround) never triggers even a stray.
        var oneBadMinute = MigrationBalance.evaluate(MigrationBalance.Inputs.household(
                0.5f, 0f, 0f, 0.25f, 0f, 0f, 0f, false, 0, 1, false, false,
                0f, false, false, false, false, 0, 1, true, false, false, 60, 60, 50, 0.0), 0);
        assertFalse(oneBadMinute.leave(), oneBadMinute.text());

        // B7: departure cause ("predators"/"deaths") stays urgent even after setLeg changes migrateReason.
        assertTrue(MigrationBalance.nightUrgentCause("predators", "march_deadline"));
        assertTrue(MigrationBalance.nightUrgentCause("deaths", "found_good_ground"));
        assertFalse(MigrationBalance.nightUrgentCause("bare_ground", "found_good_ground"));
        assertTrue(MigrationBalance.nightUrgentCause("", "predators"));
        assertEquals(0f, MigrationBalance.decayCounter(0.4f, 24000L, 0.4f), 1e-6f);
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
        double awayFromNorthCold = MigrationBalance.escapeAngle(0, 0, null, null, null, null, 0.0, -25.0, 0.0);
        assertTrue(Math.sin(awayFromNorthCold) > 0.9);

        // Cold site as chilly as origin with sparse grass scores much worse than warmer ground or food-rich ground.
        double sameColdSparse = MigrationBalance.siteScore(5, false, true, 50, 40, false, true, true, 0.0);
        double sameColdRich = MigrationBalance.siteScore(14, false, true, 50, 40, false, true, true, 0.0);
        double warmerSparse = MigrationBalance.siteScore(5, false, true, 50, 40, false, true, false, 0.8);
        assertTrue(sameColdSparse < sameColdRich);
        assertTrue(sameColdSparse < warmerSparse);
    }

    @Test void migrationForageLeansTowardDestinationAndAvoidsBareMemory() {
        assertEquals(0.0, MigrationBalance.forageLeanWeight(false, 40 * 40, 5f, 60f), 1e-9);
        assertEquals(0.0, MigrationBalance.forageLeanWeight(true, 8 * 8, 5f, 60f), 1e-9);
        assertEquals(0.0, MigrationBalance.forageLeanWeight(true, 40 * 40, 60f, 60f), 1e-9);

        double mild = MigrationBalance.forageLeanWeight(true, 40 * 40, 45f, 60f);
        double hungry = MigrationBalance.forageLeanWeight(true, 40 * 40, 20f, 60f);
        double starving = MigrationBalance.forageLeanWeight(true, 40 * 40, 0f, 60f);
        assertTrue(mild > 0.0 && mild < hungry && hungry < starving);
        assertEquals(1.0, starving, 1e-9);

        int mildLeans = 0, hungryLeans = 0, starvingLeans = 0;
        for (int i = 0; i < 8; i++) {
            if (MigrationBalance.forageLeanAttempt(i, 8, mild)) mildLeans++;
            if (MigrationBalance.forageLeanAttempt(i, 8, hungry)) hungryLeans++;
            if (MigrationBalance.forageLeanAttempt(i, 8, starving)) starvingLeans++;
            assertFalse(MigrationBalance.forageLeanAttempt(i, 8, 0.0));
        }
        assertTrue(mildLeans >= 1 && mildLeans < hungryLeans && hungryLeans < starvingLeans);
        assertEquals(8, starvingLeans);

        double mildCloser = MigrationBalance.migrateSweepCost(50, 30, false, mild);
        double starvingCloser = MigrationBalance.migrateSweepCost(50, 30, false, starving);
        double unsearchedAway = MigrationBalance.migrateSweepCost(50, 70, false, starving);
        double bareCloser = MigrationBalance.migrateSweepCost(50, 30, true, starving);
        assertTrue(starvingCloser < mildCloser);
        assertTrue(starvingCloser < unsearchedAway);
        assertTrue(unsearchedAway < bareCloser);

        var memory = new FoodPlaces();
        memory.noteBare(10, 20, 1000L);
        assertTrue(memory.isBare(15, 20, 1100L));
        assertFalse(memory.isBare(20, 20, 1100L));
        assertFalse(memory.isBare(15, 20, 3500L));
        for (int i = 0; i < 20; i++) memory.noteBare(i * 10.0, 0.0, 4000L);
        assertFalse(memory.isBare(0, 0, 4000L));
        assertTrue(memory.isBare(190, 0, 4000L));
        // Good food clears an overlapping bare mark; forgetBare keeps good spots intact.
        memory.noteGood(190, 64, 0, 0, true, 0.7, 4050L);
        assertFalse(memory.isBare(190, 0, 4050L));
        assertTrue(memory.recall(188, 64, 0, 32, 0.2, 4050L, p -> true) != null);
        memory.noteBare(50, 50, 4100L);
        memory.forgetBare();
        assertFalse(memory.isBare(50, 50, 4100L));
        assertTrue(memory.recall(188, 64, 0, 32, 0.2, 4100L, p -> true) != null);
        memory.visited(190, 64, 0, false, 4100L);
        assertTrue(memory.recall(188, 64, 0, 32, 0.2, 4200L, p -> true) == null);
        assertTrue(memory.recall(188, 64, 0, 32, 0.2, 4100L + FoodPlaces.NO_WAY_WAIT, p -> true) != null);
    }

    @Test void regroupWeighsLivingDangerInSightAndOnTheWay() {
        assertEquals(72.0, MigrationBalance.regroupWant(72.0, false, false, false, 99, 99, false, 0), 1e-9);
        assertEquals(0.0, MigrationBalance.regroupWant(72.0, true, false, true, 12.0, 5.0, true, 20), 1e-9);
        assertEquals(0.0, MigrationBalance.regroupWant(50.0, true, false, false, 18.0, 8.0, true, 0), 1e-9);
        double offAxisPredator = MigrationBalance.regroupWant(72.0, true, true, false, 6.0, 30.0, true, 40);
        double predatorPull = io.github.longshou.mcyukkuri.perception.DangerMath.liveDangerPull(true, 40, 6.0);
        assertTrue(offAxisPredator < predatorPull, "regroup=" + offAxisPredator + " must stay below predator=" + predatorPull);
        double mildPeer = MigrationBalance.regroupWant(72.0, true, true, false, 20.0, 30.0, false, 20);
        double peerPull = io.github.longshou.mcyukkuri.perception.DangerMath.liveDangerPull(false, 20, 20.0);
        assertTrue(mildPeer < peerPull, "regroup=" + mildPeer + " must stay below peer=" + peerPull);
        assertTrue(mildPeer > offAxisPredator);
    }
}
