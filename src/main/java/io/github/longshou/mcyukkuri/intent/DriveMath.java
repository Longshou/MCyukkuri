package io.github.longshou.mcyukkuri.intent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The choosing rule without Minecraft types: {@code score = clamp(desire, 0, 100) * weight - cost}; offers rank by {@link Tier}, then
 *  score, then the incumbent on an exact tie, then stable key order for equal new choices; a more pressing class takes the body at once,
 *  an urgent offer beats a weaker urgent one at once, a stronger want for a thing at a known place takes an ordinary one at once unless a
 *  commitment holds it, the harder the farther aside the thing lies, and any other ordinary want takes it once the held one has been beaten by its
 *  commitment's margin on ten evaluations running, whichever others beat it, to the best one of the tenth. */
public final class DriveMath {
    public static final double SWITCH_FACTOR = 1.15, SWITCH_SLACK = 5, SOFT_FACTOR = 2, DESIRE_MAX = 100;
    /** Consecutive evaluations the held choice must be beaten by the margin (evaluations, not ticks); ticks between two evaluations. */
    public static final int SUSTAIN_EVALUATIONS = 10, EVALUATE_EVERY = 10;

    /** Personality, progress and age of the held choice; shifts hold duration, sustain count and switching margins as intervals. */
    public record Hold(int selfControl, int attachment, double progress, long heldTicks, boolean kinOrCare) {
        public static final Hold NEUTRAL = new Hold(50, 50, 0, Long.MAX_VALUE, false);

        public Hold {
            selfControl = Math.clamp(selfControl, 0, 100);
            attachment = Math.clamp(attachment, 0, 100);
            progress = Double.isFinite(progress) ? Math.clamp(progress, 0, 1) : 0;
            heldTicks = Math.max(0, heldTicks);
        }

        double sc() { return selfControl / 100.0; }
        double att() { return attachment / 100.0; }
    }

    private DriveMath() {}

    /** One choice: the domain that offers it, the intent and what it is about (null for the body's own errand). */
    public record Key(String domain, String intentId, Object target) implements Comparable<Key> {
        public Key {
            Objects.requireNonNull(domain, "domain");
            Objects.requireNonNull(intentId, "intentId");
        }

        @Override public int compareTo(Key other) {
            int c = domain.compareTo(other.domain);
            if (c != 0) return c;
            c = intentId.compareTo(other.intentId);
            if (c != 0) return c;
            String a = target == null ? "" : target.toString();
            String b = other.target == null ? "" : other.target.toString();
            return a.compareTo(b);
        }

        @Override public String toString() { return domain + ":" + intentId + (target == null ? "" : "@" + target); }
    }

    /** What a held choice does against the best other one on a fresh evaluation. */
    public enum Verdict { HOLD, SUSTAIN, SWITCH }

    /** A raw desire on 0-100; a non-finite one counts as none. */
    public static double desire(double raw) { return Double.isNaN(raw) ? 0 : Math.min(Math.max(raw, 0), DESIRE_MAX); }

    /** {@code clamp(desire, 0, 100) * weight - cost}; weight and cost are floored at 0. */
    public static double score(double desire, double weight, double costEstimate) {
        double w = Double.isFinite(weight) ? Math.max(0, weight) : 0, c = Double.isFinite(costEstimate) ? Math.max(0, costEstimate) : 0;
        return desire(desire) * w - c;
    }

    /** Pure travel progress on {@code 0..1} from initial distance to remaining distance. */
    public static double wayCovered(double startDist, double remainingDist) {
        if (!Double.isFinite(startDist) || startDist <= 0.1 || !Double.isFinite(remainingDist)) return 0;
        return Math.clamp(1.0 - remainingDist / startDist, 0, 1);
    }

    /** Due once the next body-staggered interval since the last evaluation has elapsed, even if its tick was not polled. */
    public static boolean due(long gameTime, long evaluatedAt, int entityId) {
        if (evaluatedAt == Long.MIN_VALUE) return true;
        return gameTime - evaluatedAt >= EVALUATE_EVERY - Math.floorMod(evaluatedAt - entityId, EVALUATE_EVERY);
    }

    /** Best first: the more pressing class, then the higher score, then the incumbent on an exact tie, then stable key order. */
    public static int compare(Tier a, double scoreA, boolean heldA, Key keyA, Tier b, double scoreB, boolean heldB, Key keyB) {
        int c = Integer.compare(a.ordinal(), b.ordinal());
        if (c != 0) return c;
        c = Double.compare(scoreB, scoreA);
        if (c != 0) return c;
        c = Boolean.compare(heldB, heldA);
        return c != 0 ? c : keyA.compareTo(keyB);
    }

    /** Minimum natural stretch (ticks) before an ordinary non-adjacent contender can peel off a committed choice. */
    public static long minHoldTicks(Commitment commitment, Hold hold) {
        Commitment c = commitment == null ? Commitment.NONE : commitment;
        if (c != Commitment.SOFT) return 0;
        Hold h = hold == null ? Hold.NEUTRAL : hold;
        return Math.round(40 + 60 * h.sc() + (h.kinOrCare() ? 40 * h.att() : 0));
    }

    /** Consecutive evaluations needed before an ordinary distant contender replaces the held choice (10 at neutral traits). */
    public static int sustainEvaluations(Hold hold) {
        Hold h = hold == null ? Hold.NEUTRAL : hold;
        return (int) Math.clamp(Math.round(SUSTAIN_EVALUATIONS + 8.0 * (h.sc() - 0.5) + (h.kinOrCare() ? 4.0 * (h.att() - 0.5) : 0)), 6, 16);
    }

