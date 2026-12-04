package io.github.longshou.mcyukkuri.dialogue;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SceneLabelTest {
    @Test void markerMatchesExactSceneLabelOnly() {
        assertTrue(SceneLabel.isMarker(SceneLabel.MARKER));
        assertTrue(SceneLabel.isMarker("mcyukkuri:scene_label"));
        assertFalse(SceneLabel.isMarker(null));
        assertFalse(SceneLabel.isMarker(""));
        assertFalse(SceneLabel.isMarker("scene_label"));
        assertFalse(SceneLabel.isMarker("mcyukkuri:scene_label "));
        assertFalse(SceneLabel.isMarker("mcyukkuri:other"));
    }

    @Test void selfNameIgnoresSceneLabelsAndBlanksWhileKeepingPlayerNames() {
        assertNull(SceneLabel.selfName(null, null));
        assertNull(SceneLabel.selfName("", null));
        assertNull(SceneLabel.selfName("①黏人信任·银章", SceneLabel.MARKER));
        assertNull(SceneLabel.selfName("胆小", "mcyukkuri:scene_label"));
        assertEquals("小红", SceneLabel.selfName("小红", null));
        assertEquals("小红", SceneLabel.selfName("小红", ""));
        assertEquals("小红", SceneLabel.selfName("小红", "unrelated"));
    }

    @Test void dialogueShownFallsBackToSpeciesForSceneLabelAndKeepsPlayerName() {
        String keyWithSelf = NativeDialogue.lines().stream()
                .map(NativeDialogue.Line::key)
                .filter(k -> NativeDialogue.shown(k, "reimu", false, false, null).contains("灵梦")
                        && NativeDialogue.shown(k, "marisa", false, false, null).contains("魔理沙"))
                .findFirst().orElseThrow();

        String labeledAdult = NativeDialogue.shown(keyWithSelf, "reimu", false, false,
                SceneLabel.selfName("①黏人信任·银章", SceneLabel.MARKER));
        assertTrue(labeledAdult.contains("灵梦"), labeledAdult);
        assertFalse(labeledAdult.contains("①黏人信任·银章"), labeledAdult);
        assertFalse(labeledAdult.contains("{self}"), labeledAdult);

        String labeledSmall = NativeDialogue.shown(keyWithSelf, "reimu", true, false,
                SceneLabel.selfName("③胆小怕主", SceneLabel.MARKER));
        assertTrue(labeledSmall.contains("窝"), labeledSmall);
        assertFalse(labeledSmall.contains("③胆小怕主"), labeledSmall);

        String playerNamed = NativeDialogue.shown(keyWithSelf, "reimu", false, false,
                SceneLabel.selfName("小红", null));
        assertTrue(playerNamed.contains("小红"), playerNamed);
        assertFalse(playerNamed.contains("{self}"), playerNamed);
    }
}
