package io.github.longshou.mcyukkuri.family;
import io.github.longshou.mcyukkuri.body.MouthPlacement;

import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.family.FamilyLife.Task;
import io.github.longshou.mcyukkuri.family.FamilyLife.Serving;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.motor.MouthReach.Take;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.InfantFood;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.settlement.Diet;
import io.github.longshou.mcyukkuri.settlement.ForageThreat;
import io.github.longshou.mcyukkuri.settlement.WildFood;
import io.github.longshou.mcyukkuri.world.SearchBudget;
import java.util.ArrayList;
import io.github.longshou.mcyukkuri.settlement.PileContact;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.social.Cannibalism;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** Real parent food reservation, mouth preparation and handoff. The owner retains the goal state. */
final class FamilyFeeding {
    /** How far off a parent goes for a portion, and brings one back to a newborn (blocks). */
    private static final int FOOD_REACH = 24;
    /** How long a parent chews a portion into mash (ticks). */
    static final int CHEW_TICKS = 40;
    private final FamilyLife o;
    /** A single real portion survives interruption and reload. */
    private ItemEntity foodSource;
    private RemainsEntity preySource;
    private BlockPos foodStore;
    private PileContact storeContact;
    private BlockPos plantSource;
    /** Where she stands to pick the plant: the plant itself on land, the dry bank cell above a water plant. */
    private BlockPos plantStand;
    /** Her own set-down hat she is going to for a portion, and the stand she reaches it from. */
    private PlacedHatEntity hatLarder;
    private Vec3 hatLarderStand;
    private int searchTicks, plantContact;
    private int careCarryTicks, careChewTicks;
    /** The food is through: she stays with the young to the end of the act. */
    private boolean handed;
    private final GoTo.Travel travel = new GoTo.Travel();
    private Vec3 searchStand;
    private final ItemContact.Stand itemStand = new ItemContact.Stand();
    private CareReleaseSite refusedIdleRelease;
    /** The meal of this tick could not begin or ended because no food is in reach: the chooser refuses it on {@link #facts}. */
    private boolean failed;

    FamilyFeeding(FamilyLife o) { this.o=o; }

    ItemStack carrying() { return mouth().stack(Purpose.CARE); }
    private MouthOccupancy mouth() { return o.entity().component(YukkuriComponents.MOUTH); }
    private void store(ItemStack stack) { mouth().set(Purpose.CARE, stack); refusedIdleRelease=null; }
    int chewTicks() { return careChewTicks; }
    String describe() { return "phase="+(o.task()!=Task.FEED_CHILD?"idle":handed?"finish":carrying().isEmpty()?"search":InfantFood.isMash(carrying())?"offer":"chew")
            +" searchTicks="+searchTicks+" drop="+(foodSource==null?"none":foodSource.getUUID())+" store="+foodStore
            +" plant="+plantSource+" larder="+(hatLarder==null?"none":hatLarder.getUUID())
            +" carrying="+carrying()+" chew="+careChewTicks+" contact="+o.entity().careApproach().contactTicks(); }
    String activity() {
        return handed ? Behaviors.CARE_FINISH : !carrying().isEmpty() && o.target()!=null && o.target().family().needsMash()
                && !InfantFood.isMash(carrying()) ? Behaviors.FAMILY_CHEW : Behaviors.FEED_CHILD;
    }
    boolean canContinue() {
        return careContinuationReady()&&(handed&&o.target()!=null&&o.target().isAlive()||validCareTarget())&&o.taskTicks()<1200;
    }
    void reset() {
        foodSource=null;preySource=null;foodStore=null;handed=false;
        travel.stop(); searchStand=null;itemStand.clear();
        hatLarder=null;hatLarderStand=null;
        clearPlant();searchTicks=0;
    }
    private void clearPlant(){plantSource=null;plantStand=null;plantContact=0;}
    void died() {
        if (carrying().is(ModItems.REMAINS.get())) { releaseCareFood("death"); return; }
        if(!carrying().isEmpty()) {
            var dropped=carrying().copy();
            var food=ItemContact.releaseSupported(o.entity(),carrying(),40);
            if(food!=null)store(ItemStack.EMPTY);
            GameplayLog.event(o.entity(),"family","carried care food on death item={} spawned={} remaining={}",
                    dropped,food==null?null:food.getUUID(),carrying());
        }
    }
    void save(CompoundTag tag) {
        tag.putInt("CareFoodTicks",careCarryTicks);
        tag.putInt("CareChewTicks",careChewTicks);
    }
    void load(CompoundTag tag) {
        careCarryTicks=Math.clamp(tag.getInt("CareFoodTicks"),0,200);
        careChewTicks=Math.clamp(tag.getInt("CareChewTicks"),0,CHEW_TICKS);
    }

    private boolean careContextReady() {
        return careContextReady(canHoldCarePortion());
    }

