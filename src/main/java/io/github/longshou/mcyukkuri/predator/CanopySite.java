package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HeadTop;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.life.NestDoorway;
import io.github.longshou.mcyukkuri.life.NestSupport;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The 2x2 canopy aerie origin, its pad centre, exterior branch approach stand, and ground height below. */
record CanopySite(BlockPos cell, Vec3 pad, Vec3 stand, int height, double cover, List<BlockPos> clearing) {
    static final int MIN_HEIGHT = 4, MAX_HEIGHT = 12;
    private static final int MAX_CLEAR_LEAVES = 2;

    static boolean tree(BlockState block) { return block.is(BlockTags.LOGS) || block.is(BlockTags.LEAVES); }

    static boolean leafTop(ServerLevel level, BlockPos pos, BlockState state) {
        // Vanilla leaves reject mounted blocks, but their full collision top still carries a sole.
        return state.is(BlockTags.LEAVES) && Block.isFaceFull(state.getCollisionShape(level, pos), Direction.UP);
    }

    static BlockPos cellAt(BlockPos origin, int part) { return origin.offset(part & 1, 0, part >> 1); }

    static boolean inFootprint(BlockPos origin, BlockPos pos) {
        int dx = pos.getX() - origin.getX(), dz = pos.getZ() - origin.getZ();
        return pos.getY() == origin.getY() && dx >= 0 && dx <= 1 && dz >= 0 && dz <= 1;
    }

    static CanopySite inspect(ServerLevel level, YukkuriEntity body, BlockPos cell) {
        return inspect(level, body, cell, false);
    }

