package io.github.longshou.mcyukkuri.settlement.site;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Small natural woodland feature: a grounded fallen trunk with moss and leaves.
 * Some windfalls bridge slightly above a flat terrace as two parallel logs resting on solid end
 * supports, leaving a dry roofed hollow beneath that wild yukkuri can shelter or nest under
 * ({@code NaturalShelter.earth} already accepts logs and moss blocks).
 */
public final class FallenTrunkFeature extends Feature<NoneFeatureConfiguration> {
    public FallenTrunkFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        BlockPos origin = context.origin();
        if (origin.getY() <= level.getMinBuildHeight() + 2 || origin.getY() >= level.getMaxBuildHeight() - 6) return false;
        Holder<Biome> biome = level.getBiome(origin);
        Block logBlock = logFor(biome);
        Block leafBlock = leavesFor(biome);
        Direction.Axis axis = random.nextBoolean() ? Direction.Axis.X : Direction.Axis.Z;
        Direction along = axis == Direction.Axis.X ? Direction.EAST : Direction.SOUTH;
        Direction across = axis == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        return random.nextInt(100) < 45
                ? placeShelterWindfall(level, random, origin, axis, along, across, logBlock, leafBlock)
                : placeMossyLog(level, random, origin, axis, along, across, logBlock);
    }

    private boolean placeShelterWindfall(WorldGenLevel level, RandomSource random, BlockPos origin,
                                         Direction.Axis axis, Direction along, Direction across,
                                         Block logBlock, Block leafBlock) {
        // 5 blocks long (end supports at 0 and 4, 3-block open interior 1..3), 2 logs wide (0 and 1 across).
        int[] baseY = new int[5];
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (int i = 0; i < 5; i++) {
            for (int w = 0; w < 2; w++) {
                BlockPos col = origin.relative(along, i).relative(across, w);
                int y = surfaceY(level, col);
                if (y == Integer.MIN_VALUE || !softDryGround(level, col.atY(y - 1))) return false;
                if (w == 0) baseY[i] = y;
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
        }
        if (maxY - minY > 1) return false;
        int floorY = minY;
        int roofY = floorY + 2;
        for (int i = 0; i < 5; i++) {
            for (int w = 0; w < 2; w++) {
                BlockPos roof = origin.relative(along, i).relative(across, w).atY(roofY);
                if (!replaceable(level, roof) || !replaceable(level, roof.above())) return false;
                if (i >= 1 && i <= 3) {
                    for (int dy = 0; dy < 2; dy++) {
                        BlockPos inside = origin.relative(along, i).relative(across, w).atY(floorY + dy);
                        if (!replaceable(level, inside)) return false;
                    }
                }
            }
        }
        BlockState log = logBlock.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
        BlockState leaves = leafBlock.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        // Solid end supports grounded straight into the soil beneath both ends (never floating).
        for (int i : new int[]{0, 4}) {
            for (int w = 0; w < 2; w++) {
                BlockPos base = origin.relative(along, i).relative(across, w).atY(floorY);
                set(level, base, log);
                set(level, base.above(), log);
                set(level, base.atY(roofY), log);
                if (level.isEmptyBlock(base.below())) set(level, base.below(), Blocks.DIRT.defaultBlockState());
            }
        }
        // Clear dry floor inside and lay roof logs + moss/leaf blanket.
        for (int i = 1; i <= 3; i++) {
            for (int w = 0; w < 2; w++) {
                BlockPos inner = origin.relative(along, i).relative(across, w).atY(floorY);
                if (level.isEmptyBlock(inner.below())) set(level, inner.below(), Blocks.COARSE_DIRT.defaultBlockState());
                set(level, inner, Blocks.AIR.defaultBlockState());
                set(level, inner.above(), Blocks.AIR.defaultBlockState());
                BlockPos roof = inner.atY(roofY);
                set(level, roof, log);
                BlockState cap = ((i + w) % 2 == 0) ? Blocks.MOSS_CARPET.defaultBlockState() : leaves;
                if (replaceable(level, roof.above())) set(level, roof.above(), cap);
            }
            // Sparse leafy overhang along the eaves for natural windfall look and extra shade.
            for (Direction side : new Direction[]{across.getOpposite(), across}) {
                int ew = side == across ? 2 : -1;
                BlockPos eave = origin.relative(along, i).relative(across, ew).atY(roofY);
                if (random.nextInt(3) != 0 && replaceable(level, eave)) set(level, eave, leaves);
            }
        }
        for (int i : new int[]{0, 4}) {
            BlockPos top = origin.relative(along, i).relative(across, random.nextInt(2)).atY(roofY + 1);
            if (replaceable(level, top)) set(level, top, i == 0 ? Blocks.MOSS_CARPET.defaultBlockState() : leaves);
        }
        // Small mushroom beside one butt end.
        BlockPos shroom = origin.relative(along, 0).relative(across, 2).atY(floorY);
        if (replaceable(level, shroom) && softDryGround(level, shroom.below())) {
            set(level, shroom, Blocks.BROWN_MUSHROOM.defaultBlockState());
        }
        return true;
    }

    private boolean placeMossyLog(WorldGenLevel level, RandomSource random, BlockPos origin,
                                  Direction.Axis axis, Direction along, Direction across, Block logBlock) {
        int length = 3 + random.nextInt(3);
        int baseY = surfaceY(level, origin);
        if (baseY == Integer.MIN_VALUE || !softDryGround(level, origin.atY(baseY - 1))) return false;
        for (int i = 0; i < length; i++) {
            BlockPos col = origin.relative(along, i);
            int y = surfaceY(level, col);
            if (y != baseY || !softDryGround(level, col.atY(y - 1)) || !replaceable(level, col.atY(y))) return false;
        }
        BlockState log = logBlock.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
        for (int i = 0; i < length; i++) {
            BlockPos pos = origin.relative(along, i).atY(baseY);
            set(level, pos, log);
            if (random.nextInt(2) == 0 && replaceable(level, pos.above())) {
                set(level, pos.above(), Blocks.MOSS_CARPET.defaultBlockState());
            }
        }
        BlockPos side = origin.relative(along, random.nextInt(length)).relative(across, random.nextBoolean() ? 1 : -1).atY(baseY);
        if (replaceable(level, side) && softDryGround(level, side.below())) {
            set(level, side, random.nextBoolean() ? Blocks.BROWN_MUSHROOM.defaultBlockState() : Blocks.FERN.defaultBlockState());
        }
        return true;
    }

    private static int surfaceY(WorldGenLevel level, BlockPos probe) {
        for (int dy = 2; dy >= -2; dy--) {
            BlockPos pos = probe.above(dy);
            if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) return Integer.MIN_VALUE;
            BlockState below = level.getBlockState(pos.below());
            if (!below.isAir() && !below.is(BlockTags.LEAVES) && !below.is(BlockTags.LOGS)
                    && below.blocksMotion() && replaceable(level, pos)) {
                return pos.getY();
            }
        }
        return Integer.MIN_VALUE;
    }

    private static boolean softDryGround(WorldGenLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return level.getFluidState(pos).isEmpty() && (state.is(BlockTags.DIRT) || state.is(Blocks.MUD));
    }

    private static boolean replaceable(WorldGenLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return level.getFluidState(pos).isEmpty() && (state.isAir() || state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.FERN) || state.is(Blocks.SNOW) || state.is(Blocks.PINK_PETALS)
                || state.is(BlockTags.SMALL_FLOWERS));
    }

    private static void set(WorldGenLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }

    private static Block logFor(Holder<Biome> biome) {
        if (biome.is(Biomes.BIRCH_FOREST) || biome.is(Biomes.OLD_GROWTH_BIRCH_FOREST)) return Blocks.BIRCH_LOG;
        if (biome.is(Biomes.TAIGA) || biome.is(Biomes.OLD_GROWTH_PINE_TAIGA) || biome.is(Biomes.OLD_GROWTH_SPRUCE_TAIGA)) return Blocks.SPRUCE_LOG;
        if (biome.is(Biomes.CHERRY_GROVE)) return Blocks.CHERRY_LOG;
        if (biome.is(Biomes.DARK_FOREST)) return Blocks.DARK_OAK_LOG;
        return Blocks.OAK_LOG;
    }

    private static Block leavesFor(Holder<Biome> biome) {
        if (biome.is(Biomes.BIRCH_FOREST) || biome.is(Biomes.OLD_GROWTH_BIRCH_FOREST)) return Blocks.BIRCH_LEAVES;
        if (biome.is(Biomes.TAIGA) || biome.is(Biomes.OLD_GROWTH_PINE_TAIGA) || biome.is(Biomes.OLD_GROWTH_SPRUCE_TAIGA)) return Blocks.SPRUCE_LEAVES;
        if (biome.is(Biomes.CHERRY_GROVE)) return Blocks.CHERRY_LEAVES;
        if (biome.is(Biomes.DARK_FOREST)) return Blocks.DARK_OAK_LEAVES;
        return Blocks.OAK_LEAVES;
    }
}
