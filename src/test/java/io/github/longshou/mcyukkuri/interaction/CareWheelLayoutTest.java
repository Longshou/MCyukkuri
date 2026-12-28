package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The wheel's shape against the design's counts: one entry per verb, groups of three to six, and the state-following items folded into one. */
final class CareWheelLayoutTest {
    private static List<String> keys(CareWheel.Mode mode) {
        var all = new ArrayList<String>();
        for (var group : CareWheel.groups(mode)) all.addAll(group.actions());
        return all;
    }

    @Test void noActionKeyIsRepeatedWithinAWheelAndNoWheelOffersTheFoldedActions() {
        for (var mode : CareWheel.Mode.values()) {
            var all = keys(mode);
            assertEquals(all.size(), all.stream().distinct().count(), mode + " repeats a key: " + all);
            for (String elsewhere : List.of("cmd_free", "grip", "strike", "abandon"))
                assertFalse(all.contains(elsewhere), mode + " lists " + elsewhere + ": the mouse ends, squeezes and strikes, and giving a pet up is in its papers");
            assertFalse(all.contains("roll"), mode + " still lists rolling apart; it is the one 滚动·放倒 item on a pet already on its back");
        }
    }

    @Test void theOwnPetsCategoriesHoldThreeToSixActions() {
        for (var group : CareWheel.groups(CareWheel.Mode.PET)) {
            int size = group.actions().size();
            assertTrue(size >= 3 && size <= 6, group.key() + " has " + size);
        }
        var discipline = CareWheel.groups(CareWheel.Mode.PET).stream().filter(group -> group.key().equals("discipline")).findFirst().orElseThrow();
        assertEquals(List.of("cold", "flick", "dislike", "lay_down"), discipline.actions());
        var command = CareWheel.groups(CareWheel.Mode.PET).stream().filter(group -> group.key().equals("command")).findFirst().orElseThrow();
        assertEquals(List.of("cmd_come", "cmd_follow", "cmd_stay", "cmd_point", "cmd_nest", "allow_eat"), command.actions());
    }

    @Test void aFreeIndividualGetsOneRingWithPickingUpOnTop() {
        var free = keys(CareWheel.Mode.FREE);
        assertFalse(CareWheel.Mode.FREE.categories);
        assertEquals("lift", free.get(0));
        assertTrue(free.indexOf("rub") < free.indexOf(WheelService.PROFILE) && free.indexOf(WheelService.PROFILE) < free.indexOf("cold"),
                "gentle clockwise from the top, rough the other way");
        assertTrue(free.contains("unwrap"), "a wild young's leaf swaddle comes off by hand");
    }

    @Test void pushingStraightUpPicksUpAnOwnPetToo() {
        var warm = CareWheel.groups(CareWheel.Mode.PET).get(0);
        assertEquals("warm", warm.key());
        assertEquals("lift", warm.actions().get(warm.actions().size() / 2));
        assertEquals(1, warm.actions().size() % 2, "the middle entry of the top category lies straight up");
    }

    @Test void theDistantWheelIsSixSpokenSectorsAndTheProfile() {
        var distant = keys(CareWheel.Mode.DISTANT);
        assertEquals(List.of("cmd_come", "cmd_follow", "cmd_nest", "cold", "cmd_stay", "question", WheelService.PROFILE), distant);
        distant.remove(WheelService.PROFILE);
        assertEquals(6, distant.size());
    }

    @Test void theCommandsAreOnTheNearAndTheDistantWheel() {
        for (String key : List.of("cmd_follow", "cmd_stay")) {
            assertTrue(CareWheel.offers(CareWheel.Mode.PET, key));
            assertTrue(CareWheel.offers(CareWheel.Mode.DISTANT, key));
        }
    }

    @Test void anItemFollowsThePetsStateOnlyWhereTheDesignFoldsTwoInOne() {
        assertEquals("lay_down", CareWheel.actsAs("lay_down", false), "a standing pet is laid down");
        assertEquals("roll", CareWheel.actsAs("lay_down", true), "a pet already on its back is rolled");
        assertEquals("flick", CareWheel.actsAs("flick", true));
        assertEquals("cmd_follow", CareWheel.actsAs("cmd_follow", false), "choosing a running command again calls it again");
    }

    @Test void theRunningCommandIsMarkedWhereItIsAndKeepsItsName() {
        var snapshot = WheelSnapshot.build(CareWheel.Mode.DISTANT, key -> true, key -> null, key -> "", "cmd_follow"::equals);
        for (var entry : snapshot.entries()) assertEquals(entry.key().equals("cmd_follow"), entry.running(), entry.key());
        assertEquals(CareWheel.groups(CareWheel.Mode.DISTANT).stream().map(CareWheel.Group::key).toList(),
                snapshot.views().stream().map(WheelSnapshot.View::key).toList(), "no entry moves because a command runs");
    }

    @Test void theContextualLabelsTheDesignNamesAreKept() {
        assertEquals("rub.forgive", CareWheel.labelKey(CareWheel.Mode.PENANCE, "rub"));
        assertEquals("question.press", CareWheel.labelKey(CareWheel.Mode.SUSPECTED, "question"));
        assertEquals("cmd_nest.penance", CareWheel.labelKey(CareWheel.Mode.PENANCE, "cmd_nest"));
        assertEquals("cold.free", CareWheel.labelKey(CareWheel.Mode.FREE, "cold"));
    }
}
