package io.github.longshou.mcyukkuri.rare;

import io.github.longshou.mcyukkuri.rare.KotatsuRules.TakeAction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class KotatsuTakeRulesTest {
    @Test void emptyHandAndBowlShareEveryRefusalRule() {
        for (boolean bowl : new boolean[]{false, true}) {
            var shop = KotatsuRules.decideTake(bowl, !bowl, true, false, KotatsuRules.POT_FULL, true, true, true, false);
            assertEquals(TakeAction.REFUSE, shop.action());
            assertEquals("shop", shop.refusal());

            var otherPet = KotatsuRules.decideTake(bowl, !bowl, true, false, KotatsuRules.POT_FULL, true, false, true, false);
            assertEquals(TakeAction.REFUSE, otherPet.action());
            assertEquals("owner", otherPet.refusal());

            var afraid = KotatsuRules.decideTake(bowl, !bowl, true, false, KotatsuRules.POT_FULL, true, false, false, false);
            assertEquals(TakeAction.REFUSE, afraid.action());
            assertEquals("fear", afraid.refusal());

            var ok = KotatsuRules.decideTake(bowl, !bowl, true, false, KotatsuRules.POT_FULL, true, false, false, true);
            assertEquals(bowl ? TakeAction.TAKE_BOWL : TakeAction.TAKE_HAND, ok.action());
            assertNull(ok.refusal());
        }
    }

    @Test void emptyHandRequiresAimBothFreeAndUnblockedPose() {
        assertEquals(TakeAction.SKIP, KotatsuRules.decideTake(false, true, false, false, KotatsuRules.POT_FULL, true, false, false, true).action());
        assertEquals(TakeAction.SKIP, KotatsuRules.decideTake(false, false, true, false, KotatsuRules.POT_FULL, true, false, false, true).action());
        assertEquals(TakeAction.SKIP, KotatsuRules.decideTake(false, true, true, true, KotatsuRules.POT_FULL, true, false, false, true).action());
        assertEquals(TakeAction.TAKE_BOWL, KotatsuRules.decideTake(true, false, false, true, KotatsuRules.POT_FULL, true, false, false, true).action());
    }

    @Test void unripeAndEmptyPotAnswerWithoutTalkingOrTaking() {
        for (int stage : new int[]{1, 2, 4, 5, KotatsuRules.POT_EMPTY}) {
            assertEquals(TakeAction.NOT_READY, KotatsuRules.decideTake(false, true, true, false, stage, false, false, false, true).action());
            assertEquals(TakeAction.SKIP, KotatsuRules.decideTake(true, false, true, false, stage, false, false, false, true).action());
        }
        assertEquals(TakeAction.SKIP, KotatsuRules.decideTake(false, true, true, false, KotatsuRules.POT_NONE, false, false, false, true).action());
    }

    @Test void reactionMatchesAsleepBrokenGladAndGrumbling() {
        assertNull(KotatsuRules.reaction(true, false, 1.0));
        assertNull(KotatsuRules.reaction(false, true, 0.0));
        assertEquals(Boolean.TRUE, KotatsuRules.reaction(false, false, 0.5));
        assertEquals(Boolean.FALSE, KotatsuRules.reaction(false, false, 0.49));
    }

    @Test void twoClicksInSameTickYieldAtMostOnePortion() {
        boolean[][] pairs = {{false, false}, {true, true}, {false, true}, {true, false}};
        for (boolean[] pair : pairs) {
            boolean ripe = true;
            int stage = KotatsuRules.POT_FULL;
            int taken = 0;
            for (boolean bowl : pair) {
                var decision = KotatsuRules.decideTake(bowl, !bowl, true, false, stage, ripe, false, false, true);
                if (decision.action() == TakeAction.TAKE_HAND || decision.action() == TakeAction.TAKE_BOWL) {
                    assertTrue(ripe);
                    ripe = false;
                    stage = bowl ? KotatsuRules.POT_EMPTY : KotatsuRules.POT_NONE;
                    taken++;
                }
            }
            assertEquals(1, taken, "first=" + pair[0] + " second=" + pair[1]);
        }
    }
}
