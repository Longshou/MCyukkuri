package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.random.ModRandom;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationArbiter;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.headwear.JunkHeadwear;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.life.PlacedDollEntity;
import io.github.longshou.mcyukkuri.play.RollingToyEntity;
import io.github.longshou.mcyukkuri.social.PlacedTreasureEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Conductor;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.BodyDriver;
import io.github.longshou.mcyukkuri.motor.Braid;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.surface.HostFrame;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.perception.Senses;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Structured, observation-only server records. No method here starts a Goal or changes gameplay state. */
public final class TraceRecorder {
    public enum Mode {
        OFF("off"), LIGHT("light"), DENSE("dense");
        public final String id;
        Mode(String id) { this.id = id; }
        public static Mode parse(String id) {
            for (Mode mode : values()) if (mode.id.equals(id)) return mode;
            throw new IllegalArgumentException("trace mode must be off, light or dense");
        }
    }

    private static final int MAX_ACTORS = 512;
    private static final int LIGHT_POSITION_TICKS = 40;
    private static final int DENSE_PERSON_TICKS = 10;
    private static final int PERSON_SENSE_TICKS = 10;
    private static final double PERSON_RANGE_SQR = 48 * 48;
    private static final double PERSON_SENSE_RANGE_SQR = 24 * 24;
    private static final double PERSON_MOVE_THRESHOLD_SQR = 0.5 * 0.5;
    private static final double JUMP_SUSPECT = .25;
    private static final double GROUNDED_VERTICAL_SLACK = .6;
    /** Matches client LookUp.FROM (13 deg upward pitch is negative xRot). */
    private static final float LOOK_UP_FROM_DEG = -13f;
    private static final float LOOK_UP_RX_STEP_DEG = 5f;
    private static final int LOOK_UP_RX_COOLDOWN = 4;
    /** Existing local-interaction range; scope only, never a gameplay decision. */
    private static final double NEAR_ITEM_RANGE_SQR = 16 * 16;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    private static final String MOD = "io.github.longshou.mcyukkuri.";
    /** Mod frames kept on an event or performance record: enough to pass the shared layer and reach the behaviour that asked. */
    private static final int CALLER_FRAMES = 8;
    private static final StackWalker WALKER = StackWalker.getInstance();
    private static final Object LOG_LOCK = new Object();
    private static final String VIEWER_PROP = "mcyukkuri.viewer";
    static final double RING_RANGE = 32;
    private static final double RING_RANGE_SQR = RING_RANGE * RING_RANGE;
    private static final double RING_PERSON_RANGE_SQR = 48 * 48;
    private static final int RING_HEAVY_TICKS = 20;
    private static final String[] DENSE_ONLY_KEYS = {"animation", "animationStart", "face", "pairPeer", "window_clip", "sukkiri", "stem"};
    private static final Map<UUID, ActorCache> ACTORS = new HashMap<>();
    private static final Map<UUID, PersonCache> PEOPLE = new HashMap<>();
    private static final Map<ResourceKey<Level>, SceneWindow> WINDOWS = new HashMap<>();
    private static final TraceRing RING = new TraceRing();
    private static final TraceRing.CostStats RING_COST = new TraceRing.CostStats();
    private static final Map<UUID, RingActor> RING_ACTORS = new HashMap<>();
    private static final Map<UUID, PersonCache> RING_PEOPLE = new HashMap<>();
    private static final Set<ResourceKey<Level>> RING_LEVELS = new HashSet<>();
    private static volatile boolean ringEnabled;

    private static Mode mode = Mode.OFF;
    private static String run = "unstarted";
    private static long sequence;
    private static Thread serverThread;
    private static TraceWatchdog watchdog;
    private static long tickStartNanos;
    private static volatile long lastTickEndNanos;
    private static volatile ServerLevel lastTickLevel;
    private static volatile long lastTick;
    private static boolean stallPending;
    private static StackTraceElement[] stallStack;
    /** UUIDs seeded in this run only. The trace actor bound also bounds this smoke-only run state. */
    private static final Set<UUID> RANDOM_SEEDED = new HashSet<>();

    private static long modeStartedNanos;
    private static long modeTicks;
    private static long modeWorkNanos;
    private static long modeRecorderNanos;
    private static long modeBytes;

    private record SceneWindow(String scene, String field, long start, AABB box) {}

    private static final class SeenState {
        private JsonArray seenPeople = new JsonArray();
        private long lastSeenTick = Long.MIN_VALUE;
    }

    private static final class ActorCache {
        private final ServerLevel level;
        private final UUID uuid;
        private final SceneWindow window;
        private JsonObject emitted;
        /** The last profile record written (species, form, stage, traits): a new one only when it changes. */
        private JsonObject profile;
        private Vec3 lastPosition;
        private Vec3 lastVelocity;
        private String attachment;
        private String lastAnimation;
        private long lastPositionTick = Long.MIN_VALUE;
        private float lastEmittedRx;
        private boolean lastLookUp;
        private long lastRxEmitTick = Long.MIN_VALUE;
        private final OscillationTracker oscillation = new OscillationTracker();
        private JsonObject previousLight;
        private long previousLightTick;
        private boolean lifeKnown;
        private final SeenState seen = new SeenState();

        private ActorCache(Entity entity, SceneWindow window) {
            this.level = (ServerLevel) entity.level();
            this.uuid = entity.getUUID();
            this.window = window;
        }
    }

    private static final class RingActor {
        private final ServerLevel level;
        private final UUID uuid;
        private JsonObject profile;
        private String lastForm;
        private Object lastStage;
        private JsonObject lastState;
        private long lastHeavyTick = Long.MIN_VALUE;
        private UUID lastVehicle;
        private Class<?> lastAttach;
        private final SeenState seen = new SeenState();

        private RingActor(Entity entity) {
            this.level = (ServerLevel) entity.level();
            this.uuid = entity.getUUID();
        }
    }

    private static final class PersonCache {
        private final ServerLevel level;
        private Vec3 lastPos;
        private long lastTick = Long.MIN_VALUE;
        private String lastName = "";
        private String lastItem = "";
        private int lastFlags;

        private PersonCache(ServerLevel level) { this.level = level; }
    }

    public static Mode mode() { return mode; }
    static boolean ringEnabled() { return ringEnabled; }
    static TraceRing.CostStats ringCost() { return RING_COST; }
    private static boolean ringSampling() { return ringEnabled || PlaytestMarkService.hasPendingMarks(); }

    private static boolean ringInterested(Entity entity) {
        return ringSampling() && entity != null && !entity.level().isClientSide && RING_ACTORS.containsKey(entity.getUUID());
    }

    private static boolean ringInterested(ServerLevel level) {
        return ringSampling() && (RING_LEVELS.contains(level.dimension()) || PlaytestMarkService.hasPendingMarksFor(level));
    }

    static TraceRing.Snapshot freezeRing(ServerLevel level, Vec3 anchor, long now, String dimId, String winScene, String winField) {
        if (!ringEnabled) sampleRingLevel(level, level.getAllEntities(), Map.of(), List.of(anchor), false);
        return RING.snapshot(now, dimId, winScene, winField);
    }

    /** Returns the current run seed once per actor. Reloads in the same run keep the actor's random stream. */
    public static Long runSeedForFirstAdd(UUID id) {
        if (ModRandom.runSeed() == null || RANDOM_SEEDED.contains(id)) return null;
        if (RANDOM_SEEDED.size() >= MAX_ACTORS) throw new IllegalStateException("Run-seeded actor limit: " + MAX_ACTORS);
        RANDOM_SEEDED.add(id);
        return ModRandom.runSeed();
    }

    /** {@code /yukkuri status seed}: every actor first added from now on mixes this seed with its UUID, and the run's
     * proven coverage is recorded once for the scene. */
    public static void setRunSeed(ServerLevel level, long seed) {
        ModRandom.seed(seed);
        RANDOM_SEEDED.clear();
        GameplayLog.world(level, "seed",
                "run={} covered=entity_random,mod_world_random,mod_identity,newborn_identity,pre_join,speech uncovered=vanilla_random,pre_run_world_generation,tick_order,world_generation_order", seed);
    }

    public static void setMode(Mode next) {
        if (mode == next) return;
        costSummary();
        mode = next;
        ACTORS.clear();
        PEOPLE.clear();
        modeStartedNanos = System.nanoTime();
        modeTicks = modeWorkNanos = modeRecorderNanos = modeBytes = 0;
        lastTickEndNanos = mode == Mode.OFF ? 0 : System.nanoTime();
        if (mode == Mode.OFF) stopWatchdog();
        else startWatchdog();
    }

    public static void started(ServerStartingEvent event) {
        synchronized (LOG_LOCK) {
            run = UUID.randomUUID().toString();
            sequence = 0;
        }
        serverThread = Thread.currentThread();
        lastTickLevel = event.getServer().overworld();
        lastTick = lastTickLevel.getGameTime();
        ACTORS.clear();
        PEOPLE.clear();
        WINDOWS.clear();
        RING.clear();
        RING_COST.reset();
        RING_ACTORS.clear();
        RING_PEOPLE.clear();
        RING_LEVELS.clear();
        PlaytestMarkService.reset();
        DebugRecord.serverStart(event.getServer().getWorldData().getLevelName());
        ringEnabled = System.getProperty(VIEWER_PROP) != null || DebugRecord.active();
        RANDOM_SEEDED.clear();
        modeStartedNanos = System.nanoTime();
        modeTicks = modeWorkNanos = modeRecorderNanos = modeBytes = 0;
        if (mode != Mode.OFF) startWatchdog();
    }

