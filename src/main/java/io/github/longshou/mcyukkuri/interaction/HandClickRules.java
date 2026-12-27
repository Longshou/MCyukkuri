package io.github.longshou.mcyukkuri.interaction;

/** Pure bare-use-click precedence rules (no Minecraft imports so unit tests run standalone). */
public final class HandClickRules {
    /** What a bare use click does: end a lasting state first, greet within reach, shout beyond reach, or leave block/nothing alone. */
    public enum EmptyUse { NONE, END, GREET, SHOUT }

    private HandClickRules() {}

    /**
     * Ending a held body or running command always precedes greeting or shouting.
     * With both hands empty, a click on a body under the crosshair greets within {@code entityReach} and shouts beyond reach
     * up to {@code voiceReach} regardless of ground/wall behind it; only a solid block before it or a usable block clicked blocks it.
     */
    public static EmptyUse emptyUse(boolean hasHeld, boolean hasCommanded, boolean mainHand, boolean bothEmpty,
                                    boolean hitUsableBlock, double entityDist, double blockDist,
                                    double entityReach, double voiceReach) {
        if (hasHeld || hasCommanded) return EmptyUse.END;
        if (!mainHand || !bothEmpty) return EmptyUse.NONE;
        if (Double.isNaN(entityDist) || entityDist <= 0 || entityDist > voiceReach) return EmptyUse.NONE;
        if (hitUsableBlock && blockDist <= entityDist) return EmptyUse.NONE;
        if (blockDist < entityDist) return EmptyUse.NONE;
        return entityDist <= entityReach ? EmptyUse.GREET : EmptyUse.SHOUT;
    }
}
