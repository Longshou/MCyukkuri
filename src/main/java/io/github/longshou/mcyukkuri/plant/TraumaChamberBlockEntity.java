package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** The group room's console: every hairless body that can see it is frightened by it now and then (the shared reaction, scaled by its own nerves). */
public final class TraumaChamberBlockEntity extends PlantBlockEntity {
    private static final int PERIOD = 100;
    private static final double RANGE = 7;

    public TraumaChamberBlockEntity(BlockPos pos, BlockState state) { super(PlantWorld.TRAUMA_ENTITY.get(), pos, state); }

    @Override public void serverTick(ServerLevel level) {
        if (level.getGameTime() % PERIOD != 0) return;
        for (YukkuriEntity body : level.getEntitiesOfClass(YukkuriEntity.class, new AABB(getBlockPos()).inflate(RANGE), YukkuriEntity::isAlive)) {
            if ((body.body().hairLoss() & 7) != 7 || body.mind().feeling().kind() == EmotionCourse.Kind.TERROR || !Senses.sees(body, getBlockPos(), null)) continue;
            body.mind().felt(EmotionEvent.FRIGHTENED);
            GameplayLog.limited(body, PlantKeys.LOG, "chamber_look", 600, "chamber_look");
        }
    }
}
