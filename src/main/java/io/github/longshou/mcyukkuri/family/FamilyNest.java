package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.NestDoorway;
import io.github.longshou.mcyukkuri.life.NestLayout;
import io.github.longshou.mcyukkuri.life.NestOverflow;
import io.github.longshou.mcyukkuri.life.NestResting;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.motor.geom.Detour;
import io.github.longshou.mcyukkuri.motor.geom.OccupancyMath;
import io.github.longshou.mcyukkuri.motor.surface.CollisionBoxes;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import java.util.UUID;
import java.util.HashSet;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Physical shared bedding, rather than merely membership of the same cave. */
public final class FamilyNest {
    private FamilyNest(){}
    public static String describe(YukkuriEntity e){
        var c=care(e);var home=e.habitat().shelter();
        return c!=null?c.getBlockPos()+" "+c.occupancy():home!=null?"wild="+home.bed(e.getUUID())+" large="+home.largeBed(e.getUUID()):"none";
    }
    public static CareBlockEntity care(YukkuriEntity e){
        var home=e.life().home();
        return home!=null&&home.dimension().equals(e.level().dimension())&&e.level().hasChunkAt(home.pos())
                &&e.level().getBlockEntity(home.pos()) instanceof CareBlockEntity c&&c.owns(e.getUUID())?c:null;
    }
    public static boolean sameNest(YukkuriEntity a,YukkuriEntity b){
        var first=care(a);if(first!=null)return first==care(b);
        var shelter=a.habitat().shelter();
        return shelter!=null&&shelter==b.habitat().shelter()&&shelter.bed(a.getUUID())!=null&&shelter.bed(a.getUUID()).equals(shelter.bed(b.getUUID()));
    }
    /** The one hearing rule between those who share a nest or a burrow (its walls and rims break sight): within three blocks, or four
     *  when {@code b} is at home, or six when both are. */
    public static boolean hears(YukkuriEntity a,YukkuriEntity b){
        if(a.level()!=b.level())return false;
        double near=a.distanceToSqr(b);
        return near<=36&&(near<=9||FamilySeparation.atHome(b)&&(near<=16||FamilySeparation.atHome(a)))
                &&(sameNest(a,b)||a.habitat().shelter()!=null&&a.habitat().shelter()==b.habitat().shelter());
    }
    public static boolean atAssignedNest(YukkuriEntity e){
        var c=care(e);var wild=c==null?e.habitat().shelter():null;
        BlockPos pos=c!=null?c.getBlockPos():wild!=null?wild.bed(e.getUUID()):null;
        double reach=c!=null&&c.largeNest()&&!c.hasRestingPlace(e.getUUID())?NestOverflow.BESIDE_REACH:1.5;
        return pos!=null&&e.distanceToSqr(c!=null?c.centre():Vec3.atBottomCenterOf(pos))<reach*reach&&!e.isInWaterOrBubble()&&!e.isOnFire();
    }
    /** The resident's own bed, only while its feet overlap the bedding or its rim. */
    public static BlockPos occupiedBed(YukkuriEntity e) {
        var care=care(e);
        var den=care==null?e.habitat().shelter():null;
        var bed=care!=null?care.getBlockPos():den!=null?den.bed(e.getUUID()):null;
        if (bed==null) return null;
        var centre=care!=null?care.centre():den.restSpot(bed);
        // Cull distant claims before looking up the floor. The largest bed occupies two blocks across.
        double reach=1+OccupancyMath.RIM_RING+Occupancy.foot(e.getBbWidth());
        if (Math.abs(e.getX()-centre.x)>reach || Math.abs(e.getZ()-centre.z)>reach || Math.abs(e.getY()-centre.y)>1) return null;
        if (care!=null) {
            // The authored lip may be low or flattened against a wall. Only its real horizontal shell counts.
            return e.getY()>=centre.y-OccupancyMath.FLOOR_SLACK && Double.isFinite(contactHeight(e,care,e.getBoundingBox(),null,
                    e.getY()-OccupancyMath.RIM_SLACK,Double.POSITIVE_INFINITY)) ? bed : null;
        }
        return BedContainer.of(e,den,bed).touchesBedding()?bed:null;
    }
    public static boolean large(YukkuriEntity e){
        var c=care(e);if(c!=null)return c.largeNest();
        var shelter=e.habitat().shelter();return shelter!=null&&shelter.largeBed(e.getUUID());
    }
    public static boolean shared(YukkuriEntity e, BlockPos bed) {
        var care=care(e);
        if(care!=null)return care.getBlockPos().equals(bed)&&care.residentIds().size()>1;
        var den=e.habitat().shelter();
        return den!=null&&bed.equals(den.bed(e.getUUID()))&&den.sharesBed(e.getUUID());
    }
    public static boolean atPlace(YukkuriEntity e, BlockPos bed) {
        var spot=restPosition(e,bed);
        return spot!=null&&SurfaceApproach.at(e,spot);
    }
    public static Vec3 restPosition(YukkuriEntity e,CareBlockEntity c){
        if(c.largeNest()&&!c.hasRestingPlace(e.getUUID()))return null;
        return SurfaceApproach.restingFloor(e,c.centre().add(c.restOffset(e.getUUID())));
    }
    /** Whether {@code e} already stands on a dry, clear, unoccupied beside-nest overflow spot for {@code nest}, off the way in. */
    public static boolean onOverflowSpot(YukkuriEntity e, CareBlockEntity nest) {
        if (nest == null || !nest.largeNest() || nest.canopyNest() || !e.onGround() || e.isInWaterOrBubble()) return false;
        var pos = e.position();
        var centre = nest.centre();
        var container = BedContainer.of(e, nest.getBlockPos());
        boolean outside = !nest.footprint().intersects(e.getBoundingBox())
                && (container == null || Occupancy.of(e, container) == Occupancy.OUTSIDE);
        return NestOverflow.isOverflowSpot(pos.x - centre.x, pos.y - centre.y, pos.z - centre.z, e.getBbWidth(), outside)
                && NestDoorway.leavesWayIn(nest, pos, e.getBbWidth())
                && SurfaceApproach.supportedGround(e, pos) && !crowdedOverflowSpot(e, pos);
    }
    /** Best dry, reachable beside-nest stand strictly outside {@code nest}'s rim and off its way in (covered ground preferred). */
    public static Vec3 overflowSpot(YukkuriEntity e, CareBlockEntity nest,
            java.util.function.Predicate<BlockPos> allowed, java.util.function.Predicate<BlockPos> preferredCover) {
        if (nest == null || !nest.largeNest() || nest.canopyNest()) return null;
        var level = e.level();
        var nw = nest.northWest();
        var centre = nest.centre();
        var entrance = nest.entrance();
        double entranceX = centre.x + entrance.getStepX() * 1.5;
        double entranceZ = centre.z + entrance.getStepZ() * 1.5;
        var footprint = nest.footprint();
        var container = BedContainer.of(e, nest.getBlockPos());
        Vec3 best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        for (int dx = -2; dx <= 3; dx++) for (int dz = -2; dz <= 3; dz++) {
            if (dx >= 0 && dx <= 1 && dz >= 0 && dz <= 1) continue;
            for (int dy = -1; dy <= 1; dy++) {
                var cell = nw.offset(dx, dy, dz);
                if (!level.hasChunkAt(cell)) continue;
                var spot = SurfaceApproach.restingFloor(e, Vec3.atBottomCenterOf(cell));
                // The current stand already failed the sleep or shelter check. Walking there again cannot move us.
                if (spot == null || SurfaceApproach.arrived(e, spot)) continue;
                cell = BlockPos.containing(spot);
                if (!allowed.test(cell)) continue;
                var movedBox = e.getBoundingBox().move(spot.subtract(e.position()));
                boolean outside = !footprint.intersects(movedBox)
                        && (container == null || Occupancy.at(container, spot, e.getBbWidth(), true) == Occupancy.OUTSIDE);
                if (!NestOverflow.isOverflowSpot(spot.x - centre.x, spot.y - centre.y, spot.z - centre.z, e.getBbWidth(), outside)) continue;
                if (!NestDoorway.leavesWayIn(nest, spot, e.getBbWidth()) || crowdedOverflowSpot(e, spot)) continue;
                double cost = NestOverflow.spotCost(preferredCover.test(cell), spot.x, spot.z,
                        entranceX, entranceZ, centre.x, centre.z, e.getX(), e.getZ());
                if (cost >= bestCost || !SurfaceApproach.canApproach(e, spot)) continue;
                bestCost = cost;
                best = spot;
            }
        }
        return best;
    }
    public static boolean crowdedOverflowSpot(YukkuriEntity e, Vec3 spot) {
        var box = e.getBoundingBox().move(spot.subtract(e.position())).inflate(.1, 0, .1);
        return !e.level().getEntitiesOfClass(YukkuriEntity.class, box,
                other -> other != e && other.isAlive() && !other.isPassenger()).isEmpty();
    }
    /** The floor in the middle of this bed (its 2x2 corner or its block centre), even where the body would not fully stand. */
    public static Vec3 bedMiddle(YukkuriEntity e,BlockPos bed){
        var c=care(e);
        var middle=c!=null&&c.getBlockPos().equals(bed)?c.centre():Vec3.atBottomCenterOf(bed);
        return SurfaceApproach.surface(e,middle.add(0,.1,0));
    }
    public static Vec3 restPosition(YukkuriEntity e,BlockPos bed){
        var c=care(e);if(c!=null&&c.getBlockPos().equals(bed))return restPosition(e,c);
        var home=e.habitat().shelter();
        return home!=null&&bed.equals(home.bed(e.getUUID()))?Vec3.atBottomCenterOf(bed).add(home.restOffset(e.getUUID())):Vec3.atBottomCenterOf(bed);
    }
    /** What a walk inside the hollow of this body's bed keeps off: its rim, or the edge of one that has none. */
    public static List<Detour.Box> rim(YukkuriEntity e,BlockPos bed){
        var walled=NestDoorway.bed(e,bed);
        if(walled!=null)return NestDoorway.rim(e,walled);
        var hollow=BedContainer.of(e,bed);
        return hollow==null?List.of():hollow.edge();
    }
    /** Another place in the bed this body shares, planned round those in it now ({@link NestResting#reseat}); false when there is none. */
    public static boolean reseat(YukkuriEntity e,BlockPos bed,NestLayout.Fit fit){
        if(!shared(e,bed))return false;
        var c=care(e);
        return c!=null?c.reseat(e,fit):e.habitat().shelter().reseat(e,fit);
    }
    /** One that falls asleep in the hollow of its shared bed, off its own place, has its place there from now on. */
    public static void lieDown(YukkuriEntity e){
        var bed=e.life().homeStand();
        if(bed!=null&&shared(e,bed)&&bedOccupancy(e,bed)==Occupancy.INSIDE_SUPPORTED&&!atPlace(e,bed))reseat(e,bed,NestLayout.Fit.HERE);
    }
    /** Feet fully inside the assigned large bed, not on its rim or entrance shoulders (one rule for every nest arrival). */
    public static boolean onLargeFloor(YukkuriEntity e){
        var c=care(e);
        if(c!=null)return c.largeNest()&&bedOccupancy(e,c.getBlockPos())==Occupancy.INSIDE_SUPPORTED;
        var shelter=e.habitat().shelter();
        if(shelter==null||!shelter.largeBed(e.getUUID()))return false;
        var bed=shelter.bed(e.getUUID());
        return bed!=null&&bedOccupancy(e,bed)==Occupancy.INSIDE_SUPPORTED;
    }
    /** The body's occupancy of the nest bed at this block; null when the block is not a nest bed (covered ground, house entrance). */
    public static Occupancy bedOccupancy(YukkuriEntity e,BlockPos bed){
        var container=BedContainer.of(e,bed);
        return container==null?null:Occupancy.of(e,container);
    }
    private record Bed(Vec3 centre,double contactHeight,CareBlockEntity nest){}
    /** Resolve all occupied nest quarters to their owner, then confirm the actual collision top under the feet. */
    private static java.util.List<Bed> beds(YukkuriEntity e,boolean birthContact){
        var found=new java.util.ArrayList<Bed>();
        var visited=new HashSet<BlockPos>();var feet=e.getBoundingBox();
        var impact=birthContact&&e.family().awaitingLanding()&&e.yo>e.getY()+1e-6
                ?feet.move(e.xo-e.getX(),0,e.zo-e.getZ()):null;
        var box=impact==null?feet:feet.minmax(impact);
        // A cushion overhangs its own cell; a 2x2 nest stores its block entity only in the north-west quarter.
        for(var pos:BlockPos.betweenClosed(BlockPos.containing(box.minX-1,e.getY()-.01,box.minZ-1),
                BlockPos.containing(box.maxX+1,e.getY(),box.maxZ+1))){
            if(!e.level().hasChunkAt(pos))continue;
            var state=e.level().getBlockState(pos);
            var origin=state.getBlock() instanceof LargeNestBlock?LargeNestBlock.origin(state,pos):pos.immutable();
            if(!visited.add(origin)||!(e.level().getBlockEntity(origin) instanceof CareBlockEntity c)
                    ||c.kind()!=CareBlock.Kind.NEST)continue;
            // Vanilla resolves the downward move before its horizontal components. A newborn can hit the soft
            // wall and slide partly past its edge in that same tick; the final centre alone is not the impact point.
            double contact=contactHeight(e,c,feet,impact,e.getY()-.002,e.getY()+.002);
            if(Double.isFinite(contact))found.add(new Bed(c.centre(),contact,c));
        }
        return found;
    }
    /** A body centre may be beyond the rim while its real footprint is still resting on its edge. */
    private static double contactHeight(YukkuriEntity e, CareBlockEntity nest, AABB feet, AABB impact, double minTop, double maxTop) {
        var origin = nest.getBlockPos();
        var level = e.level();
        var context = CollisionContext.of(e);
        boolean large = nest.largeNest();
        double highest = Double.NEGATIVE_INFINITY;
        for (int part = 0; part < (large ? 4 : 1); part++) {
            var at = nest.northWest().offset(part & 1, 0, part >> 1);
            if (!level.hasChunkAt(at)) continue;
            var state = level.getBlockState(at);
            if (large && (!(state.getBlock() instanceof LargeNestBlock) || !LargeNestBlock.origin(state, at).equals(origin))) continue;
            var shape = state.getCollisionShape(level, at, context);
            var x = shape.getCoords(Direction.Axis.X);
            var y = shape.getCoords(Direction.Axis.Y);
            var z = shape.getCoords(Direction.Axis.Z);
            for (var box : CollisionBoxes.of(shape)) {
                double top = y.getDouble(box.maxY()) + at.getY();
                if (top < minTop || top > maxTop) continue;
                double minX = x.getDouble(box.minX()) + at.getX(), maxX = x.getDouble(box.maxX()) + at.getX();
                double minZ = z.getDouble(box.minZ()) + at.getZ(), maxZ = z.getDouble(box.maxZ()) + at.getZ();
                if (overlaps(feet, minX, maxX, minZ, maxZ) || impact != null && overlaps(impact, minX, maxX, minZ, maxZ))
                    highest = Math.max(highest, top - origin.getY());
            }
        }
        return highest;
    }

