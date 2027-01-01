package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.pose.Clips;
import io.github.longshou.mcyukkuri.pose.HairSim;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The side locks of the drawn body, frame by frame as a film has them, seen from the head they hang on. A lock may trail and swing after what
 * its own body does; it does not move while that body is still, and it does not go back and forth from one frame to the next.
 */
class CalmLocksTest {
    private static final int FPS = 20;
    private static Path assets;

    private record Body(String id, JsonObject data) {
        private int bone(String name) {
            var bones = data.getAsJsonArray("bones");
            for (int i = 0; i < bones.size(); i++) if (bones.get(i).getAsJsonObject().get("name").getAsString().equals(name)) return i;
            throw new IllegalArgumentException(name);
        }
        private Vector3f pivot(int bone) {
            var at = data.getAsJsonArray("bones").get(bone).getAsJsonObject().getAsJsonArray("pivot");
            return new Vector3f(at.get(0).getAsFloat(), at.get(1).getAsFloat(), at.get(2).getAsFloat());
        }
    }

    private static Body body(String model) throws Exception {
        if (assets == null) assets = Path.of(CalmLocksTest.class.getResource("/assets/mcyukkuri/yukkuri/reimu.json").toURI()).getParent().getParent();
        var request = new JsonObject();
        request.addProperty("op", "register");
        request.add("model", new OfflineModel(assets, model).data);
        var out = RenderPose.run(assets, request);
        return new Body(out.get("id").getAsString(), out.getAsJsonObject("model"));
    }

    /** One body of a pair in its clip, the other straight before it: the bones of the frame a film draws. */
    private static Matrix4f[] frame(Body own, Body other, String clip, float seconds, float scale, float otherScale, float distance) throws Exception {
        String at = "[0,0," + distance + "]";
        var req = JsonParser.parseString("{op:render,id:'" + own.id + "',action:" + clip + ",time:" + seconds + ",clock:" + seconds + ",expression:neutral,scale:" + scale
                + ",vertexFormat:float32le,size:" + scale / otherScale + ",approach:{id:'" + other.id + "',action:" + clip + ",time:" + seconds + ",scale:" + otherScale + ",yaw:180,offset:" + at + "}}").getAsJsonObject();
        var world = RenderPose.drawFrame(assets, req).world();
        var copy = new Matrix4f[world.length];
        for (int i = 0; i < world.length; i++) copy[i] = new Matrix4f(world[i]);
        return copy;
    }

    /** How far the lock ends go in the clip (model units, the farther one) as the head sees them, and how far the head itself goes there. */
    private static float[] paths(Body own, Body other, String clip, float duration, float scale, float otherScale, float distance) throws Exception {
        var frames = new ArrayList<Matrix4f[]>();
        for (int i = 0; i <= duration * FPS; i++) frames.add(frame(own, other, clip, i / (float) FPS, scale, otherScale, distance));
        float lock = 0, head = 0;
        for (String side : List.of("left", "right")) {
            int skull = own.bone("features_squash"), tip = own.bone("hand_" + side + "_tip");
            var pivot = own.pivot(tip);
            var ends = new ArrayList<Vector3f>();
            var skulls = new ArrayList<Vector3f>();
            for (var frame : frames) {
                var skullAt = new Matrix4f(frame[skull]);
                skulls.add(skullAt.transformPosition(new Vector3f(pivot)));
                ends.add(skullAt.invert().transformPosition(frame[tip].transformPosition(new Vector3f(pivot))));
            }
            lock = Math.max(lock, length(ends));
            head = Math.max(head, length(skulls));
        }
        return new float[]{lock, head};
    }

    private static float length(List<Vector3f> points) {
        float length = 0;
        for (int i = 1; i < points.size(); i++) length += points.get(i).distance(points.get(i - 1));
        return length;
    }

    private static void release(Body body) {
        try { RenderPose.run(assets, JsonParser.parseString("{op:release,id:'" + body.id + "'}").getAsJsonObject()); } catch (Exception ignored) {}
    }

