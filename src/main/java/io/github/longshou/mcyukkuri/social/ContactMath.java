package io.github.longshou.mcyukkuri.social;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * Pure weighing for self-driven contact with people (no Minecraft imports): stray requests to be kept,
 * crowding when another stray is already asking, refusal reactions and ~1-day cooldowns shifted by character,
 * hesitant "want to, dare not" peeking distances, and the rare innocent-kind "take it easy" comfort.
 */
public final class ContactMath {
    public static final int DAY_TICKS = 24000;
    public static final double ASK_RANGE_MIN = 7.0, ASK_RANGE_MAX = 14.0;
    public static final double COMFORT_RANGE = 10.0;
    /** How long a witnessed player fight remains fresh in mind as "angry" (ticks, 30 s). */
    public static final int WITNESS_FIGHT_MEMORY = 600;
    /** A player visibly tired/wounded at or below these thresholds. */
    public static final float TIRED_HEALTH_RATIO = 0.60f;
    public static final int TIRED_FOOD_LEVEL = 10;
    /** Minimum continuous tendency at which an innocent kind body comforts a tired or angry player. */
    public static final double COMFORT_AT = 0.62;

    /** How a stray seeks a person without waiting for a badged pet or starvation. */
    public enum StrayStyle { PESTER, TIMID, HESITATE }

    /** How a person turned a stray's request down. */
    public enum Refusal { WALKED_AWAY, PUSHED_AWAY, STRUCK }

    /** Visible reaction after a stray's request is turned down. */
    public enum RefusalReaction { CURSE, SLINK, DROOP }

    private ContactMath() {}

    /** Distance (blocks) at which a stray notices and decides to seek a standing person. */
    public static double strayRange(double wish, double bold) {
        return ASK_RANGE_MIN + (ASK_RANGE_MAX - ASK_RANGE_MIN) * Math.clamp(.65 * wish + .35 * bold, 0, 1);
    }

    /**
     * Desire for a free stray to seek this person right now, penalized by felt wariness and by
     * seeing other strays already asking the same person (timid ones yield sooner than bold ones).
     * Positive means willing to approach and ask.
     */
    public static double strayAskWant(double wish, double feltWary, double bold, int visibleAskers) {
        double b = Math.clamp(bold, 0, 1);
        double crowdCost = Math.max(0, visibleAskers) * (.30 + .35 * (1 - b));
        return wish - .38 * Math.clamp(feltWary, 0, 1) * (1 - .45 * b) - crowdCost - .20;
    }

    /** Continuous character choice among pestering aloud, asking timidly, or wanting and daring not. */
    public static StrayStyle strayStyle(Temperament t, double wish, double feltWary, double insolence) {
        double bold = t.boldness() / 100.0;
        double pester = .80 * bold + .45 * Math.clamp(insolence, 0, 1) + .15 * wish - .60 * feltWary;
        double timid = .55 * wish + .25 * t.timid() + .18 * t.attached() - .35 * bold - .30 * feltWary;
        double hesitate = .78 * wish + .78 * feltWary - 1.00 * bold - .12 * t.patient();
        if (hesitate >= pester && hesitate >= timid) return StrayStyle.HESITATE;
        if (pester >= timid) return StrayStyle.PESTER;
        return StrayStyle.TIMID;
    }

    /** Stop distance (blocks) for a pestering stray. */
    public static double pesterStand(double bold) {
        return 2.2 - .6 * Math.clamp(bold, 0, 1);
    }

    /** Stop distance (blocks) for a timidly asking stray. */
    public static double timidStand(double feltWary, double wish) {
        return Math.clamp(2.6 + 1.1 * Math.clamp(feltWary, 0, 1) - .4 * Math.clamp(wish, 0, 1), 2.4, 3.8);
    }

    /** Partial approach distance (blocks) for a hesitant "wants to, dares not" body. */
    public static double hesitateStop(double wish, double feltWary, double bold) {
        return Math.clamp(3.0 + 2.0 * Math.clamp(feltWary, 0, 1) - .6 * Math.clamp(wish, 0, 1) - .4 * Math.clamp(bold, 0, 1), 2.6, 5.2);
    }

    /** Ticks a hesitant body stands looking after its partial approach. */
    public static int hesitateLookTicks(double feltWary, double curious) {
        return 30 + (int) Math.round(20 * Math.clamp(.5 * feltWary + .5 * curious, 0, 1));
    }

    /** Ticks a hesitant body peeps back after ducking away. */
    public static int hesitatePeekTicks(double wish, double curious) {
        return 40 + (int) Math.round(25 * Math.clamp(.6 * wish + .4 * curious, 0, 1));
    }

