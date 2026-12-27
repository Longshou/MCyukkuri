package io.github.longshou.mcyukkuri.world;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import io.github.longshou.mcyukkuri.settlement.site.SiteTier;
import io.github.longshou.mcyukkuri.settlement.site.WildSettlementStructure;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.world.FinderLogic.Entry;
import io.github.longshou.mcyukkuri.world.FinderLogic.Filter;
import io.github.longshou.mcyukkuri.world.FinderLogic.LivingForm;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Server-side non-loading finder for yukkuri households, settlements, solo individuals,
 * predator nests, and predicted worldgen settlements within {@link FinderLogic#RANGE} blocks.
 */
public final class YukkuriFinder {
    private static final ResourceKey<StructureSet> WILD_SETTLEMENT_SET =
            ResourceKey.create(Registries.STRUCTURE_SET, MCYukkuri.id("wild_settlement"));
    private static final long STRUCTURE_CACHE_TICKS = 6000L;
    private static final int STRUCTURE_GRID_CHUNKS = 8;
    private static final int MAX_STRUCTURE_PREDICTS = 6;
    private static final int SITE_DEDUPE_SQ = 32 * 32;

    private record CacheKey(ResourceKey<Level> dimension, int cellX, int cellZ) {}
    private record CachedStructures(long computedAt, double elapsedMs, List<Entry> entries) {}
    private record FixedHeight(int minY, int height) implements LevelHeightAccessor {
        @Override public int getHeight() { return height; }
        @Override public int getMinBuildHeight() { return minY; }
    }

    private static final Map<CacheKey, CachedStructures> STRUCTURE_CACHE = new ConcurrentHashMap<>();
    private static final Set<CacheKey> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final AtomicLong EPOCH = new AtomicLong();
    private static final ExecutorService STRUCTURE_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        var t = new Thread(r, "mcyukkuri-finder");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static volatile double lastStructureScanMs = -1.0;

    private YukkuriFinder() {}

    public static void stopped(ServerStoppedEvent event) {
        EPOCH.incrementAndGet();
        STRUCTURE_CACHE.clear();
        IN_FLIGHT.clear();
        lastStructureScanMs = -1.0;
    }

    public static double lastStructureScanMs() {
        return lastStructureScanMs;
    }

    public record SearchResult(List<Entry> entries, Set<String> deadKeys, double structureMs, boolean structuresPending) {}

    /** Collect every discoverable entry matching {@code filter} around {@code origin} in {@code level}. */
    public static SearchResult search(ServerLevel level, BlockPos origin, UUID viewerId, Filter filter) {
        var settlementData = SettlementData.get(level);
        var familyData = FamilyData.get(level);
        var worldData = YukkuriWorldData.get(level);
        var dimension = level.dimension();
        int ox = origin.getX(), oz = origin.getZ();
        double rangeSq = (double) FinderLogic.RANGE * FinderLogic.RANGE;

        var candidates = new ArrayList<Entry>();
        var deadKeys = new HashSet<String>();
        var groupedIds = new HashSet<UUID>();

        // 1. SettlementData groups (loaded and unloaded).
        for (var group : settlementData.groups()) {
            groupedIds.addAll(group.memberIds());
            if (group.leader != null) groupedIds.add(group.leader);

            String key = "group:" + group.id;
            double dx = group.center.getX() - ox;
            double dz = group.center.getZ() - oz;
            if (dx * dx + dz * dz > rangeSq) continue;

            var species = new LinkedHashSet<String>();
            var subs = new LinkedHashSet<String>();
            int count = 0;
            boolean aquatic = false;
            boolean anyLoaded = false;

            for (UUID memberId : group.memberIds()) {
                if (isOtherPlayersPet(level, worldData, memberId, viewerId)) continue;
                var loaded = loadedYukkuri(level, memberId);
                if (loaded != null) {
                    anyLoaded = true;
                    if (!loaded.isAlive()) continue;
                    count++;
                    species.add(loaded.getVariant().assetId());
                    var kind = loaded.subspecies().kind();
                    if (kind != SubspeciesLife.Kind.NORMAL) subs.add(kind.name().toLowerCase(Locale.ROOT));
                    if (loaded.profile().aquatic()) aquatic = true;
                } else {
                    var person = familyData.person(memberId);
                    if (person != null) {
                        if (person.status != FamilyData.Status.ALIVE || worldData.isCaptured(memberId)) continue;
                        count++;
                        if (person.variant != null && !person.variant.isEmpty()) species.add(person.variant);
                    } else if (group.kind == SettlementData.Kind.BANDITS) {
                        // Bandits are not registered in FamilyData; trust their live roster while unloaded.
                        count++;
                    }
                }
            }

            if (count == 0) {
                if (anyLoaded || !group.memberIds().isEmpty()) deadKeys.add(key);
                continue;
            }

            LivingForm form = classifyGroup(settlementData, group, aquatic);
            candidates.add(new Entry(
                    key, form, group.hasLeaderOffice, true, aquatic, count,
                    List.copyOf(species), List.copyOf(subs),
                    group.center.getX(), group.center.getY(), group.center.getZ()));
        }

        // 2. Gather nearby FamilyData records and loaded YukkuriEntities not belonging to a SettlementData group.
        var people = new HashMap<UUID, FamilyData.Person>();
        var loadedById = new HashMap<UUID, YukkuriEntity>();
        var allIds = new LinkedHashSet<UUID>();

        familyData.forEachNear(dimension, ox, oz, FinderLogic.RANGE, person -> {
            if (person.status != FamilyData.Status.ALIVE) return;
            if (person.position == null || !dimension.equals(person.position.dimension())) return;
            if (groupedIds.contains(person.id)) return;
            if (worldData.isCaptured(person.id)) return;
            double dx = person.position.pos().getX() - ox;
            double dz = person.position.pos().getZ() - oz;
            if (dx * dx + dz * dz > rangeSq) return;
            if (isOtherPlayersPet(level, worldData, person.id, viewerId)) return;
            people.put(person.id, person);
            allIds.add(person.id);
        });

        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof YukkuriEntity y) || !y.isAlive()) continue;
            UUID id = y.getUUID();
            if (groupedIds.contains(id)) continue;
            if (isOtherPlayersPet(level, worldData, id, viewerId)) continue;
            double dx = y.getX() - ox;
            double dz = y.getZ() - oz;
            if (dx * dx + dz * dz > rangeSq) continue;
            loadedById.put(id, y);
            allIds.add(id);
        }

        // Cluster related individuals (partner / parent-child / foster / shared loaded home) into households.
        var parentMap = new HashMap<UUID, UUID>();
        for (UUID id : allIds) parentMap.put(id, id);
        var homeOwners = new HashMap<BlockPos, UUID>();

        for (UUID id : allIds) {
            var person = people.get(id);
            if (person != null) {
                unionIfPresent(parentMap, allIds, id, person.partner());
                unionIfPresent(parentMap, allIds, id, person.mother);
                unionIfPresent(parentMap, allIds, id, person.father);
                if (person.foster() != null) unionIfPresent(parentMap, allIds, id, person.foster().parent());
            }
            var loaded = loadedById.get(id);
            if (loaded != null) {
                unionIfPresent(parentMap, allIds, id, loaded.family().partner());
                unionIfPresent(parentMap, allIds, id, loaded.family().mother());
                unionIfPresent(parentMap, allIds, id, loaded.family().father());
                GlobalPos home = loaded.life().home();
                if (home != null && dimension.equals(home.dimension())) {
                    UUID prev = homeOwners.putIfAbsent(home.pos(), id);
                    if (prev != null) union(parentMap, id, prev);
                }
            }
        }

        var clusters = new HashMap<UUID, List<UUID>>();
        for (UUID id : allIds) {
            clusters.computeIfAbsent(find(parentMap, id), unused -> new ArrayList<>()).add(id);
        }

        for (var cluster : clusters.entrySet()) {
            var members = cluster.getValue();
            if (members.isEmpty()) continue;
            // Deterministic cluster key from its minimum UUID.
            UUID minId = members.getFirst();
            for (UUID id : members) if (id.compareTo(minId) < 0) minId = id;

            var species = new LinkedHashSet<String>();
            var subs = new LinkedHashSet<String>();
            boolean aquatic = false;
            boolean predator = false;
            BlockPos predatorNest = null;
            BlockPos anchor = null;
            long sumX = 0, sumY = 0, sumZ = 0;
            int posCount = 0;

            for (UUID id : members) {
                var loaded = loadedById.get(id);
                if (loaded != null) {
                    var variant = loaded.getVariant();
                    species.add(variant.assetId());
                    if (variant.isPredator()) predator = true;
                    var kind = loaded.subspecies().kind();
                    if (kind != SubspeciesLife.Kind.NORMAL) subs.add(kind.name().toLowerCase(Locale.ROOT));
                    if (loaded.profile().aquatic()) aquatic = true;
                    var home = loaded.life().home();
                    if (home != null && dimension.equals(home.dimension())) {
                        if (variant.isPredator() && level.hasChunkAt(home.pos())
                                && level.getBlockState(home.pos()).is(ModBlocks.PREDATOR_NEST.get())) {
                            predatorNest = home.pos();
                        }
                        if (anchor == null) anchor = home.pos();
                    }
                    sumX += loaded.blockPosition().getX();
                    sumY += loaded.blockPosition().getY();
                    sumZ += loaded.blockPosition().getZ();
                    posCount++;
                } else {
                    var person = people.get(id);
                    if (person == null) continue;
                    if (person.variant != null && !person.variant.isEmpty()) {
                        species.add(person.variant);
                        var v = YukkuriVariant.fromAssetId(person.variant);
                        if (v != null && v.isPredator()) predator = true;
                    }
                    var pos = person.position.pos();
                    sumX += pos.getX();
                    sumY += pos.getY();
                    sumZ += pos.getZ();
                    posCount++;
                }
            }

            if (posCount == 0) continue;
            BlockPos center = predatorNest != null ? predatorNest
                    : anchor != null ? anchor
                    : new BlockPos((int) (sumX / posCount), (int) (sumY / posCount), (int) (sumZ / posCount));

            LivingForm form;
            String key;
            if (predator && (predatorNest != null || members.size() >= 1)) {
                form = LivingForm.PREDATOR_NEST;
                key = predatorNest != null ? "prednest:" + predatorNest.asLong() : "pred:" + minId;
            } else if (aquatic) {
                form = LivingForm.AQUATIC;
                key = "family:" + minId;
            } else if (members.size() >= 2) {
                form = LivingForm.FAMILY;
                key = "family:" + minId;
            } else {
                form = LivingForm.SOLO;
                key = "person:" + minId;
            }

            candidates.add(new Entry(
                    key, form, false, true, aquatic, members.size(),
                    List.copyOf(species), List.copyOf(subs),
                    center.getX(), center.getY(), center.getZ()));
        }

        // 3. Ungenerated worldgen settlements (background-computed, cached, zero chunk loads, zero main-thread stall).
        double structureMs = 0.0;
        boolean structuresPending = false;
        if (filter.living().wantsStructures() && !filter.hasSpecies() && !filter.hasSubspecies()) {
            var lookup = findStructuresCached(level, origin);
            structureMs = lookup.elapsedMs();
            structuresPending = lookup.pending();
            for (var entry : lookup.entries()) {
                // Skip if a real SettlementData site or forest group already exists near this spot.
                if (nearExistingSiteOrForest(settlementData, entry.x(), entry.z())) continue;
                candidates.add(entry);
            }
        }

        var sorted = FinderLogic.select(candidates, filter, ox, oz, FinderLogic.RANGE);
        return new SearchResult(sorted, deadKeys, structureMs, structuresPending);
    }

    private static LivingForm classifyGroup(SettlementData data, SettlementData.Group group, boolean aquatic) {
        return switch (group.kind) {
            case BANDITS -> LivingForm.BANDITS;
            case FAMILY -> aquatic ? LivingForm.AQUATIC : LivingForm.FAMILY;
            case FOREST -> {
                var site = data.site(group.siteId);
                if (site == null) yield LivingForm.CAVE;
                if (site.tier == SiteTier.BAND) yield LivingForm.BAND;
                yield group.hasLeaderOffice ? LivingForm.VILLAGE_LED : LivingForm.VILLAGE;
            }
        };
    }

    private static boolean nearExistingSiteOrForest(SettlementData data, int x, int z) {
        for (var site : data.sites()) {
            double dx = site.origin.getX() - x;
            double dz = site.origin.getZ() - z;
            if (dx * dx + dz * dz <= SITE_DEDUPE_SQ) return true;
        }
        for (var group : data.groups()) {
            if (group.kind != SettlementData.Kind.FOREST) continue;
            double dx = group.center.getX() - x;
            double dz = group.center.getZ() - z;
            if (dx * dx + dz * dz <= SITE_DEDUPE_SQ) return true;
        }
        return false;
    }

    private static YukkuriEntity loadedYukkuri(ServerLevel level, UUID id) {
        return level.getEntity(id) instanceof YukkuriEntity y ? y : null;
    }

    private static boolean isOtherPlayersPet(ServerLevel level, YukkuriWorldData worldData, UUID entityId, UUID viewerId) {
        UUID owner = null;
        var loaded = loadedYukkuri(level, entityId);
        if (loaded != null) {
            owner = Custody.view(loaded).owner();
        } else {
            owner = worldData.ownerOf(entityId);
        }
        return owner != null && (viewerId == null || !owner.equals(viewerId));
    }

    private static UUID find(Map<UUID, UUID> parent, UUID id) {
        UUID cur = id;
        while (!cur.equals(parent.get(cur))) cur = parent.get(cur);
        UUID root = cur;
        cur = id;
        while (!cur.equals(root)) {
            UUID next = parent.get(cur);
            parent.put(cur, root);
            cur = next;
        }
        return root;
    }

    private static void unionIfPresent(Map<UUID, UUID> parent, Set<UUID> present, UUID a, UUID b) {
        if (b != null && present.contains(b)) union(parent, a, b);
    }

    private static void union(Map<UUID, UUID> parent, UUID a, UUID b) {
        UUID ra = find(parent, a);
        UUID rb = find(parent, b);
        if (!ra.equals(rb)) {
            if (ra.compareTo(rb) < 0) parent.put(rb, ra);
            else parent.put(ra, rb);
        }
    }

    private record StructureLookup(double elapsedMs, boolean pending, List<Entry> entries) {}

    /**
     * Returns cached predicted {@code mcyukkuri:wild_settlement} positions immediately on the server thread.
     * On a cache miss, schedules a daemon background scan using pure generator math (zero chunk loads, zero stall).
     */
    private static StructureLookup findStructuresCached(ServerLevel level, BlockPos origin) {
        var dim = level.dimension();
        int cellX = Math.floorDiv(origin.getX() >> 4, STRUCTURE_GRID_CHUNKS);
        int cellZ = Math.floorDiv(origin.getZ() >> 4, STRUCTURE_GRID_CHUNKS);
        var cacheKey = new CacheKey(dim, cellX, cellZ);
        long now = level.getGameTime();
        var cached = STRUCTURE_CACHE.get(cacheKey);
        if (cached != null && now >= cached.computedAt() && now - cached.computedAt() < STRUCTURE_CACHE_TICKS) {
            return new StructureLookup(cached.elapsedMs(), false, cached.entries());
        }

        var setRegistry = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET);
        var setHolder = setRegistry.getHolder(WILD_SETTLEMENT_SET).orElse(null);
        if (setHolder == null || !(setHolder.value().placement() instanceof RandomSpreadStructurePlacement spread)) {
            return new StructureLookup(0.0, false, List.of());
        }

        var structureSet = setHolder.value();
        var generator = level.getChunkSource().getGenerator();
        var genState = level.getChunkSource().getGeneratorState();
        long seed = genState.getLevelSeed();
        int spacing = spread.spacing();
        int searchCenterX = (cellX * STRUCTURE_GRID_CHUNKS + STRUCTURE_GRID_CHUNKS / 2) << 4;
        int searchCenterZ = (cellZ * STRUCTURE_GRID_CHUNKS + STRUCTURE_GRID_CHUNKS / 2) << 4;
        int chunkReach = FinderLogic.RANGE >> 4;
        int rxMin = Math.floorDiv((searchCenterX >> 4) - chunkReach, spacing);
        int rxMax = Math.floorDiv((searchCenterX >> 4) + chunkReach, spacing);
        int rzMin = Math.floorDiv((searchCenterZ >> 4) - chunkReach, spacing);
        int rzMax = Math.floorDiv((searchCenterZ >> 4) + chunkReach, spacing);
        double maxSq = (double) FinderLogic.RANGE * FinderLogic.RANGE;

        var loadedEntries = new ArrayList<Entry>();
        var unloadedCandidates = new ArrayList<ChunkPos>();
        var seenChunks = new HashSet<ChunkPos>();
        for (int rz = rzMin; rz <= rzMax; rz++) {
            for (int rx = rxMin; rx <= rxMax; rx++) {
                // RandomSpreadStructurePlacement takes chunk coordinates and divides by spacing internally.
                ChunkPos candidate = spread.getPotentialStructureChunk(seed, rx * spacing, rz * spacing);
                if (!seenChunks.add(candidate)) continue;
                int mx = candidate.getMiddleBlockX();
                int mz = candidate.getMiddleBlockZ();
                double dx = mx - searchCenterX;
                double dz = mz - searchCenterZ;
                if (dx * dx + dz * dz > maxSq) continue;
                if (!spread.isStructureChunk(genState, candidate.x, candidate.z)) continue;

                var loadedChunk = level.getChunkSource().getChunkNow(candidate.x, candidate.z);
                if (loadedChunk != null) {
                    for (var sel : structureSet.structures()) {
                        var start = loadedChunk.getStartForStructure(sel.structure().value());
                        if (start != null && start.isValid()
                                && sel.structure().value() instanceof WildSettlementStructure ws) {
                            loadedEntries.add(structureEntry(candidate, ws.tier(), start.getBoundingBox().getCenter()));
                            break;
                        }
                    }
                    continue;
                }
                unloadedCandidates.add(candidate);
            }
        }
        unloadedCandidates.sort((a, b) -> {
            double da = Math.pow(a.getMiddleBlockX() - searchCenterX, 2) + Math.pow(a.getMiddleBlockZ() - searchCenterZ, 2);
            double db = Math.pow(b.getMiddleBlockX() - searchCenterX, 2) + Math.pow(b.getMiddleBlockZ() - searchCenterZ, 2);
            return Double.compare(da, db);
        });

        if (unloadedCandidates.isEmpty()) {
            var done = new CachedStructures(now, 0.0, List.copyOf(loadedEntries));
            STRUCTURE_CACHE.put(cacheKey, done);
            return new StructureLookup(0.0, false, done.entries());
        }

        if (IN_FLIGHT.add(cacheKey)) {
            long epoch = EPOCH.get();
            var registries = level.registryAccess();
            var templateMgr = level.getStructureManager();
            var heightAccessor = new FixedHeight(level.getMinBuildHeight(), level.getHeight());
            var snapshotLoaded = List.copyOf(loadedEntries);
            var snapshotCandidates = List.copyOf(unloadedCandidates);
            var centerLog = new BlockPos(searchCenterX, 0, searchCenterZ).toShortString();
            var server = level.getServer();
            STRUCTURE_EXECUTOR.execute(() -> {
                long startNs = System.nanoTime();
                var found = new ArrayList<>(snapshotLoaded);
                int checked = 0;
                try {
                    for (var candidate : snapshotCandidates) {
                        if (EPOCH.get() != epoch || found.size() >= MAX_STRUCTURE_PREDICTS) break;
                        checked++;
                        var stubEntry = predictStructureStart(registries, generator, genState, templateMgr,
                                heightAccessor, seed, candidate, structureSet);
                        if (stubEntry != null) found.add(stubEntry);
                    }
                } finally {
                    double elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0;
                    int checkedFinal = checked;
                    if (EPOCH.get() == epoch) {
                        lastStructureScanMs = elapsedMs;
                        var frozen = List.copyOf(found);
                        STRUCTURE_CACHE.put(cacheKey, new CachedStructures(now, elapsedMs, frozen));
                        server.execute(() -> {
                            if (EPOCH.get() == epoch) {
                                GameplayLog.world(level, "finder", "structure scan async dim={} center={} checked={}/{} found={} elapsedMs={}",
                                        dim.location(), centerLog, checkedFinal, snapshotCandidates.size(), frozen.size(),
                                        String.format(Locale.ROOT, "%.2f", elapsedMs));
                            }
                        });
                    }
                    IN_FLIGHT.remove(cacheKey);
                }
            });
        }
        return new StructureLookup(0.0, true, cached == null ? loadedEntries : cached.entries());
    }

    private static Entry predictStructureStart(RegistryAccess registries,
                                               ChunkGenerator generator,
                                               ChunkGeneratorStructureState genState,
                                               StructureTemplateManager templateMgr,
                                               LevelHeightAccessor heightAccessor,
                                               long seed, ChunkPos chunkPos, StructureSet structureSet) {
        var pool = new ArrayList<>(structureSet.structures());
        if (pool.isEmpty()) return null;
        var random = new WorldgenRandom(new LegacyRandomSource(0L));
        random.setLargeFeatureSeed(seed, chunkPos.x, chunkPos.z);

        while (!pool.isEmpty()) {
            int totalWeight = 0;
            for (var sel : pool) totalWeight += sel.weight();
            if (totalWeight <= 0) return null;
            int roll = random.nextInt(totalWeight);
            int idx = 0;
            for (int i = 0; i < pool.size(); i++) {
                roll -= pool.get(i).weight();
                if (roll < 0) { idx = i; break; }
            }
            var chosen = pool.remove(idx);
            Holder<Structure> holder = chosen.structure();
            Structure structure = holder.value();
            if (!(structure instanceof WildSettlementStructure ws)) continue;
            var context = new Structure.GenerationContext(
                    registries, generator, generator.getBiomeSource(),
                    genState.randomState(), templateMgr, seed,
                    chunkPos, heightAccessor, biome -> structure.biomes().contains(biome));
            var stub = structure.findValidGenerationPoint(context);
            if (stub.isPresent()) {
                return structureEntry(chunkPos, ws.tier(), stub.get().position());
            }
        }
        return null;
    }

    private static Entry structureEntry(ChunkPos chunkPos, SiteTier tier, BlockPos pos) {
        LivingForm form = tier == SiteTier.VILLAGE ? LivingForm.VILLAGE : LivingForm.BAND;
        return new Entry(
                "struct:" + chunkPos.x + "," + chunkPos.z,
                form, false, false, false, 0,
                List.of(), List.of(),
                pos.getX(), pos.getY(), pos.getZ());
    }
}
