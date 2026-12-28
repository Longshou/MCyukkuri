package io.github.longshou.mcyukkuri.settlement;

import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/** Transient core candidates, isolated by level instance and bucketed by chunk. No world queries during registration. */
final class LoadedShelters {
    private static final Map<ServerLevel, ShelterGrid<ShelterBlockEntity>> LEVELS = new IdentityHashMap<>();
    /** The order of BlockPos.betweenClosed: x changes fastest, then y, then z. */
    private static final Comparator<ShelterBlockEntity> POSITION_ORDER = Comparator
            .comparingInt((ShelterBlockEntity core) -> core.getBlockPos().getZ())
            .thenComparingInt(core -> core.getBlockPos().getY())
            .thenComparingInt(core -> core.getBlockPos().getX());

    static void register(ServerLevel level, ShelterBlockEntity core) {
        // Chunk-load candidates may not have their level assigned yet. Query verifies their actual identity later.
        if (core.isRemoved() || core.getLevel() != null && core.getLevel() != level) return;
        var pos = core.getBlockPos();
        LEVELS.computeIfAbsent(level, key -> new ShelterGrid<>()).put(pos.getX(), pos.getY(), pos.getZ(), core);
    }

    static void unregister(ServerLevel level, ShelterBlockEntity core) {
        var grid = LEVELS.get(level);
        if (grid == null) return;
        var pos = core.getBlockPos();
        if (grid.remove(pos.getX(), pos.getY(), pos.getZ(), core) && grid.isEmpty()) LEVELS.remove(level);
    }

    static List<ShelterBlockEntity> within(ServerLevel level, BlockPos first, BlockPos second) {
        var grid = LEVELS.get(level);
        if (grid == null) return List.of();
        int minX = Math.min(first.getX(), second.getX()), maxX = Math.max(first.getX(), second.getX());
        int minY = Math.min(first.getY(), second.getY()), maxY = Math.max(first.getY(), second.getY());
        int minZ = Math.min(first.getZ(), second.getZ()), maxZ = Math.max(first.getZ(), second.getZ());
        // Read the existing map only: getBlockEntity could instantiate a pending block entity.
        return grid.within(minX, minY, minZ, maxX, maxY, maxZ,
                (cx, cz) -> level.getChunkSource().getChunkNow(cx, cz),
                (loaded, core) -> core.getLevel() == level && !core.isRemoved()
                        && loaded.getBlockEntities().get(core.getBlockPos()) == core,
                POSITION_ORDER);
    }

    /** First loaded BURROW core within {@code radius} horizontally on {@code target.getY()} containing {@code target}, in betweenClosed order. */
    static ShelterBlockEntity findBurrowContaining(ServerLevel level, BlockPos target, int radius) {
        var grid = LEVELS.get(level);
        if (grid == null) return null;
        int px = target.getX(), py = target.getY(), pz = target.getZ();
        return grid.findFirst(px - radius, py, pz - radius, px + radius, py, pz + radius,
                (cx, cz) -> level.getChunkSource().getChunkNow(cx, cz),
                (loaded, core) -> core.getLevel() == level && !core.isRemoved()
                        && loaded.getBlockEntities().get(core.getBlockPos()) == core
                        && core.kind() == ShelterBlock.Kind.BURROW && core.contains(target));
    }

    static void clear(ServerLevel level) { LEVELS.remove(level); }
    static void clear(MinecraftServer server) { LEVELS.keySet().removeIf(level -> level.getServer() == server); }
    private LoadedShelters() {}
}