    private boolean careContextReady(boolean mouthAvailable) {
        return (o.adult()||o.subadult())&&!o.awaitingLanding()&&!o.entity().profile().houseBody()
                &&Participation.snapshot(o.entity()).physicalBase(false,false,false)&&!o.entity().predator().active()
                &&mouthAvailable&&!carrying().is(ModItems.REMAINS.get())&&!o.entity().independence().leaving()
                &&o.entity().independence().carrying().isEmpty()
                &&o.entity().settlement().duties().carrying().isEmpty()&&o.entity().house().carrying().isEmpty()
                &&(carriedCheck||!o.carry().mouthBusy());
    }

    private boolean canHoldCarePortion() {
        boolean free = carriedCheck ? mouth().canHoldAfterPuttingDownYoung(Purpose.CARE) : mouth().canHold(Purpose.CARE);
        return free && o.entity().life().mealTicks()==0;
    }
    /** Set only while asking whether a child on the carrier's own seat could be fed once it is put down. */
    private boolean carriedCheck;
    /** New care work needs a comfortable reserve; a started handoff uses the lower emergency boundary. */
    boolean careReady() {
        return careReady(canHoldCarePortion() || o.entity().habitat().canUseMoveFood());
    }

    private boolean careReady(boolean mouthAvailable) {
        var life=o.entity().life();
        return careContextReady(mouthAvailable)&&!life.hasUrgentNeed()&&life.nutrition()>=40&&life.energy()>=35;
    }
    private boolean careContinuationReady() {
        return careContextReady() && Participation.careContinuationReserve(Participation.snapshot(o.entity()));
    }

    /** True when another caregiver caring for {@code child} is already fetching/chewing/delivering food for it. */
    private boolean anotherCaregiverFeeding(YukkuriEntity child) {
        boolean selfFeeding = o.task() == Task.FEED_CHILD && o.target() == child;
        return !o.level().getEntitiesOfClass(YukkuriEntity.class, child.getBoundingBox().inflate(FOOD_REACH), other -> {
            if (other == o.entity() || !other.isAlive() || !other.family().caresFor(child)) return false;
            if (other.family().task() != Task.FEED_CHILD || other.family().target() != child) return false;
            return !selfFeeding || other.getUUID().compareTo(o.entity().getUUID()) < 0;
        }).isEmpty();
    }

    boolean hungryOwnChild(YukkuriEntity child) {
        return (!o.entity().getVariant().isPredator() || o.entity().status().identity().wild() && child.family().needsMash()
                && (!carrying().isEmpty() || o.entity().predator().careSource(child) != null))
                &&child!=o.entity()&&child.isAlive()&&!child.family().adult()&&!child.family().awaitingLanding()
                &&o.caresFor(child)&&o.entity().life().canRecognize(child)&&child.life().canReceiveCareFood()
                // Shares CareApproach's child checks so parents don't chew mash only to fail contact and drop it.
                &&CareApproach.childFeedable(child, carriedCheck && child.getVehicle() == o.entity())
                &&(carrying().isEmpty()||child.life().canReceiveCareFood(carrying()))
                &&(!child.isPassenger()||carriedCheck&&child.getVehicle()==o.entity())
                &&(!child.childhood().firstMealDone()||child.life().nutrition()<o.entity().life().nutrition()-o.entity().species().traits().dote())
                &&o.entity().careApproach().mayTry(child,CareApproach.Kind.FEED)&&!child.careApproach().heldByOther(o.entity())
                &&!anotherCaregiverFeeding(child);
    }

    YukkuriEntity hungriestOwnChild() {
        return o.level().getEntitiesOfClass(YukkuriEntity.class,o.entity().getBoundingBox().inflate(12),this::hungryOwnChild).stream()
                .filter(child->!o.careDecisions().refused(child,CareDecisionLedger.Need.FEED))
                .min(Comparator.<YukkuriEntity>comparingInt(child -> child.malnourished() ? 0 : 1)
                        .thenComparingDouble(child -> child.life().nutrition())
                        .thenComparingDouble(o.entity()::distanceToSqr)).orElse(null);
    }

    /** Read-only: whether {@link #startCare()} would begin caring for an own child right now. */
    boolean canCare() { return careReady() && canServe(hungriestOwnChild()); }

    /** Her mouth is free for a portion, or the move food she carries has one for this child. */
    private boolean canServe(YukkuriEntity child) {
        return child != null && (canHoldCarePortion() || o.entity().habitat().hasMoveFoodFor(child));
    }

    /** What a meal that found no food turns on: whom it is for and how hungry it is, whether she knows of food, and the part of the
     *  land she looked in. */
    Object facts(boolean firstMeal) {
        var child = firstMeal ? hungriestUnfedNewborn() : hungriestOwnChild();
        var at = o.entity().blockPosition();
        return child == null ? "none" : List.of(child.getUUID(), (int) child.life().nutrition() / 10, hasOpportunity(child), at.getX() >> 3, at.getZ() >> 3);
    }

