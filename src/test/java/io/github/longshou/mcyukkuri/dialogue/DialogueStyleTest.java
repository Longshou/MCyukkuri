package io.github.longshou.mcyukkuri.dialogue;

import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DialogueStyleTest {
    private static NativeDialogue.Line line(String id, String variant) {
        return new NativeDialogue.Line(id, "k." + id, "reimu", "adult", List.of("hello"), 50, "", null, variant, null, null);
    }

    @Test void preferencesOrderFineGrainedStylesAndIdentities() {
        var cocky = new Temperament(50, 20, 80, 30, 20);
        assertEquals(List.of("stray_cocky", "cocky", "stray_proud", "proud", "stray", "plain"),
                DialogueStyle.preferences(cocky, Identity.STRAY, false, false, false, 10f, "marisa"));

        var patchouli = new Temperament(80, 48, 40, 48, 60);
        assertEquals(List.of("wild_polite", "polite", "wild", "plain"),
                DialogueStyle.preferences(patchouli, Identity.WILD_FAMILY, false, false, false, 10f, "patchouli"));

        var warmPatchouli = new Temperament(80, 60, 40, 50, 60);
        assertEquals(List.of("wild_polite", "polite", "warm", "wild", "plain"),
                DialogueStyle.preferences(warmPatchouli, Identity.WILD_FAMILY, false, false, false, 10f, "patchouli"));

        var warmPet = new Temperament(50, 85, 50, 80, 50);
        assertEquals(List.of("pet_warm", "warm", "pet", "plain"),
                DialogueStyle.preferences(warmPet, Identity.PET, false, false, false, 10f, "reimu"));

        var politePet = new Temperament(75, 80, 50, 75, 75);
        assertEquals(List.of("pet_polite", "polite", "warm", "proud", "pet", "plain"),
                DialogueStyle.preferences(politePet, Identity.PET, false, true, false, 10f, "reimu"));

        var timidStray = new Temperament(50, 50, 15, 50, 50);
        assertEquals(List.of("stray_timid", "timid", "stray", "plain"),
                DialogueStyle.preferences(timidStray, Identity.STRAY, false, false, false, 10f, "reimu"));

        var plainWild = new Temperament(50, 50, 50, 50, 50);
        assertEquals(List.of("wild", "plain"),
                DialogueStyle.preferences(plainWild, Identity.WILD_SETTLEMENT, false, false, false, 10f, "reimu"));
    }

    @Test void legacyMatchesOriginalThreeStyles() {
        var bold = new Temperament(50, 50, 80, 50, 50);
        var timid = new Temperament(50, 50, 15, 50, 50);
        var plain = new Temperament(50, 50, 50, 50, 50);
        assertEquals("timid", DialogueStyle.legacy(true, true, bold, 0f));
        assertEquals("proud", DialogueStyle.legacy(false, true, timid, 80f));
        assertEquals("timid", DialogueStyle.legacy(false, false, bold, 55f));
        assertEquals("timid", DialogueStyle.legacy(false, false, timid, 10f));
        assertEquals("proud", DialogueStyle.legacy(false, false, bold, 39f));
        assertEquals("plain", DialogueStyle.legacy(false, false, plain, 10f));
    }

    @Test void selectFollowsPreferenceChainAndAvoidsNearbyAndRecent() {
        var choices = List.of(
                line("plain", null),
                line("proud", "proud"),
                line("cocky", "cocky"),
                line("stray_cocky", "stray_cocky"));
        IntUnaryOperator rng = bound -> 0;

        assertEquals("stray_cocky", NativeDialogue.selectLine(
                choices, List.of("stray_cocky", "cocky", "proud", "plain"), List.of(), Set.of(), rng).id());
        assertEquals("cocky", NativeDialogue.selectLine(
                choices, List.of("stray_cocky", "cocky", "proud", "plain"), List.of("k.stray_cocky"), Set.of(), rng).id());
        assertEquals("proud", NativeDialogue.selectLine(
                choices, List.of("stray_cocky", "cocky", "proud", "plain"), List.of("k.stray_cocky"), Set.of("k.cocky"), rng).id());
        assertEquals("plain", NativeDialogue.selectLine(
                List.of(line("plain", null), line("proud", "proud")),
                List.of("stray_polite", "polite", "plain"), List.of(), Set.of(), rng).id());
    }

    @Test void ticksForPrefersSpeakerVoiceAndFallsBackCleanly() {
        var shared = new NativeDialogue.Line("shared", "k.shared", "*", "*", List.of("greet"), 160, "", null, null,
                Map.of("chen.adult", "v.chen", "reimu.young", "v.reimu_y", "reimu.adult", "v.reimu_a"),
                Map.of("chen.adult", 72, "reimu.young", 85, "reimu.adult", 92));
        assertEquals(72, shared.ticksFor("chen", "adult"));
        assertEquals(85, shared.ticksFor("reimu", "baby"));
        assertEquals(85, shared.ticksFor("reimu", "juvenile"));
        assertEquals(92, shared.ticksFor("reimu", "adult"));
        assertEquals(160, shared.ticksFor("patchouli", "adult"));
        assertEquals(50, line("species", null).ticksFor("reimu", "adult"));
    }

    @Test void withContextPrependsSituationalTagsAndPlacesCognitiveTagsBeforeFallback() {
        var clever = new Temperament(80, 50, 75, 50, 50);
        var simple = new Temperament(25, 80, 50, 50, 50);
        var baseClever = DialogueStyle.preferences(clever, Identity.WILD_FAMILY, false, false, false, 10f, "reimu");
        assertEquals(List.of("hurt_bad", "with_young", "again", "to_predator", "wild_proud", "proud", "clever", "wild", "plain"),
                DialogueStyle.withContext(baseClever, clever, true, true, true, "to_predator"));

        var baseSimple = DialogueStyle.preferences(simple, Identity.PET, false, false, false, 10f, "reimu");
        assertEquals(List.of("to_human", "pet_warm", "warm", "simple", "pet", "plain"),
                DialogueStyle.withContext(baseSimple, simple, false, false, false, "to_human"));

        // Plain body without situational flags leaves base untouched.
        var mid = new Temperament(50, 50, 50, 50, 50);
        var baseMid = DialogueStyle.preferences(mid, Identity.WILD_FAMILY, false, false, false, 10f, "reimu");
        assertEquals(baseMid, DialogueStyle.withContext(baseMid, mid, false, false, false, null));
    }

    @Test void selectNeverFallsBackToUnmatchedStateVariants() {
        var choices = List.of(
                line("plain1", null),
                line("hurt_bad", "hurt_bad"),
                line("with_young", "with_young"),
                line("again", "again"),
                line("simple", "simple"));
        IntUnaryOperator rng = bound -> 0;

        // Even when plain1 was already spoken, an unhurt childless clever body rotates to plain1, never hurt_bad/with_young/again/simple.
        assertEquals("plain1", NativeDialogue.selectLine(
                choices, List.of("proud", "clever", "plain"), List.of("k.plain1"), Set.of(), rng).id());
        // When badly hurt, hurt_bad is admitted and preferred.
        assertEquals("hurt_bad", NativeDialogue.selectLine(
                choices, List.of("hurt_bad", "plain"), List.of("k.plain1"), Set.of(), rng).id());
        // When with_young and not hurt_bad, with_young is admitted and preferred.
        assertEquals("with_young", NativeDialogue.selectLine(
                choices, List.of("with_young", "plain"), List.of(), Set.of(), rng).id());
        // On repeat (again), again is admitted and preferred.
        assertEquals("again", NativeDialogue.selectLine(
                choices, List.of("again", "plain"), List.of("k.plain1"), Set.of(), rng).id());
        // A simple body gets simple lines when available.
        assertEquals("simple", NativeDialogue.selectLine(
                choices, List.of("simple", "plain"), List.of(), Set.of(), rng).id());
    }

    @Test void shownResolvesChineseDialogueTextAndPlaceholders() {
        String keyWithSelf = NativeDialogue.lines().stream()
                .map(NativeDialogue.Line::key)
                .filter(k -> NativeDialogue.shown(k, "reimu", false, false, null).contains("灵梦")
                        && NativeDialogue.shown(k, "marisa", false, false, null).contains("魔理沙"))
                .findFirst().orElseThrow();
        assertTrue(NativeDialogue.shown(keyWithSelf, "reimu", true, false, null).contains("窝"));
        String custom = NativeDialogue.shown(keyWithSelf, "reimu", false, false, "小红");
        assertTrue(custom.contains("小红"), custom);
        assertFalse(custom.contains("{self}"), custom);

        String keyWithMister = NativeDialogue.lines().stream()
                .map(NativeDialogue.Line::key)
                .filter(k -> NativeDialogue.shown(k, "reimu", false, false, null).contains("先生"))
                .findFirst().orElseThrow();
        assertTrue(NativeDialogue.shown(keyWithMister, "reimu", true, true, null).contains("先森"));
        assertFalse(NativeDialogue.shown(keyWithMister, "reimu", true, true, null).contains("{mister}"));

        assertEquals("unknown.dialogue.key", NativeDialogue.shown("unknown.dialogue.key", "reimu", false, false, null));
    }
}
