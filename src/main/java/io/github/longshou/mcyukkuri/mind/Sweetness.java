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
 * never sweetens by itself: a perceived {@link Channel} shock is felt as {@code magnitude × contrast × max(floor, (1 − h)(1 − fatigue·f)) × (1 − .6·N)}
 * ({@code h} the fast habituation of its bucket, {@code f} its slow fatigue, {@code N} the numbness, contrast the hope a reliever raised and
 * then betrays) and only lifts unease. Each body breaks at its own {@link #breakpoint}.
 *
 * <p>A bucket is one act by one hand ({@link BucketKey}) and builds habituation gradually toward the act's strength ({@link Curve}):
 * {@code h = min(1, level / magnitude)}, each repeat advancing {@code level} by {@code step} of the remaining headroom toward {@code magnitude},
 * fading by {@code tau × tauScale}, and sliding to {@code floor}. Repeating at the same strength weakens smoothly instead of dropping off a cliff,
 * a step up still lands fresh, and grave losses ({@link Channel#LOSS}) damp mildly across distinct deaths. One real event that several writers or
 * stages report is credited once, by its high-water mark ({@link #impulse}).
 */
public final class Sweetness {
    /**
     * Recency damping shape for a channel or care group: each repeat moves bucket level {@code step} of the way toward the act's magnitude,
     * slow fatigue mutes up to {@code fatigue}, repeats slide to {@code floor}, and {@code tauScale} scales the bucket's fade time constant.
     */
    public record Curve(float step, float floor, float fatigue, float tauScale) {
        public float factor(float h, float f) { return Math.max(floor, (1 - h) * (1 - fatigue * f)); }
        float advance(float level, float magnitude) { return level < magnitude ? level + step * (magnitude - level) : level; }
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
    /** A predator's meal relief by tasted sweetness (user ruling 12-02: 甜的更喜欢吃, never more nutrition): plain 3 up to peak-sweet 8,
     *  matching {@link #FALL}'s own scale of a relief this size (same order as {@code Sweets}). */
    public static final float RELISH_BASE = 3, RELISH_RISE = 5, RELISH_SPAN = 55;
    /** Tasted sweetness at and above which a predator's swallow visibly relishes the meal (richer face, a line) instead of a plain one. */
    public static final float RELISH_TASTY = 20;
    /** How far fatigue can mute a standard repeated act (design 0.8); per-channel curves may override via {@link Curve#fatigue}. */
    public static final float FATIGUE = .8f;
    public static final float FATIGUE_STEP = .15f, FATIGUE_TAU = 2000, HOPE_TAU = 1200;
    /** Standard acts (pain, terror, witness) and care clicks (scold, blow, warm, ask): 2nd quick act keeps ~68-72%, sliding to 18% over ~7 repeats, 6-act total ~3-3.5x. */
    public static final Curve STANDARD = new Curve(.28f, .18f, FATIGUE, 1f);
    /** Questioning / humiliation / dread: sharper damping so 12 stern questions in 60 s from unease 37 leave middling < 60 and timid <= ~60 while sustained questioning still breaks. */
    public static final Curve QUESTION = new Curve(.70f, .04f, .90f, 1.75f);
    /** Grave losses: distinct deaths in a short span barely damp each other (each further death keeps most of its weight, floor 60%); same death still dedupes via eventId. */
    public static final Curve GRAVE_LOSS = new Curve(.15f, .60f, .30f, 1f);
    /** Care clicks (scold, blow, warm, ask) share the standard gradual repeat curve. */
    public static final Curve CARE = STANDARD;

    /** What kind of acute event it was; word and sight channels need an awake perceiver, pain reaches a sleeper. */
    public enum Channel {
        PAIN(STANDARD), TERROR(STANDARD), LOSS(GRAVE_LOSS), HUMILIATION(QUESTION), WITNESS(STANDARD), DREAD(QUESTION);
        private final Curve curve;
        Channel(Curve curve) { this.curve = curve; }
        public Curve curve() { return curve; }
        public boolean needsAwake() { return this == HUMILIATION || this == WITNESS || this == DREAD; }
    }
    /** The window over which recent felt shocks numb the body. */
    public static final int WINDOW = 1200;
    /** The standard adult's capacity in portions (body/BodyFood), the yardstick of {@link #size}. */
    public static final float ADULT_CAPACITY = 6;
    private static final int SAMPLE = 100;

    /** One shock as felt: the unease it carries, the habituation and fatigue of its bucket it met, and the hope it used up (≥ .5 is a betrayal). */
    public record Felt(float felt, float h, float f, float hope) {
        /** Nothing felt: a report of an event already credited. */
        public static final Felt ZERO = new Felt(0, 0, 0, 0);
    }

    /** One act by one hand ({@code actor} null: the act as a whole, whoever caused it). */
    record BucketKey(String act, UUID actor) {}

    /** What of one real event has been credited so far, and when it last grew. */
    record EventMark(float credited, long at) {}

    /** What a care click is worth after the group's recent clicks ({@code factor}), and the habituation and fatigue it met. */
    public record Damp(float factor, float hBefore, float fBefore) {}

    private static final class Bucket {
        float level, f, tau;
        long at;
        Bucket(long now, float tau) { at = now; this.tau = tau; }
    }

    private record Entry(long at, float value) {}

    private static final int MAX_BUCKETS = 32, MAX_MARKS = 32;
    private final Map<BucketKey, Bucket> buckets = new HashMap<>();
    private final Map<String, EventMark> eventMarks = new HashMap<>();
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

    /** A predator's meal relief tasting {@code sweetness} (0-100, body/BodyFood.Bite): {@link #RELISH_BASE} plain up to {@link #RELISH_BASE} + {@link #RELISH_RISE} peak-sweet. */
    public static float relish(float sweetness) { return RELISH_BASE + RELISH_RISE * ramp(sweetness, 0, RELISH_SPAN); }

    /** How far a predator's fresh prey bite lifts its mood reach ({@link MindMood#relish}, same scale as {@code Taste#relish}):
     *  {@code .2} for plain fresh prey up to {@code .4} for peak-sweet prey. */
    public static float moodRelish(float sweetness) { return .2f + .2f * ramp(sweetness, 0, RELISH_SPAN); }

    // ---- shock ------------------------------------------------------------------------------------------------------
    /** The bucket of this act by this hand, faded to {@code now}; buckets that have faded out are dropped past the cap. */
    private Bucket bucket(long now, UUID actor, String act, float tau) {
        var b = buckets.computeIfAbsent(new BucketKey(act, actor), k -> new Bucket(now, tau));
        if (buckets.size() > MAX_BUCKETS) buckets.values().removeIf(o -> o != b && o.level * Math.exp(-(double) (now - o.at) / o.tau) < .02 && o.f * Math.exp(-(now - o.at) / FATIGUE_TAU) < .02);
        long dt = Math.max(0, now - b.at);
        b.level *= (float) Math.exp(-(double) dt / b.tau);
        b.f *= (float) Math.exp(-dt / FATIGUE_TAU);
        b.at = now;
        b.tau = tau;
        return b;
    }

    /** A shock of one hand's act on the standard channel that belongs to no event identity; {@code tau} is the bucket's fade in ticks. */
    public Felt shock(long now, float magnitude, UUID actor, String bucket, int tau) {
        return impulse(Channel.PAIN, now, magnitude, actor, true, bucket, null, tau, 0);
    }

    /**
     * The unease a perceived shock of {@code magnitude} (above 0) on {@code channel} carries into this body. {@code act}: its bucket, keyed by
     * {@code actor} when {@code byActor}, else the act as a whole; {@code tau} (above 0): the bucket's base fade in ticks (scaled by
     * {@link Curve#tauScale}). {@code actor} is also whose hand it is: when it is the last reliever, its hope is used up (contrast {@code 1 + H}).
     *
     * <p>{@code eventId}: one real event that several writers or stages report (null: an event of its own). It keeps the largest magnitude
     * credited so far for {@code ttl} ticks: a report no larger than that is felt as nothing, and a later stage that is larger is felt only for
     * its excess, without habituating against its own earlier stage.
     */
    public Felt impulse(Channel channel, long now, float magnitude, UUID actor, boolean byActor, String act, String eventId, int tau, long ttl) {
        float credited = 0;
        if (eventId != null) {
            var mark = eventMarks.get(eventId);
            if (mark != null && now - mark.at() <= ttl) credited = mark.credited();
            if (magnitude <= credited) return Felt.ZERO;
            eventMarks.put(eventId, new EventMark(magnitude, now));
            if (eventMarks.size() > MAX_MARKS) trimMarks(now, ttl);
        }
        var curve = channel.curve();
        var b = bucket(now, byActor ? actor : null, act, tau * curve.tauScale());
        if (credited > 0) {
            if (b.level < magnitude) b.level = Math.min(magnitude, b.level + curve.step() * (magnitude - credited));
            float felt = (magnitude - credited) * (1 - .6f * numbness);
            feltWindow.add(new Entry(now, felt));
            return new Felt(felt, 0, 0, 0);
        }
        float hopeNow = hope(now), contrast = 1;
        if (actor != null && actor.equals(reliever) && hopeNow > 0) { contrast = 1 + hopeNow; hope = 0; }
        float h = Math.min(1, b.level / magnitude), f = b.f;
        float felt = magnitude * contrast * curve.factor(h, f) * (1 - .6f * numbness);
        // The act just happened at this strength: advance the bucket gradually toward it regardless of contrast or numbness.
        b.level = curve.advance(b.level, magnitude);
        b.f = Math.min(1, b.f + FATIGUE_STEP);
        feltWindow.add(new Entry(now, felt));
        return new Felt(felt, h, f, contrast > 1 ? hopeNow : 0);
    }

    /**
     * A shock whose recency damping {@code factor} (0..1) was already read for this click via {@link #careDamping} (one click, one fatigue
     * step): applies event-identity high-water dedupe, betrayal contrast and numbness without touching any bucket again.
     */
    public Felt impulseWithFactor(long now, float magnitude, float factor, UUID actor, String eventId, long ttl) {
        float credited = 0;
        if (eventId != null) {
            var mark = eventMarks.get(eventId);
            if (mark != null && now - mark.at() <= ttl) credited = mark.credited();
            if (magnitude <= credited) return Felt.ZERO;
            eventMarks.put(eventId, new EventMark(magnitude, now));
            if (eventMarks.size() > MAX_MARKS) trimMarks(now, ttl);
        }
        if (credited > 0) {
            float felt = (magnitude - credited) * (1 - .6f * numbness);
            feltWindow.add(new Entry(now, felt));
            return new Felt(felt, 0, 0, 0);
        }
        if (factor <= 0) return Felt.ZERO;
        float hopeNow = hope(now), contrast = 1;
        if (actor != null && actor.equals(reliever) && hopeNow > 0) { contrast = 1 + hopeNow; hope = 0; }
        float felt = magnitude * contrast * factor * (1 - .6f * numbness);
        feltWindow.add(new Entry(now, felt));
        return new Felt(felt, 0, 0, contrast > 1 ? hopeNow : 0);
    }

    /** Past the cap: expired marks go, then the oldest. */
    private void trimMarks(long now, long ttl) {
        eventMarks.values().removeIf(m -> now - m.at() > ttl);
        while (eventMarks.size() > MAX_MARKS)
            eventMarks.entrySet().stream().min(java.util.Map.Entry.comparingByValue(java.util.Comparator.comparingLong(EventMark::at)))
                    .ifPresent(oldest -> eventMarks.remove(oldest.getKey()));
    }

    /**
     * One care click by {@code actor} in the group {@code act}: what it is worth after the group's recent clicks ({@link #CARE}).
     * The click itself advances the bucket gradually toward 1 (it is no shock and never numbs), so a caller reads this once per click and passes the factor on.
     */
    public Damp careDamping(long now, UUID actor, String act, int tau) {
        var b = bucket(now, actor, act, tau * CARE.tauScale());
        float h = Math.min(1, b.level), f = b.f;
        b.level = CARE.advance(b.level, 1);
        b.f = Math.min(1, f + FATIGUE_STEP);
        return new Damp(CARE.factor(h, f), h, f);
    }

    /** Ticks since this hand last did this act to the body ({@link Long#MAX_VALUE}: never, or long enough ago to be forgotten). */
    public long since(long now, UUID actor, String act) {
        var b = buckets.get(new BucketKey(act, actor));
        return b == null ? Long.MAX_VALUE : now - b.at;
    }

    /** A load or a scene reset: habituation, fatigue and event marks are forgotten (hope and numbness are not). */
    public void clearTransient() {
        buckets.clear();
        eventMarks.clear();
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
    /** Hope (as it stands now), who raised it, and numbness are saved; habituation, fatigue and event marks are not (an unload resets them). */
    public record Saved(float hope, UUID reliever, float numbness) {}
    public Saved saved(long now) { return new Saved(hope(now), reliever, numbness); }
    /** A loaded body hopes from the moment it is first asked (its clock was not running while it was away). */
    public void restore(Saved saved) {
        hope = saved.hope(); hopeAt = -1; reliever = saved.reliever(); numbness = saved.numbness();
    }
}
