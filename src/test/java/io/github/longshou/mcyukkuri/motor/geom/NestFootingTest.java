package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NestFootingTest {
    @Test void afterPracticeTheBranchHoldsBothOrdinaryTravelAndAShove() {
        var below=new NestFooting.Surface[]{NestFooting.Surface.AIR,NestFooting.Surface.BRANCH,NestFooting.Surface.PAD};
        assertEquals(1,NestFooting.depth(i->below[i],true));
        assertEquals(-1,NestFooting.depth(i->below[i],false));
        below[1]=NestFooting.Surface.OTHER;
        assertEquals(-1,NestFooting.depth(i->below[i],true));
        assertFalse(NestFooting.confines(true,false,false,true,false));
        assertTrue(NestFooting.confines(true,false,false,false,false));
        int branch=-307;
        double sole=.37*.8*.42;
        for (double push : new double[]{.015,.25,-.015,-.25}) {
            double rim=push>0 ? branch+1-sole : branch+sole;
            assertEquals(0,NestFooting.step(rim,push,branch,1,sole),1e-9);
            assertEquals(-push,NestFooting.step(rim,-push,branch,1,sole),1e-9);
        }
        assertFalse(NestFooting.confines(true,false,false,false,true));
        assertFalse(NestFooting.confines(false,false,false,false,false));
        assertFalse(NestFooting.confines(true,true,false,false,false));
        assertFalse(NestFooting.confines(true,false,true,false,false));
    }

    @Test void aPredatorAerieSpansBothOfItsCellsNotJustTheOrigin() {
        // A 2x2 aerie footing is normalised to its origin (ChildhoodLife.footingUnderfoot); the confinement must let a
        // nestling cross the whole two-cell span, not pin it to the one cell under that origin (Motor.nestStep).
        int origin=4;
        double sole=.37*.8*.42;
        assertEquals(.4,NestFooting.step(origin+1,.4,origin,2,sole),1e-9, "a step well inside the far cell is unclamped");
        double farRim=origin+2-sole;
        assertEquals(0,NestFooting.step(farRim,.25,origin,2,sole),1e-9, "the far rim of the second cell still holds");
        // Just past the single-cell boundary, but still well inside the two-cell span: the whole push is allowed with
        // span 2, refused outright with span 1 (the same position would already be outside a one-cell footing).
        assertEquals(.01,NestFooting.step(origin+1,.01,origin,2,sole),1e-9);
        assertEquals(0,NestFooting.step(origin+1,.01,origin,1,sole),1e-9, "the same push is refused if treated as one cell wide");
    }
}
