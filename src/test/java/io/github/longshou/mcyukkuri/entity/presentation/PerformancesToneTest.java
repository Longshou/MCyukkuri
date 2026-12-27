package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.social.Disposition;
import io.github.longshou.mcyukkuri.social.Disposition.Group;
import io.github.longshou.mcyukkuri.social.Disposition.Inputs;
import io.github.longshou.mcyukkuri.social.Disposition.SpeciesLean;
import io.github.longshou.mcyukkuri.social.Disposition.Target;
import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Verifies the tone settled for own young, kin, and self-directed events inside Performances (no stranger guard). */
class PerformancesToneTest {
    private static Inputs kin(Temperament t, Group group, double unease) {
        return new Inputs(t, group, SpeciesLean.NEUTRAL, 1.0, 20, 0, false, false, 50, unease, 1.0, 0, 0, Target.PEER, false);
    }

    @Test void fourParentArchetypesKeepDistinctTonesTowardKin() {
        var tender = new Temperament(50, 85, 50, 85, 70);
        var proud = new Temperament(60, 35, 85, 55, 55);
        var harsh = new Temperament(45, 15, 85, 45, 20);
        var timid = new Temperament(50, 55, 15, 80, 50);

        assertEquals("welcoming", Performances.KinTone.resolve(kin(tender, Group.WILD, 0), false, false, false));
        assertEquals("proud", Performances.KinTone.resolve(kin(proud, Group.WILD, 0), false, false, false));
        assertEquals("insolent", Performances.KinTone.resolve(kin(harsh, Group.WILD, 0), false, false, false));
        assertEquals("timid", Performances.KinTone.resolve(kin(timid, Group.WILD, 0), false, false, false));
    }

    @Test void ownedPoliteAndWarmBoldStayAligned() {
        var polite = new Temperament(60, 65, 50, 70, 75);
        var warmBold = new Temperament(50, 85, 85, 85, 70);
        var ownedProud = new Temperament(40, 35, 85, 50, 50);
        var slave = new Temperament(50, 40, 85, 40, 20);

        assertEquals("polite", Performances.KinTone.resolve(kin(polite, Group.OWNED, 0), false, false, false));
        assertEquals("welcoming", Performances.KinTone.resolve(kin(warmBold, Group.WILD, 0), false, false, false));
        assertEquals("proud", Performances.KinTone.resolve(kin(ownedProud, Group.OWNED, 0), false, false, false));
        assertEquals("timid", Performances.KinTone.resolve(kin(slave, Group.SLAVE, 0), false, false, false));
    }

    @Test void subduedAndUneaseDoNotFlipToProudOrCrossRageToTimid() {
        var proud = new Temperament(60, 35, 85, 55, 55);
        var harsh = new Temperament(45, 15, 85, 45, 20);
        var timid = new Temperament(50, 55, 15, 80, 50);

        assertEquals("timid", Performances.KinTone.resolve(kin(proud, Group.WILD, 0), false, false, true));
        assertEquals("welcoming", Performances.KinTone.resolve(kin(proud, Group.WILD, 50), false, false, false));
        assertEquals("insolent", Performances.KinTone.resolve(kin(harsh, Group.WILD, 0), true, false, true));
        assertEquals("welcoming", Performances.KinTone.resolve(kin(timid, Group.WILD, 0), true, false, false));
    }

    @Test void timidParentCareRowsShowConcerned() {
        for (var semantic : new String[] {"joy.care_accept", "joy.kin_feed"}) {
            String row = Moments.performanceRow(semantic, Facts.of("parent_accept_care").tone("timid"));
            assertEquals("concerned", Moments.face(row, 0, Moments.familyFace(Moments.performanceFamily(semantic))), semantic);
        }
    }
}
