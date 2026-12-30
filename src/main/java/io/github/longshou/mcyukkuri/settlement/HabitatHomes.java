package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.social.Departure;

import static io.github.longshou.mcyukkuri.world.SearchBudget.generation;
import static io.github.longshou.mcyukkuri.world.SearchBudget.cancel;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.life.ContestPrizes;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.world.SearchBudget.Lease;
import io.github.longshou.mcyukkuri.world.SearchBudget.Purpose;
import io.github.longshou.mcyukkuri.world.SearchBudget.Result;
import io.github.longshou.mcyukkuri.settlement.HabitatLife.Task;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** Transient home search, excavation and relocation delegated by HabitatLife. */
final class HabitatHomes {
    private final HabitatLife o;
    private static final int SHORTAGE_BASE = 1800, SHORTAGE_PATIENCE = 24;
    /** Transient work; the world retains the dug cells. */
    private Burrowing.Plan dig;
    private int digIndex,digWork,extendWait,roamWait,searchWait,moveWait;
    private boolean noExtension;
    private int shortFoodTicks;
    private long lastDenThreatAt = Long.MIN_VALUE / 2;
    private boolean denFound;
    private String moveNote="";
    private boolean extending;
    private BlockPos roamTarget;
    private BlockPos surfaceNest;
    private BlockPos surfaceSearchAnchor;
    private final Set<BlockPos> refusedSurfaceSites=new HashSet<>();
    private boolean lookedForCover;
    /** Ticks the carried bedding has been bowed down at the surface site (the nest_place beat). */
    private int surfacePlacing;
    /** Retained across interruption so the next attempt resumes the same hollow. */
    private BlockPos resumeMouth;
    private Direction resumeDirection;
    private UUID searchGroup,searchSite;
    private long homeGeneration,relocationGeneration;
    private ResourceKey<Level> homeDimension;
    private BlockPos homeAnchor;
    private boolean homeContext;
    private enum InspectPhase { WALK, SNIFF, WAIT, SCOUT }
    private record HomeResult(Result result, BlockPos inspect) {}
    private BlockPos inspectTarget, inspectOldHome, confrontTarget;
    private final Set<UUID> inspectMovers = new LinkedHashSet<>();
    private InspectPhase inspectPhase = InspectPhase.WALK;
    private int inspectTimer, confrontTimer, confrontAlt;
    private long inspectWaitUntil;
    private boolean inspectWaited;
    /** A home search is intentionally transient: each admission examines one bounded part of the original search. */
    private static final class HomeSearch {
        final ResourceKey<Level> dimension;
        final BlockPos anchor;
        final List<ShelterBlockEntity> cores;
        final Iterator<BlockPos> cells;
        final int need;
        final List<HomeCandidate> candidates=new ArrayList<>();
        final List<BlockPos> inspectLater=new ArrayList<>();
        int core,placement;
        BlockPos pendingCell;
        ShelterPlacement.Plan pendingPlace;
        ShelterBlockEntity triedShared;
        boolean siteChecked,scanned;
        HomeSearch(HabitatHomes owner) {
            dimension=owner.level().dimension();anchor=owner.o.entity().blockPosition().immutable();
            need=owner.o.householdNeed();
            cores=new ArrayList<>(Homes.loadedWithin(owner.level(),anchor.offset(-24,-2,-24),anchor.offset(24,2,24)));
            cores.sort(Comparator.comparingDouble(value->fit(value.capacity(),value.capacity()-value.usedSlots(),need,
                    owner.o.entity().distanceToSqr(Vec3.atBottomCenterOf(value.getBlockPos())))));
            cells=BlockPos.betweenClosed(anchor.offset(-16,-2,-16),anchor.offset(16,2,16)).iterator();
        }
        boolean current(HabitatHomes owner) { return dimension.equals(owner.level().dimension())&&anchor.distSqr(owner.o.entity().blockPosition())<=12*12
                &&need==owner.o.householdNeed(); }
    }
    private record HomeCandidate(ShelterPlacement.Plan plan,double score) {}
    private HomeSearch homeSearch;
    /** The adult mate of this resident, when loaded. */
    private YukkuriEntity mate() {
        var id=o.entity().family().partner();
        return o.entity().family().adult()&&id!=null&&level().getEntity(id) instanceof YukkuriEntity mate&&mate.isAlive()&&mate.family().adult()?mate:null;
    }
    private ShelterBlockEntity untriedSharedHome() {
        var mate=mate();
        if(mate==null)return null;
        var shared=mate.habitat().shelter();
        if(shared==null||shared==homeSearch.triedShared||!shared.owns(mate.getUUID()))return null;
        return o.entity().settlement().allowsSharedHome(shared.getBlockPos())?shared:null;
    }
    /** Only the initiating resident's own move may retain this relocation continuation through homeChosen(). */
    private boolean relocatingSelf;
    private static final class RelocationSearch {
        final BlockPos old;
        final ResourceKey<Level> dimension;
        final ShelterBlockEntity oldCore;
        final int minimum;
        final String deficit;
        final List<ShelterBlockEntity> cores;
        final Iterator<BlockPos> cells;
        ShelterPlacement.Plan best;
        double targetScore=Double.MAX_VALUE;
        int bestCells=Integer.MAX_VALUE,core,mover,moved;
        BlockPos pendingCell;
        ShelterBlockEntity target;
        boolean createdTarget,inspectTarget,verifiedBest;
        final List<UUID> movers;
        final Set<UUID> movedIds=new HashSet<>();
        RelocationSearch(HabitatHomes owner,ShelterBlockEntity value,String deficit) {
            old=owner.o.address();dimension=owner.level().dimension();oldCore=value;this.deficit=deficit;
            minimum=Math.max(deficit.equals("crowded")?value.capacity()+2:0,owner.o.householdNeed()+3);
            cores=new ArrayList<>(Homes.loadedWithin(owner.level(),owner.o.entity().blockPosition().offset(-48,-2,-48),owner.o.entity().blockPosition().offset(48,2,48)));
            int need=owner.o.householdNeed();
            cores.sort(Comparator.comparingDouble(core->fit(core.capacity(),core.capacity(),need,
                    owner.o.entity().distanceToSqr(Vec3.atBottomCenterOf(core.getBlockPos())))+(core.residentIds().isEmpty()?0:25)));
            cells=BlockPos.withinManhattan(old,32,2,32).iterator();
            var original=new ArrayList<YukkuriEntity>();
            for(var member:owner.level().getEntitiesOfClass(YukkuriEntity.class,owner.o.entity().getBoundingBox().inflate(32),
                    y->y.isAlive()&&old.equals(y.habitat().address())&&(value==null||value.owns(y.getUUID()))))original.add(member);
            original.sort(Comparator.comparingInt(member->member==owner.o.entity()?0:member.family().adult()?1:2));
            movers=original.stream().map(YukkuriEntity::getUUID).toList();
        }
    }
    private RelocationSearch relocationSearch;
    private BlockPos relocationHome;
    /** FIND_HOME has finished NOT_FOUND; only the next independent, fixed-cost DIG admission remains. */
    private record DigPending(UUID owner,ResourceKey<Level> dimension,UUID group,UUID site) {}
    private DigPending pendingDig;
    HabitatHomes(HabitatLife o) { this.o=o; }
    void seekHomeNow() { searchWait=0; }
    private ServerLevel level() { return o.level(); }
    void clock() {
        if(roamWait>0)roamWait--;
        if(searchWait>0)searchWait--;
        if(extendWait>0)extendWait--;
        if(moveWait>0)moveWait--;
        var body=o.entity();
        var den=o.handlesLostHome()?o.shelter():null;
        if(den!=null&&body.tickCount%20==0) {
            int patience=shortagePatience();
            shortFoodTicks=body.life().nutrition()<40&&den.food()==0?Math.min(patience,shortFoodTicks+20):0;
            if(body.status().reactions().threat().perceived() instanceof YukkuriEntity predator
                    && predator.profile().dangerToYukkuri()
                    && predator.distanceToSqr(Vec3.atBottomCenterOf(den.entrance()))<16
                    && (predator.predator().pursuing(body)||den.holds(predator))) {
                denFound=true;
                long now=level().getGameTime();
                if(now-lastDenThreatAt>=Migration.SIGHT_REPEAT) {
                    lastDenThreatAt=now;
                    body.settlement().noteDenThreat(den.entrance());
                }
            }
        }
        releaseLostHome();
        if(pendingDig!=null&&(!pendingDig.equals(digContext())||!o.vagrant()
                ||o.entity().life().nutrition()<35||o.entity().life().energy()<30||level().isNight()))cancelVagrantProject();
    }
    boolean vagrantPending() { return pendingDig!=null; }
    private DigPending digContext() {
        var site=SiteLife.of(o.entity());
        return new DigPending(o.entity().getUUID(),o.entity().level().dimension(),o.entity().settlement().groupId(),site==null?null:site.id);
    }
    void cancelVagrantProject() {
        if(pendingDig!=null&&o.entity().level() instanceof ServerLevel level)SearchBudget.cancel(level,o.entity(),Purpose.DIG,0);
        pendingDig=null;
    }
    void debug(CompoundTag tag) { tag.putBoolean("NoExtension",noExtension);tag.putInt("ExtendWait",extendWait);tag.putInt("MoveWait",moveWait);tag.putString("MoveNote",moveNote); }
    int digProgress() { return dig==null||dig.cells().isEmpty()?0:digIndex*100/dig.cells().size(); }
    boolean canDigContinue() { return dig!=null&&EventHooks.canEntityGrief(level(),o.entity())&&!o.entity().life().hasUrgentNeed()&&o.entity().life().nutrition()>=25; }
    boolean canRoamContinue() { return roamTarget!=null&&!o.entity().life().hasUrgentNeed()
            &&ShelterBlock.foundInterior(level(),o.entity().blockPosition())==null&&ShelterBlock.foundInterior(level(),roamTarget)==null; }
    void stop(Task task) {
        if(task==Task.DIG&&dig!=null)GameplayLog.limited(o.entity(),"habitat","dig_interrupted",200,
                "dig interrupted mouth={} extension={} cells={}/{} work={} ticks={} nutrition={} energy={} panic={}",
                dig.mouth(),extending,digIndex,dig.cells().size(),digWork,o.ticks(),o.entity().life().nutrition(),o.entity().life().energy(),o.entity().isPanicking());
        if(o.entity().level() instanceof ServerLevel level) {
            cancelHomeSearch();
            cancelRelocationSearch();
            SearchBudget.cancel(level,o.entity(),Purpose.DIG,0);
        }
        var abandoned=relocationSearch;
        if(abandoned!=null&&abandoned.createdTarget&&abandoned.movedIds.isEmpty()&&currentCore(abandoned.target)&&abandoned.target.residentIds().isEmpty())
            abandoned.target.dismantle();
        if(task!=Task.NONE)pendingDig=null;homeContext=false;homeSearch=null;homeDimension=null;homeAnchor=null;relocationHome=null;relocationSearch=null;
        if(task==Task.DIG){dig=null;digWork=0;}roamTarget=null;
        if(task==Task.SURFACE_NEST){surfaceNest=null;surfacePlacing=0;}
        if(task==Task.INSPECT_DEN){inspectTarget=null;inspectOldHome=null;inspectMovers.clear();inspectPhase=InspectPhase.WALK;inspectTimer=0;inspectWaited=false;inspectWaitUntil=0L;}
        if(task==Task.CONFRONT_SQUATTER){confrontTarget=null;confrontTimer=0;confrontAlt=0;}
    }
    /** A load never resumes a live search cursor or its admission ticket. */
    void resetTransient() {
        if(o.entity().level() instanceof ServerLevel level) {
            SiteLife.clearSettle(o.entity());
            cancelHomeSearch();
            cancelRelocationSearch();
            SearchBudget.cancel(level,o.entity(),Purpose.DIG,0);
        }
        dig=null;digIndex=digWork=0;resumeMouth=null;resumeDirection=null;pendingDig=null;
        homeContext=false;homeSearch=null;homeDimension=null;homeAnchor=null;
        relocationHome=null;relocationSearch=null;relocatingSelf=false;
        surfaceSearchAnchor=null;
        inspectTarget=inspectOldHome=confrontTarget=null;
        inspectMovers.clear();
        inspectPhase=InspectPhase.WALK;inspectTimer=confrontTimer=confrontAlt=0;inspectWaited=false;inspectWaitUntil=0L;
        shortFoodTicks=0;denFound=false;
    }
    void homeChosen(ShelterBlockEntity value) {
        // An independent excavation can be in progress when the life goal finds a real shared home.
        if(dig!=null&&!dig.doorway().equals(value.getBlockPos())) {
            resumeMouth=null;resumeDirection=null;
            o.stop();
            return;
        }
        cancelVagrantProject();
        o.clearDiscoveredTakeover();
        lostTicks=0;
        if(o.entity().level() instanceof ServerLevel level) {
            cancelHomeSearch();
            if(!relocatingSelf)cancelRelocationSearch();
        }
        homeContext=false;homeSearch=null;homeDimension=null;homeAnchor=null;
        if(!relocatingSelf){relocationHome=null;relocationSearch=null;}
    }
    /** Lower is better: enough free cells for the household first, then a size close to what the household needs plus room to grow, then near. */
    private static double fit(int cells,int free,int need,double distanceSqr) {
        return Math.max(0,need+1-free)*40+Math.abs(cells-(need+3))*2+Math.sqrt(distanceSqr)/4;
    }
    /** Recognise a home: a registered one nearby (a roomy-enough one first), else an unregistered cave or hollow that qualifies (see {@link NaturalShelter#survey}). */
    private void ensureHomeContext() {
        var group=o.entity().settlement().groupId();
        var site=SiteLife.of(o.entity());var siteId=site==null?null:site.id;
        boolean current=homeDimension!=null&&homeDimension.equals(level().dimension())&&homeAnchor!=null
                &&homeAnchor.distSqr(o.entity().blockPosition())<=12*12;
        if(!homeContext||!current||!Objects.equals(group,searchGroup)||!Objects.equals(siteId,searchSite)
                ||homeSearch!=null&&!homeSearch.current(this)) {
            if(pendingDig!=null&&!pendingDig.equals(digContext()))cancelVagrantProject();
            cancelHomeSearch();
            homeGeneration=generation();
            searchGroup=group;searchSite=siteId;homeContext=true;homeSearch=null;
            homeDimension=level().dimension();homeAnchor=o.entity().blockPosition().immutable();
        }
    }
    private void cancelHomeSearch() {
        if(homeDimension!=null)cancel(level().getServer(),homeDimension,o.entity(),Purpose.FIND_HOME,homeGeneration);
        else SearchBudget.cancel(level(),o.entity(),Purpose.FIND_HOME,homeGeneration);
    }
    private void cancelRelocationSearch() {
        var search=relocationSearch;
        if(search!=null)cancel(level().getServer(),search.dimension,o.entity(),Purpose.RELOCATE,relocationGeneration);
        else SearchBudget.cancel(level(),o.entity(),Purpose.RELOCATE,relocationGeneration);
    }
    Lease requestHomeSearch() {
        ensureHomeContext();
        return SearchBudget.request(level(),o.entity(),Purpose.FIND_HOME,homeGeneration,SearchBudget.HOME_SEARCH_SLICE);
    }
    Result findHome() { return findHomeInternal(false).result(); }
    private HomeResult findHomeInternal(boolean allowInspect) {
        if(!(o.entity().level() instanceof ServerLevel))return new HomeResult(Result.NOT_FOUND,null);
        ensureHomeContext();
        if(o.roaming()||o.entity().profile().houseBody()||o.entity().profile().dangerToYukkuri()||o.unavailable()) {
            cancelHomeSearch();homeSearch=null;return new HomeResult(Result.NOT_FOUND,null);
        }
        if(homeSearch==null) {
            o.entity().settlement().homeSearchStarted();
            homeSearch=new HomeSearch(this);
        }
        // A planned community gets its allocated homes first. This has its own bounded lease;
        // never nest it under the wider local-cavity search.
        if(!homeSearch.siteChecked&&untriedSharedHome()==null) {
            var site=SiteLife.of(o.entity());
            var settlement=o.entity().settlement();var group=settlement.group();
            boolean arrived=group==null||group.migrateTo==null||settlement.reached(group);
            if(site!=null&&arrived) {
                var result=SiteLife.settle(o.entity(),o,site);
                if(result!=Result.NOT_FOUND)return new HomeResult(result,null);
            }
            homeSearch.siteChecked=true;
        }
        if(homeSearch.pendingPlace!=null) {
            var plan=homeSearch.pendingPlace;
            homeSearch.pendingPlace=null;
            if(SiteAccess.verifyCave(level(),plan,plan.center())) {
                var placed=ShelterPlacement.place(level(),plan);
                if(placed!=null) {
                    if(o.choose(placed.shelter())) {
                        SearchBudget.cancel(level(),o.entity(),Purpose.FIND_HOME,homeGeneration);
                        homeSearch=null;
                        return new HomeResult(Result.FOUND,null);
                    }
                    placed.rollback(level());
                }
            }
            if(homeSearch.placement>=Math.min(4,homeSearch.candidates.size())) {
                var next=nextInspect(homeSearch,allowInspect);
                if(next.result()!=Result.DEFERRED) {
                    SearchBudget.cancel(level(),o.entity(),Purpose.FIND_HOME,homeGeneration);
                    homeSearch=null;
                }
                return next;
            }
            return new HomeResult(Result.DEFERRED,null);
        }
        var lease=requestHomeSearch();
        if(lease==null)return new HomeResult(Result.DEFERRED,null);
        try(lease){return findHomeInternal(lease,allowInspect);}
    }
    Result findHome(Lease lease) { return findHomeInternal(lease,false).result(); }
    private HomeResult findHomeInternal(Lease lease,boolean allowInspect) {
        try(var scope=lease.bind(o.entity())) {
            if(homeSearch==null)homeSearch=new HomeSearch(this);
            var outcome=searchHome(lease,allowInspect);
            if(outcome.result()!=Result.DEFERRED) {
                SearchBudget.cancel(level(),o.entity(),Purpose.FIND_HOME,homeGeneration);
                homeSearch=null;
            }
            return outcome;
        }
    }
    private HomeResult nextInspect(HomeSearch search,boolean allowInspect) {
        if(!allowInspect||search.inspectLater.isEmpty())return new HomeResult(Result.NOT_FOUND,null);
        var pos=search.inspectLater.removeFirst();
        SearchBudget.probe(level());
        if(level().hasChunkAt(pos)&&level().getBlockEntity(pos) instanceof ShelterBlockEntity core
                &&currentCore(core)&&!o.avoidsHome(pos)&&!core.residentIds().isEmpty()
                &&core.canInspectAsEmpty(o.entity())&&o.entity().family().adult()
                &&o.entity().distanceToSqr(Vec3.atBottomCenterOf(core.entrance()))<=24*24)
            return new HomeResult(Result.DEFERRED,pos);
        return new HomeResult(Result.DEFERRED,null);
    }
    private HomeResult searchHome(Lease lease,boolean allowInspect) {
        if(o.roaming()||o.entity().profile().houseBody()||o.entity().profile().dangerToYukkuri()||o.unavailable())
            return new HomeResult(Result.NOT_FOUND,null);
        var search=homeSearch;
        // A mate may have claimed a home since this sliced search began.
        var shared=untriedSharedHome();
        if(shared!=null) {
            search.triedShared=shared;
            SearchBudget.probe(level());
            return new HomeResult(o.choose(shared)?Result.FOUND:Result.DEFERRED,null);
        }
        if(search.core<search.cores.size()) {
            var core=search.cores.get(search.core++);
            SearchBudget.probe(level());
            if(core==search.triedShared||!currentCore(core)||o.avoidsHome(core.getBlockPos()))return new HomeResult(Result.DEFERRED,null);
            boolean wasEmpty=core.residentIds().isEmpty();
            if(o.choose(core)) {
                if(wasEmpty&&o.entity().family().adult()&&o.entity().settlement().group()==null
                        &&HomeClaim.of(o.entity())==null&&core.kind()==ShelterBlock.Kind.BURROW)
                    HomeClaim.declareHome(o.entity(),core.getBlockPos());
                return new HomeResult(Result.FOUND,null);
            }
            if(!wasEmpty&&o.entity().family().adult()&&core.kind()==ShelterBlock.Kind.BURROW
                    &&!core.owns(o.entity().getUUID())&&!DenBarrier.sealed(core)
                    &&o.entity().distanceToSqr(Vec3.atBottomCenterOf(core.entrance()))<=24*24) {
                if(allowInspect&&DenTakeover.isScoundrel(o.entity())&&core.canInspectAsEmpty(o.entity()))
                    return new HomeResult(Result.DEFERRED,core.getBlockPos().immutable());
                search.inspectLater.add(core.getBlockPos().immutable());
            }
            return new HomeResult(Result.DEFERRED,null);
        }
        // A dependent child follows its parents' home; only a grown individual founds a home of its own.
        if(!o.grownEnough()||!EventHooks.canEntityGrief(level(),o.entity()))return new HomeResult(Result.NOT_FOUND,null);
        if(!search.scanned) {
            BlockPos pos=search.pendingCell;
            boolean resumed=pos!=null;
            if(resumed)search.pendingCell=null;
            else {
                int light=0;
                while(search.cells.hasNext()&&light<1445) {
                    pos=search.cells.next().immutable();
                    SearchBudget.probe(level());
                    if(Departure.allowsAddress(o.entity(),pos)&&NaturalShelter.enclosed(level(),pos)) {
                        if(light>0) { search.pendingCell=pos; return new HomeResult(Result.DEFERRED,null); }
                        break;
                    }
                    pos=null; light++;
                }
                if(pos==null&&search.cells.hasNext())return new HomeResult(Result.DEFERRED,null);
            }
            if(pos!=null) {
                // Recheck after a prior light-only slice before using the expensive cavity surveys.
                if(resumed) { SearchBudget.probe(level()); if(!NaturalShelter.enclosed(level(),pos))return new HomeResult(Result.DEFERRED,null); }
                for(var direction:Direction.Plane.HORIZONTAL) {
                    var plan=new ShelterPlacement.Plan(pos,ShelterBlock.Kind.BURROW,direction);
                    if(!ShelterPlacement.canPlace(level(),plan))continue;
                    int cells=plan.beds(level()).size();
                    search.candidates.add(new HomeCandidate(plan,fit(cells,cells,search.need,o.entity().distanceToSqr(Vec3.atBottomCenterOf(pos)))));
                }
                return new HomeResult(Result.DEFERRED,null);
            }
        }
        if(!search.scanned) {
            search.scanned=true;
            search.candidates.sort(Comparator.comparingDouble(HomeCandidate::score));
            return new HomeResult(Result.DEFERRED,null);
        }
        if(search.placement>=Math.min(4,search.candidates.size()))return nextInspect(search,allowInspect);
        var candidate=search.candidates.get(search.placement++);
        SearchBudget.path(o.entity());
        if(!o.entity().life().reachable(candidate.plan().center(),false))return new HomeResult(Result.DEFERRED,null);
        // Verify outside the search lease so full baby/adult round-trip food checks never blow HOME_SEARCH_SLICE.
        search.pendingPlace=candidate.plan();
        return new HomeResult(Result.DEFERRED,null);
    }
    // ---- vagrants: look for a home, scrape one into soft ground, or move on
    /** A grown individual without a home: it recognises one in reach, otherwise digs a hollow into a soil face nearby, otherwise wanders on. */
    boolean vagrantWanted() {
        return o.vagrant()&&!o.entity().settlement().waitingForEvictedKin()&&EventHooks.canEntityGrief(level(),o.entity())
                &&o.entity().life().nutrition()>=35&&o.entity().life().energy()>=30&&!level().isNight();
    }
    /** What a vagrant could set about now. The target is already found by the look; {@code begin} commits it. */
    record VagrantWork(String kind,Object target,Burrowing.Plan dig,SurfaceWork surface,BlockPos roam) {}
    record SurfaceWork(SurfaceSite site,PlantBedding.Site bedding) {}
    private boolean lookShort;
    /** The household look of a vagrant: the next step of its search for an address, or null (read-only apart from the look's own memory). */
    VagrantWork lookVagrant() {
        if(!vagrantWanted()){cancelVagrantProject();return null;}
        if(pendingDig!=null&&!pendingDig.equals(digContext()))cancelVagrantProject();
        // A search for a registered home comes first and is the executor's work (it may place or claim a shelter).
        if(pendingDig==null)return searchWait>0?null:new VagrantWork("find_home",null,null,null,null);
        lookShort=false;
        var dig=lookDig();
        if(dig!=null)return new VagrantWork("dig",dig.mouth(),dig,null,null);
        if(lookShort)return null;
        var surface=lookSurfaceNest();
        if(surface!=null)return new VagrantWork("surface_nest",surface.site().pos(),null,surface,null);
        if(lookShort)return null;
        var roam=roamWait<=0?lookRoam():null;
        pendingDig=null;searchWait=100;
        return roam==null?null:new VagrantWork("roam",roam,null,null,roam);
    }
    boolean beginVagrant(VagrantWork work) {
        if(!vagrantWanted())return false;
        if(work.kind().equals("find_home")){o.task(Task.FIND_HOME);o.resetTicks();return true;}
        pendingDig=null;searchWait=100;
        return switch(work.kind()) {
            case "dig" -> beginDig(work.dig());
            case "surface_nest" -> beginSurfaceNest(work.surface());
            default -> beginRoam(work.roam());
        };
    }
    /** The executor's slices of the registered-home search; a negative end leaves the dig to the next look. */
    void tickFindHome() {
        if(!vagrantWanted()){o.stop();return;}
        var outcome=findHomeInternal(true);
        if(outcome.result()==Result.FOUND){o.stop();return;}
        if(outcome.inspect()!=null) {
            if(beginInspect(outcome.inspect(),null,List.of()))return;
        }
        if(outcome.result()==Result.DEFERRED)return;
        o.stop();
        if(outcome.result()==Result.NOT_FOUND)pendingDig=digContext();
    }

