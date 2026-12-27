package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.perception.Senses;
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
                victim.getBoundingBox().inflate(WITNESS_RANGE),
                e -> e != attacker && protects(e, victim)
                        && victim.distanceToSqr(e) <= WITNESS_RANGE * WITNESS_RANGE
                        && !(attacker instanceof LivingEntity living && e.kinWitness().answers(victim, living))
                        && Senses.perceivedHarm(e, victim, attacker)))
            puff(parent, victim, attacker);
        return puffed;
    }

    /** The struck parent's own draw, taken once its head has cleared when the blow woke it; true when it puffs at the attacker. */
    public static boolean answer(YukkuriEntity victim, Entity attacker) {
        return attacker != null && attacker != victim && puff(victim, victim, attacker);
    }

    /** Recorded, still acknowledged parenthood that the parent can actually see (its own accessory present). */
    public static boolean parentOf(YukkuriEntity victim, YukkuriEntity parent) {
        return parent != victim && Bonds.parentOf(parent, victim) && parent.life().canRecognize(victim);
    }

    /** A parent for its recognised young, or a mate for a recognised expecting or weak partner. */
    private static boolean protects(YukkuriEntity guardian, YukkuriEntity other) {
        return parentOf(other, guardian)
                || guardian != other && Bonds.eitherMate(guardian, other)
                && (other.family().pregnant() || other.family().laboring() || other.body().weak())
                && guardian.life().canRecognize(other);
    }

    private static boolean youngNear(YukkuriEntity parent) {
        return parent.level() instanceof ServerLevel level && !level.getEntitiesOfClass(YukkuriEntity.class,
                parent.getBoundingBox().inflate(WITNESS_RANGE), e -> protects(parent, e)).isEmpty();
    }

    private static boolean puff(YukkuriEntity parent, YukkuriEntity victim, Entity attacker) {
        // A parent leading this hunter away from her young (GriefLife#drew) runs on; stopping to puff would hold the chase by them.
        if (!able(parent) || parent == victim && !youngNear(parent) || attacker instanceof LivingEntity hunter && parent.grief().drew(hunter.getUUID())
                || !draw(parent, victim, attacker)) return false;
        parent.getLookControl().setLookAt(attacker, 30, 30);
        Performances.play(parent, "anger.protect_taunt", Facts.of("protect_taunt").to(attacker));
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
        var s = Participation.snapshot(parent);
        return s.alive() && !s.removed() && !s.dying() && !s.inert() && s.awake()
                && !s.nonYukkuri() && !s.operating() && !s.sedated() && !parent.grief().protecting()
                && !"BOX".equals(parent.contactPose());
    }

    private ProtectivePuff() {}
}
