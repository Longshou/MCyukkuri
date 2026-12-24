package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import net.minecraft.world.phys.Vec3;

/** Watches a walk into a nest: a body that has not left a quarter block in {@link #TICKS} ticks of walking on end, or off any route has come
 *  no nearer by as much in {@link #WANDER}, with the same bodies within a block and a half of it, is held by nest-mates in its
 *  way. Time it spent not walking does not count. */
final class StepWatch {
    static final int TICKS = 24;
    /** Long enough for the way round a sleeper to the far side of the largest hollow. */
    private static final int WANDER = 3 * TICKS;
    private static final double MOVED = .25;
    private Vec3 anchor;
    private double nearest;
    private long from, nearer, last, crowd;

    void restart() { anchor = null; }

    /** Call every tick the walk is issued; true while the body is held, once it has been for {@link #TICKS} ticks. */
    boolean stalled(YukkuriEntity body, Vec3 to) {
        long now = body.level().getGameTime(), around = crowd(body);
        double left = body.position().distanceTo(to);
        // Letting another body by is part of the walk.
        boolean anew = anchor == null || around != crowd || now - last > 2 || body.motor().contact.awaitsTurn(now)
                || body.getNavigation() instanceof YukkuriGroundNavigation nav && (nav.encountering() || nav.yielding());
        last = now;
        crowd = around;
        if (anew || body.position().distanceToSqr(anchor) > MOVED * MOVED) { anchor = body.position(); from = now; }
        // A route may lead away from its goal for a while; its own walk watches that.
        if (anew || !body.getNavigation().isDone() || left < nearest - MOVED) { nearest = left; nearer = now; }
        return now - from >= TICKS || now - nearer >= WANDER;
    }

    private static long crowd(YukkuriEntity body) {
        long sum = 0;
        for (var other : body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(1.5), o -> o != body && o.isAlive()))
            sum += other.getId() * 31L + 1;
        return sum;
    }
}
