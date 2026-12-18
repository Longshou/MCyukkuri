package io.github.longshou.mcyukkuri.intent;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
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

        /** Revalidated winning offer: begin its work on the surviving tick. Return false to defer without committing. */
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
        void urgent();
        boolean motorBusy();
        long now();

        /** Pure adapter over {@link Chooser} for unit tests. */
        static <E> Port<E> of(Chooser<E> chooser, LongSupplier now, IntSupplier entityId, BooleanSupplier motorBusy) {
            Objects.requireNonNull(chooser, "chooser");
            Objects.requireNonNull(now, "now");
            Objects.requireNonNull(entityId, "entityId");
            Objects.requireNonNull(motorBusy, "motorBusy");
            return new Port<>() {
                @Override public boolean selected(E e) { return chooser.selected(e, now.getAsLong(), entityId.getAsInt()); }
                @Override public boolean continues(E e) { return chooser.continues(e, now.getAsLong(), entityId.getAsInt(), motorBusy.getAsBoolean()); }
                @Override public String shouldRelease(E e) { return chooser.shouldRelease(e, now.getAsLong(), entityId.getAsInt(), motorBusy.getAsBoolean()); }
                @Override public String releaseReason(E e) { return chooser.releaseReason(e); }
                @Override public Chooser.Offer<E> nextToStart(E e) { return chooser.nextToStart(e, now.getAsLong(), entityId.getAsInt()); }
                @Override public void commit(E e, Chooser.Offer<E> offer) { chooser.commit(e, offer); }
                @Override public void released(E e) { chooser.released(e); }
                @Override public void failed(E e) { chooser.failed(e, now.getAsLong()); }
                @Override public void urgent() { chooser.urgent(); }
                @Override public boolean motorBusy() { return motorBusy.getAsBoolean(); }
                @Override public long now() { return now.getAsLong(); }
            };
        }
    }

    private final E executor;
    private final Supplier<? extends Port<E>> source;
    private final Body<E> body;
    private boolean committed;
    private long fullPassTick = Long.MIN_VALUE;

    public ExecutorGate(E executor, Supplier<? extends Port<E>> source, Body<E> body) {
        this.executor = executor;
        this.source = source;
        this.body = body;
    }

    private Port<E> port() { return source.get(); }

    public boolean committed() { return committed; }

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
        if (committed && (port().motorBusy() || body.busy())) return true;
        if (!eligible) return false;
        return port().continues(executor);
    }

    /** Vanilla {@code Goal.tick}: checks release before stepping, cleans up on finish, and commits only on a surviving full pass. */
    public void tick(boolean eligible) {
        if (committed) {
            String release = eligible || port().motorBusy() || body.busy()
                    ? port().shouldRelease(executor) : "ineligible";
            if (release != null) {
                finish(release, false);
            } else {
                advance();
                return;
            }
        }
        if (!committed && eligible && fullPassTick == port().now()) {
            startWinner();
        }
    }

    /** Vanilla {@code Goal.stop}: no-op if this Goal never committed; otherwise ends work cleanly and releases the chooser. */
    public void stop() {
        if (!committed) return;
        String why = port().releaseReason(executor);
        finish(why == null ? "goal_stop" : why, false);
    }

    /** Vanilla {@code Goal.isInterruptable}: always true before commit; false during an indivisible stretch; else {@code allowInterrupt}. */
    public boolean isInterruptable(boolean allowInterrupt) {
        if (!committed) return true;
        if (port().motorBusy() || body.busy()) return false;
        return allowInterrupt;
    }

    private void startWinner() {
        if (!body.canCommit()) return;
        var offer = port().nextToStart(executor);
        if (offer == null) return;
        if (!body.begin(offer)) {
            port().urgent();
            return;
        }
        committed = true;
        port().commit(executor, offer);
        advance();
    }

    private void advance() {
        var step = body.advance();
        if (step == Step.DONE) finish("done", false);
        else if (step == Step.FAILED) finish("failed", true);
    }

    private void finish(String reason, boolean failed) {
        if (!committed) return;
        committed = false;
        body.end(reason);
        if (failed) port().failed(executor);
        else port().released(executor);
    }
}