    /** Read-only: whether the young she would feed now is starving before her eyes or ears, and she has a meal for it. */
    boolean canFeedStarving() {
        var child = hungriestOwnChild();
        return child != null && FamilyLife.urgentHunger(child) && o.headcount().perceivesNow(child) && hasOpportunity(child);
    }

    /** Read-only: whether {@link #startFirstMealCare()} would begin a newborn's first meal right now. */
    boolean canFirstMealCare() { return firstMealReady() && canServe(hungriestUnfedNewborn()); }

    /** Read-only: that meal and food for it she knows of. While she knows of none, her own way to food may come first. */
    boolean firstMealAtHand() { return firstMealReady() && hasOpportunity(hungriestUnfedNewborn()); }

    /** The first meal is the urgent part of a birth: she gives it on the reserve a meal already begun goes on with. With the ordinary
     *  reserve a hungry mother could neither feed her newborn nor leave it to look for food of her own. */
    private boolean firstMealReady() { return careReady() || careContinuationReady(); }

    boolean stockedMealDue() {
        if(!careReady())return false;
        var child=hungriestOwnChild();
        return child!=null&&stockedShelter(child)!=null;
    }

    /** Select an unfed newborn she sees, or left lying where she knows it to be, directly, so a hungrier already-fed juvenile cannot mask
     *  its first meal. */
    private YukkuriEntity hungriestUnfedNewborn() {
        return o.level().getEntitiesOfClass(YukkuriEntity.class, o.entity().getBoundingBox().inflate(FOOD_REACH),
                        child -> hungryOwnChild(child) && !child.childhood().firstMealDone()
                                && (Senses.sees(o.entity(), child) || o.headcount().lying(child.getUUID()))).stream()
                .filter(child -> !o.careDecisions().refused(child, CareDecisionLedger.Need.FEED))
                .min(Comparator.comparingDouble((YukkuriEntity child) -> child.life().nutrition())
                        .thenComparingDouble(o.entity()::distanceToSqr)).orElse(null);
    }

    /** Start feeding an unfed newborn ahead of routine child searches. */
    boolean startFirstMealCare() {
        if (!firstMealReady()) return false;
        var newborn = hungriestUnfedNewborn();
        return newborn != null && startCare(newborn);
    }

    private ShelterBlockEntity stockedShelter(YukkuriEntity child) {
        var home=o.entity().habitat().shelter();
        var pile=home==null?null:home.pile();
        return pile!=null&&home.usable(o.entity())&&home.hasFoodFor(o.entity(),child)
                &&travel.admits(o.entity(),pile.standPoint(o.entity()))?home:null;
    }

    /** Owner of the refusal turn: it only lasts as long as that Face, which ends at its own 3 degree arrival. */
    private static MotorOwner refusalTurn(YukkuriEntity body,Face turn){
        return new MotorOwner(){
            @Override public String ownerId(){return "feed_refusal";}
            @Override public boolean active(){return body.motor().current()==turn;}
        };
    }

    /** The never-fed newborn's first meal is as urgent as starvation. */
    private boolean urgent(YukkuriEntity child) { return child.life().nutrition()<30||!child.childhood().firstMealDone(); }

    /** A parent chooses once per viable child-care opportunity; attachment never enters this choice. */
    private boolean acceptsCare(YukkuriEntity child) {
        var decision=o.careDecisions().decide(child,CareDecisionLedger.Need.FEED,urgent(child));
        if(!decision.newDecision())return decision.accepted();
        boolean accepted=decision.accepted();
        o.entity().getLookControl().setLookAt(child,20,20);
        // The turn-away is the refusal and the child's glad face the answer: neither borrows a mood or cling line.
        // A young that does not see the choice (the parent is out of its view, or it sleeps) has no answer to it.
        boolean seen=Senses.sees(child,o.entity());
        if (accepted) { Performances.play(o.entity(), "joy.care_accept", Facts.of("parent_accept_care")); if (seen) Performances.play(child, "joy.care_accept_answer", Facts.of("")); }
        else { Performances.play(o.entity(), "anger.care_refused", Facts.of("")); if (seen) Performances.play(child, "sad.food_refused", Facts.of("hungry")); }
        BirthStaging.caption(o.entity(),accepted?"回应赤油求食，去找食物":"拒绝赤油求食，转身离开");
        // The refusal is a whole visible turn away at the body's own turn rate (a Face action), not one bounded step.
        if(!accepted){
            var turn=new Face(o.entity().getYRot()+180);
            // A refused turn is skipped: the parent just stays facing the child and the choice stands.
            o.entity().motor().run(refusalTurn(o.entity(),turn),turn);
        }
        return accepted;
    }

