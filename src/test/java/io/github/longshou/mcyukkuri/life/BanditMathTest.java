package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.life.BanditMath.BreakupInputs;
import io.github.longshou.mcyukkuri.life.BanditMath.JoinInputs;
import io.github.longshou.mcyukkuri.life.BanditMath.LeaveInputs;
import io.github.longshou.mcyukkuri.life.BanditMath.MemberChoice;
import io.github.longshou.mcyukkuri.life.BanditMath.TargetInputs;
import io.github.longshou.mcyukkuri.life.BanditMath.TargetKind;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BanditMathTest {

    @Test void unguardedBowlAndFieldAndDenPileShareOneWeighing() {
        double den = BanditMath.raidScore(new TargetInputs(TargetKind.DEN_PILE, true, false, false, true, 3, 8, 35f, 75, 2, 0, 9, false, 0.0));
        double bowl = BanditMath.raidScore(new TargetInputs(TargetKind.BOWL, true, false, false, true, 3, 8, 35f, 75, 2, 0, 9, false, 0.0));
        double field = BanditMath.raidScore(new TargetInputs(TargetKind.FIELD, true, false, false, true, 3, 8, 35f, 75, 2, 0, 9, false, 0.0));
        assertTrue(den > 0);
        assertTrue(bowl > den, "rich player bowl scores slightly higher than den pile");
        assertTrue(field > 0 && den > field);
    }

    @Test void sealedOrEmptyOrUnperceivedTargetsAreRefused() {
        assertTrue(BanditMath.raidScore(new TargetInputs(TargetKind.BOWL, true, false, true, true, 4, 5, 30f, 80, 3, 0, 9, false, 0.0)) < 0);
        assertTrue(BanditMath.raidScore(new TargetInputs(TargetKind.FIELD, false, false, false, true, 2, 5, 30f, 80, 3, 0, 9, false, 0.0)) < 0);
        assertTrue(BanditMath.raidScore(new TargetInputs(TargetKind.DEN_PILE, true, false, false, false, 0, 5, 30f, 80, 3, 0, 9, false, 0.0)) < 0);
    }

    @Test void smelledTargetWorksButScoresLowerThanSeen() {
        double seen = BanditMath.raidScore(new TargetInputs(TargetKind.BOWL, true, false, false, true, 2, 7, 35f, 75, 2, 0, 9, false, 0.0));
        double smelled = BanditMath.raidScore(new TargetInputs(TargetKind.BOWL, false, true, false, true, 2, 7, 35f, 75, 2, 0, 9, false, 0.0));
        assertTrue(smelled > 0);
        assertTrue(seen > smelled);
    }

    @Test void heavyGuardOrWaryHumanTurnsBanditsAway() {
        double open = BanditMath.raidScore(new TargetInputs(TargetKind.BOWL, true, false, false, true, 2, 8, 40f, 65, 1, 0, 9, false, 0.0));
        double guarded = BanditMath.raidScore(new TargetInputs(TargetKind.BOWL, true, false, false, true, 2, 8, 40f, 65, 1, 4, 9, false, 0.0));
        double human = BanditMath.raidScore(new TargetInputs(TargetKind.BOWL, true, false, false, true, 2, 8, 40f, 65, 1, 0, 9, true, 0.90));
        assertTrue(open > 0);
        assertTrue(guarded < 0);
        assertTrue(human < 0);
    }

    @Test void gangBreaksUpInPiecesByCourageHungerAndLeaderShock() {
        var timidFollower = new BreakupInputs(35, 55f, 0.8f, 1, 1, false, 0.35);
        var boldHungryBoss = new BreakupInputs(85, 25f, 1.0f, 2, 1, false, 0.35);
        assertNotEquals(MemberChoice.HOLD, BanditMath.breakupDecision(timidFollower));
        assertEquals(MemberChoice.HOLD, BanditMath.breakupDecision(boldHungryBoss));

        var leaderTaken = new BreakupInputs(70, 50f, 0.8f, 1, 1, true, 0.45);
        assertEquals(MemberChoice.FLEE, BanditMath.breakupDecision(leaderTaken));
    }

    @Test void thrownFoodDistractsHungryCautiousBanditMoreThanFullBoss() {
        assertTrue(BanditMath.distractedByFood(60, 28f, 2.0, 6.0));
        assertFalse(BanditMath.distractedByFood(90, 62f, 8.0, 2.0));
    }

    @Test void spoiledOrAbandonedLonerMayJoinWhileKindOneRefuses() {
        var abandonedBad = new JoinInputs(true, true, true, 20, 25, 70, 35f, 3, 5, 0.15);
        var kindWellFed = new JoinInputs(true, true, false, 80, 75, 40, 80f, 3, 0, 0.25);
        var ownedPet = new JoinInputs(true, false, false, 15, 15, 80, 20f, 3, 10, 0.0);
        assertTrue(BanditMath.wantsToJoin(abandonedBad));
        assertFalse(BanditMath.wantsToJoin(kindWellFed));
        assertFalse(BanditMath.wantsToJoin(ownedPet));
    }

    @Test void decentOrDefeatedMemberLeavesWhileCommittedBossStays() {
        var reformed = new LeaveInputs(false, 72, 70, 40, 80f, 2, 3);
        var aloneFollower = new LeaveInputs(false, 45, 50, 50, 70f, 1, 1);
        var boldBoss = new LeaveInputs(true, 18, 25, 85, 35f, 0, 4);
        assertTrue(BanditMath.wantsToLeave(reformed));
        assertTrue(BanditMath.wantsToLeave(aloneFollower));
        assertFalse(BanditMath.wantsToLeave(boldBoss));
    }

    @Test void hungryBanditWithVisibleOrSmelledFoodStaysInsteadOfMovingCamp() {
        double seenBowl = BanditMath.raidScore(new TargetInputs(TargetKind.BOWL, true, false, false, true, 4, 7, 30f, 82, 2, 1, 9, false, 0.0));
        double smelledBowl = BanditMath.raidScore(new TargetInputs(TargetKind.BOWL, false, true, false, true, 4, 9, 42f, 65, 2, 1, 9, false, 0.0));
        assertTrue(BanditMath.staysForFood(seenBowl, 30f, false));
        assertTrue(BanditMath.staysForFood(smelledBowl, 42f, false));
        assertFalse(BanditMath.staysForFood(seenBowl, 30f, true), "active threat pushes camp to move");
        assertFalse(BanditMath.staysForFood(-1.0, 30f, false), "no perceived food lets camp move");
        assertFalse(BanditMath.staysForFood(0.20, 62f, false), "weak target + low hunger lets camp move");
    }
}
