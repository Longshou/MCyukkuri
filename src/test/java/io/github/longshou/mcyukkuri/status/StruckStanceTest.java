package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;
import static io.github.longshou.mcyukkuri.status.StruckStance.*;
import static org.junit.jupiter.api.Assertions.*;

class StruckStanceTest {
    private Inputs hit(int bold, int control, int friendly, int attached, int uneasy, int fear, double hp,
                       boolean baby, boolean open, boolean owner, boolean frozen) {
        return new Inputs(new Temperament(50, friendly, bold, attached, control), uneasy, fear, hp, 1, 10,
                owner ? Identity.PET : Identity.WILD_FAMILY, baby, 0, open, owner, true, frozen, 0, 0, 0);
    }

    private Inputs ownerHit(int bold, int control, int friendly, int attached, int uneasy, int fear, double tie, double dread) {
        return new Inputs(new Temperament(50, friendly, bold, attached, control), uneasy, fear, .9, 1, 10,
                Identity.PET, false, 0, true, true, true, false, tie, dread, 0);
    }

    @Test void ordinaryWildFleesAndDefiantBeggarChangesItsMind() {
        assertEquals(FLEE, decide(hit(45,50,50,35,25,18,.9,false,true,false,false)));
        assertEquals(PUFF_FIGHT, decide(hit(78,45,20,15,15,11,.95,false,true,false,false)));
        assertEquals(FLEE, decide(hit(78,45,20,15,35,24,.75,false,true,false,false)));
        assertEquals(FLEE, decide(hit(15,100,50,50,68,31,.9,false,true,false,false)));
    }

    @Test void babyUsuallyRunsButTimidBabyCanFreezeOnce() {
        assertEquals(FLEE, decide(hit(40,45,50,35,30,18,.9,true,true,false,false)));
        var timid = hit(12,18,50,35,65,18,.9,true,true,false,false);
        assertEquals(FREEZE, decide(timid));
        assertTrue(timid.freezeTicks() >= 40 && timid.freezeTicks() <= 100);
        assertEquals(FLEE, decide(hit(12,18,50,35,65,30,.8,true,true,false,true)));
        assertTrue(breaksFreeze(6, 2, 5, true));
        assertFalse(breaksFreeze(5, 2, 5, true));
        assertFalse(breaksFreeze(6, 4, 5, true));
        assertFalse(breaksFreeze(6, 2, 5, false));
    }

    @Test void softOwnerAndCorneredStalls() {
        assertEquals(PLEAD, decide(hit(30,35,75,80,55,20,.9,false,true,true,false)));
        assertEquals(ENDURE, decide(hit(30,80,75,80,20,20,.9,false,true,true,false)));
        assertEquals(FREEZE, decide(hit(30,57,65,50,49,30,.9,false,false,false,false)));
        assertNotEquals(FREEZE, decide(hit(30,57,65,50,49,60,.8,false,false,false,true)));
        assertEquals(PLEAD, decide(hit(25,30,65,50,83,31,.7,false,false,false,false)));
        assertEquals(PLEAD, decide(hit(25,30,65,50,83,62,.6,false,false,false,false)));
        assertEquals(PUFF_FIGHT, decide(hit(80,68,15,50,0,19,.9,false,false,false,false)));
    }

    /** A bold body stuck behind a lead it has learned of fights through the repeated blows; a timid one stands still, and the fear cap keeps both. */
    @Test void boldHeldBodyKeepsFightingAndTimidOneStandsStill() {
        for (int fear : new int[]{19, 38})
            assertEquals(PUFF_FIGHT, decide(hit(85,70,40,50,20,fear,.9,false,false,false,false)), "bold at fear " + fear);
        // The nerve a bold body keeps is not endless: once the fear is high the composed one endures, the unsteady one still fights.
        assertEquals(ENDURE, decide(hit(85,70,40,50,20,76,.9,false,false,false,false)));
        assertEquals(PUFF_FIGHT, decide(hit(85,30,40,50,20,76,.9,false,false,false,false)));
        for (int fear : new int[]{19, 38, 57, 76})
            assertNotEquals(PUFF_FIGHT, decide(hit(15,70,40,50,20,fear,.9,false,false,false,false)), "timid at fear " + fear);
        assertEquals(FREEZE, decide(hit(15,70,40,50,20,38,.9,false,false,false,false)));
    }

    /** A bold body with an open way out fights at the first blow and runs once the fear is high; the same body held fights on. */
    @Test void openWayOutOnlyRunsWhenFrightened() {
        assertEquals(PUFF_FIGHT, decide(hit(85,70,40,50,20,19,.9,false,true,false,false)));
        assertEquals(FLEE, decide(hit(85,70,40,50,20,76,.9,false,true,false,false)));
        assertEquals(ENDURE, decide(hit(85,70,40,50,20,76,.9,false,false,false,false)));
    }

    /** The owner a pet dreads is not run from like a stranger: it pleads or freezes, and only a bold, loose, unafraid pet protests. */
    @Test void ownerDreadFreezesAndPleadsInsteadOfFleeing() {
        assertEquals(FLEE, decide(hit(45,50,50,35,25,40,.9,false,true,false,false)));
        var afraid = ownerHit(45, 50, 50, 35, 25, 50, .3, .8);
        assertNotEquals(FLEE, decide(afraid));
        assertNotEquals(PUFF_FIGHT, decide(afraid));
        assertEquals(PUFF_FIGHT, decide(ownerHit(85, 40, 20, 20, 0, 19, 0, 0)));
        assertNotEquals(PUFF_FIGHT, decide(ownerHit(85, 40, 20, 80, 0, 19, .9, 0)));
    }

    private static StruckStance wild(int bold, int friendly, double hp, int fear, double sway) {
        return decide(new Inputs(new Temperament(50, friendly, bold, 50, 50), 30, fear, hp, 1, 10,
                Identity.WILD_FAMILY, false, 0, true, false, true, false, 0, 0, sway));
    }

    /** The worse the wound the likelier it begs: a meek one soon, a proud one only after it has blustered long, the boldest and meanest never. */
    @Test void badlyHurtTheWildBegByTheirPride() {
        assertNotEquals(PLEAD, wild(30, 50, .9, 20, 0));
        assertEquals(PLEAD, wild(30, 50, .3, 50, 0));
        assertEquals(PUFF_FIGHT, wild(85, 40, .9, 19, 0));
        assertNotEquals(PLEAD, wild(85, 40, .4, 40, 0));
        assertEquals(PLEAD, wild(85, 40, .1, 60, 0));
        for (double hp = 1; hp > .05; hp -= .1) assertNotEquals(PLEAD, wild(100, 5, hp, 40, 0), "holds out at " + hp);
        // Near the edge the moment decides.
        int begs = 0;
        for (double hp = .7; hp > .3; hp -= .05) if (wild(55, 50, hp, 35, 1) == PLEAD && wild(55, 50, hp, 35, -1) != PLEAD) begs++;
        assertTrue(begs > 0);
    }

    @Test void stanceWaitKeepsAnInFlightRamUntilGraceEnds() {
        assertFalse(stanceExpires(99, 100, false));
        assertTrue(stanceExpires(100, 100, false));
        assertFalse(stanceExpires(100, 100, true));
        assertFalse(stanceExpires(100 + RAM_GRACE_TICKS - 1, 100, true));
        assertTrue(stanceExpires(100 + RAM_GRACE_TICKS, 100, true));
    }
}
