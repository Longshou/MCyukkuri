package io.github.longshou.mcyukkuri.motor.surface;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.life.NestResting;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.geom.FloorShape;
import io.github.longshou.mcyukkuri.motor.geom.Detour;
import io.github.longshou.mcyukkuri.motor.geom.NestApproach;
import io.github.longshou.mcyukkuri.motor.geom.OccupancyMath;
import io.github.longshou.mcyukkuri.motor.geom.BedSpace;
import io.github.longshou.mcyukkuri.headwear.HeadTop;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.Arrays;
import java.util.List;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;

/** A nest bed as a container: the rounded hollow a body may lie in, its floor and the rim a footprint may rest on by accident; a shelter cell without a bed is no container. */
public final class BedContainer implements Container {
    private static final double[] EMPTY_SPACE = new double[0];
    private final Vec3 centre;
    private final YukkuriEntity body;
    private final CollisionGetter collisions;
    private double[] space;
    private int spaceCount;
    private boolean measured;
    private double reach, brim, top;
    private boolean yieldingBrim;
    private final FloorShape floor;
    private final double floorY,rimY,bedding;

    /** {@code bedding}: thickness of collision-less bedding between the ground and {@code floorY} that a sole may sink into. */
    private BedContainer(YukkuriEntity body,CollisionGetter collisions,Vec3 centre,FloorShape floor,double floorY,double rimY,double bedding){
        this.collisions=collisions;
        this.body=body;this.centre=centre;this.floor=floor;this.floorY=floorY;this.rimY=rimY;this.bedding=bedding;
    }

    /** Whether feet at {@code y} stand on this bed's level floor: on the bedding top or on the ground under it. */
    public boolean onFloor(double y){return y<=floorY+OccupancyMath.MARGIN&&y>=floorY-bedding-OccupancyMath.MARGIN;}

    /** The nest bed at {@code bed}, or null when that block is not a nest bed. */
    public static BedContainer of(YukkuriEntity e,BlockPos bed){
        if(e==null||bed==null||e.level().isClientSide||!e.level().hasChunkAt(bed))return null;
        var level=e.level();
        var state=level.getBlockState(bed);
        // All four quarters resolve to the transformed core.
        var origin=state.getBlock() instanceof LargeNestBlock?LargeNestBlock.origin(state,bed):bed;
        if(level.getBlockEntity(origin) instanceof CareBlockEntity care&&care.kind()==CareBlock.Kind.NEST){
            var hollow=care.bed();
            var centre=care.centre();
            double base=centre.y,floorY=floorAt(e,centre,base);
            return new BedContainer(e,level,centre,hollow.floor(),floorY,
                    Math.max(floorY,base+shellTop(level,care.northWest(),care.largeNest())),0);
        }
        var shelter=ShelterBlock.shelter(level,bed);
        if(shelter==null||!shelter.beds().contains(bed))return null;
        return of(e,shelter,bed);
    }

    public static BedContainer of(YukkuriEntity e,ShelterBlockEntity shelter,BlockPos bed){
        // Bedding drawn on a burrow's real floor has no collision rim (NestResting marks it soft): its floor is its rim.
        boolean large=shelter.largeBed(bed);
        var hollow=large?NestResting.LARGE:NestResting.LEAF_BED;
        var centre=shelter.restSpot(bed);
        if(shelter.kind()!=ShelterBlock.Kind.BURROW){
            double floorY=floorAt(e,centre,centre.y);
            return new BedContainer(e,e.level(),centre,hollow.floor(),floorY,floorY,0);
        }
        // The level floor is the bedding's top; feet touching the ground under it count as the rim plane, as before.
        double bedding=NestResting.beddingTop(large);
        return new BedContainer(e,e.level(),centre,hollow.floor(),centre.y+bedding,centre.y,bedding);
    }

    /** Probe a proposed bed against its installed shell and surroundings before changing any world blocks. */
    public static BedContainer planned(YukkuriEntity body, CollisionGetter blocks, Vec3 centre, NestResting.Bed bed) {
        var floor = SurfaceApproach.collisionTop(blocks, body, body.getBbWidth(), centre.add(0, .1, 0));
        return new BedContainer(body, blocks, centre, bed.floor(), floor.y, floor.y, 0);
    }

    /** The edge of the hollow, which a walk inside it keeps off. */
    public List<Detour.Box> edge() { return NestApproach.edge(centre.x, centre.z, ((FloorShape.RoundedRect) floor).half()); }

    /** Spacing applies across the floor and entry rim even where a whole body could not yet lie down. */
    public boolean touchesBedding() {
        return OccupancyMath.touchesBedding(body.getX()-centre.x, body.getZ()-centre.z, body.getY(),
                Occupancy.foot(body.getBbWidth()), floor, floorY, rimY);
    }

    /** Test floor support, the body and overhead headwear clearance at the proposed feet. Side walls press soft worn headwear. */
    public boolean standsInside(double x,double z){
        return Occupancy.at(this,new Vec3(centre.x+x,floorY,centre.z+z),body.getBbWidth(),true)==Occupancy.INSIDE_SUPPORTED;
    }

