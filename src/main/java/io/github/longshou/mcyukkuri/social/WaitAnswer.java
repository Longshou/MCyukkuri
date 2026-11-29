package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;

/**
 * How a young her full hull leaves on the bank answers her "wait here" (it is told to wait, not driven out): by its own temperament.
 * The attached, the gentle and the timid nod through tears and say they will wait; the bold puff their cheeks at the hat, wanting to
 * go but staying; the aloof flick away with a {@code hmph} and no tears. Pure, so each branch is unit-tested.
 */
public enum WaitAnswer {
    /** Teary nod and a soft "I'll wait". */
    TEARY_WAIT("teary", null, "wait_family"),
    /** Puffed cheeks at the hat, no line. */
    PUFF_WAIT("puff_teary", YukkuriAction.PUFF, ""),
    /** A flick away and a hmph, never a tear and no line. */
    SHRUG_WAIT("hmph", YukkuriAction.MOOD_FLICK, "");

    private final String face, line;
    private final YukkuriAction clip;

    WaitAnswer(String face, YukkuriAction clip, String line) {
        this.face = face;
        this.clip = clip;
        this.line = line;
    }

    public String face() { return face; }
    /** The clip it plays with the face, or null. */
    public YukkuriAction clip() { return clip; }
    /** The dialogue event it speaks, or the empty string when it stays wordless. */
    public String line() { return line; }

    public static WaitAnswer of(Temperament t) {
        if (t.is(Gate.ALOOF)) return SHRUG_WAIT;
        if (t.is(Gate.ATTACHED) || t.is(Gate.TIMID)) return TEARY_WAIT;
        return t.is(Gate.BOLDISH) ? PUFF_WAIT : TEARY_WAIT;
    }
}
