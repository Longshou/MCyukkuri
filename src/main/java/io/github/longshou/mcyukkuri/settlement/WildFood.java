package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.human.TownAware;
import io.github.longshou.mcyukkuri.life.FoodTaste;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.random.ModRandom;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;

/**
 * What grows outdoors that a yukkuri eats, all vanilla: ripe berries, honey in a full hive or nest, flowers, mushrooms, ripe crops
 * with melons and pumpkins, and grass and fern as the makeshift. Picking is real: a berry bush falls back as in vanilla, a crop to
 * its young stage (soil and plant stay), a hive loses its honey (and its bees come out angry), a flower or mushroom is gone, and a
 * melon's slices are the ones it breaks into, those not taken lying where it stood. Nothing is made from nothing.
 */
public final class WildFood {
    private WildFood() {}

    public enum Kind {
        BERRY, GLOW_BERRY, HONEY, FLOWER, MUSHROOM, CROP, MELON, PUMPKIN, CANE, GRASS;
        /** A garden's yield, which may belong to somebody. */
        public boolean field() { return this == CROP || this == MELON || this == PUMPKIN; }
        /** Land plants that commonly grow by the water, which the water diet also picks. */
        public boolean shore() { return this == BERRY || this == FLOWER || this == MUSHROOM || this == CANE; }
        /** Outdoor plants on the ordinary land diet (cane shoots are picked by the water diet only). */
        public boolean land() { return this != CANE; }
    }

    /** The radius a fence or a door marks a field as somebody's, and a resident standing by it. */
    private static final int HOUSE_REACH = 8, RESIDENT_REACH = 10;

    @Nullable public static Kind kind(BlockState state) {
        var block = state.getBlock();
        if (block == Blocks.SWEET_BERRY_BUSH) return state.getValue(SweetBerryBushBlock.AGE) >= 2 ? Kind.BERRY : null;
        if (block == Blocks.CAVE_VINES || block == Blocks.CAVE_VINES_PLANT) return state.getValue(CaveVines.BERRIES) ? Kind.GLOW_BERRY : null;
        if (block == Blocks.BEEHIVE || block == Blocks.BEE_NEST)
            return state.getValue(BeehiveBlock.HONEY_LEVEL) >= BeehiveBlock.MAX_HONEY_LEVELS ? Kind.HONEY : null;
        if (block instanceof CropBlock crop) return cropItem(state) != null && crop.isMaxAge(state) ? Kind.CROP : null;
        if (block == Blocks.MELON) return Kind.MELON;
        if (block == Blocks.PUMPKIN) return Kind.PUMPKIN;
        if (block == Blocks.BROWN_MUSHROOM || block == Blocks.RED_MUSHROOM) return Kind.MUSHROOM;
        if (block == Blocks.SUGAR_CANE) return Kind.CANE;
        // The wither rose is poison to the touch: not food.
        if (block != Blocks.WITHER_ROSE && (state.is(BlockTags.SMALL_FLOWERS) || state.is(BlockTags.TALL_FLOWERS)))
            return !state.hasProperty(DoublePlantBlock.HALF) || state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER ? Kind.FLOWER : null;
        return Grazing.edible(state) ? Kind.GRASS : null;
    }

    @Nullable private static net.minecraft.world.item.Item cropItem(BlockState state) {
        return state.is(Blocks.WHEAT) ? Items.WHEAT : state.is(Blocks.CARROTS) ? Items.CARROT
                : state.is(Blocks.POTATOES) ? Items.POTATO : state.is(Blocks.BEETROOTS) ? Items.BEETROOT : null;
    }

