package io.github.longshou.mcyukkuri.life;

/**
 * Pure stat-driven planning for a hungry body begging at an approaching player (the anti-loop record is the social BegLatch).
 * No Minecraft or world types; every range shifts continuously with the body's real stats.
 */
public final class HungryBeg {
    /** Sad droop give-up beat duration in ticks (2.0 s). */
    public static final int GIVE_UP_TICKS = 40;
    /** Extra distance margin (blocks) before a player is considered to have left an active beg. */
    public static final double LEAVE_MARGIN = 2.0;

    private HungryBeg() {}

    public enum Stance {
        /** Bold or clingy (or drawn by held food): approaches close, stops, tilts up and pleads. */
        CLOSE,
        /** Ordinary hungry body: stops at a comfortable short distance, faces the player, tilts up and pleads. */
        PLEAD,
        /** Fearful or very timid toward this player: keeps distance and peeks timidly. */
        TIMID,
        /** Very low energy: stays where it lies and weakly looks up. */
        WEARY
    }

    public record Context(
            float nutrition,
            float energy,
            int boldness,
            int attachment,
            int selfControl,
            int fear,
            boolean holdingFood) {}

    /** Extra fear-overcoming draw when the person visibly holds food this body can eat. */
    public static final double FOOD_DRAW = 0.35;

    public record Plan(Stance stance, double standDistance, int holdTicks, double engageRange,
                       double courage, int stageWalkTicks, int stagePauseTicks) {
        public Plan(Stance stance, double standDistance, int holdTicks, double engageRange) {
            this(stance, standDistance, holdTicks, engageRange, 0.5, 80, 0);
        }
    }

    private static double clamp01(double value) { return Math.clamp(value, 0.0, 1.0); }

    /** Hunger urgency in [0, 1] below {@link HungerDrive#URGENT}. */
    public static double hunger(float nutrition) {
        return clamp01((HungerDrive.URGENT - nutrition) / HungerDrive.URGENT);
    }

    /**
     * The one weighing of begging against fear: hunger overcomes fear of this person (moved by boldness).
     * Positive iff very hungry (below {@link HungerDrive#URGENT}), no food found itself, unharmed by them,
     * and hunger (plus held-food draw) outweighs felt wariness.
     */
    public static double weigh(float nutrition, double feltWariness, int boldness,
                               boolean holdingFood, boolean hasFoodNearby, boolean harmed) {
        if (nutrition >= HungerDrive.URGENT || hasFoodNearby || harmed) return -1.0;
        double h = hunger(nutrition);
        double b = clamp01(boldness / 100.0);
        double fearCost = clamp01(feltWariness) * (1.15 - 0.55 * b);
        return h + (holdingFood ? FOOD_DRAW : 0.0) - fearCost;
    }

    /** Fear ceiling above which the body will not beg from this player at all (20..65 by hunger and boldness). */
    public static double maxFear(float nutrition, int boldness) {
        return 30.0 + 25.0 * hunger(nutrition) + 10.0 * Math.clamp((boldness - 50) / 50.0, -1.0, 1.0);
    }

    /** Energy at or below which the body only looks up from where it lies: 16 (bold) to 26 (timid). */
    public static double wearyEnergy(int boldness) {
        return 16.0 + 10.0 * (1.0 - clamp01(boldness / 100.0));
    }

    /** Caution toward this player in [0, 1] from directed fear and innate timidity. */
    public static double caution(int fear, int boldness) {
        double fromFear = clamp01(fear / 30.0) * 0.75;
        double fromTimid = clamp01((35.0 - boldness) / 35.0) * 0.45;
        return clamp01(fromFear + fromTimid);
    }

    /** Eagerness to come close in [0, 1] from boldness, attachment and visible held food. */
    public static double eagerness(int boldness, int attachment, boolean holdingFood) {
        return clamp01(0.5 * clamp01(boldness / 100.0) + 0.5 * clamp01(attachment / 100.0) + (holdingFood ? 0.12 : 0.0));
    }

    /** Distance (blocks) at which a perceived player draws a hungry beg: 5.0..7.5 empty-handed, 7.0..10.0 holding food. */
    public static double engageRange(float nutrition, int boldness, int attachment, boolean holdingFood) {
        double h = hunger(nutrition);
        double e = eagerness(boldness, attachment, false);
        return holdingFood ? 7.0 + 1.5 * h + 1.5 * e : 5.0 + 1.5 * h + 1.0 * e;
    }

    /** Plans stance, stand distance, hold duration, engagement range and staged approach rhythm from real stats. */
    public static Plan plan(Context c) {
        double h = hunger(c.nutrition());
        double caution = caution(c.fear(), c.boldness());
        double eager = eagerness(c.boldness(), c.attachment(), c.holdingFood());
        double engage = engageRange(c.nutrition(), c.boldness(), c.attachment(), c.holdingFood());
        double courage = weigh(c.nutrition(), Math.max(caution * 0.8, c.fear() / 60.0), c.boldness(), c.holdingFood(), false, false);

        Stance stance;
        double standDist;
        if (c.energy() <= wearyEnergy(c.boldness())) {
            stance = Stance.WEARY;
            standDist = 0.0;
        } else if (caution >= 0.30 + 0.10 * h) {
            stance = Stance.TIMID;
            standDist = 3.2 + 1.4 * clamp01((caution - 0.30) / 0.70);
        } else if (eager >= 0.62) {
            stance = Stance.CLOSE;
            standDist = 1.90 - 0.55 * clamp01((eager - 0.62) / 0.38);
        } else {
            stance = Stance.PLEAD;
            standDist = 2.80 - 0.70 * clamp01(eager / 0.62);
        }

        double baseHold = 140.0 + 140.0 * clamp01(c.selfControl() / 100.0) + 50.0 * h + (c.holdingFood() ? 30.0 : 0.0);
        int holdTicks = (int) Math.round(baseHold * (1.0 - 0.35 * caution));
        int stageWalk = caution >= 0.18 ? 16 + (int) Math.round(18 * (1.0 - caution)) : 80;
        int stagePause = caution >= 0.18 ? 14 + (int) Math.round(20 * caution) : 0;
        return new Plan(stance, standDist, Math.clamp(holdTicks, 100, 360), engage, courage, stageWalk, stagePause);
    }

    /**
     * Routes the HOLD dialogue event from the same stance and food/owner facts that split the pose:
     * weary and timid keep their stance-specific pleas, insolent demanding held food uses {@code person_insolent_food},
     * held-food PLEAD/CLOSE keep the existing held-food events ({@code ask_food} / {@code human_food_ask}),
     * and empty-handed PLEAD/CLOSE use {@code forage_beg_empty}.
     */
    public static String holdEvent(Stance stance, boolean ownedByPlayer, boolean holdingFood) {
        return holdEvent(stance, ownedByPlayer, holdingFood, false);
    }

    public static String holdEvent(Stance stance, boolean ownedByPlayer, boolean holdingFood, boolean insolent) {
        if (stance == Stance.WEARY) return "forage_beg_weary";
        if (stance == Stance.TIMID) return "forage_beg_timid";
        if (holdingFood) return ownedByPlayer ? "ask_food" : insolent ? "person_insolent_food" : "human_food_ask";
        return "forage_beg_empty";
    }

    /** Dialogue event for the soft disappointed give-up beat when the player leaves or gives nothing. */
    public static String giveUpEvent() {
        return "forage_beg_giveup";
    }
}
