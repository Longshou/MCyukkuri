package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class HeldCourseTest {
    private static final HeldCourse.Sight HELD = new HeldCourse.Sight(false, false, 0);
    private static final HeldCourse.Nature BOLD = new HeldCourse.Nature(.8, .8, .4, 0, .5);
    private static final HeldCourse.Nature TIMID = new HeldCourse.Nature(.15, .8, .2, .3, .5);
    private static final HeldCourse.Nature COOL = new HeldCourse.Nature(.5, .1, .2, 0, .5);

    /** The steps one of the family goes through while the hand just holds on. */
    private static List<HeldCourse.Step> way(HeldCourse.Nature n, HeldCourse.Sight sight, int ticks) {
        var course = new HeldCourse();
        course.seed(.1, 1);
        var step = HeldCourse.Step.WATCH;
        var way = new ArrayList<>(List.of(step));
        for (int t = 0; t < ticks; t += 20) {
            course.advance(20, n, sight);
            step = course.choose(step, n, HeldCourse.Step.RAM);
            course.spend(20, step);
            if (way.getLast() != step) way.add(step);
        }
        return way;
    }

    @Test void aBoldOneClimbsStepByStepToRammingAndEndsWeepingWhenSpent() {
        var way = way(BOLD, HELD, 2400);
        assertTrue(way.indexOf(HeldCourse.Step.SCOLD) > 0 && way.indexOf(HeldCourse.Step.RAM) > way.indexOf(HeldCourse.Step.SCOLD), way.toString());
        assertEquals(HeldCourse.Step.WEEP, way.getLast(), way.toString());
    }

    @Test void aTimidOneDoesNotDareThenCreepsNearerThenBegs() {
        var way = way(TIMID, HELD, 2400);
        assertTrue(way.indexOf(HeldCourse.Step.CREEP) > 0 && way.indexOf(HeldCourse.Step.PLEAD) > way.indexOf(HeldCourse.Step.CREEP), way.toString());
        assertTrue(!way.contains(HeldCourse.Step.RAM), way.toString());
    }

    @Test void oneItHardlyTouchesMakesLittleOfIt() {
        var way = way(COOL, HELD, 1200);
        assertTrue(!way.contains(HeldCourse.Step.RAM) && !way.contains(HeldCourse.Step.SCOLD) && !way.contains(HeldCourse.Step.WEEP), way.toString());
    }

    @Test void squeezingAndTheWayFromHomeHurryIt() {
        var plain = new HeldCourse();
        var hard = new HeldCourse();
        var far = new HeldCourse();
        plain.advance(200, BOLD, HELD);
        hard.advance(200, BOLD, new HeldCourse.Sight(true, true, 0));
        far.advance(200, BOLD, new HeldCourse.Sight(false, false, 1));
        assertTrue(hard.worry() > far.worry() && far.worry() > plain.worry());
    }

    @Test void strokedOrSetDownItStepsBack() {
        var course = new HeldCourse();
        course.seed(.45, 1);
        assertEquals(HeldCourse.Step.SCOLD, course.choose(HeldCourse.Step.SCOLD, BOLD, HeldCourse.Step.RAM));
        course.soothe(1);
        course.soothe(1);
        assertTrue(course.choose(HeldCourse.Step.SCOLD, BOLD, HeldCourse.Step.RAM).ordinal() < HeldCourse.Step.SCOLD.ordinal());
        double before = course.worry();
        course.rest(2400);
        assertTrue(course.worry() < before / 4);
    }

    @Test void theHandSheDreadsIsNotResistedAndFamilyIsOnlyCalledWhenNear() {
        var course = new HeldCourse();
        course.seed(.9, 1);
        assertEquals(HeldCourse.Own.RESIST, course.choose(HeldCourse.Own.ASK, BOLD, false, true));
        assertEquals(HeldCourse.Own.ASK, course.choose(HeldCourse.Own.ASK, BOLD, false, false));
        assertEquals(HeldCourse.Own.CALL, course.choose(HeldCourse.Own.ASK, TIMID, true, true));
        course.seed(.9, .1);
        assertEquals(HeldCourse.Own.SPENT, course.choose(HeldCourse.Own.RESIST, BOLD, true, true));
    }

    @Test void nothingGrowsForAPetItsLovingOwnerHolds() {
        var course = new HeldCourse();
        course.advance(2000, new HeldCourse.Nature(.5, 0, .2, 0, .5), new HeldCourse.Sight(false, false, 1));
        assertEquals(0, course.worry(), 1e-9);
    }
}
