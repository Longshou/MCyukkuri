package io.github.longshou.mcyukkuri.command;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Pure-Java tests for ServerDataCache (used by PlaygroundFields). */
class ServerDataCacheTest {
    @Test void cachesHitAndNegativeHitPerServerInstance() {
        var cache = new ServerDataCache<Object, Object>();
        var s1 = new Object();
        var s2 = new Object();
        var d1 = new Object();
        var d2 = new Object();

        assertSame(ServerDataCache.MISS, cache.probe(s1));
        cache.putAbsent(s1);
        assertNull(cache.probe(s1));
        assertSame(ServerDataCache.MISS, cache.probe(s2));

        // Registering data on s1 immediately supersedes cached absence.
        cache.put(s1, d1);
        assertSame(d1, cache.probe(s1));
        assertSame(ServerDataCache.MISS, cache.probe(s2));

        // New server replaces old entry cleanly.
        cache.put(s2, d2);
        assertSame(d2, cache.probe(s2));
        assertSame(ServerDataCache.MISS, cache.probe(s1));

        cache.clear();
        assertSame(ServerDataCache.MISS, cache.probe(s2));
    }

    @Test void repeatedReplacementNeverRetainsStaleValue() {
        var cache = new ServerDataCache<Object, String>();
        var server = new Object();
        cache.put(server, "first");
        assertEquals("first", cache.probe(server));
        cache.put(server, "second");
        assertEquals("second", cache.probe(server));
        cache.putAbsent(server);
        assertNull(cache.probe(server));
    }
}
