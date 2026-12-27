package io.github.longshou.mcyukkuri.settlement;

import static io.github.longshou.mcyukkuri.settlement.ForageChoice.Caught;
import static io.github.longshou.mcyukkuri.settlement.ForageChoice.Manner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

class ForageChoiceTest {
    // (intelligence, friendliness, boldness, attachment, selfControl)
    private static final Temperament KIND = new Temperament(50, 80, 45, 60, 75);
    private static final Temperament ORDINARY = new Temperament(50, 50, 40, 50, 50);
    private static final Temperament SCOUNDREL = new Temperament(40, 15, 80, 30, 15);

    private static Manner manner(Temperament t, float nutrition, boolean seen) {
        return ForageChoice.manner(t.caring(), t.selfish(), t.cocky(), t.timid(), ForageChoice.hunger(nutrition), seen);
    }

    @Test
    void theKindGoRoundOrAskAndOnlyGiveWayStarving() {
        assertEquals(Manner.LEAVE, manner(KIND, 40, false));
        assertEquals(Manner.ASK, manner(KIND, 40, true));
        assertEquals(Manner.SNEAK, manner(KIND, 0, false));
        assertTrue(ForageChoice.ashamed(KIND.caring(), KIND.selfish(), manner(KIND, 0, false)));
    }

    @Test
    void anOrdinaryOneTakesOnlyWhenNobodyIsSeenAndTheScoundrelClaimsIt() {
        assertEquals(Manner.SNEAK, manner(ORDINARY, 40, false));
        assertEquals(Manner.LEAVE, manner(ORDINARY, 40, true));
        assertEquals(Manner.CLAIM, manner(SCOUNDREL, 40, false));
        assertEquals(Manner.CLAIM, manner(SCOUNDREL, 40, true));
        assertFalse(ForageChoice.ashamed(ORDINARY.caring(), ORDINARY.selfish(), Manner.SNEAK));
    }

    @Test
    void aHungrierBodyCaresLessForTheLikingAndMoreForTheWay() {
        double fedFar = ForageChoice.worth(.9, 20, 24, 0), fedNear = ForageChoice.worth(.4, 4, 24, 0);
        assertTrue(fedFar < fedNear + .5 && fedFar - fedNear > -.2);
        assertTrue(ForageChoice.worth(.9, 6, 24, 0) > ForageChoice.worth(.4, 4, 24, 0));
        assertTrue(ForageChoice.worth(.4, 3, 24, 1) > ForageChoice.worth(.9, 20, 24, 1));
    }

    @Test
    void theTimidLeaveTheBeesUntilHungerDrivesThem() {
        assertTrue(ForageChoice.dares(0, 0));
        assertFalse(ForageChoice.dares(1, 0));
        assertTrue(ForageChoice.dares(1, 1));
    }

    @Test
    void likesShiftALittleAndStayTheSame() {
        for (int kind = 0; kind < 8; kind++) {
            double shift = ForageChoice.shift(1234567L, kind);
            assertTrue(Math.abs(shift) <= .12);
            assertEquals(shift, ForageChoice.shift(1234567L, kind));
        }
        assertTrue(ForageChoice.shift(1L, 0) != ForageChoice.shift(2L, 0));
    }

    @Test
    void caughtItRunsSaysSorryOrTalksBackByCharacterAndTreatment() {
        assertEquals(Caught.TALK_BACK, ForageChoice.caught(.1, .9, 0, 0, 0, .3));
        assertEquals(Caught.APOLOGISE, ForageChoice.caught(.9, 0, .2, 0, .3, .2));
        assertEquals(Caught.RUN, ForageChoice.caught(.3, 0, .8, .2, 0, .5));
        // The same body that talked back runs from the one who has hurt it.
        assertEquals(Caught.RUN, ForageChoice.caught(.1, .9, .4, .7, 0, .3));
    }

    @Test
    void whatItKnowsIsWorthAWalkThatGetsShorterAsItHungers() {
        double berry = .6, flower = .29;
        assertTrue(ForageChoice.goes(berry, 45, .3));
        assertFalse(ForageChoice.goes(berry, 45, .8));
        assertTrue(ForageChoice.goes(berry, 15, .8));
        // The liked less is gone to from less far.
        assertFalse(ForageChoice.goes(flower, 45, .3));
        assertTrue(ForageChoice.goes(flower, 20, .3));
        assertFalse(ForageChoice.goes(berry, ForageChoice.FAR + 1, .1));
    }

    @Test
    void aBerryFurtherOffOutweighsGrassUntilHungerTurnsIt() {
        double grass = .16, berry = .6;
        assertTrue(ForageChoice.worth(berry, 30, .3) > ForageChoice.worth(grass, 3, .3));
        assertTrue(ForageChoice.worth(berry, 30, .9) < ForageChoice.worth(grass, 3, .9));
    }

    @Test
    void grassIsTakenOnlyWhenHungerPressesAndAChoosyBodyHoldsOutLonger() {
        for (long body = 0; body < 40; body++) {
            assertFalse(ForageChoice.makeshift(ForageChoice.hunger(65), 0, body));
            assertTrue(ForageChoice.makeshift(ForageChoice.hunger(35), 1, body));
            assertTrue(!ForageChoice.makeshift(ForageChoice.hunger(45), 1, body) || ForageChoice.makeshift(ForageChoice.hunger(45), 0, body));
        }
    }

    @Test
    void theOneTalkingBackNeitherFleesNorDropsAndOnlyTheSorryOneDrops() {
        assertFalse(Caught.TALK_BACK.flees());
        assertTrue(Caught.RUN.flees() && Caught.RUN.keepsFood());
        assertTrue(Caught.APOLOGISE.flees() && !Caught.APOLOGISE.keepsFood());
        assertTrue(Caught.TALK_BACK.keepsFood());
    }
}
