package io.github.longshou.mcyukkuri.dialogue;

import io.github.longshou.mcyukkuri.dialogue.SpeechAddress.HumanRelation;
import io.github.longshou.mcyukkuri.interaction.FoodAnswer;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies selection, disjointness, priorities, and owner routing for speech-gap package A2 (A13, A14, A16, A26). */
class SpeechGapsA2Test {
    private static final List<String> SPECIES = List.of(
            "reimu", "marisa", "alice", "chen", "patchouli", "myon", "remilia", "flandre"
    );

    private static final List<String> NEW_EVENTS = List.of(
            "house_pickup_egg", "house_pickup_food", "house_pickup_lint",
            "house_deposit_egg", "house_deposit_food", "house_deposit_lint",
            "junk_mocked_wince",
            "accessory_cut", "accessory_taken", "accessory_snatched",
            "accessory_unreachable", "accessory_reassembled", "accessory_returned_player",
            "cmd_come_eager", "cmd_come_afraid", "cmd_point_defy", "cmd_point_puzzled",
            "wounded_leak_heavy", "wounded_leak_critical", "hurt_spicy", "hurt_glass", "afraid_human"
    );

    private static void assertDisjoint(String species, String a, String b) {
        var qa = "myon".equals(species) ? "miyo" : null;
        var ka = NativeDialogue.choices(species, "adult", qa, a).stream().map(NativeDialogue.Line::id).toList();
        var kb = NativeDialogue.choices(species, "adult", qa, b).stream().map(NativeDialogue.Line::id).toList();
        assertFalse(ka.isEmpty(), species + " empty " + a);
        assertFalse(kb.isEmpty(), species + " empty " + b);
        assertTrue(ka.stream().noneMatch(kb::contains), a + " and " + b + " must be disjoint for " + species);
    }

    @Test void everyNewEventResolvesAcrossSpecies() {
        for (String event : NEW_EVENTS) {
            for (String species : SPECIES) {
                var resolved = NativeDialogue.resolve(species, "adult", "myon".equals(species) ? "miyo" : null, event, null);
                assertFalse(resolved.choices().isEmpty(), species + " missing lines for " + event);
            }
        }
    }

    @Test void a13HouseAndFoodRefusalEventsAreDistinct() {
        assertEquals("house_pickup_egg", ReactionSpeech.housePickup(true, false));
        assertEquals("house_pickup_lint", ReactionSpeech.housePickup(false, true));
        assertEquals("house_pickup_food", ReactionSpeech.housePickup(false, false));

        assertEquals("house_deposit_egg", ReactionSpeech.houseDeposit(true, false));
        assertEquals("house_deposit_lint", ReactionSpeech.houseDeposit(false, true));
        assertEquals("house_deposit_food", ReactionSpeech.houseDeposit(false, false));

        assertDisjoint("reimu", "house_pickup_egg", "house_pickup_food");
        assertDisjoint("reimu", "house_pickup_food", "house_pickup_lint");
        assertDisjoint("marisa", "house_deposit_egg", "house_deposit_food");
        assertDisjoint("marisa", "house_deposit_food", "house_deposit_lint");

        for (String ev : List.of("house_pickup_egg", "house_pickup_food", "house_pickup_lint",
                "house_deposit_egg", "house_deposit_food", "house_deposit_lint")) {
            assertEquals(2, NativeDialogue.priority(ev), ev);
        }
        // Existing already-split sharing and refusal events still resolve cleanly.
        for (String ev : List.of("share_surplus", "share_doll", "share_child", "share_stew", "share_nest")) {
            assertFalse(NativeDialogue.choices("reimu", "adult", null, ev).isEmpty(), ev);
        }
        for (FoodAnswer answer : FoodAnswer.values()) {
            if (!answer.line().isEmpty()) {
                assertFalse(NativeDialogue.choices("reimu", "adult", null, answer.line()).isEmpty(), answer.name());
            }
        }
    }

