package io.github.longshou.mcyukkuri.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.longshou.mcyukkuri.client.ParentCarryPresentation.MouthFace;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import org.junit.jupiter.api.Test;

/** Client carry face override: a broken mother's held raving face wins in every mouth-carry state; ordinary carriers keep yawn/mouth_full. */
class ParentCarryPresentationTest {
    @Test void heldRavingFaceWinsInEveryMouthCarryState() {
        String rave = StateOverrides.face("seizure");
        assertEquals(rave, MouthFace.resolve(rave, 0f, 0f));
        assertEquals(rave, MouthFace.resolve(rave, 0f, .5f));
        assertEquals(rave, MouthFace.resolve(rave, 0f, 1f));
        assertEquals(rave, MouthFace.resolve(rave, .31f, 0f));
        assertEquals(rave, MouthFace.resolve(rave, 1f, .8f));
    }

    @Test void ordinaryCarriersOpenMouthByMoodAndNeverYawn() {
        for (String calm : new String[] {"neutral", "closed_smile"}) {
            assertEquals("open_smile", MouthFace.resolve(calm, .31f, 0f), calm);
            assertEquals("open_smile", MouthFace.resolve(calm, .9f, .5f), calm);
            assertEquals(StateOverrides.face("mouth.full"), MouthFace.resolve(calm, .3f, .2f), calm);
            assertEquals(StateOverrides.face("mouth.full"), MouthFace.resolve(calm, 0f, 1f), calm);
            assertEquals(calm, MouthFace.resolve(calm, .3f, 0f), calm);
            assertEquals(calm, MouthFace.resolve(calm, 0f, 0f), calm);
        }
        for (String distressed : new String[] {"surprise", "horrified", "afraid", "teary", "open_cry", "glazed_teary"}) {
            assertEquals("horrified", MouthFace.resolve(distressed, .31f, 0f), distressed);
            assertEquals("horrified", MouthFace.resolve(distressed, .9f, .5f), distressed);
            assertEquals(StateOverrides.face("mouth.full_worried"), MouthFace.resolve(distressed, .3f, .2f), distressed);
            assertEquals(StateOverrides.face("mouth.full_worried"), MouthFace.resolve(distressed, 0f, 1f), distressed);
            assertEquals(distressed, MouthFace.resolve(distressed, 0f, 0f), distressed);
        }
    }

    @Test void physicalSleepAndDeathFacesStayReadableOverMouthCarry() {
        for (String state : new String[] {"struck.wound", "struck.knock", "pain", "spicy", "chilled", "stiff", "death", "sleep", "sleep.teary"}) {
            String face = StateOverrides.face(state);
            assertEquals(face, MouthFace.resolve(face, 0f, .5f), state);
            assertEquals(face, MouthFace.resolve(face, .9f, 1f), state);
        }
    }
}