    boolean startCare() {
        if(!careReady())return false;
        return startCare(hungriestOwnChild());
    }

    /** Accepts a serving offered by a person so this parent carries it straight to a hungry young in sight. */
    boolean takeGift(YukkuriEntity child, ItemStack one) {
        if (one.isEmpty() || one.getCount() != 1 || !carrying().isEmpty() || !careReady()
                || !hungryOwnChild(child) || !child.life().canReceiveCareFood(one)) return false;
        store(one.copy());
        careChewTicks = 0;
        if (!startCare(child)) {
            store(ItemStack.EMPTY);
            return false;
        }
        return true;
    }

    private boolean startCare(YukkuriEntity child) {
        o.target(child);
        if(o.target()==null)return false;
        foodSource=null;foodStore=null;
        clearPlant();searchTicks=0;
        boolean ration=o.entity().habitat().hasMoveFoodFor(o.target());
        if(carrying().isEmpty()&&!ration)selectFoodSource();
        if (o.entity().getVariant().isPredator() && carrying().isEmpty() && preySource==null) { o.target(null); return false; }
        if(carrying().isEmpty()&&!ration&&!sourceChosen()&&FamilyProvision.home(o.entity())!=null
                &&(o.entity().habitat().shelter()!=null||!FamilyProvision.canFetchOutside(o.entity()))){
            failed=true;o.target(null);return false;
        }
        if(!acceptsCare(o.target())){clearPlant();o.target(null);return false;}
        if(carrying().isEmpty()&&ration){
            var portion=o.entity().habitat().takeMoveFoodFor(o.target());
            if (portion.isEmpty()) { o.target(null); return false; }
            store(portion);careChewTicks=0;
        }
        o.task(Task.FEED_CHILD);o.taskTicks(0);Performances.play(o.entity(), "joy.kin_feed", Facts.of("parent_feed_care"));
        GameplayLog.limited(o.entity(),"family","care.start",200,"feed started child={} carrying={} source={} store={}",
                o.target().getUUID(),carrying(),foodSource==null?null:foodSource.getUUID(),foodStore);
        BirthStaging.caption(o.entity(),"亲油接受求食，开始寻找真实食物；取得后嚼糜喂食");
        return true;
    }

    /** Choose the species' own food in its own order ({@link Diet}): a water diet looks at the water plants before anything
     *  that lies about inland, and falls back on what her hat keeps. */
    void selectFoodSource() {
        foodSource=null;foodStore=null;hatLarder=null;hatLarderStand=null;
        if (o.entity().getVariant().isPredator()) {
            preySource=o.entity().predator().careSource(o.target());
            return;
        }
        var diet=o.entity().profile().diet();
        for(var step:diet.sources()) {
            switch(step) {
                case STOCK -> selectStock();
                case PLANT -> selectPlant();
                case LARDER -> selectLarder();
            }
            if(sourceChosen())break;
        }
        if (!sourceChosen()) return;
        int suppressed = GameplayLog.admit(o.entity(), "family", "care.source", 200);
        if (suppressed >= 0) GameplayLog.limitedEvent(o.entity(),"family",suppressed,
                "feed source selected child={} source={} drop={} store={} plant={} larder={}",o.target().getUUID(),
                plantSource!=null?"plant "+diet.yield(o.level().getBlockState(plantSource)):hatLarder!=null?"hat larder":foodStore!=null?"store":"drop",
                foodSource==null?null:foodSource.getUUID(),foodStore,plantSource,hatLarder==null?null:hatLarder.getUUID());
    }

    private boolean sourceChosen() { return preySource!=null||foodSource!=null||foodStore!=null||plantSource!=null||hatLarder!=null; }

    boolean fetchingOutside() {
        if(o.task()!=Task.FEED_CHILD)return false;
        return (foodSource!=null&&!FamilyProvision.nearHome(o.entity(),foodSource.blockPosition()))
                ||(plantStand!=null&&!FamilyProvision.nearHome(o.entity(),plantStand))
                ||(!carrying().isEmpty()&&!FamilyProvision.nearHome(o.entity(),o.entity().blockPosition()));
    }

    /** A real nearby drop or the caregiver's own stocked shelter, without reserving either. */
    private void selectStock() {
        var nearby=o.target()==null?null:droppedFood(o.target());
        var stocked=o.target()==null?null:stockedShelter(o.target());
        if(nearby!=null&&(o.entity().getUUID().equals(o.target().family().mother())&&nearby.getItem().is(ModItems.YUKKURI_STEM.get())||stocked==null||o.entity().distanceToSqr(nearby)<=o.entity().distanceToSqr(stocked.pile().standPoint(o.entity()))))foodSource=nearby;
        else if(stocked!=null){foodStore=stocked.getBlockPos();if(storeContact==null)storeContact=new PileContact(o.entity());storeContact.reset();}
    }

