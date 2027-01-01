package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.motor.geom.SideProfile;
import io.github.longshou.mcyukkuri.pose.Rig;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Two of one size side by side in the nuzzle, as a film draws them. The braid or lock between them swings back out of the way before the cheeks
 * meet: from its root, which stays where it grows, bending more and more toward the tip. It may still touch the other a little; it is never carried
 * back hanging, as if cut off and set down behind. A hat is pushed off the other head by one hand only ({@code pose/BrimTip}), so it stays on its own.
 */
class CheekToCheekTest {
    /** The cheeks lie together from here to here (seconds). */
    private static final float FROM = 2, TO = 7.4f;
    /** The height of the chins (model units): there the end of a hanging strand would show between the two. Nearer its root it may touch the other. */
    private static final float CHIN = 3;
    /** How far a strand may reach there past the place where the cheeks meet and past the hair of its own head (model units), and how far a hat
     *  may lean on its head (degrees). */
    private static final float SUNK = 1, LEAN = 18;
    /** How far a root may stand off its place on the head, and from how far on a joint counts as carried away (model units). */
    private static final float ROOTED = .01f, CARRIED = .75f;
    /** What is carried away along its strand by an angle turns at least this share of it itself. */
    private static final float TURNS = .35f;

    private record Body(String form, String id, JsonObject data, Rig.Bone[] bones) {
        private int bone(String name) {
            for (int i = 0; i < bones.length; i++) if (bones[i].name.equals(name)) return i;
            return -1;
        }
        /** Start and count of the parts that hang on this bone: a side bone's strand, or the skin and the fixed hair of the head. */
        private List<int[]> on(String name) {
            var out = new ArrayList<int[]>();
            int root = bone(name);
            for (var raw : data.getAsJsonArray("parts")) {
                var part = raw.getAsJsonObject();
                int start = part.get("start").getAsInt(), bone = data.getAsJsonArray("weights").get(start).getAsJsonArray().get(0).getAsInt();
                if (root >= 0 && Rig.descends(bones, bone, root)) out.add(new int[]{start, part.get("count").getAsInt()});
            }
            return out;
        }
    }

    private static Body body(Path assets, String form) throws Exception {
        var request = new JsonObject();
        request.addProperty("op", "register");
        request.add("model", new OfflineModel(assets, form).data);
        var out = RenderPose.run(assets, request);
        var data = out.getAsJsonObject("model");
        return new Body(form, out.get("id").getAsString(), data, Rig.bones(data.getAsJsonArray("bones")));
    }

    private static RenderPose.DrawnFrame frame(Path assets, Body own, Body other, String clip, float seconds, float offset) throws Exception {
        var req = JsonParser.parseString("{op:render,id:'" + own.id + "',action:" + clip + ",time:" + seconds + ",clock:" + seconds
                + ",expression:neutral,scale:1,vertexFormat:float32le,beside:[{id:'" + other.id + "',scale:1,yaw:0,offset:[" + offset + ",0,0]}]}").getAsJsonObject();
        return RenderPose.drawFrame(assets, req);
    }

    /** How far the strand between them goes past the meeting place, and how far the hat leans. */
    private static float[] measure(Body own, String side, RenderPose.DrawnFrame frame, float meets) {
        float[] v = frame.vertices();
        float sign = side.equals("right") ? 1 : -1, sunk = reach(v, own.on("hand_" + side), sign) - Math.max(meets, reach(v, own.on("head"), sign));
        int hat = own.bone("hat_follow");
        return new float[]{sunk, hat < 0 ? 0 : (float) Math.toDegrees(up(frame, hat).angle(up(frame, own.bone("features_squash"))))};
    }

    /** The farthest of these parts to this side, up to the chins. */
    private static float reach(float[] vertices, List<int[]> parts, float sign) {
        float out = Float.NEGATIVE_INFINITY;
        for (var part : parts) for (int i = part[0]; i < part[0] + part[1]; i++)
            if (vertices[i * 8 + 1] < CHIN) out = Math.max(out, sign * vertices[i * 8]);
        return out;
    }

    private static Vector3f up(RenderPose.DrawnFrame frame, int bone) {
        var m = frame.world()[bone];
        return new Vector3f(m.m10(), m.m11(), m.m12());
    }

    private static Path assets() throws Exception {
        return Path.of(CheekToCheekTest.class.getResource("/assets/mcyukkuri/yukkuri/reimu.json").toURI()).getParent().getParent();
    }

    /** The joints of the strand on this side, root to tip. */
    private static List<Integer> joints(Body own, String side) {
        var out = new ArrayList<Integer>();
        for (int at = own.bone("hand_" + side); at >= 0; ) {
            out.add(at);
            int next = -1;
            for (int i = 0; i < own.bones.length; i++) if (own.bones[i].parent == at) next = i;
            at = next;
        }
        return out;
    }

    private static Matrix4f world(RenderPose.DrawnFrame frame, int bone) {
        return new Matrix4f(frame.world()[bone]);
    }

    private static void release(Path assets, Body body) {
        try { RenderPose.run(assets, JsonParser.parseString("{op:release,id:'" + body.id + "'}").getAsJsonObject()); } catch (Exception ignored) {}
    }

