package io.github.longshou.mcyukkuri.pet.rules;

/**
 * What the pet itself knows about a rule it broke. NONE: nothing on record. SECRET: it broke the rule and has not perceived that the owner
 * knows. SUSPECTED: the owner questioned it and it denied (a short runtime window, never saved). EXPOSED: it perceived the owner
 * catch it, or owned up. Only the pet's own senses (the owner's face turned to it, the owner's hand or voice on it) move it to EXPOSED;
 * what the owner heard or saw behind its back is {@link OwnerEvidence}, not a change of this state.
 */
public enum GuiltState { NONE, SECRET, SUSPECTED, EXPOSED }
