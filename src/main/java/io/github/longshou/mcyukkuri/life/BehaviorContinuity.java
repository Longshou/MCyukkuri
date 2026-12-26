package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import java.util.UUID;

/** Immediate reasons to release a short action; ordinary choices wait for its existing completion point. */
public final class BehaviorContinuity {
    private BehaviorContinuity() {}

    public static boolean emergency(YukkuriEntity entity) {
        return entity.isCommandPlaying() || danger(entity);
    }

    /** Whether a claimed family obligation or active duty must interrupt an ordinary pet session such as an exam. */
    public static boolean familyEmergency(YukkuriEntity entity) {
        return entity.duty().claimed() || entity.family().laboring() || entity.family().birthDuty();
    }

    /** Real danger or physical incapacitation, excluding ordinary command-played performance clips (such as a badge bow). */
    public static boolean danger(YukkuriEntity entity) {
        return entity.isPanicking() || entity.operations().controlling()
                || entity.status().reactions().threat().hasHomeRequest() || hazard(entity, null);
    }

    /** Why the body is under compulsory control right now; its own reflex slot holds the body until this reason ends. */
    public enum Control { PINNED, FATIGUE, SHELL, MIND, PROTECT, PREDATOR, FIGHT, AGITATION, THREAT }

    /**
     * The one compulsory-control reason, or null while the body is free to answer something else. A slot that waits for a want of
     * its own (the wheel wait) reads this to release the body, instead of keeping a list of reflexes beside the selector.
     */
    public static Control control(YukkuriEntity entity) {
        if (Pin.predatorHeld(entity) != null) return Control.PINNED;
        if (entity.life().wantsFatigueRest()) return Control.FATIGUE;
        if (entity.shellRetraction().controlsMovement()) return Control.SHELL;
        if (entity.mind().active()) return Control.MIND;
        if (entity.grief().protecting()) return Control.PROTECT;
        if (entity.predator().active()) return Control.PREDATOR;
        if (entity.fighting() || entity.myon().fighting()) return Control.FIGHT;
        if (entity.agitation().active()) return Control.AGITATION;
        if (entity.status().reactions().threat().responding()) return Control.THREAT;
        return null;
    }

    /**
     * Danger from the world rather than from a hand on the body: fire, water, dying, a hot floor, starvation or a threat in sight.
     * A threat that is {@code except} (the owner whose scold or blow the body is taking) is not a hazard.
     */
    public static boolean hazard(YukkuriEntity entity, UUID except) {
        if (!entity.isAlive() || entity.isRemoved() || entity.isOnFire()
                || entity.isInWaterOrBubble() || entity.waterDistress().active() && entity.waterDistress().phase() != WaterDistress.Phase.RECOVER
                || entity.body().dying() || entity.mind().nonYukkuri()
                || entity.life().hotFloor().active() || entity.life().nutrition() < 15 || entity.life().energy() < 15) return true;
        var threat = entity.status().reactions().threat().perceived();
        if (threat == null || threat.getUUID().equals(except)) return false;
        if (threat instanceof YukkuriEntity predator && predator.predator().prey() == entity) return true;
        double range = entity.life().personality().threatDistance(entity.life().personality().fear(threat.getUUID()));
        return entity.hasLineOfSight(threat) && entity.distanceToSqr(threat) <= range * range;
    }
}
