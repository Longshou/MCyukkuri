package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.GlassSight;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.shop.ShopRegistry;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** Loaded server time, independent of goal interruptions. Genealogy remains in FamilyData. */
final class FamilySeparation {
    private final FamilyLife o;
    private final KinAbsence absence;
    private final Map<UUID,Integer> searching=new HashMap<>();
    private final Set<UUID> glassDismissals=new HashSet<>();
    /** Loaded ticks each dependant has been in her sight behind glass with no route to it (transient; any parent counts the time). */
    private final Map<UUID,Integer> glassApart=new HashMap<>();
    /** Children whose last perceived sighting (the one {@link #sightedAt} dates) was across glass; transient, like the grace it rides on. */
    private final Set<UUID> behindGlass=new HashSet<>();
    // Keep the eight most recently seen dependants (project design), across interruptions and chunk unloads.
    private static final int CHILD_SIGHTINGS=8;
    private final Map<UUID,GlobalPos> childSightings=new LinkedHashMap<>();
    /** When each sighting above was last renewed by seeing or hearing the child; transient, so a reloaded sighting is never fresh. */
    private final Map<UUID,Long> sightedAt=new HashMap<>();
    private boolean lost, desperate;
    private int hungerDecision;
    /** Loaded ticks spent away from the home it has (none before it has one), and the tick it last came home after a real absence
     *  (transient; kin at home welcome it). */
    private int away;
    private long cameHome=-1;
    /** An absence shorter than this (30 s, project design) is a step out of the door, not a homecoming. */
    private static final int ABSENCE=600;
    long cameHome(){return cameHome;}
    FamilySeparation(FamilyLife owner){o=owner;absence=new KinAbsence(owner);}
    KinAbsence absence(){return absence;}
    boolean emergencyForaging(){return desperate&&o.stage()==FamilyLife.Stage.BABY&&o.entity().life().nutrition()<10&&!o.awaitingLanding();}
    String describe(){return "lost="+lost+" searches="+searching+" childSightings="+childSightings+" limit="+searchLimit()+" absence="+absence.describe()+" glassDismissals="+glassDismissals+" glassApart="+glassApart+" dismissed="+FamilyData.get(o.level()).dismissedChildren(o.entity().getUUID())+" emergencyFood="+emergencyForaging();}

    private void remember(UUID child,GlobalPos at) {
        childSightings.remove(child);
        childSightings.put(child,at);
        if(childSightings.size()>CHILD_SIGHTINGS){
            var old=childSightings.keySet().iterator().next();
            childSightings.remove(old);
            sightedAt.remove(old);
        }
    }

    void heardChild(YukkuriEntity child) {
        remember(child.getUUID(), GlobalPos.of(o.level().dimension(), child.blockPosition()));
        sightedAt.put(child.getUUID(),o.level().getGameTime());
    }

    boolean observeChild(YukkuriEntity child) {
        var parent=o.entity();
        if(parent.level()!=child.level()||parent.life().isSleeping()||parent.isPassenger()
                ||parent.distanceToSqr(child)>=FamilyLife.FAMILY_SEARCH_RANGE*FamilyLife.FAMILY_SEARCH_RANGE
                ||!parent.life().canRecognize(child)||!GlassSight.sees(parent,child))return false;
        remember(child.getUUID(),GlobalPos.of(o.level().dimension(),child.blockPosition()));
        // The separation memory counts the child as lately seen only through the shared perception; a sight through glass or
        // round a corner that she is not looking along still serves the ordinary land search, not this grace.
        if(Senses.sees(parent,child)){
            sightedAt.put(child.getUUID(),o.level().getGameTime());
            if(GlassSight.glassBetween(parent,parent.getEyePosition(),child)!=null)behindGlass.add(child.getUUID());else behindGlass.remove(child.getUUID());
        }
        return true;
    }

    Set<UUID> sightedChildren(){return Set.copyOf(childSightings.keySet());}

    Vec3 lastSeen(YukkuriEntity child) {
        var at=childSightings.get(child.getUUID());
        if(at==null||!o.level().dimension().equals(at.dimension()))return null;
        var point=Vec3.atBottomCenterOf(at.pos());
        return o.entity().distanceToSqr(point)<FamilyLife.FAMILY_SEARCH_RANGE*FamilyLife.FAMILY_SEARCH_RANGE ? point : null;
    }

