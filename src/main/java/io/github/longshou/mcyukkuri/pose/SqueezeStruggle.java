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

        boolean bold = in.boldness() >= 58 || (in.boldness() - in.selfControl()) >= 15;
        boolean timid = !bold && in.boldness() <= 38;
        float temperAmp = bold ? 1.0f + 0.25f * ((in.boldness() - 50f) / 50f) : timid ? 0.85f : 0.92f;
        return new Motion(Math.clamp(base * temperAmp * strengthFade, 0f, 1f), timid, bold);
    }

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
     * One body's struggle on its own clock, counted in beats: a few beats of one burst, each of its own size and length, then a short pause. A bold
     * body beats hard and unevenly, a timid one in short quick jerks with longer pauses; as strength runs out the beats grow smaller, slower and
     * fewer. Strength follows the state softly, so nothing jumps when the struggle begins, weakens or ends.
     */
    public static final class Rhythm {
        /** Seconds in which the strength comes to what the state asks for. */
        private static final float EASE = 0.14f;
        private final int seed;
        private double beats, time = Double.NaN;
        private float strength;
        private Motion temper = Motion.NONE;

        public Rhythm(int seed) { this.seed = seed; }

        /** Moves on to {@code now} (seconds) with the struggle the state asks for; whether there is anything to show. */
        public boolean step(double now, Motion wanted) {
            float dt = Double.isNaN(time) ? 0 : (float) Math.clamp(now - time, 0, 0.25);
            time = now;
            if (wanted.active()) temper = wanted;
            strength += (wanted.intensity() - strength) * (1 - (float) Math.exp(-dt / EASE));
            if (strength <= 0.02f && !wanted.active()) { strength = 0; return false; }
            beats += dt * (temper.stiffen() ? 4.4f : temper.gritTeeth() ? 2.7f : 3.1f) * (0.45f + 0.55f * strength) * (0.78f + 0.44f * chance((long) Math.floor(beats), 3));
            return true;
        }
        public double beats() { return beats; }
        public float strength() { return strength; }
        public boolean timid() { return temper.stiffen(); }
        public boolean bold() { return temper.gritTeeth(); }

        /** The size (0..1) of one beat for one limb: uneven within a burst, next to nothing in the pause after it. */
        float size(long beat, int limb) {
            int length = timid() ? 5 : 6, most = timid() ? 3 : bold() ? 5 : 4;
            long burst = Math.floorDiv(beat, length);
            int strikes = Math.max(1, Math.round(most * (0.35f + 0.65f * strength)) - (chance(burst, 11) < 0.5f ? 1 : 0));
            if (Math.floorMod(beat, length) >= strikes) return 0.05f;
            return (timid() ? 0.5f + 0.3f * chance(beat, limb) : 0.6f + 0.4f * chance(beat, limb)) * (0.4f + 0.6f * strength);
        }
        /** A fixed number in 0..1 for this body, one beat and one question. */
        float chance(long beat, int question) {
            long h = seed * 0x9E3779B97F4A7C15L + beat * 0xC2B2AE3D27D4EB4FL + question * 0x165667B19E3779F9L;
            h = (h ^ h >>> 33) * 0xFF51AFD7ED558CCDL;
            h = (h ^ h >>> 33) * 0xC4CEB9FE1A85EC53L;
            return ((h ^ h >>> 33) >>> 40) / (float) (1 << 24);
        }
    }
}
