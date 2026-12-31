package io.github.longshou.mcyukkuri.pose;

/**
 * How hard and in what rhythm a body struggles while it is held against its will or squeezed: from its own state and temper ({@link #compute}) and
 * on its own clock ({@link Rhythm}). Which part of the body does it, and how that part moves, is {@link StruggleLimbs}. No Minecraft imports.
 */
public final class SqueezeStruggle {
    public static final int FLAG_GRIT_TEETH = 1;
    public static final int FLAG_STIFFEN = 2;

    /** Live inputs from the body's own state and personality (all ratios in {@code [0, 1]}, traits in {@code [0, 100]}). */
    public record Inputs(boolean held, boolean squeezed, boolean alive, boolean dying, boolean sleeping, boolean coldStiff,
                         float fear, float pain, int boldness, int selfControl, float healthRatio, float energyRatio) {}

    /** Strength of the struggle (0 when calm, spent, dying or released) and its temper: a timid body stiffens, a bold one grits its teeth. */
    public record Motion(float intensity, boolean stiffen, boolean gritTeeth) {
        public static final Motion NONE = new Motion(0f, false, false);
        public boolean active() { return intensity > 0.02f; }
    }

    private SqueezeStruggle() {}

    public static Motion compute(Inputs in) {
        if (!in.alive() || in.dying() || in.sleeping() || in.coldStiff() || (!in.held() && !in.squeezed())) return Motion.NONE;
        float health = Float.isFinite(in.healthRatio()) ? Math.clamp(in.healthRatio(), 0f, 1f) : 0f;
        float energy = Float.isFinite(in.energyRatio()) ? Math.clamp(in.energyRatio(), 0f, 1f) : 0f;
        // Struggling weakens as health and energy run out, stopping cleanly before death.
        if (health <= 0.10f || energy <= 0.06f) return Motion.NONE;
        float vitality = 0.60f * health + 0.40f * energy;
        float strengthFade = Math.clamp((vitality - 0.12f) / 0.28f, 0f, 1f);
        if (strengthFade <= 0f) return Motion.NONE;

        float fear = Float.isFinite(in.fear()) ? Math.clamp(in.fear(), 0f, 1f) : 0f;
        float pain = Float.isFinite(in.pain()) ? Math.clamp(in.pain(), 0f, 1f) : 0f;
        float distress = Math.max(fear, pain);
        float base = in.squeezed()
                ? 0.55f + 0.45f * distress
                : Math.clamp((distress - 0.20f) / 0.60f, 0f, 0.65f);
        if (base <= 0.01f) return Motion.NONE;

        boolean bold = gritsTeeth(in.boldness(), in.selfControl());
        boolean timid = !bold && in.boldness() <= 38;
        float temperAmp = bold ? 1.0f + 0.25f * ((in.boldness() - 50f) / 50f) : timid ? 0.85f : 0.92f;
        return new Motion(Math.clamp(base * temperAmp * strengthFade, 0f, 1f), timid, bold);
    }

    /** Whether a body of this temper sets its teeth against a hand that squeezes it. */
    public static boolean gritsTeeth(int boldness, int selfControl) { return boldness >= 58 || boldness - selfControl >= 15; }

    public static Motion fromSync(float intensity, int flags) {
        if (!Float.isFinite(intensity) || intensity <= 0.02f) return Motion.NONE;
        return new Motion(Math.clamp(intensity, 0f, 1f), (flags & FLAG_STIFFEN) != 0, (flags & FLAG_GRIT_TEETH) != 0);
    }

    public static int styleFlags(Motion m) {
        return (m.gritTeeth() ? FLAG_GRIT_TEETH : 0) | (m.stiffen() ? FLAG_STIFFEN : 0);
    }

    public static int intensityBucket(float intensity) {
        return Math.round(Math.clamp(Float.isFinite(intensity) ? intensity : 0f, 0f, 1f) * 10f);
    }

    /**
     * One burst, planned as it begins; times in seconds from its first strike. Before it the body gathers itself for {@code gather} seconds and is still,
     * then come the strikes {@code at}, each of its own {@code size} (0..1) and to its own {@code way} (-1 or 1); at {@code fall} what was held up sinks for
     * {@code settle} seconds, and it hangs spent until {@code end}, with one last twitch at {@code jerk}. {@code pace} stretches every time inside a
     * strike, {@code force} every angle.
     */
    record Burst(long number, float pace, float force, float gather, float[] at, float[] size, int[] way, float fall, float settle, float jerk, float end) {
        /** Of a body that is held and does not struggle: nothing happens. */
        static final Burst QUIET = new Burst(0, 1, 1, 1, new float[0], new float[0], new int[0], 0, 1, 99, 99);
    }

