package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;

/** Block reads for observations must never call ServerChunkCache.getChunk(create=true). */
final class TraceBlocks implements BlockGetter {
    private final ServerLevel level;
    private boolean missing;

    private TraceBlocks(ServerLevel level) { this.level = level; }

    /** Vanilla Entity.isInWall geometry, with unknown instead of loading a missing chunk. */
    static Boolean inWall(YukkuriEntity entity) {
        if (entity.noPhysics) return false;
        var blocks = new TraceBlocks((ServerLevel) entity.level());
        float width = entity.getBbWidth() * .8F;
        AABB box = AABB.ofSize(entity.getEyePosition(), width, 1.0E-6, width);
        boolean hit = BlockPos.betweenClosedStream(box).anyMatch(pos -> {
            BlockState state = blocks.getBlockState(pos);
            return !state.isAir() && state.isSuffocating(blocks, pos)
                    && Shapes.joinIsNotEmpty(state.getCollisionShape(blocks, pos)
                    .move(pos.getX(), pos.getY(), pos.getZ()), Shapes.create(box), BooleanOp.AND);
        });
        return blocks.missing ? null : hit;
    }

    /** Highest solid collision surface directly under the entity's XZ footprint within 1.5 blocks below feet, or null if chunk missing. */
    static Double groundY(YukkuriEntity entity) {
        var blocks = new TraceBlocks((ServerLevel) entity.level());
        AABB box = entity.getBoundingBox();
        int x0 = Mth.floor(box.minX + 1e-4), x1 = Mth.floor(box.maxX - 1e-4);
        int z0 = Mth.floor(box.minZ + 1e-4), z1 = Mth.floor(box.maxZ - 1e-4);
        int y0 = Mth.floor(box.minY - 1.5), y1 = Mth.floor(box.minY + 1e-3);
        double best = Double.NEGATIVE_INFINITY;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) for (int y = y0; y <= y1; y++) {
            pos.set(x, y, z);
            BlockState state = blocks.getBlockState(pos);
            if (state.isAir()) continue;
            var shape = state.getCollisionShape(blocks, pos);
            if (shape.isEmpty()) continue;
            for (AABB part : shape.toAabbs()) {
                if (x + part.maxX <= box.minX + 1e-4 || x + part.minX >= box.maxX - 1e-4
                        || z + part.maxZ <= box.minZ + 1e-4 || z + part.minZ >= box.maxZ - 1e-4) continue;
                double top = y + part.maxY;
                if (top <= box.minY + 0.05 && top > best) best = top;
            }
        }
        return blocks.missing || !Double.isFinite(best) ? null : best;
    }

    @Override public BlockState getBlockState(BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) return Blocks.VOID_AIR.defaultBlockState();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk != null) return chunk.getBlockState(pos);
        missing = true;
        return Blocks.AIR.defaultBlockState();
    }

    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public BlockEntity getBlockEntity(BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk != null) return chunk.getBlockEntities().get(pos);
        missing = true;
        return null;
    }
    @Override public int getHeight() { return level.getHeight(); }
    @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
}
