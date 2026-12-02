package io.github.longshou.mcyukkuri.mind;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The pure math of how a mind sweetens its filling (docs/FEATURES.md, sweetness design §3). No Minecraft types: {@link MindLife} owns one
 * instance per body, feeds it what the body perceived and applies what it returns.
 *
 * <p>One perceived acute event (a {@link Channel} shock of some magnitude from some actor) is felt as
 * {@code magnitude × contrast × (1 − h) × (1 − FATIGUE·f) × (1 − .6·N)}: {@code h} is the fast habituation of its bucket, {@code f} its slow
 * fatigue, {@code N} the body's numbness, and contrast the hope a reliever raised and then betrays. What is felt lifts unease; the sweetness it
 * deposits is {@code K × felt × ramp(unease after, 35, 85) × size × income}, so a calm body gains nothing, and a farm is capped by the income of
 * the last minute.
 */
public final class Sweetness {
    /** What kind of acute event it was; word and sight channels need an awake perceiver, pain reaches a sleeper. */
    public enum Channel {
        PAIN, TERROR, LOSS, HUMILIATION, WITNESS, DREAD;
        public boolean needsAwake() { return this == HUMILIATION || this == WITNESS || this == DREAD; }
    }

    /** Deposit per felt unease at full ramp (design 0.6; at 0.6 the alternating operator of SW-01 gains about a fifth of 甜化 in 3 minutes, because the ramp only opens above unease 35; SweetnessTest). */
    public static final float K = 3f;
    /** How far fatigue can mute one repeated act: its felt strength falls to {@code 1 − FATIGUE} (design 0.8). */
    public static final float FATIGUE = .8f;
    public static final float FATIGUE_STEP = .15f, FATIGUE_TAU = 2000, HOPE_TAU = 1200;
    /** Unease below which a body gains nothing, and at which the deposit is complete. */
    public static final float CALM = 35, RAW = 85;
    /**
     * The income of the last minute (chronic gains too) closes the next deposit up to {@code INCOME_CAP} of it, 12 closing the full 80 %; and
     * {@code INCOME_LIMIT} is the most any method deposits in a minute (design: "roughly 10-14"), so the larger K cannot overshoot it in one blow.
     */
    public static final float INCOME_RATE = 12, INCOME_CAP = .8f, INCOME_LIMIT = 14;
    public static final int WINDOW = 1200;
    /** The standard adult's capacity in portions (body/BodyFood), the yardstick of {@link #size}. */
    public static final float ADULT_CAPACITY = 6;
    private static final int SAMPLE = 100;

    /** One shock as felt: the unease it carries, the habituation and fatigue of its bucket it met, and the hope it used up. */
    public record Felt(float felt, float h, float f, float hope) {}

    private static final class Bucket {
        float h, f;
        long at;
        int tau;
        Bucket(long now, int tau) { at = now; this.tau = tau; }
    }

    private record Entry(long at, float value) {}

    private final Map<String, Bucket> buckets = new HashMap<>();
    private final ArrayDeque<Entry> gains = new ArrayDeque<>(), feltWindow = new ArrayDeque<>();
    private float hope, numbness;
    private long hopeAt;
    private UUID reliever;

    // ---- pure helpers -------------------------------------------------------------------------------------------
    public static float ramp(float x, float lo, float hi) { return Math.clamp((x - lo) / (hi - lo), 0f, 1f); }

    /** Babies and juveniles sweeten faster than the adult yardstick, a big body slower; predators never sweeten (caller passes 0). */
    public static float size(float capacity) { return Math.clamp((float) Math.pow(ADULT_CAPACITY / capacity, .25), .8f, 1.6f); }

    /** What is left of the sweetness after a meal that granted {@code nutrition} to a body of this capacity (design 3.6). */
    public static float diluted(float sweetness, float nutrition, float capacity) {
        return sweetness * (1 - Math.clamp(nutrition / (float) (40 * Math.pow(capacity, .7)), 0f, .4f));
    }

