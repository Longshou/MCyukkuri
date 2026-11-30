package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.social.Temperament.Gate;

/** A guardian weighs a visible danger to the household (its severity) against its attachment to this child. */
public final class SeveranceVerdict {
    /** What the danger is: a simple kind parent (`Gate.SIMPLE_KIND`) never severs over her overloaded hat, yet weighs mould as anyone does. */
    public enum Cause { MOLD, OVERLOAD }
    public record Inputs(Temperament t, double severity, int bond, boolean siblings, Cause cause) {}
    public enum Verdict { KEEP, DRIVE_TEARFUL, DRIVE_COLD }
    private static final double[] MOLD_SEVERITY = {0, .15, .35, .55, .65};
    /** The largest severity any danger reaches: past it the temperament, not the danger, decides. */
    private static final double MAX_SEVERITY = .65;

    private SeveranceVerdict() {}

    /** The severity of mould on the child: its stage, halved while the guardian does not know what it is. */
    public static double mold(int tier, boolean knows) {
        return MOLD_SEVERITY[tier] * (knows ? 1 : .5);
    }

    /** The severity of a hull carrying {@code ratio} times its capacity: 1.25x is .2, 2x is .5. */
    public static double overload(double ratio) {
        return Math.clamp(1 - 1 / ratio, 0, MAX_SEVERITY);
    }

    public static double resolve(Inputs in) {
        var t = in.t();
        return in.severity() + .40 * t.selfish() + .35 * t.patient()
                - .45 * t.attached() - .30 * Temperament.ramp(in.bond(), 0, 60) + (in.siblings() ? .15 * t.caring() : 0);
    }

    /** The standing burden of a hull that keeps leaving its biggest child ashore (about 1.18x capacity): the severity of that route. */
    public static final double LEFT_ASHORE_SEVERITY = .15;

    /** How many departures with the same child left ashore she bears before she severs it: 6 at the edge of her resolve down to 3 at its
     *  top; 0 when she never would (her verdict stays KEEP). Same weighing as {@link #decide(Inputs)}, so a parent who keeps it keeps waiting. */
    public static int leftAshoreLimit(Inputs in) {
        if (decide(in) == Verdict.KEEP) return 0;
        return 6 - (int) Math.round(3 * Math.clamp((resolve(in) - .40) / .50, 0, 1));
    }

    public static Verdict decide(Inputs in) {
        if (in.cause() == Cause.OVERLOAD && in.t().is(Gate.SIMPLE_KIND)) return Verdict.KEEP;
        return decide(in.t(), resolve(in));
    }

    static Verdict decide(Temperament t, double resolve) {
        if (resolve < .40) return Verdict.KEEP;
        return !t.is(Gate.ATTACHED) && t.is(Gate.HARSH) ? Verdict.DRIVE_COLD : Verdict.DRIVE_TEARFUL;
    }
}
