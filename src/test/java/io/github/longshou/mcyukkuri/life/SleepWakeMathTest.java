package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.life.SleepWakeMath.ApproachOutcome;
import io.github.longshou.mcyukkuri.life.SleepWakeMath.WakeCause;
import io.github.longshou.mcyukkuri.pet.CommandMath;
import org.junit.jupiter.api.Test;

final class SleepWakeMathTest {
    @Test
    void depthFollowsCycleAndStaysModerateDeepDuringNight() {
        assertEquals(1.0, SleepWakeMath.depth(100, 400, 80, true, false), 1e-9);
        assertEquals(0.0, SleepWakeMath.depth(0, 400, 80, false, false), 1e-9);
        double entering = SleepWakeMath.depth(10, 400, 80, false, false);
        double mid = SleepWakeMath.depth(200, 400, 80, false, false);
        double late = SleepWakeMath.depth(390, 400, 80, false, false);
        assertTrue(entering < mid, "entering sleep must be shallower than mid-sleep");
        assertTrue(late < mid, "end of sleep must lighten relative to mid-sleep");

        double tiredMid = SleepWakeMath.depth(200, 400, 5, false, false);
        assertTrue(tiredMid > mid, "tired sleeper sinks deeper");

        double nightStretched = SleepWakeMath.depth(900, 400, 90, false, true);
        assertTrue(nightStretched >= 0.45 && nightStretched <= 0.85,
                "stretched night sleep must stay in moderate-deep cycle, got " + nightStretched);
    }

    @Test
    void scoldDazePreservesLegacyContract() {
        var bold = CommandMath.wakeGroggy(90, 50, 400, 95, 70, false);
        assertTrue(bold.snapped());
        assertEquals(1.0, bold.speedScale(), 1e-9);

        var timid = CommandMath.wakeGroggy(10, 200, 400, 15, 30, true);
        assertFalse(timid.snapped());
        assertTrue(timid.ticks() >= 16 && timid.ticks() <= 60);
        assertTrue(timid.speedScale() >= 0.45 && timid.speedScale() <= 0.88);
    }

    @Test
    void struckDazeVariesWithDepthAgeTemperPainAndSecondBlow() {
        var deepYoungTimidLight = SleepWakeMath.daze(WakeCause.DAMAGE, 0.9, 20, 15, 30, true, 0.1, false);
        var shallowBoldAdultLight = SleepWakeMath.daze(WakeCause.DAMAGE, 0.2, 95, 85, 75, false, 0.1, false);
        assertTrue(deepYoungTimidLight.ticks() > shallowBoldAdultLight.ticks());
        assertTrue(shallowBoldAdultLight.ticks() >= 14, "first blow from sleep still gives a readable daze");
        assertTrue(deepYoungTimidLight.speedScale() < shallowBoldAdultLight.speedScale());

        var hardBlow = SleepWakeMath.daze(WakeCause.DAMAGE, 0.8, 30, 30, 40, false, 0.7, false);
        var softBlow = SleepWakeMath.daze(WakeCause.DAMAGE, 0.8, 30, 30, 40, false, 0.1, false);
        assertTrue(hardBlow.ticks() < softBlow.ticks(), "hard blow shortens waking daze");

        var secondSoft = SleepWakeMath.daze(WakeCause.DAMAGE, 0.8, 30, 30, 40, false, 0.1, true);
        assertTrue(secondSoft.ticks() < softBlow.ticks(), "second blow shortens waking daze");
        assertEquals(0, SleepWakeMath.shortenDaze(30, 0.4), "hard second blow clears remaining daze");
        assertTrue(SleepWakeMath.shortenDaze(30, 0.1) < 30 && SleepWakeMath.shortenDaze(30, 0.1) > 0);
        assertEquals(0, SleepWakeMath.daze(WakeCause.ENVIRONMENT, 0.9, 10, 10, 10, true, 0, false).ticks());
        assertTrue(SleepWakeMath.justWokeWindow(0.8) > SleepWakeMath.justWokeWindow(0.2));
        assertTrue(SleepWakeMath.justWokeWindow(0.0) >= 20);

        var mortalFirst = SleepWakeMath.daze(WakeCause.DAMAGE, 0.47, 5.28f, 40, 55, false, 0.2, false, true);
        var normalFirst = SleepWakeMath.daze(WakeCause.DAMAGE, 0.47, 5.28f, 40, 55, false, 0.2, false, false);
        assertTrue(mortalFirst.ticks() >= 6 && mortalFirst.ticks() <= 12, "mortal blow daze is a brief start: " + mortalFirst);
        assertTrue(mortalFirst.ticks() < normalFirst.ticks());
        assertTrue(mortalFirst.speedScale() >= 0.85);
        assertEquals(0, SleepWakeMath.daze(WakeCause.DAMAGE, 0.47, 5.28f, 40, 55, false, 0.1, true, true).ticks());
        var normalNoPain = SleepWakeMath.daze(WakeCause.DAMAGE, 0.47, 5.28f, 40, 55, false, 0.0, false, false);
        assertEquals(normalNoPain, SleepWakeMath.daze(WakeCause.DAMAGE, 0.47, 5.28f, 40, 55, false, 0.0, false, true));
    }

