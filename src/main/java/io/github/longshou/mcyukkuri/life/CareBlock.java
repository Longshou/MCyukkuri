package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.pathfinder.PathComputationType;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Small survival facilities. Inventory and residence are owned by the block entity. */
public class CareBlock extends Block implements EntityBlock {
    public enum Kind { BOWL, NEST, TOILET, WATERER }
    private static final VoxelShape WATERER_DISH = box(1, 0, 1, 15, 2, 15);
    private static final VoxelShape FOOD_DISH = box(1, 0, 1, 15, 3, 15);
    private static final VoxelShape WATERER_JAR = box(5, 1, 5, 11, 12, 11);
    private static final VoxelShape WATERER_SHAPE = Shapes.or(WATERER_DISH, WATERER_JAR);
    /** The jar's collision rises to fence height over the same footprint: every stage steps 1.0, so its 0.75 top was walkable
     *  from the dish's 0.125 surface. The short jar stays the outline; nothing can stand on the bottle. */
    private static final VoxelShape WATERER_COLLISION = Shapes.or(WATERER_DISH, box(5, 0, 5, 11, 24, 11));
    private final Kind kind;
    private final String style;
    private final int capacity;
    private final float height;
    private static final JsonObject AUTHORED = readCollision();
    /** Collision shells generated from the visible pet nests (drafts/care-props/placed.py collision()). */
    private static JsonObject readCollision() {
        try (var stream = CareBlock.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/care_collision.json")) {
            if (stream == null) throw new IllegalStateException("Missing care_collision.json");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
    static double authoredTop(String name) { return AUTHORED.getAsJsonObject(name).get("top").getAsDouble(); }
    /** Equal-height boxes of the mesh's top surface around a footprint centre {@code centre} units from the block's corner
     *  (8 = block centre, 16 = shared corner of a 2x2 footprint); joined pairwise to keep the merge cheap. */
    static VoxelShape authoredShape(String name, double centre) {
        List<VoxelShape> shapes = new ArrayList<>();
        for (var raw : AUTHORED.getAsJsonObject(name).getAsJsonArray("boxes")) {
            var b = raw.getAsJsonArray();
            shapes.add(box(centre + b.get(0).getAsDouble(), 0, centre + b.get(1).getAsDouble(), centre + b.get(2).getAsDouble(), b.get(4).getAsDouble(), centre + b.get(3).getAsDouble()));
        }
        return joinBalanced(shapes);
    }
    private static VoxelShape joinBalanced(List<VoxelShape> shapes) {
        while (shapes.size() > 1) {
            List<VoxelShape> next = new ArrayList<>();
            for (int i = 0; i < shapes.size(); i += 2) {
                next.add(i + 1 < shapes.size() ? Shapes.or(shapes.get(i), shapes.get(i + 1)) : shapes.get(i));
            }
            shapes = next;
        }
        return shapes.isEmpty() ? Shapes.empty() : shapes.getFirst().optimize();
    }
    /** {@code shape} turned {@code turns} clockwise quarter turns (seen from above: north to east) about the plane point
     *  ({@code cx}, {@code cz}) in blocks; the authored nests face their entrance one way and the block turns them. */
    static VoxelShape turn(VoxelShape shape, double cx, double cz, int turns) {
        List<VoxelShape> shapes = new ArrayList<>();
        for (var b : shape.toAabbs()) {
            double x0 = b.minX - cx, z0 = b.minZ - cz, x1 = b.maxX - cx, z1 = b.maxZ - cz;
            for (int k = 0; k < (turns & 3); k++) { double nx0 = -z1, nx1 = -z0; z0 = x0; z1 = x1; x0 = nx0; x1 = nx1; }
            shapes.add(Shapes.box(cx + x0, b.minY, cz + z0, cx + x1, b.maxY, cz + z1));
        }
        return joinBalanced(shapes);
    }
    /** Clockwise quarter turns from the authored entrance side to {@code facing}. */
    static int turns(Direction authored, Direction facing) { return (facing.get2DDataValue() - authored.get2DDataValue()) & 3; }
    public CareBlock(Kind kind, Properties properties) { this(kind,properties,"",8,0); }
    public CareBlock(Kind kind, Properties properties,String style,int capacity,float height) { super(properties);this.kind=kind;this.style=style;this.capacity=capacity;this.height=height; }
    public Kind kind() { return kind; }
    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return kind != Kind.NEST || NestSupport.below(level,pos);
    }
    @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        if(side==Direction.DOWN && !canSurvive(state,level,pos))return Blocks.AIR.defaultBlockState();
        return super.updateShape(state,side,neighbour,level,pos,neighbourPos);
    }
    public String style(){return style;}
    public int capacity(){return capacity;}
    /** Bed grade (1 straw, 2 cushion or woven, 3 velvet; docs/FEATURES.md); 0 for the facilities that are no graded bed. */
    public int grade(){return 0;}
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new CareBlockEntity(pos, state); }
    /** The cell holding this facility's block entity (a 2x2 nest's helper cells answer for their owner). */
    protected BlockPos owner(BlockState state, BlockPos pos) { return pos; }
    @Override protected boolean isPathfindable(BlockState state, PathComputationType type) {
        // Neither the raised toilet nor the waterer's bottle leaves an open ground-level path node.
        return kind != Kind.TOILET && kind != Kind.WATERER && super.isPathfindable(state, type);
    }
    public VoxelShape dish() {
        return switch (kind) {
            case BOWL -> FOOD_DISH;
            case WATERER -> WATERER_DISH;
            default -> throw new IllegalStateException("Care block has no dish: " + kind);
        };
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch(kind){
            case BOWL -> FOOD_DISH;
            case WATERER -> WATERER_SHAPE;
            // The predator's twig ledge; the pet beds (PetNestBlock) and 2x2 nests (LargeNestBlock) have their own shapes.
            case NEST -> box(0,0,0,16,height,16);
            // The pet sand tray (placed.py, 14.4 x 12) seats adults up to 1.2x.
            case TOILET -> box(.77,0,2.21,15.23,2.35,13.79);
        };
    }
    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return kind == Kind.WATERER ? WATERER_COLLISION : getShape(state,level,pos,context);
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        // Let notebook selection and the cleaning tool reach Item.useOn.
        if (stack.is(ModItems.FIELD_NOTEBOOK.get()) || stack.is(ModItems.WASH_CLOTH.get())
                || kind == Kind.TOILET && stack.is(ModItems.WASTE.get()))
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (kind == Kind.WATERER) {
            boolean bucket = stack.is(Items.WATER_BUCKET);
            if (bucket || Consumables.water(stack)) return refillWaterer(stack, level, pos, player, hand, bucket);
            if (stack.isEmpty()) {
                var offhand = player.getOffhandItem();
                if (!offhand.is(Items.WATER_BUCKET) && !Consumables.water(offhand))
                    return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            }
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        if (stack.getItem() instanceof DyeItem dye && CareStyles.styled(id()))
            return restyle(dye.getDyeColor(), stack, level, owner(state, pos), player);
        if (kind == Kind.BOWL && FoodTable.bowlFood(stack)) {
            if (level.isClientSide) return ItemInteractionResult.SUCCESS;
            if (!(level.getBlockEntity(pos) instanceof CareBlockEntity care)) return ItemInteractionResult.CONSUME;
            int placed = care.insertFood(stack, player.isSecondaryUseActive(), player);
            if (placed > 0) {
                if (!player.getAbilities().instabuild) stack.shrink(placed);
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.6f, 1.1f);
                GameplayLog.event(player, "interaction", "bowl filled item={} placed={} at={} total={}",
                        stack.getItem(), placed, pos.toShortString(), care.foodCount());
                return ItemInteractionResult.CONSUME;
            }
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }
    private static ItemInteractionResult refillWaterer(ItemStack stack, Level level, BlockPos pos, Player player,
            InteractionHand hand, boolean bucket) {
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof CareBlockEntity care)) return ItemInteractionResult.CONSUME;
        int before = care.water();
        if (!care.refillWater(bucket)) {
            player.displayClientMessage(Component.translatable("care.mcyukkuri.waterer.level", before, WaterPortions.CAPACITY), true);
            GameplayLog.limited(player, "interaction", "waterer_full", 20, "waterer refill refused target={} reason=full water={}", pos, before);
            return ItemInteractionResult.CONSUME;
        }
        var used = stack.getItem();
        var returned = bucket ? Items.BUCKET : Items.GLASS_BOTTLE;
        boolean creative = player.getAbilities().instabuild;
        if (!creative) player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(returned)));
        level.playSound(null, pos, bucket ? SoundEvents.BUCKET_EMPTY : SoundEvents.BOTTLE_EMPTY, SoundSource.BLOCKS, 1, 1);
        GameplayLog.event(player, "interaction", "waterer filled player={} target={} item={} returned={} water={} -> {}",
                player.getScoreboardName(), pos, used, creative ? used : returned, before, care.water());
        care.announce(bucket ? Cue.POUR_BUCKET : Cue.POUR_BOTTLE, player);
        return ItemInteractionResult.CONSUME;
    }
    private String id(){return BuiltInRegistries.BLOCK.getKey(this).getPath();}
    /** A dye of a listed colour switches the placed good to that style and is used up (not in creative). */
    private ItemInteractionResult restyle(DyeColor dye, ItemStack stack, Level level, BlockPos pos, Player player) {
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof CareBlockEntity care)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        String block = id();
        var target = CareStyles.forDye(block, dye);
        if (target == null) {
            player.displayClientMessage(Component.literal("这种染料没有对应款式；可用：" + CareStyles.hint(block)), true);
            GameplayLog.limited(player, "interaction", "care_style_no_dye", 20, "care style refused; block={} at={} dye={} reason=no_style_for_dye", () -> new Object[]{
                        block, pos.toShortString(), dye.getName()});
            return ItemInteractionResult.CONSUME;
        }
        String before = care.pattern();
        if (target.id().equals(before)) {
            player.displayClientMessage(Component.literal("已经是「" + target.label() + "」款式"), true);
            GameplayLog.limited(player, "interaction", "care_style_same", 20, "care style refused; block={} at={} dye={} style={} reason=already_this_style", () -> new Object[]{
                        block, pos.toShortString(), dye.getName(), target.id().isEmpty() ? "default" : target.id()});
            return ItemInteractionResult.CONSUME;
        }
        care.setPattern(target.id());
        boolean consumed = !player.getAbilities().instabuild;
        if (consumed) stack.shrink(1);
        level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 1, 1);
        player.displayClientMessage(Component.literal("换成「" + target.label() + "」款式"), true);
        GameplayLog.event(player, "interaction", "care style changed; block={} at={} dye={} style {} -> {} dye_consumed={}",
                block, pos.toShortString(), dye.getName(), before.isEmpty() ? "default" : before, target.id().isEmpty() ? "default" : target.id(), consumed);
        return ItemInteractionResult.SUCCESS;
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(owner(state, pos)) instanceof CareBlockEntity care) {
            if (kind == Kind.BOWL) {
                player.openMenu(new SimpleMenuProvider((id, inventory, owner) ->
                        new ChestMenu(MenuType.GENERIC_9x1, id, inventory, care, 1), Component.translatable("block.mcyukkuri.food_bowl")));
            } else if (kind == Kind.NEST) {
                player.displayClientMessage(Component.literal((care.largeNest()?"大窝（成/亚成 2＋赤 4，子 2 单独）":"普通窝（赤 4／子 2／成或亚成 1）")
                        +(grade()>0?" "+grade()+" 档 ":" ")+care.occupancy()), true);
            } else if (kind == Kind.WATERER) {
                player.displayClientMessage(Component.translatable("care.mcyukkuri.waterer.level", care.water(), WaterPortions.CAPACITY), true);
            } else {
                player.displayClientMessage(Component.translatable("care.mcyukkuri.toilet.level", care.waste(), care.capacity()), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moving) {
        if (!state.is(replacement.getBlock()) && level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof CareBlockEntity care) {
            if (kind==Kind.NEST) care.releaseResidents(server);
            Containers.dropContents(level, pos, care);
            if (care.waste() > 0) Poops.spill(server, pos, care.drainWaste(server));
        }
        super.onRemove(state, level, pos, replacement, moving);
    }
}