    // ---- shock ------------------------------------------------------------------------------------------------------
    /**
     * The unease a perceived shock carries into this body. {@code tau}: the bucket's habituation decay in ticks (half its old cooldown).
     * Updates the bucket and, when {@code actor} is the last reliever, uses up the hope (contrast {@code 1 + H}).
     */
    public Felt shock(long now, float magnitude, UUID actor, String bucket, int tau) {
        var b = buckets.computeIfAbsent(bucket, k -> new Bucket(now, tau));
        if (buckets.size() > 32) buckets.values().removeIf(o -> o != b && o.h * Math.exp(-(double) (now - o.at) / o.tau) < .02 && o.f * Math.exp(-(now - o.at) / FATIGUE_TAU) < .02);
        long dt = Math.max(0, now - b.at);
        b.h *= (float) Math.exp(-(double) dt / b.tau);
        b.f *= (float) Math.exp(-dt / FATIGUE_TAU);
        b.at = now;
        b.tau = tau;
        float hopeNow = hope(now), contrast = 1;
        if (actor != null && actor.equals(reliever) && hopeNow > 0) { contrast = 1 + hopeNow; hope = 0; }
        float felt = magnitude * contrast * (1 - b.h) * (1 - FATIGUE * b.f) * (1 - .6f * numbness), h = b.h, f = b.f;
        // The act just happened: fast habituation is full again whatever was felt (fatigue, numbness or contrast do not change how recent it is).
        b.h = 1;
        b.f = Math.min(1, b.f + FATIGUE_STEP);
        feltWindow.add(new Entry(now, felt));
        return new Felt(felt, h, f, contrast > 1 ? hopeNow : 0);
    }

    /** The sweetness one shock deposits (and counts into the minute's income). {@code felt}: what was really added to unease. */
    public float gain(long now, float felt, float unease, float size) {
        float recent = window(gains, now);
        float income = 1 - Math.clamp(recent / INCOME_RATE, 0f, INCOME_CAP);
        return note(now, Math.min(K * felt * ramp(unease, CALM, RAW) * size * income, Math.max(0, INCOME_LIMIT - recent)));
    }

    /** A gain made another way (the chronic rise) still counts toward the minute's income. */
    public float note(long now, float gain) {
        // The sampler notes a chronic gain every step while unshocked: expire here too, so the window stays one minute long.
        expire(gains, now);
        if (gain > 0) gains.add(new Entry(now, gain));
        return gain;
    }

    // ---- hope --------------------------------------------------------------------------------------------------------
    public float hope(long now) {
        if (hopeAt < 0) hopeAt = now;
        return hope * (float) Math.exp(-(double) (now - hopeAt) / HOPE_TAU);
    }
    public UUID reliever() { return reliever; }

    /**
     * A relief of size {@code r} from {@code actor}: the closer the actor, the more it lifts hope; a clever body hopes less from one it fears.
     * {@code closeness} and {@code fear} are the body's 0..100 readings of the actor, {@code clever} its intelligence 0..1.
     */
    public void relief(long now, float r, UUID actor, float closeness, float clever, float fear) {
        float gain = r / 10 * (.4f + .6f * ramp(closeness, 0, 20)) * (1 - .6f * clever * ramp(fear, 0, 40));
        hope = Math.clamp(hope(now) + gain, 0f, 1f);
        hopeAt = now;
        reliever = actor;
    }

    /** A joy course began, from {@code actor} when there was one: hope is at least half its power. */
    public void joy(long now, float power, UUID actor) {
        hope = Math.max(hope(now), .5f * power);
        hopeAt = now;
        reliever = actor;
    }

    // ---- numbness ----------------------------------------------------------------------------------------------------
    public float numbness() { return numbness; }

    /** Once per sampler step: heavy recent felt numbs, a calm or sleeping spell wears it off (0.1 per game day). */
    public void sample(long now, boolean calm) {
        numbness += .01f * Math.max(0, window(feltWindow, now) - 15) * SAMPLE / 1200f;
        if (calm) numbness -= .1f * SAMPLE / 24000f;
        numbness = Math.clamp(numbness, 0f, 1f);
    }

    public float recentFelt(long now) { return window(feltWindow, now); }
    public float recentGain(long now) { return window(gains, now); }

    private static float window(ArrayDeque<Entry> entries, long now) {
        expire(entries, now);
        float sum = 0;
        for (var e : entries) sum += e.value();
        return sum;
    }
    private static void expire(ArrayDeque<Entry> entries, long now) {
        while (!entries.isEmpty() && now - entries.peekFirst().at() > WINDOW) entries.pollFirst();
    }

    // ---- saved state -------------------------------------------------------------------------------------------------
    /** Hope (as it stands now), who raised it, and numbness are saved; habituation, fatigue and income are not (an unload resets them). */
    public record Saved(float hope, UUID reliever, float numbness) {}
    public Saved saved(long now) { return new Saved(hope(now), reliever, numbness); }
    /** A loaded body hopes from the moment it is first asked (its clock was not running while it was away). */
    public void restore(Saved saved) {
        hope = saved.hope(); hopeAt = -1; reliever = saved.reliever(); numbness = saved.numbness();
    }
}
