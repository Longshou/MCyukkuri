package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * Pure stat-driven ranges and beat choices for a yukkuri waiting while a player holds the care wheel open on it
 * (docs/features/pets-and-shop.md). No Minecraft or entity types: unit-tested directly.
 */
public final class WheelWaitMath {
    /** How this yukkuri relates to the player holding the wheel. */
    public enum Role { OWN_PET, OTHER_PET, STRAY }

    /** What the yukkuri decides to do after its questioning beat goes unanswered. */
    public enum AfterQuestion { KEEP_WAITING, WANDER_OFF }

    /** How far the wait had got when it ended normally; picks the closing beat the player reads. */
    public enum Closing { ATTENDED, QUESTIONED, KEPT }

    /** One bounded reaction beat (clip, face, existing dialogue event id or empty). */
    public record Beat(YukkuriAction clip, String face, String line) {}

    /**
     * Snapshot of the waiting individual's live numbers.
     *
     * @param role        own pet, another owner's pet, or free/stray/house
     * @param badgeGrade  effective badge tier id (0 = none, 1 = bronze, 2 = silver, 3 = gold, 4 = diamond)
     * @param selfControl 0..100 (patience axis)
     * @param boldness    0..100
     * @param obedience   0..100 (read for own pets)
     * @param closeness   directed closeness toward this player
     * @param fear        directed fear toward this player (0..100)
     * @param dread       {@link OwnerFear#dread} toward this player (0..1; 0 for non-own pets)
     * @param wariness    {@code SocialDisposition.humanWariness} toward this player (0..1)
     * @param seed        stable per-entity seed for deterministic individual interval spread
     */
    public record Subject(
            Role role,
            int badgeGrade,
            int selfControl,
            int boldness,
            int obedience,
            int closeness,
            int fear,
            double dread,
            double wariness,
            long seed) {
        public boolean badged() { return badgeGrade >= 1; }
    }

    /** Hard cap on any wheel-wait session (30 s): guarantees no body stays frozen if a close packet is missed. */
    public static final int MAX_TOTAL_TICKS = 600;
    /** Maximum ticks the player may be out of sight/perception before the wait ends on its own (2 s). */
    public static final int OCCLUSION_GRACE = 40;
    /** Extra slack (blocks) over wheel open reach before a player walking away ends the wait. */
    public static final double REACH_SLACK = 2.0;

    // Initial wait before the questioning beat (ticks, 20 ticks = 1 s).
    public static final int OWN_BADGED_MIN = 80, OWN_BADGED_MAX = 210;
    public static final int OWN_UNBADGED_MIN = 60, OWN_UNBADGED_MAX = 175;
    public static final int OTHER_BADGED_MIN = 60, OTHER_BADGED_MAX = 145;
    public static final int OTHER_UNBADGED_MIN = 45, OTHER_UNBADGED_MAX = 120;
    public static final int STRAY_MIN = 35, STRAY_MAX = 100;

    // Comfort distance band (blocks) for fearful strays and other people's pets (stays inside 5-block wheel reach).
    public static final double COMFORT_MIN = 2.4, COMFORT_MAX = 4.1;

    private static final int SALT_QUESTION = 301;
    private static final int SALT_STAY_CUT = 302;

    private WheelWaitMath() {}