    /** The dropped portion for {@code child} she would fetch: one she sees now (目击原则; no body remembers where loose food lies),
     *  may go out for and can really walk to. A mother's own stem comes first, then the nearest. */
    private ItemEntity droppedFood(YukkuriEntity child) {
        if(!EventHooks.canEntityGrief(o.level(),o.entity()))return null;
        boolean outside=FamilyProvision.canFetchOutside(o.entity()), mother=o.entity().getUUID().equals(child.family().mother());
        return o.level().getEntitiesOfClass(ItemEntity.class,o.entity().getBoundingBox().inflate(FOOD_REACH),item->item.isAlive()&&!item.hasPickUpDelay()
                        &&(outside||FamilyProvision.nearHome(o.entity(),item.blockPosition()))
                        &&!itemStand.refused(o.entity(),item)
                        &&o.entity().life().acceptsFood(item.getItem())&&child.life().canReceiveCareFood(item.getItem())
                        &&Senses.sees(o.entity(),item,Cue.Need.FOOD))
                .stream().sorted(Comparator.<ItemEntity>comparingInt(item -> mother && item.getItem().is(ModItems.YUKKURI_STEM.get()) ? 0 : 1)
                        .thenComparingDouble(o.entity()::distanceToSqr)).limit(6)
                .filter(this::canReachDrop).findFirst().orElse(null);
    }

    private boolean canReachDrop(ItemEntity item) {
        return ItemContact.touches(o.entity(),item)
                ||travel.admits(o.entity(),ItemContact.approach(o.entity(),item.position()));
    }

    /** Her own hat set down near the water keeps a portion for her ({@code HullAfloat}'s store): she walks to the bank beside it
     *  and takes one with her mouth, so feeding a newborn ashore needs no way back onto the hat. Only a hat she can reach from a
     *  dry stand counts, so one afloat out of reach never takes the place of food that really lies at hand. */
    private void selectLarder() {
        var hat=PlacedHatEntity.find(o.entity());
        if(hat==null||hat.isRemoved()||o.entity().distanceToSqr(hat)>FOOD_REACH*FOOD_REACH)return;
        var stand=SurfaceApproach.beside(o.entity(),hat,o.entity().getBbWidth()/2+.2,ContactGeometry.GRAB_HEIGHT);
        if(stand==null||!ContactGeometry.inMouthReach(o.entity(),hat)&&!travel.admits(o.entity(),stand))return;
        hatLarder=hat;hatLarderStand=stand;
    }

    /** Harvest the same finite wild food of the species' own diet, after reaching and holding contact. */
    private void selectPlant(){
        if(!EventHooks.canEntityGrief(o.level(),o.entity())||!SearchBudget.take(o.level(),o.entity(),SearchBudget.Purpose.FAMILY_FEED))return;
        var diet=o.entity().profile().diet();
        boolean outside=FamilyProvision.canFetchOutside(o.entity());
        var candidates=new ArrayList<BlockPos>();
        for(var pos:BlockPos.betweenClosed(o.entity().blockPosition().offset(-8,-2,-8),o.entity().blockPosition().offset(8,2,8))) {
            if(!o.level().hasChunkAt(pos)||!outside&&!FamilyProvision.nearHome(o.entity(),pos))continue;
            var food=diet.yield(o.level().getBlockState(pos));
            if(!food.isEmpty()&&o.entity().life().acceptsFood(food)&&o.target().life().canReceiveCareFood(food))candidates.add(pos.immutable());
        }
        var finds=ForageThreat.plantSites(o.entity(),candidates).toList();
        // What grows on land is weighed as on any outing: the better finds first, somebody's field by her own lights.
        if(diet==Diet.ORDINARY) { var pilfer=o.entity().forageTrip().pilfer(); var ranked=pilfer.rank(finds,16,true); finds=ranked.finds(); pilfer.ask(ranked.ask()); }
        for(var sites=finds.stream().limit(3).iterator();sites.hasNext();){
            var pos=sites.next();
            var stand=diet.stand(o.entity(),pos);
            if(stand==null||!travel.admits(o.entity(),Vec3.atBottomCenterOf(stand)))continue;
            plantSource=pos;plantStand=stand;return;
        }
    }

    boolean validCareTarget() { return o.target()!=null&&hungryOwnChild(o.target()); }

    /** Whether a carried hungry child would get a real meal if set down; reads the same sources and refusals, starts nothing. */
    boolean hasCarriedOpportunity(YukkuriEntity child) {
        carriedCheck=true;
        try{return hasOpportunity(child);}finally{carriedCheck=false;}
    }

