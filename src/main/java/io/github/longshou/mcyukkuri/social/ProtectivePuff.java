package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * A parent's protective puff (docs/FEATURES.md, user 2026-11-04): on one accepted hit, every recognised parent of the
 * victim within the peer-protection witness range draws once with {@link YukkuriPersonality#helpProbability}; a success
 * turns it to the attacker and puffs through the existing puff_open face and puff motion. A parent hit itself while one
 * of its own young is near draws the same way. It never needs free walking and never forces a bout, so a parent that is
 * riding a hat, carrying a child or standing still answers too. One hit gives each parent exactly one draw. Project design.
 */
public final class ProtectivePuff {
    /** The existing peer-protection notification radius. */
    private static final int WITNESS_RANGE = 6;

    /** Records the draws for one accepted hit; true when the victim itself answered at the attacker. */
    public static boolean witnessedHit(YukkuriEntity victim, Entity attacker, boolean victimCanPuff) {
        if (attacker == null || attacker == victim || !(victim.level() instanceof ServerLevel level)) return false;
        boolean puffed = victimCanPuff && puff(victim, victim, attacker);
        for (var parent : level.getEntitiesOfClass(YukkuriEntity.class,
                victim.getBoundingBox().inflate(WITNESS_RANGE), e -> e != attacker && parentOf(victim, e)))
            puff(parent, victim, attacker);
        return puffed;
    }

    /** Recorded, still acknowledged parenthood that the parent can actually see (its own accessory present). */
    public static boolean parentOf(YukkuriEntity victim, YukkuriEntity parent) {
        return parent != victim && Bonds.parentOf(parent, victim) && parent.life().canRecognize(victim);
    }

    private static boolean youngNear(YukkuriEntity parent) {
        return parent.level() instanceof ServerLevel level && !level.getEntitiesOfClass(YukkuriEntity.class,
                parent.getBoundingBox().inflate(WITNESS_RANGE), e -> parentOf(e, parent)).isEmpty();
    }

    private static boolean puff(YukkuriEntity parent, YukkuriEntity victim, Entity attacker) {
        // A parent leading this hunter away from her young (GriefLife#drew) runs on; stopping to puff would hold the chase by them.
        if (!able(parent) || parent == victim && !youngNear(parent) || attacker instanceof LivingEntity hunter && parent.grief().drew(hunter.getUUID())
                || !draw(parent, victim, attacker)) return false;
        parent.getLookControl().setLookAt(attacker, 30, 30);
        Performances.play(parent, "anger.protect_taunt", Facts.of("protect_taunt"));
        Provocation.puffAt(parent, attacker);
        return parent == victim;
    }

    /** The human punishment dispatcher has already checked the witness's view of both sides. */
    public static boolean humanWitness(YukkuriEntity parent, YukkuriEntity child, Entity actor) {
        return able(parent) && child.distanceToSqr(parent) <= WITNESS_RANGE * WITNESS_RANGE
                && draw(parent, child, actor);
    }

    private static boolean draw(YukkuriEntity parent, YukkuriEntity victim, Entity attacker) {
        var personality = parent.life().personality();
        float chance = personality.helpProbability(true, true);
        float roll = parent.getRandom().nextFloat();
        boolean accepted = roll < chance;
        GameplayLog.event(parent, "social", "protection puff victim={} attacker={} attackerType={} chance={} roll={} accepted={}",
                victim.getUUID(), attacker.getUUID(), attacker.getType().getDescriptionId(), chance, roll, accepted);
        if (accepted) personality.decided("protect_puff");
        return accepted;
    }

    /** Alive and able to answer while riding, holding or standing: this response never moves the body. A broken (非油症) mind answers nothing. */
    private static boolean able(YukkuriEntity parent) {
        return parent.isAlive() && !parent.body().dying() && !parent.inert() && !parent.life().isSleeping()
                && !parent.mind().nonYukkuri() && !parent.grief().protecting();
    }

    private ProtectivePuff() {}
}
