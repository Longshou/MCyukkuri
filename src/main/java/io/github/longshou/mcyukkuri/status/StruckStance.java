package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.social.Temperament;

public enum StruckStance {
    FLEE, FREEZE, PUFF_FIGHT, PLEAD, ENDURE, LEAD_AWAY, SEAL, DAZED;

    public record Inputs(Temperament temperament,
                         double unease, int fearAfter, double healthRatio, double loss, double maxHealth,
                         Identity identity, boolean baby, int dependantsNearby, boolean exitOpen,
                         boolean trustedOwner, boolean canFight, boolean wasFrozen,
                         double ownerTie, double ownerDread, double sway) {
        private double paralysis() {
            return (1 - temperament.boldness() / 100.) * (.35 + .65 * unease / 100) * (1 - .70 * temperament.selfControl() / 100);
        }

        public int freezeTicks() { return 40 + (int) Math.round(60 * paralysis()); }
    }

    public static boolean breaksFreeze(int elapsed, double distanceSqr, double initialDistanceSqr, boolean exitOpen) {
        return elapsed >= 6 && exitOpen && distanceSqr < Math.min(9, initialDistanceSqr * .55);
    }

    public static StruckStance decide(Inputs i) {
        var t = i.temperament();
        double b = t.boldness() / 100., sc = t.selfControl() / 100., intel = t.intelligence() / 100.;
        double fr = t.friendliness() / 100., att = t.attachment() / 100., un = i.unease / 100.;
        double wary = Math.clamp((i.fearAfter - 10.) / 45, 0, 1);
        double pain = Math.clamp(i.loss / Math.max(4, i.maxHealth * .35), .18, 1);
        double instinct = Math.clamp(.58 * (1 - .55 * wary) + .42 * pain + .35 * wary, 0, 1);
        double weak = 1 - i.healthRatio, paralysis = i.paralysis();
        double gesu = Math.clamp((b - .5) * 1.1 + (.45 - fr) * .9, 0, 1);
        // How long it holds out: a meek one gives in at a moderate wound, a proud one blusters until it is nearly done for, a few never do.
        double pride = Math.clamp(.50 * b + .50 * gesu, 0, 1);
        double beaten = i.baby ? 0 : Math.clamp((weak + .10 * un + .08 * i.sway - (.18 + .66 * pride)) / .35, 0, 1);
        double tame = i.identity.companion() || i.identity == Identity.STOCK ? 1 : i.identity == Identity.STRAY ? .35 : 0;
        boolean soft = i.trustedOwner && i.loss <= 1.5;
        double dep = Math.min(1, i.dependantsNearby * .5);

        // The owner the pet dreads is not a stranger to run from: a dread of it freezes and pleads, a bond to it keeps the pet from rounding on it.
        double dread = i.ownerDread;
        double flee = i.exitOpen ? (.54 * instinct + .20 * (1 - b) + .16 * intel + .18 * wary + .14 * weak)
                * (1 - .52 * paralysis) * (soft ? .40 : 1) * (1 - .60 * dread) * (1 - .42 * Math.clamp((weak - .35) / .5, 0, 1)) + (i.wasFrozen ? .35 : 0) : 0;
        // Cornered, a bold body does not freeze: it fights (below), so only the timid and the composed stand still (or play dead).
        double freeze = i.wasFrozen ? 0 : i.exitOpen ? (i.baby ? 1.18 : .95) * paralysis * (1 - .30 * intel) * (1 + .60 * dread)
                + (b < .5 && wary >= .35 ? .05 * i.sway : 0)
                : (.28 + .44 * (1 - b) + .28 * sc + .18 * un) * (1 - .55 * weak) * (1 - .45 * b) * (1 + .60 * dread);
        // An actual first human blow gives even a bold adult 19 fear. Repeated blows erode its nerve over fear 19-60, the less the bolder it is (a bold body stops fighting at about fear 55).
        double cowed = Math.clamp((i.fearAfter - 19.) / 41, 0, 1) * (1 - .60 * b);
        double drive = Math.clamp((t.boldness() + 25 * dep - 45.) / 27, 0, 1);
        // A low-manners bully with no young to protect boasts huge before being struck, then breaks into tears and begging fast once hurt.
        double blusterBroken = !i.baby && i.dependantsNearby == 0 && i.fearAfter >= 12 && gesu >= .45 && sc < .35 && fr < .35
                ? Math.clamp((i.fearAfter - 11.) / 12, .50, 1) * Math.clamp((.35 - sc) / .20, .5, 1) : 0;
        double fight = i.canFight && !i.baby
                ? Math.max(0, .54 * b + .26 * gesu + .30 * dep + .14 * (1 - un) - .22 * tame * (1 - dep))
                * (1 - .65 * cowed) * (1 - .9 * blusterBroken) * (.55 + .45 * i.healthRatio) * drive * (1 - .75 * i.ownerTie) * (1 - .80 * dread)
                // Past its strength it does not stand up again: sooner the ordinary one, late the proud one.
                * Math.clamp((i.healthRatio - (.42 - .34 * pride)) / .15, 0, 1) : 0;
        double plead = !i.baby && gesu < .30 && (tame > 0 || !i.exitOpen || fr >= .65 || b < .45 && wary >= .35)
                ? Math.max(tame, .60 * fr + .40 * att) * (.42 * un + .48 * weak + .28 * (1 - sc) + (soft ? .32 : 0))
                * (!i.exitOpen ? 1.85 : soft ? 1.05 : .45) + .55 * dread : 0;
        plead = Math.max(plead, Math.max(.95 * beaten, 1.45 * blusterBroken));
        double endure = i.baby ? 0 : Math.max(0, .28 + .54 * sc - .30 * un - .28 * weak)
                * (!i.exitOpen ? .82 : soft ? .95 : .30);

        double best = Math.max(Math.max(flee, freeze), Math.max(fight, Math.max(plead, endure)));
        if (best > 0 && best == flee) return FLEE;
        if (best > 0 && best == freeze) return FREEZE;
        if (best > 0 && best == fight) return PUFF_FIGHT;
        if (best > 0 && best == plead) return PLEAD;
        return ENDURE;
    }

    /** Grace window past {@code until} while a lunge-ram motor action started by this stance finishes. */
    static final int RAM_GRACE_TICKS = 60;

    /** Whether a struck stance has expired; an in-flight ram started by the stance gets a bounded grace window to finish. */
    static boolean stanceExpires(long now, long until, boolean motorHeldBySelf) {
        return now >= until && (!motorHeldBySelf || now >= until + RAM_GRACE_TICKS);
    }
}
