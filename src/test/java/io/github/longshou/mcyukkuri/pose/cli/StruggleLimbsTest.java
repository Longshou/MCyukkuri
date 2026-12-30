package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.pose.LeashRing;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import io.github.longshou.mcyukkuri.pose.SqueezeStruggle;
import io.github.longshou.mcyukkuri.pose.StruggleLimbs;
import io.github.longshou.mcyukkuri.pose.StruggleOrgans;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Two faults the user has named many times, on the real models: ordinary hair that struggles like a braid, and strands that are swung from the root
 * instead of the tip (standards/yukkuri-library/BRAID.md, 挣扎用自己的器官 and section 2).
 */
class StruggleLimbsTest {
    /** The page's root_max. */
    private static final float ROOT_MAX = 18;
    /** The forms that have a braid, or two locks of several joints. */
    private static final Set<String> BRAID = Set.of("marisa", "marisa_face", "marisa_tsumuri", "marisa_kotatsu", "marisa_bean", "house_marisa");
    private static final Set<String> LOCKS = Set.of("reimu", "reimu_face", "reimu_deibu", "patchouli");
    private static final int FPS = 60;
    private static final SqueezeStruggle.Motion BOLD = new SqueezeStruggle.Motion(1, false, true), TIMID = new SqueezeStruggle.Motion(.8f, true, false),
            SPENT = new SqueezeStruggle.Motion(.2f, false, false);

    private static Path assets() throws Exception { return Path.of(StruggleLimbsTest.class.getResource("/assets/mcyukkuri/yukkuri/reimu.json").toURI()).getParent().getParent(); }
    private static List<String> forms() throws Exception {
        var out = new ArrayList<String>();
        try (var list = Files.list(assets().resolve("yukkuri"))) {
            for (var file : list.sorted().toList()) if (JsonParser.parseString(Files.readString(file)).getAsJsonObject().has("bones")) out.add(file.getFileName().toString().replace(".json", ""));
        }
        return out;
    }

