package io.github.longshou.mcyukkuri.settlement;

import static io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose.HABITAT;

import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.human.TownAware;

import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;


import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.status.GameplayLog;

import io.github.longshou.mcyukkuri.world.SearchBudget.Result;
import io.github.longshou.mcyukkuri.world.SearchBudget.Purpose;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.YukkuriStatus;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthReach.Take;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.UUID;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyProvision;
import io.github.longshou.mcyukkuri.registry.ModItems;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.SpeciesLife;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** A real resident, never a hidden duplicate: carries one resource, maintains stores and clears waste. */
public final class HabitatLife {
    enum Task {
        NONE(0), DIG(900), ROAM(700), FOOD(400), PICKUP(400), HARVEST(400), DEPOSIT(400), CLEAN(400), SHARE(400),
        STAY(0), SIESTA(1200), NEST_PICKUP(600), NEST_HARVEST(600), NEST_BUILD(600), SURFACE_NEST(400),
        GRAIN_TAKE(400), GRAIN_PUT(400), RATION(400), RELOCATE(0), CHECK_PILE(0), EAT_SHELTER(240),
        /** The executor's slices of a household move (placing the burrow, assigning each mover) and of a vagrant's registered-home search. */
        RELOCATE_ASSIGN(900), FIND_HOME(600),
        /** Inspecting an unboarded burrow for occupancy/traces, or returning to confront a squatter. */
        INSPECT_DEN(900), CONFRONT_SQUATTER(600);

        private final int limit;
        Task(int limit) { this.limit = limit; }
        boolean expired(int elapsed) { return limit > 0 && elapsed >= limit; }
    }
    private final YukkuriEntity entity;
    private GlobalPos home;
    /** The carried food is a migrant's mouthful from the old store: it is put on the new pile even when tired or hungry. */
    private boolean moveLoad;
    /** A bin scrap belongs to the scavenger's carry leg, including after a reload. */
    private boolean garbageLoad;
    private Vec3 eatAwayFrom;
    /** The home that supplied reserved nest material. A move or lost bed cancels this small project in the current world. */
    private GlobalPos nestHome;
    private ItemEntity targetItem;
    private BlockPos targetBlock;
    /** The granary pile of a planned site that the current errand walks to. */
    private BlockPos granary;
    /** Package 12: this granary meal is taken without a ration left (theft); the carried food is the household's fetched ration. */
    private boolean stealing,rationLoad;
    private Task task=Task.NONE;
    private PileTheft.Loss loss;
    /** The confrontation is fresh; a keeper frightened out of its wits by the raid keeps the loss until the fright has run its course
     *  and it can walk back to the heap. */
    public boolean respondingToRaid() {
        return loss != null && (level().getGameTime() - loss.at <= 400
                || entity.mind().feeling().kind() == EmotionCourse.Kind.TERROR && !entity.mind().feeling().fading());
    }
    PileTheft.Loss lostFood(ForagePileBlockEntity pile, int before, UUID thief) {
        if (!respondingToRaid() || !loss.site.equals(pile.getBlockPos())) loss = new PileTheft.Loss(pile);
        loss.notice(level().getGameTime(), before, thief);
        return loss;
    }
    /** Until this tick the keeper that out-puffed a thief takes up what the thief put down and stocks it again. */
    private long recoverUntil;
    /** The exact portion the out-puffed thief released: the only food this keeper goes back for, never a substitute. */
    private ItemEntity recoveredItem;
    /** This keeper backed down from the raid in front of it (it edges back from the heap while the incident is fresh). */
    public void cowed() { if (loss != null) loss.cowed.add(entity.getUUID()); }
    public void raidRepelled(BlockPos pile) { recoverUntil = level().getGameTime() + 900; recoveredItem = null; }
    /** The thief put this real item down at the verdict: that is what the keeper recovers. A body that takes it first leaves nothing to collect. */
    public void lootReleased(ItemEntity item) { recoveredItem = item; }
    public boolean recovering() { return level().getGameTime() < recoverUntil; }
    /** Only the exact portion the out-puffed thief put down is recoverable: never another food lying nearer. */
    private boolean recoverable(ShelterBlockEntity value, ItemEntity item) {
        return recovering() && item != null && item == recoveredItem && item.isAlive() && !item.hasPickUpDelay()
                && item.getItem().is(YukkuriEntity.FOOD) && value.foodSpace(item.getItem()) > 0;
    }
    public boolean witnessedRaid(BlockPos site, UUID visitor) {
        return respondingToRaid() && loss.den.equals(site) && loss.thieves.contains(visitor);
    }
    private int wait,ticks,buildTicks;
    private final GoTo.Travel travel = new GoTo.Travel();
    private final ItemContact.Stand itemStand = new ItemContact.Stand();
    private final PlantBedding plants;
    /** Mouth contact with the forage pile, for stocking it and for taking portions out. */
    private final PileContact contact;
    private final HabitatHomes homes;
    private final HabitatSeasonal seasonal;
    /** Homes this body avoids (skipped after doubting traces, saw occupied/sealed/risky, or evicted from), mapped to gameTime expiry. */
    private final Map<BlockPos, Long> avoidHomes = new LinkedHashMap<>();
    /** Burrow where this body has actually seen, heard, or smelled a stranger or stranger screen (transient). */
    private BlockPos discoveredTakeover;
    /** Game time of this body's own den loss or a witnessed/heard neighbor den loss (raises sealing before leaving). */
    private long lastDenLossAt, neighborDenLossAt;
    /** What this individual's address is. Derived from the world each time; the only stored fact is the shelter it belongs to. */
    public enum Residence { HOUSED, VAGRANT, DEPENDENT, ELSEWHERE }
    public HabitatLife(YukkuriEntity entity) {
        this.entity=entity;this.plants=new PlantBedding(entity);this.contact=new PileContact(entity);
        this.homes=new HabitatHomes(this);this.seasonal=new HabitatSeasonal(this);
        wait=20+entity.getRandom().nextInt(100); // a freshly spawned colony must not start every search on one tick
    }
    ServerLevel level() { return (ServerLevel)entity.level(); }
    public boolean hasMemory() { return home!=null; }
    public boolean unavailable() { return home!=null&&(!home.dimension().equals(entity.level().dimension())||!entity.level().hasChunkAt(home.pos())); }
    BlockPos address() { return home==null?null:home.pos(); }
    public boolean handlesLostHome() {
        var identity=entity.status().identity();
        return home!=null&&(identity==Identity.WILD_FAMILY||identity==Identity.STRAY)&&wildLiver()
                &&(entity.family().adult()||entity.family().partner()!=null
                    ||entity.family().mother()!=null||entity.family().father()!=null);
    }
    public ShelterBlockEntity shelter() { return home==null||unavailable()?null:ShelterBlock.shelter(entity.level(),home.pos()); }
    private MouthOccupancy oral() { return entity.component(YukkuriComponents.MOUTH); }
    public ItemStack carrying() { return oral().stack(HABITAT); }
    private ItemStack nestMaterial() {
        var items = oral().items(HABITAT);
        return items.size() > 1 ? items.get(1) : ItemStack.EMPTY;
    }
    boolean mouthFreeForLoad() { return oral().freeForExternalWork(); }
    public boolean receiveMouthLoad(ItemStack stack) {
        if (!mouthFreeForLoad()) return false;
        carry(stack);
        garbageLoad = true;
        return true;
    }
    boolean carryingGarbage() { return garbageLoad && !carrying().isEmpty(); }
    public boolean putDownMouthLoad() {
        if (!carryingGarbage()) return true;
        var drop = ItemContact.releaseSupported(entity, carrying(), 60);
        if (drop == null) return false;
        GameplayLog.event(entity, "habitat", "drop item={} count={} holder=mouth drop={}", carrying().getItem(), carrying().getCount(), drop.getUUID());
        carry(ItemStack.EMPTY);
        return true;
    }
    /** Real migration rations may be shared with a dependent through the ordinary feeding handoff. */
    public boolean hasMoveFoodFor(YukkuriEntity child) {
        return canUseMoveFood() && child.life().canReceiveCareFood(carrying());
    }
    public boolean carryingMoveFood() { return moveLoad && !carrying().isEmpty() && carrying().is(YukkuriEntity.FOOD); }
    public boolean canUseMoveFood() {
        return carryingMoveFood() && (carrying().getCount() == 1 || ItemContact.hasReleaseSupport(entity, MouthPlacement.position(entity)));
    }
    public ItemStack takeMoveFoodFor(YukkuriEntity child) {
        if (!oral().leaveOne(HABITAT)) return ItemStack.EMPTY;
        var portion = oral().takeOne(HABITAT);
        moveLoad = false;
        GameplayLog.event(entity, "habitat", "migration food reserved for child={} item={}", child.getUUID(), portion);
        return portion;
    }
    /**
     * Migration (settlement/Migration PREPARE): a mouthful of up to {@code max} real portions of one kind of food leaves
     * the old pile and is brought to the new one.
     */
    public int packForMove(ForagePileBlockEntity pile,int max) {
        if(pile==null||!mouthFreeForLoad())return 0;
        var first=pile.take(stack->entity.life().acceptsFood(stack));
        if(first.isEmpty())return 0;
        while(first.getCount()<max){var more=pile.take(stack->ItemStack.isSameItemSameComponents(stack,first));if(more.isEmpty())break;first.grow(more.getCount());}
        carry(first);moveLoad=true;
        GameplayLog.event(entity,"habitat","pack store={} item={} moved={} stock={}",pile.getBlockPos(),first.getItem(),first.getCount(),pile.food());
        return first.getCount();
    }

