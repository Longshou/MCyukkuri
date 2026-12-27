package io.github.longshou.mcyukkuri.client;

import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.pose.Compose;
import io.github.longshou.mcyukkuri.pose.Rig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What Chen's ears and tails say: a layer of joint angles over whatever clip plays, from the feeling the body shows (its synced face, or
 * a clip that is a state of its own such as sleep). The states and all their numbers are chen_body_language.json. One {@link Motion} per
 * drawn body eases from state to state and keeps the swing going through a change. Pure: no game state, so an offline picture can run it.
 */
final class ChenBodyLanguage {
    /** The numbers of a state, in the names of the table. */
    private enum Dial { EAR_OUT, EAR_BACK, EAR_TURN, EAR_SCAN, TWITCH, TAIL_ROOT, TAIL_MID, TAIL_TIP, TAIL_OUT, WRAP, SWAY, BOB, BEAT, SNAP, SHAKE }
    private static final int DIALS = Dial.values().length;
    private record State(float ease, float[] weak, float[] strong) {}
    private record Table(Map<String, State> states, Map<String, String> clips, Map<String, String> tags, Map<String, String> families,
                         Map<String, Map<String, Float>> nature, Set<String> keepsTails, JsonObject forms, float halfWidth, float halfDepth, float centre, float corner) {}
    /** A feeling to show and how strong it is (0..1). */
    record Feeling(String state, float strength) {}

    /** A longer gap between two frames (unseen, paused) starts afresh in the state instead of easing into it. */
    private static final float RESTART = .5f;
    /** An ear flick: its length in seconds and how far it goes (degrees). */
    private static final float FLICK = .24f, FLICK_DEGREES = 17;
    /** The swing runs down the tail: the tip is this share of a beat behind the root, which swings this share of the tip's way. */
    private static final float LAG = .45f, ROOT_SHARE = .5f;
    /** Each individual feels a little more or less and swings a little faster or slower than another. */
    private static final float OWN = .15f;
    private static final float TREMBLE_HZ = 10;

    private static Table table;

    static void load(JsonObject json) {
        var states = new HashMap<String, State>();
        json.getAsJsonObject("states").asMap().forEach((id, value) -> {
            var row = value.getAsJsonObject();
            float[] weak = new float[DIALS], strong = new float[DIALS];
            for (var dial : Dial.values()) {
                var pair = Rig.floats(row.getAsJsonArray(dial.name().toLowerCase(Locale.ROOT)));
                weak[dial.ordinal()] = pair[0];
                strong[dial.ordinal()] = pair[1];
            }
            states.put(id, new State(row.get("ease").getAsFloat(), weak, strong));
        });
        var keeps = new HashSet<String>();
        json.getAsJsonArray("keeps_tails").forEach(id -> keeps.add(id.getAsString()));
        var nature = new HashMap<String, Map<String, Float>>();
        json.getAsJsonObject("nature").asMap().forEach((word, value) -> {
            var shifts = new HashMap<String, Float>();
            value.getAsJsonObject().asMap().forEach((state, shift) -> shifts.put(state, shift.getAsFloat()));
            nature.put(word, shifts);
        });
        var body = json.getAsJsonObject("body");
        table = new Table(states, words(json, "clips"), words(json, "tags"), words(json, "families"), nature, keeps, json.getAsJsonObject("forms"),
                body.get("half_width").getAsFloat(), body.get("half_depth").getAsFloat(), body.get("centre").getAsFloat(), body.get("corner").getAsFloat());
    }
    private static Map<String, String> words(JsonObject json, String key) {
        var result = new HashMap<String, String>();
        json.getAsJsonObject(key).asMap().forEach((name, state) -> result.put(name, state.getAsString()));
        return result;
    }

    /** What a body of this nature (its character words) says that plays this clip with a face of this family, tags and intensity (0-4). */
    static Feeling feeling(String clip, String family, List<String> tags, int intensity, List<String> nature) {
        String state = table.clips.get(clip);
        for (var tag : tags) if (state == null) state = table.tags.get(tag);
        if (state == null) state = table.families.getOrDefault(family, "calm");
        float strength = Math.clamp(intensity / 3f, .3f, 1);
        for (var word : nature) strength += table.nature.getOrDefault(word, Map.of()).getOrDefault(state, 0f);
        return new Feeling(state, strength);
    }