    void searchedLastSight(YukkuriEntity child){childSightings.remove(child.getUUID());}
    private int searchLimit(){
        var p=o.entity().life().personality();
        long children=FamilyData.get(o.level()).children(o.entity().getUUID()).stream()
                .filter(id->FamilyData.get(o.level()).person(id).status==FamilyData.Status.ALIVE)
                .filter(id->FamilyData.get(o.level()).acknowledgesChild(o.entity().getUUID(),id)).count();
        return Math.clamp(2400+60*p.friendliness()+40*p.selfControl()+20*p.boldness()-600*(int)Math.max(0,children-1),1200,14400);
    }
    /** The one sight source of the glass pen: she perceives the child through her own senses (range and view cone) across one glass
     *  layer. Both "I know where it is" (its part of {@link #accountedForNow}) and {@link #glassReunionDue} read this, so a child she
     *  is drawn to is always one she knows the place of; a glance away is covered by the bounded remembered sighting ({@link #knownNear}). */
    private boolean glassSeen(YukkuriEntity child){
        var e=o.entity();
        return e.level()==child.level()&&e.life().canRecognize(child)&&Senses.sees(e,child)
                &&GlassSight.glassBetween(e,e.getEyePosition(),child)!=null;
    }
    /** The child is behind glass by her own perception: seen across it now, or seen across it a moment ago (a glance away, within the
     *  headcount grace and near where she saw it). Always part of "I know where it is": {@link #glassSeen} is a term of {@link #accountedForNow},
     *  the remembered sighting is {@link #knownNear}. */
    private boolean glassKnown(YukkuriEntity child){
        return glassSeen(child)||behindGlass.contains(child.getUUID())&&knownNear(o.entity(),child);
    }
    /** Her pull to a child she sees behind glass: how far, how distressed and how long apart it is, moved by her own temperament. */
    private double glassUrgency(YukkuriEntity child){
        var e=o.entity();var p=e.life().personality();
        double distress=GlassReunionMath.distress(child.mind().unease(),child.isPanicking(),child.life().nutrition());
        return GlassReunionMath.urgency(e.distanceTo(child),distress,glassApart.getOrDefault(child.getUUID(),0),
                p.attachment(),p.friendliness(),p.selfControl());
    }
    /** Fact B, apart from "not lost": the child is seen across glass, she has no route to it, and her pull has reached the start
     *  threshold. Implies {@link #accountedFor} by construction ({@link #glassKnown} is built from two of its terms); gates the search that becomes a vigil. */
    boolean glassReunionDue(YukkuriEntity child){
        if(!searchingAllowed(child)||!glassKnown(child))return false;
        double urgency=glassUrgency(child);
        GameplayLog.limited(o.entity(),"family","glass.dbg",20,"DBG glass urgency={} distance={} apartTicks={} seen={} reachable={}",urgency,o.entity().distanceTo(child),glassApart.getOrDefault(child.getUUID(),0),glassSeen(child),o.entity().life().reachable(child.blockPosition(),false));
        if(!GlassReunionMath.due(urgency)||o.entity().life().reachable(child.blockPosition(),false))return false;
        GameplayLog.limited(o.entity(),"family","glass.pull",200,"glass pull child={} urgency={} distance={} apartTicks={}",child.getUUID(),urgency,o.entity().distanceTo(child),glassApart.getOrDefault(child.getUUID(),0));
        return true;
    }
    /** Within 8 blocks and in sight, or both inside the same home (its walls and floors break sight, not the family). */
    static boolean near(YukkuriEntity a,YukkuriEntity b){
        var home=a.habitat().shelter();
        return a.level()==b.level()&&a.distanceToSqr(b)<=64&&(a.hasLineOfSight(b)||home!=null&&home==b.habitat().shelter()
                &&inside(home,a)&&inside(home,b));
    }
    /** Out of sight but still known where she last saw it: her own feet within the near distance of the sighting point she saved
     *  when she last saw or heard the child (never the unseen child's live position), and that sighting renewed within the
     *  headcount's grace — a bounded moment to look again or hear it; once contact is not renewed the clock runs as usual. */
    private boolean knownNear(YukkuriEntity e,YukkuriEntity child){
        var at=childSightings.get(child.getUUID());
        if(at==null||!at.dimension().equals(o.level().dimension()))return false;
        var fresh=sightedAt.get(child.getUUID());
        if(fresh==null||o.level().getGameTime()-fresh>HeadcountMath.grace(e.life().personality().intelligence()))return false;
        return e.distanceToSqr(Vec3.atBottomCenterOf(at.pos()))<=64;
    }
    /** Her own reasons a dependant is not missing: the test that stops her missing-child clock. */
    boolean accountedFor(YukkuriEntity child){ return accountedForNow(child)||knownNear(o.entity(),child); }
    /** Her own reasons a dependant is with her now, without the remembered-sighting grace that only pauses the clock. */
    boolean accountedForNow(YukkuriEntity child){
        var e=o.entity();
        return child.family().awaitingLanding()||child.isPassenger()||child.predator().practisingFirstFlight()
                ||near(e,child)||glassSeen(child)||atHome(child);
    }
    /** The land-search start gate: the sighting grace holds for a fresh search, not for replacing a held home watch. */
    boolean accountedForSearch(YukkuriEntity child, boolean holdsWatch){
        return FamilySearchPolicy.accountedFor(holdsWatch, accountedForNow(child), knownNear(o.entity(),child));
    }
    boolean searchingAllowed(YukkuriEntity child){return !glassDismissals.contains(child.getUUID());}
    void dismissAtGlass(YukkuriEntity child,String reason){
        var id=child.getUUID();
        searching.remove(id);glassApart.remove(id);behindGlass.remove(id);glassDismissals.add(id);childSightings.remove(id);
        GameplayLog.event(o.entity(),"family","parent dismissed child={} reason={} child_recognition=retained",id,reason);
    }
    /** Within the reach of a young's own comfort band of its home's door. */
    private static boolean nearHome(YukkuriEntity e){
        var door=FamilyProvision.entrance(e);
        return door!=null&&e.distanceToSqr(Vec3.atBottomCenterOf(door))<=KinSightingMath.HOME_NEAR*KinSightingMath.HOME_NEAR;
    }
    /** In the home's own space: a residential, doorway or store cell, or anywhere within the bounds they span (the cavity between them,
     *  where a body waits beside the doorway lane). */
    private static boolean inside(ShelterBlockEntity home,YukkuriEntity e){
        return home.contains(e.blockPosition())||home.interior().contains(e.position());
    }
    /** In its nest, on its canopy predator nest tree, inside its own home, or a shop stock animal inside its pet shop pen. */
    static boolean atHome(YukkuriEntity e){
        var home=e.habitat().shelter();
        if (FamilyNest.atAssignedNest(e)||e.predator().atNestTree()||home!=null&&inside(home,e)) return true;
        return e.status().identity()==Identity.STOCK && e.level() instanceof ServerLevel level
                && ShopRegistry.get(level).shopAt(level, e.position())!=null;
    }
    private void pressure(float perSecond,float ceiling,String cause){
        o.entity().mind().add(Math.max(0,Math.min(perSecond,ceiling-o.entity().mind().unease())),cause);
    }
    /** The parent reached the child it searched for (FamilyLife.reached): the one place the reunion is greeted and logged. */
    void reunited(YukkuriEntity child){
        var e=o.entity();
        searching.remove(child.getUUID());o.call().found(child.getUUID());
        Performances.play(e, "joy.child_found", Facts.of("caregiver"));BirthStaging.affection(e);
        GameplayLog.event(e,"family","child search reunited child={} distance={}",child.getUUID(),Math.round(e.distanceTo(child)*100)/100.0);
    }
    void tick(){
        if(o.entity().tickCount%20!=0)return;
        var e=o.entity();var data=FamilyData.get(o.level());var p=e.life().personality();
        absence.observe();
        glassDismissals.removeIf(id->{
            var record=data.person(id);
            if(record!=null&&record.status==FamilyData.Status.DEAD)return true;
            if(!(o.level().getEntity(id) instanceof YukkuriEntity child)||!e.hasLineOfSight(child)
                    ||e.distanceToSqr(child)>FamilyLife.FAMILY_SEARCH_RANGE*FamilyLife.FAMILY_SEARCH_RANGE
                    ||!e.life().reachable(child.blockPosition(),false))return false;
            GameplayLog.event(e,"family","glass search reopened child={} reason=clear_route",id);
            return true;
        });
        if(o.stage()==FamilyLife.Stage.BABY&&!o.awaitingLanding()){
            if(e.life().nutrition()>=10){desperate=false;hungerDecision=0;}
            else if((hungerDecision-=20)<=0){
                hungerDecision=1200;
                float score=.55f*p.boldness()+.30f*p.intelligence()+.15f*(100-p.selfControl());
                desperate=score>=45;
                Performances.play(e, "sad.infant_starvation", Facts.of("hungry").band(desperate?"desperate":"afraid"));
                BirthStaging.caption(e,desperate?"饿极了，离开窝边自己寻找食物":"饿极了仍不敢独自找食物，继续呼唤亲油");
                GameplayLog.event(e,"family","infant starvation decision accepted={} score={} threshold=45 nutrition={}",desperate,score,e.life().nutrition());
            }
        }else desperate=false;
        if(atHome(e)){
            if(away>=ABSENCE){cameHome=o.level().getGameTime();GameplayLog.event(e,"family","came home away={} home={}",away,e.habitat().shelter()==null?null:e.habitat().shelter().getBlockPos());
                e.species().countChildren();}
            away=0;
        }else if(FamilyNest.care(e)!=null||e.habitat().shelter()!=null)away=Math.min(away+20,1_000_000);
        boolean wasLost=lost;lost=false;
        if(!o.adult()&&!o.subadult()&&!o.awaitingLanding()&&(o.mother()!=null||o.father()!=null)){
            boolean nearby=false,sameNest=false,expectsParent=false,nearHome=nearHome(e);
            for(UUID id:o.caregiverIds())if(id!=null){
                // One it never perceived does not exist for it: it does not miss her and does not cry for her.
                if(absence.unknown(id))continue;
                // Its own memory only: one it last saw at (or going into) the home it stands at or near is where it is, so it is not lost.
                expectsParent|=KinSightingMath.expectsAway(absence.gone(id),absence.placedAtHome(id),nearHome);
                if(o.level().getEntity(id) instanceof YukkuriEntity parent&&parent.isAlive()&&!parent.body().dying()){
                    nearby|=near(e,parent);sameNest|=FamilyNest.sameNest(e,parent);
                }
            }
            lost=expectsParent&&!nearby&&!atHome(e)&&!o.tether().waiting()&&!e.predator().practisingFirstFlight()
                    && (!e.expedition().active() || e.expedition().separated());
            if(lost)pressure(.2f,Math.max(60,100-.4f*p.boldness()),"lost_parent");
            else if(o.stage()==FamilyLife.Stage.BABY&&!sameNest)pressure(.07f,70-.5f*p.selfControl(),"separate_nest");
            // A child driven out of the family neither cries for her nor greets her: the turn from lost to not expecting her is no reunion.
            // Nor is a parent's death, returning home alone, or waiting: joy.family_reunion plays only when a living caregiver is actually near.
            if(lost!=wasLost&&!e.grieving()&&!o.disowned()){
                if(lost){
                    if (e.expedition().separated()) Performances.play(e, "fear.explore_lost", Facts.of("lost_parent").stage("young"));
                    else Performances.play(e, "sad.child_lost", Facts.of("lost_parent"));
                    BirthStaging.tears(e);Headcount.cry(e);
                }else if(nearby&&!e.isPanicking()){
                    Performances.play(e,"joy.family_reunion",Facts.of("caregiver"));
                    BirthStaging.affection(e);
                }
                GameplayLog.event(e,"family","child separation lost={} unease={} boldness={} sameNest={} nearby={}",lost,e.mind().unease(),p.boldness(),sameNest,nearby);
            }
        }
        if(o.adult())for(UUID id:data.children(e.getUUID())){
            var record=data.person(id);
            if(record==null||!data.acknowledgesChild(e.getUUID(),id))continue;
            if(!(o.level().getEntity(id) instanceof YukkuriEntity child)||!child.isAlive()||child.family().adult()||child.family().subadult()
                    ||!searchingAllowed(child))continue;
            if(o.caresFor(child)&&child.childhood().shouldStayWithParents())observeChild(child);
            // Either parent counts the time a child is kept apart behind glass.
            if(glassKnown(child)&&!e.life().reachable(child.blockPosition(),false))glassApart.merge(id,20,Integer::sum);
            else glassApart.remove(id);
            if(!e.getUUID().equals(record.mother))continue;
            if(accountedFor(child)){
                searching.remove(id);
                // Sharing a home can settle the absence clock through a wall. It cannot reset an unanswered call.
                if(e.hasLineOfSight(child))o.call().found(id);
                continue;
            }
            // She left it on purpose and means to come back (and told it to wait): it is not lost, so no clock runs and no unease for it.
            if(e.family().headcount().account(id)==Headcount.Account.LEFT_RETURN){searching.remove(id);continue;}
            int elapsed=searching.merge(id,20,Integer::sum);
            // A slave is kept in the pit and cannot go to the child: that worry stays at 不安 with its other pit pressures.
            pressure(.12f,o.entity().settlement().society().slave()?MindLife.UNEASY:o.entity().mind().breakpoint()-10,"missing_child");
            if(elapsed==20)GameplayLog.event(e,"family","DBGCLOCK recognize={} sees={} glass={} los={} dist={} childPos={} eye={} childEye={} awaiting={} yaw={} scale={}",e.life().canRecognize(child),Senses.sees(e,child),GlassSight.glassBetween(e,e.getEyePosition(),child)!=null,e.hasLineOfSight(child),e.distanceTo(child),child.position(),e.getEyePosition(),child.getEyePosition(),child.family().awaitingLanding(),e.getYRot(),child.getBbHeight());
            if(elapsed==20){Performances.play(e, "sad.child_search_start", Facts.of("wait_family"));GameplayLog.event(e,"family","child search clock started child={} limit={}",id,searchLimit());}
            if(elapsed>=searchLimit()&&!o.glass().tracks(child)&&GlassSight.glassBetween(e,e.getEyePosition(),child)==null){
                Bonds.sever(o.level(),e.getUUID(),e,child,"search_abandoned");searching.remove(id);
                Performances.play(e, "sad.search_abandoned", Facts.of(""));BirthStaging.caption(e,"搜寻太久，母油放弃寻找；断亲是双方的，孩子也不再认母油");
                if(o.target()==child&&o.task()==FamilyLife.Task.SEARCH)o.stop();
            }
        }
        searching.keySet().removeIf(id->{var person=data.person(id);return person==null||person.status!=FamilyData.Status.ALIVE||!data.acknowledgesChild(e.getUUID(),id);});
        glassApart.keySet().removeIf(id->{var person=data.person(id);return person==null||person.status!=FamilyData.Status.ALIVE||!data.acknowledgesChild(e.getUUID(),id);});
        childSightings.keySet().removeIf(id->{
            var person=data.person(id);
            if(person==null||!(person.status==FamilyData.Status.DEAD||!data.acknowledgesChild(e.getUUID(),id)))return false;
            sightedAt.remove(id);
            return true;
        });
        FamilyNest.tick(e);
    }
    void save(CompoundTag tag){
        var list=new ListTag();searching.forEach((id,ticks)->{var entry=new CompoundTag();entry.putUUID("Child",id);entry.putInt("Ticks",ticks);list.add(entry);});
        tag.put("ChildSearchClocks",list);tag.putBoolean("EmergencyForaging",desperate);tag.putInt("HungerDecision",hungerDecision);
        var glass=new ListTag();for(var id:glassDismissals){var entry=new CompoundTag();entry.putUUID("Child",id);glass.add(entry);}
        tag.put("GlassSearchDismissals",glass);
        var sightings=new ListTag();
        childSightings.forEach((id,at)->{
            var entry=new CompoundTag();entry.putUUID("Child",id);FamilyData.putPosition(entry,"Seen",at);sightings.add(entry);
        });
        tag.put("ChildSightings",sightings);
        absence.save(tag);
    }
    void load(CompoundTag tag){
        searching.clear();for(var raw:tag.getList("ChildSearchClocks",Tag.TAG_COMPOUND)){var entry=(CompoundTag)raw;if(entry.hasUUID("Child"))searching.put(entry.getUUID("Child"),Math.clamp(entry.getInt("Ticks"),0,14400));}
        glassDismissals.clear();for(var raw:tag.getList("GlassSearchDismissals",Tag.TAG_COMPOUND)){var entry=(CompoundTag)raw;if(entry.hasUUID("Child"))glassDismissals.add(entry.getUUID("Child"));}
        childSightings.clear();
        sightedAt.clear();
        for(var raw:tag.getList("ChildSightings",Tag.TAG_COMPOUND)){
            var entry=(CompoundTag)raw;
            var at=FamilyData.position(entry,"Seen");
            if(entry.hasUUID("Child")&&at!=null){
                var child=entry.getUUID("Child");
                childSightings.remove(child);
                childSightings.put(child,at);
                if(childSightings.size()>CHILD_SIGHTINGS)childSightings.remove(childSightings.keySet().iterator().next());
            }
        }
        desperate=tag.getBoolean("EmergencyForaging");hungerDecision=Math.clamp(tag.getInt("HungerDecision"),0,1200);lost=false;
        absence.load(tag);
    }
}