    /** A real reachable meal can be attempted before a parent treats starvation as having no remedy. */
    boolean hasOpportunity(YukkuriEntity child) {
        return hasOpportunity(child, canHoldCarePortion());
    }

    boolean hasOpportunityAfterPaper(YukkuriEntity child) {
        return hasOpportunity(child, canHoldCarePortion() || mouth().canPutDownPaper());
    }

    private boolean hasOpportunity(YukkuriEntity child, boolean mouthAvailable) {
        if(child==null||!hungryOwnChild(child))return false;
        if(o.task()==Task.FEED_CHILD&&o.target()==child&&careContinuationReady()
                &&(!carrying().isEmpty()||foodSource!=null&&foodSource.isAlive()||foodStore!=null||plantSource!=null))return true;
        boolean ration=o.entity().habitat().hasMoveFoodFor(child);
        boolean ready=careReady(mouthAvailable||ration)||!child.childhood().firstMealDone()&&careContinuationReady();
        if(!ready||o.careDecisions().refused(child,CareDecisionLedger.Need.FEED))return false;
        if(!carrying().isEmpty()||ration)return true;
        if(o.entity().getVariant().isPredator())return o.entity().predator().careSource(child)!=null;
        if(stockedShelter(child)!=null)return true;
        return droppedFood(child)!=null;
    }

    /** A cancelled handoff does not mint or erase food: return the held portion or leave it where the parent stands. */
    void settleCareFood() {
        if(carrying().isEmpty()){careCarryTicks=careChewTicks=0;return;}
        if(carrying().is(ModItems.REMAINS.get()))return;
        if(o.task()==Task.FEED_CHILD || o.entity().careApproach().feedingTarget() >= 0){careCarryTicks=0;return;}
        if(++careCarryTicks<200)return;
        careCarryTicks=0;
        var home=o.entity().habitat().shelter();var heap=home==null?null:home.pile();
        if(home!=null&&heap!=null&&home.usable(o.entity())&&o.entity().distanceToSqr(heap.standPoint(o.entity()))<.64) {
            var returnedItem=carrying().getItem();int returnedCount=carrying().getCount();
            var rest=home.returnFood(carrying());
            if (rest.getCount()!=returnedCount) store(rest);
            if(carrying().isEmpty()){
                careCarryTicks=careChewTicks=0;
                GameplayLog.event(o.entity(),"family","feed reserved portion returned store={} item={} count={}",
                        home.getBlockPos(),returnedItem,returnedCount);return;
            }
        }
        if (!o.entity().onGround()) return;
        var at = MouthPlacement.position(o.entity());
        var site = new CareReleaseSite(at.x, at.y, at.z, ItemContact.hasReleaseSupport(o.entity(), at));
        if (refusedIdleRelease != null && !site.changedFrom(refusedIdleRelease, SurfaceApproach.ARRIVAL)) return;
        if (!releaseCareFood("idle")) refusedIdleRelease = site;
    }

    /** A mouth can take the next serving only once the held care portion really exists in the world. */
    boolean releaseCareFood(String reason) {
        if(carrying().isEmpty())return true;
        if(carrying().is(ModItems.REMAINS.get())) {
            boolean released=o.entity().predator().releasePrey(null);
            GameplayLog.event(o.entity(),"predator","carried prey release reason={} placed={}",reason,released);
            return released;
        }
        var food=ItemContact.releaseSupported(o.entity(),carrying(),40);
        if(food==null){
            int suppressed = GameplayLog.admit(o.entity(), "family", "care_food.release_refused", 200);
            if (suppressed >= 0) {
                var at=MouthPlacement.position(o.entity());
                GameplayLog.limitedEvent(o.entity(),"family",suppressed,
                        "feed reserved portion release refused item={} reason={} mouth={} supported={}",carrying(),reason,
                        at, ItemContact.hasReleaseSupport(o.entity(),at));
            }
            return false;
        }
        GameplayLog.event(o.entity(),"family","feed reserved portion dropped item={} drop={} reason={}",
                food.getItem(),food.getUUID(),reason);
        store(ItemStack.EMPTY);careCarryTicks=careChewTicks=0;
        return true;
    }

