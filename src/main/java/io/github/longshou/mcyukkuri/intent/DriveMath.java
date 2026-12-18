package io.github.longshou.mcyukkuri.intent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The choosing rule without Minecraft types: {@code score = clamp(desire, 0, 100) * weight - cost}; offers rank by {@link Tier}, then
 *  score, then the incumbent on an exact tie, then stable key order for equal new choices; a more pressing class takes the body at once,
 *  an urgent offer beats a weaker urgent one at once, and an ordinary want needs the held commitment's margin on ten evaluations running. */
public final class DriveMath {
    public static final double SWITCH_FACTOR = 1.15, SWITCH_SLACK = 5, SOFT_FACTOR = 2, DESIRE_MAX = 100;
    /** Consecutive evaluations the margin must hold (evaluations, not ticks); ticks between two evaluations. */
    public static final int SUSTAIN_EVALUATIONS = 10, EVALUATE_EVERY = 10;
    /** Refused choices remembered at most (oldest forgotten first): targets come and go over a long life. */
    static final int REFUSALS_MAX = 64;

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

    /**
     * Whether {@code candidate} takes the body from the held choice. A more pressing class switches at once, whatever the commitment;
     * a less pressing one holds. Between two urgent (or control) offers the stronger switches at once, an exact tie keeps the incumbent.
     * Between ordinary wants NONE needs {@code held * 1.15 + 5}, SOFT {@code * 2 + 5} on {@link #SUSTAIN_EVALUATIONS} evaluations
     * running, and HARD holds. A held choice no longer offered is passed in as an ordinary 0.
     */
    public static Verdict verdict(Tier candidateTier, double candidate, Tier heldTier, double held, Commitment commitment) {
        if (candidateTier.ordinal() < heldTier.ordinal()) return Verdict.SWITCH;
        if (candidateTier.ordinal() > heldTier.ordinal()) return Verdict.HOLD;
        if (candidateTier != Tier.ORDINARY) return candidate > held ? Verdict.SWITCH : Verdict.HOLD;
        Commitment c = commitment == null ? Commitment.NONE : commitment;
        if (c == Commitment.HARD) return Verdict.HOLD;
        double factor = c == Commitment.SOFT ? SOFT_FACTOR : SWITCH_FACTOR;
        return candidate >= held * factor + SWITCH_SLACK ? Verdict.SUSTAIN : Verdict.HOLD;
    }

    /** The ten-evaluation sustain: which candidate has beaten the current choice, for how many evaluations running. */
    public static final class Sustain {
        private Key candidate;
        private int streak;

        /** Counts one evaluation; a different candidate starts over. True once the streak reaches ten. */
        public boolean observe(Key candidateKey) {
            streak = candidateKey != null && candidateKey.equals(candidate) ? streak + 1 : 1;
            candidate = candidateKey;
            return streak >= SUSTAIN_EVALUATIONS;
        }

        public Key candidate() { return candidate; }
        public int streak() { return streak; }
        public void reset() { candidate = null; streak = 0; }
    }

    /** The choices that ended EXHAUSTED or LOST, each with the facts it was refused on: it competes again only once its offer is read
     *  from different facts, never on a timer. */
    public static final class Refusals {
        private final Map<Key, Object> facts = new LinkedHashMap<>();

        public void refuse(Key key, Object at) {
            facts.remove(key);
            facts.put(key, at);
            if (facts.size() > REFUSALS_MAX) facts.remove(facts.keySet().iterator().next());
        }

        /** Whether {@code key} may compete on the facts {@code now}: a refusal holds while its facts do and is lifted once they differ. */
        public boolean admits(Key key, Object now) {
            if (!facts.containsKey(key)) return true;
            if (Objects.equals(facts.get(key), now)) return false;
            facts.remove(key);
            return true;
        }

        /** Pure read: whether {@code key} is currently refused on the exact facts {@code now} (never mutates). */
        public boolean refused(Key key, Object now) {
            return facts.containsKey(key) && Objects.equals(facts.get(key), now);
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
