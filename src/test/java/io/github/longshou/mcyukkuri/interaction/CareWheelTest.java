package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class CareWheelTest {
    private static Set<String> keys(CareWheel.Mode mode) {
        var all = new HashSet<String>();
        for (var group : CareWheel.groups(mode)) all.addAll(group.actions());
        return all;
    }

    @Test void deletedAndMergedVerbsAreNowhereInAnyWheel() {
        for (var mode : CareWheel.Mode.values())
            for (String gone : List.of("shake_home", "collect_nearest", "favor", "punch", "slap", "confiscate"))
                assertFalse(keys(mode).contains(gone), mode + " still offers " + gone);
        // the merged verbs: one heavy blow, one accessory removal, wherever the old pair was offered
        for (var mode : List.of(CareWheel.Mode.PET, CareWheel.Mode.FREE)) {
            assertTrue(keys(mode).contains("strike"), mode.name());
            assertTrue(keys(mode).contains("take_accessory"), mode.name());
        }
    }

    @Test void everyWheelListsEachActionOnceAndKeepsCategoriesReadable() {
        for (var mode : CareWheel.Mode.values()) {
            var seen = new HashSet<String>();
            for (var group : CareWheel.groups(mode)) {
                assertFalse(group.actions().isEmpty(), mode + "/" + group.key());
                assertTrue(group.actions().size() <= 7, mode + "/" + group.key() + " is too crowded for the outer ring");
                for (String key : group.actions()) assertTrue(seen.add(key), mode + " lists " + key + " twice");
            }
        }
    }

    @Test void theOwnPetWheelIsFiveCategoriesAndKeepsItsPraiseAndStrike() {
        var groups = CareWheel.groups(CareWheel.Mode.PET).stream().map(CareWheel.Group::key).toList();
        assertEquals(List.of("warm", "talk", "discipline", "play", "care"), groups);
        assertTrue(CareWheel.groups(CareWheel.Mode.PET).get(0).actions().containsAll(List.of("rub", "praise", "lift")));
    }

    @Test void situationalWheelsOnlyOfferWhatTheirRoleOffers() {
        assertTrue(keys(CareWheel.Mode.PET).containsAll(keys(CareWheel.Mode.PENANCE)));
        for (var role : List.of(CareWheel.Mode.PET, CareWheel.Mode.FREE, CareWheel.Mode.OTHER))
            assertTrue(CareWheel.offers(role, "release"), role + " cannot release a restrained body");
        assertEquals(Set.of("rub", "release"), keys(CareWheel.Mode.OTHER));
        assertFalse(CareWheel.offers(CareWheel.Mode.OTHER, "strike"), "another owner's pet is never struck from the wheel");
        assertFalse(CareWheel.offers(CareWheel.Mode.FREE, "abandon"));
        assertFalse(CareWheel.offers(CareWheel.Mode.PET, "adopt"));
        assertTrue(CareWheel.Mode.PET.categories && CareWheel.Mode.FREE.categories && CareWheel.Mode.OTHER.categories);
        assertFalse(CareWheel.Mode.PENANCE.categories || CareWheel.Mode.BOUND.categories);
    }

    @Test void onlyThePetsOwnStateLeavesAButtonClickable() {
        for (String own : List.of("fear", "occupied", "leisure", "throttle")) assertTrue(CareWheel.petState(own), own);
        for (String world : List.of("reach", "sight", "water", "hat", "carried", "stiff", "space", "command", "busy", "adopt", "custody"))
            assertFalse(CareWheel.petState(world), world);
    }

    @Test void labelsReadDifferentlyOnlyWhereTheMeaningDoes() {
        assertEquals("rub.forgive", CareWheel.labelKey(CareWheel.Mode.PENANCE, "rub"));
        assertEquals("rub", CareWheel.labelKey(CareWheel.Mode.PET, "rub"));
        assertEquals("cold.free", CareWheel.labelKey(CareWheel.Mode.FREE, "cold"));
        assertEquals("cold", CareWheel.labelKey(CareWheel.Mode.PET, "cold"));
    }

    @Test void snapshotHidesWhatDoesNotApplyGreysWhatTheWorldForbidsAndNeverGreysThePetsState() {
        var snapshot = WheelSnapshot.build(CareWheel.Mode.PET,
                key -> !key.equals("unwrap") && !key.equals("remove_badge"),
                key -> switch (key) {
                    case "lift" -> "water";      // the world: greyed with its reason
                    case "rub" -> "fear";        // the pet's own state: clickable
                    case "cold" -> "occupied";
                    case "sing" -> "leisure";
                    case "flick" -> "throttle";
                    default -> null;
                });
        var byKey = new java.util.HashMap<String, WheelSnapshot.Entry>();
        snapshot.entries().forEach(entry -> byKey.put(entry.key(), entry));
        assertFalse(byKey.containsKey("unwrap"));
        assertFalse(byKey.containsKey("remove_badge"));
        assertEquals("water", byKey.get("lift").reason());
        assertFalse(byKey.get("lift").enabled());
        for (String own : List.of("rub", "cold", "sing", "flick")) assertTrue(byKey.get(own).enabled(), own);
        assertTrue(byKey.get("praise").enabled());
    }

    @Test void theQuestionsLiveInTheTalkCategoryAndTheDenialWheelIsOneRingOfFour() {
        var talk = CareWheel.groups(CareWheel.Mode.PET).stream().filter(group -> group.key().equals("talk")).findFirst().orElseThrow();
        assertEquals(List.of("ask", "ask_good", "question", "decline_event"), talk.actions());
        assertEquals(List.of("question", "cold", "flick", "rub"), CareWheel.groups(CareWheel.Mode.SUSPECTED).stream().map(CareWheel.Group::key).toList());
        assertFalse(CareWheel.Mode.SUSPECTED.categories);
        assertEquals("rub.letgo", CareWheel.labelKey(CareWheel.Mode.SUSPECTED, "rub"));
        assertEquals("question.press", CareWheel.labelKey(CareWheel.Mode.SUSPECTED, "question"));
        assertEquals("question", CareWheel.labelKey(CareWheel.Mode.PET, "question"));
        for (var other : List.of(CareWheel.Mode.FREE, CareWheel.Mode.OTHER))
            for (String key : List.of("ask_good", "question")) assertFalse(CareWheel.offers(other, key), other + " must not be questioned from the wheel");
    }

    @Test void aCategoryWithNothingLeftIsDropped() {
        var snapshot = WheelSnapshot.build(CareWheel.Mode.FREE, key -> !key.equals("adopt"), key -> null);
        var groups = snapshot.views().stream().map(WheelSnapshot.View::key).toList();
        assertEquals(List.of("gentle", "rough", "ornament"), groups);
        var none = WheelSnapshot.build(CareWheel.Mode.FREE, key -> false, key -> null);
        assertTrue(none.views().isEmpty());
    }

    @Test void aRefusalByTheWorldIsStillShownInItsCategory() {
        var snapshot = WheelSnapshot.build(CareWheel.Mode.PET, key -> true, key -> key.equals("strike") ? "reach" : null);
        var discipline = snapshot.views().stream().filter(view -> view.key().equals("discipline")).findFirst().orElseThrow();
        var strike = discipline.entries().stream().filter(entry -> entry.key().equals("strike")).findFirst().orElseThrow();
        assertEquals("reach", strike.reason());
        assertEquals(7, discipline.entries().size());
    }
}