    public static void stopping(ServerStoppingEvent event) {
        PlaytestMarkService.flushAll(event.getServer());
        DebugRecord.serverStop();
        costSummary();
        stopWatchdog();
        mode = Mode.OFF;
        ringEnabled = false;
        ACTORS.clear();
        PEOPLE.clear();
        WINDOWS.clear();
        RING.clear();
        RING_COST.reset();
        RING_ACTORS.clear();
        RING_PEOPLE.clear();
        RING_LEVELS.clear();
        ModRandom.clear();
        RANDOM_SEEDED.clear();
        serverThread = null;
        lastTickEndNanos = 0;
    }

    private static void startWatchdog() {
        if (serverThread == null || watchdog != null || mode == Mode.OFF) return;
        lastTickEndNanos = System.nanoTime();
        watchdog = new TraceWatchdog(serverThread, TraceRecorder::lastTickEndNanos, TraceRecorder::stalled);
    }

    private static void stopWatchdog() {
        if (watchdog == null) return;
        watchdog.close();
        watchdog = null;
    }

    private static long lastTickEndNanos() { return lastTickEndNanos; }

    public static void tickPre(ServerTickEvent.Pre event) {
        tickStartNanos = (mode == Mode.OFF && !ringSampling()) ? 0 : System.nanoTime();
    }

    public static void tickPost(ServerTickEvent.Post event) {
        boolean tracing = mode != Mode.OFF;
        boolean ringing = ringSampling();
        if (!tracing && !ringing) return;
        long recorderStart = System.nanoTime();
        long start = tickStartNanos;
        MinecraftServer server = event.getServer();
        for (ServerLevel level : server.getAllLevels()) {
            if (tracing) sampleLevel(level, ringing);
            else sampleRing(level, level.getAllEntities(), Map.of());
        }
        if (ringing) {
            PlaytestMarkService.tick(server);
            if (!ringEnabled && !PlaytestMarkService.hasPendingMarks() && (!RING_ACTORS.isEmpty() || RING.recordCount() > 0)) {
                RING.clear();
                RING_ACTORS.clear();
                RING_PEOPLE.clear();
                RING_LEVELS.clear();
            }
        }
        if (!tracing) return;
        lastTickLevel = server.overworld();
        lastTick = lastTickLevel.getGameTime();
        long recorder = System.nanoTime() - recorderStart;
        if (stallPending) {
            JsonObject lag = new JsonObject();
            lag.addProperty("stall_ms", nanosToMillis(System.nanoTime() - lastTickEndNanos));
            lag.add("stack", stack(stallStack));
            emit(lastTickLevel, currentWindow(lastTickLevel), null, "lag", lag, lastTick);
            stallPending = false;
            stallStack = null;
        }
        // The museum's load function can enable tracing after the Pre event of its first tick.
        if (start != 0) {
            long work = recorderStart - start;
            if (mode == Mode.DENSE || work > 50_000_000L) {
                JsonObject lag = new JsonObject();
                lag.addProperty("ms", nanosToMillis(work));
                lag.addProperty("rec_ms", nanosToMillis(recorder));
                emit(lastTickLevel, currentWindow(lastTickLevel), null, "lag", lag, lastTick);
            }
            modeTicks++;
            modeWorkNanos += work;
            modeRecorderNanos += recorder;
        }
        lastTickEndNanos = System.nanoTime();
    }

    private static void stalled(TraceWatchdog.Stall stall) {
        ServerLevel level = lastTickLevel;
        if (level == null || mode == Mode.OFF) return;
        JsonObject lag = new JsonObject();
        lag.addProperty("stall_ms", nanosToMillis(stall.elapsedNanos()));
        lag.add("stack", stack(stall.stack()));
        emit(level, currentWindow(level), null, "lag", lag, lastTick);
        stallPending = true;
        stallStack = stall.stack();
    }

    private static JsonArray stack(StackTraceElement[] stack) {
        var out = new JsonArray();
        if (stack != null) for (StackTraceElement frame : stack) out.add(frame.toString());
        return out;
    }

    private static double nanosToMillis(long nanos) { return nanos / 1_000_000.0; }

    private static void costSummary() {
        if (mode == Mode.OFF) return;
        ServerLevel level = lastTickLevel;
        if (level != null && modeTicks > 0) {
            JsonObject lag = new JsonObject();
            lag.addProperty("summary", true);
            lag.addProperty("ticks", modeTicks);
            lag.addProperty("ms", nanosToMillis(modeWorkNanos) / modeTicks);
            lag.addProperty("rec_ms", nanosToMillis(modeRecorderNanos) / modeTicks);
            lag.addProperty("bytes", modeBytes);
            lag.addProperty("wall_ms", nanosToMillis(System.nanoTime() - modeStartedNanos));
            emit(level, currentWindow(level), null, "lag", lag, lastTick);
        }
        modeTicks = modeWorkNanos = modeRecorderNanos = modeBytes = 0;
    }

    /** Starts a scene window and invalidates every delta, so each actor's next sample is full. */
    public static void window(ServerLevel level, String scene, String field) {
        window(level, scene, field, null);
    }

    /** The generated scene supplies its real field box; manual one-argument windows retain tag/proximity scope. */
    public static void window(ServerLevel level, String scene, String field, AABB box) {
        String actualField = field == null ? inferField(level) : field;
        SceneWindow window = new SceneWindow(scene, actualField, level.getGameTime(), box);
        WINDOWS.put(level.dimension(), window);
        DebugRecord.area(scene, actualField, level.getGameTime());
        ACTORS.clear();
        PEOPLE.clear();
        JsonObject body = new JsonObject();
        body.addProperty("scene", scene);
        body.addProperty("field", actualField);
        body.addProperty("start", window.start());
        if (box != null) body.add("box", vec(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ));
        emit(level, window, null, "win", body, window.start());
    }

    private static String inferField(ServerLevel level) {
        for (Entity entity : level.getAllEntities()) for (String tag : entity.getTags())
            if (tag.startsWith("fld_")) return tag.substring(4);
        return "unknown";
    }

    private static SceneWindow currentWindow(ServerLevel level) { return WINDOWS.get(level.dimension()); }

    /** Light StatusLife.watch and GameplayLog use the same scope as sampling. */
    public static boolean recorded(Entity entity) {
        if (mode == Mode.OFF || entity == null || entity.level().isClientSide) return false;
        return inScope(entity, new HashSet<>());
    }

    private static boolean inScope(Entity entity, Set<UUID> visiting) {
        if (!visiting.add(entity.getUUID())) return false;
        if (ACTORS.containsKey(entity.getUUID()) || direct(entity)) return true;
        if (entity.getVehicle() != null && inScope(entity.getVehicle(), visiting)) return true;
        for (Entity passenger : entity.getPassengers()) if (inScope(passenger, visiting)) return true;
        if (entity instanceof YukkuriEntity y) {
            for (UUID parent : new UUID[]{y.family().mother(), y.family().father()})
                if (parent != null && find(entity, parent) instanceof Entity found && inScope(found, visiting)) return true;
        }
        if (entity instanceof PlacedHatEntity hat && hat.ownerYukkuri() != null
                && find(hat, hat.ownerYukkuri()) instanceof Entity owner && inScope(owner, visiting)) return true;
        return false;
    }

    private static Entity find(Entity context, UUID id) {
        return context.level() instanceof ServerLevel level ? level.getEntity(id) : null;
    }

    private static boolean direct(Entity entity) {
        for (String tag : entity.getTags())
            if (tag.equals("scn") || tag.startsWith("scn_") || tag.startsWith("fld_")) return true;
        return false;
    }

    public static void joined(EntityJoinLevelEvent event) {
        if (mode == Mode.OFF || event.getLevel().isClientSide()) return;
        Entity entity = event.getEntity();
        UUID parent = recordedParent(entity);
        if (!inScope(entity, new HashSet<>()) && parent == null) return;
        SceneWindow window = windowFor(entity);
        ActorCache cache = cacheFor(entity, window);
        cache.lifeKnown = true;
        String reason = parent != null && entity instanceof YukkuriEntity y && y.family().birthId() != null ? "birth"
                : cache.emitted != null ? "scope_enter" : event.loadedFromDisk() ? "chunk_load" : "spawn";
        JsonObject life = new JsonObject();
        life.addProperty("in", reason);
        if (parent != null) life.addProperty("parent", parent.toString());
        emit(entity, cache.window, "life", life);
    }

    public static void leaving(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        Entity entity = event.getEntity();
        ActorCache cache = ACTORS.remove(entity.getUUID());
        RingActor ringActor = RING_ACTORS.remove(entity.getUUID());
        if (cache == null && ringActor == null) return;
        boolean emitTrace = cache != null && mode != Mode.OFF;
        boolean emitRing = ringActor != null && ringSampling();
        if (!emitTrace && !emitRing) return;
        JsonObject life = new JsonObject();
        life.addProperty("out", removalReason(entity));
        if (entity instanceof ItemEntity item) {
            life.addProperty("item", BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString());
            life.addProperty("age", item.getAge());
            life.addProperty("lifespan", item.lifespan);
        }
        if (emitTrace) emit(entity, cache.window, "life", life);
        if (emitRing) emitRing((ServerLevel) entity.level(), entity.getUUID().toString(), "life", life, entity.level().getGameTime(), false);
    }

    private static String removalReason(Entity entity) {
        Entity.RemovalReason reason = entity.getRemovalReason();
        return reason == null ? "unloaded" : switch (reason) {
            case KILLED -> "killed";
            case DISCARDED -> "discarded";
            case UNLOADED_TO_CHUNK, UNLOADED_WITH_PLAYER -> "unloaded";
            case CHANGED_DIMENSION -> "changed_dimension";
        };
    }

    private static UUID recordedParent(Entity entity) {
        if (!(entity instanceof YukkuriEntity y)) return null;
        for (UUID parent : new UUID[]{y.family().mother(), y.family().father()})
            if (parent != null && find(y, parent) instanceof Entity found && inScope(found, new HashSet<>())) return parent;
        return null;
    }

