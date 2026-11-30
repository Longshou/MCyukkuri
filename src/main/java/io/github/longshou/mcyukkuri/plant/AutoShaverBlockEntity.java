package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** 2B: the ring shaver takes all the hair (the shared commit frightens the body and shows it). */
public final class AutoShaverBlockEntity extends StationBlockEntity {
    public AutoShaverBlockEntity(BlockPos pos, BlockState state) { super(PlantWorld.SHAVER_ENTITY.get(), pos, state); }

    @Override protected String name() { return "2B"; }

    @Override protected void work(YukkuriEntity rider) {
        rider.body().shaveBy(7, "plant_shaver");
        unease(rider, 60, 72);
    }
}
