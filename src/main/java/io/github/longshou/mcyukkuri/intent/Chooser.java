package io.github.longshou.mcyukkuri.intent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToDoubleBiFunction;

/**
 * Pure chooser state machine (no Minecraft types), driven by {@link Drive}: ranks keyed offers across executors by {@link Tier}, score,
 * incumbent tie-keep and stable key order; evaluates lazily and counts one sustain sample per fresh evaluation regardless of how many
 * Goals ask; separates selection from execution; refuses EXHAUSTED/LOST choices on their refusal facts until those facts change.
 */
public final class Chooser<E> {
    /** One offer of an evaluation with its data-weighted score and owning executor. */
    public record Offer<E>(E executor, Desire desire, double score) {
        public DriveMath.Key key() { return desire.key(); }
        public Tier tier() { return desire.tier(); }
    }

    /** Pure read-only snapshot of the last evaluation and current choice (never re-probes). */
    public record Snapshot<E>(long evaluatedAt, long age, Offer<E> current, Double heldScore, Offer<E> top, Offer<E> competing,
                              List<Offer<E>> offers, List<DriveMath.Key> failed, String blocked) {}

    /** Emitted when the best admissible choice changes after an evaluation. */
    public record TopChange<E>(long gameTime, DriveMath.Key from, DriveMath.Key to, List<Offer<E>> ranked,
                               DriveMath.Key heldKey, List<DriveMath.Key> failed) {}

    private final Function<E, List<Desire>> offerReader;
    private final ToDoubleBiFunction<String, String> weightLookup;
    private final Function<E, Commitment> commitmentCheck;
    private final Predicate<E> validCheck;
    private final Predicate<E> busyCheck;
    private final Consumer<TopChange<E>> onTopChange;

    private final List<E> executors = new ArrayList<>();
    private final DriveMath.Sustain sustain = new DriveMath.Sustain();
    private final DriveMath.Refusals refusals = new DriveMath.Refusals();
    private List<Offer<E>> offered = List.of(), ranked = List.of();
    private long rankedAt = Long.MIN_VALUE, evalSeq = 0, decidedSeq = -1;
    private boolean urgent = true;
    private Offer<E> held;
    private Offer<E> nextWinner;
    private E pendingExecutor;
    private DriveMath.Key pendingKey;
    private String releaseReason;
    private DriveMath.Key top;
    private String blocked;

    public Chooser(Function<E, List<Desire>> offerReader, ToDoubleBiFunction<String, String> weightLookup,
                   Function<E, Commitment> commitmentCheck, Predicate<E> validCheck, Predicate<E> busyCheck,
                   Consumer<TopChange<E>> onTopChange) {
        this.offerReader = Objects.requireNonNull(offerReader, "offerReader");
        this.weightLookup = Objects.requireNonNull(weightLookup, "weightLookup");
        this.commitmentCheck = Objects.requireNonNull(commitmentCheck, "commitmentCheck");
        this.validCheck = Objects.requireNonNull(validCheck, "validCheck");
        this.busyCheck = Objects.requireNonNull(busyCheck, "busyCheck");
        this.onTopChange = onTopChange;
    }

    public void bind(List<? extends E> add) { executors.addAll(add); }

    public void urgent() { urgent = true; }

    public void noteBlocked(String why) {
        blocked = why;
        urgent = true;
    }

    public Offer<E> held() { return held; }

    public List<Offer<E>> ranked() { return ranked; }

    public DriveMath.Refusals refusals() { return refusals; }

    /** Admission check ({@code Goal.canUse}): evaluates when due and commits nothing. False while another choice is held. */
    public boolean selected(E executor, long now, int entityId) {
        evaluate(now, entityId);
        if (held != null) return false;
        if (ranked.isEmpty() || ranked.getFirst().executor() != executor) return false;
        pendingExecutor = executor;
        pendingKey = ranked.getFirst().key();
        return true;
    }

    /** Continuation check ({@code Goal.canContinueToUse}): keeps the held executor while valid and unchallenged, while busy in an
     *  indivisible physical stretch, or for a same-executor switch; returns false for a cross-executor switch so cleanup frees flags. */
    public boolean continues(E executor, long now, int entityId, boolean motorBusy) {
        if (held == null) return selected(executor, now, entityId);
        if (held.executor() != executor) return false;
        if (motorBusy || busyCheck.test(executor)) { blocked = "motor_busy"; return true; }
        evaluate(now, entityId);
        weigh(executor, now);
        if (releaseReason == null) return true;
        return nextWinner != null && nextWinner.executor() == executor;
    }

