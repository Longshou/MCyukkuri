package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.DangerMath;
import io.github.longshou.mcyukkuri.settlement.site.SiteSlot;
import io.github.longshou.mcyukkuri.social.BondLevels;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Shared read-only check for a household's or settlement's own ground (its dens, plaza and granary).
 * Used by {@code PersonAwareness}, {@code ThreatReaction} and {@code DangerMemory} so a stranger
 * standing between the dens of a settlement is answered as an intruder in their home, not a passer-by
 * in an open field.
 */
public final class HomeGround {
    private HomeGround() {}

    /** True when {@code pos} lies directly inside this body's nest/shelter interior (habituation never excuses a nest intruder). */
    public static boolean inNest(YukkuriEntity body, Vec3 pos) {
        if (pos == null) return false;
        var shelter = body.habitat().shelter();
        if (shelter != null && shelter.interior().inflate(1.5).contains(pos)) return true;
        var stand = body.life().homeStand();
        return shelter == null && stand != null && Vec3.atBottomCenterOf(stand).distanceToSqr(pos) <= 2.5 * 2.5;
    }

    /** True when {@code pos} lies inside this body's household ground or its settlement ground. */
    public static boolean inside(YukkuriEntity body, Vec3 pos) {
        if (pos == null) return false;
        double homeR = DangerMath.HOME_GROUND_RADIUS;
        var shelter = body.habitat().shelter();
        if (shelter != null) {
            if (shelter.interior().inflate(1.5).contains(pos)) return true;
            if (Vec3.atBottomCenterOf(shelter.entrance()).distanceToSqr(pos) <= homeR * homeR) return true;
            if (Vec3.atBottomCenterOf(shelter.getBlockPos()).distanceToSqr(pos) <= homeR * homeR) return true;
        }
        var stand = body.life().homeStand();
        if (stand != null && Vec3.atBottomCenterOf(stand).distanceToSqr(pos) <= homeR * homeR) return true;
        var group = body.settlement().group();
        if (group != null && group.kind != SettlementData.Kind.BANDITS) {
            double setR = DangerMath.SETTLEMENT_GROUND_RADIUS;
            if (group.center != null && Vec3.atBottomCenterOf(group.center).distanceToSqr(pos) <= setR * setR) return true;
            var site = SiteLife.of(body);
            if (site != null) {
                for (var slot : site.plan().slots()) {
                    if (slot.kind() == SiteSlot.Kind.HOME || slot.kind() == SiteSlot.Kind.PLAZA
                            || slot.kind() == SiteSlot.Kind.GRANARY) {
                        if (Vec3.atBottomCenterOf(slot.anchor()).distanceToSqr(pos) <= homeR * homeR) return true;
                    }
                }
            }
        }
        return false;
    }

    /** True when a harm at {@code at} counts as attacking this body's home or settlement (wider than intruder detection). */
    public static boolean harmAtHome(YukkuriEntity body, BlockPos at) {
        if (at == null) return false;
        Vec3 pos = Vec3.atBottomCenterOf(at);
        if (inside(body, pos)) return true;
        double yardR = Math.max(DangerMath.HOME_GROUND_RADIUS + 4.0, 12.0);
        double yardSq = yardR * yardR;
        var shelter = body.habitat().shelter();
        if (shelter != null && Vec3.atBottomCenterOf(shelter.getBlockPos()).distanceToSqr(pos) <= yardSq) return true;
        var stand = body.life().homeStand();
        return stand != null && Vec3.atBottomCenterOf(stand).distanceToSqr(pos) <= yardSq;
    }

    /** Center of the body's household or settlement (for evacuating clear of it). */
    public static BlockPos anchor(YukkuriEntity body) {
        var group = body.settlement().group();
        if (group != null && group.kind != SettlementData.Kind.BANDITS && group.center != null) return group.center;
        var shelter = body.habitat().shelter();
        if (shelter != null) return shelter.getBlockPos();
        return body.life().homeStand();
    }

    /** True when {@code person} is known and trusted (or the pet's own owner) with no active harm memory. */
    public static boolean isTrustedVisitor(YukkuriEntity body, LivingEntity person) {
        return person != null && isTrustedVisitor(body, person.getUUID());
    }

    /** UUID form so remembered home-ground checks stay steady across brief line-of-sight blinks. */
    public static boolean isTrustedVisitor(YukkuriEntity body, java.util.UUID personId) {
        if (personId == null) return false;
        if (body.pet().ownedBy(personId)) return true;
        if (body.danger().isHostile(personId)) return false;
        var rel = body.life().personality().relation(personId);
        return rel.closeness() >= BondLevels.TRUST_FAMILIAR && rel.fear() < BondLevels.AFFECTION_FEAR_LIMIT;
    }

    /** Reports a witnessed/felt harm at home into the settlement's shared threat counter when applicable. */
    public static void reportSettlementHarm(YukkuriEntity body, BlockPos at, int weight) {
        if (!(body.level() instanceof ServerLevel level) || weight <= 0) return;
        var group = body.settlement().group();
        if (group == null || !harmAtHome(body, at)) return;
        SettlementData.get(level).reportThreat(group, at, level.getGameTime(), weight);
    }
}
