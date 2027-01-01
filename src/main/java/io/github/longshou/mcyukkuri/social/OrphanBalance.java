package io.github.longshou.mcyukkuri.social;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Pure weighing, quietness, timing, disappointment and pair-readiness rules for an orphan and those who may take it in
 * (user 2026-12-30, 2027-01-01). No fixed sequence, no mode, no lock, no age limit: every act competes by weight with
 * eating, drinking, sleep, fleeing, play and roaming. Zero Minecraft imports so every rule is unit-tested directly.
 */
public final class OrphanBalance {
    public enum AdultAnswer { GO_STRAIGHT, WEIGH, REFUSE_MILD, REFUSE_HARD }
    public enum SiblingReply { ACCEPT, HIDE, PUSH, WATCH }

    /** Inputs a grown one weighs when it sees or hears an orphan. */
    public record AdultInputs(
            Temperament temperament,
            float nutrition,
            int livingChildren,
            float unease,
            boolean weak,
            boolean predator,
            boolean foodNear,
            boolean seesOrHears
    ) {}

    /** Base pause between {@code lone_sob} rounds (ticks): 90s to 240s, growing longer over days as grief fades. */
    public static final int SOB_PAUSE_MIN = 1800, SOB_PAUSE_MAX = 4800, SOB_PAUSE_PER_DAY = 1200;
    /** Minimum silence across nearby ears before another soft sob may sound (30s). */
    public static final int SOB_QUIET_WINDOW = 600;
    /** How far back {@code trail_stop} steps from its {@code back} marker, as a share of the child's own height. */
    public static final double TRAIL_BACK_HEIGHTS = 0.16;
    /** Extra center-to-center distance beyond {@code ContactStand.feeding} for the two-body clips (blocks). */
    public static final double NUZZLE_STAND_EXTRA = 0.04, SNIFF_STAND_EXTRA = 0.07;
    /** Disappointment cooldown toward the specific adult who refused (60s..150s). */
    public static final int REFUSED_MIN = 1200, REFUSED_MAX = 3000;
    /** Maximum chooser weights (0..100) so orphan acts never override eating, drinking, sleep, fleeing or parental feeding. */
    public static final double MAX_LONE_SOB_WEIGHT = 30.0;
    public static final double MAX_ORPHAN_ACT_WEIGHT = 52.0;
    public static final double MAX_ADULT_OFFER_WEIGHT = 62.0;
    /** Nutrition below which a parent with own children hard-refuses an outsider. */
    public static final float HARD_REFUSE_NUTRITION = 40f;
    /** High unease above which a stressed adult hard-refuses (non-predator). */
    public static final float HARD_REFUSE_UNEASE = 70f;
    /** Nutrition below which a house child pushes the newcomer aside. */
    public static final float SIBLING_HUNGRY = 35f;

    private OrphanBalance() {}

    /**
     * How a grown one answers noticing an orphan.
     * Predators never puff (E10: hard refusal drops to mild refusal for predators).
     */
    public static AdultAnswer weighAdult(AdultInputs in) {
        if (!in.seesOrHears() || in.weak()) return AdultAnswer.REFUSE_MILD;
        var t = in.temperament();
        double give = t.willingToGive();
        boolean hardEdge = t.selfish() >= Temperament.TOP16
                || (in.livingChildren() > 0 && in.nutrition() < HARD_REFUSE_NUTRITION)
                || in.unease() >= HARD_REFUSE_UNEASE;
        if (hardEdge) return in.predator() ? AdultAnswer.REFUSE_MILD : AdultAnswer.REFUSE_HARD;
        if (give < 0.25) return AdultAnswer.REFUSE_MILD;
        boolean tornContext = in.livingChildren() > 0 || in.nutrition() < 65f || !in.foodNear();
        if (give < 0.72 && tornContext) return AdultAnswer.WEIGH;
        return AdultAnswer.GO_STRAIGHT;
    }

    /**
     * Final answer once {@code torn_look} finishes: resolves decisively from kindness, hunger, children, food and mood
     * so the adult never loops undecided.
     */
    public static AdultAnswer weighAfterLook(AdultInputs in, double roll) {
        var t = in.temperament();
        double score = 0.55 * t.willingToGive()
                + 0.22 * clamp01((in.nutrition() - 25.0) / 60.0)
                + (in.foodNear() ? 0.14 : -0.10)
                - 0.14 * Math.min(3, Math.max(0, in.livingChildren()))
                - 0.20 * clamp01(in.unease() / 100.0)
                + 0.18 * (Math.clamp(roll, 0.0, 1.0) - 0.5);
        if (score >= 0.42) return AdultAnswer.GO_STRAIGHT;
        if (!in.predator() && (t.selfish() >= Temperament.TOP35 || (in.livingChildren() > 0 && in.nutrition() < HARD_REFUSE_NUTRITION))) {
            return AdultAnswer.REFUSE_HARD;
        }
        return AdultAnswer.REFUSE_MILD;
    }

    /** Whether a grown one's living children lie to her left (so {@code torn_look_left} matches where they stand). */
    public static boolean childrenOnLeft(double parentYawDeg, double childDx, double childDz) {
        double rad = Math.toRadians(parentYawDeg);
        // Forward vector in Minecraft is (-sin(yaw), cos(yaw)); left in right-handed +Y-up is (cos(yaw), sin(yaw)).
        double leftX = Math.cos(rad), leftZ = Math.sin(rad);
        return childDx * leftX + childDz * leftZ > 0.0;
    }

