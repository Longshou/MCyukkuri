package io.github.longshou.mcyukkuri.family;

/**
 * What a body does when a person strikes one of its kin before its eyes, as plain numbers: one weighing for a mate, a parent and a grown or
 * half-grown child. What the struck one is worth to it draws it in, its nerve says how it stands there, and fear and the lack of nerve
 * send it off.
 */
public final class KinStand {
    public enum Choice {
        /** Runs at the person and shoves. */ RAM,
        /** Puts itself between the two. */ SHIELD,
        /** Puffs up at the person from where it is. */ PUFF,
        /** Begs the person to stop. */ PLEAD,
        /** Runs off, and goes back later ({@link KinWitness}). */ FLEE;
        public boolean stands() { return this != FLEE; }
        public boolean defies() { return this == RAM || this == SHIELD || this == PUFF; }
    }

    /**
     * @param bold      boldness, 0-1; {@code steady} self-control, 0-1
     * @param closeness how close the struck one is ({@link io.github.longshou.mcyukkuri.social.Bonds#closeness}), 0-1
     * @param expecting the struck one carries young or is giving birth
     * @param hurt      how badly the struck one is hurt, 0-1
     * @param grown     its own strength for its age: 1 grown, less for a half-grown one
     * @param health    its own health, 0-1
     * @param fear      its fear of this attacker, 0-1; {@code unease} its unease, 0-1
     * @param ownerTie  its bond/obedience to its own owner, 0-1 (0 for anyone else)
     * @param sway      this moment's leaning, -1 to 1
     */
    public record Inputs(double bold, double steady, double closeness, boolean expecting, double hurt, double grown, double health,
                         double fear, double unease, double ownerTie, double sway) {
        /** What the struck one is worth to it now. */
        public double worth() { return Math.clamp(.85 * closeness + (expecting ? .25 : 0) * Math.min(1, 2 * closeness) + .15 * hurt * closeness, 0, 1); }
        /** What it dares. */
        public double nerve() {
            return Math.clamp((.8 * bold + .2 * steady) * (1 - .5 * fear) * (.35 + .65 * health) * grown * (1 - .25 * unease), 0, 1);
        }
    }

    private KinStand() {}

    public static Choice decide(Inputs i) {
        Choice best = Choice.FLEE;
        for (var c : Choice.values()) if (score(c, i) > score(best, i)) best = c;
        return best;
    }

    /** With the young in the person's hand there is nothing to step between: it charges, or it begs. */
    public static boolean charges(Inputs i) { return score(Choice.RAM, i) > score(Choice.PLEAD, i); }

    static double score(Choice c, Inputs i) {
        double worth = i.worth(), nerve = i.nerve(), tie = Math.clamp(i.ownerTie(), 0, 1);
        return switch (c) {
            case RAM -> .50 * worth + 1.05 * nerve - .45 - .75 * tie;
            case SHIELD -> .85 * worth + .35 * nerve - .15 - .15 * tie;
            case PUFF -> .45 * worth + .55 * nerve - .05 - .25 * tie;
            case PLEAD -> .85 * worth * (1 - .6 * nerve) + .04 * i.fear() + .55 * tie;
            case FLEE -> .62 * (1 - .6 * nerve) * (1 - .55 * worth) + .25 * i.fear() * (1 - .6 * worth) + .07 * i.sway();
        };
    }

    /** Unperceived person may have walked on: add ~0.015 blocks per tick of age so an attached runaway dares after ~15-25s, a cool one later. */
    public static final double UNSEEN_DRIFT_PER_TICK = .015;

    /** Effective distance from a person fix to the hurt kin; an unperceived fix loosens steadily with age. */
    public static double effectiveDistance(double fixDistance, boolean perceived, long ageTicks) {
        return fixDistance + (perceived ? 0 : Math.max(0, ageTicks) * UNSEEN_DRIFT_PER_TICK);
    }

    /**
     * How near (blocks) the person may still be to the struck one for it to come back: nine for one that hardly cares, down to two and a
     * half for the most attached, and less with the time it has waited ({@code patience}, 0 at first to 1).
     */
    public static double dares(double worth, double nerve, double patience) {
        return 9 - 6.5 * Math.clamp(.5 * worth + .2 * nerve + .4 * patience * worth, 0, 1);
    }

    /** How strongly it wants back to the one it left: worth, once it dares to go; only half as much while it still has to watch. */
    public static double returnWant(double worth, boolean dares) { return dares ? 48 + 40 * worth : 30 + 24 * worth; }
}
