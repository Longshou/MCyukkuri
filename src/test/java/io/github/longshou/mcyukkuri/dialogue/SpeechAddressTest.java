package io.github.longshou.mcyukkuri.dialogue;

import io.github.longshou.mcyukkuri.dialogue.SpeechAddress.HumanRelation;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntUnaryOperator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SpeechAddressTest {
    private static NativeDialogue.Line line(String id, String event, String variant) {
        return new NativeDialogue.Line(id, "k." + id, "*", "*", List.of(event), 50, "", null, variant, null, null);
    }

    @Test void relationClassifiesOwnerByFearClosenessAndDread() {
        // Calm fond pet
        assertEquals(HumanRelation.OWNER_FOND, SpeechAddress.ownerRelation(60, 60, 0, 10));
        // Disciplined pet that dreads its owner (fear >= 25) without broken closeness stays OWNER_WARY, never HOSTILE
        assertEquals(HumanRelation.OWNER_WARY, SpeechAddress.ownerRelation(40, 50, 40, 0));
        assertEquals(HumanRelation.OWNER_WARY, SpeechAddress.ownerRelation(40, 50, 50, -5));
        // Sustained ill treatment (fear >= 25 AND closeness < -5) becomes OWNER_HOSTILE
        assertEquals(HumanRelation.OWNER_HOSTILE, SpeechAddress.ownerRelation(40, 50, 25, -6));
        assertEquals(HumanRelation.OWNER_HOSTILE, SpeechAddress.ownerRelation(80, 80, 60, -20));
        // Negative closeness alone without fear >= 25 is not OWNER_HOSTILE
        assertEquals(HumanRelation.OWNER_FOND, SpeechAddress.ownerRelation(50, 50, 10, -20));
        // Strong tie softens dread: fear 19 is wary for unbound pet, still fond for tightly bound pet
        assertTrue(OwnerFear.dread(19, OwnerFear.tie(20, 20)) >= OwnerFear.SHRINK_DREAD);
        assertTrue(OwnerFear.dread(19, OwnerFear.tie(80, 90)) < OwnerFear.SHRINK_DREAD);
        assertEquals(HumanRelation.OWNER_WARY, SpeechAddress.ownerRelation(20, 20, 19, 0));
        assertEquals(HumanRelation.OWNER_FOND, SpeechAddress.ownerRelation(80, 90, 19, 0));

        // Non-owner keeps existing thresholds (fear >= 25 OR closeness < -5 OR cruel NPC)
        assertEquals(HumanRelation.HOSTILE, SpeechAddress.relation(false, 25, 0, 0, false));
        assertEquals(HumanRelation.HOSTILE, SpeechAddress.relation(false, 0, -6, 0, false));
        assertEquals(HumanRelation.HOSTILE, SpeechAddress.relation(false, 0, 0, 0, true));
        assertEquals(HumanRelation.FRIEND, SpeechAddress.relation(false, 0, 10, 0, false));
        assertEquals(HumanRelation.STRANGER, SpeechAddress.relation(false, 0, 0, 0, false));
    }

    @Test void humanGreetingUsesOwnerAddressUnlessHostile() {
        assertEquals("addr_human_owner", SpeechAddress.human(HumanRelation.OWNER_FOND, true));
        assertEquals("addr_human_owner", SpeechAddress.human(HumanRelation.OWNER_WARY, true));
        assertEquals("addr_human_hostile_wary", SpeechAddress.human(HumanRelation.OWNER_HOSTILE, true));
        assertEquals("addr_human_hostile_wary", SpeechAddress.human(HumanRelation.HOSTILE, false));
        assertEquals("addr_human_hostile_rude", SpeechAddress.human(HumanRelation.HOSTILE, true));
        assertEquals("addr_human_kind", SpeechAddress.human(HumanRelation.FRIEND, true));
        assertEquals("addr_human_kind", SpeechAddress.human(HumanRelation.STRANGER, true));
    }

    @Test void towardRoutesListedEventsForOwnersAndPreservesPriorities() {
        Map<String, String> expected = Map.of(
                "afraid", "afraid_owner",
                "plea_spare", "plea_spare_owner",
                "tool_appease", "tool_appease_owner",
                "treated", "treated_owner",
                "wounded", "wounded_owner",
                "pet_report_owner", "pet_report_calm_owner",
                "pet_report_hurt", "pet_report_hurt_owner",
                "badge_show_kind", "badge_show_kind_owner"
        );
        for (var entry : expected.entrySet()) {
            String base = entry.getKey(), ownerEv = entry.getValue();
            for (var rel : List.of(HumanRelation.OWNER_FOND, HumanRelation.OWNER_WARY, HumanRelation.OWNER_HOSTILE)) {
                assertEquals(ownerEv, SpeechAddress.toward(base, rel), base + " under " + rel);
            }
            for (var rel : List.of(HumanRelation.FRIEND, HumanRelation.STRANGER, HumanRelation.HOSTILE)) {
                assertEquals(base, SpeechAddress.toward(base, rel), base + " under " + rel);
            }
            assertEquals(base, SpeechAddress.toward(base, null));
            assertTrue(SpeechAddress.isOwnerEvent(ownerEv));
            assertEquals(NativeDialogue.priority(base), NativeDialogue.priority(ownerEv),
                    "priority mismatch for " + base + " -> " + ownerEv);
        }
        assertEquals("hello", SpeechAddress.toward("hello", HumanRelation.OWNER_FOND));
        assertEquals("", SpeechAddress.toward("", HumanRelation.OWNER_FOND));
    }

    @Test void forRelationUnlocksHostileOnlyForOwnerHostile() {
        var base = List.of("pet_timid", "timid", "pet", "plain");
        assertEquals("hostile", DialogueStyle.forRelation(base, HumanRelation.OWNER_HOSTILE).getFirst());
        assertFalse(DialogueStyle.forRelation(base, HumanRelation.OWNER_WARY).contains("hostile"));
        assertEquals("wary", DialogueStyle.forRelation(base, HumanRelation.OWNER_WARY).getFirst());
        assertFalse(DialogueStyle.forRelation(base, HumanRelation.OWNER_FOND).contains("hostile"));
        assertEquals("fond", DialogueStyle.forRelation(base, HumanRelation.OWNER_FOND).getFirst());
        assertEquals(List.of("timid", "plain"), DialogueStyle.forRelation(base, HumanRelation.STRANGER));
        assertEquals(List.of("timid", "plain"), DialogueStyle.forRelation(base, null));
    }

    @Test void parentVariantsRequireKnownUnambiguousParent() {
        UUID mother = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID father = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID other = UUID.fromString("00000000-0000-0000-0000-000000000003");
        assertEquals("to_mother", SpeechAddress.listenerKinVariant(mother, mother, father, true, true));
        assertEquals("to_father", SpeechAddress.listenerKinVariant(father, mother, father, true, true));
        assertNull(SpeechAddress.listenerKinVariant(mother, mother, father, false, true));
        assertNull(SpeechAddress.listenerKinVariant(father, mother, father, true, false));
        assertNull(SpeechAddress.listenerKinVariant(other, mother, father, true, true));
        assertNull(SpeechAddress.listenerKinVariant(null, mother, father, true, true));

        assertEquals("to_mother", SpeechAddress.parentVariant(true, false));
        assertEquals("to_father", SpeechAddress.parentVariant(false, true));
        assertNull(SpeechAddress.parentVariant(true, true));
        assertNull(SpeechAddress.parentVariant(false, false));
    }

    @Test void ownerTermIsStableDistinctAndStrictlyGatedToOwnOwner() {
        UUID owner = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
        assertEquals(SpeechAddress.OwnerTerm.OWNER, SpeechAddress.ownerTerm(null, owner));
        assertEquals(SpeechAddress.OwnerTerm.OWNER, SpeechAddress.ownerTerm(owner, null));
        Set<SpeechAddress.OwnerTerm> seen = new java.util.HashSet<>();
        for (int i = 0; i < 64; i++) {
            UUID pet = new UUID(i * 31L + 7L, i * 17L + 3L);
            var term = SpeechAddress.ownerTerm(pet, owner);
            assertEquals(term, SpeechAddress.ownerTerm(pet, owner));
            seen.add(term);
        }
        assertEquals(Set.of(SpeechAddress.OwnerTerm.values()), seen);

        var base = List.of("pet_warm", "warm", "owner_sis", "pet", "plain");
        assertEquals(List.of("owner_bro", "fond", "pet_warm", "warm", "pet", "plain"),
                DialogueStyle.forRelation(base, HumanRelation.OWNER_FOND, SpeechAddress.OwnerTerm.BROTHER));
        assertEquals(List.of("owner_sis", "wary", "pet_warm", "warm", "pet", "plain"),
                DialogueStyle.forRelation(base, HumanRelation.OWNER_WARY, SpeechAddress.OwnerTerm.SISTER));
        assertEquals(List.of("owner_master", "fond", "pet_warm", "warm", "pet", "plain"),
                DialogueStyle.forRelation(base, HumanRelation.OWNER_FOND, SpeechAddress.OwnerTerm.MASTER));
        assertEquals(List.of("hostile", "pet_warm", "warm", "pet", "plain"),
                DialogueStyle.forRelation(base, HumanRelation.OWNER_HOSTILE, SpeechAddress.OwnerTerm.BROTHER));
        assertEquals(List.of("warm", "plain"),
                DialogueStyle.forRelation(base, HumanRelation.STRANGER, SpeechAddress.OwnerTerm.BROTHER));
        assertEquals(List.of("warm", "plain"),
                DialogueStyle.forRelation(base, null, SpeechAddress.OwnerTerm.SISTER));

        // Beat-specific calls (e.g. pet_praised "glad", owner_picked_up "melt"/"stiff") keep beat and term aligned.
        assertEquals(List.of("glad_owner_bro", "glad", "fond", "plain"),
                DialogueStyle.forRelation(List.of("glad", "plain"), HumanRelation.OWNER_FOND, SpeechAddress.OwnerTerm.BROTHER, true));
        assertEquals(List.of("owner_master", "fond", "plain"),
                DialogueStyle.forRelation(List.of("plain"), HumanRelation.OWNER_FOND, SpeechAddress.OwnerTerm.MASTER, true));
        assertEquals(List.of("glad", "plain"),
                DialogueStyle.forRelation(List.of("glad", "plain"), HumanRelation.STRANGER, SpeechAddress.OwnerTerm.BROTHER, true));
        assertEquals(List.of("hostile", "melt", "plain"),
                DialogueStyle.forRelation(List.of("melt", "plain"), HumanRelation.OWNER_HOSTILE, SpeechAddress.OwnerTerm.BROTHER, true));

        IntUnaryOperator rng = bound -> 0;
        var plain = line("own_plain", "addr_human_owner", null);
        var bro = line("own_bro", "addr_human_owner", "owner_bro");
        var sis = line("own_sis", "addr_human_owner", "owner_sis");
        var master = line("own_master", "addr_human_owner", "owner_master");
        var pool = List.of(plain, bro, sis, master);

        var broOrder = DialogueStyle.forRelation(List.of("pet", "plain"), HumanRelation.OWNER_FOND, SpeechAddress.OwnerTerm.BROTHER);
        assertEquals("own_bro", NativeDialogue.selectLine(pool, broOrder, List.of(), Set.of(), rng).id());
        // When own_bro is recent, fall back to plain 饲主 — never mix in owner_sis or owner_master.
        assertEquals("own_plain", NativeDialogue.selectLine(pool, broOrder, List.of("k.own_bro"), Set.of(), rng).id());
        var reused = NativeDialogue.selectLine(pool, broOrder, List.of("k.own_bro", "k.own_plain"), Set.of(), rng);
        assertTrue(reused.id().equals("own_bro") || reused.id().equals("own_plain"));

        var strangerOrder = DialogueStyle.forRelation(List.of("pet", "plain"), HumanRelation.STRANGER, SpeechAddress.OwnerTerm.BROTHER);
        assertEquals("own_plain", NativeDialogue.selectLine(pool, strangerOrder, List.of(), Set.of(), rng).id());
        assertNull(NativeDialogue.selectLine(List.of(bro, sis, master), strangerOrder, List.of(), Set.of(), rng));
    }

    @Test void fallbackUsesSharedOnlyWhenOwnerEmptyAndNoHarshAddress() {
        var ownerLine = line("ao", "afraid_owner", null);
        var safeShared = line("safe", "afraid", null);
        var harshShared = line("harsh", "afraid", "timid");

        // Owner event present -> never falls back
        var routed = NativeDialogue.resolveFallback("afraid_owner", List.of(ownerLine),
                "afraid", List.of(safeShared, harshShared), l -> l.id().equals("harsh"));
        assertEquals("afraid_owner", routed.event());
        assertEquals(List.of(ownerLine), routed.choices());

        // Owner event empty -> falls back to shared, stripping harsh-address lines
        var fallback = NativeDialogue.resolveFallback("afraid_owner", List.of(),
                "afraid", List.of(safeShared, harshShared), l -> l.id().equals("harsh"));
        assertEquals("afraid", fallback.event());
        assertEquals(List.of(safeShared), fallback.choices());

        // All shared lines harsh -> empty (silent rather than calling owner 家伙/人类)
        var empty = NativeDialogue.resolveFallback("afraid_owner", List.of(),
                "afraid", List.of(harshShared), l -> true);
        assertTrue(empty.choices().isEmpty());

        // Species with 1 own safe line merges shared lines of the same variant; fallback still strips harsh shared lines.
        var ownSafe = new NativeDialogue.Line("own_safe", "k.own_safe", "reimu", "adult", List.of("afraid"), 50, "", null, null, null, null);
        var shSafe = line("sh_safe", "afraid", "plain");
        var shHarsh = line("sh_harsh", "afraid", "plain");
        var mergedShared = NativeDialogue.resolveChoices(Map.of(
                "reimu/adult/afraid", List.of(ownSafe),
                "*/*/afraid", List.of(shSafe, shHarsh)), "reimu", "adult", null, "afraid");
        assertEquals(List.of("own_safe", "sh_safe", "sh_harsh"),
                mergedShared.stream().map(NativeDialogue.Line::id).toList());
        var safeMerged = NativeDialogue.resolveFallback("afraid_owner", List.of(),
                "afraid", mergedShared, l -> l.id().equals("sh_harsh"));
        assertEquals("afraid", safeMerged.event());
        assertEquals(List.of("own_safe", "sh_safe"),
                safeMerged.choices().stream().map(NativeDialogue.Line::id).toList());
    }

    @Test void selectLineDoesNotFallThroughToArbitraryVariantForAddressEvents() {
        IntUnaryOperator rng = bound -> 0;
        var plain = line("ao_plain", "afraid_owner", null);
        var wary = line("ao_wary", "afraid_owner", "wary");
        var hostile = line("ao_hostile", "afraid_owner", "hostile");
        var ownerPool = List.of(plain, wary, hostile);

        var waryOrder = DialogueStyle.forRelation(List.of("pet_timid", "timid", "pet", "plain"), HumanRelation.OWNER_WARY);
        var fondOrder = DialogueStyle.forRelation(List.of("pet_warm", "warm", "pet", "plain"), HumanRelation.OWNER_FOND);
        var hostileOrder = DialogueStyle.forRelation(List.of("pet_timid", "timid", "pet", "plain"), HumanRelation.OWNER_HOSTILE);

        // Wary pet prefers wary, falls back to plain when wary is recent, and never picks hostile even when both are recent
        assertEquals("ao_wary", NativeDialogue.selectLine(ownerPool, waryOrder, List.of(), Set.of(), rng).id());
        assertEquals("ao_plain", NativeDialogue.selectLine(ownerPool, waryOrder, List.of("k.ao_wary"), Set.of(), rng).id());
        var reused = NativeDialogue.selectLine(ownerPool, waryOrder, List.of("k.ao_wary", "k.ao_plain"), Set.of(), rng);
        assertNotNull(reused);
        assertNotEquals("ao_hostile", reused.id());

        // Fond pet never falls through to wary or hostile even when plain is recent
        assertEquals("ao_plain", NativeDialogue.selectLine(ownerPool, fondOrder, List.of(), Set.of(), rng).id());
        assertEquals("ao_plain", NativeDialogue.selectLine(ownerPool, fondOrder, List.of("k.ao_plain"), Set.of(), rng).id());

        // Hostile pet unlocks hostile
        assertEquals("ao_hostile", NativeDialogue.selectLine(ownerPool, hostileOrder, List.of(), Set.of(), rng).id());

        // Owner event with only a hostile line returns null for non-hostile owner
        assertNull(NativeDialogue.selectLine(List.of(hostile), waryOrder, List.of(), Set.of(), rng));
        assertNull(NativeDialogue.selectLine(List.of(hostile), fondOrder, List.of(), Set.of(), rng));

        // Shared event with wild variant (kin_lift_tense): a pet never falls through to wild even when pet lines are recent
        var petTimid = line("k_pet", "kin_lift_tense", "pet_timid");
        var kPlain = line("k_plain", "kin_lift_tense", "plain");
        var kWild = line("k_wild", "kin_lift_tense", "wild");
        var kinPool = List.of(petTimid, kPlain, kWild);
        var petOrder = List.of("pet_timid", "timid", "pet", "plain");
        var chosen = NativeDialogue.selectLine(kinPool, petOrder, List.of("k.k_pet", "k.k_plain"), Set.of(), rng);
        assertNotNull(chosen);
        assertNotEquals("k_wild", chosen.id());
        // Wild speaker can still pick wild
        assertEquals("k_wild", NativeDialogue.selectLine(kinPool, List.of("wild", "plain"), List.of(), Set.of(), rng).id());
    }

    @Test void realCatalogResolvesEveryOwnerEventWithoutHarshLeak() {
        var timidPet = DialogueStyle.preferences(new Temperament(40, 50, 10, 50, 50), Identity.PET, true, false, false, 60f, "reimu");
        var waryOrder = DialogueStyle.forRelation(timidPet, HumanRelation.OWNER_WARY);
        var fondOrder = DialogueStyle.forRelation(timidPet, HumanRelation.OWNER_FOND);
        IntUnaryOperator rng = bound -> 0;

        for (String base : List.of("afraid", "plea_spare", "tool_appease", "treated", "wounded",
                "pet_report_owner", "pet_report_hurt", "badge_show_kind")) {
            for (String species : List.of("reimu", "chen", "marisa", "myon")) {
                String quirk = "myon".equals(species) ? "miyo" : null;
                for (var rel : List.of(HumanRelation.OWNER_FOND, HumanRelation.OWNER_WARY)) {
                    var resolved = NativeDialogue.resolve(species, "adult", quirk, base, rel);
                    assertEquals(SpeechAddress.ownerEvent(base), resolved.event());
                    assertFalse(resolved.choices().isEmpty(), resolved.event() + " must have lines");
                    var order = rel == HumanRelation.OWNER_WARY ? waryOrder : fondOrder;
                    var picked = NativeDialogue.selectLine(resolved.choices(), order, List.of(), Set.of(), rng);
                    assertNotNull(picked, resolved.event() + " under " + rel);
                    String shown = NativeDialogue.shown(picked.key(), species, false, false, null, false);
                    assertFalse(SpeechAddress.hasHarshAddress(shown),
                            "Non-hostile owner line leaked harsh address: " + resolved.event() + " -> " + shown);
                }
            }
        }
    }
}