    void tickCare() {
        if(handed) {
            o.entity().careApproach().hold();
            if(o.entity().careApproach().actOver() || o.target()==null || !o.target().isAlive())o.stop();
            return;
        }
        if(!validCareTarget()) {
            endCare("no_eligible_child");return;
        }
        o.careDecisions().touch(o.target(),CareDecisionLedger.Need.FEED);
        if(carrying().isEmpty()) {
            if(!sourceChosen())searchTicks++;
            if(searchTicks>600){
                stopSearch("food_search_exhausted");return;
            }
            if(!sourceChosen()&&searchTicks%40==1) {
                selectFoodSource();
                if(sourceChosen()) { travel.stop(); searchStand=null; }
            }
            if (preySource!=null) {
                if (o.entity().predator().careSource(o.target())!=preySource) { preySource=null; return; }
                if (!o.entity().predator().touchesPrey(preySource)) { o.entity().predator().approachCarcass(preySource); return; }
                var bite=CorpseFood.take(preySource,1);
                if (!bite.isEmpty()) Cannibalism.notifyCarrionAttempt(o.entity(), preySource, true);
                store(InfantFood.preyPortion(bite));careChewTicks=0;
                GameplayLog.event(o.entity(),"family","feed portion from prey remains={} portions={} remaining={}",preySource.getUUID(),bite.portions(),CorpseFood.remaining(preySource.data()));
                preySource=null;return;
            }
            if(foodSource!=null) {
                if(!foodSource.isAlive()||foodSource.hasPickUpDelay()||!o.entity().life().acceptsFood(foodSource.getItem())) { travel.stop();foodSource=null;itemStand.clear();return; }
                o.entity().getLookControl().setLookAt(foodSource,20,20);
                var took=itemStand.fetch("feed_source",o.entity(),foodSource,1.1,travel,0,this::hold);
                if(took==Take.WAITING)return;
                if(took==Take.TAKEN)GameplayLog.event(o.entity(),"family","feed portion reserved source={} item={} remaining={}",
                        foodSource.getUUID(),carrying(),foodSource.getItem().getCount());
                foodSource=null;
                return;
            }
            if(foodStore!=null) {
                var home=o.level().getBlockEntity(foodStore) instanceof ShelterBlockEntity shelter?shelter:null;
                var pile=home==null?null:home.pile();
                if(home==null||pile==null||!home.usable(o.entity())||!home.hasFoodFor(o.entity(),o.target())) { travel.stop();foodStore=null;return; }
                if(storeContact==null)storeContact=new PileContact(o.entity());
                if(!reach(pile.standPoint(o.entity()),.9,()->storeContact.near(pile))) {
                    storeContact.reset();
                    return;
                }
                if(storeContact.tick(pile)) {
                    var food=home.takeFood(o.entity(),o.target());
                    if(!food.isEmpty()&&o.target().life().canReceiveCareFood(food)){
                        store(food);careChewTicks=0;
                        GameplayLog.event(o.entity(),"family","feed portion reserved store={} item={}",foodStore,carrying());
                    }
                    else if(!food.isEmpty()){store(home.returnFood(food));foodStore=null;}
                    else foodStore=null;
                }
                return;
            }
            if(hatLarder!=null){
                if(hatLarder.isRemoved()||!hatLarder.isAlive()||o.entity().distanceToSqr(hatLarder)>FOOD_REACH*FOOD_REACH){travel.stop();hatLarder=null;hatLarderStand=null;return;}
                if(!ContactGeometry.inMouthReach(o.entity(),hatLarder)){
                    if(hatLarderStand==null)hatLarderStand=SurfaceApproach.beside(o.entity(),hatLarder,o.entity().getBbWidth()/2+.2,ContactGeometry.GRAB_HEIGHT);
                    if(hatLarderStand==null){stopSearch("larder_unreachable");return;}
                    var hat=hatLarder;
                    reach(hatLarderStand,1,()->ContactGeometry.inMouthReach(o.entity(),hat));
                    return;
                }
                travel.stop();
                o.entity().getNavigation().stop();
                o.entity().getLookControl().setLookAt(hatLarder,20,20);
                var portion=hatLarder.behavior().take(hatLarder,o.entity(),one->o.target().life().canReceiveCareFood(one)&&o.entity().life().acceptsFood(one));
                var from=hatLarder.getUUID();
                hatLarder=null;hatLarderStand=null;
                if(!portion.isEmpty()){
                    store(portion);careChewTicks=0;
                    GameplayLog.event(o.entity(),"family","feed portion reserved hat={} item={}",from,carrying());
                }
                return;
            }
            if(plantSource!=null){
                var diet=o.entity().profile().diet();
                if(!EventHooks.canEntityGrief(o.level(),o.entity())||ForageThreat.threatZone(o.entity(),plantSource)
                        ||!diet.edible(o.level().getBlockState(plantSource))){travel.stop();clearPlant();return;}
                var at=Vec3.atCenterOf(plantSource);
                var plant=plantSource;
                var stand=plantStand;
                if(!reach(Vec3.atBottomCenterOf(stand),1.1,()->diet.reaches(o.entity(),stand,plant))){plantContact=0;return;}
                o.entity().getNavigation().stop();o.entity().getLookControl().setLookAt(at.x,at.y,at.z);
                if(++plantContact>=20){
                    var food=diet.yield(o.level().getBlockState(plantSource));
                    var kind=WildFood.kind(o.level().getBlockState(plantSource));
                    if(o.target().life().canReceiveCareFood(food)&&diet.harvest(o.level(),plantSource,o.entity())){
                        if(diet==Diet.ORDINARY&&kind!=null)o.entity().forageTrip().pilfer().took(plantSource,kind,food);
                        store(food);careChewTicks=0;
                        GameplayLog.event(o.entity(),"family","feed plant harvested child={} source={} item={}",o.target().getUUID(),plantSource,carrying());
                    }
                    clearPlant();
                }
                return;
            }
            // A healthy parent keeps searching after accepting, without conjuring a meal.
            if(searchStand==null&&searchTicks%40==1) {
                var point=LandRandomPos.getPos(o.entity(),12,2);
                if(point!=null&&point.distanceToSqr(o.target().position())<=32*32)searchStand=point;
            }
            var stand=searchStand;
            if(stand!=null&&reach(stand,1,()->SurfaceApproach.arrived(o.entity(),stand)))searchStand=null;
            return;
        }
        switch(serve(o.target())) {
            case HANDED -> handed=true;
            case REFUSED -> {
                Performances.play(o.entity(), "sad.care_approach_failed", Facts.of(""));
                endCare("meal_refused");
            }
            default -> { }
        }
    }