    /** One portion of what the plant at {@code state} gives; empty when nothing is ripe there. */
    public static ItemStack serving(BlockState state) {
        var kind = kind(state);
        if (kind == null) return ItemStack.EMPTY;
        return switch (kind) {
            case BERRY -> new ItemStack(Items.SWEET_BERRIES);
            case GLOW_BERRY -> new ItemStack(Items.GLOW_BERRIES);
            case HONEY -> new ItemStack(Items.HONEYCOMB);
            case FLOWER -> new ItemStack(state.getBlock());
            case MUSHROOM -> new ItemStack(state.getBlock());
            case CROP -> new ItemStack(cropItem(state));
            case MELON -> new ItemStack(Items.MELON_SLICE);
            case PUMPKIN -> new ItemStack(Items.PUMPKIN);
            case CANE -> new ItemStack(Items.SUGAR_CANE);
            case GRASS -> Grazing.yield(state);
        };
    }

    /**
     * Picks the plant at {@code pos} for real and returns what the mouth takes, at most {@code wanted} portions (one or two). What a
     * picked plant gives beyond that lies on the ground there. Empty, with nothing changed, when it is not ripe or will not change.
     */
    public static ItemStack take(ServerLevel level, BlockPos pos, int wanted, YukkuriEntity eater) {
        var state = level.getBlockState(pos);
        var kind = kind(state);
        if (kind == null) return ItemStack.EMPTY;
        var serving = serving(state);
        int given = 1;
        switch (kind) {
            case BERRY -> {
                given = state.getValue(SweetBerryBushBlock.AGE) == SweetBerryBushBlock.MAX_AGE ? 2 : 1;
                if (!level.setBlock(pos, state.setValue(SweetBerryBushBlock.AGE, 1), Block.UPDATE_CLIENTS)) return ItemStack.EMPTY;
            }
            case GLOW_BERRY -> {
                if (!level.setBlock(pos, state.setValue(CaveVines.BERRIES, false), Block.UPDATE_CLIENTS)) return ItemStack.EMPTY;
            }
            case HONEY -> {
                if (!level.setBlock(pos, state.setValue(BeehiveBlock.HONEY_LEVEL, 0), Block.UPDATE_ALL)) return ItemStack.EMPTY;
                angerBees(level, pos, eater);
            }
            case FLOWER -> {
                if (state.hasProperty(DoublePlantBlock.HALF) && level.getBlockState(pos.above()).is(state.getBlock()))
                    level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) return ItemStack.EMPTY;
            }
            case MUSHROOM, PUMPKIN -> {
                if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) return ItemStack.EMPTY;
            }
            case MELON -> {
                given = 3 + ModRandom.world(level).nextInt(5);
                if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) return ItemStack.EMPTY;
            }
            case CROP -> {
                if (!level.setBlock(pos, ((CropBlock) state.getBlock()).getStateForAge(0), Block.UPDATE_ALL)) return ItemStack.EMPTY;
            }
            case CANE -> {
                // Breaking the second segment lets upper segments drop as items in vanilla while the root stays to regrow.
                if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) return ItemStack.EMPTY;
            }
            case GRASS -> {
                if (!Grazing.graze(level, pos)) return ItemStack.EMPTY;
            }
        }
        int taken = Math.min(given, Math.max(1, wanted));
        if (given > taken) Block.popResource(level, pos, serving.copyWithCount(given - taken));
        return serving.copyWithCount(taken);
    }

    /** As vanilla does for a robbed hive with no smoke under it: the bees come out and go for whoever took the honey. */
    private static void angerBees(ServerLevel level, BlockPos pos, YukkuriEntity eater) {
        if (net.minecraft.world.level.block.CampfireBlock.isSmokeyPos(level, pos)) return;
        if (level.getBlockEntity(pos) instanceof BeehiveBlockEntity hive)
            hive.emptyAllLivingFromHive(null, level.getBlockState(pos), BeehiveBlockEntity.BeeReleaseStatus.EMERGENCY);
        for (var bee : level.getEntitiesOfClass(Bee.class, new AABB(pos).inflate(8, 4, 8), b -> b.getTarget() == null)) bee.setTarget(eater);
    }

    /**
     * The plants of one column: around its surface (the ground plants on it, a solid fruit, or a hive under the leaves) and, where
     * a trunk, branch or overhang stands above the body's own height {@code around}, around that height too.
     */
    public static void column(Level level, int x, int z, int around, java.util.function.Consumer<BlockPos> found) {
        int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        var probe = new BlockPos.MutableBlockPos();
        for (int y = top - 1; y <= top + 1; y++) {
            var kind = kind(level.getBlockState(probe.set(x, y, z)));
            if (kind != null && kind.land()) found.accept(probe.immutable());
        }
        // Under a roof of wood or rock: what grows or hangs a little above and below the body is in its sight as well.
        for (int y = around - 1; y <= Math.min(around + 2, top - 2); y++) {
            var kind = kind(level.getBlockState(probe.set(x, y, z)));
            if (kind != null && kind.land()) found.accept(probe.immutable());
        }
    }

    /**
     * How well this body likes a find: the food table's preference for its serving at its present hunger, shifted a little by the
     * body's own likes, on about 0..1.
     */
    public static double liking(YukkuriEntity body, Kind kind, ItemStack serving) {
        return Math.clamp(FoodTaste.preference(serving, body) / 110.0
                + ForageChoice.shift(body.getUUID().getLeastSignificantBits(), kind.ordinal()), 0, 1);
    }

    /**
     * A field in farmland by a house or a fence, or with a resident standing by it, is somebody's. {@code seen} remembers the answer
     * per few blocks within one look.
     */
    public static boolean owned(ServerLevel level, BlockPos pos, Kind kind, Map<BlockPos, Boolean> seen) {
        if (!kind.field() || !farmed(level, pos)) return false;
        var cell = new BlockPos(pos.getX() >> 2, pos.getY(), pos.getZ() >> 2);
        return seen.computeIfAbsent(cell, ignored -> TownAware.inTown(level, pos) || housed(level, pos)
                || !level.getEntitiesOfClass(HumanNpc.class, new AABB(pos).inflate(RESIDENT_REACH, 4, RESIDENT_REACH), HumanNpc::isAlive).isEmpty());
    }

    /** As {@link #owned(ServerLevel, BlockPos, Kind, Map)}, but a resident standing by an unfenced field counts only when {@code viewer} sees them. */
    public static boolean owned(YukkuriEntity viewer, BlockPos pos, Kind kind, Map<BlockPos, Boolean> seen) {
        if (!(viewer.level() instanceof ServerLevel level) || !kind.field() || !farmed(level, pos)) return false;
        var cell = new BlockPos(pos.getX() >> 2, pos.getY(), pos.getZ() >> 2);
        return seen.computeIfAbsent(cell, ignored -> TownAware.inTown(level, pos) || housed(level, pos)
                || !level.getEntitiesOfClass(HumanNpc.class, new AABB(pos).inflate(RESIDENT_REACH, 4, RESIDENT_REACH),
                        npc -> npc.isAlive() && Senses.sees(viewer, npc)).isEmpty());
    }

    public static boolean owned(ServerLevel level, BlockPos pos) {
        var kind = kind(level.getBlockState(pos));
        return kind != null && owned(level, pos, kind, new HashMap<>());
    }

    /** A crop on farmland; a melon or pumpkin beside it. */
    private static boolean farmed(ServerLevel level, BlockPos pos) {
        if (level.getBlockState(pos.below()).is(Blocks.FARMLAND)) return true;
        for (var side : Direction.Plane.HORIZONTAL)
            if (level.getBlockState(pos.relative(side).below()).is(Blocks.FARMLAND)) return true;
        return false;
    }

    private static boolean housed(ServerLevel level, BlockPos pos) {
        for (var at : BlockPos.betweenClosed(pos.offset(-HOUSE_REACH, -1, -HOUSE_REACH), pos.offset(HOUSE_REACH, 1, HOUSE_REACH))) {
            if (!level.hasChunkAt(at)) continue;
            var state = level.getBlockState(at);
            if (state.is(BlockTags.FENCES) || state.is(BlockTags.FENCE_GATES) || state.getBlock() instanceof DoorBlock) return true;
        }
        return false;
    }
}
