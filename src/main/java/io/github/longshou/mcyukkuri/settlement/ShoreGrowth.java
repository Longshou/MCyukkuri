package io.github.longshou.mcyukkuri.settlement;

import java.util.function.IntPredicate;

/** Where a land plant counts as growing by the water (pure geometry; {@link Diet#grows}). */
final class ShoreGrowth {
    /** How far (blocks) from the water a land plant still grows by it. */
    private static final int SHORE = 3;

    private ShoreGrowth() {}

    interface Water { boolean at(int dx, int dy, int dz); }

    /** Whether there is water within reach of the plant's foot, level with it or up to two under (a bank one block high). */
    static boolean byWater(Water water) {
        for (int dx = -SHORE; dx <= SHORE; dx++) for (int dy = -2; dy <= 0; dy++) for (int dz = -SHORE; dz <= SHORE; dz++)
            if (water.at(dx, dy, dz)) return true;
        return false;
    }

    /** The second segment of a cane of any height: {@code cane} tells whether the cell so many below the bite is cane. */
    static boolean caneShoot(IntPredicate cane) { return cane.test(1) && !cane.test(2); }
}
