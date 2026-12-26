package io.github.longshou.mcyukkuri.aquatic;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AshorePickTest {
    @Test void baseSkipEntriesDoNotExhaustTheNewCandidateBudget() {
        var skip = new HashSet<String>(Set.of("s0", "s1", "s2"));
        var pool = List.of("s3", "s4", "s5");
        var picked = WatersKeys.pickNew(skip, 3,
                seen -> pool.stream().filter(p -> !seen.contains(p)).findFirst().orElse(null),
                stand -> "s5".equals(stand) ? stand : null);
        assertEquals("s5", picked);
        assertEquals(6, skip.size());
    }

    @Test void stopsAfterLimitNewCandidates() {
        var skip = new HashSet<String>(Set.of("s0", "s1", "s2"));
        var pool = List.of("s3", "s4", "s5", "s6");
        int[] tried = {0};
        var picked = WatersKeys.pickNew(skip, 3,
                seen -> pool.stream().filter(p -> !seen.contains(p)).findFirst().orElse(null),
                stand -> { tried[0]++; return "s6".equals(stand) ? stand : null; });
        assertNull(picked);
        assertEquals(3, tried[0]);
    }
}
