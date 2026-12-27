package io.github.longshou.mcyukkuri.settlement;

import java.util.Comparator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java chunk-bucketed coordinate index for loaded shelter cores.
 * Stores references only (no copied cavity state); iteration and tie-breaking match BlockPos.betweenClosed (x fastest, then y, then z).
 */
final class ShelterGrid<T> {
    @FunctionalInterface interface ChunkLookup<C> { C get(int cx, int cz); }
    @FunctionalInterface interface EntryMatch<C, T> { boolean test(C chunk, T value); }

    private static final class Entry<T> {
        final int x, y, z;
        T value;
        Entry(int x, int y, int z, T value) { this.x = x; this.y = y; this.z = z; this.value = value; }
    }

    private final Map<Long, List<Entry<T>>> chunks = new HashMap<>();

    void put(int x, int y, int z, T value) {
        var bucket = chunks.computeIfAbsent(chunkKey(x >> 4, z >> 4), key -> new ArrayList<>(2));
        for (int i = 0, n = bucket.size(); i < n; i++) {
            var entry = bucket.get(i);
            if (entry.x == x && entry.y == y && entry.z == z) {
                entry.value = value;
                return;
            }
        }
        bucket.add(new Entry<>(x, y, z, value));
    }

    boolean remove(int x, int y, int z, T value) {
        long key = chunkKey(x >> 4, z >> 4);
        var bucket = chunks.get(key);
        if (bucket == null) return false;
        for (int i = 0, n = bucket.size(); i < n; i++) {
            var entry = bucket.get(i);
            // A late removal callback from an old core must not remove its replacement.
            if (entry.x == x && entry.y == y && entry.z == z && entry.value == value) {
                int last = n - 1;
                if (i != last) bucket.set(i, bucket.get(last));
                bucket.remove(last);
                if (bucket.isEmpty()) chunks.remove(key);
                return true;
            }
        }
        return false;
    }

    boolean isEmpty() { return chunks.isEmpty(); }

    <C> T findFirst(int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
            ChunkLookup<C> chunkLookup, EntryMatch<C, T> match) {
        if (chunks.isEmpty()) return null;
        Entry<T> best = null;
        for (int cz = minZ >> 4, endZ = maxZ >> 4; cz <= endZ; cz++) {
            for (int cx = minX >> 4, endX = maxX >> 4; cx <= endX; cx++) {
                var bucket = chunks.get(chunkKey(cx, cz));
                if (bucket == null) continue;
                C chunk = chunkLookup.get(cx, cz);
                if (chunk == null) continue;
                for (int i = 0, n = bucket.size(); i < n; i++) {
                    var entry = bucket.get(i);
                    if (entry.x < minX || entry.x > maxX || entry.y < minY || entry.y > maxY
                            || entry.z < minZ || entry.z > maxZ) continue;
                    if (best != null && !earlier(entry, best)) continue;
                    if (match.test(chunk, entry.value)) best = entry;
                }
            }
        }
        return best == null ? null : best.value;
    }

    <C> List<T> within(int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
            ChunkLookup<C> chunkLookup, EntryMatch<C, T> match, Comparator<? super T> order) {
        if (chunks.isEmpty()) return List.of();
        List<T> result = null;
        for (int cz = minZ >> 4, endZ = maxZ >> 4; cz <= endZ; cz++) {
            for (int cx = minX >> 4, endX = maxX >> 4; cx <= endX; cx++) {
                var bucket = chunks.get(chunkKey(cx, cz));
                if (bucket == null) continue;
                C chunk = chunkLookup.get(cx, cz);
                if (chunk == null) continue;
                for (int i = 0, n = bucket.size(); i < n; i++) {
                    var entry = bucket.get(i);
                    if (entry.x < minX || entry.x > maxX || entry.y < minY || entry.y > maxY
                            || entry.z < minZ || entry.z > maxZ) continue;
                    if (match.test(chunk, entry.value)) {
                        if (result == null) result = new ArrayList<>();
                        result.add(entry.value);
                    }
                }
            }
        }
        if (result == null) return List.of();
        result.sort(order);
        return List.copyOf(result);
    }

    private static <T> boolean earlier(Entry<T> a, Entry<T> b) {
        return a.z < b.z || (a.z == b.z && (a.y < b.y || (a.y == b.y && a.x < b.x)));
    }

    private static long chunkKey(int cx, int cz) { return ((long) cx << 32) | (cz & 0xffffffffL); }
}
