package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A species' own food: the wild plants it picks where they grow (the water group also what grows by its water on land:
 * ripe berries, mushrooms, flowers and the young top of sugar cane, user 12-28) and the order its feeding search tries its sources
 * (project design; wiki N14《水上まりさのお帽子は》 gives the water group 水藻 and N114《山と川》 the riverside 水草).
 * One plant is one portion: picking it consumes the plant where it grew. A land plant and seagrass return through the
 * grazing ledger ({@link Grazing}); a picked kelp head grows again from its stem as in vanilla.
 * A grown body picks its plants for itself by the same source choice a parent feeding a child uses.
 */
public enum Diet {
    /** Ordinary species: food lying nearby or in the household store, then a wild land plant (unchanged). */
    ORDINARY(false, true, Step.STOCK, Step.PLANT),
    /** Aquatic Marisa: the water plants of her water at its edge, then the portion her own hat keeps, then food lying nearby. */
    AQUATIC(true, true, Step.PLANT, Step.LARDER, Step.STOCK),
    /** A predator: no plant, wild or stocked, is its food; only meat (live yukkuri first, remains, a vanilla cut of meat or fish). */
    CARNIVORE(false, false, Step.STOCK);

    /** One step of the feeding search's food selection. */
    public enum Step { STOCK, PLANT, LARDER }

    /** How far (blocks) from the water a land plant still grows by it. */
    private static final int SHORE = 3;

    private final boolean water, plants;
    private final List<Step> sources;

    Diet(boolean water, boolean plants, Step... sources) {
        this.water = water;
        this.plants = plants;
        this.sources = List.of(sources);
    }

    /** Whether plant food (the {@code yukkuri_food} ration and the plants that grow) feeds this diet. */
    public boolean plants() { return plants; }

    /** The sources the feeding search tries, in order. */
    public List<Step> sources() { return sources; }

    /** Whether a body of this diet picks growing plants at all. */
    public boolean picks() { return sources.contains(Step.PLANT); }

    /** One portion of the plant this diet picks, to judge whether such a meal is sought at all. */
    public ItemStack sample() { return new ItemStack(water ? Items.SEAGRASS : Items.SHORT_GRASS); }

    /** True when {@code plant} sits at the water surface where a mouth from the bank or a floating hat reaches it without diving. */
    public boolean mouthReaches(Level level, BlockPos plant) {
        if (!water) return true;
        var state = level.getBlockState(plant);
        if (!edible(state)) return false;
        if (shore(state)) return true;
        var open = plant.above();
        if (!level.getFluidState(open).isEmpty() || !level.getBlockState(open).getCollisionShape(level, open).isEmpty()) return false;
        return !state.is(Blocks.LILY_PAD) || level.getFluidState(plant.below()).is(FluidTags.WATER);
    }

