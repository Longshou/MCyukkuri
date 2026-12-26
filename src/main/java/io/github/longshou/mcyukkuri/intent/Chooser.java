package io.github.longshou.mcyukkuri.intent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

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

    /** Result of trying a challenger's {@code begin()} before ending the currently held choice. */
    public enum SwitchTry { STARTED, DECLINED, DEFERRED }

    private final Function<E, List<Desire>> offerReader;
    private final ToDoubleFunction<Desire> weightLookup;
    private final Function<E, Commitment> commitmentCheck;
    private final Predicate<E> validCheck;
    private final Predicate<E> busyCheck;
    private final Consumer<TopChange<E>> onTopChange;
    private final BiFunction<Offer<E>, Long, DriveMath.Hold> holdReader;
    private final Function<Offer<E>, SwitchTry> switchProbe;
    private final Consumer<Offer<E>> pendingCancel;

    private final List<E> executors = new ArrayList<>();
    /** Fresh evaluations running on which the held choice has been beaten by enough, whichever offer beat it. */
    private int beaten;
    private final DriveMath.Refusals refusals = new DriveMath.Refusals();
    private List<Offer<E>> offered = List.of(), ranked = List.of();
    private long rankedAt = Long.MIN_VALUE, committedAt = Long.MIN_VALUE, pendingAt = Long.MIN_VALUE, evalSeq = 0, decidedSeq = -1;
    private boolean urgent = true;
    private Offer<E> held;
    private Offer<E> pending;
    private Offer<E> nextWinner;
    private String releaseReason;
    private DriveMath.Key top;
    private String blocked;

    public Chooser(Function<E, List<Desire>> offerReader, ToDoubleFunction<Desire> weightLookup,
                   Function<E, Commitment> commitmentCheck, Predicate<E> validCheck, Predicate<E> busyCheck,
                   Consumer<TopChange<E>> onTopChange) {
        this(offerReader, weightLookup, commitmentCheck, validCheck, busyCheck, onTopChange, (o, t) -> DriveMath.Hold.NEUTRAL, null, null);
    }

    public Chooser(Function<E, List<Desire>> offerReader, ToDoubleFunction<Desire> weightLookup,
                   Function<E, Commitment> commitmentCheck, Predicate<E> validCheck, Predicate<E> busyCheck,
                   Consumer<TopChange<E>> onTopChange, BiFunction<Offer<E>, Long, DriveMath.Hold> holdReader) {
        this(offerReader, weightLookup, commitmentCheck, validCheck, busyCheck, onTopChange, holdReader, null, null);
    }

    public Chooser(Function<E, List<Desire>> offerReader, ToDoubleFunction<Desire> weightLookup,
                   Function<E, Commitment> commitmentCheck, Predicate<E> validCheck, Predicate<E> busyCheck,
                   Consumer<TopChange<E>> onTopChange, BiFunction<Offer<E>, Long, DriveMath.Hold> holdReader,
                   Function<Offer<E>, SwitchTry> switchProbe, Consumer<Offer<E>> pendingCancel) {
        this.offerReader = Objects.requireNonNull(offerReader, "offerReader");
        this.weightLookup = Objects.requireNonNull(weightLookup, "weightLookup");
        this.commitmentCheck = Objects.requireNonNull(commitmentCheck, "commitmentCheck");
        this.validCheck = Objects.requireNonNull(validCheck, "validCheck");
        this.busyCheck = Objects.requireNonNull(busyCheck, "busyCheck");
        this.onTopChange = onTopChange;
        this.holdReader = Objects.requireNonNull(holdReader, "holdReader");
        this.switchProbe = switchProbe;
        this.pendingCancel = pendingCancel;
    }

    public void bind(List<? extends E> add) { executors.addAll(add); }

    public void urgent() { urgent = true; }

    public void noteBlocked(String why) {
        blocked = why;
        urgent = true;
    }

    public Offer<E> held() { return held; }

    public long heldTicks(long now) { return held == null || committedAt == Long.MIN_VALUE ? 0 : Math.max(0, now - committedAt); }

    public List<Offer<E>> ranked() { return ranked; }

    public DriveMath.Refusals refusals() { return refusals; }

    /** Admission check ({@code Goal.canUse}): evaluates when due and commits nothing. False while another choice is held. */
    public boolean selected(E executor, long now, int entityId) {
        if (pending != null && now > pendingAt) cancelPending();
        if (held == null && pending != null) return pending.executor() == executor;
        evaluate(now, entityId);
        if (held != null) return false;
        return !ranked.isEmpty() && ranked.getFirst().executor() == executor;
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

    /** Revalidates the current top choice for {@code executor} against live offers right before side effects, returning the fresh
     *  offer only if the exact same key still wins for {@code executor}; null if nothing was selected, or if the key vanished or lost. */
    public Offer<E> nextToStart(E executor, long now, int entityId) {
        if (held != null) return null;
        if (pending != null) {
            if (now > pendingAt) {
                cancelPending();
            } else if (pending.executor() == executor) {
                var handoff = pending;
                pending = null;
                pendingAt = Long.MIN_VALUE;
                return handoff;
            } else {
                return null;
            }
        }
        if (rankedAt == Long.MIN_VALUE) {
            evaluateNow(now);
            return !ranked.isEmpty() && ranked.getFirst().executor() == executor ? ranked.getFirst() : null;
        }
        if (ranked.isEmpty()) return null;
        Offer<E> expected = ranked.getFirst();
        if (expected.executor() != executor) return null;
        evaluateNow(now);
        if (ranked.isEmpty()) return null;
        Offer<E> live = ranked.getFirst();
        return live.executor() == executor && live.key().equals(expected.key()) ? live : null;
    }

    /** Records that {@code executor} actually committed {@code offer} on its first surviving tick. */
    public void commit(E executor, Offer<E> offer) {
        if (offer == null || offer.executor() != executor) return;
        held = offer;
        committedAt = rankedAt;
        decidedSeq = evalSeq;
        beaten = 0;
        releaseReason = null;
        nextWinner = null;
        blocked = null;
    }

    /** Records that {@code executor} stopped or finished its committed work (DONE or INTERRUPTED): never refuses, marks urgent. */
    public void released(E executor) {
        if (held == null || held.executor() != executor) return;
        boolean switching = releaseReason != null && releaseReason.startsWith("drive_switch:") && pending != null;
        if (!switching) cancelPending();
        held = null;
        committedAt = Long.MIN_VALUE;
        releaseReason = null;
        nextWinner = null;
        beaten = 0;
        blocked = null;
        urgent = !switching;
    }

    /** Records that {@code executor}'s committed work ended EXHAUSTED or LOST: samples its live fact reader once (independent of
     *  eligibility), refuses it on those facts, and re-ranks once. */
    public void failed(E executor, long now) {
        if (held == null || held.executor() != executor) return;
        cancelPending();
        var key = held.key();
        var atFailure = held.desire().readWorld();
        held = null;
        committedAt = Long.MIN_VALUE;
        releaseReason = null;
        nextWinner = null;
        beaten = 0;
        blocked = null;
        refusals.refuse(key, atFailure);
        evaluateNow(now);
    }

    /** Records that the winning {@code offer} could not begin: it is refused on the facts it carries now. */
    public void refuse(Offer<E> offer) { refusals.refuse(offer.key(), offer.desire().readWorld()); }

    /** Clears held state and recorded refusals on death or removal. */
    public void clear() {
        cancelPending();
        held = null;
        committedAt = Long.MIN_VALUE;
        releaseReason = null;
        nextWinner = null;
        beaten = 0;
        refusals.clear();
        blocked = null;
        urgent = true;
    }

    private void cancelPending() {
        if (pending == null) return;
        var stale = pending;
        pending = null;
        pendingAt = Long.MIN_VALUE;
        urgent = true;
        if (pendingCancel != null) pendingCancel.accept(stale);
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
        if (pending != null && now > pendingAt) cancelPending();
        urgent = false;
        rankedAt = now;
        evalSeq++;
        var all = new ArrayList<Offer<E>>();
        for (var executor : executors) {
            var offers = offerReader.apply(executor);
            if (offers == null) continue;
            for (var d : offers) {
                double w = weightLookup.applyAsDouble(d);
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
        Offer<E> first = ranked.isEmpty() ? null : ranked.getFirst();
        Offer<E> prevTop = top == null ? null : find(ranked, top);
        // Keep the top ordinary wish from blinking on tiny (< SWITCH_SLACK) score crossings between unrelated desires.
        var choice = first == null ? null
                : prevTop != null && !first.key().equals(prevTop.key())
                        && first.tier() == Tier.ORDINARY && prevTop.tier() == Tier.ORDINARY
                        && first.score() < prevTop.score() + DriveMath.SWITCH_SLACK
                        ? prevTop.key() : first.key();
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
            beaten = 0;
            return;
        }
        if (decidedSeq == evalSeq) return;
        decidedSeq = evalSeq;
        releaseReason = null;
        nextWinner = null;
        var key = held.key();
        long heldTicks = committedAt == Long.MIN_VALUE ? 0 : Math.max(0, now - committedAt);
        DriveMath.Hold hold = holdReader.apply(held, heldTicks);
        Commitment commitment = commitmentCheck.apply(executor);
        java.util.HashSet<DriveMath.Key> declined = null;
        // Before giving up the held act for another executor, try beginning the challenger so a declined begin keeps the held act alive.
        while (true) {
            Offer<E> best = null;
            for (var o : ranked) {
                if (declined != null && declined.contains(o.key())) continue;
                best = o;
                break;
            }
            if (best == null || best.key().equals(key)) { beaten = 0; break; }
            Offer<E> liveHeld = find(ranked, key);
            boolean keepUrgent = liveHeld == null && held.tier() != Tier.ORDINARY && heldTicks < DriveMath.minHoldTicks(commitment, hold);
            Tier heldTier = liveHeld != null ? liveHeld.tier() : keepUrgent ? held.tier() : Tier.ORDINARY;
            double heldScore = liveHeld != null ? liveHeld.score() : keepUrgent ? held.score() : 0;
            var verdict = DriveMath.verdict(best.tier(), best.score(), best.desire().aside(), heldTier, heldScore, commitment, hold);
            if (verdict == DriveMath.Verdict.HOLD) { beaten = 0; break; }
            if (verdict == DriveMath.Verdict.SUSTAIN && ++beaten < DriveMath.sustainEvaluations(hold)) break;
            if (switchProbe != null && best.executor() != executor) {
                var probe = switchProbe.apply(best);
                if (probe == SwitchTry.DECLINED) {
                    if (declined == null) declined = new java.util.HashSet<>();
                    declined.add(best.key());
                    evaluateNow(now);
                    decidedSeq = evalSeq;
                    continue;
                }
                if (probe == SwitchTry.DEFERRED) { beaten = 0; break; }
                pending = best;
                pendingAt = now;
            }
            beaten = 0;
            releaseReason = "drive_switch:" + best.key();
            nextWinner = best;
            break;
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