    /** Whether a body settled anywhere within the arrival tolerance of this place lies wholly inside: what a sleeping place must offer. */
    public boolean takesPlace(double x,double z){
        return Occupancy.at(this,new Vec3(centre.x+x,floorY,centre.z+z),body.getBbWidth()+2*SurfaceApproach.ARRIVAL,true)==Occupancy.INSIDE_SUPPORTED;
    }

    boolean spaceFits(double x,double z){
        if(!measured){
            reach=HeadTop.reach(body);brim=HeadTop.brimBottom(body);top=HeadTop.height(body);
            var form=body.subspeciesKind();
            yieldingBrim=BedSpace.yieldsToSideWall(body.life().hasAccessory(), body.life().custody().junk()!=null,
                    form==SubspeciesLife.Kind.SHELL_MARISA || form==SubspeciesLife.Kind.KOTATSU_MARISA);
            measured=true;
        }
        var level=body.level();
        if(!level.hasChunksAt(BlockPos.containing(centre.x+x-reach,floorY,centre.z+z-reach),
                BlockPos.containing(centre.x+x+reach,floorY+top,centre.z+z+reach)))return false;
        if(space==null){
            double half=((FloorShape.RoundedRect)floor).half()+reach;
            // Clearance is measured from the ground the feet really stand on, under any collision-less bedding.
            double ground=floorY-bedding;
            var bounds=new AABB(centre.x-half,ground-.001,centre.z-half,centre.x+half,ground+top,centre.z+half);
            double[] buf=null;
            int count=0;
            for(var shape:collisions.getBlockCollisions(body,bounds)){
                var xs=shape.getCoords(Direction.Axis.X);
                var ys=shape.getCoords(Direction.Axis.Y);
                var zs=shape.getCoords(Direction.Axis.Z);
                if(xs.size()==2&&ys.size()==2&&zs.size()==2){
                    buf=ensureSpace(buf,count+1);
                    int o=count*6;
                    buf[o]=xs.getDouble(0)-centre.x;buf[o+1]=ys.getDouble(0)-ground;buf[o+2]=zs.getDouble(0)-centre.z;
                    buf[o+3]=xs.getDouble(1)-centre.x;buf[o+4]=ys.getDouble(1)-ground;buf[o+5]=zs.getDouble(1)-centre.z;
                    count++;
                    continue;
                }
                var boxes=CollisionBoxes.of(shape);
                if(!boxes.isEmpty()){
                    buf=ensureSpace(buf,count+boxes.size());
                    for(int i=0;i<boxes.size();i++){
                        var b=boxes.get(i);
                        int o=count*6;
                        buf[o]=xs.getDouble(b.minX())-centre.x;buf[o+1]=ys.getDouble(b.minY())-ground;buf[o+2]=zs.getDouble(b.minZ())-centre.z;
                        buf[o+3]=xs.getDouble(b.maxX())-centre.x;buf[o+4]=ys.getDouble(b.maxY())-ground;buf[o+5]=zs.getDouble(b.maxZ())-centre.z;
                        count++;
                    }
                }
            }
            space=buf==null?EMPTY_SPACE:buf;
            spaceCount=count;
        }
        return BedSpace.fits(space,spaceCount,x,z,body.getBbWidth(),body.getBbHeight(),reach,brim,top,yieldingBrim);
    }

    private static double[] ensureSpace(double[] buf,int boxes){
        int need=boxes*6;
        if(buf==null)return new double[Math.max(48,need)];
        if(need<=buf.length)return buf;
        return Arrays.copyOf(buf,Math.max(buf.length*2,need));
    }

    @Override public FloorShape floor(){return floor;}
    @Override public double floorY(){return floorY;}
    @Override public double rimY(){return rimY;}
    @Override public Vec3 toPlane(Vec3 world){return new Vec3(world.x-centre.x,world.y,world.z-centre.z);}

    /** A bed stands on block collision; its level floor carries only a body actually resting on it. */
    @Override public boolean supports(YukkuriEntity body){return body.onGround()&&!body.isInWaterOrBubble();}

    /** The real collision top at the bed's middle; a bed in an unloaded or empty cell falls back to its own block height. */
    private static double floorAt(YukkuriEntity e,Vec3 centre,double base){
        var top=SurfaceApproach.surface(e,centre.add(0,.1,0));
        return top==null?base:top.y;
    }

    /** The highest collision top of the bed's own cells: the rim a footprint may come down on (the pad stays below it). */
    private static double shellTop(Level level,BlockPos origin,boolean large){
        double top=0;
        for(int part=0;part<(large?4:1);part++){
            var at=origin.offset(part&1,0,part>>1);
            if(!level.hasChunkAt(at))continue;
            var shell=level.getBlockState(at).getCollisionShape(level,at,CollisionContext.empty());
            if(!shell.isEmpty())top=Math.max(top,shell.max(Direction.Axis.Y));
        }
        return top;
    }
}
