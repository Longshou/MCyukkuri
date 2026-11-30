package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A work station straddling a rail two cells below it: it holds the loaded cart that rolls into its cell, works the rider for
 * {@link #WORK_TICKS}, marks the cart done for this cell and launches it to the next stop once that stop has no cart. Every
 * check reads the real carts each time; nothing about a cart is kept here but how long the current one has been worked.
 */
public abstract class StationBlockEntity extends PlantBlockEntity {
    public static final int WORK_TICKS = 50, CHECK = 10;
    private BlockPos next;
    private int progress;

    protected StationBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) { super(type, pos, state); }

    protected abstract String name();

    /** The work on the rider; runs once, at the end of {@link #WORK_TICKS}. */
    protected abstract void work(YukkuriEntity rider);

    /** Unease the work leaves in the rider: a range, never lowering what it already has. */
    protected static void unease(YukkuriEntity rider, float low, float high) {
        float target = low + rider.getRandom().nextFloat() * (high - low);
        rider.mind().set(Math.max(rider.mind().unease(), target));
    }

    @Override public void serverTick(ServerLevel level) {
        var cell = getBlockPos().below(2);
        var cart = CartStop.cartAt(level, cell, CartStop.HOLD_ALONG);
        boolean working = false;
        if (cart != null && cart.getTags().contains(PlantKeys.CART) && CartStop.hasRider(cart)) {
            String done = PlantKeys.done(cell.asLong());
            if (!cart.getTags().contains(done)) {
                CartStop.hold(cart);
                working = true;
                if (progress == 0 && cart.getFirstPassenger() instanceof YukkuriEntity first)
                    GameplayLog.event(first, PlantKeys.LOG, "station_start {} cell={}", name(), cell.toShortString());
                if (++progress >= WORK_TICKS && cart.getFirstPassenger() instanceof YukkuriEntity rider) {
                    work(rider);
                    cart.addTag(done);
                    progress = 0;
                    working = false;
                    GameplayLog.event(rider, PlantKeys.LOG, "station_done {} cell={}", name(), cell.toShortString());
                }
            } else if (level.getGameTime() % CHECK == 0 && next != null && CartStop.resting(cart) && !CartStop.occupied(level, next)) {
                CartStop.launch(cart, cell, next);
            }
        } else if (progress > 0) {
            progress = 0;
            GameplayLog.world(level, PlantKeys.LOG, "station_abort {} cell={} cause=cart_lost", name(), cell.toShortString());
        }
        var state = getBlockState();
        if (state.getValue(StationBlock.ACTIVE) != working) level.setBlock(getBlockPos(), state.setValue(StationBlock.ACTIVE, working), 3);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Next")) { int[] at = tag.getIntArray("Next"); next = new BlockPos(at[0], at[1], at[2]); }
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (next != null) tag.putIntArray("Next", new int[] {next.getX(), next.getY(), next.getZ()});
    }
}
