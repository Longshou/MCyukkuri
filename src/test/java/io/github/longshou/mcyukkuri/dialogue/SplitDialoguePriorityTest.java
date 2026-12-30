package io.github.longshou.mcyukkuri.dialogue;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SplitDialoguePriorityTest {
    private static final List<String> URGENT_EVENTS = List.of(
            "dying", "stem_detached", "owner_died", "protect_peer"
    );
    private static final List<String> BEAT_SPLITS = List.of(
            "kotatsu_stew_refuse", "greet_after_wail", "lesson_wait_start",
            "keepsake_pickup", "shard_partial", "den_evicted_shrug", "dish_guard_claim",
            "share_child", "share_doll", "share_stew", "share_nest", "share_surplus",
            "child_lost_call", "land_beside_child", "await_adoption", "wild_adopted",
            "care_answer", "kin_welcome_back"
    );
    private static final List<String> B6_SPLITS = List.of(
            "food_refused", "hunt_cancel", "hunt_empty", "reconcile_refuse",
            "rule_excuse_defiant", "kin_lift_peer_calm", "kin_lift_peer_tense",
            "wash_refused_guarded", "eat_corpse", "corpse_guard_flee",
            "mold_cured_return", "mold_return_plea", "food_withdrawn"
    );
    private static final List<String> SPECIES = List.of(
            "reimu", "marisa", "alice", "chen", "patchouli", "myon", "remilia", "flandre"
    );

    @Test void dyingAndUrgentSplitsOutrankBodyLock() {
        for (String event : URGENT_EVENTS) {
            assertEquals(3, NativeDialogue.priority(event), event);
        }
    }

    @Test void beatSplitsHavePerformancePriority() {
        for (String event : BEAT_SPLITS) {
            assertEquals(2, NativeDialogue.priority(event), event);
        }
        for (String event : B6_SPLITS) {
            assertEquals(2, NativeDialogue.priority(event), event);
        }
    }

    @Test void bankAnswersNeverOutrankCriesForHelpOrPain() {
        for (String answer : List.of("wait_calm", "wait_ferry", "wait_again_teary", "wait_again_puff", "wait_again_shrug")) {
            int p = NativeDialogue.priority(answer);
            for (String cry : List.of("wounded", "hurt", "water_help", "afraid", "family_died")) {
                assertTrue(p < NativeDialogue.priority(cry), answer + " (" + p + ") must be below " + cry);
            }
        }
    }

    @Test void allNewSplitEventsResolveToVoicedLines() {
        for (String event : BEAT_SPLITS) {
            if ("dish_guard_claim".equals(event)) continue;
            checkVoiced(event);
        }
        for (String event : B6_SPLITS) {
            checkVoiced(event, "food_refused".equals(event) ? "young" : "adult");
        }
        checkVoiced("stem_detached");
        checkVoiced("owner_died");
        checkVoiced("protect_peer");
    }

    private static void checkVoiced(String event) {
        checkVoiced(event, "adult");
    }

    private static void checkVoiced(String event, String age) {
        for (String species : SPECIES) {
            List<String> quirks = "myon".equals(species) ? List.of("miyo", "kinbao") : java.util.Collections.singletonList(null);
            for (String quirk : quirks) {
                var resolved = NativeDialogue.resolve(species, age, quirk, event, null);
                assertFalse(resolved.choices().isEmpty(), species + "." + quirk + " missing lines for " + event);
                for (var line : resolved.choices()) {
                    assertFalse(line.soundFor(species, age).isEmpty(),
                            "Missing voice for " + line.id() + " " + species + " " + event);
                }
            }
        }
    }
}
