package io.github.longshou.mcyukkuri.motor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MouthGatesTest {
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

        for (Purpose purpose : Set.of(Purpose.HABITAT, Purpose.FORAGE)) {
            assertTrue(MouthGates.cargoAllowsMeal(purpose, HungerDrive.URGENT - 0.01f),
                    purpose.name() + " yields below urgent line");
            assertFalse(MouthGates.cargoAllowsMeal(purpose, HungerDrive.URGENT),
                    purpose.name() + " does not yield at urgent line");
            assertFalse(MouthGates.cargoAllowsMeal(purpose, 60f),
                    purpose.name() + " does not yield when fed");
        }

        for (Purpose purpose : Purpose.values()) {
            if (droppableWork.contains(purpose) || purpose.isFieldCargo()) continue;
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
    void woundComfortRefusesFullMouthLickerButStillAllowsLickingFullMouthVictim() {
        assertNull(MouthGates.woundComfortReason(true, false), "empty-mouth licker allowed");
        assertEquals("licker_mouth_busy", MouthGates.woundComfortReason(false, false), "full-mouth licker refused");
        assertNull(MouthGates.woundComfortReason(false, true), "wounded one with full mouth may still be licked");
        assertNull(MouthGates.woundComfortReason(true, true), "wounded one with empty mouth may be licked");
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
    void ashoreHeadFeedRefusesFullMouthAndAllowsEmptyMouth() {
        assertTrue(MouthGates.allowsAshoreHeadFeed(true));
        assertFalse(MouthGates.allowsAshoreHeadFeed(false));
    }
}
