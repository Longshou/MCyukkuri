package io.github.longshou.mcyukkuri.motor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.motor.MouthReach.Take;
import org.junit.jupiter.api.Test;

class MouthReachTest {
    /** Things lying in one place, and a mouth that takes them. */
    private static final class Pile {
        int lying;

        Pile(int lying) { this.lying = lying; }
    }

    private static final class Mouth {
        final MouthReach reach = new MouthReach();
        final int bow, room;
        int held, asked;

        Mouth(int bow, int room) { this.bow = bow; this.room = room; }

        Take take(Pile pile, long now) {
            return Take.of(() -> pile.lying > 0, () -> reach.at(0, 0, 0, now, bow), () -> {
                asked++;
                if (held == room) return false;
                held++;
                return true;
            }, () -> pile.lying--);
        }
    }

    @Test void aRoundMouthHasItAsItArrivesAndATallOneAfterItsBow() {
        var pile = new Pile(2);
        assertEquals(Take.TAKEN, new Mouth(0, 1).take(pile, 100));
        var tall = new Mouth(12, 1);
        for (int tick = 0; tick < 12; tick++) assertEquals(Take.WAITING, tall.take(pile, 100 + tick));
        assertEquals(1, pile.lying);
        assertEquals(Take.TAKEN, tall.take(pile, 112));
        assertEquals(0, pile.lying);
        assertEquals(1, tall.held);
    }

    @Test void aBodyThatTurnedAwayGoesDownAnew() {
        var pile = new Pile(1);
        var tall = new Mouth(5, 1);
        for (int tick = 0; tick < 5; tick++) tall.take(pile, tick);
        assertTrue(tall.reach.down(6));
        assertFalse(tall.reach.down(7));
        assertEquals(Take.WAITING, tall.take(pile, 40));
        assertEquals(Take.WAITING, tall.take(pile, 42)); // A goal that runs every other tick stays down.
        assertEquals(Take.WAITING, tall.take(pile, 44));
        assertEquals(Take.TAKEN, tall.take(pile, 45));
    }

    @Test void theNextThingBesideItIsTakenWithoutComingUp() {
        var reach = new MouthReach();
        for (int tick = 0; tick < 8; tick++) assertFalse(reach.at(0, 0, 0, tick, 8));
        assertTrue(reach.at(.2, 0, 0, 8, 8));
        assertFalse(reach.at(1.5, 0, 0, 9, 8));
    }

    @Test void whatIsGoneInBetweenIsNotTaken() {
        var pile = new Pile(1);
        var tall = new Mouth(3, 1);
        assertEquals(Take.WAITING, tall.take(pile, 0));
        pile.lying = 0;
        assertEquals(Take.GONE, tall.take(pile, 1));
        assertEquals(0, tall.asked);
    }

    @Test void aFullMouthLeavesItWhereItLies() {
        var pile = new Pile(1);
        var full = new Mouth(0, 0);
        assertEquals(Take.GONE, full.take(pile, 0));
        assertEquals(1, pile.lying);
    }

    @Test void twoMouthsAtOneThingNeitherLoseNorDoubleIt() {
        var pile = new Pile(1);
        var first = new Mouth(4, 1);
        var second = new Mouth(4, 1);
        Take one = Take.WAITING, other = Take.WAITING;
        for (int tick = 0; one == Take.WAITING || other == Take.WAITING; tick++) {
            if (one == Take.WAITING) one = first.take(pile, tick);
            if (other == Take.WAITING) other = second.take(pile, tick);
            assertEquals(1, pile.lying + first.held + second.held);
        }
        assertEquals(Take.TAKEN, one);
        assertEquals(Take.GONE, other);
    }
}
