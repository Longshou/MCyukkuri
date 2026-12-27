package io.github.longshou.mcyukkuri.interaction;

/** Pure bare-use-click precedence rules (no Minecraft imports so unit tests run standalone). */
public final class HandClickRules {
    /** What a bare use click does: always end a lasting state first, otherwise shout at an aimed distant target. */
    public enum EmptyUse { NONE, END, SHOUT }

    private HandClickRules() {}

    /** Ending a held body or running command always precedes shouting or greeting. */
    public static EmptyUse emptyUse(boolean hasHeld, boolean hasCommanded, boolean mainHand, boolean bothEmpty, boolean hitMiss, boolean pickedShout) {
        if (hasHeld || hasCommanded) return EmptyUse.END;
        return mainHand && bothEmpty && hitMiss && pickedShout ? EmptyUse.SHOUT : EmptyUse.NONE;
    }
}
