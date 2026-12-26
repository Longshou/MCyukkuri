package io.github.longshou.mcyukkuri.subspecies;

import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SubspeciesLineageTest {
    @Test void assistedAquaticMarisaAndTwoAquaticParentsStayAquatic() {
        assertTrue(SubspeciesRules.guaranteedAquatic(YukkuriVariant.MARISA, true, false, false));
        assertTrue(SubspeciesRules.guaranteedAquatic(YukkuriVariant.MARISA, true, true, true));
        assertFalse(SubspeciesRules.guaranteedAquatic(YukkuriVariant.MARISA, true, true, false));
        assertFalse(SubspeciesRules.guaranteedAquatic(YukkuriVariant.MARISA, false, false, false));
        assertFalse(SubspeciesRules.guaranteedAquatic(YukkuriVariant.REIMU, true, false, false));
    }
}