    private static SceneWindow windowFor(Entity entity) {
        ActorCache cache = ACTORS.get(entity.getUUID());
        if (cache != null) return cache.window;
        if (entity instanceof YukkuriEntity y) for (UUID parentId : new UUID[]{y.family().mother(), y.family().father()}) {
            ActorCache parent = ACTORS.get(parentId);
            if (parent != null) return parent.window;
        }
        return entity.level() instanceof ServerLevel level ? currentWindow(level) : null;
    }

    private static ActorCache cacheFor(Entity entity, SceneWindow window) {
        ActorCache existing = ACTORS.get(entity.getUUID());
        if (existing != null) return existing;
        if (ACTORS.size() >= MAX_ACTORS) ACTORS.clear();
        ActorCache made = new ActorCache(entity, window);
        ACTORS.put(entity.getUUID(), made);
        return made;
    }

    private static void sampleLevel(ServerLevel level, boolean ringing) {
        var entities = level.getAllEntities();
        Map<UUID, JsonObject> sharedDense = ringing ? new HashMap<>() : Map.of();
        Map<UUID, SceneWindow> selected = new HashMap<>();
        SceneWindow current = currentWindow(level);
        for (Entity entity : entities) if (direct(entity)) selected.put(entity.getUUID(), current);

        boolean changed = true;
        while (changed) {
            changed = false;
            for (Entity entity : entities) {
                UUID id = entity.getUUID();
                if (selected.containsKey(id)) {
                    changed |= include(entity.getVehicle(), selected, current);
                    for (Entity passenger : entity.getPassengers()) changed |= include(passenger, selected, current);
                    continue;
                }
                if (entity.getVehicle() != null && selected.containsKey(entity.getVehicle().getUUID())) {
                    selected.put(id, current);
                    changed = true;
                    continue;
                }
                boolean carrier = false;
                for (Entity passenger : entity.getPassengers()) carrier |= selected.containsKey(passenger.getUUID());
                if (carrier || recordedParent(entity) != null) {
                    selected.put(id, current);
                    changed = true;
                    continue;
                }
                if (entity instanceof PlacedHatEntity hat && hat.ownerYukkuri() != null && selected.containsKey(hat.ownerYukkuri())) {
                    selected.put(id, current);
                    changed = true;
                }
            }
        }
        for (Entity item : entities) {
            if (!(item instanceof ItemEntity || item instanceof PlacedDollEntity || item instanceof PlacedTreasureEntity || item instanceof RollingToyEntity) || selected.containsKey(item.getUUID())) continue;
            if (current != null && current.box() != null && current.box().contains(item.position())) {
                selected.put(item.getUUID(), current);
                continue;
            }
            for (Entity actor : entities) if (selected.containsKey(actor.getUUID()) && item.distanceToSqr(actor) <= NEAR_ITEM_RANGE_SQR) {
                selected.put(item.getUUID(), current);
                break;
            }
        }

        List<Entity> sampled = new ArrayList<>();
        for (Entity entity : entities) if (selected.containsKey(entity.getUUID())) sampled.add(entity);
        sampled.sort(Comparator.comparing(Entity::getUUID));
        List<LivingEntity> people = collectPeople(level, entities, sampled, current);
        Set<UUID> seenPeopleNow = new HashSet<>();
        for (LivingEntity person : people) {
            seenPeopleNow.add(person.getUUID());
            samplePerson(person, current);
        }
        PEOPLE.entrySet().removeIf(entry -> entry.getValue().level == level && !seenPeopleNow.contains(entry.getKey()));
        for (Entity entity : sampled) {
            ActorCache cache = cacheFor(entity, selected.get(entity.getUUID()));
            if (!cache.lifeKnown) {
                JsonObject life = new JsonObject();
                life.addProperty("in", "scope_enter");
                emit(entity, cache.window, "life", life);
                cache.lifeKnown = true;
            }
            if (entity instanceof YukkuriEntity y) sampleYukkuri(y, cache, people, ringing ? sharedDense : null);
            else if (entity instanceof PlacedHatEntity hat) sampleSimple(hat, cache, placedHatState(hat));
            else if (entity instanceof PlacedDollEntity doll) sampleSimple(doll, cache, placedDollState(doll));
            else if (entity instanceof PlacedTreasureEntity treasure) sampleSimple(treasure, cache, placedTreasureState(treasure));
            else if (entity instanceof RollingToyEntity toy) sampleSimple(toy, cache, rollingToyState(toy));
            else if (entity instanceof ItemEntity item) sampleSimple(item, cache, itemState(item));
        }

        var iterator = ACTORS.entrySet().iterator();
        while (iterator.hasNext()) {
            ActorCache cache = iterator.next().getValue();
            if (cache.level != level || selected.containsKey(cache.uuid)) continue;
            JsonObject life = new JsonObject();
            life.addProperty("out", "scope_exit");
            emit(level, cache.window, cache.uuid.toString(), "life", life, level.getGameTime());
            iterator.remove();
        }
        if (ringing) sampleRing(level, entities, sharedDense);
    }

    private static void sampleRing(ServerLevel level, Iterable<Entity> entities, Map<UUID, JsonObject> sharedDense) {
        List<Vec3> anchors = new ArrayList<>();
        if (ringEnabled) for (ServerPlayer player : level.players()) if (!player.isRemoved()) anchors.add(player.position());
        PlaytestMarkService.collectAnchors(level, anchors);
        sampleRingLevel(level, entities, sharedDense, anchors, true);
    }

    private static void sampleRingLevel(ServerLevel level, Iterable<Entity> entities, Map<UUID, JsonObject> sharedDense,
                                        List<Vec3> anchors, boolean recordCost) {
        long t0 = recordCost ? System.nanoTime() : 0;
        long now = level.getGameTime();
        if (recordCost) RING.prune(now);
        if (anchors.isEmpty()) {
            RING_LEVELS.remove(level.dimension());
            dropMissingRingActors(level, Set.of(), now);
            RING_PEOPLE.entrySet().removeIf(entry -> entry.getValue().level == level);
            return;
        }
        RING_LEVELS.add(level.dimension());
        List<YukkuriEntity> actors = new ArrayList<>();
        List<LivingEntity> people = new ArrayList<>();
        for (Entity entity : entities) {
            if (entity.isRemoved()) continue;
            if (entity instanceof YukkuriEntity y && nearAnyAnchor(y, anchors, RING_RANGE_SQR)) actors.add(y);
            else if ((entity instanceof ServerPlayer || entity instanceof HumanNpc) && nearAnyAnchor(entity, anchors, RING_PERSON_RANGE_SQR))
                people.add((LivingEntity) entity);
        }
        Set<UUID> seenPeopleNow = new HashSet<>();
        int added = 0;
        for (LivingEntity person : people) {
            seenPeopleNow.add(person.getUUID());
            added += sampleRingPerson(person, now);
        }
        RING_PEOPLE.entrySet().removeIf(entry -> entry.getValue().level == level && !seenPeopleNow.contains(entry.getKey()));

        Set<UUID> active = new HashSet<>(actors.size() * 2);
        for (YukkuriEntity y : actors) {
            UUID id = y.getUUID();
            active.add(id);
            RingActor cache = RING_ACTORS.get(id);
            if (cache == null) {
                cache = new RingActor(y);
                RING_ACTORS.put(id, cache);
                JsonObject life = new JsonObject();
                life.addProperty("in", "scope_enter");
                emitRing(level, id.toString(), "life", life, now, false);
                added++;
            }
            Entity vehicle = y.getVehicle();
            UUID vehicleId = vehicle == null ? null : vehicle.getUUID();
            Class<?> attachClass = Attach.of(y).getClass();
            boolean heavyDue = cache.lastState == null
                    || cache.lastHeavyTick == Long.MIN_VALUE
                    || now - cache.lastHeavyTick >= RING_HEAVY_TICKS && Math.floorMod(now + y.getId(), RING_HEAVY_TICKS) == 0
                    || now - cache.lastHeavyTick >= RING_HEAVY_TICKS * 2L
                    || !Objects.equals(vehicleId, cache.lastVehicle)
                    || attachClass != cache.lastAttach;
            String form = y.assetId();
            Object stage = y.family().stage();
            if (cache.profile == null || heavyDue || stage != cache.lastStage || !form.equals(cache.lastForm)) {
                JsonObject profile = profile(y);
                if (!profile.equals(cache.profile)) {
                    emitRing(level, id.toString(), "pr", profile, now, true);
                    cache.profile = profile;
                    added++;
                }
                cache.lastForm = form;
                cache.lastStage = stage;
            }
            cache.lastVehicle = vehicleId;
            cache.lastAttach = attachClass;

            JsonObject shared = sharedDense.get(id);
            if (cache.lastState == null) {
                JsonObject full = shared != null ? shared : yukkuriState(y, cache.seen, people, now, true);
                emitRing(level, id.toString(), "st", full, now, true);
                cache.lastState = shallowCopy(full);
                cache.lastHeavyTick = now;
                added++;
            } else if (shared != null || heavyDue) {
                JsonObject full = shared != null ? shared : yukkuriState(y, cache.seen, people, now, true);
                JsonObject delta = changedKeys(cache.lastState, full);
                if (!delta.isEmpty()) {
                    emitRing(level, id.toString(), "st", delta, now, false);
                    cache.lastState = shallowCopy(full);
                    added++;
                }
                cache.lastHeavyTick = now;
            } else {
                JsonObject delta = ringFastDelta(y, cache.lastState);
                if (!delta.isEmpty()) {
                    emitRing(level, id.toString(), "st", delta, now, false);
                    added++;
                }
            }
        }
        dropMissingRingActors(level, active, now);
        if (recordCost) RING_COST.record(System.nanoTime() - t0, actors.size(), added);
    }

