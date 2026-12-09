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

    @Test void ordinaryCarriersKeepYawnAndFullMouth() {
        for (String own : new String[] {"neutral", "glazed_teary", "teary", "closed_smile"}) {
            assertEquals("yawn", MouthFace.resolve(own, .31f, 0f));
            assertEquals("yawn", MouthFace.resolve(own, .9f, .5f));
            assertEquals(StateOverrides.face("mouth.full"), MouthFace.resolve(own, .3f, .2f));
            assertEquals(StateOverrides.face("mouth.full"), MouthFace.resolve(own, 0f, 1f));
            assertEquals(own, MouthFace.resolve(own, .3f, 0f));
            assertEquals(own, MouthFace.resolve(own, 0f, 0f));
        }
    }
}
