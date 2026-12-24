package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.random.ModRandom;

import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.VillageBin;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.pose.DishFit;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Server-side physical contact for ordinary ground food, sharing and interrupted meals. */
public final class ItemContact {

    public static boolean reaches(YukkuriEntity actor,Vec3 target,double radius) {
        return reaches(actor, MouthPlacement.position(actor, target.y), MouthPlacement.outward(actor), target, radius);
    }

    private static boolean reaches(YukkuriEntity actor, Vec3 mouth, Vec3 outward, Vec3 target, double radius) {
        double reach=Math.max(.045,.12*actor.getScale()*actor.growthScale())+Math.max(0,radius);
        if(mouth.distanceToSqr(target)>reach*reach)return false;
        Vec3 offset=target.subtract(mouth);
        // A nearby stack behind the cheeks is not in the mouth.
        if(offset.horizontalDistanceSqr()>.0025&&offset.dot(outward)<-.025)return false;
        return clear(actor,mouth,target);
    }

    public static boolean reaches(YukkuriEntity actor,ItemEntity item) {
        return item!=null&&item.isAlive()&&item.level()==actor.level()&&!item.hasPickUpDelay()
                &&reaches(actor,item.position().add(0,.06,0),.06);
    }

    public static boolean mouthsMeet(YukkuriEntity giver,YukkuriEntity receiver) {
        if(giver==receiver||giver.level()!=receiver.level()||!giver.isAlive()||!receiver.isAlive())return false;
        double level=Math.min(MouthPlacement.position(giver).y,MouthPlacement.position(receiver).y);
        return reaches(giver,MouthPlacement.position(receiver,level),.04*receiver.getScale()*receiver.growthScale())
                &&reaches(receiver,MouthPlacement.position(giver,level),.04*giver.getScale()*giver.growthScale());
    }