    private final int[] ears = new int[2];
    private final Tail[] tails = new Tail[2];
    private final Set<Integer> tailBones = new HashSet<>();
    private final float gain, raise;
    /** Seconds each dial takes over the ease of its state: the root of the tail follows a feeling first, the tip last. */
    private final float[] late = new float[DIALS];

    /** The joints of one tail from its root, and for each the length, elevation and outward heading (degrees) of the piece behind it at rest. */
    private record Tail(int[] bones, float[] length, float[] rise, float[] heading, float x, float y, float z, float thick, float inward) {}

    private ChenBodyLanguage(Rig.Bone[] bones, JsonObject form) {
        gain = form.get("gain").getAsFloat();
        raise = form.get("raise").getAsFloat();
        float weight = form.get("weight").getAsFloat();
        for (var dial : Dial.values()) late[dial.ordinal()] = switch (dial) {
            case TAIL_ROOT, TAIL_OUT -> .5f * weight;
            case TAIL_MID, WRAP, SWAY, BOB -> weight;
            case TAIL_TIP -> 1.5f * weight;
            default -> 0;
        };
        for (int side = 0; side < 2; side++) {
            String name = side == 0 ? "left" : "right";
            var chain = new ArrayList<Integer>();
            for (int i = 0; i < bones.length; i++) {
                if (bones[i].name.equals("chen_ear_" + name)) ears[side] = i;
                if (bones[i].name.startsWith("chen_tail_" + name)) chain.add(i);
            }
            tailBones.addAll(chain);
            int n = chain.size();
            float sign = side == 0 ? -1 : 1;
            float[] length = new float[n], rise = new float[n], heading = new float[n];
            var d = new Vector3f(0, 0, 2.6f);   // a puff tail is one piece straight behind its root
            for (int k = 0; k < n; k++) {
                var at = bones[chain.get(k)];
                if (k + 1 < n) d.set(bones[chain.get(k + 1)].x - at.x, bones[chain.get(k + 1)].y - at.y, bones[chain.get(k + 1)].z - at.z);
                length[k] = d.length();
                rise[k] = (float) Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
                heading[k] = (float) Math.toDegrees(Math.atan2(sign * d.x, d.z));
            }
            var root = bones[chain.getFirst()];
            tails[side] = new Tail(chain.stream().mapToInt(i -> i).toArray(), length, rise, heading, sign * root.x, root.y, root.z,
                    form.get("thick").getAsFloat(), form.get("inward").getAsFloat());
        }
    }

    /** The layer of this form, or null for one that is no Chen. */
    static ChenBodyLanguage of(String id, Rig.Bone[] bones) {
        var form = table == null ? null : table.forms.getAsJsonObject(id);
        return form == null ? null : new ChenBodyLanguage(bones, form);
    }

    boolean tailBone(int bone) { return tailBones.contains(bone); }
    /** Whether the table leaves the tails to this clip though it does not key them. */
    static boolean keepsTails(String clip) { return table.keepsTails.contains(clip); }

    /** One body's ears and tails between two frames. */
    static final class Motion {
        private final float[] now = new float[DIALS], speed = new float[DIALS];
        private final float[] phase = new float[2], pace = new float[2], untilFlick = new float[2], flick = {FLICK, FLICK}, free = {1, 1};
        private final float felt, scanPace;
        private final int seed;
        private float scan, clock;
        private double time = Double.NaN;
        private int flicks;
        /** Degrees over the clip for every joint (bone, x, y, z), and the clip's own angles while the layer lies on them. */
        private final float[][] ear = new float[2][3], clipEar = new float[2][3];
        private float[][][] tail, clipTail;

        Motion(int seed) {
            this.seed = seed;
            felt = OWN * noise(1);
            float own = 1 + OWN * noise(2);
            // The two tails are never in step: one always swings a good deal slower.
            int slow = noise(3) > 0 ? 1 : 0;
            pace[slow] = own * (.78f + .06f * noise(4));
            pace[1 - slow] = own;
            scanPace = .55f * own;
            for (int side = 0; side < 2; side++) { phase[side] = 8 + 4 * noise(5 + side); untilFlick[side] = .5f + .5f * noise(7 + side); }
        }

        /** A number from -1 to 1 that is always the same for this body and index. */
        private float noise(int index) {
            int h = seed * 0x9E3779B9 ^ index * 0x85EBCA6B;
            h = (h ^ h >>> 15) * 0xC2B2AE35;
            h ^= h >>> 13;
            return (h & 0xFFFF) / 32767.5f - 1;
        }

