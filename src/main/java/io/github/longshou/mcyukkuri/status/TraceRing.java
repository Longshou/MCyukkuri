package io.github.longshou.mcyukkuri.status;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure in-memory sliding window of dense trace records and GameplayLog lines (no Minecraft imports, no disk writes).
 * Keeps the pre-window baseline of every actor whose delta records stay inside the window so snapshots are always readable.
 */
final class TraceRing {
    static final int SCHEMA = 1;
    static final int WINDOW_TICKS = 600;
    static final int TAIL_TICKS = 100;
    static final int MAX_RECORDS = 80_000;
    static final int MAX_LOGS = 4_000;
    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

    private record ActorKey(String dim, String uuid) {}
    record Entry(long tick, String dim, String uuid, String kind, JsonObject body, boolean full) {}
    record LogEntry(long tick, String dim, String uuid, String line) {}
    record Snapshot(long startTick, List<Entry> entries, List<String> logs) {}

    private final Deque<Entry> records = new ArrayDeque<>();
    private final Deque<LogEntry> logs = new ArrayDeque<>();
    private final Map<ActorKey, JsonObject> baseProfiles = new HashMap<>();
    private final Map<ActorKey, JsonObject> baseStates = new HashMap<>();
    private final Map<ActorKey, JsonObject> basePeople = new HashMap<>();

    void clear() {
        records.clear();
        logs.clear();
        baseProfiles.clear();
        baseStates.clear();
        basePeople.clear();
    }

    int recordCount() { return records.size(); }

    void add(long tick, String dim, String uuid, String kind, JsonObject body, boolean full) {
        records.addLast(new Entry(tick, dim, uuid, kind, body, full));
    }

    void addLog(long tick, String dim, String uuid, String line) {
        logs.addLast(new LogEntry(tick, dim, uuid, line));
    }

    void prune(long now) {
        long cutoff = now - WINDOW_TICKS;
        while (!records.isEmpty() && (records.peekFirst().tick() < cutoff || records.size() > MAX_RECORDS)) {
            evict(records.removeFirst());
        }
        while (!logs.isEmpty() && (logs.peekFirst().tick() < cutoff || logs.size() > MAX_LOGS)) {
            logs.removeFirst();
        }
    }

    private void evict(Entry old) {
        if (old.uuid() == null) return;
        var key = new ActorKey(old.dim(), old.uuid());
        switch (old.kind()) {
            case "pr" -> baseProfiles.put(key, old.body());
            case "st" -> {
                if (old.full()) baseStates.put(key, old.body().deepCopy());
                else mergeInto(baseStates.computeIfAbsent(key, ignored -> new JsonObject()), old.body());
            }
            case "pl" -> mergeInto(basePeople.computeIfAbsent(key, ignored -> new JsonObject()), old.body());
            case "life" -> {
                if (old.body().has("out")) {
                    baseProfiles.remove(key);
                    baseStates.remove(key);
                    basePeople.remove(key);
                }
            }
            default -> {}
        }
    }

    private static void mergeInto(JsonObject target, JsonObject delta) {
        for (String key : delta.keySet()) target.add(key, delta.get(key));
    }

