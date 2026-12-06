package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;

/**
 * How a young her full hull leaves on the bank answers her "wait here" (it is told to wait, not driven out): by its own temperament.
 * The composed wait with an ordinary calm smile, no tears; the attached, the gentle and the timid nod through tears and say they will
 * wait; the bold puff their cheeks at the hat, wanting to go but staying; the aloof flick away with a {@code hmph} and no tears. Left
 * behind again, each says more: the calm one repeats its promise, the teary one asks her to come back, the bold one complains it wants
 * to ride too, the aloof one says it stopped hoping. Pure, so each branch is unit-tested.
 */
public enum WaitAnswer {
    /** A calm nod and the same soft "I'll wait", an ordinary face and no tears; again: the same promise, held calmly. */
    CALM_WAIT("closed_smile", null, "wait_family", "wait_again_calm"),
    /** Teary nod and a soft "I'll wait"; again: "wait again? come back soon". */
    TEARY_WAIT("teary", null, "wait_family", "wait_again_teary"),
    /** Puffed cheeks at the hat, no line; again: it complains it wants to ride too. */
    PUFF_WAIT("puff_teary", YukkuriAction.PUFF, "", "wait_again_puff"),
    /** A flick away and a hmph, never a tear and no line; again: it says it does not care any more. */
    SHRUG_WAIT("hmph", YukkuriAction.MOOD_FLICK, "", "wait_again_shrug");

    private final String face, line, again;
    private final YukkuriAction clip;

    WaitAnswer(String face, YukkuriAction clip, String line, String again) {
        this.face = face;
        this.clip = clip;
        this.line = line;
        this.again = again;
    }

    public String face() { return face; }
    /** The clip it plays with the face, or null. */
    public YukkuriAction clip() { return clip; }
    /** The dialogue event it speaks the first time it is left, or the empty string when it stays wordless. */
    public String line() { return line; }
    /** The dialogue event it speaks when it is left ashore again (the second time on). */
    public String again() { return again; }

    public static WaitAnswer of(Temperament t) {
        if (t.is(Gate.ALOOF)) return SHRUG_WAIT;
        if (t.is(Gate.COMPOSED) && !t.is(Gate.TIMID)) return CALM_WAIT;
        if (t.is(Gate.ATTACHED) || t.is(Gate.TIMID)) return TEARY_WAIT;
        return t.is(Gate.BOLDISH) ? PUFF_WAIT : TEARY_WAIT;
    }
}
