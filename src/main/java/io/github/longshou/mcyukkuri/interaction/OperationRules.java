package io.github.longshou.mcyukkuri.interaction;

/**
 * Pure decision rules for physical restraint holds, table/pin ownership consistency, and sedation preservation during contact.
 */
final class OperationRules {
    /** Physical restraints stay held through fright and stray damage; only unheld poses break off. */
    static boolean keptThroughInterrupt(boolean restrained) { return restrained; }

    /** Automatic table unstrapping (need, danger, staff unreachable) skips pinned bodies so table occupancy stays honest. */
    static boolean autoUnstraps(boolean pinned) { return !pinned; }

    /** Manual empty-hand table unstrap asks to pull the pin first while pinned. */
    static boolean allowsManualTableUnstrap(boolean pinned) { return !pinned; }

    /** Drug sleep stays limp and uninterrupted through physical handling; normal sleepers and awake bodies still settle life state. */
    static boolean interruptsLifeOnContact(boolean drugAsleep) { return !drugAsleep; }

    private OperationRules() {}
}
