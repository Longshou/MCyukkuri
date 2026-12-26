package io.github.longshou.mcyukkuri.intent;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Pure executor gate shared by every migrated Goal (no Minecraft types). Enforces the one-chooser handoff:
 * <ul>
 *   <li>Only the chooser's winner among migrated wants passes admission ({@link #canUse}); admission commits nothing.</li>
 *   <li>{@link #start()} commits nothing, so a loser displaced later in the same vanilla admission pass leaves zero side effects
 *       when {@link #stop()} is called before the first surviving tick.</li>
 *   <li>Commitment happens on the first surviving full-pass {@link #tick}: the winning key is revalidated fresh via
 *       {@link Port#nextToStart}, handed to {@link Body#begin}, committed to the chooser, and stepped once.</li>
 *   <li>Pre-step release ({@link Port#shouldRelease}) cleans up {@link Body#end} before notifying the chooser so re-ranking after
 *       {@link Port#failed} never sees stale active state; an indivisible physical stretch ({@link Port#motorBusy} or
 *       {@link Body#busy}) finishes before yielding.</li>
 * </ul>
 */
public final class ExecutorGate<E> {
    /** One tick's result from committed work. */
    public enum Step { RUNNING, DONE, FAILED }

    /** How one Goal executes the offer it won. */
    public interface Body<E> {
        /** Whether this executor can commit a new choice right now (false defers without revalidating, e.g. motor held by another owner). */
        default boolean canCommit() { return true; }

        /** Whether a {@link #begin} that returns false is a refusal of this offer on the facts it was read on (default: true,
         *  so it stays out of the chooser until those facts change). Override false only for transient deferrals waiting on another owner. */
        default boolean refusesWhenDeclined() { return true; }

        /** Revalidated winning offer: begin its work on the surviving tick (or before ending an incumbent during a cross-executor switch).
         *  Return false to decline without committing; leave nothing committed on false. Avoid starting navigation here when advance runs right after. */
        boolean begin(Chooser.Offer<E> offer);

        /** Advance committed work one tick. */
        Step advance();

        /** Clean up committed work. Invoked only after {@link #begin} returned true, and always before chooser release/refusal. */
        void end(String reason);

        /** Pure: whether the executor is in an indivisible physical stretch that must finish before yielding. */
        default boolean busy() { return false; }
    }

    /** Thin bridge to either {@link Chooser} (in pure unit tests) or the body's {@link Drive} component (in game). */
    public interface Port<E> {
        boolean selected(E executor);
        boolean continues(E executor);
        String shouldRelease(E executor);
        String releaseReason(E executor);
        Chooser.Offer<E> nextToStart(E executor);
        void commit(E executor, Chooser.Offer<E> offer);
        void released(E executor);
        void failed(E executor);
        /** The winning offer could not begin: it stays out of the ranking until its facts change. */
        void refuse(Chooser.Offer<E> offer);
        /** Optional diagnostic hook when a winning offer's {@link Body#begin} returned false. */
        default void noteDeclined(Chooser.Offer<E> offer, boolean refused) {}
        /** Optional diagnostic hook right before a committed choice ends. */
        default void noteEnd(E executor, String reason) {}
        void urgent();
        boolean motorBusy();
        long now();

        Chooser.Offer<E> held();
    }

    private final E executor;
    private final Supplier<? extends Port<E>> source;
    private final Body<E> body;
    private long fullPassTick = Long.MIN_VALUE;
    private Chooser.Offer<E> preStarted;

    public ExecutorGate(E executor, Supplier<? extends Port<E>> source, Body<E> body) {
        this.executor = executor;
        this.source = source;
        this.body = body;
    }

    private Port<E> port() { return source.get(); }

    public boolean committed() {
        var held = port().held();
        return held != null && held.executor() == executor;
    }

    /** Shared eligibility rule: a running executor stays eligible while {@code stillValid} holds; otherwise {@code canStart}. */
    public static boolean keepRunningOr(boolean committed, BooleanSupplier stillValid, BooleanSupplier canStart) {
        return committed ? stillValid.getAsBoolean() : canStart.getAsBoolean();
    }

    /** Vanilla {@code Goal.canUse}: evaluates when due and admits only the chooser's winner. Commits nothing. */
    public boolean canUse(boolean eligible) {
        fullPassTick = port().now();
        return eligible && port().selected(executor);
    }

    /** Vanilla {@code Goal.start}: deliberately commits nothing so a same-pass displaced loser spends nothing. */
    public void start() {}

    /** Vanilla {@code Goal.canContinueToUse}: holds while busy or still owning the choice; releases on cross-executor switch. */
    public boolean canContinueToUse(boolean eligible) {
        fullPassTick = port().now();
        if (committed() && (port().motorBusy() || body.busy())) return true;
        if (!eligible) return false;
        return port().continues(executor);
    }

    /** Vanilla {@code Goal.tick}: checks release before stepping, cleans up on finish, and commits only on a surviving full pass. */
    public void tick(boolean eligible) {
        if (committed()) {
            String release = eligible || port().motorBusy() || body.busy()
                    ? port().shouldRelease(executor) : "ineligible";
            if (release != null) {
                finish(release, false);
            } else {
                advance();
                return;
            }
        }
        if (!committed() && eligible && fullPassTick == port().now()) {
            startWinner();
        }
    }

    /** Vanilla {@code Goal.stop}: no-op if this Goal never committed; otherwise ends work cleanly and releases the chooser. */
    public void stop() {
        if (!committed()) return;
        String why = port().releaseReason(executor);
        finish(why == null ? "goal_stop" : why, false);
    }

    /** Vanilla {@code Goal.isInterruptable}: always true before commit; false during an indivisible stretch; else {@code allowInterrupt}. */
    public boolean isInterruptable(boolean allowInterrupt) {
        if (!committed()) return true;
        if (port().motorBusy() || body.busy()) return false;
        return allowInterrupt;
    }

    /** Pre-begins a cross-executor challenger before ending the incumbent so a declined begin keeps the incumbent alive. */
    public Chooser.SwitchTry tryBegin(Chooser.Offer<E> offer) {
        if (committed() || preStarted != null || !body.canCommit()) return Chooser.SwitchTry.DEFERRED;
        if (!body.begin(offer)) {
            boolean refused = body.refusesWhenDeclined();
            if (refused) port().refuse(offer);
            port().noteDeclined(offer, refused);
            return Chooser.SwitchTry.DECLINED;
        }
        preStarted = offer;
        return Chooser.SwitchTry.STARTED;
    }

    /** Ends a pre-begun challenger that never claimed its tick (e.g. blocked by a vanilla flag or incumbent failed first). */
    public void cancelPending(String reason) {
        if (preStarted == null) return;
        preStarted = null;
        body.end(reason);
    }

    private void startWinner() {
        if (preStarted != null) {
            var offer = port().nextToStart(executor);
            if (offer != null && offer.key().equals(preStarted.key())) {
                var taken = preStarted;
                preStarted = null;
                port().commit(executor, taken);
                advance();
                return;
            }
            preStarted = null;
            body.end("switch_aborted");
            if (offer == null) return;
            if (!body.canCommit()) return;
            if (!body.begin(offer)) {
                boolean refused = body.refusesWhenDeclined();
                if (refused) port().refuse(offer);
                port().noteDeclined(offer, refused);
                port().urgent();
                return;
            }
            port().commit(executor, offer);
            advance();
            return;
        }
        if (!body.canCommit()) return;
        var offer = port().nextToStart(executor);
        if (offer == null) return;
        if (!body.begin(offer)) {
            boolean refused = body.refusesWhenDeclined();
            if (refused) port().refuse(offer);
            port().noteDeclined(offer, refused);
            port().urgent();
            return;
        }
        port().commit(executor, offer);
        advance();
    }

    private void advance() {
        var step = body.advance();
        if (step == Step.DONE) finish("done", false);
        else if (step == Step.FAILED) finish("failed", true);
    }

    private void finish(String reason, boolean failed) {
        if (!committed()) return;
        port().noteEnd(executor, reason);
        body.end(reason);
        if (failed) port().failed(executor);
        else port().released(executor);
    }
}
