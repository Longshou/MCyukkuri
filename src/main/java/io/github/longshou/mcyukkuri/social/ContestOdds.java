package io.github.longshou.mcyukkuri.social;

import java.util.UUID;

/**
 * The one strength-and-will formula behind every contest between two bodies (a bed lip, a sumo bout, a doll round's defence).
 * Pure numbers, no entity types. A contestant's score is its will plus a bounded edge for being the bigger body; the gap between the
 * two scores picks who is ahead, a logistic draw picks the winner of an even bout, and the pair's heat (how much the prize matters
 * times how hot the two tempers are, less the bond between them) picks which of the five ways the pair settles it.
 */
public final class ContestOdds {
    private ContestOdds() {}

    /** How far a gap of scores must reach before a draw would only be noise: the stronger simply wins. */
    static final double LOPSIDED_GAP = 60;
    /** Logistic spread of the draw: a gap of this size is a three-in-four win. */
    static final double SPREAD = 20;
    /** Points a body twice as mighty as the other gains over it. */
    static final double MIGHT_WEIGHT = 35;
    /** Will a thief gains from each crewmate it sees backing it, capped: small per mate, never a second body's worth of boldness. */
    public static final double CREW_WILL = 8;
    public static final int CREW_CAP = 3;

    /** One contestant: {@code need} (0..100) is how badly it wants the prize; {@code fear} is its fear of the other;
     *  {@code crew} is how many of its own it sees backing it now. */
    public record Side(double might, int boldness, int friendliness, int fear, int need, int crew) {
        public Side(double might, int boldness, int friendliness, int fear, int need) {
            this(might, boldness, friendliness, fear, need, 0);
        }
    }

    /** Body strength: width, species might, health and what energy is left (a floor keeps a tired body a contestant). */
    public static double might(double width, double speciesMight, double healthRatio, double energy) {
        return width * speciesMight * healthRatio * Math.max(.15, energy / 100.0);
    }

    /** The edge of the bigger body, in score points, bounded to plus or minus {@link #MIGHT_WEIGHT}. */
    public static double mightEdge(double own, double other) {
        return MIGHT_WEIGHT * Math.clamp(own / Math.max(.01, other) - 1, -1, 1);
    }

    /** Will: boldness and need push forward; friendliness and fear of the other hold back; visible crew backing adds a small capped sum. */
    public static double will(Side side) {
        return side.boldness + side.need * .5 - side.friendliness * .3 - side.fear * .5 + crewBacking(side.crew);
    }

    /** The will a visible crew adds: {@link #CREW_WILL} per mate, at most {@link #CREW_CAP} mates. */
    public static double crewBacking(int crew) {
        return CREW_WILL * Math.clamp(crew, 0, CREW_CAP);
    }

    public static double score(Side own, Side other) {
        return will(own) + mightEdge(own.might, other.might);
    }

    /** The {@link #combatScore} from which a body stands up to another. */
    static final double STAND = 50;

    /** Going on against one that struck it: courage and need, less the fear every blow of the other adds to, and what strength (size, health,
     *  energy) is left against the other's. */
    static double combatScore(int boldness, double need, int fear, double ownPower, double otherPower) {
        return boldness + need * .5 - fear * .5 + mightEdge(ownPower, otherPower);
    }

    /** Nobody, however bold or hungry, goes on at its last strength ({@link PeerDefense#FLEE_HEALTH}). */
    static boolean standsUp(double healthRatio, double combatScore) {
        return healthRatio > PeerDefense.FLEE_HEALTH && combatScore >= STAND;
    }

    /** Positive when {@code a} is ahead of {@code b}; antisymmetric in its arguments up to the might edge's clamp. */
    public static double gap(Side a, Side b) {
        return score(a, b) - score(b, a);
    }

    /** Chance that the side ahead by {@code gap} wins the draw. */
    public static double winChance(double gap) {
        return 1 / (1 + Math.exp(-gap / SPREAD));
    }

    /** Whether the first side of a gap wins: certain when the gap is lopsided, otherwise the draw {@code roll} (0..1) under its chance. */
    public static boolean firstWins(double gap, double roll) {
        if (Math.abs(gap) >= LOPSIDED_GAP) return gap > 0;
        return roll < winChance(gap);
    }