    @Test void theLocksOfAStillParentHangStill() throws Exception {
        // The newborn does the rubbing and she only leans to it: solved on the clip of two alike, her locks swung the whole rub on a head that did not.
        for (String model : List.of("reimu", "patchouli")) {
            var parent = body(model);
            var young = body("reimu");
            try {
                var paths = paths(parent, young, "cheek_rub", 5.2f, 1, .15f, -8.16f);
                System.out.printf("CalmLocks %s with a newborn: lock end %.2f, head %.2f%n", model, paths[0], paths[1]);
                assertTrue(paths[0] < .3f * paths[1], model + ": her lock goes " + paths[0] + " while her head goes " + paths[1]);
            } finally { release(parent); release(young); }
        }
    }

    /** The most a joint may go back and forth between two frames beyond what the body itself does (model units). */
    private static final float TREMBLE = .1f;

    @Test void noLockTremblesInAnyClip() throws Exception {
        body("reimu"); // finds the assets
        var trembling = new ArrayList<String>();
        for (String id : List.of("reimu", "patchouli")) {
            var model = new OfflineModel(assets, id);
            for (String name : new TreeSet<>(model.data.getAsJsonObject("clips").keySet())) {
                if (name.startsWith("anatomy_")) continue;
                float worst = tremble(model, name);
                if (worst > TREMBLE) trembling.add(id + " " + name + " " + worst);
            }
        }
        assertTrue(trembling.isEmpty(), "locks that go back and forth from one frame to the next: " + trembling);
    }

    /**
     * The worst step back of a lock joint after the step before it, both as the head sees them, less what the posed joint is jerked in space within
     * the last frames: a body that shakes shakes its hair. The first quarter second, in which the posed lock sags into its hang, does not count.
     */
    private static float tremble(OfflineModel model, String name) {
        final int fps = 60, recent = 6;
        var parts = model.data.getAsJsonArray("parts");
        int n = parts.size(), skull = -1;
        var names = new String[n]; var starts = new int[n]; var counts = new int[n];
        for (int i = 0; i < n; i++) {
            var part = parts.get(i).getAsJsonObject();
            names[i] = part.get("name").getAsString(); starts[i] = part.get("start").getAsInt(); counts[i] = part.get("count").getAsInt();
        }
        var joints = new ArrayList<Integer>();
        for (int i = 0; i < model.bones.length; i++) {
            if (model.bones[i].name.equals("features_squash")) skull = i;
            if (model.bones[i].name.matches("hand_(left|right)_(lock|tip).*")) joints.add(i);
        }
        var hair = HairSim.of(model.id, model.bones, model.vertices, model.bindings, names, starts, counts);
        var state = hair.state();
        var clip = Clips.read(model.clip(name), model.bones.length);
        int frames = Math.round((clip.loop ? Math.max(2, clip.duration) : clip.duration) * fps);
        var at = new Vector3f[2][joints.size()]; var step = new Vector3f[2][joints.size()];
        var jerks = new float[joints.size()][recent];
        float worst = 0;
        for (int f = 0; f <= frames; f++) {
            for (int b = 0; b < model.pose.length; b++) System.arraycopy(model.defaults[b], 0, model.pose[b], 0, 9);
            clip.sample(f / (float) fps, model.pose);
            model.compose();
            var toHead = new Matrix4f(model.world[skull]).invert();
            for (int drawn = 0; drawn < 2; drawn++) {
                if (drawn == 1) { hair.step(state, model.world, f == 0 ? 0 : 1f / fps, null); hair.apply(state, model.world); }
                for (int j = 0; j < joints.size(); j++) {
                    var bone = model.bones[joints.get(j)];
                    var now = model.world[joints.get(j)].transformPosition(new Vector3f(bone.x, bone.y, bone.z));
                    if (drawn == 1) toHead.transformPosition(now);
                    var moved = f == 0 ? new Vector3f() : new Vector3f(now).sub(at[drawn][j]);
                    var before = step[drawn][j];
                    if (drawn == 0) jerks[j][f % recent] = f < 2 ? 0 : moved.distance(before);
                    else if (f > fps / 4 && moved.dot(before) < 0) {
                        float jerk = 0;
                        for (float own : jerks[j]) jerk = Math.max(jerk, own);
                        worst = Math.max(worst, Math.min(moved.length(), before.length()) - jerk);
                    }
                    at[drawn][j] = now; step[drawn][j] = moved;
                }
            }
        }
        return worst;
    }
}
