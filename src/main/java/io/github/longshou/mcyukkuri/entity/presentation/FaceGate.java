package io.github.longshou.mcyukkuri.entity.presentation;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps the face of one body from leaping up from its low point to a bright one (a cry, then beaming a moment later). It remembers the
 * lowest {@link FaceMood#valence} it recently showed or was held in by a course and when; the face it may show rises from there as
 * {@code low + jump + elapsed * rise}, and a face above that is replaced by the nearest rung of a short ladder of faces it already has
 * (never a new face, never a removed one). Only upward jumps are limited: a fright or a pain passes at once. A carefree, composed
 * individual jumps further and recovers sooner; an attached, impulsive or uneasy one is slower ({@link #recovery}); a food it finds very
 * good lifts the ceiling for a while ({@link #boost}); a step of a course's recovery ladder lifts the low itself ({@link #lift}). Pure:
 * the arbiter owns one per body and feeds it the temper.
 */
public final class FaceGate {
    /** The range of {@link #recovery}: a detached, fully self-controlled, calm body and a clinging, impulsive, uneasy one. */
    static final float FASTEST = .7f * .7f, SLOWEST = 1.3f * 1.3f * 1.4f;

    /**
     * How long this individual takes to get over a hurt, as a factor on the usual time (user ruling on F 6.1): attachment and unease
     * lengthen it, self-control shortens it, so the carefree (detached, calm) recover fastest. .49 to 2.37. Shared by the face ceiling
     * and the length of a grief or of a discipline aftermath (mind/EmotionCourse).
     */
    public static float recovery(int attachment, int selfControl, float unease) {
        float worry = Math.clamp((unease - 35) / 45f, 0f, 1f);
        return (.7f + .6f * Math.clamp(attachment, 0, 100) / 100f) * (1.3f - .6f * Math.clamp(selfControl, 0, 100) / 100f) * (1 + .4f * worry);
    }

    /** A face this low or lower is a low the memory keeps; the memory never sinks below {@link #LOW_CAP}. */
    static final float FEEDS_FROM = -.35f, LOW_CAP = -.8f;
    /** A requested face from here up is limited; a plain face (sleep, yawn, neutral, chewing) always passes. */
    static final float LIMITS_FROM = .25f;
    static final int MIN_HOLD = 10, BOOST_TICKS = 200;

    /**
     * The rungs above the mood's own lowest one, in rising valence ({@code gate_upper} of the registry ladders); the first is the
     * plain face, so a damped smile falls to a calmer look of its own family and never to the work face (E3: pursed is only for real
     * effort). Every adjacent pair keeps the eye rule or passes a closed-eye face (scripts/check_face_fit.py reads the ladder and
     * {@link #FLOOR}).
     */
    static final List<String> UPPER = FaceLadders.list("gate_upper");
    /** The lowest rung by the mood of the remembered low: sad, angry, afraid ({@code gate_floor}). */
    static final Map<FaceMood, String> FLOOR = floors();

    private static Map<FaceMood, String> floors() {
        var out = new EnumMap<FaceMood, String>(FaceMood.class);
        for (var entry : FaceLadders.object("gate_floor").entrySet()) out.put(FaceMood.valueOf(entry.getKey()), entry.getValue().getAsString());
        return Map.copyOf(out);
    }

    /**
     * What the individual's own character gives: attachment (0-100), self-control (0-100) and unease (0-100). Carefree is the quick
     * end of {@link #recovery}; it widens the first jump and shortens the recovery.
     */
    public record Temper(int attachment, int selfControl, float unease) {
        public float recovery() { return FaceGate.recovery(attachment, selfControl, unease); }
        /** 1 at the fastest recovery, .5 at the usual (1), 0 at the slowest. */
        float carefree() {
            float r = recovery();
            return r <= 1 ? .5f + .5f * (1 - r) / (1 - FASTEST) : .5f - .5f * Math.min(1, (r - 1) / (SLOWEST - 1));
        }
        /** The rise allowed at once above the low: .4 for the slowest to recover up to 1 for the carefree. */
        float jump() { return .4f + .6f * carefree(); }
        /** Valence per tick: the whole scale in 600 ticks for the carefree, 1800 for the slowest. */
        float rise() { return 1.5f / (600 + 1200 * (1 - carefree())); }
    }

    /** 1: nothing remembered (every face passes). */
    private float low = 1;
    private long lowTick;
    private FaceMood lowMood = FaceMood.SAD;
    private float boost;
    private long boostEnd;
    private String held;
    private long heldSince;

    private float level(long now, Temper t) { return Math.min(1, low + (now - lowTick) * t.rise()); }

    /** The highest valence a face may show now. */
    public float ceiling(long now, Temper t) {
        return Math.min(1, level(now, t) + t.jump() + (now < boostEnd ? boost : 0));
    }

    /** The mood of the remembered low (sad, angry, afraid). */
    public FaceMood lowMood() { return lowMood; }

    /** The remembered low as it has risen by now (for the log). */
    public float low(long now, Temper t) { return level(now, t); }

    /** Remembers a face the body shows or is held in: a low one pins the memory and restarts its rise. */
    public void feed(String face, long now, Temper t) {
        float v = FaceMood.valence(face);
        if (v > FEEDS_FROM) return;
        v = Math.max(v, LOW_CAP);
        float now0 = level(now, t);
        if (v < now0) lowMood = FaceMood.of(face);
        low = Math.min(now0, v);
        lowTick = now;
    }

    /**
     * A real relief raises the remembered low to {@code face}'s valence (never lowers it): the course's recovery ladder lifts it to the
     * rung it has just left, so its next rung shows whatever the time since the cry.
     */
    public void lift(String face, long now, Temper t) {
        float v = FaceMood.valence(face);
        if (level(now, t) >= v) return;
        low = v;
        lowTick = now;
    }

    /** A very good thing (food of a grade) lifts the ceiling for a while, less for a self-controlled body; the stronger of two holds. */
    public void boost(float cause, long now, Temper t) {
        float lift = cause * (1 - .5f * t.selfControl() / 100f);
        if (now >= boostEnd || lift > boost) { boost = lift; boostEnd = now + BOOST_TICKS; }
    }

    /**
     * The face to show for the requested one. {@code feeds}: whether the requested face is a feeling to remember (a hunger or
     * tiredness face is not); {@code exempt}: a physical state passes whatever the memory says.
     */
    public String limit(String want, boolean feeds, boolean exempt, long now, Temper t) {
        if (feeds) feed(want, now, t);
        float v = FaceMood.valence(want);
        if (exempt || v < LIMITS_FROM) { held = null; return want; }
        float ceiling = ceiling(now, t);
        if (v <= ceiling) { held = null; return want; }
        String rung = rung(ceiling);
        if (held != null && !held.equals(rung) && now - heldSince < MIN_HOLD) rung = held;
        else if (!rung.equals(held)) { held = rung; heldSince = now; }
        return rung;
    }

    /** The face {@link #limit} would show for {@code want} now, asked without remembering or holding anything. */
    public String peek(String want, long now, Temper t) {
        return FaceMood.valence(want) < LIMITS_FROM || FaceMood.valence(want) <= ceiling(now, t) ? want : rung(ceiling(now, t));
    }

    /** The highest rung not above the ceiling; the mood's own lowest when even the first is above it. */
    private String rung(float ceiling) {
        String rung = FLOOR.getOrDefault(lowMood, FLOOR.get(FaceMood.SAD));
        for (var face : UPPER) if (FaceMood.valence(face) <= ceiling) rung = face;
        return rung;
    }
}
