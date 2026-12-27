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
                .filter(k -> NativeDialogue.shown(k, "reimu", false, false, null, false).contains("灵梦")
                        && NativeDialogue.shown(k, "marisa", false, false, null, false).contains("魔理沙"))
                .findFirst().orElseThrow();

        String labeledAdult = NativeDialogue.shown(keyWithSelf, "reimu", false, false,
                SceneLabel.selfName("①黏人信任·银章", SceneLabel.MARKER), false);
        assertTrue(labeledAdult.contains("灵梦"), labeledAdult);
        assertFalse(labeledAdult.contains("①黏人信任·银章"), labeledAdult);
        assertFalse(labeledAdult.contains("{self}"), labeledAdult);

        String labeledSmall = NativeDialogue.shown(keyWithSelf, "reimu", true, false,
                SceneLabel.selfName("③胆小怕主", SceneLabel.MARKER), false);
        assertTrue(labeledSmall.contains("窝"), labeledSmall);
        assertFalse(labeledSmall.contains("③胆小怕主"), labeledSmall);

        String playerNamed = NativeDialogue.shown(keyWithSelf, "reimu", false, false,
                SceneLabel.selfName("小红", null), false);
        assertTrue(playerNamed.contains("小红"), playerNamed);
        assertFalse(playerNamed.contains("{self}"), playerNamed);

        String fatSelf = NativeDialogue.shown(keyWithSelf, "reimu", false, false,
                SceneLabel.selfName("小红", null), true);
        assertTrue(fatSelf.contains("灵胖"), fatSelf);
        assertFalse(fatSelf.contains("小红"), fatSelf);
        assertFalse(fatSelf.contains("灵梦"), fatSelf);

        String fatSmall = NativeDialogue.shown(keyWithSelf, "reimu", true, false, null, true);
        assertTrue(fatSmall.contains("灵胖"), fatSmall);
        assertFalse(fatSmall.contains("窝"), fatSmall);

        assertEquals("呼哼，灵胖最厉害了！",
                NativeDialogue.replaceDeibuSelf("呼哼，灵梦最厉害了！", true, "zh_cn", "灵胖"));
        assertEquals("呼哼，灵梦最厉害了！",
                NativeDialogue.replaceDeibuSelf("呼哼，灵梦最厉害了！", false, "zh_cn", "灵胖"));
        assertEquals("でいぶだよ",
                NativeDialogue.replaceDeibuSelf("れいむだよ", true, "ja_jp", "でいぶ"));
        assertEquals("Deibu wins",
                NativeDialogue.replaceDeibuSelf("Reimu wins", true, "en_us", "Deibu"));
    }

    @Test void deibuVariantLinesAreExcludedForNonDeibuSpeakers() {
        var deibu = new NativeDialogue.Line("db", "k.db", "reimu", "adult", java.util.List.of("idle"), 50, "", null, "deibu", null, null);
        var plain = new NativeDialogue.Line("pl", "k.pl", "reimu", "adult", java.util.List.of("idle"), 50, "", null, null, null, null);
        var choices = java.util.List.of(deibu, plain);
        assertEquals("db", NativeDialogue.selectLine(choices, java.util.List.of("deibu", "plain"), java.util.List.of(), java.util.Set.of(), n -> 0).id());
        assertEquals("pl", NativeDialogue.selectLine(choices, java.util.List.of("cocky", "plain"), java.util.List.of(), java.util.Set.of(), n -> 0).id());
        assertNull(NativeDialogue.selectLine(java.util.List.of(deibu), java.util.List.of("cocky", "plain"), java.util.List.of(), java.util.Set.of(), n -> 0));
    }
}
