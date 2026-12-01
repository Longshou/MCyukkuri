package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The wheel's shape against the design's counts: one entry per verb, groups of three to six, and the toggles folded into their commands. */
final class CareWheelLayoutTest {
    /** The one group the design's cap of six does not hold: rolling and laying a pet down are two physical actions (a push along the ground that grazes, a laid-out hold), not one verb in two states. */
    private static final String SEVEN = "discipline";

    private static List<String> keys(CareWheel.Mode mode) {
        var all = new ArrayList<String>();
        for (var group : CareWheel.groups(mode)) all.addAll(group.actions());
        return all;
    }

    @Test void noActionKeyIsRepeatedWithinAWheelAndNoWheelOffersTheOldRelease() {
        for (var mode : CareWheel.Mode.values()) {
            var all = keys(mode);
            assertEquals(all.size(), all.stream().distinct().count(), mode + " repeats a key: " + all);
            assertFalse(all.contains("cmd_free"), mode + " still lists the separate release; it is the label of the two toggles");
        }
    }

    @Test void theOwnPetsCategoriesHoldThreeToSixActionsExceptTheNamedSeven() {
        for (var group : CareWheel.groups(CareWheel.Mode.PET)) {
            int size = group.actions().size();
            if (group.key().equals(SEVEN)) assertEquals(7, size, group.key());
            else assertTrue(size >= 3 && size <= 6, group.key() + " has " + size);
        }
        var command = CareWheel.groups(CareWheel.Mode.PET).stream().filter(group -> group.key().equals("command")).findFirst().orElseThrow();
        assertEquals(List.of("cmd_come", "cmd_follow", "cmd_stay", "cmd_nest"), command.actions());
    }

    @Test void theOtherCategoryWheelsStayWithinWhatTheOuterRingCanLayOut() {
        for (var mode : List.of(CareWheel.Mode.FREE, CareWheel.Mode.OTHER))
            for (var group : CareWheel.groups(mode)) assertTrue(group.actions().size() <= 7, mode + "/" + group.key());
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

    @Test void aToggleKeepsItsKeyAndMarksItsSecondStateOnTheLabel() {
        var snapshot = WheelSnapshot.build(CareWheel.Mode.DISTANT, key -> true, key -> null, key -> key.equals("cmd_follow") ? CareWheel.LETS_GO : "");
        var follow = snapshot.entries().stream().filter(entry -> entry.key().equals("cmd_follow")).findFirst().orElseThrow();
        var stay = snapshot.entries().stream().filter(entry -> entry.key().equals("cmd_stay")).findFirst().orElseThrow();
        assertEquals(CareWheel.LETS_GO, follow.label());
        assertEquals("", stay.label());
        assertEquals("cmd_follow", CareWheel.labelKey(CareWheel.Mode.DISTANT, follow.key()), "the layout's own label is untouched; the label marker says it flipped");
        assertTrue(snapshot.views().stream().anyMatch(view -> view.key().equals("cmd_follow")), "the toggled entry stays in its sector");
    }

    @Test void theContextualLabelsTheDesignNamesAreKept() {
        assertEquals("rub.forgive", CareWheel.labelKey(CareWheel.Mode.PENANCE, "rub"));
        assertEquals("question.press", CareWheel.labelKey(CareWheel.Mode.SUSPECTED, "question"));
        assertEquals("cmd_nest.penance", CareWheel.labelKey(CareWheel.Mode.PENANCE, "cmd_nest"));
        assertEquals("cold.free", CareWheel.labelKey(CareWheel.Mode.FREE, "cold"));
    }
}