    public static boolean clear(YukkuriEntity actor,Vec3 from,Vec3 to) {
        return actor.level().clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,actor)).getType()==HitResult.Type.MISS;
    }

    /** Navigation destination, keeping the mouth forward of the colliding body. */
    public static Vec3 approach(YukkuriEntity actor,Vec3 target) {
        Vec3 direction=target.subtract(actor.position()).multiply(1,0,1);
        if(direction.lengthSqr()<1.0e-6)direction=MouthPlacement.outward(actor).multiply(1,0,1);
        Vec3 stand=target.subtract(direction.normalize().scale(mouthOffset(actor)));
        // The stand lies at the target's own height: food on a bank a block above the body is reached by stepping up to it, not by a
        // stand sunk into that bank at the body's height (which no route reaches). Only a target with no ground under it keeps the body's level.
        var ground=SurfaceApproach.floor(actor,new Vec3(stand.x,target.y,stand.z));
        if(ground!=null&&Math.abs(ground.y-target.y)<=.15)return ground;
        var beside=reachable(actor,target);
        if(beside!=null)return beside;
        return ground!=null?ground:new Vec3(stand.x,actor.getY(),stand.z);
    }

    /** The nearest stand round the item, at its own height, that a way leads to now; null when there is none. */
    public static Vec3 reachable(YukkuriEntity actor,Vec3 target) {
        return SurfaceApproach.beside(actor,target,mouthOffset(actor),at->Math.abs(at.y-target.y)<=.15);
    }

    /** How far ahead of its feet this body's mouth is when it takes something off the floor it stands on. */
    private static double mouthOffset(YukkuriEntity actor) {
        return Math.max(.04,MouthPlacement.position(actor,actor.getY()).subtract(actor.position()).horizontalDistance());
    }

    /** One walk's {@link #reachable} stand: it stays the same while the item lies where it was. A body on its way sees the item on
     *  another bearing each tick, and in the middle of a step or on a brink it finds no stand at all. */
    public static final class Stand {
        private Vec3 at, feet;

        public Vec3 by(YukkuriEntity actor, Vec3 target) {
            if (feet == null || !target.equals(at)) {
                at = target;
                feet = reachable(actor, target);
            }
            return feet;
        }

        public void clear() { at = feet = null; }
    }

    public record BowlStand(Vec3 feet, Vec3 contact) {
        public boolean at(YukkuriEntity actor) {
            return actor.onGround() && actor.position().distanceToSqr(feet) < 1.e-5
                    && SurfaceApproach.supportedGround(actor, actor.position());
        }

        public float yaw() { return SurfaceApproach.yaw(feet, contact); }

        public boolean facing(YukkuriEntity actor) {
            return Math.abs(Mth.wrapDegrees(yaw() - actor.bodyYaw())) <= .1;
        }

        public boolean reaches(YukkuriEntity actor) { return at(actor) && facing(actor) && clearFrom(actor, actor.position()); }

        public Vec3 aboveLip() { return contact.add(0, .0001, 0); }

        public boolean clearFrom(YukkuriEntity actor, Vec3 stand) {
            // The muzzle folds over the ceramic. A small body's eyes can be below the lip.
            var lip = aboveLip();
            return clear(actor, new Vec3(stand.x, Math.max(stand.y + actor.getEyeHeight(), lip.y), stand.z), lip);
        }
    }

    /** A flat-sided bowl needs a body-sized stand off an exposed face. A radial step toward a corner can overlap its rim. */
    public static BowlStand bowlStand(YukkuriEntity actor, BlockPos bowl) {
        var level = actor.level();
        var rim = ((CareBlock) level.getBlockState(bowl).getBlock()).dish().bounds().move(bowl);
        var center = rim.getCenter();
        Vec3 mouth = MouthPlacement.position(actor, actor.getY() + rim.getYsize()).subtract(actor.position());
        var fit = DishFit.stand(actor.getBbWidth() * 8, SurfaceApproach.supportRadius(actor) * 16,
                mouth.horizontalDistance() * 16);
        var top = new Vec3(center.x, rim.maxY, center.z);
        double shortest = Double.POSITIVE_INFINITY, shortestHeld = Double.POSITIVE_INFINITY;
        BowlStand chosen = null, held = null;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            var outward = Vec3.atLowerCornerOf(side.getNormal());
            var across = Vec3.atLowerCornerOf(side.getClockWise().getNormal());
            var stand = top.add(outward.scale(fit.x() / 16)).add(across.scale(fit.z() / 16));
            var contact = top.add(outward.scale(fit.lipX() / 16)).add(across.scale(fit.lipZ() / 16));
            var foot = SurfaceApproach.floor(actor, stand);
            // Between perch and adult sizes the planted body stretches up from the floor beside the dish.
            if (foot == null || (fit.perched() ? Math.abs(foot.y - rim.maxY) > .001
                    : contact.y < foot.y || contact.y - foot.y > Math.max(actor.getBbHeight(), rim.getYsize()))) continue;
            var candidate = new BowlStand(foot, contact);
            if (!candidate.clearFrom(actor, foot)) continue;
            double distance = SurfaceApproach.routeLength(actor, foot, null);
            // A stand another body is standing on is the last choice: a free side of the dish comes first, however far.
            if (SurfaceApproach.occupant(actor, foot) != null) {
                if (distance >= shortestHeld) continue;
                shortestHeld = distance;
                held = candidate;
            } else {
                if (distance >= shortest) continue;
                shortest = distance;
                chosen = candidate;
            }
        }
        return chosen != null ? chosen : held;
    }

    /** A bowl spill uses the same spawn boundary and retains the bowl's serving if the world refuses it. */
    public static ItemEntity release(YukkuriEntity actor, ItemStack owned, int pickupDelay) {
        return release(actor, owned, MouthPlacement.position(actor),
                MouthPlacement.outward(actor).scale(.025).add(0, -.015, 0), drop -> drop.setPickUpDelay(pickupDelay));
    }

    /** A deliberate put-down needs a dry collision top under the actual release point. */
    public static boolean hasReleaseSupport(Entity actor, Vec3 at) {
        return releaseSurface(actor, at) != null;
    }

    /** Where an item released without horizontal motion would land, or null without dry support. */
    public static Vec3 releaseSurface(Entity actor, Vec3 at) {
        return releaseSurface(actor, at, actor.getY());
    }

    /** The same, for a floor the actor is not standing on yet: the probe reaches down to {@code floorY} (the floor's own height). */
    public static Vec3 releaseSurface(Entity actor, Vec3 at, double floorY) {
        var below = new Vec3(at.x, Math.min(at.y - .05, floorY - .10), at.z);
        var hit = actor.level().clip(new ClipContext(at, below, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, actor));
        return hit.getType() == HitResult.Type.BLOCK && hit.getDirection() == Direction.UP
                && actor.level().getFluidState(hit.getBlockPos()).isEmpty() ? hit.getLocation() : null;
    }

    public static ItemEntity releaseSupported(YukkuriEntity actor, ItemStack owned, int pickupDelay) {
        Vec3 mouth = MouthPlacement.position(actor);
        return hasReleaseSupport(actor, mouth)
                ? release(actor, owned, mouth, Vec3.ZERO, drop -> drop.setPickUpDelay(pickupDelay)) : null;
    }

    /** The caller supplies the physical contact and retains the payload on a refused spawn. */
    public static ItemEntity release(Entity holder, ItemStack owned, Vec3 at, Vec3 velocity) {
        return release(holder, owned, at, velocity, ItemEntity::setDefaultPickUpDelay);
    }

    public static void shearFeedback(YukkuriEntity source,Player player,Vec3 at){
        source.level().playSound(null,at.x,at.y,at.z,SoundEvents.SHEEP_SHEAR,SoundSource.PLAYERS,1,1);
        source.level().gameEvent(GameEvent.SHEAR,at,GameEvent.Context.of(player));
        GameplayLog.event(source,"interaction","shear; contact={} above_feet={}",at,at.y-source.getY());
    }

    private static ItemEntity release(Entity holder, ItemStack owned, Vec3 at, Vec3 velocity, Consumer<ItemEntity> pickupDelay) {
        if (holder.level().isClientSide || owned.isEmpty()) return null;
        var dropped = ModRandom.created(new ItemEntity(holder.level(), at.x, at.y, at.z, owned.copy()), holder.getRandom());
        Motor.velocity(dropped, velocity, "item_release");
        pickupDelay.accept(dropped);
        VillageBin.markLitter(holder, dropped);
        return holder.level().addFreshEntity(dropped) ? dropped : null;
    }

    private ItemContact() {}
}
