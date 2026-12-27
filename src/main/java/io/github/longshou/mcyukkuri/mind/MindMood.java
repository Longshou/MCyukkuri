package io.github.longshou.mcyukkuri.mind;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import java.util.Locale;

/**
 * The two mood numbers of one individual (user 12-16: 好受程度 and 激动程度; presentation/README.md 过渡规则): comfort C in [-1, 1], on the
 * scale of a face's rung, and activation A in [0, 4], on the scale of a face's intensity. Once per active tick they move toward the
 * target the live pulls give ({@link Pulls}, sampled by MindLife): C falls fast, climbs out of a low slowly unless the body is comforted,
 * asleep or well fed, and drifts to the individual's own resting point with no cause; A rises quickly, at once to a fresh stimulus
 * ({@link #spike}), and settles moderately. The speeds are the ranges of transitions.json {@code response} (runtime presentation_fit.json),
 * placed by the individual's traits ({@link Traits}). C remembers its own low: the label of the feeling it is low about ({@link #low}) is
 * the only other thing kept. Pure: no entity types; MindLife owns one, advances it and saves it.
 */
public final class MindMood {
    // ==== the table ====
    private static final JsonObject RESPONSE = FaceRules.response();
    private static final float[] FALL = range("fall"), RECOVER = range("recover"), SOOTHE = range("soothe"), SETTLE = range("settle"),
            EXCITE = range("excite"), CALM = range("calm"), MARGIN = range(RESPONSE.getAsJsonObject("reach"), "margin"),
            REST_C = range(RESPONSE.getAsJsonObject("rest"), "comfort"), REST_A = range(RESPONSE.getAsJsonObject("rest"), "activation");
    /** Ticks a good meal keeps pulling up. */
    static final int RELISH = RESPONSE.get("relish").getAsInt();
    /** The depth {@code recover} is measured from: seconds from here back to 0. */
    static final float DEEP = .9f;
    /** How near its resting point comfort counts as back there. */
    private static final float REST_NEAR = .05f;

    private static float[] range(String key) { return range(RESPONSE, key); }

    private static float[] range(JsonObject node, String key) {
        JsonArray pair = node.getAsJsonArray(key);
        return new float[] {pair.get(0).getAsFloat(), pair.get(1).getAsFloat()};
    }

    // ==== the individual ====
    /**
     * What places this individual inside each range: boldness, self-control, attachment and friendliness (0-100), its unease (0-100),
     * whether it is young, and its own hash (a 10 percent spread, never the random stream).
     */
    public record Traits(int boldness, int selfControl, int attachment, int friendliness, float unease, boolean young, int seed) {
        private float at(float[] range, float x) {
            float jitter = .9f + .2f * ((seed & 0xFFFF) / 65535f);
            return Math.clamp((range[0] + (range[1] - range[0]) * Math.clamp(x, 0f, 1f)) * jitter,
                    Math.min(range[0], range[1]), Math.max(range[0], range[1]));
        }
        private float impulsive() { return 1 - selfControl / 100f; }
        private float timid() { return 1 - boldness / 100f; }
        /** 1 at the quickest recovery (FaceRules.recovery: detached, self-controlled, calm), 0 at the slowest. */
        float carefree() {
            float r = FaceRules.recovery(attachment, selfControl, unease);
            return Math.clamp((FaceRules.SLOWEST - r) / (FaceRules.SLOWEST - FaceRules.FASTEST), 0f, 1f);
        }
        /** C per tick down toward a lower target: the young, timid and impulsive fastest. */
        float fall() { return at(FALL, .4f * timid() + .4f * impulsive() + .2f * (young ? 1 : 0)) / 20; }
        /** C per tick up out of a low with nothing to help; boldness shortens the way out of a fright. */
        float recover(String low) {
            float quick = carefree();
            if ("fear".equals(low)) quick += (1 - quick) * .5f * boldness / 100f;
            return DEEP / at(RECOVER, 1 - quick) / 20;
        }
        /** How many times faster the climb goes while comforted, asleep or after a good meal: the impulsive most. */
        float soothe() { return at(SOOTHE, impulsive()); }
        /** C per tick up toward a target at or above zero: the young and impulsive fastest. */
        float settle() { return at(SETTLE, .5f * impulsive() + .5f * (young ? 1 : 0)) / 20; }
        /** A per tick up: the young, timid and impulsive fastest. */
        float excite() { return at(EXCITE, .4f * timid() + .4f * impulsive() + .2f * (young ? 1 : 0)) / 20; }
        /** A per tick down: the bold and self-controlled quickest. */
        float calm() { return at(CALM, .5f * boldness / 100f + .5f * selfControl / 100f) / 20; }
        /** Where C drifts with no cause: friendliness raises it, unease lowers it. */
        float restComfort() {
            float rest = REST_C[0] + (REST_C[1] - REST_C[0]) * friendliness / 100f;
            return Math.clamp(rest - (REST_C[1] - REST_C[0]) * .5f * Math.clamp((unease - 35) / 45f, 0f, 1f), REST_C[0], REST_C[1]);
        }
        /** Where A drifts with no cause: the young a little more alert. */
        float restActivation() { return young ? REST_A[1] : REST_A[0]; }
        /** How far past C a face above zero may open (transitions.json response.reach): the carefree reach further. */
        float marginUp() { return at(MARGIN, carefree()); }
        /** How far past C a face below zero may open: the timid, impulsive and young fall into it sooner. */
        float marginDown() { return at(MARGIN, .4f * timid() + .4f * impulsive() + .2f * (young ? 1 : 0)); }
    }

