package io.github.longshou.mcyukkuri.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.pose.Compose;
import io.github.longshou.mcyukkuri.pose.HairSim;
import io.github.longshou.mcyukkuri.pose.Rig;
import io.github.longshou.mcyukkuri.pose.Skin;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What Chen's ears and tails say: the muscles' part of it, laid over whatever clip plays. A feeling (from the synced face, or a clip that is a
 * state of its own such as sleep) is a posture that the joints go to from the root out, the tip last. In it she makes a move now and then: an ear
 * flicks, a tail draws a slow S or lashes once and lies still. Moves come at uneven times and in uneven sizes; one side begins, the other
 * answers late or not at all. Nothing here goes round by itself. Weight is not here either: {@link HairSim} with {@link #TAIL} and
 * {@link #EAR} takes this pose as the one the joints pull toward, so steps, turns and trembling of the body run out through the tips.
 * All numbers of the states are in chen_body_language.json. Pure: no game state, so an offline picture can run it.
 */
final class ChenBodyLanguage {
    /** A tail is held up by muscle: springy, looser toward the tip, and it feels most of what the body does. */
    static final HairSim.Profile TAIL = new HairSim.Profile(
            new float[]{7.5f, 6.5f, 5.5f, 4.8f, 4.2f, 3.6f, 3.2f}, new float[]{.95f, .85f, .75f, .65f, .6f, .55f, .5f},
            new float[]{40, 45, 50, 55, 60, 65, 70}, new float[]{0}, .8f, 1, 0, 0, 99, .5f, .35f, 0, .05f, .6f);
    /** An ear is gristle: stiff at its foot, its tip gives a little. */
    static final HairSim.Profile EAR = new HairSim.Profile(
            new float[]{12, 9, 7, 5.5f}, new float[]{1, .7f, .55f, .45f}, new float[]{20, 25, 35, 45}, new float[]{0}, .5f, 1, 0, 0, 99, 0, 0, 1, 0, .8f);

    /** Her earring hangs by its own weight from where it goes through the ear. */
    static final HairSim.Profile EARRING = new HairSim.Profile(
            new float[]{1.6f}, new float[]{.35f}, new float[]{75}, new float[]{0}, 1, 1, 0, 0, 99, 0, 0, 0, 1, 1);

    /** The muscles of an ear: laid back, opening turned outward, folded down to the side, the bend of each joint along it (rolling it in, minus: out) and its outer rim, likewise. */
    private static final int BACK = 0, TURN = 1, OUT = 2, CURL = 3, RIM = 6, EAR_MUSCLES = 7;
    /** What the joints and the rim of the right ear turn about (axes() of body-standard/features/chen-ear/author.py). */
    private static final Vector3f BEND = new Vector3f(-0.5702f, 0.7386f, -0.3597f), RIM_BEND = new Vector3f(0.5000f, 0.8640f, -0.0600f);

    private enum Move { FLICK, SWIVEL, OPEN, PRESS, ROLL, SWEEP, LASH, HOOK, TWITCH, SLACKEN }
    /** One kind of move of a state: how often against the others, its size (degrees; a share for OPEN and PRESS) and its seconds, both as a range. */
    private record Habit(Move move, float weight, float small, float large, float quick, float slow) {}
    /** What the ears or the tails do in a state: seconds of rest between two moves, the chance that the other side answers, the moves. */
    private record Voice(float shortRest, float longRest, float answer, List<Habit> habits) {}
    /** Tails are given at their root, a third, two thirds and their tip: rise over the ground, lean to the side both go to, lean apart. */
    private record State(float ease, float[] ear, float[] rise, float[] side, float[] apart, float wrap, float earWander, float tailWander, Voice ears, Voice tails) {}
    private record Table(Map<String, State> states, Map<String, String> clips, Map<String, String> tags, Map<String, String> families,
                         Map<String, Map<String, Float>> nature, Set<String> keepsTails, JsonObject forms, float halfWidth, float halfDepth, float centre, float corner) {}
    /** A feeling to show and how strong it is (0..1). */
    record Feeling(String state, float strength) {}

    /** A longer gap between two frames (unseen, paused) starts afresh in the state instead of easing into it. */
    private static final float RESTART = .5f;
    /** Each individual feels a little more or less than another. */
    private static final float OWN = .15f;
    /** Seconds a move takes to run from the root of a tail to its tip, as a share of its own length. */
    private static final float RUN = .5f;

    private static Table table;

    static void load(JsonObject json) {
        var states = new HashMap<String, State>();
        json.getAsJsonObject("states").asMap().forEach((id, value) -> {
            var row = value.getAsJsonObject();
            states.put(id, new State(row.get("ease").getAsFloat(), numbers(row, "ear"), numbers(row, "tail_rise"), numbers(row, "tail_side"),
                    numbers(row, "tail_apart"), row.get("wrap").getAsFloat(), row.get("ear_wander").getAsFloat(), row.get("tail_wander").getAsFloat(),
                    voice(row.getAsJsonObject("ears")), voice(row.getAsJsonObject("tails"))));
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
    private static float[] numbers(JsonObject row, String key) { return Rig.floats(row.getAsJsonArray(key)); }
    private static Voice voice(JsonObject row) {
        var habits = new ArrayList<Habit>();
        row.getAsJsonObject("moves").asMap().forEach((name, value) -> {
            float[] n = Rig.floats((JsonArray) value);
            habits.add(new Habit(Move.valueOf(name.toUpperCase(Locale.ROOT)), n[0], n[1], n[2], n[3], n[4]));
        });
        float[] rest = numbers(row, "rest");
        return new Voice(rest[0], rest[1], row.get("answer").getAsFloat(), List.copyOf(habits));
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
        if (!table.states.containsKey(state)) state = "calm";
        float strength = Math.clamp(intensity / 3f, .3f, 1);
        for (var word : nature) strength += table.nature.getOrDefault(word, Map.of()).getOrDefault(state, 0f);
        return new Feeling(state, strength);
    }

    private final Ear[] ears = new Ear[2];
    private final Tail[] tails = new Tail[2];
    private final Set<Integer> tailBones = new HashSet<>();

    /** The bones of an ear from its foot. */
    private record Ear(int[] bones) {}
    /** The joints of one tail from its root, and the length and direction of the piece behind each at rest. */
    private record Tail(int[] bones, float[] length, Vector3f[] rest, float x, float y, float z, float thick) {}

    private ChenBodyLanguage(Rig.Bone[] bones, JsonObject form) {
        for (int side = 0; side < 2; side++) {
            String name = side == 0 ? "left" : "right";
            ears[side] = new Ear(chain(bones, "chen_ear_" + name));
            int[] chain = chain(bones, "chen_tail_" + name);
            if (form.has("pieces")) chain = Arrays.copyOf(chain, form.get("pieces").getAsInt());
            for (int bone : chain) tailBones.add(bone);
            int n = chain.length;
            var length = new float[n];
            var rest = new Vector3f[n];
            var d = new Vector3f(0, 0, 2.6f);   // a puff tail is one piece straight behind its root
            for (int k = 0; k < n; k++) {
                var at = bones[chain[k]];
                if (k + 1 < n) d.set(bones[chain[k + 1]].x - at.x, bones[chain[k + 1]].y - at.y, bones[chain[k + 1]].z - at.z);
                length[k] = d.length();
                rest[k] = new Vector3f(d).normalize();
            }
            var root = bones[chain[0]];
            tails[side] = new Tail(chain, length, rest, root.x, root.y, root.z, form.get("thick").getAsFloat());
        }
    }
    private static int[] chain(Rig.Bone[] bones, String name) {
        var chain = new ArrayList<Integer>();
        for (int i = 0; i < bones.length; i++) if (bones[i].name.startsWith(name)) chain.add(i);
        return chain.stream().mapToInt(i -> i).toArray();
    }

    /** The layer of this form, or null for one that is no Chen. */
    static ChenBodyLanguage of(String id, Rig.Bone[] bones) {
        var form = table == null ? null : table.forms.getAsJsonObject(id);
        return form == null ? null : new ChenBodyLanguage(bones, form);
    }

    /** Which of {@link #weight} moves the tails. */
    static final int TAILS = 0;
    /** The weight of her tails, her ears and the ring that hangs on one of them, in the order they are to be moved. */
    HairSim[] weight(String id, Rig.Bone[] bones, float[] rest, Skin.Binding[] bindings, String[] names, int[] starts, int[] counts) {
        // The rim of an ear (its last bone) is no part of the chain from the foot to the tip.
        var along = List.of(Arrays.copyOf(ears[0].bones, 4), Arrays.copyOf(ears[1].bones, 4));
        return new HairSim[]{
                HairSim.of(id, TAIL, List.of(tails[0].bones, tails[1].bones), bones, rest, bindings, names, starts, counts),
                HairSim.of(id, EAR, along, bones, rest, bindings, names, starts, counts),
                HairSim.of(id, EARRING, List.of(chain(bones, "chen_earring")), bones, rest, bindings, names, starts, counts)};
    }
    boolean tailBone(int bone) { return tailBones.contains(bone); }
    /** Whether the table leaves the tails to this clip though it does not key them. */
    static boolean keepsTails(String clip) { return table.keepsTails.contains(clip); }

    /** A move under way on one side; {@code sign} is the side a tail goes to. */
    private record Act(Move move, int side, double from, float seconds, float size, float sign) {}

    /** One body's ears and tails between two frames. */
    static final class Motion {
        private final Random chance;
        private final float felt;
        /** The side (-1 left, 1 right) to which she lays both tails. */
        private final float hand;
        private final List<Act> acts = new ArrayList<>();
        private final double[] untilMove = new double[2], untilWander = new double[4];
        private String state = "";
        private double time = Double.NaN;
        private float strength;
        /** Muscles: where they are, how fast they move, and how the posture has shifted lately. */
        private final float[][] ear = new float[2][EAR_MUSCLES], earSpeed = new float[2][EAR_MUSCLES], earShift = new float[2][EAR_MUSCLES];
        private float[][] rise, side, riseSpeed, sideSpeed;
        private final float[][] tailShift = new float[2][5];
        /** The side a tail was last thrown to, and until when it is thrown rather than carried. */
        private final float[] thrown = new float[2];
        private final double[] throwing = {-9, -9};
        private final float[] free = {1, 1};
        /** Degrees over the clip for every joint, and the clip's own angles while the layer lies on them. */
        private float[][][] angles, clip;

        Motion(int seed) {
            chance = new Random(seed * 0x9E3779B97F4A7C15L);
            felt = OWN * (2 * chance.nextFloat() - 1);
            hand = chance.nextBoolean() ? 1 : -1;
        }
        private float between(float low, float high) { return low + (high - low) * chance.nextFloat(); }
        private float either() { return chance.nextBoolean() ? 1 : -1; }
        /** Mostly short, now and then long. */
        private float rest(Voice voice) { float u = chance.nextFloat(); return voice.shortRest + (voice.longRest - voice.shortRest) * u * u; }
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
        m.strength = Math.clamp(feeling.strength + m.felt, .25f, 1);
        if (fresh) m.acts.clear();
        if (!feeling.state.equals(m.state)) {
            m.state = feeling.state;
            // The posture comes first; the first move waits until it is there.
            for (int voice = 0; voice < 2; voice++) { m.untilMove[voice] = time + state.ease * 2 + m.between(.2f, 1); }
            for (int one = 0; one < 4; one++) m.untilWander[one] = time + state.ease + m.between(.3f, 1.6f);
            for (int side = 0; side < 2; side++) { m.thrown[side] = 0; Arrays.fill(m.earShift[side], 0); Arrays.fill(m.tailShift[side], 0); }
        }
        speak(m, state, time);
        for (int side = 0; side < 2; side++) {
            float to = (side == 0 ? leftFree : rightFree) ? 1 : 0;
            m.free[side] = fresh ? to : m.free[side] + Math.clamp(to - m.free[side], -5 * dt, 5 * dt);
        }
        if (m.angles == null) {
            m.angles = new float[4][][];
            m.clip = new float[4][][];
            m.rise = new float[2][]; m.side = new float[2][]; m.riseSpeed = new float[2][]; m.sideSpeed = new float[2][];
            for (int side = 0; side < 2; side++) {
                int n = tails[side].bones.length;
                m.rise[side] = new float[n]; m.side[side] = new float[n]; m.riseSpeed[side] = new float[n]; m.sideSpeed[side] = new float[n];
                m.angles[side] = new float[ears[side].bones.length][3]; m.clip[side] = new float[ears[side].bones.length][3];
                m.angles[2 + side] = new float[n][3]; m.clip[2 + side] = new float[n][3];
            }
        }
        for (int side = 0; side < 2; side++) {
            ear(m, state, side, time, fresh ? -1 : dt);
            tail(m, state, side, time, fresh ? -1 : dt);
        }
    }

    /** Stiff with cold: the ears and tails stay as they are. */
    void hold(Motion m, double time, Feeling feeling) {
        if (Double.isNaN(m.time)) step(m, time, feeling, true, true);
        else m.time = time;
    }

    /** Begins the next moves, and shifts the posture a little when it has been the same for a while. */
    private void speak(Motion m, State state, double time) {
        m.acts.removeIf(act -> time > act.from + act.seconds * (1 + RUN));
        for (int one = 0; one < 4; one++) if (time >= m.untilWander[one]) {
            m.untilWander[one] = time + m.between(.7f, 3.2f);
            float[] shift = one < 2 ? m.earShift[one] : m.tailShift[one - 2];
            for (int i = 0; i < shift.length; i++) shift[i] = (one < 2 ? state.earWander : state.tailWander) * (m.chance.nextFloat() + m.chance.nextFloat() - 1) * (one < 2 && i == TURN ? .5f : 1);
        }
        for (int voice = 0; voice < 2; voice++) {
            var says = voice == 0 ? state.ears : state.tails;
            if (time < m.untilMove[voice] || says.habits.isEmpty()) continue;
            float draw = m.chance.nextFloat() * (float) says.habits.stream().mapToDouble(Habit::weight).sum();
            var habit = says.habits.getLast();
            for (var h : says.habits) if ((draw -= h.weight) < 0) { habit = h; break; }
            int side = m.chance.nextInt(2);
            float seconds = m.between(habit.quick, habit.slow), size = m.between(habit.small, habit.large);
            double end = begin(m, habit.move, side, time, seconds, size);
            if (m.chance.nextFloat() < says.answer)
                end = Math.max(end, begin(m, habit.move, 1 - side, time + m.between(.12f, .55f), seconds * m.between(.8f, 1.3f), size * m.between(.45f, .9f)));
            m.untilMove[voice] = end + m.rest(says);
        }
    }
    /** Puts a move under way and says when it is over. */
    private double begin(Motion m, Move move, int side, double from, float seconds, float size) {
        if (move == Move.FLICK || move == Move.TWITCH) {   // once, or a few times quickly, never evenly
            int times = 1 + (int) (3 * m.chance.nextFloat() * m.chance.nextFloat());
            for (int i = 0; i < times; i++) {
                m.acts.add(new Act(move, side, from, seconds, size, m.either()));
                if (i + 1 < times) from += seconds * m.between(.75f, 2.2f);
                size *= m.between(.5f, 1.05f);
            }
            return from + seconds;
        }
        float sign = m.either();
        if (move == Move.LASH) {   // to the other side of where it lies, now and then straight back again
            sign = m.thrown[side] == 0 ? sign : -Math.signum(m.thrown[side]);
            m.acts.add(new Act(move, side, from, seconds, size, sign));
            if (m.chance.nextFloat() < .35f) {
                from += seconds * m.between(1.1f, 2);
                m.acts.add(new Act(move, side, from, seconds, size * m.between(.3f, .8f), -sign));
            }
            return from + seconds;
        }
        m.acts.add(new Act(move, side, from, seconds, size, sign));
        return from + seconds;
    }

    private static float smooth(float x) { x = Math.clamp(x, 0, 1); return x * x * (3 - 2 * x); }
    /** Up quickly and down slowly, 0 outside 0..1. */
    private static float pull(float s) { return s <= 0 || s >= 1 ? 0 : s < .3f ? smooth(s / .3f) : 1 - smooth((s - .3f) / .7f); }
    /** There, held, and back. */
    private static float stay(float s) { return s <= 0 || s >= 1 ? 0 : smooth(s / .22f) * (1 - smooth((s - .68f) / .32f)); }

    /**
     * A critically damped spring to {@code want} that is there in about {@code ease} seconds: starts and ends softly and does not swing past it.
     * Negative {@code dt}: at once.
     */
    private static void draw(float[] now, float[] speed, int i, float want, float ease, float dt) {
        if (dt < 0) { now[i] = want; speed[i] = 0; return; }
        float w = 4.7f / ease, off = now[i] - want, push = speed[i] + w * off, fade = (float) Math.exp(-w * dt);
        now[i] = want + (off + push * dt) * fade;
        speed[i] = (speed[i] - w * push * dt) * fade;
    }

    private void ear(Motion m, State state, int side, double time, float dt) {
        float sign = side == 0 ? -1 : 1;
        var calm = table.states.get("calm").ear;
        var want = new float[EAR_MUSCLES];
        for (int i = 0; i < EAR_MUSCLES; i++) want[i] = calm[i] + (state.ear[i] - calm[i]) * m.strength + m.earShift[side][i];
        float haste = 1;
        for (var act : m.acts) if (act.side == side) {
            float s = (float) (time - act.from) / act.seconds;
            switch (act.move) {
                case FLICK -> {
                    float e = pull(s) * act.size;
                    if (s > 0 && s < 1.2f) haste = .12f;
                    want[OUT] += e; want[BACK] += .5f * e; want[TURN] += .4f * e;
                    want[CURL + 1] -= .5f * pull(s - .15f) * act.size; want[CURL + 2] -= .8f * pull(s - .25f) * act.size;
                }
                case SWIVEL -> {
                    float e = stay(s) * act.size;
                    if (s > 0 && s < 1) haste = .45f;
                    want[TURN] += e; want[OUT] += .25f * act.sign * e; want[CURL + 2] += .3f * stay(s - .06f) * act.size;
                }
                case OPEN -> {   // she listens: the ear comes half out of its posture, from the root, and folds again
                    if (s > 0 && s < 1) haste = .5f;
                    for (int i = 0; i < EAR_MUSCLES; i++) want[i] += (calm[i] - want[i]) * act.size * stay(s - .05f * Math.max(0, i - 2));
                }
                case PRESS -> {
                    if (s > 0 && s < 1) haste = .6f;
                    for (int i = 0; i < EAR_MUSCLES; i++) want[i] += (want[i] - calm[i]) * act.size * stay(s - .05f * Math.max(0, i - 2));
                }
                case ROLL -> { for (int k = 0; k < 3; k++) want[CURL + k] += act.size * (.6f + .2f * k) * pull(s - .16f * k); want[RIM] += .6f * act.size * pull(s - .1f); }
                default -> { }
            }
        }
        for (int i = 0; i < EAR_MUSCLES; i++) draw(m.ear[side], m.earSpeed[side], i, want[i], haste * state.ease * (1 + .3f * Math.max(0, i - 2)), dt);
        var now = m.ear[side];
        // The foot of the ear stands in her hair: leaning in or forward it would come through the fringe.
        set(m.angles[side][0], Math.max(now[BACK], -1), -sign * Math.max(now[TURN], -4), -sign * Math.max(now[OUT], -3));
        var bend = new Vector3f();
        for (int k = 1; k < ears[side].bones.length; k++) {
            // The rim comes after the joints along the ear; the left ear is the right one's mirror.
            var axis = k <= 3 ? BEND : RIM_BEND;
            new Quaternionf().rotateAxis(now[CURL + k - 1] * Compose.DEGREES, axis.x, sign * axis.y, sign * axis.z).getEulerAnglesZYX(bend);
            set(m.angles[side][k], bend.x / Compose.DEGREES, bend.y / Compose.DEGREES, bend.z / Compose.DEGREES);
        }
    }
    private static void set(float[] to, float x, float y, float z) { to[0] = x; to[1] = y; to[2] = z; }

    /** A number given at the root, a third, two thirds and the tip. */
    private static float along(float[] at, float u) {
        float x = u * (at.length - 1);
        int i = Math.min((int) x, at.length - 2);
        float t = x - i, before = at[Math.max(0, i - 1)], after = at[Math.min(at.length - 1, i + 2)], a = at[i], b = at[i + 1];
        return .5f * (2 * a + (b - before) * t + (2 * before - 5 * a + 4 * b - after) * t * t + (3 * a - before - 3 * b + after) * t * t * t);
    }

    private void tail(Motion m, State state, int side, double time, float dt) {
        var tail = tails[side];
        var calm = table.states.get("calm");
        int n = tail.bones.length;
        float sign = side == 0 ? -1 : 1, x = tail.x, y = tail.y, z = tail.z, strong = m.strength;
        float[] shift = m.tailShift[side];
        // Wrapped round her, one tail lies against the body and the other outside it.
        boolean outer = sign != m.hand;
        for (var act : m.acts) if (act.side == side && act.move == Move.LASH && time >= act.from && m.throwing[side] < act.from) {
            m.throwing[side] = act.from;
            m.thrown[side] = act.sign * act.size;
        }
        float since = (float) (time - m.throwing[side]);
        Quaternionf above = new Quaternionf(), turn = new Quaternionf(), local = new Quaternionf();
        Vector3f angles = new Vector3f(), way = new Vector3f(), old = new Vector3f();
        for (int k = 0; k < n; k++) {
            float u = n == 1 ? .4f : k / (n - 1f), end = Math.max(0, 2 * u - 1);
            float rise = along(calm.rise, u) + (along(state.rise, u) - along(calm.rise, u)) * strong + shift[0] * (1 - u) + shift[1] * u;
            float lean = m.hand * along(state.side, u) * strong + sign * along(state.apart, u) + shift[2] * (1 - u) + shift[3] * u + shift[4] * end + m.thrown[side] * (1 - .35f * u);
            float ease = state.ease * (.8f + .9f * u);
            // A lash goes through the joints one after the other, each as quick as the first.
            if (since < .16f + .28f * u) ease = since < .05f * k ? ease : .2f + .12f * u;
            for (var act : m.acts) if (act.side == side) {
                float s = (float) (time - act.from) / act.seconds, late = s - RUN * u;
                switch (act.move) {
                    case SWEEP -> lean += act.sign * act.size * (.35f + .65f * u) * (pull(late / .62f) - .7f * pull((late - .45f) / .55f));
                    case HOOK -> { rise += act.size * end * stay(s - .12f * end); lean += .4f * act.sign * act.size * end * stay(s - .2f * end); }
                    case TWITCH -> { if (end > 0 && s > 0 && s < 1.3f) ease = .1f; lean += act.sign * act.size * end * pull(s - .12f * end); }
                    case SLACKEN -> lean -= m.hand * act.size * u * pull(s - .2f * u);   // it slips away from her and is drawn in again
                    default -> { }
                }
            }
            if (state.wrap > 0) {
                float flat = tail.length[k] * Math.max(.35f, (float) Math.cos(rise * Compose.DEGREES));
                float round = m.hand * round(m.hand * x, z, flat, outer ? .5f : -.6f) + (lean - m.hand * along(state.side, u) * strong) * .5f;
                lean += (round - lean) * state.wrap * smooth(.42f + 2 * u);
            }
            // On the ground it lies: a piece never goes lower than the tail is thick.
            float low = (float) Math.toDegrees(Math.asin(Math.clamp((tail.thick - y) / tail.length[k], -1, 1)));
            rise = Math.max(rise, low);
            draw(m.rise[side], m.riseSpeed[side], k, rise, ease, dt);
            draw(m.side[side], m.sideSpeed[side], k, lean, ease, dt);
            way(rise, lean, way);
            x += tail.length[k] * way.x; y += tail.length[k] * way.y; z += tail.length[k] * way.z;
            // From where the joint above has turned this piece to where it goes, by the shortest way, so that nothing twists.
            way(m.rise[side][k], m.side[side][k], way);
            above.transform(tail.rest[k], old);
            turn.rotationTo(old, way).mul(above);
            above.conjugate(local).mul(turn).getEulerAnglesZYX(angles);
            float share = m.free[side] / Compose.DEGREES;
            set(m.angles[2 + side][k], angles.x * share, angles.y * share, angles.z * share);
            above.set(turn);
        }
    }

    /** The direction of a piece raised so many degrees from straight back over her, then leaned so many to the right (past 90: toward her face). */
    private static void way(float rise, float lean, Vector3f out) {
        double r = Math.toRadians(rise), l = Math.toRadians(lean);
        // Lying down it keeps its slope while it goes round; standing up it leans over.
        double flat = Math.cos(l), slope = Math.sin(r);
        double up = Math.abs(rise) < 45 ? 1 - Math.abs(rise) / 45 : 0;
        out.set((float) (Math.sin(l) * (1 - up + up * Math.cos(r))), (float) (slope * (flat + up * (1 - flat))), (float) (Math.cos(r) * flat)).normalize();
    }

    /** The heading (degrees outward from straight back, past 90 toward the face) of a piece this long that follows the outline of the body, this far outside it. */
    private float round(float x, float z, float length, float off) {
        float a = (float) Math.atan2(Math.max(x, 0) / table.halfWidth, (z - table.centre) / table.halfDepth), px = x, pz = z;
        for (int i = 0; i < 60; i++) {
            a += .04f;
            float s = (float) Math.sin(a), c = (float) Math.cos(a);
            float r = (float) Math.pow(Math.pow(Math.abs(s), table.corner) + Math.pow(Math.abs(c), table.corner), -1 / table.corner);
            px = r * s * (table.halfWidth + off);
            pz = table.centre + r * c * (table.halfDepth + off);
            if (Math.hypot(px - x, pz - z) >= length) break;
        }
        float heading = (float) Math.toDegrees(Math.atan2(px - x, pz - z));
        return heading < -60 ? heading + 360 : heading;
    }

    /** Lays the angles over the sampled pose. */
    void lay(Motion m, float[][] pose) {
        for (int c = 0; c < 4; c++) {
            int[] bones = c < 2 ? ears[c].bones : tails[c - 2].bones;
            for (int k = 0; k < bones.length; k++) {
                System.arraycopy(pose[bones[k]], 3, m.clip[c][k], 0, 3);
                for (int i = 0; i < 3; i++) pose[bones[k]][3 + i] += m.angles[c][k][i];
            }
        }
    }
    /** Takes them off again, so the pose is the clip's own. */
    void lift(Motion m, float[][] pose) {
        for (int c = 0; c < 4; c++) {
            int[] bones = c < 2 ? ears[c].bones : tails[c - 2].bones;
            for (int k = 0; k < bones.length; k++) System.arraycopy(m.clip[c][k], 0, pose[bones[k]], 3, 3);
        }
    }
}
