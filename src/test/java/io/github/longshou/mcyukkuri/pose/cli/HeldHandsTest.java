package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.pose.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The arms of the one who holds a body never stand in what it wears or lives in, and still lie on the body, in the hold and through a whole struggle. */
class HeldHandsTest {
    private static final HoldFit.Limb LIMB = new HoldFit.Limb(HandArmMath.ARM_HALF, HandArmMath.ARM_HALF, .75f);
    private static final int FPS = 10;

    /** One arm as a box in model units: from {@code back} behind its tip to the tip. */
    private record Box(Vector3f tip, Matrix3f turn, float half, float length) {
        float depth(Vector3f p) {
            float dx = p.x - tip.x, dy = p.y - tip.y, dz = p.z - tip.z;
            float x = dx * turn.m00 + dy * turn.m01 + dz * turn.m02, y = dx * turn.m10 + dy * turn.m11 + dz * turn.m12, z = dx * turn.m20 + dy * turn.m21 + dz * turn.m22;
            return Math.min(Math.min(half - Math.abs(x), half - Math.abs(z)), Math.min(-y, y + length));
        }
    }

    /** One form at one size in the hands, the camera level with it or looking up or down by {@code pitch} degrees. */
    static final class Holding {
        final OfflineModel model;
        final float scale, middle, w, h, d;
        final StruggleLimbs limbs;
        final StruggleLimbs.Held held = new StruggleLimbs.Held(4);
        final SqueezeDeform.Frame frame;
        final RigidParts rigid;
        final HangingCloth cloth;
        final List<int[]> skin = new ArrayList<>(), worn = new ArrayList<>();
        final List<String> wornNames = new ArrayList<>();
        /** Points between the corners of the worn faces (corner, corner, corner, shares), fine for the measure and coarse for the fit. */
        final List<float[]> fine = new ArrayList<>(), together = new ArrayList<>(), bare = new ArrayList<>();
        final Vector3f[] shoulders = new Vector3f[2];
        final Vector3f[] tips = new Vector3f[2];
        final HandTouch.Frame body;
        final HandArmMath.Vec c;
        final Matrix4f toModel;
        final float pitch;
        final float[] drawnPos;
        final int[] drawnStamp;
        int poseStamp;
        SqueezeDeform.State squeeze = SqueezeDeform.State.NONE;

