package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A species' own food: the wild plants it picks where they grow and the order its feeding search tries its sources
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

    /** Maximum depth below the calm water surface where an aquatic body grazes submerged plants from her hat. */
    public static final int WATER_REACH_DEPTH = 8;

    /** The plants of this diet in one column: a land plant on the column's own ground, or the topmost water plant within {@link #WATER_REACH_DEPTH}. */
    public void column(Level level, int x, int z, Consumer<BlockPos> found) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        var probe = new BlockPos.MutableBlockPos();
        if (!water) {
            for (int y = top; y <= top + 1; y++)
                if (edible(level.getBlockState(probe.set(x, y, z)))) found.accept(probe.immutable());
            return;
        }
        int floor = Math.max(level.getMinBuildHeight(), top - WATER_REACH_DEPTH);
        for (int y = top - 1; y >= floor; y--) {
            var state = level.getBlockState(probe.set(x, y, z));
            if (edible(state)) { found.accept(probe.immutable()); return; }
            if (!state.getFluidState().is(net.minecraft.tags.FluidTags.WATER) || !state.getCollisionShape(level, probe).isEmpty()) return;
        }
    }

    /** Whether a plant of this diet grows here. */
    public boolean edible(BlockState state) {
        return water ? state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS) || state.is(Blocks.KELP) : plants && Grazing.edible(state);
    }

    /** The portion one plant of this diet gives; empty when nothing of this diet grows at {@code state}. */
    public ItemStack yield(BlockState state) {
        if (!edible(state)) return ItemStack.EMPTY;
        return water ? new ItemStack(state.is(Blocks.KELP) ? Items.KELP : Items.SEAGRASS) : Grazing.yield(state);
    }

    /** Picks the plant at {@code pos} for real: a land plant falls back one stage, a water plant leaves the water it grew in;
     *  seagrass and grazed grass grow back later, a kelp stem sends up a new head. */
    public boolean harvest(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!edible(state)) return false;
        // A picked kelp head takes its stem with it on the next block update and drops nothing: no second portion is minted.
        if (!water) return Grazing.graze(level, pos);
        return (state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS)) ? Grazing.pickSeagrass(level, pos)
                : level.setBlock(pos, Blocks.WATER.defaultBlockState(), 3);
    }

    /** The cell a body stands on to pick {@code plant}, or null when no stand of this diet reaches it: a water plant is
     *  picked from the dry bank cell above the shallow water beside it, so the body stays out of the water. */
    public BlockPos stand(YukkuriEntity body, BlockPos plant) {
        if (!water) return plant;
        for (var beside : new BlockPos[]{plant.east(), plant.west(), plant.south(), plant.north()}) {
            var at = beside.above();
            if (body.level().getFluidState(at).isEmpty() && SurfaceApproach.supported(body, Vec3.atBottomCenterOf(at))) return at;
        }
        return null;
    }

    /** Whether the ration item itself is food for this diet: the water plants feed only the species that picks them, vanilla meat and fish only a carnivore. */
    public boolean eats(ItemStack food) {
        return water ? food.is(YukkuriEntity.WATER_FOOD) : !plants && (food.is(ItemTags.MEAT) || food.is(ItemTags.FISHES));
    }

    /** Whether a body standing at {@code stand} reaches {@code plant} now: on land it must lie in sight straight ahead, while a
     *  water plant is picked down over the bank edge, whose own block is what that sight line would graze. */
    public boolean reaches(YukkuriEntity body, BlockPos stand, BlockPos plant) {
        if (body.distanceToSqr(Vec3.atBottomCenterOf(stand)) >= 1) return false;
        var level = body.level();
        if (!water) return level.clip(new ClipContext(body.getEyePosition(), Vec3.atCenterOf(plant),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body)).getType() == HitResult.Type.MISS;
        var open = plant.above();
        return level.getFluidState(open).isEmpty() && level.getBlockState(open).getCollisionShape(level, open).isEmpty();
    }
}