    record SurfaceSite(BlockPos pos, HomesteadScore.Roof roof, double score) {
        boolean covered() { return roof != HomesteadScore.Roof.NONE; }
    }

    /** Evaluate a 2x2 surface patch using the shared {@link HomesteadScore} rules. */
    private HomesteadScore.Site evaluateSurface(BlockPos origin) {
        var around = o.entity().blockPosition();
        var roof = ShelterPlacement.surfaceRoof(level(), origin);
        int windBanks = 0;
        if (roof != HomesteadScore.Roof.NONE) {
            for (var dir : Direction.Plane.HORIZONTAL) {
                int bx = origin.getX() + (dir == Direction.EAST ? 2 : dir == Direction.WEST ? -1 : 0);
                int bz = origin.getZ() + (dir == Direction.SOUTH ? 2 : dir == Direction.NORTH ? -1 : 0);
                var wall = new BlockPos(bx, origin.getY(), bz);
                if (level().hasChunkAt(wall) && NaturalShelter.earth(level(), wall)) windBanks++;
            }
        }
        int waterDist = 5;
        boolean drinkWaterNear = false;
        if (roof != HomesteadScore.Roof.NONE) {
            for (var p : BlockPos.betweenClosed(origin.offset(-12, -2, -12), origin.offset(13, 2, 13))) {
                if (!level().hasChunkAt(p) || !level().getFluidState(p).is(FluidTags.WATER)) continue;
                int d = (int)Math.max(Math.abs(p.getX() - origin.getX()), Math.abs(p.getZ() - origin.getZ()));
                waterDist = Math.min(waterDist, d);
                drinkWaterNear = true;
                if (waterDist <= 1) break;
            }
        }
        int foodNear = 0;
        if (roof != HomesteadScore.Roof.NONE) {
            var diet = o.entity().profile().diet();
            boolean amphibious = o.entity().profile().amphibious();
            for (var p : BlockPos.betweenClosed(origin.offset(-10, -2, -10), origin.offset(11, 2, 11))) {
                if (!level().hasChunkAt(p)) continue;
                var st = level().getBlockState(p);
                if (amphibious ? diet.grows(level(), p) : Grazing.edible(st) || st.is(Blocks.SWEET_BERRY_BUSH)) {
                    if (++foodNear >= 8) break;
                }
            }
        }
        double otherFamilyDist = 64.0;
        for (var core : Homes.loadedWithin(level(), origin.offset(-20, -4, -20), origin.offset(21, 4, 21))) {
            if (core.residentIds().isEmpty()) continue;
            otherFamilyDist = Math.min(otherFamilyDist, Math.sqrt(core.getBlockPos().distSqr(origin)));
        }
        return new HomesteadScore.Site(roof, true, windBanks, waterDist, drinkWaterNear, foodNear,
                otherFamilyDist, Math.sqrt(around.distSqr(origin)));
    }

