package io.github.longshou.mcyukkuri.pose.cli;

import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.pose.Clips;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CowerPoseTest {
    @Test void centeredHitFollowsTheFirstPeekThenTheBreathingHold() throws Exception {
        var model = new OfflineModel(Path.of("src/main/resources/assets/mcyukkuri"), "marisa");
        var skin = WoundSurface.get("marisa");
        var action = YukkuriAction.COWER;
        var clip = Clips.read(model.clip(action.id()), model.bones.length);
        var adult = UUID.fromString("3fd58341-0812-2d5e-9a3b-17342f345495");
        var origin = new Vector3f(0, 4.4f, -20);
        var direction = new Vector3f(0, 0, 1);
        assertEquals(clip.duration, (float) action.duration());
        // The old hit surface looped the authored peek without the live breath.
        var loop = skin.pose(action.id(), 102 / 20f);
        assertEquals(24684, skin.ray(origin, direction, loop, List.of()).triangle());
        for (int tick : new int[]{38, 102}) {
            var frame = Clips.Frame.cower(action.id(), tick / 20f, clip.duration, 1, adult);
            model.sample("idle", 0, null);
            frame.sample(clip, model.pose, model.root);
            model.compose();
            var contact = skin.pose(frame);
            assertEquals(tick == 38 ? 1.9f : 0, frame.seconds());
            assertNotEquals(0f, frame.breath());
            assertArrayEquals(model.world[model.root].get(new float[16]), skin.rootAt(frame).get(new float[16]), 1e-5f);
            var visible = skin.ray(origin, direction, model.world, List.of());
            var picked = skin.ray(origin, direction, contact, List.of());
            assertEquals(tick == 38 ? 24663 : 24630, visible.triangle());
            assertEquals(visible.triangle(), picked.triangle());
            assertEquals(visible.distance(), picked.distance(), 1e-5f);
        }
    }
}
