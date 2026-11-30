package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** 2A: the dry brush strips the rider's accessory and the wet off its coat. */
public final class DryBrushBlockEntity extends StationBlockEntity {
    public DryBrushBlockEntity(BlockPos pos, BlockState state) { super(PlantWorld.DRY_BRUSH_ENTITY.get(), pos, state); }

    @Override protected String name() { return "2A"; }

    @Override protected void work(YukkuriEntity rider) {
        if (rider.life().hasAccessory()) {
            rider.life().removeAccessory("plant_brush");
            GameplayLog.event(rider, PlantKeys.LOG, "accessory_destroyed");
        }
        rider.life().cleanDry();
        unease(rider, 45, 55);
    }
}
