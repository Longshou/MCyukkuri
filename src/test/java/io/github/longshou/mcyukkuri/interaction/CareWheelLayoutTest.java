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
            assertFalse(all.contains("cmd_free"), mode + " still lists the separate release; it is the second state of the two toggles");
            assertFalse(all.contains("roll"), mode + " still lists rolling apart; it is the one 滚动·放倒 item on a pet already on its back");
        }
    }

    @Test void theOwnPetsCategoriesHoldThreeToSixActions() {
        for (var group : CareWheel.groups(CareWheel.Mode.PET)) {
            int size = group.actions().size();
            assertTrue(size >= 3 && size <= 6, group.key() + " has " + size);
        }
        var discipline = CareWheel.groups(CareWheel.Mode.PET).stream().filter(group -> group.key().equals("discipline")).findFirst().orElseThrow();
        assertEquals(List.of("cold", "flick", "strike", "dislike", "grip", "lay_down"), discipline.actions());
        var command = CareWheel.groups(CareWheel.Mode.PET).stream().filter(group -> group.key().equals("command")).findFirst().orElseThrow();
        assertEquals(List.of("cmd_come", "cmd_follow", "cmd_stay", "cmd_nest"), command.actions());
    }

    @Test void theOtherCategoryWheelsHoldNoMoreThanSix() {
        for (var mode : List.of(CareWheel.Mode.FREE, CareWheel.Mode.OTHER))
            for (var group : CareWheel.groups(mode)) assertTrue(group.actions().size() <= 6, mode + "/" + group.key());
    }

    @Test void theDistantWheelIsSixSpokenSectorsAndTheProfile() {
        var distant = keys(CareWheel.Mode.DISTANT);
        assertEquals(List.of("cmd_come", "cmd_follow", "cmd_nest", "cold", "cmd_stay", "question", WheelService.PROFILE), distant);
        distant.remove(WheelService.PROFILE);
        assertEquals(6, distant.size());
    }

    @Test void followAndStayAreTheOnlyToggles() {
        assertTrue(CareWheel.toggles("cmd_follow"));
        assertTrue(CareWheel.toggles("cmd_stay"));
        for (String key : List.of("cmd_come", "cmd_nest", "cmd_free", "rub", "cold")) assertFalse(CareWheel.toggles(key), key);
        for (String key : List.of("cmd_follow", "cmd_stay")) {
            assertTrue(CareWheel.offers(CareWheel.Mode.PET, key));
            assertTrue(CareWheel.offers(CareWheel.Mode.DISTANT, key));
        }
    }

    @Test void anItemFollowsThePetsStateOnlyWhereTheDesignFoldsTwoInOne() {
        assertEquals("cmd_free", CareWheel.actsAs("cmd_follow", "cmd_follow", false), "跟着我 on a follower lets it go");
        assertEquals("cmd_follow", CareWheel.actsAs("cmd_follow", "cmd_stay", false), "跟着我 on a stayer gives the new command");
        assertEquals("cmd_free", CareWheel.actsAs("cmd_stay", "cmd_stay", false));
        assertEquals("cmd_come", CareWheel.actsAs("cmd_come", "cmd_come", false), "过来 is no toggle");
        assertEquals("lay_down", CareWheel.actsAs("lay_down", null, false), "a standing pet is laid down");
        assertEquals("roll", CareWheel.actsAs("lay_down", null, true), "a pet already on its back is rolled");
        assertEquals("flick", CareWheel.actsAs("flick", "cmd_follow", true));
    }

    @Test void aStateFollowingItemKeepsItsKeyAndNamesTheActionOnItsLabel() {
        var snapshot = WheelSnapshot.build(CareWheel.Mode.DISTANT, key -> true, key -> null, key -> key.equals("cmd_follow") ? "cmd_free" : "");
        var follow = snapshot.entries().stream().filter(entry -> entry.key().equals("cmd_follow")).findFirst().orElseThrow();
        var stay = snapshot.entries().stream().filter(entry -> entry.key().equals("cmd_stay")).findFirst().orElseThrow();
        assertEquals("cmd_free", follow.label());
        assertEquals("", stay.label());
        assertEquals("cmd_follow", CareWheel.labelKey(CareWheel.Mode.DISTANT, follow.key()), "the layout's own label is untouched; the entry's label says what it does now");
        assertTrue(snapshot.views().stream().anyMatch(view -> view.key().equals("cmd_follow")), "the toggled entry stays in its sector");
    }

    @Test void theContextualLabelsTheDesignNamesAreKept() {
        assertEquals("rub.forgive", CareWheel.labelKey(CareWheel.Mode.PENANCE, "rub"));
        assertEquals("question.press", CareWheel.labelKey(CareWheel.Mode.SUSPECTED, "question"));
        assertEquals("cmd_nest.penance", CareWheel.labelKey(CareWheel.Mode.PENANCE, "cmd_nest"));
        assertEquals("cold.free", CareWheel.labelKey(CareWheel.Mode.FREE, "cold"));
    }
}
