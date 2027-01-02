package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.BodyStateRules;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;

/**
 * Pure stat-scaled intervals and presentation choices for going under cover from rain. Rain wets a body every 20 ticks;
 * how much of it a body takes before it turns for cover is an interval shifted by its personality — timid and clever
 * bodies start at the first drops, bold ones only once it is really wet — not a fixed trigger. Hunger never forbids
 * cover: a hungry body may dash out briefly while still dry, and shelter takes priority again before soaking threatens.
 */
public final class RainShelter {
    /** Nutrition below which a dry body may risk a brief dash into rain for nearby food before retreating under cover again. */
    public static final float DRY_NUTRITION = 30f;
    /** Wetness of rain on the body at which a body goes for cover: from the first drops (timid) to a soaking (bold). */
    private static final double TIMID = .5, BOLD = 5.5;
    /** How much of that interval a clever body takes off (it notices the weather sooner). */
    private static final double NOTICE = .3;
    /** Intelligence threshold where an adult reads darkening clouds and acts before getting wet. */
    private static final int CLEVER_EARLY_INT = 70, CLEVER_PREPARE_INT = 65;

    private RainShelter() {}

    /** Wetness on this body at which rain is worth leaving: timid/clever near zero, bold later. */
    public static float tolerance(int boldness, int intelligence) {
        double later = Sight.ramp(boldness, 20, 80);
        double notice = 1 - NOTICE * Sight.ramp(intelligence, 20, 80);
        return (float) (TIMID + (BOLD - TIMID) * later * notice);
    }

    /** Wetness ceiling for a hungry body making one short dash outdoors (0 when not hungry enough to risk rain). */
    public static float dashWetLimit(float nutrition, float healthRatio, boolean storm) {
        if (nutrition >= DRY_NUTRITION) return 0f;
        float hunger = Math.clamp((DRY_NUTRITION - nutrition) / DRY_NUTRITION, 0f, 1f);
        float healthFactor = Math.clamp(0.35f + 0.65f * healthRatio, 0.35f, 1f);
        return (6f + 10f * hunger) * healthFactor * (storm ? 0.5f : 1f);
    }

    /** Max horizontal distance (blocks) a hungry dry body may dash out of cover for visible food in rain (0 when disallowed). */
    public static int dashMaxRange(float nutrition, float healthRatio, boolean storm) {
        if (nutrition >= DRY_NUTRITION || storm && healthRatio < 0.5f) return 0;
        float hunger = Math.clamp((DRY_NUTRITION - nutrition) / DRY_NUTRITION, 0f, 1f);
        float healthFactor = Math.clamp(0.35f + 0.65f * healthRatio, 0.35f, 1f);
        return (int) Math.max(1, Math.round((3.0 + 3.0 * hunger) * healthFactor * (storm ? 0.5 : 1.0)));
    }

    /**
     * Rain cost for a body weighing one sweep step outdoors based on how wet it would really get ({@code wetPerSecond}):
     * 0 when nothing wets it (sheltered or raincoated), otherwise migrate's weighing of hunger, boldness, storm and distance
     * (or {@link Double#POSITIVE_INFINITY} when staying dry beats the risk).
     */
    public static double forageRainCost(float nutrition, float wetness, float healthRatio, int boldness,
                                        boolean storm, double distance, float wetPerSecond) {
        if (wetPerSecond <= 0f) return 0.0;
        float limit = dashWetLimit(nutrition, healthRatio, storm);
        if (limit <= 0f || wetness >= limit || storm && healthRatio < 0.5f) return Double.POSITIVE_INFINITY;
        double hunger = Math.clamp((DRY_NUTRITION - nutrition) / DRY_NUTRITION, 0.0, 1.0);
        double bold = Math.clamp(boldness / 100.0, 0.0, 1.0);
        double urgency = hunger * (0.65 + 0.55 * bold);
        double cost = (storm ? 0.45 : 0.20) + 0.45 * Math.clamp(wetness / limit, 0.0, 1.0) + 0.05 * Math.max(0.0, distance);
        return urgency >= cost ? cost : Double.POSITIVE_INFINITY;
    }