    public boolean active() { return task!=Task.NONE; }
    public CompoundTag debug(){var tag=plants.debug();tag.putString("Task",task.name());homes.debug(tag);tag.putString("Residence",residence().name());tag.putInt("Wait",wait);
            tag.putInt("Ticks",ticks);if(targetBlock!=null)tag.putString("Target",targetBlock.toShortString());return tag;}
    public String activity() { return task==Task.RELOCATE?Behaviors.RETURN_HOME:task==Task.INSPECT_DEN?homes.inspectActivity():task==Task.CONFRONT_SQUATTER?homes.confrontActivity():task==Task.CLEAN?Behaviors.SHELTER_CLEAN:task==Task.SURFACE_NEST?homes.surfaceNestActivity(plants):task==Task.NEST_BUILD?nestActivity():(task==Task.NEST_HARVEST||task==Task.HARVEST)
            &&plants.harvesting()?Behaviors.NEST_HARVEST:task==Task.NEST_PICKUP||task==Task.NEST_HARVEST?Behaviors.NEST_GATHER:task==Task.DEPOSIT||task==Task.SHARE
            ||task==Task.GRAIN_PUT?Behaviors.SHELTER_CARRY:task==Task.STAY||task==Task.SIESTA||task==Task.CHECK_PILE||task==Task.RELOCATE_ASSIGN||task==Task.FIND_HOME?Behaviors.IDLE:task==Task.ROAM?Behaviors.ROAM:task==Task.DIG?Behaviors.SHELTER_DIG:task==Task.HARVEST||task==Task.PICKUP?Behaviors.SHELTER_GATHER:Behaviors.SHELTER_STOCK; }
    private String nestActivity(){
        var value=shelter();if(value==null||targetBlock==null||!SurfaceApproach.arrived(entity,Vec3.atBottomCenterOf(targetBlock)))return Behaviors.NEST_CARRY;
        int phase=value.nestWork(entity.getUUID())%60;return phase<20?Behaviors.NEST_PLACE:phase<40?Behaviors.NEST_SPREAD:Behaviors.NEST_PRESS;
    }
    public BlockPos homeStand() { var value=shelter();return value!=null&&value.usable(entity)?value.bed(entity.getUUID()):null; }
    /** Wild individuals live in recognised homes; pets, house yukkuri, predators, hat-boat families and raiding bands have other arrangements. */
    public boolean wildLiver() {
        return !entity.profile().houseBody()&&!entity.profile().dangerToYukkuri()&&!entity.profile().aquatic()&&!roaming()
                &&entity.status().identity().free();
    }
    boolean grownEnough() { return entity.family().adult()||entity.independence().independent()||entity.childhood().canLiveIndependently(); }
    /** HOUSED: belongs to a recognised land home. VAGRANT: a grown wild individual with none
     * (it looks for one or digs its own). DEPENDENT: a young one following its parents. ELSEWHERE: not a wild home-dweller. */
    public Residence residence() {
        if(!wildLiver())return Residence.ELSEWHERE;
        if(home!=null)return Residence.HOUSED;
        // A player-placed care nest that is this individual's address is a home too: no vagrant dig or roam.
        if(grownEnough())return entity.life().homeStand()!=null?Residence.HOUSED:Residence.VAGRANT;
        return Residence.DEPENDENT;
    }
    public boolean vagrant() { return residence()==Residence.VAGRANT; }
    /** Share of the hollow in progress that is already dug, 0 when none. */
    public int digProgress() { return homes.digProgress(); }
    /** Whether this resident is the one running a household move (its mate does not start another). */
    boolean relocating() { return homes.relocationPending(); }
    /** Scraping out a hollow right now: it is not found as a home until the dig itself ends or is left. */
    public boolean digging() { return task==Task.DIG; }
    public boolean movingHome() { return task==Task.RELOCATE; }
    /** Members of this individual's household that need a place: itself, its partner and its young. */
    public int householdNeed() {
        int count=1;
        if(entity.family().partner()!=null)count++;
        var data=FamilyData.get(level());
        for(var id:data.children(entity.getUUID())) {
            var person=data.person(id);
            if(person==null||person.status==FamilyData.Status.DEAD||person.status==FamilyData.Status.REMOVED)continue;
            if(!(level().getEntity(id) instanceof YukkuriEntity child)||!child.family().adult())count++;
        }
        return Math.min(count,8);
    }
    public boolean leaking() {
        var value=shelter();
        return value!=null&&value.leaking()&&value.holds(entity);
    }
    public boolean choose(ShelterBlockEntity value) {
        return choose(value, null);
    }
    private boolean choose(ShelterBlockEntity value, YukkuriEntity foster) {
        if(value.kind().found()||roaming()||entity.profile().houseBody()||entity.profile().dangerToYukkuri()||!value.sound()||value.moisture()>=85||value.dirt()>=90
                ||entity.distanceToSqr(Vec3.atBottomCenterOf(value.getBlockPos()))>32*32)return false;
        // The leaver never moves back into the home it said goodbye to.
        if(entity.independence().avoids(value.getBlockPos()))return false;
        if(hasNestProject()&&!sameNestHome(value)) { cancelNestProject();return false; }
        boolean owned=value.owns(entity.getUUID());
        if(!value.claim(entity, foster))return false;
        BlockPos bed=value.bed(entity.getUUID());
        SearchBudget.probe(entity.level());
        if(!entity.life().dryStand(bed)||!homeReachable(bed)){if(!owned)value.release(entity.getUUID());return false;}
        var old=shelter();
        SearchBudget.path(entity);
        if(!entity.life().assignNaturalHome(bed)){if(!owned)value.release(entity.getUUID());return false;}
        if(old!=null&&old!=value) {
            DenBarrier.release(old,"resident_relocated",entity);
            old.release(entity.getUUID());
        }
        home=GlobalPos.of(entity.level().dimension(),value.getBlockPos());entity.setPersistenceRequired();
        if(old!=value||!owned)GameplayLog.event(entity,"habitat","home chosen old={} home={} bed={}",
                old==null?null:old.getBlockPos(),value.getBlockPos(),bed);
        if(old!=value||!owned)homes.addressChanged();
        homes.homeChosen(value);
        if (entity.status().identity() == Identity.STRAY && grownEnough() && value.kind() == ShelterBlock.Kind.BURROW
                && !TownAware.inTown(level(), value.getBlockPos())
                && (entity.life().hasAccessory() || BadgeSocial.visibleRank(entity).id() > 0)) {
            if (entity.settlement().groupId() != null) entity.settlement().exile();
            entity.pet().leaveTownLife();
            YukkuriStatus.identityChanged(entity, Identity.STRAY, "wilderness_home");
        }
        entity.moldExile().homeAccepted(value);
        entity.independence().settled(value);return true;
    }
    private boolean homeReachable(BlockPos bed) { SearchBudget.path(entity);return entity.life().reachable(bed,false); }
    public boolean inherit(YukkuriEntity parent) { var value=parent.habitat().shelter();return value!=null&&choose(value); }
    public boolean takeInBy(YukkuriEntity foster) {
        var shelter = foster.habitat().shelter();
        return shelter != null && shelter.owns(foster.getUUID()) && choose(shelter, foster);
    }
    public void release() {
        var value=shelter();
        if(value!=null) {
            if(value.owns(entity.getUUID()))DenBarrier.release(value,"resident_left",entity);
            value.release(entity.getUUID());
        }
        if(home!=null)GameplayLog.event(entity,"habitat","home released home={} task={} carried={}",home,task,carrying().getCount());
        home=null;discoveredTakeover=null;cancelNestProject();stop();
        homes.addressChanged();
    }
    /** Wandering bands never settle: no burrow is claimed or dug for them. */
    public boolean roaming() { var group=entity.settlement().group();return group!=null&&group.kind==SettlementData.Kind.BANDITS; }
    public Result findHome() { return homes.findHome(); }
    public void seekHomeNow() { wait = 0; homes.seekHomeNow(); }
    void retrySearch() { wait=20; }
    public void tick() {
        if(entity.level().isClientSide)return;
        if(homes.vagrantPending()&&(!ready()||outingBlocksMaintenance()||!active()&&housedNow()||!homes.vagrantWanted()))homes.cancelVagrantProject();
        if(entity.inert()||entity.profile().houseBody())return;
        if(carrying().isEmpty())moveLoad=false;
        if(loss!=null&&!respondingToRaid())loss=null;
        if(homes.relocationPending()&&!active()&&ready()&&!outingBlocksMaintenance())homes.searchRelocation();
        if(hasNestProject()&&(!nestProjectValid()||!active()&&ready()&&!housedNow()))cancelNestProject();
        if(wait>0)wait--;
        if(lookDue())look();
        homes.clock();
        seasonal.clock();
        if(entity.tickCount%100!=0)return;
        var value=shelter();boolean inside=value!=null&&value.holds(entity);
        int hygiene=inside&&value.dirt()>=50?2:0;
        entity.life().applyEnvironment(0,hygiene+(value==null&&vagrant()&&!entity.life().isSleeping()?1:0),0);
        seasonal.quarrelIfNeeded(value);
    }
    private boolean ready() {
        // A bout owns the body: home work (including the raid-pile check) waits for it to end.
        return !entity.groupInteraction().active() && entity.isAlive()&&!entity.inert()&&!entity.isPassenger()&&!entity.profile().houseBody()&&!entity.isPanicking()&&!entity.isCommandPlaying()&&!entity.operations().active()
                &&!entity.family().active()&&!entity.family().awaitingLanding()
                &&!entity.life().isSleeping()&&!entity.isInWaterOrBubble()&&!entity.isOnFire()&&entity.life().mealTicks()==0
                &&migrationAllowsWork()&&!entity.wintering().active()
                &&!entity.settlement().duties().active();
    }
    private boolean migrationAllowsWork() {
        boolean underway = Migration.underway(entity);
        if (underway && carryingMoveFood() && entity.life().nutrition() < HungerDrive.URGENT && entity.life().canEat()) return true;
        return !underway;
    }
    /** Loose materials worth fetching from the ground: only what the shelter itself needs, never food (food is gathered from plants into the pile). */
    private boolean wantsMaterial(ShelterBlockEntity value,ItemStack stack) { return value.needsMaterial(stack); }
    /** Cut grass from a real plant: first for the lining, then as stock while the forage pile has room and the target is not met. */
    private boolean wantsHarvest(ShelterBlockEntity value) {
        var grass=new ItemStack(Items.SHORT_GRASS);
        if(wantsBeddingHarvest(value,grass))return true;
        return entity.life().acceptsFood(grass)&&value.food()<HouseholdStores.target(value)&&value.foodSpace(grass)>0;
    }
    private boolean wantsBeddingHarvest(ShelterBlockEntity value,ItemStack grass) {
        return value.needsMaterial(grass)&&!stockFirst();
    }
    /** A hungry own child comes before the bed: harvested grass goes onto the food pile, not into the lining. */
    private boolean stockFirst() { return entity.family().hasChildAwaitingFeed(); }
    private boolean supplyingHungryChild() {
        return switch(task) {
            case HARVEST -> stockFirst();
            case DEPOSIT, GRAIN_PUT -> carrying().is(YukkuriEntity.FOOD)&&stockFirst();
            default -> false;
        };
    }
    /** A meal out of the household store or the granary is under way. */
    public boolean meal() { return task==Task.FOOD||task==Task.GRAIN_TAKE||task==Task.EAT_SHELTER; }
    /** True when this body's shelter or granary pile within {@code radius} blocks of {@code at} actually holds food it eats (read-only). */
    public boolean pileHasFoodNear(Vec3 at, double radius) {
        if (at == null) return false;
        double r2 = radius * radius;
        var value = shelter();
        if (value != null && value.pile() != null && Vec3.atCenterOf(value.pile().getBlockPos()).distanceToSqr(at) <= r2
                && value.hasFoodFor(entity)) return true;
        var gPile = granaryPile();
        return gPile != null && Vec3.atCenterOf(gPile.getBlockPos()).distanceToSqr(at) <= r2
                && !gPile.peek(entity.life()::seeksFood).isEmpty();
    }
    /** The granary pile a meal would be taken from, and whether that meal is theft. */
    private record GranaryMeal(ForagePileBlockEntity pile,boolean stealing) {}
    /** Own store empty and hungry: the nearest granary pile that holds something this animal eats (the look spends a search slot). */
    private GranaryMeal peekGranaryTake() {
        var found = new GranaryMeal[1];
        checkGranaryMeal(found);
        return found[0];
    }
    /** Read-only check matching {@link #peekGranaryTake()} for whether a reachable granary pile holds food this body may take. */
    public PitSlave.OtherFood checkGranaryMeal() {
        var value = shelter();
        if (value == null || !value.usable(entity) || value.hasFoodFor(entity)) return PitSlave.OtherFood.NONE;
        if (entity.independence().householdOuting()) return PitSlave.OtherFood.NONE;
        return checkGranaryMeal(new GranaryMeal[1]);
    }
    private PitSlave.OtherFood checkGranaryMeal(GranaryMeal[] out) {
        var site=SiteLife.of(entity);
        if(site==null)return PitSlave.OtherFood.NONE;
        // Under the rules of a led community a granary meal comes out of the household's ration; without one it is theft.
        boolean steal=false;
        if(Rations.governs(entity)&&!Rations.allowance(entity)) {
            if(!Rations.wouldSteal(entity))return PitSlave.OtherFood.NONE;
            steal=true;
        }
        if(!SearchBudget.take(level(),entity,Purpose.GRANARY))return PitSlave.OtherFood.UNKNOWN;
        var pile=SiteLife.store(level(),site,entity.blockPosition(),
                p->!entity.life().avoidsField(p.getBlockPos())&&!p.peek(entity.life()::seeksFood).isEmpty());
        if(pile==null||!entity.life().reachable(pile.standCell(),false))return PitSlave.OtherFood.NONE;
        out[0]=new GranaryMeal(pile,steal);
        return PitSlave.OtherFood.FOUND;
    }
    private boolean beginGranary(Task next,ForagePileBlockEntity pile) {
        if(pile.isRemoved())return false;
        granary=pile.getBlockPos();task=next;ticks=0;contact.reset();return true;
    }
    /** Package 12: one adult of the household walks to the common store for the household's share (Rations). */
    private ForagePileBlockEntity rationPile(ShelterBlockEntity value) {
        if(!entity.family().adult()||entity.settlement().society().dejected()||!EventHooks.canEntityGrief(level(),entity)
                ||entity.life().nutrition()<40||entity.life().energy()<35)return null;
        var pile=Rations.fetchPile(entity,value);
        if(pile==null)return null;
        // The path finder only sees about sixteen blocks: a farther store is walked to in legs (approach) and checked on arrival.
        boolean near=entity.distanceToSqr(Vec3.atBottomCenterOf(pile.standCell()))<=12*12;
        if(near&&!entity.life().reachable(pile.standCell(),false)||entity.distanceToSqr(Vec3.atBottomCenterOf(pile.standCell()))>48*48)return null;
        return pile;
    }
    private boolean startGranaryPut() {
        var site=SiteLife.of(entity);
        if(site==null||carrying().isEmpty())return false;
        var held=carrying();
        var pile=SiteLife.store(level(),site,entity.blockPosition(),p->p.foodSpace(held)>0);
        if(pile==null||!entity.life().reachable(pile.standCell(),false))return false;
        granary=pile.getBlockPos();task=Task.GRAIN_PUT;ticks=0;contact.reset();return true;
    }
    private ForagePileBlockEntity granaryPile() {
        return granary!=null&&level().hasChunkAt(granary)&&level().getBlockEntity(granary) instanceof ForagePileBlockEntity pile&&!pile.isRemoved()?pile:null;
    }
    /** Walks to the pile's feeding side and keeps the mouth on it; true once the contact has lasted long enough. */
    boolean mouth(ForagePileBlockEntity pile) {
        if(!contact.near(pile)){contact.reset();approach(pile.standCell());return false;}
        travel.stop();
        return contact.tick(pile);
    }
    private boolean outingMealAvailable() {
        var value=shelter();
        return entity.life().canEat()&&value!=null&&value.usable(entity)&&value.hasFoodFor(entity)
                &&!entity.wintering().usesWinterStores();
    }
    private boolean freeForWork() { return oral().canHold(HABITAT); }

