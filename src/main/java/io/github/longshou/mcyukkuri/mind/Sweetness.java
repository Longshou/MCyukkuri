package io.github.longshou.mcyukkuri.mind;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The pure math of the mind behind the sweetness of the filling (docs/features/behavior-and-mind.md 馅甜度). No Minecraft types:
 * {@link MindLife} owns one instance per body, feeds it what the body perceived and applies what it returns.
 *
 * <p>Sweetness has one way up and one way down. It rises only while the body is in distress (unease {@link #DISTRESS} or more), by how
 * deep ({@link #gainPerMinute}); it falls only by the comfort the body really feels, {@link #FALL} per point of relief. An acute event
 * never sweetens by itself: a perceived {@link Channel} shock is felt as {@code magnitude × contrast × (1 − h) × (1 − FATIGUE·f) × (1 − .6·N)}
 * ({@code h} the fast habituation of its bucket, {@code f} its slow fatigue, {@code N} the numbness, contrast the hope a reliever raised and
 * then betrays) and only lifts unease. Each body breaks at its own {@link #breakpoint}.
 */
public final class Sweetness {
    /** What kind of acute event it was; word and sight channels need an awake perceiver, pain reaches a sleeper. */
    public enum Channel {
        PAIN, TERROR, LOSS, HUMILIATION, WITNESS, DREAD;
        public boolean needsAwake() { return this == HUMILIATION || this == WITNESS || this == DREAD; }
    }

    /** Unease from which a body is in distress (苦闷) and its filling sweetens. */
    public static final float DISTRESS = 60;
    /** The breaking point of the least and of the most self-controlled body (design: 88 + 8 × self-control / 100). */
    public static final float BREAK_LOW = 88, BREAK_SPAN = 8;
    /** Sweetening per minute just inside distress, and how much more at the breaking point (1 → 8 for the adult yardstick). */
    public static final float GAIN_BASE = 1, GAIN_RISE = 7;
    /** No body sweetens faster than this per minute (the baby's 8 × 1.56 is held here). */
    public static final float GAIN_CAP = 10;
    /** Sweetness lost per point of unease that comfort relieves (design 0.35, range 0.3-0.4: an hour-scale road back from 85 under good care). */
    public static final float FALL = .35f;
    /** How far fatigue can mute one repeated act: its felt strength falls to {@code 1 − FATIGUE} (design 0.8). */
    public static final float FATIGUE = .8f;
    public static final float FATIGUE_STEP = .15f, FATIGUE_TAU = 2000, HOPE_TAU = 1200;
    /** The window over which recent felt shocks numb the body. */
    public static final int WINDOW = 1200;
    /** The standard adult's capacity in portions (body/BodyFood), the yardstick of {@link #size}. */
    public static final float ADULT_CAPACITY = 6;
    private static final int SAMPLE = 100;

    /** One shock as felt: the unease it carries, the habituation and fatigue of its bucket it met, and the hope it used up (≥ .5 is a betrayal). */
    public record Felt(float felt, float h, float f, float hope) {}

    private static final class Bucket {
        float h, f;
        long at;
        int tau;
        Bucket(long now, int tau) { at = now; this.tau = tau; }
    }

    private record Entry(long at, float value) {}

    private final Map<String, Bucket> buckets = new HashMap<>();
    private final ArrayDeque<Entry> feltWindow = new ArrayDeque<>();
    private float hope, numbness;
    private long hopeAt;
    private UUID reliever;

    // ---- pure helpers -------------------------------------------------------------------------------------------
    public static float ramp(float x, float lo, float hi) { return Math.clamp((x - lo) / (hi - lo), 0f, 1f); }

    /** Babies and juveniles sweeten faster than the adult yardstick, a big body slower; predators never sweeten (caller passes 0). */
    public static float size(float capacity) { return Math.clamp((float) Math.pow(ADULT_CAPACITY / capacity, .25), .8f, 1.6f); }

    /** The unease this body breaks at (88-96): the more self-control (0-100), the longer it holds out. Read live, never stored. */
    public static float breakpoint(int selfControl) { return BREAK_LOW + BREAK_SPAN * selfControl / 100f; }

    /**
     * Sweetening per minute at this unease: none below distress, {@code (1 + 7·t^1.5) × size} inside it, {@code t} the way from
     * {@link #DISTRESS} to the body's breaking point, never more than {@link #GAIN_CAP}.
     */
    public static float gainPerMinute(float unease, float breakpoint, float size) {
        if (unease < DISTRESS) return 0;
        float t = ramp(unease, DISTRESS, breakpoint);
        return Math.min(GAIN_CAP, (GAIN_BASE + GAIN_RISE * (float) Math.pow(t, 1.5)) * size);
    }

    /** The sweetness a relief of this much unease takes away. */
    public static float fall(float relief) { return FALL * relief; }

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
        numbness += .01f * Math.max(0, recentFelt(now) - 15) * SAMPLE / 1200f;
        if (calm) numbness -= .1f * SAMPLE / 24000f;
        numbness = Math.clamp(numbness, 0f, 1f);
    }

    public float recentFelt(long now) {
        while (!feltWindow.isEmpty() && now - feltWindow.peekFirst().at() > WINDOW) feltWindow.pollFirst();
        float sum = 0;
        for (var e : feltWindow) sum += e.value();
        return sum;
    }

    // ---- saved state -------------------------------------------------------------------------------------------------
    /** Hope (as it stands now), who raised it, and numbness are saved; habituation and fatigue are not (an unload resets them). */
    public record Saved(float hope, UUID reliever, float numbness) {}
    public Saved saved(long now) { return new Saved(hope(now), reliever, numbness); }
    /** A loaded body hopes from the moment it is first asked (its clock was not running while it was away). */
    public void restore(Saved saved) {
        hope = saved.hope(); hopeAt = -1; reliever = saved.reliever(); numbness = saved.numbness();
    }
}