    /** The covered site a vagrant would lay a bed on and the bedding it would gather; never open meadow. */
    private SurfaceWork lookSurfaceNest() {
        var entity = o.entity();
        if (entity.family().carry().mouthBusy() || !o.carrying().isEmpty() && !HabitatLife.nestBedding(o.carrying())) return null;
        var around = entity.blockPosition();
        // Interruptions can resume the errand. A refused site stays retired until the search moves to new ground.
        if (surfaceSearchAnchor == null || !around.closerThan(surfaceSearchAnchor, SURFACE_SEARCH)) {
            surfaceSearchAnchor = around;
            refusedSurfaceSites.clear();
            lookedForCover = false;
        }
        var sites = new ArrayList<SurfaceSite>();
        for (var pos : BlockPos.betweenClosed(around.offset(-SURFACE_SEARCH, -2, -SURFACE_SEARCH), around.offset(SURFACE_SEARCH, 2, SURFACE_SEARCH))) {
            if (!refusedSurfaceSites.contains(pos) && Departure.allowsAddress(entity, pos) && ShelterPlacement.surfaceGround(level(), pos)) {
                var eval = evaluateSurface(pos);
                if (!HomesteadScore.acceptableHome(eval)) continue;
                sites.add(new SurfaceSite(pos.immutable(), eval.roof(), HomesteadScore.score(eval, entity.profile().amphibious())));
            }
        }
        // Solid roof (windfall/rock ledge) beats leaf canopy; wind banks, food and spacing from other families all count.
        sites.sort(Comparator.comparingDouble(SurfaceSite::score).reversed());
        int routes = 0;
        for (var site : sites) {
            if (routes == 8) break;
            var pos = site.pos();
            if (!ShelterPlacement.surfacePreservesHomes(level(), pos)) continue;
            routes++;
            if (!entity.life().reachable(pos.south(2), false)) continue;
            PlantBedding.Site bedding = null;
            if (o.carrying().isEmpty()) {
                bedding = o.lookSurfaceBedding(pos);
                if (bedding == null) {
                    if (o.surfaceBeddingDeferred()) { o.retrySearch(); lookShort = true; return null; }
                    continue;
                }
            }
            return new SurfaceWork(site, bedding);
        }
        // No cave, no bank and no roofed cover in reach: look round once before roaming toward shelter (never build in the open).
        if (!lookedForCover) {
            lookedForCover = Performances.play(entity, "fear.no_cover_look",
                    Facts.of("mood_bad_no_cover").band(entity.mind().stage() == MindLife.Stage.CALM ? "calm" : "distressed"));
        }
        return null;
    }