    /** Competing chooser weight for a grown one noticing and weighing an orphan (strictly below parental feeding 68). */
    public static double adultOfferWeight(Temperament t, float nutrition, int livingChildren, float unease, double distance) {
        double give = t.willingToGive();
        double fed = clamp01((nutrition - 25.0) / 60.0);
        double calm = 1.0 - clamp01(unease / 100.0);
        double near = 1.0 - clamp01(distance / 16.0);
        double kidsDrag = 0.08 * Math.min(3, Math.max(0, livingChildren));
        double raw = 34.0 + 18.0 * give + 6.0 * fed + 4.0 * calm + 3.0 * near - 10.0 * kidsDrag;
        return Math.clamp(raw, 0.0, MAX_ADULT_OFFER_WEIGHT);
    }

    /** Competing chooser weight for an orphan seeking a grown one (from loneliness, hunger, fear and hope). */
    public static double orphanSeekWeight(float aloneness, float nutrition, float fear, float hope, boolean refusedLately) {
        double lonely = clamp01(aloneness);
        double hungry = clamp01((70.0 - nutrition) / 50.0);
        double scared = clamp01(fear);
        double hopeful = clamp01(hope);
        double raw = 20.0 + 16.0 * lonely + 10.0 * hungry + 8.0 * hopeful - 14.0 * scared - (refusedLately ? 10.0 : 0.0);
        return Math.clamp(raw, 0.0, MAX_ORPHAN_ACT_WEIGHT);
    }

    /** Competing chooser weight for {@code lone_sob} when alone: beats idle wander when grieving/lonely, yields to everything else. */
    public static double loneSobWeight(float aloneness, double griefStrength, float nutrition) {
        double hungry = clamp01((45.0 - nutrition) / 30.0);
        double raw = 18.0 + 10.0 * Math.max(clamp01(aloneness), clamp01(griefStrength)) - 12.0 * hungry;
        return Math.clamp(raw, 0.0, MAX_LONE_SOB_WEIGHT);
    }

    /** Pause between {@code lone_sob} rounds: long by rule, lengthening as days pass and grief fades (no switch). */
    public static int loneSobPauseTicks(long ticksSinceLoss, double griefStrength, double attached) {
        double days = Math.max(0.0, ticksSinceLoss) / 24_000.0;
        double fade = 1.0 - clamp01(griefStrength);
        double base = SOB_PAUSE_MIN + (SOB_PAUSE_MAX - SOB_PAUSE_MIN) * (0.55 * fade + 0.45 * (1.0 - clamp01(attached)));
        return (int) Math.round(base + SOB_PAUSE_PER_DAY * Math.min(5.0, days));
    }

    /**
     * Quiet sob gate: during {@code lone_sob}, at most every second round emits a soft sob, and never when any sob was
     * heard within {@link #SOB_QUIET_WINDOW}.
     */
    public static boolean allowSoftSob(int roundIndex, boolean forcedRefusal, long lastHeardSobTick, long now, long quietWindow) {
        if (!forcedRefusal && Math.floorMod(roundIndex, 2) != 0) return false;
        if (lastHeardSobTick >= 0 && now - lastHeardSobTick < Math.max(0L, quietWindow)) return false;
        return true;
    }

    /** Whether a following orphan stops and plays {@code trail_stop} when turned to: more timid -> more often; bold comes on. */
    public static boolean shouldTrailStop(Temperament t, double roll) {
        double timid = t.timid();
        if (timid <= Temperament.LOW16) return false;
        double chance = 0.25 + 0.65 * clamp01((timid - Temperament.LOW16) / (1.0 - Temperament.LOW16));
        return Math.clamp(roll, 0.0, 1.0) < chance;
    }

    /** First nuzzle readiness after food or lick: attached soon (1st), timid after a second kindness. */
    public static boolean nuzzleReady(int kindnessCount, Temperament t) {
        if (kindnessCount <= 0) return false;
        if (t.timid() >= Temperament.TOP35 && t.attached() < Temperament.TOP16) return kindnessCount >= 2;
        return true;
    }

    /** How a child of the house responds after {@code sniff_over} ends. */
    public static SiblingReply weighSibling(Temperament t, float nutrition) {
        if (t.selfish() >= Temperament.TOP16 || nutrition < SIBLING_HUNGRY) return SiblingReply.PUSH;
        if (t.timid() >= Temperament.TOP16) return SiblingReply.HIDE;
        if (t.caring() >= Temperament.TOP35) return SiblingReply.ACCEPT;
        return SiblingReply.WATCH;
    }

    /** How long an orphan stays disappointed toward the specific adult who refused it (ticks). */
    public static int disappointmentTicks(Temperament t) {
        double sensitivity = 0.55 * t.timid() + 0.45 * t.attached();
        return (int) Math.round(REFUSED_MIN + (REFUSED_MAX - REFUSED_MIN) * clamp01(sensitivity));
    }

    /** Small backward step distance for {@code trail_stop} from its {@code back} marker. */
    public static double trailBackDistance(double height) {
        return Math.max(0.0, height) * TRAIL_BACK_HEIGHTS;
    }

    /**
     * Quiet-by-rule ledger: allows at most one sob or spoken line per side and stage (and optional peer).
     * Pure helper so unit tests verify silence directly.
     */
    public static final class StageSpeech {
        private final Map<String, Long> spoken = new HashMap<>();

        public boolean claim(String stage, UUID peer, long now, long minGap) {
            String key = peer == null ? stage : stage + ":" + peer;
            Long prev = spoken.get(key);
            if (prev != null && (minGap < 0 || now - prev < minGap)) return false;
            spoken.put(key, now);
            return true;
        }

        public void clearStage(String stage, UUID peer) {
            String key = peer == null ? stage : stage + ":" + peer;
            spoken.remove(key);
        }

        public void reset() { spoken.clear(); }
    }

    private static double clamp01(double v) { return Math.clamp(v, 0.0, 1.0); }
}