    @Test void a14JunkAndAccessoryMomentsAreDistinct() {
        assertEquals(2, NativeDialogue.priority("junk_mocked_wince"));
        assertDisjoint("reimu", "junk_mocked_wince", "junk_afraid");
        assertDisjoint("alice", "junk_mocked_wince", "junk_afraid");
        assertFalse(NativeDialogue.choices("myon", "adult", "miyo", "junk_mocked_wince").isEmpty());
        assertFalse(NativeDialogue.choices("myon", "adult", "kinbao", "junk_mocked_wince").isEmpty());

        List<String> losses = List.of("accessory_cut", "accessory_taken", "accessory_snatched", "accessory_unreachable");
        for (String ev : losses) {
            assertEquals(3, NativeDialogue.priority(ev), ev);
        }
        for (int i = 0; i < losses.size(); i++) {
            for (int j = i + 1; j < losses.size(); j++) {
                assertDisjoint("reimu", losses.get(i), losses.get(j));
            }
        }
        assertEquals(2, NativeDialogue.priority("accessory_reassembled"));
        assertEquals(2, NativeDialogue.priority("accessory_returned_player"));
        assertDisjoint("reimu", "accessory_reassembled", "accessory_returned_player");
    }

    @Test void a16CommandAndPointMomentsAreDistinct() {
        assertEquals("cmd_come_eager", ReactionSpeech.cmdCome(true, false));
        assertEquals("cmd_come_afraid", ReactionSpeech.cmdCome(false, true));
        assertEquals("cmd_come", ReactionSpeech.cmdCome(false, false));

        assertEquals(2, NativeDialogue.priority("cmd_come_eager"));
        assertEquals(2, NativeDialogue.priority("cmd_come_afraid"));
        assertEquals(2, NativeDialogue.priority("cmd_point_defy"));
        assertEquals(2, NativeDialogue.priority("cmd_point_puzzled"));

        assertDisjoint("reimu", "cmd_come_eager", "cmd_come_afraid");
        assertDisjoint("marisa", "cmd_point_defy", "cmd_point_puzzled");
        assertDisjoint("chen", "cmd_come_eager", "cmd_come_afraid");
    }

    @Test void a26LeakDegreesHurtCausesAndHumanFright() {
        assertEquals("wounded_leak", ReactionSpeech.woundLeak(0.80f, 0.2f));
        assertEquals("wounded_leak_heavy", ReactionSpeech.woundLeak(0.45f, 0.3f));
        assertEquals("wounded_leak_heavy", ReactionSpeech.woundLeak(0.70f, 0.6f));
        assertEquals("wounded_leak_critical", ReactionSpeech.woundLeak(0.20f, 0.4f));

        assertEquals("hurt_spicy", ReactionSpeech.harmfulMeal(true, false));
        assertEquals("hurt_spicy", ReactionSpeech.harmfulMeal(true, true));
        assertEquals("bitter_poison", ReactionSpeech.harmfulMeal(false, true));
        assertEquals("hurt", ReactionSpeech.harmfulMeal(false, false));

        for (String ev : List.of("wounded_leak_heavy", "wounded_leak_critical", "hurt_spicy", "hurt_glass", "afraid_human")) {
            assertEquals(3, NativeDialogue.priority(ev), ev);
        }
        assertDisjoint("reimu", "wounded_leak", "wounded_leak_heavy");
        assertDisjoint("reimu", "wounded_leak_heavy", "wounded_leak_critical");
        assertDisjoint("marisa", "hurt_spicy", "hurt_glass");
        assertDisjoint("marisa", "hurt_spicy", "bitter_poison");

        assertEquals("afraid_owner", SpeechAddress.toward("afraid_human", HumanRelation.OWNER_FOND));
        assertEquals("afraid_owner", SpeechAddress.toward("afraid_human", HumanRelation.OWNER_WARY));
        assertEquals("afraid_human", SpeechAddress.toward("afraid_human", HumanRelation.STRANGER));
    }
}
