package io.github.longshou.mcyukkuri.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.pose.Compose;
import io.github.longshou.mcyukkuri.pose.Rig;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ChenBodyLanguageTest {
    private static final List<String> FORMS = List.of("chen", "chen_longtail", "chen_roundtail");
    private static final List<String> STATES = List.of("calm", "glad", "startled", "sad", "cross", "asleep", "afraid", "cold", "curious");

    private static JsonObject read(String path) throws IOException {
        try (var in = ChenBodyLanguageTest.class.getResourceAsStream("/assets/mcyukkuri/" + path)) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
    @BeforeAll static void load() throws IOException { ChenBodyLanguage.load(read("yukkuri_presentation/chen_body_language.json")); }

    @Test void clipThenTagThenFamilyChooseTheState() {
        assertEquals("asleep", ChenBodyLanguage.feeling("sleep", "joy", List.of("glad"), 2, List.of()).state());
        assertEquals("startled", ChenBodyLanguage.feeling("idle", "fear", List.of("startle"), 2, List.of()).state());
        assertEquals("afraid", ChenBodyLanguage.feeling("idle", "fear", List.of("uneasy"), 2, List.of()).state());
        assertEquals("calm", ChenBodyLanguage.feeling("idle", "task", List.of("chew"), 0, List.of()).state());
        assertTrue(ChenBodyLanguage.feeling("idle", "fear", List.of(), 2, List.of("timid")).strength()
                > ChenBodyLanguage.feeling("idle", "fear", List.of(), 2, List.of("bold")).strength());
    }

    /** Through every state and into the next: no joint jumps (frames short enough that a fast swing is no jump), no tail goes under the ground, and the clip comes back whole. */
    @Test void statesFlowIntoOneAnotherAboveTheGround() throws IOException {
        for (var form : FORMS) {
            var bones = Rig.bones(read("yukkuri/" + form + ".json").getAsJsonArray("bones"));
            var layer = ChenBodyLanguage.of(form, bones);
            var compose = new Compose(bones);
            var world = Rig.matrices(bones.length);
            var motion = new ChenBodyLanguage.Motion(form.hashCode());
            Vector3f[] last = null;
            float apart = 0;
            for (int f = 0; f < STATES.size() * 480; f++) {
                layer.step(motion, 100 + f / 240., new ChenBodyLanguage.Feeling(STATES.get(f / 480), 1), true, true);
                var pose = Rig.values(bones.length);
                layer.lay(motion, pose);
                compose.world(pose, world, -1, 1, null);
                var at = new Vector3f[bones.length];
                for (int b = 0; b < bones.length; b++) {
                    at[b] = world[b].transformPosition(new Vector3f(bones[b].x, bones[b].y, bones[b].z));
                    if (last != null && layer.tailBone(b)) assertTrue(at[b].distance(last[b]) < 1.5f, form + " jumps in " + STATES.get(f / 480));
                    if (layer.tailBone(b)) assertTrue(at[b].y > .4f, form + " goes underground in " + STATES.get(f / 480));
                }
                if (!form.equals("chen_roundtail")) apart = Math.max(apart, Math.abs(at[bone(bones, "chen_tail_left_tip")].x + at[bone(bones, "chen_tail_right_tip")].x));
                last = at;
                layer.lift(motion, pose);
                assertArrayEquals(Rig.values(bones.length), pose);
            }
            if (!form.equals("chen_roundtail")) assertTrue(apart > 2, form + " swings its tails in step");
        }
    }
    private static int bone(Rig.Bone[] bones, String name) { for (int i = 0; i < bones.length; i++) if (bones[i].name.equals(name)) return i; return -1; }

    @Test void aTailTheClipMovesIsLeftToIt() throws IOException {
        var bones = Rig.bones(read("yukkuri/chen.json").getAsJsonArray("bones"));
        var layer = ChenBodyLanguage.of("chen", bones);
        var motion = new ChenBodyLanguage.Motion(3);
        for (int f = 0; f < 60; f++) layer.step(motion, f / 60., new ChenBodyLanguage.Feeling("glad", 1), f < 20, true);
        var pose = Rig.values(bones.length);
        layer.lay(motion, pose);
        assertArrayEquals(new float[]{0, 0, 0}, Arrays.copyOfRange(pose[bone(bones, "chen_tail_left_seg_1")], 3, 6), 1e-6f);
        assertTrue(Math.abs(pose[bone(bones, "chen_tail_right")][3]) > 10);
        assertTrue(ChenBodyLanguage.keepsTails("run"));
        assertEquals(null, ChenBodyLanguage.of("reimu", bones));
    }
}
