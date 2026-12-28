package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.world.SearchBudget.Purpose;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;

/** A visible, interruptible harvest of one reachable plant block into one carried bedding portion. */
public final class PlantBedding {
    /** A plant this body has found and could walk to: what a look remembers and {@link #begin} commits. */
    public record Site(BlockPos block, BlockState state, Vec3 stand, Vec3 touch) {}
    private final YukkuriEntity entity;
    private final GoTo.Travel travel = new GoTo.Travel();
    private Site target;
    private int contactTicks;
    private int candidates, supportedSites, reachableSites;
    /** Portions wanted from a food plant; 0 while it gathers bedding. */
    private int wanted;
    private WildFood.Kind picked;
    /** The kind of the food plant last picked. */
    public WildFood.Kind picked(){return picked;}
    public PlantBedding(YukkuriEntity entity){this.entity=entity;}
    private boolean refused;
    /** The last {@link #find} gave up only because the shared per-tick search budget was spent; asking again later is fine. */
    public boolean refused(){return refused;}
    /** Where this body looked and found nothing it could reach, and until when that look stands. */
    private BlockPos barrenAt;
    private long barrenUntil;
    public void noteBarren(int ticks){barrenAt=entity.blockPosition();barrenUntil=entity.level().getGameTime()+ticks;}
    /** It remembers looking in vain within {@code radius} of where it stands now, and it is not yet time to look again. */
    public boolean barren(int radius){
        return barrenAt!=null&&entity.level().getGameTime()<barrenUntil&&barrenAt.closerThan(entity.blockPosition(),radius);
    }
    public boolean active(){return target!=null;}
    /** The plant block currently being approached or harvested, for logs; null without a target. */
    public BlockPos source(){return target==null?null:target.block();}
    public boolean harvesting(){return contactTicks>0;}
    public CompoundTag debug(){
        var tag=new CompoundTag();tag.putInt("Candidates",candidates);tag.putInt("Supported",supportedSites);tag.putInt("Reachable",reachableSites);
        tag.putInt("Contact",contactTicks);
        if(target!=null){
            tag.putString("Source",target.block().toShortString());tag.putString("Stand",target.stand().toString());
            tag.putBoolean("Arrived",SurfaceApproach.arrived(entity,target.stand()));
            tag.putBoolean("ClearLastStep",SurfaceApproach.clearLastStep(entity,target.stand()));
            tag.putString("Wanted",new Vec3(entity.getMoveControl().getWantedX(),entity.getMoveControl().getWantedY(),entity.getMoveControl().getWantedZ()).toString());
            tag.putDouble("SpeedModifier",entity.getMoveControl().getSpeedModifier());
        }return tag;
    }
    public void stop(){
        if(entity.level() instanceof ServerLevel level)SearchBudget.cancel(level,entity,Purpose.BEDDING,0);
        clearTarget();
    }
    private void clearTarget(){
        travel.stop();
        target=null;contactTicks=0;
    }
    public static ItemStack material(BlockState state){
        if(state.is(BlockTags.LEAVES))return new ItemStack(state.getBlock());
        if(state.is(Blocks.AZALEA)||state.is(Blocks.FLOWERING_AZALEA))return new ItemStack(Items.AZALEA_LEAVES);
        if(Grazing.edible(state))return Grazing.yield(state);
        return ItemStack.EMPTY;
    }
    /** The errand inside a running task: look for a plant and set about it at once. */
    public boolean find(BlockPos center,int radius,Predicate<BlockPos> allowed){
        clearTarget();
        var site=look(center,radius,allowed);
        return site!=null&&begin(site);
    }
    /** As {@link #find}, for food: {@code order} weighs and prunes the finds, and {@code portions} is what the mouth takes of one. */
    public boolean findFood(BlockPos center,int radius,Predicate<BlockPos> allowed,UnaryOperator<List<BlockPos>> order,int portions){
        clearTarget();
        var site=look(center,radius,allowed,order,portions);
        return site!=null&&begin(site);
    }
    /** Starts toward a plant a look found, if it is still as it was seen. */
    public boolean begin(Site site){
        if(!EventHooks.canEntityGrief(entity.level(),entity)||!entity.level().hasChunkAt(site.block())
                ||!entity.level().getBlockState(site.block()).equals(site.state())||!SurfaceApproach.supported(entity,site.stand()))return false;
        clearTarget();target=site;return true;
    }
    /** Looks for a plant to gather from (spends one bedding search slot and changes nothing about the body's errand). */
    public Site look(BlockPos center,int radius,Predicate<BlockPos> allowed){
        return look(center,radius,allowed,null,0);
    }
    private Site look(BlockPos center,int radius,Predicate<BlockPos> allowed,UnaryOperator<List<BlockPos>> order,int portions){
        wanted=portions;
        candidates=supportedSites=reachableSites=0;refused=false;if(!EventHooks.canEntityGrief(entity.level(),entity))return null;
        // A crowd must not search in one tick, shared search budget; the first at a tuft takes it and the others find another.
        if(!(entity.level() instanceof ServerLevel server))return null;
        if(!SearchBudget.take(server,entity,Purpose.BEDDING)){refused=true;return null;}
        var plants=new ArrayList<BlockPos>();
        for(var pos:BlockPos.betweenClosed(center.offset(-radius,-1,-radius),center.offset(radius,wanted>0?3:2,radius)))
            if(entity.level().hasChunkAt(pos)&&allowed.test(pos)&&!gives(entity.level().getBlockState(pos)).isEmpty())plants.add(pos.immutable());
        candidates=plants.size();
        int paths=0;
        var near=ForageThreat.plantSites(entity,plants);
        // A field's soil lies a sixteenth below the ground around it.
        double[] drops=wanted>0?new double[]{0,.0625,1}:new double[]{0,1};
        for(var sites=(order==null?near:order.apply(near.toList()).stream()).iterator();paths<8&&sites.hasNext();){
            var plant=sites.next();
            var state=entity.level().getBlockState(plant);
            for(var direction:Direction.Plane.HORIZONTAL)for(double down:drops){
                double reach=.5+entity.getBbWidth()*.5+.045;
                Vec3 stand=Vec3.atBottomCenterOf(plant).add(direction.getStepX()*reach,-down,direction.getStepZ()*reach);
                double mouth=stand.y+entity.getBbHeight()*.45;
                if(mouth<plant.getY()-.12||mouth>plant.getY()+1.15)continue;
                Vec3 touch=new Vec3(plant.getX()+.5+direction.getStepX()*.505,Math.clamp(mouth,plant.getY()+.05,plant.getY()+.9),plant.getZ()+.5+direction.getStepZ()*.505);
                if(!SurfaceApproach.supported(entity,stand))continue;supportedSites++;
                if(++paths>8)break;
                if(!travel.admits(entity,stand))continue;reachableSites++;
                if(visible(stand,touch,plant)){
                    return new Site(plant,state,stand,touch);
                }
            }
        }
        return null;
    }
    private ItemStack gives(BlockState state){return wanted>0?WildFood.serving(state):material(state);}
    private boolean visible(Vec3 feet,Vec3 point,BlockPos source){
        var hit=entity.level().clip(new ClipContext(feet.add(0,entity.getBbHeight()*.45,0),point,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,entity));
        return hit.getType()==HitResult.Type.MISS||hit.getBlockPos().equals(source);
    }
    public ItemStack tick(){
        if(target==null)return ItemStack.EMPTY;
        var level=(ServerLevel)entity.level();
        if(ForageThreat.threatZone(entity,target.block())
                ||!EventHooks.canEntityGrief(level,entity)||!level.hasChunkAt(target.block())
                ||!level.getBlockState(target.block()).equals(target.state())||!SurfaceApproach.supported(entity,target.stand())){stop();return ItemStack.EMPTY;}
        var stand=target.stand();
        var route=travel.tick("gather_plant",entity,stand,.65,()->SurfaceApproach.arrived(entity,stand));
        if(route!=IntentRunner.Result.DONE){
            contactTicks=0;
            if(route!=IntentRunner.Result.RUNNING)stop();
            return ItemStack.EMPTY;
        }
        SurfaceApproach.face(entity,SurfaceApproach.yaw(entity.position(),target.touch()));
        if(!visible(entity.position(),target.touch(),target.block())){stop();return ItemStack.EMPTY;}
        float desired=SurfaceApproach.yaw(entity.position(),target.touch());
        if(Math.abs(Mth.wrapDegrees(desired-entity.getYRot()))>15){contactTicks=0;return ItemStack.EMPTY;}
        if(++contactTicks%12==0)level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,target.state()),target.touch().x,target.touch().y,target.touch().z,3,.025,.025,.025,.01);
        if(contactTicks<36)return ItemStack.EMPTY;
        if(wanted>0){
            picked=WildFood.kind(target.state());
            ItemStack food=WildFood.take(level,target.block(),wanted,entity);
            if(!food.isEmpty()){
                level.levelEvent(2001,target.block(),Block.getId(target.state()));
                GameplayLog.event(entity, "habitat", "gathered item={} count={} source={}", food.getItem(), food.getCount(), target.block());
            }
            stop();return food;
        }
        ItemStack result=material(target.state());
        // Consume exactly the touched block. No scripted ItemEntity appears between plant and mouth.
        // Plants step back one growth stage and grow again (Grazing); only leaves and azaleas are actually cut away.
        if(!(Grazing.edible(target.state())?Grazing.graze(level,target.block()):level.setBlock(target.block(),
                Blocks.AIR.defaultBlockState(),3))){stop();return ItemStack.EMPTY;}
        level.levelEvent(2001,target.block(),Block.getId(target.state()));
        GameplayLog.event(entity, "habitat", "gathered item={} count={} source={}",
                result.getItem(), result.getCount(), target.block());
        stop();return result;
    }
}