    private boolean beginSurfaceNest(SurfaceWork work) {
        var entity = o.entity();
        var pos = work.site().pos();
        if (work.bedding() != null && !o.beginBedding(work.bedding())) return false;
        surfaceNest = pos;
        surfacePlacing = 0;
        boolean covered = work.site().covered();
        o.task(Task.SURFACE_NEST);
        o.resetTicks();
        // No cave, no soil face and no cover in reach: it looks round for a hollow it cannot find before settling for the open.
        if (!covered && !lookedForCover) {
            lookedForCover = Performances.play(entity, "fear.no_cover_look",
                    Facts.of("mood_bad_no_cover").band(entity.mind().stage() == MindLife.Stage.CALM ? "calm" : "distressed"));
        }
        GameplayLog.event(entity, "settlement", "surface nest begin site={} covered={} reason={}", pos, covered,
                covered ? "no_cave_or_soil_face" : "no_cave_soil_face_or_cover");
        return true;
    }

    boolean canBuildSurfaceNest() {
        return EventHooks.canEntityGrief(level(), o.entity());
    }

    /** The surface nest errand as the body shows it: gathering, carrying the bedding, then setting it down at the site. */
    String surfaceNestActivity(PlantBedding plants) {
        if (o.carrying().isEmpty()) return plants.harvesting() ? Behaviors.NEST_HARVEST : Behaviors.NEST_GATHER;
        return surfacePlacing > 0 ? Behaviors.NEST_PLACE : Behaviors.NEST_CARRY;
    }

    void tickSurfaceNest(PlantBedding plants) {
        // The look round for a hollow plays out before it sets off for bedding.
        if (o.entity().hasReaction()) return;
        if (o.carrying().isEmpty()) {
            var gathered = plants.tick();
            // Carrying it to the site is a leg of its own, with the same time allowance as the gathering.
            if (!gathered.isEmpty()) { o.carry(gathered); o.resetTicks(); }
            else if (!plants.active()) refuseSurfaceNest("bedding_unavailable");
            return;
        }
        var pos = surfaceNest;
        // It stands squarely in the cell before the bed's low edge: the loose arrival of a plain approach could leave its body
        // over the 2x2 footprint, and a bed is never laid under a body.
        var stand = Vec3.atBottomCenterOf(pos.south(2));
        var walked = SurfaceApproach.walkResult(o.entity(), stand, null, .65);
        if (walked == SurfaceApproach.Result.BLOCKED) {
            refuseSurfaceNest("no_route");
            return;
        }
        if (walked != SurfaceApproach.Result.ARRIVED) { surfacePlacing = 0; return; }
        if (!SurfaceApproach.at(o.entity(), stand)) {
            refuseSurfaceNest("stand_obstructed");
            return;
        }
        if (surfacePlacing == 0 && !ShelterPlacement.surfaceClear(level(), pos)) {
            refuseSurfaceNest("site_blocked");
            return;
        }
        SurfaceApproach.face(o.entity(), SurfaceApproach.yaw(o.entity().position(), new Vec3(pos.getX() + 1, pos.getY(), pos.getZ() + 1)));
        // One bow of nest_place sets the carried bedding down; the nest exists from the end of that bow.
        if (++surfacePlacing < ClipMarkers.of(Behaviors.NEST_PLACE).length()) return;
        if (!ShelterPlacement.placeSurfaceNest(level(), pos)) {
            refuseSurfaceNest("site_blocked");
            return;
        }
        if (!o.entity().life().assignHome(GlobalPos.of(level().dimension(), pos))) {
            ShelterPlacement.removeSurfaceNest(level(), pos);
            refuseSurfaceNest("claim_refused");
            return;
        }
        var material = o.useCarriedPortion().getItem();
        GameplayLog.event(o.entity(), "settlement", "surface nest built home={} consumed item={} count=1", pos, material);
        surfaceSearchAnchor = null;
        // assignHome releases HabitatLife and stops this errand.
    }