    @Test
    void approachRespondsToDepthHabituationGuardAndMovement() {
        var deepSneak = SleepWakeMath.approach(0.9, 0.3, true, false, 70, false, 0.0, 0.0, false);
        assertEquals(ApproachOutcome.SLEEP_ON, deepSneak.outcome());

        var firstWalk = SleepWakeMath.approach(0.45, 0.7, false, false, 45, false, 0.0, 0.0, false);
        var habituated = SleepWakeMath.approach(0.45, 0.7, false, false, 45, false, 0.8, 0.0, false);
        assertTrue(habituated.outcome().ordinal() < firstWalk.outcome().ordinal(),
                "habituation softens repeat peaceful approach");

        var guarded = SleepWakeMath.approach(0.45, 0.7, false, false, 45, false, 0.0, 0.8, false);
        assertTrue(guarded.outcome().ordinal() > firstWalk.outcome().ordinal(),
                "guard after fright makes repeat approach startle harder");
        assertEquals("guarded", guarded.reason());

        var sprintingNear = SleepWakeMath.approach(0.5, 0.95, false, true, 40, false, 0.0, 0.0, true);
        assertEquals(ApproachOutcome.START_UP, sprintingNear.outcome());

        // Silent flying predator can slip near a deep bold sleeper, while waking a shallow/timid one or loud ground approach.
        var silentDeepBold = SleepWakeMath.disturb(0.85, 0.70, 0.85, 80, false, 0.0, 0.0, false);
        assertEquals(ApproachOutcome.SLEEP_ON, silentDeepBold.outcome());
        var silentDeepBoldClose = SleepWakeMath.disturb(0.79, 0.79, 0.85, 80, false, 0.0, 0.0, false);
        assertTrue(silentDeepBoldClose.outcome().ordinal() <= ApproachOutcome.TWITCH.ordinal());
        var silentDeepTimidClose = SleepWakeMath.disturb(0.79, 0.79, 0.85, 20, false, 0.0, 0.0, false);
        assertTrue(silentDeepTimidClose.outcome().ordinal() >= ApproachOutcome.HALF_AWAKE.ordinal());
        var silentShallowTimid = SleepWakeMath.disturb(0.45, 0.70, 0.85, 20, false, 0.0, 0.0, false);
        assertTrue(silentShallowTimid.outcome().ordinal() >= ApproachOutcome.HALF_AWAKE.ordinal());
        var nearbyBlow = SleepWakeMath.disturb(0.85, 0.65, 1.35, 80, false, 0.0, 0.0, false);
        assertTrue(nearbyBlow.outcome().ordinal() >= ApproachOutcome.HALF_AWAKE.ordinal());

        // Arm's-length (2.0m) score matrix: runner / walker / creeper x light / deep x bold / timid.
        double pRun = (7.5 - 2.0) / 7.5, pWalk = (5.5 - 2.0) / 5.5, pCreep = (2.5 - 2.0) / 2.5;
        assertEquals(ApproachOutcome.START_UP, SleepWakeMath.approach(0.35, pRun, false, true, 80, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.START_UP, SleepWakeMath.approach(0.35, pRun, false, true, 20, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.START_UP, SleepWakeMath.approach(0.60, pRun, false, true, 80, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.HALF_AWAKE, SleepWakeMath.approach(0.90, pRun, false, true, 80, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.START_UP, SleepWakeMath.approach(0.90, pRun, false, true, 20, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.HALF_AWAKE, SleepWakeMath.approach(0.35, pWalk, false, false, 80, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.START_UP, SleepWakeMath.approach(0.35, pWalk, false, false, 20, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.SLEEP_ON, SleepWakeMath.approach(0.90, pWalk, false, false, 80, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.HALF_AWAKE, SleepWakeMath.approach(0.90, pWalk, false, false, 20, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.SLEEP_ON, SleepWakeMath.approach(0.35, pCreep, true, false, 80, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.TWITCH, SleepWakeMath.approach(0.35, pCreep, true, false, 20, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.SLEEP_ON, SleepWakeMath.approach(0.90, pCreep, true, false, 80, false, 0.0, 0.0, false).outcome());
        assertEquals(ApproachOutcome.SLEEP_ON, SleepWakeMath.approach(0.90, pCreep, true, false, 20, false, 0.0, 0.0, false).outcome());
    }

    @Test
    void sleepDriveWeighsArousalAndDangerInsteadOfFixedCooldown() {
        // Calm and safe matches legacy values exactly.
        assertEquals(48.0, SleepWakeMath.restDesire(98, true, 0.0, false), 1e-9);
        assertEquals(25.0, SleepWakeMath.restDesire(98, false, 0.0, false), 1e-9);

        // Struck/frightened rested body does not return to rest_time sleep while aroused or facing danger.
        double arousedRest = SleepWakeMath.restDesire(98, true, 0.85, false);
        assertTrue(arousedRest < SleepWakeMath.SLEEP_ENTRY_FLOOR, "aroused rested body stays awake: " + arousedRest);
        double dangerRest = SleepWakeMath.restDesire(98, true, 0.2, true);
        assertTrue(dangerRest < SleepWakeMath.SLEEP_ENTRY_FLOOR, "body knowing danger stays awake: " + dangerRest);

        // Once arousal ebbs and danger is gone, sleep naturally comes back.
        double calmAgain = SleepWakeMath.restDesire(98, true, 0.1, false);
        assertTrue(calmAgain >= SleepWakeMath.SLEEP_ENTRY_FLOOR);

        // A very tired body gives in sooner than a rested one under the same arousal/danger.
        double exhausted = SleepWakeMath.restDesire(5, true, 0.6, false);
        double rested = SleepWakeMath.restDesire(98, true, 0.6, false);
        assertTrue(exhausted > rested && exhausted >= SleepWakeMath.SLEEP_ENTRY_FLOOR);
        // Danger known near suppresses sleep even at zero energy; exhaustion wins only once nothing dangerous is near.
        assertEquals(0.0, SleepWakeMath.restDesire(0, false, 1.0, true), 1e-9);
        assertTrue(SleepWakeMath.restDesire(0, false, 1.0, false) >= SleepWakeMath.SLEEP_ENTRY_FLOOR);
    }

    @Test
    void halfAwakeAlertAndCalmWaitKeepRestedWakeAwakeBriefly() {
        double boldAlert = SleepWakeMath.halfAwakeAlert(90);
        double timidAlert = SleepWakeMath.halfAwakeAlert(10);
        assertTrue(timidAlert > boldAlert);
        assertTrue(SleepWakeMath.restDesire(100, true, boldAlert, false) < SleepWakeMath.SLEEP_ENTRY_FLOOR);
        assertTrue(SleepWakeMath.restDesire(100, true, timidAlert, false) < SleepWakeMath.SLEEP_ENTRY_FLOOR);
        assertTrue(SleepWakeMath.calmWait(WakeCause.DAMAGE, 20, true) > SleepWakeMath.calmWait(WakeCause.APPROACH, 20, false));
        assertTrue(SleepWakeMath.calmWait(WakeCause.ALARM, 20, true) > SleepWakeMath.calmWait(WakeCause.ALARM, 90, true));
        assertEquals(0, SleepWakeMath.calmWait(WakeCause.PEER, 50, false));
    }

    @Test
    void alertnessDecaySlowsWhenWoundedOrDangerKnown() {
        float boldCalm = SleepWakeMath.alertDecayPerTick(85, false, false);
        float timidWounded = SleepWakeMath.alertDecayPerTick(15, true, false);
        float dangerKnown = SleepWakeMath.alertDecayPerTick(85, false, true);
        assertTrue(boldCalm > timidWounded);
        assertTrue(boldCalm > dangerKnown);
    }

    @Test
    void onePersonStandingStillBesideASettledSleeperLetsItSleep() {
        // A still person is weighed as quietly as a creeping one (range 2.5): an owner 1.5 blocks off a freshly settled pet.
        var beside = SleepWakeMath.approach(0.3, 1.0 - 1.5 / 2.5, true, false, 50, true, 0, 0, false);
        assertTrue(beside.outcome().ordinal() <= SleepWakeMath.ApproachOutcome.TWITCH.ordinal(), beside.toString());
        // The same pet and owner, walking past (range 5.5), is noticed.
        var walking = SleepWakeMath.approach(0.3, 1.0 - 1.5 / 5.5, false, false, 50, true, 0, 0, false);
        assertTrue(walking.outcome().ordinal() >= SleepWakeMath.ApproachOutcome.HALF_AWAKE.ordinal(), walking.toString());
    }

    @Test
    void thunderWakesDependsOnDepthDistanceBoldnessAndAge() {
        assertTrue(SleepWakeMath.thunderWakes(0.9, 8.0, 95, false), "close overhead thunder wakes even a bold deep sleeper");
        assertTrue(SleepWakeMath.thunderWakes(0.8, 16.0, 85, false), "close thunder wakes a bold adult");
        assertFalse(SleepWakeMath.thunderWakes(0.85, 36.0, 90, false), "distant thunder leaves a bold deep sleeper asleep");
        assertTrue(SleepWakeMath.thunderWakes(0.55, 32.0, 20, true), "timid young sleeper wakes to farther thunder");
    }

    @Test
    void spentCarrierSleepsInRainUntilEscapeEnergyWithoutFreeWakeEnergy() {
        assertTrue(SleepWakeMath.carrierRainSleepAllowed(true, false, 0f));
        assertTrue(SleepWakeMath.carrierRainSleepAllowed(true, true, 0.5f));
        assertTrue(SleepWakeMath.carrierRainSleepAllowed(true, true, (float) SleepWakeMath.RAIN_ESCAPE_ENERGY - 0.1f));
        assertFalse(SleepWakeMath.carrierRainSleepAllowed(true, true, (float) SleepWakeMath.RAIN_ESCAPE_ENERGY));
        assertFalse(SleepWakeMath.carrierRainSleepAllowed(false, false, 0f));
        assertFalse(SleepWakeMath.carrierRainSleepAllowed(false, true, 5f));
        assertFalse(SleepWakeMath.grantsWakeEnergy(WakeCause.ENVIRONMENT, true));
        assertTrue(SleepWakeMath.grantsWakeEnergy(WakeCause.ENVIRONMENT, false));
        assertFalse(SleepWakeMath.grantsWakeEnergy(WakeCause.DANGER, false));
    }

    @Test
    void spentCarrierSleepsInStormAndMildColdOnlyUntilEscapeEnergy() {
        assertTrue(SleepWakeMath.carrierStormSleepAllowed(true, false, 0f));
        assertTrue(SleepWakeMath.carrierStormSleepAllowed(true, true, 5f));
        assertFalse(SleepWakeMath.carrierStormSleepAllowed(true, false, 5f));
        assertFalse(SleepWakeMath.carrierStormSleepAllowed(true, true, (float) SleepWakeMath.RAIN_ESCAPE_ENERGY));
        assertFalse(SleepWakeMath.carrierStormSleepAllowed(false, false, 0f));
        assertTrue(SleepWakeMath.carrierTempSleepAllowed(true, false, 0f, false));
        assertTrue(SleepWakeMath.carrierTempSleepAllowed(true, true, 5f, false));
        assertFalse(SleepWakeMath.carrierTempSleepAllowed(true, false, 0f, true));
        assertFalse(SleepWakeMath.carrierTempSleepAllowed(true, true, (float) SleepWakeMath.RAIN_ESCAPE_ENERGY, false));
        assertFalse(SleepWakeMath.carrierTempSleepAllowed(false, false, 0f, false));
    }
}