    private boolean fitForWork() {
        if (carryingMoveFood()) return true;
        float nutrition = entity.life().nutrition();
        return entity.life().energy() >= 35 && (carrying().isEmpty() ? nutrition >= 40 : !HABITAT.yieldsToMeal(nutrition));
    }

    /** A household outing (a departing child) keeps maintenance off unless it is the meal. */
    private boolean outingBlocksMaintenance() {
        return entity.independence().householdOuting()&&carrying().isEmpty()
                &&(!outingMealAvailable()||active()&&task!=Task.FOOD);
    }
    private boolean housedNow() { var value=shelter();return value!=null&&value.usable(entity); }

    /** One thing this body could set about now: {@code target} is what it already knows (null for an errand of its own),
     *  {@code holds} re-reads at begin what the look saw, and {@code start} commits. */
    private record Plan(String id,Object target,BooleanSupplier holds,BooleanSupplier start) {}
    /** The household look: what the body made of its home the last time its work clock ran out. It remembers and never commits. */
    private List<Plan> looked=List.of();
    private int lookGeneration;
    private BlockPos lookedAt;
    private static Plan plan(String id,Object target,BooleanSupplier holds,BooleanSupplier start) { return new Plan(id,target,holds,start); }

    private boolean lookDue() {
        return wait==0&&!active()&&!carryingGarbage()&&!homes.relocationPending()&&ready()&&!outingBlocksMaintenance();
    }
    /** The body's own look round its home, on its work clock (not an offer: reading offers changes nothing). */
    private void look() {
        wait=(int)(60/entity.species().traits().chore());
        lookGeneration++;
        observeHome();
        looked=routine();lookedAt=address();
    }
    /** Notices a stranger or stranger screen only once close enough to see, hear, or smell it at the den. */
    private void observeHome() {
        var current=shelter();
        if(displacedAtHome(current)&&!takeoverDiscovered(current)&&DenTakeover.perceivesIntruder(entity,current)) {
            noteTakeoverDiscovered(current.getBlockPos());
        }
    }
    /** Plans that do not wait for the clock, then the plans of the last look (those made for another address are stale). */
    private List<Plan> plans(int[] urgent) {
        var all=new ArrayList<>(prelude());
        urgent[0]=all.size();
        if(!homes.relocationPending()&&Objects.equals(lookedAt,address()))all.addAll(looked);
        return all;
    }

