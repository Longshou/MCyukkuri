package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.github.longshou.mcyukkuri.entity.presentation.ExpressionClips;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CareActTest {
    /** Both bodies of an act wear the face of their clip; a clip without one stops the server at the first tick of the act. */
    @Test
    void everyClipOfAnActHasItsFace() {
        Set<String> clips = new LinkedHashSet<>(List.of(CareAct.RELIEVED));
        for (CareAct act : CareAct.values()) {
            clips.add(act.giver);
            clips.add(act.receiver);
            if (ExpressionClips.hasClip("marisa", "boat_" + act.giver)) clips.add("boat_" + act.giver);
        }
        for (String clip : clips) assertDoesNotThrow(() -> StateOverrides.clipFace(clip), clip);
        assertFalse(clips.stream().noneMatch(clip -> clip.startsWith("boat_")), "no act has a version for the hat boat");
    }
}
