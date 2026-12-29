package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.mind.GriefVow.Lost;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CannibalDriveTest {
    @Test
    void hungerCanOutweighScornForTheSamePrey() {
        var harsh = new Temperament(55, 0, 20, 60, 0);
        // Fear of this opponent puts the hunt just below a harsh observer's escalation score.
        assertTrue(CannibalDrive.hunt(11, harsh, 8, 0, 0).willing());
        assertFalse(CannibalDrive.hunt(11, harsh, 8, 0, 60).willing());
        assertTrue(CannibalDrive.hunt(10, harsh, 8, 0, 60).willing());
        assertTrue(CannibalDrive.hunt(11, harsh, 6, 0, 60).willing());
    }

    @Test
    void equallyHungryHuntersCanGiveOppositeAnswers() {
        var willing = new Temperament(55, 10, 60, 60, 10);
        var reluctant = new Temperament(55, 95, 60, 60, 95);
        assertTrue(CannibalDrive.hunt(8, willing, 0, -2, 51).willing());
        assertFalse(CannibalDrive.hunt(8, reluctant, 0, -2, 0).willing());
    }

    @Test
    void anOrdinaryBodyRefusesCarrionEvenAtZeroNutrition() {
        for (float nutrition = 0; nutrition < 4; nutrition++) {
            assertFalse(CannibalDrive.carrion(nutrition, 0, 50, 50, false, 0, 0).willing(), "fresh at " + nutrition);
            assertFalse(CannibalDrive.carrion(nutrition, 1, 50, 50, false, 0, 0).willing(), "stale at " + nutrition);
        }
    }

    @Test
    void aStarvingLowTraitBodyEatsAFreshOneButKinAndFondnessHoldItBack() {
        // The `carrion` scene's eating group: friendliness and self-control 10, nutrition 2.
        assertTrue(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 0).willing());
        assertFalse(CannibalDrive.carrion(2, 0, 10, 10, true, 0, 0).willing());
        assertFalse(CannibalDrive.carrion(2, 0, 10, 10, false, 100, 0).willing());
        // Hunger alone moves the score: 30/30 eats only at nutrition 0.
        assertTrue(CannibalDrive.carrion(0, 0, 30, 30, false, 0, 0).willing());
        assertFalse(CannibalDrive.carrion(1, 0, 30, 30, false, 0, 0).willing());
    }

    @Test
    void aStaleBodyNeedsBothTraitsNearTheFloor() {
        assertTrue(CannibalDrive.carrion(0, 1, 10, 10, false, 0, 0).willing());
        assertFalse(CannibalDrive.carrion(0, 1, 30, 30, false, 0, 0).willing());
        assertTrue(CannibalDrive.carrion(0, 0, 30, 30, false, 0, 0).willing());
    }

    @Test
    void lowScornStillRequiresTheWillingnessFloor() {
        var traits = new Temperament(55, 20, 0, 60, 20);
        assertTrue(CannibalDrive.hunt(10, traits, 6, 0, 42).willing());
        assertFalse(CannibalDrive.hunt(10, traits, 7, 0, 42).willing());
    }

    @Test
    void aGuardsFearOfTheWatcherCanTalkAHungryEaterOutOfTheMeal() {
        // The `carrion` eater (friendliness and self-control 10, nutrition 2) scores 40.5: it eats while it fears no guard it sees,
        // still eats at one puff's fear (14, score 37) and stops at two (28, score 33.5): the return after a drive-off is bounded.
        assertTrue(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 0).willing());
        assertTrue(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 14).willing());
        assertFalse(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 28).willing());
        assertFalse(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 56).willing());
        // The penalty is a quarter of the fear.
        assertEquals(CannibalDrive.carrion(2, 0, 10, 10, false, 0, 0).score() - 10,
                CannibalDrive.carrion(2, 0, 10, 10, false, 0, 40).score(), 1e-9);
    }

    @Test
    void theTieAndTheStatsDecideWhoGuardsAndWhoOnlyWitnesses() {
        // The `carrion` mates, nutrition 2, mate's body: bold (95/95/95, attachment 75) and timid (95/95/10, 75) guard, with or without the course of grief.
        for (boolean mourning : new boolean[]{false, true}) {
            double tie = CannibalDrive.bondBonus(true, false, mourning, 1f);
            assertTrue(CannibalDrive.guard(tie, 95, 75, 95, 95, 0, 2).willing(), "bold, mourning " + mourning);
            assertTrue(CannibalDrive.guard(tie, 95, 75, 10, 95, 0, 2).willing(), "timid, mourning " + mourning);
            // The low-friendliness mate (10/15/10, attachment 60) only witnesses, even grieving at full bond: 36.75 and 48.75.
            assertFalse(CannibalDrive.guard(tie, 10, 60, 15, 10, 0, 2).willing(), "low-friendliness, mourning " + mourning);
        }
        assertEquals(48.75, CannibalDrive.guard(CannibalDrive.bondBonus(true, false, true, 1f), 10, 60, 15, 10, 0, 2).score(), 1e-9);
        // Fondness for the dead tips the same mate into guarding at full bond: 20 is not enough, 30 is.
        double grieving = CannibalDrive.bondBonus(true, false, true, 1f);
        assertFalse(CannibalDrive.guard(grieving, 10, 60, 15, 10, 20, 2).willing());
        assertTrue(CannibalDrive.guard(grieving, 10, 60, 15, 10, 30, 2).willing());
        // Starvation itself weighs against it: the same mate, fed, guards at what it would not starving.
        assertTrue(CannibalDrive.guard(CannibalDrive.bondBonus(true, false, false, 1f), 10, 60, 15, 10, 0, 12).score()
                > CannibalDrive.guard(CannibalDrive.bondBonus(true, false, false, 1f), 10, 60, 15, 10, 0, 2).score());
        // Kin further from the dead has less behind it: at full closeness, other kin is 18, a mate's 28, a child's 30; grief adds 8, 12, 10.
        assertEquals(18, CannibalDrive.bondBonus(false, false, false, 1f), 1e-9);
        assertEquals(26, CannibalDrive.bondBonus(false, false, true, 1f), 1e-9);
        assertEquals(28, CannibalDrive.bondBonus(true, false, false, 1f), 1e-9);
        assertEquals(40, CannibalDrive.bondBonus(true, false, true, 1f), 1e-9);
        assertEquals(30, CannibalDrive.bondBonus(false, true, false, 1f), 1e-9);
        assertEquals(40, CannibalDrive.bondBonus(false, true, true, 1f), 1e-9);
        assertEquals(0, CannibalDrive.bondBonus(true, false, true, 0f), 1e-9);
    }

    @Test
    void bondBonusScalesWithClosenessSoBriefMateWitnessesAndDeepMatesGuard() {
        // Deep bonded mates (BD-17 mate_guard / mate_refuse: 95/95/95/75 and 95/95/10/75, aff=30) keep closeness 1.0 and guard.
        float deepC = Bonds.Closeness.of(Lost.PARTNER, false, 30, 95, 75);
        assertEquals(1f, deepC, 1e-5f);
        assertTrue(CannibalDrive.guard(CannibalDrive.bondBonus(true, false, true, deepC), 95, 75, 95, 95, 30, 2).willing());
        assertTrue(CannibalDrive.guard(CannibalDrive.bondBonus(true, false, true, deepC), 95, 75, 10, 95, 30, 2).willing());

        // Brief-sad mate (BD-17 mate_brief: F=20, SC=40, B=25, A=55, aff=10) has closeness ~0.415 and witnesses instead of guarding.
        float briefC = Bonds.Closeness.of(Lost.PARTNER, false, 10, 20, 55);
        assertEquals(.415f, briefC, .005f);
        var briefStarving = CannibalDrive.guard(CannibalDrive.bondBonus(true, false, true, briefC), 20, 55, 25, 40, 10, 2);
        var briefFed = CannibalDrive.guard(CannibalDrive.bondBonus(true, false, true, briefC), 20, 55, 25, 40, 10, 12);
        assertFalse(briefStarving.willing(), "mate_brief starving must witness: score=" + briefStarving.score());
        assertFalse(briefFed.willing(), "mate_brief fed must also witness: score=" + briefFed.score());

        // Cold kin (BD-17 kin_cold: sibling, F=5, SC=30, B=45, A=15, aff=-10, nut=60) has closeness ~0.018 and never guards.
        float coldC = Bonds.Closeness.of(Lost.OTHER, true, -10, 5, 15);
        var cold = CannibalDrive.guard(CannibalDrive.bondBonus(false, false, false, coldC), 5, 15, 45, 30, -10, 60);
        assertFalse(cold.willing(), "kin_cold must not guard: score=" + cold.score());
        assertTrue(cold.score() < 25, "kin_cold guard will is very low: " + cold.score());
    }

    @Test
    void theTimidGuardsPersistenceAndTheEatersWaitAreBounded() {
        // 480..720 ticks, always inside the whole guard's 900-tick limit.
        assertEquals(480, CannibalDrive.persistence(0, 0));
        assertEquals(480, CannibalDrive.persistence(30, 30));
        assertEquals(700, CannibalDrive.persistence(75, 95));
        assertEquals(720, CannibalDrive.persistence(100, 100));
        // The driven-off eater waits 120 ticks, up to 480 as its fear of the guard reaches 60: the carrion ladder 14/28/42/56 waits 204/288/372/456.
        assertEquals(120, CannibalDrive.hesitation(0));
        assertEquals(204, CannibalDrive.hesitation(14));
        assertEquals(288, CannibalDrive.hesitation(28));
        assertEquals(372, CannibalDrive.hesitation(42));
        assertEquals(456, CannibalDrive.hesitation(56));
        assertEquals(480, CannibalDrive.hesitation(60));
        assertEquals(480, CannibalDrive.hesitation(100));
    }

    @Test
    void stenchOverSharedTolerancePushesBackBorderlineEaterWhileStrongerHungerPushesThrough() {
        // Shared tolerance of a low-trait stranger (SC=10, B=50): ~0.187.
        double tol = RemainsRot.baseTolerance(10, 50);
        double farExcess = RemainsRot.excess(RemainsRot.intensity(7.0, 0), tol);
        double midExcess = RemainsRot.excess(RemainsRot.intensity(3.0, 0), tol);
        double nearExcess = RemainsRot.excess(RemainsRot.intensity(1.2, 0), tol);
        assertEquals(0, farExcess, 1e-9);
        assertTrue(midExcess > 0.5 && nearExcess > 1.2);

        // Mildly eligible eater (nut=3.0, F=10, SC=10): willing outside smell, pushed back by stench on approach.
        assertTrue(CannibalDrive.carrion(3.0f, 0, 10, 10, false, 0, 0, farExcess).willing());
        assertFalse(CannibalDrive.carrion(3.0f, 0, 10, 10, false, 0, 0, midExcess).willing());

        // Stronger hunger (BD-17 starving eater: nut=2.0, F=10, SC=10) pushes through fresh stench right up to contact.
        assertTrue(CannibalDrive.carrion(2.0f, 0, 10, 10, false, 0, 0, midExcess).willing());
        assertTrue(CannibalDrive.carrion(2.0f, 0, 10, 10, false, 0, 0, nearExcess).willing());
        // Even at 0.85 blocks (solid AABB edge), fresh stench still lets nut=2.0 push through.
        double edgeExcess = RemainsRot.excess(RemainsRot.intensity(0.85, 0), tol);
        assertTrue(CannibalDrive.carrion(2.0f, 0, 10, 10, false, 0, 0, edgeExcess).willing());

        // Stale corpse stench overwhelms nut=0 at 10/10, while an extreme 0/0 body still forces through.
        double staleNearExcess = RemainsRot.excess(RemainsRot.intensity(1.4, 1.0), tol);
        assertFalse(CannibalDrive.carrion(0f, 1, 10, 10, false, 0, 0, staleNearExcess).willing());
        assertTrue(CannibalDrive.carrion(0f, 1, 0, 0, false, 0, 0, staleNearExcess).willing());

        // Shared tolerance (not a fixed constant): higher tolerance gives smaller excess and higher carrion score at the same distance.
        double stoicTol = RemainsRot.baseTolerance(80, 80);
        double kinTol = RemainsRot.tolerance(tol, 0.5, 0, 50);
        assertTrue(RemainsRot.excess(RemainsRot.intensity(1.4, 0), stoicTol) < nearExcess);
        assertTrue(RemainsRot.excess(RemainsRot.intensity(1.4, 0), kinTol) < nearExcess);
        assertTrue(CannibalDrive.carrion(2.0f, 0, 10, 10, false, 0, 0, RemainsRot.excess(RemainsRot.intensity(1.4, 0), stoicTol)).score()
                > CannibalDrive.carrion(2.0f, 0, 10, 10, false, 0, 0, RemainsRot.excess(RemainsRot.intensity(1.4, 0), tol)).score());
    }

    @Test
    void stenchRangesAndConditionChangedRetryPreventProbeRetreatLoops() {
        // Approach pace slows smoothly from 1.0 (no stench) through 0.95..0.62.
        assertEquals(1.0, CannibalDrive.approachSpeed(0), 1e-9);
        assertEquals(0.95, CannibalDrive.approachSpeed(1e-6), 1e-4);
        assertEquals(0.62, CannibalDrive.approachSpeed(1.0), 1e-9);
        assertTrue(CannibalDrive.approachSpeed(0.3) > CannibalDrive.approachSpeed(0.8));

        // Flinch excess (0.22..0.38), flinch duration (18..32), probe hold (35..55), stench backoff (300..800) are shifted ranges.
        assertEquals(0.22, CannibalDrive.flinchExcess(10), 1e-9);
        assertEquals(0.38, CannibalDrive.flinchExcess(85), 1e-9);
        assertTrue(CannibalDrive.flinchExcess(50) > 0.22 && CannibalDrive.flinchExcess(50) < 0.38);

        assertEquals(18, CannibalDrive.flinchTicks(0, 85));
        assertEquals(32, CannibalDrive.flinchTicks(1, 10));
        assertTrue(CannibalDrive.flinchTicks(0.5, 50) >= 18 && CannibalDrive.flinchTicks(0.5, 50) <= 32);

        assertEquals(35, CannibalDrive.probeTicks(0, 10));
        assertEquals(55, CannibalDrive.probeTicks(1, 80));
        assertTrue(CannibalDrive.probeTicks(0.5, 40) > CannibalDrive.PROBE_CUE_DELAY + 15);

        assertEquals(300, CannibalDrive.stenchBackoff(0));
        assertEquals(800, CannibalDrive.stenchBackoff(1));

        // Retrying the same body after stench retreat requires conditions to change (hunger rose or felt stench eased).
        assertFalse(CannibalDrive.stenchRetryAllowed(3.0f, 3.0f, 1.8, 1.8));
        assertFalse(CannibalDrive.stenchRetryAllowed(3.0f, 2.7f, 1.8, 1.9));
        assertFalse(CannibalDrive.stenchRetryAllowed(0.0f, 0.0f, 3.3, 3.5)); // nut=0 against stale corpse never loops
        assertTrue(CannibalDrive.stenchRetryAllowed(3.0f, 2.5f, 1.8, 1.8));  // hunger rose
        assertTrue(CannibalDrive.stenchRetryAllowed(3.0f, 3.0f, 1.8, 1.6));  // stench eased
    }

    @Test
    void guardTriggerRequiresAttemptCueAndSightNeverApproachForeknowledge() {
        // Eater emits Cue.CARRION_ATTEMPT only after arriving and lowering mouth (probeElapsed >= PROBE_CUE_DELAY) or on bite; never on approach or offering.
        assertFalse(CannibalDrive.emitsAttemptCue(false, false, 0, false));
        assertFalse(CannibalDrive.emitsAttemptCue(false, false, 30, false));
        assertFalse(CannibalDrive.emitsAttemptCue(false, true, 0, false));
        assertFalse(CannibalDrive.emitsAttemptCue(false, true, CannibalDrive.PROBE_CUE_DELAY - 1, false));
        assertTrue(CannibalDrive.emitsAttemptCue(false, true, CannibalDrive.PROBE_CUE_DELAY, false));
        assertTrue(CannibalDrive.emitsAttemptCue(false, true, 0, true));
        // Offered fresh remains (BD-20) never emit the carrion attempt cue.
        assertFalse(CannibalDrive.emitsAttemptCue(true, true, CannibalDrive.PROBE_CUE_DELAY, false));
        assertFalse(CannibalDrive.emitsAttemptCue(true, true, 40, true));

        // Guard trigger requires the cue AND actual sight of the kin remains within guard range.
        assertFalse(CannibalDrive.guardTrigger(false, true, true, true, true), "must not react without cue");
        assertFalse(CannibalDrive.guardTrigger(true, false, true, true, true), "heard-only without seeing remains must not trigger");
        assertFalse(CannibalDrive.guardTrigger(true, true, false, true, true), "unrelated body must not trigger");
        assertFalse(CannibalDrive.guardTrigger(true, true, true, false, true), "ineligible body must not trigger");
        assertFalse(CannibalDrive.guardTrigger(true, true, true, true, false), "out of guard range must not trigger");
        assertTrue(CannibalDrive.guardTrigger(true, true, true, true, true));

        // Guard persistence check uses only guard's own perception (visible, non-fleeing, within 7 blocks), never eater's internal mode.
        assertTrue(CannibalDrive.guardSeesEaterAtBody(true, false, 4.0, 49.0));
        assertFalse(CannibalDrive.guardSeesEaterAtBody(true, true, 4.0, 49.0), "fleeing eater counts as driven out");
        assertFalse(CannibalDrive.guardSeesEaterAtBody(false, false, 4.0, 49.0), "unseen eater is not seen at body");
        assertFalse(CannibalDrive.guardSeesEaterAtBody(true, false, 50.0, 49.0), "beyond 7 blocks is out of range");
    }

    @Test
    void aBoldFitMateRushesTheEaterAndAModerateOneProtests() {
        assertTrue(CannibalDrive.guardAttacks(60, 0, 0, true));
        assertFalse(CannibalDrive.guardAttacks(40, 0, 0, true));
        assertFalse(CannibalDrive.guardAttacks(95, 0, 0, false), "unfit mate never attacks");
    }

    @Test
    void aWillingDriveWantsInProportionToItsMarginAndAnUnwillingOneNotAtAll() {
        assertEquals(0, new CannibalDrive(30, 35).strength());
        assertEquals(50, new CannibalDrive(35, 35).strength());
        assertEquals(62, new CannibalDrive(47, 35).strength(), 1e-9);
        assertEquals(100, new CannibalDrive(500, 35).strength());
        // A stronger stench makes leaving it a stronger want, never below the floor or above the cap.
        assertTrue(CannibalDrive.avoidStrength(0) < CannibalDrive.avoidStrength(.5));
        assertEquals(90, CannibalDrive.avoidStrength(7));
        // Hunger softens disgust smoothly, especially beside the only food store.
        assertEquals(CannibalDrive.avoidStrength(.8), CannibalDrive.avoidStrength(.8, 40f, true), 1e-6);
        assertTrue(CannibalDrive.avoidStrength(.8, 10f, false) < CannibalDrive.avoidStrength(.8, 40f, false));
        assertTrue(CannibalDrive.avoidStrength(.8, 5f, true) < CannibalDrive.avoidStrength(.8, 5f, false));
        assertTrue(CannibalDrive.avoidStrength(.8, 0f, true) < 20.0);
        // A perceived living danger outweighs even maximum rotting-corpse stench numerically.
        double predatorPull = io.github.longshou.mcyukkuri.perception.DangerMath.liveDangerPull(true, 40, 6.0);
        double suppressed = CannibalDrive.avoidStrength(1.0, 35f, false, predatorPull);
        assertTrue(suppressed < predatorPull, "avoid=" + suppressed + " must stay below predator=" + predatorPull);
        assertEquals(0.0, CannibalDrive.avoidStrength(.4, 35f, false, predatorPull), 1e-9);
        assertEquals(CannibalDrive.avoidStrength(.8, 35f, false), CannibalDrive.avoidStrength(.8, 35f, false, 0.0), 1e-9);
    }

    @Test
    void aRefusedGiftIsOneDecisionUntilEitherSideReallyChanges() {
        var fact = CannibalDrive.offerFact(12, 1.4f, .42f);
        // The same hunger and need read the same fact: the refusal holds.
        assertEquals(fact, CannibalDrive.offerFact(12.9f, 1.4f, .45f));
        // The child's need deepening (nutrition or health) or the parent's own hunger deepening is a new decision.
        assertFalse(fact.equals(CannibalDrive.offerFact(12, .9f, .42f)));
        assertFalse(fact.equals(CannibalDrive.offerFact(12, 1.4f, .3f)));
        assertFalse(fact.equals(CannibalDrive.offerFact(8, 1.4f, .42f)));
    }

    @Test
    void temptStyleReflectsNumbersAcrossAllFourBranches() {
        // High friendliness/self-control/attachment leans ashamed.
        assertEquals(CannibalDrive.TemptStyle.ASHAMED,
                CannibalDrive.temptStyle(2.0f, 1.0f, 35, 35, 30, 80, 10f, 0.0f));
        // Low friendliness & self-control with boldness leans greedy (carrion_guard raider stats).
        assertEquals(CannibalDrive.TemptStyle.GREEDY,
                CannibalDrive.temptStyle(2.0f, 1.0f, 10, 10, 50, 50, 10f, 0.0f));
        // Near-zero nutrition or low health leans desperate.
        assertEquals(CannibalDrive.TemptStyle.DESPERATE,
                CannibalDrive.temptStyle(0.1f, 0.35f, 10, 10, 50, 50, 10f, 0.0f));
        // High unease and deeply negative comfort leans hollow.
        assertEquals(CannibalDrive.TemptStyle.HOLLOW,
                CannibalDrive.temptStyle(2.0f, 1.0f, 10, 10, 40, 50, 80f, -0.8f));
        // Neutral middle stats with no pressure fall back to plain.
        assertEquals(CannibalDrive.TemptStyle.PLAIN,
                CannibalDrive.temptStyle(3.0f, 1.0f, 20, 20, 20, 20, 0f, 0.0f));
    }

    @Test
    void suspicionWeighsEvidenceAndLeavesPassersByAndMourningKinAlone() {
        // A hot-headed non-grieving guard has the lowest warn threshold (30), yet a passer-by walking past stays well below it.
        double hotWarn = CannibalDrive.warnThreshold(95, 10, 0, CannibalDrive.griefWeight(false, false));
        double hotAct = CannibalDrive.actThreshold(95, 10, 0, CannibalDrive.griefWeight(false, false));
        assertEquals(30.0, hotWarn, 1e-9);
        assertEquals(62.0, hotAct, 1e-9);
        double passerBy = CannibalDrive.suspicion(2.2, 0, false, false, false, 0, 0, false);
        assertTrue(passerBy < hotWarn, "passer-by must not be warned: " + passerBy + " >= " + hotWarn);

        // Mourning kin standing beside the dead for a long time are trusted until they open mouth or bite.
        double mourningKin = CannibalDrive.suspicion(1.3, 240, false, false, false, 20, 0, true);
        assertTrue(mourningKin < hotWarn, "mourning kin must not be warned: " + mourningKin);
        double kinBiting = CannibalDrive.suspicion(1.3, 240, true, true, true, 20, 0, true);
        assertTrue(kinBiting >= hotAct, "kin biting must override trust: " + kinBiting);

        // Evidence rises monotonically: nearness < lingering < sniffing < open mouth < bite.
        double nearOnly = CannibalDrive.suspicion(1.5, 0, false, false, false, 0, 0, false);
        double lingering = CannibalDrive.suspicion(1.5, 140, false, false, false, 0, 0, false);
        double sniffing = CannibalDrive.suspicion(1.5, 140, true, false, false, 0, 0, false);
        double openMouth = CannibalDrive.suspicion(1.5, 140, true, true, false, 0, 0, false);
        double biting = CannibalDrive.suspicion(1.5, 140, true, true, true, 0, 0, false);
        assertTrue(nearOnly < lingering && lingering < sniffing && sniffing < openMouth && openMouth < biting);
    }

    @Test
    void hotHeadedAndOnceDeceivedGuardsActEarlierWhileGrievingAndTimidActLater() {
        double hotWarn = CannibalDrive.warnThreshold(95, 10, 0, 0);
        double calmWarn = CannibalDrive.warnThreshold(50, 50, 0, 0);
        double timidWarn = CannibalDrive.warnThreshold(10, 50, 20, 0);
        double grievingWarn = CannibalDrive.warnThreshold(50, 50, 0, CannibalDrive.griefWeight(true, false));
        double lightGriefWarn = CannibalDrive.warnThreshold(50, 50, 0, CannibalDrive.griefWeight(false, true));
        assertTrue(hotWarn < calmWarn);
        assertTrue(calmWarn < lightGriefWarn && lightGriefWarn < grievingWarn);
        assertTrue(calmWarn < timidWarn);

        // Hot-headed non-grieving guard warns on sniffing and steps in on open mouth before the bite.
        double sniffOnly = CannibalDrive.suspicion(1.5, 0, true, false, false, 0, 0, false);
        double mouthFirst = CannibalDrive.suspicion(1.5, 120, true, true, false, 0, 0, false);
        assertTrue(sniffOnly >= hotWarn && sniffOnly < CannibalDrive.actThreshold(95, 10, 0, 0));
        assertTrue(mouthFirst >= CannibalDrive.actThreshold(95, 10, 0, 0));

        // Grieving bold mate (carrion_guard cp_mate_bold: B=95, SC=95, PEAK grief) warns on open mouth and acts on bite,
        // unless once-deceived (priorOffenses=1), which pushes open mouth across actThreshold.
        double boldGriefWarn = CannibalDrive.warnThreshold(95, 95, 0, CannibalDrive.griefWeight(true, false));
        double boldGriefAct = CannibalDrive.actThreshold(95, 95, 0, CannibalDrive.griefWeight(true, false));
        assertTrue(sniffOnly < boldGriefWarn, "grieving bold mate watches quietly while eater sniffs");
        assertTrue(mouthFirst >= boldGriefWarn && mouthFirst < boldGriefAct, "warns on open mouth first time");
        double mouthRepeat = CannibalDrive.suspicion(1.5, 120, true, true, false, 0, 1, false);
        assertTrue(mouthRepeat >= boldGriefAct, "once-deceived guard acts earlier on open mouth");
    }

    @Test
    void standingNearNeverBecomesAnAttackHoweverOftenItOffended() {
        // A once-deceived hot head beside one that only lingers: far past the threshold, yet it has not reached for the body.
        double near = CannibalDrive.suspicion(1.0, 240, false, false, false, -30, 2, false);
        double actAt = CannibalDrive.actThreshold(95, 10, 0, 0);
        assertTrue(near >= actAt);
        assertFalse(CannibalDrive.stepsIn(near, actAt, false));
        assertTrue(CannibalDrive.stepsIn(near, actAt, true));
    }

    @Test
    void theStarvingHurryAndTheSelfControlledHesitate() {
        double starving = CannibalDrive.haste(0f, 1f), peckish = CannibalDrive.haste(3f, 1f);
        assertEquals(1.0, starving, 1e-9);
        assertEquals(0.0, peckish, 1e-9);
        assertTrue(CannibalDrive.hurried(45, starving) < CannibalDrive.hurried(45, peckish));
        assertTrue(CannibalDrive.openMouthTicks(85, peckish) > CannibalDrive.openMouthTicks(20, peckish));
        assertTrue(CannibalDrive.openMouthTicks(50, starving) < CannibalDrive.openMouthTicks(50, peckish));
        assertTrue(CannibalDrive.readTicks(50, starving) > 0);
        assertTrue(CannibalDrive.openMouthTicks(0, starving) >= 15, "even the starving one's open mouth is seen");
    }

    @Test
    void theSmellThatSickensAndDrawsShowsByCharacter() {
        assertEquals("bold", CannibalDrive.drawnStyle(75, 50));
        assertEquals("controlled", CannibalDrive.drawnStyle(45, 75));
        assertEquals("waver", CannibalDrive.drawnStyle(20, 20));
        assertEquals("waver", CannibalDrive.drawnStyle(50, 50), "an ordinary one gives in to a peek");
    }
}
