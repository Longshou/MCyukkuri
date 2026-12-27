package io.github.longshou.mcyukkuri.settlement;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Side-by-side tests comparing the previous 11x11 brute-force scan against ShelterGrid. */
class ShelterGridTest {
    private record Cell(int x, int y, int z) {}

    private static final class FakeBurrow {
        final String id;
        final boolean burrow;
        final Cell core;
        final Set<Cell> cells = new HashSet<>();
        boolean removed;

        FakeBurrow(String id, boolean burrow, Cell core, Cell... extra) {
            this.id = id;
            this.burrow = burrow;
            this.core = core;
            cells.add(core);
            for (var c : extra) cells.add(c);
        }

        boolean contains(Cell target) { return cells.contains(target); }
    }

    private static FakeBurrow oldScan(Map<Cell, FakeBurrow> world, Set<Long> loadedChunks, Cell target, int radius) {
        for (int z = target.z - radius; z <= target.z + radius; z++) {
            for (int x = target.x - radius; x <= target.x + radius; x++) {
                if (!loadedChunks.contains(chunkKey(x >> 4, z >> 4))) continue;
                var home = world.get(new Cell(x, target.y, z));
                if (home != null && !home.removed && home.burrow && home.contains(target)) return home;
            }
        }
        return null;
    }

    private static FakeBurrow newLookup(ShelterGrid<FakeBurrow> grid, Set<Long> loadedChunks, Cell target, int radius) {
        return grid.findFirst(target.x - radius, target.y, target.z - radius,
                target.x + radius, target.y, target.z + radius,
                (cx, cz) -> loadedChunks.contains(chunkKey(cx, cz)) ? Boolean.TRUE : null,
                (loaded, home) -> !home.removed && home.burrow && home.contains(target));
    }

    private static long chunkKey(int cx, int cz) { return ((long) cx << 32) | (cz & 0xffffffffL); }

    @Test void burrowWithOneBlockChangedMatchesBruteForceImmediately() {
        var world = new HashMap<Cell, FakeBurrow>();
        var grid = new ShelterGrid<FakeBurrow>();
        var loaded = new HashSet<Long>();
        loaded.add(chunkKey(0, 0));
        loaded.add(chunkKey(-1, 0));

        var core = new Cell(0, 64, 0);
        var bedA = new Cell(-1, 64, 0);
        var bedB = new Cell(-2, 64, 0);
        var burrow = new FakeBurrow("b1", true, core, bedA, bedB);
        world.put(core, burrow);
        grid.put(core.x, core.y, core.z, burrow);

        assertSame(burrow, newLookup(grid, loaded, bedB, 5));
        assertSame(oldScan(world, loaded, bedB, 5), newLookup(grid, loaded, bedB, 5));

        // Break/lose one bed block inside the burrow: query reflects it immediately with no stale cache.
        burrow.cells.remove(bedB);
        assertNull(newLookup(grid, loaded, bedB, 5));
        assertSame(oldScan(world, loaded, bedB, 5), newLookup(grid, loaded, bedB, 5));
        assertSame(burrow, newLookup(grid, loaded, bedA, 5));

        // Add one enlarged bed cell across the chunk boundary.
        var enlarged = new Cell(-3, 64, 1);
        burrow.cells.add(enlarged);
        assertSame(burrow, newLookup(grid, loaded, enlarged, 5));
        assertSame(oldScan(world, loaded, enlarged, 5), newLookup(grid, loaded, enlarged, 5));

        // Unload the core's chunk: must no longer match.
        loaded.remove(chunkKey(0, 0));
        assertNull(newLookup(grid, loaded, bedA, 5));
        assertSame(oldScan(world, loaded, bedA, 5), newLookup(grid, loaded, bedA, 5));
    }

