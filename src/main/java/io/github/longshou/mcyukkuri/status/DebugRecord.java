package io.github.longshou.mcyukkuri.status;

import com.google.gson.JsonObject;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Optional session recorder enabled only by {@code -Dmcyukkuri.debugRecord=<sessionDir>}.
 * Pure Java (no {@code net.minecraft.*} imports) so unit tests can exercise it directly.
 * Writes {@code trace.jsonl}, {@code client.jsonl} and {@code session.txt} off the game/render threads.
 */
public final class DebugRecord {
    public static final String PROPERTY = "mcyukkuri.debugRecord";
    static final int MAX_QUEUE = 65_536;
    private static final long FLUSH_INTERVAL_NS = 2_000_000_000L;
    private static final DateTimeFormatter AREA_TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Session DEFAULT = openFromProperty();

    private DebugRecord() {}

    public static boolean active() { return DEFAULT != null; }

    public static Path dir() { return DEFAULT == null ? null : DEFAULT.dir; }

    public static void serverStart(String world) {
        if (DEFAULT != null) DEFAULT.serverStart(world);
    }

    public static void serverStop() {
        if (DEFAULT != null) DEFAULT.serverStop();
    }

    public static void area(String scene, String field, long gameTick) {
        if (DEFAULT != null) DEFAULT.recordArea(scene, field, gameTick);
    }

    public static void traceLine(String line) {
        if (DEFAULT != null && line != null) DEFAULT.enqueue(Kind.TRACE, line);
    }

    public static void clientLine(String line) {
        if (DEFAULT != null && line != null) DEFAULT.enqueue(Kind.CLIENT, line);
    }

    public static void clientFault(String line) {
        if (DEFAULT != null && line != null) DEFAULT.enqueueFault(line);
    }

    public static void flush() {
        if (DEFAULT != null) DEFAULT.flushAsync();
    }

    private static Session openFromProperty() {
        String raw = System.getProperty(PROPERTY);
        if (raw == null || raw.isBlank()) return null;
        try {
            Session session = new Session(Path.of(raw.trim()));
            Runtime.getRuntime().addShutdownHook(new Thread(session::close, "mcyukkuri-debug-record-shutdown"));
            return session;
        } catch (IOException | RuntimeException error) {
            System.err.println("[debug-record] disabled: cannot open " + raw + ": " + error);
            return null;
        }
    }

    enum Kind { TRACE, CLIENT, FLUSH, STOP }
    private record Item(Kind kind, String line) {}

    static final class Session implements AutoCloseable {
        final Path dir;
        private final Path sessionFile;
        private final BufferedWriter traceWriter;
        private final BufferedWriter clientWriter;
        private final LinkedBlockingQueue<Item> queue = new LinkedBlockingQueue<>(MAX_QUEUE);
        private final Object metaLock = new Object();
        private final Map<String, String> meta = new LinkedHashMap<>();
        private final List<String> areas = new ArrayList<>();
        private final AtomicLong traceLines = new AtomicLong();
        private final AtomicLong clientLines = new AtomicLong();
        private final AtomicLong faults = new AtomicLong();
        private final AtomicLong dropped = new AtomicLong();
        private final Thread worker;
        private volatile boolean closed;

