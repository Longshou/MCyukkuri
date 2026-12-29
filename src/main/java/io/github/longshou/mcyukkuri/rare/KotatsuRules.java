package io.github.longshou.mcyukkuri.rare;

/**
 * The weighing of a kotatsu Marisa's table and of those who want its stew, pure arithmetic over the body's own numbers.
 * Temper axes are 0..1 ({@code Temperament}), nutrition 0..100.
 */
public final class KotatsuRules {
    /** Seconds of well-fed cooking for one stew, and the nutrition it takes out of her: more than the stew gives back. */
    public static final int GROW_SECONDS = 60;
    public static final float STEW_COST = 32;
    /** Nutrition a second the heater burns per unit of felt temperature it has to make up. */
    public static final float BURN_PER_DEFICIT = .06f;
    /** A body whose table is broken feels this much colder and chills this many times faster. */
    public static final double BROKEN_CHILL = .35, BROKEN_EXPOSURE = 2;

    /** Heat a kotatsu at full output radiates to a body huddled against her: properly warm within three blocks, gone by four. */
    public static final double NEIGHBOUR_HEAT = 2.4;

    /** The ways the one stew leaves the table. Yukkuri eating leaves no bowl; scooping brings a bowl for one, and empty-hand taking lifts the table's own bowl. */
    public enum Way {
        EATEN, SHARED, SNATCHED, SPILT, SCOOPED, HAND;
        /** Bowls the player brings in (only scooping brings one). */
        public int bowlsIn() { return this == SCOOPED ? 1 : 0; }
        /** Bowls the stew gives back when eaten: the player's bowl for scooping, or the table's own bowl for empty-hand taking. */
        public int bowlsOut() { return this == SCOOPED || this == HAND ? 1 : 0; }
    }

    /** Outcome of a player right-click on a kotatsu pot or body for its stew. */
    public enum TakeAction { TAKE_HAND, TAKE_BOWL, NOT_READY, REFUSE, SKIP }
    public record TakeDecision(TakeAction action, String refusal) {}

    /**
     * One shared rule path for taking stew empty-handed (aimed at the pot) or with a bowl (pot or body).
     * {@code blockedPose}: pinned, on a table, or carried (empty hand stays as today).
     */
    public static TakeDecision decideTake(boolean withBowl, boolean emptyMainBothFree, boolean aimedAtPot, boolean blockedPose,
                                          int potStage, boolean ripe, boolean shopStock, boolean otherPet, boolean gentleOk) {
        if (!withBowl && !(emptyMainBothFree && aimedAtPot)) return new TakeDecision(TakeAction.SKIP, null);
        if (!withBowl && blockedPose) return new TakeDecision(TakeAction.SKIP, null);
        if (!ripe) {
            return !withBowl && potStage != POT_NONE
                    ? new TakeDecision(TakeAction.NOT_READY, null)
                    : new TakeDecision(TakeAction.SKIP, null);
        }
        String refused = shopStock ? "shop" : otherPet ? "owner" : !gentleOk ? "fear" : null;
        if (refused != null) return new TakeDecision(TakeAction.REFUSE, refused);
        return new TakeDecision(withBowl ? TakeAction.TAKE_BOWL : TakeAction.TAKE_HAND, null);
    }

    /** How she answers a stew take: glad (true), grumbling (false), or silent while asleep or mind-broken (null). */
    public static Boolean reaction(boolean sleeping, boolean mindBroken, double caring) {
        return sleeping || mindBroken ? null : caring >= .5;
    }

    private KotatsuRules() {}

    /** Hungry, the heater goes out: a patient body keeps burning lower. It catches again only some way above that. */
    public static boolean fuelled(boolean was, float nutrition, double patient) {
        double out = goesOut(patient);
        return was ? nutrition > out : nutrition > out + 8;
    }
    private static double goesOut(double patient) { return 32 - 14 * patient; }

    /** Whether the heater is seen burning high rather than low: at least about half of all it can give, and not on its last food. The
     *  way back lies apart from the way there, so it does not flutter between the two. {@code share} is output over the full output. */
    public static boolean high(boolean was, double share, float nutrition, double patient) {
        return share >= (was ? .4 : .55) && nutrition >= goesOut(patient) + (was ? 6 : 12);
    }

    /** What is seen of the pot: it grows out of the table in two steps, is full, goes down in three as its stew is eaten, and sinks back. */
    public static final int POT_NONE = 0, POT_FULL = 3, POT_EMPTY = 6;
    /** Ticks the empty pot stays. */
    public static final int POT_STAYS = 30;
    public static int growing(int cooked) { return cooked <= 0 ? POT_NONE : cooked * 2 < GROW_SECONDS ? 1 : 2; }
    /** {@code chewed} ticks into the meal of whoever eats it, which is swallowed after {@code whole}. */
    public static int eaten(int chewed, int whole) { return POT_FULL + 1 + Math.min(2, Math.max(0, chewed) * 3 / Math.max(1, whole)); }

    /**
     * The warmth the heater gives in one second, the one number both what it burns and what it radiates come from: none while it
     * is out or nothing is missing after the nest, fire and swaddle, more in greater cold up to all it has, less from a small body.
     */
    public static double output(boolean fuelled, double deficit, float demand) {
        return fuelled && deficit > 0 ? Math.min(RareForms.KOTATSU_WARMTH, deficit) * demand : 0;
    }

    /** Nutrition that second of heat costs. */
    public static float burn(double output) { return (float) (BURN_PER_DEFICIT * output); }

    /** Strength of the heat a neighbour gets from it. */
    public static double radiated(double output) { return NEIGHBOUR_HEAT * output / RareForms.KOTATSU_WARMTH; }

    /** The extra cold of a body whose table is broken: a nest, swaddle, fire or company takes it off as far as they warm. */
    public static double chill(double bare, double warmed) { return Math.max(0, bare - warmed); }

    /** A stew starts on a well-fed table (a stingy body wants to be fuller first) and goes on while the body is still fed. */
    public static boolean cooks(boolean begun, float nutrition, double selfish) {
        return nutrition >= (begun ? 45 : 72 + 10 * selfish);
    }

    /** She eats her own stew once hungry enough; a patient one saves it longer. */
    public static boolean eatsOwn(float nutrition, double patient) {
        return nutrition < 55 - 20 * patient;
    }

    /** How hungry a body has to be before another's stew draws it; a selfish one is drawn sooner. */
    public static boolean wants(float nutrition, double selfish) {
        return nutrition < 60 + 20 * selfish;
    }

    /** It takes the stew without asking: selfishness, pushed by hunger, outweighs timidity. A fierce body does so fed. */
    public static boolean snatches(float nutrition, double selfish, double timid) {
        return selfish + Math.max(0, 40 - nutrition) / 80.0 - .5 * timid > .6;
    }

    /** Asked for it: a caring one gives, more readily to family and to a visibly hungry asker, less when hungry herself. */
    public static boolean gives(double caring, boolean family, float own, boolean askerLooksHungry) {
        return caring + (family ? .45 : 0) + (askerLooksHungry ? .15 : 0) + (own - 60) / 100.0 >= .65;
    }
}
