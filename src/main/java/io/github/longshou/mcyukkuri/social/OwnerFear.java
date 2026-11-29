package io.github.longshou.mcyukkuri.social;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * The one owner-fear weight of a pet: how tightly it is bound to its keeper and how much it dreads that keeper, as continuous values
 * whose intervals every owner-facing reaction reads (greeting wariness, give-way awe, refuge, scold answer, struck stance). Pure; the
 * entity reads are {@link SocialDisposition#ownerTie(io.github.longshou.mcyukkuri.entity.YukkuriEntity)} and
 * {@link SocialDisposition#ownerDread(io.github.longshou.mcyukkuri.entity.YukkuriEntity, java.util.UUID)}.
 */
public final class OwnerFear {
    /** Below this dread the owner is still a refuge; above it a frightened pet looks elsewhere (fear about 26 of an unbound pet, about 35 of a bound one). */
    public static final double REFUGE_DREAD = .30;
    /** From this dread a scolded pet shrinks and trembles where it stands instead of walking up to the owner's face (fear about 18-21). */
    public static final double SHRINK_DREAD = .12;
    /** From this dread a scolded or struck pet freezes and pleads instead of shrinking (fear about 41-56). */
    public static final double PLEAD_DREAD = .60;

    private OwnerFear() {}

    /** How tightly a pet is bound to its keeper, 0-1: its attachment and its trained obedience. */
    public static double tie(int attachment, int obedience) {
        return .5 * ramp(attachment, 20, 80) + .5 * ramp(obedience, 20, 90);
    }

    /**
     * How much a pet dreads its owner, 0-1: its fear of that owner (continuous over 12-60), softened by the tie, so a clinging, obedient
     * pet still looks to a keeper it is a little afraid of while a loose, wary one does not.
     */
    public static double dread(int fear, double tie) {
        return Math.clamp(ramp(fear, 12, 60) * (1 - .35 * tie), 0, 1);
    }
}
