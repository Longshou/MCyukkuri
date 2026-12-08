package io.github.longshou.mcyukkuri.social;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

import io.github.longshou.mcyukkuri.social.Temperament.Gate;

/**
 * Waking a sleeping peer who holds the way (YukkuriLife#wakeByPeer, entity/PeerWake): whether the one held up wakes it at all, how
 * (gently or roughly), and how the sleeper answers once it is awake. Pure stat arithmetic over the individuals' own values, so every
 * branch is unit-tested; no Minecraft types.
 */
public final class WakeMath {
    private WakeMath() {}

    /** How a sleeper is woken: not at all (it gives way and goes elsewhere), by a soft call and a touch, or by a shout and a ram on the spot. */
    public enum Style { NONE, GENTLE, ROUGH }

    /** How the woken sleeper answers: each is a visible beat of its own, and the first three give way. */
    public enum Answer {
        /** Dazed and sorry: gives way. */
        POLITE(true),
        /** Frightened out of its sleep by a rough wake: gives way. */
        STARTLED(true),
        /** Grumbles but gives way. */
        GRUMPY(true),
        /** Too tired and too self-centred to be bothered: stays where it lies. */
        STAY_PUT(false),
        /** Bold, sure of itself and not afraid of the waker: glares and keeps its place. */
        STAND_GROUND(false);

        private final boolean yields;
        Answer(boolean yields) { this.yields = yields; }
        public boolean yields() { return yields; }
    }

    /** The waker's own readings: its temperament, how urgent the way is (0..1), the width ratio minus one (-1..1), its fear of the sleeper
     *  (0..100), whether it counts the sleeper as kin or a friend, and whether it is a young one waking a grown one. */
    public record Waker(Temperament temperament, double urgency, double size, int fear, boolean close, boolean youngAgainstElder) {}

    /** The sleeper's own readings of the waker: its temperament and confidence (0..1), the width ratio minus one, its fear of the waker,
     *  whether it counts the waker as kin or a friend, whether it is a baby, and whether it is still worn out (energy under 25). */
    public record Sleeper(Temperament temperament, double confidence, double size, int fear, boolean close, boolean baby, boolean exhausted) {}

    /** The drive at which a held-up body wakes the sleeper rather than turning back (an interval, shifted by temperament, never a gate on one stat). */
    public static final double WAKE_AT = .38;
    /** The roughness at which the wake is a shout and a ram rather than a soft call and a touch. */
    public static final double ROUGH_AT = .45;
    /** The will to hold ground at which a woken sleeper keeps its place instead of grumbling aside. */
    public static final double HOLD_AT = .60;
    /** How long a peer-woken body does not lie down again, ticks: the one pass of its waker's walk past it (half a minute), long enough
     *  for the pair to settle and short enough that a body that is still at zero energy sleeps again before long. No energy is given back. */
    public static final int GRACE = 600;
    /** The waker's own wake attempts on one sleeper are not repeated for this long, ticks (five minutes). */
    public static final int RETRY = 6000;

    /** The urgency of a held-up errand: a body in a flight or starving has more at stake than one strolling home. */
    public static double urgency(boolean panicking, boolean starving) { return panicking ? 1 : starving ? .65 : .35; }

    /** 0..1: how much the held-up body wants to wake the sleeper rather than go back: bold, impatient, in a hurry, larger, kin; less the fear of it. */
    public static double drive(Waker w) {
        var t = w.temperament();
        return .35 * ramp(t.boldness(), 20, 80) + .25 * (1 - ramp(t.selfControl(), 20, 80)) + .20 * w.urgency() + .20 * w.size()
                - .35 * ramp(w.fear(), 10, 70) + (w.close() ? .15 : 0);
    }

    /** 0..1: how rough the waker is when it does wake: self-centred, cocky and impatient; less a close tie. */
    public static double roughness(Waker w) {
        var t = w.temperament();
        return .45 * t.selfish() + .35 * t.cocky() + .20 * (1 - t.patient()) - (w.close() ? .30 : 0);
    }

    public static Style choose(Waker w) {
        if (drive(w) < WAKE_AT) return Style.NONE;
        return roughness(w) >= ROUGH_AT && !w.youngAgainstElder() ? Style.ROUGH : Style.GENTLE;
    }

    /** 0..1: the sleeper's will to hold its ground against the waker: PuffAnswer's defiance (boldness, esteem, size edge, worry), with fear as the worry. */
    public static double holdGround(Sleeper s) {
        return PuffAnswer.defiance(s.temperament().boldness(), s.confidence(), s.size(), PuffAnswer.fearWariness(s.fear()), 0);
    }

    public static Answer answer(Style style, Sleeper s) {
        double hold = holdGround(s);
        if (style == Style.ROUGH) {
            if (s.baby() || hold < PuffAnswer.DEFIANT_AT) return Answer.STARTLED;
            return hold >= HOLD_AT ? Answer.STAND_GROUND : Answer.GRUMPY;
        }
        if (s.close()) return Answer.POLITE;
        boolean selfish = s.temperament().is(Gate.HARSH);
        if (s.exhausted() && selfish) return Answer.STAY_PUT;
        return selfish || hold >= HOLD_AT ? Answer.GRUMPY : Answer.POLITE;
    }

    /** The closeness a rough wake costs the waker with the sleeper (slightly: it was shouted at and rammed, not hurt). */
    public static int closenessCost(Style style) { return style == Style.ROUGH ? -2 : 0; }
}
