package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;

/**
 * Pure decisions the arbiter takes from a body's real state before ranking the face sources (design presentation-priorities
 * rules 1 and 3): which exposure band a body is in (comfort faces are suppressed then) and which weakness baseline row a weak
 * body takes (tears only for a real hurt). No entity types: the arbiter reads the body and passes the facts.
 */
public final class BodyStateRules {
    private BodyStateRules() {}

    /**
     * Rule 6: the clips that only a young body on a hat brim or in the cradle plays (brim play and the cradle rest). Any other
     * body, whatever source asked for the clip, never plays one; {@link #eligibleClip} replaces it at the one publish point.
     */
    public static boolean youngOnlyClip(String clip) {
        return clip.equals(YukkuriAction.HAT_CRADLE.id()) || clip.equals(YukkuriAction.HAT_BRIM.id())
                || clip.equals(YukkuriAction.KID_BRIM_SPLASH.id()) || clip.equals(YukkuriAction.KID_MIMIC_PADDLE.id())
                || clip.equals(YukkuriAction.KID_HIDE_BEHIND.id()) || clip.equals(YukkuriAction.KID_BRIM_HUDDLE.id())
                || clip.equals(YukkuriAction.BOAT_RIM_PEEK.id());
    }

    /**
     * The clip an adult body may play in place of {@code clip}: the clip itself unless it is young-only, then the hull's
     * supported drift when the adult is resting on a placed hat whose form has it, else the plain idle.
     */
    public static String eligibleClip(String clip, boolean adult, boolean onPlacedHat, boolean hasDrift) {
        if (!adult || !youngOnlyClip(clip)) return clip;
        return onPlacedHat && hasDrift ? YukkuriAction.BOAT_DRIFT.id() : YukkuriAction.IDLE.id();
    }

    /** The band of the exposure state ("" when the body is comfortable): a bold adult endures (brave), a cold body shivers
     *  (chill), the young, the timid and the frightened are afraid (scared), any other adult only looks concerned. */
    public static String exposureBand(boolean adult, int boldness, boolean timid, boolean cold, boolean soaked, boolean frightened) {
        if (!cold && !soaked && !frightened) return "";
        if (adult && boldness >= 60 && !timid) return "brave";
        if (cold && !frightened) return "chill";
        if (!adult || timid || boldness < 40 || frightened) return "scared";
        return "concern";
    }

    /**
     * A face that rests on comfort: a smile, a plain or thinking face, or the work face (pursed). A body in danger (wet in rain
     * past its tolerance, or frightened) lets none of them paint over its state: rain is deadly to a yukkuri, so even a paddler
     * or a porter shows it, not its calm work face.
     */
    public static boolean calm(String face) {
        if (FaceRules.Mood.of(face) == FaceRules.Mood.JOY) return true;
        PresentationFit.Face classified = PresentationFit.RULES.faces().get(face);
        return classified != null && classified.family().equals("neutral") || face.equals("pursed");
    }

    /** The weakness baseline state of a body past the warning band: drowsy at low energy, tearful only for a real hurt, else
     *  the dry tired baseline (fatigue, wetness or hunger alone never bring tears, E1/E5). */
    public static String weaknessState(boolean lowEnergy, boolean hurt) {
        if (lowEnergy) return "tired.sleepy";
        return hurt ? "tired.teary" : "tired.dry";
    }

    /** The clip family a rider on a placed hat falls to, in the fixed order of the arbiter's rider pick (rule 6: the adult
     *  exclusion only applies to the final brim/cradle rest pick, never above labour, sleep, meals or a reaction). */
    public enum HatRider { BOAT_LABOR, LABOR, POSTPARTUM, HAT_WALK, SLEEP, MEAL, TOILET, REACTION, BOAT_BROOD, DRIFT, IDLE, BRIM, CRADLE }

    /**
     * The ordered rider pick of {@code PresentationArbiter.hatRiderAction}: labour, postpartum, hat-walk, sleep, meal, the
     * distinctive in-hat beats and an own reaction keep their clips for riders of every age; a brooding adult on a hull with the
     * clip plays {@link HatRider#BOAT_BROOD}; only the final resting pose picks between the young's brim/cradle and the adult's
     * supported rest (the hull's drift when the form has it, else idle).
     */
    public static HatRider hatRider(boolean adult, boolean labor, boolean cabinBirth, boolean postpartum, boolean hatWalk,
                                    boolean sleeping, boolean meal, boolean toiletBeats, boolean reaction, boolean onBrim,
                                    boolean hasDrift) {
        return hatRider(adult, labor, cabinBirth, postpartum, hatWalk, sleeping, meal, toiletBeats, reaction, false, false, onBrim, hasDrift);
    }

    public static HatRider hatRider(boolean adult, boolean labor, boolean cabinBirth, boolean postpartum, boolean hatWalk,
                                    boolean sleeping, boolean meal, boolean toiletBeats, boolean reaction, boolean brooding,
                                    boolean hasBrood, boolean onBrim, boolean hasDrift) {
        if (labor) return cabinBirth ? HatRider.BOAT_LABOR : HatRider.LABOR;
        if (postpartum) return HatRider.POSTPARTUM;
        if (hatWalk) return HatRider.HAT_WALK;
        if (sleeping) return HatRider.SLEEP;
        if (meal) return HatRider.MEAL;
        if (toiletBeats) return HatRider.TOILET;
        if (reaction) return HatRider.REACTION;
        if (adult && brooding && hasBrood) return HatRider.BOAT_BROOD;
        if (!adult) return onBrim ? HatRider.BRIM : HatRider.CRADLE;
        return hasDrift ? HatRider.DRIFT : HatRider.IDLE;
    }
}