    @Test void theStrandSwingsFromItsRoot() throws Exception {
        var assets = assets();
        var faults = new ArrayList<String>();
        for (var pair : List.of(List.of("reimu", "marisa"), List.of("marisa", "patchouli"))) for (int k = 0; k < 2; k++) {
            Body own = body(assets, pair.get(k)), other = body(assets, pair.get(1 - k));
            try {
            String side = k == 0 ? "left" : "right";
            var joints = joints(own, side);
            float off = 0, least = Float.POSITIVE_INFINITY, when = 0;
            for (float t = 0; t <= 9; t += .05f) {
                var frame = frame(assets, own, other, "snuggle_" + side, t, k == 0 ? -22 : 22);
                var head = world(frame, own.bone("features_squash")).invert();
                Vector3f root = null;
                for (int j = 0; j + 1 < joints.size(); j++) {
                    var bone = own.bones[joints.get(j)];
                    var below = own.bones[joints.get(j + 1)];
                    var pose = new Matrix4f(head).mul(world(frame, joints.get(j)));
                    Vector3f rest = new Vector3f(bone.x, bone.y, bone.z), hangs = new Vector3f(below.x, below.y, below.z).sub(rest);
                    var at = pose.transformPosition(new Vector3f(rest));
                    if (j == 0) { root = at; off = Math.max(off, at.distance(rest)); continue; }
                    if (at.distance(rest) < CARRIED) continue;
                    var top = new Vector3f(own.bones[joints.getFirst()].x, own.bones[joints.getFirst()].y, own.bones[joints.getFirst()].z);
                    float carried = new Vector3f(at).sub(root).angle(new Vector3f(rest).sub(top)), turned = pose.transformDirection(new Vector3f(hangs)).angle(hangs);
                    if (turned / carried < least) { least = turned / carried; when = t; }
                }
            }
            String line = own.form + ": root off " + off + ", a link turns " + least + " of its way (at " + when + " s)";
            System.out.println("Swing " + line);
            if (off > ROOTED || least < TURNS) faults.add(line);
            } finally { release(assets, own); release(assets, other); }
        }
        assertTrue(faults.isEmpty(), () -> "strands moved off their root or carried back hanging: " + faults);
    }

    @Test void nothingGoesThroughTheOther() throws Exception {
        var assets = assets();
        var faults = new ArrayList<String>();
        for (var pair : List.of(List.of("reimu", "marisa"), List.of("marisa", "patchouli"), List.of("remilia", "reimu"))) {
            Body left = body(assets, pair.get(0)), right = body(assets, pair.get(1));
            try {
            float apart = (float) SideProfile.nuzzle(new SideProfile.Body(left.form, 1, 0), new SideProfile.Body(right.form, 1, 0), 0).across();
            var worst = new float[2][2];
            for (float t = FROM; t <= TO; t += .2f) {
                for (int pass = 0; pass < 2; pass++) { // a hat answers the other body as last drawn
                    var one = measure(left, "left", frame(assets, left, right, "snuggle_left", t, -apart), apart / 2);
                    var two = measure(right, "right", frame(assets, right, left, "snuggle_right", t, apart), apart / 2);
                    if (pass == 1) for (int k = 0; k < 2; k++) { worst[0][k] = Math.max(worst[0][k], one[k]); worst[1][k] = Math.max(worst[1][k], two[k]); }
                }
            }
            for (int k = 0; k < 2; k++) {
                String line = pair.get(k) + " beside " + pair.get(1 - k) + ": strand " + worst[k][0] + ", hat " + worst[k][1];
                System.out.println("CheekToCheek " + line);
                if (worst[k][0] > SUNK || worst[k][1] > LEAN) faults.add(line);
            }
            } finally { release(assets, left); release(assets, right); }
        }
        assertTrue(faults.isEmpty(), () -> "strands in the other's cheek (model units) or hats off the head (degrees): " + faults);
    }

    /** How far apart in height the cheeks of a big and a small one may lie on the whole, and how fast the small one's cheek may go (model units of the big one, a second). */
    private static final float APART = .8f, HASTE = 2.5f;

    /** The height of the blush on this side of the face as one looks at it: the left one lies on the right side of the body. */
    private static float cheek(Body own, String clip, String side, float seconds, float scale, float otherScale) throws Exception {
        var frame = RenderPose.drawFrame(assets(), JsonParser.parseString("{op:render,id:'" + own.id + "',action:" + clip + ",time:" + seconds + ",expression:neutral,scale:" + scale
                + ",vertexFormat:float32le,size:" + scale / otherScale + "}").getAsJsonObject());
        float[] v = frame.vertices();
        double sum = 0;
        int n = 0;
        for (var raw : own.data.getAsJsonArray("parts")) {
            var part = raw.getAsJsonObject();
            if (!part.get("name").getAsString().equals("face_blush_" + side)) continue;
            for (int i = part.get("start").getAsInt(), end = i + part.get("count").getAsInt(); i < end; i++, n++) sum += v[i * 8 + 1];
        }
        return (float) (sum / n);
    }

    @Test void theCheeksOfTwoSizesMeet() throws Exception {
        var assets = assets();
        Body big = body(assets, "reimu"), small = body(assets, "marisa");
        var faults = new ArrayList<String>();
        try {
        for (float size : new float[]{.3f, .45f, .7f}) {
            float apart = 0, fastest = 0, last = Float.NaN;
            int n = 0;
            for (float t = FROM; t <= TO; t += .1f, n++) {
                float hers = cheek(big, "snuggle_left", "right", t, 1, size), its = cheek(small, "snuggle_right", "left", t, size, 1);
                apart += hers - its;
                if (n > 0) fastest = Math.max(fastest, Math.abs(its - last) / .1f);
                last = its;
            }
            String line = "a young of " + size + ": its cheek " + apart / n + " below hers, at most " + fastest + " a second";
            System.out.println("Sizes " + line);
            if (Math.abs(apart / n) > APART || fastest > HASTE) faults.add(line);
        }
        } finally { release(assets, big); release(assets, small); }
        assertTrue(faults.isEmpty(), () -> "cheeks that do not meet, or a hasty rub: " + faults);
    }
}