    /** Pre-step check inside the executor's {@code tick()}: returns the release reason when held work must end before stepping. */
    public String shouldRelease(E executor, long now, int entityId, boolean motorBusy) {
        if (held == null || held.executor() != executor) return null;
        if (motorBusy || busyCheck.test(executor)) { blocked = "motor_busy"; return null; }
        evaluate(now, entityId);
        weigh(executor, now);
        return releaseReason;
    }

    /** Pending release reason already decided for {@code executor}, or null. */
    public String releaseReason(E executor) {
        return held != null && held.executor() == executor ? releaseReason : null;
    }

    /** Revalidates fresh right before side effects and returns the winning offer for {@code executor} to commit on its surviving tick,
     *  confirming the exact key selected for this pass when one was recorded; null if the offer vanished, lost, or changed key. */
    public Offer<E> nextToStart(E executor, long now, int entityId) {
        if (held != null) return null;
        var expected = pendingExecutor == executor ? pendingKey : null;
        pendingExecutor = null;
        pendingKey = null;
        evaluateNow(now);
        if (ranked.isEmpty()) return null;
        Offer<E> best = ranked.getFirst();
        if (best.executor() != executor) return null;
        if (expected != null && !best.key().equals(expected)) return null;
        return best;
    }

    /** Records that {@code executor} actually committed {@code offer} on its first surviving tick. */
    public void commit(E executor, Offer<E> offer) {
        if (offer == null || offer.executor() != executor) return;
        held = offer;
        decidedSeq = evalSeq;
        sustain.reset();
        releaseReason = null;
        nextWinner = null;
        pendingExecutor = null;
        pendingKey = null;
        blocked = null;
    }

    /** Records that {@code executor} stopped or finished its committed work (DONE or INTERRUPTED): never refuses, marks urgent. */
    public void released(E executor) {
        if (held == null || held.executor() != executor) return;
        if (nextWinner != null && nextWinner.executor() == executor) {
            pendingExecutor = executor;
            pendingKey = nextWinner.key();
        } else {
            pendingExecutor = null;
            pendingKey = null;
        }
        held = null;
        releaseReason = null;
        nextWinner = null;
        sustain.reset();
        blocked = null;
        urgent = true;
    }

    /** Records that {@code executor}'s committed work ended EXHAUSTED or LOST: samples its live fact reader once (independent of
     *  eligibility), refuses it on those facts, and re-ranks once. */
    public void failed(E executor, long now) {
        if (held == null || held.executor() != executor) return;
        var key = held.key();
        var atFailure = held.desire().readWorld();
        held = null;
        releaseReason = null;
        nextWinner = null;
        pendingExecutor = null;
        pendingKey = null;
        sustain.reset();
        blocked = null;
        refusals.refuse(key, atFailure);
        evaluateNow(now);
    }

    /** Clears held state and recorded refusals on death or removal. */
    public void clear() {
        held = null;
        releaseReason = null;
        nextWinner = null;
        pendingExecutor = null;
        pendingKey = null;
        sustain.reset();
        refusals.clear();
        blocked = null;
        urgent = true;
    }

    /** Pure snapshot of the last evaluation and held state, or null before the first evaluation. */
    public Snapshot<E> snapshot(long now) {
        if (rankedAt == Long.MIN_VALUE) return null;
        Offer<E> topOffer = ranked.isEmpty() ? null : ranked.getFirst();
        Double heldScore = null;
        Offer<E> competing = null;
        if (held != null) {
            var liveHeld = find(ranked, held.key());
            heldScore = liveHeld == null ? 0.0 : liveHeld.score();
            for (var o : ranked) if (!o.key().equals(held.key())) { competing = o; break; }
        } else if (ranked.size() > 1) {
            competing = ranked.get(1);
        }
        return new Snapshot<>(rankedAt, now - rankedAt, held, heldScore, topOffer, competing, offered, refusals.keys(), blocked);
    }

    // ---- evaluation and weighing

