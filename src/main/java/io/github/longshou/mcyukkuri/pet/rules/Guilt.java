package io.github.longshou.mcyukkuri.pet.rules;

import java.util.EnumSet;

/**
 * One pet's record of its secret: the {@link GuiltState}, what the owner has really perceived ({@link OwnerEvidence}) and whether the
 * pet lied when asked. Pure; {@link Conscience} owns one and feeds it the pet's and the owner's perceptions.
 */
final class Guilt {
    /** Fifteen seconds: how long a denial stands before the pet is just a pet with a secret again. */
    static final int SUSPICION_TICKS = 300;

    private GuiltState state = GuiltState.NONE;
    private boolean lied;
    private long suspectedUntil;
    private final EnumSet<OwnerEvidence> evidence = EnumSet.noneOf(OwnerEvidence.class);

    /** The state at {@code now}: a denial that nobody pressed within its window lapses back to a secret. */
    GuiltState state(long now) {
        if (state == GuiltState.SUSPECTED && now >= suspectedUntil) {
            state = GuiltState.SECRET;
            lied = false;
        }
        return state;
    }

    boolean lied() { return state == GuiltState.SUSPECTED && lied; }

    /** A rule was broken: a new secret with nothing perceived by the owner yet. */
    void breach() {
        state = GuiltState.SECRET;
        lied = false;
        evidence.clear();
    }

    /** Records what the owner perceived; true when it is new. Only a pet with a secret can be held to one. */
    boolean perceived(OwnerEvidence found, long now) {
        var current = state(now);
        return (current == GuiltState.SECRET || current == GuiltState.SUSPECTED) && evidence.add(found);
    }

    boolean hasEvidence() { return !evidence.isEmpty(); }

    int mask() {
        int mask = 0;
        for (var found : evidence) mask |= 1 << found.ordinal();
        return mask;
    }

    /** The owner questioned the pet and it denied (with a lie when it made up a reason). Only a secret can be denied. */
    void suspect(boolean madeUp, long now) {
        var current = state(now);
        if (current != GuiltState.SECRET && current != GuiltState.SUSPECTED) return;
        state = GuiltState.SUSPECTED;
        lied = madeUp;
        suspectedUntil = now + SUSPICION_TICKS;
    }

    /** The owner dropped the matter: the pet is left with its secret. */
    void letGo(long now) {
        if (state(now) == GuiltState.SUSPECTED) {
            state = GuiltState.SECRET;
            lied = false;
        }
    }

    /** The pet perceived that it is found out (or owned up). */
    void expose() {
        state = GuiltState.EXPOSED;
        lied = false;
    }

    void clear() {
        state = GuiltState.NONE;
        lied = false;
        evidence.clear();
    }

    /** What is saved: a denial is runtime-only, so it is kept as the secret it was about. */
    GuiltState saved() { return state == GuiltState.SUSPECTED ? GuiltState.SECRET : state; }

    void restore(GuiltState saved, int mask) {
        clear();
        state = saved;
        for (var found : OwnerEvidence.values()) if ((mask & 1 << found.ordinal()) != 0) evidence.add(found);
    }
}