    private void refuseSurfaceNest(String reason) {
        refusedSurfaceSites.add(surfaceNest);
        GameplayLog.limited(o.entity(), "settlement", reason, 200, "surface nest not laid reason={} site={}", reason, surfaceNest);
        o.stop();
    }
    /** Soil faces a vagrant looks over for a new hollow: the reach it knows homes in (HomeSearch takes registered homes from
     *  24 blocks). Its sliced home search runs while it strolls on (a vagrant roams about 21 blocks), so a mound next to where
     *  it began is still in sight when the search ends. */
    private static final int DIG_SEARCH=24;
    /** Route tests one dig choice spends, best plan first; nearby faces of one mound share their route, so a few decide it. */
    private static final int DIG_ROUTES=4;
    /** Ground a surface nest may go on around the vagrant: reaches nearby windfalls, ledges and tree canopies. */
    private static final int SURFACE_SEARCH=12;
    /** Cells the household wants in a new hollow: a nest and a store for the first, two more for everyone else. */
    private int wantedCells() { return Math.min(NaturalShelter.MAX_CELLS-2,4+2*o.householdNeed()); }
    /** A digger already at the working face needs the stand until the block comes loose. */
    private boolean digStandTaken(BlockPos stand) {
        var worker = Encounter.standingOccupant(o.entity(), Vec3.atBottomCenterOf(stand));
        return worker != null && Behaviors.SHELTER_DIG.equals(worker.habitat().activity()) && Senses.sees(o.entity(), worker);
    }
    /** The hollow a vagrant would dig (a retained one first), read-only apart from the search budget it spends. */
    private Burrowing.Plan lookDig() {
        if(!SearchBudget.take(level(),o.entity(),Purpose.DIG)){lookShort=true;o.retrySearch();return null;}
        int want=wantedCells();
        Burrowing.Plan best=null;
        if(resumeMouth!=null) {
            var again=Burrowing.plan(level(),resumeMouth,resumeDirection,want);
            if(again!=null&&!digStandTaken(resumeMouth)&&o.entity().life().reachable(resumeMouth,false))return again;
        }
        // Plan with block checks first. One entrance uses one route test even if it has more than one dig direction.
        var origin=o.entity().blockPosition();
        var faces=Burrowing.faces(level(),origin,DIG_SEARCH);
        var plans=new ArrayList<Burrowing.Plan>();
        for(var face:faces) {
            if(!Departure.allowsAddress(o.entity(),face))continue;
            Burrowing.Plan atFace=null;
            for(var direction:Direction.Plane.HORIZONTAL) {
                if(!Burrowing.soft(level(),face.relative(direction)))continue;
                var plan=Burrowing.plan(level(),face,direction,want);
                if(plan!=null&&(atFace==null||plan.cells().size()>atFace.cells().size()))atFace=plan;
            }
            if(atFace!=null&&!digStandTaken(face))plans.add(atFace);
        }
        plans.sort(Comparator.comparingDouble((Burrowing.Plan plan) -> {
            double spacing = 0;
            for (var core : Homes.loadedWithin(level(), plan.doorway().offset(-16, -4, -16), plan.doorway().offset(16, 4, 16))) {
                if (!core.residentIds().isEmpty() && core.getBlockPos().distSqr(plan.doorway()) < 144) spacing += 30;
            }
            double food = nearbyFood(plan.mouth()) ? -10 : 0;
            return Math.sqrt(plan.mouth().distSqr(origin)) - plan.cells().size() * 6 + spacing + food;
        }));
        int routes=Math.min(DIG_ROUTES,plans.size());
        for(int i=0;i<routes&&best==null;i++)if(o.entity().life().reachable(plans.get(i).mouth(),false))best=plans.get(i);
        if(best==null) {
            GameplayLog.limited(o.entity(),"habitat","dig_none",1200,"dig search found no hollow radius={} faces={} plans={} routesTested={}",
                    DIG_SEARCH,faces.size(),plans.size(),routes);
            return null;
        }
        return best;
    }
    private boolean beginDig(Burrowing.Plan plan) {
        boolean resumed=plan.mouth().equals(resumeMouth);
        resumeMouth=plan.mouth();resumeDirection=plan.dig();
        dig=plan;extending=false;digIndex=0;digWork=0;o.task(Task.DIG);o.resetTicks();
        if(resumed)GameplayLog.limited(o.entity(),"habitat","dig_start",200,"dig resumed mouth={} cells={}",dig.mouth(),dig.cells().size());
        else GameplayLog.event(o.entity(),"habitat","dig begin mouth={} cells={}",dig.mouth(),dig.cells().size());
        return true;
    }
    boolean extensionWanted(ShelterBlockEntity value) {
        if(extendWait>0)return false;
        return o.entity().family().adult()&&value.owns(o.entity().getUUID())&&value.usable(o.entity())&&value.crowded()&&!level().isNight()
                &&EventHooks.canEntityGrief(level(),o.entity())&&o.entity().life().nutrition()>=50&&o.entity().life().energy()>=40&&!o.entity().life().needsFood()
                &&!o.entity().independence().householdOuting()&&o.carrying().isEmpty()&&!o.hasNestProject();
    }
    /** The family has outgrown the cave: scrape one more cell out of the wall, away from the doorway. */
    /** Read-only apart from the look's own memory: the cell the family would scrape out next, or null (and a long pause). */
    Burrowing.Plan lookExtension(ShelterBlockEntity value) {
        var plan=Burrowing.extension(level(),value);
        noExtension=plan==null;
        if(plan==null)extendWait=2400;
        return plan;
    }
    boolean startExtension(ShelterBlockEntity value,Burrowing.Plan plan) {
        extendWait=2400;
        dig=plan;extending=true;digIndex=0;digWork=0;o.task(Task.DIG);o.resetTicks();
        GameplayLog.event(o.entity(),"habitat","dig extension home={} cells={}",value.getBlockPos(),dig.cells().size());return true;
    }
    // ---- moving the household to a bigger home
    boolean relocationPending() { return relocationSearch!=null; }
    private int shortagePatience() { return SHORTAGE_BASE+SHORTAGE_PATIENCE*o.entity().life().personality().selfControl(); }
    boolean relocationWanted(ShelterBlockEntity value) { return moveWait==0&&relocationHeld(value); }
    /** Whether the household still has the need and the means to move (the pause after a move or a failure not counted). */
    boolean relocationHeld(ShelterBlockEntity value) {
        if(!o.handlesLostHome()||o.unavailable()||!o.entity().family().adult()
                ||o.entity().mind().feeling().mourning()||o.entity().life().hasUrgentNonFoodNeed()
                || !o.carrying().isEmpty()||o.hasNestProject())return false;
        var mate=mate();
        if(mate!=null&&mate.habitat().relocating())return false;
        return deficit(value)!=null;
    }
    private boolean usesLocalScarcityRelocation() {
        var group=o.entity().settlement().group();
        return o.entity().profile().aquatic()||group!=null&&!Migration.isSimple(group);
    }
    private String deficit(ShelterBlockEntity value) {
        if(value==null||!value.owns(o.entity().getUUID()))return o.displacedAtHome(value)?null:"destroyed";
        if(value.flooded())return "flooded";
        if(!value.sound())return "destroyed";
        if(value.moisture()>=75)return "leaking";
        if(usesLocalScarcityRelocation()) {
            if(denFound)return "predator_at_den";
            if(shortFoodTicks>=shortagePatience())return "food_shortage";
        }
        return noExtension&&value.crowded()&&!level().isNight()?"crowded":null;
    }
    void addressChanged() {
        shortFoodTicks=0;denFound=false;noExtension=false;
    }
    /** The household look: a search for a better home begins. This is memory only; the search reads the world and changes nothing. */
    void lookRelocation(ShelterBlockEntity old) {
        if(relocationSearch!=null)return;
        cancelRelocationSearch();
        relocationHome=o.address();relocationGeneration=generation();
        relocationSearch=new RelocationSearch(this,old,deficit(old));
    }
    /** The search has found the destination the household could move to. */
    boolean relocationFound() { return relocationSearch!=null&&(relocationSearch.target!=null||relocationSearch.best!=null); }
    BlockPos relocationTarget() {
        var search=relocationSearch;
        return search.target!=null?search.target.getBlockPos():search.best.center();
    }
    /** Clock: one slice of the read-only search for a destination (nothing is placed and nobody is assigned). */
    void searchRelocation() {
        if(relocationSearch==null||relocationFound())return;
        var lease=SearchBudget.request(level(),o.entity(),Purpose.RELOCATE,relocationGeneration,SearchBudget.RELOCATION_SEARCH_SLICE);
        if(lease==null){moveWait=20;o.retrySearch();return;}
        try(lease;var scope=lease.bind(o.entity())) { scan(); }
    }
    private void scan() {
        var search=relocationSearch;
        // A missing core is a real starting condition. A subsequent replacement still ends this search.
        if(!sourceCurrent(search)){abandonRelocation(search,"source_changed");return;}
        if(search.core<search.cores.size()) {
            var core=search.cores.get(search.core++);
            SearchBudget.probe(level());
            if(!currentCore(core))return;
            if(!core.getBlockPos().equals(search.old)&&core.kind()==ShelterBlock.Kind.BURROW
                    &&core.sound()&&!core.leaking()&&core.capacity()>=search.minimum
                    &&!o.avoidsHome(core.getBlockPos())
                    &&(!search.deficit.equals("food_shortage") || nearbyFood(core.entrance()))
                    &&(!search.deficit.equals("predator_at_den") || core.getBlockPos().distSqr(search.old)>=144)
                    &&routeFromGround(o.entity(),core.entrance())) {
                boolean vacant=core.residentIds().isEmpty();
                boolean inspectable=!vacant&&core.canInspectAsEmpty(o.entity())&&o.entity().family().adult();
                if(vacant||inspectable&&(search.target==null||search.inspectTarget)) {
                    // The same fit as a home search: room for the household, a size close to its need, then the nearer one.
                    double score=fit(core.capacity(),core.capacity(),o.householdNeed(),o.entity().distanceToSqr(Vec3.atBottomCenterOf(core.getBlockPos())));
                    if(!vacant)score+=25;
                    if(vacant&&search.inspectTarget||score<search.targetScore){search.target=core;search.targetScore=score;search.inspectTarget=!vacant;}
                }
            }
            return;
        }
        if((search.target==null||search.inspectTarget)&&search.best==null&&(search.cells.hasNext()||search.pendingCell!=null)) {
            BlockPos pos=search.pendingCell;
            boolean resumed=pos!=null;
            if(resumed)search.pendingCell=null;
            else {
                int light=0;
                while(search.cells.hasNext()&&light<1445) {
                    pos=search.cells.next().immutable();
                    SearchBudget.probe(level());
                    if(level().hasChunkAt(pos)&&NaturalShelter.enclosed(level(),pos)) {
                        if(light>0) { search.pendingCell=pos; return; }
                        break;
                    }
                    pos=null; light++;
                }
                if(pos==null&&search.cells.hasNext())return;
            }
            if(pos!=null) {
                if(resumed) { SearchBudget.probe(level()); if(!level().hasChunkAt(pos)||!NaturalShelter.enclosed(level(),pos))return; }
                if(!EventHooks.canEntityGrief(level(),o.entity())){abandonRelocation(search,"placement_denied");return;}
                if(search.deficit.equals("food_shortage")&&!nearbyFood(pos)
                        ||search.deficit.equals("predator_at_den")&&pos.distSqr(search.old)<144)return;
                for(var direction:Direction.Plane.HORIZONTAL) {
                    var candidate=new ShelterPlacement.Plan(pos,ShelterBlock.Kind.BURROW,direction);
                    if(!ShelterPlacement.canPlace(level(),candidate))continue;
                    int size=candidate.beds(level()).size();
                    if(size>=search.minimum&&size<search.bestCells) {
                        SearchBudget.path(o.entity());
                        if(routeFromGround(o.entity(),pos)) {
                            search.best=candidate;search.bestCells=size;
                            if(search.inspectTarget&&EmptyNestBalance.preferOwnSiteOverInspect(DenTakeover.isScoundrel(o.entity()),true)) {
                                search.target=null;
                                search.inspectTarget=false;
                            }
                        }
                    }
                }
                return;
            }
        }
        if(search.target==null&&search.best==null)abandonRelocation(search,"no_destination");
    }
    /** Executor: the household sets about the move to the destination the look found. */
    boolean beginRelocation() {
        var search=relocationSearch;
        if(search.inspectTarget&&search.target!=null&&!search.target.residentIds().isEmpty()) {
            var targetPos=search.target.getBlockPos().immutable();
            var oldPos=search.old.immutable();
            var movers=List.copyOf(search.movers);
            cancelRelocationSearch();relocationSearch=null;relocationHome=null;
            return beginInspect(targetPos,oldPos,movers);
        }
        GameplayLog.event(o.entity(),"habitat","relocate begin home={} movers={} requiredCells={} reason={}",
                relocationHome,search.movers.size(),search.minimum,search.deficit);
        o.task(Task.RELOCATE_ASSIGN);o.resetTicks();
        return true;
    }
    /** Executor: one slice of the move (placing the burrow, assigning one mover); false once it is done or has ended. */
    boolean tickRelocationAssign() {
        if(relocationSearch==null)return false;
        if(relocationSearch.target==null&&relocationSearch.best!=null&&!relocationSearch.verifiedBest) {
            if(!level().hasChunkAt(relocationSearch.best.center())){abandonRelocation(relocationSearch,"destination_unloaded");return false;}
            if(!SiteAccess.verifyCave(level(),relocationSearch.best,relocationSearch.best.center())){abandonRelocation(relocationSearch,"no_outdoor_exit");return false;}
            relocationSearch.verifiedBest=true;
        }
        var lease=SearchBudget.request(level(),o.entity(),Purpose.RELOCATE,relocationGeneration,SearchBudget.RELOCATION_SEARCH_SLICE);
        if(lease==null)return true;
        try(lease;var scope=lease.bind(o.entity())) { return assign(lease); }
    }
    private boolean assign(Lease lease) {
        var search=relocationSearch;
        if(!sourceCurrent(search)){abandonRelocation(search,"source_changed");return false;}
        if(search.target==null) {
            if(!level().hasChunkAt(search.best.center())){abandonRelocation(search,"destination_unloaded");return false;}
            var placed=ShelterPlacement.place(level(),search.best);
            if(placed==null){abandonRelocation(search,"placement_failed");return false;}
            search.target=placed.shelter();
            search.createdTarget=true;
            if(!usableRelocationTarget(search)) { placed.rollback(level());abandonRelocation(search,"destination_unusable");return false; }
        }
        // Before the first arrival this requires a vacant, sound burrow large enough for the
        // whole household. On every later slice it admits only residents moved by this operation.
        if(!usableRelocationTarget(search)){abandonRelocation(search,"destination_changed");return false;}
        if(search.mover<search.movers.size()) {
            var id=search.movers.get(search.mover++);
            if(level().getEntity(id) instanceof YukkuriEntity mover&&mover.isAlive()&&mover.distanceToSqr(o.entity())<=32*32
                    &&search.old.equals(mover.habitat().address())) {
                boolean carried=mover.isPassenger()&&mover.getVehicle() instanceof YukkuriEntity carrier
                        &&search.movedIds.contains(carrier.getUUID());
                boolean needsCarry=!mover.family().adult()&&mover.childhood().shouldStayWithParents();
                boolean sealed=search.oldCore!=null&&DenBarrier.sealed(search.oldCore);
                if(!carried&&!needsCarry&&!sealed&&!routeFromGround(mover,search.target.entrance()))
                    return true;
                mover.life().trustRoutes(true);
                boolean self=mover==o.entity();
                if(self)relocatingSelf=true;
                try(var nested=lease.bind(mover)){
                    if(usableRelocationTarget(search)&&mover.habitat().choose(search.target)) {
                        search.moved++;search.movedIds.add(id);
                    }
                }
                finally{if(self)relocatingSelf=false;mover.life().trustRoutes(false);}
            }
            return true;
        }
        if(!search.movedIds.contains(o.entity().getUUID())){abandonRelocation(search,"initiator_could_not_move");return false;}
        for(var id:search.movedIds)if(level().getEntity(id) instanceof YukkuriEntity mover
                &&(mover.family().adult()||!mover.childhood().shouldStayWithParents()))
            mover.habitat().startRelocationTravel(search.target.bed(id));
        return false;
    }
    boolean travelContinues() {
        var target=o.shelter();
        return target!=null&&target.sound()&&target.owns(o.entity().getUUID());
    }
    void tickRelocationTravel() {
        var body=o.entity();
        var target=o.shelter();
        var carry=body.family().carry();
        if(o.ticks()==1)carry.startFlight("relocation",null);
        if(carry.tickFlight(null))return;
        var result=o.relocate(o.targetBlock(),target);
        if(result==IntentRunner.Result.DONE) {
            GameplayLog.event(body,"habitat","relocate arrived home={} bed={}",target.getBlockPos(),o.targetBlock());
            if(relocationSearch!=null) {
                HomeClaim.declareHome(body,target.getBlockPos());
                finishRelocation(relocationSearch);
            }
            o.stop();
        } else if(result!=IntentRunner.Result.RUNNING) {
            if(relocationSearch!=null)abandonRelocation(relocationSearch,"destination_route_lost");
            o.stop();
        }
    }
    /** A body standing in the waterlogged den walks out by its dry doorway first, so the flooded cell it stands in does not decide the search. */
    private boolean routeFromGround(YukkuriEntity body, BlockPos target) {
        if(routeFrom(body,body.blockPosition(),target))return true;
        var den=relocationSearch==null?null:relocationSearch.oldCore;
        return den!=null&&den.holds(body)&&routeFrom(body,den.entrance(),target);
    }
    private static boolean routeFrom(YukkuriEntity body, BlockPos here, BlockPos target) {
        for(int down=0;down<=2;down++) {
            var floor=here.below(down);
            if(body.life().dryStand(floor))return body.life().dryRouteFrom(floor,Set.of(target));
        }
        return false;
    }
    private Result finishRelocation(RelocationSearch search) {
        moveNote="target="+search.target.getBlockPos().toShortString()+" movers="+search.movers.size()+" moved="+search.moved;
        GameplayLog.event(o.entity(),"habitat","relocate end source={} destination={} movers={} moved={}",
                search.old,search.target.getBlockPos(),search.movers.size(),search.moved);
        if(search.moved==0&&search.createdTarget&&search.target.residentIds().isEmpty())search.target.dismantle();
        boolean moved=search.moved>0; if(moved)lostTicks=0; relocationSearch=null;relocationHome=null;moveWait=moved?6000:1200;
        return Result.of(moved);
    }
    private boolean currentCore(ShelterBlockEntity core) {
        return core!=null&&!core.isRemoved()&&level().hasChunkAt(core.getBlockPos())&&level().getBlockEntity(core.getBlockPos())==core;
    }
    private boolean sourceCurrent(RelocationSearch search) {
        if(!search.dimension.equals(level().dimension())||!level().hasChunkAt(search.old))return false;
        if(search.movedIds.contains(o.entity().getUUID()))return search.target!=null&&currentCore(search.target)
                &&search.target.owns(o.entity().getUUID())&&o.shelter()==search.target;
        return search.old.equals(o.address())&&o.shelter()==search.oldCore;
    }
    private boolean usableRelocationTarget(RelocationSearch search) {
        var target=search.target;
        return currentCore(target)&&target.kind()==ShelterBlock.Kind.BURROW&&target.sound()&&target.capacity()>=search.minimum
                &&target.residentIds().stream().allMatch(id->search.movedIds.contains(id)
                    || !search.movedIds.isEmpty()&&target.related(o.entity().getUUID(),id));
    }
    private boolean nearbyFood(BlockPos at) {
        for(var cell:BlockPos.betweenClosed(at.offset(-5,-1,-5),at.offset(5,1,5))) {
            if(!level().hasChunkAt(cell))continue;
            var plant=Grazing.yield(level().getBlockState(cell));
            if(!plant.isEmpty()&&o.entity().life().acceptsFood(plant)||Grazing.cropAt(o.entity(),cell))return true;
        }
        return false;
    }
    private Result abandonRelocation(RelocationSearch search,String reason) {
        GameplayLog.limited(o.entity(),"habitat","relocate_failed",200,"relocate failed reason={} source={} destination={} movers={} moved={}",
                reason,search.old,search.target==null?null:search.target.getBlockPos(),search.movers.size(),search.moved);
        if(search.createdTarget&&search.movedIds.isEmpty()&&currentCore(search.target)&&search.target.residentIds().isEmpty())search.target.dismantle();
        cancelRelocationSearch();relocationSearch=null;relocationHome=null;moveWait=1200;
        return Result.NOT_FOUND;
    }
    /** How long a member lets a destroyed or flooded home stand in its memory before it gives the address up (longer than a household's pause between searches). */
    private static final int LOST_HOME_PATIENCE=1500;
    private int lostTicks;
    /** Whether this member's own address is a destroyed or flooded home nobody in its household is still moving out of. */
    private boolean homeLost() {
        if(o.address()==null||o.unavailable())return false;
        var why=deficit(o.shelter());
        return why!=null&&(why.equals("destroyed")||why.equals("flooded"));
    }
    private boolean householdRelocating() {
        var mate=mate();
        if(mate!=null&&mate.habitat().relocating())return true;
        var family=o.entity().family();
        for(var id:new UUID[]{family.mother(),family.father()})
            if(id!=null&&level().getEntity(id) instanceof YukkuriEntity parent&&parent.isAlive()&&parent.habitat().relocating())return true;
        return false;
    }
    /** Each member lets go of a lost home by its own decision, accumulating patience across intermittent failed searches. */
    private void releaseLostHome() {
        if(!o.handlesLostHome()||o.address()==null){lostTicks=0;return;}
        if(o.unavailable())return;
        if(!homeLost()){lostTicks=0;return;}
        lostTicks++;
        if(lostTicks<LOST_HOME_PATIENCE||relocationSearch!=null||householdRelocating())return;
        lostTicks=0;
        GameplayLog.limited(o.entity(),"habitat","lost_home_released",1200,"lost home released address={}",o.address());
        o.release();
        o.entity().life().releaseHome();
    }
    void tickDig() {
        while(digIndex<dig.cells().size()&&Burrowing.cleared(level(),dig.cells().get(digIndex))) {
            digIndex++;
            digWork=0;
        }
        if(digIndex>=dig.cells().size()){finishDig();return;}
        var cell=dig.cells().get(digIndex);
        if(!Burrowing.soft(level(),cell)){
            GameplayLog.limited(o.entity(),"habitat","dig_blocked",200,"dig blocked reason=hard_block cell={} mouth={}",cell,dig.mouth());
            o.stop();return;
        }
        var from=dig.reach(cell);
        if(digWork==0&&digStandTaken(from)) {
            GameplayLog.event(o.entity(),"habitat","dig stand occupied stand={} cell={}",from,cell);
            resumeMouth=null;resumeDirection=null;
            o.stop();return;
        }
        if(!o.approach(from))return;
        var state=level().getBlockState(cell);
        // An upper-layer cell is overhead: it faces on into the hollow rather than a yaw read off a few centimetres.
        var toward=cell.getX()==from.getX()&&cell.getZ()==from.getZ()?cell.relative(dig.dig()):cell;
        SurfaceApproach.face(o.entity(),SurfaceApproach.yaw(o.entity().position(),Vec3.atCenterOf(toward)));
        digWork++;
        // The soil comes loose on the shelter_dig clip's scrape, on the same behaviour clock the body plays it by.
        var clip=ClipMarkers.of(Behaviors.SHELTER_DIG);
        if((level().getGameTime()-o.entity().getBehaviorStartTick())%clip.length()==clip.ticks("scrape",0)) {
            level().sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,state),
                    cell.getX()+.5,cell.getY()+.3,cell.getZ()+.5,6,.25,.15,.25,.02);
            level().playSound(null,cell,state.getSoundType().getHitSound(),SoundSource.BLOCKS,.6f,.8f);
        }
        if(digWork<Burrowing.digTicks(state))return;
        level().destroyBlock(cell,false,o.entity());
        o.entity().life().spendEnergy(1.2f);o.entity().life().spendNutrition(.35f);
        digIndex++;digWork=0;o.resetTicks();
    }
    /** All planned cells are open: the hollow is recognised as a home (or the cave's survey is refreshed after an extension). */
    private void finishDig() {
        var plan=dig;boolean wasExtending=extending;
        dig=null;resumeMouth=null;resumeDirection=null;
        // The hollow may have been recognised as a home while the last cells were still being dug: bring its layout up to date.
        if(!wasExtending&&level().getBlockEntity(plan.doorway()) instanceof ShelterBlockEntity early&&!early.isRemoved()) {
            early.refreshSite(NaturalShelter.survey(level(),early.getBlockPos(),early.facing(),early.pileCell()));
            if(!early.owns(o.entity().getUUID()))o.choose(early);
            GameplayLog.event(o.entity(),"habitat","dig end doorway={} extension=false recognized=true claimed={} cells={}",plan.doorway(),early.owns(o.entity().getUUID()),plan.cells().size());
            o.entity().mind().felt(EmotionEvent.COMFORTED); Performances.play(o.entity(), "joy.shelter_recognize", Facts.of(""));o.stop();return;
        }
        if(wasExtending) {
            var value=o.shelter();
            if(value!=null)value.refreshSite(NaturalShelter.survey(level(),value.getBlockPos(),value.facing(),value.pileCell()));
            GameplayLog.event(o.entity(),"habitat","dig end doorway={} extension=true homePresent={} cells={}",plan.doorway(),value!=null,plan.cells().size());
            o.entity().mind().felt(EmotionEvent.COMFORTED); Performances.play(o.entity(), "joy.shelter_extend", Facts.of(""));o.stop();return;
        }
        var placement=new ShelterPlacement.Plan(plan.doorway(),ShelterBlock.Kind.BURROW,plan.facing());
        String outcome="invalid_layout";
        if(ShelterPlacement.canPlace(level(),placement)) {
            var placed=ShelterPlacement.place(level(),placement);
            outcome="placement_failed";
            if(placed!=null) {
                if(o.choose(placed.shelter())){
                    outcome="claimed";o.entity().mind().felt(EmotionEvent.COMFORTED); Performances.play(o.entity(), "joy.shelter_claim", Facts.of(""));
                }else {outcome="claim_refused";placed.rollback(level());}
            }
        }
        GameplayLog.event(o.entity(),"habitat","dig end doorway={} extension=false outcome={} cells={}",plan.doorway(),outcome,plan.cells().size());
        o.stop();
    }
    /** No cave, bank or cover here: a single adult looks for company first; otherwise roam toward banks or tree cover. */
    private BlockPos lookRoam() {
        var entity = o.entity();
        if (ShelterBlock.foundInterior(level(), entity.blockPosition()) != null) return null;
        // Singles are the exception and seek company when another non-predator adult is within sight/reach.
        if (entity.family().adult() && entity.family().partner() == null
                && entity.settlement().group() == null && !entity.family().hasDependentYoung()) {
            var peer = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(32, 8, 32),
                    y -> y != entity && y.isAlive() && !y.profile().dangerToYukkuri() && !y.profile().houseBody()
                            && y.family().adult() && !y.habitat().roaming())
                    .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
            if (peer != null && entity.distanceToSqr(peer) > 25 && entity.life().reachable(peer.blockPosition(), false)) {
                roamWait = 200;
                return peer.blockPosition().immutable();
            }
        }
        roamWait = 300;
        int tests = 0;
        int span = 40;
        BlockPos fallback = null;
        for (int attempt = 0; attempt < 12; attempt++) {
            int dx = entity.getRandom().nextInt(2 * span + 1) - span, dz = entity.getRandom().nextInt(2 * span + 1) - span;
            if (dx * dx + dz * dz < 100) continue;
            var column = entity.blockPosition().offset(dx, 0, dz);
            if (!level().hasChunkAt(column)) continue;
            var ground = level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            if (!level().hasChunkAt(ground) || ShelterBlock.foundInterior(level(), ground) != null || !entity.life().dryStand(ground)) continue;
            // Two route tests a turn; prefer ground with a canopy overhead or a nearby slope/bank.
            boolean shelteredOrSlope = level().getHeight(Heightmap.Types.MOTION_BLOCKING, ground.getX(), ground.getZ()) > ground.getY()
                    || Math.abs(level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ground.getX() + 3, ground.getZ()) - ground.getY()) >= 2
                    || Math.abs(level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ground.getX(), ground.getZ() + 3) - ground.getY()) >= 2;
            if (!shelteredOrSlope && fallback == null) { fallback = ground.immutable(); continue; }
            if (!entity.life().reachable(ground, false)) { if (++tests == 2) { roamWait = 75; break; } continue; }
            return ground.immutable();
        }
        if (fallback != null && tests < 2 && entity.life().reachable(fallback, false)) return fallback;
        return null;
    }
    private boolean beginRoam(BlockPos ground) {
        SearchBudget.cancel(level(),o.entity(),Purpose.DIG,0);
        roamTarget=ground;o.task(Task.ROAM);o.resetTicks();return true;
    }
    void tickRoam() {
        if(roamTarget==null){o.stop();return;}
        if(o.approach(roamTarget))o.stop();
    }
    // ---- inspecting unboarded burrows and confronting squatters ----
    String inspectActivity() {
        return switch(inspectPhase) {
            case WALK -> Behaviors.RETURN_HOME;
            case SNIFF -> Behaviors.HOUSE_SNIFF;
            case WAIT, SCOUT -> Behaviors.IDLE;
        };
    }
    String confrontActivity() {
        if(confrontTarget==null)return Behaviors.RETURN_HOME;
        return o.entity().blockPosition().distSqr(confrontTarget)<=25?Behaviors.CONTEST_FACEOFF:Behaviors.RETURN_HOME;
    }
    boolean canInspectContinue() {
        return inspectTarget!=null&&o.wildLiver()&&o.entity().family().adult()&&!o.roaming();
    }
    boolean canConfrontContinue() {
        return confrontTarget!=null&&o.wildLiver()&&o.entity().family().adult();
    }
    boolean beginInspect(BlockPos denPos,BlockPos oldHome,List<UUID> movers) {
        if(!o.wildLiver()||!o.entity().family().adult()||o.avoidsHome(denPos))return false;
        inspectTarget=denPos.immutable();
        inspectOldHome=oldHome==null?null:oldHome.immutable();
        inspectMovers.clear();
        inspectMovers.addAll(movers);
        inspectPhase=InspectPhase.WALK;
        inspectTimer=0;
        inspectWaited=false;
        inspectWaitUntil=0L;
        o.task(Task.INSPECT_DEN);
        o.resetTicks();
        GameplayLog.event(o.entity(),"habitat","den inspect begin den={} oldHome={} movers={}",
                denPos.toShortString(),inspectOldHome==null?"none":inspectOldHome.toShortString(),inspectMovers.size());
        return true;
    }
    void tickInspect() {
        var body=o.entity();
        if(inspectTarget==null||!level().hasChunkAt(inspectTarget)
                ||!(level().getBlockEntity(inspectTarget) instanceof ShelterBlockEntity den)
                ||den.isRemoved()||!den.sound()||den.owns(body.getUUID())) { o.stop(); return; }
        if(DenBarrier.sealed(den)) {
            o.avoidHome(inspectTarget,EmptyNestBalance.SKIP_AVOID_TICKS);
            GameplayLog.event(body,"habitat","den inspect skipped den={} reason=sealed",inspectTarget.toShortString());
            o.stop();
            return;
        }
        var entrance=den.entrance();
        var mouth=Vec3.atBottomCenterOf(entrance);
        long now=level().getGameTime();
        switch(inspectPhase) {
            case WALK -> {
                if(body.distanceToSqr(mouth)<=4.5||den.holds(body)) {
                    SurfaceApproach.halt(body);
                    inspectPhase=InspectPhase.SNIFF;
                    inspectTimer=0;
                    return;
                }
                if(SurfaceApproach.walkResult(body,mouth,null,1.0)==SurfaceApproach.Result.BLOCKED) {
                    o.avoidHome(inspectTarget,EmptyNestBalance.SKIP_AVOID_TICKS);
                    GameplayLog.event(body,"habitat","den inspect skipped den={} reason=blocked",inspectTarget.toShortString());
                    o.stop();
                }
            }
            case SNIFF -> {
                SurfaceApproach.halt(body);
                SurfaceApproach.face(body,SurfaceApproach.yaw(body.position(),Vec3.atCenterOf(den.getBlockPos())));
                if(++inspectTimer<50)return;
                var adults=DenTakeover.perceivedAdults(body,den);
                if(!adults.isEmpty()) {
                    if(!DenTakeover.isScoundrel(body)) {
                        o.avoidHome(inspectTarget,EmptyNestBalance.inspectAvoidTicks("occupied"));
                        boolean tryDig=inspectOldHome==null&&o.vagrant();
                        GameplayLog.event(body,"habitat","den inspect skipped den={} reason=occupied adults={}",inspectTarget.toShortString(),adults.size());
                        o.stop();
                        if(tryDig)pendingDig=digContext();
                        return;
                    }
                    Performances.play(body,"anger.bandit_scout",Facts.of(body.mind().pick("bandit_scout","steal")));
                    inspectPhase=InspectPhase.SCOUT;
                    inspectWaitUntil=now+35+body.getRandom().nextInt(36);
                    GameplayLog.event(body,"habitat","den evict scout den={} guards={} wait={}",inspectTarget.toShortString(),adults.size(),inspectWaitUntil-now);
                    return;
                }
                var babies=DenTakeover.perceivedBabies(body,den);
                var traces=DenTakeover.perceivedTraces(body,den);
                var p=body.life().personality();
                var old=o.shelter();
                boolean crowded=old!=null&&old.crowded();
                boolean homeLost=old!=null&&(!old.sound()||old.flooded());
                boolean urgent=level().isNight()||level().isRaining()||body.life().energy()<35;
                boolean couple=body.family().partner()!=null;
                var action=EmptyNestBalance.inspectDen(new EmptyNestBalance.InspectInputs(
                        !babies.isEmpty(),traces.hasFood(),traces.warmBed(),traces.hasTreasures(),
                        crowded,homeLost,urgent,couple,body.life().nutrition(),
                        p.friendliness(),p.selfControl(),p.boldness(),inspectWaited));
                if(action==EmptyNestBalance.InspectAction.WAIT) {
                    inspectWaited=true;
                    inspectPhase=InspectPhase.WAIT;
                    inspectWaitUntil=now+EmptyNestBalance.inspectWaitTicks(p.selfControl(),p.boldness());
                    GameplayLog.event(body,"habitat","den inspect wait den={} traces={}/{}/{} wait={}",
                            inspectTarget.toShortString(),traces.hasFood(),traces.warmBed(),traces.hasTreasures(),inspectWaitUntil-now);
                    return;
                }
                if(action==EmptyNestBalance.InspectAction.SKIP) {
                    String skipReason=!babies.isEmpty()?"babies":"traces";
                    o.avoidHome(inspectTarget,EmptyNestBalance.inspectAvoidTicks(skipReason));
                    boolean tryDig="babies".equals(skipReason)&&inspectOldHome==null&&o.vagrant();
                    GameplayLog.event(body,"habitat","den inspect skipped den={} reason={} babies={} traces={}/{}/{}",
                            inspectTarget.toShortString(),skipReason,babies.size(),
                            traces.hasFood(),traces.warmBed(),traces.hasTreasures());
                    o.stop();
                    if(tryDig)pendingDig=digContext();
                    return;
                }
                boolean wasEmpty=den.residentIds().isEmpty();
                boolean scoundrel=DenTakeover.isScoundrel(body);
                var joining=kinForHome(den,body);
                var group=body.settlement().group();
                boolean migrateRest=inspectOldHome!=null&&joining.size()>1&&(group==null||Migration.isSimple(group));
                var immediate=migrateRest?List.of(body):joining;
                if(den.takeOver(body,immediate,false,scoundrel)) {
                    HomeClaim.declareHome(body,inspectTarget);
                    if(migrateRest)SettlementLife.moveHouseholdToDen(inspectOldHome,inspectTarget,joining,"empty_nest_move");
                    GameplayLog.event(body,"habitat","den takeover outcome={} den={} winner={} joining={} migrated={}",
                            wasEmpty?"empty_claimed":"unwitnessed",inspectTarget.toShortString(),body.getUUID(),joining.size(),migrateRest);
                } else {
                    o.avoidHome(inspectTarget,EmptyNestBalance.SKIP_AVOID_TICKS);
                    GameplayLog.event(body,"habitat","den inspect skipped den={} reason=takeover_refused",inspectTarget.toShortString());
                }
                o.stop();
            }
            case WAIT -> {
                SurfaceApproach.halt(body);
                SurfaceApproach.face(body,SurfaceApproach.yaw(body.position(),Vec3.atCenterOf(entrance)));
                if(now>=inspectWaitUntil) {
                    inspectPhase=InspectPhase.SNIFF;
                    inspectTimer=0;
                }
            }
            case SCOUT -> {
                SurfaceApproach.halt(body);
                SurfaceApproach.face(body,SurfaceApproach.yaw(body.position(),Vec3.atCenterOf(entrance)));
                if(now<inspectWaitUntil)return;
                var adults=DenTakeover.perceivedAdults(body,den);
                if(adults.isEmpty()) { inspectPhase=InspectPhase.SNIFF; inspectTimer=0; return; }
                var p=body.life().personality();
                double scoundrel=EmptyNestBalance.scoundrelScore(p.friendliness(),p.selfControl(),p.boldness());
                boolean urgent=level().isNight()||level().isRaining()||o.shelter()==null;
                double nerve=EmptyNestBalance.evictNerve(p.boldness(),scoundrel,body.body().healthRatio(),urgent);
                int allies=1+DenTakeover.countVisibleAllies(body,den);
                if(EmptyNestBalance.raidTooRisky(allies,adults.size(),body.skills().cap(),nerve)) {
                    o.avoidHome(inspectTarget,EmptyNestBalance.inspectAvoidTicks("risk"));
                    GameplayLog.event(body,"habitat","den evict aborted den={} reason=risk allies={} guards={} nerve={}",
                            inspectTarget.toShortString(),allies,adults.size(),Math.round(nerve*100)/100.0);
                    o.stop();
                    return;
                }
                Performances.play(body,"anger.bandit_rally",Facts.of(body.mind().pick("bandit_scout","mine")));
                var defender=adults.getFirst();
                boolean started=body.groupInteraction().contest(defender,ContestPrizes.denClaim(den,body,defender,true));
                GameplayLog.event(body,"habitat","den evict contest den={} defender={} allies={} guards={} started={}",
                        inspectTarget.toShortString(),defender.getUUID(),allies,adults.size(),started);
                if(!started)o.avoidHome(inspectTarget,EmptyNestBalance.SKIP_AVOID_TICKS);
                o.stop();
            }
        }
    }
    boolean beginConfront(ShelterBlockEntity den) {
        if(den==null||!o.wildLiver()||!o.entity().family().adult())return false;
        confrontTarget=den.getBlockPos().immutable();
        confrontTimer=0;
        confrontAlt=0;
        o.task(Task.CONFRONT_SQUATTER);
        o.resetTicks();
        GameplayLog.event(o.entity(),"habitat","den confront begin den={}",confrontTarget.toShortString());
        return true;
    }
    void tickConfront() {
        var body=o.entity();
        if(confrontTarget==null||!level().hasChunkAt(confrontTarget)
                ||!(level().getBlockEntity(confrontTarget) instanceof ShelterBlockEntity den)
                ||den.isRemoved()||den.owns(body.getUUID())) { o.stop(); return; }
        if(!den.sound()||den.flooded()) {
            o.release();
            body.life().releaseHome();
            o.stop();
            return;
        }
        var entrance=den.entrance();
        var mouth=Vec3.atBottomCenterOf(entrance);
        if(body.distanceToSqr(mouth)>25&&!den.holds(body)) {
            var facing=den.facing();
            var goal=switch(confrontAlt) {
                case 1 -> Vec3.atBottomCenterOf(entrance.relative(facing));
                case 2 -> Vec3.atBottomCenterOf(entrance.relative(facing.getClockWise()));
                case 3 -> Vec3.atBottomCenterOf(entrance.relative(facing.getCounterClockWise()));
                default -> mouth;
            };
            if(SurfaceApproach.walkResult(body,goal,null,1.1)==SurfaceApproach.Result.BLOCKED) {
                if(++confrontAlt>=4) {
                    o.avoidHome(confrontTarget,EmptyNestBalance.SKIP_AVOID_TICKS);
                    GameplayLog.event(body,"habitat","den confront outcome=blocked den={}",confrontTarget.toShortString());
                    o.stop();
                }
            }
            return;
        }
        SurfaceApproach.halt(body);
        SurfaceApproach.face(body,SurfaceApproach.yaw(body.position(),Vec3.atCenterOf(den.getBlockPos())));
        long now=level().getGameTime();
        if(DenBarrier.sealed(den)) {
            var household=DenTakeover.witnessedHousehold(level(),den,body,null,false,Set.of());
            for(var m:household) {
                m.habitat().releaseAfterEviction(den);
                m.life().releaseHome();
                if(m.family().adult()&&m.habitat().wildLiver()) {
                    m.habitat().noteDenEvicted(confrontTarget,now);
                    if(m.childhood().canLearnDenSeal())m.skills().practise(Ability.DEN_SEAL,2,"den_loss");
                }
            }
            var excluded=new HashSet<UUID>();
            for(var m:household)excluded.add(m.getUUID());
            DenTakeover.notifyNeighborsOfLoss(level(),confrontTarget,body,excluded,now);
            SettlementLife.evictedAndMigrate(confrontTarget,household);
            GameplayLog.event(body,"habitat","den confront outcome=sealed_out den={}",confrontTarget.toShortString());
            o.stop();
            return;
        }
        if(den.residentIds().isEmpty()) {
            var joining=DenTakeover.witnessedHousehold(level(),den,body,null,true,Set.of());
            if(den.takeOver(body,joining))HomeClaim.declareHome(body,confrontTarget);
            GameplayLog.event(body,"habitat","den confront outcome=reclaimed_empty den={}",confrontTarget.toShortString());
            o.stop();
            return;
        }
        confrontTimer++;
        var adults=DenTakeover.perceivedAdults(body,den);
        if(!adults.isEmpty()) {
            var squatter=adults.getFirst();
            var prize=ContestPrizes.denClaim(den,body,squatter,false);
            if(body.groupInteraction().contest(squatter,prize)) {
                GameplayLog.event(body,"habitat","den confront contest den={} squatter={}",confrontTarget.toShortString(),squatter.getUUID());
                o.stop();
                return;
            }
            if(body.distanceToSqr(squatter)>16||!body.hasLineOfSight(squatter)) {
                SurfaceApproach.walkResult(body,squatter.position(),null,1.0);
            }
            if(confrontTimer>=160) {
                o.avoidHome(confrontTarget,EmptyNestBalance.SKIP_AVOID_TICKS);
                GameplayLog.event(body,"habitat","den confront outcome=contest_unavailable den={} squatter={}",confrontTarget.toShortString(),squatter.getUUID());
                o.stop();
            }
            return;
        }
        if(confrontTimer>=60) {
            if(DenTakeover.occupantsAtHome(level(),den,body.getUUID(),false)) {
                o.avoidHome(confrontTarget,EmptyNestBalance.SKIP_AVOID_TICKS);
                GameplayLog.event(body,"habitat","den confront outcome=occupied_unseen den={}",confrontTarget.toShortString());
                o.stop();
                return;
            }
            var joining=DenTakeover.witnessedHousehold(level(),den,body,null,true,Set.of());
            if(den.takeOver(body,joining,false,false)) {
                HomeClaim.declareHome(body,confrontTarget);
                GameplayLog.event(body,"habitat","den confront outcome=reclaimed_absent den={}",confrontTarget.toShortString());
            } else {
                o.avoidHome(confrontTarget,EmptyNestBalance.SKIP_AVOID_TICKS);
            }
            o.stop();
        }
    }
    private List<YukkuriEntity> kinForHome(ShelterBlockEntity den,YukkuriEntity anchor) {
        var out=new ArrayList<YukkuriEntity>();
        out.add(anchor);
        var group=anchor.settlement().group();
        boolean familyGroup=group!=null&&Migration.isSimple(group);
        for(var peer:level().getEntitiesOfClass(YukkuriEntity.class,new AABB(den.getBlockPos()).inflate(48,12,48),
                y->y!=anchor&&y.isAlive()&&!y.habitat().roaming()&&!y.profile().houseBody()&&!y.profile().dangerToYukkuri())) {
            boolean fromMove=inspectMovers.contains(peer.getUUID())
                    ||inspectOldHome!=null&&inspectOldHome.equals(peer.habitat().address());
            boolean kin=den.related(anchor.getUUID(),peer.getUUID())
                    ||familyGroup&&group.id.equals(peer.settlement().groupId());
            if(kin&&(fromMove||peer.habitat().address()==null||den.getBlockPos().equals(peer.habitat().address())))out.add(peer);
        }
        return out;
    }
}
