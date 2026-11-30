package io.github.longshou.mcyukkuri.plant;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * One length of the overhead guide rail under the ceiling; the trolley rides along it. Like a vanilla rail it takes its shape from the rails
 * and drive boxes beside it: straight, end stop, corner, tee or cross. Corner, tee and cross cells have no fixed beam; a turntable model is
 * drawn there by the block entity renderer.
 */
public final class LoadingArmRailBlock extends Block implements EntityBlock {
    public enum Shape implements StringRepresentable {
        EAST_WEST, NORTH_SOUTH, END_NORTH, END_EAST, END_SOUTH, END_WEST, NORTH_EAST, SOUTH_EAST, SOUTH_WEST, NORTH_WEST,
        TEE_NORTH, TEE_EAST, TEE_SOUTH, TEE_WEST, CROSS;

        @Override public String getSerializedName() { return name().toLowerCase(java.util.Locale.ROOT); }

        /** Corner, tee and cross cells: the ones with no fixed beam. */
        public boolean junction() { return ordinal() >= NORTH_EAST.ordinal(); }
    }

    public static final EnumProperty<Shape> SHAPE = EnumProperty.create("shape", Shape.class);
    private static final VoxelShape BEAM = Block.box(0, 11.4, 4, 16, 16, 12), BEAM_Z = Block.box(4, 11.4, 0, 12, 16, 16), CELL = Block.box(0, 11.4, 0, 16, 16, 16);

    public LoadingArmRailBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(SHAPE, Shape.EAST_WEST));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(SHAPE); }

    private static boolean joins(LevelReader level, BlockPos pos, Direction side) {
        var other = level.getBlockState(pos.relative(side));
        return other.is(PlantWorld.LOADING_ARM_RAIL.get()) || other.is(PlantWorld.LOADING_ARM.get());
    }

    /** The shape for the sides that connect: the missing side of a tee is opposite the branch named in its shape. */
    public static Shape shapeFor(boolean north, boolean east, boolean south, boolean west) {
        int count = (north ? 1 : 0) + (east ? 1 : 0) + (south ? 1 : 0) + (west ? 1 : 0);
        return switch (count) {
            case 0 -> Shape.EAST_WEST;
            case 1 -> north ? Shape.END_NORTH : east ? Shape.END_EAST : south ? Shape.END_SOUTH : Shape.END_WEST;
            case 2 -> north && south ? Shape.NORTH_SOUTH : east && west ? Shape.EAST_WEST
                    : north && east ? Shape.NORTH_EAST : south && east ? Shape.SOUTH_EAST : south ? Shape.SOUTH_WEST : Shape.NORTH_WEST;
            case 3 -> !south ? Shape.TEE_NORTH : !west ? Shape.TEE_EAST : !north ? Shape.TEE_SOUTH : Shape.TEE_WEST;
            default -> Shape.CROSS;
        };
    }

    private BlockState shaped(BlockState state, LevelReader level, BlockPos pos) {
        return state.setValue(SHAPE, shapeFor(joins(level, pos, Direction.NORTH), joins(level, pos, Direction.EAST),
                joins(level, pos, Direction.SOUTH), joins(level, pos, Direction.WEST)));
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) { return shaped(defaultBlockState(), context.getLevel(), context.getClickedPos()); }

    @Override protected BlockState updateShape(BlockState state, Direction side, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        return shaped(state, level, pos);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        var shape = state.getValue(SHAPE);
        if (shape.junction()) return CELL;
        return switch (shape) {
            case NORTH_SOUTH, END_NORTH, END_SOUTH -> BEAM_Z;
            default -> BEAM;
        };
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new LoadingArmRailBlockEntity(pos, state); }
}
