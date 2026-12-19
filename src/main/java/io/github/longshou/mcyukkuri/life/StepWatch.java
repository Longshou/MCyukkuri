package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import net.minecraft.world.phys.Vec3;

/** Watches a straight step to a nest seat: a body that has not left a quarter block in {@link #TICKS} ticks, with the same bodies
 *  crowding it, is held by nest-mates on its seat or in its way. The walk then counts as given up and the body settles where it
 *  stands, until it is moved or the bodies round it have moved. */
final class StepWatch {
    static final int TICKS = 40;
    private static final double MOVED_SQ = .0625;
    private Vec3 anchor;
    private long from, crowd;

    /** Call every tick the step is issued; true while the body is held, once it has been for {@link #TICKS} ticks. */
    boolean stalled(YukkuriEntity body) {
        long now = body.level().getGameTime(), around = crowd(body);
        if (anchor == null || body.position().distanceToSqr(anchor) > MOVED_SQ || around != crowd) {
            anchor = body.position(); from = now; crowd = around;
            return false;
        }
        return now - from >= TICKS;
    }

    /** A step that left off starts counting afresh only once the body is moved or the crowd round it changes. */
    private static long crowd(YukkuriEntity body) {
        long sum = 0;
        for (var other : body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(1.5), o -> o != body && o.isAlive()))
            sum += other.getId() * 31L + Math.round(other.getX() * 2) * 7919L + Math.round(other.getZ() * 2) * 104729L;
        return sum;
    }
}
