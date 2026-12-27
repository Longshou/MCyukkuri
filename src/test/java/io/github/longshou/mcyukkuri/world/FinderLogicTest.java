package io.github.longshou.mcyukkuri.world;

import io.github.longshou.mcyukkuri.world.FinderLogic.Entry;
import io.github.longshou.mcyukkuri.world.FinderLogic.Filter;
import io.github.longshou.mcyukkuri.world.FinderLogic.LivingForm;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinderLogicTest {
    private static Entry entry(String key, LivingForm form, boolean leader, boolean generated,
                               boolean aquatic, int count, List<String> species, List<String> subs, int x, int z) {
        return new Entry(key, form, leader, generated, aquatic, count, species, subs, x, 64, z);
    }

    @Test void selectsAndSortsNearestWithinRange() {
        var near = entry("fam1", LivingForm.FAMILY, false, true, false, 4, List.of("marisa"), List.of(), 100, 0);
        var far = entry("band1", LivingForm.BAND, false, true, false, 6, List.of("reimu"), List.of(), 300, 0);
        var out = entry("tooFar", LivingForm.VILLAGE, false, true, false, 12, List.of("reimu"), List.of(), 501, 0);

        var result = FinderLogic.select(List.of(far, out, near, near), Filter.ANY, 0, 0, 500);
        assertEquals(List.of("fam1", "band1"), result.stream().map(Entry::key).toList());
    }

    @Test void combinesSpeciesSubspeciesAndLivingFormFilters() {
        var aquaFam = entry("aqua", LivingForm.AQUATIC, false, true, true, 3,
                List.of("marisa"), List.of("aquatic_marisa"), 80, 0);
        var landMarisa = entry("landM", LivingForm.FAMILY, false, true, false, 4,
                List.of("marisa", "reimu"), List.of(), 60, 0);
        var villageUnled = entry("v0", LivingForm.VILLAGE, false, true, false, 10,
                List.of("reimu"), List.of(), 120, 0);
        var villageLed = entry("v1", LivingForm.VILLAGE_LED, true, true, false, 14,
                List.of("reimu", "patchouli"), List.of(), 150, 0);
        var caveLed = entry("c1", LivingForm.CAVE, true, true, false, 18,
                List.of("alice"), List.of(), 180, 0);
        var ungenBand = entry("u1", LivingForm.BAND, false, false, false, 0, List.of(), List.of(), 220, 0);
        var bandits = entry("b1", LivingForm.BANDITS, false, true, false, 3, List.of("chen"), List.of(), 90, 0);
        var pred = entry("p1", LivingForm.PREDATOR_NEST, false, true, false, 1, List.of("remilia"), List.of(), 140, 0);
        var all = List.of(aquaFam, landMarisa, villageUnled, villageLed, caveLed, ungenBand, bandits, pred);

        assertEquals(List.of("v0", "v1", "c1", "u1", "b1").stream()
                        .sorted().toList(),
                FinderLogic.select(all, new Filter("", "", LivingForm.SETTLEMENT), 0, 0, 500)
                        .stream().map(Entry::key).sorted().toList());
        assertEquals(List.of("v0", "v1"),
                FinderLogic.select(all, new Filter("", "", LivingForm.VILLAGE), 0, 0, 500)
                        .stream().map(Entry::key).toList());
        assertEquals(List.of("v1", "c1"),
                FinderLogic.select(all, new Filter("", "", LivingForm.VILLAGE_LED), 0, 0, 500)
                        .stream().map(Entry::key).toList());
        assertEquals(List.of("aqua"),
                FinderLogic.select(all, new Filter("marisa", "aquatic_marisa", LivingForm.AQUATIC), 0, 0, 500)
                        .stream().map(Entry::key).toList());
        // Specific species filter hides ungenerated structures whose residents are not rolled yet.
        assertEquals(List.of("landM", "aqua"),
                FinderLogic.select(all, new Filter("marisa", "", LivingForm.ANY), 0, 0, 500)
                        .stream().map(Entry::key).toList());
        assertEquals(List.of("b1"),
                FinderLogic.select(all, new Filter("", "", LivingForm.BANDITS), 0, 0, 500)
                        .stream().map(Entry::key).toList());
        assertEquals(List.of("p1"),
                FinderLogic.select(all, new Filter("", "", LivingForm.PREDATOR_NEST), 0, 0, 500)
                        .stream().map(Entry::key).toList());
    }

    @Test void cyclesNextAndNeverRepeatsDeadPlace() {
        var a = entry("a", LivingForm.FAMILY, false, true, false, 3, List.of("reimu"), List.of(), 50, 0);
        var b = entry("b", LivingForm.FAMILY, false, true, false, 3, List.of("marisa"), List.of(), 100, 0);
        var c = entry("c", LivingForm.FAMILY, false, true, false, 3, List.of("chen"), List.of(), 150, 0);
        var sorted = List.of(a, b, c);

        assertEquals("b", FinderLogic.next(sorted, "a", Set.of()).key());
        assertEquals("c", FinderLogic.next(sorted, "b", Set.of()).key());
        assertEquals("a", FinderLogic.next(sorted, "c", Set.of()).key());
        // Dead "a" is skipped both by chooseOrNearest and by next.
        assertEquals("b", FinderLogic.chooseOrNearest(sorted, "a", Set.of("a")).key());
        assertEquals("c", FinderLogic.next(sorted, "b", Set.of("a")).key());
        assertNull(FinderLogic.next(sorted, "a", Set.of("a", "b", "c")));
        // Current key died between clicks: advance cleanly to the first live entry.
        assertEquals("b", FinderLogic.next(sorted, "a", Set.of("a")).key());
    }

    @Test void directionWordsAndRoundingMatchMinecraftAxes() {
        assertEquals("east", FinderLogic.directionKey(100, 0));
        assertEquals("southeast", FinderLogic.directionKey(100, 100));
        assertEquals("south", FinderLogic.directionKey(0, 100));
        assertEquals("southwest", FinderLogic.directionKey(-100, 100));
        assertEquals("west", FinderLogic.directionKey(-100, 0));
        assertEquals("northwest", FinderLogic.directionKey(-100, -100));
        assertEquals("north", FinderLogic.directionKey(0, -100));
        assertEquals("northeast", FinderLogic.directionKey(100, -100));

        assertTrue(FinderLogic.isNear(12));
        assertTrue(FinderLogic.isNear(16));
        assertFalse(FinderLogic.isNear(17));
        assertEquals(0, FinderLogic.roundedDistance(12));
        assertEquals(120, FinderLogic.roundedDistance(124));
        assertEquals(130, FinderLogic.roundedDistance(126));
    }

    @Test void skippedListDeduplicatesAndCapsLength() {
        List<String> keys = List.of();
        for (int i = 0; i < FinderLogic.MAX_SKIPPED_KEYS + 3; i++) {
            keys = FinderLogic.rememberSkipped(keys, "k" + i);
        }
        assertEquals(FinderLogic.MAX_SKIPPED_KEYS, keys.size());
        assertEquals("k3", keys.getFirst());
        assertEquals("k10", keys.getLast());
        var bumped = FinderLogic.rememberSkipped(keys, "k3");
        assertEquals(FinderLogic.MAX_SKIPPED_KEYS, bumped.size());
        assertEquals("k3", bumped.getLast());
    }

    @Test void needleAnglePointsAheadWhenFacingTarget() {
        // Facing south (+Z, yaw 0) with target south (+Z) -> angle 0.
        assertEquals(0.0, FinderLogic.needleAngle(0, 100, 0f), 1e-6);
        // Facing north (-Z, yaw 180) with target north (-Z) -> angle 0.
        assertEquals(0.0, FinderLogic.needleAngle(0, -100, 180f), 1e-6);
        // Facing east (+X, yaw 270) with target east (+X) -> angle 0.
        assertEquals(0.0, FinderLogic.needleAngle(100, 0, 270f), 1e-6);
        // Facing south (+Z, yaw 0) with target north (-Z) -> angle 0.5.
        assertEquals(0.5, FinderLogic.needleAngle(0, -100, 0f), 1e-6);
    }
}
