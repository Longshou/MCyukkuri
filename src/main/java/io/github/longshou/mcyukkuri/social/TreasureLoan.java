package io.github.longshou.mcyukkuri.social;

import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/** Whose kept treasure a mouth carries for play: the one record of it while it is lent, which changes only who carries it. */
final class TreasureLoan {
    /** The owner, and the display it was taken from with the place that lay (both unknown after a reload). */
    record Lent(UUID owner, UUID display, Vec3 lay) {}

    private Lent lent;

    void lend(UUID owner, UUID display, Vec3 lay) { lent = new Lent(owner, display, lay); }
    UUID owner() { return lent == null ? null : lent.owner(); }

    /**
     * The mouth tries to let the thing go: {@code laid} when it went down as the owner's again, {@code forced} when the mouth has to be
     * empty regardless. A floor that refuses it leaves the loan standing. Returns what the owner has now lost, or null.
     */
    Lent letGo(boolean laid, boolean forced) {
        if (!laid && !forced) return null;
        var lost = laid ? null : lent;
        lent = null;
        return lost;
    }

    /** The thing left this mouth some other way (snatched, gone with the remains): what the owner has lost, or null. */
    Lent lose() { return letGo(false, true); }
}