    /** Deterministic per-individual offset in {@code [-1, 1]} (never consumes any shared RNG). */
    static double unitJitter(long seed, int salt) {
        long z = seed ^ (salt * 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        double u = (z >>> 11) * (1.0 / (1L << 53));
        return u * 2.0 - 1.0;
    }

    /**
     * Ticks spent waiting attentively before the questioning beat fires.
     * Driven by patience ({@code selfControl}), badge courtesy (bronze and up), obedience (own pets) and wariness.
     */
    public static int questionTicks(Subject s) {
        double patient = Temperament.ramp(s.selfControl(), 20, 80);
        int badge = Math.clamp(s.badgeGrade(), 0, 4);
        double wary = Math.clamp(s.wariness(), 0, 1);
        double close = Temperament.ramp(s.closeness(), 0, 30);
        double jitter = 1.0 + 0.08 * unitJitter(s.seed(), SALT_QUESTION);
        return switch (s.role()) {
            case OWN_PET -> {
                double obey = Temperament.ramp(s.obedience(), 20, 90);
                double base = 70.0 + 70.0 * patient + 20.0 * obey + (badge >= 1 ? 20.0 + 6.0 * (badge - 1) : 0.0);
                int lo = badge >= 1 ? OWN_BADGED_MIN : OWN_UNBADGED_MIN;
                int hi = badge >= 1 ? OWN_BADGED_MAX : OWN_UNBADGED_MAX;
                yield Math.clamp((int) Math.round(base * jitter), lo, hi);
            }
            case OTHER_PET -> {
                double base = 55.0 + 50.0 * patient + 10.0 * close - 15.0 * wary + (badge >= 1 ? 15.0 + 4.0 * (badge - 1) : 0.0);
                int lo = badge >= 1 ? OTHER_BADGED_MIN : OTHER_UNBADGED_MIN;
                int hi = badge >= 1 ? OTHER_BADGED_MAX : OTHER_UNBADGED_MAX;
                yield Math.clamp((int) Math.round(base * jitter), lo, hi);
            }
            case STRAY -> {
                double base = 40.0 + 45.0 * patient + 15.0 * close - 15.0 * wary;
                yield Math.clamp((int) Math.round(base * jitter), STRAY_MIN, STRAY_MAX);
            }
        };
    }

    /**
     * Ticks held after the questioning beat starts (at least the tilted-head clip length) before deciding whether to
     * keep waiting or wander off.
     */
    public static int followTicks(Subject s) {
        double patient = Temperament.ramp(s.selfControl(), 20, 80);
        return switch (s.role()) {
            case OWN_PET -> Math.clamp((int) Math.round(45.0 + 35.0 * patient + (s.badged() ? 10.0 : 0.0)), 45, 90);
            case OTHER_PET -> Math.clamp((int) Math.round(40.0 + 25.0 * patient), 40, 65);
            case STRAY -> Math.clamp((int) Math.round(35.0 + 20.0 * patient), 35, 55);
        };
    }

    /**
     * Continuous willingness to stay waiting after the questioning beat (0..1).
     * Own pets weigh closeness, obedience, dread of their keeper, badge courtesy and patience; others weigh closeness,
     * patience and wariness.
     */
    public static double stayScore(Subject s) {
        double patient = Temperament.ramp(s.selfControl(), 20, 80);
        int badge = Math.clamp(s.badgeGrade(), 0, 4);
        double badgeBonus = badge >= 1 ? 0.12 + 0.04 * (badge - 1) : 0.0;
        double wary = Math.clamp(s.wariness(), 0, 1);
        return switch (s.role()) {
            case OWN_PET -> {
                double close = Temperament.ramp(s.closeness(), -5, 30);
                double obey = Temperament.ramp(s.obedience(), 20, 85);
                double dread = Math.clamp(s.dread(), 0, 1);
                yield Math.clamp(0.48 * close + 0.28 * obey + 0.10 * patient + badgeBonus + 0.60 * dread, 0.0, 1.0);
            }
            case OTHER_PET -> {
                double close = Temperament.ramp(s.closeness(), 0, 30);
                yield Math.clamp(0.55 * close + 0.14 * patient + 0.50 * badgeBonus - 0.35 * wary, 0.0, 1.0);
            }
            case STRAY -> {
                double close = Temperament.ramp(s.closeness(), 0, 30);
                yield Math.clamp(0.55 * close + 0.12 * patient - 0.45 * wary, 0.0, 1.0);
            }
        };
    }

    /** Per-individual stay cutoff inside {@code [0.44, 0.56]} (interval rather than a single hard threshold). */
    public static double stayCutoff(long seed) {
        return 0.50 + 0.06 * unitJitter(seed, SALT_STAY_CUT);
    }

    /** Whether this individual keeps waiting after its questioning beat or wanders off on its own. */
    public static AfterQuestion afterQuestion(Subject s) {
        return stayScore(s) >= stayCutoff(s.seed()) ? AfterQuestion.KEEP_WAITING : AfterQuestion.WANDER_OFF;
    }

    /**
     * Bounded extra ticks a body that chose {@link AfterQuestion#KEEP_WAITING} stays before timing out safely.
     * Combined with {@link #questionTicks} and {@link #followTicks}, total wait is always capped at {@link #MAX_TOTAL_TICKS}.
     */
    public static int extraWaitTicks(Subject s) {
        double patient = Temperament.ramp(s.selfControl(), 20, 80);
        int badge = Math.clamp(s.badgeGrade(), 0, 4);
        return switch (s.role()) {
            case OWN_PET -> {
                double close = Temperament.ramp(s.closeness(), -5, 30);
                int raw = (int) Math.round(160.0 + 120.0 * patient + 40.0 * close + (badge >= 1 ? 20.0 + 10.0 * (badge - 1) : 0.0));
                yield Math.clamp(raw, 160, 370);
            }
            case OTHER_PET -> Math.clamp((int) Math.round(100.0 + 80.0 * patient), 100, 180);
            case STRAY -> Math.clamp((int) Math.round(80.0 + 60.0 * patient), 80, 140);
        };
    }

    /**
     * Distance (blocks) a fearful stray or another owner's pet tries to keep from the player while waiting; 0 when it
     * stands its ground (always 0 for own pets and calm bold bodies).
     */
    public static double comfortDistance(Subject s) {
        if (s.role() == Role.OWN_PET) return 0.0;
        if (s.fear() < 10 && s.wariness() < 0.45) return 0.0;
        double timid = 1.0 - Temperament.ramp(s.boldness(), 20, 80);
        double fearFrac = Math.max(Temperament.ramp(s.fear(), 10, 45), Temperament.ramp(s.wariness(), 0.45, 0.85));
        return Math.clamp(COMFORT_MIN + 1.1 * fearFrac + 0.6 * timid, COMFORT_MIN, COMFORT_MAX);
    }

    /** Subtle opening face when starting to wait (empty string keeps resting neutral; never forces a line). */
    public static String openingFace(Subject s) {
        if (s.role() == Role.OWN_PET) {
            if (s.dread() >= OwnerFear.PLEAD_DREAD) return "teary_frown";
            if (s.dread() >= OwnerFear.SHRINK_DREAD) return "teary";
            return s.badged() || s.closeness() >= 10 ? "closed_smile" : "";
        }
        if (s.fear() >= 25 || s.wariness() >= 0.65) return "teary";
        if (s.fear() >= 10 || s.wariness() >= 0.40 || s.boldness() < 45) return "shy_peek";
        return s.closeness() >= 15 ? "closed_smile" : "";
    }

    /** Questioning beat once the initial wait passes: tilted head ({@link YukkuriAction#THINK}), '?' face and short existing line. */
    public static Beat questionBeat(Subject s) {
        String face;
        if (s.role() == Role.OWN_PET && s.dread() >= OwnerFear.PLEAD_DREAD) face = "teary_frown";
        else if (s.role() != Role.OWN_PET && (s.fear() >= 25 || s.wariness() >= 0.65)) face = "shy_peek";
        else if (s.selfControl() >= 60 && s.dread() < OwnerFear.SHRINK_DREAD && s.wariness() < 0.45) face = "thinking";
        else face = "confused_small";
        return new Beat(YukkuriAction.THINK, face, "heard");
    }

    /**
     * Hesitation beat played when the individual decides to wander off on its own, before it turns and walks away:
     * a shy fidget, a bored look-around or a sulk, each with the existing line that fits it.
     */
    public static Beat leaveBeat(Subject s) {
        if (s.dread() >= OwnerFear.SHRINK_DREAD || s.wariness() >= 0.45 || s.boldness() < 40) {
            return new Beat(YukkuriAction.SHY, "shy_peek", "wait_impatient");
        }
        if (s.boldness() >= 60 && s.selfControl() < 45) {
            return new Beat(YukkuriAction.LOOK_AROUND, "hmph", "wait_impatient");
        }
        return new Beat(YukkuriAction.SULK, "pursed", "sulk_huff");
    }

    /** How far (blocks) it walks away: a wary body keeps more room, a bold sulky one steps just clear. */
    public static int departureDistance(Subject s) {
        double wary = Math.clamp(s.wariness(), 0, 1);
        double bold = Temperament.ramp(s.boldness(), 20, 80);
        return Math.clamp((int) Math.round(3.0 + 2.5 * wary + 1.5 * (1.0 - bold)), 3, 6);
    }

    /**
     * The beat that closes a normal end, so the player sees the wait finish: a puzzled tilt when it was still deciding,
     * otherwise a small bow whose face is what it read into the player (close/badged, afraid, wary, plain).
     */
    public static Beat closingBeat(Subject s, Closing when) {
        if (when == Closing.QUESTIONED) return new Beat(YukkuriAction.THINK, "confused_small", "");
        return new Beat(YukkuriAction.BOW, openingFace(s), "");
    }
}