    /** One form in the hands at one size. */
    private static final class InHand {
        final OfflineModel model;
        final StruggleLimbs limbs;
        final StruggleLimbs.Held held = new StruggleLimbs.Held(4);
        final SqueezeDeform.State squeeze;
        final SqueezeDeform.Frame frame;
        final List<StruggleLimbs.ArmBox> arms = new ArrayList<>();
        InHand(OfflineModel model, float scale, float pressure) {
            this.model = model;
            var low = new Vector3f(Float.MAX_VALUE);
            var high = new Vector3f(-Float.MAX_VALUE);
            for (var raw : model.data.getAsJsonArray("parts")) {
                var p = raw.getAsJsonObject();
                if (!LeashRing.bodySurface(p.get("name").getAsString()) || p.has("anatomy") && !p.get("anatomy").getAsString().isEmpty()) continue;
                for (int v = p.get("start").getAsInt(), end = v + p.get("count").getAsInt(); v < end; v++) {
                    var at = new Vector3f(model.vertices[v * 8], model.vertices[v * 8 + 1], model.vertices[v * 8 + 2]);
                    low.min(at);
                    high.max(at);
                }
            }
            float middle = (low.y + high.y) / 2, k = scale / 16;
            limbs = new StruggleLimbs(model.id, model.bones, model.vertices, model.bindings, middle);
            squeeze = new SqueezeDeform.State(SqueezeDeform.modeFor(scale), pressure, 0, 0);
            frame = new SqueezeDeform.Frame(Math.max(-low.x, high.x), high.y / 2);
            float w = (high.x - low.x) / 2 * k, h = (high.y - low.y) / 2 * k, d = (high.z - low.z) / 2 * k;
            var off = HandArmMath.heldBodyOffset(w, h, 0, scale, false, false);
            var c = new HandArmMath.Vec(off.x(), off.y(), -off.forward());
            // The body faces the one who holds it: its x and z are the view's mirrored.
            for (var a : HandArmMath.firstPersonInFrame(HandArmMath.Mode.SQUEEZE, scale, false, c, new HandArmMath.Vec(1, 0, 0), new HandArmMath.Vec(0, 1, 0),
                    new HandArmMath.Vec(0, 0, -1), w, h, d, pressure, HandArmMath.ARM_HALF, HandArmMath.ARM_HALF)) {
                var b = a.basis();
                arms.add(new StruggleLimbs.ArmBox(new Vector3f(-(a.pivotX() - c.x()) / k, (a.pivotY() - c.y()) / k + middle, -(a.pivotZ() - c.z()) / k),
                        new Matrix3f(-b.x().x(), b.x().y(), -b.x().z(), -b.y().x(), b.y().y(), -b.y().z(), -b.z().x(), b.z().y(), -b.z().z()),
                        HandArmMath.ARM_HALF / k, HandArmMath.ARM_TIP_BLOCKS / k, HandArmMath.ARM_HALF / k));
            }
        }
        void step(int at, SqueezeStruggle.Motion motion) {
            rest();
            held.step(at / (double) FPS, motion);
            limbs.pose(model.pose, model.world, model.compose, held, squeeze, frame, arms);
            model.compose();
        }
        void rest() { for (int i = 0; i < model.pose.length; i++) System.arraycopy(model.defaults[i], 0, model.pose[i], 0, 9); }
        /** Degrees one bone is turned against another. */
        float turn(int bone, int above) {
            float w = new Quaternionf().setFromNormalized(model.world[above]).conjugate().mul(new Quaternionf().setFromNormalized(model.world[bone])).normalize().w;
            return (float) Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(w))));
        }
        /** Degrees a tail points to the right of straight back at one of its joints. */
        float heading(int bone, int above) {
            var back = new Quaternionf().setFromNormalized(model.world[above]).conjugate().mul(new Quaternionf().setFromNormalized(model.world[bone])).normalize().transform(new Vector3f(0, 0, 1));
            return (float) Math.toDegrees(Math.atan2(back.x, back.z));
        }
        String name(int bone) { return model.bones[bone].name; }
    }

    @Test void onlyAStrandOfTheTableIsAStrand() throws Exception {
        for (String form : forms()) {
            var model = new OfflineModel(assets(), form);
            var strands = new TreeSet<String>();
            for (int[] chain : new StruggleLimbs(form, model.bones, model.vertices, model.bindings, 5).joints()) {
                assertTrue(chain.length > 0, form + " lacks the bones of an organ of its table");
                String root = model.bones[chain[0]].name;
                if (!root.startsWith("hand_") && !root.startsWith("sideburn")) continue;
                strands.add(root);
                assertTrue(chain.length >= 6, form + " " + root + " is no chain of joints");
            }
            assertEquals(BRAID.contains(form) ? Set.of("hand_right") : LOCKS.contains(form) ? Set.of("hand_left", "hand_right") : Set.of(), strands, form);
        }
        for (var form : List.of("alice", "myon", "myon_redeye", "marisa_sparse")) assertTrue(StruggleOrgans.of(form).isEmpty(), form + " struggles with its body alone");
    }

    @Test void hairThatIsNoOrganOnlyFollows() throws Exception {
        for (String form : List.of("alice", "myon", "chen", "marisa", "marisa_sparse")) {
            var hand = new InHand(new OfflineModel(assets(), form), 1, .7f);
            float most = 0, body = 0;
            for (int f = 0; f < 5 * FPS; f++) {
                hand.step(f, BOLD);
                for (int i = 0; i < hand.model.bones.length; i++) {
                    if (hand.name(i).equals("hand_left") || hand.name(i).equals("hand_right") && !form.equals("marisa")) most = Math.max(most, hand.turn(i, hand.model.bones[i].parent));
                    if (hand.name(i).equals("body_motion")) body = Math.max(body, hand.turn(i, hand.model.bones[i].parent));
                }
            }
            assertTrue(most < 8, form + " side hair turns " + most);
            assertTrue(body > 7, form + " body hardly struggles: " + body);
        }
    }

    @Test void theRootHardlyTurnsAndTheTipLeads() throws Exception {
        for (String form : List.of("marisa", "house_marisa", "marisa_bean", "reimu", "reimu_deibu", "patchouli", "chen", "chen_longtail")) {
            var model = new OfflineModel(assets(), form);
            for (float scale : new float[]{.25f, .62f, 1}) for (var motion : List.of(BOLD, TIMID, SPENT)) {
                int count = new InHand(model, scale, .7f).limbs.joints().size(), frames = 8 * FPS;
                for (int limb = 0; limb < count; limb++) {
                    var hand = new InHand(model, scale, .7f);
                    int[] chain = hand.limbs.joints().get(limb);
                    if (hand.name(chain[0]).contains("ear")) continue;
                    String what = form + " " + scale + " " + hand.name(chain[0]) + (motion == BOLD ? " bold" : motion == TIMID ? " timid" : " spent");
                    boolean tail = hand.name(chain[0]).startsWith("chen_tail");
                    int above = model.bones[chain[0]].parent, middle = chain[chain.length / 2], tip = chain[chain.length - 1];
                    var upper = new float[frames];
                    var end = new float[frames];
                    float root = 0, joint = 0, rootLow = 360, tipLow = 360, tipHigh = -360;
                    for (int f = 0; f < frames; f++) {
                        hand.step(f, motion);
                        float now = hand.turn(chain[0], above);
                        root = Math.max(root, now);
                        for (int k = 1; k < chain.length; k++) joint = Math.max(joint, hand.turn(chain[k], chain[k - 1]));
                        // A strand rises and falls; a tail goes from one side to the other, its last third bending ahead of the rest that carries it.
                        upper[f] = tail ? hand.heading(middle, above) : hand.turn(middle, above);
                        end[f] = tail ? hand.heading(tip, chain[chain.length - 3]) : hand.turn(tip, above);
                        if (f > FPS) { rootLow = Math.min(rootLow, now); tipLow = Math.min(tipLow, end[f]); tipHigh = Math.max(tipHigh, end[f]); }
                    }
                    int lead = lead(end, upper, tail);
                    System.out.printf("Struggle %s: root %.0f to %.0f, joint %.0f, tip %.0f to %.0f, %d frames ahead%n", what, rootLow, root, joint, tipLow, tipHigh, lead);
                    assertTrue(root <= ROOT_MAX, what + " root turns " + root);
                    assertTrue(joint <= 57, what + " bends like a hinge: " + joint);
                    if (motion != SPENT) assertTrue(tipHigh - tipLow > (tail || form.equals("patchouli") ? 14 : 28), what + " tip hardly moves: " + tipLow + " to " + tipHigh);
                    assertTrue(tipHigh - tipLow > 4 * (root - rootLow), what + " is moved from the root: " + rootLow + " to " + root + ", tip " + tipLow + " to " + tipHigh);
                    assertTrue(lead >= (motion == BOLD ? 3 : 2) && lead <= FPS / 4, what + " the tip rises " + lead + " frames ahead of the middle");
                }
            }
        }
    }
    /** By how many frames the rise of {@code first} (or its turn to either side) comes before that of {@code then}. */
    private static int lead(float[] first, float[] then, boolean either) {
        int best = -99;
        double most = 0;
        for (int late = -15; late <= 15; late++) {
            double sum = 0;
            for (int f = FPS; f + 16 < first.length; f++) {
                float one = first[f] - first[f - 1], other = then[f + late] - then[f + late - 1];
                if (either || one > 0 && other > 0) sum += one * other;
            }
            if (sum > most) { most = sum; best = late; }
        }
        return best;
    }

    /**
     * How deep the organs sink into the body, more than at rest (measured before the squeeze, which keeps inside and outside apart), and their lower halves into the
     * arms: hair gives where it is pressed, but nothing goes through.
     */
    @Test void noOrganGoesThroughTheBodyOrTheArms() throws Exception {
        for (String form : List.of("marisa", "reimu", "patchouli", "chen", "remilia", "flandre")) for (float scale : new float[]{.25f, .62f, 1}) {
            var model = new OfflineModel(assets(), form);
            var hand = new InHand(model, scale, .7f);
            var organ = new boolean[model.bones.length];
            var lower = new boolean[model.bones.length];
            for (int[] chain : hand.limbs.joints()) for (int k = 0; k < chain.length; k++) if (!hand.name(chain[k]).contains("ear")) {
                organ[chain[k]] = true;
                lower[chain[k]] = k >= chain.length / 2;
            }
            var skin = new ArrayList<Integer>();
            var mine = new ArrayList<Integer>();
            for (var raw : model.data.getAsJsonArray("parts")) {
                var p = raw.getAsJsonObject();
                int start = p.get("start").getAsInt(), end = start + p.get("count").getAsInt();
                if (OfflineModel.group(p.get("name").getAsString()).equals("body")) for (int i = start; i < end; i += 3) skin.add(i);
                else for (int i = start; i < end; i += form.equals("patchouli") ? 41 : 5) if (organ[model.bindings[i].first()] || organ[model.bindings[i].second()]) mine.add(i);
            }
            hand.rest();
            model.compose();
            var still = surface(model, skin);
            var rest = new float[mine.size()];
            for (int i = 0; i < rest.length; i++) rest[i] = depth(model, mine.get(i), still);
            float body = 0, arm = 0;
            String where = "";
            for (int f = 0; f < 4 * FPS; f += 7) {
                for (int g = Math.max(0, f - 6); g <= f; g++) hand.step(g, BOLD);
                var surface = surface(model, skin);
                for (int i = 0; i < rest.length; i++) {
                    int v = mine.get(i);
                    float deep = depth(model, v, surface) - rest[i];
                    if (deep > body) { body = deep; where = hand.name(model.bindings[v].first()) + " at frame " + f; }
                    if (!lower[model.bindings[v].first()]) continue;
                    var p = hand.squeeze.warp(hand.frame, new Vector3f(model.skin(v)));
                    for (var box : hand.arms) arm = Math.max(arm, box.depth(p, 0));
                }
            }
            System.out.printf("Struggle %s %.2f: %.2f into the body (%s), lower half %.2f into an arm%n", form, scale, body, where, arm);
            assertTrue(body < .1f, form + " " + scale + " an organ goes " + body + " into the body: " + where);
            // An arm is four to eight units thick at these sizes; a strand is pressed into its top by no more than its own thickness.
            assertTrue(arm < 2.3f, form + " " + scale + " the lower half of an organ goes " + arm + " into an arm");
        }
    }
    private static List<double[]> surface(OfflineModel model, List<Integer> skin) {
        var out = new ArrayList<double[]>();
        for (int i : skin) {
            var t = new double[9];
            for (int c = 0; c < 3; c++) { var q = model.skin(i + c); t[c * 3] = q.x; t[c * 3 + 1] = q.y; t[c * 3 + 2] = q.z; }
            out.add(t);
        }
        return out;
    }
    private static float depth(OfflineModel model, int v, List<double[]> surface) {
        var p = new Vector3f(model.skin(v));
        return (float) HairPenetrationGateTest.depth(p.x, p.y, p.z, surface);
    }

    @Test void limpOnlyTheOrgansHangFromTheirRoots() throws Exception {
        for (String form : List.of("marisa", "reimu", "alice", "chen", "remilia")) {
            var model = new OfflineModel(assets(), form);
            var hand = new InHand(model, 1, 0);
            hand.rest();
            hand.limbs.limp(model.pose);
            for (int i = 0; i < model.pose.length; i++) {
                String bone = model.bones[i].name;
                float side = bone.contains("left") ? -1 : 1;
                var more = new float[9];
                var want = new float[9];
                for (int c = 0; c < 9; c++) more[c] = model.pose[i][c] - model.defaults[i][c];
                if (bone.equals("body_motion")) want[3] = 4;
                if (bone.equals("bow_left") || bone.equals("bow_right") || form.equals("marisa") && bone.equals("hand_right")
                        || form.equals("reimu") && (bone.equals("hand_left") || bone.equals("hand_right"))) { want[3] = 4; want[5] = side * 6; }
                if (bone.equals("predator_wing_left") || bone.equals("predator_wing_right")) want[5] = side * 28;
                if (bone.startsWith("chen_tail_")) want[3] = -22;
                if (bone.startsWith("chen_ear_") && !bone.endsWith("_rim")) { want[3] = 26; want[5] = side * 22; }
                assertArrayEquals(want, more, 1e-4f, form + " " + bone);
            }
        }
    }
}