    /**
     * Freezes the kept window for one dimension into a self-contained record list beginning with a {@code win} marker
     * and one baseline {@code pr}/{@code st}/{@code pl} for every actor whose kept slice does not start fresh.
     */
    Snapshot snapshot(long now, String dim, String winScene, String winField) {
        prune(now);
        var kept = new ArrayList<Entry>();
        for (var entry : records) if (entry.dim().equals(dim)) kept.add(entry);
        long startTick = kept.isEmpty() ? now : kept.getFirst().tick();

        var freshEnter = new HashSet<String>();
        var firstWasAny = new HashSet<String>();
        var seenSt = new HashSet<String>();
        var hasFullSt = new HashSet<String>();
        var hasPrBeforeSt = new HashSet<String>();
        var seenPl = new HashSet<String>();
        var hasNamedPl = new HashSet<String>();
        var actors = new LinkedHashSet<String>();
        for (var entry : kept) {
            String u = entry.uuid();
            if (u == null) continue;
            actors.add(u);
            if (firstWasAny.add(u) && entry.kind().equals("life") && entry.body().has("in")) {
                freshEnter.add(u);
                continue;
            }
            if (freshEnter.contains(u)) continue;
            switch (entry.kind()) {
                case "pr" -> {
                    if (!seenSt.contains(u)) hasPrBeforeSt.add(u);
                }
                case "st" -> {
                    if (seenSt.add(u) && entry.full()) hasFullSt.add(u);
                }
                case "pl" -> {
                    if (seenPl.add(u) && entry.body().has("name")) hasNamedPl.add(u);
                }
                default -> {}
            }
        }

        var out = new ArrayList<Entry>(kept.size() + actors.size() * 2 + 1);
        var winBody = new JsonObject();
        winBody.addProperty("scene", winScene);
        winBody.addProperty("field", winField);
        winBody.addProperty("start", startTick);
        out.add(new Entry(startTick, dim, null, "win", winBody, true));
        for (String u : actors) {
            if (freshEnter.contains(u)) continue;
            var key = new ActorKey(dim, u);
            var profile = baseProfiles.get(key);
            if (profile != null && !hasPrBeforeSt.contains(u)) out.add(new Entry(startTick, dim, u, "pr", profile.deepCopy(), true));
            var state = baseStates.get(key);
            if (state != null && !hasFullSt.contains(u)) out.add(new Entry(startTick, dim, u, "st", state.deepCopy(), true));
            var person = basePeople.get(key);
            if (person != null && !hasNamedPl.contains(u)) out.add(new Entry(startTick, dim, u, "pl", person.deepCopy(), true));
        }
        out.addAll(kept);

        var keptLogs = new ArrayList<String>();
        for (var entry : logs) if (entry.dim().equals(dim)) keptLogs.add(entry.line());
        return new Snapshot(startTick, out, keptLogs);
    }

    static JsonObject envelope(String run, long seq, long tick, String dim, String win, String uuid, String kind, JsonObject body) {
        var env = new JsonObject();
        env.addProperty("v", SCHEMA);
        env.addProperty("run", run);
        env.addProperty("seq", seq);
        env.addProperty("t", tick);
        env.addProperty("dim", dim);
        env.addProperty("win", win);
        env.addProperty("u", uuid);
        env.addProperty("k", kind);
        env.addProperty("src", "server");
        if (kind.equals("st")) env.add("st", body); // Keep velocity key v nested under st so schema v stays intact.
        else for (String key : body.keySet()) env.add(key, body.get(key));
        return env;
    }

    static String toJsonLine(String run, long seq, String win, Entry entry) {
        return GSON.toJson(envelope(run, seq, entry.tick(), entry.dim(), win, entry.uuid(), entry.kind(), entry.body()));
    }

    /** Exact timing counters for the ring sampler (no external clocks or allocations). */
    static final class CostStats {
        private long ticks;
        private long totalNanos;
        private long maxNanos;
        private int lastActors;
        private int lastRecords;

        void reset() {
            ticks = totalNanos = maxNanos = 0;
            lastActors = lastRecords = 0;
        }

        void record(long elapsedNanos, int actors, int records) {
            ticks++;
            totalNanos += elapsedNanos;
            if (elapsedNanos > maxNanos) maxNanos = elapsedNanos;
            lastActors = actors;
            lastRecords = records;
        }

        long ticks() { return ticks; }
        double avgMs() { return ticks == 0 ? 0.0 : (totalNanos / 1_000_000.0) / ticks; }
        double maxMs() { return maxNanos / 1_000_000.0; }
        int lastActors() { return lastActors; }
        int lastRecords() { return lastRecords; }

        JsonObject toJson() {
            var out = new JsonObject();
            out.addProperty("ticks", ticks);
            out.addProperty("avgMs", Math.round(avgMs() * 1000.0) / 1000.0);
            out.addProperty("maxMs", Math.round(maxMs() * 1000.0) / 1000.0);
            out.addProperty("actors", lastActors);
            out.addProperty("records", lastRecords);
            return out;
        }
    }
}
