package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.ToiletContact;
import io.github.longshou.mcyukkuri.life.UrinePuddles;
import io.github.longshou.mcyukkuri.mind.ExcitedLeak;
import io.github.longshou.mcyukkuri.mind.LeakReaction;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Intentional taunt-peeing by harsh, impulsive young (especially children of scoundrels)
 * during an existing taunt, bully, or insolent act. Never adds a species tag or territory marking.
 */
public final class TauntPee {
    /** Horizontal reach of the urine stream from body center (blocks, before adding target radius). */
    public static final double STREAM_REACH = 1.6;

    private TauntPee() {}

    public static boolean trySpray(YukkuriEntity actor, Entity target) {
        if (actor == null || target == null || actor == target || !(actor.level() instanceof ServerLevel level))
            return false;
        if (actor.getVariant() == YukkuriVariant.CHEN || actor.family().adult()) return false;
        if (!actor.isAlive() || actor.isPassenger() || actor.leafSwaddle().wrapped()
                || actor.life().isSleeping() || actor.isInWaterOrBubble() || actor.profile().dangerToYukkuri())
            return false;
        float pressure = actor.life().urine();
        if (pressure < LeakReaction.MIN_TAUNT_URINE || actor.mind().leakCooling()) return false;
        double dist = Math.hypot(target.getX() - actor.getX(), target.getZ() - actor.getZ());
        if (dist > STREAM_REACH + target.getBbWidth() * 0.5) {
            GameplayLog.limited(actor, "leak", "taunt_range", 200,
                    "taunt_pee result=out_of_range target={} dist={}", target.getUUID(), dist);
            return false;
        }

        var p = actor.life().personality();
        float growth = actor.family().leakAgeFraction();
        boolean scoundrelParent = hasScoundrelParent(level, actor);
        float chance = LeakReaction.tauntPeeChance(growth, pressure, p.friendliness(), p.selfControl(),
                p.boldness(), scoundrelParent);
        if (chance <= 0f) return false;
        float roll = actor.getRandom().nextFloat();
        if (roll >= chance) {
            GameplayLog.limited(actor, "leak", "taunt_dry", 200,
                    "taunt_pee result=dry target={} roll={} chance={} parent_scoundrel={} pressure={}",
                    target.getUUID(), roll, chance, scoundrelParent, pressure);
            return false;
        }
        float released = actor.life().dischargeUrine(LeakReaction.tauntPeeAmount(pressure));
        if (released <= 0f) return false;

        SurfaceApproach.face(actor, SurfaceApproach.yaw(actor.position(), target.position()));
        actor.getLookControl().setLookAt(target, 30, 30);
        float width = ExcitedLeak.width(growth, p.selfControl(), actor.getBbWidth(), released);
        actor.mind().deliberateLeak(released, width);

        Vec3 outlet = ToiletContact.urineOutlet(actor);
        Vec3 forward = target.position().subtract(actor.position()).multiply(1, 0, 1);
        forward = forward.lengthSqr() < 1e-6 ? Vec3.directionFromRotation(0, actor.bodyYaw()) : forward.normalize();
        Vec3 end = outlet.add(forward.scale(Math.min(1.4, Math.max(ExcitedLeak.puddleReach(width), dist))));
        ToiletContact.stream(actor, outlet, end.add(0, -0.1, 0), released);
        UrinePuddles.emit(actor, width, end, forward, false, true);
        Performances.play(actor, "anger.pee_taunt", Facts.of("pee_taunt").to(target));

        if (target instanceof YukkuriEntity rival) {
            if (Senses.perceives(rival, actor.getEyePosition(), null, Cue.PUFF) != null) {
                rival.life().changeHygiene(-8);
                rival.mind().add(4f, "taunt_pee");
                rival.life().personality().relationshipChanged(actor.getUUID(), -8, 2);
                Performances.play(rival, "disgust.puddle_step", Facts.of("pee_puddle_disgust").to(actor));
            }
            if (actor.pet().isPet() && rival.pet().isPet() && rival.pet().ownedBy(actor.pet().owner()))
                actor.pet().conscience().breach(HouseRule.NO_BULLYING);
        }
        GameplayLog.event(actor, "leak",
                "taunt_pee result=spray target={} roll={} chance={} parent_scoundrel={} pressure={} -> {} released={}",
                target.getUUID(), roll, chance, scoundrelParent, pressure, actor.life().urine(), released);
        return true;
    }

    private static boolean hasScoundrelParent(ServerLevel level, YukkuriEntity child) {
        return isScoundrel(level, child.family().mother()) || isScoundrel(level, child.family().father());
    }

    private static boolean isScoundrel(ServerLevel level, UUID parentId) {
        if (parentId == null) return false;
        if (level.getEntity(parentId) instanceof YukkuriEntity live) {
            var p = live.life().personality();
            return LeakReaction.isScoundrelParent(p.friendliness(), p.selfControl());
        }
        var data = FamilyData.get(level);
        var person = data.person(parentId);
        if (person == null || person.brood == null) return false;
        var brood = data.brood(person.brood);
        if (brood == null) return false;
        for (var child : brood.children) {
            if (parentId.equals(child.id) && child.birthProfile != null) {
                return LeakReaction.isScoundrelParent(
                        child.birthProfile.innate(YukkuriPersonality.Trait.FRIENDLINESS),
                        child.birthProfile.innate(YukkuriPersonality.Trait.SELF_CONTROL));
            }
        }
        return false;
    }
}