    // ==== the pulls of one tick ====
    /**
     * The causes the body feels this tick, each once and live (design §2): the strongest negative pull N with the feeling it is (a
     * family: sad, fear, anger), the strongest positive pull P, whether an acute danger or pain is live (then C aims at -N whatever
     * else pulls), and whether real comfort, sleep or a good meal speeds the climb out of a low.
     */
    public static final class Pulls {
        float negative, positive, content;
        String cause;
        boolean acute, soothing;

        /** A negative pull of weight 0-1 and its feeling; the strongest one wins. */
        public Pulls negative(float weight, String family) {
            if (weight > negative) { negative = Math.min(1, weight); cause = family; }
            return this;
        }
        /** A danger or pain that keeps the body's attention while it lasts. */
        public Pulls acute(float weight, String family) { acute = true; return negative(weight, family); }
        public Pulls positive(float weight) { positive = Math.max(positive, Math.min(1, weight)); return this; }
        /** Comfort, sleep or a good meal: the climb out of a low goes faster. */
        public Pulls soothing() { soothing = true; return this; }
        /** A standing cause of ease: it lifts the point the mood rests at, not a joy of its own. */
        public Pulls content(float lift) { content = lift; return this; }
    }

    // ==== state ====
    private float comfort, activation;
    /** The feeling C is low about (sad, fear, anger; null: it has not been low), kept while it climbs back. */
    private String low;
    /** A good meal's pull (0-1) and its ticks left. */
    private float relish;
    private int relishLeft;
    /** The reach of this individual up and down, read on the last advance (transient: it follows the traits). */
    private float marginUp = MARGIN[0], marginDown = MARGIN[0];

    public float comfort() { return comfort; }
    public float activation() { return activation; }
    /** The feeling of the low C is in or climbing out of (sad, fear, anger), or null. */
    public String low() { return low; }
    /** How far past C a face may open now: above zero ({@code up}) or below. A good meal's pull (Taste#relish) lifts the reach up while it lasts. */
    public float margin(boolean up) { return up ? marginUp + mealPull() : marginDown; }

    /** The good meal's pull left now (0-1): what the target of C takes in as the meal, and how far it widens the reach up. */
    private float mealPull() { return relishLeft > 0 ? relish * relishLeft / RELISH : 0; }

    /** One active tick: C and A move toward the target of {@code pulls} at this individual's speeds. */
    public void advance(Pulls pulls, Traits t) {
        marginUp = t.marginUp();
        marginDown = t.marginDown();
        float meal = mealPull();
        if (relishLeft > 0) relishLeft--;
        float n = pulls.negative, p = Math.max(pulls.positive, meal);
        float targetC = pulls.acute ? -n : Math.clamp(p - n + (t.restComfort() + pulls.content) * (1 - Math.max(p, n)), -1f, 1f);
        float targetA = Math.max(t.restActivation(), 4 * Math.max(p, n));
        if (n > 0 && pulls.cause != null && (targetC < 0 || comfort < 0)) low = pulls.cause;
        if (targetC < comfort) comfort -= Math.min(comfort - targetC, t.fall());
        else if (comfort < 0) comfort += Math.min(targetC - comfort, t.recover(low) * (pulls.soothing || meal > 0 ? t.soothe() : 1));
        else comfort += Math.min(targetC - comfort, t.settle());
        // Back at its own resting point with nothing pulling it down, it is no longer low about anything (a gloomy rest is no low).
        if (n == 0 && comfort >= Math.min(0, t.restComfort()) - REST_NEAR) low = null;
        activation += targetA > activation ? Math.min(targetA - activation, t.excite()) : -Math.min(activation - targetA, t.calm());
    }

    /** A fresh stimulus (a real spike, a blow, a leak's onset) raises A at once to {@code level}; C still moves at its own speed. */
    public void spike(float level) { activation = Math.max(activation, Math.min(4, level)); }

    /** A meal it found good ({@code cause} 0-1, Taste#relish) pulls it up for a while; the stronger of two meals holds. */
    public void relish(float cause) {
        if (relishLeft == 0 || cause >= relish * relishLeft / RELISH) { relish = Math.clamp(cause, 0f, 1f); relishLeft = RELISH; }
    }

    /** The saved numbers: comfort, activation and the low's feeling (the meal's pull and the reach are transient). */
    public void restore(float comfort, float activation, String low) {
        this.comfort = Math.clamp(comfort, -1f, 1f);
        this.activation = Math.clamp(activation, 0f, 4f);
        this.low = low == null || low.isEmpty() ? null : low;
    }

    /** The status line: {@code comfort=-0.42 activation=1.8 low=sad}. */
    public String describe() {
        return String.format(Locale.ROOT, "comfort=%.2f activation=%.2f low=%s", comfort, activation, low == null ? "none" : low);
    }
}
