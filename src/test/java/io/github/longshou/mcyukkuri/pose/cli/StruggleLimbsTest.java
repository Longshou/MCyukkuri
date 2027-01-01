package io.github.longshou.mcyukkuri.pose.cli;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.pose.HangingCloth;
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
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Faults the user has named, on the real models: ordinary hair that struggles like a braid, strands that are swung from the root instead of the tip
 * (standards/yukkuri-library/BRAID.md, 挣扎用自己的器官 and section 2), and a braid that passes through the kotatsu or the shell it hangs under.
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
    private static List<String> cachedForms;
    static List<String> forms() throws Exception {
        if (cachedForms != null) return cachedForms;
        var out = new ArrayList<String>();
        try (var list = Files.list(assets().resolve("yukkuri"))) {
            for (var file : list.sorted().toList()) if (hasTopLevelKey(file, "bones")) out.add(file.getFileName().toString().replace(".json", ""));
        }
        return cachedForms = List.copyOf(out);
    }
    static boolean hasTopLevelKey(Path file, String key) throws Exception {
        try (var reader = new com.google.gson.stream.JsonReader(Files.newBufferedReader(file))) {
            reader.beginObject();
            while (reader.hasNext()) {
                if (reader.nextName().equals(key)) return true;
                reader.skipValue();
            }
        }
        return false;
    }

    /** One form in the hands at one size. */
    private static final class InHand {
        final OfflineModel model;
        final StruggleLimbs limbs;
        final float scale;
        final StruggleLimbs.Held held = new StruggleLimbs.Held(4);
        final SqueezeDeform.State squeeze;
        final SqueezeDeform.Frame frame;
        final List<StruggleLimbs.ArmBox> arms;
        /** The drawn headwear, as the game gives it to the struggle: with its table, or the quilt of a broken one wrapped round. */
        HangingCloth cloth;
        InHand(OfflineModel model, float scale, float pressure) throws Exception {
            this.model = model;
            this.scale = scale;
            cloth = cloth(model, false);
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
            float middle = (low.y + high.y) / 2;
            limbs = new StruggleLimbs(model.id, model.bones, model.vertices, model.bindings, middle, model.restSkin());
            squeeze = new SqueezeDeform.State(SqueezeDeform.modeFor(scale), pressure, 0, 0);
            frame = new SqueezeDeform.Frame(Math.max(-low.x, high.x), high.y / 2);
            arms = hands(model, scale, pressure);
        }
        private static final java.util.Map<String, List<StruggleLimbs.ArmBox>> HANDS = new java.util.concurrent.ConcurrentHashMap<>();
        /** The hands as the game lays them on what is drawn. */
        private static List<StruggleLimbs.ArmBox> hands(OfflineModel model, float scale, float pressure) throws Exception {
            String key = model.id + scale + "/" + pressure;
            var arms = HANDS.get(key);
            if (arms != null) return arms;
            var holding = new HeldHandsTest.Holding(new OfflineModel(assets(), model.id), HeldHandsTest.accessories(model.id), scale, 0);
            holding.pose(0, null, pressure);
            HANDS.put(key, arms = holding.arms(pressure));
            return arms;
        }
        void step(int at, SqueezeStruggle.Motion motion) {
            rest();
            held.step(at / (double) FPS, motion, scale, true);
            limbs.pose(model.pose, model.world, model.compose, held, squeeze, frame, arms, cloth);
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
            for (int[] chain : new StruggleLimbs(form, model.bones, model.vertices, model.bindings, 5, model.restSkin()).joints()) {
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
            var hand = new InHand(model, scale, .7f);
            var chains = hand.limbs.joints();
            int frames = 8 * FPS;
            int[] idx = java.util.stream.IntStream.range(0, chains.size()).filter(l -> !hand.name(chains.get(l)[0]).contains("ear")).toArray();
            var upper = new float[idx.length][frames];
            var end = new float[idx.length][frames];
            var root = new float[idx.length];
            var joint = new float[idx.length];
            var rootLow = new float[idx.length];
            var tipLow = new float[idx.length];
            var tipHigh = new float[idx.length];
            java.util.Arrays.fill(rootLow, 360);
            java.util.Arrays.fill(tipLow, 360);
            java.util.Arrays.fill(tipHigh, -360);
            for (int f = 0; f < frames; f++) {
                hand.step(f, motion);
                for (int li = 0; li < idx.length; li++) {
                    int[] chain = chains.get(idx[li]);
                    boolean tail = hand.name(chain[0]).startsWith("chen_tail");
                    int above = model.bones[chain[0]].parent, middle = chain[chain.length / 2], tip = chain[chain.length - 1];
                    float now = hand.turn(chain[0], above);
                    root[li] = Math.max(root[li], now);
                    for (int k = 1; k < chain.length; k++) joint[li] = Math.max(joint[li], hand.turn(chain[k], chain[k - 1]));
                    // A strand rises and falls; a tail goes from one side to the other, its last third bending ahead of the rest that carries it.
                    upper[li][f] = tail ? hand.heading(middle, above) : hand.turn(middle, above);
                    end[li][f] = tail ? hand.heading(tip, chain[chain.length - 3]) : hand.turn(tip, above);
                    if (f > FPS) { rootLow[li] = Math.min(rootLow[li], now); tipLow[li] = Math.min(tipLow[li], end[li][f]); tipHigh[li] = Math.max(tipHigh[li], end[li][f]); }
                }
            }
            for (int li = 0; li < idx.length; li++) {
                int[] chain = chains.get(idx[li]);
                String what = form + " " + scale + " " + hand.name(chain[0]) + (motion == BOLD ? " bold" : motion == TIMID ? " timid" : " spent");
                boolean tail = hand.name(chain[0]).startsWith("chen_tail");
                int lead = lead(end[li], upper[li], tail);
                System.out.printf("Struggle %s: root %.0f to %.0f, joint %.0f, tip %.0f to %.0f, %d frames ahead%n", what, rootLow[li], root[li], joint[li], tipLow[li], tipHigh[li], lead);
                assertTrue(root[li] <= ROOT_MAX, what + " root turns " + root[li]);
                assertTrue(joint[li] <= 57, what + " bends like a hinge: " + joint[li]);
                if (motion != SPENT) assertTrue(tipHigh[li] - tipLow[li] > (tail || form.equals("patchouli") ? 14 : 28), what + " tip hardly moves: " + tipLow[li] + " to " + tipHigh[li]);
                assertTrue(tipHigh[li] - tipLow[li] > 4 * (root[li] - rootLow[li]), what + " is moved from the root: " + rootLow[li] + " to " + root[li] + ", tip " + tipLow[li] + " to " + tipHigh[li]);
                if (motion == SPENT) {   // only the twitch is left, and it stays in the tip
                    float low = 360, high = -360;
                    for (int f = FPS; f < frames; f++) { low = Math.min(low, upper[li][f]); high = Math.max(high, upper[li][f]); }
                    assertTrue(tipHigh[li] - tipLow[li] > 4 && high - low < .5f * (tipHigh[li] - tipLow[li]), what + " moves more than its tip: " + (high - low) + " of " + (tipHigh[li] - tipLow[li]));
                    continue;
                }
                assertTrue(lead >= (motion == BOLD ? 3 : 2) && lead <= FPS / 4, what + " the tip rises " + lead + " frames ahead of the middle");
            }
            }
        }
    }
    /**
     * What the user missed: the force of a strike comes from the end of the strand. When everything moves fastest in the first strike, tip, middle, root,
     * free end of the body, whole body in this order and well apart; before it all is still; and most of what the tip does it does by itself.
     */
    @Test void aStrikeRunsFromTheTipToTheRootAndTheBodyAnswersIt() throws Exception {
        int fps = 240;
        for (String form : List.of("marisa", "house_marisa", "reimu", "reimu_deibu", "patchouli", "chen", "chen_longtail", "remilia", "flandre", "alice", "myon", "marisa_sparse")) {
            var model = new OfflineModel(assets(), form);
            var hand = new InHand(model, 1, .7f);
            int body = -1, loose = -1;
            for (int i = 0; i < model.bones.length; i++) { if (hand.name(i).equals("body_motion")) body = i; if (hand.name(i).equals("hand_left")) loose = i; }
            var chains = hand.limbs.joints().stream().filter(chain -> !hand.name(chain[0]).contains("ear")).toList();
            int frames = (int) (1.1 * fps);
            // Of a pair one leads: the body answers that one.
            double tip = 9, middle = 9, root = 9, free = 0, whole = 0;
            for (int limb = 0; limb < Math.max(1, chains.size()); limb++) {
                var held = new InHand(model, 1, .7f);
                int[] chain = chains.isEmpty() ? new int[]{loose} : chains.get(limb);
                int n = chain.length;
                var turn = new Quaternionf[n + 1][frames];
                var wrung = new float[frames];
                var bucked = new float[frames];
                var travel = new double[n];
                var end = new Vector3f();
                for (int f = 0; f < frames; f++) {
                    held.rest();
                    held.held.step(f / (double) fps, BOLD, 1, true);
                    held.limbs.pose(model.pose, model.world, model.compose, held.held, held.squeeze, held.frame, held.arms, held.cloth);
                    model.compose();
                    wrung[f] = held.held.wring().roll();
                    bucked[f] = model.pose[body][3];
                    model.world[chain[n - 1]].transformPosition(end.set(model.bones[chain[n - 1]].x, model.bones[chain[n - 1]].y - 1, model.bones[chain[n - 1]].z));
                    for (int k = 0; k <= n; k++) {
                        int bone = k < n ? chain[k] : body;
                        turn[k][f] = new Quaternionf().setFromNormalized(model.world[model.bones[bone].parent]).conjugate().mul(new Quaternionf().setFromNormalized(model.world[bone])).normalize();
                        if (f > 3 * fps / 10 && k < n) travel[k] += Math.toRadians(between(turn[k][f - 1], turn[k][f]))
                                * model.world[bone].transformPosition(new Vector3f(model.bones[bone].x, model.bones[bone].y, model.bones[bone].z)).distance(end);
                    }
                }
                free = fastest(frames, fps, f -> Math.abs(wrung[f] - wrung[f - 1]));
                whole = fastest(frames, fps, f -> Math.abs(bucked[f] - bucked[f - 1]));
                var when = new double[n];
                for (int k = 0; k < n; k++) { var joint = turn[k]; when[k] = fastest(frames, fps, f -> between(joint[f - 1], joint[f])); }
                String what = form + " " + hand.name(chain[0]);
                double all = java.util.Arrays.stream(travel).sum(), own = n < 2 ? 0 : (travel[n - 1] + travel[n - 2]) / all;
                System.out.printf("Strike %s: tip %.3f middle %.3f root %.3f free end %.3f body %.3f, the last two joints make %.0f%% of the way%n", what, when[n - 1], when[n / 2], when[0], free, whole, 100 * own);
                if (chains.isEmpty()) {
                    assertTrue(whole - free > .08 && when[0] - free > .1, what + " its free end strikes first: " + free + ", body " + whole + ", hair " + when[0]);
                    continue;
                }
                tip = Math.min(tip, when[n - 1]);
                middle = Math.min(middle, when[n / 2]);
                root = Math.min(root, when[0]);
                assertTrue(free - when[n - 1] > .08, what + " strikes after the body: " + when[n - 1] + ", free end " + free);
                float shaken = 0;
                for (int f = (int) (.25 * fps); f < (int) (.4 * fps); f++) shaken = Math.max(shaken, Math.max(between(turn[n][f - 1], turn[n][f]) * fps / 60, between(turn[n / 2][(int) (.25 * fps)], turn[n / 2][f])));
                assertTrue(shaken < 1.5f, what + " is not still before the strike: " + shaken);
                if (n < 2) continue;
                assertTrue(when[n / 2] - when[n - 1] > .04 && when[0] - when[n / 2] > .04, what + " runs from the tip to the root: " + when[n - 1] + ", " + when[n / 2] + ", " + when[0]);
                // Before, the last two joints made 8 (chen_longtail) to 26 hundredths (house_marisa) of it: everything above them swung the end along.
                assertTrue(own > (form.equals("chen_longtail") ? .22 : .28), what + " the end does only " + own + " by itself");
            }
            if (chains.isEmpty()) continue;
            boolean joints = chains.getFirst().length > 1;
            assertTrue(free - tip > .16 && whole - free > .02 && (!joints || free - middle > .06 && free - root > .005),
                    form + " the body answers the strike: tip " + tip + ", middle " + middle + ", root " + root + ", free end " + free + ", body " + whole);
        }
    }
    /**
     * What the user saw as arms: both locks of a pair held out all the time. In the hands they hang along the cheeks, as a tail or a lop ear does; a strike lifts
     * one of them, it comes back down before it is lifted again, and the two are never each other's mirror image.
     */
    @Test void aPairOfSideStrandsHangsAndStrikesInTurn() throws Exception {
        for (String form : List.of("reimu", "reimu_deibu", "patchouli")) for (float scale : new float[]{.25f, .62f, 1}) for (var motion : List.of(BOLD, TIMID)) {
            var model = new OfflineModel(assets(), form);
            var hand = new InHand(model, scale, .7f);
            var chains = hand.limbs.joints();
            int frames = 12 * FPS, both = 0;
            var hanging = new int[2];
            // Between the bursts, once it has come down.
            int rests = 0, quiet = 0;
            var restful = new int[2];
            // A baby strikes small. Degrees the line from its root to its tip is off the one it hangs in before anything strikes.
            var still = new Vector3f[]{new Vector3f(), new Vector3f()};
            var up = new boolean[2];
            var lifts = new int[2];
            float most = 0, wide = 0;
            for (int f = 0; f < frames; f++) {
                hand.step(f, motion);
                var lifted = new float[2];
                var aside = new float[2];
                var way = new Vector3f[]{new Vector3f(), new Vector3f()};
                for (int i = 0; i < 2; i++) {
                    int[] chain = chains.get(i);
                    int last = chain[chain.length - 1];
                    var root = model.world[chain[0]].transformPosition(new Vector3f(model.bones[chain[0]].x, model.bones[chain[0]].y, model.bones[chain[0]].z));
                    var tip = model.world[last].transformPosition(new Vector3f(model.bones[last].x, model.bones[last].y - 1, model.bones[last].z));
                    tip.sub(root, way[i]);
                    if (f == FPS / 5) still[i].set(way[i]);
                    lifted[i] = f < FPS / 5 ? 0 : (float) Math.toDegrees(way[i].angle(still[i]));
                    aside[i] = Math.abs(tip.x) - Math.abs(root.x);
                    if (lifted[i] > (scale < .3f ? 18 : 25) && !up[i]) { up[i] = true; lifts[i]++; }
                    if (lifted[i] < 12) up[i] = false;
                    most = Math.max(most, lifted[i]);
                }
                if (f == FPS / 5) wide = Math.max(aside[0], aside[1]);
                for (int i = 0; i < 2; i++) if (lifted[i] < 15) hanging[i]++;
                quiet = hand.held.rhythm().spent() ? quiet + 1 : 0;
                if (quiet > FPS / 2) { rests++; for (int i = 0; i < 2; i++) if (lifted[i] < 15) restful[i]++; }
                if (lifted[0] > 25 && lifted[1] > 25 && way[1].angle(new Vector3f(-way[0].x, way[0].y, way[0].z)) < Math.toRadians(8)) both++;
            }
            String what = form + " " + scale + (motion == BOLD ? " bold" : " timid");
            System.out.printf("Pair %s: hang %.0f%% and %.0f%% of the time, alike and up %.0f%%, lifted %d and %d times, at most %.0f degrees, %.1f aside at rest%n", what, 100f * hanging[0] / frames,
                    100f * hanging[1] / frames, 100f * both / frames, lifts[0], lifts[1], most, wide);
            float least = 1f * Math.min(hanging[0], hanging[1]) / frames;
            // On the arm that holds her a bold Reimu beats through the whole burst; everything else only ever leaves the cheek for a moment.
            boolean beats = motion == BOLD && scale > .5f && !form.equals("patchouli");
            assertTrue(least > (beats ? .3f : motion == BOLD ? .6f : .8f), what + " is held up: it hangs only " + least + " of the time");
            assertTrue(rests > FPS && Math.min(restful[0], restful[1]) > .9f * rests, what + " does not hang between the bursts: " + restful[0] + " and " + restful[1] + " of " + rests + " frames");
            assertTrue(both < (beats ? .1f : .03f) * frames, what + " both are up and alike in " + 100 * both / frames + " of a hundred frames");
            assertTrue(wide < 2, what + " stands off to the side at rest: " + wide);
            if (motion == BOLD && !form.equals("patchouli")) assertTrue(lifts[0] > 2 && lifts[1] > 2 && most > (scale < .3f ? 25 : 40), what + " hardly strikes: " + lifts[0] + ", " + lifts[1] + ", " + most);
        }
    }
    private static float between(Quaternionf one, Quaternionf other) {
        float w = Math.abs(one.x * other.x + one.y * other.y + one.z * other.z + one.w * other.w);
        return (float) Math.toDegrees(2 * Math.acos(Math.min(1, w)));
    }
    /** When something first moves with more than six tenths of the speed it reaches, in seconds; the strand has come to lie on the arm by .3. */
    private static double fastest(int frames, int fps, java.util.function.IntToDoubleFunction speed) {
        double most = 0;
        for (int f = 3 * fps / 10; f < frames; f++) most = Math.max(most, speed.applyAsDouble(f));
        for (int f = 3 * fps / 10; f < frames; f++) if (speed.applyAsDouble(f) > .6 * most) return f / (double) fps;
        return -1;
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
    private static HairPenetrationGateTest.Surface surface(OfflineModel model, List<Integer> skin) {
        var out = new HairPenetrationGateTest.Surface(skin.size());
        for (int s = 0; s < skin.size(); s++) {
            int i = skin.get(s);
            var q0 = model.skin(i); var q1 = model.skin(i + 1); var q2 = model.skin(i + 2);
            out.set(s, q0.x, q0.y, q0.z, q1.x, q1.y, q1.z, q2.x, q2.y, q2.z);
        }
        out.finish();
        return out;
    }
    private static float depth(OfflineModel model, int v, HairPenetrationGateTest.Surface surface) {
        var p = model.skin(v);
        return (float) surface.depth(p.x, p.y, p.z);
    }

    /** The wooden table of the kotatsu, which a broken one is drawn without (YukkuriModel). */
    private static final Set<String> TABLE = Set.of("hat_taper_1", "hat_taper_2", "brim_center");
    private static final java.util.Map<String, List<int[]>> HEADWEAR_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, HangingCloth> CLOTH_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static List<int[]> drawnHeadwear(OfflineModel model, boolean wrapped) throws Exception {
        String key = model.id + ":" + wrapped;
        var cached = HEADWEAR_CACHE.get(key);
        if (cached != null) return cached;
        var presentation = assets().resolve("yukkuri_presentation");
        var variant = OfflineModel.read(presentation.resolve("living.json")).getAsJsonObject("variants").getAsJsonObject(model.id);
        if (variant == null) variant = OfflineModel.read(presentation.resolve("subspecies.json")).getAsJsonObject(model.id);
        var out = new ArrayList<int[]>();
        for (var raw : model.data.getAsJsonArray("parts")) {
            var p = raw.getAsJsonObject();
            String name = p.get("name").getAsString();
            if (wrapped && TABLE.contains(name)) continue;
            for (var prefix : variant.getAsJsonArray("accessory_prefixes")) if (name.startsWith(prefix.getAsString())) {
                out.add(new int[]{p.get("start").getAsInt(), p.get("count").getAsInt()});
                break;
            }
        }
        HEADWEAR_CACHE.put(key, out);
        return out;
    }
    private static HangingCloth cloth(OfflineModel model, boolean wrapped) throws Exception {
        String key = model.id + ":" + wrapped;
        if (CLOTH_CACHE.containsKey(key)) return CLOTH_CACHE.get(key);
        var rigid = wrapped ? null : model.rigid();
        var built = HangingCloth.of(model.vertices, drawnHeadwear(model, wrapped), wrapped, rigid == null ? null : rigid.fastened());
        if (built != null) CLOTH_CACHE.put(key, built);
        return built;
    }

    @Test void onlyWhatCoversAStrandIsAnOutline() throws Exception {
        for (String form : forms()) {
            var model = new OfflineModel(assets(), form);
            var cloth = cloth(model, false);
            if (cloth == null) continue;
            for (var organ : StruggleOrgans.of(form)) {
                if (!organ.kind().strand()) continue;
                for (int[] chain : new StruggleLimbs(form, model.bones, model.vertices, model.bindings, 5, model.restSkin()).joints()) {
                    var root = model.bones[chain[0]];
                    if (!root.name.equals(organ.root())) continue;
                    var tip = model.bones[chain[chain.length - 1]];
                    float covers = (root.y + model.bones[chain[1]].y) / 2;
                    var hem = cloth.beside(organ.root().endsWith("left") ? -1 : 1, new Vector3f(root.x, root.y, root.z), tip.z, 1, covers);
                    assertEquals(form.equals("marisa_kotatsu") || form.equals("marisa_tsumuri"), hem != null, form + " " + organ.root() + " " + hem);
                }
            }
        }
    }

    /**
     * How deep the drawn quilt and board lie inside the pieces of the braid: they are blocks, so a braid that cuts the cloth with its thickness counts as much
     * as one whose middle goes through.
     */
    private static float cut(OfflineModel model, float[] cloth, int[] braidRanges, UnaryOperator<Vector3f> hang, IntFunction<Vector3f> drawn) {
        int nb = braidRanges.length / 2;
        var blockPlanes = new float[nb][];
        var blockBox = new float[nb * 6];
        float bMinX = Float.MAX_VALUE, bMaxX = -Float.MAX_VALUE;
        float bMinY = Float.MAX_VALUE, bMaxY = -Float.MAX_VALUE;
        float bMinZ = Float.MAX_VALUE, bMaxZ = -Float.MAX_VALUE;
        var middle = new Vector3f();
        var e1 = new Vector3f();
        var e2 = new Vector3f();
        var n = new Vector3f();
        for (int bi = 0; bi < nb; bi++) {
            int start = braidRanges[bi * 2], count = braidRanges[bi * 2 + 1];
            var corners = new Vector3f[count];
            middle.zero();
            float loX = Float.MAX_VALUE, hiX = -Float.MAX_VALUE, loY = Float.MAX_VALUE, hiY = -Float.MAX_VALUE, loZ = Float.MAX_VALUE, hiZ = -Float.MAX_VALUE;
            for (int i = 0; i < count; i++) {
                var c = drawn.apply(start + i);
                corners[i] = c;
                middle.add(c);
                if (c.x < loX) loX = c.x; if (c.x > hiX) hiX = c.x;
                if (c.y < loY) loY = c.y; if (c.y > hiY) hiY = c.y;
                if (c.z < loZ) loZ = c.z; if (c.z > hiZ) hiZ = c.z;
            }
            middle.div(count);
            int bo = bi * 6;
            blockBox[bo] = loX; blockBox[bo + 1] = hiX;
            blockBox[bo + 2] = loY; blockBox[bo + 3] = hiY;
            blockBox[bo + 4] = loZ; blockBox[bo + 5] = hiZ;
            if (loX < bMinX) bMinX = loX; if (hiX > bMaxX) bMaxX = hiX;
            if (loY < bMinY) bMinY = loY; if (hiY > bMaxY) bMaxY = hiY;
            if (loZ < bMinZ) bMinZ = loZ; if (hiZ > bMaxZ) bMaxZ = hiZ;
            var tmp = new float[(count / 3) * 4];
            int len = 0;
            for (int f = 0; f + 2 < count; f += 3) {
                e1.set(corners[f + 1]).sub(corners[f]);
                e2.set(corners[f + 2]).sub(corners[f]);
                e1.cross(e2, n);
                if (n.lengthSquared() < 1e-12f) continue;
                n.normalize();
                if (n.dot(e1.set(corners[f]).sub(middle)) < 0) n.negate();
                tmp[len++] = n.x; tmp[len++] = n.y; tmp[len++] = n.z; tmp[len++] = n.dot(corners[f]);
            }
            blockPlanes[bi] = len == tmp.length ? tmp : java.util.Arrays.copyOf(tmp, len);
        }
        float worst = 0;
        var point = new Vector3f();
        for (int ci = 0; ci < cloth.length; ci += 3) {
            point.set(cloth[ci], cloth[ci + 1], cloth[ci + 2]);
            hang.apply(point);
            float px = point.x, py = point.y, pz = point.z;
            if (px <= bMinX || px >= bMaxX || py <= bMinY || py >= bMaxY || pz <= bMinZ || pz >= bMaxZ) continue;
            for (int bi = 0; bi < nb; bi++) {
                int bo = bi * 6;
                if (px <= blockBox[bo] || px >= blockBox[bo + 1] || py <= blockBox[bo + 2] || py >= blockBox[bo + 3] || pz <= blockBox[bo + 4] || pz >= blockBox[bo + 5]) continue;
                float[] faces = blockPlanes[bi];
                if (faces.length == 0) continue;
                float deep = Float.MAX_VALUE;
                for (int fi = 0; fi < faces.length; fi += 4) {
                    float d = faces[fi + 3] - faces[fi] * px - faces[fi + 1] * py - faces[fi + 2] * pz;
                    if (d < deep) {
                        deep = d;
                        if (deep <= worst) break;
                    }
                }
                if (deep != Float.MAX_VALUE && deep > worst) worst = deep;
            }
        }
        return worst;
    }
    /**
     * The same as the game draws it in the hands: the braid squeezed and held outside, and the headwear unbent, moved as one piece with her head. A broken
     * table is soft quilt round her and is measured before the squeeze.
     */
    private static float cut(InHand held, float[] cloth, int[] braidRanges, boolean wrapped, int bound, io.github.longshou.mcyukkuri.pose.RigidParts rigid, int table) {
        var model = held.model;
        if (rigid == null) return cut(model, cloth, braidRanges, p -> model.world[bound].transformPosition(p), model::skin);
        rigid.pose((v, p) -> RigidPartsTest.carry(model, held.squeeze, held.frame, v, p), null);
        var from = new Vector3f();
        return cut(model, cloth, braidRanges, p -> { rigid.place(table, p); return p; }, v -> {
            var at = model.skin(v);
            from.set(at);
            held.squeeze.warp(held.frame, at);
            rigid.keep(from, true, at);
            return at;
        });
    }
    /** Points all over the drawn headwear at rest, three tenths of a unit apart. */
    private static float[] points(OfflineModel model, boolean wrapped) throws Exception {
        var out = new ArrayList<Vector3f>();
        for (var range : drawnHeadwear(model, wrapped)) for (int first = range[0]; first < range[0] + range[1]; first += 3) {
            var c = new Vector3f[3];
            for (int k = 0; k < 3; k++) {
                int at = (first + k) * 8;
                c[k] = new Vector3f(model.vertices[at], model.vertices[at + 1], model.vertices[at + 2]);
                if (wrapped) HangingCloth.wrap(model.vertices[at], model.vertices[at + 1], model.vertices[at + 2], c[k]);
            }
            int n = Math.max(1, (int) Math.ceil(Math.max(c[0].distance(c[1]), Math.max(c[1].distance(c[2]), c[2].distance(c[0]))) / .3f));
            for (int i = 0; i <= n; i++) for (int j = 0; j <= n - i; j++) {
                float u = i / (float) n, v = j / (float) n, w = 1 - u - v;
                out.add(new Vector3f(c[0].x * w + c[1].x * u + c[2].x * v, c[0].y * w + c[1].y * u + c[2].y * v, c[0].z * w + c[1].z * u + c[2].z * v));
            }
        }
        var flat = new float[out.size() * 3];
        for (int i = 0; i < out.size(); i++) { var p = out.get(i); flat[i * 3] = p.x; flat[i * 3 + 1] = p.y; flat[i * 3 + 2] = p.z; }
        return flat;
    }

    @Test void theBraidHangsClearOfTheKotatsu() throws Exception {
        hangsClear("marisa_kotatsu", false, .1f);
        hangsClear("marisa_kotatsu", true, .1f);
    }
    /** The snail shell is a dome, not a hanging cloth: the same outline keeps the braid under its rim, a corner of a block still touching it. */
    @Test void theBraidHangsClearOfTheShell() throws Exception {
        hangsClear("marisa_tsumuri", false, .12f);
    }
    /** Struggles one form in the hands; the drawn headwear may lie no deeper than {@code most} inside the braid. */
    private static void hangsClear(String form, boolean wrapped, float most) throws Exception {
        var model = new OfflineModel(assets(), form);
        var body = new ArrayList<Integer>();
        var mine = new ArrayList<Integer>();
        var braidList = new ArrayList<Integer>();
        for (var raw : model.data.getAsJsonArray("parts")) {
            var p = raw.getAsJsonObject();
            String name = p.get("name").getAsString();
            int start = p.get("start").getAsInt(), count = p.get("count").getAsInt(), end = start + count;
            if (OfflineModel.group(name).equals("body")) for (int i = start; i < end; i += 3) body.add(i);
            if (name.startsWith("braid_lock")) {
                braidList.add(start); braidList.add(count);
                for (int i = start; i < end; i += 5) mine.add(i);
            }
        }
        int[] braidRanges = braidList.stream().mapToInt(Integer::intValue).toArray();
        int table = drawnHeadwear(model, false).get(0)[0];
        var rigid = wrapped ? null : model.rigid();
        int hand = java.util.stream.IntStream.range(0, model.bones.length).filter(b -> model.bones[b].name.equals("hand_right")).findFirst().orElseThrow(), bound = model.bindings[table].first();
        var points = points(model, wrapped);
        model.sample("idle", 0);
        var still = surface(model, body);
        var rest = new float[mine.size()];
        for (int i = 0; i < rest.length; i++) rest[i] = depth(model, mine.get(i), still);
        // Without the outline the same struggle cuts the quilt, so the measure can see it.
        var blind = new InHand(model, 1, .7f);
        blind.cloth = null;
        float before = 0;
        for (int f = 0; f < 2 * FPS; f++) {
            blind.step(f, BOLD);
            if (f % 4 == 0) before = Math.max(before, cut(model, points, braidRanges, p -> model.world[bound].transformPosition(p), model::skin));
        }
        assertTrue(before > most, "the unheld braid cuts only " + before);
        for (float pressure : new float[]{.2f, .5f, .9f}) for (float scale : new float[]{.62f, 1}) for (var motion : List.of(BOLD, TIMID)) {
            var held = new InHand(model, scale, pressure);
            held.cloth = cloth(model, wrapped);
            int[] chain = held.limbs.joints().get(0);
            int tip = chain[chain.length - 1];
            var end = new Vector3f();
            var last = new Vector3f();
            float cut = 0, skin = 0, jump = 0, low = Float.MAX_VALUE, high = -Float.MAX_VALUE, root = 0;
            for (int f = 0; f < 4 * FPS; f++) {
                held.step(f, motion);
                root = Math.max(root, held.turn(hand, model.bones[hand].parent));
                model.world[tip].transformPosition(end.set(model.bones[tip].x, model.bones[tip].y - 2, model.bones[tip].z));
                if (f > FPS / 2) {
                    jump = Math.max(jump, end.distance(last));
                    low = Math.min(low, end.y);
                    high = Math.max(high, end.y);
                }
                last.set(end);
                if (f % 3 != 0) continue;
                cut = Math.max(cut, cut(held, points, braidRanges, wrapped, bound, rigid, table));
                if (f % 15 != 0) continue;
                var surface = surface(model, body);
                for (int i = 0; i < rest.length; i++) skin = Math.max(skin, depth(model, mine.get(i), surface) - rest[i]);
            }
            String what = form + (wrapped ? " broken " : " ") + pressure + " " + scale + (motion == BOLD ? " bold" : " timid");
            System.out.printf("Braid under %s: cloth %.2f skin %.2f root %.0f tip %.1f to %.1f, at most %.2f a frame%n", what, cut, skin, root, low, high, jump);
            assertTrue(cut < most, what + " the braid cuts " + cut + " into the headwear");
            assertTrue(skin < .1f, what + " the braid goes " + skin + " into the body");
            assertTrue(root <= ROOT_MAX, what + " root turns " + root);
            assertTrue(high - low > 1.5f, what + " the tip hardly moves: " + low + " to " + high);
            assertTrue(jump < 1.5f, what + " the tip jumps " + jump);
        }
    }

    /** How the strands of one form meet the arms, as drawn, over the first seconds in the hands. */
    private record Met(float deepest, float mean, float touching, int[] hits) {}
    private static Met met(String form, float scale, SqueezeStruggle.Motion motion, int seconds) throws Exception {
        var model = new OfflineModel(assets(), form);
        var hand = new InHand(model, scale, .6f);
        var chains = hand.limbs.joints();
        var mine = new ArrayList<Integer>();
        for (int v = 0; v < model.bindings.length; v++) for (int[] chain : chains)
            if (hand.name(model.bindings[v].first()).startsWith(hand.name(chain[0]) + "_")) mine.add(v);
        var hits = new int[chains.size()];
        var up = new boolean[hits.length];
        float deepest = 0, sum = 0;
        int touching = 0, frames = 0;
        for (int f = 0; f < seconds * FPS; f++) {
            hand.step(f, motion);
            for (int i = 0; i < hits.length; i++) {
                int[] chain = chains.get(i);
                int last = chain[chain.length - 1];
                var tip = hand.squeeze.warp(hand.frame, model.world[last].transformPosition(new Vector3f(model.bones[last].x, model.bones[last].y - 1, model.bones[last].z)));
                for (var arm : hand.arms) {
                    var b = arm.basis();
                    boolean flat = Math.abs(b.m01) > Math.abs(b.m21);
                    var back = flat ? new Vector3f(b.m00, b.m01, b.m02) : new Vector3f(b.m20, b.m21, b.m22);
                    if (back.y < 0) back.negate();
                    var across = flat ? new Vector3f(b.m20, b.m21, b.m22) : new Vector3f(b.m00, b.m01, b.m02);
                    var at = tip.sub(arm.origin(), new Vector3f());
                    if (across.x * arm.origin().x < 0) across.negate();
                    float past = at.dot(across), wide = flat ? arm.hz() : arm.hx();
                    // On this side of it she only swings at her cheek.
                    if (past < -wide - 1.5f || arm.origin().x * at.set(tip).x < 0) continue;
                    float high = tip.sub(arm.origin(), at).dot(back) - (flat ? arm.hx() : arm.hz());
                    // Raised over the back of the arm, and then down on it.
                    if (high > 2.2f) up[i] = true;
                    if (up[i] && high < 1.5f && past < wide + 1.5f) { up[i] = false; hits[i]++; }
                }
            }
            if (f < FPS / 3 || f % 3 != 0) continue;
            float deep = -1;
            for (int v : mine) {
                var p = hand.squeeze.warp(hand.frame, new Vector3f(model.skin(v)));
                for (var arm : hand.arms) deep = Math.max(deep, arm.depth(p, .2f) - .2f);
            }
            frames++;
            deepest = Math.max(deepest, deep);
            sum += Math.max(0, deep);
            if (deep > -.2f) touching++;
        }
        return new Met(deepest, sum / frames, 1f * touching / frames, hits);
    }
    /**
     * What the user asked for: like somebody held by the throat she claws at the hand, and hair never goes through it. The braid lies on the outside of the
     * hand nearly all the time, no deeper than the corners of its blocks; laid along the top of the arm as before it was 1.6 deep all the time and 2.3 at worst.
     */
    @Test void theBraidLiesOnTheHandItClawsAt() throws Exception {
        for (String form : List.of("marisa", "marisa_kotatsu", "marisa_tsumuri")) for (float scale : new float[]{.62f, 1}) for (var motion : List.of(BOLD, TIMID)) {
            var met = met(form, scale, motion, 5);
            String what = form + " " + scale + (motion == BOLD ? " bold" : " timid");
            System.out.printf("Claw %s: %.2f deep, %.2f on average, on the hand %.0f%% of the time, %d times thrown onto it%n", what, met.deepest, met.mean, 100 * met.touching, met.hits[0]);
            assertTrue(met.deepest < 1.4f && met.mean < .9f, what + " the braid goes " + met.deepest + " into the hand, " + met.mean + " on average");
            assertTrue(met.touching > .7f, what + " the braid is on the hand only " + met.touching + " of the time");
            // Under a rim there is no room for a throw that high.
            if (motion == BOLD && form.equals("marisa")) assertTrue(met.hits[0] > 1, what + " is thrown onto the hand " + met.hits[0] + " times");
        }
    }
    /** Reimu lifts her locks over the arms that hold her and beats on them from above, each on the arm of its side; frightened she only lets them hang. */
    @Test void boldReimuBeatsOnTheArmsFromAbove() throws Exception {
        for (String form : List.of("reimu", "reimu_deibu")) for (float scale : new float[]{.62f, 1}) {
            var bold = met(form, scale, BOLD, 6);
            var timid = met(form, scale, TIMID, 6);
            String what = form + " " + scale;
            System.out.printf("Beat %s: %d and %d times, %.2f deep, %.2f on average; timid %d and %d times%n", what, bold.hits[0], bold.hits[1], bold.deepest, bold.mean, timid.hits[0], timid.hits[1]);
            assertTrue(Math.min(bold.hits[0], bold.hits[1]) > 3, what + " beats the arms only " + bold.hits[0] + " and " + bold.hits[1] + " times");
            assertTrue(bold.deepest < 1.7f && bold.mean < .5f, what + " a lock goes " + bold.deepest + " into the arm, " + bold.mean + " on average");
            assertEquals(0, timid.hits[0] + timid.hits[1], what + " timid beats the arms");
        }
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
