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
import org.joml.Vector3f;
import io.github.longshou.mcyukkuri.pose.Belly;
import io.github.longshou.mcyukkuri.pose.BirthOpening;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import java.util.List;
import net.minecraft.world.phys.AABB;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import net.minecraft.core.Direction;
import org.joml.Quaternionf;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import net.minecraft.util.Mth;

/** Shared pregnancy deformation and front delivery route; adapted from the approved viviparous prototype. */
public final class LiveBirthGeometry {
    private static final JsonObject POSES=readPoses();
    private static JsonObject readPoses(){
        try(var stream=LiveBirthGeometry.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/live_birth_pose.json")){
            if(stream==null)throw new IllegalStateException("Missing selected live birth poses");
            return JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("variants");
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    private static Vector3f sample(JsonArray keys,float seconds,Vector3f fallback){
        if(keys==null||keys.isEmpty())return fallback;
        var left=keys.get(0).getAsJsonArray();var right=left;
        for(var entry:keys){right=entry.getAsJsonArray();if(right.get(0).getAsFloat()>=seconds)break;left=right;}
        float a=left.get(0).getAsFloat(),b=right.get(0).getAsFloat(),q=b>a?Math.clamp((seconds-a)/(b-a),0,1):0;
        return new Vector3f(left.get(1).getAsFloat(),left.get(2).getAsFloat(),left.get(3).getAsFloat())
                .lerp(new Vector3f(right.get(1).getAsFloat(),right.get(2).getAsFloat(),right.get(3).getAsFloat()),q);
    }
    /** Same exported root tracks and pivot as the visible mother at the release frame. */
    private static Vec3 releasePose(YukkuriEntity mother,Vec3 local,String clipId){
        String id=mother.subspecies().assetId();
        if(!POSES.has(id))return local;
        var data=POSES.getAsJsonObject(id);var pivot=data.getAsJsonArray("pivot");
        var clips=data.getAsJsonObject("clips");
        var clip=clips.getAsJsonObject(clipId);
        float seconds=(STRAIN+EMERGENCE)/20f;
        var position=sample(clip.getAsJsonArray("position"),seconds,new Vector3f());
        var rotation=sample(clip.getAsJsonArray("rotation"),seconds,new Vector3f()).mul((float)Math.PI/180);
        var scale=sample(clip.getAsJsonArray("scale"),seconds,new Vector3f(1));
        var origin=new Vector3f(pivot.get(0).getAsFloat(),pivot.get(1).getAsFloat(),pivot.get(2).getAsFloat());
        float units=mother.growthScale()/16;
        var point=new Vector3f((float)local.x/units,(float)local.y/units,(float)local.z/units).sub(origin).mul(scale);
        new Quaternionf().rotationZYX(rotation.z,rotation.y,rotation.x).transform(point);
        point.add(origin).add(position).mul(units);return new Vec3(point);
    }
    /** Forces the pose and body tables to load (resource warm-up). */
    public static void warm(){BodyShape.of("reimu");POSES.size();}
    /** Loaded server ticks: a lead-in of visible labour signs, then for each child a strain, two pushes and a rest.
     *  The sequence follows the reference panels; these durations are this project's presentation choices (original):
     *  the later children strain for less (STRAIN_LATER), as a practised, more tired mother does. */
    public static final int PREPARATION=100, STRAIN=28, STRAIN_LATER=20, EMERGENCE=64, REST=48,
            INTERVAL=STRAIN+EMERGENCE+REST, RECOVERY=160;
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
    public static int animationTick(float ticks){
        if(ticks<PREPARATION)return INTERVAL+(int)Math.max(0,ticks);
        int index=cycleIndex(ticks);float phase=cycleTick(ticks);
        if(index<=0)return (int)phase;
        return (int)(phase<STRAIN_LATER?phase*STRAIN/STRAIN_LATER:phase-STRAIN_LATER+STRAIN);
    }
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
    /** Advance, hold the already visible head during a breath, then finish the second push. */
    public static float emergenceProgress(float ticks,int index){
        float elapsed=ticks-emergenceStart(index);
        if(elapsed<=24)return .42f*smooth(elapsed/24);
        if(elapsed<=36)return .42f;
        return .42f+.58f*smooth((elapsed-36)/28);
    }
    /** The same two contractions deform the belly, outlet and accessories on both sides. */
    public static float contraction(float ticks){
        if(ticks<0)return 0;
        if(ticks<PREPARATION){
            // Three growing pains in the lead-in.
            float span=PREPARATION/3f;int pain=Math.min(2,(int)(ticks/span));
            float phase=(ticks-pain*span)/span;
            return (pain==0?.12f:pain==1?.22f:.32f)*(float)Math.pow(Math.sin(phase*Math.PI),2);
        }
        float phase=cycleTick(ticks);int strain=strain(cycleIndex(ticks));
        if(phase<strain)return .7f*smooth(phase/strain);
        float emergence=phase-strain;
        if(emergence<24)return .7f+.3f*(float)Math.sin(emergence/24*Math.PI);
        if(emergence<36)return .7f-.5f*smooth((emergence-24)/12);
        if(emergence<56)return .2f+.8f*smooth((emergence-36)/20);
        if(emergence<EMERGENCE)return 1-smooth((emergence-56)/8);
        return .08f*(float)Math.pow(Math.sin((emergence-EMERGENCE)/REST*Math.PI*2),2);
    }
    public static float smooth(float value){float q=Math.clamp(value,0,1);return q*q*(3-2*q);}
    /** Fast at first so a pregnancy shows early (a quarter of the term is already half a belly), then settles to the full term belly.
     *  All children together take only {@link #TAKEN} of it: any less belly before the last one is out, and her crying mouth comes down on the opening, which is where the navel is. */
    public static float belly(float progress,int born,int count){return smooth((float)Math.sqrt(Math.clamp(progress,0f,1f)))*(1-TAKEN*born/Math.max(1,count));}
    private static final float TAKEN=.22f;
    /** What is left of the belly in the postpartum rest at first. */
    private static final float LEFT=.22f;
    /** The belly as drawn: the synchronized one steps down when a child is born, the drawn one goes down with it on its way out. */
    public static float drawnBelly(YukkuriView mother){
        if(mother.liveDeliveryTicks()<0)return mother.livePregnancyProgress();
        return emptied(mother,smooth((emergenceProgress(mother.liveDeliveryTicks(),Integer.bitCount(mother.liveBornMask()))-.42f)/.58f));
    }
    /** Her belly with this much of the next child out of it. */
    private static float emptied(YukkuriView mother,float out){
        float belly=mother.livePregnancyProgress();int born=Integer.bitCount(mother.liveBornMask()),count=mother.liveChildCount();
        return born>=count?belly:belly*(1-TAKEN*(born+out)/count)/(1-TAKEN*born/count);
    }
    /** How far the opening is still out of the skin so much into the rest after the last birth: it closes with the first long breath, while her mouth is well above it. */
    public static float closing(float belly){return smooth((belly/(1-TAKEN)-.87f)/.11f);}
    /** The belly so many ticks into the postpartum rest, on from the last birth: it sinks as she breathes out twice in the {@code postpartum} clip. */
    public static float restingBelly(float ticks){
        return LEFT*Math.max(0,1-ticks/RECOVERY)+(1-TAKEN-LEFT)*(1-.55f*smooth((ticks-6)/20)-.45f*smooth((ticks-30)/20));
    }
    private static EntityDimensions selectedDimensions(YukkuriVariant variant,int flags){
        return selectedDimensions(variant,SubspeciesLife.assetId(variant,flags));
    }
    private static EntityDimensions selectedDimensions(YukkuriVariant variant,String id){
        var original=ModEntities.forVariant(variant).getDimensions();
        var shape=BodyShape.of(id);
        return original.scale((float)shape.halfWidth()/8/original.width(),(float)shape.height()/16/original.height());
    }
    /** Her width through a nest doorway: the swollen belly is soft and presses through where the rest of her body fits. */
    public static double passWidth(YukkuriEntity entity){
        return entity.getBbWidth()-2*reach(entity.assetId(),entity.livePregnancyProgress())*entity.growthScale()*entity.getScale();
    }
    public static EntityDimensions bodyDimensions(YukkuriEntity entity,float growth,float belly){
        String id=SubspeciesLife.assetId(entity.getVariant(),entity.subspeciesFlags());var size=selectedDimensions(entity.getVariant(),id);
        return size.scale(growth*(1+2*reach(id,belly)/size.width()),growth*Belly.of(id).height(belly)/16/size.height());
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
        if(mother.getAnimationId().equals("boat_labor"))
            return openingFront(mother)*mother.growthScale()+selectedDimensions(mother.liveChildVariant(index),mother.liveChildAssetId(index)).width()*mother.birthChildScale(index)/2;
        return Math.max(openingFront(mother)*mother.growthScale()+.15,mother.getBbWidth()/mother.getScale()*.5+.15);
    }
    /** How high the newborn's feet are then (blocks, before scale): the opening's upper edge is over all of it and what it wears, so it came out downwards. */
    public static double visibleExitHeight(YukkuriView mother,int index){
        float size=mother.birthChildScale(index);var variant=mother.liveChildVariant(index);int flags=mother.liveChildrenSync().morphAt(index);
        double top=selectedDimensions(variant,flags).height()*size*BirthOpening.CROWN;
        for(var box:envelope(variant,flags,size,1,Vec3.ZERO,0))top=Math.max(top,box.maxY);
        return Math.max(FLOOR,Belly.of(mother.assetId()).edge(emptied(mother,1),0)/16*mother.growthScale()-top);
    }
    /** A newborn on its way out stays this far over the floor (blocks). */
    public static final double FLOOR=.015;
    /** Exit in the cabin frame, with the newborn's centre just beyond the swollen opening. */
    public static Vec3 cabinExit(YukkuriEntity mother,int index){
        var child=childDimensions(mother.family().brood().children.get(index),1);
        return releasePose(mother,new Vec3(0,visibleExitHeight(mother,index),-openingFront(mother)*mother.growthScale()-child.width()/2),mother.family().birthCabin().clip());
    }
    public static Vec3 localExit(YukkuriEntity mother,int index){return new Vec3(0,visibleExitHeight(mother,index),-visibleExitFront(mother,index));}
    public static Vec3 position(YukkuriEntity mother,int index){return position(mother,index,mother.yBodyRot);}
    public static Vec3 position(YukkuriEntity mother,int index,float yaw){
        return position(mother,index,mother.position(),yaw);
    }
    public static Vec3 position(YukkuriEntity mother,int index,Vec3 at,float yaw){
        return position(mother,exitOffset(mother,index),at,yaw);
    }
    /** Child {@code index}'s release point on her body before her turn and render scale: an exit search over many facings reads it once. */
    public static Vec3 exitOffset(YukkuriEntity mother,int index){return releasePose(mother,localExit(mother,index),"labor");}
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
