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
            for (String gone : List.of("shake_home", "collect_nearest", "favor", "punch", "slap", "strike", "confiscate"))
                assertFalse(keys(mode).contains(gone), mode + " still offers " + gone);
        for (var mode : List.of(CareWheel.Mode.PET, CareWheel.Mode.FREE)) assertTrue(keys(mode).contains("take_accessory"), mode.name());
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

    @Test void theOwnPetWheelIsSixCategoriesAndKeepsItsPraise() {
        var groups = CareWheel.groups(CareWheel.Mode.PET).stream().map(CareWheel.Group::key).toList();
        assertEquals(List.of("warm", "talk", "command", "wear", "discipline", "play"), groups);
        assertTrue(CareWheel.groups(CareWheel.Mode.PET).get(0).actions().containsAll(List.of("rub", "praise", "lift")));
    }

    @Test void situationalWheelsOnlyOfferWhatTheirRoleOffers() {
        var penance = keys(CareWheel.Mode.PENANCE);
        assertTrue(penance.remove(CareWheel.FULL_WHEEL));
        assertTrue(keys(CareWheel.Mode.PET).containsAll(penance));
        for (var bound : List.of(CareWheel.Mode.BOUND, CareWheel.Mode.PINNED)) assertTrue(CareWheel.offers(bound, "release"), bound.name());
        assertEquals(Set.of("rub", WheelService.PROFILE), keys(CareWheel.Mode.OTHER));
        assertFalse(CareWheel.offers(CareWheel.Mode.PET, "adopt"));
        for (var mode : CareWheel.Mode.values()) assertEquals(mode == CareWheel.Mode.PET, mode.categories, mode.name());
    }

    @Test void onlyThePetsOwnStateLeavesAButtonClickable() {
        for (String own : List.of("fear", "panic", "occupied", "leisure", "throttle", "unheard")) assertTrue(CareWheel.petState(own), own);
        for (String world : List.of("reach", "sight", "water", "hat", "carried", "stiff", "space", "command", "busy", "adopt", "custody"))
            assertFalse(CareWheel.petState(world), world);
    }

    @Test void theVoiceWheelsOfferOnlyWhatCanBeSaidAloud() {
        var spoken = List.of("cmd_come", "cmd_follow", "cmd_stay", "cmd_nest", "cold", "question", WheelService.PROFILE);
        assertTrue(spoken.containsAll(keys(CareWheel.Mode.DISTANT)), "a hand-only action is on the distant wheel: " + keys(CareWheel.Mode.DISTANT));
        assertEquals(Set.of(WheelService.HAIL, "cmd_come", "cmd_follow", "cmd_stay", "cmd_nest"), keys(CareWheel.Mode.YARD));
        assertEquals(6, CareWheel.groups(CareWheel.Mode.DISTANT).size() - 1, "six sectors: come, follow, nest, scold, stay, question, then the read-only profile");
        var distant = keys(CareWheel.Mode.DISTANT);
        assertTrue(distant.remove(WheelService.PROFILE));
        assertTrue(keys(CareWheel.Mode.PET).containsAll(distant), "every distant action is also in the own pet's near wheel");
        assertTrue(CareWheel.groups(CareWheel.Mode.ROLLCALL).isEmpty(), "the roll call is made by the server, one sector per pet");
        for (var mode : List.of(CareWheel.Mode.DISTANT, CareWheel.Mode.YARD, CareWheel.Mode.ROLLCALL)) assertFalse(mode.categories, mode.name());
        for (var mode : List.of(CareWheel.Mode.FREE, CareWheel.Mode.OTHER))
            for (String key : keys(mode)) assertFalse(key.startsWith("cmd_"), mode + " offers a command to a pet that is not the player's");
    }

    @Test void aPenanceWheelCanSendThePetToItsNestAndTheYardLabelsSayAll() {
        assertTrue(CareWheel.offers(CareWheel.Mode.PENANCE, "cmd_nest"));
        assertEquals("cmd_nest.penance", CareWheel.labelKey(CareWheel.Mode.PENANCE, "cmd_nest"));
        assertEquals("cmd_come.all", CareWheel.labelKey(CareWheel.Mode.YARD, "cmd_come"));
        assertEquals(WheelService.HAIL, CareWheel.labelKey(CareWheel.Mode.YARD, WheelService.HAIL));
        assertEquals("cmd_come", CareWheel.labelKey(CareWheel.Mode.DISTANT, "cmd_come"));
    }

    @Test void aBoundPetGetsFourSectorsWithTheReleaseOnTop() {
        var bound = CareWheel.groups(CareWheel.Mode.BOUND).stream().map(CareWheel.Group::key).toList();
        assertEquals(List.of("release", "cold", "flick", "take_accessory"), bound);
        assertEquals(bound, CareWheel.groups(CareWheel.Mode.PINNED).stream().map(CareWheel.Group::key).toList(), "a pinned body gets the same four with pull-out-pin on top");
        assertEquals("release.pin", CareWheel.labelKey(CareWheel.Mode.PINNED, "release"));
        assertEquals("release", CareWheel.labelKey(CareWheel.Mode.BOUND, "release"));
    }

    @Test void whatTheMouseDoesToAHeldBodyIsNotOnItsWheel() {
        var carried = keys(CareWheel.Mode.CARRIED);
        for (String mouse : List.of("release", "rub", "grip", "lift")) assertFalse(carried.contains(mouse), mouse);
        assertTrue(carried.containsAll(List.of("praise", "cold", "flick", "take_accessory", "unwrap")));
    }

    @Test void penanceAndDenialEndWithTheWayBackToTheFullWheel() {
        for (var mode : List.of(CareWheel.Mode.PENANCE, CareWheel.Mode.SUSPECTED)) {
            var groups = CareWheel.groups(mode);
            assertEquals(CareWheel.FULL_WHEEL, groups.get(groups.size() - 1).key(), mode.name());
            assertEquals(mode == CareWheel.Mode.PENANCE ? 6 : 5, groups.size(), mode.name());
        }
        var serving = CareWheel.groups(CareWheel.Mode.SERVING);
        assertEquals("allow_eat", serving.get(0).key(), "allow_eat sits at sector 0 (easiest place)");
        assertEquals(CareWheel.FULL_WHEEL, serving.get(serving.size() - 1).key(), "SERVING ends with FULL_WHEEL");
        assertTrue(keys(CareWheel.Mode.PET).contains("allow_eat"), "allow_eat is also in the own pet's full wheel while waiting");
        for (var mode : List.of(CareWheel.Mode.PET, CareWheel.Mode.CARRIED, CareWheel.Mode.DISTANT))
            assertFalse(CareWheel.offers(mode, CareWheel.FULL_WHEEL), mode + " has no situation to leave");
    }

    @Test void aRollCallSnapshotMakesOneSectorPerPetAndKeepsItsBearing() {
        var snapshot = new WheelSnapshot(CareWheel.Mode.ROLLCALL, List.of(new WheelSnapshot.Entry("pet:7", "", "↑"), new WheelSnapshot.Entry("pet:9", "", "↙")));
        assertEquals(2, snapshot.views().size());
        assertEquals("↙", snapshot.views().get(1).entries().get(0).label());
        assertTrue(snapshot.views().get(0).entries().get(0).enabled());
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

    @Test void theQuestionsLiveInTheTalkCategoryAndTheDenialWheelIsOneRingOfFourAndTheWayBack() {
        var talk = CareWheel.groups(CareWheel.Mode.PET).stream().filter(group -> group.key().equals("talk")).findFirst().orElseThrow();
        assertEquals(List.of("ask", "ask_good", "question", "decline_event"), talk.actions());
        assertEquals(List.of("question", "cold", "flick", "rub", CareWheel.FULL_WHEEL), CareWheel.groups(CareWheel.Mode.SUSPECTED).stream().map(CareWheel.Group::key).toList());
        assertFalse(CareWheel.Mode.SUSPECTED.categories);
        assertEquals("rub.letgo", CareWheel.labelKey(CareWheel.Mode.SUSPECTED, "rub"));
        assertEquals("question.press", CareWheel.labelKey(CareWheel.Mode.SUSPECTED, "question"));
        assertEquals("question", CareWheel.labelKey(CareWheel.Mode.PET, "question"));
        for (var other : List.of(CareWheel.Mode.FREE, CareWheel.Mode.OTHER))
            for (String key : List.of("ask_good", "question")) assertFalse(CareWheel.offers(other, key), other + " must not be questioned from the wheel");
    }

    @Test void aCategoryWithNothingLeftKeepsItsPlaceAndASingleRingDropsIt() {
        var snapshot = WheelSnapshot.build(CareWheel.Mode.PET, key -> !CareWheel.groups(CareWheel.Mode.PET).get(3).actions().contains(key), key -> null);
        var groups = snapshot.views().stream().map(WheelSnapshot.View::key).toList();
        assertEquals(List.of("warm", "talk", "command", "wear", "discipline", "play"), groups);
        assertTrue(snapshot.views().get(3).entries().isEmpty());
        var none = WheelSnapshot.build(CareWheel.Mode.FREE, key -> false, key -> null);
        assertTrue(none.views().isEmpty());
    }

    @Test void aRefusalByTheWorldIsStillShownInItsCategory() {
        var snapshot = WheelSnapshot.build(CareWheel.Mode.PET, key -> true, key -> key.equals("flick") ? "reach" : null);
        var discipline = snapshot.views().stream().filter(view -> view.key().equals("discipline")).findFirst().orElseThrow();
        var flick = discipline.entries().stream().filter(entry -> entry.key().equals("flick")).findFirst().orElseThrow();
        assertEquals("reach", flick.reason());
        assertEquals(4, discipline.entries().size());
    }

    @Test void aYardWheelWithoutPetsOffersOnlyHail() {
        var noPetsYard = WheelSnapshot.build(CareWheel.Mode.YARD, key -> key.equals(WheelService.HAIL), key -> null);
        assertEquals(List.of(WheelService.HAIL), noPetsYard.entries().stream().map(WheelSnapshot.Entry::key).toList());
        assertEquals("allow_eat", CareWheel.labelKey(CareWheel.Mode.SERVING, "allow_eat"));
    }
}
