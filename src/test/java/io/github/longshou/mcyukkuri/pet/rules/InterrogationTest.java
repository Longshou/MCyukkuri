package io.github.longshou.mcyukkuri.pet.rules;

import static io.github.longshou.mcyukkuri.pet.rules.Interrogation.Kind.ASK;
import static io.github.longshou.mcyukkuri.pet.rules.Interrogation.Kind.ASK_GOOD;
import static io.github.longshou.mcyukkuri.pet.rules.Interrogation.Kind.QUESTION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.pet.rules.Interrogation.Outcome;
import io.github.longshou.mcyukkuri.pet.rules.Interrogation.Standing;
import io.github.longshou.mcyukkuri.pet.rules.Interrogation.Subject;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class InterrogationTest {
    /** Obedient, clinging, timid and plain-minded: breaks easily. */
    private static final Subject MEEK = new Subject(85, 80, 15, 50, 60, .5);
    /** Bold, clever, disobedient and unafraid: holds its ground and makes things up. */
    private static final Subject SLY = new Subject(15, 25, 90, 85, 75, .05);
    /** Dim and weak-willed: its mouth runs ahead of it. */
    private static final Subject DIM = new Subject(45, 50, 50, 15, 10, .2);
    private static final double[] ROLLS = {0, .05, .2, .4, .6, .8, .95, .999};
    private static final List<Subject> ALL = List.of(MEEK, SLY, DIM, new Subject(50, 50, 50, 50, 50, .3), new Subject(0, 0, 0, 0, 0, 1),
            new Subject(100, 100, 100, 100, 100, 0));

    private static Standing standing(GuiltState state, boolean lied, boolean evidence, int pressure) {
        return new Standing(state, lied, evidence, pressure, pressure > 0);
    }

    @Test void anInnocentPetNeverOwnsUpSlipsDeniesOrBluffsWhateverItsNumbersAndTheRoll() {
        var innocents = Set.of(Outcome.PLAIN, Outcome.INNOCENT_PROUD, Outcome.INNOCENT_CONFUSED, Outcome.INNOCENT_SAD, Outcome.INNOCENT_SCARED);
        for (var kind : Interrogation.Kind.values())
            for (var subject : ALL)
                for (int pressure = 0; pressure <= 4; pressure++)
                    for (double roll : ROLLS)
                        for (boolean evidence : new boolean[] {false, true})
                            assertTrue(innocents.contains(Interrogation.decide(kind, subject, standing(GuiltState.NONE, false, evidence, pressure), roll)),
                                    kind + " " + subject + " pressure " + pressure + " roll " + roll);
    }

    @Test void anInnocentPetBragsIsPuzzledThenWrongedAndTheTimidOnesAreAfraid() {
        var none = standing(GuiltState.NONE, false, false, 0);
        assertEquals(Outcome.PLAIN, Interrogation.decide(ASK, SLY, none, .5));
        assertEquals(Outcome.INNOCENT_PROUD, Interrogation.decide(ASK_GOOD, SLY, none, .5));
        assertEquals(Outcome.INNOCENT_SCARED, Interrogation.decide(ASK_GOOD, new Subject(60, 60, 60, 60, 60, .8), none, .5));
        assertEquals(Outcome.INNOCENT_CONFUSED, Interrogation.decide(QUESTION, SLY, none, .5));
        assertEquals(Outcome.INNOCENT_SCARED, Interrogation.decide(QUESTION, MEEK, none, .5));
        assertEquals(Outcome.INNOCENT_SAD, Interrogation.decide(QUESTION, SLY, standing(GuiltState.NONE, false, false, 1), .5),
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
        int worn = confessions(middling, standing(GuiltState.SECRET, false, false, 3));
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

    @Test void theHowAreYouAnswersAGuiltyPetPlainlyUnlessItsMouthRunsAway() {
        var secret = standing(GuiltState.SECRET, false, false, 0);
        assertEquals(Outcome.PLAIN, Interrogation.decide(ASK, MEEK, secret, .5));
        assertEquals(Outcome.PLAIN, Interrogation.decide(ASK, SLY, secret, 0), "a clever pet's mouth never runs away");
        assertEquals(Outcome.SLIP_UP, Interrogation.decide(ASK, DIM, secret, 0));
        assertEquals(Outcome.PLAIN, Interrogation.decide(ASK, DIM, secret, .99));
    }

    @Test void trustStrikesTheClingingObedientAndTheSelfishBoldAreRelieved() {
        assertEquals(Interrogation.Mercy.GUILT_CONFESS, Interrogation.mercy(MEEK, .1));
        assertEquals(Interrogation.Mercy.RELIEF, Interrogation.mercy(SLY, .0));
        for (double roll : ROLLS) assertEquals(Interrogation.Mercy.RELIEF, Interrogation.mercy(new Subject(0, 0, 100, 100, 100, 0), roll));
    }
}