    @Test void replacingCoreIgnoresLateUnregisterOfOldCoreAndPreservesTieBreak() {
        var world = new HashMap<Cell, FakeBurrow>();
        var grid = new ShelterGrid<FakeBurrow>();
        var loaded = new HashSet<Long>();
        for (int cz = -2; cz <= 2; cz++) for (int cx = -2; cx <= 2; cx++) loaded.add(chunkKey(cx, cz));

        var pos = new Cell(-1, 64, 15);
        var target = new Cell(0, 64, 16);
        var oldCore = new FakeBurrow("old", true, pos, target);
        var newCore = new FakeBurrow("new", true, pos, target);
        world.put(pos, oldCore);
        grid.put(pos.x, pos.y, pos.z, oldCore);
        world.put(pos, newCore);
        grid.put(pos.x, pos.y, pos.z, newCore);
        // Late callback from old core must not evict newCore.
        assertFalse(grid.remove(pos.x, pos.y, pos.z, oldCore));
        assertSame(newCore, newLookup(grid, loaded, target, 5));

        // Two overlapping burrows across a chunk boundary: smallest z, then x wins.
        var earlierPos = new Cell(2, 64, 14);
        var earlier = new FakeBurrow("earlier", true, earlierPos, target);
        world.put(earlierPos, earlier);
        grid.put(earlierPos.x, earlierPos.y, earlierPos.z, earlier);
        assertSame(earlier, newLookup(grid, loaded, target, 5));
        assertSame(oldScan(world, loaded, target, 5), newLookup(grid, loaded, target, 5));

        // Break the shared cell inside the earlier burrow: fallback immediately selects newCore.
        earlier.cells.remove(target);
        assertSame(newCore, newLookup(grid, loaded, target, 5));
        assertSame(oldScan(world, loaded, target, 5), newLookup(grid, loaded, target, 5));

        assertTrue(grid.remove(pos.x, pos.y, pos.z, newCore));
        assertTrue(grid.remove(earlierPos.x, earlierPos.y, earlierPos.z, earlier));
        assertTrue(grid.isEmpty());
    }

    @Test void randomizedPlaceMutateRemoveMatchesBruteForceAndWithinOrder() {
        var rng = new Random(20261228L);
        var world = new HashMap<Cell, FakeBurrow>();
        var grid = new ShelterGrid<FakeBurrow>();
        var loaded = new HashSet<Long>();
        for (int cz = -2; cz <= 2; cz++) for (int cx = -2; cx <= 2; cx++)
            if (rng.nextInt(5) != 0) loaded.add(chunkKey(cx, cz));

        for (int step = 0; step < 300; step++) {
            int cx = rng.nextInt(33) - 16;
            int cy = 63 + rng.nextInt(3);
            int cz = rng.nextInt(33) - 16;
            var core = new Cell(cx, cy, cz);
            int action = rng.nextInt(3);
            if (action == 0) {
                var b = new FakeBurrow("s" + step, rng.nextInt(4) != 0, core);
                for (int k = 0; k < 4; k++)
                    b.cells.add(new Cell(cx + rng.nextInt(7) - 3, cy, cz + rng.nextInt(7) - 3));
                world.put(core, b);
                grid.put(cx, cy, cz, b);
            } else if (action == 1) {
                var old = world.remove(core);
                if (old != null) grid.remove(cx, cy, cz, old);
            } else {
                var existing = world.get(core);
                if (existing != null) existing.cells.add(new Cell(cx + rng.nextInt(5) - 2, cy, cz + rng.nextInt(5) - 2));
            }
            var q = new Cell(rng.nextInt(33) - 16, 63 + rng.nextInt(3), rng.nextInt(33) - 16);
            assertSame(oldScan(world, loaded, q, 5), newLookup(grid, loaded, q, 5), "step=" + step);
        }

        var ordered = grid.within(-16, 63, -16, 16, 65, 16,
                (x, z) -> loaded.contains(chunkKey(x, z)) ? Boolean.TRUE : null,
                (l, b) -> true,
                Comparator.comparingInt((FakeBurrow b) -> b.core.z)
                        .thenComparingInt(b -> b.core.y)
                        .thenComparingInt(b -> b.core.x));
        for (int i = 1; i < ordered.size(); i++) {
            var a = ordered.get(i - 1).core;
            var b = ordered.get(i).core;
            assertTrue(a.z < b.z || (a.z == b.z && (a.y < b.y || (a.y == b.y && a.x < b.x))));
        }
    }
}
