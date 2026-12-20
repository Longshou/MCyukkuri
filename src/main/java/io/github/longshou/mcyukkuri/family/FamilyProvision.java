package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Chooses between the people who actually share the dependants and the same home. */
public final class FamilyProvision {
    private final List<YukkuriEntity> children;
    private final List<YukkuriEntity> caregivers;

    private FamilyProvision(List<YukkuriEntity> children, List<YukkuriEntity> caregivers) {
        this.children = children;
        this.caregivers = caregivers;
    }

    public List<YukkuriEntity> caregivers() { return caregivers; }
    public boolean hasChildren() { return !children.isEmpty(); }

    /** Routine grass stocking yields only when another caregiver of this home is already visibly out for food. */
    public static boolean letsGatherStock(YukkuriEntity body) {
        var provision = atHomeOf(body);
        return !provision.hasChildren() || !provision.otherOutForFood(body);
    }

    static BlockPos home(YukkuriEntity body) {
        var shelter = body.habitat().shelter();
        return shelter == null ? body.life().homeStand() : shelter.getBlockPos();
    }

    static BlockPos entrance(YukkuriEntity body) {
        var shelter = body.habitat().shelter();
        if (shelter != null) return shelter.entrance();
        var nest = body.life().homeStand();
        if (nest == null) return null;
        var door = body.life().entrance(nest);
        return door == null ? nest : door;
    }

    static boolean sharesHome(YukkuriEntity a, YukkuriEntity b) {
        var home = home(a);
        return home != null && home.equals(home(b));
    }

    /** An older sibling can help at their shared home when neither parent is available there. */
    static boolean siblingCare(YukkuriEntity caregiver, YukkuriEntity child) {
        if (caregiver == child || !(caregiver.family().adult() || caregiver.family().subadult())
                || !child.childhood().shouldStayWithParents()) return false;
        var a = caregiver.family();
        var b = child.family();
        if (!(a.mother() != null && a.mother().equals(b.mother())
                || a.father() != null && a.father().equals(b.father()))) return false;
        if (!sharesHome(caregiver, child)) return false;
        if (!(caregiver.level() instanceof ServerLevel level)) return false;
        for (UUID id : b.caregiverIds())
            if (id != null && level.getEntity(id) instanceof YukkuriEntity parent && parent.isAlive()
                    && !parent.body().dying() && sharesHome(parent, child)
                    && !outForFood(parent) && !caregiver.family().kinOverdue(id)) return false;
        return true;
    }

    public static FamilyProvision atHomeOf(YukkuriEntity body) {
        var home = home(body);
        if (home == null) return new FamilyProvision(List.of(), List.of());
        var area = new AABB(home).inflate(24, 8, 24);
        var children = body.level().getEntitiesOfClass(YukkuriEntity.class, area,
                child -> child.isAlive() && child.childhood().shouldStayWithParents() && sharesHome(body, child)
                        && body.family().caresFor(child));
        if (children.isEmpty()) return new FamilyProvision(children, List.of());
        var members = new LinkedHashSet<>(body.level().getEntitiesOfClass(YukkuriEntity.class, area,
                adult -> adult.isAlive() && !adult.body().dying() && sharesHome(body, adult)
                        && children.stream().anyMatch(adult.family()::caresFor)));
        var level = (ServerLevel) body.level();
        for (var child : children) {
            for (UUID id : child.family().caregiverIds()) {
                if (id != null && level.getEntity(id) instanceof YukkuriEntity parent && parent.isAlive()
                        && !parent.body().dying() && outForFood(parent) && sharesHome(body, parent) && parent.family().caresFor(child))
                    members.add(parent);
            }
        }
        return new FamilyProvision(children, List.copyOf(members));
    }

    /** True when another caregiver sharing this home is already out gathering or fetching food. */
    public boolean otherOutForFood(YukkuriEntity body) {
        return caregivers.stream().anyMatch(peer -> peer != body && !body.family().kinOverdue(peer.getUUID()) && outForFood(peer));
    }

    public static boolean outForFood(YukkuriEntity body) {
        return body.forageTrip().familyOuting() || body.family().feeding().fetchingOutside();
    }

    /** A sole caregiver hurries for a hungry dependant, within its own strength and willingness to act. */
    public double childFoodUrgency(YukkuriEntity body) {
        if (caregivers.stream().anyMatch(peer -> peer != body && !body.family().kinOverdue(peer.getUUID()))) return 0;
        double need = children.stream().mapToDouble(child -> Math.clamp((60 - child.life().nutrition()) / 50, 0, 1))
                .max().orElse(0);
        var life = body.life();
        return need * (.5 + .005 * life.personality().friendliness()) * (.6 + .004 * life.personality().boldness())
                * (.6 + .004 * life.energy()) * body.body().healthRatio();
    }

    static boolean canFetchOutside(YukkuriEntity body) {
        return !atHomeOf(body).otherOutForFood(body);
    }

    static boolean nearHome(YukkuriEntity body, BlockPos point) {
        var home = home(body);
        if (home == null) return true;
        var shelter = body.habitat().shelter();
        return shelter != null && shelter.contains(point) || point.distSqr(home) <= 16;
    }

    /** The stand at the door for a body that comes back to look out: beside a den's doorway lane, at the door of any other home. */
    static Vec3 entranceStand(YukkuriEntity body) {
        if (body.habitat().shelter() != null) return besideDoorway(body);
        var door = entrance(body);
        return door == null ? null : SurfaceApproach.floor(body, Vec3.atBottomCenterOf(door));
    }

    /**
     * The cell inside the den beside its one-cell doorway lane (the nearer side, one row deeper when the first row is not free), or
     * null when no such cell can be reached: where a body waits at the door without blocking anyone who passes through it.
     */
    static Vec3 besideDoorway(YukkuriEntity body) {
        var shelter = body.habitat().shelter();
        var den = Vec3.atBottomCenterOf(shelter.getBlockPos());
        var axis = Vec3.atLowerCornerOf(shelter.facing().getNormal());
        var side = Vec3.atLowerCornerOf(shelter.facing().getClockWise().getNormal());
        Vec3 best = null;
        for (int depth = 0; depth <= 1 && best == null; depth++)
            for (int sign = -1; sign <= 1; sign += 2) {
                var stand = SurfaceApproach.floor(body, den.subtract(axis.scale(depth)).add(side.scale(sign)));
                if (stand != null && SurfaceApproach.canApproach(body, stand)
                        && (best == null || body.position().distanceToSqr(stand) < body.position().distanceToSqr(best))) best = stand;
            }
        return best;
    }
}
