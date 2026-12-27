package io.github.longshou.mcyukkuri.status;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.command.PlaygroundFields;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.network.PlaytestMarkPayload;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server-side coordinator for playtest marks ("记一笔"): freezes the last 30 s from {@link TraceRecorder}'s ring,
 * captures the following 5 s tail, and writes {@code mark.json}, {@code trace.jsonl} and {@code log.txt} under
 * {@code <game>/mcyukkuri-marks/<yyyyMMdd-HHmmss>/} off the server thread.
 */
public final class PlaytestMarkService {
    private static final String FOLDER = "mcyukkuri-marks";
    private static final String VIEWER_PROP = "mcyukkuri.viewer";
    private static final String SCENE_KEY = "mcyukkuri.museumScene";
    private static final String FIELD_KEY = "mcyukkuri.museumField";
    private static final DateTimeFormatter ID_FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern SCENE_NUM = Pattern.compile("^([A-Z]{1,2}-\\d{2})\\b");
    private static final double RANGE_SQR = TraceRecorder.RING_RANGE * TraceRecorder.RING_RANGE;
    private static final Gson PRETTY = new GsonBuilder().disableHtmlEscaping().serializeNulls().setPrettyPrinting().create();
    private static final int SAVED_LIMIT = 16;

    private static final List<PendingMark> PENDING = new ArrayList<>();
    private static final Map<String, SavedMark> SAVED = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, SavedMark> eldest) { return size() > SAVED_LIMIT; }
    };
    private static final Set<String> USED_IDS = new HashSet<>();
    private static CompletableFuture<Void> ioChain = CompletableFuture.completedFuture(null);
    private static int nextNumber;
    private static boolean viewerMetaLoaded;
    private static String runtimeCommit = "unknown";
    private static final Map<String, SceneMeta> SCENES = new LinkedHashMap<>();

    private record SceneMeta(String number, String label) {}
    private record SavedMark(Path dir, JsonObject meta) {}

    static final class PendingMark {
        final String id;
        final int number;
        final long freezeTick;
        final long tailUntil;
        final long minStateTick;
        final ResourceKey<Level> dimension;
        final String dimId;
        final String winScene;
        final String winField;
        final Vec3 anchor;
        final Path dir;
        final TraceRing.Snapshot frozen;
        final List<TraceRing.Entry> tailEntries = new ArrayList<>();
        final List<String> tailLogs = new ArrayList<>();
        final JsonObject meta;
        final boolean ringWasActive;

        PendingMark(String id, int number, long freezeTick, ServerLevel level, String winScene, String winField,
                    Vec3 anchor, Path dir, TraceRing.Snapshot frozen, JsonObject meta, boolean ringWasActive) {
            this.id = id;
            this.number = number;
            this.freezeTick = freezeTick;
            this.tailUntil = freezeTick + TraceRing.TAIL_TICKS;
            long lastState = freezeTick - 1;
            for (var e : frozen.entries()) {
                if ((e.kind().equals("st") || e.kind().equals("pr") || e.kind().equals("pl")) && e.tick() > lastState) lastState = e.tick();
            }
            this.minStateTick = lastState + 1;
            this.dimension = level.dimension();
            this.dimId = dimension.location().toString();
            this.winScene = winScene;
            this.winField = winField;
            this.anchor = anchor;
            this.dir = dir;
            this.frozen = frozen;
            this.meta = meta;
            this.ringWasActive = ringWasActive;
        }
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("mark")
                .executes(ctx -> runCommand(ctx.getSource(), ""))
                .then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(ctx -> runCommand(ctx.getSource(), StringArgumentType.getString(ctx, "text"))));
    }

    private static int runCommand(CommandSourceStack source, String text) {
        var player = source.getPlayer();
        var level = source.getLevel();
        var pos = source.getPosition();
        var mark = create(level, player, pos, -1, "command", text);
        source.sendSuccess(() -> Component.translatable("mark.mcyukkuri.saved", mark.number), false);
        return mark.number;
    }

    public static void freeze(ServerPlayer player, int requestId, int lookedAtId) {
        if (!player.hasPermissions(2)) {
            player.displayClientMessage(Component.translatable("mark.mcyukkuri.unavailable"), true);
            return;
        }
        var mark = create(player.serverLevel(), player, player.position(), lookedAtId, "key", "");
        PacketDistributor.sendToPlayer(player, new PlaytestMarkPayload.Ack(requestId, mark.id, mark.number));
    }

    public static void save(ServerPlayer player, String markId, String sentence) {
        if (!player.hasPermissions(2)) return;
        String clean = sentence == null ? "" : sentence.trim();
        for (var mark : PENDING) {
            if (mark.id.equals(markId)) {
                mark.meta.addProperty("sentence", clean);
                writeMeta(mark.dir, mark.meta);
                return;
            }
        }
        var saved = SAVED.get(markId);
        if (saved != null) {
            saved.meta().addProperty("sentence", clean);
            writeMeta(saved.dir(), saved.meta());
        }
    }

    static boolean hasPendingMarks() { return !PENDING.isEmpty(); }

    static boolean hasPendingMarksFor(ServerLevel level) {
        for (var mark : PENDING) if (mark.dimension.equals(level.dimension())) return true;
        return false;
    }

    static void collectAnchors(ServerLevel level, List<Vec3> out) {
        for (var mark : PENDING) if (mark.dimension.equals(level.dimension())) out.add(mark.anchor);
    }

    static void appendEntry(TraceRing.Entry entry) {
        boolean sampled = entry.kind().equals("st") || entry.kind().equals("pr") || entry.kind().equals("pl");
        for (var mark : PENDING) {
            if (!mark.dimId.equals(entry.dim())) continue;
            if (sampled ? entry.tick() >= mark.minStateTick : entry.tick() >= mark.freezeTick) mark.tailEntries.add(entry);
        }
    }

    static void appendLog(String dim, String line) {
        for (var mark : PENDING) if (mark.dimId.equals(dim)) mark.tailLogs.add(line);
    }

    static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) return;
        var it = PENDING.iterator();
        while (it.hasNext()) {
            var mark = it.next();
            var level = server.getLevel(mark.dimension);
            long now = level == null ? mark.tailUntil : level.getGameTime();
            if (now >= mark.tailUntil) {
                finalizeMark(mark, now, true);
                it.remove();
            }
        }
    }

    static void flushAll(MinecraftServer server) {
        for (var mark : PENDING) {
            var level = server == null ? null : server.getLevel(mark.dimension);
            long now = level == null ? mark.freezeTick : level.getGameTime();
            finalizeMark(mark, now, false);
        }
        PENDING.clear();
        try {
            ioChain.get(2, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // Best-effort flush during shutdown.
        }
    }

    static void reset() {
        PENDING.clear();
        SAVED.clear();
        USED_IDS.clear();
        nextNumber = 0;
        viewerMetaLoaded = false;
        runtimeCommit = "unknown";
        SCENES.clear();
    }

    private static PendingMark create(ServerLevel level, ServerPlayer player, Vec3 pos, int lookedAtId, String source, String sentence) {
        loadViewerMeta();
        var server = level.getServer();
        Path marksRoot = server.getServerDirectory().toAbsolutePath().normalize().resolve(FOLDER);
        String id = allocateId(marksRoot);
        int number = allocateNumber(marksRoot);
        long now = level.getGameTime();
        String dimId = level.dimension().location().toString();
        Path dir = marksRoot.resolve(id);

        String scene = player == null ? "" : player.getPersistentData().getString(SCENE_KEY);
        String field = player == null ? "" : player.getPersistentData().getString(FIELD_KEY);
        if (field.isEmpty()) {
            String at = PlaygroundFields.fieldAt(level, pos);
            if (at != null) field = at;
        }
        SceneMeta sceneMeta = scene.isEmpty() ? null : SCENES.get(scene);
        String winScene = scene.isEmpty() ? "mark_" + id : scene;
        String winField = field.isEmpty() ? "playground" : field;

        boolean ringWasActive = TraceRecorder.ringEnabled();
        TraceRing.Snapshot frozen = TraceRecorder.freezeRing(level, pos, now, dimId, winScene, winField);

        var meta = buildMeta(level, player, pos, lookedAtId, source, sentence, id, number, now, dimId,
                scene, sceneMeta, field, ringWasActive, frozen.startTick());
        var mark = new PendingMark(id, number, now, level, winScene, winField, pos, dir, frozen, meta, ringWasActive);
        PENDING.add(mark);
        writeMeta(dir, meta);
        return mark;
    }

    private static JsonObject buildMeta(ServerLevel level, ServerPlayer player, Vec3 pos, int lookedAtId, String source,
                                        String sentence, String id, int number, long tick, String dimId,
                                        String scene, SceneMeta sceneMeta, String field, boolean ringWasActive, long startTick) {
        var meta = new JsonObject();
        meta.addProperty("schema", 1);
        meta.addProperty("id", id);
        meta.addProperty("number", number);
        meta.addProperty("sentence", sentence == null ? "" : sentence.trim());
        meta.addProperty("time", OffsetDateTime.now().toString());
        meta.addProperty("tick", tick);
        meta.addProperty("dimension", dimId);
        meta.addProperty("commit", runtimeCommit);
        meta.addProperty("source", source);
        if (player == null) {
            meta.add("player", JsonNull.INSTANCE);
        } else {
            var p = new JsonObject();
            p.addProperty("uuid", player.getUUID().toString());
            p.addProperty("name", player.getName().getString());
            p.add("pos", vec3(player.position()));
            p.addProperty("yaw", round2(player.getYRot()));
            p.addProperty("pitch", round2(player.getXRot()));
            p.add("look", vec3(player.getLookAngle()));
            meta.add("player", p);
        }
        Entity looked = lookedAtId >= 0 ? level.getEntity(lookedAtId) : null;
        if (looked instanceof YukkuriEntity y) {
            var target = new JsonObject();
            target.addProperty("uuid", y.getUUID().toString());
            target.addProperty("name", y.getDisplayName().getString());
            target.addProperty("species", y.getVariant().assetId());
            target.addProperty("form", y.assetId());
            target.addProperty("stage", y.family().stage().name().toLowerCase(Locale.ROOT));
            target.addProperty("distance", round2(y.position().distanceTo(pos)));
            meta.add("lookedAt", target);
        } else {
            meta.add("lookedAt", JsonNull.INSTANCE);
        }
        meta.addProperty("scene", scene.isEmpty() ? null : scene);
        meta.addProperty("sceneNumber", sceneMeta == null ? null : sceneMeta.number());
        meta.addProperty("sceneLabel", sceneMeta == null ? null : sceneMeta.label());
        meta.addProperty("field", field.isEmpty() ? null : field);

        var nearbyList = new ArrayList<YukkuriEntity>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof YukkuriEntity y && !y.isRemoved() && y.distanceToSqr(pos) <= RANGE_SQR) nearbyList.add(y);
        }
        nearbyList.sort(Comparator.comparingDouble(y -> y.distanceToSqr(pos)));
        var nearby = new JsonArray();
        for (var y : nearbyList) {
            var row = new JsonObject();
            row.addProperty("uuid", y.getUUID().toString());
            row.addProperty("name", y.getDisplayName().getString());
            row.addProperty("species", y.getVariant().assetId());
            row.addProperty("form", y.assetId());
            row.addProperty("stage", y.family().stage().name().toLowerCase(Locale.ROOT));
            row.addProperty("distance", round2(y.position().distanceTo(pos)));
            row.add("pos", vec3(y.position()));
            row.addProperty("behavior", y.getBehaviorId());
            row.addProperty("face", y.getExpressionId());
            row.addProperty("animation", y.getAnimationId());
            var p = y.life().personality();
            var traits = new JsonObject();
            traits.addProperty("intelligence", p.intelligence());
            traits.addProperty("friendliness", p.friendliness());
            traits.addProperty("boldness", p.boldness());
            traits.addProperty("attachment", p.attachment());
            traits.addProperty("self_control", p.selfControl());
            row.add("traits", traits);
            nearby.add(row);
        }
        meta.add("nearby", nearby);
        meta.addProperty("tailTicks", TraceRing.TAIL_TICKS);
        meta.addProperty("tailComplete", false);
        meta.addProperty("ringActive", ringWasActive);
        meta.addProperty("windowStartTick", startTick);
        meta.add("ringCost", TraceRecorder.ringCost().toJson());
        var files = new JsonObject();
        files.addProperty("trace", "trace.jsonl");
        files.addProperty("client", "client.jsonl");
        files.addProperty("log", "log.txt");
        files.addProperty("shot", "shot.png");
        meta.add("files", files);
        return meta;
    }

    private static void finalizeMark(PendingMark mark, long endTick, boolean tailComplete) {
        String run = "mark-" + mark.id;
        var all = new ArrayList<TraceRing.Entry>(mark.frozen.entries().size() + mark.tailEntries.size());
        all.addAll(mark.frozen.entries());
        all.addAll(mark.tailEntries);

        var traceOut = new StringBuilder(all.size() * 192);
        long seq = 0;
        int fullStates = 0;
        for (var entry : all) {
            if (entry.kind().equals("st") && entry.full()) fullStates++;
            traceOut.append(TraceRing.toJsonLine(run, ++seq, mark.winScene, entry)).append('\n');
        }
        var logOut = new StringBuilder();
        for (String line : mark.frozen.logs()) logOut.append(line).append('\n');
        for (String line : mark.tailLogs) logOut.append(line).append('\n');

        var cost = TraceRecorder.ringCost();
        mark.meta.addProperty("tailComplete", tailComplete);
        mark.meta.addProperty("windowEndTick", endTick);
        mark.meta.addProperty("recordCount", all.size());
        mark.meta.addProperty("fullStateCount", fullStates);
        mark.meta.addProperty("logCount", mark.frozen.logs().size() + mark.tailLogs.size());
        mark.meta.add("ringCost", cost.toJson());
        SAVED.put(mark.id, new SavedMark(mark.dir, mark.meta));

        String metaJson = PRETTY.toJson(mark.meta) + "\n";
        String traceText = traceOut.toString();
        String logText = logOut.toString();
        int records = all.size();
        int full = fullStates;
        int logLines = mark.frozen.logs().size() + mark.tailLogs.size();
        int actors = mark.meta.getAsJsonArray("nearby").size();
        String avgMs = String.format(Locale.ROOT, "%.3f", cost.avgMs());
        String maxMs = String.format(Locale.ROOT, "%.3f", cost.maxMs());

        enqueue(() -> {
            Files.createDirectories(mark.dir);
            Files.writeString(mark.dir.resolve("trace.jsonl"), traceText, StandardCharsets.UTF_8);
            Files.writeString(mark.dir.resolve("log.txt"), logText, StandardCharsets.UTF_8);
            Files.writeString(mark.dir.resolve("mark.json"), metaJson, StandardCharsets.UTF_8);
            long markBytes = Files.size(mark.dir.resolve("mark.json"));
            long traceBytes = Files.size(mark.dir.resolve("trace.jsonl"));
            long logBytes = Files.size(mark.dir.resolve("log.txt"));
            MCYukkuri.LOGGER.info(
                    "[mark] saved id={} number={} dir={} actors={} records={} fullStates={} logs={} tailComplete={} markBytes={} traceBytes={} logBytes={} ringTicks={} ringAvgMs={} ringMaxMs={}",
                    mark.id, mark.number, mark.dir, actors, records, full, logLines, tailComplete,
                    markBytes, traceBytes, logBytes, cost.ticks(), avgMs, maxMs);
        });
    }

    private static void writeMeta(Path dir, JsonObject meta) {
        String json = PRETTY.toJson(meta) + "\n";
        enqueue(() -> {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("mark.json"), json, StandardCharsets.UTF_8);
        });
    }

    @FunctionalInterface
    private interface IoTask { void run() throws IOException; }

    private static void enqueue(IoTask task) {
        ioChain = ioChain.thenRunAsync(() -> {
            try {
                task.run();
            } catch (IOException error) {
                MCYukkuri.LOGGER.warn("[mark] failed to write mark files: {}", error.toString());
            }
        }, Util.ioPool());
    }

    private static String allocateId(Path root) {
        String base = LocalDateTime.now().format(ID_FMT);
        String candidate = base;
        int suffix = 2;
        while (USED_IDS.contains(candidate) || Files.exists(root.resolve(candidate)) || Files.exists(root.resolve("done").resolve(candidate))) {
            candidate = base + "-" + suffix++;
        }
        USED_IDS.add(candidate);
        return candidate;
    }

    private static int allocateNumber(Path root) {
        if (nextNumber == 0) {
            int max = 0;
            max = Math.max(max, scanMaxNumber(root));
            max = Math.max(max, scanMaxNumber(root.resolve("done")));
            nextNumber = max + 1;
        }
        return nextNumber++;
    }

    private static int scanMaxNumber(Path dir) {
        if (!Files.isDirectory(dir)) return 0;
        int max = 0;
        int count = 0;
        try (var stream = Files.list(dir)) {
            for (Path child : stream.toList()) {
                Path metaFile = child.resolve("mark.json");
                if (!Files.isRegularFile(metaFile)) continue;
                count++;
                var obj = JsonParser.parseString(Files.readString(metaFile, StandardCharsets.UTF_8)).getAsJsonObject();
                if (obj.has("number") && obj.get("number").isJsonPrimitive()) max = Math.max(max, obj.get("number").getAsInt());
            }
        } catch (IOException | RuntimeException ignored) {
            // Best-effort numbering from existing mark folders.
        }
        return Math.max(max, count);
    }

    private static void loadViewerMeta() {
        if (viewerMetaLoaded) return;
        viewerMetaLoaded = true;
        String prop = System.getProperty(VIEWER_PROP);
        if (prop == null) return;
        try {
            Path playtest = Path.of(prop);
            if (Files.isRegularFile(playtest)) {
                var root = JsonParser.parseString(Files.readString(playtest, StandardCharsets.UTF_8)).getAsJsonObject();
                if (root.has("until") && root.get("until").isJsonPrimitive()) runtimeCommit = root.get("until").getAsString();
            }
            Path scenes = playtest.resolveSibling("scenes.json");
            if (Files.isRegularFile(scenes)) {
                var root = JsonParser.parseString(Files.readString(scenes, StandardCharsets.UTF_8)).getAsJsonObject();
                for (var gEl : root.getAsJsonArray("groups")) {
                    for (var fEl : gEl.getAsJsonObject().getAsJsonArray("fields")) {
                        for (var sEl : fEl.getAsJsonObject().getAsJsonArray("scenes")) {
                            var s = sEl.getAsJsonObject();
                            String id = s.get("id").getAsString();
                            String label = s.get("label").getAsString();
                            var m = SCENE_NUM.matcher(label);
                            SCENES.put(id, new SceneMeta(m.find() ? m.group(1) : null, label));
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException error) {
            MCYukkuri.LOGGER.warn("[mark] could not read viewer metadata: {}", error.toString());
        }
    }

    private static JsonArray vec3(Vec3 v) {
        var arr = new JsonArray();
        arr.add(round2(v.x));
        arr.add(round2(v.y));
        arr.add(round2(v.z));
        return arr;
    }

    private static double round2(double value) { return Math.round(value * 100.0) / 100.0; }

    private PlaytestMarkService() {}
}
