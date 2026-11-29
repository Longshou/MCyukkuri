package io.github.longshou.mcyukkuri.entity.presentation;

import java.util.List;
import java.util.Map;

/**
 * Keeps the face of one body from leaping up from its low point to a bright one (a cry, then beaming a moment later). It remembers the
 * lowest {@link FaceMood#valence} it recently showed or was held in by a course and when; the face it may show rises from there as
 * {@code low + jump + elapsed * rise}, and a face above that is replaced by the nearest rung of a short ladder of faces it already has
 * (never a new face, never a removed one). Only upward jumps are limited: a fright or a pain passes at once. A carefree, uncontrolled
 * individual jumps further and recovers sooner; an attached, composed or uneasy one is slower; a food it finds very good lifts the
 * ceiling for a while ({@link #boost}). Pure: the arbiter owns one per body and feeds it the temper.
 */
public final class FaceGate {
    /** A face this low or lower is a low the memory keeps; the memory never sinks below {@link #LOW_CAP}. */
    static final float FEEDS_FROM = -.35f, LOW_CAP = -.8f;
    /** A requested face from here up is limited; while the gate is acting, from {@link #ARMED_FROM}, so a plain face does not flicker between the rung and itself. */
    static final float LIMITS_FROM = .25f, ARMED_FROM = 0f;
    static final int ARMED_TICKS = 40, MIN_HOLD = 10, BOOST_TICKS = 200;

    /**
     * The rungs above the mood's own lowest one, in rising valence. Every adjacent pair keeps the eye rule or passes a closed-eye face
     * (scripts/check_face_fit.py reads this row and {@link #FLOOR}).
     */
    static final List<String> UPPER = List.of("pursed", "satisfied", "closed_smile", "open_smile", "happy");
    /** The lowest rung by the mood of the remembered low: sad, angry, afraid. */
    static final Map<FaceMood, String> FLOOR = Map.of(FaceMood.SAD, "side_teary", FaceMood.ANGRY, "hmph", FaceMood.FEAR, "confused_small");

    /**
     * What the individual's own character gives: attachment (0-100), self-control (0-100) and unease (0-100). Carefree is the lack of
     * the first two, less a body that is uneasy; it widens the first jump and shortens the recovery.
     */
    public record Temper(int attachment, int selfControl, float unease) {
        float carefree() {
            float worry = Math.clamp((unease - 35) / 45f, 0f, 1f);
            return (200 - attachment - selfControl) / 200f * (1 - .4f * worry);
        }
        /** The rise allowed at once above the low: .4 for the attached and composed up to 1 for the carefree. */
        float jump() { return .4f + .6f * carefree(); }
        /** Valence per tick: the whole scale in 600 ticks for the carefree, 1800 for the attached and composed. */
        float rise() { return 1.5f / (600 + 1200 * (1 - carefree())); }
    }

    /** 1: nothing remembered (every face passes). */
    private float low = 1;
    private long lowTick;
    private FaceMood lowMood = FaceMood.SAD;
    private float boost;
    private long boostEnd;
    private String held;
    private long heldSince, armedUntil;

    private float level(long now, Temper t) { return Math.min(1, low + (now - lowTick) * t.rise()); }

    /** The highest valence a face may show now. */
    public float ceiling(long now, Temper t) {
        return Math.min(1, level(now, t) + t.jump() + (now < boostEnd ? boost : 0));
    }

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
        if (exempt || v < (now < armedUntil ? ARMED_FROM : LIMITS_FROM)) { held = null; return want; }
        float ceiling = ceiling(now, t);
        if (v <= ceiling) { held = null; return want; }
        String rung = rung(ceiling);
        if (held != null && !held.equals(rung) && now - heldSince < MIN_HOLD) rung = held;
        else if (!rung.equals(held)) { held = rung; heldSince = now; }
        armedUntil = now + ARMED_TICKS;
        return rung;
    }

    /** The highest rung not above the ceiling; the mood's own lowest when even the first is above it. */
    private String rung(float ceiling) {
        String rung = FLOOR.getOrDefault(lowMood, FLOOR.get(FaceMood.SAD));
        for (var face : UPPER) if (FaceMood.valence(face) <= ceiling) rung = face;
        return rung;
    }
}