    /**
     * Whether {@code candidate} takes the body from the held choice using neutral hold traits (steady-state margin checks).
     */
    public static Verdict verdict(Tier candidateTier, double candidate, double aside, Tier heldTier, double held, Commitment commitment) {
        return verdict(candidateTier, candidate, aside, heldTier, held, commitment, Hold.NEUTRAL);
    }

    /**
     * Whether {@code candidate} takes the body from the held choice. A more pressing class switches at once, whatever the commitment;
     * a less pressing one holds. Between two urgent (or control) offers, the strictly stronger one wins at once ({@code candidate > held}).
     * Between ordinary wants HARD holds. Within {@link #minHoldTicks}, a SOFT commitment resists non-adjacent ordinary lures
     * ({@code aside > 0}). A thing at a known place ({@code aside} below 1) switches at once when stronger than NONE, or than SOFT by
     * {@code held * (1 + aside + 0.35 * progress)}. Any other want needs its sustain margin across
     * {@link #sustainEvaluations(Hold)} evaluations running.
     */
    public static Verdict verdict(Tier candidateTier, double candidate, double aside, Tier heldTier, double held, Commitment commitment, Hold hold) {
        if (candidateTier.ordinal() < heldTier.ordinal()) return Verdict.SWITCH;
        if (candidateTier.ordinal() > heldTier.ordinal()) return Verdict.HOLD;
        Commitment c = commitment == null ? Commitment.NONE : commitment;
        Hold h = hold == null ? Hold.NEUTRAL : hold;
        if (candidateTier != Tier.ORDINARY) return candidate > held ? Verdict.SWITCH : Verdict.HOLD;
        if (c == Commitment.HARD) return Verdict.HOLD;
        if (c == Commitment.SOFT && aside > 0 && h.heldTicks() < minHoldTicks(c, h)) return Verdict.HOLD;
        if (aside < 1) return candidate > held * (c == Commitment.SOFT ? 1 + aside + 0.35 * h.progress() : 1) ? Verdict.SWITCH : Verdict.HOLD;
        double factor = c == Commitment.SOFT
                ? SOFT_FACTOR + 0.25 * h.progress() + 0.12 * (h.sc() - 0.5)
                : SWITCH_FACTOR + 0.10 * h.progress() + 0.08 * (h.sc() - 0.5);
        return candidate >= held * factor + SWITCH_SLACK ? Verdict.SUSTAIN : Verdict.HOLD;
    }

    /** The want of a refused choice has risen by this much (on the 0-100 desire scale) when the body is worse off enough to try again. */
    public static final double LAPSE_RISE = 15;
    /** Game ticks after which a refusal is old news (a quarter of a day): the world moves on in ways a choice's facts do not name. */
    public static final long LAPSE_TICKS = 6000;

    /** The choices that ended EXHAUSTED or LOST, each with the facts it was refused on: it competes again once its offer is read from
     *  different facts, once the want behind it has grown by {@link #LAPSE_RISE} (a hungrier body tries again), or after
     *  {@link #LAPSE_TICKS}. Each new failure records the stronger want and the later time, so retries stay bounded. */
    public static final class Refusals {
        private record Refusal(Object facts, double desire, long at) {}
        private final Map<Key, Refusal> facts = new LinkedHashMap<>();

        /** A refusal that only changed facts lift. */
        public void refuse(Key key, Object at) { refuse(key, at, DESIRE_MAX, Long.MAX_VALUE); }

        /** A refusal of a want of strength {@code desire} at game time {@code time}. */
        public void refuse(Key key, Object at, double desire, long time) {
            facts.remove(key);
            facts.put(key, new Refusal(at, desire, time));
        }

        /** Clears all recorded refusals (on entity death/removal). */
        public void clear() { facts.clear(); }

        /** Whether {@code key} may compete on the facts {@code now}: a refusal holds while its facts do and is lifted once they differ. */
        public boolean admits(Key key, Object now) { return admits(key, now, 0, Long.MIN_VALUE); }

        /** The same, also lifting a refusal the want has outgrown or that is old by {@code time}. */
        public boolean admits(Key key, Object now, double desire, long time) {
            var refusal = facts.get(key);
            if (refusal == null) return true;
            if (Objects.equals(refusal.facts(), now) && desire < refusal.desire() + LAPSE_RISE
                    && (time == Long.MIN_VALUE || refusal.at() == Long.MAX_VALUE || time - refusal.at() < LAPSE_TICKS)) return false;
            facts.remove(key);
            return true;
        }

        /** Pure read: whether {@code key} is currently refused on the exact facts {@code now} (never mutates). */
        public boolean refused(Key key, Object now) {
            return facts.containsKey(key) && Objects.equals(facts.get(key).facts(), now);
        }

        /** Pure read: whether {@code key} is refused on facts that have not yet reopened it. */
        public boolean refused(Key key) { return facts.containsKey(key); }

        /** Pure read: whether some target of {@code intentId} in {@code domain} is refused on facts that still hold. */
        public boolean refused(String domain, String intentId) {
            for (var key : facts.keySet()) if (key.domain().equals(domain) && key.intentId().equals(intentId)) return true;
            return false;
        }

        /** Pure read: whether some target of {@code intentId} is refused on facts that still hold. */
        public boolean refused(String intentId) {
            for (var key : facts.keySet()) if (key.intentId().equals(intentId)) return true;
            return false;
        }

        /** Oldest first. */
        public List<Key> keys() { return List.copyOf(facts.keySet()); }
    }
}
