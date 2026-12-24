package io.github.longshou.mcyukkuri.interaction;

import static io.github.longshou.mcyukkuri.interaction.FoodAnswer.*;
import static org.junit.jupiter.api.Assertions.*;
import io.github.longshou.mcyukkuri.interaction.FoodAnswer.Offer;
import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

class FoodAnswerTest {
    /** intelligence, friendliness, boldness, attachment, self-control */
    private static final Temperament PLAIN = new Temperament(50, 50, 50, 50, 50), TIMID = new Temperament(50, 50, 15, 50, 50),
            COCKY = new Temperament(50, 25, 85, 50, 25), GREEDY_ONE = new Temperament(50, 10, 45, 50, 15), KIND = new Temperament(50, 90, 50, 80, 60);

    private static Offer friend(int pickiness) { return new Offer(false, false, false, false, true, false, 0, false, false, pickiness); }
    private static Offer stranger(double wariness) { return new Offer(false, false, false, false, false, true, wariness, false, false, 40); }

    @Test void aRealHindranceAnswersBeforeAnyCharacter() {
        assertEquals(MUFFLED, of(new Offer(true, true, true, true, false, true, 1, true, false, 90), TIMID));
        assertEquals(SMELLS_BAD, of(new Offer(false, true, true, true, false, true, 1, true, false, 90), TIMID));
        assertEquals(LISTLESS, of(new Offer(false, false, true, true, true, false, 0, true, false, 90), GREEDY_ONE));
        assertEquals(LATER, of(new Offer(false, false, false, true, true, false, 0, false, false, 90), PLAIN));
    }

    @Test void aFullOneAnswersAPersonItKnowsByItsCharacter() {
        assertEquals(FULL, of(friend(30), PLAIN));
        assertEquals(GREEDY, of(friend(30), GREEDY_ONE));
        assertEquals(SPOILT, of(friend(95), PLAIN));
        assertEquals(FULL, of(new Offer(false, false, false, false, true, false, 0, false, true, 95), PLAIN), "a treat is never too plain");
    }

    @Test void aStrangerIsMetWithSuspicionOrPride() {
        assertEquals(SUSPICIOUS, of(stranger(.4), TIMID));
        assertEquals(PROUD, of(stranger(.1), COCKY));
        assertEquals(FULL, of(stranger(0), PLAIN));
    }

    @Test void aParentThinksOfItsHungryYoungFirst() {
        assertEquals(FOR_CHILD, of(new Offer(false, false, false, false, true, false, 0, true, false, 30), KIND));
    }
}
