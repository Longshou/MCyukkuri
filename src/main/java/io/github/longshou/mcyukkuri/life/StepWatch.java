package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import net.minecraft.world.phys.Vec3;

/** Watches a walk to a nest seat: a body that has not left a quarter block in {@link #TICKS} ticks, with the same bodies within a
 *  block and a half of it, is held by nest-mates on its seat or in its way. The walk then counts as given up and the body settles
 *  where it stands, until it is moved, the bodies round it change, or it has been left alone for {@link #FORGET} ticks. */
final class StepWatch {
    static final int TICKS = 24, FORGET = 600;
    private static final double MOVED_SQ = .0625;
    private Vec3 anchor;
    private long from, last, crowd;

    /** Call every tick the walk is issued; true while the body is held, once it has been for {@link #TICKS} ticks. */
    boolean stalled(YukkuriEntity body) {
        long now = body.level().getGameTime(), around = crowd(body);
        boolean forgotten = now - last > FORGET;
        last = now;
        if (anchor == null || forgotten || body.position().distanceToSqr(anchor) > MOVED_SQ || around != crowd) {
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