    /** The five ways two bodies settle one prize, from a gentle bow to a real fight. */
    public enum Level { POLITE_YIELD, COMPLAIN_YIELD, SUMO_DECIDE, PUFF_DECIDE, ATTACK_DECIDE }

    /** Heat boundaries where the way of settling changes; kept as bands, not exact cuts, by the hash jitter. */
    static final double WARM = 25, PUFF_HEAT = 64, ATTACK_HEAT = 82;
    /** The extra pull of the only food in sight to a hungry, unowned body: scarcity alone turns a bout fierce (E11). */
    static final int SCARCE_FOOD = 40;
    /** A body's readiness for a real fight: its health body stays above the give-up line and it has breath left. */
    static final double FIGHT_HEALTH = .45, FIGHT_ENERGY = 20;
    /** A heat this high makes even a clearly weaker side less willing to give way at once. */
    static final double YIELD_BASE = 45, YIELD_PER_HEAT = .25;

    /** One body's readiness to fight: hot temper and a sound body. */
    public static double temper(int boldness, int friendliness, int selfControl) {
        return .40 * boldness + .35 * (100 - friendliness) + .25 * (100 - selfControl);
    }

    /** How much the pair's bond cools the bout: average closeness/2, plus a brake for one owner's pets and for kin. */
    public static double bondBrake(double affinityAToB, double affinityBToA, boolean sameOwner, boolean kin) {
        return Math.clamp((affinityAToB + affinityBToA) / 4, -15, 25) + (sameOwner ? 25 : 0) + (kin ? 20 : 0);
    }

    /** The prize's pull on the pair: both bodies' importance, the needier one weighing more. */
    public static int pairImportance(int first, int second) {
        return (int) Math.round(.60 * Math.max(first, second) + .40 * Math.min(first, second));
    }

    /**
     * A food portion's pull on one body: hunger, the food's taste points and whether it is the only food in sight, plus the
     * scarcity of the only portion to a hungry body with no owner (E11: a wild resource bout is fiercer than a friendly game).
     */
    public static int foodImportance(int need, int tastePoints, boolean only, boolean scarce) {
        double pull = 22 + 58 * Temperament.ramp(need, 25, 85);
        return (int) Math.round(Math.clamp(pull + tastePoints + (only ? 3 : 0) + (scarce ? SCARCE_FOOD : 0), 0, 100));
    }

    /** Scene heat: prize pull and both tempers less the bond brake, plus the pair's own small hash jitter. */
    public static double heat(int pairImportance, double avgTemper, double bondBrake, int jitter) {
        return Math.clamp(.45 * pairImportance + .45 * avgTemper - bondBrake + jitter, 0, 100);
    }

    /** The gap at which the weaker side no longer contests: a hotter, weightier prize makes it hold on longer. */
    public static double yieldGap(double heat) {
        return YIELD_BASE + YIELD_PER_HEAT * heat;
    }

    /** A stable per-pair jitter in -5..5, so the same two bodies read the same scene the same way each time. */
    public static int jitter(UUID a, UUID b) {
        long hash = a.getMostSignificantBits() ^ a.getLeastSignificantBits()
                ^ b.getMostSignificantBits() ^ b.getLeastSignificantBits();
        return (int) Math.floorMod(hash, 11) - 5;
    }

    /** Whether neither side holds a decisive edge: the pair must settle it by some exchange rather than a yield. */
    public static boolean even(double gap, double heat) {
        return heat >= WARM && Math.abs(gap) < yieldGap(heat);
    }

    /**
     * The way the pair settles the prize. An edge wide enough (or a scene too cool to care) is given way at once; a yielding body
     * that is gentle or close bows, one that still minds complains. An even pair sums when warm, puffs when hot, and only two fit,
     * hot, unfriendly bodies with no bond actually charge each other; a pair that may not push or is too weak to fight stops at puffs.
     */
    public static Level level(double gap, double heat, boolean mayPush, boolean fitToFight, boolean yielderGentle) {
        if (!even(gap, heat)) return yielderGentle ? Level.POLITE_YIELD : Level.COMPLAIN_YIELD;
        if (!mayPush) return heat >= PUFF_HEAT ? Level.PUFF_DECIDE : Level.COMPLAIN_YIELD;
        if (heat < PUFF_HEAT) return Level.SUMO_DECIDE;
        if (heat < ATTACK_HEAT || !fitToFight) return Level.PUFF_DECIDE;
        return Level.ATTACK_DECIDE;
    }

