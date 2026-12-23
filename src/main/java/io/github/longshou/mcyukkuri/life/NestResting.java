package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import java.util.Map;
import io.github.longshou.mcyukkuri.headwear.HeadTop;
import io.github.longshou.mcyukkuri.life.NestLayout.Place;
import io.github.longshou.mcyukkuri.motor.geom.FloorShape;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;


/** Unmarked resting positions chosen on admission, stable through sleep and reload. */
public final class NestResting {
    /**
     * Where a body may rest, in blocks from the bed centre: its collision box within {@code box} of the centre (the level
     * floor), and its rounded body within the visible hollow, a rounded square of half size {@code half} with corners of
     * radius {@code corner} (a circle when corner == half). Sizes follow the meshes in drafts/care-props (placed.py, wild.py).
     * {@code softBox}: the bed has no collision rim, so its level floor also takes the soft-rim allowance.
     */
    public record Bed(double box,double half,double corner,boolean centreFirst,boolean softBox){
        double levelHalf(){return box+(softBox?RIM_PRESS:0);}
        public FloorShape floor(){
            double reach=Math.min(half+RIM_PRESS,levelHalf());
            return new FloorShape.RoundedRect(reach,Math.min(reach,corner+RIM_PRESS));
        }
    }
    /** Pet cushion nest: a level pad 23 across (the block and the bolster's inner slope) inside a round bolster whose
     *  inner side lies 11.1 out at body height; a 1.2x adult at full term (box 22.45) rests at the centre. */
    public static final Bed CUSHION=new Bed(11.5/16,11.1/16,11.1/16,true,false);
    /** Wild leaf bed cell and personal leaf nest: no collision rim, so a broad (deibu) body may still spread onto the soft
     *  rim feet as before; smaller bodies stay off the corners, where the rim curves in. */
    public static final Bed LEAF_BED=new Bed(.61,.61,5/16.,true,true);
    /** Pet woven and wild 2x2 nests: a level floor 29.2 across inside the wall or pressed rim. */
    public static final Bed LARGE=new Bed(14.6/16,14.6/16,5.5/16,false,false);
    /** The predator species' ledge nest: one level 2.4 platform, unchanged limits. */
    public static final Bed LEDGE=new Bed(.61,.61,0,true,false);
    /** The predator aerie (life/LargeNestBlock "predator_nest"): a flat 2x2 platform (3.0u), no soft rim. {@code
     *  box} is 16.0u, matching the promoted mesh's own interior clear radius at floor height (standards/yukkuri-library/
     *  drafts/care-props/wild.py predator_nest_large, courses 1-2); {@code half}/{@code corner} (13.5u, both equal, so
     *  {@link Bed#floor()} resolves to a plain circle of reach = min(half+RIM_PRESS, box) = box here) are the same
     *  hollow a pet nest's rim would carve if this one had a rim. Seating by body class (adults to two reserved side
     *  seats, young and an expecting mother to the centre) is CareBlockEntity.supportedPlace/aerieReservedSeats, not a
     *  role table here. */
    public static final Bed PREDATOR_AERIE=new Bed(16.0/16,13.5/16,13.5/16,false,false);
    /** Loose bedding without a rigid rim can compress by 2.5 model pixels. */
    public static final double RIM_PRESS=2.5/16;
    /** Bedding laid on a burrow floor has no collision; its sole-level top above the block bottom, in blocks, from the meshes at
     *  the cell centre: the leaf bed (forest_burrow pad+lining, personal_leaf_nest leaves) 0.4 px, the wild large nest
     *  (large_wild_nest leaf_floor+lining, art/props/large-nests) 1.0 px. Pet nests have real collision and use none. */
    private static final double LEAF_BEDDING=.4/16,LARGE_BEDDING=1.0/16;
    public static double beddingTop(boolean large){return large?LARGE_BEDDING:LEAF_BEDDING;}
    private NestResting(){}
    public static Place choose(YukkuriEntity e,Bed bed,Map<UUID,Place> others,Predicate<Place> supported,boolean centre){
        var body = new Place(0,0,e.getBbWidth(),HeadTop.reach(e));
        return NestLayout.choose(e.getUUID(),body,bed.levelHalf(),others,supported,
                e.life().isSleeping(), centre || bed.centreFirst(), SurfaceApproach.ARRIVAL);
    }
    /**
     * New places for the residents of this bed, whose places now are {@code places}, when {@code e} is held up on the way to its own
     * ({@link NestLayout#reseat}); null when there is no other for it. {@code first}: a body already in the hollow comes before one that is not.
     */
    public static Map<UUID,Place> reseat(YukkuriEntity e,Bed bed,Vec3 centre,Map<UUID,Place> places,Function<YukkuriEntity,BedContainer> hollow,boolean squeeze,boolean first){
        var level=(ServerLevel)e.level();
        Map<UUID,Place> lying=new LinkedHashMap<>(),standing=new LinkedHashMap<>();
        var hollows=new HashMap<UUID,BedContainer>();
        hollows.put(e.getUUID(),hollow.apply(e));
        BiPredicate<UUID,Place> takes=(id,p)->{
            var inside=hollows.computeIfAbsent(id,i->level.getEntity(i) instanceof YukkuriEntity y?hollow.apply(y):null);
            return inside!=null&&inside.takesPlace(p.x(),p.z());
        };
        for(var other:level.getEntitiesOfClass(YukkuriEntity.class,AABB.ofSize(centre,4,2,4),o->o!=e&&o.isAlive()&&!o.isPassenger())){
            var id=other.getUUID();var at=at(other,centre);var own=places.get(id);
            // A resident asleep in the hollow has its place where it lies. One asleep beside the bed is only in the way.
            if(!other.life().isSleeping()||own==null)standing.put(id,at);
            else if(Math.hypot(own.x()-at.x(),own.z()-at.z())<2*SurfaceApproach.ARRIVAL)lying.put(id,own);
            else if(takes.test(id,at))lying.put(id,at);
            else standing.put(id,at);
        }
        var plan=NestLayout.reseat(e.getUUID(),at(e,centre),bed.levelHalf(),places,lying,standing,takes,squeeze,
                first&&Occupancy.of(e,hollows.get(e.getUUID()))!=Occupancy.OUTSIDE,SurfaceApproach.ARRIVAL);
        if(plan!=null)plan.keySet().removeIf(id->!id.equals(e.getUUID())&&!places.containsKey(id));
        return plan;
    }
    private static Place at(YukkuriEntity e,Vec3 centre){return new Place(e.getX()-centre.x,e.getZ()-centre.z,e.getBbWidth(),HeadTop.reach(e));}
    public static ListTag save(Map<UUID,Place> places){
        var list=new ListTag();places.forEach((id,p)->{var tag=new CompoundTag();tag.putUUID("Id",id);tag.putDouble("X",p.x());tag.putDouble("Z",p.z());tag.putFloat("Width",p.width());tag.putDouble("Reach",p.reach());list.add(tag);});return list;
    }
    public static void load(ListTag list,Map<UUID,Place> places){
        places.clear();for(Tag raw:list){var tag=(CompoundTag)raw;if(tag.hasUUID("Id")&&places.size()<128)
            places.put(tag.getUUID("Id"),new Place(Math.clamp(tag.getDouble("X"),-.98,.98),Math.clamp(tag.getDouble("Z"),-.98,.98),Math.clamp(tag.getFloat("Width"),.05f,2f),tag.contains("Reach")?tag.getDouble("Reach"):tag.getFloat("Width")*.5));}
    }
}
