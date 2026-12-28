package io.github.longshou.mcyukkuri.social;

/** Pure greeting math (no Minecraft imports so unit tests run standalone). */
public final class GreetingMath {
    private GreetingMath() {}

    private static double ramp(double value, double low, double high) {
        return Math.clamp((value - low) / (high - low), 0.0, 1.0);
    }

    /** Stagger delay (ticks) before a body answers an all-round shout: near and quick first, far, slow, timid and hidden later. */
    public static int shoutDelayTicks(double distance, int boldness, int intelligence, boolean hidden) {
        double dist = Math.clamp(distance, 0.0, 20.0);
        double timid = 1.0 - ramp(boldness, 20, 80);
        double slow = 1.0 - ramp(intelligence, 20, 80);
        return Math.clamp(2 + (int) Math.round(dist * 0.9 + timid * 12.0 + slow * 6.0 + (hidden ? 4.0 : 0.0)), 2, 40);
    }

    /** Warmth multiplier for a GLAD greeting: an own pet that likes its owner answers a little warmer than a stranger. */
    public static float gladWarmth(boolean owned, int closeness) {
        return owned ? 1.0f + 0.3f * Math.clamp(closeness / 50f, 0f, 1f) : 1.0f;
    }

    /** The face of a GLAD answer to a person: how well it knows them, and whether it would rather not admit that it is pleased. */
    public static String gladFace(int closeness, boolean owned, double cocky) {
        if (closeness >= BondLevels.AFFINITY_ACQUAINTED && cocky >= .5) return "pleased_aside";
        if (closeness >= BondLevels.AFFINITY_CLOSE) return "happy";
        return !owned && closeness < BondLevels.AFFINITY_ACQUAINTED ? "look_up_curious" : "open_smile";
    }

    /** Called once more: a hot temper is displeased at once, the bold gape, the timid are uneasy. */
    public static String puzzledFace(int boldness, boolean hot) {
        return hot ? "annoyed" : boldness >= 50 ? "confused" : "confused_small";
    }

    /** Anger at the caller; {@code begged} is the step at which others beg, where a hot temper roars. */
    public static String angryFace(int boldness, boolean begged) {
        return boldness < 45 ? "jaw_wave" : begged ? "guard_roar" : "jaw_drag";
    }
}
