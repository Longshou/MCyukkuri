package io.github.longshou.mcyukkuri.body;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HungerLookTest {
    @Test void aBodyGoesDownStepByStepAndNeverSkipsOne() {
        for (float own : new float[]{0, .5f, 1}) {
            int step = 0, seen = 0;
            for (float nutrition = 60; nutrition >= 0; nutrition -= .5f) {
                int next = HungerLook.next(step, nutrition, own);
                assertTrue(next == step || next == step + 1);
                step = next;
                seen = Math.max(seen, step);
            }
            assertEquals(HungerLook.STEPS, seen);
            assertEquals(HungerLook.STEPS, HungerLook.of(0, own));
            assertEquals(0, HungerLook.of(60, own));
        }
    }

    @Test void nothingFlickersAtABorder() {
        for (float own : new float[]{0, .3f, 1})
            for (float border = 1; border < 45; border++) {
                int step = HungerLook.of(border, own), changes = 0;
                for (int beat = 0; beat < 40; beat++) {
                    int next = HungerLook.next(step, border + (beat % 2 == 0 ? -2 : 2), own);
                    if (next != step) changes++;
                    step = next;
                }
                assertTrue(changes <= 1, "nutrition about " + border + " changed the skin " + changes + " times");
            }
    }

    @Test void aMealFillsTheCheeksOutAgain() {
        int step = HungerLook.STEPS;
        for (int left = HungerLook.STEPS - 1; left >= 0; left--) assertEquals(left, step = HungerLook.next(step, 60, .5f));
    }

    @Test void theSignsCarryTheStepBesideTheOthers() {
        for (int step = 0; step <= HungerLook.STEPS; step++) {
            int packed = BodySigns.pack(15, true, true, true) | BodySigns.FACE_MARKS | step << BodySigns.HUNGER_SHIFT;
            assertEquals(step, BodySigns.hunger(packed));
            assertEquals(15, packed & BodySigns.MOLD_MASK);
        }
    }

    @Test void theBodyOnlyGetsNarrower() {
        for (int step = 1; step <= HungerLook.STEPS; step++) assertTrue(HungerLook.width(step) < HungerLook.width(step - 1));
        assertEquals(0xF5F6FA, HungerLook.tinted(0xFFFFFF, 0xF5F6FA));
    }
}
