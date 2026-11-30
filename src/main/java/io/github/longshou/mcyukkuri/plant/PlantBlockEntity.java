package io.github.longshou.mcyukkuri.plant;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** A plant machine's block entity: one server tick, no client work. */
public abstract class PlantBlockEntity extends BlockEntity {
    protected PlantBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) { super(type, pos, state); }

    public abstract void serverTick(ServerLevel level);

    /** The block is being broken or replaced: a machine that keeps an occupant lets it go. */
    public void blockRemoved() {}

    @SuppressWarnings("unchecked")
    static <T extends BlockEntity> BlockEntityTicker<T> ticker(Level level, BlockEntityType<T> given, BlockEntityType<?> expected) {
        if (level.isClientSide || given != expected) return null;
        return (l, p, s, be) -> ((PlantBlockEntity) be).serverTick((ServerLevel) l);
    }
}
