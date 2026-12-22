package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;

/**
 * A parent on land calls one of its young to a place (a shelter it has found) with the shared family call, and waits as long as its own
 * attachment and self-control allow. The call is only the parent's voice: whether the young one comes is its own answer
 * ({@code answer_call} in its family offers), and the parent reads the answer back the way it reads any reply.
 */
public final class Beckoning {
    public enum State { CALLING, ANSWERED, UNANSWERED, GONE }

    private final YukkuriEntity parent;
    private YukkuriEntity child;
    private long began, deadline;
    private boolean spent;

    public Beckoning(YukkuriEntity parent) { this.parent = parent; }

    /** Starts the call to the young one that stands outside; false when there is none (nothing is left behind). */
    public boolean begin(Predicate<BlockPos> inside) {
        if (spent) return false;
        var family = parent.family();
        var young = family.childToBeckon(inside);
        if (young == null) return false;
        child = young;
        spent = true;
        began = parent.level().getGameTime();
        deadline = began + family.beckonPatience();
        family.beginBeckon(young.getUUID());
        return true;
    }

    public boolean calling() { return child != null; }

    public YukkuriEntity child() { return child; }

    public long began() { return began; }

    /** One tick of the wait: the parent faces where it last saw the young one and calls on the shared round clock. */
    public State tick(Predicate<BlockPos> inside) {
        var family = parent.family();
        var known = family.headcount().memory().entry(child.getUUID());
        if (known == null || !child.isAlive() || child.level() != parent.level() || !parent.life().canRecognize(child)) return State.GONE;
        if (inside.test(child.blockPosition()) || family.beckonAnswered(child.getUUID()) && parent.distanceToSqr(child) <= 2.5 * 2.5)
            return State.ANSWERED;
        if (parent.level().getGameTime() >= deadline) return State.UNANSWERED;
        SurfaceApproach.face(parent, SurfaceApproach.yaw(parent.position(), known.lastPos()));
        family.beckon(child.getUUID());
        return State.CALLING;
    }

    public int rounds() { return parent.family().beckonRounds(); }

    /** The call is over (answered, given up or interrupted). */
    public void end() {
        if (child != null) parent.family().endBeckon();
        child = null;
    }

    /** A new visit to a shelter may call again. */
    public void reset() {
        end();
        spent = false;
    }
}
