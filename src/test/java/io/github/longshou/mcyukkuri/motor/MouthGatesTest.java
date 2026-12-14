package io.github.longshou.mcyukkuri.motor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MouthGatesTest {
    @Test
    void speechMufflesForStuffedCheeksAndAnyGrippedItem() {
        assertFalse(MouthGates.mufflesSpeech(false, false));
        assertTrue(MouthGates.mufflesSpeech(true, false), "stuffed cheeks");
        assertTrue(MouthGates.mufflesSpeech(false, true), "lips gripping an item");
        assertTrue(MouthGates.mufflesSpeech(true, true));
    }

    @Test
    void drinkGateRefusesFullMouthAndAllowsEmptyMouth() {
        assertTrue(MouthGates.needsDrink(true, true));
        assertFalse(MouthGates.needsDrink(true, false));
        assertFalse(MouthGates.needsDrink(false, true));
        assertFalse(MouthGates.needsDrink(false, false));

        assertTrue(MouthGates.allowsDrink(true));
        assertFalse(MouthGates.allowsDrink(false));
    }

    @Test
    void mealPlanningAllowsEmptyDroppableWorkAndUrgentFieldCargoOnly() {
        assertTrue(MouthGates.cargoAllowsMeal(null, 100f));
        assertTrue(MouthGates.cargoAllowsMeal(null, 0f));

        Set<Purpose> droppableWork = Set.of(Purpose.CARE, Purpose.DUTY, Purpose.SWADDLE);
        for (Purpose purpose : droppableWork) {
            assertTrue(MouthGates.cargoAllowsMeal(purpose, 100f), purpose.name() + " at full nutrition");
            assertTrue(MouthGates.cargoAllowsMeal(purpose, 0f), purpose.name() + " at zero nutrition");
        }

        for (Purpose purpose : Set.of(Purpose.HABITAT, Purpose.FORAGE, Purpose.STASH)) {
            assertTrue(MouthGates.cargoAllowsMeal(purpose, HungerDrive.URGENT - 0.01f),
                    purpose.name() + " yields below urgent line");
            assertFalse(MouthGates.cargoAllowsMeal(purpose, HungerDrive.URGENT),
                    purpose.name() + " does not yield at urgent line");
            assertFalse(MouthGates.cargoAllowsMeal(purpose, 60f),
                    purpose.name() + " does not yield when fed");
        }

        for (Purpose purpose : Purpose.values()) {
            if (droppableWork.contains(purpose) || purpose.isFieldCargo() || purpose == Purpose.STASH) continue;
            assertFalse(MouthGates.cargoAllowsMeal(purpose, 0f),
                    purpose.name() + " must refuse meal even at zero nutrition");
            assertFalse(MouthGates.cargoAllowsMeal(purpose, 50f),
                    purpose.name() + " must refuse meal");
        }
    }

    @Test
    void dailyLifeRefusesFullMouthAndAllowsEmptyMouth() {
        assertTrue(MouthGates.allowsDailyLife(true));
        assertFalse(MouthGates.allowsDailyLife(false));
    }

    @Test
    void woundComfortGatesOnlyTheLickerMouth() {
        assertTrue(MouthGates.allowsLick(true), "empty-mouth licker allowed");
        assertFalse(MouthGates.allowsLick(false), "full-mouth licker refused");
    }

    @Test
    void firstToiletParentRefusesFullMouthAndAllowsEmptyMouth() {
        assertTrue(MouthGates.allowsFirstToiletParent(true));
        assertFalse(MouthGates.allowsFirstToiletParent(false));
    }

    @Test
    void keepsakeComfortRefusesFullMouthAndAllowsEmptyMouth() {
        assertTrue(MouthGates.allowsKeepsakeComfort(true));
        assertFalse(MouthGates.allowsKeepsakeComfort(false));
    }

    @Test
    void wheelMouthOccupiedDetectsKitInMouthAndEveryOralPayload() {
        assertFalse(MouthGates.wheelMouthOccupied(null, false, false, false, false, false));
        assertTrue(MouthGates.wheelMouthOccupied(null, true, false, false, false, false), "kit in mouth");
        for (Purpose purpose : Purpose.values()) {
            assertTrue(MouthGates.wheelMouthOccupied(purpose, false, false, false, false, false), purpose.name());
        }
        assertTrue(MouthGates.wheelMouthOccupied(null, false, true, false, false, false), "mouth item");
        assertTrue(MouthGates.wheelMouthOccupied(null, false, false, true, false, false), "mouth body food");
        assertTrue(MouthGates.wheelMouthOccupied(null, false, false, false, true, false), "carried item");
        assertTrue(MouthGates.wheelMouthOccupied(null, false, false, false, false, true), "mouth-carrying young");
    }

    @Test
    void capacityByBodyAndOnePortionIsCarriedNotStashedFull() {
        assertEquals(4, MouthGates.capacity(false, false, 0), "ordinary adult");
        assertEquals(6, MouthGates.capacity(false, false, 2), "cheek pouches add two per extra slot");
        assertEquals(1, MouthGates.capacity(false, true, 2), "frail body holds one whatever its cheeks");
        assertEquals(1, MouthGates.capacity(true, false, 0), "house body holds one");
        assertFalse(MouthGates.stashedFull(0));
        assertFalse(MouthGates.stashedFull(1), "one portion rides between the lips at full size");
        assertTrue(MouthGates.stashedFull(2));
        assertTrue(MouthGates.stashedFull(6));
    }

    @Test
    void stashIsFoodThatYieldsToAnUrgentMealButNotToAFedOne() {
        assertTrue(Purpose.STASH.yieldsToMeal(HungerDrive.URGENT - 0.01f));
        assertFalse(Purpose.STASH.yieldsToMeal(HungerDrive.URGENT));
        assertFalse(Purpose.STASH.isFieldCargo(), "a stash keeps the lip/cheek rendering, not the braid cargo path");
        assertEquals(Purpose.STASH, Purpose.valueOf(Purpose.STASH.name()), "saved by name under YukkuriMouth");
    }

    @Test
    void fullMouthSilencesChatterAndMufflesTheRest() {
        assertEquals("", io.github.longshou.mcyukkuri.dialogue.ReactionSpeech.mouthMuffled(0));
        assertEquals("mouth_muffle", io.github.longshou.mcyukkuri.dialogue.ReactionSpeech.mouthMuffled(1));
        assertEquals("mouth_muffle", io.github.longshou.mcyukkuri.dialogue.ReactionSpeech.mouthMuffled(3));
    }

    @Test
    void ashoreHeadFeedRefusesFullMouthAndAllowsEmptyMouth() {
        assertTrue(MouthGates.allowsAshoreHeadFeed(true));
        assertFalse(MouthGates.allowsAshoreHeadFeed(false));
    }
}
