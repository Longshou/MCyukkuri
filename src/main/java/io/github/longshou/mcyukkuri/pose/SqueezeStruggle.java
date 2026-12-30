package io.github.longshou.mcyukkuri.pose;

/**
 * Pure stat-driven additive struggling motion while held against will or squeezed. Drives body wriggle,
 * thumb push-back, and appendage whipping (braids, side hair, ears, tails, wings) without disturbing hand
 * contact or the shared {@link SqueezeDeform} silhouette. No Minecraft imports.
 */
public final class SqueezeStruggle {
    public static final int FLAG_GRIT_TEETH = 1;
    public static final int FLAG_STIFFEN = 2;

    /** Live inputs from the body's own state and personality (all ratios in {@code [0, 1]}, traits in {@code [0, 100]}). */
    public record Inputs(boolean held, boolean squeezed, boolean alive, boolean dying, boolean sleeping, boolean coldStiff,
                         float fear, float pain, int boldness, int selfControl, float healthRatio, float energyRatio) {}

    /** Computed struggle motion parameters; {@link #intensity()} is 0 when calm, spent, dying, or released. */
    public record Motion(float intensity, float frequency, boolean stiffen, boolean gritTeeth) {
        public static final Motion NONE = new Motion(0f, 0f, false, false);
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
        float intensity = Math.clamp(base * temperAmp * strengthFade, 0f, 1f);
        float freq = 2.0f + 1.5f * intensity + (timid ? 2.2f : 0f);
        return new Motion(intensity, freq, timid, bold);
    }

    public static Motion fromSync(float intensity, int flags) {
        if (!Float.isFinite(intensity) || intensity <= 0.02f) return Motion.NONE;
        float c = Math.clamp(intensity, 0f, 1f);
        boolean stiffen = (flags & FLAG_STIFFEN) != 0;
        boolean grit = (flags & FLAG_GRIT_TEETH) != 0;
        return new Motion(c, 2.0f + 1.5f * c + (stiffen ? 2.2f : 0f), stiffen, grit);
    }

    public static int styleFlags(Motion m) {
        return (m.gritTeeth() ? FLAG_GRIT_TEETH : 0) | (m.stiffen() ? FLAG_STIFFEN : 0);
    }

    public static int intensityBucket(float intensity) {
        return Math.round(Math.clamp(Float.isFinite(intensity) ? intensity : 0f, 0f, 1f) * 10f);
    }

    /** Additive body yaw wriggle (degrees), bounded so hands stay seated on flanks. */
    public static float bodyYawDeg(float seconds, Motion m) {
        if (!m.active()) return 0f;
        float amp = (m.stiffen() ? 5.8f : m.gritTeeth() ? 7.5f : 6.4f) * m.intensity();
        double w = seconds * m.frequency() * Math.PI * 2.0;
        return amp * (float) (0.7 * Math.sin(w) + 0.3 * Math.sin(w * 2.13 + 0.7));
    }

    /** Additive body roll tilt (degrees) while wriggling inside the grip. */
    public static float bodyRollDeg(float seconds, Motion m) {
        if (!m.active()) return 0f;
        float amp = (m.stiffen() ? 5.4f : m.gritTeeth() ? 6.5f : 5.8f) * m.intensity();
        double w = seconds * m.frequency() * Math.PI * 2.0;
        return amp * (float) Math.sin(w * 0.87 + 1.1);
    }

    /** Additive body pitch (degrees): bold pushes back against the thumb (+), timid curls inward (-). */
    public static float bodyPitchDeg(float seconds, Motion m) {
        if (!m.active()) return 0f;
        double w = seconds * m.frequency() * Math.PI * 2.0;
        float pulse = 0.5f + 0.5f * (float) Math.sin(w * 0.65);
        float base = m.stiffen() ? -2.0f : m.gritTeeth() ? 5.2f : 2.5f;
        return base * m.intensity() * (0.55f + 0.45f * pulse);
    }

    /**
     * Additive whip/beat angle (degrees) for one joint of a braid, side lock, ear, tail or wing.
     * {@code side} is -1 (left) or +1 (right); {@code depth} increases outward so motion propagates root-to-tip.
     */
    public static float appendageWaveDeg(float seconds, Motion m, int side, int depth, float baseAmp) {
        if (!m.active()) return 0f;
        float s = side < 0 ? -1f : 1f;
        float styleScale = m.stiffen() ? 0.90f : m.gritTeeth() ? 1.25f : 1.02f;
        float lag = 0.42f * Math.max(0, depth);
        double w = seconds * m.frequency() * Math.PI * 2.0 - lag + (side < 0 ? 0.0 : 0.85);
        float wave = (float) (0.72 * Math.sin(w) + 0.28 * Math.sin(w * 1.9 + 0.4));
        return s * baseAmp * styleScale * m.intensity() * wave;
    }
}
