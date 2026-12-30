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

    private static NativeDialogue.Line entry(String id, String species, String age, String quirk, String event, String variant) {
        return new NativeDialogue.Line(id, "k." + id, species, age, List.of(event), 50, "", quirk, variant, null, null);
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

        // Addressing or calling a known parent prepends to_mother/to_father with to_kin right behind as fallback.
        assertEquals(List.of("to_mother", "to_kin", "wild", "plain"),
                DialogueStyle.withContext(baseMid, mid, false, false, false, "to_mother"));
        assertEquals(List.of("to_father", "to_kin", "wild", "plain"),
                DialogueStyle.withContext(baseMid, mid, false, false, false, "to_father"));
    }

    @Test void selectNeverLeaksUnmatchedParentVariant() {
        var choices = List.of(
                line("plain", null),
                line("mom", "to_mother"),
                line("dad", "to_father"));
        IntUnaryOperator rng = bound -> 0;
        assertEquals("mom", NativeDialogue.selectLine(choices, List.of("to_mother", "to_kin", "plain"), List.of(), Set.of(), rng).id());
        assertEquals("dad", NativeDialogue.selectLine(choices, List.of("to_father", "to_kin", "plain"), List.of(), Set.of(), rng).id());
        assertEquals("plain", NativeDialogue.selectLine(choices, List.of("to_kin", "plain"), List.of("k.plain"), Set.of(), rng).id());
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

    @Test void resolveChoicesFillsVariantsWithFewerThanThreeOwnLines() {
        var spPlain1 = entry("sp_plain1", "reimu", "adult", null, "greet", null);
        var spPlain2 = entry("sp_plain2", "reimu", "adult", null, "greet", "plain");
        var spPlain3 = entry("sp_plain3", "reimu", "adult", null, "greet", null);
        var spTimid = entry("sp_timid", "reimu", "adult", null, "greet", "timid");
        var shPlain = entry("sh_plain", "*", "*", null, "greet", "plain");
        var shTimid = entry("sh_timid", "*", "*", null, "greet", "timid");
        var shPolite = entry("sh_polite", "*", "*", null, "greet", "polite");

        var oneOwn = Map.of(
                "reimu/adult/greet", List.of(spPlain1),
                "*/*/greet", List.of(shPlain, shTimid, shPolite));
        assertEquals(List.of("sp_plain1", "sh_plain", "sh_timid", "sh_polite"),
                NativeDialogue.resolveChoices(oneOwn, "reimu", "adult", null, "greet")
                        .stream().map(NativeDialogue.Line::id).toList());

        var twoOwn = Map.of(
                "reimu/adult/greet", List.of(spPlain1, spPlain2, spTimid),
                "*/*/greet", List.of(shPlain, shTimid, shPolite));
        assertEquals(List.of("sp_plain1", "sp_plain2", "sp_timid", "sh_plain", "sh_timid", "sh_polite"),
                NativeDialogue.resolveChoices(twoOwn, "reimu", "adult", null, "greet")
                        .stream().map(NativeDialogue.Line::id).toList());

        // null and "plain" count together: 3 own plain lines keep shared plain out while timid (1) and polite (0) still join.
        var threeOwn = Map.of(
                "reimu/adult/greet", List.of(spPlain1, spPlain2, spPlain3, spTimid),
                "*/*/greet", List.of(shPlain, shTimid, shPolite));
        assertEquals(List.of("sp_plain1", "sp_plain2", "sp_plain3", "sp_timid", "sh_timid", "sh_polite"),
                NativeDialogue.resolveChoices(threeOwn, "reimu", "adult", null, "greet")
                        .stream().map(NativeDialogue.Line::id).toList());

        // Unlisted species receives the full shared pool.
        assertEquals(List.of("sh_plain", "sh_timid", "sh_polite"),
                NativeDialogue.resolveChoices(threeOwn, "marisa", "adult", null, "greet")
                        .stream().map(NativeDialogue.Line::id).toList());
    }

    @Test void resolveChoicesCountsFallbackChildTierAndMyonQuirkLines() {
        var yPlain1 = entry("y_plain1", "reimu", "young", null, "greet", null);
        var yPlain2 = entry("y_plain2", "reimu", "young", null, "greet", "plain");
        var yPlain3 = entry("y_plain3", "reimu", "young", null, "greet", null);
        var shPlain = entry("sh_plain", "*", "*", null, "greet", "plain");
        var shTimid = entry("sh_timid", "*", "*", null, "greet", "timid");

        var childTwo = Map.of(
                "reimu/young/greet", List.of(yPlain1, yPlain2),
                "*/*/greet", List.of(shPlain, shTimid));
        assertEquals(List.of("y_plain1", "y_plain2", "sh_plain", "sh_timid"),
                NativeDialogue.resolveChoices(childTwo, "reimu", "baby", null, "greet")
                        .stream().map(NativeDialogue.Line::id).toList());
        assertEquals(List.of("y_plain1", "y_plain2", "sh_plain", "sh_timid"),
                NativeDialogue.resolveChoices(childTwo, "reimu", "juvenile", null, "greet")
                        .stream().map(NativeDialogue.Line::id).toList());

        var childThree = Map.of(
                "reimu/juvenile/greet", List.of(yPlain1, yPlain2, yPlain3),
                "*/*/greet", List.of(shPlain, shTimid));
        assertEquals(List.of("y_plain1", "y_plain2", "y_plain3", "sh_timid"),
                NativeDialogue.resolveChoices(childThree, "reimu", "young", null, "greet")
                        .stream().map(NativeDialogue.Line::id).toList());

        // Myon quirk: miyo has 1 own plain (shared joins); kinbao falls back to neutral (3 own plain, so shared plain stays out).
        var miyo1 = entry("miyo1", "myon", "adult", "miyo", "greet", null);
        var neutral1 = entry("neu1", "myon", "adult", null, "greet", null);
        var neutral2 = entry("neu2", "myon", "adult", null, "greet", "plain");
        var neutral3 = entry("neu3", "myon", "adult", null, "greet", null);
        var myonTable = Map.of(
                "myon/adult/greet/miyo", List.of(miyo1),
                "myon/adult/greet", List.of(neutral1, neutral2, neutral3),
                "*/*/greet", List.of(shPlain, shTimid));
        assertEquals(List.of("miyo1", "sh_plain", "sh_timid"),
                NativeDialogue.resolveChoices(myonTable, "myon", "adult", "miyo", "greet")
                        .stream().map(NativeDialogue.Line::id).toList());
        assertEquals(List.of("neu1", "neu2", "neu3", "sh_timid"),
                NativeDialogue.resolveChoices(myonTable, "myon", "adult", "kinbao", "greet")
                        .stream().map(NativeDialogue.Line::id).toList());
    }

    @Test void selectLineWeightsOwnTwiceSharedWhenBothFresh() {
        var own1 = entry("own1", "reimu", "adult", null, "greet", "plain");
        var own2 = entry("own2", "reimu", "adult", null, "greet", "plain");
        var sh1 = entry("sh1", "*", "*", null, "greet", "plain");
        var sh2 = entry("sh2", "*", "*", null, "greet", "plain");

        // 1 own (weight 2) + 1 shared (weight 1) -> total 3: 0,1 pick own; 2 picks shared.
        var oneEach = List.of(own1, sh1);
        assertEquals("own1", NativeDialogue.selectLine(oneEach, List.of("plain"), List.of(), Set.of(), b -> {
            assertEquals(3, b); return 0;
        }).id());
        assertEquals("own1", NativeDialogue.selectLine(oneEach, List.of("plain"), List.of(), Set.of(), b -> {
            assertEquals(3, b); return 1;
        }).id());
        assertEquals("sh1", NativeDialogue.selectLine(oneEach, List.of("plain"), List.of(), Set.of(), b -> {
            assertEquals(3, b); return 2;
        }).id());

        // 2 own (weight 2 each) + 2 shared (weight 1 each) -> total 6.
        var twoEach = List.of(own1, own2, sh1, sh2);
        var picks = new java.util.ArrayList<String>();
        for (int i = 0; i < 6; i++) {
            int roll = i;
            picks.add(NativeDialogue.selectLine(twoEach, List.of("plain"), List.of(), Set.of(), b -> {
                assertEquals(6, b); return roll;
            }).id());
        }
        assertEquals(List.of("own1", "own1", "own2", "own2", "sh1", "sh2"), picks);

        // When own line is already recent, only shared is fresh and is picked directly.
        assertEquals("sh1", NativeDialogue.selectLine(oneEach, List.of("plain"), List.of("k.own1"), Set.of(), b -> {
            fail("Single fresh line must not roll RNG"); return 0;
        }).id());
        // Two own lines are equally likely.
        assertEquals("own2", NativeDialogue.selectLine(List.of(own1, own2), List.of("plain"), List.of(), Set.of(), b -> {
            assertEquals(4, b); return 2;
        }).id());
    }

    @Test void aThinTemperSharesItsTurnWithThePlainLines() {
        var plain = List.of(line("p1", null), line("p2", null), line("p3", null));
        var polite = List.of(line("po1", "polite"), line("po2", "polite"), line("po3", "polite"));
        var order = List.of("pet_polite", "polite", "pet", "plain");
        var one = new java.util.ArrayList<>(plain);
        one.add(polite.getFirst());
        // One polite line weighs as much as the three plain ones together.
        assertEquals(List.of("po1", "po1", "po1", "p1", "p2", "p3"), picks(one, order, false));
        // Three lines of its own temper speak for themselves.
        var three = new java.util.ArrayList<>(plain);
        three.addAll(polite);
        assertEquals(Set.of("po1", "po2", "po3"), Set.copyOf(picks(three, order, false)));
        // A chosen face, the situation of the moment and a settled stance keep to their own lines.
        assertEquals(Set.of("po1"), Set.copyOf(picks(one, List.of("polite", "plain"), true)));
        var hurt = List.of(line("p1", null), line("h1", "hurt_bad"));
        assertEquals(Set.of("h1"), Set.copyOf(picks(hurt, List.of("hurt_bad", "polite", "plain"), false)));
        var rude = List.of(line("p1", null), line("c1", "cocky"));
        assertEquals(Set.of("c1"), Set.copyOf(picks(rude, List.of("insolent", "cocky", "plain"), false)));
        // Lines of another owner's name or an unmatched temper never join.
        var named = List.of(line("p1", null), line("bro", "owner_bro"), line("sis", "owner_sis"), line("t1", "timid"));
        assertEquals(Set.of("bro", "p1"), Set.copyOf(picks(named, List.of("owner_bro", "fond", "polite", "plain"), false)));
    }

    /** What every possible roll picks, one entry per plain own line's weight. */
    private static List<String> picks(List<NativeDialogue.Line> choices, List<String> order, boolean beat) {
        int[] bound = {1};
        var out = new java.util.ArrayList<String>();
        for (int i = 0; i < bound[0]; i += 2) { // an own line weighs two
            int roll = i;
            String id = NativeDialogue.selectLine(choices, order, beat, List.of(), Set.of(), b -> { bound[0] = b; return roll; }).id();
            out.add(id);
        }
        return out;
    }

    @Test void shownResolvesChineseDialogueTextAndPlaceholders() {
        String keyWithSelf = NativeDialogue.lines().stream()
                .map(NativeDialogue.Line::key)
                .filter(k -> NativeDialogue.shown(k, "reimu", false, false, null, false).contains("灵梦")
                        && NativeDialogue.shown(k, "marisa", false, false, null, false).contains("魔理沙"))
                .findFirst().orElseThrow();
        assertTrue(NativeDialogue.shown(keyWithSelf, "reimu", true, false, null, false).contains("窝"));
        String custom = NativeDialogue.shown(keyWithSelf, "reimu", false, false, "小红", false);
        assertTrue(custom.contains("小红"), custom);
        assertFalse(custom.contains("{self}"), custom);

        String keyWithMister = NativeDialogue.lines().stream()
                .map(NativeDialogue.Line::key)
                .filter(k -> NativeDialogue.shown(k, "reimu", false, false, null, false).contains("先生"))
                .findFirst().orElseThrow();
        assertTrue(NativeDialogue.shown(keyWithMister, "reimu", true, true, null, false).contains("先森"));
        assertFalse(NativeDialogue.shown(keyWithMister, "reimu", true, true, null, false).contains("{mister}"));

        assertEquals("unknown.dialogue.key", NativeDialogue.shown("unknown.dialogue.key", "reimu", false, false, null, false));
    }

    @Test void forRelationStripsPetTagsForNonOwnersAndKeepsThemForOwners() {
        var petWarm = List.of("pet_warm", "warm", "pet", "plain");
        assertEquals(List.of("warm", "plain"), DialogueStyle.forRelation(petWarm, null));
        assertEquals(List.of("warm", "plain"), DialogueStyle.forRelation(petWarm, SpeechAddress.HumanRelation.STRANGER));
        assertEquals(List.of("fond", "pet_warm", "warm", "pet", "plain"),
                DialogueStyle.forRelation(petWarm, SpeechAddress.HumanRelation.OWNER_FOND));
        assertEquals(List.of("wary", "pet_warm", "warm", "pet", "plain"),
                DialogueStyle.forRelation(petWarm, SpeechAddress.HumanRelation.OWNER_WARY));
    }

    @Test void forTonePreservesSettledToneWithExistingFallbacks() {
        assertEquals(List.of("stray_welcoming", "welcoming", "stray_warm", "warm", "polite", "stray", "plain"),
                DialogueStyle.forTone("welcoming", Identity.STRAY));
        assertEquals(List.of("pet_polite", "polite", "warm", "pet", "plain"),
                DialogueStyle.forTone("polite", Identity.PET));
        assertEquals(List.of("wild_timid", "timid", "wild", "plain"),
                DialogueStyle.forTone("timid", Identity.WILD_FAMILY));
        assertEquals(List.of("wild_proud", "proud", "wild", "plain"),
                DialogueStyle.forTone("proud", Identity.WILD_FAMILY));
        assertEquals(List.of("wild_insolent", "insolent", "wild_cocky", "cocky", "wild_proud", "proud", "wild", "plain"),
                DialogueStyle.forTone("insolent", Identity.WILD_FAMILY));
        assertEquals(List.of("wild_careful", "careful", "wary", "wild_timid", "timid", "wild", "plain"),
                DialogueStyle.forTone("careful", Identity.WILD_FAMILY));
    }
}