    private void evaluate(long now, int entityId) {
        if (!urgent && !DriveMath.due(now, rankedAt, entityId)) return;
        evaluateNow(now);
    }

    private void evaluateNow(long now) {
        urgent = false;
        rankedAt = now;
        evalSeq++;
        var all = new ArrayList<Offer<E>>();
        for (var executor : executors) {
            var offers = offerReader.apply(executor);
            if (offers == null) continue;
            for (var d : offers) {
                double w = weightLookup.applyAsDouble(d.domain(), d.intentId());
                all.add(new Offer<>(executor, d, DriveMath.score(d.desire(), w, d.costEstimate())));
            }
        }
        var heldKey = held == null ? null : held.key();
        var out = new ArrayList<Offer<E>>();
        for (var o : all) if (refusals.admits(o.key(), o.desire().world()) && o.score() > 0) out.add(o);
        out.sort((a, b) -> DriveMath.compare(a.tier(), a.score(), a.key().equals(heldKey), a.key(),
                b.tier(), b.score(), b.key().equals(heldKey), b.key()));
        offered = List.copyOf(all);
        ranked = List.copyOf(out);
        var choice = ranked.isEmpty() ? null : ranked.getFirst().key();
        if (!Objects.equals(choice, top)) {
            var was = top;
            top = choice;
            if (onTopChange != null) onTopChange.accept(new TopChange<>(now, was, choice, ranked, heldKey, refusals.keys()));
        }
    }

    private void weigh(E executor, long now) {
        blocked = null;
        if (!validCheck.test(executor)) {
            if (rankedAt != now) evaluateNow(now);
            decidedSeq = evalSeq;
            releaseReason = "drive_invalid:" + held.key();
            nextWinner = ranked.isEmpty() ? null : ranked.getFirst();
            sustain.reset();
            return;
        }
        if (decidedSeq == evalSeq) return;
        decidedSeq = evalSeq;
        releaseReason = null;
        nextWinner = null;
        var key = held.key();
        Offer<E> best = ranked.isEmpty() ? null : ranked.getFirst();
        if (best == null || best.key().equals(key)) { sustain.reset(); return; }
        Offer<E> liveHeld = find(ranked, key);
        var verdict = DriveMath.verdict(best.tier(), best.score(), liveHeld == null ? Tier.ORDINARY : liveHeld.tier(),
                liveHeld == null ? 0 : liveHeld.score(), commitmentCheck.apply(executor));
        switch (verdict) {
            case HOLD -> sustain.reset();
            case SUSTAIN -> {
                if (sustain.observe(best.key())) {
                    releaseReason = "drive_switch:" + best.key();
                    nextWinner = best;
                }
            }
            case SWITCH -> {
                sustain.reset();
                releaseReason = "drive_switch:" + best.key();
                nextWinner = best;
            }
        }
    }

    private static <E> Offer<E> find(List<Offer<E>> list, DriveMath.Key key) {
        for (var o : list) if (o.key().equals(key)) return o;
        return null;
    }

    /** Formats one offer for status readouts as {@code key:score(why)} with non-ordinary tier inside the parens. */
    static String formatOffer(Offer<?> offer) {
        var out = new StringBuilder().append(offer.key()).append(':').append(Math.round(offer.score()));
        var why = offer.desire().why();
        if (offer.tier() != Tier.ORDINARY) {
            out.append("(tier=").append(offer.tier().name().toLowerCase(java.util.Locale.ROOT));
            if (!why.isEmpty()) out.append(' ').append(why);
            out.append(')');
        } else if (!why.isEmpty()) {
            out.append('(').append(why).append(')');
        }
        return out.toString();
    }

    /** Formats the top three admissible offers as {@code [a:72, b@id:95!urgent, ...]}. */
    static String formatTop(List<? extends Offer<?>> list) {
        var out = new StringBuilder("[");
        for (int i = 0; i < list.size() && i < 3; i++) {
            if (i > 0) out.append(", ");
            var o = list.get(i);
            out.append(o.desire().intentId());
            if (o.desire().target() != null) out.append('@').append(o.desire().target());
            out.append(':').append(Math.round(o.score()));
            if (o.tier() != Tier.ORDINARY) out.append('!').append(o.tier().name().toLowerCase(java.util.Locale.ROOT));
        }
        return out.append(']').toString();
    }
}