    /** Fast per-tick delta for the ring: skips heavy block/goal/hold/frame reads while keeping motion and presentation sharp every tick. */
    private static JsonObject ringFastDelta(YukkuriEntity entity, JsonObject prev) {
        JsonObject delta = new JsonObject();
        putInt(prev, delta, "tc", entity.tickCount);
        putVec(prev, delta, "p", entity.position());
        putVec(prev, delta, "v", entity.getDeltaMovement());
        putFloat(prev, delta, "yaw", entity.getYRot());
        putFloat(prev, delta, "by", entity.bodyYaw());
        putFloat(prev, delta, "hy", entity.getYHeadRot());
        putBool(prev, delta, "g", entity.onGround());
        putBool(prev, delta, "hc", entity.horizontalCollision);
        putBool(prev, delta, "vc", entity.verticalCollision);
        putBool(prev, delta, "w", entity.isInWater());
        putBool(prev, delta, "wr", entity.rawInWater());
        putFloat(prev, delta, "hp", entity.getHealth());
        putStr(prev, delta, "behavior", entity.getBehaviorId());
        putStr(prev, delta, "animation", entity.getAnimationId());
        putLong(prev, delta, "animationStart", entity.getAnimationStartTick());
        putStr(prev, delta, "face", entity.getExpressionId());
        putBool(prev, delta, "sleeping", entity.life().isSleeping());
        putBool(prev, delta, "distress", entity.waterDistress().active());
        putStr(prev, delta, "waterPhase", entity.waterDistress().phase().name());
        putBool(prev, delta, "dep", entity.childhood().shouldStayWithParents());
        putBool(prev, delta, "preg", entity.family().pregnant());
        putBool(prev, delta, "lab", entity.family().laboring());
        return delta;
    }

    private static JsonObject shallowCopy(JsonObject base) {
        JsonObject out = new JsonObject();
        for (String key : base.keySet()) out.add(key, base.get(key));
        return out;
    }

    private static void putInt(JsonObject prev, JsonObject delta, String key, int value) {
        JsonElement old = prev.get(key);
        if (old == null || !old.isJsonPrimitive() || old.getAsInt() != value) {
            delta.addProperty(key, value);
            prev.addProperty(key, value);
        }
    }

    private static void putLong(JsonObject prev, JsonObject delta, String key, long value) {
        JsonElement old = prev.get(key);
        if (old == null || !old.isJsonPrimitive() || old.getAsLong() != value) {
            delta.addProperty(key, value);
            prev.addProperty(key, value);
        }
    }

    private static void putFloat(JsonObject prev, JsonObject delta, String key, float value) {
        JsonElement old = prev.get(key);
        if (old == null || !old.isJsonPrimitive() || Float.compare(old.getAsFloat(), value) != 0) {
            delta.addProperty(key, value);
            prev.addProperty(key, value);
        }
    }

    private static void putBool(JsonObject prev, JsonObject delta, String key, boolean value) {
        JsonElement old = prev.get(key);
        if (old == null || !old.isJsonPrimitive() || old.getAsBoolean() != value) {
            delta.addProperty(key, value);
            prev.addProperty(key, value);
        }
    }

    private static void putStr(JsonObject prev, JsonObject delta, String key, String value) {
        JsonElement old = prev.get(key);
        if (value == null) {
            if (old != null && !old.isJsonNull()) {
                delta.add(key, JsonNull.INSTANCE);
                prev.add(key, JsonNull.INSTANCE);
            }
        } else if (old == null || !old.isJsonPrimitive() || !value.equals(old.getAsString())) {
            delta.addProperty(key, value);
            prev.addProperty(key, value);
        }
    }

    private static void putVec(JsonObject prev, JsonObject delta, String key, Vec3 value) {
        JsonElement old = prev.get(key);
        if (old != null && old.isJsonArray()) {
            JsonArray arr = old.getAsJsonArray();
            if (arr.size() == 3
                    && Double.compare(arr.get(0).getAsDouble(), value.x) == 0
                    && Double.compare(arr.get(1).getAsDouble(), value.y) == 0
                    && Double.compare(arr.get(2).getAsDouble(), value.z) == 0) return;
        }
        JsonArray next = vec(value);
        delta.add(key, next);
        prev.add(key, next);
    }

    private static void dropMissingRingActors(ServerLevel level, Set<UUID> active, long now) {
        var it = RING_ACTORS.entrySet().iterator();
        while (it.hasNext()) {
            RingActor cache = it.next().getValue();
            if (cache.level != level || active.contains(cache.uuid)) continue;
            JsonObject life = new JsonObject();
            life.addProperty("out", "scope_exit");
            emitRing(level, cache.uuid.toString(), "life", life, now, false);
            it.remove();
        }
    }

    private static boolean nearAnyAnchor(Entity entity, List<Vec3> anchors, double maxSqr) {
        for (Vec3 anchor : anchors) if (entity.distanceToSqr(anchor) <= maxSqr) return true;
        return false;
    }

    private static int sampleRingPerson(LivingEntity person, long now) {
        ServerLevel level = (ServerLevel) person.level();
        PersonCache cache = RING_PEOPLE.computeIfAbsent(person.getUUID(), ignored -> new PersonCache(level));
        JsonObject body = personPayload(person, cache, now, DENSE_PERSON_TICKS);
        if (body == null) return 0;
        emitRing(level, person.getUUID().toString(), "pl", body, now, false);
        return 1;
    }

    private static void emitRing(ServerLevel level, String uuid, String kind, JsonObject body, long tick, boolean full) {
        var entry = new TraceRing.Entry(tick, level.dimension().location().toString(), uuid, kind, body, full);
        RING.add(entry.tick(), entry.dim(), entry.uuid(), entry.kind(), entry.body(), entry.full());
        if (PlaytestMarkService.hasPendingMarksFor(level)) PlaytestMarkService.appendEntry(entry);
    }

    private static boolean include(Entity entity, Map<UUID, SceneWindow> selected, SceneWindow window) {
        if (entity == null || selected.containsKey(entity.getUUID())) return false;
        selected.put(entity.getUUID(), window);
        return true;
    }

