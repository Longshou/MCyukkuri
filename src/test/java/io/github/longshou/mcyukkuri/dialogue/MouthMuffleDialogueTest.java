package io.github.longshou.mcyukkuri.dialogue;

import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MouthMuffleDialogueTest {
    private static final List<String> SPECIES = List.of(
            "reimu", "marisa", "alice", "chen", "patchouli", "myon", "remilia", "flandre");
    private static final List<String> TIERS = List.of("baby", "juvenile", "young", "adult");

    @Test void priorityIsTwoAndMuffleRoutingPreservesSilenceForChatter() {
        assertEquals(2, NativeDialogue.priority("mouth_muffle"));
        assertEquals("", ReactionSpeech.mouthMuffled(0));
        assertEquals("", ReactionSpeech.mouthMuffled(-1));
        assertEquals("mouth_muffle", ReactionSpeech.mouthMuffled(1));
        assertEquals("mouth_muffle", ReactionSpeech.mouthMuffled(2));
        assertEquals("mouth_muffle", ReactionSpeech.mouthMuffled(3));
    }

    @Test void allEightSpeciesAndFourTiersResolveWithVoicedMuffledLines() {
        for (String species : SPECIES) {
            List<String> quirks = "myon".equals(species) ? List.of("miyo", "kinbao") : java.util.Collections.singletonList(null);
            for (String tier : TIERS) {
                for (String quirk : quirks) {
                    for (SpeechAddress.HumanRelation relation : SpeechAddress.HumanRelation.values()) {
                        var resolved = NativeDialogue.resolve(species, tier, quirk, "mouth_muffle", relation);
                        assertEquals("mouth_muffle", resolved.event());
                        assertFalse(resolved.choices().isEmpty(), species + "." + tier + " (" + relation + ")");
                        for (NativeDialogue.Line line : resolved.choices()) {
                            String sound = line.soundFor(species, tier);
                            assertFalse(sound.isEmpty(), "Missing voice for " + line.id() + " " + species + "." + tier);
                            assertTrue(sound.startsWith("voice.original.") && sound.contains("mouth_muffle"), sound);
                            assertTrue(line.ticksFor(species, tier) >= 45, "Short ticks for " + line.id());
                            String shown = NativeDialogue.shown(line.key(), species, "baby".equals(tier), "baby".equals(tier), null, false);
                            assertFalse(SpeechAddress.hasHarshAddress(shown), "Unexpected address term in " + shown);
                        }
                    }
                    var neutral = NativeDialogue.resolve(species, tier, quirk, "mouth_muffle", null);
                    assertFalse(neutral.choices().isEmpty());
                }
            }
        }
    }

    @Test void coversEveryStyleBandWithVariedLines() {
        var choices = NativeDialogue.resolve("marisa", "adult", null, "mouth_muffle", null).choices();
        Set<String> ids = new HashSet<>();
        Set<String> texts = new HashSet<>();
        for (NativeDialogue.Line line : choices) {
            assertTrue(ids.add(line.id()), "Duplicate id " + line.id());
            texts.add(NativeDialogue.shown(line.key(), "marisa", false, false, null, false));
        }
        // Two pre-existing shared plain lines (mouth_muffle.plain_mgu / sc_mouth_muffle_plain_1) share the same Chinese text.
        assertTrue(choices.size() >= 6 && texts.size() >= 6, "Expected varied muffle lines across style bands");

        IntUnaryOperator rng = bound -> 0;
        var plainOrder = DialogueStyle.preferences(new Temperament(50, 50, 50, 50, 50), Identity.WILD_FAMILY, false, false, false, 10f, "marisa");
        var timidOrder = DialogueStyle.preferences(new Temperament(50, 50, 15, 50, 50), Identity.WILD_FAMILY, false, false, false, 10f, "reimu");
        var proudOrder = DialogueStyle.preferences(new Temperament(50, 50, 80, 50, 50), Identity.WILD_FAMILY, false, true, false, 10f, "marisa");
        var warmOrder = DialogueStyle.preferences(new Temperament(50, 85, 50, 80, 50), Identity.WILD_FAMILY, false, false, false, 10f, "reimu");
        var cockyOrder = DialogueStyle.preferences(new Temperament(50, 20, 80, 30, 20), Identity.STRAY, false, false, false, 10f, "marisa");
        var politeOrder = DialogueStyle.preferences(new Temperament(80, 48, 40, 48, 60), Identity.PET, false, false, false, 10f, "patchouli");

        var plain = NativeDialogue.selectLine(choices, plainOrder, List.of(), Set.of(), rng);
        var timid = NativeDialogue.selectLine(choices, timidOrder, List.of(), Set.of(), rng);
        var proud = NativeDialogue.selectLine(choices, proudOrder, List.of(), Set.of(), rng);
        var warm = NativeDialogue.selectLine(choices, warmOrder, List.of(), Set.of(), rng);
        var cocky = NativeDialogue.selectLine(choices, cockyOrder, List.of(), Set.of(), rng);
        var polite = NativeDialogue.selectLine(choices, politeOrder, List.of(), Set.of(), rng);

        assertNull(plain.variant());
        assertEquals("timid", timid.variant());
        assertEquals("proud", proud.variant());
        assertEquals("warm", warm.variant());
        assertEquals("cocky", cocky.variant());
        assertEquals("polite", polite.variant());
    }
}
