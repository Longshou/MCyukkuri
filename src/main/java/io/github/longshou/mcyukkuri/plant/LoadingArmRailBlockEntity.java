package io.github.longshou.mcyukkuri.plant;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Holds nothing and does nothing: it exists so the client can draw the turntable in a rail cell that has no fixed beam. */
public final class LoadingArmRailBlockEntity extends BlockEntity {
    public LoadingArmRailBlockEntity(BlockPos pos, BlockState state) { super(PlantWorld.RAIL_ENTITY.get(), pos, state); }
}