    private boolean reach(Vec3 stand, double speed, java.util.function.BooleanSupplier contact) {
        var result=stand==null&&!contact.getAsBoolean()?IntentRunner.Result.EXHAUSTED:travel.tick("feed_source",o.entity(),stand,speed,contact);
        if(result==IntentRunner.Result.DONE)return true;
        if(result!=IntentRunner.Result.RUNNING)stopSearch("source_unreachable");
        return false;
    }
    private void stopSearch(String reason) {
        failed=true;
        endCare(reason);
    }
    /** Whether this tick's meal found no food in reach; asked once. */
    boolean takeFailed() { var was=failed;failed=false;return was; }

    /** The one held portion changes form in the mouth, then changes hands only on joint contact. */
    Serving serve(YukkuriEntity child) {
        if(carrying().isEmpty() || !child.isAlive() || !child.life().canReceiveCareFood())return Serving.REFUSED;
        if(child.family().needsMash()&&!InfantFood.isMash(carrying())) {
            o.entity().getNavigation().stop();
            if(++careChewTicks<CHEW_TICKS)return Serving.CHEWING;
            store(InfantFood.mash(carrying(),o.entity().getUUID()));
            careChewTicks=0;
            GameplayLog.event(o.entity(),"family","feed mash prepared child={} item={}",child.getUUID(),carrying());
            return Serving.READY;
        }
        var meeting=o.entity().careApproach();
        if(meeting.tick(child,CareAct.Work.MEAL)==CareApproach.Result.FAILED)return Serving.REFUSED;
        if(!meeting.actDone())return Serving.MEETING;
        return hand(child) ? Serving.HANDED : Serving.REFUSED;
    }

    /** A portion taken from somewhere else (a hat's hold) becomes the held care food; false while one is held already. */
    boolean hold(ItemStack one) {
        if(!carrying().isEmpty()||one.isEmpty()||!canHoldCarePortion())return false;
        store(one.copyWithCount(1));careChewTicks=careCarryTicks=0;return true;
    }
    /** The held care food leaves her mouth for {@code into} (a hat's hold); kept when it refuses it. */
    boolean putBack(Predicate<ItemStack> into) {
        if(carrying().isEmpty()||!into.test(carrying().copy()))return false;
        store(ItemStack.EMPTY);careChewTicks=careCarryTicks=0;return true;
    }
    /** The held portion passes into {@code child}'s meal (mash to one that needs it); its care need is complete once taken. */
    private boolean hand(YukkuriEntity child) {
        if(carrying().isEmpty())return false;
        boolean handed=child.family().needsMash() ? child.life().beginParentMeal(o.entity(),carrying()) : child.life().beginMeal(carrying(),o.entity().getUUID(),true);
        if(!handed){o.careDecisions().turnedDown(child,CareDecisionLedger.Need.FEED,urgent(child));return false;}
        o.entity().pet().discovery().fed(o.entity(), child);
        GameplayLog.event(o.entity(),"family","feed handed to meal child={} item={} mealTicks={} nutrition={}",
                child.getUUID(),carrying(),child.life().mealTicks(),child.life().nutrition());
        o.careDecisions().complete(child,CareDecisionLedger.Need.FEED);
        store(ItemStack.EMPTY);careChewTicks=0;Performances.play(o.entity(), "joy.family_share", Facts.of("share"));
        return true;
    }
    private void endCare(String reason) {
        GameplayLog.limited(o.entity(),"family","care.end."+reason,200,
                "feed interrupted child={} reason={} carrying={} ticks={}",
                o.target()==null?null:o.target().getUUID(),reason,carrying(),o.taskTicks());
        o.stop();
    }
}
