package io.github.longshou.mcyukkuri.pet.social;

import io.github.longshou.mcyukkuri.pet.social.BadgeArcPlan.Action;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcPlan.Role;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcPlan.Target;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcPolicy.Arc;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BadgeArcPlanTest {
    @Test void glancePlansApproachPullBackAndRetreat() {
        var obsApproach = BadgeArcPlan.plan(Arc.GLANCE, Role.OBSERVER, 1, "", true, false, false, false, 70);
        assertEquals(Action.APPROACH_ENTITY, obsApproach.action());
        assertEquals(Target.SUBJECT, obsApproach.target());
        assertEquals(3.0, obsApproach.stopDist());
        assertFalse(obsApproach.boundBeat());

        var parentPull = BadgeArcPlan.plan(Arc.GLANCE, Role.EXTRA, 4, "", true, false, false, false, 70);
        assertEquals(Action.APPROACH_ENTITY, parentPull.action());
        assertEquals(Target.OBSERVER, parentPull.target());
        assertEquals(2.0, parentPull.stopDist());

        var parentRetreat = BadgeArcPlan.plan(Arc.GLANCE, Role.EXTRA, 5, "", true, false, false, false, 70);
        assertEquals(Action.RETREAT, parentRetreat.action());
        assertEquals(Target.SUBJECT, parentRetreat.target());
        assertEquals(10.0, parentRetreat.clearance());
        assertFalse(parentRetreat.boundBeat());

        var childFollow = BadgeArcPlan.plan(Arc.GLANCE, Role.OBSERVER, 5, "", true, false, false, false, 70);
        assertEquals(Action.APPROACH_ENTITY, childFollow.action());
        assertEquals(Target.EXTRA, childFollow.target());
    }

    @Test void elderWarnAndSnatchRetreatOnlyWhenAppropriate() {
        var elderWarn = BadgeArcPlan.plan(Arc.ELDER_WARN, Role.OBSERVER, 2, "warn", true, false, false, false, 70);
        assertEquals(Action.RETREAT, elderWarn.action());
        assertEquals(10.0, elderWarn.clearance());

        var elderKind = BadgeArcPlan.plan(Arc.ELDER_WARN, Role.OBSERVER, 2, "kind", true, false, false, false, 70);
        assertEquals(Action.HOLD, elderKind.action());

        var snatchApproach = BadgeArcPlan.plan(Arc.SNATCH, Role.OBSERVER, 0, "", false, false, false, false, 70);
        assertEquals(Action.APPROACH_ENTITY, snatchApproach.action());
        assertEquals(1.5, snatchApproach.stopDist());

        var snatchRetreat = BadgeArcPlan.plan(Arc.SNATCH, Role.OBSERVER, 2, "", false, false, false, false, 70);
        assertEquals(Action.RETREAT, snatchRetreat.action());
        assertEquals(12.0, snatchRetreat.clearance());
    }

    @Test void provokeAndHomeClaimRouteToOwnerOrHome() {
        var fleeReport = BadgeArcPlan.plan(Arc.PROVOKE, Role.SUBJECT, 2, "flee", false, true, false, false, 70);
        assertEquals(Action.APPROACH_ENTITY, fleeReport.action());
        assertEquals(Target.OWNER, fleeReport.target());

        var fleeNoOwner = BadgeArcPlan.plan(Arc.PROVOKE, Role.SUBJECT, 2, "flee", false, false, false, false, 70);
        assertEquals(Action.HOLD, fleeNoOwner.action());

        var claimHome = BadgeArcPlan.plan(Arc.HOME_CLAIM, Role.OBSERVER, 0, "", false, true, false, true, 70);
        assertEquals(Action.APPROACH_HOME, claimHome.action());
        assertFalse(claimHome.boundBeat());

        var noHome = BadgeArcPlan.plan(Arc.HOME_CLAIM, Role.OBSERVER, 0, "", false, true, false, false, 70);
        assertEquals(Action.HOLD, noHome.action());

        var guard = BadgeArcPlan.plan(Arc.HOME_CLAIM, Role.SUBJECT, 2, "guard", false, true, false, true, 70);
        assertEquals(Action.APPROACH_ENTITY, guard.action());
        assertEquals(Target.OBSERVER, guard.target());
    }

    @Test void pleaAndBeggingKeepUnboundMovementAndScaleByHunger() {
        var pleaApproach = BadgeArcPlan.plan(Arc.PLEA, Role.OBSERVER, 0, "", false, false, true, false, 70);
        assertEquals(Action.APPROACH_ENTITY, pleaApproach.action());
        assertEquals(Target.PLAYER, pleaApproach.target());
        assertFalse(pleaApproach.boundBeat());

        var pleaWait = BadgeArcPlan.plan(Arc.PLEA, Role.OBSERVER, 1, "", false, false, true, false, 70);
        assertEquals(Action.HOLD, pleaWait.action());
        assertFalse(pleaWait.boundBeat());

        var starving = BadgeArcPlan.plan(Arc.BEG_BITE, Role.OBSERVER, 0, "", false, false, false, false, 12);
        var peckish = BadgeArcPlan.plan(Arc.BEG_BITE, Role.OBSERVER, 0, "", false, false, false, false, 48);
        assertEquals(Action.BEG_MOVE, starving.action());
        assertTrue(starving.score() > peckish.score());
        assertFalse(starving.boundBeat());
        assertNull(BadgeArcPlan.plan(null, Role.OBSERVER, 0, "", false, false, false, false, 50));
    }

    @Test void retreatEndsOnClearanceOrHiddenDistanceNotCloseFencePost() {
        assertFalse(BadgeArcPlan.retreatSatisfied(2.0, false, 10.0));
        assertFalse(BadgeArcPlan.retreatSatisfied(2.0, true, 10.0));
        assertFalse(BadgeArcPlan.retreatSatisfied(5.9, true, 10.0));
        assertTrue(BadgeArcPlan.retreatSatisfied(6.0, true, 10.0));
        assertTrue(BadgeArcPlan.retreatSatisfied(10.0, false, 10.0));
        assertTrue(BadgeArcPlan.retreatSatisfied(12.5, false, 12.0));
        assertTrue(BadgeArcPlan.retreatSatisfied(4.0, true, 4.0));
    }
}
