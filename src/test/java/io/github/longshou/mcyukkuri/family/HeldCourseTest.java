package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        return way(n, sight, HeldCourse.Pull.NONE, HeldCourse.Step.RAM, ticks);
    }

    private static List<HeldCourse.Step> way(HeldCourse.Nature n, HeldCourse.Sight sight, HeldCourse.Pull pull, HeldCourse.Step ceiling, int ticks) {
        var course = new HeldCourse();
        course.seed(.1, 1);
        var step = HeldCourse.Step.WATCH;
        var way = new ArrayList<>(List.of(step));
        for (int t = 0; t < ticks; t += 20) {
            course.advance(20, n, sight);
            step = course.choose(step, n, ceiling, pull);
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
        assertEquals(HeldCourse.Step.SCOLD, course.choose(HeldCourse.Step.SCOLD, BOLD, HeldCourse.Step.RAM, HeldCourse.Pull.NONE));
        course.soothe(1);
        course.soothe(1);
        assertTrue(course.choose(HeldCourse.Step.SCOLD, BOLD, HeldCourse.Step.RAM, HeldCourse.Pull.NONE).ordinal() < HeldCourse.Step.SCOLD.ordinal());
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

    @Test void nothingGrowsOrDrainsForAPetItsLovingOwnerHolds() {
        var course = new HeldCourse();
        var loving = new HeldCourse.Nature(.5, 0, .2, 0, .5);
        course.advance(2000, loving, new HeldCourse.Sight(false, false, 1));
        course.spend(2000, HeldCourse.Own.ASK, loving.care());
        assertEquals(0, course.worry(), 1e-9);
        assertEquals(1, course.strength(), 1e-9);
    }

    @Test void hearingNeedsARealSoundNowAndASilentLiftNeedsSight() {
        assertTrue(HeldCourse.perceivesHeld(true, true, false, false, false, false), "a seen lift is perceived");
        assertFalse(HeldCourse.perceivesHeld(false, true, false, false, true, true), "a silent lift is never heard");
        assertFalse(HeldCourse.perceivesHeld(false, false, true, false, true, true), "a silent grip is never heard");
        assertTrue(HeldCourse.perceivesHeld(false, false, true, true, true, false), "a grip crying now is heard");
        assertFalse(HeldCourse.perceivesHeld(false, false, true, true, false, false), "a cry out of earshot is not heard");
        assertTrue(HeldCourse.perceivesHeld(false, false, false, false, false, true), "a scold or flick with sound is heard");
    }

    @Test void youngEggsOthersChasingAndDistancePullWatchersHomeWithoutAHeadCap() {
        var sibling = new HeldCourse.Nature(.5, .3, .2, 0, .5);
        var close = new HeldCourse.Nature(.5, .85, .2, 0, .5);
        var squeezed = new HeldCourse.Sight(true, true, 0);
        var alone = way(sibling, squeezed, HeldCourse.Pull.NONE, HeldCourse.Step.RAM, 1600);
        var crowd = new HeldCourse.Pull(0, 5, .4);
        var crowded = way(sibling, squeezed, crowd, HeldCourse.Step.RAM, 1600);
        assertTrue(alone.size() > 1, "with no pull a watcher steps on: " + alone);
        assertEquals(List.of(HeldCourse.Step.WATCH), crowded, "a distant sibling watches from where it is while others chase");
        assertTrue(HeldCourse.holdsBack(sibling, crowd));
        assertFalse(HeldCourse.holdsBack(close, new HeldCourse.Pull(0, 2, 0)), "the nearest bond dares even when two are already going");
        var eggsHome = new HeldCourse.Pull(.85, 1, .6);
        assertTrue(HeldCourse.stayPull(close, eggsHome) > HeldCourse.stayPull(close, HeldCourse.Pull.NONE));
        assertEquals(List.of(HeldCourse.Step.WATCH), way(new HeldCourse.Nature(.45, .6, .2, .2, .5), HELD, eggsHome, HeldCourse.Step.RAM, 1200));
    }

    @Test void onlyACalmLowWorryGentleLiftEndsHappily() {
        assertTrue(HeldCourse.calmRelease(true, .1, HeldCourse.Step.WATCH));
        assertTrue(HeldCourse.calmRelease(true, .2, HeldCourse.Step.FOLLOW));
        assertFalse(HeldCourse.calmRelease(true, .3, HeldCourse.Step.FOLLOW), "worried gentle lift ends relieved, not merry");
        assertFalse(HeldCourse.calmRelease(true, .1, HeldCourse.Step.PLEAD));
        assertFalse(HeldCourse.calmRelease(false, .05, HeldCourse.Step.WATCH), "hard grip never snaps to calm joy");
        assertFalse(HeldCourse.calmRelease(false, .8, HeldCourse.Step.WEEP));
    }

    @Test void watchersMatchOnlyActiveParentsMatesAndUnseveredSiblings() {
        assertTrue(HeldCourse.watches(true, false, false));
        assertTrue(HeldCourse.watches(false, true, false));
        assertTrue(HeldCourse.watches(false, false, true));
        assertFalse(HeldCourse.watches(false, false, false));
        assertTrue(HeldCourse.isSibling(false, true, false, false, false));
        assertFalse(HeldCourse.isSibling(false, true, true, false, false), "driven-out parent or child of held parent never matches as sibling");
        assertFalse(HeldCourse.isSibling(false, true, false, true, false), "severed shared parent breaks sibling tie");
        assertFalse(HeldCourse.isSibling(false, true, false, false, true), "driven-out tie never watches as sibling");
        assertFalse(HeldCourse.isSibling(true, true, false, false, false));
    }

    @Test void aTensePetParentWatchingItsOwnerNeverGoesPastBegging() {
        var course = new HeldCourse();
        course.seed(0, 1);
        var tense = new HeldCourse.Nature(.2, .8, .1, .35, .5);
        var step = HeldCourse.Step.WATCH;
        course.advance(40, tense, HELD);
        assertEquals(HeldCourse.Step.WATCH, course.choose(step, tense, HeldCourse.Step.PLEAD, HeldCourse.Pull.NONE), "brief gentle lift stays a single tense look");
        var seen = new ArrayList<>(List.of(step));
        for (int t = 0; t < 2400; t += 20) {
            course.advance(20, tense, new HeldCourse.Sight(false, false, 1));
            step = course.choose(step, tense, HeldCourse.Step.PLEAD, HeldCourse.Pull.NONE);
            course.spend(20, step);
            if (seen.getLast() != step) seen.add(step);
        }
        assertTrue(seen.contains(HeldCourse.Step.PLEAD), seen.toString());
        assertFalse(seen.contains(HeldCourse.Step.SCOLD) || seen.contains(HeldCourse.Step.RAM), seen.toString());
    }

    @Test void litterBesideParentAddsNoHomePullWhileNewbornAloneAtHomeWeighsAgainstBond() {
        var timidParent = new HeldCourse.Nature(.3, .6, .1, .2, .5);
        double litterBeside = 0;
        for (int i = 0; i < 3; i++) litterBeside = Math.max(litterBeside, HeldCourse.youngNeed(true, false, false, true, 90, false, 0));
        assertEquals(0, litterBeside, 1e-9, "littermates standing beside the parent are not left behind");
        assertFalse(HeldCourse.holdsBack(timidParent, new HeldCourse.Pull(litterBeside, 0, 0)));

        double withOtherParent = HeldCourse.youngNeed(true, false, true, false, 90, false, 0);
        assertEquals(0, withOtherParent, 1e-9, "a newborn tended by another grown kin is not alone");

        double newbornAlone = HeldCourse.youngNeed(true, false, true, true, 90, false, 0);
        double eggsAlone = HeldCourse.eggNeed(true, true);
        assertTrue(newbornAlone >= .85 && eggsAlone >= .85);
        assertTrue(HeldCourse.holdsBack(timidParent, new HeldCourse.Pull(newbornAlone, 1, .4)));
        assertFalse(HeldCourse.holdsBack(new HeldCourse.Nature(.8, .95, .2, 0, .5), new HeldCourse.Pull(newbornAlone, 1, .4)),
                "home pull is a weight against the bond, never a ban");
        assertEquals(0, HeldCourse.eggNeed(false, true), 1e-9);
        assertEquals(0, HeldCourse.eggNeed(true, false), 1e-9);
    }

    @Test void chorusRankOrdersParentsBeforeMateBeforeSiblings() {
        assertTrue(HeldCourse.watchRank(true, false) < HeldCourse.watchRank(false, true));
        assertTrue(HeldCourse.watchRank(false, true) < HeldCourse.watchRank(false, false));
    }

    @Test void twelveBlocksAwayOnlyThoseNotHeldBackKeepFollowingInSight() {
        assertTrue(HeldCourse.keepsFollowing(12, 12, 24, false, false, false));
        assertTrue(HeldCourse.keepsFollowing(12.5, 12, 24, true, false, false), "fearful parent not held back keeps following past 12 blocks in sight");
        assertFalse(HeldCourse.keepsFollowing(12.5, 12, 24, true, true, false), "watcher held back by home pull lets go past 12 blocks");
        assertFalse(HeldCourse.keepsFollowing(12.5, 12, 24, true, false, true), "quiet owner watch does not chase past 12 blocks");
        assertFalse(HeldCourse.keepsFollowing(12.5, 12, 24, false, false, false), "out of sight past 12 blocks ends the watch");
    }
}
