package io.github.longshou.mcyukkuri.body;

/**
 * The food of an offered body that lies in two halves (social/SelfOffering), as pure arithmetic. The balance is two numbers: the whole
 * {@code total} and what is in the left half; the right half is what remains of the total. Every bite and every give-back goes through here,
 * so a half never spills into the other and nothing is created or lost.
 */
public final class HalfFood {
    private HalfFood() {}

    /** Left is the body's local +x (Minecraft's left of facing), right the local -x. */
    public enum Side {
        LEFT, RIGHT;
        public Side other() { return this == LEFT ? RIGHT : LEFT; }
    }

    /** The balance after a change. {@code capacity} only ever grows (visual fullness reference, as in CorpseFood). */
    public record Balance(float total, float left, float capacity) {
        public float right() { return HalfFood.right(total, left); }
        public float of(Side side) { return side == Side.LEFT ? left : right(); }
    }

    /** What one bite took: {@code portions} from {@code side} (null when nothing was taken), and the balance left. */
    public record Take(float portions, Side side, Balance after) {}

    public static float right(float total, float left) { return Math.max(0, total - left); }

    /** The half an unsided bite comes from: the fuller one (left on a tie). */
    public static Side fuller(float total, float left) { return left >= right(total, left) ? Side.LEFT : Side.RIGHT; }

    /**
     * Takes up to {@code requested} portions. A sided take draws only from {@code side} and is capped at that half's remainder; an unsided
     * take (null) draws from the fuller half the same way. The far half is never touched: the next bite chooses again.
     */
    public static Take take(float total, float left, float capacity, float requested, Side side) {
        float lt = Math.clamp(left, 0, Math.max(0, total));
        Side from = side == null ? fuller(total, lt) : side;
        float available = from == Side.LEFT ? lt : right(total, lt);
        float portions = Math.max(0, Math.min(available, requested));
        float newTotal = Math.max(0, total - portions);
        float newLeft = from == Side.LEFT ? Math.max(0, lt - portions) : lt;
        return new Take(portions, portions > 0 ? from : null, new Balance(newTotal, Math.min(newLeft, newTotal), capacity));
    }

    /**
     * Puts a bite back. It returns to the half it was taken from; an unsided one (null) to the less full half. The capacity
     * grows to fit the new total when it was exceeded.
     */
    public static Balance give(float total, float left, float capacity, float portions, Side side) {
        float lt = Math.clamp(left, 0, Math.max(0, total));
        Side to = side == null ? fuller(total, lt).other() : side;
        float newTotal = total + Math.max(0, portions);
        float newLeft = to == Side.LEFT ? lt + Math.max(0, portions) : lt;
        return new Balance(newTotal, newLeft, Math.max(capacity, newTotal));
    }

    /** The water has taken the filling: both halves are empty (the peels stay). */
    public static Balance soak(float capacity) { return new Balance(0, 0, capacity); }
}
