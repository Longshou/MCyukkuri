package io.github.longshou.mcyukkuri.plant;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** One quadrant of the 2 x 2 press vat: a 2 px floor and two 24 px walls on its outer sides, open above. The south-west part carries the machine. */
public final class PressVatBlock extends Block implements EntityBlock {
    public enum Part implements StringRepresentable {
        NW("nw"), NE("ne"), SW("sw"), SE("se");
        private final String id;
        Part(String id) { this.id = id; }
        @Override public String getSerializedName() { return id; }
        boolean north() { return this == NW || this == NE; }
        boolean west() { return this == NW || this == SW; }
    }

    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);
    public static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 2);
    private static final double WALL = 2;

    public PressVatBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(PART, Part.SW).setValue(STAGE, 0));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(PART, STAGE); }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        var part = state.getValue(PART);
        VoxelShape shape = Block.box(0, 0, 0, 16, 2, 16);
        shape = Shapes.or(shape, part.north() ? Block.box(0, 2, 0, 16, 24, WALL) : Block.box(0, 2, 16 - WALL, 16, 24, 16));
        return Shapes.or(shape, part.west() ? Block.box(0, 2, 0, WALL, 24, 16) : Block.box(16 - WALL, 2, 0, 16, 24, 16));
    }

    /** The positions of the four parts given the south-west one. */
    public static BlockPos at(BlockPos southWest, Part part) {
        var pos = southWest;
        if (part.north()) pos = pos.relative(Direction.NORTH);
        if (!part.west()) pos = pos.relative(Direction.EAST);
        return pos;
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART) == Part.SW ? new PressVatBlockEntity(pos, state) : null;
    }

    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> given) {
        return PlantBlockEntity.ticker(level, given, PlantWorld.PRESS_ENTITY.get());
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!state.is(next.getBlock()) && level.getBlockEntity(pos) instanceof PlantBlockEntity machine) machine.blockRemoved();
        super.onRemove(state, level, pos, next, moved);
    }
}