        /** One swing a unit, to one side and to the other, never quite as far twice; a snapped one is over early and then waits. */
        private float swing(float at, float snap, int channel) {
            int beat = (int) Math.floor(at);
            float u = Math.min(1, (at - beat) / (1 - .62f * snap));
            u = u * u * (3 - 2 * u);
            float from = reach(beat - 1, snap, channel), to = reach(beat, snap, channel);
            return from + (to - from) * u;
        }
        private float reach(int beat, float snap, int channel) {
            float uneven = .2f + .45f * snap;
            return ((beat & 1) == 0 ? 1 : -1) * (1 - uneven * (.5f + .5f * noise(1000 + 4 * beat + channel)));
        }
        private float get(Dial dial) { return now[dial.ordinal()]; }
    }

    /**
     * Moves {@code motion} on to {@code time} (seconds) showing {@code feeling}; a tail that is not free (the clip moves it, a child sits
     * on it) goes back to what the clip gives it.
     */
    void step(Motion m, double time, Feeling feeling, boolean leftFree, boolean rightFree) {
        float dt = (float) (time - m.time);
        boolean fresh = !(dt <= RESTART && dt >= -RESTART);
        if (!fresh && dt <= 0) return;   // drawn twice in one frame
        m.time = time;
        var state = table.states.get(feeling.state);
        float strength = Math.clamp(feeling.strength + m.felt, 0, 1);
        for (int i = 0; i < DIALS; i++) {
            float want = state.weak[i] + (state.strong[i] - state.weak[i]) * strength;
            if (fresh) { m.now[i] = want; m.speed[i] = 0; continue; }
            // A critically damped spring: starts and ends softly and never swings past the state it goes to.
            float w = 4.7f / (state.ease + late[i]), off = m.now[i] - want, push = m.speed[i] + w * off, fade = (float) Math.exp(-w * dt);
            m.now[i] = want + (off + push * dt) * fade;
            m.speed[i] = (m.speed[i] - w * push * dt) * fade;
        }
        for (int side = 0; side < 2; side++) {
            float to = (side == 0 ? leftFree : rightFree) ? 1 : 0;
            m.free[side] = fresh ? to : m.free[side] + Math.clamp(to - m.free[side], -5 * dt, 5 * dt);
        }
        float step = fresh ? 0 : dt;
        m.clock += step;
        m.scan += step * m.scanPace;
        for (int side = 0; side < 2; side++) {
            m.phase[side] += step * m.pace[side] / Math.max(.1f, m.get(Dial.BEAT));
            m.flick[side] += step;
            m.untilFlick[side] -= step * m.get(Dial.TWITCH);
            if (m.untilFlick[side] <= 0) { m.flick[side] = 0; m.untilFlick[side] = 1 + .7f * m.noise(100 + m.flicks++); }
            ear(m, side);
            tail(m, side);
        }
    }

    /** Stiff with cold: the ears and tails stay as they are. */
    void hold(Motion m, double time, Feeling feeling) {
        if (Double.isNaN(m.time)) step(m, time, feeling, true, true);
        else m.time = time;
    }

    private static float tremble(Motion m, float at) { return m.get(Dial.SHAKE) * (float) Math.sin(m.clock * TREMBLE_HZ * 2 * Math.PI + at); }

    private void ear(Motion m, int side) {
        float sign = side == 0 ? -1 : 1, flick = 0;
        if (m.flick[side] < FLICK) flick = FLICK_DEGREES * Math.abs((float) Math.sin(m.flick[side] / FLICK * 2 * Math.PI)) * (1 - .4f * m.flick[side] / FLICK);
        // Each ear swivels after its own sound; the one leads, the other follows or stays.
        float scan = m.get(Dial.EAR_SCAN) * m.swing(m.scan + side * .37f, .7f, 2 + side);
        m.ear[side][0] = m.get(Dial.EAR_BACK) + .4f * flick;
        m.ear[side][1] = -sign * (m.get(Dial.EAR_TURN) + scan);
        m.ear[side][2] = -sign * (m.get(Dial.EAR_OUT) + flick + tremble(m, side * 2));
    }

