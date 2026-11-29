package io.github.longshou.mcyukkuri.pet.rules;

/**
 * What the owner has really perceived of a pet's secret, without the pet knowing: it never changes the pet's own belief, it only makes the
 * owner's questions hit ({@link Interrogation}). Each is recorded from the owner's own perception (the shared senses layer), never from the
 * world's truth.
 */
public enum OwnerEvidence {
    /** The owner heard the act (the song, the splash) without the pet seeing the owner. */
    HEARD_ACT,
    /** The owner saw the act from where the pet did not see the owner. */
    SAW_SECRET_ACT,
    /** The owner saw the pet's guilty behaviour after the act. */
    SAW_AFTERMATH,
    /** The owner heard the pet mutter or blurt its secret. */
    HEARD_MUTTER
}
