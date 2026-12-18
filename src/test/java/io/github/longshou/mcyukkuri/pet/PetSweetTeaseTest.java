package io.github.longshou.mcyukkuri.pet;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PetSweetTeaseTest {
    @Test
    void trainedSelfControlledPetWaitsPatiently() {
        var subject = new PetSweetTease.Subject(3, 85, 80, 45, 25, 101L);
        assertEquals(PetSweetTease.Mode.WAIT, PetSweetTease.assess(subject));
        assertTrue(PetSweetTease.patience(subject) >= 0.75);
    }

    @Test
    void untrainedLowControlPetLungesEagerly() {
        var subject = new PetSweetTease.Subject(0, 15, 25, 75, 85, 202L);
        assertEquals(PetSweetTease.Mode.LUNGE, PetSweetTease.assess(subject));
        assertTrue(PetSweetTease.patience(subject) < 0.25);
    }

    @Test
    void intervalCutoffProducesSmoothSplitAcrossMidBandSeeds() {
        int waits = 0, lunges = 0;
        for (long seed = 0; seed < 40; seed++) {
            var mid = new PetSweetTease.Subject(2, 42, 42, 50, 35, seed);
            if (PetSweetTease.assess(mid) == PetSweetTease.Mode.WAIT) waits++;
            else lunges++;
        }
        assertTrue(waits > 0 && lunges > 0, "expected interval split in mid band, got waits=" + waits + " lunges=" + lunges);
    }

    @Test
    void sweetToothScalesMonotonicallyWithImpulseAttachmentAndPickiness() {
        double low = PetSweetTease.sweetTooth(90, 15, 10);
        double high = PetSweetTease.sweetTooth(10, 90, 90);
        assertTrue(low >= 0.0 && low < 0.25);
        assertTrue(high > 0.80 && high <= 1.0);
    }
}
