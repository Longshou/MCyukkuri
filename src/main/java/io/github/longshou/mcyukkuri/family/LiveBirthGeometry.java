package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.pose.Belly;
import io.github.longshou.mcyukkuri.pose.BirthClock;
import io.github.longshou.mcyukkuri.pose.BirthCourse;
import io.github.longshou.mcyukkuri.pose.BirthOpening;
import io.github.longshou.mcyukkuri.pose.BirthWay;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.Direction;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import net.minecraft.util.Mth;

/** Shared pregnancy deformation and front delivery route; adapted from the approved viviparous prototype. */
public final class LiveBirthGeometry {
    /** A place on her body at rest where it is in the released pose of the visible mother: the same exported root tracks and pivot. */
    private static Vec3 releasePose(YukkuriEntity mother,Vec3 local,String clip){return posed(mother,local,clip,BirthWay.BORN);}
    private static Vec3 posed(YukkuriEntity mother,Vec3 local,String clip,float frame){
        float units=mother.growthScale()/16;
        return new Vec3(BirthWay.root(mother.assetId(),clip,frame).transformPosition(local.toVector3f().div(units)).mul(units));
    }
    /** A place on her body at rest where it is in the clip she plays now, as far as it is one a birth is played in. */
    static Vec3 carried(YukkuriEntity mother,Vec3 local){
        return posed(mother,local,mother.getAnimationId(),mother.level().getGameTime()-mother.getAnimationStartTick());
    }
    /** Forces the pose and body tables to load (resource warm-up). */
    public static void warm(){BodyShape.of("reimu");BirthWay.root("reimu","labor",0);}
    /** Loaded server ticks: a lead-in of visible labour signs, then for each child a strain, two pushes and a rest.
     *  The sequence follows the reference panels; these durations are this project's presentation choices (original):
     *  the later children strain for less (STRAIN_LATER), as a practised, more tired mother does. */
    public static final int PREPARATION=BirthClock.PREPARATION, STRAIN=BirthClock.STRAIN, STRAIN_LATER=20, EMERGENCE=BirthClock.EMERGENCE, REST=BirthClock.REST,
            INTERVAL=BirthClock.CYCLE, RECOVERY=BirthClock.RECOVERY;
    /** The shortest and the longest flight into a hat (ticks): low over its brim, never up before her face. */
    public static final int CATCH_ARC_TICKS=3, CATCH_ARC_LONGEST=6;
    public static int strain(int index){return index<=0?STRAIN:STRAIN_LATER;}
    public static int interval(int index){return strain(index)+EMERGENCE+REST;}
    public static int cycleStart(int index){int start=PREPARATION;for(int i=0;i<Math.max(0,index);i++)start+=interval(i);return start;}
    public static int emergenceStart(int index){return cycleStart(index)+strain(index);}
    public static int birthTick(int index){return emergenceStart(index)+EMERGENCE;}
    /** Which child's cycle these delivery ticks are in; -1 during the lead-in. */
    public static int cycleIndex(float ticks){
        float rest=ticks-PREPARATION;if(rest<0)return -1;
        int index=0;while(rest>=interval(index)){rest-=interval(index);index++;}
        return index;
    }
    public static float cycleTick(float ticks){
        float rest=Math.max(0,ticks-PREPARATION);
        int index=0;while(rest>=interval(index)){rest-=interval(index);index++;}
        return rest;
    }
    /** The twelve-second body clips share this clock: frames 0..139 are one child's cycle (a later child's shorter strain
     *  is stretched onto the same frames), frames 140..239 the lead-in of labour signs before the first push. */
    public static float frame(float ticks){
        if(ticks<PREPARATION)return INTERVAL+Math.max(0,ticks);
        float phase=cycleTick(ticks);
        return cycleIndex(ticks)<=0?phase:phase<STRAIN_LATER?phase*STRAIN/STRAIN_LATER:phase-STRAIN_LATER+STRAIN;
    }
    public static int animationTick(float ticks){return (int)frame(ticks);}
    /** The seven-second helper clips (midwife, hat hold) have no lead-in segment: they wait in the rest frames. */
    public static int partnerTick(float ticks){
        if(ticks<PREPARATION)return STRAIN+EMERGENCE+(int)(Math.max(0,ticks)*REST/PREPARATION);
        return animationTick(ticks);
    }
    /** The authored 2.4-second hat hold reaches its catching pose at frame 36, exactly at release. */
    public static float hatAnimationTick(float ticks){
        float phase=partnerTick(ticks),release=STRAIN+EMERGENCE;
        return phase<=release?phase*36/release:36+(phase-release)*12/REST;
    }
    /** The same two contractions deform the belly, outlet and accessories on both sides. */
    public static float contraction(float ticks){return ticks<0?0:BirthClock.contraction(frame(ticks));}
    public static float smooth(float value){float q=Math.clamp(value,0,1);return q*q*(3-2*q);}
    /** Fast at first so a pregnancy shows early (a quarter of the term is already half a belly), then settles to the full term belly.
     *  All children together take only {@link #TAKEN} of it: any less belly before the last one is out, and her crying mouth comes down on the opening, which is where the navel is. */
    public static float belly(float progress,int born,int count){return smooth((float)Math.sqrt(Math.clamp(progress,0f,1f)))*(1-TAKEN*born/Math.max(1,count));}
    private static final float TAKEN=BirthClock.TAKEN;
    /** The belly as drawn: the synchronized one steps down when a child is born, the drawn one goes down with it on its way out. */
    public static float drawnBelly(YukkuriView mother,float partial){
        float ticks=mother.liveDeliveryTicks(partial);int born=Integer.bitCount(mother.liveBornMask()),count=mother.liveChildCount();
        if(ticks<0||born>=count)return mother.livePregnancyProgress();
        return emptied(mother,Math.clamp(cycleIndex(ticks)==born?frame(ticks):0,0,BirthWay.BORN));
    }
    /** Her belly with the next child as far out as at this frame. */
    private static float emptied(YukkuriView mother,float frame){
        float belly=mother.livePregnancyProgress();int born=Integer.bitCount(mother.liveBornMask()),count=mother.liveChildCount();
        return born>=count?belly:belly*BirthClock.belly(born,count,frame)/BirthClock.belly(born,count,0);
    }
    /** How far the mark that parts is still out of the skin so much into the rest after the last birth: it closes with the first long breath, while her mouth is well above it. */
    public static float closing(float belly){return smooth((belly/(1-TAKEN)-.87f)/.11f);}
    /** The belly so many ticks into the postpartum rest, on from the last birth. */
    public static float restingBelly(float ticks){return BirthClock.resting(ticks);}
    private static EntityDimensions selectedDimensions(YukkuriVariant variant,int flags){
        return selectedDimensions(variant,SubspeciesLife.assetId(variant,flags));
    }
    private static EntityDimensions selectedDimensions(YukkuriVariant variant,String id){
        var original=ModEntities.forVariant(variant).getDimensions();
        var shape=BodyShape.of(id);
        return original.scale((float)shape.halfWidth()/8/original.width(),(float)shape.height()/16/original.height());
    }
    /** Her width through a nest doorway: all of the swelling presses through where the rest of her body fits. */
    public static double passWidth(YukkuriEntity entity){
        float grown=entity.growthScale()*entity.getScale(),own=selectedDimensions(entity.getVariant(),entity.assetId()).width()*grown;
        float swollen=own+2*reach(entity.assetId(),entity.livePregnancyProgress())*grown;
        return entity.getBbWidth()-(Belly.pressed(own,swollen,Belly.OPENING_WIDTH)-own);
    }
    /** Her box at this belly before the entity's own scale, which every caller applies. */
    public static EntityDimensions bodyDimensions(YukkuriEntity entity,float growth,float belly){
        String id=SubspeciesLife.assetId(entity.getVariant(),entity.subspeciesFlags());var size=selectedDimensions(entity.getVariant(),id);
        float grown=growth*entity.getScale(),width=size.width()*grown,height=size.height()*grown;
        return size.scale(Belly.pressed(width,width+2*reach(id,belly)*grown,Belly.OPENING_WIDTH)/(size.width()*entity.getScale()),
                Belly.pressed(height,Belly.of(id).height(belly)/16*grown,Belly.OPENING_HEIGHT)/(size.height()*entity.getScale()));
    }
    /** How far this belly reaches past half her ordinary width at its farthest, in front (blocks, before growth). */
    private static float reach(String id,float belly){return Belly.of(id).reach(belly)/16;}
    /** The adult body of {@code variant}'s ordinary form (growth 1, no belly), for terrain probes before an entity exists. */
    public static EntityDimensions adultDimensions(YukkuriVariant variant) {
        return selectedDimensions(variant, 0);
    }
    /** Her footprint radius (blocks) at this belly: the shared foot rule over her swollen width, her farthest reach ({@link Belly}). */
    public static double footprint(YukkuriEntity mother,float belly){
        String id=SubspeciesLife.assetId(mother.getVariant(),mother.subspeciesFlags());
        return Occupancy.foot((selectedDimensions(mother.getVariant(),id).width()+2*reach(id,belly))
                *mother.growthScale()*mother.getScale());
    }
    public static EntityDimensions childDimensions(FamilyData.Child child,float globalScale){
        return unbornDimensions(FamilyData.BirthKind.LIVE,child).scale(globalScale);
    }
    public static List<AABB> childEnvelope(FamilyData.Child child,float scale,Vec3 feet,float yaw){
        return envelope(child.variant,child.subspeciesFlags,GrowthSize.physicalBirth(FamilyData.BirthKind.LIVE,child),scale,feet,yaw);
    }
    private static List<AABB> envelope(YukkuriVariant variant,int flags,float growth,float scale,Vec3 feet,float yaw){
        return HatGeometry.envelope(variant,feet,yaw,selectedDimensions(variant,flags).scale(growth*scale).makeBoundingBox(feet),growth*scale/16,
                HatScale.of(growth,flags)*scale/16,
                variant==YukkuriVariant.MARISA?HatGeometry.wornForm(SubspeciesLife.assetId(variant,flags),Kind.values()[flags&15]):null);
    }
    /** The size of one unborn body at its own birth scale and form, before the mother's render scale. */
    public static EntityDimensions unbornDimensions(FamilyData.BirthKind kind,FamilyData.Child child){
        return selectedDimensions(child.variant,child.subspeciesFlags).scale(GrowthSize.physicalBirth(kind,child));
    }
    /** How far ahead of her origin the birth opening is (blocks, at growth 1). */
    private static double openingFront(YukkuriView mother){
        // Client family state has no brood ledger; museum actors intentionally have no real brood either.
        return -Belly.of(mother.assetId()).opening(mother.livePregnancyProgress(),0).z/16;
    }
    /** How far ahead of her origin the newborn comes out (blocks, before scale): on the ground the full newborn must clear the
     *  maternal collision volume before becoming an entity; the client draws the emergence up to it from the synchronized view. */
    public static double visibleExitFront(YukkuriView mother,int index){
        if(BirthWay.plays(mother.getAnimationId(),"boat_labor"))
            return openingFront(mother)*mother.growthScale()+selectedDimensions(mother.liveChildVariant(index),mother.liveChildAssetId(index)).width()*mother.birthChildScale(index)/2;
        return Math.max(openingFront(mother)*mother.growthScale()+.15,mother.getBbWidth()/mother.getScale()*.5+.15);
    }
    /** How high the newborn's feet are then (blocks, before scale): the opening's upper edge is over all of it and what it wears, so it came out downwards. */
    public static double visibleExitHeight(YukkuriView mother,int index){
        float size=mother.birthChildScale(index);var variant=mother.liveChildVariant(index);int flags=mother.liveChildrenSync().morphAt(index);
        double top=selectedDimensions(variant,flags).height()*size*BirthOpening.CROWN;
        for(var box:envelope(variant,flags,size,1,Vec3.ZERO,0))top=Math.max(top,box.maxY);
        return Math.max(FLOOR,Belly.of(mother.assetId()).edge(emptied(mother,BirthWay.BORN),0)/16*mother.growthScale()-top);
    }
    /** A newborn on its way out stays this far over the floor (blocks). */
    public static final double FLOOR=.015;
    /** Exit in the cabin frame, with the newborn's centre just beyond the swollen opening. */
    public static Vec3 cabinExit(YukkuriEntity mother,int index){
        if(way(mother)==BirthWay.SQUEEZED)return squeezedExit(mother,index,"boat_labor");
        var child=childDimensions(mother.family().brood().children.get(index),1);
        return releasePose(mother,new Vec3(0,visibleExitHeight(mother,index),-openingFront(mother)*mother.growthScale()-child.width()/2),mother.family().birthCabin().clip());
    }
    private static BirthWay way(YukkuriEntity mother){return mother.family().brood().way;}
    /** Where a child is the moment it is out of a soft body: the end of the course that the client draws ({@link BirthCourse}). */
    private static Vec3 squeezedExit(YukkuriEntity mother,int index,String clip){
        var at=course(mother,way(mother).clip(clip),index).release((float)BodyShape.of(mother.liveChildAssetId(index)).front()).mul(mother.growthScale()/16);
        return new Vec3(at.x,Math.max(FLOOR,at.y),at.z);
    }
    /** The way of child {@code index} out of a soft body in this clip of hers. */
    public static BirthCourse course(YukkuriView mother,String clip,int index){
        return BirthCourse.of(BirthWay.SQUEEZED,mother.assetId(),clip,mother.birthChildScale(index)/Math.max(.001f,mother.growthScale()),
                (float)BodyShape.of(mother.liveChildAssetId(index)).height(),index,mother.liveChildCount());
    }
    public static Vec3 position(YukkuriEntity mother,int index){return position(mother,index,mother.yBodyRot);}
    public static Vec3 position(YukkuriEntity mother,int index,float yaw){
        return position(mother,index,mother.position(),yaw);
    }
    public static Vec3 position(YukkuriEntity mother,int index,Vec3 at,float yaw){
        return position(mother,exitOffset(mother,index),at,yaw);
    }
    /** Her outlet for whoever watches or stands about; herself once her last child is out and she carries no brood any more. */
    public static Vec3 outlet(YukkuriEntity mother){return mother.family().brood()==null?mother.position():position(mother,0);}
    /** Child {@code index}'s release point on her body before her turn and render scale: an exit search over many facings reads it once. */
    public static Vec3 exitOffset(YukkuriEntity mother,int index){
        if(way(mother)==BirthWay.SQUEEZED)return squeezedExit(mother,index,"labor");
        return releasePose(mother,new Vec3(0,visibleExitHeight(mother,index),-visibleExitFront(mother,index)),"labor");
    }
    public static Vec3 position(YukkuriEntity mother,Vec3 exitOffset,Vec3 at,float yaw){
        return at.add(exitOffset.yRot((float)Math.toRadians(180-yaw)).scale(mother.getScale()));
    }
    /**
     * Whether child {@code index} can come out of the outlet with the mother turned to {@code yaw}: its real birth-size box
     * free of blocks and every living body, with no wall between her and it, no liquid, and a dry floor below the full footprint.
     */
    public static boolean clear(YukkuriEntity mother,int index,float yaw){
        return clear(mother,index,mother.position(),yaw);
    }
    public static boolean clear(YukkuriEntity mother,int index,Vec3 at,float yaw){
        var brood=mother.family().brood();
        if(!(mother.level() instanceof ServerLevel level)||brood==null||index<0||index>=brood.children.size())return false;
        var position=position(mother,index,at,yaw);
        var dimensions=childDimensions(brood.children.get(index),mother.getScale());
        var box=dimensions.makeBoundingBox(position);
        var origin=at.add(0,Math.max(.05,position.y-at.y),0);
        if(!level.hasChunkAt(BlockPos.containing(position))||!level.getWorldBorder().isWithinBounds(box)
                ||level.getBlockCollisions(mother,box).iterator().hasNext()
                ||level.clip(new ClipContext(origin,position,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mother)).getType()!=HitResult.Type.MISS)return false;
        for(var part:childEnvelope(brood.children.get(index),mother.getScale(),position,yaw))
            if(level.getBlockCollisions(mother,part).iterator().hasNext())return false;
        if(!level.getEntitiesOfClass(YukkuriEntity.class,box.inflate(.015),other->other!=mother&&other.isAlive()).isEmpty())return false;
        if(!level.noCollision(mother,box)||level.containsAnyLiquid(box))return false;
        return dryFloor(mother,position,dimensions.width());
    }
    private static boolean dryFloor(YukkuriEntity mother,Vec3 position,double width){
        var level=mother.level();
        var ground=level.clip(new ClipContext(position.add(0,.01,0),position.add(0,-.55,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mother));
        if(ground.getType()!=HitResult.Type.BLOCK||ground.getDirection()!=Direction.UP)return false;
        double y=ground.getLocation().y;
        for(double dx:new double[]{-width*.4,width*.4})for(double dz:new double[]{-width*.4,width*.4}){
            Vec3 foot=new Vec3(position.x+dx,y+.03,position.z+dz);
            var support=level.clip(new ClipContext(foot,foot.add(0,-.08,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mother));
            if(support.getType()!=HitResult.Type.BLOCK||Math.abs(support.getLocation().y-y)>.03)return false;
        }
        return true;
    }

    /** A ground birth faces supported land across its launch spread, not just under the outlet. */
    static boolean groundRoom(YukkuriEntity mother,int index,float yaw){return groundRoom(mother,index,mother.position(),yaw);}
    static boolean groundRoom(YukkuriEntity mother,int index,Vec3 at,float yaw){
        var start=position(mother,index,at,yaw);
        double reach=BirthLaunch.groundReach(start.y-at.y);
        double width=childDimensions(mother.family().brood().children.get(index),mother.getScale()).width();
        for(double angle:new double[]{-BirthLaunch.YAW_MAX,0,BirthLaunch.YAW_MAX})
            for(double distance:new double[]{reach/2,reach})
                if(!dryFloor(mother,start.add(Vec3.directionFromRotation(0,yaw+(float)angle).scale(distance)),width))return false;
        return true;
    }

    /**
     * The outlet yaw for child {@code index} (read only): of the sixteen headings from her own and the one straight at {@code aim},
     * the clear outlet that brings the child within {@code reach} of the receiver's aim with the least turn, else the clear one
     * with the least turn (the ground). NaN when none is clear.
     */
    public static float exitYaw(YukkuriEntity mother,int index,Vec3 aim,double reach,boolean ground){
        float best=Float.NaN;double score=Double.MAX_VALUE;
        for(int i=0;i<=16;i++){
            float yaw=i<16?Mth.wrapDegrees(mother.yBodyRot+i*22.5f):aim==null?mother.yBodyRot:SurfaceApproach.yaw(mother.position(),aim);
            if(!clear(mother,index,yaw)||ground&&!groundRoom(mother,index,yaw))continue;
            double turn=Math.abs(Mth.wrapDegrees(yaw-mother.yBodyRot)),candidate=(aims(mother,index,yaw,aim,reach)?0:1000)+turn;
            if(candidate<score){score=candidate;best=yaw;}
        }
        return best;
    }

    /** The outlet at this yaw brings the child within {@code reach} of the aim. */
    public static boolean aims(YukkuriEntity mother,int index,float yaw,Vec3 aim,double reach){
        return aim!=null&&position(mother,index,yaw).subtract(aim).horizontalDistance()<=reach;
    }
    private LiveBirthGeometry(){}
}
