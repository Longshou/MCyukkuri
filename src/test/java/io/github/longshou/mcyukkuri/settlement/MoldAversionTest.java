package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MoldAversionTest {
    @Test
    void lightSpotsDoNotDriveResidentsOut() {
        assertTrue(MoldAversion.score(1, 2.0 / 6.0, 50, 50, 50, 0, false, false) <= 0);
        assertTrue(MoldAversion.score(1, 2.0 / 6.0, 50, 50, 50, 0, false, true) > 0);
        assertTrue(MoldAversion.score(1, 1.0, 70, 50, 85, 70, true, true) < 0);
    }

    @Test
    void visibleMoldSplitsStrangersWeakBondsAndFondKin() {
        // Stage 3-5 (tier 2): even friendly bold strangers and weak-bond acquaintances drive it out.
        assertTrue(MoldAversion.score(2, 1.0 - 1.0 / 6.0, 50, 50, 50, 0, false, false) > 0);
        assertTrue(MoldAversion.score(2, 1.0 - 4.0 / 6.0, 85, 85, 50, 10, false, false) > 0);
        assertTrue(MoldAversion.score(2, 1.0 - 4.0 / 6.0, 60, 60, 50, 30, false, false) > 0);
        // Detached kin drives out visible mold; moderate-bond kin splits by distance.
        assertTrue(MoldAversion.score(2, 1.0 - 1.0 / 6.0, 40, 60, 20, 10, true, true) > 0);
        double nearModerate = MoldAversion.score(2, 1.0 - 1.0 / 6.0, 50, 62, 42, 30, true, true);
        double farModerate = MoldAversion.score(2, 1.0 - 4.0 / 6.0, 50, 62, 42, 30, true, true);
        assertTrue(nearModerate > 0 && farModerate < 0, "expected near=" + nearModerate + " > 0 and far=" + farModerate + " < 0");
        // Fond kin suffers and stays longer even at heavy stages.
        assertTrue(MoldAversion.score(2, 1.0 - 1.0 / 6.0, 70, 50, 85, 70, true, true) < 0);
        assertTrue(MoldAversion.score(3, 1.0 - 2.0 / 6.0, 70, 50, 85, 70, true, true) < 0);
        assertTrue(MoldAversion.score(4, 1.0 - 2.0 / 6.0, 70, 50, 85, 70, true, true) < 0);
    }

    @Test
    void moldLoreAndAttachmentShiftThresholdMonotonically() {
        double unaware = MoldAversion.score(2, 0.5, 50, 62, 42, 30, true, false);
        double aware = MoldAversion.score(2, 0.5, 50, 62, 42, 30, true, true);
        assertTrue(aware > unaware);

        double lowAttach = MoldAversion.score(2, 0.5, 50, 50, 20, 20, true, true);
        double highAttach = MoldAversion.score(2, 0.5, 50, 50, 80, 20, true, true);
        assertTrue(highAttach < lowAttach);
    }
}
