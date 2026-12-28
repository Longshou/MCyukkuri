package io.github.longshou.mcyukkuri.settlement;

/**
 * The weighing of what to eat outdoors, on plain numbers (no Minecraft types): how much a find is worth against the way to it and
 * the bees over it, what a body makes of food that is somebody's, and how one caught at it answers. Every input is a number of the
 * body itself; nothing here is a type of character.
 */
public final class ForageChoice {
    private ForageChoice() {}

    /** What a body does about food that somebody owns. FREE: nobody's. LEAVE: it goes round. ASK: it asks the person there. */
    public enum Manner {
        FREE, LEAVE, ASK, SNEAK, CLAIM;
        public boolean takes() { return this == FREE || this == SNEAK || this == CLAIM; }
    }

    public enum Caught {
        RUN, APOLOGISE, TALK_BACK;
        /** It goes away from whoever caught it; one that talks back stands where it is. */
        public boolean flees() { return this != TALK_BACK; }
        /** What it took stays in its mouth; only the sorry one puts it down. */
        public boolean keepsFood() { return this != APOLOGISE; }
    }

    /** 0 when a meal is not yet wanted, 1 when empty. */
    public static double hunger(float nutrition) {
        return Math.clamp((75 - nutrition) / 75.0, 0, 1);
    }

    /** Conditions that make leaving for distant food costlier: night, fear (0..1), and young waiting at home. */
    public record Risk(boolean night, double fear, boolean youngAtHome) {
        public static final Risk NONE = new Risk(false, 0, false);

        double cost(double hunger) {
            double base = (night ? .30 : 0) + .50 * Math.clamp(fear, 0, 1) + (youngAtHome ? .25 : 0);
            return base * (1 - .55 * Math.clamp(hunger, 0, 1));
        }
    }

    /** A find's worth: liking against distance and risk. Distance keeps a cost even at hunger 0; hunger shifts weight toward nearness and lets need override part of the risk. */
    public static double worth(double liking, double distance, double reach, double hunger) {
        return worth(liking, distance, reach, hunger, Risk.NONE);
    }

    public static double worth(double liking, double distance, double reach, double hunger, Risk risk) {
        double h = Math.clamp(hunger, 0, 1);
        double dist = Math.clamp(distance / Math.max(1, reach), 0, 1);
        return liking * (1 - .7 * h) - dist * (.95 + .35 * h) - (risk == null ? 0 : risk.cost(h));
    }

    /** The one way a remembered place or a find at hand is measured by when the two are compared. */
    public static final double FAR = 64;

    /** The worth of a find {@code distance} off, on the one measure for near and remembered ones. */
    public static double worth(double liking, double distance, double hunger) {
        return worth(liking, distance, FAR, hunger, Risk.NONE);
    }

    public static double worth(double liking, double distance, double hunger, Risk risk) {
        return worth(liking, distance, FAR, hunger, risk);
    }

    /** Whether something known that far off is worth going to: a fed body only detours nearby; night, fear and young shorten the walk. */
    public static boolean goes(double liking, double distance, double hunger) {
        return goes(liking, distance, hunger, Risk.NONE);
    }

    public static boolean goes(double liking, double distance, double hunger, Risk risk) {
        return distance <= FAR && worth(liking, distance, hunger, risk) > 0;
    }

    /**
     * Whether hunger presses hard enough for the makeshift, grass and fern. The line lies between about .22 and .46: a choosy body
     * holds out longer, and each body's own is a little its own.
     */
    public static boolean makeshift(double hunger, double choosy, long individual) {
        return hunger >= .28 + .12 * Math.clamp(choosy, 0, 1) + .5 * shift(individual, -1);
    }

    /** What the bees of a full hive take off its worth: much for a timid body, less the hungrier it is. */
    public static double sting(double timid, double hunger) {
        return 1.3 * timid * (1 - .5 * hunger);
    }

    /** Whether the honey is worth the bees at all. */
    public static boolean dares(double timid, double hunger) {
        return 1 - sting(timid, hunger) > .25;
    }

    /** A liking shifted a little for this one body and this kind of food: -0.12..0.12, the same every time it is asked. */
    public static double shift(long individual, int kind) {
        long mixed = (individual ^ (kind * 0x9E3779B97F4A7C15L)) * 0xBF58476D1CE4E5B9L;
        mixed ^= mixed >>> 31;
        return (Math.floorMod(mixed, 2001L) - 1000) / 1000.0 * .12;
    }

    /**
     * Food that is somebody's. One cheeky or selfish and bold enough declares it its own. A decent one leaves it (asking when the
     * person is there) until hunger passes what its decency bears. Everyone else takes it only when it sees nobody.
     */
    public static Manner manner(double caring, double selfish, double cocky, double timid, double hunger, boolean personSeen) {
        double nerve = Math.max(cocky, selfish * (1 - timid)) + .2 * hunger;
        if (nerve >= .7) return Manner.CLAIM;
        double decency = caring - .35 * selfish;
        if (decency >= .35 && hunger < .5 + .45 * Math.min(1, decency)) return personSeen ? Manner.ASK : Manner.LEAVE;
        return personSeen ? Manner.LEAVE : Manner.SNEAK;
    }

    /** A decent body that took it all the same is ashamed of it. */
    public static boolean ashamed(double caring, double selfish, Manner manner) {
        return manner == Manner.SNEAK && caring - .35 * selfish >= .35;
    }

    /**
     * Seeing or hearing a person come while it has another's food: the cheeky talk back, unless that person has frightened them;
     * a caring one, or one this person has been good to, puts it down and says sorry; the rest run with it, the hungrier the surer.
     */
    public static Caught caught(double caring, double cocky, double timid, double fear, double trust, double hunger) {
        double defiance = cocky + .2 * hunger - fear;
        if (defiance >= .5) return Caught.TALK_BACK;
        double sorry = .7 * caring + .5 * trust - .4 * hunger;
        double flight = .5 * timid + .6 * fear + .3 * hunger;
        return sorry > flight ? Caught.APOLOGISE : Caught.RUN;
    }
}
