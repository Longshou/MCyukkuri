package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.settlement.Burrowing;
import io.github.longshou.mcyukkuri.settlement.Homes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** What earth a body may lift in its mouth and where it may set it down again: the loose ground it can dig anyway
 *  ({@link Burrowing#soft}), one block out for one block in, never a nest's roof, wall or doorway, never where anything is. */
public final class Earth {
    /** Energy and food one mouthful costs to scrape loose. */
    public static final float DIG_ENERGY = 1.2f, DIG_NUTRITION = .35f;
    /** How far (blocks) a home's cells and doorway are looked up around a block. */
    private static final int HOMES_REACH = 8;

    /** Whether the block at {@code pos} may be lifted out: soft, nothing resting or falling on it, no water behind it, no part of a home.
     *  {@code self}, when given, is not counted as something resting there: it has yet to settle into its own cell. */
    public static boolean takes(Level level, BlockPos pos, Entity self) {
        if (!Burrowing.soft(level, pos) || homeGround(level, pos)) return false;
        var above = pos.above();
        var over = level.getBlockState(above);
        if (over.getBlock() instanceof FallingBlock || level.getBlockEntity(above) != null || !level.getFluidState(above).isEmpty()
                || !over.canBeReplaced() && !over.isCollisionShapeFullBlock(level, above)) return false;
        for (var side : Direction.Plane.HORIZONTAL)
            if (!level.getFluidState(pos.relative(side)).isEmpty()) return false;
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(above), other -> other != self).isEmpty();
    }

    /** Whether a block of earth may be set at {@code pos}: empty or water, on natural ground (nothing a player built), clear of every
     *  home and doorway, with nothing in it to bury ({@code self} as in {@link #takes}). */
    public static boolean holds(Level level, BlockPos pos, Entity self) {
        if (!level.hasChunkAt(pos) || !level.getBlockState(pos).canBeReplaced() || homeGround(level, pos)) return false;
        var below = pos.below();
        var floor = level.getBlockState(below);
        return floor.isFaceSturdy(level, below, Direction.UP)
                && (Burrowing.soft(level, below) || floor.is(BlockTags.BASE_STONE_OVERWORLD) || floor.is(Blocks.MOSS_BLOCK))
                && level.getEntities(self, new AABB(pos)).isEmpty();
    }

    /** A home's own cell, roof, wall or doorway: earth there is neither taken nor added. */
    private static boolean homeGround(Level level, BlockPos pos) {
        if (Burrowing.protectsShelter(level, pos)) return true;
        if (!(level instanceof ServerLevel server)) return false;
        for (var home : Homes.loadedWithin(server, pos.offset(-HOMES_REACH, -3, -HOMES_REACH), pos.offset(HOMES_REACH, 3, HOMES_REACH))) {
            var mouth = home.entrance();
            if (pos.equals(mouth) || pos.equals(mouth.below()) || pos.equals(mouth.relative(home.facing()))) return true;
            for (var side : Direction.Plane.HORIZONTAL)
                if (home.contains(pos.relative(side))) return true;
            if (home.contains(pos) || home.contains(pos.above())) return true;
        }
        return false;
    }

    /** The mouthful one block of this ground makes; turf comes up as plain dirt. */
    public static ItemStack mouthful(BlockState state) {
        Item item = state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.PODZOL) || state.is(Blocks.MYCELIUM) ? Items.DIRT
                : state.getBlock().asItem();
        return new ItemStack(item);
    }

    /** The block a carried mouthful becomes again. */
    public static BlockState placed(ItemStack mouthful) { return Block.byItem(mouthful.getItem()).defaultBlockState(); }

    private Earth() {}
}
