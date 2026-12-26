package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.NestResting;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.BodyFootprint;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.ContactResolver;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * The randomized launch of a newborn on land (project design: the numbers below are this project's, not the source material's).
 * A live kit is pushed out with a random strength and a small yaw error; a stem fruit is tossed sideways a little as it comes
 * away. Only the first impulse is decided here; the rest is vanilla physics, so where the kit comes down (hat, nest cushion or
 * bare ground) is decided by real contact in {@link FamilyLife}. The plan is handed to {@code motor.action.Launch} once and
 * never re-rolled.
 */
public final class BirthLaunch {
    private BirthLaunch(){}
    /** Push strength factor: exp(N(PUSH_LOG_MEAN, PUSH_LOG_SIGMA)) clamped to [PUSH_MIN, PUSH_MAX]. 项目设计 */
    static final double PUSH_LOG_MEAN=.03, PUSH_LOG_SIGMA=.32, PUSH_MIN=.4, PUSH_MAX=2.2;
    /** Yaw error around the aimed direction, degrees: N(0, YAW_SIGMA) clamped to +-YAW_MAX. 项目设计 */
    static final double YAW_SIGMA=8, YAW_MAX=25;
    /** A lined-up catch uses a quarter of the free push error, about a tenth of a block at a typical hat distance. */
    static final double CATCH_SPREAD=.25;
    /** Upward speed of a live kit (blocks per tick) with its relative spread: next to none, it slides out and drops before her. 项目设计 */
    static final double LIFT=.01, LIFT_SPREAD=.1;
    /** A cautious mother aims short; even the boldest aims inside half the room so the strongest push has floor left. */
    private static final double NEST_REACH_LOW=.28, NEST_REACH_HIGH=.42;
    /** How far a kit pushed out with neither hat nor nest comes to lie (blocks). 项目设计 */
    static final double GROUND_REACH=.44;
    /** Stem fruit toss: horizontal speed = clamp(STEM_MEDIAN * exp(N(0, STEM_SIGMA)), 0, STEM_MAX) in a random direction, then a gentle fall. 项目设计 */
    static final double STEM_MEDIAN=.012, STEM_SIGMA=.9, STEM_MAX=.06, STEM_DROP=-.015;
    /** The longest aim any birth launch is given: a catching hat's catchment reach, the same 1.25 blocks a hat zone is chosen within. */
    private static final double MAX_AIM=1.25;
    /** Highest hat target above the launch point the arc lift is bounded for (blocks). */
    private static final double HAT_RISE=3;
    /**
     * The fastest impulse the draw can produce (blocks per tick), used by {@code Launch.check} as its ceiling: either the live
     * draw (longest aim at the lowest lift, strongest push) or the hat arc (bounded horizontal speed, strongest push, and the
     * greatest lift over its allowed rise and flight times), whichever is larger.
     */
    public static final double MAX_SPEED;
    static {
        double low=LIFT*(1-LIFT_SPREAD),high=LIFT*(1+LIFT_SPREAD);
        double live=Math.hypot(speedFor(MAX_AIM,low,0)*PUSH_MAX,high);
        double hatHorizontal=HatGeometry.MAX_SPEED/16*PUSH_MAX,hatLift=0;
        for(int ticks=LiveBirthGeometry.CATCH_ARC_TICKS;ticks<=LiveBirthGeometry.CATCH_ARC_LONGEST;ticks++)
            hatLift=Math.max(hatLift,Ballistic.forward(new Vec(1,HAT_RISE,0),new Vec(1,0,0),ticks).y());
        MAX_SPEED=Math.max(live,Math.hypot(hatHorizontal,hatLift));
    }

    enum Target { HAT, NEST, GROUND }