    private void tail(Motion m, int side) {
        var tail = tails[side];
        int n = tail.bones.length;
        if (m.tail == null) { m.tail = new float[2][n][3]; m.clipTail = new float[2][n][3]; }
        float sign = side == 0 ? -1 : 1, snap = m.get(Dial.SNAP), wrap = m.get(Dial.WRAP), x = tail.x, y = tail.y, z = tail.z;
        Quaternionf above = new Quaternionf(), turn = new Quaternionf(), local = new Quaternionf();
        var angles = new Vector3f();
        for (int k = 0; k < n; k++) {
            float u = n == 1 ? .5f : k / (n - 1f), share = ROOT_SHARE + (1 - ROOT_SHARE) * u, at = m.phase[side] - LAG * u;
            float lift = u < .5f ? mix(m.get(Dial.TAIL_ROOT), m.get(Dial.TAIL_MID), 2 * u) : mix(m.get(Dial.TAIL_MID), m.get(Dial.TAIL_TIP), 2 * u - 1);
            float rise = tail.rise[k] + (lift > 0 ? raise : gain) * lift + gain * (share * m.get(Dial.BOB) * m.swing(at * 1.3f + .4f, snap, side)) + tremble(m, u * 5 + side * 2);
            float heading = tail.heading[k] + Math.max(-tail.inward, gain * (m.get(Dial.TAIL_OUT) + share * m.get(Dial.SWAY) * m.swing(at, snap, side) * sign));
            float flat = tail.length[k] * (float) Math.cos(rise * Compose.DEGREES);
            if (wrap > .001f) heading = mix(heading, round(x, z, Math.max(flat, .3f * tail.length[k])), wrap);
            // On the ground it lies: a piece never goes lower than the tail is thick.
            float low = (float) Math.toDegrees(Math.asin(Math.clamp((tail.thick - y) / tail.length[k], -1, 1)));
            rise = Math.clamp(Math.max(rise, low), -80, 170);
            float run = tail.length[k] * (float) Math.cos(rise * Compose.DEGREES), way = heading * Compose.DEGREES;
            x += run * (float) Math.sin(way); z += run * (float) Math.cos(way); y += tail.length[k] * (float) Math.sin(rise * Compose.DEGREES);
            // From the rest direction to this one, then what is left of it after the joint above.
            turn.identity().rotateY(sign * heading * Compose.DEGREES).rotateX((tail.rise[k] - rise) * Compose.DEGREES).rotateY(-sign * tail.heading[k] * Compose.DEGREES);
            above.conjugate(local).mul(turn).getEulerAnglesZYX(angles);
            m.tail[side][k][0] = angles.x / Compose.DEGREES * m.free[side];
            m.tail[side][k][1] = angles.y / Compose.DEGREES * m.free[side];
            m.tail[side][k][2] = angles.z / Compose.DEGREES * m.free[side];
            above.set(turn);
        }
    }

    /** The heading (degrees outward from straight back, past 90 toward the face) of a piece this long that follows the outline of the body from here. */
    private float round(float x, float z, float length) {
        float a = (float) Math.atan2(Math.max(x, 0) / table.halfWidth, (z - table.centre) / table.halfDepth), px = x, pz = z;
        for (int i = 0; i < 60; i++) {
            a += .04f;
            float s = (float) Math.sin(a), c = (float) Math.cos(a);
            float r = (float) Math.pow(Math.pow(Math.abs(s), table.corner) + Math.pow(Math.abs(c), table.corner), -1 / table.corner);
            px = r * s * table.halfWidth;
            pz = table.centre + r * c * table.halfDepth;
            if (Math.hypot(px - x, pz - z) >= length) break;
        }
        float heading = (float) Math.toDegrees(Math.atan2(px - x, pz - z));
        return heading < -60 ? heading + 360 : heading;
    }

    private static float mix(float a, float b, float t) { return a + (b - a) * t; }

    /** Lays the angles over the sampled pose. */
    void lay(Motion m, float[][] pose) {
        for (int side = 0; side < 2; side++) {
            lay(pose[ears[side]], m.ear[side], m.clipEar[side]);
            for (int k = 0; k < tails[side].bones.length; k++) lay(pose[tails[side].bones[k]], m.tail[side][k], m.clipTail[side][k]);
        }
    }
    private static void lay(float[] joint, float[] add, float[] clip) {
        System.arraycopy(joint, 3, clip, 0, 3);
        for (int i = 0; i < 3; i++) joint[3 + i] += add[i];
    }
    /** Takes them off again, so the pose is the clip's own. */
    void lift(Motion m, float[][] pose) {
        for (int side = 0; side < 2; side++) {
            System.arraycopy(m.clipEar[side], 0, pose[ears[side]], 3, 3);
            for (int k = 0; k < tails[side].bones.length; k++) System.arraycopy(m.clipTail[side][k], 0, pose[tails[side].bones[k]], 3, 3);
        }
    }
}