        Holding(OfflineModel model, List<String> accessories, float scale, float pitch) {
            this.model = model; this.scale = scale; this.pitch = (float) Math.toRadians(pitch);
            var low = new Vector3f(Float.MAX_VALUE);
            var high = new Vector3f(-Float.MAX_VALUE);
            for (var raw : model.data.getAsJsonArray("parts")) {
                var p = raw.getAsJsonObject();
                String name = p.get("name").getAsString();
                if (p.has("anatomy") && !p.get("anatomy").getAsString().isEmpty() || name.contains("puff") || name.startsWith("face_")) continue;
                int start = p.get("start").getAsInt(), end = start + p.get("count").getAsInt();
                if (LeashRing.bodySurface(name)) {
                    skin.add(new int[]{start, end});
                    for (int v = start; v < end; v++) { var at = rest(v); low.min(at); high.max(at); }
                    fill(start, end, 1.2f, bare, -1);
                    fill(start, end, 1.2f, together, -1);
                } else if (accessories.stream().anyMatch(name::startsWith)) {
                    fill(start, end, .3f, fine, worn.size());
                    fill(start, end, 1, together, worn.size());
                    worn.add(new int[]{start, end});
                    wornNames.add(name.replaceAll("_?-?\\d+.*", ""));
                }
            }
            middle = (low.y + high.y) / 2;
            float k = scale / 16;
            limbs = new StruggleLimbs(model.id, model.bones, model.vertices, model.bindings, middle, model.restSkin());
            frame = new SqueezeDeform.Frame(Math.max(-low.x, high.x), high.y / 2);
            rigid = model.rigid();
            cloth = HangingCloth.of(model.vertices, worn.stream().map(part -> new int[]{part[0], part[1] - part[0]}).toList(), false, null);
            drawnPos = new float[model.bindings.length * 3];
            drawnStamp = new int[model.bindings.length];
            w = (high.x - low.x) / 2 * k; h = (high.y - low.y) / 2 * k; d = (high.z - low.z) / 2 * k;
            var off = HandArmMath.heldBodyOffset(w, h, this.pitch, scale, false, false);
            // Into the camera's space, which looks down by the pitch.
            float cos = (float) Math.cos(this.pitch), sin = (float) Math.sin(this.pitch);
            c = new HandArmMath.Vec(off.x(), off.y() * cos + off.z() * sin, off.y() * sin - off.z() * cos);
            // Model units to camera: she faces the camera, so x and z are mirrored; then the camera's own tilt.
            var toCamera = new Matrix4f().translation(c.x(), c.y(), c.z()).rotateX(this.pitch).rotateY((float) Math.PI).scale(k).translate(0, -middle, 0);
            toModel = toCamera.invert(new Matrix4f());
            body = new HandTouch.Frame(new Vector3f(0, middle, 0), new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, 1), w / k, h / k, d / k);
        }
        private Vector3f rest(int v) { return new Vector3f(model.vertices[v * 8], model.vertices[v * 8 + 1], model.vertices[v * 8 + 2]); }
        private void fill(int start, int end, float step, List<float[]> out, int part) {
            for (int f = start; f + 2 < end; f += 3) {
                var a = rest(f); var b = rest(f + 1); var e = rest(f + 2);
                int n = Math.max(1, (int) Math.ceil(Math.max(a.distance(b), Math.max(b.distance(e), e.distance(a))) / step));
                for (int i = 0; i <= n; i++) for (int j = 0; j <= n - i; j++) out.add(new float[]{f, 1 - (i + j) / (float) n, i / (float) n, j / (float) n, part});
            }
        }
        void pose(double seconds, SqueezeStruggle.Motion motion, float pressure) {
            for (int i = 0; i < model.pose.length; i++) System.arraycopy(model.defaults[i], 0, model.pose[i], 0, 9);
            squeeze = new SqueezeDeform.State(SqueezeDeform.modeFor(scale), pressure, 0, 0);
            if (motion != null && held.step(seconds, motion, scale, true)) {
                limbs.pose(model.pose, model.world, model.compose, held, squeeze, frame, List.of(), null);
                squeeze = squeeze.wrung(held.wring());
            }
            model.compose();
            if (rigid != null) rigid.pose((v, p) -> RigidPartsTest.carry(model, squeeze, frame, v, p), null);
            poseStamp++;
        }
        private final Vector3f scratchA = new Vector3f(), scratchB = new Vector3f();
        private void vertex(int v, Vector3f out) {
            int o = v * 3;
            if (drawnStamp[v] != poseStamp) {
                if (rigid != null && rigid.holds(v)) rigid.placed(v, out);
                else {
                    out.set(model.skin(v));
                    squeeze.warp(frame, out);
                    if (rigid != null && rigid.houses()) rigid.keep(rest(v), false, out);
                }
                drawnPos[o] = out.x; drawnPos[o + 1] = out.y; drawnPos[o + 2] = out.z;
                drawnStamp[v] = poseStamp;
                return;
            }
            out.set(drawnPos[o], drawnPos[o + 1], drawnPos[o + 2]);
        }
        private Vector3f point(float[] at, Vector3f out) {
            int f = (int) at[0];
            vertex(f, out);
            out.mul(at[1]);
            vertex(f + 1, scratchA);
            out.fma(at[2], scratchA);
            vertex(f + 2, scratchB);
            return out.fma(at[3], scratchB);
        }
        HandTouch.Surface surface(List<float[]> points) {
            var out = new float[points.size() * 3];
            var p = new Vector3f();
            for (int i = 0; i < points.size(); i++) { point(points.get(i), p); out[i * 3] = p.x; out[i * 3 + 1] = p.y; out[i * 3 + 2] = p.z; }
            return new HandTouch.Surface(out, points.size());
        }
        /** The arms where the hold has them without looking at what is drawn. */
        List<Box> plain(float pressure) {
            float k = scale / 16, sin = (float) Math.sin(pitch), cos = (float) Math.cos(pitch);
            var out = new ArrayList<Box>();
            for (var a : HandArmMath.firstPersonInFrame(pressure > 0 ? HandArmMath.Mode.SQUEEZE : HandArmMath.Mode.HOLD, scale, false, c, new HandArmMath.Vec(1, 0, 0),
                    new HandArmMath.Vec(0, cos, sin), new HandArmMath.Vec(0, sin, -cos), w, h, d, pressure, HandArmMath.ARM_HALF, HandArmMath.ARM_HALF)) {
                var b = a.basis();
                var turn = new Matrix3f(b.x().x(), b.x().y(), b.x().z(), b.y().x(), b.y().y(), b.y().z(), b.z().x(), b.z().y(), b.z().z());
                var tip = turn.transform(new Vector3f(0, HandArmMath.ARM_TIP_BLOCKS, 0)).add(a.pivotX(), a.pivotY(), a.pivotZ());
                var home = new Matrix3f();
                for (int i = 0; i < 3; i++) home.setColumn(i, toModel.transformDirection(turn.getColumn(i, new Vector3f())).normalize());
                out.add(new Box(toModel.transformPosition(tip), home, HandArmMath.ARM_HALF / k, .75f / k));
            }
            return out;
        }
        HoldFit.Place[] places;
        List<Box> fitted(float pressure) {
            float k = scale / 16;
            var limb = new HoldFit.Limb(LIMB.halfX() / k, LIMB.halfZ() / k, LIMB.length() / k);
            var skin = surface(bare);
            var all = surface(together);
            boolean two = HandArmMath.twoHands(HandArmMath.Mode.HOLD, scale);
            var out = new ArrayList<Box>();
            if (places == null) places = new HoldFit.Place[2];
            var covered = limbs.covered(cloth);
            var root = covered == null ? null : new Vector3f(covered.x, covered.y, covered.z);
            for (int i = 0; i < (two ? 2 : 1); i++) {
                float side = i == 0 ? -1 : 1;
                // The right hand is on the side of the model's -X: she faces the holder.
                var shoulder = toModel.transformPosition(two ? new Vector3f(-side * .48f, -.42f, -.08f) : new Vector3f(.3f, c.y() - .8f, c.z()));
                if (places[i] == null) places[i] = two ? HoldFit.place(skin, all, body, side, shoulder, limb, root, covered == null ? 0 : covered.w) : HoldFit.Place.UNDER;
                float low = HoldFit.low(pressure);
                var arm = HoldFit.lay(all, body, places[i], low, side, shoulder, limb);
                gap = Math.max(gap, arm.rise() - HoldFit.lay(skin, body, places[i], low, side, shoulder, limb).rise());
                out.add(new Box(arm.tip(), arm.turn(), limb.halfX(), limb.length()));
            }
            return out;
        }
        /** The same as {@link StruggleLimbs} takes them from the hold. */
        List<StruggleLimbs.ArmBox> arms(float pressure) {
            float k = scale / 16;
            return fitted(pressure).stream().map(box -> new StruggleLimbs.ArmBox(new Vector3f(box.tip).fma(-HandArmMath.ARM_TIP_BLOCKS / k, box.turn.getColumn(1, new Vector3f())), box.turn, box.half,
                    HandArmMath.ARM_TIP_BLOCKS / k, box.half)).toList();
        }
        float gap;
        /** The deepest point of every worn thing in the arms, by its name. */
        void measure(List<Box> arms, TreeMap<String, Float> worst) {
            var p = new Vector3f();
            for (var at : fine) {
                point(at, p);
                for (var arm : arms) {
                    float deep = arm.depth(p);
                    if (deep > .02f) worst.merge(wornNames.get((int) at[4]), deep, Math::max);
                }
            }
        }
    }

    private static final java.util.Map<String, List<String>> ACCESSORIES = new java.util.concurrent.ConcurrentHashMap<>();
    private static com.google.gson.JsonObject livingVariants, subspeciesMap;
    static List<String> accessories(String form) throws Exception {
        var cached = ACCESSORIES.get(form);
        if (cached != null) return cached;
        com.google.gson.JsonObject row;
        synchronized (ACCESSORIES) {
            if (livingVariants == null) livingVariants = OfflineModel.read(RigidPartsTest.assets().resolve("yukkuri_presentation/living.json")).getAsJsonObject("variants");
            row = livingVariants.getAsJsonObject(form);
            if (row == null) {
                if (subspeciesMap == null) subspeciesMap = OfflineModel.read(RigidPartsTest.assets().resolve("yukkuri_presentation/subspecies.json"));
                row = subspeciesMap.getAsJsonObject(form);
            }
        }
        var out = new ArrayList<String>();
        if (row != null) for (String key : List.of("accessory_prefixes", "accessoryPrefixes", "accessory")) if (row.has(key)) for (var each : row.getAsJsonArray(key)) out.add(each.getAsString());
        ACCESSORIES.put(form, out);
        return out;
    }

    @Test void theHandsStayOutOfWhatIsWorn() throws Exception {
        var forms = new ArrayList<String>(StruggleLimbsTest.forms());
        var only = System.getProperty("heldhands.forms");
        if (only != null) forms.retainAll(List.of(only.split(",")));
        var motion = new SqueezeStruggle.Motion(1, false, true);
        var bad = new ArrayList<String>();
        forms.parallelStream().forEach(form -> {
            try {
                var worn = accessories(form);
                assertFalse(worn.isEmpty(), form + " has no headwear listed");
                // -Dheldhands.full=true: every size and pitch; the two hardest otherwise.
                boolean full = Boolean.getBoolean("heldhands.full");
                for (float scale : full ? new float[]{.28f, .45f, .7f, 1} : new float[]{.28f, .45f, 1}) for (float pitch : full ? new float[]{-20, 0, 35} : new float[]{scale == 1 ? 0 : 35}) {
                    var before = new TreeMap<String, Float>();
                    var after = new TreeMap<String, Float>();
                    var holding = new Holding(new OfflineModel(RigidPartsTest.assets(), form), worn, scale, pitch);
                    for (float pressure : new float[]{0, .35f, .7f, 1}) {
                        holding.pose(0, null, pressure);
                        holding.measure(holding.plain(pressure), before);
                        holding.measure(holding.fitted(pressure), after);
                    }
                    if (pitch == 0) for (int f = 0; f < 4 * FPS; f += full ? 1 : 4) {
                        holding.pose(f / (double) FPS, motion, .8f);
                        holding.measure(holding.plain(.8f), before);
                        holding.measure(holding.fitted(.8f), after);
                    }
                    String line = String.format("Held %s %.2f pitch %.0f: before %s | after %s | gap %.2f | %s", form, scale, pitch, show(before), show(after), holding.gap,
                            java.util.Arrays.toString(holding.places));
                    synchronized (bad) {
                        if (full) System.out.println(line);
                        if (holding.gap > 1.2f || after.values().stream().anyMatch(deep -> deep > .12f)) bad.add(line);
                    }
                }
            } catch (Exception error) { throw new RuntimeException(form, error); }
        });
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }
    private static String show(TreeMap<String, Float> worst) {
        var out = new StringBuilder("{");
        worst.forEach((name, deep) -> out.append(String.format("%s %.2f ", name, deep)));
        return out.append('}').toString();
    }
}
