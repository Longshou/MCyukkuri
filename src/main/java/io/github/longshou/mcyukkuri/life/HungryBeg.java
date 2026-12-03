package io.github.longshou.mcyukkuri.life;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Pure stat-driven planning and anti-loop memory for a hungry body begging at an approaching player.
 * No Minecraft or world types; every range shifts continuously with the body's real stats.
 */
public final class HungryBeg {
    /** Minimum ticks before repeating an unsuccessful empty-hand beg at the same player (doubles per attempt). */
    static final int FIRST_COOLDOWN = 400;
    /** Maximum unsuccessful begs at one player per hunger round before waiting to be fed. */
    static final int MAX_ATTEMPTS = 3;
    /** Additional nutrition drop required before retrying the same player under the same empty-hand condition. */
    static final float WORSE_NUTRITION = 8f;
    /** Bounded per-entity player memory cap (oldest evicted first). */
    static final int MEMORY_CAP = 16;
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

    public record Plan(Stance stance, double standDistance, int holdTicks, double engageRange) {}

    private static double clamp01(double value) { return Math.clamp(value, 0.0, 1.0); }

    /** Hunger urgency in [0, 1] below {@link HungerDrive#URGENT}. */
    public static double hunger(float nutrition) {
        return clamp01((HungerDrive.URGENT - nutrition) / HungerDrive.URGENT);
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

    /** Plans stance, stand distance, hold duration and engagement range from the body's real stats. */
    public static Plan plan(Context c) {
        double h = hunger(c.nutrition());
        double caution = caution(c.fear(), c.boldness());
        double eager = eagerness(c.boldness(), c.attachment(), c.holdingFood());
        double engage = engageRange(c.nutrition(), c.boldness(), c.attachment(), c.holdingFood());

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
        return new Plan(stance, standDist, Math.clamp(holdTicks, 100, 360), engage);
    }

    /**
     * Routes the HOLD dialogue event from the same stance and food/owner facts that split the pose:
     * weary and timid keep their stance-specific pleas, held-food PLEAD/CLOSE keep the existing held-food
     * events ({@code ask_food} / {@code human_food_ask}), and empty-handed PLEAD/CLOSE use {@code forage_beg_empty}.
     */
    public static String holdEvent(Stance stance, boolean ownedByPlayer, boolean holdingFood) {
        if (stance == Stance.WEARY) return "forage_beg_weary";
        if (stance == Stance.TIMID) return "forage_beg_timid";
        if (holdingFood) return ownedByPlayer ? "ask_food" : "human_food_ask";
        return "forage_beg_empty";
    }

    /** Dialogue event for the soft disappointed give-up beat when the player leaves or gives nothing. */
    public static String giveUpEvent() {
        return "forage_beg_giveup";
    }

    /**
     * Runtime-only, bounded memory of unsuccessful begs per player. Prevents wait-expire-wait loops while allowing a
     * retry when conditions genuinely change (player now holds food, cooldown passed and hunger worsened, or fed and
     * hungry again in a later round). Not saved.
     */
    public static final class Memory {
        private record Entry(float nutrition, long nextAt, int count, boolean sawFood) {}

        private final Map<UUID, Entry> entries = new LinkedHashMap<>();

        /** True when this body may start a hungry beg at {@code player} now. */
        public boolean allows(UUID player, long now, float nutrition, boolean holdingFood) {
            Entry prev = entries.get(player);
            if (prev == null) return true;
            // Pulling out food after an empty-handed give-up is a genuine changed condition.
            if (holdingFood && !prev.sawFood) return true;
            if (prev.count >= MAX_ATTEMPTS || now < prev.nextAt) return false;
            return nutrition <= prev.nutrition - WORSE_NUTRITION;
        }

        /** Records an unsuccessful beg (player left or gave nothing). */
        public void ended(UUID player, long now, float nutrition, boolean sawFood) {
            Entry prev = entries.get(player);
            int count = prev == null ? 0 : prev.count;
            long cooldown = (long) FIRST_COOLDOWN << Math.min(count, 4);
            if (prev == null && entries.size() >= MEMORY_CAP) {
                entries.remove(entries.keySet().iterator().next());
            }
            entries.put(player, new Entry(nutrition, now + cooldown, count + 1, sawFood));
        }

        /** Clears the hunger round's give-up memory once the body is fed out of urgent hunger. */
        public void fed(float nutrition) {
            if (nutrition >= HungerDrive.URGENT) entries.clear();
        }

        int size() { return entries.size(); }
    }
}