    private static boolean overlaps(AABB feet, double minX, double maxX, double minZ, double maxZ) {
        return maxX > feet.minX + 1e-6 && minX < feet.maxX - 1e-6
                && maxZ > feet.minZ + 1e-6 && minZ < feet.maxZ - 1e-6;
    }
    /**
     * A real contact with soft bedding cancels only the birth fall, never water or other hazards: the newborn's feet on the
     * level pad or floor of a nest (a 2x2 nest, a pet cushion nest, or its family's large wild bed), inside the rim. A kit
     * resting on the rim itself is not in the nest (see {@link #rimCentre}).
     */
    public static boolean cushions(YukkuriEntity baby){
        if(!baby.onGround()||baby.isInWaterOrBubble())return false;
        for(var bed:beds(baby,true))if(bed.contactHeight()<bed.nest().padTop())return true;
        // Burrow bedding is drawn on the real floor, without a CareBlock collision shell.
        if(care(baby)!=null)return false;
        var centre=largeCentre(baby);
        double floor=NestResting.LARGE.box();
        return centre!=null&&Math.abs(baby.getX()-centre.x)<floor&&Math.abs(baby.getZ()-centre.z)<floor&&Math.abs(baby.getY()-centre.y)<.4;
    }
    /** The centre of the nest whose soft rim or bolster a landed kit is resting on (above the floor, within the rim), else null. */
    public static Vec3 rimCentre(YukkuriEntity baby){
        if(!baby.onGround()||baby.isInWaterOrBubble())return null;
        for(var bed:beds(baby,true))if(bed.contactHeight()>=bed.nest().padTop())return bed.centre();
        return null;
    }
    /** The pet nest whose soft rim or bolster a landed baby is resting on (see {@link #rimCentre}), else null. */
    public static CareBlockEntity rimNest(YukkuriEntity baby){
        if(!baby.onGround()||baby.isInWaterOrBubble())return null;
        for(var bed:beds(baby,false))if(bed.contactHeight()>=bed.nest().padTop())return bed.nest();
        return null;
    }
    /** The common corner of the real 2x2 nest this actor is assigned to; null without a large nest. */
    public static Vec3 largeCentre(YukkuriEntity e){
        var c=care(e);if(c!=null)return c.largeNest()?c.centre():null;
        var shelter=e.habitat().shelter();
        if(shelter==null||!shelter.largeBed(e.getUUID()))return null;
        var bed=shelter.bed(e.getUUID());
        return bed==null?null:Vec3.atBottomCenterOf(bed);
    }
    public static void tick(YukkuriEntity e){
        var c=care(e);
        if(!e.life().isSleeping()&&e.family().brood()!=null&&(c==null||!c.canopyNest())&&!large(e)&&e.tickCount%200==0){
            for(var pos:BlockPos.betweenClosed(e.blockPosition().offset(-8,-1,-8),e.blockPosition().offset(8,1,8))){
                // Canopy homes are claimed only through the predator's own flight/search (PredatorLife); this generic scan
                // is for an ordinary wandering body spontaneously finding a free large bed.
                if(e.level().hasChunkAt(pos)&&e.level().getBlockEntity(pos) instanceof CareBlockEntity nest&&nest.largeNest()&&!nest.canopyNest()&&nest.canClaim(e)
                        &&e.life().assignHome(GlobalPos.of(e.level().dimension(),pos.immutable()))){c=nest;break;}
            }
        }
        if(!e.life().isSleeping()&&e.family().adult()&&e.family().partner()!=null&&((ServerLevel)e.level()).getEntity(e.family().partner()) instanceof YukkuriEntity mate){
            var shared=care(mate);
            if (shared != null && shared != c) {
                boolean join = shared.canopyNest() || shared.largeNest() && (c == null || !c.canopyNest()) && e.distanceToSqr(mate) < 64;
                if (join && shared.canClaim(e) && e.life().assignHome(mate.life().home())) c = shared;
            }
        }
        // An overflow resident already asleep beside its large nest skips per-tick floor re-claims until it wakes.
        if(c!=null&&(!e.life().isSleeping()||c.hasRestingPlace(e.getUUID()))){
            var result=c.claim(e.getUUID());
            if(result==CareBlockEntity.Claim.REFUSED){
                // claim() may already have turned a grown child out and given it a new bed; only an address still on this nest is released here.
                var address=e.life().home();
                if(address==null||address.pos().equals(c.getBlockPos())){
                    GameplayLog.event(e,"home","nest no longer fits stage/body old={} stage={}",c.getBlockPos(),e.family().stage());
                    e.life().releaseHome();
                }
                c=null;
            } else if(result==CareBlockEntity.Claim.NO_SPACE_TONIGHT){
                // The address is kept: the overflow body sleeps beside the nest tonight (PredatorLife.needsRoost), not evicted.
                GameplayLog.limited(e,"home","nest_overflow_tonight",200,"nest keeps address, no slot tonight nest={}",c.getBlockPos());
            }
        }
        // The design's rain claim (a body on the aerie is not rained on: the nest block itself tops its column) checked against
        // the real isRainingAt/rainOnBody of a body actually on its bed, not one sheltering beneath the platform.
        if(c!=null&&c.canopyNest()&&e.level().isRaining()&&occupiedBed(e)!=null){
            var level=(ServerLevel)e.level();
            var top=BlockPos.containing(e.getX(),e.getBoundingBox().maxY,e.getZ());
            var nestPos=c.getBlockPos();
            GameplayLog.limited(e,"home","aerie_rain_check",400,"aerie rain check isRainingAt={} rainOnBody={} nest={}",
                    () -> new Object[]{level.isRainingAt(top),e.life().rainOnBody(),nestPos});
        }
        var shelter=e.habitat().shelter();
        if(shelter!=null)shelter.enforceBedCapacity(e);
        // One shared write point for every nest's sleep facing (users 12-07, 12-08): a settled sleeper faces the nest's own
        // centre (the shared corner of a 2x2 bed, or a burrow bed's own rest spot), turned toward the bed's open front
        // (CareBlockEntity.entrance: the doorway, or the side an aerie was placed facing) by NestLayout.SLEEP_TURN, so two
        // opposite-side adults lie at an obtuse angle opening toward that front with the young in its hollow, neither face to
        // face nor queued on one facing. A burrow bed has no front of its own: its sleepers face its rest spot.
        if(e.life().isSleeping()){
            var restBed=occupiedBed(e);
            if(restBed!=null){
                var centre=c!=null?c.centre():shelter!=null?shelter.restSpot(restBed):null;
                if(centre!=null){
                    var front=c!=null?c.entrance():null;
                    var toward=centre.subtract(e.position());
                    var way=front==null?null:NestLayout.sleepFacing(toward.x,toward.z,front.getStepX(),front.getStepZ());
                    float yaw=way==null?SurfaceApproach.yaw(e.position(),centre):SurfaceApproach.yaw(Vec3.ZERO,new Vec3(way.x(),0,way.z()));
                    SurfaceApproach.face(e,yaw);
                    var aerie=c;
                    if(aerie!=null&&aerie.canopyNest())GameplayLog.limited(e,"home","aerie_sleep_facing",400,
                            "aerie sleep facing seat={} yaw={} front={} nest={}",() -> new Object[]{aerie.restOffset(e.getUUID()),yaw,front,aerie.getBlockPos()});
                }
            }
        }
        boolean canopyYoung = e.getVariant().isPredator() && !e.family().adult() && !e.family().subadult();
        boolean needsBed = c == null && e.family().stage() == FamilyLife.Stage.BABY;
        if ((canopyYoung || needsBed) && !e.family().awaitingLanding() && !e.isPassenger()) {
            var parents = e.family().caregiverIds();
            for (var id : parents) if (id != null && ((ServerLevel)e.level()).getEntity(id) instanceof YukkuriEntity parent) {
                var nest = care(parent);
                if (nest == null || nest == c) continue;
                boolean join = canopyYoung && nest.canopyNest() || needsBed && nest.largeNest() && e.distanceToSqr(parent) < 64;
                if (join && nest.canClaim(e) && e.life().assignHome(parent.life().home())) break;
            }
        }
        if(!large(e)||!atAssignedNest(e))return;
        var peers=e.level().getEntitiesOfClass(YukkuriEntity.class,e.getBoundingBox().inflate(3),other->other!=e&&other.isAlive()&&sameNest(e,other)&&atAssignedNest(other));
        if(peers.isEmpty())return;
        boolean babies=e.family().stage()==FamilyLife.Stage.BABY||peers.stream().anyMatch(other->other.family().stage()==FamilyLife.Stage.BABY);
        e.mind().soothe(babies?.1f:.05f,"shared_nest");
        if(e.tickCount%(babies?600:1200)==0)for(var peer:peers){
            YukkuriWorldData.get((ServerLevel)e.level()).relate(e.getUUID(),peer.getUUID(),1);
            GameplayLog.event(e,"family","shared nest closeness peer={} change=1 babies={}",peer.getUUID(),babies);
        }
    }
}