    private static List<LivingEntity> collectPeople(ServerLevel level, Iterable<Entity> entities, List<Entity> sampled, SceneWindow current) {
        if (sampled.isEmpty() && current == null) return List.of();
        List<LivingEntity> out = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.isRemoved()) continue;
            if (current != null && current.box() != null && current.box().inflate(16).contains(player.position()) || nearAny(player, sampled)) {
                out.add(player);
            }
        }
        for (Entity entity : entities) {
            if (!(entity instanceof HumanNpc npc) || npc.isRemoved()) continue;
            if (current != null && current.box() != null && current.box().inflate(16).contains(npc.position()) || nearAny(npc, sampled)) {
                out.add(npc);
            }
        }
        return out;
    }

    private static boolean nearAny(Entity person, List<Entity> sampled) {
        for (Entity actor : sampled) {
            if (actor instanceof YukkuriEntity && person.distanceToSqr(actor) <= PERSON_RANGE_SQR) return true;
        }
        return false;
    }

    private static void samplePerson(LivingEntity person, SceneWindow window) {
        ServerLevel level = (ServerLevel) person.level();
        long now = level.getGameTime();
        PersonCache cache = PEOPLE.computeIfAbsent(person.getUUID(), ignored -> new PersonCache(level));
        JsonObject body = personPayload(person, cache, now, mode == Mode.DENSE ? DENSE_PERSON_TICKS : LIGHT_POSITION_TICKS);
        if (body != null) emit(level, window, person.getUUID().toString(), "pl", body, now);
    }

    private static JsonObject personPayload(LivingEntity person, PersonCache cache, long now, int cadence) {
        Vec3 pos = person.position();
        Vec3 vel = person.getDeltaMovement();
        boolean npc = person instanceof HumanNpc;
        boolean spec = person instanceof ServerPlayer sp && sp.isSpectator();
        boolean sneak = person.isShiftKeyDown();
        boolean swing = person.swinging;
        boolean use = person.isUsingItem();
        int flags = (npc ? 1 : 0) | (spec ? 2 : 0) | (sneak ? 4 : 0) | (swing ? 8 : 0) | (use ? 16 : 0);
        String name = person.getName().getString();
        String item = person.getMainHandItem().isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(person.getMainHandItem().getItem()).toString();
        boolean moved = cache.lastPos == null || pos.distanceToSqr(cache.lastPos) >= PERSON_MOVE_THRESHOLD_SQR;
        boolean due = cache.lastTick == Long.MIN_VALUE || now - cache.lastTick >= cadence;
        boolean changed = flags != cache.lastFlags || !item.equals(cache.lastItem) || !name.equals(cache.lastName);
        if (!due && !moved && !changed) return null;
        JsonObject body = new JsonObject();
        body.add("p", vec2(pos));
        if (vel.lengthSqr() > 1.0E-5) body.add("v", vec2(vel));
        if (cache.lastTick == Long.MIN_VALUE || !name.equals(cache.lastName)) body.addProperty("name", name);
        if (npc) body.addProperty("npc", true);
        if (spec) body.addProperty("spec", true);
        if (sneak) body.addProperty("sneak", true);
        if (swing) body.addProperty("swing", true);
        if (use) body.addProperty("use", true);
        if (cache.lastTick == Long.MIN_VALUE || !item.equals(cache.lastItem)) body.addProperty("item", item);
        cache.lastPos = pos;
        cache.lastTick = now;
        cache.lastName = name;
        cache.lastItem = item;
        cache.lastFlags = flags;
        return body;
    }

    private static JsonArray vec2(Vec3 value) {
        return vec(Math.round(value.x * 100.0) / 100.0, Math.round(value.y * 100.0) / 100.0, Math.round(value.z * 100.0) / 100.0);
    }

    private static JsonElement personState(YukkuriEntity entity) {
        var awareness = entity.person();
        var fix = awareness.fix();
        var sender = awareness.sender();
        if (fix == null && sender == null) return JsonNull.INSTANCE;
        JsonObject out = new JsonObject();
        out.addProperty("id", fix == null ? null : fix.id().toString());
        out.addProperty("perceived", fix != null && fix.perceived());
        out.addProperty("att", awareness.attitude().name());
        out.addProperty("wary", Math.round(awareness.wariness() * 100.0) / 100.0);
        out.addProperty("alert", Math.round(awareness.alert() * 100.0) / 100.0);
        out.addProperty("room", Math.round(awareness.room() * 100.0) / 100.0);
        var ward = awareness.ward();
        out.addProperty("ward", ward == null ? null : ward.getUUID().toString());
        if (awareness.knowsHarm()) out.addProperty("harm", true);
        if (sender != null) out.addProperty("sender", sender.getUUID().toString());
        return out;
    }

    private static JsonArray seenPeople(YukkuriEntity entity, SeenState cache, List<LivingEntity> people, long now) {
        if (people.isEmpty()) {
            if (!cache.seenPeople.isEmpty()) cache.seenPeople = new JsonArray();
            cache.lastSeenTick = now;
            return cache.seenPeople;
        }
        if (cache.lastSeenTick != Long.MIN_VALUE && now - cache.lastSeenTick < PERSON_SENSE_TICKS) return cache.seenPeople;
        JsonArray out = new JsonArray();
        for (LivingEntity person : people) {
            if (person instanceof ServerPlayer sp && sp.isSpectator()) continue;
            if (person.distanceToSqr(entity) <= PERSON_SENSE_RANGE_SQR && Senses.sees(entity, person)) {
                out.add(person.getUUID().toString());
            }
        }
        cache.seenPeople = out;
        cache.lastSeenTick = now;
        return out;
    }

    private static JsonObject lightCopy(JsonObject dense) {
        JsonObject out = dense.deepCopy();
        for (String key : DENSE_ONLY_KEYS) out.remove(key);
        return out;
    }

    private static void sampleYukkuri(YukkuriEntity entity, ActorCache cache, List<LivingEntity> people, Map<UUID, JsonObject> sharedDense) {
        long now = entity.level().getGameTime();
        JsonObject profile = profile(entity);
        if (!profile.equals(cache.profile)) {
            emit(entity, cache.window, "pr", profile);
            cache.profile = profile;
        }
        boolean shareForRing = sharedDense != null && RING_ACTORS.containsKey(entity.getUUID());
        boolean buildDense = mode == Mode.DENSE || shareForRing;
        JsonObject raw = yukkuriState(entity, cache.seen, people, now, buildDense);
        if (shareForRing) sharedDense.put(entity.getUUID(), raw);
        JsonObject full = (mode == Mode.DENSE || !shareForRing) ? raw : lightCopy(raw);
        if (mode == Mode.DENSE) {
            emit(entity, cache.window, "st", full);
            cache.emitted = full;
            return;
        }
        String anim = entity.getAnimationId();
        if (!Objects.equals(anim, cache.lastAnimation)) {
            JsonObject ch = new JsonObject();
            ch.addProperty("key", "behavior.animation");
            ch.addProperty("a", cache.lastAnimation == null ? "none" : cache.lastAnimation);
            ch.addProperty("b", anim);
            emit(entity, cache.window, "ch", ch);
            cache.lastAnimation = anim;
        }
        JsonObject cheap = cheapState(full);
        Vec3 position = entity.position(), velocity = entity.getDeltaMovement();
        float rx = round1(entity.getXRot());
        boolean lookUp = rx < LOOK_UP_FROM_DEG && entity.onGround() && !entity.isPassenger();
        String attachment = attachmentKey(entity);
        boolean jump = cache.lastPosition != null && jump(entity, position, velocity, attachment, cache);
        if (cache.emitted == null) {
            putGroundGap(entity, full, null, position);
            emit(entity, cache.window, "st", full);
            cache.emitted = full;
            cache.lastPositionTick = now;
            cache.lastEmittedRx = rx;
            cache.lastLookUp = lookUp;
            cache.lastRxEmitTick = now;
        } else {
            boolean positionDue = cache.lastPositionTick == Long.MIN_VALUE || now - cache.lastPositionTick >= LIGHT_POSITION_TICKS;
            boolean hadGy = cache.emitted.has("gy") && !cache.emitted.get("gy").isJsonNull();
            if (positionDue || hadGy) putGroundGap(entity, full, cache.emitted, position);
            JsonObject observed = positionDue ? full : cheap.deepCopy();
            if (!positionDue && hadGy && full.has("gy")) observed.add("gy", full.get("gy"));
            if (!positionDue) {
                JsonObject att = observed.getAsJsonObject("att");
                JsonObject prior = cache.emitted.getAsJsonObject("att");
                if (Objects.equals(att.get("host"), prior.get("host"))) {
                    for (String key : new String[]{"frame", "spot"})
                        if (prior.has(key)) att.add(key, prior.get(key));
                }
                JsonElement act = observed.get("act"), previousAct = cache.emitted.get("act");
                if (act.isJsonObject() && previousAct.isJsonObject()
                        && act.getAsJsonObject().get("id").equals(previousAct.getAsJsonObject().get("id"))
                        && act.getAsJsonObject().get("owner").equals(previousAct.getAsJsonObject().get("owner"))) {
                    act.getAsJsonObject().add("metric", previousAct.getAsJsonObject().get("metric"));
                }
            }
            JsonObject delta = changedKeys(cache.emitted, observed);
            if (jump) {
                if (!positionDue && !hadGy) putGroundGap(entity, full, cache.emitted, position);
                if (cache.previousLight != null) emit(entity, cache.window, "st", cache.previousLight, cache.previousLightTick);
                emit(entity, cache.window, "st", full);
                cache.emitted = full;
                cache.lastPositionTick = now;
                cache.lastEmittedRx = rx;
                cache.lastLookUp = lookUp;
                cache.lastRxEmitTick = now;
            } else {
                boolean rxEdge = (cache.lastRxEmitTick == Long.MIN_VALUE || now - cache.lastRxEmitTick >= LOOK_UP_RX_COOLDOWN)
                        && (lookUp != cache.lastLookUp || (lookUp && Math.abs(rx - cache.lastEmittedRx) >= LOOK_UP_RX_STEP_DEG));
                if (!positionDue && rxEdge) {
                    delta.addProperty("rx", rx);
                    cache.lastEmittedRx = rx;
                    cache.lastLookUp = lookUp;
                    cache.lastRxEmitTick = now;
                }
                if (!delta.isEmpty()) {
                    if (!positionDue && !Objects.equals(full.get("tc"), cache.emitted.get("tc"))) delta.add("tc", full.get("tc"));
                    emit(entity, cache.window, "st", delta);
                }
                for (String key : delta.keySet()) cache.emitted.add(key, delta.get(key));
                if (positionDue) {
                    cache.lastPositionTick = now;
                    cache.lastEmittedRx = rx;
                    cache.lastLookUp = lookUp;
                    cache.lastRxEmitTick = now;
                }
            }
        }
        emitTwitches(entity, cache, full, now, position);
        cache.previousLight = cheap.deepCopy();
        cache.previousLight.add("p", vec(position));
        cache.previousLight.add("v", vec(velocity));
        cache.previousLight.addProperty("tc", entity.tickCount);
        cache.previousLightTick = now;
        cache.lastPosition = position;
        cache.lastVelocity = velocity;
        cache.attachment = attachment;
    }

    private static boolean jump(YukkuriEntity entity, Vec3 position, Vec3 velocity, String attachment, ActorCache cache) {
        if (!Objects.equals(attachment, cache.attachment)) return true;
        Vec3 residual = position.subtract(cache.lastPosition).subtract(cache.lastVelocity);
        double vertical = Math.abs(residual.y);
        if (entity.onGround()) vertical = Math.max(0, vertical - GROUNDED_VERTICAL_SLACK);
        return Math.hypot(Math.hypot(residual.x, residual.z), vertical) > JUMP_SUSPECT;
    }

    private static String attachmentKey(YukkuriEntity entity) {
        AttachState state = Attach.of(entity);
        if (state instanceof AttachState.OnHost host) return "host:" + host.host().entity().getUUID();
        if (state instanceof AttachState.Held held) return "held:" + held.carrier().getUUID();
        if (state instanceof AttachState.Airborne air) return "air:" + air.action();
        return "free";
    }

    private static void sampleSimple(Entity entity, ActorCache cache, JsonObject full) {
        long now = entity.level().getGameTime();
        if (mode == Mode.DENSE || cache.emitted == null) {
            emit(entity, cache.window, "st", full);
            cache.emitted = full;
            cache.lastPositionTick = now;
        } else {
            boolean positionDue = now - cache.lastPositionTick >= LIGHT_POSITION_TICKS;
            JsonObject observed = full.deepCopy();
            if (!positionDue) for (String key : new String[]{"p", "v", "frame"}) observed.remove(key);
            JsonObject delta = changedKeys(cache.emitted, observed);
            if (positionDue) cache.lastPositionTick = now;
            if (!delta.isEmpty()) emit(entity, cache.window, "st", delta);
            for (String key : delta.keySet()) cache.emitted.add(key, delta.get(key));
        }
    }

    private static JsonObject changedKeys(JsonObject before, JsonObject after) {
        JsonObject out = new JsonObject();
        for (String key : after.keySet()) if (!after.get(key).equals(before.get(key))) out.add(key, after.get(key));
        return out;
    }

    private static void emitTwitches(YukkuriEntity entity, ActorCache cache, JsonObject full, long now, Vec3 position) {
        var hits = cache.oscillation.sample(now, entity.getYHeadRot(), entity.getXRot(), entity.getYRot(),
                entity.bodyYaw(), position.x, position.y, position.z);
        if (hits.isEmpty()) return;
        for (OscillationTracker.Hit hit : hits) {
            JsonObject body = new JsonObject();
            body.addProperty("axis", hit.axis());
            body.addProperty("revs", hit.reversals());
            body.addProperty("span", hit.span());
            body.addProperty("clip", entity.getAnimationId());
            String moment = entity.getMomentId();
            if (!moment.isEmpty()) body.addProperty("pf", moment);
            body.addProperty("behavior", entity.getBehaviorId());
            body.add("int", full.get("int"));
            body.add("goals", full.get("goals"));
            body.add("act", full.get("act"));
            JsonElement drive = full.get("drive");
            if (drive != null && drive.isJsonObject() && drive.getAsJsonObject().has("current")) {
                body.add("drive", drive.getAsJsonObject().get("current"));
            }
            String contact = entity.contactPose();
            if (!"NONE".equals(contact)) body.addProperty("contact", contact);
            JsonArray samples = new JsonArray();
            for (OscillationTracker.Sample s : hit.samples()) {
                JsonArray pair = new JsonArray();
                pair.add(s.dt());
                pair.add(s.value());
                samples.add(pair);
            }
            body.add("s", samples);
            emit(entity, cache.window, "tw", body);
        }
    }

    private static void putGroundGap(YukkuriEntity entity, JsonObject full, JsonObject previous, Vec3 position) {
        Double gy = entity.onGround() ? TraceBlocks.groundY(entity) : null;
        if (gy != null && Math.abs(position.y - gy) > 0.005) {
            full.addProperty("gy", Math.round(gy * 1000.0) / 1000.0);
        } else if (previous != null && previous.has("gy") && !previous.get("gy").isJsonNull()) {
            full.add("gy", JsonNull.INSTANCE);
        }
    }

    private static float round1(float v) { return Math.round(v * 10f) / 10f; }

    private static JsonObject cheapState(JsonObject full) {
        JsonObject out = new JsonObject();
        for (String key : new String[]{"att", "veh", "hold", "dep", "distress", "g", "w", "wr", "iw", "iwr", "hp", "acc", "hl", "contact", "phase", "int", "goals", "stage", "parents", "partner", "owner", "preg", "lab", "seen"}) out.add(key, full.get(key));
        // Keep only discrete PersonAwareness transitions in light mode so volatile wary/alert/room floats do not spam rows.
        JsonElement person = full.get("person");
        if (person == null || person.isJsonNull()) out.add("person", JsonNull.INSTANCE);
        else {
            JsonObject p = person.getAsJsonObject();
            JsonObject slim = new JsonObject();
            for (String key : new String[]{"id", "perceived", "att", "ward", "harm", "sender"})
                if (p.has(key)) slim.add(key, p.get(key));
            out.add("person", slim);
        }
        JsonElement action = full.get("act");
        if (action == null || action.isJsonNull()) out.add("act", JsonNull.INSTANCE);
        else {
            out.add("act", action);
        }
        return out;
    }

    /** Who the body is: species, form, growth stage and the five traits the presentation rows lean on. */
    private static JsonObject profile(YukkuriEntity entity) {
        JsonObject out = new JsonObject();
        out.addProperty("species", entity.getVariant().assetId());
        out.addProperty("form", entity.assetId());
        out.addProperty("stage", entity.family().stage().name().toLowerCase(Locale.ROOT));
        var p = entity.life().personality();
        JsonObject traits = new JsonObject();
        traits.addProperty("intelligence", p.intelligence());
        traits.addProperty("friendliness", p.friendliness());
        traits.addProperty("boldness", p.boldness());
        traits.addProperty("attachment", p.attachment());
        traits.addProperty("self_control", p.selfControl());
        out.add("traits", traits);
        return out;
    }

    private static JsonObject yukkuriState(YukkuriEntity entity, SeenState seen, List<LivingEntity> people, long now, boolean dense) {
        JsonObject out = new JsonObject();
        out.addProperty("tc", entity.tickCount);
        Vec3 position = entity.position();
        out.add("p", vec(position));
        out.add("v", vec(entity.getDeltaMovement()));
        out.addProperty("yaw", entity.getYRot());
        out.addProperty("by", entity.bodyYaw());
        out.addProperty("hy", entity.getYHeadRot());
        out.addProperty("rx", round1(entity.getXRot()));
        out.addProperty("g", entity.onGround());
        out.addProperty("hc", entity.horizontalCollision);
        out.addProperty("vc", entity.verticalCollision);
        out.addProperty("step", entity.maxUpStep());
        out.addProperty("w", entity.isInWater());
        out.addProperty("wr", entity.rawInWater());
        Boolean rawWall = TraceBlocks.inWall(entity);
        out.addProperty("iw", entity.getVehicle() instanceof YukkuriEntity ? Boolean.FALSE : rawWall);
        out.addProperty("iwr", rawWall);
        out.addProperty("hp", entity.getHealth());
        out.addProperty("maxHp", entity.getMaxHealth());
        out.addProperty("acc", entity.hasVisibleAccessory());
        out.addProperty("hl", entity.visibleHairLoss());
        out.addProperty("contact", entity.contactPose());
        out.add("att", attachment(entity));
        out.addProperty("veh", entity.getVehicle() == null ? null : entity.getVehicle().getUUID().toString());
        // The vehicle's own position, so a rider's displacement can be told apart from its vehicle's motion (a minecart is not traced).
        out.add("vp", entity.getVehicle() == null ? JsonNull.INSTANCE : vec(entity.getVehicle().position()));

        BodyDriver.ActionTrace action = entity.motor().actionTrace();
        IntentRunner runner = IntentRunner.running(entity);
        if (action == null) out.add("act", JsonNull.INSTANCE);
        else {
            JsonObject value = new JsonObject();
            value.addProperty("id", action.id());
            value.addProperty("owner", action.owner());
            if (Double.isFinite(action.metric())) value.addProperty("metric", action.metric());
            else value.add("metric", JsonNull.INSTANCE);
            value.addProperty("win", action.window());
            if (runner == null || runner.intent().deadline() == Long.MAX_VALUE) value.add("deadline", JsonNull.INSTANCE);
            else value.addProperty("deadline", runner.intent().deadline());
            out.add("act", value);
        }
        if (runner == null) out.add("int", JsonNull.INSTANCE);
        else {
            JsonObject value = new JsonObject();
            value.addProperty("id", runner.intent().id());
            value.addProperty("method", runner.method() == null ? null : runner.method().id());
            value.addProperty("attempts", runner.attempts().used());
            out.add("int", value);
        }
        var goals = new JsonArray();
        entity.runningGoalIds().forEach(goals::add);
        out.add("goals", goals);
        String motorLast = entity.motor().lastDetail();
        if (motorLast != null && !"none".equals(motorLast)) out.addProperty("motorLast", motorLast);
        Chooser.Snapshot<Drive.Executor> drive = entity.drive().snapshot();
        if (drive == null) out.add("drive", JsonNull.INSTANCE);
        else {
            JsonObject value = new JsonObject();
            value.addProperty("at", drive.evaluatedAt());
            value.addProperty("age", drive.age());
            value.addProperty("current", drive.current() == null ? null : drive.current().key().toString());
            if (drive.heldScore() != null) value.addProperty("heldScore", Math.round(drive.heldScore()));
            value.addProperty("top", drive.top() == null ? null : drive.top().key().toString());
            if (drive.top() != null) {
                value.addProperty("topScore", Math.round(drive.top().score()));
                value.addProperty("topTier", drive.top().tier().name().toLowerCase(Locale.ROOT));
                if (!drive.top().desire().why().isEmpty()) value.addProperty("why", drive.top().desire().why());
            }
            if (drive.competing() != null) {
                value.addProperty("competing", drive.competing().key().toString());
                value.addProperty("competingScore", Math.round(drive.competing().score()));
            }
            if (drive.blocked() != null) value.addProperty("blocked", drive.blocked());
            if (!drive.failed().isEmpty()) {
                var failed = new JsonArray();
                drive.failed().forEach(k -> failed.add(k.toString()));
                value.add("failed", failed);
            }
            out.add("drive", value);
        }
        out.addProperty("behavior", entity.getBehaviorId());
        if (dense) {
            out.addProperty("animation", entity.getAnimationId());
            out.addProperty("animationStart", entity.getAnimationStartTick());
            out.addProperty("face", entity.getExpressionId());
            if (entity.pairedContact()) out.addProperty("pairPeer", entity.nuzzlePartnerId());
        }
        if (dense && entity.getBehaviorId().startsWith("window_")) {
            String moment = entity.getMomentId();
            float elapsed = (entity.level().getGameTime() - entity.getAnimationStartTick()) / 20f;
            out.addProperty("window_clip", moment.isEmpty() ? entity.getAnimationId() : Moments.frame(moment, elapsed).clip());
        }
        if (dense && (entity.getAnimationId().startsWith("sukkiri_") || entity.agitation().agitated())) {
            JsonObject performance=new JsonObject();
            performance.addProperty("clip",entity.getAnimationId());
            performance.addProperty("face",entity.getExpressionId());
            performance.addProperty("start",entity.getAnimationStartTick());
            out.add("sukkiri",performance);
        }
        Conductor.Role role = Conductor.roleOf(entity);
        out.addProperty("phase", role == null ? entity.family().taskId() : role.choreography().beat());
        Number waitElapsed;
        if (role == null) waitElapsed = entity.status().reactions().observedWaitElapsed();
        else waitElapsed = role.choreography().observedWaitElapsed();
        out.addProperty("waitElapsed", waitElapsed);
        out.addProperty("contactProgress", entity.groupInteraction().active()
                ? entity.groupInteraction().contactProgress()
                : Math.max(entity.childhood().careProgress(), entity.careApproach().observedContactProgress()));
        out.addProperty("careChewTicks", entity.family().careChewTicks());
        UUID careParent = entity.careApproach().observedParent();
        out.addProperty("careParent", careParent == null ? null : careParent.toString());
        UUID socialGreeting = entity.social().observedGreeting();
        out.addProperty("socialGreeting", socialGreeting == null ? null : socialGreeting.toString());
        out.addProperty("defenseWait", entity.groupInteraction().defense().observedStrikeWait());
        out.addProperty("dailyContactTicks", entity.dailyLife().observedContactTicks());
        out.addProperty("dailyGreetingWait", entity.dailyLife().observedGreetingWait());
        out.addProperty("thermalRestTicks", entity.life().temperature().observedRestTicks());
        out.addProperty("sleeping", entity.life().isSleeping());
        if(entity.life().isSleeping()){
            out.addProperty("sleepWidth", entity.getBbWidth());
        }
        out.addProperty("pitPhase", entity.settlement().duties().pit().observedPhase());
        out.add("hold", hold(entity));
        out.addProperty("dep", entity.childhood().shouldStayWithParents());
        out.addProperty("distress", entity.waterDistress().active());
        out.addProperty("waterPhase", entity.waterDistress().phase().name());
        out.addProperty("stage", entity.family().stage().name().toLowerCase(Locale.ROOT));
        JsonObject parents = new JsonObject();
        parents.addProperty("mother", entity.family().mother() == null ? null : entity.family().mother().toString());
        parents.addProperty("father", entity.family().father() == null ? null : entity.family().father().toString());
        out.add("parents", parents);
        UUID partner = entity.family().partner();
        out.addProperty("partner", partner == null ? null : partner.toString());
        UUID owner = entity.pet().owner();
        out.addProperty("owner", owner == null ? null : owner.toString());
        out.addProperty("preg", entity.family().pregnant());
        out.addProperty("lab", entity.family().laboring());
        out.add("seen", seenPeople(entity, seen, people, now));
        out.add("person", personState(entity));
        BlockPos home = entity.life().homeStand();
        out.add("home", home == null ? JsonNull.INSTANCE : vec(home.getX(), home.getY(), home.getZ()));
        var nest = FamilyNest.bedOccupancy(entity, home);
        out.addProperty("nest", nest == null ? null : nest.name());
        JsonObject needs = new JsonObject();
        needs.addProperty("nut", entity.life().nutrition());
        needs.addProperty("en", entity.life().energy());
        needs.addProperty("wet", entity.life().wetness());
        out.add("need", needs);
        if (entity.malnourished()) out.addProperty("mal", true);
        if (dense && entity.broodCount() > 0) {
            var brood = entity.family().brood();
            if (brood != null && brood.kind == FamilyData.BirthKind.STEM && !brood.cancelled && !brood.complete()) {
                JsonObject stem = new JsonObject();
                stem.addProperty("elapsed", brood.elapsed);
                stem.addProperty("duration", brood.duration);
                stem.addProperty("count", entity.broodCount());
                stem.addProperty("progress", entity.broodProgress());
                stem.addProperty("drain", entity.aftermathDrain());
                stem.addProperty("face", entity.getExpressionId());
                stem.addProperty("clip", entity.getAnimationId());
                out.add("stem", stem);
            }
        }
        out.addProperty("scale", entity.getScale() * entity.growthScale());
        return out;
    }

    private static JsonObject attachment(YukkuriEntity entity) {
        JsonObject out = new JsonObject();
        AttachState state = Attach.of(entity);
        if (state instanceof AttachState.OnHost ride) {
            SurfaceHost host = ride.host();
            out.addProperty("kind", "on_host");
            out.addProperty("host", host.entity().getUUID().toString());
            out.add("spot", vec(ride.local()));
            out.addProperty("place", place(host, entity, ride.local()));
            out.add("frame", frame(host.frame()));
        } else if (state instanceof AttachState.Held held) {
            out.addProperty("kind", "held");
            out.addProperty("host", held.carrier().getUUID().toString());
            ParentCarry.Hold hold = ParentCarry.hold(held.carrier(), entity);
            out.addProperty("place", hold == ParentCarry.Hold.HEAD ? "head" : hold == ParentCarry.Hold.BRIM ? "brim" : "ground");
            out.add("spot", JsonNull.INSTANCE);
        } else {
            out.addProperty("kind", state instanceof AttachState.Airborne ? "airborne" : "free");
            out.add("host", JsonNull.INSTANCE);
            out.add("spot", JsonNull.INSTANCE);
            out.addProperty("place", "ground");
        }
        return out;
    }

    private static String place(SurfaceHost host, YukkuriEntity body, Vec3 local) {
        if (host.entity() instanceof PlacedHatEntity hat) {
            if (PresentationArbiter.onBrim(hat, body)) return "brim";
            if (Occupancy.of(body, host.container()) == Occupancy.INSIDE_SUPPORTED) return "cabin";
        }
        return "ground";
    }

    private static JsonObject hold(YukkuriEntity entity) {
        JsonObject out = new JsonObject();
        out.addProperty("braid", Braid.use(entity).name().toLowerCase(Locale.ROOT));
        var mouth = new JsonArray();
        var oral = entity.component(YukkuriComponents.MOUTH);
        if (oral.purpose() == Purpose.SWADDLE) {
            var leaves = new JsonArray();
            for (ItemStack held : oral.items()) if (!held.isEmpty()) leaves.add(item(held));
            if (!leaves.isEmpty()) mouth.add(leaves);
        } else {
            for (ItemStack held : oral.items()) if (!held.isEmpty()) mouth.add(item(held));
        }
        var bite = entity.getMouthBodyFood();
        if (!bite.isEmpty()) {
            JsonObject value = new JsonObject();
            value.addProperty("item", "body_food:" + bite.taste());
            value.addProperty("n", bite.portions());
            mouth.add(value);
        }
        out.add("mouth", mouth);
        out.addProperty("mouthAuthority", "components");
        // Kept treasures are PlacedTreasureEntity pieces sampled on their own; listing them here too would count each twice.
        out.add("treasure", new JsonArray());
        // Observe this holder's authority only; hatKit() also aliases a deployed hat's stack.
        ItemStack kitStack = entity.life().custody().kit();
        if (kitStack.isEmpty()) out.add("kit", JsonNull.INSTANCE);
        else {
            JsonObject kit = item(kitStack);
            kit.addProperty("place", entity.heldRecord().at(entity.level().getGameTime()).name().toLowerCase(Locale.ROOT));
            out.add("kit", kit);
        }
        JsonObject hat = new JsonObject();
        hat.addProperty("state", entity.headwear().stateId());
        hat.addProperty("placed", PlacedHatEntity.find(entity) != null);
        out.add("hat", hat);
        if (entity.life().custody().junk() != null) out.add("head", item(JunkHeadwear.item()));
        if (entity.life().holdingPaperCover()) {
            var cover = new JsonObject();
            cover.addProperty("item", "minecraft:paper");
            cover.addProperty("n", entity.life().paperCoverCount());
            out.add("cover", cover);
        }
        var carry = new JsonArray();
        for (Entity passenger : entity.getPassengers()) if (passenger instanceof YukkuriEntity child) {
            JsonObject value = new JsonObject();
            value.addProperty("child", child.getUUID().toString());
            value.addProperty("hold", ParentCarry.hold(entity, child).key());
            carry.add(value);
        }
        out.add("carry", carry);
        return out;
    }

    private static JsonObject placedHatState(PlacedHatEntity hat) {
        JsonObject out = new JsonObject();
        out.add("p", vec(hat.position()));
        out.add("v", vec(hat.getDeltaMovement()));
        out.add("frame", frame(hat.frame()));
        var riders = new JsonArray();
        for (Entity passenger : hat.getPassengers()) {
            JsonObject value = new JsonObject();
            value.addProperty("u", passenger.getUUID().toString());
            value.add("spot", vec(hat.riders().local(passenger.getUUID())));
            value.addProperty("place", passenger instanceof YukkuriEntity body ? place(hat, body, hat.riders().local(passenger.getUUID())) : "ground");
            riders.add(value);
        }
        out.add("riders", riders);
        out.add("kit", hat.kit().isEmpty() ? JsonNull.INSTANCE : item(hat.kit()));
        return out;
    }

    private static JsonObject placedDollState(PlacedDollEntity entity) {
        JsonObject out = new JsonObject();
        out.add("p", vec(entity.position()));
        out.addProperty("item", BuiltInRegistries.ITEM.getKey(entity.doll().getItem()).toString());
        out.addProperty("n", entity.doll().getCount());
        return out;
    }

    private static JsonObject placedTreasureState(PlacedTreasureEntity entity) {
        JsonObject out = new JsonObject();
        out.add("p", vec(entity.position()));
        out.addProperty("item", BuiltInRegistries.ITEM.getKey(entity.item().getItem()).toString());
        out.addProperty("n", entity.item().getCount());
        out.addProperty("owner", String.valueOf(entity.owner()));
        return out;
    }

    private static JsonObject rollingToyState(RollingToyEntity entity) {
        JsonObject out = new JsonObject();
        out.add("p", vec(entity.position()));
        out.addProperty("item", BuiltInRegistries.ITEM.getKey(entity.toy().getItem()).toString());
        out.addProperty("n", entity.toy().getCount());
        return out;
    }

    private static JsonObject itemState(ItemEntity entity) {
        JsonObject out = new JsonObject();
        out.add("p", vec(entity.position()));
        out.addProperty("item", BuiltInRegistries.ITEM.getKey(entity.getItem().getItem()).toString());
        out.addProperty("n", entity.getItem().getCount());
        return out;
    }

    private static JsonObject item(ItemStack stack) {
        JsonObject out = new JsonObject();
        out.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        out.addProperty("n", stack.getCount());
        return out;
    }

    private static JsonObject frame(HostFrame frame) {
        JsonObject out = new JsonObject();
        out.add("origin", vec(frame.origin()));
        out.addProperty("unit", frame.unit());
        out.addProperty("yaw", frame.yawRad());
        out.addProperty("roll", frame.rollDeg());
        out.addProperty("pitch", frame.pitchDeg());
        return out;
    }

    private static JsonArray vec(Vec3 value) { return vec(value.x, value.y, value.z); }

    private static JsonArray block(BlockPos value) {
        var out = new JsonArray();
        out.add(value.getX());
        out.add(value.getY());
        out.add(value.getZ());
        return out;
    }

    private static JsonArray vec(double x, double y, double z) {
        var out = new JsonArray();
        out.add(x);
        out.add(y);
        out.add(z);
        return out;
    }

    private static JsonArray vec(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        var out = new JsonArray();
        out.add(minX);
        out.add(minY);
        out.add(minZ);
        out.add(maxX);
        out.add(maxY);
        out.add(maxZ);
        return out;
    }

    static void event(Entity source, String category, String message, int suppressed, Object[] values) {
        boolean trace = recorded(source);
        boolean ring = ringInterested(source);
        if (!trace && !ring) return;
        JsonObject body = new JsonObject();
        body.addProperty("cat", category);
        body.addProperty("msg", GameplayLog.format(message, values));
        body.add("pos", block(source.blockPosition()));
        if (suppressed > 0) body.addProperty("sup", suppressed);
        body.add("at", callers());
        if (trace) emit(source, windowFor(source), "ev", body);
        if (ring) emitRing((ServerLevel) source.level(), source.getUUID().toString(), "ev", body, source.level().getGameTime(), false);
    }

    static void ringLog(Entity source, String category, String message, Object[] values) {
        if (!ringInterested(source)) return;
        ServerLevel level = (ServerLevel) source.level();
        String variant = source instanceof YukkuriEntity y ? y.getVariant().assetId() : source.getType().getDescriptionId();
        String dim = level.dimension().location().toString();
        String line = "[" + category + "] " + variant + " #" + source.getId() + " uuid=" + source.getUUID()
                + " t=" + level.getGameTime() + " dim=" + dim + " pos=" + source.blockPosition().toShortString()
                + " " + GameplayLog.format(message, values);
        RING.addLog(level.getGameTime(), dim, source.getUUID().toString(), line);
        if (PlaytestMarkService.hasPendingMarksFor(level)) PlaytestMarkService.appendLog(dim, line);
    }

    static void ringWorldLog(ServerLevel level, String category, String message, Object[] values) {
        if (!ringInterested(level)) return;
        String dim = level.dimension().location().toString();
        String line = "[" + category + "] t=" + level.getGameTime() + " dim=" + dim + " " + GameplayLog.format(message, values);
        RING.addLog(level.getGameTime(), dim, null, line);
        if (PlaytestMarkService.hasPendingMarksFor(level)) PlaytestMarkService.appendLog(dim, line);
    }

    /**
     * A semantic performance the body was asked to play ({@code Performances.play}): the id, the row its facts selected, the facts,
     * whether it showed, and the code that asked for it.
     */
    public static void performed(YukkuriEntity body, String semantic, String row, Facts facts, boolean shown) {
        boolean trace = recorded(body);
        boolean ring = ringInterested(body);
        if (!trace && !ring) return;
        JsonObject out = new JsonObject();
        out.addProperty("sem", semantic);
        out.addProperty("row", row);
        out.addProperty("shown", shown);
        JsonObject known = new JsonObject();
        known.addProperty("line", facts.line());
        known.addProperty("stage", facts.stage());
        known.addProperty("state", facts.state());
        known.addProperty("band", facts.band());
        known.addProperty("witnessed", facts.witnessed());
        known.addProperty("relation", facts.relation());
        known.addProperty("reason", facts.reason());
        known.addProperty("phase", facts.phase());
        known.addProperty("tone", facts.tone());
        JsonArray capabilities = new JsonArray();
        facts.capabilities().stream().sorted().forEach(capabilities::add);
        known.add("capability", capabilities);
        out.add("facts", known);
        out.add("at", callers());
        if (trace) emit(body, windowFor(body), "pf", out);
        if (ring) emitRing((ServerLevel) body.level(), body.getUUID().toString(), "pf", out, body.level().getGameTime(), false);
    }

    /**
     * What picked the face the body shows ({@code PresentationArbiter}, the one write point of the shown face), written when it changes:
     * the kind of source (a state override, a performance row, a reaction event, a course stage, an activity, a clip's own span, the
     * presenter's behaviour row), its id, the face shown and, when the face gate lowered it, the face that was wanted.
     */
    public static void faceSource(YukkuriEntity body, String from, String id, String face, String want) {
        boolean trace = recorded(body);
        boolean ring = ringInterested(body);
        if (!trace && !ring) return;
        JsonObject out = new JsonObject();
        out.addProperty("from", from);
        out.addProperty("id", id);
        out.addProperty("face", face);
        if (!face.equals(want)) out.addProperty("want", want);
        if (trace) emit(body, windowFor(body), "fs", out);
        if (ring) emitRing((ServerLevel) body.level(), body.getUUID().toString(), "fs", out, body.level().getGameTime(), false);
    }

    /** The mod frames that led here, nearest first and without the logging classes: {@code package/File.java:line} under the mod root. */
    private static JsonArray callers() {
        JsonArray out = new JsonArray();
        WALKER.walk(frames -> {
            frames.filter(frame -> frame.getClassName().startsWith(MOD) && !logging(frame.getClassName()))
                    .limit(CALLER_FRAMES).forEach(frame -> out.add(site(frame)));
            return null;
        });
        return out;
    }

    private static boolean logging(String type) {
        return type.startsWith(MOD + "status.GameplayLog") || type.startsWith(MOD + "status.TraceRecorder")
                || type.startsWith(MOD + "status.StatusEvents");
    }

    private static String site(StackWalker.StackFrame frame) {
        String type = frame.getClassName().substring(MOD.length());
        return type.substring(0, type.lastIndexOf('.') + 1).replace('.', '/') + frame.getFileName() + ":" + frame.getLineNumber();
    }

    static void world(ServerLevel level, String category, String message, int suppressed, Object[] values) {
        SceneWindow window = currentWindow(level);
        boolean trace = mode != Mode.OFF && window != null;
        boolean ring = ringInterested(level);
        if (!trace && !ring) return;
        String formatted = GameplayLog.format(message, values);
        // SceneGeometry emits its dedicated geo row; duplicating the human-readable MCYGEOMETRY payload as ev breaks its reader.
        if (category.equals("layout") && formatted.startsWith("MCYGEOMETRY")) return;
        JsonObject body = new JsonObject();
        body.addProperty("cat", category);
        body.addProperty("msg", formatted);
        body.add("pos", JsonNull.INSTANCE);
        if (suppressed > 0) body.addProperty("sup", suppressed);
        if (trace) emit(level, window, null, "ev", body, level.getGameTime());
        if (ring) emitRing(level, null, "ev", body, level.getGameTime(), false);
    }

    static void changed(YukkuriEntity entity, String key, String before, String after) {
        boolean trace = recorded(entity);
        boolean ring = ringInterested(entity);
        if (!trace && !ring) return;
        if (mode == Mode.LIGHT && "behavior.animation".equals(key)) {
            ActorCache cache = ACTORS.get(entity.getUUID());
            if (cache != null) {
                if (Objects.equals(after, cache.lastAnimation)) return;
                cache.lastAnimation = after;
            }
        }
        JsonObject body = new JsonObject();
        body.addProperty("key", key);
        body.addProperty("a", before);
        body.addProperty("b", after);
        if (trace) emit(entity, windowFor(entity), "ch", body);
        if (ring) emitRing((ServerLevel) entity.level(), entity.getUUID().toString(), "ch", body, entity.level().getGameTime(), false);
    }

    static void relationChanged(UUID from, UUID to, int before, int after) {
        if (mode == Mode.DENSE) MCYukkuri.LOGGER.info("[status] relation {} -> {}: {} -> {}", from, to, before, after);
    }

    /** Geometry rows retain their existing payload and gain the same envelope as other records. */
    public static void geometry(ServerLevel level, JsonObject row) {
        SceneWindow window = currentWindow(level);
        if (mode == Mode.OFF || window == null) return;
        String uuid = row.has("uuid") ? row.get("uuid").getAsString() : null;
        emit(level, window, uuid, "geo", row, level.getGameTime());
    }

    private static void emit(Entity entity, SceneWindow window, String kind, JsonObject body) {
        emit(entity, window, kind, body, entity.level().getGameTime());
    }

    private static void emit(Entity entity, SceneWindow window, String kind, JsonObject body, long tick) {
        emit((ServerLevel) entity.level(), window, entity.getUUID().toString(), kind, body, tick);
    }

    private static void emit(ServerLevel level, SceneWindow window, String uuid, String kind, JsonObject body, long tick) {
        if (mode == Mode.OFF) return;
        String runId;
        long seq;
        synchronized (LOG_LOCK) {
            runId = run;
            seq = ++sequence;
        }
        JsonObject envelope = TraceRing.envelope(runId, seq, tick, level.dimension().location().toString(),
                window == null ? null : window.scene(), uuid, kind, body);
        String line = GSON.toJson(envelope);
        MCYukkuri.LOGGER.info("[trace] {}", line);
        DebugRecord.traceLine(line);
        modeBytes += line.getBytes(StandardCharsets.UTF_8).length + 1L;
    }

    private TraceRecorder() {}
}