    /** Patience (ticks) an asking stray holds before treating silence as being walked away from. */
    public static int askPatience(StrayStyle style, Temperament t) {
        double p = t.patient();
        return switch (style) {
            case PESTER -> 300 + (int) Math.round(120 * p);
            case TIMID -> 220 + (int) Math.round(120 * p);
            case HESITATE -> 180 + (int) Math.round(80 * p);
        };
    }

    /** Reaction to being turned away, split by character and refusal severity. */
    public static RefusalReaction refusalReaction(Refusal refusal, Temperament t, double insolence) {
        if (refusal == Refusal.STRUCK) {
            return t.boldness() < 45 || t.timid() >= .55 ? RefusalReaction.SLINK : RefusalReaction.DROOP;
        }
        double curse = .85 * Math.clamp(insolence, 0, 1) + .45 * t.cocky() + (refusal == Refusal.PUSHED_AWAY ? .18 : 0) - .35 * t.patient();
        double slink = .80 * t.timid() + (refusal == Refusal.PUSHED_AWAY ? .18 : 0) - .30 * t.boldness() / 100.0;
        double droop = .55 * t.caring() + .35 * t.patient() + .15 * t.attached();
        if (curse >= .42 && curse >= slink && curse >= droop) return RefusalReaction.CURSE;
        if (slink >= droop) return RefusalReaction.SLINK;
        return RefusalReaction.DROOP;
    }

    /** Cooldown (ticks) before asking the same person again: about one game day, shifted by character and refusal severity. */
    public static int refusalCooldown(Refusal refusal, Temperament t) {
        double base = switch (refusal) {
            case WALKED_AWAY -> 22000;
            case PUSHED_AWAY -> 26000;
            case STRUCK -> 31000;
        };
        double shift = 1.0 + .18 * t.timid() + .12 * t.clever() - .16 * (t.boldness() / 100.0) - .08 * t.caring();
        return (int) Math.round(Math.clamp(base * shift, 16000, 42000));
    }

    /** Visible tired/wounded cue from a player's health or hunger (falls/fire lower health and count as tired/hurt, not angry). */
    public static boolean playerTired(float healthRatio, int foodLevel) {
        return healthRatio <= TIRED_HEALTH_RATIO || foodLevel <= TIRED_FOOD_LEVEL;
    }

    /** Single comfort reason: never after witnessed harm/squeeze/scold of yukkuri; angry only for non-yukkuri combat. */
    public static String comfortReason(boolean sawYukkuriHarm, boolean foughtNonYukkuri, float healthRatio, int foodLevel) {
        if (sawYukkuriHarm) return null;
        if (foughtNonYukkuri) return "player_angry";
        if (playerTired(healthRatio, foodLevel)) return "player_tired";
        return null;
    }

    /**
     * Continuous tendency to go say 「慢慢来」 to a tired or angry player:
     * only a few innocent, kind, curious, trusting bodies (strays, own pets, rarely wild).
     */
    public static double comfortTendency(Temperament t, Disposition.Group group, double guard,
                                         boolean harmed, boolean owned, double ownerDread) {
        if (harmed || group == Disposition.Group.SLAVE || t.cocky() >= .10 || t.friendliness() < 62) return 0;
        if (owned && ownerDread >= .35) return 0;
        double kind = ramp(t.friendliness(), 62, 88);
        double innocent = 1.0 - ramp(t.intelligence(), 25, 78);
        double curious = t.curious();
        double trust = owned ? 1.0 - Math.clamp(ownerDread, 0, 1) : 1.0 - ramp(guard, .25, .85);
        double groupBias = switch (group) {
            case OWNED -> .08;
            case STRAY -> .02;
            case WILD -> -.10;
            case OTHER -> -.04;
            case SLAVE -> -1;
        };
        return Math.max(0, groupBias + .40 * kind + .34 * innocent + .18 * curious + .26 * trust - .28 * Math.clamp(guard, 0, 1));
    }

    public static boolean comfortEligible(Temperament t, Disposition.Group group, double guard,
                                          boolean harmed, boolean owned, double ownerDread) {
        return comfortTendency(t, group, guard, harmed, owned, ownerDread) >= COMFORT_AT;
    }

    /** Stand distance (blocks) when comforting a tired or angry player. */
    public static double comfortStand(double guard, boolean owned) {
        return owned ? 1.7 : 1.8 + .8 * Math.clamp(guard, 0, 1);
    }

    /** How long (ticks) a comforting body stays quietly beside the player after speaking before going back to its day. */
    public static int comfortStayTicks(Temperament t) {
        return 40 + (int) Math.round(100 * Math.clamp(.6 * t.attached() + .4 * t.patient(), 0, 1));
    }
}