    static double homeWant(boolean urgent, float energy, boolean nightOrRain, double timid) {
        return NeedDesire.homeWant(urgent, energy, nightOrRain, timid);
    }

    /** The standing offers of this resident: read-only. */
    public List<Desire> offers() {
        if(carryingGarbage())return List.of();
        if(task==Task.RELOCATE)return canContinue()?List.of(offer("relocating",null,90,0)):List.of();
        if(!ready()||outingBlocksMaintenance())return List.of();
        var urgent=new int[1];
        var all=plans(urgent);
        var out=new ArrayList<Desire>(all.size());
        float energy=entity.life().energy(), nutrition=entity.life().nutrition();
        boolean nightOrRain=level().isNight()||level().isRaining();
        double timid=entity.life().personality().temperament().timid();
        var value=shelter();
        boolean lineForYoung=value!=null&&wantsLineForYoung(value);
        boolean coldOrWinter=entity.life().temperature().cold()||WinteringLife.winter(entity);
        boolean hasYoung=value!=null&&shelterHasYoung(value);
        float pentUp=entity.family().pentUp();
        int lining=value==null?4:value.lining();
        for(int i=0;i<all.size();i++) {
            var plan=all.get(i);
            boolean isMeal=MEALS.contains(plan.id());
            double want=NeedDesire.homeWant(i<urgent[0],energy,nightOrRain,timid);
            if(isMeal) {
                boolean rainExposed = level().isRaining() && (plan.target() instanceof BlockPos p
                        ? io.github.longshou.mcyukkuri.status.Sky.rainOnStand(entity, p)
                        : io.github.longshou.mcyukkuri.status.Sky.rainOn(entity));
                want=NeedDesire.homeMealWant(want,nutrition,rainExposed,entity.life().wetness(),entity.body().mold());
            }
            else if(LINING_PLANS.contains(plan.id())) {
                want=NeedDesire.nestLineWant(want,lineForYoung,pentUp,lining);
                if(value!=null&&value.usable(entity)&&!stockFirst())
                    want=NeedDesire.coldNestLineWant(want,coldOrWinter,hasYoung,lining);
            }
            out.add(offer(plan.id(),plan.target(),want,i,NeedDesire.homeMealTier(isMeal,nutrition)));
        }
        return out;
    }
    /** The household's food, which a hungry body wants as much as any other food it knows of. */
    private static final Set<String> MEALS=Set.of("food","granary_take");
    private static final Set<String> LINING_PLANS=Set.of("pickup","harvest","deposit");
    private boolean shelterHasYoung(ShelterBlockEntity value) {
        for (var member : level().getEntitiesOfClass(YukkuriEntity.class, new net.minecraft.world.phys.AABB(value.getBlockPos()).inflate(8))) {
            if (member.isAlive() && !member.family().adult() && value.owns(member.getUUID())) return true;
        }
        return false;
    }
    private boolean wantsLineForYoung(ShelterBlockEntity value) {
        return entity.family().adult()&&entity.family().partner()!=null
                &&(entity.family().inBreedingPeriod()||entity.family().pentUp()>=40f)
                &&value.usable(entity)&&value.lining()<2
                &&!entity.life().needsFood()&&!entity.life().hasUrgentNeed()&&!stockFirst();
    }
    /** Whether there is a way to the pile's feeding side, as far as this body knows: one it could not get to stays out until something about the way changes. */
    private boolean wayOpen(ForagePileBlockEntity pile) {
        return pile==null||!travel.failed()||contact.near(pile)||travel.admits(entity,Vec3.atBottomCenterOf(pile.standCell()));
    }
    private Desire offer(String id,Object target,double desire,int rank) { return offer(id,target,desire,rank,Tier.ORDINARY); }
    private Desire offer(String id,Object target,double desire,int rank,Tier tier) {
        long generation=lookGeneration;
        return Desire.offer("habitat",id,target,desire-rank*.5,0,tier,()->List.of(id,String.valueOf(target),generation),()->id);
    }
    public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var want=offer.desire();
        if(task==Task.RELOCATE)return "relocating".equals(want.intentId());
        var chosen=plans(new int[1]).stream().filter(p->p.id().equals(want.intentId())&&Objects.equals(p.target(),want.target())).findFirst().orElse(null);
        if(chosen==null)return false;
        if(!chosen.holds().getAsBoolean()) {
            GameplayLog.limited(entity,"habitat","plan_stale",200,"plan dropped id={} target={} reason=no_longer_holds",chosen.id(),chosen.target());
            looked=looked.stream().filter(p->p!=chosen).toList();
            return false;
        }
        looked=List.of();
        return chosen.start().getAsBoolean();
    }
    public ExecutorGate.Step advance() {
        if(!active())return ExecutorGate.Step.DONE;
        tickGoal();
        return active()?ExecutorGate.Step.RUNNING:ExecutorGate.Step.DONE;
    }
    private boolean eatMoveFood() {
        boolean wasMoveLoad=moveLoad;
        return MoveFoodTransfer.transfer(
                ()->canUseMoveFood()&&entity.life().canEat()&&(carrying().getCount()<=1||oral().leaveOne(HABITAT)),
                ()-> {
                    var portion=oral().takeOne(HABITAT);
                    if(!portion.isEmpty()&&carrying().isEmpty())moveLoad=false;
                    return portion;
                },
                ItemStack::isEmpty,
                portion->entity.life().beginMeal(portion,null,false),
                portion-> {
                    if(oral().canHold(HABITAT)) { oral().add(HABITAT,portion); moveLoad=wasMoveLoad; }
                    else entity.spawnAtLocation(portion);
                });
    }
    /** Plans that do not wait for the clock: the household move once its destination is found, looking towards a witnessed theft,
     *  and taking back the portion this keeper just out-puffed a thief for. */
    private List<Plan> prelude() {
        var out=new ArrayList<Plan>(2);
        if(carryingMoveFood()&&entity.life().nutrition()<HungerDrive.URGENT&&entity.life().canEat()) {
            out.add(plan("eat_move_food",null,()->carryingMoveFood()&&entity.life().canEat(),this::eatMoveFood));
            return out;
        }
        if(homes.relocationPending()) {
            if(homes.relocationFound())out.add(plan("relocate",homes.relocationTarget(),
                    ()->homes.relocationFound()&&homes.relocationHeld(shelter()),homes::beginRelocation));
            return out;
        }
        var current=shelter();
        if(wildLiver()&&entity.family().adult()&&!entity.forageTrip().outing()&&!entity.groupInteraction().active()
                &&takeoverDiscovered(current)) {
            out.add(plan("confront_squatter",current.getBlockPos(),
                    ()->takeoverDiscovered(shelter())&&!entity.groupInteraction().active(),
                    ()->homes.beginConfront(shelter())));
        }
        if(respondingToRaid()){out.add(plan("check_pile",null,this::respondingToRaid,()->{task=Task.CHECK_PILE;ticks=0;return true;}));return out;}
        var value=shelter();
        if(carrying().isEmpty()&&freeForWork()&&fitForWork()&&value!=null&&value.usable(entity)) {
            var item=recoveredItem;
            if(recoverable(value,item)&&!itemStand.refused(entity,item)&&entity.life().reachable(item.blockPosition(),false))
                out.add(plan("recover",item.getUUID(),()->carrying().isEmpty()&&freeForWork()&&fitForWork()&&recoverable(value,item),()->beginPickup(item)));
        }
        return out;
    }
    private boolean beginPickup(ItemEntity item) {
        if(!item.isAlive()||item.hasPickUpDelay())return false;
        targetItem=item;task=Task.PICKUP;ticks=0;return true;
    }
    private boolean hungryAndEmpty() { return carrying().isEmpty()&&entity.life().canEat(); }
    /** Everything the household could do now, in the order the old chores came. The look may spend search budget and keep its own
     *  memory (what it found), and nothing else: every start is a plan that {@code begin} commits. */
    private List<Plan> routine() {
        var out=new ArrayList<Plan>();
        var value=shelter();boolean housed=value!=null&&value.usable(entity);
        if(!housed&&displacedAtHome(value)&&!takeoverDiscovered(value)) {
            if(DenTakeover.perceivesOnlyOwnFamily(entity,value)) {
                out.add(plan("rejoin_home",value.getBlockPos(),
                        ()->displacedAtHome(shelter())&&DenTakeover.perceivesOnlyOwnFamily(entity,shelter()),
                        ()->{
                            var den=shelter();
                            if(den==null||!choose(den))return false;
                            clearDiscoveredTakeover();
                            GameplayLog.event(entity,"habitat","den reclaimed own_family den={}",den.getBlockPos().toShortString());
                            return true;
                        }));
            }
            addRest(out,null);
            return out;
        }
        if(!housed&&homes.relocationWanted(value)) {
            homes.lookRelocation(value);
            return out;
        }
        if(!housed) {
            if(hasNestProject())return out; // tick() drops a nest project with no valid home
            if(residence()==Residence.HOUSED&&home==null)
                GameplayLog.limited(entity,"habitat","care.housed",6000,"housed by care nest address={} no vagrant project",entity.life().homeStand());
            if(freeForWork()&&!entity.mind().feeling().mourning()&&!entity.mind().feeling().prefersPartingGaze()&&homes.vagrantWanted()) {
                var work=homes.lookVagrant();
                if(work!=null)out.add(plan("vagrant_"+work.kind(),work.target(),()->freeForWork()&&homes.vagrantWanted(),()->homes.beginVagrant(work)));
            }
            addRest(out,null);
            return out;
        }
        if(entity.forageTrip().provisioningFirst())return out;
        boolean outing=entity.independence().householdOuting();
        if(hungryAndEmpty()) {
            if(value.hasFoodFor(entity)) {
                if(!entity.wintering().usesWinterStores()&&wayOpen(value.pile())) {
                    var bed=value.bed(entity.getUUID());
                    out.add(plan("food",bed,()->hungryAndEmpty()&&value.hasFoodFor(entity)&&!entity.wintering().usesWinterStores()&&wayOpen(value.pile()),
                            ()->{task=Task.FOOD;targetBlock=bed;ticks=0;return true;}));
                }
            } else if(!outing) {
                var meal=peekGranaryTake();
                if(meal!=null&&wayOpen(meal.pile()))out.add(plan("granary_take",meal.pile().getBlockPos(),
                        ()->hungryAndEmpty()&&!value.hasFoodFor(entity)&&!meal.pile().isRemoved()&&wayOpen(meal.pile()),()->{
                    if(!beginGranary(Task.GRAIN_TAKE,meal.pile()))return false;
                    stealing=meal.stealing();return true;}));
            }
        }
        if(!freeForWork())return out;
        if(carrying().isEmpty()&&!outing) {
            var pile=rationPile(value);
            if(pile!=null)out.add(plan("ration",pile.getBlockPos(),()->carrying().isEmpty()&&freeForWork()&&!pile.isRemoved(),()->beginGranary(Task.RATION,pile)));
            addRest(out,value);
        }
        boolean gazing=entity.mind().feeling().prefersPartingGaze();
        if(gazing) {
            if(!stockFirst()||!carrying().isEmpty()&&!carrying().is(YukkuriEntity.FOOD))return out;
        } else {
            var nest=peekNest(value);
            if(nest!=null)out.add(plan("nest",nest.target(value),()->nestEligible(value),()->startNest(value,nest)));
            if(homes.extensionWanted(value)) {
                var dig=homes.lookExtension(value);
                if(dig!=null)out.add(plan("extension",value.getBlockPos(),()->homes.extensionWanted(value),()->homes.startExtension(value,dig)));
            }
            if(homes.relocationWanted(value)) {
                homes.lookRelocation(value);
                return out;
            }
        }
        if(hasNestProject())return out;
        // Young residents eat and observe the season, but do not maintain the household before their nest gate.
        if(!entity.family().adult()&&!entity.childhood().canLiveIndependently()) {
            if(!carrying().isEmpty()&&entity.life().dryStand(entity.blockPosition()))out.add(plan("set_down",null,()->!carrying().isEmpty(),()->{dropCarrying();return true;}));
            return out;
        }
        if(!gazing) {
            var shared=seasonal.lookShare(value);
            if(shared!=null)out.add(plan("share",shared,()->carrying().isEmpty()&&seasonal.shareReady(),()->{seasonal.shareStart(shared);return true;}));
        }
        if(carrying().isEmpty()&&(entity.settlement().society().dejected()||!entity.settlement().duties().carrying().isEmpty()))return out;
        boolean mayWork=EventHooks.canEntityGrief(level(),entity)&&fitForWork();
        if(!carrying().isEmpty()) {
            if(!mayWork)out.add(plan("set_down",null,()->!carrying().isEmpty(),()->{dropCarrying();return true;}));
            else out.add(plan(carrying().is(ModItems.WASTE.get())?"clean":"deposit",null,()->!carrying().isEmpty()&&EventHooks.canEntityGrief(level(),entity)&&fitForWork(),
                    ()->{task=carrying().is(ModItems.WASTE.get())?Task.CLEAN:Task.DEPOSIT;ticks=0;return true;}));
            return out;
        }
        if(!mayWork)return out;
        if(!gazing) {
            var item=value.wasteInside().stream().filter(it->!it.hasPickUpDelay()&&!itemStand.refused(entity,it)).findFirst().orElse(null);
            if(item==null)item=level().getEntitiesOfClass(ItemEntity.class,entity.getBoundingBox().inflate(10),it->it.isAlive()&&!it.hasPickUpDelay()&&!itemStand.refused(entity,it)
                    &&(wantsMaterial(value,it.getItem())||recoverable(value,it)))
                    .stream().sorted(Comparator.<ItemEntity>comparingDouble(entity::distanceToSqr)).limit(3)
                    .filter(it->entity.life().reachable(it.blockPosition(),false)).findFirst().orElse(null);
            if(item!=null){var found=item;out.add(plan("pickup",found.getUUID(),()->carrying().isEmpty()&&freeForWork()&&fitForWork()&&found.isAlive(),()->beginPickup(found)));}
        }
        if(harvestWanted(value)) {
            var site=plants.look(entity.blockPosition(),8,pos->true);
            if(site!=null)out.add(plan("harvest",site.block(),()->carrying().isEmpty()&&harvestWanted(value)&&mayWorkNow(),()->beginHarvest(site)));
        }
        return out;
    }
    private boolean mayWorkNow() { return EventHooks.canEntityGrief(level(),entity)&&fitForWork(); }
    private void addRest(List<Plan> out,ShelterBlockEntity value) {
        var rest=seasonal.lookRest(value);
        if(rest!=null)out.add(plan("rest",rest.at(),()->seasonal.restHolds(rest),()->{seasonal.commitRest(rest);return true;}));
    }
    static boolean nestBedding(ItemStack stack) {
        return stack.is(ItemTags.LEAVES)||stack.is(Items.SHORT_GRASS)||stack.is(Items.WHEAT);
    }
    /** A late child builds only at its actual inherited burrow bed, never by creating or destroying blocks. */
    private boolean nestEligible(ShelterBlockEntity value) {
        return value!=null&&value.kind()==ShelterBlock.Kind.BURROW&&value.owns(entity.getUUID())&&value.usable(entity)
                &&(entity.family().readyForOwnNest()||entity.family().adult()&&value.nestPortions(entity.getUUID())>0)&&!value.privateNest(entity.getUUID())
                &&!entity.life().needsFood()&&!entity.life().hasUrgentNeed()&&!entity.independence().householdOuting()
                &&(!hasNestProject()||sameNestHome(value));
    }
    /** What a late child or a nest-building adult would do next at its own bed: build with what it holds or has laid, or gather
     *  bedding from a plant or a loose portion nearby. */
    private record NestWork(Task task,PlantBedding.Site site,ItemEntity item) {
        Object target(ShelterBlockEntity value) { return site!=null?site.block():item!=null?item.getUUID():value.getBlockPos(); }
    }
    private NestWork peekNest(ShelterBlockEntity value) {
        if(!nestEligible(value))return null;
        if(!carrying().isEmpty()&&!nestBedding(carrying())||!nestMaterial().isEmpty()&&!nestBedding(nestMaterial()))return null;
        if(!carrying().isEmpty()||value.nestPortions(entity.getUUID())>0)return new NestWork(Task.NEST_BUILD,null,null);
        return peekNestBedding(value);
    }
    private boolean startNest(ShelterBlockEntity value,NestWork work) {
        if(!nestEligible(value))return false;
        // A child that grew out of the family nest first takes a cell of its own.
        if(value.sharesBed(entity.getUUID())&&!value.separate(entity))return false;
        if(!carrying().isEmpty()&&!nestBedding(carrying()))return false;
        if(!nestMaterial().isEmpty()&&!nestBedding(nestMaterial()))return false;
        if(!carrying().isEmpty()&&nestHome==null)nestHome=GlobalPos.of(level().dimension(),value.getBlockPos());
        if(work.task()==Task.NEST_BUILD) {
            task=Task.NEST_BUILD;targetBlock=value.bed(entity.getUUID());targetItem=null;ticks=buildTicks=0;return true;
        }
        return beginNestBedding(work);
    }
    boolean hasNestProject() { return nestHome!=null; }
    private boolean sameNestHome(ShelterBlockEntity value) {
        return nestHome!=null&&nestHome.dimension().equals(entity.level().dimension())&&value!=null&&nestHome.pos().equals(value.getBlockPos());
    }
    private boolean nestProjectValid() {
        var value=shelter();
        return sameNestHome(value)&&value.owns(entity.getUUID())&&!value.privateNest(entity.getUUID());
    }
    /** Invalid projects release every real reserved portion at the current location, retrying after a failed spawn. */
    private void cancelNestProject() {
        if(!hasNestProject())return;
        dropCarrying();
        if(carrying().isEmpty())nestHome=null;
    }
    private boolean nearNest(ShelterBlockEntity value,BlockPos pos) {
        return value.beds().stream().anyMatch(bed->bed.distSqr(pos)<=9);
    }
    /** Select one physical bedding portion close to this home; blocks and paper never count as nest material. */
    private NestWork peekNestBedding(ShelterBlockEntity value) {
        var site=plants.look(value.bed(entity.getUUID()),4,pos->nearNest(value,pos));
        if(site!=null)return new NestWork(Task.NEST_HARVEST,site,null);
        var item=level().getEntitiesOfClass(ItemEntity.class,value.interior().inflate(3),it->it.isAlive()&&!it.hasPickUpDelay()&&!itemStand.refused(entity,it)
                &&nearNest(value,it.blockPosition())&&nestBedding(it.getItem())
                &&entity.life().reachable(it.blockPosition(),false)).stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
        return item==null?null:new NestWork(Task.NEST_PICKUP,null,item);
    }
    private boolean beginNestBedding(NestWork work) {
        if(work.task()==Task.NEST_HARVEST) {
            if(!plants.begin(work.site()))return false;
            task=Task.NEST_HARVEST;targetBlock=null;targetItem=null;ticks=0;return true;
        }
        if(!work.item().isAlive()||work.item().hasPickUpDelay())return false;
        targetItem=work.item();task=Task.NEST_PICKUP;targetBlock=null;ticks=0;return true;
    }
    /** The nest build ran out of material: look again and set about the next portion (inside the running errand). */
    private boolean findNestBedding(ShelterBlockEntity value) {
        var work=peekNestBedding(value);
        return work!=null&&beginNestBedding(work);
    }
    private void takeNestMaterial(ShelterBlockEntity value,ItemStack material) {
        if(nestHome==null)nestHome=GlobalPos.of(level().dimension(),value.getBlockPos());
        carry(material);
    }
    private boolean harvestWanted(ShelterBlockEntity value) {
        return wantsHarvest(value)&&(wantsBeddingHarvest(value,new ItemStack(Items.SHORT_GRASS))||FamilyProvision.letsGatherStock(entity));
    }
    private boolean beginHarvest(PlantBedding.Site site) {
        if(!plants.begin(site))return false;
        targetBlock=null;targetItem=null;task=Task.HARVEST;ticks=0;return true;
    }
    public boolean canContinue() {
        if(task.expired(ticks))return false;
        if(task==Task.RELOCATE)return entity.isAlive()&&!entity.isPanicking()&&!entity.isPassenger()&&!entity.operations().active()
                &&!entity.isInWaterOrBubble()&&!entity.isOnFire()&&homes.travelContinues();
        if(!active()||!ready())return false;
        if(task==Task.RELOCATE_ASSIGN)return homes.relocationPending();
        if(task==Task.FIND_HOME)return freeForWork()&&homes.vagrantWanted();
        if(task==Task.INSPECT_DEN)return homes.canInspectContinue();
        if(task==Task.CONFRONT_SQUATTER)return homes.canConfrontContinue();
        if (task == Task.CHECK_PILE) return respondingToRaid();
        if(entity.mind().feeling().prefersPartingGaze()&&!meal()&&!rationLoad
                && task!=Task.RATION&&task!=Task.STAY&&task!=Task.SIESTA&&!supplyingHungryChild())return false;
        if(!freeForWork() && switch(task) {
            case RATION, SHARE, NEST_PICKUP, NEST_HARVEST, NEST_BUILD, PICKUP, HARVEST, SURFACE_NEST -> true;
            default -> false;
        })return false;
        if(task!=Task.RATION&&carrying().isEmpty()&&entity.forageTrip().provisioningFirst())return false;
        if(meal()&&task!=Task.EAT_SHELTER&&!carrying().isEmpty())return false;
        if(task==Task.DIG)return homes.canDigContinue();
        if(task==Task.ROAM)return homes.canRoamContinue();
        if(task==Task.SURFACE_NEST)return homes.canBuildSurfaceNest();
        if(task==Task.SIESTA)return seasonal.canSiestaContinue();
        if(task==Task.STAY)return seasonal.canStayContinue();
        if(task==Task.NEST_PICKUP||task==Task.NEST_HARVEST||task==Task.NEST_BUILD)return nestEligible(shelter())&&(task!=Task.NEST_HARVEST||EventHooks.canEntityGrief(level(),entity));
        return homeStand()!=null&&(meal()||EventHooks.canEntityGrief(level(),entity))
                &&(!entity.independence().householdOuting()||!carrying().isEmpty()||task==Task.FOOD&&outingMealAvailable())
                &&(meal()||!carrying().isEmpty()||!entity.settlement().society().dejected())
                &&(meal()||fitForWork());
    }
    public void tickGoal() {
        if(!canContinue()){stop();return;}ticks++;
        if (task == Task.CHECK_PILE) {
            if (loss.inspect(entity, level())) { loss = null; stop(); }
            return;
        }
        if(task==Task.RELOCATE_ASSIGN){if(!homes.tickRelocationAssign()&&task==Task.RELOCATE_ASSIGN)stop();return;}
        if(task==Task.FIND_HOME){homes.tickFindHome();return;}
        if(task==Task.INSPECT_DEN){homes.tickInspect();return;}
        if(task==Task.CONFRONT_SQUATTER){homes.tickConfront();return;}
        if(task==Task.RELOCATE){homes.tickRelocationTravel();return;}
        if(task==Task.DIG){homes.tickDig();return;}
        if(task==Task.ROAM){homes.tickRoam();return;}
        if(task==Task.SURFACE_NEST){homes.tickSurfaceNest(plants);return;}
        var value=shelter();
        if(task==Task.STAY||task==Task.SIESTA){seasonal.tickRest(value);return;}
        if(task==Task.SHARE){seasonal.tickShare(value);return;}
        if(task==Task.RATION) {
            var pile=granaryPile();
            if(pile==null){stop();return;}
            if(!mouth(pile))return;
            var food=Rations.fetchTake(entity,value,pile);
            if(food.isEmpty()){stop();return;}
            carry(food);rationLoad=true;task=Task.DEPOSIT;ticks=0;contact.reset();return;
        }
        if(task==Task.EAT_SHELTER) {
            if(carrying().isEmpty()){eatAwayFrom=null;stop();return;}
            boolean rainNow=level().isRaining()&&io.github.longshou.mcyukkuri.status.Sky.rainOn(entity);
            boolean smellyNow=io.github.longshou.mcyukkuri.body.RemainsRot.feltPressure(entity,entity.position())>0;
            if(!rainNow&&!smellyNow||ticks>=180) {
                var portion=oral().takeOne(HABITAT);
                if(!portion.isEmpty()&&!entity.life().beginMeal(portion,null,false)) {
                    if(oral().canHold(HABITAT))oral().add(HABITAT,portion);else entity.spawnAtLocation(portion);
                }
                eatAwayFrom=null;stop();return;
            }
            if(targetBlock==null) {
                if(rainNow&&value!=null&&value.usable(entity))targetBlock=value.bed(entity.getUUID());
                else if(eatAwayFrom!=null) {
                    var dest=entity.status().reactions().threat().flight().destination(eatAwayFrom,8);
                    if(dest!=null)targetBlock=BlockPos.containing(dest);
                }
            }
            if(targetBlock!=null)SurfaceApproach.walk(entity,Vec3.atBottomCenterOf(targetBlock),.95);
            return;
        }
        if(task==Task.GRAIN_TAKE) {
            var pile=granaryPile();
            if(pile==null||entity.life().avoidsField(pile.getBlockPos())){stop();return;}
            if(!mouth(pile))return;
            int before = pile.food();
            var food=pile.take(entity.life()::seeksFood);
            if(!food.isEmpty()) {
                var at = Vec3.atCenterOf(pile.getBlockPos());
                boolean eatAway = level().isRaining() && io.github.longshou.mcyukkuri.status.Sky.rainOn(entity)
                        || io.github.longshou.mcyukkuri.body.RemainsRot.feltPressure(entity, at) > 0;
                if(eatAway && oral().canHold(HABITAT)) {
                    if(stealing){String line = SpeciesLife.theftLine(entity, CommunityRules.granaryWitness(entity) != null); if(!line.isEmpty())Performances.play(entity, "joy.tell_steal", Facts.of(line)); CommunityRules.granaryTheft(entity,pile.getBlockPos());PileTheft.report(level(),pile,entity,before);}
                    else if(Rations.governs(entity))Rations.ateAllowance(entity);
                    carry(food);moveLoad=false;stealing=false;eatAwayFrom=at;targetBlock=null;task=Task.EAT_SHELTER;ticks=0;return;
                }
                if(!entity.life().beginMeal(food,null,false))pile.returnFood(food);
                else if(stealing){String line = SpeciesLife.theftLine(entity, CommunityRules.granaryWitness(entity) != null); if(!line.isEmpty())Performances.play(entity, "joy.tell_steal", Facts.of(line)); CommunityRules.granaryTheft(entity,pile.getBlockPos());PileTheft.report(level(),pile,entity,before);}
                else if(Rations.governs(entity))Rations.ateAllowance(entity);
            }
            stealing=false;stop();return;
        }
        if(task==Task.GRAIN_PUT) {
            var pile=granaryPile();
            if(pile==null||carrying().isEmpty()){task=Task.DEPOSIT;ticks=0;return;}
            if(!mouth(pile))return;
            var stack=carrying();
            var remainder=pile.returnFood(stack);
            int moved=stack.getCount()-remainder.getCount();
            if(remainder.isEmpty())oral().takeFirst(HABITAT);else stack.setCount(remainder.getCount());
            GameplayLog.event(entity,"habitat","granary deposit store={} moved={} carried={} stock={}",
                    pile.getBlockPos(),moved,carrying().getCount(),pile.food());
            if(!carrying().isEmpty()&&entity.life().dryStand(entity.blockPosition()))dropCarrying();
            stop();return;
        }
        if(task==Task.FOOD) {
            var pile=value.pile();
            if(pile==null){stop();return;}
            if(mouth(pile)) {
                var food=value.takeFood(entity);
                if(!food.isEmpty()) {
                    var at = Vec3.atCenterOf(pile.getBlockPos());
                    boolean eatAway = level().isRaining() && io.github.longshou.mcyukkuri.status.Sky.rainOn(entity)
                            || io.github.longshou.mcyukkuri.body.RemainsRot.feltPressure(entity, at) > 0;
                    if(eatAway && oral().canHold(HABITAT)) {
                        carry(food);moveLoad=false;eatAwayFrom=at;targetBlock=null;task=Task.EAT_SHELTER;ticks=0;return;
                    }
                    if(!entity.life().beginMeal(food,null,false))carry(value.returnFood(food));
                }
                stop();
            }
        } else if(task==Task.NEST_PICKUP) {
            if(targetItem==null||!targetItem.isAlive()||targetItem.hasPickUpDelay()||!nestEligible(value)
                    ||!nearNest(value,targetItem.blockPosition())||!nestBedding(targetItem.getItem())){stop();return;}
            if(takes(one->takeNestMaterial(value,one))) {
                GameplayLog.event(entity,"habitat","pickup item={} count=1 source={} remaining={} purpose=nest_material",
                        carrying().getItem(),targetItem.getUUID(),targetItem.getItem().getCount());
                targetItem=null;ticks=0;
                task=Task.NEST_BUILD;targetBlock=value.bed(entity.getUUID());buildTicks=0;
            }
        } else if(task==Task.NEST_HARVEST) {
            var portion=plants.tick();
            if(!portion.isEmpty()){takeNestMaterial(value,portion);ticks=0;task=Task.NEST_BUILD;targetBlock=value.bed(entity.getUUID());}
            else if(!plants.active())stop();
        } else if(task==Task.NEST_BUILD) {
            if(targetBlock==null||!targetBlock.equals(value.bed(entity.getUUID()))||!nestEligible(value)){stop();return;}
            if(SurfaceApproach.walk(entity,Vec3.atBottomCenterOf(targetBlock),.65)) {
                int portions=value.nestPortions(entity.getUUID()),work=value.nestWork(entity.getUUID());
                if(work>=portions*60&&portions<2){
                    if(carrying().isEmpty()){if(!findNestBedding(value))stop();return;}
                    if(!value.layNestPortion(entity,carrying().copyWithCount(1))){stop();return;}
                    var portion=oral().takeOne(HABITAT);
                    GameplayLog.event(entity,"habitat","nest material home={} item={} count=1 portions={}",
                            value.getBlockPos(),portion.getItem(),value.nestPortions(entity.getUUID()));
                }
                SurfaceApproach.face(entity,(work/20%4)*90);
                if(value.workOnNest(entity)){
                    GameplayLog.event(entity,"habitat","nest complete home={} bed={} usedPortions={}",value.getBlockPos(),targetBlock,portions);
                    nestHome=null;entity.mind().felt(EmotionEvent.COMFORTED); Performances.play(entity, "joy.neighbor_peace", Facts.of("gentle"));stop();
                }
            }
        } else if(task==Task.PICKUP) {
            if(targetItem==null||!targetItem.isAlive()||targetItem.hasPickUpDelay()
                    ||!(targetItem.getItem().is(ModItems.WASTE.get())&&value.contains(targetItem.blockPosition())
                    ||wantsMaterial(value,targetItem.getItem())||recoverable(value,targetItem)
                    ||ItemStack.isSameItemSameComponents(targetItem.getItem(),carrying()))){stop();return;}
            if(takes(one->{if(carrying().isEmpty())carry(one);else carrying().grow(1);})) {
                GameplayLog.event(entity,"habitat","pickup item={} count=1 source={} remaining={} holder=mouth carried={}",
                        carrying().getItem(),targetItem.getUUID(),targetItem.getItem().getCount(),carrying().getCount());
                targetItem=moreForCheeks();ticks=0;
                if(targetItem==null)task=carrying().is(ModItems.WASTE.get())?Task.CLEAN:Task.DEPOSIT;
            }
        } else if(task==Task.HARVEST) {
            if(!wantsHarvest(value)){stop();return;}
            var portion=plants.tick();
            if(!portion.isEmpty()){carry(portion);task=Task.DEPOSIT;ticks=0;}
            else if(!plants.active())stop();
        } else if(task==Task.DEPOSIT) {
            // Food goes onto the forage pile by mouth contact; lining and repair materials are still worked in at the bed.
            boolean stock=carrying().is(YukkuriEntity.FOOD)&&(!value.needsMaterial(carrying())||stockFirst());
            if(stock) {
                var pile=value.ensurePile();
                if(pile==null){if(entity.life().dryStand(entity.blockPosition()))dropCarrying();stop();return;}
                if(!rationLoad&&value.foodSpace(carrying())==0&&startGranaryPut())return;
                if(!mouth(pile))return;
                depositCarried(value,true);
            } else if(approach(value.bed(entity.getUUID()))) {
                depositCarried(value,false);
            }
        } else if(task==Task.CLEAN) {
            BlockPos outside=value.entrance().relative(value.facing(),2);
            if(!entity.life().dryStand(outside)){stop();return;}
            if(approach(outside)){
                dropCarrying();
                if(carrying().isEmpty()){value.cleaned();entity.species().chore();}
                stop();
            }
        }
    }
    /** Walks to the wanted item and takes one of it with the mouth; true in the tick {@code into} has it. One it cannot take is left. */
    private boolean takes(Consumer<ItemStack> into) {
        var took=itemStand.fetch("habitat_item",entity,targetItem,1,travel,0,one->{into.accept(one);return true;});
        if(took==Take.GONE)stop();
        return took==Take.TAKEN;
    }
    boolean approach(BlockPos pos) {
        var stand = Vec3.atBottomCenterOf(pos);
        var result = travel.tick("habitat", entity, stand, 1, () -> entity.distanceToSqr(stand) < .64);
        if (result == IntentRunner.Result.DONE) return true;
        if (result != IntentRunner.Result.RUNNING) stop();
        return false;
    }
    IntentRunner.Result relocate(BlockPos bed, ShelterBlockEntity home) {
        var stand = Vec3.atBottomCenterOf(bed);
        return travel.tick("relocate", entity, stand, 1,
                () -> entity.distanceToSqr(stand) <= 1 && home.contains(entity.blockPosition()));
    }
    void startRelocationTravel(BlockPos bed) {
        entity.getNavigation().stop();
        task=Task.RELOCATE;targetBlock=bed;ticks=0;
    }
    PlantBedding.Site lookSurfaceBedding(BlockPos nest) { return plants.look(nest, 10, pos -> !pos.closerThan(nest, 3)); }
    boolean beginBedding(PlantBedding.Site site) { return plants.begin(site); }
    boolean surfaceBeddingDeferred() { return plants.refused(); }
    public void stop() { travel.stop(); if(task==Task.RELOCATE)entity.family().carry().endFlight();
            if(entity.level() instanceof ServerLevel level)SearchBudget.cancel(level,entity,Purpose.GRANARY,0);
            stealing=rationLoad=false;homes.stop(task);plants.stop();contact.reset();seasonal.resetLoad();task=Task.NONE;targetItem=null;targetBlock=null;
            seasonal.clearShareTarget();granary=null;wait=(int)(80/entity.species().traits().chore());ticks=buildTicks=0;entity.getNavigation().stop(); }
    /** Cheek pouches (Reimu only): the next portion of the same food lying close by, up to the species' capacity (never past the mouth's). */
    private ItemEntity moreForCheeks() {
        if(!carrying().is(YukkuriEntity.FOOD)||carrying().getCount()>=Math.min(entity.species().cheekCapacity(),MouthOccupancy.capacity(entity)))return null;
        return level().getEntitiesOfClass(ItemEntity.class,entity.getBoundingBox().inflate(2.5),it->it.isAlive()&&!it.hasPickUpDelay()
                        &&!itemStand.refused(entity,it)&&ItemStack.isSameItemSameComponents(it.getItem(),carrying()))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }
    /** One portion at a time goes onto the pile (it only takes single portions); a full cheek is emptied by repeated mouth contact. */
    private void depositCarried(ShelterBlockEntity value,boolean stock) {
        var portion=carrying().copyWithCount(1);
        int before=value.food();
        if(!(stock?value.depositFood(portion):value.deposit(portion))) {
            GameplayLog.limited(entity,"habitat","deposit_refused",200,"deposit refused home={} item={} carried={}",value.getBlockPos(),carrying().getItem(),carrying().getCount());
            if(entity.life().dryStand(entity.blockPosition()))dropCarrying();
            stop();return;
        }
        var item=carrying().getItem();
        oral().takeOne(HABITAT);entity.species().chore();
        int after=value.food();
        GameplayLog.event(entity,"habitat","deposit home={} item={} moved=1 carried={} stock={} migrant={} ration={}",
                value.getBlockPos(),item,carrying().getCount(),after,moveLoad,rationLoad);
        if(!carrying().isEmpty()){contact.reset();ticks=0;return;}
        moveLoad=false;
        if(after>before)entity.species().countStock(after);
        if(stock&&recovering()) {
            recoverUntil=0;
            recoveredItem=null;
            boolean bold=entity.life().personality().temperament().is(Temperament.Gate.BOLDISH);
            boolean shown=Performances.play(entity,bold?"joy.doll_reclaim":"joy.rescued_joy",Facts.of(""));
            GameplayLog.event(entity,"settlement","den raid food recovered home={} stock={} bold={} shown={}",value.getBlockPos(),after,bold,shown);
        }
        stop();
    }
    public void interruptOnHurt() {
        dropCarrying();
        if (active()) stop();
    }
    public void dropCarrying() {
        while (!carrying().isEmpty()) {
            var stack = carrying();
            var drop = ItemContact.releaseSupported(entity, stack, 100);
            if (drop == null) {
                GameplayLog.limited(entity,"habitat","drop_refused",200,"drop refused item={} count={} task={}",stack.getItem(),stack.getCount(),task);
                return;
            }
            oral().takeFirst(HABITAT);
            GameplayLog.event(entity,"habitat","drop item={} count={} task={} drop={}",stack.getItem(),stack.getCount(),task,drop.getUUID());
        }
        moveLoad=garbageLoad=false;
    }
    YukkuriEntity entity() { return entity; }
    int ticks() { return ticks; }
    void resetTicks() { travel.stop(); ticks=0; }
    /** A home project (dig, surface nest, nest build, roam for a site) outranks the stroll goal while it runs: its start and end are logged. */
    void task(Task next) {
        if (next != task && (project(next) || project(task))) GameplayLog.event(entity,"habitat","project task={} -> {}",task,next);
        task=next;
    }
    private static boolean project(Task t) { return t==Task.DIG||t==Task.ROAM||t==Task.SURFACE_NEST||t==Task.NEST_BUILD; }
    Task task() { return task; }
    BlockPos targetBlock() { return targetBlock; }
    void targetBlock(BlockPos next) { targetBlock=next; }
    boolean avoidsHome(BlockPos pos) {
        long now = level().getGameTime();
        Long until = avoidHomes.get(pos);
        if (until == null) return false;
        if (now >= until) { avoidHomes.remove(pos); return false; }
        return true;
    }
    void avoidHome(BlockPos pos, long duration) {
        long now = level().getGameTime();
        avoidHomes.entrySet().removeIf(e -> now >= e.getValue());
        BlockPos key = pos.immutable();
        avoidHomes.remove(key);
        while (avoidHomes.size() >= 16) {
            var it = avoidHomes.entrySet().iterator();
            it.next();
            it.remove();
        }
        avoidHomes.put(key, now + duration);
        if (key.equals(discoveredTakeover)) discoveredTakeover = null;
    }
    void noteDenEvicted(BlockPos pos, long now) {
        avoidHome(pos, EmptyNestBalance.EVICTED_AVOID_TICKS);
        lastDenLossAt = now;
    }
    void noteNeighborDenLoss(long now) {
        if (now > neighborDenLossAt) neighborDenLossAt = now;
    }
    long lastDenLossAt() { return lastDenLossAt; }
    public double ownLossMemory(long now) {
        return lastDenLossAt <= 0L ? 0.0 : EmptyNestBalance.memoryWeight(now - lastDenLossAt, EmptyNestBalance.OWN_LOSS_MEMORY_TICKS);
    }
    public double neighborLossMemory(long now) {
        return neighborDenLossAt <= 0L ? 0.0 : EmptyNestBalance.memoryWeight(now - neighborDenLossAt, EmptyNestBalance.NEIGHBOR_LOSS_MEMORY_TICKS);
    }
    void releaseAfterEviction(ShelterBlockEntity lost) {
        if (home != null && home.pos().equals(lost.getBlockPos())) {
            GameplayLog.event(entity, "habitat", "home evicted home={} task={} carried={}", home, task, carrying().getCount());
            home = null;
            discoveredTakeover = null;
            cancelNestProject();
            stop();
            homes.addressChanged();
        }
    }
    /** Structural check: {@code value} is still a sound, unflooded burrow held by someone else (or sealed) and not avoided. */
    public boolean displacedAtHome(ShelterBlockEntity value) {
        return value != null && value.kind() == ShelterBlock.Kind.BURROW && !value.owns(entity.getUUID())
                && value.sound() && !value.flooded() && !avoidsHome(value.getBlockPos())
                && (!value.residentIds().isEmpty() || DenBarrier.sealed(value));
    }
    boolean takeoverDiscovered(ShelterBlockEntity value) {
        return displacedAtHome(value) && discoveredTakeover != null && discoveredTakeover.equals(value.getBlockPos());
    }
    void noteTakeoverDiscovered(BlockPos pos) {
        BlockPos next = pos.immutable();
        if (next.equals(discoveredTakeover)) return;
        discoveredTakeover = next;
        GameplayLog.event(entity, "habitat", "den takeover discovered den={}", next.toShortString());
    }
    void clearDiscoveredTakeover() { discoveredTakeover = null; }
    ItemStack useCarriedMoveLoad() {
        var stack = oral().takeFirst(HABITAT);
        moveLoad = false;
        return stack;
    }
    /** Atomically shifts this body's {@code FORAGE} load into {@code HABITAT} move food so discovery never drops it. */
    public boolean absorbForageLoad() {
        if (oral().stack(MouthOccupancy.Purpose.FORAGE).isEmpty()) return false;
        if (!oral().transferPurpose(MouthOccupancy.Purpose.FORAGE, HABITAT)) return false;
        moveLoad = true;
        garbageLoad = false;
        return true;
    }
    void carry(ItemStack next) { oral().set(HABITAT,next);moveLoad=garbageLoad=false; }
    ItemStack useCarriedPortion() { return oral().takeOne(HABITAT); }
    void resetContact() { contact.reset(); }
    int quarrelCooldown() { return seasonal.quarrelCooldown(); }
    void quarrelCooldown(int ticks) { seasonal.quarrelCooldown(ticks); }

    public CompoundTag save() {
        var tag=new CompoundTag();FamilyData.putPosition(tag,"Home",home);
        FamilyData.putPosition(tag,"NestHome",nestHome);
        if(!carrying().isEmpty()) {
            tag.put("Carrying",carrying().save(entity.registryAccess()));
            tag.putBoolean("MoveLoad",moveLoad);
            if (garbageLoad) tag.putBoolean("GarbageLoad", true);
        }
        if(!nestMaterial().isEmpty())tag.put("NestMaterial",nestMaterial().save(entity.registryAccess()));
        long now = entity.level().getGameTime();
        avoidHomes.entrySet().removeIf(e -> now >= e.getValue());
        if (!avoidHomes.isEmpty()) {
            var list = new ListTag();
            avoidHomes.forEach((pos, until) -> {
                var entry = new CompoundTag();
                entry.putLong("Pos", pos.asLong());
                entry.putLong("Until", until);
                list.add(entry);
            });
            tag.put("AvoidHomes", list);
        }
        if (lastDenLossAt > 0L) tag.putLong("LastDenLossAt", lastDenLossAt);
        if (neighborDenLossAt > 0L) tag.putLong("NeighborDenLossAt", neighborDenLossAt);
        return tag;
    }
    public void load(CompoundTag tag) {
        homes.resetTransient();
        home=FamilyData.position(tag,"Home");nestHome=FamilyData.position(tag,"NestHome");
        var primary = ItemStack.parseOptional(entity.registryAccess(), tag.getCompound("Carrying"));
        var bedding = ItemStack.parseOptional(entity.registryAccess(), tag.getCompound("NestMaterial"));
        oral().restoreItems(HABITAT, List.of(primary, bedding).stream().filter(stack -> !stack.isEmpty()).toList());
        moveLoad=!carrying().isEmpty()&&tag.getBoolean("MoveLoad");
        garbageLoad=!carrying().isEmpty()&&tag.getBoolean("GarbageLoad");
        avoidHomes.clear();
        for (var raw : tag.getList("AvoidHomes", Tag.TAG_COMPOUND)) {
            if (avoidHomes.size() >= 16) break;
            var entry = (CompoundTag) raw;
            if (entry.contains("Pos") && entry.contains("Until"))
                avoidHomes.put(BlockPos.of(entry.getLong("Pos")), entry.getLong("Until"));
        }
        lastDenLossAt = Math.max(0L, tag.getLong("LastDenLossAt"));
        neighborDenLossAt = Math.max(0L, tag.getLong("NeighborDenLossAt"));
        task=Task.NONE;targetItem=null;targetBlock=null;discoveredTakeover=null;ticks=buildTicks=0;seasonal.resetLoad();
        wait=20+entity.getRandom().nextInt(100);
    }
}
