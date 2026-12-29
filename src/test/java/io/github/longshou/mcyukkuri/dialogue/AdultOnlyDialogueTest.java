package io.github.longshou.mcyukkuri.dialogue;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AdultOnlyDialogueTest {
    private static final List<String> ADULT_EVENTS = List.of(
            "heat_start", "heat_want", "heat_unmet", "heat_refuse",
            "heat_relief_1", "heat_relief_2", "heat_relief_3",
            "courtship", "courtship_held", "courtship_refused",
            "aftermath_realize", "aftermath_shock",
            "elope_invite", "elope_leave",
            "confess", "confess_mate",
            "sukkiri_boast", "sukkiri_boast_ask", "sukkiri_boast_praised",
            "sukkiri_boast_shock", "sukkiri_boast_wait",
            "sukkiri_hide", "sukkiri_lie", "sukkiri_naive",
            "exam_hide_fail"
    );

    private static final List<String> SPECIES = List.of(
            "reimu", "marisa", "alice", "chen", "patchouli", "myon", "remilia", "flandre"
    );

    @Test void identifiesAllHeatCourtshipAndElopeEvents() {
        for (String event : ADULT_EVENTS) {
            assertTrue(NativeDialogue.adultOnly(event), event);
        }
        assertFalse(NativeDialogue.adultOnly("hello"));
        assertFalse(NativeDialogue.adultOnly("awake"));
        assertFalse(NativeDialogue.adultOnly("hungry"));
        assertFalse(NativeDialogue.adultOnly(null));
    }

    @Test void enforcesAdultTierAndSexualMaturityGate() {
        for (String event : ADULT_EVENTS) {
            // Mature adult keeps adult tier even when its voice flag would ask for baby/juvenile/young.
            assertEquals("adult", NativeDialogue.resolveTier(event, "adult", false, true), event);
            assertEquals("adult", NativeDialogue.resolveTier(event, "young", false, true), event);
            assertEquals("adult", NativeDialogue.resolveTier(event, "juvenile", false, true), event);
            assertEquals("adult", NativeDialogue.resolveTier(event, "baby", false, true), event);
            // Immature, sterile, elder, or non-conceiving bodies are refused.
            assertNull(NativeDialogue.resolveTier(event, "adult", false, false), event);
            assertNull(NativeDialogue.resolveTier(event, "baby", false, false), event);
        }
        // Ordinary events keep requested tier and newborn hello promotion.
        assertEquals("baby", NativeDialogue.resolveTier("hello", "baby", false, false));
        assertEquals("young", NativeDialogue.resolveTier("newborn", "baby", true, false));
    }

    @Test void allAdultOnlyEventsResolveToVoicedAdultLines() {
        for (String event : ADULT_EVENTS) {
            for (String species : SPECIES) {
                List<String> quirks = "myon".equals(species) ? List.of("miyo", "kinbao") : java.util.Collections.singletonList(null);
                for (String quirk : quirks) {
                    var resolved = NativeDialogue.resolve(species, "adult", quirk, event, null);
                    assertFalse(resolved.choices().isEmpty(), species + "." + quirk + " missing adult lines for " + event);
                    for (var line : resolved.choices()) {
                        assertTrue("*".equals(line.age()) || "adult".equals(line.age()),
                                "Non-adult line " + line.id() + " resolved for " + event);
                        String sound = line.soundFor(species, "adult");
                        assertFalse(sound.isEmpty(), "Missing adult voice for " + line.id() + " " + species);
                    }
                }
            }
        }
    }
}