    static CanopySite inspect(ServerLevel level, YukkuriEntity body, BlockPos cell, boolean initialSpawn) {
        if (!level.hasChunksAt(cell.offset(-2, 0, -2), cell.offset(3, 0, 3))
                || !level.getWorldBorder().isWithinBounds(cell)) return null;
        var state = level.getBlockState(cell);
        boolean existing = state.is(ModBlocks.PREDATOR_NEST.get());
        if (existing && state.getValue(LargeNestBlock.PART) != 0) return null;
        var clearing = new ArrayList<BlockPos>(MAX_CLEAR_LEAVES);
        for (int part = 0; part < 4; part++) {
            var partCell = cellAt(cell, part);
            if (!level.getWorldBorder().isWithinBounds(partCell)) return null;
            var below = partCell.below();
            var support = level.getBlockState(below);
            if (!tree(support) || !support.getFluidState().isEmpty() || !NestSupport.below(level, partCell)) return null;
            var partState = level.getBlockState(partCell);
            if (existing) {
                if (!partState.is(ModBlocks.PREDATOR_NEST.get()) || !LargeNestBlock.origin(partState, partCell).equals(cell))
                    return null;
            } else {
                boolean ok = part == 0 ? buildable(partState) : partState.canBeReplaced();
                if (!ok) {
                    if (initialSpawn && clearable(partState) && clearing.size() < MAX_CLEAR_LEAVES)
                        clearing.add(partCell.immutable());
                    else return null;
                }
            }
        }
        int height = cell.getY() - groundY(level, cell);
        if (height < MIN_HEIGHT || height > MAX_HEIGHT) return null;
        // Validate the real 2x2 aerie centre and its headroom (including headwear).
        double top = ModBlocks.PREDATOR_NEST.get().defaultBlockState().getCollisionShape(level, cell).max(Direction.Axis.Y);
        var pad = LargeNestBlock.centreOf(cell).add(0, top, 0);
        var box = headroomBox(body, pad);
        if (initialSpawn) {
            for (var pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                    BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
                if (pos.getY() <= cell.getY() || clearing.contains(pos)) continue;
                var block = level.getBlockState(pos);
                if (!block.getCollisionShape(level, pos).isEmpty()) {
                    if (clearable(block) && clearing.size() < MAX_CLEAR_LEAVES) clearing.add(pos.immutable());
                    else return null;
                }
            }
        }
        boolean hasRoof = false;
        for (int part = 0; part < 4; part++) {
            var above = cellAt(cell, part).above();
            if (clearing.contains(above)) above = above.above();
            if (body.life().covered(above)) { hasRoof = true; break; }
        }
        if (!hasRoof) return null;
        if (clearing.isEmpty()) {
            if (!clearBody(level, body, pad)) return null;
        } else {
            for (var pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                    BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
                if (clearing.contains(pos) || inFootprint(cell, pos)) continue;
                if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) return null;
            }
        }
        var stand = exteriorStand(level, body, cell, existing);
        if (stand == null || !visibleFromGround(level, body, cell, pad, clearing)) return null;
        int covered = 0;
        for (int z = -1; z <= 2; z++) for (int x = -1; x <= 2; x++) {
            var over = cell.offset(x, 1, z);
            if (tree(level.getBlockState(over)) && !clearing.contains(over)) covered++;
            boolean outside = x < 0 || x > 1 || z < 0 || z > 1;
            if (outside && tree(level.getBlockState(cell.offset(x, 0, z)))) covered++;
        }
        return new CanopySite(cell.immutable(), pad, stand, height, covered / 28.0, List.copyOf(clearing));
    }

    /** Exterior covered branch cell beside the 2x2 footprint, matching LifeHome.entrance / NestDoorway.openPerimeter2x2. */
    private static Vec3 exteriorStand(ServerLevel level, YukkuriEntity body, BlockPos origin, boolean existing) {
        if (existing) {
            var stand = body.life().homeEntrance(origin);
            if (stand != null && !inFootprint(origin, BlockPos.containing(stand))
                    && stand.distanceToSqr(LargeNestBlock.centreOf(origin)) <= 3.0
                    && SurfaceApproach.supported(body, stand) && clearBody(level, body, stand))
                return stand;
            return null;
        }
        // Run the exact same perimeter scan and acceptance test that LifeHome.entrance uses post-placement so the
        // first chosen cell can never differ once the 2x2 aerie is placed; then verify headwear clearance on that cell.
        double half = body.getBbWidth() * .5;
        var stand = NestDoorway.openPerimeter2x2(origin, pos -> {
            if (!level.hasChunkAt(pos) || !body.life().covered(pos)
                    || !level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) return false;
            var below = level.getBlockState(pos.below());
            if (!(below.isFaceSturdy(level, pos.below(), Direction.UP) || leafTop(level, pos.below(), below))) return false;
            var bodyBox = new AABB(pos.getX() + .5 - half, pos.getY(), pos.getZ() + .5 - half,
                    pos.getX() + .5 + half, pos.getY() + body.getBbHeight(), pos.getZ() + .5 + half);
            return level.noCollision(body, bodyBox) && SurfaceApproach.supported(body, Vec3.atBottomCenterOf(pos));
        });
        return stand != null && clearBody(level, body, stand) ? stand : null;
    }

    boolean reachable(YukkuriEntity body) {
        return body.predator().canFlyToFeet(stand);
    }

    static boolean buildable(BlockState state) { return state.isAir() || state.is(ModBlocks.PREDATOR_NEST_FRAME.get()); }

    /** Both survey and placement consult the physical frame before another founder can continue it. */
    static boolean available(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.isAir() || state.is(ModBlocks.PREDATOR_NEST_FRAME.get())
                && level.getBlockEntity(pos) instanceof PredatorNestFrameBlock.FrameEntity frame && frame.available(level);
    }

    private static boolean clearable(BlockState state) {
        return state.is(BlockTags.LEAVES) && state.hasProperty(LeavesBlock.PERSISTENT)
                && !state.getValue(LeavesBlock.PERSISTENT) && state.getFluidState().isEmpty();
    }

    /** Body footprint extended vertically to the highest worn headwear (same {@link HeadTop#height} source as BedContainer). */
    static AABB headroomBox(YukkuriEntity body, Vec3 feet) {
        var box = body.getBoundingBox().move(feet.subtract(body.position()));
        return box.setMaxY(PredatorFlight.headroomTop(feet.y, body.getBbHeight(), HeadTop.height(body)));
    }

    static boolean clearBody(ServerLevel level, YukkuriEntity body, Vec3 feet) {
        return level.noCollision(body, headroomBox(body, feet));
    }

    /** Heightmap finds exposed terrain, but a branch of logs also counts. Look below the tree in that column. */
    static int groundY(ServerLevel level, BlockPos from) {
        return groundY(level, from, MAX_HEIGHT);
    }

    static int groundY(ServerLevel level, BlockPos from, int depth) {
        int top = Math.min(from.getY(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, from.getX(), from.getZ()));
        var cursor = new BlockPos.MutableBlockPos();
        for (int y = top - 1; y >= Math.max(level.getMinBuildHeight(), from.getY() - depth - 1); y--) {
            var state = level.getBlockState(cursor.set(from.getX(), y, from.getZ()));
            if (state.blocksMotion() && !tree(state)) return y + 1;
        }
        return from.getY() - depth - 1;
    }

    private static boolean visibleFromGround(ServerLevel level, YukkuriEntity body, BlockPos cell, Vec3 pad, List<BlockPos> clearing) {
        var centerCell = BlockPos.containing(pad);
        for (var side : Direction.Plane.HORIZONTAL) {
            var column = centerCell.relative(side, 6);
            if (!level.hasChunkAt(column)) continue;
            int ground = groundY(level, column);
            if (ground >= cell.getY() || cell.getY() - ground > MAX_HEIGHT) continue;
            double edge = 1.0;
            var start = pad.add(side.getStepX() * edge, body.getBbHeight() * .8, side.getStepZ() * edge);
            var end = Vec3.atBottomCenterOf(column.atY(ground)).add(0, 1.5, 0);
            if (clearing.contains(BlockPos.containing(start))) {
                // Only the prospective opening is omitted from the ray. Solid support below it still occludes the pad.
                start = start.lerp(end, .15);
                if (start.y < cell.getY()) continue;
            }
            if (level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body))
                    .getType() == HitResult.Type.MISS) return true;
        }
        return false;
    }
}