    // ==== the puff bout: the bigger puff wins ====
    /** The four visible puff sizes, smallest first (the four rows of {@code anger.contest_puff_size}). */
    public static final int PUFF_SIZES = 4;
    /** The might of a sound, strong adult (a healthy Marisa) that fills the body scale, and the will range of the effort scale (a hesitant body to a bold, needy one). */
    static final double FULL_MIGHT = .85, WILL_HESITANT = 20, WILL_FULL = 110;

    /**
     * The biggest puff (1..{@link #PUFF_SIZES}) this body can blow: its real body (width, species might, health, energy) sets how far it
     * could swell, and its will (boldness and need less friendliness and fear of the rival) how much of that it gives, half to all.
     */
    public static int puffCap(double might, double will) {
        double body = Math.clamp(might / FULL_MIGHT, 0, 1);
        double effort = .5 + .5 * Temperament.ramp(will, WILL_HESITANT, WILL_FULL);
        return 1 + (int) Math.round((PUFF_SIZES - 1) * body * effort);
    }

    /** The two caps once the one already ahead is made visibly bigger: a tie in sizes is settled by the draw, never shown as a draw. */
    public static int[] puffCaps(int winner, int loser) {
        if (winner > loser) return new int[]{winner, loser};
        return loser < PUFF_SIZES ? new int[]{loser + 1, loser} : new int[]{PUFF_SIZES, PUFF_SIZES - 1};
    }

    /** How long (ticks) the one out-puffed keeps its puff up against the bigger one before its nerve gives: a hesitant body a second,
     *  a bold, needy one two seconds. */
    public static final int NERVE_MIN = 20, NERVE_MAX = 40;

    public static int nerve(double will) {
        return NERVE_MIN + (int) Math.round((NERVE_MAX - NERVE_MIN) * Temperament.ramp(will, WILL_HESITANT, WILL_FULL));
    }

    /** How far (blocks) the faltering body edges back from the bigger puff: a timid body, or one that fears the rival, gives more ground. */
    public static double falterStep(int boldness, int fearOfRival) {
        double shrink = Math.max(1 - Math.clamp(boldness, 0, 100) / 100.0, Temperament.ramp(fearOfRival, 0, 60));
        return .12 + .18 * shrink;
    }

    /**
     * The widest a body's footprint grows at puff size {@code size} (1..{@link #PUFF_SIZES}): the puff clip's peak scale ({@link #PUFF_PEAK}
     * wider) at each row's intensity ({@code anger_contest_puff_1..4}), the same factor the model shows (1.18 to 1.50).
     */
    public static double puffScale(int size) {
        return 1 + PUFF_PEAK * PUFF_INTENSITY[size - 1];
    }

    /** How much wider the puff clip swells a body (contact-safe recipe, {@code puff.peak}). */
    static final double PUFF_PEAK = .28;
    private static final double[] PUFF_INTENSITY = {.65, 1.0, 1.35, 1.8};

    /** The centre distance at which two bodies, each swollen to its own biggest puff, still stand clear of each other by {@link #PUFF_ROOM}. */
    public static double puffStand(double widthA, int capA, double widthB, int capB) {
        return (widthA * puffScale(capA) + widthB * puffScale(capB)) * .5 + PUFF_ROOM;
    }

    /** The clear air kept between two swollen bodies (hair, ribbons and the brim stand a little beyond the body). */
    static final double PUFF_ROOM = .15;

    /** Whether a body is sound enough to trade real blows without nearing the give-up line. */
    public static boolean fitToFight(double health, double maxHealth, double energy) {
        return health > Math.max(3.0, maxHealth * FIGHT_HEALTH) && energy >= FIGHT_ENERGY;
    }

    /** Whether a body goes into the face-off with a glare rather than a flinch. */
    public static boolean defiant(int boldness) {
        return boldness >= 50;
    }

    /** What a body thrown off its balance by a shove can look like: puzzled how that happened, startled, at its wits' end, gritting its teeth. */
    static final String[] SUMO_PUSHED_FACES = { "confused", "surprise", "blank_confused", "impact" };
    /** Active shove faces during {@code sumo_shove}: confrontational or startled, never tearful or ashamed. */
    static final String[] SUMO_SHOVE_FACES = { "angry", "surprise", "pursed", "down_angry" };
    /** The standoff faces: a focused look for a friendly sumo, a glare for a fierce resource bout. Smug is earned by the win alone. */
    static final String[] STANDOFF_FACES = { "pursed", "angry", "angry_stare", "down_angry" };