    /**
     * One body's struggle on its own clock (BRAID.md, 被双手捏住时的挣扎): stillness, a burst of separate strikes, exhaustion, and again. A bold body strikes
     * often and hard, a timid one gives a short jerk or two between trembling; a young one is quick and small with a strike more; the less strength is
     * left, the fewer strikes and the longer the rest, until only the twitch remains. Strength follows the state softly, so nothing jumps when the
     * struggle begins, weakens or ends.
     */
    public static final class Rhythm {
        /** Seconds in which the strength comes to what the state asks for. */
        private static final float EASE = 0.14f;
        /** Seconds from a strike of the tip to the answer of the body, at the pace of a grown one, and until that answer is at its height. */
        static final float ANSWER = 0.28f, HEIGHT = 0.13f;
        private final int seed;
        private double time = Double.NaN;
        private float strength, clock;
        private Motion temper = Motion.NONE;
        private Burst burst;

        public Rhythm(int seed) { this.seed = seed; }

        /** Moves on to {@code now} (seconds) with the struggle the state asks for in a body {@code grown} 0..1; whether there is anything to show. */
        public boolean step(double now, Motion wanted, float grown) {
            float dt = Double.isNaN(time) ? 0 : (float) Math.clamp(now - time, 0, 0.25);
            time = now;
            if (wanted.active()) temper = wanted;
            strength += (wanted.intensity() - strength) * (1 - (float) Math.exp(-dt / EASE));
            if (strength <= 0.02f && !wanted.active()) { strength = 0; burst = null; return false; }
            if (burst == null) begin(0, wanted.intensity(), grown);
            clock += dt;
            if (clock >= burst.end) begin(burst.number + 1, strength, grown);
            return true;
        }
        private void begin(long number, float left, float grown) {
            float young = 1 - Math.clamp(grown, 0, 1), pace = 1 - .37f * young, want = timid() ? 1 + chance(number, 1) : 3 + (bold() ? 2 : 1) * chance(number, 1);
            // What strength is left decides how many strikes are in it at all.
            float in = Math.clamp((left - .2f) / .45f, 0, 1);
            int strikes = Math.round((want + young * (1 + chance(number, 2))) * in);
            var at = new float[strikes];
            var size = new float[strikes];
            var way = new int[strikes];
            int first = chance(number, 3) < .5f ? -1 : 1, second = chance(number, 4) < .4f ? 2 : -1;
            for (int i = 0; i < strikes; i++) {
                at[i] = i == 0 ? 0 : at[i - 1] + pace * (.32f + .2f * chance(number, 10 + i));
                // Each a little smaller than the one before, now and then one is suddenly as big as the first.
                size[i] = i == 0 || i == second ? 1 : Math.max(.35f, .92f - .14f * i - .16f * chance(number, 20 + i));
                way[i] = (i & 1) == 0 ? first : -first;
            }
            float fall = strikes == 0 ? 0 : at[strikes - 1] + .46f * pace, settle = strikes == 0 ? 0 : pace * (.3f + .2f * chance(number, 5));
            float rest = Math.clamp((2.3f - 1.4f * left) * (.85f + .35f * chance(number, 6)) * (timid() ? 1.25f : 1), .8f, 2.5f);
            burst = new Burst(number, pace, (1 - .3f * young) * (timid() ? .84f : bold() ? 1 : .88f), pace * (.5f + .15f * chance(number, 7)), at, size, way, fall, settle,
                    fall + settle + (rest - .55f * pace) * (.5f + .4f * chance(number, 8)), fall + settle + rest);
            clock = -burst.gather;
        }
        /** The burst under way, and how many seconds after its first strike it is: negative while it gathers itself. */
        Burst burst() { return burst == null ? Burst.QUIET : burst; }
        float clock() { return burst == null ? -1 : clock; }
        double seconds() { return time; }
        public float strength() { return strength; }
        public boolean timid() { return temper.stiffen(); }
        public boolean bold() { return temper.gritTeeth(); }
        /** It has given up for now and pants, until it gathers itself again. */
        public boolean spent() { return burst != null && (burst.at.length == 0 || clock > burst.fall + .5f * burst.settle); }

        /** A fixed number in 0..1 for this body, one burst and one question. */
        float chance(long burst, int question) {
            long h = seed * 0x9E3779B97F4A7C15L + burst * 0xC2B2AE3D27D4EB4FL + question * 0x165667B19E3779F9L;
            h = (h ^ h >>> 33) * 0xFF51AFD7ED558CCDL;
            h = (h ^ h >>> 33) * 0xC4CEB9FE1A85EC53L;
            return ((h ^ h >>> 33) >>> 40) / (float) (1 << 24);
        }
    }
}
