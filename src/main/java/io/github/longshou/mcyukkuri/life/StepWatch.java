package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import net.minecraft.world.phys.Vec3;

/** Watches a walk into a nest: a body that has not left a quarter block in {@link #TICKS} ticks of walking on end, with the same bodies
 *  within a block and a half of it, is held by nest-mates on its seat or in its way. Time it spent not walking does not count. */
final class StepWatch {
    static final int TICKS = 24;
    private static final double MOVED_SQ = .0625;
    private Vec3 anchor;
    private long from, last, crowd;

    /** Call every tick the walk is issued; true while the body is held, once it has been for {@link #TICKS} ticks. */
    boolean stalled(YukkuriEntity body) {
        long now = body.level().getGameTime(), around = crowd(body);
        boolean anew = now - last > 2;
        last = now;
        if (anchor == null || anew || body.position().distanceToSqr(anchor) > MOVED_SQ || around != crowd) {
            anchor = body.position(); from = now; crowd = around;
            return false;
        }
        return now - from >= TICKS;
    }

    private static long crowd(YukkuriEntity body) {
        long sum = 0;
        for (var other : body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(1.5), o -> o != body && o.isAlive()))
            sum += other.getId() * 31L + 1;
        return sum;
    }
}