    /** Whether taking cover is urgent right now: fed, hurt, wet past dash ceiling, or in a storm unless dry starving adult. */
    public static boolean coverUrgent(float wetness, float tolerance, float healthRatio, boolean storm,
                                      float nutrition, boolean adult) {
        if (nutrition >= DRY_NUTRITION) return true;
        if (healthRatio < 0.5f || wetness >= dashWetLimit(nutrition, healthRatio, storm)) return true;
        return storm && (!adult || wetness > tolerance);
    }

    /** Competing shelter desire on 0..95, rising with wetness past tolerance, lost health, storm, perceived spell length and cleverness. */
    public static double coverDesire(float wetness, float tolerance, float healthRatio, boolean storm, float nutrition,
                                     int rainRunTicks, int intelligence, boolean adult) {
        if (!coverUrgent(wetness, tolerance, healthRatio, storm, nutrition, adult)) {
            float limit = Math.max(1f, dashWetLimit(nutrition, healthRatio, storm));
            return Math.clamp(24.0 + 14.0 * Math.clamp(wetness / limit, 0f, 1f), 24.0, 38.0);
        }
        float wetSpan = Math.clamp((wetness - tolerance) / Math.max(1f, 100f - tolerance), 0f, 1f);
        double wetUrgency = Math.sqrt(wetSpan);
        float loss = Math.clamp(1f - healthRatio, 0f, 1f);
        float spell = Math.clamp(rainRunTicks / 1200f, 0f, 1f);
        double clever = adult ? Sight.ramp(intelligence, 45, 90) : 0.0;
        return Math.clamp(52.0 + 43.0 * wetUrgency + 12.0 * loss + (storm ? 10.0 : 0.0) + 6.0 * spell + 4.0 * clever, 52.0, 95.0);
    }

    /** Clever, experienced adults turn for cover as soon as rain clouds darken or a storm builds. */
    public static boolean darkeningEarlyCover(boolean darkening, boolean storm, int intelligence, boolean adult) {
        return adult && intelligence >= CLEVER_EARLY_INT && (darkening || storm);
    }

    /** Clever, experienced adults grab food slightly earlier when the sky darkens before they take cover. */
    public static boolean preparesForStorm(boolean darkening, int intelligence, boolean adult, float nutrition) {
        return adult && intelligence >= CLEVER_PREPARE_INT && darkening && nutrition < 65f;
    }

    /** How much a body just out of the water wants to shake it off (0..100): above its leisure and everyday errands, more the wetter
     *  it is and the less wetness it bears (timid and clever bodies mind it most). An urgent offer still goes first by its tier. */
    public static double shakeDesire(float wetness, float tolerance) {
        double soaked = Math.clamp((wetness - WeatherReaction.SHAKE_WETNESS) / 40.0, 0.0, 1.0);
        double fussy = Math.clamp((BOLD - tolerance) / (BOLD - TIMID), 0.0, 1.0);
        return 64.0 + 20.0 * soaked + 10.0 * fussy;
    }

    /**
     * The face of a body turning for cover: rain is deadly to a yukkuri, so none looks calm. It is the exposure face of the body's own
     * band: a bold adult tenses and bears it, an ordinary adult looks worried, the young and the timid are afraid; wetness alone
     * brings no tears (E1, rule 3).
     */
    public static String face(boolean adult, int boldness, boolean timid) {
        return StateOverrides.activity("exposure.damp", BodyStateRules.exposureBand(adult, boldness, timid, false, true, false));
    }

    /** {@link #face(boolean, int, boolean)} of this body. */
    public static String face(YukkuriEntity y) {
        var personality = y.life().personality();
        return face(!y.isBaby(), personality.boldness(), personality.temperament().is(Gate.TIMID));
    }

    /** The one short line spoken when a body turns for cover. */
    public static String line() { return "rain_run"; }
}