        Session(Path dir) throws IOException {
            this.dir = dir.toAbsolutePath().normalize();
            Files.createDirectories(this.dir);
            this.sessionFile = this.dir.resolve("session.txt");
            loadExistingMeta();
            synchronized (metaLock) {
                meta.putIfAbsent("startedAt", nowIso());
                meta.putIfAbsent("timezone", ZoneId.systemDefault().getId());
                meta.put("sessionDir", this.dir.toString());
                meta.putIfAbsent("files", "session.txt,stdout.log,stderr.log,trace.jsonl,client.jsonl,client.jfr");
            }
            this.traceWriter = Files.newBufferedWriter(this.dir.resolve("trace.jsonl"), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            this.clientWriter = Files.newBufferedWriter(this.dir.resolve("client.jsonl"), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            writeSession();
            this.worker = new Thread(this::run, "mcyukkuri-debug-record");
            this.worker.setDaemon(true);
            this.worker.start();
        }

        void serverStart(String world) {
            synchronized (metaLock) {
                if (world != null && !world.isBlank()) meta.putIfAbsent("world", world);
                meta.putIfAbsent("startedAt", nowIso());
                meta.remove("endedAt");
            }
            writeSession();
        }

        void serverStop() {
            synchronized (metaLock) {
                meta.put("endedAt", nowIso());
            }
            flushAsync();
            writeSession();
        }

        void recordArea(String scene, String field, long gameTick) {
            String safeField = field == null || field.isBlank() ? "unknown" : field;
            String safeScene = scene == null || scene.isBlank() ? "unknown" : scene;
            String entry = AREA_TIME.format(OffsetDateTime.now()) + " " + safeField + " / " + safeScene + " (tick=" + gameTick + ")";
            synchronized (metaLock) {
                areas.add(entry);
            }
            writeSession();
        }

        void enqueue(Kind kind, String line) {
            if (closed) return;
            if (!queue.offer(new Item(kind, line))) {
                dropped.incrementAndGet();
            }
        }

        void enqueueFault(String line) {
            faults.incrementAndGet();
            JsonObject obj = new JsonObject();
            obj.addProperty("k", "fault");
            obj.addProperty("line", line);
            enqueue(Kind.CLIENT, obj.toString());
        }

        void flushAsync() {
            if (!closed) queue.offer(new Item(Kind.FLUSH, ""));
        }

        private void run() {
            long lastFlush = System.nanoTime();
            boolean dirty = false;
            try {
                while (true) {
                    Item item = queue.poll(500, TimeUnit.MILLISECONDS);
                    if (item != null) {
                        if (item.kind == Kind.STOP) break;
                        if (item.kind == Kind.FLUSH) {
                            flushWriters();
                            dirty = false;
                            lastFlush = System.nanoTime();
                            continue;
                        }
                        writeItem(item);
                        dirty = true;
                        // Drain queued items in tight batches before checking the flush clock.
                        Item next;
                        int batch = 0;
                        while (batch < 256 && (next = queue.poll()) != null) {
                            if (next.kind == Kind.STOP) {
                                flushWriters();
                                return;
                            }
                            if (next.kind == Kind.FLUSH) {
                                flushWriters();
                                dirty = false;
                                lastFlush = System.nanoTime();
                                break;
                            }
                            writeItem(next);
                            dirty = true;
                            batch++;
                        }
                    }
                    if (dirty && System.nanoTime() - lastFlush >= FLUSH_INTERVAL_NS) {
                        flushWriters();
                        dirty = false;
                        lastFlush = System.nanoTime();
                    }
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                drainRemaining();
                flushWriters();
            }
        }

        private void drainRemaining() {
            Item item;
            while ((item = queue.poll()) != null) {
                if (item.kind == Kind.TRACE || item.kind == Kind.CLIENT) writeItem(item);
            }
        }

        private void writeItem(Item item) {
            try {
                if (item.kind == Kind.TRACE) {
                    traceWriter.write(item.line);
                    traceWriter.newLine();
                    traceLines.incrementAndGet();
                } else if (item.kind == Kind.CLIENT) {
                    clientWriter.write(item.line);
                    clientWriter.newLine();
                    clientLines.incrementAndGet();
                }
            } catch (IOException error) {
                dropped.incrementAndGet();
            }
        }

        private void flushWriters() {
            try { traceWriter.flush(); } catch (IOException ignored) {}
            try { clientWriter.flush(); } catch (IOException ignored) {}
        }

        private void loadExistingMeta() throws IOException {
            if (!Files.isRegularFile(sessionFile)) return;
            boolean inAreas = false;
            for (String line : Files.readAllLines(sessionFile, StandardCharsets.UTF_8)) {
                if (line.equals("areas:")) {
                    inAreas = true;
                    continue;
                }
                if (inAreas) {
                    if (line.startsWith("- ")) areas.add(line.substring(2));
                    continue;
                }
                int eq = line.indexOf('=');
                if (eq > 0) {
                    meta.put(line.substring(0, eq).trim(), line.substring(eq + 1));
                }
            }
        }

        private void writeSession() {
            StringBuilder sb = new StringBuilder();
            synchronized (metaLock) {
                meta.put("traceLines", Long.toString(traceLines.get()));
                meta.put("clientLines", Long.toString(clientLines.get()));
                meta.put("faults", Long.toString(faults.get()));
                meta.put("dropped", Long.toString(dropped.get()));
                for (var entry : meta.entrySet()) {
                    sb.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
                }
                sb.append("areas:\n");
                for (String area : areas) {
                    sb.append("- ").append(area).append('\n');
                }
            }
            Path tmp = dir.resolve("session.txt.tmp");
            try {
                Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, sessionFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tmp, sessionFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException ignored) {
                // Keep gameplay running if disk temporarily rejects metadata refresh.
            }
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            queue.offer(new Item(Kind.STOP, ""));
            try {
                worker.join(3_000L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            try { traceWriter.close(); } catch (IOException ignored) {}
            try { clientWriter.close(); } catch (IOException ignored) {}
            synchronized (metaLock) {
                meta.put("endedAt", nowIso());
            }
            writeSession();
        }

        private static String nowIso() {
            return OffsetDateTime.now().withNano(0).toString();
        }
    }
}