    /** The plants of this diet in one column: a land plant on the column's own ground, or a surface water plant reachable without diving. */
    public void column(Level level, int x, int z, Consumer<BlockPos> found) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        var probe = new BlockPos.MutableBlockPos();
        if (!water) {
            for (int y = top; y <= top + 1; y++)
                if (edible(level.getBlockState(probe.set(x, y, z)))) found.accept(probe.immutable());
            return;
        }
        for (int y = top; y <= top + 1; y++) {
            var state = level.getBlockState(probe.set(x, y, z));
            if (shore(state) && (!state.is(Blocks.SUGAR_CANE) || caneShoot(level, probe)) && byWater(level, probe)) found.accept(probe.immutable());
        }
        // Check only the surface: depth-1 seagrass, tall seagrass upper tip, kelp head at top - 1, or floating lily pad at top - 1 / top.
        for (int y = top - 1; y <= top; y++) {
            if (y < level.getMinBuildHeight()) continue;
            var state = level.getBlockState(probe.set(x, y, z));
            if ((y == top - 1 || state.is(Blocks.LILY_PAD)) && mouthReaches(level, probe)) {
                found.accept(probe.immutable());
                return;
            }
        }
    }

    /** What commonly grows by the water on land: ripe berries, mushrooms, small flowers and sugar cane. */
    private static boolean shore(BlockState state) {
        return state.is(Blocks.SWEET_BERRY_BUSH) && state.getValue(SweetBerryBushBlock.AGE) >= 2 || state.is(BlockTags.SMALL_FLOWERS) && !state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.BROWN_MUSHROOM) || state.is(Blocks.RED_MUSHROOM) || state.is(Blocks.SUGAR_CANE);
    }

    /** The second segment of a two-high cane, the one a mouth reaches: biting it off leaves the root to grow again and drops nothing. */
    private static boolean caneShoot(Level level, BlockPos pos) {
        return level.getBlockState(pos.below()).is(Blocks.SUGAR_CANE) && !level.getBlockState(pos.below(2)).is(Blocks.SUGAR_CANE)
                && !level.getBlockState(pos.above()).is(Blocks.SUGAR_CANE);
    }

    /** Within {@link #SHORE} blocks of water at its own foot or just under. */
    private static boolean byWater(Level level, BlockPos pos) {
        for (var at : BlockPos.betweenClosed(pos.offset(-SHORE, -2, -SHORE), pos.offset(SHORE, 0, SHORE)))
            if (level.getFluidState(at).is(FluidTags.WATER)) return true;
        return false;
    }

    /** Whether a plant of this diet grows here. */
    public boolean edible(BlockState state) {
        return water
                ? state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS) || state.is(Blocks.KELP) || state.is(Blocks.LILY_PAD) || shore(state)
                : plants && Grazing.edible(state);
    }

    /** The portion one plant of this diet gives; empty when nothing of this diet grows at {@code state}. */
    public ItemStack yield(BlockState state) {
        if (!edible(state)) return ItemStack.EMPTY;
        if (water && shore(state)) return new ItemStack(state.is(Blocks.SWEET_BERRY_BUSH) ? Items.SWEET_BERRIES : state.getBlock().asItem());
        return water ? new ItemStack(state.is(Blocks.KELP) ? Items.KELP : state.is(Blocks.LILY_PAD) ? Items.LILY_PAD : Items.SEAGRASS) : Grazing.yield(state);
    }

    /** Picks the plant at {@code pos} for real: a land plant falls back one stage, a water plant leaves the water it grew in;
     *  seagrass, lily pads and grazed grass grow back later, a kelp stem sends up a new head. */
    public boolean harvest(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!edible(state) || !mouthReaches(level, pos)) return false;
        // A picked kelp head takes its stem with it on the next block update and drops nothing: no second portion is minted.
        if (!water) return Grazing.graze(level, pos);
        // A picked bush fruits again, a cane grows its top again; a mushroom or a flower is gone with the bite.
        if (state.is(Blocks.SWEET_BERRY_BUSH)) return level.setBlock(pos, state.setValue(SweetBerryBushBlock.AGE, 1), 3);
        if (shore(state)) return level.removeBlock(pos, false);
        return (state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS) || state.is(Blocks.LILY_PAD))
                ? Grazing.pickWaterPlant(level, pos)
                : level.setBlock(pos, Blocks.WATER.defaultBlockState(), 3);
    }

    /** The cell a body stands on to pick {@code plant}, or null when no stand of this diet reaches it: a surface water plant is
     *  picked from the dry bank cell beside it, so the body stays out of the water. */
    public BlockPos stand(YukkuriEntity body, BlockPos plant) {
        if (!water) return plant;
        var level = body.level();
        if (!mouthReaches(level, plant)) return null;
        var state = level.getBlockState(plant);
        if (state.is(Blocks.SUGAR_CANE)) return plant.below(); // the cane stands in that cell and does not bar it
        if (state.is(Blocks.SWEET_BERRY_BUSH)) {
            // a bush scratches whoever stands in it: it is picked from the cell beside it
            for (var beside : new BlockPos[]{plant.east(), plant.west(), plant.south(), plant.north()})
                if (level.getFluidState(beside).isEmpty() && level.getBlockState(beside).getCollisionShape(level, beside).isEmpty()
                        && !level.getBlockState(beside).is(Blocks.SWEET_BERRY_BUSH) && SurfaceApproach.supported(body, Vec3.atBottomCenterOf(beside))) return beside;
            return null;
        }
        if (shore(state)) return plant;
        boolean floating = level.getBlockState(plant).is(Blocks.LILY_PAD);
        for (var beside : new BlockPos[]{plant.east(), plant.west(), plant.south(), plant.north()}) {
            var stands = floating ? new BlockPos[]{beside, beside.above()} : new BlockPos[]{beside.above()};
            for (var at : stands)
                if (level.getFluidState(at).isEmpty() && SurfaceApproach.supported(body, Vec3.atBottomCenterOf(at))) return at;
        }
        return null;
    }

    /** Whether the ration item itself is food for this diet: the water plants feed only the species that picks them, vanilla meat and fish only a carnivore. */
    public boolean eats(ItemStack food) {
        return water ? food.is(YukkuriEntity.WATER_FOOD) : !plants && (food.is(ItemTags.MEAT) || food.is(ItemTags.FISHES));
    }

    /** Whether a body standing at {@code stand} reaches {@code plant} now: on land it must lie in sight straight ahead, while a
     *  surface water plant is picked down over the bank edge, asking the same {@link #mouthReaches} check as the food offer. */
    public boolean reaches(YukkuriEntity body, BlockPos stand, BlockPos plant) {
        if (body.distanceToSqr(Vec3.atBottomCenterOf(stand)) >= 1) return false;
        var level = body.level();
        if (!water || shore(level.getBlockState(plant))) return level.clip(new ClipContext(body.getEyePosition(), Vec3.atCenterOf(plant),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body)).getType() == HitResult.Type.MISS;
        return mouthReaches(level, plant);
    }
}