    /**
     * The face a contestant wears into the bout. A friendly sumo is a focused, grave effort; a fierce resource or keepsake bout
     * is a glare, harsher on a bold, poorly controlled body. Never {@code smug}: that is only the winner's.
     */
    public static String standoffFace(Level level, int boldness, int selfControl) {
        if (level == Level.SUMO_DECIDE) return STANDOFF_FACES[0];
        // A timid puffer faces off with tense resolve, never a lowered, sulky brow before its first puff; a timid attacker keeps the lowered glare.
        if (!defiant(boldness)) return level == Level.PUFF_DECIDE ? STANDOFF_FACES[0] : STANDOFF_FACES[3];
        return selfControl < 50 ? STANDOFF_FACES[2] : STANDOFF_FACES[1];
    }

    /**
     * Picks one of the four pushed-back faces for a sumo shove, weighted by boldness and self-control while keeping
     * every face reachable and excluding {@code previousFace} so consecutive shoves vary cleanly.
     */
    public static String sumoPushedFace(int boldness, int selfControl, String previousFace, double roll) {
        double b = Math.clamp(boldness, 0, 100) / 100.0;
        double c = Math.clamp(selfControl, 0, 100) / 100.0;
        double[] weights = {
            0.25 + 0.55 * (1.0 - b) + 0.25 * c,
            0.35 + 0.30 * (1.0 - b) + 0.15 * (1.0 - c),
            0.25 + 0.45 * (1.0 - c) + 0.20 * (1.0 - b),
            0.25 + 0.65 * b + 0.25 * (1.0 - c)
        };
        return pickFace(SUMO_PUSHED_FACES, weights, previousFace, roll);
    }

    /** Picks one of the four active shove faces during {@code sumo_shove} (no tearful or ashamed faces mid-bout). */
    public static String sumoShoveFace(int boldness, int selfControl, String previousFace, double roll) {
        double b = Math.clamp(boldness, 0, 100) / 100.0;
        double c = Math.clamp(selfControl, 0, 100) / 100.0;
        double[] weights = {
            0.25 + 0.65 * b + 0.25 * (1.0 - c),
            0.35 + 0.30 * (1.0 - b) + 0.15 * (1.0 - c),
            0.25 + 0.45 * c + 0.20 * (1.0 - b),
            0.25 + 0.40 * (1.0 - b) + 0.25 * c
        };
        return pickFace(SUMO_SHOVE_FACES, weights, previousFace, roll);
    }

    private static String pickFace(String[] pool, double[] weights, String previousFace, double roll) {
        double total = 0;
        for (int i = 0; i < pool.length; i++) {
            if (pool[i].equals(previousFace)) weights[i] = 0;
            total += weights[i];
        }
        double target = Math.clamp(roll, 0.0, 0.999999999) * total;
        double acc = 0;
        for (int i = 0; i < pool.length; i++) {
            if (weights[i] <= 0) continue;
            acc += weights[i];
            if (target < acc) return pool[i];
        }
        return pool[0].equals(previousFace) ? pool[1] : pool[0];
    }

    /**
     * The contest loser's parting face from its own personality: a defiant body sulks (glowering only when it is neither friendly nor
     * master of itself) or turns up its nose, a timid one is ashamed or downcast. No tears over a prize (E1), and never
     * {@code puff_open}, so a loser walking away never puffs its cheeks while backing off.
     */
    public static String contestLoserFace(int boldness, int selfControl, int friendliness) {
        if (!defiant(boldness)) return friendliness >= 50 ? "ashamed" : "disappointed";
        return selfControl >= 50 ? "hmph" : friendliness < 45 ? "down_angry" : "annoyed";
    }

    /** The winner's face: a bold body that cares little for others gloats over the loser, everyone else is simply proud. */
    public static String contestWinnerFace(int boldness, int friendliness) {
        return defiant(boldness) && friendliness < 45 ? "gloating" : "smug";
    }

