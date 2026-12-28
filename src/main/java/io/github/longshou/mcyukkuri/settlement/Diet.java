package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A species' own food: the wild plants it picks where they grow (the water group also what grows by its water on land:
 * ripe berries, mushrooms, flowers and the young top of sugar cane, user 12-28) and the order its feeding search tries its sources
 * (project design; wiki N14《水上まりさのお帽子は》 gives the water group 水藻 and N114《山と川》 the riverside 水草).
 * One plant is one portion: picking it consumes the plant where it grew. A land body picks what grows outdoors
 * ({@link WildFood}); grass and seagrass return through the grazing ledger ({@link Grazing}); a picked kelp head grows again
 * from its stem as in vanilla.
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

    /** True when {@code plant} sits where this mouth reaches it (surface only unless {@code underwater} allows diving). */
    public boolean mouthReaches(Level level, BlockPos plant) { return mouthReaches(level, plant, false); }
    public boolean mouthReaches(Level level, BlockPos plant, boolean underwater) {
        if (!water) return true;
        if (!grows(level, plant)) return false;
        var state = level.getBlockState(plant);
        if (shore(state)) return true;
        if (underwater && !state.is(Blocks.LILY_PAD)) return true;
        var open = plant.above();
        if (!level.getFluidState(open).isEmpty() || !level.getBlockState(open).getCollisionShape(level, open).isEmpty()) return false;
        return !state.is(Blocks.LILY_PAD) || level.getFluidState(plant.below()).is(FluidTags.WATER);
    }

    /** The plants of this diet in one column: a land plant on the column's own ground, or water/shore plants (submerged ones too when {@code underwater}). */
    public void column(Level level, int x, int z, int around, Consumer<BlockPos> found) {
        column(level, x, z, around, false, found);
    }
    public void column(Level level, int x, int z, int around, boolean underwater, Consumer<BlockPos> found) {
        if (!water) { if (plants) WildFood.column(level, x, z, around, found); return; }
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        var probe = new BlockPos.MutableBlockPos();
        for (int y = top; y <= top + 1; y++) {
            if (shore(level.getBlockState(probe.set(x, y, z))) && grows(level, probe)) found.accept(probe.immutable());
        }
        // Surface lily pad or surface-reaching plant first; when underwater is allowed, descend through the water column for submerged beds.
        int floor = underwater ? Math.max(level.getMinBuildHeight(), Math.min(top - 1, around - 6)) : top - 1;
        for (int y = top; y >= floor; y--) {
            if (y < level.getMinBuildHeight()) continue;
            var state = level.getBlockState(probe.set(x, y, z));
            if (y == top && !state.is(Blocks.LILY_PAD)) continue;
            if (!underwater && y < top - 1) break;
            if (underwater && state.is(Blocks.TALL_SEAGRASS) && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER) continue;
            if (mouthReaches(level, probe, underwater)) {
                found.accept(probe.immutable());
                return;
            }
        }
    }

    /** What commonly grows by the water on land, read from {@link WildFood} (ripe berries, flowers, mushrooms and sugar cane). */
    private static boolean shore(BlockState state) {
        var kind = WildFood.kind(state);
        return kind != null && kind.shore();
    }

    /**
     * The one question for what this diet picks as it grows here: a land plant for a land diet; for the water diet a water plant, or a
     * shore plant by water, of a sugar cane of any height the second segment, the one a mouth reaches.
     */
    public boolean grows(Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!edible(state)) return false;
        if (!water || !shore(state)) return true;
        int below = 0;
        if (state.is(Blocks.SUGAR_CANE)) {
            if (!ShoreGrowth.caneShoot(down -> level.getBlockState(pos.below(down)).is(Blocks.SUGAR_CANE))) return false;
            below = 1;
        }
        var root = pos.below(below);
        return ShoreGrowth.byWater((dx, dy, dz) -> level.getFluidState(root.offset(dx, dy, dz)).is(FluidTags.WATER));
    }

    /** Whether a plant of this kind is of this diet at all. */
    private boolean edible(BlockState state) {
        var kind = WildFood.kind(state);
        return water
                ? state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS) || state.is(Blocks.KELP) || state.is(Blocks.LILY_PAD) || kind != null && kind.shore()
                : plants && kind != null && kind.land();
    }

    /** The portion one plant of this diet gives; empty when nothing of this diet grows at {@code state}. */
    public ItemStack yield(BlockState state) {
        if (!edible(state)) return ItemStack.EMPTY;
        if (water && shore(state)) return WildFood.serving(state);
        return water ? new ItemStack(state.is(Blocks.KELP) ? Items.KELP : state.is(Blocks.LILY_PAD) ? Items.LILY_PAD : Items.SEAGRASS)
                : WildFood.serving(state);
    }

    /** Picks the plant at {@code pos} for real: a land or shore plant as {@link WildFood#take} has it, a water plant leaves the water it grew in;
     *  seagrass, lily pads and grazed grass grow back later, a kelp stem sends up a new head. */
    public boolean harvest(ServerLevel level, BlockPos pos, YukkuriEntity body) {
        var state = level.getBlockState(pos);
        if (!grows(level, pos) || !mouthReaches(level, pos, body.profile().amphibious())) return false;
        // A picked kelp head takes its stem with it on the next block update and drops nothing: no second portion is minted.
        if (!water || shore(state)) return !WildFood.take(level, pos, 1, body).isEmpty();
        return (state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS) || state.is(Blocks.LILY_PAD))
                ? Grazing.pickWaterPlant(level, pos)
                : level.setBlock(pos, Blocks.WATER.defaultBlockState(), 3);
    }

    /** The cell a body stands on to pick {@code plant}, or null when no stand of this diet reaches it: a surface water plant is
     *  picked from the dry bank cell beside it, so the body stays out of the water. */
    public BlockPos stand(YukkuriEntity body, BlockPos plant) {
        var level = body.level();
        if (!water) {
            // A melon, pumpkin or hive is solid: it is taken from the cell beside it.
            if (level.getBlockState(plant).getCollisionShape(level, plant).isEmpty()) return plant;
            for (var beside : new BlockPos[]{plant.east(), plant.west(), plant.south(), plant.north()})
                if (level.getFluidState(beside).isEmpty() && SurfaceApproach.supported(body, Vec3.atBottomCenterOf(beside))) return beside;
            return null;
        }
        boolean dives = body.profile().amphibious();
        if (!mouthReaches(level, plant, dives)) return null;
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
        boolean floating = state.is(Blocks.LILY_PAD);
        if (dives && !floating) {
            BlockPos foot = state.is(Blocks.TALL_SEAGRASS) && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER
                    ? plant.below() : plant;
            if (body.life().foothold(foot)) return foot;
        }
        for (var beside : new BlockPos[]{plant.east(), plant.west(), plant.south(), plant.north()}) {
            var stands = floating ? new BlockPos[]{beside, beside.above()} : new BlockPos[]{beside.above()};
            for (var at : stands)
                if (level.getFluidState(at).isEmpty() && SurfaceApproach.supported(body, Vec3.atBottomCenterOf(at))) return at;
        }
        if (dives && floating) {
            for (int y = plant.getY() - 1; y >= Math.max(level.getMinBuildHeight(), plant.getY() - 2); y--) {
                var under = plant.atY(y);
                if (body.life().foothold(under)) return under;
            }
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
        if (!water || shore(level.getBlockState(plant))) {
            var hit = level.clip(new ClipContext(body.getEyePosition(), Vec3.atCenterOf(plant),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body));
            return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(plant);
        }
        return mouthReaches(level, plant, body.profile().amphibious());
    }
}
