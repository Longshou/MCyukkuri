package io.github.longshou.mcyukkuri.dialogue;

import io.github.longshou.mcyukkuri.life.FeedingResponse;
import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies selection, priority, temper gating, and age differentiation for speech-gap package A1 (A01, A08, A11, A19, A25). */
class SpeechGapsA1Test {
    private static final List<String> SPECIES = List.of(
            "reimu", "marisa", "alice", "chen", "patchouli", "myon", "remilia", "flandre"
    );

    private static final List<String> NEW_EVENTS = List.of(
            "child_search_start", "count_children_missing",
            "pit_slave_submit", "famine_over", "unfair_ration",
            "parent_feed_watch", "mold_worry_unaware",
            "rapem_victim_after",
            "non_yukkuri_wither", "shell_underwater_joy", "shell_underwater_fear"
    );

    @Test void everyNewEventResolvesAcrossSpecies() {
        for (String event : NEW_EVENTS) {
            for (String species : SPECIES) {
                String tier = "rapem_victim_after".equals(event) ? "adult" : "adult";
                var resolved = NativeDialogue.resolve(species, tier, "myon".equals(species) ? "miyo" : null, event, null);
                assertFalse(resolved.choices().isEmpty(), species + " missing lines for " + event);
            }
        }
    }

    @Test void a01MissingChildEventsAreUrgentAndTemperSensitive() {
        assertEquals(3, NativeDialogue.priority("child_search_start"));
        assertEquals(3, NativeDialogue.priority("count_children_missing"));
        var timid = NativeDialogue.choices("reimu", "adult", null, "child_search_start");
        assertTrue(timid.stream().anyMatch(l -> "timid".equals(l.variant())));
        assertTrue(timid.stream().anyMatch(l -> "cocky".equals(l.variant())));
        assertTrue(timid.stream().anyMatch(l -> "warm".equals(l.variant())));
        assertTrue(timid.stream().anyMatch(l -> "proud".equals(l.variant())));
    }

    @Test void a08ColonyEventsHavePriority2AndTemperVariants() {
        for (String event : List.of("pit_slave_submit", "famine_over", "unfair_ration")) {
            assertEquals(2, NativeDialogue.priority(event), event);
            var lines = NativeDialogue.choices("marisa", "adult", null, event);
            assertTrue(lines.stream().anyMatch(l -> l.variant() == null), event + " missing plain line");
            assertTrue(lines.stream().anyMatch(l -> "timid".equals(l.variant())), event + " missing timid line");
        }
    }

    @Test void a11ParentFeedFollowUpAndUnawareMoldWorry() {
        var timid = new Temperament(50, 55, 15, 60, 55);
        var wary = new Temperament(55, 50, 38, 55, 55);
        var warmBold = new Temperament(50, 75, 70, 65, 55);

        assertEquals(FeedingResponse.ParentMood.GLAD, FeedingResponse.parentFollowUp(true, 0.8, timid), "owner always gets thanks");
        assertEquals(FeedingResponse.ParentMood.WARY, FeedingResponse.parentFollowUp(false, 0.1, timid), "timid parent stays wary");
        assertEquals(FeedingResponse.ParentMood.WARY, FeedingResponse.parentFollowUp(false, 0.30, wary), "wary parent with wariness stays wary");
        assertEquals(FeedingResponse.ParentMood.GLAD, FeedingResponse.parentFollowUp(false, 0.10, wary), "wary parent with low wariness thanks");
        assertEquals(FeedingResponse.ParentMood.GLAD, FeedingResponse.parentFollowUp(false, 0.20, warmBold), "warm bold parent thanks");

        assertEquals(2, NativeDialogue.priority("parent_feed_watch"));
        assertEquals(2, NativeDialogue.priority("mold_worry_unaware"));
    }

    @Test void a19RapemVictimAfterIsAdultOnlyAndTemperGated() {
        assertTrue(NativeDialogue.adultOnly("rapem_victim_after"));
        assertEquals(3, NativeDialogue.priority("rapem_victim_after"));
        assertEquals("adult", NativeDialogue.resolveTier("rapem_victim_after", "adult", false, true));
        assertEquals("adult", NativeDialogue.resolveTier("rapem_victim_after", "young", false, true));
        assertNull(NativeDialogue.resolveTier("rapem_victim_after", "adult", false, false));

        var quietTimid = new Temperament(50, 50, 15, 50, 60);
        var impulsiveTimid = new Temperament(50, 50, 15, 50, 30);
        var bold = new Temperament(50, 50, 70, 50, 60);
        assertFalse(ReactionSpeech.rapemVictimSpeaksAfter(quietTimid));
        assertTrue(ReactionSpeech.rapemVictimSpeaksAfter(impulsiveTimid));
        assertTrue(ReactionSpeech.rapemVictimSpeaksAfter(bold));
    }

    @Test void a25WitheringAndUnderwaterMoodAreDistinct() {
        assertEquals(3, NativeDialogue.priority("non_yukkuri_wither"));
        assertEquals("shell_underwater", ReactionSpeech.shellUnderwater(false, false));
        assertEquals("shell_underwater_joy", ReactionSpeech.shellUnderwater(false, true));
        assertEquals("shell_underwater_fear", ReactionSpeech.shellUnderwater(true, false));
        assertEquals("shell_underwater_fear", ReactionSpeech.shellUnderwater(true, true), "fright beats joy");

        for (String tier : List.of("baby", "juvenile", "adult")) {
            assertTrue(NativeDialogue.has("reimu", tier, null, "non_yukkuri_wither"), "reimu." + tier + " non_yukkuri_wither");
            assertTrue(NativeDialogue.has("marisa", tier, null, "non_yukkuri_wither"), "marisa." + tier + " non_yukkuri_wither");
            assertTrue(NativeDialogue.has("marisa", tier, null, "shell_underwater_joy"), "marisa." + tier + " shell_underwater_joy");
            assertTrue(NativeDialogue.has("marisa", tier, null, "shell_underwater_fear"), "marisa." + tier + " shell_underwater_fear");
        }
        var joyKeys = NativeDialogue.choices("marisa", "adult", null, "shell_underwater_joy").stream().map(NativeDialogue.Line::id).toList();
        var fearKeys = NativeDialogue.choices("marisa", "adult", null, "shell_underwater_fear").stream().map(NativeDialogue.Line::id).toList();
        assertTrue(joyKeys.stream().noneMatch(fearKeys::contains), "joy and fear bubble pools must be disjoint");
    }
}
