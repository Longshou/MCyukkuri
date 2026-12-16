package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.BodyStateRules;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;

/**
 * Pure stat-scaled intervals and presentation choices for going under cover from rain. Rain wets a body every 20 ticks;
 * how much of it a body takes before it turns for cover is an interval shifted by its personality — timid and clever
 * bodies start at the first drops, bold ones only once it is really wet — not a fixed trigger.
 */
public final class RainShelter {
    /** Wetness of rain on the body at which a body goes for cover: from the first drops (timid) to a soaking (bold). */
    private static final double TIMID = .5, BOLD = 5.5;
    /** How much of that interval a clever body takes off (it notices the weather sooner). */
    private static final double NOTICE = .3;

    private RainShelter() {}

    /** Wetness on this body at which rain is worth leaving: timid/clever near zero, bold later. */
    public static float tolerance(int boldness, int intelligence) {
        double later = Sight.ramp(boldness, 20, 80);
        double notice = 1 - NOTICE * Sight.ramp(intelligence, 20, 80);
        return (float) (TIMID + (BOLD - TIMID) * later * notice);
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
