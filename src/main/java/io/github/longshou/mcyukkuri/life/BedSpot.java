package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.life.NestLayout.Place;
import io.github.longshou.mcyukkuri.motor.geom.Detour;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Where a body lies down in its own bed: a free spot there, looked for as it comes ({@link NestLayout#choose}). It is the aim of its walk and
 *  keeps the spot from nobody. */
final class BedSpot {
    private final YukkuriEntity body;
    private BlockPos bed;
    private Place aim;
    private Vec3 spot;
    private long looked = -1;

    BedSpot(YukkuriEntity body) { this.body = body; }

    /** Where it lies in this bed, or would lie down now; null when there is no room that it can walk to. {@code care}: null in a burrow. */
    Vec3 in(BlockPos at, CareBlockEntity care) {
        long now = body.level().getGameTime();
        if (now == looked && at.equals(bed)) return spot;
        // The aim lasts for one walk; the next one looks round afresh.
        if (!at.equals(bed) || now - looked > 1 && !settled()) aim = null;
        looked = now;
        bed = at;
        var centre = care != null ? care.centre() : body.habitat().shelter().restSpot(at);
        aim = look(care, centre);
        spot = aim == null ? null : care == null ? centre.add(aim.x(), 0, aim.z())
                : SurfaceApproach.restingFloor(body, centre.add(aim.x(), .1, aim.z()));
        return spot;
    }

    /** Whether it lies here, or stands where it is about to lie down. Those who walk or just stand in the bed are gone in a moment or give way. */
    private boolean settled() { return liesDown() || spot != null && SurfaceApproach.at(body, spot); }

    /** From its look over the bed on it stays where it is, also where others held it up on the way to its spot. */
    private boolean liesDown() { return body.life().goingToSleep() || body.life().looksOver(bed); }

    /** Whether its way in is only crowded: one that may lie down now as well stands on this bedding and is about to. Who is on it itself waits for nobody. */
    boolean crowded(BlockPos at) {
        return body.occupiedBed() == null && !body.level().getEntitiesOfClass(YukkuriEntity.class, new AABB(at).inflate(2),
                o -> at.equals(o.occupiedBed()) && !o.life().bedSpot.settled() && o.life().mayRest()).isEmpty();
    }

    private Place look(CareBlockEntity care, Vec3 centre) {
        var container = BedContainer.of(body, bed);
        if (container == null) return null;
        var self = NestResting.place(body, centre);
        var here = Occupancy.of(body, container);
        if (here == Occupancy.INSIDE_SUPPORTED && liesDown()) return self;
        var hollow = care != null ? care.bed() : body.habitat().shelter().hollow(bed);
        double half = hollow.levelHalf(), foot = Occupancy.foot(body.getBbWidth());
        // It steps in at the doorway, or over any edge of a bed without a rim; on a canopy nest it lands.
        boolean outside = !here.entered(), walled = NestDoorway.bed(body, bed) != null;
        boolean lands = care != null && care.canopyNest() && (outside || body.predatorFlying());
        boolean shared = FamilyNest.shared(body, bed), middle = CareBlockEntity.expecting(body) || !shared && hollow.centreFirst();
        var front = care == null ? null : new Vec(care.entrance().getStepX(), 0, care.entrance().getStepZ());
        var there = !shared ? List.<YukkuriEntity>of() : body.level().getEntitiesOfClass(YukkuriEntity.class, AABB.ofSize(centre, 2 * half, 2, 2 * half),
                o -> o != body && o.isAlive() && !o.isPassenger() && (o.life().bedSpot.settled() || lands && o.occupiedBed() != null));
        // The way it then walks over the hollow's floor (YukkuriGroundNavigation#bedStep).
        var solid = new ArrayList<>(FamilyNest.rim(body, bed));
        for (var box : there.stream().map(YukkuriEntity::getBoundingBox).toList()) solid.add(Detour.Box.aligned(0, box.minX, box.minZ, box.maxX, box.maxZ));
        return NestLayout.choose(half, self, aim, there.stream().map(o -> NestResting.place(o, centre)).toList(), front, middle, p -> {
            if (!container.takesPlace(p.x(), p.z())) return false;
            if (lands) return true;
            var to = centre.add(p.x(), 0, p.z());
            var from = outside && walled ? NestDoorway.stand(body, care, to) : body.position();
            return from != null && !Detour.through(from.x, from.z, to.x, to.z, foot, solid).shut();
        }, SurfaceApproach.ARRIVAL);
    }
}
