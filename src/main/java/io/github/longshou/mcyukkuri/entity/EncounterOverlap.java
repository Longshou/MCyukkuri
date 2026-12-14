package io.github.longshou.mcyukkuri.entity;

/**
 * Overlap of the two bodies during an encounter's ordinary pass, as plain state: a body standing on the other's place is first
 * given one visible reseat (the yielder walks to the next place behind it); a second overlap after that ends the encounter as
 * stuck. Ticks without overlap reset the run; the reseat is given once per encounter.
 */
final class EncounterOverlap {
    enum Step { NONE, RESEAT, STUCK }
    private int overlap;
    private boolean reseated, overlapped;

    /** One tick of the pass: {@code intersecting} says the two bodies' boxes overlap this tick; {@code stuck} is the run length. */
    Step tick(boolean intersecting, int stuck) {
        overlap = intersecting ? overlap + 1 : 0;
        if (overlap < stuck) return Step.NONE;
        overlap = 0;
        if (reseated) { overlapped = true; return Step.STUCK; }
        reseated = true;
        return Step.RESEAT;
    }

    boolean overlapped() { return overlapped; }
}
