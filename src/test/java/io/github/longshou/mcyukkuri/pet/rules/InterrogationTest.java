package io.github.longshou.mcyukkuri.pet.rules;

import static io.github.longshou.mcyukkuri.pet.rules.Interrogation.Kind.ASK;
import static io.github.longshou.mcyukkuri.pet.rules.Interrogation.Kind.ASK_GOOD;
import static io.github.longshou.mcyukkuri.pet.rules.Interrogation.Kind.QUESTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.pet.rules.Interrogation.Outcome;
import io.github.longshou.mcyukkuri.pet.rules.Interrogation.Standing;
import io.github.longshou.mcyukkuri.pet.rules.Interrogation.Subject;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class InterrogationTest {
    /** Obedient, clinging, timid and plain-minded: breaks easily. */
    private static final Subject MEEK = new Subject(85, 80, 15, 50, 60, .5);
    /** Bold, clever, disobedient and unafraid: holds its ground and makes things up. */
    private static final Subject SLY = new Subject(15, 25, 90, 85, 75, .05);
    /** Dim and weak-willed: its mouth runs ahead of it. */
    private static final Subject DIM = new Subject(45, 50, 50, 15, 10, .2);
    private static final Subject MIDDLING = new Subject(50, 50, 50, 50, 50, .3);
    /** Holds cold, breaks under tension: middling nerve, leaning on neither obedience nor fear, with sense enough that its mouth does not run (the pet_ladder scene's lad_a/lad_b numbers). */
    private static final Subject BORDER = new Subject(50, 35, 35, 60, 35, 0);
    private static final UUID OWNER = new UUID(1, 1);
    private static final long TTL = 24000;
    private static final double[] ROLLS = {0, .05, .2, .4, .6, .8, .95, .999};
    private static final List<Subject> ALL = List.of(MEEK, SLY, DIM, new Subject(50, 50, 50, 50, 50, .3), new Subject(0, 0, 0, 0, 0, 1),
            new Subject(100, 100, 100, 100, 100, 0));

    private static Standing standing(GuiltState state, boolean lied, boolean evidence, double tension) {
        return new Standing(state, lied, evidence, tension);
    }

    @Test void anInnocentPetNeverOwnsUpSlipsDeniesOrBluffsWhateverItsNumbersAndTheRoll() {
        var innocents = Set.of(Outcome.PLAIN, Outcome.INNOCENT_PROUD, Outcome.INNOCENT_CONFUSED, Outcome.INNOCENT_SAD, Outcome.INNOCENT_SCARED);
        for (var kind : Interrogation.Kind.values())
            for (var subject : ALL)
                for (double tension = 0; tension <= 1; tension += .25)
                    for (double roll : ROLLS)
                        for (boolean evidence : new boolean[] {false, true})
                            assertTrue(innocents.contains(Interrogation.decide(kind, subject, standing(GuiltState.NONE, false, evidence, tension), roll)),
                                    kind + " " + subject + " tension " + tension + " roll " + roll);
    }

    @Test void anInnocentPetBragsIsPuzzledThenWrongedAndTheTimidOnesAreAfraid() {
        var none = standing(GuiltState.NONE, false, false, 0);
        assertEquals(Outcome.PLAIN, Interrogation.decide(ASK, SLY, none, .5));
        assertEquals(Outcome.INNOCENT_PROUD, Interrogation.decide(ASK_GOOD, SLY, none, .5));
        assertEquals(Outcome.INNOCENT_SCARED, Interrogation.decide(ASK_GOOD, new Subject(60, 60, 60, 60, 60, .8), none, .5));
        assertEquals(Outcome.INNOCENT_CONFUSED, Interrogation.decide(QUESTION, SLY, none, .5));
        assertEquals(Outcome.INNOCENT_SCARED, Interrogation.decide(QUESTION, MEEK, none, .5));
        assertEquals(Outcome.INNOCENT_SAD, Interrogation.decide(QUESTION, SLY, standing(GuiltState.NONE, false, false, .5), .5),
                "asked again, the puzzled one is wronged");
    }

    @Test void aPetThatWasAlreadyFoundOutAndPunishedFlinchesInsteadOfBraggingOrOwningUpTwice() {
        var exposed = standing(GuiltState.EXPOSED, false, true, 0);
        assertEquals(Outcome.PLAIN, Interrogation.decide(ASK, DIM, exposed, 0));
        for (var kind : List.of(ASK_GOOD, QUESTION))
            for (var subject : ALL)
                for (double roll : ROLLS) assertEquals(Outcome.INNOCENT_SCARED, Interrogation.decide(kind, subject, exposed, roll));
    }

    @Test void aBrokenDenialIsExposedByRealEvidenceForEveryPetAndRoll() {
        for (boolean lied : new boolean[] {false, true})
            for (var subject : ALL)
                for (double roll : ROLLS)
                    assertEquals(Outcome.EXPOSED_LIE, Interrogation.decide(QUESTION, subject, standing(GuiltState.SUSPECTED, lied, true, 0), roll));
    }

    @Test void withoutEvidenceThePressIsABluffOnlyTheMeekFallFor() {
        var denied = standing(GuiltState.SUSPECTED, true, false, 0);
        for (double roll : ROLLS) {
            var sly = Interrogation.decide(QUESTION, SLY, denied, roll);
            assertTrue(sly == Outcome.LIE || sly == Outcome.DENY, "a bold, unafraid pet outlasts a bluff at roll " + roll + ": " + sly);
        }
        assertEquals(Outcome.CONFESS_UNDER_PRESSURE, Interrogation.decide(QUESTION, MEEK, denied, .05));
        assertEquals(Outcome.LIE, Interrogation.decide(QUESTION, MEEK, denied, .999), "a meek liar that holds keeps its lie");
        assertEquals(Outcome.DENY, Interrogation.decide(QUESTION, MEEK, standing(GuiltState.SUSPECTED, false, false, 0), .999));
    }

    @Test void theFirstSternQuestionSlipsBreaksOrDeniesByTheNumbers() {
        var secret = standing(GuiltState.SECRET, false, false, 0);
        assertEquals(Outcome.SLIP_UP, Interrogation.decide(QUESTION, DIM, secret, .05), "a dim, weak-willed pet blurts it");
        for (double roll : ROLLS) {
            var out = Interrogation.decide(QUESTION, SLY, secret, roll);
            assertEquals(Outcome.LIE, out, "a bold clever pet without anything held against it lies at roll " + roll);
        }
        assertEquals(Outcome.CONFESS_UNDER_PRESSURE, Interrogation.decide(QUESTION, MEEK, secret, .1));
        assertEquals(Outcome.DENY, Interrogation.decide(QUESTION, new Subject(15, 25, 90, 40, 75, .05), secret, .9),
                "a bold pet that is not clever denies without an excuse");
    }

    @Test void whatTheOwnerHoldsAndEarlierQuestionsBreakAPetThatWouldHaveHeldOut() {
        var middling = new Subject(50, 50, 50, 50, 50, .3);
        int plain = confessions(middling, standing(GuiltState.SECRET, false, false, 0));
        int held = confessions(middling, standing(GuiltState.SECRET, false, true, 0));
        int worn = confessions(middling, standing(GuiltState.SECRET, false, false, 1));
        assertTrue(held > plain, "evidence makes it likelier to break: " + held + " vs " + plain);
        assertTrue(worn > plain, "the questions before this one wear it down: " + worn + " vs " + plain);
    }

    private static int confessions(Subject subject, Standing standing) {
        int count = 0;
        for (int i = 0; i < 100; i++)
            if (Interrogation.decide(QUESTION, subject, standing, i / 100.0) == Outcome.CONFESS_UNDER_PRESSURE) count++;
        return count;
    }

    @Test void theProbeMakesTheDimBlurtTheBoldBluffAndTheRestSweat() {
        var secret = standing(GuiltState.SECRET, false, false, 0);
        assertEquals(Outcome.SLIP_UP, Interrogation.decide(ASK_GOOD, DIM, secret, .01));
        assertEquals(Outcome.BLUFF, Interrogation.decide(ASK_GOOD, SLY, secret, .99));
        assertEquals(Outcome.SWEAT, Interrogation.decide(ASK_GOOD, MEEK, secret, .99));
        for (var subject : ALL)
            for (double roll : ROLLS) {
                var out = Interrogation.decide(ASK_GOOD, subject, secret, roll);
                assertTrue(out == Outcome.SLIP_UP || out == Outcome.BLUFF || out == Outcome.SWEAT, "the probe never decides the matter: " + out);
            }
    }

    @Test void theHowAreYouLetsADimMouthRunAwayANervyOneStammerAndABoldCleverOneChangeTheSubject() {
        var secret = standing(GuiltState.SECRET, false, false, 0);
        assertEquals(Outcome.STAMMER, Interrogation.decide(ASK, MEEK, secret, .5));
        assertEquals(Outcome.DEFLECT, Interrogation.decide(ASK, SLY, secret, 0), "a clever pet's mouth never runs away");
        assertEquals(Outcome.SLIP_UP, Interrogation.decide(ASK, DIM, secret, 0));
        assertEquals(Outcome.STAMMER, Interrogation.decide(ASK, DIM, secret, .99));
        assertEquals(Outcome.PLAIN, Interrogation.decide(ASK, MIDDLING, secret, .5), "an unremarkable pet answers plainly");
        for (var subject : ALL)
            for (double roll : ROLLS) {
                var out = Interrogation.decide(ASK, subject, secret, roll);
                assertTrue(out == Outcome.SLIP_UP || out == Outcome.STAMMER || out == Outcome.DEFLECT || out == Outcome.PLAIN, "how-are-you never decides the matter: " + out);
            }
    }

    @Test void tensionOnlyEverMakesAGuiltyPetBreakSooner() {
        for (var kind : List.of(ASK_GOOD, QUESTION))
            for (var subject : ALL)
                for (var state : List.of(GuiltState.SECRET, GuiltState.SUSPECTED)) {
                    int before = -1;
                    for (int step = 0; step <= 10; step++) {
                        int broke = 0;
                        for (int i = 0; i < 200; i++) {
                            var out = Interrogation.decide(kind, subject, standing(state, false, false, step / 10.0), i / 200.0);
                            if (out == Outcome.SLIP_UP || out == Outcome.CONFESS_UNDER_PRESSURE) broke++;
                        }
                        assertTrue(broke >= before, kind + " " + state + " " + subject + " tension " + step / 10.0 + ": " + broke + " after " + before);
                        before = broke;
                    }
                }
        assertTrue(confessions(BORDER, standing(GuiltState.SECRET, false, false, 1)) > confessions(BORDER, standing(GuiltState.SECRET, false, false, 0)));
    }

    @Test void theStepsAddMoreUneaseTheSternerTheyAreAndToAPetWithSomethingToHide() {
        for (boolean guilty : new boolean[] {false, true}) {
            assertTrue(Interrogation.gain(ASK, guilty) < Interrogation.gain(ASK_GOOD, guilty));
            assertTrue(Interrogation.gain(ASK_GOOD, guilty) < Interrogation.gain(QUESTION, guilty));
        }
        for (var kind : Interrogation.Kind.values()) assertTrue(Interrogation.gain(kind, true) >= Interrogation.gain(kind, false));
        assertEquals(0, Interrogation.gain(ASK, false), "a friendly how-are-you costs a pet with nothing to hide nothing");
        assertEquals(10, Interrogation.gain(QUESTION, false));
        assertEquals(16, Interrogation.gain(QUESTION, true));
        assertEquals(19, Interrogation.TENSION_FULL);
        assertEquals(0, Interrogation.tension(0), 0);
        assertEquals(1, Interrogation.tension(Interrogation.TENSION_FULL * 3), 0);
        assertTrue(Interrogation.tension(10) < Interrogation.tension(20));
    }

    /** A pet's unease driven through {@link Sweetness#impulse} with home ease (-2/min, sampled every 100 ticks). */
    private static final class MindSim {
        final Sweetness math = new Sweetness();
        float unease;
        long clock;

        MindSim(float unease) { this.unease = unease; }

        void advance(long to) {
            for (; clock + 100 <= to; clock += 100) {
                unease = Math.clamp(unease - 2f * 100 / 1200, 0, 100);
                math.sample(clock + 100, unease < MindLife.UNEASY);
            }
        }

        float hit(long at, Sweetness.Channel channel, float mag, String act, int tau) {
            advance(at);
            var felt = math.impulse(channel, at, mag, OWNER, true, act, null, tau, TTL);
            unease = Math.min(100, unease + felt.felt());
            return felt.felt();
        }

        float question(long at, Subject subject, Interrogation.Kind kind, boolean guilty) {
            float gain = Interrogation.gain(kind, guilty);
            var channel = kind == QUESTION ? Sweetness.Channel.HUMILIATION : Sweetness.Channel.DREAD;
            return gain > 0 ? hit(at, channel, gain * Interrogation.sensitivity(subject), "question", Interrogation.QUESTION_TAU) : 0;
        }
    }

    /** Plays the steps 150 ticks apart (as in pet_ladder) for a pet whose calm unease is {@code calm}, using damped {@link Sweetness} impulses. */
    private static List<Outcome> climb(Subject subject, GuiltState state, boolean evidence, double roll, float calm, Interrogation.Kind... steps) {
        var outcomes = new java.util.ArrayList<Outcome>();
        var sim = new MindSim(calm);
        boolean guilty = state == GuiltState.SECRET || state == GuiltState.SUSPECTED;
        long tick = 0;
        for (var kind : steps) {
            sim.advance(tick);
            var out = Interrogation.decide(kind, subject, standing(state, false, evidence, Interrogation.tension(sim.unease)), roll);
            outcomes.add(out);
            sim.question(tick, subject, kind, guilty);
            tick += 150;
        }
        return outcomes;
    }

    @Test void aBorderlinePetDeniesWhenAskedColdButBreaksAfterTheLadder() {
        int coldBreaks = 0, ladderBreaks = 0, coldHolds = 0;
        for (int i = 0; i < 1000; i++) {
            double roll = i / 1000.0;
            var cold = climb(BORDER, GuiltState.SECRET, false, roll, 0, QUESTION).get(0);
            var ladder = climb(BORDER, GuiltState.SECRET, false, roll, 0, ASK, ASK_GOOD, QUESTION).get(2);
            if (cold == Outcome.CONFESS_UNDER_PRESSURE) coldBreaks++;
            if (cold == Outcome.DENY || cold == Outcome.LIE) coldHolds++;
            if (ladder == Outcome.CONFESS_UNDER_PRESSURE) ladderBreaks++;
        }
        // The odds the scene shows: about one cold question in fourteen breaks it, about seven in eight after the ladder.
        assertTrue(coldBreaks <= 80 && coldHolds == 1000 - coldBreaks, "asked cold it holds (deny or excuse) at least 92% of the time: " + coldBreaks + " breaks");
        assertTrue(ladderBreaks >= 850, "after the ladder it breaks at least 85% of the time: " + ladderBreaks);
    }

    @Test void aTimidPetBreaksEarlyAndABoldClearPetLiesThroughTheLadderUntilEvidenceBreaksIt() {
        int early = 0;
        for (int i = 0; i < 100; i++)
            if (climb(MEEK, GuiltState.SECRET, false, i / 100.0, 0, QUESTION).get(0) == Outcome.CONFESS_UNDER_PRESSURE) early++;
        assertTrue(early >= 35, "a timid, obedient pet owns up at the first stern question about as often as not: " + early);
        int laddered = 0;
        for (int i = 0; i < 100; i++)
            if (climb(MEEK, GuiltState.SECRET, false, i / 100.0, 0, ASK, ASK_GOOD, QUESTION).get(2) == Outcome.CONFESS_UNDER_PRESSURE) laddered++;
        assertTrue(laddered >= early + 20, "and the ladder tips it over: " + laddered + " vs " + early);
        for (double roll : new double[] {.1, .3, .5, .7, .9, .999})
            assertEquals(Outcome.LIE, climb(SLY, GuiltState.SECRET, false, roll, 0, ASK, ASK_GOOD, QUESTION).get(2), "the ladder does not break a bold clever pet at roll " + roll);
        assertEquals(Outcome.EXPOSED_LIE, Interrogation.decide(QUESTION, SLY, standing(GuiltState.SUSPECTED, true, true, Interrogation.tension(26)), .5));
    }

    @Test void anInnocentPetIsPuzzledThenWrongedAndTheTimidOnesAreAfraidWhateverTheLadder() {
        assertEquals(List.of(Outcome.PLAIN, Outcome.INNOCENT_PROUD, Outcome.INNOCENT_CONFUSED),
                climb(SLY, GuiltState.NONE, false, .5, 0, ASK, ASK_GOOD, QUESTION), "the first stern question only puzzles it");
        assertEquals(List.of(Outcome.INNOCENT_CONFUSED, Outcome.INNOCENT_SAD, Outcome.INNOCENT_SAD),
                climb(SLY, GuiltState.NONE, false, .5, 0, QUESTION, QUESTION, QUESTION), "grilled again it is wronged and cries");
        assertEquals(List.of(Outcome.INNOCENT_PROUD, Outcome.INNOCENT_CONFUSED, Outcome.INNOCENT_SAD),
                climb(SLY, GuiltState.NONE, false, .5, 0, ASK_GOOD, QUESTION, QUESTION));
        assertEquals(Outcome.INNOCENT_SCARED, climb(MEEK, GuiltState.NONE, false, .5, 0, QUESTION, QUESTION).get(1), "a timid one goes to fear instead");
        var timidUnafraid = new Subject(60, 60, 10, 50, 50, 0);
        assertEquals(List.of(Outcome.INNOCENT_PROUD, Outcome.INNOCENT_SCARED, Outcome.INNOCENT_SCARED),
                climb(timidUnafraid, GuiltState.NONE, false, .5, 0, ASK_GOOD, QUESTION, ASK_GOOD), "grilled, a timid one is afraid of the probe too, never wronged");
    }

    @Test void trustStrikesTheClingingObedientAndTheSelfishBoldAreRelieved() {
        assertEquals(Interrogation.Mercy.GUILT_CONFESS, Interrogation.mercy(MEEK, .1));
        assertEquals(Interrogation.Mercy.RELIEF, Interrogation.mercy(SLY, .0));
        for (double roll : ROLLS) assertEquals(Interrogation.Mercy.RELIEF, Interrogation.mercy(new Subject(0, 0, 100, 100, 100, 0), roll));
    }

    @Test void sensitivityScalesByBoldnessSelfControlAndOwnerDread() {
        assertEquals(.78f, Interrogation.sensitivity(new Subject(50, 50, 100, 50, 100, 0)), 1e-4f);
        assertEquals(1.37f, Interrogation.sensitivity(new Subject(50, 50, 0, 50, 0, 1)), 1e-4f);
        assertEquals(.81f, Interrogation.sensitivity(new Subject(50, 50, 80, 50, 80, 0)), .01f);
        assertEquals(1.02f, Interrogation.sensitivity(new Subject(50, 50, 50, 50, 50, 0)), .01f);
        assertEquals(1.25f, Interrogation.sensitivity(new Subject(50, 50, 15, 50, 25, .3)), .01f);
    }

    @Test void twelveSternQuestionsInSixtySecondsFromThirtySevenStayBelowDistressForMiddlingAndAtMostAboutSixtyForTimid() {
        var bold = new Subject(50, 50, 80, 50, 80, 0);
        var middling = new Subject(50, 50, 50, 50, 50, 0);
        var timid = new Subject(50, 50, 15, 50, 25, .3);
        var boldSim = new MindSim(37);
        var midSim = new MindSim(37);
        var timidSim = new MindSim(37);
        float firstMid = 0, lastMid = 0;
        for (int i = 0; i < 12; i++) {
            boldSim.question(i * 100L, bold, QUESTION, false);
            float f = midSim.question(i * 100L, middling, QUESTION, false);
            if (i == 0) firstMid = f;
            lastMid = f;
            timidSim.question(i * 100L, timid, QUESTION, false);
        }
        assertTrue(lastMid < firstMid * .25f, "repeated questioning diminishes: first=" + firstMid + " last=" + lastMid);
        assertEquals(51.3f, boldSim.unease, 1.0f, "bold 12Q from 37: " + boldSim.unease);
        assertEquals(55.2f, midSim.unease, 1.0f, "middling 12Q from 37: " + midSim.unease);
        assertEquals(59.8f, timidSim.unease, 1.0f, "timid 12Q from 37: " + timidSim.unease);
        assertTrue(midSim.unease < Sweetness.DISTRESS, "middling stays below distress 60: " + midSim.unease);
        assertTrue(timidSim.unease <= Sweetness.DISTRESS + 1.0f, "timid stays at most about 60: " + timidSim.unease);
    }

    @Test void alternatingQuestionAndAskGoodDoesNotBeatQuestionsAlone() {
        for (var subject : List.of(new Subject(50, 50, 50, 50, 50, 0), new Subject(50, 50, 15, 50, 25, .3))) {
            var alone = new MindSim(0);
            var mixed = new MindSim(0);
            for (int i = 0; i < 12; i++) {
                alone.question(i * 100L, subject, QUESTION, false);
                mixed.question(i * 100L, subject, i % 2 == 0 ? QUESTION : ASK_GOOD, false);
            }
            assertTrue(mixed.unease < alone.unease, "alternating must not beat pure QUESTION: " + mixed.unease + " vs " + alone.unease);
        }
    }

    @Test void sustainedQuestioningAndRealEscalationStillBreakAPet() {
        var bold = new Subject(50, 50, 80, 50, 80, 0);
        var middling = new Subject(50, 50, 50, 50, 50, 0);
        var timid = new Subject(50, 50, 15, 50, 25, .3);

        assertEquals(43, questionsToBreak(bold, 0, 600), 3, "bold breaks on 1/30 s questioning");
        assertEquals(30, questionsToBreak(middling, 0, 600), 2, "middling breaks on 1/30 s questioning");
        assertEquals(21, questionsToBreak(timid, 0, 600), 2, "timid breaks on 1/30 s questioning");
        assertEquals(170, questionsToBreak(middling, 37, 100), 10, "middling breaks on relentless 1/5 s questioning from 37");
        assertEquals(109, questionsToBreak(timid, 37, 100), 8, "timid breaks on relentless 1/5 s questioning from 37");

        // Real escalation: mixing stern questioning with distinct harsh acts (scold/insulted + wounded) breaks a middling pet rapidly.
        var esc = new MindSim(37);
        float bp = Sweetness.breakpoint(middling.selfControl());
        float at12 = 0;
        for (int i = 0; i < 18; i++) {
            long t = i * 100L;
            switch (i % 4) {
                case 0 -> esc.question(t, middling, QUESTION, false);
                case 1 -> esc.hit(t, Sweetness.Channel.HUMILIATION, 4f, "cold", 300);
                case 2 -> esc.hit(t, Sweetness.Channel.HUMILIATION, 5f, "insulted", 300);
                case 3 -> esc.hit(t, Sweetness.Channel.PAIN, 5f, "wounded", 300);
            }
            if (i == 11) at12 = esc.unease;
        }
        assertTrue(at12 >= bp - MindLife.EDGE, "12 escalated acts reach the edge band: " + at12 + " vs " + (bp - MindLife.EDGE));
        assertTrue(esc.unease >= bp, "18 escalated acts break the pet: " + esc.unease + " vs " + bp);
    }

    private static int questionsToBreak(Subject subject, float u0, long gap) {
        var sim = new MindSim(u0);
        float bp = Sweetness.breakpoint(subject.selfControl());
        for (int i = 0; i < 300; i++) {
            sim.question(i * gap, subject, QUESTION, false);
            if (sim.unease >= bp) return i + 1;
        }
        return -1;
    }

    @Test void innocentBoldLadderTensionsCrossWrongedOnlyOnTheSecondSternQuestion() {
        var ladiBold = new Subject(50, 50, 75, 70, 50, 0);
        var sim = new MindSim(0);
        var steps = new Interrogation.Kind[] {ASK, ASK_GOOD, QUESTION, QUESTION};
        double[] tensions = new double[steps.length];
        var outcomes = new java.util.ArrayList<Outcome>();
        for (int i = 0; i < steps.length; i++) {
            long t = i * 150L;
            sim.advance(t);
            tensions[i] = Interrogation.tension(sim.unease);
            outcomes.add(Interrogation.decide(steps[i], ladiBold, standing(GuiltState.NONE, false, false, tensions[i]), .5));
            sim.question(t, ladiBold, steps[i], false);
        }
        assertEquals(List.of(Outcome.PLAIN, Outcome.INNOCENT_PROUD, Outcome.INNOCENT_CONFUSED, Outcome.INNOCENT_SAD), outcomes);
        assertEquals(0, tensions[0], 1e-4);
        assertEquals(0, tensions[1], 1e-4);
        assertEquals(.18, tensions[2], .03);
        assertEquals(.48, tensions[3], .04);
    }
}
