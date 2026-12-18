package io.github.longshou.mcyukkuri.intent;

import java.util.Objects;
import java.util.function.Supplier;

/** One offer of one body: its domain, intent, target or incident key (null for the body's own errand), strength, expected cost, urgency
 *  tier, the facts it was read from, its captured explanation and an optional lazy {@link Intent} factory (null for executors that run
 *  their own controller directly). {@code why} is captured as a value at evaluation time so readouts never re-probe live state. */
public record Desire(String domain, String intentId, Object target, double desire, double costEstimate, Tier tier, Object world,
                     String why, Supplier<Intent> intent) {
    public Desire {
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(intentId, "intentId");
        Objects.requireNonNull(tier, "tier");
        desire = DriveMath.desire(desire);
        costEstimate = Double.isFinite(costEstimate) ? Math.max(0, costEstimate) : 0;
        why = why == null ? "" : why;
    }

    /** An ordinary want backed by an {@link Intent}: no cost estimate, no target. */
    public static Desire of(String domain, String intentId, double desire, Object world, Supplier<String> why, Supplier<Intent> intent) {
        Objects.requireNonNull(intent, "intent");
        return new Desire(domain, intentId, null, desire, 0, Tier.ORDINARY, world, readWhy(why), intent);
    }

    /** An urgent response backed by an {@link Intent} (a rescue she answered, a witnessed danger to kin, a retreat from weather or fright). */
    public static Desire urgent(String domain, String intentId, double desire, Object world, Supplier<String> why, Supplier<Intent> intent) {
        Objects.requireNonNull(intent, "intent");
        return new Desire(domain, intentId, null, desire, 0, Tier.URGENT, world, readWhy(why), intent);
    }

    /** An offer for a non-Intent executor Goal carrying its own target/incident key and no {@link Intent} factory. */
    public static Desire offer(String domain, String intentId, Object target, double desire, double costEstimate, Tier tier, Object world,
                               Supplier<String> why) {
        return new Desire(domain, intentId, target, desire, costEstimate, tier, world, readWhy(why), null);
    }

    /** The same offer about {@code target}: two targets of one intent are two choices, compared and refused apart. */
    public Desire on(Object target) { return new Desire(domain, intentId, target, desire, costEstimate, tier, world, why, intent); }

    /** The same offer in another class. */
    public Desire as(Tier tier) { return new Desire(domain, intentId, target, desire, costEstimate, tier, world, why, intent); }

    /** The same offer with an expected cost. */
    public Desire cost(double costEstimate) { return new Desire(domain, intentId, target, desire, costEstimate, tier, world, why, intent); }

    public DriveMath.Key key() { return new DriveMath.Key(domain, intentId, target); }

    /** Builds the lazy {@link Intent} on commitment, or null when absent. */
    public Intent buildIntent() { return intent == null ? null : intent.get(); }

    private static String readWhy(Supplier<String> why) {
        if (why == null) return "";
        String value = why.get();
        return value == null ? "" : value;
    }
}
