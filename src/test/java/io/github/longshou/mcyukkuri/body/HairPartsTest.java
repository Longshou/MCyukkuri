package io.github.longshou.mcyukkuri.body;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HairPartsTest {
    @Test void aCutTakesTheWholeSideLockOfItsSideAndNoOther() {
        for (String part : new String[]{"side_hair_1", "tied_lock_1", "lock_tip_1", "cuff_1", "cuff_hem_1", "cuff_top_1_house_fit_0", "bean_braid_tie_1"}) {
            assertEquals(4 | 2, HairParts.lossMask(part, 7, false), part);
            assertEquals(4 | 1, HairParts.lossMask(part.replace("_1", "_-1"), -7, false), part);
        }
        assertEquals(4 | 2, HairParts.lossMask("forehead_root_right", 5, false));
        assertEquals(0, HairParts.lossMask("bow_outer_1", 7, false));
        assertEquals(0, HairParts.lossMask("rounded_body_surface", 0, false));
    }
}