    /**
     * What was decided for one kit; {@code aim} is the planned landing point, {@code nominal} the unscaled horizontal speed and
     * {@code hat} the hull it was aimed at (null for a nest/ground aim and for a push past the brim).
     */
    record Plan(Target target,UUID hat,Vec3 start,Vec3 aim,double room,double nominal,double push,double yaw,Vec3 velocity){}
    /** Persist the one already-randomized launch decision; loading never rolls a new impulse. */
    static CompoundTag save(Plan plan){
        var tag=new CompoundTag();
        tag.putString("Target",plan.target().name());
        if(plan.hat()!=null)tag.putUUID("Hat",plan.hat());
        putVector(tag,"Start",plan.start());putVector(tag,"Aim",plan.aim());putVector(tag,"Velocity",plan.velocity());
        tag.putDouble("Room",plan.room());tag.putDouble("Nominal",plan.nominal());tag.putDouble("Push",plan.push());tag.putDouble("Yaw",plan.yaw());
        return tag;
    }
    /** Invalid or incomplete saved data has no launch plan; callers keep the ordinary landing path. */
    static Plan load(CompoundTag tag){
        if(tag==null||!tag.contains("Target",Tag.TAG_STRING)||!tag.contains("Room",Tag.TAG_DOUBLE)
                ||!tag.contains("Nominal",Tag.TAG_DOUBLE)||!tag.contains("Push",Tag.TAG_DOUBLE)||!tag.contains("Yaw",Tag.TAG_DOUBLE))return null;
        Target target;
        try { target=Target.valueOf(tag.getString("Target")); }
        catch(IllegalArgumentException ignored){return null;}
        var start=vector(tag,"Start");
        var aim=vector(tag,"Aim");
        var velocity=vector(tag,"Velocity");
        UUID hat=tag.hasUUID("Hat")?tag.getUUID("Hat"):null;
        double room=tag.getDouble("Room"),nominal=tag.getDouble("Nominal"),push=tag.getDouble("Push"),yaw=tag.getDouble("Yaw");
        if(start==null||aim==null||velocity==null||(!Double.isFinite(room)&&!Double.isNaN(room))
                ||!Double.isFinite(nominal)||!Double.isFinite(push)||!Double.isFinite(yaw))return null;
        return new Plan(target,hat,start,aim,room,nominal,push,yaw,velocity);
    }
    private static void putVector(CompoundTag tag,String key,Vec3 value){
        var vector=new CompoundTag();vector.putDouble("X",value.x);vector.putDouble("Y",value.y);vector.putDouble("Z",value.z);tag.put(key,vector);
    }
    private static Vec3 vector(CompoundTag tag,String key){
        if(!tag.contains(key,Tag.TAG_COMPOUND))return null;
        var vector=tag.getCompound(key);
        if(!vector.contains("X",Tag.TAG_DOUBLE)||!vector.contains("Y",Tag.TAG_DOUBLE)||!vector.contains("Z",Tag.TAG_DOUBLE))return null;
        double x=vector.getDouble("X"),y=vector.getDouble("Y"),z=vector.getDouble("Z");
        return Double.isFinite(x)&&Double.isFinite(y)&&Double.isFinite(z)?new Vec3(x,y,z):null;
    }
    static double push(RandomSource random){return Mth.clamp(Math.exp(PUSH_LOG_MEAN+random.nextGaussian()*PUSH_LOG_SIGMA),PUSH_MIN,PUSH_MAX);}
    static double yaw(RandomSource random){return Mth.clamp(random.nextGaussian()*YAW_SIGMA,-YAW_MAX,YAW_MAX);}
    /** Horizontal launch speed with which a kit comes to lie {@code distance} away, on a floor {@code rise} above the start. */
    private static double speedFor(double distance,double vy,double rise){
        return distance/Ballistic.glide(Math.ceil(Ballistic.airTicks(vy,rise)));
    }
    /** Ground room covers the strongest push and longest fall without drawing or changing the actual impulse. */
    static double groundReach(double drop){
        double speed=speedFor(GROUND_REACH,LIFT*(1-LIFT_SPREAD),-drop)*PUSH_MAX;
        return speed*Ballistic.glide(Math.ceil(Ballistic.airTicks(LIFT*(1+LIFT_SPREAD),-drop)));
    }
    /** The first impulse of a push out of the opening toward {@code direction} (unit, horizontal) for a planned reach on a floor {@code rise} above it. */
    private static Vec3 impulse(RandomSource random,Vec3 direction,double distance,double rise,double push,double yawDeg){
        double vy=LIFT*(1-LIFT_SPREAD+random.nextDouble()*2*LIFT_SPREAD);
        var heading=direction.yRot((float)Math.toRadians(yawDeg));
        double vh=speedFor(distance,vy,rise)*push;
        return new Vec3(heading.x*vh,vy,heading.z*vh);
    }
    /** A live kit pushed out with no hat: into the large nest the mother lies in, otherwise down onto the ground before her. */
    static Plan live(RandomSource random,YukkuriEntity mother,YukkuriEntity kit,Vec3 start){
        double push=push(random),yaw=yaw(random);
        var centre=FamilyNest.largeCentre(mother);
        var facing=Vec3.directionFromRotation(0,mother.yBodyRot);
        // The predator aerie's circle is tighter than the ordinary large nest's (NestResting.PREDATOR_AERIE vs LARGE):
        // read the real bed instead of assuming every large nest has the same radius.
        var careNest=FamilyNest.care(mother);
        double half=careNest!=null?careNest.bed().half():NestResting.LARGE.half();
        double radius=kit.getBbWidth()*.5;
        if(centre!=null&&Math.abs(start.x-centre.x)<half&&Math.abs(start.z-centre.z)<half){
            double share=Mth.lerp(mother.life().personality().boldness()/100d,NEST_REACH_LOW,NEST_REACH_HIGH);
            Vec3 best=facing;
            double room=0,margin=Double.NEGATIVE_INFINITY;
            for(int i:new int[]{0,1,-1,2,-2}){
                var direction=facing.yRot((float)(i*Math.PI/4));
                double reach=roomAlong(start,centre,half-radius,direction);
                var aim=start.add(direction.scale(reach*share));
                double inside=half-radius-Math.max(Math.abs(aim.x-centre.x),Math.abs(aim.z-centre.z));
                if(inside>margin){margin=inside;room=reach;best=direction;}
            }
            double distance=room*share;
            double vy=LIFT*(1-LIFT_SPREAD+random.nextDouble()*2*LIFT_SPREAD);
            var aim=new Vec3(start.x+best.x*distance,centre.y,start.z+best.z*distance);
            double nominal=speedFor(distance,vy,aim.y-start.y);
            var heading=best.yRot((float)Math.toRadians(yaw));
            return new Plan(Target.NEST,null,start,aim,room,nominal,push,yaw,
                    new Vec3(heading.x*nominal*push,vy,heading.z*nominal*push));
        }
        var direction=new Vec3(facing.x,0,facing.z).normalize();
        var velocity=impulse(random,direction,GROUND_REACH,mother.getY()-start.y,push,yaw);
        return new Plan(Target.GROUND,null,start,start.add(direction.scale(GROUND_REACH)),Double.NaN,Math.hypot(velocity.x,velocity.z)/push,push,yaw,velocity);
    }
    /** A stem fruit coming away: a small toss in a random direction while it drops; where it lands is left to physics. */
    static Plan stem(RandomSource random,Vec3 start,Target target){
        double angle=random.nextDouble()*Math.PI*2;
        double speed=Mth.clamp(STEM_MEDIAN*Math.exp(random.nextGaussian()*STEM_SIGMA),0,STEM_MAX);
        var velocity=new Vec3(Math.cos(angle)*speed,STEM_DROP,Math.sin(angle)*speed);
        return new Plan(target,null,start,start,Double.NaN,speed,1,0,velocity);
    }
    /** The deterministic arc selected before pushing; only its horizontal impulse is randomized at release. */
    public record Nominal(Vec3 aim,Vec3 velocity,int ticks) {}
    static Nominal forward(Vec3 start,Vec3 aim,float yaw,int ticks){
        var d=aim.subtract(start);var h=Vec3.directionFromRotation(0,yaw);
        var v=Ballistic.forward(new Vec(d.x,d.y,d.z),new Vec(h.x,0,h.z),ticks);
        return v==null?null:new Nominal(aim,new Vec3(v.x(),v.y(),v.z()),ticks);
    }
    static double ahead(Vec3 start,Vec3 aim,float yaw){return aim.subtract(start).dot(Vec3.directionFromRotation(0,yaw));}
    /** An unprotected catch keeps its forward receiver aim and one draw, but no collision/room guarantee. */
    static Nominal risky(Vec3 start,Vec3 aim,float yaw){
        if(ahead(start,aim,yaw)<=0)return null;
        var d=aim.subtract(start);var h=Vec3.directionFromRotation(0,yaw);int ticks=LiveBirthGeometry.CATCH_ARC_TICKS;
        while(ticks<LiveBirthGeometry.CATCH_ARC_LONGEST&&Ballistic.speedFor(d.horizontalDistance(),ticks)>HatGeometry.MAX_SPEED/16)ticks++;
        var v=Ballistic.forward(new Vec(d.x,Math.clamp(d.y,-HAT_RISE,HAT_RISE),d.z),new Vec(h.x,0,h.z),ticks);
        double factor=Math.min(1,HatGeometry.MAX_SPEED/16/v.hlen());
        return new Nominal(aim,new Vec3(v.x()*factor,v.y(),v.z()*factor),ticks);
    }
    /** Real room at the predicted first contact, with the mother's proposed stand replacing her old spot. */
    static boolean room(YukkuriEntity mother,FamilyData.Child child,PlacedHatEntity hat,Vec3 stand,float yaw,Vec3 at){
        var size=LiveBirthGeometry.childDimensions(child,mother.getScale());var local=hat.frame().toLocal(at);
        var body=BodyFootprint.of(SubspeciesLife.assetId(child.variant,child.subspeciesFlags),size.width()/hat.unit(),size.height()/hat.unit(),Math.toRadians(yaw-hat.getYRot()));
        return hat.room(body,local,mother,stand,yaw);
    }
    /** Qualifies the same discrete forward arc and worn envelope that Launch will execute, without a random draw. */
    static Nominal qualify(YukkuriEntity mother,FamilyData.Child child,PlacedHatEntity hat,Vec3 stand,Vec3 start,float yaw,Vec3 aim){
        if(Math.abs(aim.y-start.y)>HAT_RISE||start.subtract(aim).horizontalDistance()>MAX_AIM||!room(mother,child,hat,stand,yaw,aim))return null;
        for(int ticks=LiveBirthGeometry.CATCH_ARC_TICKS;ticks<=LiveBirthGeometry.CATCH_ARC_LONGEST;ticks++){
            var plan=forward(start,aim,yaw,ticks);if(plan==null)return null;
            if(plan.velocity().horizontalDistance()>HatGeometry.MAX_SPEED/16)continue;
            if(catches(mother,child,hat,stand,start,yaw,plan))return plan;
        }
        return null;
    }
    static boolean catches(YukkuriEntity mother,FamilyData.Child child,PlacedHatEntity hat,Vec3 stand,Vec3 start,float yaw,Nominal plan){
        if(Math.abs(plan.aim().y-start.y)>HAT_RISE||plan.velocity().horizontalDistance()>HatGeometry.MAX_SPEED/16)return false;
        var v=plan.velocity();var path=Ballistic.samples(new Vec(v.x,v.y,v.z),plan.ticks()+1);Vec3 previous=start;
        for(int i=1;i<path.size();i++){
            var p=path.get(i);var next=start.add(p.x(),p.y(),p.z());
            var hit=ContactResolver.crossing(hat,previous,next,0,feet->ContactResolver.surface(hat,feet,LiveBirthGeometry.childEnvelope(child,mother.getScale(),feet,yaw)));
            var contact=hit==null?next:hat.frame().toWorld(new Vec3(hit.point().x(),hit.point().y(),hit.point().z()));
            for(var box:LiveBirthGeometry.childEnvelope(child,mother.getScale(),previous,yaw))
                if(mother.level().getBlockCollisions(mother,box.expandTowards(contact.subtract(previous))).iterator().hasNext())return false;
            if(hit!=null){
                var q=hit.point();
                return !hit.wall()&&hat.profile().inOpening(q.x(),q.z())&&hat.support(new Vec3(q.x(),q.y(),q.z()),0).isPresent()
                        &&room(mother,child,hat,stand,yaw,contact);
            }
            previous=next;
        }
        return false;
    }
    static Plan intoHat(YukkuriEntity kit,PlacedHatEntity hat,Nominal plan,double push,double yawDeg){
        var v=plan.velocity();var drawn=v.multiply(push,1,push).yRot((float)Math.toRadians(yawDeg));
        return new Plan(Target.HAT,hat.getUUID(),kit.position(),plan.aim(),Double.NaN,v.horizontalDistance(),push,yawDeg,drawn);
    }
    /** Distance from {@code from} to the edge of square bounds along a horizontal unit direction. */
    static double roomAlong(Vec3 from,Vec3 centre,double half,Vec3 direction){
        double best=Double.MAX_VALUE;
        if(Math.abs(direction.x)>1e-6)best=Math.min(best,((direction.x>0?centre.x+half:centre.x-half)-from.x)/direction.x);
        if(Math.abs(direction.z)>1e-6)best=Math.min(best,((direction.z>0?centre.z+half:centre.z-half)-from.z)/direction.z);
        return Math.max(0,best);
    }
}