    /** The loser of a sumo played for fun: a good loser beams at the winner, a proud one will not look, a timid one is embarrassed or downcast. */
    public static String sumoLoserFace(int boldness, int selfControl, int friendliness) {
        if (friendliness >= 50 && (defiant(boldness) || selfControl >= 50)) return "good_loser";
        return defiant(boldness) ? "hmph" : friendliness >= 50 ? "ashamed" : "disappointed";
    }

    /** Only entry requires steady footing. Each shove costs energy, and a running bout has its own fatigue limit. */
    public static boolean sumoEligible(boolean adult, boolean faltering, boolean tendingUnweaned, boolean pregnant, boolean recovering, boolean inBout) {
        return adult && (inBout || !faltering) && !tendingUnweaned && !pregnant && !recovering;
    }

    /** Fear threshold at which a peer declines a friendly sumo challenge and leaves. */
    public static final int SUMO_FEAR_DECLINE = 20;
    /** Maximum width ratio for friendly sumo peers (matches the bully-size asymmetry boundary). */
    public static final double SUMO_SIZE_RATIO = 1.3;
    /** Nutrition line matching {@code LifeMeal.FULL} where hunger begins pulling sumo down. */
    public static final double SUMO_FULL_NUTRITION = 75.0;

    /** Friendly sumo entry/continuation: half-grown or adult (never BABY), and parents may play when unweaned young are safe. */
    public static boolean playSumoEligible(boolean canPlayAge, boolean faltering, boolean unsafeUnweaned, boolean pregnant, boolean recovering, boolean inBout) {
        return canPlayAge && (inBout || !faltering) && !unsafeUnweaned && !pregnant && !recovering;
    }

    /** True when the peer fears this body enough to decline a friendly sumo challenge and leave. */
    public static boolean afraidToSumo(int fear) {
        return fear >= SUMO_FEAR_DECLINE;
    }

    /** Friendly sumo pairs only bodies in the same age band (both juvenile or both adult) and of comparable width. */
    public static boolean sumoPeersMatch(boolean adultA, boolean adultB, double widthA, double widthB) {
        return adultA == adultB && widthA > 0 && widthB > 0
                && Math.max(widthA, widthB) <= Math.min(widthA, widthB) * SUMO_SIZE_RATIO;
    }

    /** No friendly bout between a bully/victim or recently quarrelling pair, nor toward one this body fears. */
    public static boolean sumoAllowedPair(boolean bullyOrQuarrel, int fearOfOther) {
        return !bullyOrQuarrel && !afraidToSumo(fearOfOther);
    }

    /**
     * Desire strength for friendly sumo inside the original ~54-55 ceiling (Marisa's 2.0 liking counts un-clamped).
     * Hunger below full, rest time, rain, thunder, cold, dirt, hostility, fear and worry pull it down so ordinary
     * meals, beds and rain cover win; worry fades it out between 35 and 55 shifted by boldness and self-control.
     */
    public static double sumoWant(float sumo, double boredom, float energy, float nutrition,
                                  int boldness, int selfControl, float unease, float hygiene, int dirt,
                                  int affinity, int fearOfPeer,
                                  boolean restTime, boolean rain, boolean thunder, boolean cold) {
        double ease = LeisureMath.leisureEaseFactor(unease, boldness, selfControl);
        if (ease <= 0) return 0;
        double liking = 7.5 * Math.clamp(sumo, 0f, 2.5f);
        double mood = 10 * Math.clamp(boredom / 100.0, 0, 1)
                + 5 * Math.clamp((energy - 35) / 65.0, 0, 1)
                + 5 * Math.clamp(boldness / 100.0, 0, 1);
        double bond = affinity < 0
                ? -18 * Math.clamp(-affinity / 30.0, 0, 1)
                : 6 * Math.clamp(affinity / 30.0, 0, 1);
        double hunger = 28 * Math.clamp((SUMO_FULL_NUTRITION - nutrition) / 30.0, 0, 1);
        double dread = 1.4 * Math.clamp(fearOfPeer, 0, 100);
        double grime = 6 * Math.clamp(dirt / 3.0, 0, 1) + 4 * Math.clamp((60 - hygiene) / 60.0, 0, 1);
        double env = (restTime ? 20 : 0) + (rain ? 32 : 0) + (thunder ? 18 : 0) + (cold ? 18 : 0);
        double raw = 13 + liking + mood + bond - hunger - dread - LeisureMath.worryPenalty(unease) - grime - env;
        return Math.max(0, raw * ease);
    }
}
