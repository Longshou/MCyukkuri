package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MigrationBalanceGriefTest {
    @Test void buriedGriefPushesPastThresholdAndBlocksOnColdOrNewborn() {
        var normal = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                0f, 0f, 0f, 0f, 0f, 0f, 0f, false,
                0f, 3, 0f, 0, false, 0, 0, 0, false, false,
                2.0f, true, false, false, false,
                0, 3, false, false, false,
                50, 50, 50, 1.0,
                1.85f, false), 1);
        assertTrue(normal.leave(), "grief should push household to migrate: " + normal.text());
        assertEquals("deaths", normal.main());
        assertEquals("", normal.blockedReason());

        var withNewborn = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                0f, 0f, 0f, 0f, 0f, 0f, 0f, false,
                0f, 3, 0f, 0, false, 0, 0, 0, false, false,
                2.0f, true, true, false, false,
                0, 3, false, false, false,
                50, 50, 50, 1.0,
                1.85f, false), 1);
        assertFalse(withNewborn.leave());
        assertEquals("newborn", withNewborn.blockedReason());

        var freezing = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                0f, 0f, 0f, 0f, 0f, 0f, 0f, false,
                0f, 3, 0f, 0, false, 0, 0, 0, false, false,
                2.0f, true, false, true, true,
                0, 3, false, false, false,
                50, 50, 50, 1.0,
                1.85f, true), 1);
        assertFalse(freezing.leave());
        assertEquals("deadly_cold", freezing.blockedReason());

        // Predator + famine emergency still overrides grief-only wait!
        var emergency = MigrationBalance.evaluate(MigrationBalance.Inputs.of(
                0f, 0f, 0f, 0f, 0f, 0f, 1.0f, false,
                0f, 3, 0f, 0, false, 2, 2, 2, false, false,
                0.5f, false, true, false, false,
                0, 3, false, false, false,
                50, 50, 50, 0.5,
                0.2f, false), 0);
        assertTrue(emergency.leave(), "emergency should override newborn hold: " + emergency.text());
        assertEquals("famine", emergency.main());
    }
}
