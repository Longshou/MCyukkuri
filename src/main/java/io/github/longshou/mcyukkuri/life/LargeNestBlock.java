package io.github.longshou.mcyukkuri.life;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A family nest on a real 2x2 footprint, like a bed: the clicked cell is part 0 (north-west, owns the block entity and the
 * drop), part bit 1 is the +x cell and bit 2 the +z cell. Placement needs all four cells free; losing any part removes the
 * others. Each part collides with its own quarter of the nest shell, so nothing reaches outside the four cells. FACING is the
 * entrance (the low front, authored on +z): toward the placer, else the next side clockwise whose two outside cells are open
 * and where a standard adult standing there is supported (NestDoorway.supportsAdult); with no such side the nest is not placed.
 */
public final class LargeNestBlock extends CareBlock {
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 3);
    private static final IntegerProperty CORE = IntegerProperty.create("core", 0, 3);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    private final VoxelShape[][] collision = new VoxelShape[4][4];
    private final VoxelShape[] outline = new VoxelShape[4];
    private final int grade;
    /** The predator aerie has no doorway: flat collision across the whole footprint, no entrance side, no {@link #fitted}
     *  turning. {@link io.github.longshou.mcyukkuri.life.NestDoorway} routes around it the same way as {@link NestResting#LEDGE}. */
    private final boolean aerie;
    /** Standing height of the flat aerie platform, in model units (3.0u = 0.1875 block; docs/features/species-and-body.md). */
    private static final double AERIE_TOP = 3;

    public LargeNestBlock(Properties properties, String style) {
        super(Kind.NEST, properties, style, 6, 0);
        registerDefaultState(stateDefinition.any().setValue(PART, 0).setValue(CORE, 0).setValue(FACING, Direction.SOUTH));
        boolean wild = style.equals("large_wild_nest");
        aerie = style.equals("large_predator_nest");
        grade = wild || aerie ? 1 : 2;
        VoxelShape whole = wild ? wildShape() : aerie ? aerieShape() : authoredShape(style, 16);
        double top = wild ? 3 : aerie ? AERIE_TOP : authoredTop(style);
        for (int turns = 0; turns < 4; turns++) {
            var turned = turn(whole, 1, 1, turns);
            for (int part = 0; part < 4; part++) {
                double dx = part & 1, dz = part >> 1;
                collision[turns][part] = Shapes.join(turned.move(-dx, 0, -dz), Shapes.block(), BooleanOp.AND).optimize();
            }
        }
        for (int part = 0; part < 4; part++) outline[part] = box(0, 0, 0, 16, top, 16);
    }
    /** Wild bedding 1, the woven pet basket 2 (docs/FEATURES.md). */
    @Override public int grade() { return grade; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(PART, CORE, FACING); }
    /** Wild bedding (drafts/care-props/wild.py large_wild_nest): rounded 32-unit footprint centred on the shared corner, a 0.5 leaf
     *  floor, a 2.6 pressed-grass rim outside a 14.75 rounded square and a low southern (+z) entrance. */
    private static VoxelShape wildShape() {
        VoxelShape shape = Shapes.empty();
        double floor = .5, rim = 2.6;
        for (double x = -16; x < 16; x += 1) {
            double sample = Math.abs(x + .5);
            double outer = Math.pow(Math.max(0, Math.pow(16, 4) - Math.pow(sample, 4)), .25);
            double inner = Math.pow(Math.max(0, Math.pow(14.75, 4) - Math.pow(sample, 4)), .25);
            shape = Shapes.or(shape, box(16 + x, 0, 16 - outer, 17 + x, floor, 16 + outer));
            if (inner == 0) shape = Shapes.or(shape, box(16 + x, 0, 16 - outer, 17 + x, rim, 16 + outer));
            else {
                shape = Shapes.or(shape, box(16 + x, 0, 16 - outer, 17 + x, rim, 16 - inner));
                double south = sample < 7 ? floor : sample < 10 ? 1.5 : sample < 12 ? 2.3 : rim;
                shape = Shapes.or(shape, box(16 + x, 0, 16 + inner, 17 + x, south, 16 + outer));
            }
        }
        return shape.optimize();
    }
    /** The aerie's flat platform: no rim, no walls, the same standing height across the whole 2x2 footprint. */
    private static VoxelShape aerieShape() { return box(0, 0, 0, 32, AERIE_TOP, 32); }
    private static NestQuarter quarter(BlockState state) { return NestQuarter.of(state.getValue(PART), state.getValue(CORE)); }
    private static BlockState orient(BlockState state, NestQuarter q, Direction facing) {
        return state.setValue(PART, q.part()).setValue(CORE, q.core()).setValue(FACING, facing);
    }
    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return orient(state, quarter(state).rotate(turns(Direction.SOUTH, rotation.rotate(Direction.SOUTH))), rotation.rotate(state.getValue(FACING)));
    }
    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        int mask = switch (mirror) { case NONE -> 0; case LEFT_RIGHT -> 2; case FRONT_BACK -> 1; };
        return orient(state, quarter(state).mirror(mask), mirror.mirror(state.getValue(FACING)));
    }
    public static BlockState cellState(BlockState state, int cell) { return state.setValue(PART, cell ^ state.getValue(CORE)); }
    public static BlockPos northWest(BlockState state, BlockPos pos) {
        int cell = quarter(state).cell();
        return pos.offset(-(cell & 1), 0, -(cell >> 1));
    }
    public static BlockPos origin(BlockState state, BlockPos pos) {
        var q = quarter(state);
        return pos.offset(-q.dx(), 0, -q.dz());
    }
    /** The 2x2 footprint's real centre (the shared corner of its four cells, one block in from the origin), the same
     *  point {@link CareBlockEntity#centre()} reports; callers holding only the origin BlockPos use this directly. */
    public static Vec3 centreOf(BlockPos origin) {
        return Vec3.atLowerCornerOf(origin).add(1, 0, 1);
    }
    private static BlockPos at(BlockPos origin, int part) { return origin.offset(part & 1, 0, part >> 1); }
    @Override protected BlockPos owner(BlockState state, BlockPos pos) { return origin(state, pos); }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return state.getValue(PART) == 0 ? super.newBlockEntity(pos, state) : null; }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return outline[state.getValue(PART)]; }
    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return collision[turns(Direction.SOUTH, state.getValue(FACING))][quarter(state).cell()];
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        var level = context.getLevel();
        var origin = context.getClickedPos();
        for (int part = 1; part < 4; part++) {
            var cell = at(origin, part);
            if (!NestSupport.below(level,cell)) return null;
            if (!level.getBlockState(cell).canBeReplaced(context) || !level.getWorldBorder().isWithinBounds(cell)) {
                if (level.isClientSide && context.getPlayer() != null)
                    context.getPlayer().displayClientMessage(Component.literal("大窝占 2×2 格：点击格的东侧、南侧和东南格须空出"), true);
                return null;
            }
        }
        var placed = defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        if (aerie) return placed;
        var state = fitted(level, origin, placed);
        if (state == null) {
            if (level.isClientSide && context.getPlayer() != null)
                context.getPlayer().displayClientMessage(Component.literal("大窝没有入口：至少留出一侧有承托的两格"), true);
            return null;
        }
        return state;
    }
    private static BlockState fitted(LevelReader level, BlockPos origin, BlockState state) {
        Direction side = state.getValue(FACING);
        for (int k = 0; k < 4; k++, side = side.getClockWise()) {
            var candidate = state.setValue(FACING, side);
            if (!closed(level, origin, side) && NestDoorway.supportsAdult(level, origin, candidate)) return candidate;
        }
        return null;
    }
    /** Whether a block stands (above floor coverings) in either of the two cells just outside that side of the footprint. */
    private static boolean closed(BlockGetter level, BlockPos origin, Direction side) {
        for (int k = 0; k < 2; k++) {
            var cell = switch (side) {
                case NORTH -> origin.offset(k, 0, -1);
                case SOUTH -> origin.offset(k, 0, 2);
                case WEST -> origin.offset(-1, 0, k);
                default -> origin.offset(2, 0, k);
            };
            var shape = level.getBlockState(cell).getCollisionShape(level, cell);
            if (!shape.isEmpty() && shape.max(Direction.Axis.Y) > .125) return true;
        }
        return false;
    }

    /** Orient a woven bed at the shop's rotated template anchor. */
    public BlockState shopPlacement(ServerLevel level, BlockPos anchor, Rotation rotation) {
        // In the shop template, the wider doorway reaches past the awning on the yard side.
        var state = rotate(defaultBlockState().setValue(FACING, Direction.NORTH), rotation);
        return fitted(level, northWest(state, anchor), state);
    }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide) return;
        placeParts(level, pos, state);
    }
    private static void placeParts(Level level, BlockPos origin, BlockState state) {
        for (int part = 1; part < 4; part++) level.setBlock(at(origin, part), state.setValue(PART, part), 3);
        level.blockUpdated(origin, Blocks.AIR);
        state.updateNeighbourShapes(level, origin, 3);
    }
    /** Places a complete nest (all four parts and the block entity) for natural building or spawning that writes the
     *  block directly, bypassing the player's {@code BlockItem} path. Requires the same support on every cell as a
     *  player's placement and the other three cells replaceable; changes nothing and returns false otherwise, so a
     *  builder or a spawn with no real 2x2 room fails cleanly instead of leaving a torn single quarter behind. */
    public boolean placeNatural(ServerLevel level, BlockPos origin, Direction facing) {
        if (!NestSupport.below(level, origin)) return false;
        for (int part = 1; part < 4; part++) {
            var cell = at(origin, part);
            if (!NestSupport.below(level, cell) || !level.getBlockState(cell).canBeReplaced() || !level.getWorldBorder().isWithinBounds(cell))
                return false;
        }
        var state = defaultBlockState().setValue(FACING, facing);
        if (!aerie) {
            state = fitted(level, origin, state);
            if (state == null) return false;
        }
        if (!level.setBlock(origin, state, UPDATE_ALL)) return false;
        placeParts(level, origin, state);
        return true;
    }
    /** A part whose +x / +z partner (or -x / -z, by its place) is gone becomes air, so the whole nest goes together. */
    @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        int part = quarter(state).cell();
        Direction xPartner = (part & 1) == 0 ? Direction.EAST : Direction.WEST, zPartner = (part >> 1) == 0 ? Direction.SOUTH : Direction.NORTH;
        if (side == xPartner || side == zPartner) {
            int expected = part ^ (side == xPartner ? 1 : 2);
            return neighbour.is(this) && neighbour.getValue(CORE).equals(state.getValue(CORE)) && quarter(neighbour).cell() == expected ? state : Blocks.AIR.defaultBlockState();
        }
        // Anything else beside the footprint: the north-west part checks the entrance on the next tick (all four parts turn together).
        if (side.getAxis().isHorizontal() && !level.isClientSide()) {
            var root = origin(state, pos);
            if (level.hasChunkAt(root)) level.scheduleTick(root, this, 1);
        }
        return super.updateShape(state, side, neighbour, level, pos, neighbourPos);
    }
    /** The entrance walled off or standing over unsupported ground (or a load from an older save): turn all four parts to the
     *  next supported open side clockwise; with no such side it stays. Scheduled from updateShape and from the block entity's load. */
    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (aerie || state.getValue(PART) != 0 || !level.isAreaLoaded(pos, 2)) return;
        var nw = northWest(state, pos);
        var target = fitted(level, nw, state);
        if (target == null || target.getValue(FACING) == state.getValue(FACING)) return;
        Direction facing = state.getValue(FACING), entrance = target.getValue(FACING);
        for (int part = 0; part < 4; part++) {
            var cell = at(nw, part);
            var other = level.getBlockState(cell);
            if (other.is(this)) level.setBlock(cell, other.setValue(FACING, entrance), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
        }
        GameplayLog.world(level, "home", "large nest entrance turned nest={} from={} to={}", pos.toShortString(), facing.getName(), entrance.getName());
    }
    /** Creative breaking removes the other parts without a drop; in survival they go through updateShape and only part 0 drops. */
    @Override public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && player.isCreative()) {
            var origin = northWest(state, pos);
            for (int part = 0; part < 4; part++) {
                var cell = at(origin, part);
                var other = level.getBlockState(cell);
                if (!cell.equals(pos) && other.is(this)) {
                    level.setBlock(cell, Blocks.AIR.defaultBlockState(), 35);
                    level.levelEvent(player, 2001, cell, Block.getId(other));
                }
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
