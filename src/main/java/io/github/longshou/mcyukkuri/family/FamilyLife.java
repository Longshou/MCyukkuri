package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.body.BodyPart;
import io.github.longshou.mcyukkuri.body.MalnutritionRule;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.pet.RaincoatRules;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Choice;
import io.github.longshou.mcyukkuri.pose.BirthWay;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.life.NestDoorway;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.Duty.End;
import io.github.longshou.mcyukkuri.life.Duty.Kind;
import io.github.longshou.mcyukkuri.life.TravelRange;

import io.github.longshou.mcyukkuri.mind.EmotionEvent;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.life.SpeciesLife;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.intent.Choreography;
import io.github.longshou.mcyukkuri.intent.Conductor;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Rendezvous;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.life.GlassSight;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Gesture;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.action.Launch;
import io.github.longshou.mcyukkuri.motor.action.PlaceProp;
import io.github.longshou.mcyukkuri.motor.action.TakeProp;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.settlement.SettlementSeasons;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.settlement.SettlementSociety;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.YukkuriStatus;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.interaction.SterilizationTarget;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.particles.ParticleTypes;

/**
 * Individual growth and interruptible family goals; durable births live in FamilyData, the near-term birth in {@link LiveBirth}.
 *
 * <p>MAP (sections in file order; list them with {@code grep -n '// ==== '}):
 * <pre>
 * state             - constants, Stage/Task/Leash, all fields, watchingHome
 * child care links  - carryHome, cold/beckon/follow helpers, partner, foster and adoption ties
 * care duties       - caresFor, hungry child and meal checks, migration/home carry, shared home
 * birth staging     - activity, birthBlock/midwife/staging, birthFree/birthRole, holdBirthRole/watchBirth, birth motor owner and travel
 * growth and gestation - tick, tickGrowth, advanceStem, gestate
 * wild brood        - CanopyBirth, wildBrood, brood site, belly and delivery checks
 * greeting and landing - greeting/answering/greetee, firstWords, greet, land
 * postpartum beats  - Beats owner, recoveryBeats, turnTo, comfort, birth outlet
 * hat chore and growth - hatChore, tickHatChore, carryingBed, woke, grow and stage progression
 * conception and courtship - newborn/conceived, stem reservation and drain, courtship tasks
 * goal hub          - canUse, start/search helpers, canContinue, tickGoal, child search, stop
 * death and save    - died, tickPressure, visibleLikedAdult, save/load
 * </pre>
 */
public final class FamilyLife {
    // ==== state ====
    private static final ResourceLocation GROWTH_SPEED=MCYukkuri.id("growth_speed");
    /** Existing stimulant/normal breeding-period duration; a project parameter, not a source-game timer. */
    public static final int BREEDING_PERIOD_TICKS = 1200;
    /** The existing close-follow baseline for a dependent land child; boldness and attachment adjust it at the decision boundary. */
    private static final double FAMILY_FOLLOW_DISTANCE_SQR = 2.25, FAMILY_FOLLOW_DISTANCE = 1.5;
    /** A follow ends inside this share of the distance it starts at. */
    private static final double FOLLOW_CLOSE = .75;
    public static final double FAMILY_SEARCH_RANGE = 48;
    public enum Stage { BABY, JUVENILE, ADULT }
    enum Task { NONE, COURT, RECEIVE_COURT, BROOD, BIRTH_SITE, CATCH_BIRTH, FOLLOW, WAIT_CHILD, WATCH_CHILD, WATCH_LEAVE, SEARCH, FEED_CHILD, STAY_HOME, FETCH_HAT, CARRY, COMFORT, ABSENCE, WATCH_HOME, ATTEND, HELP_CALL }
    private UUID helpCaller;
    private Vec3 helpAt;
    private boolean followFailed;
    /** The family anchor a dependent young's wandering is held to, and its comfort band from that anchor (blocks). */
    public record Leash(BlockPos anchor, int near, int far) {}

    public boolean watchingHome() { return task == Task.WATCH_HOME; }
    /** A feed errand still looking for food holds nothing in the mouth: it is cheap to give up for a stronger errand. */
    public boolean searchingFood() { return task == Task.FEED_CHILD && feeding.carrying().isEmpty(); }
    public boolean takeGiftForYoung(YukkuriEntity child, ItemStack one) { return feeding.takeGift(child, one); }
    /** The held errand's strength now: a feed that has found no food yet weighs less than one with the meal in hand
     *  (a newborn's first meal keeps its own: her ordinary appetite does not call her off it). */
    public Desire heldDesire(Desire held) {
        // The climax is the one irreversible stretch of a courtship: it is held as an urgent want, so only a stronger urgent one
        // (an emergency) breaks it and a corpse's smell, a bed or a meal does not.
        if (courtship.finishingContact())
            return Desire.offer("family", held.intentId(), null, COURT_CLIMAX_DESIRE, 0, Tier.URGENT, () -> entity.blockPosition(), () -> "court_climax");
        // Both sides chose to enter this meeting: each holds it by its own decision against every ordinary want ({@link #awaited()}) while yielding to danger.
        if (courtship.inMeeting())
            return familyOffer(held.intentId(), COURT_MEETING_DESIRE, "court_meeting");
        if ("land_search".equals(held.intentId()) && searchChild != null) {
            var pull = searchPull(searchChild, visibleChild(searchChild), headcount().assess(searchChild), entity.settlement().underway());
            return familyOffer("land_search", pull.warrants() ? pull.desire() : 22, pull.why()).on(searchChild).as(pull.tier());
        }
        return searchingFood() && !"first_meal".equals(held.intentId()) ? familyOffer(held.intentId(), 45, "feed_search") : held;
    }
    /** Above a corpse's avoidance for any ordinary stench, below a young's protection (85): a child in danger still breaks it. */
    private static final double COURT_CLIMAX_DESIRE = 80;
    /** Among urgent wants only: below the mildest retreat from a danger (50) and a young's protection (85). */
    private static final double FIRST_MEAL_URGENT = 45;
    /** Above watch_child (50), hat chores (58) and roaming/leisure; below feeding (68), home watch (72), absence (78) and search (80). */
    private static final double COURT_MEETING_DESIRE = 65;
    private final YukkuriEntity entity;
    private Stage stage=Stage.ADULT;
    private long maturity=GrowthTiming.ADULT_START, age=maturity+1, nourishment=maturity,
            lifespan=GrowthTiming.LIFESPAN;
    private float adultScale=1, scale=1;
    private UUID mother, father, birthId;
    private final List<UUID> gestations = new ArrayList<>();
    /** Legacy entity mirror only; migrated server relationships belong to FamilyData.Person. */
    private UUID partner;
    private float birthScale;
    private int conceptions, recovery, wait, taskTicks, spentStemCount;
    private float nourishmentCarry;
    private float spentStemVariation=1;
    private boolean initialized, awaitingLanding, juvenileVoice;
    private boolean stalkCut, bellyCut;
    private int stimulation;
    private int sexDrive;
    private float pentUp;
    private boolean babyTalk;
    /** A kit that came down on a nest's soft rim tumbles inward up to RIM_ROLLS times (transient, from the landing tick). */
    private int rimRolls;
    private static final int RIM_ROLLS=3;
    /** The committed land-birth impulse is saved while airborne; settled readouts remain transient. */
    private BirthLaunch.Plan launch;
    private boolean launched;
    /** The waking newborn has turned to its kin for its first words (transient). */
    private boolean greetFaced;
    /** Cut-stalk birth tracking: orphaned until a living bio parent is seen; pending first look-around choice. */
    private boolean bornDetached, stemChoicePending, stemChoiceCalled;
    private int stemChoicePhase, stemChoiceTimer;
    private long stemChoiceCallAt;
    /** When this newborn wakes where it came down. */
    private long wakesAt;
    private String landingOutcome="";
    private double landingFromAim=Double.NaN,landingImpactVy,airVy;
    private final ParentCarry carry;
    private Task task=Task.NONE;
    private boolean followingCall;
    private YukkuriEntity target;
    private Vec3 searchAt;
    /** Looking for it elsewhere: the last sighting there is no way to for now (null: she has been there, or goes there). */
    private Vec3 passedOver;
    /** She has come to where she looks for it and looks round since this tick (-1: on her way). */
    private long lookedFrom=-1;
    private UUID searchChild;
    private boolean resumingSearch;
    private Vec3 searchStart;
    private Vec3 reunionAt;
    private long reunionSeenAt = -1;
    /** Entity passed as {@code avoid} when the active {@code child_search} route began, kept constant to avoid mid-walk resets. */
    private UUID reunionAvoidId;
    /** The last steps between two who were lost to each other are run; she waits so long (ticks) for a young that comes running into her side. */
    private static final double RUN = 1.3;
    private static final int RUN_IN_WAIT = 60;
    private int reunionWait;
    /** The stand she walks to for a last sighting her own body cannot occupy (a child at a nest's rim), and the sighting it serves. */
    private Vec3 sightStand, sightStandFor;
    private final HomeWatch watch = new HomeWatch(this);
    private final CareDecisionLedger careDecisions;
    private final FamilyFeeding feeding;
    private final FamilySeparation separation;
    private final Courtship courtship;
    /** The walk of the follow and search-walk tasks (one at a time); a walk that found no route leaves its failure here. */
    private final GoTo.Travel route=new GoTo.Travel();
    /** The search's own calls: a parent calling for a lost child, the child answering (transient). */
    private final ChildCall call;
    /** The mate and older young who stand round a mother in labour or an offering parent (transient). */
    private final BirthAttendance birthAttendance;
    private final OfferingAttendance offeringAttendance;
    private final WelcomeAttendance welcomeAttendance;
    private final LateFather.LandAttendance lateBirthAttendance;
    private TableauAttendee activeAttendee;
    /** The family anchor and comfort band of a dependent young, and the caring parent's glance at its young. */
    private final FamilyTether tether;
    private final GlassVigil glass;
    /** The near-term birth this mother conducts (saved as {@code Birth}). */
    private final Conductor birth;
    /** Pre-labour cabin eligibility evaluated once per brood (HatBirth.fits logs its decision). */
    private UUID cabinCheckedBrood, cabinHatId;
    /** Ticks running for which the chosen cabin has not held her, and how many of them she waits for it. */
    private static final int CABIN_PATIENCE=600;
    private int cabinUnready;
    /** When a live brood reached term while a recruited catcher was still approaching (bounded by CATCH_WAIT). */
    private UUID termWaitBrood;
    private long termWaitStart;
    /** Failed pre-labour destinations, reopened only when the world changes. */
    private WorldSignature birthSiteFailed, catchBirthFailed;
    private LiveBirth.SiteTarget birthSiteTarget;
    private Vec3 catchStand, catchAnchor;
    /** The meeting place the waiting catcher walked to: the birth uses it as it is, a fresh search would send him off it. */
    private Rendezvous.Site catchSite;
    private boolean catchWaiting;
    /** A hurt newborn's fall (bump), a parent's comfort of it, and the hat errand of an orphaned catch hat; all transient. */
    private boolean bumped, coatHurt;
    private int bumpTicks, comfortTicks, comfortNear;
    private UUID comfortBaby;
    private static final int COMFORT=200;
    /** Ticks a relative's startle at a newborn's hard landing is held before anything else shows (project design). */
    private static final int MISS_SHOCK=50;
    /** Degrees a greeting turn waits for before it starts (no turn per tick for a newborn shifting in the hat). */
    private static final float GREET_TURN=10;
    private PlacedHatEntity choreHat;
    private IntentRunner chore;
    /** The world the last hat errand step failed in: the errand is offered again once it has changed, not after a wait. */
    private WorldSignature choreFailed;
    public FamilyLife(YukkuriEntity entity) {
        this.entity=entity;
        carry=new ParentCarry(entity);
        careDecisions=new CareDecisionLedger(entity);
        feeding=new FamilyFeeding(this);
        separation=new FamilySeparation(this);
        courtship=new Courtship(this);
        call=new ChildCall(this);
        birthAttendance=new BirthAttendance(this);
        offeringAttendance=new OfferingAttendance(this);
        welcomeAttendance=new WelcomeAttendance(this);
        lateBirthAttendance=new LateFather.LandAttendance(this);
        tether=new FamilyTether(this);
        glass=new GlassVigil(this);
        birth=new Conductor(entity,"Birth");
    }
    /** Land transport of dependent babies (mouth, brim, tails or braid); see {@link ParentCarry}. */
    public ParentCarry carry(){return carry;}
    /** One persistent parent-side decision per child-care need, shared by land and hat routes. */
    public CareDecisionLedger careDecisions(){return careDecisions;}
    FamilyFeeding feeding(){return feeding;}
    KinAbsence absence(){return separation.absence();}
    /** How long this body goes without seeing its own before it misses it (ticks): the one clock of every missing-kin search. */
    public int absenceExpectation(){return absence().expectation();}
    public Headcount headcount(){return separation.headcount();}
    public boolean kinOverdue(UUID id){return absence().overdue(id);}
    public boolean expectingMissingMate(){return absence().expectingReturn(partner());}
    GlassVigil glass(){return glass;}
    void dismissAtGlass(YukkuriEntity child,String reason){separation.dismissAtGlass(child,reason);}
    // ==== child care links ====
    /** Where a retrieved baby is set down: its care nest, else its own shelter bed. */
    public BlockPos carryHome(){
        var care=FamilyNest.care(entity);if(care!=null)return care.getBlockPos();
        var home=entity.habitat().shelter();
        return home!=null&&home.usable(entity)?home.bed(entity.getUUID()):null;
    }
    /** The carrier walks the carried baby home (retrieval); marching carriers keep to the settlement walk instead. Aboard a hull
     *  the land family goal is not bound, so a carry task begun there would be stopped again at once, every tick: the shore landing
     *  owns a carrier on the water. */
    public ColdRescueGoal coldRescue() { return entity.coldRescue(); }
    void beginCarry(){if(task==Task.NONE&&!entity.isPassenger()&&!entity.isPanicking()&&!entity.isCommandPlaying()&&!carryUrgentNeed()&&!entity.life().isSleeping()&&entity.life().mealTicks()==0){task=Task.CARRY;target=carry.carried();taskTicks=0;}}
    boolean carryUrgentNeed(){
        if (carry.rescuingCold()) {
            return entity.life().temperature().exposureShare() >= io.github.longshou.mcyukkuri.life.ColdRescuePolicy.MAX_RESCUE_EXPOSURE
                    || entity.life().nutrition() < io.github.longshou.mcyukkuri.life.HungerDrive.STARVING
                    || entity.life().energy() < 10f;
        }
        return urgentNeed();
    }
    void endCarry(){if(task==Task.CARRY)stop();}
    public String describe() {
        return "task=" + task + " ticks=" + taskTicks
                + " target=" + (target == null ? "none" : "#" + target.getId())
                + " search=" + (searchAt == null ? "none" : searchAt) + " call={" + call.describe() + "}"
                + " court={" + courtship.describe() + "} duty={" + entity.duty().describe() + "}"
                + " separation={" + separation.describe() + "} nest={" + FamilyNest.describe(entity) + "}" + " radius=" + Math.sqrt(familyRadiusSqr()) + " care={" + careDecisions.describe() + "} feeding={" + feeding.describe() + "} birth={" + (liveBirth() == null ? "none" : liveBirth().describe()) + "} carry={" + carry.describe() + "}";
    }
    ServerLevel level() { return (ServerLevel)entity.level(); }
    YukkuriEntity entity() { return entity; }
    Courtship courtship() { return courtship; }
    ChildCall call() { return call; }
    public void heardHelpCall(YukkuriEntity caller) { call.heardHelpCall(caller); }
    /** True when a living kin's family call or help call is currently heard (can draw a mourner away after initial shock). */
    public boolean hearsLivingKinCall() { return (!adult() && call.heard() != null) || call.hasActiveHelp(); }
    FamilyTether tether() { return tether; }
    /** Where a dependent young should keep its idle wandering, or null when it may roam as it likes (read by the idle goal). */
    public Leash roamingLeash() { return tether.leash(); }
    /** True while this young is holding its spot watching or waiting for a departing caregiver (idle strolling yields to waiting). */
    public boolean holdingSpot() { return tether.waiting(); }
    public boolean isLost() { return separation.isLost(); }
    /** Runs the young's tether edge glance/hop/call inside a goal decision tick. */
    public void tetherEdge(Leash leash) { tether.edgeCue(leash); }
    /** A wait order is delivered from the speech callback, with the child's own hearing and reply. */
    public void hearWait(YukkuriEntity parent, boolean cold, boolean again, boolean answer) {
        if (!parent.family().caresFor(entity) || !ChildCall.hears(entity, parent) || entity.isPassenger()) return;
        absence().sighted(parent);
        call.waitHere(parent.getUUID());
        tether.told(parent, cold, again, answer);
    }

    public void coldCry() {
        for (var id : caregiverIds()) {
            if (id != null && level().getEntity(id) instanceof YukkuriEntity listener
                    && Senses.hears(listener, entity.getEyePosition(), null, Cue.COLD_CRY))
                listener.family().headcount().memory().heard(entity, Cue.COLD_CRY, null);
        }
    }

    /** Routes a wrapped young's plea through shared hearing; kin who care for it under the present rules wake to check it. Returns how many heard. */
    public int wrapCall(boolean stuck, double volume) {
        if (!(entity.level() instanceof ServerLevel level)) return 0;
        int heard = 0;
        for (var listener : Senses.withinReach(level, entity.getEyePosition(), Cue.WRAP_CALL, entity)) {
            if (!listener.family().caresFor(entity)
                    || !Senses.hears(listener, entity.getEyePosition(), null, Cue.WRAP_CALL, volume)) continue;
            listener.family().headcount().memory().heard(entity, Cue.WRAP_CALL, null);
            listener.leafSwaddle().wakeScan();
            listener.life().replanNow();
            heard++;
        }
        GameplayLog.event(entity, "family", "wrap call cue stuck={} volume={} kin_heard={}",
                stuck, String.format(java.util.Locale.ROOT, "%.2f", volume), heard);
        return heard;
    }

    /** She told it to wait where it stands and its patience lasts: it does not hop after her hull until she is back at its side (a young
     *  that only watched her set out still boards when she calls from the berth). */
    public boolean waitingForParent() { return tether.toldToStay(); }
    /** She is with the child she left meaning to come back for: the shared reunion greeting (happy face, the log line). */
    void greetReturned(YukkuriEntity child) { separation.reunited(child,FamilySeparation.Reunion.HEADCOUNT); }

    public YukkuriEntity coldCryParent() { return call.coldParent(); }

    public YukkuriEntity coldChildNearby() {
        if (!adult()) return null;
        return level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(TravelRange.NURSE_RADIUS),
                        child -> child.isAlive() && !child.isPassenger() && child.family().call().coldParent() == entity
                                && child.life().temperature().needsKinWarmth())
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }

    boolean canSearchDuty() {
        var duty = entity.duty();
        return duty.mayTake(Kind.SEARCH) || duty.available(Kind.SEARCH) && (duty.holds(Kind.WATCH) || duty.holds(Kind.RULES));
    }

    /** A cry can take precedence over walking to a bare wind gap. The normal family goal owns the response. */
    public boolean hearsColdCry() {
        if (!adult() || active() || urgentNeed() || !ordinaryLandFree(entity) || !canSearchDuty()) return false;
        for (var id : headcount().roster()) {
            if (!call.hearsColdCry(id) || separation.lastSeen(id) == null || !canSearchForChild(id)) continue;
            if (headcount().assess(id).sight() != Sight.Line.CLEAR || !reached(visibleChild(id))) return true;
        }
        return false;
    }

    /** The young she calls next: the nearest by where she last saw or heard it, on its own feet there. */
    public YukkuriEntity childToBeckon(Predicate<YukkuriEntity> settled) {
        if (!adult()) return null;
        ToDoubleFunction<YukkuriEntity> away = child -> entity.distanceToSqr(headcount().memory().entry(child.getUUID()).lastPos());
        return headcount().withinCall().stream()
                .filter(child -> !headcount().memory().entry(child.getUUID()).observation().riding()
                        && away.applyAsDouble(child) <= ChildCall.EARSHOT * ChildCall.EARSHOT && !settled.test(child))
                .min(Comparator.comparingDouble(away)).orElse(null);
    }

    /** How far a call carries (blocks): the shared call's own earshot. */
    public static double earshot() { return ChildCall.EARSHOT; }
    public int beckonPatience() {
        var p = entity.life().personality();
        return FamilyDutyMath.beckonPatience(p.attachment(), p.selfControl());
    }
    public void beginBeckon(UUID child) { call.beginBeckon(child); }
    public boolean beckon(UUID child) { return call.tickBeckon(child); }
    public boolean beckonAnswered(UUID child) { return call.received(child); }
    public boolean heardBeckon(YukkuriEntity parent) { return heardBeckonAfter(parent, -1); }
    public boolean heardBeckonAfter(YukkuriEntity parent, long after) { return call.beckoned(parent.getUUID(), after); }
    public boolean listeningToBeckon() { return call.listeningToBeckon(); }
    public boolean isBeckoning() { return call.beckoning(); }
    public boolean beckonSpeaking() { return call.beckonSpeaking(); }
    public int beckonRounds() { return call.beckonRounds(); }
    public String callActivity() { return call.activity(); }
    public void endBeckon() { call.endBeckon(); }

    public boolean followsShelterLead() {
        if (adult() || !entity.childhood().shouldStayWithParents() || entity.life().hasUrgentNeed()) return false;
        for (UUID id : new UUID[]{mother, father}) {
            if (id != null && level().getEntity(id) instanceof YukkuriEntity parent && parent.isAlive()
                    && entity.distanceToSqr(parent) <= ChildCall.EARSHOT * ChildCall.EARSHOT && entity.life().canRecognize(parent)
                    && parent.life().leadingToFoundShelter(entity)) return true;
        }
        return false;
    }
    /** Observe movement ownership without advancing the drawn birth launch. */
    public boolean launchInFlight(){ return entity.motor().current() instanceof Launch; }
    UUID arrangedMate() { return courtship.arranged(); }
    UUID legacyPartner() { return partner; }
    int waitTicks() { return wait; }
    void waitTicks(int value) { wait=value; }
    Task task() { return task; }
    /** Where this body stands or walks to round a labouring mother or offering parent, or null (read by the others choosing their slots). */
    Vec3 attendingAt() { return activeAttendee == null ? null : activeAttendee.standingAt(); }
    /** A passive errand (follow, wait, stay home, watch home) that gives way to a call or to a trip the body chooses. */
    public boolean errand() { return task == Task.FOLLOW || task == Task.WAIT_CHILD || task == Task.STAY_HOME || task == Task.WATCH_HOME; }
    public void leaveErrand() { if (errand()) stop(); }
    /** A trip it chose takes it from its errand and from the calls it has let pass; a new call still reaches it on the way. */
    public void leaveOnTrip() { leaveErrand(); call.letPass(); }
    /** Stable observation id; the enum and its decision code remain package-private. */
    public String taskId() { return task.name(); }
    void task(Task value) { task=value; }
    YukkuriEntity target() { return target; }
    void target(YukkuriEntity value) { target=value; }
    int taskTicks() { return taskTicks; }
    void taskTicks(int value) { taskTicks=value; }
    public Stage stage() { return stage; }
    public long age() { return age; }
    /** Continuous developmental age in [0, 1] from newborn baby (0) to grown adult (1). */
    public float leakAgeFraction() {
        return stage == Stage.ADULT ? 1f : Math.clamp(age / (float) GrowthTiming.ADULT_START, 0f, 1f);
    }
    public long nourishment() { return nourishment; }
    public long lifespan() { return lifespan; }
    public long maturityAge() { return maturity; }
    public float adultScale() { return adultScale; }
    public float scale() { return scale; }
    public UUID mother() { return mother; }
    public UUID father() { return father; }
    public UUID birthId() { return birthId; }
    /** The server ledger owns migrated relationships; the old field is only an import/client mirror. */
    public UUID partner() {
        if(entity.level() instanceof ServerLevel level) {
            var person=FamilyData.get(level).person(entity.getUUID());
            if(person!=null&&person.partnerState()!=FamilyData.PartnerState.UNIMPORTED)return person.partner();
        }
        return partner;
    }
    /** Reciprocal household bond, including a partner whose chunk is unloaded. */
    public UUID mutualPartner() {
        var id = partner();
        if (id == null) return null;
        if (level().getEntity(id) instanceof YukkuriEntity mate) return Bonds.mutualMates(entity, mate) ? id : null;
        var person = FamilyData.get(level()).person(id);
        return person != null && entity.getUUID().equals(person.partner()) ? id : null;
    }
    public int conceptions() { return conceptions; }
    public int recovery() { return recovery; }
    public int spentStemCount() { return spentStemCount; }
    public float spentStemVariation() { return spentStemVariation; }
    public boolean awaitingLanding() { return awaitingLanding; }
    /** Ordinary children need a parent-prepared serving until their juvenile nourishment and age can support chewing. */
    public boolean needsMash() {
        if(stage==Stage.BABY)return true;
        if (adult() || entity.profile().houseBody() || entity.profile().dangerToYukkuri()) return false;
        return stage != Stage.JUVENILE || age < maturity / 4 || nourishment < maturity * 3 / 16;
    }
    public boolean emergencyForaging() { return separation.emergencyForaging(); }
    public boolean canEatIndependently() { return !awaitingLanding && (stage!=Stage.BABY&&!needsMash()||emergencyForaging()); }
    /** Late-child gate for a personal nest; stem-born juveniles still start at age and nourishment zero. */
    public boolean readyForOwnNest() { return !awaitingLanding&&stage==Stage.JUVENILE&&age>=maturity/2&&nourishment>=maturity*3/8&&entity.childhood().canLearn(); }
    public ItemStack carrying() { return feeding.carrying(); }
    /** Care food from elsewhere (a stored portion of her hat): held, saved and shown like the feeding's own. */
    public boolean holdCareFood(ItemStack one) { return feeding.hold(one); }
    public enum Serving { CHEWING, READY, MEETING, HANDED, REFUSED }
    public Serving serve(YukkuriEntity child) { return feeding.serve(child); }
    /** The held care food back where {@code into} keeps it (a hat's hold); false when it is refused and stays held. */
    public boolean putBackCareFood(Predicate<ItemStack> into) { return feeding.putBack(into); }
    /** Clears the way for a different mouthful after a real drop. False leaves the care portion held. */
    public boolean releaseCareFood(String reason) { return feeding.releaseCareFood(reason); }
    public int careChewTicks() { return feeding.chewTicks(); }
    /** Client-sync source: the child a caregiver is currently approaching, or {@code -1}. */
    public int careTargetId() { return task == Task.FEED_CHILD && target != null ? target.getId() : entity.careApproach().feedingTarget(); }
    private String courtActivity() { return courtship.courtActivity(); }
    public long courtAnimationStart() { return courtship.courtAnimationStart(); }
    public YukkuriAction courtContactAction() { return courtship.contactAction(); }
    public CompoundTag courtshipState() { return courtship.state(); }
    public boolean youngVoice() { return stage!=Stage.ADULT||juvenileVoice||babyTalk; }
    public boolean babyTalk(){return babyTalk;}
    public boolean applyBabyTalk(){if(!adult()||babyTalk)return false;babyTalk=true;entity.setPersistenceRequired();return true;}
    public int sexDrive(){return sexDrive;}
    public boolean pairingEligible() {
        return adult() && !sterile() && !elder() && entity.status().identity().canConceive();
    }
    public boolean pressureEligible() {
        return PentUpMath.eligible(adult(), sterile(), elder(), entity.status().identity().canConceive(),
                entity.profile().dangerToYukkuri());
    }
    public float pentUp() { return pentUp; }
    public boolean repressed() { return pentUp >= PentUpMath.REPRESSED && !inBreedingPeriod(); }
    private void setPressure(float value, String reason) {
        float before = pentUp;
        pentUp = value;
        GameplayLog.event(entity, "family", "pressure reason={} pentUp={} -> {}", reason, before, pentUp);
    }
    void addPentUp(float gain, String reason) { setPressure(PentUpMath.add(pentUp, gain), reason); }
    void relievePentUp(String reason) { setPressure(0, reason); }

    public void completedContact(YukkuriEntity peer, boolean mutual) {
        var audience = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8),
                viewer -> viewer.isAlive() && viewer.family().pressureEligible() && !viewer.life().isSleeping()
                        && viewer.distanceToSqr(entity) <= 64 && GlassSight.sees(viewer, entity) && GlassSight.sees(viewer, peer));
        PentUpMath.completed(entity, peer, mutual, audience, y -> y.family().relievePentUp("sukkiri"),
                y -> y.family().addPentUp(PentUpMath.WITNESS, "witness"));
    }
    public boolean inBreedingPeriod(){return sexDrive>0&&pressureEligible();}
    public boolean canTakeStimulant(){return sexDrive==0&&pressureEligible();}
    /** One saved server clock feeds both natural periods and the existing stimulant item. */
    public boolean beginBreedingPeriod(){
        if(entity.level().isClientSide||!canTakeStimulant())return false;
        sexDrive=BREEDING_PERIOD_TICKS;entity.setPersistenceRequired();return true;
    }
    public void endBreedingPeriod(){sexDrive=0;}
    public boolean takeStimulant() {
        if (!beginBreedingPeriod()) return false;
        setPressure(PentUpMath.stimulant(pentUp, entity.life().personality().temperament().patient()), "stimulant");
        return true;
    }
    public boolean adult() { return stage==Stage.ADULT; }
    private FamilyData.Foster foster() {
        var person = FamilyData.get(level()).person(entity.getUUID());
        return person == null ? null : person.foster();
    }
    public UUID fosterParent() {
        var record = foster();
        return record == null ? null : record.parent();
    }
    public boolean bornDetached() { return bornDetached; }
    public boolean stemChoicePending() { return stemChoicePending; }
    void markDetachedBirth(boolean bioParentNear) {
        bornDetached = true;
        stemChoicePending = !bioParentNear;
        stemChoicePhase = 0;
        stemChoiceTimer = 0;
        stemChoiceCalled = false;
        stemChoiceCallAt = 0;
        if (bioParentNear) {
            UUID nearParent = null;
            for (UUID id : new UUID[]{mother, father}) {
                if (id != null && level().getEntity(id) instanceof YukkuriEntity parent && FamilyData.bioParentNear(entity, parent)) {
                    absence().sighted(parent);
                    if (nearParent == null) nearParent = id;
                }
            }
            GameplayLog.event(entity, "family", "stem birth choice outcome=parent child={} parent={} identity={}",
                    entity.getUUID(), nearParent, entity.status().identity().id());
        }
    }
    public boolean orphaned() {
        if (adult()) return false;
        var parents = new UUID[]{mother, father};
        var gone = new boolean[2];
        var unknown = new boolean[2];
        for (int i = 0; i < 2; i++) {
            // No recorded parent in the slot is no one to lose; one it never perceived does not exist for it either.
            gone[i] = parents[i] != null && absence().gone(parents[i]);
            unknown[i] = parents[i] == null || absence().unknown(parents[i]);
        }
        if (bornDetached && unknown[0] && unknown[1]) return KinSightingMath.orphaned(true, gone, unknown);
        return (mother != null || father != null) && KinSightingMath.orphaned(bornDetached, gone, unknown);
    }
    public boolean isActiveFoster(YukkuriEntity parent) {
        if (adult()) return false;
        UUID foster = fosterParent();
        return parent.getUUID().equals(foster) && parent.isAlive() && orphaned() && !absence().gone(foster);
    }
    /** Whether this young still looks to {@code parent} for care: not once the tie is severed (or she is driving it out now). */
    public boolean expectsCare(UUID parent) {
        return parent != null && !parent.equals(entity.drivenOut().driver())
                && FamilyData.get(level()).acknowledgesChild(parent, entity.getUUID());
    }
    /** The recorded care parents it still expects care from (a driven-out parent's slot is null). */
    public UUID[] caregiverIds() {
        UUID foster = fosterParent();
        UUID m = expectsCare(mother) ? mother : null, f = expectsCare(father) ? father : null;
        if (foster != null && orphaned() && !absence().gone(foster)) return new UUID[]{m, f, foster};
        return new UUID[]{m, f};
    }
    /** Care parents are recorded, yet none is expected any more: the young was driven out by all of them. */
    public boolean disowned() {
        return (mother != null || father != null) && !expectsCare(mother) && !expectsCare(father);
    }
    public boolean careParentOf(YukkuriEntity child) {
        return Bonds.parentOf(entity, child) || child.family().isActiveFoster(entity);
    }
    private boolean canRecognizeEachOther(YukkuriEntity child) {
        return entity.life().canRecognize(child) && child.life().canRecognize(entity);
    }
    private boolean fosterRoomOk(YukkuriEntity child) {
        if (entity.status().identity() != Identity.WILD_FAMILY) return true;
        var care = FamilyNest.care(entity);
        var shelter = entity.habitat().shelter();
        return child.family().sharesHome(entity)
                || (care != null ? care.canClaim(child) : shelter != null && shelter.owns(entity.getUUID()));
    }
    private void commitFoster(YukkuriEntity child) {
        FamilyData.get(level()).recordFoster(child, entity);
        headcount().memory().look(child);
        child.family().absence().sighted(entity);
        child.family().wait = 0;
    }
    public boolean canAdopt(YukkuriEntity child) {
        if (!adult() || !entity.status().identity().free() || !child.status().identity().free()
                || entity.profile().aquatic() != child.profile().aquatic()
                || !child.family().orphaned() || !canRecognizeEachOther(child)) return false;
        var former = child.family().foster();
        if (former != null && (level().getGameTime() - former.acceptedAt() < 24000
                || !child.family().absence().gone(former.parent()))) return false;
        var identity = entity.status().identity();
        if (identity != child.status().identity()) return false;
        if (identity == Identity.WILD_FAMILY) {
            if (entity.habitat().shelter() == null && FamilyNest.care(entity) == null) return false;
        } else if (!(identity == Identity.STRAY && child.family().bornDetached() && child.settlement().group() == null)
                && !SettlementSociety.sameGroup(entity, child)) return false;
        return FamilyData.get(level()).dependents(entity) < StemImprintMath.MAX_DEPENDENTS;
    }
    public boolean adopt(YukkuriEntity child) {
        // Offer only: the adopter checks there is room; the child takes the home up itself ({@link #takeFosterHome}).
        if (!canAdopt(child) || !fosterRoomOk(child)) return false;
        commitFoster(child);
        GameplayLog.event(entity, "family", "foster accepted child={}", child.getUUID());
        return true;
    }
    /** The fostered young's own side of being taken in (its deciding pass): shortly after the acceptance it takes up the foster parent's home when it sees her. */
    public void takeFosterHome() {
        if (entity.tickCount % 20 != 0 || adult()) return;
        var record = foster();
        if (record == null || level().getGameTime() - record.acceptedAt() > 1200
                || !(level().getEntity(record.parent()) instanceof YukkuriEntity foster) || !isActiveFoster(foster)
                || sharesHome(foster) || !Senses.sees(entity, foster)) return;
        boolean taken = FamilyNest.care(foster) != null ? entity.life().assignHome(foster.life().home()) : entity.habitat().takeInBy(foster);
        if (taken) GameplayLog.event(entity, "family", "foster home taken parent={}", foster.getUUID());
    }
    // ==== care duties ====
    public boolean caresFor(YukkuriEntity child) {
        return !child.family().adult() && !entity.moldExile().leavesCareToResident(child)
                && (adult() && (Bonds.parentOf(entity, child) || entity.life().nutrition() >= 35
                    && child.family().isActiveFoster(entity)) || FamilyProvision.siblingCare(entity, child));
    }
    public boolean hasHungryChild() {
        return !entity.level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(1.5),child->caresFor(child)
                &&entity.life().canRecognize(child)&&child.life().nutrition()<entity.life().nutrition()-entity.species().traits().dote()).isEmpty();
    }
    /** An own child within 12 blocks that is waiting for this parent's care meal (not refused, not in a failed-search pause). */
    public boolean hasChildAwaitingFeed() { return adult()&&feeding.hungriestOwnChild()!=null; }
    /** A reachable serving after an outing is family care, ahead of starting another ordinary errand. */
    public boolean stockedChildMealDue() {
        return adult() && !entity.forageTrip().outing() && feeding.stockedMealDue();
    }
    /** Read-only check whether an own child currently needs an executable feed or carry pickup, so shelter rest yields. */
    public boolean hasExecutableChildCare() {
        if (!adult()) return false;
        var child = feeding.hungriestOwnChild();
        if (child != null && feeding.hasOpportunityAfterPaper(child)) return true;
        return ordinaryLandFree(entity) && scanChildSearch(true) != null;
    }
    public boolean carryingOrLifting() { return carry.carrying() || carry.lifting(); }
    /** A child in the mouth/braid/tail or mid-lift is an indivisible stretch; a child riding on the head or during a migration is not
     *  (the boat rescue or march must be free to take the body over from an ordinary family errand). */
    public boolean carryIndivisible() {
        return carry.lifting() || carry.purpose() != ParentCarry.Purpose.MIGRATE
                && carry.riders().stream().anyMatch(rider -> ParentCarry.hold(entity, rider) != ParentCarry.Hold.HEAD);
    }
    /** A dependent young with a parent of its own in follow range: it keeps to her side rather than sweeping an empty field alone. */
    public boolean keepsToParent() { return !adult()&&entity.childhood().shouldStayWithParents()&&closestParent()!=null; }
    public boolean hasUrgentlyHungryChild() {
        return !entity.level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(12),
                child->caresFor(child)&&urgentHunger(child)).isEmpty();
    }
    static boolean urgentHunger(YukkuriEntity child) { return child.life().nutrition()<30&&child.life().canReceiveCareFood(); }
    /** Uses the existing food source, care refusal and physical reach rules; it never starts care or rolls willingness. */
    public boolean hasFeedingOpportunity(YukkuriEntity child) { return feeding.hasOpportunity(child); }
    /** Real hunger keeps a dependant up for a meal its caregiver already has in reach; it does not lie down hungry beside it. */
    public boolean mealAwaits() {
        return !adult() && entity.childhood().shouldStayWithParents() && entity.life().nutrition() < 30
                && !entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(12),
                        other -> other != entity && other.family().caresFor(entity)
                                && other.family().hasFeedingOpportunity(entity)).isEmpty();
    }
    /** Pure: the bedtime walk yields to the same search that normally fetches a dependent home, only when it outweighs resting. */
    public boolean homeCarryDue() { return homeCarryDue(false); }
    /** {@code alreadyResting}: adds {@link DriveMath#SWITCH_SLACK} hysteresis so a tired parent does not flip back and forth on a tie. */
    public boolean homeCarryDue(boolean alreadyResting) {
        if(!adult()||!ordinaryLandFree(entity)||entity.dailyLife().active()||urgentNeed())return false;
        if(task==Task.CARRY||task==Task.SEARCH&&carry.lifting())return true;
        if(task==Task.SEARCH&&target!=null)return carry.pickupWanted(target);
        if(task!=Task.NONE||wait>0)return false;
        var search=scanChildSearch(true);
        if(search==null)return false;
        var pull=searchPull(search.child(),visibleChild(search.child()),headcount().assess(search.child()),true);
        return FamilySearchPolicy.beatsRest(pull,entity.life().currentRestDesire(),alreadyResting,DriveMath.SWITCH_SLACK);
    }
    /** In its nest or inside its own home (FamilySeparation's test). */
    public boolean atHome() { return FamilySeparation.atHome(entity); }
    /** The tick it last came home after a real absence, or -1; kin at home who see it come in may welcome it. */
    public long cameHomeAt() { return separation.cameHome(); }
    /** Whether the last reunion this body felt was strong enough for tears. */
    public boolean knowsParent(UUID id) { return id != null && !separation.absence().unknown(id); }
    public boolean lastReunionTeary() { return separation.lastReunionTeary(); }
    public boolean reunionTeary(YukkuriEntity peer) { return peer != null && separation.reunionTeary(peer.getUUID()); }
    /** Normalized developmental maturity in [0, 1] shared by tether, urgency and follow curves. */
    public double maturity() { return FamilyTether.maturity(entity); }
    /** Both rest in the same home: one shelter, or one nest. */
    public boolean sharesHome(YukkuriEntity other) {
        var home=entity.habitat().shelter();
        return home!=null&&home==other.habitat().shelter()||FamilyNest.sameNest(entity,other);
    }
    /** A parent on her way to a child she searches for (the aquatic life does not set out under it); current family work only. */
    public boolean lost() { return separation.selfLostLastTick(); }
    public boolean waitingChild() { return task == Task.WAIT_CHILD; }
    public boolean searchingChild() { return task==Task.SEARCH&&searchChild!=null; }
    /** She would go now to a young that has strayed from her side and that she sees plainly: an outing that gathers it first answers the same worry. */
    public boolean strayInSight() {
        var stray=childSearchCandidate();
        return stray!=null&&headcount().assess(stray.child()).sight()==Sight.Line.CLEAR&&!call.hearsColdCry(stray.child());
    }
    boolean searchingFor(UUID id) { return searchingChild() && searchChild.equals(id); }
    /** The two are on their way to each other: a searching parent and its missing young, or the young that runs to it. */
    public boolean comingTogether(YukkuriEntity other) {
        return searchingFor(other.getUUID()) || other.family().searchingFor(entity.getUUID())
                || entity.woundComfort().helping(other) || other.woundComfort().helping(entity);
    }
    /** How near (blocks) a lost young runs into its parent's side by itself. */
    private static final double RUNS_IN = 6;
    /**
     * The caregiver this young had lost, or that it just heard searching for it, seen a few steps off: it runs to her and presses close
     * ({@code WoundComfort}). One behind glass is seen but not to be run to. Null when there is none; read-only.
     */
    public YukkuriEntity regained() {
        if (adult() || exploring() && !entity.life().hasUrgentNeed()) return null;
        for (var id : caregiverIds()) {
            if (id == null || !call.calledFor(id) && !separation.justFound()) continue;
            if (level().getEntity(id) instanceof YukkuriEntity parent && parent.isAlive() && entity.distanceToSqr(parent) <= RUNS_IN * RUNS_IN
                    && expectsCare(id) && entity.life().canRecognize(parent) && Senses.sight(entity, parent, null) == Sight.Line.CLEAR) return parent;
        }
        return null;
    }
    /** This young has its caregiver back at its side: no call and no loss is open any more. */
    public void embraced() { call.letPass(); separation.together(); }
    /** It has answered that parent's last call aloud already. */
    public boolean answeredCall(YukkuriEntity parent) { return call.answeredLast(parent.getUUID()); }
    /** Lost, or shaken by being alone: it answers a call in tears. */
    boolean forlorn() { return separation.selfLostLastTick() || entity.mind().unease() >= 55; }
    /** A search wears its worry: the face follows how far that has gone ({@link SearchWorry}) and what she does just now ("" outside one). */
    public String activityFace() {
        if (carry.lifting() || glass.active()) return "";
        if (searchingChild()) {
            String band = call.worry().band;
            if (call.running(searchChild)) return StateOverrides.activity("search.found", separation.reunionTeary(searchChild) ? "missed" : call.worry().band);
            var doing = call.activity() == null && lookedFrom >= 0 ? Behaviors.CALL_LISTEN : call.activity();
            return searching(doing == null ? "search.walk" : switch (doing) {
                case Behaviors.CALL_CHILD, Behaviors.BECKON_CHILD -> "search.call";
                case Behaviors.CALL_UNANSWERED -> "search.droop";
                default -> "search.listen";
            }, band);
        }
        if (call.beckoningMissing()) {
            var doing = call.activity();
            return searching(Behaviors.BECKON_CHILD.equals(doing) ? "search.call" : "search.listen", call.worry().band);
        }
        // The young that heard its parent search for it cries out as it runs to her.
        if (task == Task.FOLLOW && target != null && call.calledFor(target.getUUID())) return StateOverrides.activity("reunion.run", separation.reunionTeary(target.getUUID()) ? "missed" : forlorn() ? "loud" : "");
        // Whoever else looks round for its own: the rows carry the plain worry, a forlorn one lets its eyes go ahead.
        String behavior = entity.getBehaviorId();
        return forlorn() && (Behaviors.SEARCH_FAMILY.equals(behavior) || Behaviors.CALL_LISTEN.equals(behavior)) ? lookingRound("") : "";
    }
    /** What she does in her search, at the worry it has come to: once she shouts, her eyes go ahead of her head on the look round. */
    private String searching(String state, String band) {
        String face = StateOverrides.activity(state, band);
        return state.equals("search.listen") && band.equals(SearchWorry.SHOUTING.band) ? lookingRound(face) : face;
    }
    /** The eyes ahead of the head, in time with the look round while that is what the body plays; {@code otherwise} else. */
    private String lookingRound(String otherwise) {
        if (!YukkuriAction.LOOK_AROUND.id().equals(entity.getAnimationId())) return otherwise;
        return Moments.face("behavior_search_worried", Math.max(0, entity.level().getGameTime() - entity.getAnimationStartTick()) / 20f, otherwise);
    }
    /** The quiet face of a parent with a young still missing, whatever ordinary thing it does meanwhile; null when none is. */
    public String missingFace() { return separation.worries() ? StateOverrides.activity("search.walk", call.worry().band) : null; }
    boolean missesYoung() { return separation.missesYoung(); }
    /** Initial turn-and-look pause before walking for a child out of sight; the lost-child worry clock waits until she has looked around. */
    boolean checkingInitialSearch(UUID id) { return searchingFor(id) && taskTicks <= 80; }
    /** Current family work only: no search or willingness decision is performed for this readout. */
    public boolean migrationCareActive() { return task==Task.FEED_CHILD || searchingChild(); }
    public boolean elder() { return age>=GrowthTiming.ELDER_START; }
    /** The final child interval is internally still {@link Stage#JUVENILE}; it is a separate age qualification. */
    public boolean subadult() { return subadult(age); }
    private static boolean subadult(long age) { return age>=GrowthTiming.SUBADULT_START&&age<GrowthTiming.ADULT_START; }
    /** The age stage as players read it (lang {@code stage.mcyukkuri.<id>}): baby, juvenile, subadult or adult. */
    public String stageId() { return stageId(stage, age); }
    public static String savedStageId(CompoundTag family) {
        long age = family.getLong("Age");
        return stageId(stageForAge(age), age);
    }
    private static String stageId(Stage stage, long age) { return subadult(age)?"subadult":stage.name().toLowerCase(Locale.ROOT); }
    public boolean active() { return task!=Task.NONE||laboring()||inBirthBeat()||launchInFlight()||comfortTicks>0; }
    /** Which family task or beat holds this body now (for the log), or none. */
    public String busyWith() {
        return task!=Task.NONE?task.name().toLowerCase(Locale.ROOT):laboring()?"labour":inBirthBeat()?"birth_beat":launchInFlight()?"launch":comfortTicks>0?"comfort":"none";
    }
    /** The current beat of a running birth casts this body (its other beats leave it free). */
    private boolean inBirthBeat() { var role=Conductor.roleOf(entity);return role!=null&&role.engaged(entity); }
    /** Her birth's current beat casts her as the mother: she keeps her place (a stem hat's near brim may lie under her front). */
    public boolean holdsBirthStation() { var role=Conductor.roleOf(entity);return role!=null&&LiveBirth.MOTHER.equals(role.role())&&role.engaged(entity); }
    /**
     * An everyday family errand (waiting for, following or looking for a child, staying near the nest, standing round a labour) gives way
     * to comforting a hurt kin ({@link io.github.longshou.mcyukkuri.social.WoundComfort}); the body's own labour, feeding, courtship,
     * brooding and recovery do not. Before this the parent's standing "wait for the child" errand lasted as long as the child wandered,
     * and the parent never noticed the wound.
     */
    public boolean yieldsToComfort() {
        return comfortTicks==0&&yieldsTask();
    }
    /** Everyday errands that give way to comforting a hurt kin (both external {@code WoundComfort} and a newborn's own cry). */
    private boolean yieldsTask() {
        return !laboring()&&!inBirthBeat()&&!launchInFlight()&&!carry.lifting()&&!glass.finishing()
                &&(task==Task.NONE||task==Task.WAIT_CHILD||task==Task.WATCH_CHILD||task==Task.WATCH_LEAVE||task==Task.FOLLOW||task==Task.STAY_HOME
                    ||task==Task.SEARCH||task==Task.ABSENCE||task==Task.WATCH_HOME||task==Task.ATTEND);
    }
    /**
     * The only stretches that ordinary wants do not walk away from: the body's own labour and birth beats, a lift in the air,
     * a glass farewell finishing, the comfort beat, or the courtship's climax. Attendance and every other errand are offers
     * that yield to a more pressing want (an emergency breaks even this).
     */
    public boolean bound() {
        return laboring()||inBirthBeat()||launchInFlight()||carry.lifting()||glass.finishing()
                ||comfortTicks>0||courtship.finishingContact();
    }
    /** Another waits for what it does now, its partner in a courtship or the parent whose call it answers: no ordinary want of its own takes it away. */
    public boolean awaited() {
        var held=entity.drive().held();
        return courtship.inMeeting()||task==Task.SEARCH&&searchChild==null||held!=null&&held.key().intentId().equals("answer_call");
    }
    // ==== birth staging ====
    public String activity() {
        var action=entity.motor().current();
        if(action instanceof PlaceProp||action instanceof TakeProp)return action.pose().clip();
        // Comforting comes before a birth role's clip, so the cheering hat_hold faces never show over a hurt newborn.
        if(task==Task.COMFORT&&comfortTicks>0)return comfortNear>=10?Behaviors.NUZZLE:Behaviors.IDLE;
        if(laboring())return Behaviors.LABOR;
        var role=Conductor.roleOf(entity);
        if(role!=null&&role.engaged(entity)){
            String clip=role.choreography().present(entity.getUUID());
            if(clip!=null&&!clip.isEmpty())return clip;
            // The catcher holding the brim of the hat she set down, or (no hat) cheering beside the outlet, once she stands there.
            if(LiveBirth.CATCHER.equals(role.role())&&role.choreography().host()!=entity&&!(action instanceof Walk)&&role.choreography() instanceof LiveBirth b&&b.attending())
                return PlacedHatEntity.find(entity)!=null?Behaviors.HAT_HOLD:Behaviors.MIDWIFE;
            if(LiveBirth.MOTHER.equals(role.role())&&brood()!=null)return Behaviors.TEND_BROOD;
        }
        return switch(task) {
            case COURT, RECEIVE_COURT -> courtActivity(); case BROOD -> Behaviors.TEND_BROOD;
            case FOLLOW -> call.answeringBeckon() ? call.activity() : Behaviors.FOLLOW_PARENT;
            case WAIT_CHILD, WATCH_HOME -> Behaviors.WAIT_CHILD;
            case WATCH_CHILD -> call.activity()!=null?call.activity():Behaviors.WAIT_CHILD;
            case SEARCH -> carry.lifting()?Behaviors.CARRY_LIFT:call.activity()!=null?call.activity():glass.active()?glass.activity():lookedFrom>=0?Behaviors.CALL_LISTEN:Behaviors.SEARCH_FAMILY;
            case HELP_CALL -> Behaviors.SEARCH_FAMILY;
            case ABSENCE -> absence().activity();
            case FEED_CHILD -> feeding.activity();
            case STAY_HOME -> Behaviors.STAY_HOME; default -> awaitingLanding?squeezedOut()?Behaviors.NEWBORN_SLIP:Behaviors.NEWBORN_FALL:Behaviors.IDLE;
        };
    }
    /** Why the current delivery is held up (empty when it is not): the birth's own hold, or the last refusal of the ledger. */
    public String birthBlock() {
        var b=brood();if(b==null||b.cancelled||b.complete())return "";
        if(b.kind==FamilyData.BirthKind.LIVE&&!deliverySupported())return "must_go_ashore";
        var running=liveBirth();return running!=null&&!running.hold().isEmpty()?running.hold():FamilyData.get(level()).birthBlock(b);
    }
    /** A live delivery is under way (server side). */
    public boolean laboring() { var b=entity.level().isClientSide?null:brood();return b!=null&&!b.cancelled&&!b.complete()&&b.kind==FamilyData.BirthKind.LIVE&&b.elapsed>=b.duration; }
    /** The mother this body helps deliver while it plays her birth's catcher (the hat and cheer clips follow her labour). */
    public YukkuriEntity midwifeTarget() {
        var role=Conductor.roleOf(entity);var mom=role==null?null:role.choreography().host();
        return LiveBirth.CATCHER.equals(role==null?null:role.role())&&mom!=entity?mom:null;
    }
    /** A Marisa father near enough to notice (hatted, or hatless only to cheer), else a hatted Marisa mother herself. */
    public static YukkuriEntity catcher(YukkuriEntity mother,FamilyData.Brood brood) { return LiveBirth.catcher(mother,brood); }
    /** Turns toward {@code yaw} by at most the body's own turn rate (Face); courtship's step-wise fallback. */
    void face(float yaw){Motor.face(entity,Mth.approachDegrees(entity.getYRot(),yaw,(float)BodyAbility.of(entity).turnRate()));}
    /** The birth this mother conducts, while it runs. */
    LiveBirth liveBirth() { return birth.choreography() instanceof LiveBirth running?running:null; }
    private boolean stagingStem() {
        var ceremony=liveBirth();
        return ceremony!=null&&ceremony.anchorsMother();
    }
    /** Danger and physical interruptions take precedence over staging. Ordinary live labour also yields to urgent needs. */
    private boolean birthFree() {
        boolean staging=stagingStem();
        var life=entity.life();
        return !entity.level().isClientSide&&entity.isAlive()&&!entity.inert()&&!entity.isPanicking()&&!entity.isCommandPlaying()&&(!entity.isPassenger()||cabinBirth())
                &&!entity.operations().active()&&!awaitingLanding
                &&(staging ? !entity.isOnFire()&&!entity.isInWaterOrBubble()&&!life.hotFloor().active()&&!entity.body().dying()
                        : !(life.hasUrgentNeed()&&!(laboring()&&tiredOnly()))&&life.mealTicks()==0);
    }
    /** The mother's birth choreography is running (bound placement, labour or recovery). */
    boolean birthActive() { return birth.active(); }
    /** True when this expectant mother is visibly near term or carrying ripening stem fruit (no catcher ID read). */
    boolean preLabour() {
        var b=brood();
        if(!pregnant(b)||birth.active()||cabinBirth()||shoreLanding())return false;
        if(b.kind==FamilyData.BirthKind.STEM&&canAddStalkWhileCarrying()&&wishfulForAnotherStalk()
                &&maxStemTicks()<=StemDrop.HEAVY&&(task==Task.COURT||task==Task.RECEIVE_COURT||ready(true,true)))return false;
        return b.kind==FamilyData.BirthKind.STEM||b.elapsed>=b.duration-LiveBirth.APPROACH_LEAD;
    }
    /** True when this body's pending brood expects {@code helper} to bring a catching hat before labour. */
    boolean expectsCatcher(YukkuriEntity helper) {
        return preLabour()&&helper.getUUID().equals(brood().father)&&helper.getVariant()==YukkuriVariant.MARISA;
    }
    /** True when this catcher has committed to coming for {@code mother} and is still on its way or waiting beside her. */
    boolean catchingMother(YukkuriEntity mother) { return task==Task.CATCH_BIRTH&&target==mother; }
    /** True when this catcher is already waiting at its stand beside {@code mother}, ready to set the hat down. */
    boolean readyToCatch(YukkuriEntity mother) {
        return task==Task.CATCH_BIRTH&&target==mother&&catchWaiting&&entity.onGround()&&ordinaryLandFree(entity)&&HatProp.usable(entity);
    }
    /** Where this catcher already waits for {@code mother}, or null when he is still on his way. */
    Rendezvous.Site catchSite(YukkuriEntity mother) { return readyToCatch(mother)?catchSite:null; }
    /** The birth role this body plays in the current beat (BirthGoal.canUse); when the goal yields, the beat's deadline decides the cost.
     *  Danger or a hunger emergency can displace a catcher. Ordinary comfort waits while the catch is under way. */
    public Conductor.Role birthRole() {
        if (entity.getVariant().isPredator() && (entity.predator().needsBroodFlight() || entity.predator().recoveringFlight())) return null;
        var role=birthFree()?Conductor.roleOf(entity):null;
        if(role==null||!role.engaged(entity))return null;
        if(role.choreography().host()==entity&&shoreLanding())return null;
        return LiveBirth.CATCHER.equals(role.role())&&role.choreography().host()!=entity&&role.choreography() instanceof LiveBirth b&&b.watching()
                &&(hasUrgentlyHungryChild()||comfortTicks>0&&!b.catching())?null:role;
    }
    /** BirthGoal's tick for a role with nothing to run: hold still; the mother's postpartum beats, the catcher's eyes on the birth. */
    public void holdBirthRole(Conductor.Role role) {
        if(role.choreography() instanceof LiveBirth ceremony && ceremony.host()==entity && ceremony.anchorsMother()){
            SurfaceApproach.halt(entity);
            entity.life().eatAtStand();
        }else{
            entity.getNavigation().stop();
            // A wild predator waits at her chosen stand turned to her pad, as the labour will face.
            var canopy = canopyBirth();
            if (canopy != null && role.choreography().host() == entity && SurfaceApproach.at(entity, canopy.stand())) face(canopy.yaw());
        }
        var cabin=birthCabin();
        if(cabin!=null&&cabin.ready()&&(laboring()||"linger".equals(role.choreography().beat())))
            Motor.supportHeight(cabin.hat(),entity,cabin.underside(),"birth_support");
        if(LiveBirth.MOTHER.equals(role.role())&&"linger".equals(role.choreography().beat()))recoveryBeats((int)(level().getGameTime()-role.choreography().beatTick()));
        else watchBirth(role);
    }
    /** The catcher's eyes while it watches: its birth's one watch point (her outlet, then the young in the hat), the same point
     *  its Attend turns the body to, so the look never pulls the body off a yaw the birth asked for. */
    public void watchBirth(Conductor.Role role) {
        var mom=role.choreography().host();
        if(mom==entity||!(role.choreography() instanceof LiveBirth b)||!b.watching())return;
        var at=b.watchPoint();
        entity.getLookControl().setLookAt(at.x,at.y+.1,at.z,20,20);
    }
    /** A role's intent starts in BirthGoal: the father who notices the labour shows it (project original staging). */
    public void birthIntentStarted(Conductor.Role role,Intent intent) { if(LiveBirth.CATCHER.equals(role.role())&&"rendezvous".equals(intent.id()))Performances.play(entity, "fear.labour_noticed", Facts.of("")); }
    /** A birth role comes before ordinary household routines. Pure observation. */
    public boolean prioritizesBirth() { return birthRole()!=null; }
    /** In a drawn birth launch: the body is not on its own feet. */
    public boolean flying(){return launchInFlight();}
    /** The hat does not collide with its own incoming passenger: a newborn launched into it. */
    public boolean boardingThrough(PlacedHatEntity hat){ return awaitingLanding&&launch!=null&&hat!=null&&hat.getUUID().equals(launch.hat()); }
    /** The body's own decision-tick owner of its birth actions (the launch, the rim roll, the impact bounce). */
    private static final MotorOwner BIRTH_BODY=new MotorOwner(){@Override public String ownerId(){return "birth_body";}@Override public boolean active(){return true;}};
    /** Cosmetic greeting turn or welcome hop: yields immediately when a goal needs the motor. */
    private static final MotorOwner BIRTH_GREET=new MotorOwner(){@Override public String ownerId(){return "birth_greet";}@Override public boolean active(){return true;} @Override public boolean yields(){return true;}};
    /** The one drawn birth impulse, kept (and saved) exactly as drawn; the body leaves on its own first decision tick. */
    void launch(BirthLaunch.Plan plan,FamilyData.Brood brood,int index,PlacedHatEntity hat){
        launch=plan;launched=false;
        GameplayLog.event(entity,"family","birth launch brood={} index={} kind={} target={} hat={} aim={} start={} room={} nominal={} push={} yaw={} velocity={}",
                brood.id,index,brood.kind,plan.target(),hat==null?null:hat.getUUID(),plan.aim(),plan.start(),
                Double.isNaN(plan.room())?"n/a":String.format(Locale.ROOT,"%.2f",plan.room()),String.format(Locale.ROOT,"%.3f",plan.nominal()),
                String.format(Locale.ROOT,"%.2f",plan.push()),String.format(Locale.ROOT,"%.1f",plan.yaw()),plan.velocity());
    }
    /** The body's own decision tick for its birth (from {@code travel}): the drawn launch leaves once, the first real contact
     *  is judged (a rim roll is Gesture ROLL_IN, a ground bounce Launch), a relative hops to greet a newborn. True: the tick is the launch's. */
    public boolean birthTravel(){
        if(entity.level().isClientSide||entity.motor().current()!=null)return false;
        if(!awaitingLanding){
            if(task==Task.ATTEND&&activeAttendee instanceof BirthAttendance ba&&!ba.inPlace())return false;
            // A catcher in its birth role hops from its own Attend instead: one owner of that hop.
            var hello=greetHop();
            if(hello!=null&&level().getGameTime()-hello.tick()==30&&birthRole()==null)entity.motor().run(BIRTH_GREET,new Gesture(Gesture.Kind.HOP_SMALL));
            else if(greetee() instanceof YukkuriEntity other && !entity.activeGoalLook()){
                // Only on an idle motor and when no active goal look owns attention; look at the newborn too so bodyTurn stays aligned.
                float yaw=SurfaceApproach.yaw(entity.position(),other.position());
                if(!CareApproach.seatedWith(entity,other)&&Math.abs(Mth.wrapDegrees(yaw-entity.yBodyRot))>GREET_TURN){
                    entity.getLookControl().setLookAt(other,20,20);
                    entity.motor().run(BIRTH_GREET,new Face(yaw));
                }
            }
            return false;
        }
        if(launch!=null&&!launched&&!entity.onGround()&&!entity.isInWaterOrBubble()&&!entity.isPassenger()){
            launched=true;
            var target=launch.hat()==null?null:level().getEntity(launch.hat());
            if(entity.motor().run(BIRTH_BODY,new Launch(launch.velocity(),"birth").envelope(HatGeometry::envelope)
                    .toward(target instanceof SurfaceHost host?host:null))){entity.getNavigation().stop();return true;}
            var refusal=entity.motor().last();
            GameplayLog.event(entity,"family","birth launch refused lastReason={} shortfall={}; the body drops where it is",refusal==null?"n/a":refusal.reason(),refusal==null?0:refusal.shortfall());
            return false;
        }
        if(entity.onGround()||entity.isInWaterOrBubble()||entity.isPassenger())land();
        return false;
    }
    public boolean newbornLaunching(){ return freeFalling()||launchInFlight(); }
    /** A newborn between the outlet (or stem) and its first contact: nothing steers or shoves it. */
    public boolean freeFalling(){ return awaitingLanding&&!entity.onGround()&&!entity.isPassenger()&&!entity.isInWaterOrBubble(); }
    /** Where the kit came down: outcome, distance from the planned landing point and the vertical speed on impact. */
    public String landingOutcome(){ return landingOutcome; }
    public double landingFromAim(){ return landingFromAim; }
    public double landingImpactVy(){ return landingImpactVy; }
    public String landingStatus(){
        if(landingOutcome.isEmpty())return "";
        return landingOutcome+" push="+(launch==null?"n/a":String.format(Locale.ROOT,"%.2f",launch.push()))
                +" fromAim="+(Double.isNaN(landingFromAim)?"n/a":String.format(Locale.ROOT,"%.2f",landingFromAim));
    }
    /** All attached, non-cancelled, non-detached broods carried by this mother in seat order. */
    public List<FamilyData.Brood> broods() {
        if(gestations.isEmpty()||entity.level().isClientSide)return List.of();
        var data=FamilyData.get(level());
        var out=new ArrayList<FamilyData.Brood>(gestations.size());
        for(var id:gestations){
            var b=data.brood(id);
            if(b!=null&&!b.cancelled&&b.detachedHolder==null)out.add(b);
        }
        return out;
    }
    /** Active, non-cancelled, incomplete attached broods in seat order. */
    public List<FamilyData.Brood> activeBroods() {
        var all=broods();
        if(all.isEmpty())return List.of();
        var out=new ArrayList<FamilyData.Brood>(all.size());
        for(var b:all)if(!b.complete())out.add(b);
        return out;
    }
    /** Attached STEM broods (including a finished one still springing back before shedding), in seat order. */
    public List<FamilyData.Brood> stemBroods() {
        var all=broods();
        if(all.isEmpty())return List.of();
        var out=new ArrayList<FamilyData.Brood>(all.size());
        for(var b:all)if(b.kind==FamilyData.BirthKind.STEM)out.add(b);
        return out;
    }
    /** The active brood currently conducted by {@link #birth}, else the earliest active brood, else any swinging shed stem. */
    public FamilyData.Brood brood() {
        var all=broods();
        if(all.isEmpty())return null;
        if(liveBirth() instanceof LiveBirth running&&running.broodId()!=null)
            for(var b:all)if(running.broodId().equals(b.id)&&!b.complete())return b;
        for(var b:all)if(!b.complete())return b;
        return all.getFirst();
    }
    public int attachedStalks() {
        int count=0;
        for(var b:activeBroods())if(b.kind==FamilyData.BirthKind.STEM)count++;
        return count;
    }
    float owedStemNutrition() {
        return FamilyData.get(level()).unpaidStemDraw(entity.getUUID());
    }
    /** True when carrying 1–2 active STEM broods and allowed to add another stalk (still respecting wish, season, rules). */
    boolean canAddStalkWhileCarrying() {
        var active=activeBroods();
        return !active.isEmpty()&&active.size()<StalkRules.MAX_STALKS
                &&canConceive(FamilyData.BirthKind.STEM)
                &&active.stream().allMatch(b->b.kind==FamilyData.BirthKind.STEM);
    }
    /** Whether her own desire asks to mate again while already carrying a stalk. */
    boolean wishfulForAnotherStalk() {
        return inBreedingPeriod()||pentUp>=PentUpMath.band(entity.life().personality().temperament().patient());
    }
    /** Forehead seat for {@code brood} among this mother's currently attached stalks. */
    public FamilyGeometry.Seat seatOf(FamilyData.Brood brood) {
        if(brood==null)return FamilyGeometry.Seat.CENTER;
        var stalks=stemBroods();
        for(int i=0;i<stalks.size();i++)if(stalks.get(i).id.equals(brood.id))return FamilyGeometry.seat(stalks.size(),i);
        return FamilyGeometry.Seat.CENTER;
    }
    /** First attached STEM brood that shears can cut right now (15%+ grown, no child born yet). */
    FamilyData.Brood cuttableBrood() {
        for(var b:activeBroods())
            if(b.kind==FamilyData.BirthKind.STEM&&b.progress()>=.15f&&b.children.stream().noneMatch(c->c.born))return b;
        return null;
    }
    private int maxStemTicks() {
        int max=Integer.MIN_VALUE;
        for(var b:stemBroods())max=Math.max(max,b.elapsed-b.duration);
        return max;
    }
    /** A house clutch is already in the nest even while its mother still tracks the brood. */
    public boolean pregnant() { return activeBroods().stream().anyMatch(FamilyLife::pregnant); }
    private static boolean pregnant(FamilyData.Brood brood) {
        return brood!=null&&!brood.cancelled&&!brood.complete()&&brood.kind!=FamilyData.BirthKind.EGG;
    }
    public boolean stalkCut(){return stalkCut;}
    public boolean bellyCut(){return bellyCut;}
    public boolean canConceive(FamilyData.BirthKind kind){
        return FertilityRules.canBear(SterilizationTarget.wayOf(kind),SterilizationTarget.wayOf(entity.profile().birth()),
                stalkCut,bellyCut,entity.subspecies().deficient(),entity.status().identity().canConceive());
    }
    public boolean canCutStalk(){
        return adult()&&!stalkCut&&!entity.subspecies().deficient()&&entity.status().identity().canConceive()
                &&FertilityRules.hasStalkWay(SterilizationTarget.wayOf(entity.profile().birth()));
    }
    public boolean canCutBelly(){
        return adult()&&!bellyCut&&!entity.subspecies().deficient()&&entity.status().identity().canConceive()
                &&FertilityRules.hasBellyWay(SterilizationTarget.wayOf(entity.profile().birth()));
    }
    public boolean sterile(){
        return FertilityRules.sterile(SterilizationTarget.wayOf(entity.profile().birth()),stalkCut,bellyCut,entity.subspecies().deficient());
    }
    public int stimulation(){return stimulation;}
    public boolean stimulate(){
        if(!adult()||sterile()||!entity.status().identity().canConceive())return false;
        boolean wasStimulated=stimulation>0;
        stimulation=Math.min(1200,stimulation+240);
        if (pressureEligible()) addPentUp(PentUpMath.VIBRATE, "vibration");
        if(!wasStimulated)entity.syncFamily();
        return true;
    }
    public boolean sterilizeStalk(){
        if(!canCutStalk()||stimulation==0)return false;
        stalkCut=true;finishCut("stalk");
        return true;
    }
    public boolean sterilizeBelly(){
        if(!canCutBelly()||stimulation==0)return false;
        bellyCut=true;finishCut("belly");
        return true;
    }
    private void finishCut(String way){
        stimulation=0;
        boolean fully=sterile();
        if(fully){sexDrive=0;relievePentUp("castration");}
        entity.syncFamily();
        GameplayLog.event(entity,"family","sterilized way={} stalkCut={} bellyCut={} fullySterile={}",way,stalkCut,bellyCut,fully);
    }
    public void detached(UUID broodId){
        gestations.remove(broodId);
        spentStemCount=0;
        if(gestations.isEmpty())recovery=Math.max(recovery,FamilyConfig.RECOVERY.get());
        stop();entity.syncFamily();
    }
    // ==== growth and gestation ====
    public void tick() {
        if(entity.level().isClientSide)return;
        FamilyData.get(level()).importPartner(entity);
        if(!entity.isAlive()){if(entity.isVehicle())entity.motor().interrupt("carrier_dead");return;}
        carry.tick();
        for(var finished:new ArrayList<>(broods())){
            if(finished.kind==FamilyData.BirthKind.STEM&&finished.complete())finishStem(finished);
            else if(finished.kind==FamilyData.BirthKind.LIVE&&finished.complete())delivered(finished);
        }
        if(entity.inert()) {
            // Physics still lands a NoAI body and its own travel judges the contact; confirm it without advancing growth or a birth.
            if(birthId!=null)FamilyData.get(level()).landed(entity);
            return;
        }
        if(!initialized) {
            initialized=true;maturity=GrowthTiming.ADULT_START;lifespan=GrowthTiming.LIFESPAN;
            age=maturity+1;nourishment=maturity;stage=Stage.ADULT;
        }
        boolean stock = Custody.view(entity).role() == Custody.Role.STOCK;
        boolean becameAdult = false;
        if (!stock) {
            if (!adult()) entity.subspecies().trackSubadultDeibu();
            age++;
            becameAdult = advanceStage();
        }
        separation.tick();
        courtship.tickSingle();
        if (!watchingHome()) watch.finishIfDue();
        if (!stock) tickGrowth(becameAdult);
        if(entity.tickCount==1||entity.tickCount%20==0)updateMovement();
        if(recovery>0)recovery--;if(wait>0)wait--;
        if(stimulation>0&&--stimulation==0)entity.syncFamily();
        if (!pressureEligible()) { sexDrive = 0; pentUp = 0; }
        else if (entity.tickCount % 20 == 0) tickPressure();
        if(sexDrive>0){sexDrive--;if(sexDrive%200==0)entity.life().spendNutrition(1);}
        // Natural lifetime is authoritative even while the body is boarded or in a flight arc.
        if(!stock&&FamilyConfig.AGING.get()&&age>=lifespan) {
            GameplayLog.limited(entity, "growth", "lifespan", 1200, "lifespan reached age={} lifespan={}", age, lifespan);
            entity.body().terminalKill(level().damageSources().generic(),false,false,"old_age");return;
        }
        if(entity.tickCount%100==0)FamilyData.get(level()).register(entity);
        if(bumpTicks>0){bumpTicks--;if(bumpTicks%8==0)BirthStaging.tears(entity);if(bumpTicks==100)BirthStaging.whimper(entity);}
        if(awaitingLanding&&!entity.onGround())airVy=entity.getDeltaMovement().y;
        if(launchInFlight())return;
        if(freeFalling())entity.getNavigation().stop();
        if(awaitingLanding)return;
        if(birthId!=null)FamilyData.get(level()).landed(entity);
        greet();
        tickStemBirthChoice();
        tether.tick();
        feeding.settleCareFood();
        if(entity.tickCount%40==0)retryMotherBurrow();
        if(entity.isPanicking()||entity.isCommandPlaying()||(task!=Task.FEED_CHILD&&urgentNeed()&&!courtship.finishingContact()&&(task!=Task.NONE||!call.beckoning())))stop();
        if(prioritizesBirth()) {
            entity.life().wakeForLabour();
            if(entity.dailyLife().active())entity.dailyLife().stop();
            if(entity.playLife().active())entity.playLife().stop();
        }
        var attached=broods();
        if(!gestations.isEmpty()){
            var data=FamilyData.get(level());
            gestations.removeIf(id->{var b=data.brood(id);return b==null||b.cancelled||b.detachedHolder!=null||b.complete()&&b.kind!=FamilyData.BirthKind.STEM;});
        }
        var brood=brood();
        var active=activeBroods();
        boolean expecting=active.stream().anyMatch(FamilyLife::pregnant);
        // Labour wakes a sleeping mother (a night pregnancy used to wait until morning, or for ever in a hat).
        if(expecting&&active.stream().anyMatch(b->pregnant(b)&&b.elapsed>=b.duration-60))entity.life().wakeForLabour();
        // An expecting mother shows it at a glance: a stem on her head or a swelling belly, and a small heart now and then.
        if(expecting&&active.stream().anyMatch(b->pregnant(b)&&b.incidentSource==null)&&entity.tickCount%60==0)
            level().sendParticles(ParticleTypes.HEART,entity.getX(),entity.getY()+entity.getBbHeight()+.15,entity.getZ(),1,.12,.04,.12,0);
        // The conductor owns only the bound placement, delivery and recovery beats; site seeking, catcher recruitment and
        // pre-labour gestation run here through self-driven offers and the passive brood clock.
        // A birth still running for a dropped or detached brood ends, and its hat goes to the hat errand; another stalk never displaces it or cuts its after-birth linger.
        if(expecting&&liveBirth() instanceof LiveBirth old&&!gestations.contains(old.broodId())){
            var oldBrood=FamilyData.get(level()).brood(old.broodId());
            if(oldBrood==null||oldBrood.cancelled||oldBrood.detachedHolder!=null)birth.stop("brood_replaced");
        }
        if(!expecting){cabinCheckedBrood=null;cabinHatId=null;termWaitBrood=null;termWaitStart=0;}
        // The cabin is chosen for her boat, not for this instant: a turned head, a hop or a young up on hers passes. One that stays
        // unready (the hat gone, grounded or turned over, or she is off it) is lost, and she gives birth ashore.
        cabinUnready=expecting&&cabinHatId!=null&&!deliverySupported()?cabinUnready+1:0;
        if(cabinUnready>CABIN_PATIENCE){
            GameplayLog.event(entity,"family","birth cabin lost brood={} hat={} active={}",brood.id,cabinHatId,birth.active());
            if(birth.active()&&liveBirth() instanceof LiveBirth running&&running.cabinChosen())birth.stop("cabin_unready");
            cabinHatId=null;
        }
        if(expecting&&!birth.active()){
            if(brood.kind==FamilyData.BirthKind.LIVE&&brood.elapsed>=brood.duration-LiveBirth.APPROACH_LEAD&&!brood.id.equals(cabinCheckedBrood)){
                cabinCheckedBrood=brood.id;
                var hat=PlacedHatEntity.find(entity);
                var cabin=hat==null?null:hat.behavior().birthCabin(hat,entity);
                cabinHatId=cabin!=null&&cabin.fits(brood)?hat.getUUID():null;
            }
            if(brood.kind==FamilyData.BirthKind.LIVE){
                boolean sited=cabinBirth()||!shoreLanding()&&LiveBirth.motherSite(this,brood,true,LiveBirth.catcher(entity,brood),false)==null;
                gestate(brood,sited);
            }
            var nextBirth=active.stream().filter(FamilyLife::pregnant)
                    .min(Comparator.comparingInt(b->Math.max(0,b.duration-b.elapsed))).orElse(brood);
            tryStartBirth(nextBirth);
        }
        float stemDamage=0f;
        for(var b:new ArrayList<>(attached)){
            if(pregnant(b)&&b.kind==FamilyData.BirthKind.STEM){
                if(entity.life().isSleeping())entity.life().wakeForStemFood();
                stemDamage+=advanceStem(b);
            }
        }
        deferredStemDamage+=stemDamage;
        if(deferredStemDamage>0f&&entity.invulnerableTime<=10){
            boolean anyGrace=false;
            for(var b:activeBroods())
                if(b.kind==FamilyData.BirthKind.STEM&&b.fastStem&&b.emptyAt>=0&&b.elapsed-b.emptyAt<StemDrain.ZERO_NUTRITION_GRACE){anyGrace=true;break;}
            float hit=StalkRules.clampedDepletionDamage(deferredStemDamage,entity.getHealth(),anyGrace);
            deferredStemDamage=0f;
            if(hit>0f){
                entity.body().stemDepletionDamage(hit);
                if(!entity.isAlive())return;
            }
        }
        birth.tick();
    }
    /** Starts the bound {@link LiveBirth} choreography once labour is near enough to set the catch hat down, or at term / ripe fruit. */
    private void tryStartBirth(FamilyData.Brood brood){
        if(shoreLanding())return;
        boolean live=brood.kind==FamilyData.BirthKind.LIVE;
        int toTerm=Math.max(0,brood.duration-brood.elapsed);
        if(live&&cabinBirth()){
            if(toTerm<=0)birth.start(LiveBirth.cast(this,brood,null,"push",new LiveBirth.Cabin(cabinHatId)));
            return;
        }
        var catcher=LiveBirth.catcher(entity,brood);
        var alreadyDown=LiveBirth.placedHatOf(catcher);
        if(alreadyDown!=null){
            if(toTerm<=0&&(!live||deliveryGrounded())){
                termWaitBrood=null;
                birth.start(LiveBirth.cast(this,brood,catcher,live?"exit":"stem_site",new LiveBirth.PlacedHat(alreadyDown.getUUID())));
            }
            return;
        }
        if(LiveBirth.needsPlaceHat(entity,catcher)){
            boolean self=catcher==entity;
            int lead=LiveBirth.placeLead(catcher,self,live);
            if(toTerm<=lead){
                var site=LiveBirth.motherSite(this,brood,live,catcher,false);
                boolean motherReady=(site==null||toTerm<=0)&&(!live||deliveryGrounded());
                boolean helperReady=self||catcher.family().readyToCatch(entity)
                        ||toTerm<=0&&catcher.distanceToSqr(entity)<=64&&ordinaryLandFree(catcher);
                if(motherReady&&helperReady){
                    termWaitBrood=null;
                    birth.start(LiveBirth.cast(this,brood,catcher,"place",new LiveBirth.PlacedHat(null)));
                    return;
                }
                if(!self&&toTerm<=0&&catcher.family().catchingMother(entity)){
                    if(!brood.id.equals(termWaitBrood)){termWaitBrood=brood.id;termWaitStart=level().getGameTime();}
                    if(level().getGameTime()-termWaitStart<LiveBirth.CATCH_WAIT)return;
                    GameplayLog.event(entity,"family","catch window closed brood={} reason=catcher_late receiver={}",brood.id,FamilyNest.large(entity)?"Nest":"Ground");
                }
            }
            if(toTerm>0)return;
        }
        if(toTerm>0)return;
        termWaitBrood=null;
        LiveBirth.Receiver receiver=FamilyNest.large(entity)?new LiveBirth.Nest():new LiveBirth.Ground();
        var cheer=catcher!=null&&catcher!=entity&&PlacedHatEntity.find(catcher)==null?catcher:null;
        birth.start(LiveBirth.cast(this,brood,cheer,live?"exit":"stem_site",receiver));
    }

    private void tickGrowth(boolean becameAdult) {
        if (age == GrowthTiming.SUBADULT_START || age == GrowthTiming.ELDER_START)
            GameplayLog.event(entity, "growth", "age boundary age={} stage={} subadult={} elder={} nourishment={} scale={}",
                    age, stage, subadult(), elder(), nourishment, scale);
        if(becameAdult)entity.subspecies().resolveAdultDeibu();
        String cause=entity.conditions().cause(MalnutritionRule.ID);
        if(becameAdult&&entity.conditions().malnourished()&&MalnutritionRule.persistentCause(cause)){
            float load=entity.conditions().load(MalnutritionRule.ID);
            float factor=StalkRules.stuntedAdultFactor(load,new Random(entity.getUUID().getMostSignificantBits()^0x57554e54L).nextDouble());
            float before=adultScale;
            adultScale=Math.clamp(adultScale*factor,.64f,1.2f);
            GameplayLog.event(entity,"growth","adult stunted cause={} load={} factor={} adultScale={}->{}",
                    cause,String.format(Locale.ROOT,"%.2f",load),
                    String.format(Locale.ROOT,"%.3f",factor),String.format(Locale.ROOT,"%.3f",before),
                    String.format(Locale.ROOT,"%.3f",adultScale));
        }
        if(entity.life().nutrition()>=45&&entity.getHealth()>=entity.getMaxHealth()*.6){
            nourishmentCarry+=entity.conditions().effects().growth();
            if(nourishmentCarry>=1f){int add=(int)nourishmentCarry;nourishment+=add;nourishmentCarry-=add;}
        }
        if(!awaitingLanding&&entity.tickCount%GROW_INTERVAL==0&&entity.life().nutrition()>=35)grow(false);
    }
    private final Set<UUID> stemWarningBroods=new HashSet<>();
    /** Unpaid stem depletion summed across stalks and ticks so hurt cooldown never swallows extra stalks. */
    private float deferredStemDamage;

    /** The attached stem grows from the bearer once per loaded tick. Returns depletion damage to queue. */
    private float advanceStem(FamilyData.Brood brood){
        if(brood.elapsed>=brood.duration)return 0f;
        int elapsed=++brood.elapsed;
        FamilyData.get(level()).setDirty();
        if(elapsed==1)GameplayLog.event(entity,"family","stem sprouted brood={} elapsed={} duration={} fruit={}",
                brood.id,elapsed,brood.duration,brood.children.size());
        int ticks=StemDrain.drawTicks(elapsed,brood.duration,brood.drawInterval());
        if(brood.fastStem){
            if(entity.life().nutrition()>0)brood.emptyAt=-1;
            else if(brood.emptyAt<0)brood.emptyAt=elapsed;
            if(!stemWarningBroods.contains(brood.id)&&stemDepletionWarning()){
                stemWarningBroods.add(brood.id);
                entity.speakCue("hungry_stem"); // a starving cry for help, not a wound
                for(var player:level().getEntitiesOfClass(ServerPlayer.class,entity.getBoundingBox().inflate(12)))
                    player.displayClientMessage(Component.translatable("stem.mcyukkuri.help",entity.getName()),true);
                GameplayLog.event(entity,"family","stem depletion warning brood={} elapsed={} duration={} nutrition={} health={}",
                        brood.id,elapsed,brood.duration,entity.life().nutrition(),entity.getHealth());
            }
        }
        if(ticks==0)return 0f;
        int unborn=brood.unborn();
        float cost=brood.draw(ticks);
        float before=entity.life().nutrition(),spent=Math.min(cost,before);
        entity.life().spendNutrition(spent);
        if(brood.fastStem&&entity.life().nutrition()<=0&&brood.emptyAt<0)brood.emptyAt=elapsed;
        float strain=io.github.longshou.mcyukkuri.body.MalnutritionRule.stemDrawSpike(spent,cost-spent,entity.life().nutrition());
        if(strain>0f)entity.conditions().spike(io.github.longshou.mcyukkuri.body.MalnutritionRule.ID,strain,"stem_birth");
        float damage=0f;
        if(spent<cost){
            float healthBefore=entity.getHealth();
            damage=brood.fastStem?StemDrain.damage(cost-spent,healthBefore,elapsed,brood.emptyAt)
                    :(cost-spent)/StemDrain.NUTRITION_PER_HEALTH;
            GameplayLog.event(entity,"family","stem drew body brood={} elapsed={} duration={} fruit={} nutrition_drawn={} deficit={} damage_queued={} health={}",
                    brood.id,elapsed,brood.duration,unborn,spent,cost-spent,damage,healthBefore);
        }
        if(entity.isAlive()&&(elapsed==brood.drawInterval()||elapsed==brood.duration))
            GameplayLog.event(entity,"family","stem {} brood={} elapsed={} duration={} fruit={} nutrition={}->{} health={}",
                    elapsed==brood.duration?"ripe":"first draw",brood.id,elapsed,brood.duration,unborn,before,entity.life().nutrition(),entity.getHealth());
        // The attack's release and fright response keep their own timing.
        if(entity.isAlive()&&!entity.life().isSleeping()&&elapsed==Math.min(StemDrain.LEGACY_DRAW_TICKS,brood.duration)&&brood.incidentSource!=null)
            Performances.play(entity, "fear.stem_drain_realize", Facts.of("aftermath_realize"));
        return damage;
    }
    /** One loaded tick of live gestation: "" when it ran, else why it waits. */
    String gestate(FamilyData.Brood b,boolean sited){
        if(b.elapsed>=b.duration-LiveBirth.NEST_GRACE&&!deliverySupported())return "must_go_ashore";
        if(!(b.elapsed<b.duration-LiveBirth.NEST_GRACE?gestationReady():readyForDelivery()))return "mother_not_ready";
        if(!sited&&b.elapsed>=b.duration-LiveBirth.NEST_GRACE)return "no_place_for_term";
        if(!bellyRoom(b))return "no_room_for_belly";
        if(b.elapsed>=b.duration)return "";
        if(++b.elapsed%200==0)entity.life().spendNutrition(1);
        if(b.elapsed==b.duration)GameplayLog.event(entity,"family","delivery labor started brood={} kind={} children={}",b.id,b.kind,b.children.size());
        FamilyData.get(level()).setDirty();return "";
    }
    // ==== wild brood ====
    /** Where a wild predator mother gives birth when her feet are not on ground that takes the outlet and the launch: the dry ground she flies down to. */
    public record CanopyBirth(Vec3 stand, float yaw) {}
    private CanopyBirth broodSite;
    private long nextBroodSurvey;
    /** A wild predator mother in the last {@link LiveBirth#APPROACH_LEAD} ticks of her live gestation, or in her labour. */
    public boolean wildBrood() {
        var brood = brood();
        return entity.getVariant().isPredator() && entity.status().identity().wild() && brood != null
                && !brood.complete() && !brood.cancelled && brood.elapsed >= brood.duration - LiveBirth.APPROACH_LEAD;
    }
    public CanopyBirth canopyBirth() {
        if (!wildBrood()) return null;
        // With a real aerie, labour goes to its centre (LiveBirth.site's nest-stand branch), not a ground fallback.
        var care = FamilyNest.care(entity);
        if (care != null && care.canopyNest()) return null;
        if (level().getGameTime() >= nextBroodSurvey) {
            nextBroodSurvey = level().getGameTime()+20;
            broodSite = chooseBroodSite();
        }
        return broodSite;
    }
    private CanopyBirth chooseBroodSite() {
        if (entity.onGround() && groundBirthFits(entity.position(),entity.yBodyRot)) return null;
        // Keep the chosen clearing and facing while descending. Losing its support triggers a new survey.
        float yaw = broodSite != null ? broodSite.yaw() : entity.yBodyRot;
        if (broodSite != null && groundBirthFits(broodSite.stand(),yaw) && entity.predator().reachableBroodStand(broodSite.stand())) return broodSite;
        var ground = entity.predator().broodGroundStand(at -> groundBirthFits(at,yaw));
        return ground == null ? null : new CanopyBirth(ground,yaw);
    }
    /** Every unborn child's outlet is clear at this stand and facing (the labour's own check, read ahead). */
    private boolean outletsClear(Vec3 feet, float yaw) {
        var brood = brood();
        for (int i=0; i<brood.children.size(); i++)
            if (!brood.children.get(i).born && !LiveBirthGeometry.clear(entity,i,feet,yaw)) return false;
        return true;
    }
    /** The newborn can come out ahead of her at this stand and facing onto floor that takes its launch. */
    private boolean groundBirthFits(Vec3 feet, float yaw) {
        if (!entity.predator().birthGroundAt(feet.x,feet.y,feet.z) || !outletsClear(feet,yaw)) return false;
        var brood = brood();
        for (int i=0; i<brood.children.size(); i++)
            if (!brood.children.get(i).born && !LiveBirthGeometry.groundRoom(entity,i,feet,yaw)) return false;
        return true;
    }

    boolean readyForStemDrop(){
        return !entity.operations().active()&&!entity.isPanicking()&&!entity.isOnFire()&&!entity.isInWaterOrBubble()
                &&!entity.isPassenger()&&supported()
                &&!entity.isCommandPlaying()&&!entity.body().condition().blocksBreedingApproach()
                &&entity.life().mealTicks()==0&&!entity.life().isSleeping();
    }
    /** The next belly still fits where she stands. */
    boolean bellyRoom(FamilyData.Brood b){
        float next=LiveBirthGeometry.belly(Math.min(1,(b.elapsed+1f)/b.duration),b.children.size()-b.unborn(),b.children.size());
        return level().noCollision(entity,LiveBirthGeometry.bodyDimensions(entity,entity.growthScale(),next).scale(entity.getScale()).makeBoundingBox(entity.position()));
    }
    /** The last live child is out: the brood leaves her and the reproduction cooldown starts; the postpartum rest is the birth's beat. */
    void delivered(FamilyData.Brood b){
        if(!gestations.remove(b.id))return;
        recovery=Math.max(recovery,FamilyConfig.RECOVERY.get());
        float birthStrain=io.github.longshou.mcyukkuri.body.MalnutritionRule.liveBirthSpike(b.children.size(),entity.life().nutrition());
        entity.conditions().spike(io.github.longshou.mcyukkuri.body.MalnutritionRule.ID,birthStrain,"live_birth");
        GameplayLog.event(entity,"family","delivery complete brood={} recovery={} newborn={}",b.id,LiveBirthGeometry.RECOVERY,b.children.getLast().id);
    }
    /** Visible pregnancy and the brief post-delivery recovery of the mother's belly. */
    public float liveBelly() {
        var p=brood();
        if(p!=null&&!p.cancelled&&!p.complete()&&p.kind==FamilyData.BirthKind.LIVE)return LiveBirthGeometry.belly(p.progress(),p.children.size()-p.unborn(),p.children.size());
        var running=entity.level().isClientSide?null:liveBirth();return running==null?0:running.restingBelly();
    }
    public boolean readyForDelivery(){
        return deliverySupported()&&!entity.isVehicle()&&gestationReady();
    }
    public boolean cabinBirth(){var running=liveBirth();return running!=null?running.cabinChosen():cabinHatId!=null;}
    public BirthCabin birthCabin(){
        var running=liveBirth();
        if(running!=null)return running.cabin();
        return cabinHatId!=null&&level().getEntity(cabinHatId) instanceof PlacedHatEntity hat?hat.behavior().birthCabin(hat,entity):null;
    }
    boolean deliverySupported(){var cabin=birthCabin();return cabinBirth()?cabin!=null&&cabin.ready():deliveryGrounded();}
    boolean deliveryClear(FamilyData.Brood brood,int index){
        var cabin=birthCabin();return cabinBirth()?cabin!=null&&cabin.clear(brood,index):LiveBirthGeometry.clear(entity,index,entity.yBodyRot);
    }
    /** Live labour needs the mother's own dry ground, even when a choreography deadline expires. */
    boolean deliveryGrounded(){return !entity.isPassenger()&&supported()&&!entity.isInWaterOrBubble();}
    /** The birth conductor's own preparation lead also starts the shore return. */
    public static int shoreBirthLead(){return LiveBirth.APPROACH_LEAD;}
    public int currentShoreBirthLead(){
        var b=brood();
        return attachedStem(b)?b.duration:shoreBirthLead();
    }
    /** The shore return is still under way: her riders are aboard, or she is down but her hat still floats as a boat while her own
     *  landing runs (it ends with the hat worn again, or at its own deadline). The birth role waits for the hat so the newborns land in it. */
    private boolean shoreLanding(){
        if(!shoreBirthDue())return false;
        if(entity.isVehicle())return true;
        var hat=PlacedHatEntity.find(entity);var landing=Drive.running(entity,"aquatic");
        return hat!=null&&!hat.catches()&&landing!=null&&("come_ashore".equals(landing.id())||"resolve_own_hat".equals(landing.id()));
    }
    public boolean shoreBirthDue(){
        var b=brood();
        return attachedStem(b)||b!=null&&!b.cancelled&&!b.complete()&&b.kind==FamilyData.BirthKind.LIVE
                &&b.duration-b.elapsed<=shoreBirthLead()&&b.id.equals(cabinCheckedBrood)&&!cabinBirth();
    }
    private boolean tiredOnly(){
        var life=entity.life();
        return life.nutrition()>=30&&life.toiletPressure()<90&&life.wetness()<=40
                &&!entity.isInWaterOrBubble()&&!entity.isOnFire();
    }
    /** Pregnancy can advance aboard; labour and birth roles require her own ground support. */
    private boolean gestationReady(){
        return !entity.level().isClientSide&&entity.isAlive()&&!entity.inert()&&(supported()||onHost())&&!entity.operations().active()&&!entity.dailyLife().active()
                &&!entity.isPanicking()&&!entity.isCommandPlaying()&&!(entity.life().hasUrgentNeed()&&!(laboring()&&tiredOnly()))&&!entity.life().isSleeping()&&entity.life().mealTicks()==0
                &&entity.body().condition().readyForDelivery();
    }
    // ==== greeting and landing ====
    /** The newborn of the birth this body's partner or mother conducts, while its greeting lasts; read from that birth, never kept. */
    private LiveBirth.Welcome greeting(){
        for(var id:new UUID[]{partner(),mother})if(id!=null&&level().getEntity(id) instanceof YukkuriEntity parent&&parent!=entity
                &&parent.distanceToSqr(entity)<36&&parent.family().liveBirth() instanceof LiveBirth running&&running.welcome(level().getGameTime()) instanceof LiveBirth.Welcome hello
                &&!hello.baby().equals(entity.getUUID()))return hello;
        return null;
    }
    /** A greeting needs real ground or host support; being carried or airborne does not qualify. */
    private boolean greetingSupported(){return !flying()&&(entity.onGround()&&!entity.isPassenger()||onHost());}
    /** The newborn this awake, supported relative answers, from 30 ticks after an unhurt landing for 10 ticks. */
    private LiveBirth.Welcome answering(){
        var hello=greeting();long since=hello==null?-1:level().getGameTime()-hello.tick();
        return since>=30&&since<40&&greetingSupported()&&!entity.life().isSleeping()
                &&level().getEntity(hello.baby()) instanceof YukkuriEntity baby&&baby.isAlive()&&!baby.family().bumped()?hello:null;
    }
    /** Whom this body turns to for a birth greeting, or null: a waking newborn its nearest awake parent or sibling (once, before
     *  its first words), an awake supported relative with no birth role the unhurt newborn it is about to answer. */
    private YukkuriEntity greetee(){
        if(entity.firstWaking()){
            if(greetFaced||level().getGameTime()<wakesAt)return null;
            greetFaced=true;return level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(6),other->other!=entity
                &&other.isAlive()&&!other.life().isSleeping()&&(other.getUUID().equals(mother)||other.getUUID().equals(father)||mother!=null&&mother.equals(other.family().mother())))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
        }
        if(!greetingSupported()||entity.life().isSleeping())return null;
        var hello=greeting();long since=hello==null?-1:level().getGameTime()-hello.tick();
        return since>0&&since<30&&birthRole()==null
                &&level().getEntity(hello.baby()) instanceof YukkuriEntity baby&&baby.isAlive()&&!baby.family().bumped()?baby:null;
    }
    /** A newborn's first words: its kind's hello in the childish (young) tier when that tier has one, else its newborn line.
     *  Its relatives answer once, in kind: the hello echoed, or the newborn reply. */
    public String firstWords(){
        return NativeDialogue.has(entity.getVariant().dialogueSpecies(),"young",entity.myon().quirk(),"hello")?"hello":"newborn";
    }
    /** The newborn this relative greets with its small hop (answering, and the body can hop), or null. */
    LiveBirth.Welcome greetHop(){return entity.onGround()&&!entity.isPassenger()&&Gesture.smallHopImpulse(entity)>0?answering():null;}
    /** The father and the older siblings turn to a landed newborn and answer its first greeting with the classic one (L36: a
     *  heard ゆっくりしていってね is echoed). A hurt one startles them first, the startle held whole (MISS_SHOCK, nothing else
     *  shown over it); only then does the mate go to comfort it. */
    private void greet(){
        if(!(greeting() instanceof LiveBirth.Welcome hello)||entity.life().isSleeping()||!(level().getEntity(hello.baby()) instanceof YukkuriEntity baby)||!baby.isAlive())return;
        long since=level().getGameTime()-hello.tick();boolean hurt=baby.family().bumped(),mate=partner()!=null&&partner().equals(baby.family().mother());
        if(greetingSupported())entity.getLookControl().setLookAt(baby,20,20);
        if(since==0&&mate&&!hurt){
            var b=FamilyData.get(level()).brood(baby.family().birthId());
            if(b!=null&&entity.getUUID().equals(b.father))FamilyData.get(level()).markFatherAtBirth(b);
            Performances.play(entity, "joy.meet_kin", Facts.of("parent_meet_kin"));
        }
        if(hurt&&since==6&&greetingSupported()){
            entity.mind().felt(EmotionEvent.FRIGHTENED);Performances.play(entity, "fear.hurt_newborn", Facts.of("newborn_hurt_fear"));BirthStaging.sweat(entity);
        }
        if(hurt&&since==6+MISS_SHOCK&&mate&&entity.distanceToSqr(baby)<256)comfort(baby);
        if(since==30&&!hurt&&answering()!=null){
            var b=FamilyData.get(level()).brood(baby.family().birthId());
            if(b!=null&&entity.getUUID().equals(b.father))FamilyData.get(level()).markFatherAtBirth(b);
            Performances.play(entity, "joy.family_together", Facts.of(""));boolean spoken=entity.speak(baby.family().firstWords());BirthStaging.affection(entity);
            GameplayLog.event(entity,"family","birth greeting child={} spoken={} host={}",baby.getUUID(),spoken,entity.getVehicle()==null?null:entity.getVehicle().getUUID());
        }
    }
    /** Whether this newborn came out of a soft body ({@link BirthWay#SQUEEZED}). */
    private boolean squeezedOut(){var b=birthId==null?null:FamilyData.get(level()).brood(birthId);return b!=null&&b.kind==FamilyData.BirthKind.LIVE&&b.way==BirthWay.SQUEEZED;}
    /** How long this newborn sleeps on where it came down softly: one that was squeezed out or let go of the stalk only wakes after a while; one that was hurt cries at once. */
    int sleepsOn(){
        var b=birthId==null?null:FamilyData.get(level()).brood(birthId);
        return b==null||bumped||entity.isInWaterOrBubble()||b.kind==FamilyData.BirthKind.LIVE&&b.way!=BirthWay.SQUEEZED?0:ClipMarkers.of(YukkuriAction.FIRST_WAKE_LATE.id()).ticks("awake",54)-10;
    }
    /** How the birth looks that this mother has or has just had. */
    public BirthWay birthWay(){var running=liveBirth();var b=running==null?brood():running.brood();return b==null?BirthWay.PARTED:b.way;}
    /** Since when this mother rests after her last birth, or -1. */
    public long restSince(){var running=liveBirth();return running==null?-1:running.restSince();}
    /** Her face after a birth: the one drawn for it of {@code birth_rest}, whose first the clips are written with. */
    public String birthFace(String face){
        var faces=FaceRules.birthRest();var running=liveBirth();var b=running==null?brood():running.brood();
        return b==null||!face.equals(faces.getFirst())?face:faces.get(Math.floorMod(b.face,faces.size()));
    }
    /** The first real contact decides: the hat it rides, the water, a nest's supported floor, its soft rim, or the bare ground. */
    private void land() {
        boolean pad=FamilyNest.cushions(entity) || entity.getVariant().isPredator() && entity.onGround()
                && entity.childhood().padUnderfoot()!=null,hat=entity.getVehicle()!=null;
        var rim=entity.isInWaterOrBubble()||pad?null:hat?Occupancy.hollow(entity):FamilyNest.rimCentre(entity);
        if(rim!=null&&rimRolls<RIM_ROLLS){
            // On the soft rim or bolster it tumbles down the inner slope toward the floor (project design); on a hat's brim it tumbles
            // into the hollow when there is room, else off the outer side (Gesture ROLL_IN); the next contact decides again.
            rimRolls++;entity.fallDistance=0;
            GameplayLog.event(entity,"family","newborn on {} rim rolls inward roll={} at={} centre={}",hat?"hat":"nest",rimRolls,entity.position(),rim);
            entity.motor().run(BIRTH_BODY,new Gesture(Gesture.Kind.ROLL_IN,rim));return;
        }
        awaitingLanding=false;
        var bed=entity.getVehicle()==null&&!entity.isInWaterOrBubble()?carryingBed():null;
        String outcome=Attach.of(entity) instanceof AttachState.OnHost?"HAT":entity.isInWaterOrBubble()?"WATER":pad||bed!=null?"CUSHION":rim!=null?"RIM":"GROUND";
        CompanionMemory.changedCompany(entity, false);
        landingOutcome=outcome;landingImpactVy=airVy;
        landingFromAim=launch==null||launch.aim()==null?Double.NaN:Math.hypot(entity.getX()-launch.aim().x,entity.getZ()-launch.aim().z);
        var parent=mother!=null&&level().getEntity(mother) instanceof YukkuriEntity found?found:null; // the newborn has no exhibit tag
        if(outcome.equals("CUSHION")||outcome.equals("RIM")){
            // On the nest floor, or still on its soft rim after rolling: unhurt; a rim kit stays until it crawls or is carried in.
            entity.fallDistance=0;GameplayLog.event(entity,"family","newborn landed on nest {} rimRolls={}",outcome.equals("RIM")?"soft rim":"cushion",rimRolls);
        }else if(outcome.equals("WATER")&&launch!=null){
            // Missed into the water: the newborn cannot swim and drowns by immersion unless a parent brings it out.
            BirthStaging.thud(entity);entity.waterDistress().plunge();
            BirthStaging.caption(parent,"漏接落水：新生儿掉进水里，无法自救，须亲油及时救起，否则溺亡");return;
        }else if(outcome.equals("GROUND")){
            // The uncushioned fall (project original): a thud, a small bounce, a real wound through the ordinary injury record, a cry; never lethal.
            boolean alreadyHurt=coatHurt;
            bumped=true;bumpTicks=140;BirthStaging.thud(entity);BirthStaging.whimper(entity);
            float healthBefore=entity.getHealth(),lost=alreadyHurt?0f:Math.min(2f,healthBefore-1f);
            if(lost>0)entity.hurt(level().damageSources().fall(),lost);
            GameplayLog.event(entity,"family","birth impact injury lost={} health={}->{} coatHurt={}",String.format(Locale.ROOT,"%.1f",Math.max(0f,lost)),healthBefore,entity.getHealth(),alreadyHurt);
            // The bounce is this body's own small-hop impulse (Gesture HOP_SMALL), thrown from its own decision tick.
            double lift=Gesture.smallHopImpulse(entity);var motion=entity.getDeltaMovement();
            if(lift>0)entity.motor().run(BIRTH_BODY,new Launch(new Vec3(motion.x,lift,motion.z),"birth_impact"));
            entity.mind().felt(EmotionEvent.WOUND_DISTRESS);Performances.play(entity, "sad.newborn_dropped", Facts.of("wounded_dropped"));
            if(stemChoicePending)wakesAt=level().getGameTime()+20;
            BirthStaging.caption(parent,"漏接：新生儿重重摔在地上，弹了一下，受了摔伤哭了起来（进入伤势系统，不致命，可照料）");return;
        }
        // The greeting waits until its waking has opened the eyes and reached its happy face, not the landing tick;
        // meanwhile it turns to its nearest kin (birthTravel).
        int sleeps=sleepsOn();wakesAt=level().getGameTime()+sleeps;
        greetFaced=false;Performances.play(entity, "joy.newborn_land", Facts.of("newborn").band(sleeps>0?"sleeps_on":"wakes"));
    }
    /** Born under an unremoved raincoat: crushed with survivable damage and a real dent wound. */
    void coatCrushed(YukkuriEntity mother){
        if(coatHurt||entity.level().isClientSide||!entity.isAlive())return;
        coatHurt=true;bumped=true;bumpTicks=140;
        float before=entity.getHealth(),lost=RaincoatRules.crushDamage(before,entity.getMaxHealth());
        if(lost>0)entity.hurt(level().damageSources().cramming(),lost);
        boolean wounded=entity.body().woundAt(BodyPart.SIDE,"dent",2);
        BirthStaging.thud(entity);BirthStaging.whimper(entity);
        entity.mind().felt(EmotionEvent.WOUND_DISTRESS);
        Performances.play(entity,"sad.newborn_dropped",Facts.of("wounded_coat_crush"));
        if(mother!=null&&mother.isAlive()&&!mother.life().isSleeping()){
            mother.mind().felt(EmotionEvent.FRIGHTENED);
            BirthStaging.sweat(mother);
        }
        GameplayLog.event(entity,"family","birth raincoat injury mother={} lost={} health={}->{} wound={}",
                mother==null?null:mother.getUUID(),String.format(Locale.ROOT,"%.1f",lost),before,entity.getHealth(),wounded?"dent":"none");
    }
    public boolean coatHurt() { return coatHurt; }
    /** Cut-stalk newborn looks round after waking: living parent first, else nearby grown yukkuri decide by their own numbers, else nearest player becomes owner (PET at once), else stray alone. */
    private void tickStemBirthChoice() {
        if (!stemChoicePending) return;
        if (Custody.view(entity).owner() != null) { stemChoicePending = false; return; }
        if (entity.isInWaterOrBubble() || entity.life().isSleeping() || level().getGameTime() < wakesAt) return;
        var bioParent = nearbyBioParent();
        if (bioParent != null) { finishBioParent(bioParent); return; }
        if (stemChoicePhase == 0) {
            if (stemChoiceTimer == 0) {
                var look = nearestStemLook();
                if (look != null) entity.getLookControl().setLookAt(look, 30, 30);
            } else {
                double angle = entity.getYRot() * Math.PI / 180.0 + Math.sin(stemChoiceTimer * 0.35) * 1.1;
                entity.getLookControl().setLookAt(entity.getX() - Math.sin(angle) * 2.5, entity.getEyeY(), entity.getZ() + Math.cos(angle) * 2.5);
            }
            if (++stemChoiceTimer >= 20) {
                stemChoicePhase = 1;
                stemChoiceTimer = 0;
            }
            return;
        }
        var adults = hearingStemAdults();
        if (adults.isEmpty() && hearingBioParent() == null) {
            resolveNoAdults();
            return;
        }
        if (!stemChoiceCalled) {
            stemChoiceCalled = true;
            stemChoiceCallAt = level().getGameTime();
            var look = adults.isEmpty() ? hearingBioParent() : adults.getFirst();
            if (look != null) entity.getLookControl().setLookAt(look, 30, 30);
            entity.speakCueThen("stem_call_mother", null, 2, this::resolveStemAdults);
            return;
        }
        if (level().getGameTime() - stemChoiceCallAt >= 80) resolveStemAdults();
    }
    private boolean isBioParent(UUID id) {
        return id != null && (id.equals(mother) || id.equals(father));
    }
    private YukkuriEntity nearbyBioParent() {
        for (UUID id : new UUID[]{mother, father}) {
            if (id != null && level().getEntity(id) instanceof YukkuriEntity parent && FamilyData.bioParentNear(entity, parent)) return parent;
        }
        return null;
    }
    private YukkuriEntity hearingBioParent() {
        for (UUID id : new UUID[]{mother, father}) {
            if (id != null && level().getEntity(id) instanceof YukkuriEntity parent && parent.isAlive() && !parent.isRemoved()
                    && parent.distanceToSqr(entity) <= 16 * 16 && !parent.inert()
                    && Senses.hears(parent, entity.getEyePosition(), null, Cue.LOST_CRY)) return parent;
        }
        return null;
    }
    private Entity nearestStemLook() {
        var adults = hearingStemAdults();
        if (!adults.isEmpty()) return adults.getFirst();
        return nearestStemPlayer();
    }
    private List<YukkuriEntity> hearingStemAdults() {
        var list = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(16),
                other -> other != entity && !isBioParent(other.getUUID()) && other.isAlive() && !other.isRemoved() && other.family().adult()
                        && !other.inert() && other.status().identity() != Identity.STOCK
                        && Senses.hears(other, entity.getEyePosition(), null, Cue.LOST_CRY));
        list.sort(Comparator.comparingDouble(entity::distanceToSqr));
        return list;
    }
    private net.minecraft.world.entity.player.Player nearestStemPlayer() {
        return level().getEntitiesOfClass(net.minecraft.world.entity.player.Player.class, entity.getBoundingBox().inflate(16),
                        player -> player.isAlive() && !player.isSpectator() && entity.hasLineOfSight(player))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }
    private void finishBioParent(YukkuriEntity parent) {
        stemChoicePending = false;
        var m = mother != null && level().getEntity(mother) instanceof YukkuriEntity found ? found : null;
        var f = father != null && level().getEntity(father) instanceof YukkuriEntity found ? found : null;
        FamilyData.inheritFromParent(entity, m, f);
        absence().sighted(parent);
        entity.getLookControl().setLookAt(parent, 30, 30);
        Performances.play(entity, "joy.wild_kin", Facts.of(""));
        entity.speakCueTo(firstWords(), null, 2, parent);
        GameplayLog.event(entity, "family", "stem birth choice outcome=parent child={} parent={} identity={}",
                entity.getUUID(), parent.getUUID(), entity.status().identity().id());
    }
    private void resolveStemAdults() {
        if (!stemChoicePending) return;
        var bioParent = nearbyBioParent();
        if (bioParent == null) bioParent = hearingBioParent();
        if (bioParent != null) { finishBioParent(bioParent); return; }
        var adults = hearingStemAdults();
        if (adults.isEmpty()) { resolveNoAdults(); return; }
        stemChoicePending = false;
        var data = FamilyData.get(level());
        YukkuriEntity winner = null;
        StemImprintMath.Decision best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        int refusedCount = 0;
        for (var adult : adults) {
            var t = adult.life().personality().temperament();
            var id = adult.status().identity();
            var decision = StemImprintMath.evaluate(new StemImprintMath.Input(
                    !adult.life().isSleeping(),
                    data.dependents(adult),
                    adult.profile().aquatic() == entity.profile().aquatic(),
                    adult.getVariant().isPredator() == entity.getVariant().isPredator(),
                    adult.family().fosterRoomOk(entity),
                    adult.family().canRecognizeEachOther(entity),
                    adult.getVariant() == entity.getVariant(),
                    adult.profile().pool() == entity.profile().pool(),
                    t.caring(),
                    t.selfish(),
                    t.patient(),
                    t.attached(),
                    adult.life().nutrition(),
                    adult.mind().unease(),
                    id.companion()));
            GameplayLog.event(adult, "family",
                    "stem foster weighed child={} accepted={} score={} reason={} caring={} selfish={} dependents={} nutrition={} sameSpecies={} pet={}",
                    entity.getUUID(), decision.accepted(), String.format(Locale.ROOT, "%.2f", decision.score()), decision.reason(),
                    String.format(Locale.ROOT, "%.2f", t.caring()), String.format(Locale.ROOT, "%.2f", t.selfish()),
                    data.dependents(adult), Math.round(adult.life().nutrition()), adult.getVariant() == entity.getVariant(), id.companion());
            if (decision.accepted()) {
                double dist = entity.distanceToSqr(adult);
                if (best == null || decision.score() > best.score() || decision.score() == best.score() && dist < bestDist) {
                    winner = adult;
                    best = decision;
                    bestDist = dist;
                }
            } else {
                refusedCount++;
                adult.getLookControl().setLookAt(entity, 30, 30);
                String perf = decision.reason().equals("cold") && t.cocky() >= 0.35 ? "anger.food_proud"
                        : t.timid() >= 0.70 ? "sad.junk_refused_meek" : "sad.lesson_refused";
                Performances.play(adult, perf, Facts.of("refused"));
                adult.speakCue("stem_foster_refuse", null, 2);
            }
        }
        if (winner != null) {
            winner.family().acceptStemFoster(entity, best.score());
            return;
        }
        var before = entity.status().identity();
        entity.pet().markTownRoots();
        YukkuriStatus.identityChanged(entity, before, "stem_refused");
        Performances.play(entity, "sad.driven_off", Facts.of("refused"));
        entity.speakCue("stem_refused_stray", null, 2);
        GameplayLog.event(entity, "family", "stem birth choice outcome=stray_refused child={} refused={} identity={}",
                entity.getUUID(), refusedCount, entity.status().identity().id());
    }
    private void acceptStemFoster(YukkuriEntity child, double score) {
        commitFoster(child);
        var before = child.status().identity();
        var myId = entity.status().identity();
        if (myId.companion()) {
            var parentCustody = Custody.view(entity);
            if (parentCustody.owner() != null) {
                Custody.assign(child, parentCustody.owner(), parentCustody.ownerKind(), Custody.Role.COMPANION);
                YukkuriStatus.identityChanged(child, before, "stem_foster_owner");
            }
        } else if (myId == Identity.STRAY) {
            child.pet().markTownRoots();
            YukkuriStatus.identityChanged(child, before, "stem_foster_stray");
        } else if (myId == Identity.WILD_SETTLEMENT) {
            child.settlement().inherit(entity);
        } else if (myId == Identity.WILD_FAMILY) {
            if (FamilyNest.care(entity) != null) child.life().assignHome(entity.life().home());
            else child.habitat().takeInBy(entity);
        }
        YukkuriWorldData.get(level()).relate(child.getUUID(), entity.getUUID(), 25);
        YukkuriWorldData.get(level()).relate(entity.getUUID(), child.getUUID(), 20);
        entity.getLookControl().setLookAt(child, 30, 30);
        Performances.play(entity, "joy.family_together", Facts.of(""));
        entity.speakCueTo("stem_foster_accept", null, 2, child);
        child.getLookControl().setLookAt(entity, 30, 30);
        Performances.play(child, "joy.wild_kin", Facts.of("caregiver_foster"));
        GameplayLog.event(child, "family", "stem birth choice outcome=foster child={} foster={} owner={} identity={} score={}",
                child.getUUID(), entity.getUUID(), Custody.view(child).owner(), child.status().identity().id(),
                String.format(Locale.ROOT, "%.2f", score));
    }
    private void resolveNoAdults() {
        stemChoicePending = false;
        var player = nearestStemPlayer();
        var before = entity.status().identity();
        if (player != null) {
            Custody.assign(entity, player, Custody.Role.COMPANION);
            entity.settlement().exile();
            if (entity.habitat().hasMemory()) { entity.habitat().release(); entity.life().releaseHome(); }
            YukkuriStatus.identityChanged(entity, before, "stem_imprint");
            YukkuriWorldData.get(level()).relate(entity.getUUID(), player.getUUID(), 25);
            entity.getLookControl().setLookAt(player, 30, 30);
            Performances.play(entity, "joy.wild_kin", Facts.of(""));
            entity.speakCueTo("stem_owner_imprint", null, 2, player);
            GameplayLog.event(entity, "family", "stem birth choice outcome=player_owner child={} owner={} identity={}",
                    entity.getUUID(), player.getUUID(), entity.status().identity().id());
            return;
        }
        entity.pet().markTownRoots();
        YukkuriStatus.identityChanged(entity, before, "stem_alone");
        Performances.play(entity, "fear.cower", Facts.of(""));
        entity.speakCue("stem_alone", null, 2);
        GameplayLog.event(entity, "family", "stem birth choice outcome=stray_alone child={} identity={}",
                entity.getUUID(), entity.status().identity().id());
    }
    public boolean bumped() { return bumped; }
    // ==== postpartum beats ====
    /** Postpartum and comfort turns as a motor owner, active only while one of those beats runs. */
    private final MotorOwner beats=new MotorOwner(){@Override public String ownerId(){return "family_birth_beats";}
        @Override public boolean active(){return comfortTicks>0||liveBirth()!=null&&"linger".equals(liveBirth().beat());}};
    /** Her postpartum rest (project original; the nuzzle is Wiki E06): she turns to the newborn, startles at a hurt one, nuzzles and licks it. */
    private void recoveryBeats(int age){
        var b=liveBirth()==null?null:liveBirth().brood();YukkuriEntity baby=null;
        if(b!=null)for(var child:b.children)if(child.born&&level().getEntity(child.id) instanceof YukkuriEntity found&&found.isAlive())baby=found;
        if(baby==null)baby=level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(5),other->other!=entity&&other.isAlive()
                &&entity.getUUID().equals(other.family().mother())&&!other.family().adult()).stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
        if(baby==null)return;
        if(age>=24&&age<=150){entity.getLookControl().setLookAt(baby,20,20);if(age>=40)turnTo(baby);}
        if(age==24&&baby.family().bumped()){
            entity.mind().felt(EmotionEvent.FRIGHTENED);Performances.play(entity, "fear.newborn_hurt_turn", Facts.of("newborn_hurt_fear"));BirthStaging.sweat(entity);BirthStaging.caption(entity,"母油见孩子摔伤，惊慌地转向它");
        }
        if(age==88){Performances.play(entity, "joy.family_nuzzle", Facts.of("nuzzle_comfort_child"));BirthStaging.affection(entity);if(baby.family().bumped())BirthStaging.caption(entity,"母油蹭脸安抚摔伤的孩子，随后轻舔");}
        if(age>=88&&rubsNewborn(baby))entity.careApproach().tick(baby,CareAct.Work.RUB);
        if(age==116){Performances.play(entity, "joy.home_glad", Facts.of(""));BirthStaging.affection(entity);}
    }
    /** Whether the newborn lies so near that her nuzzle after the birth is a real one, cheek to cheek, without either going anywhere for it. */
    private boolean rubsNewborn(YukkuriEntity baby){
        return comfortTicks==0&&supported()&&baby.family().supported()&&!Participation.beingTended(baby,entity)
                &&entity.position().subtract(baby.position()).multiply(1,0,1).length()<=FamilyFeedingContact.mouthDistance(entity,baby)+.3;
    }
    /** One bounded turn toward the baby (Face) from a decision tick; a running turn of these beats is left alone. */
    private void turnTo(YukkuriEntity baby){
        if(CareApproach.seatedWith(entity,baby))return;
        float yaw=(float)(Mth.atan2(baby.getZ()-entity.getZ(),baby.getX()-entity.getX())*Mth.RAD_TO_DEG)-90;var motor=entity.motor();
        if(motor.current() instanceof Face&&motor.owner()!=null&&beats.ownerId().equals(motor.owner().ownerId())||Math.abs(Mth.wrapDegrees(yaw-entity.yBodyRot))<=Face.FACE_ARRIVED)return;
        motor.run(beats,new Face(yaw));
    }
    /** True while this adult is walking to or actively comforting {@code child}. */
    public boolean comforting(YukkuriEntity child) { return comfortTicks > 0 && child.getUUID().equals(comfortBaby); }
    /** True while this adult is beside its fallen newborn actively stroking it. */
    public boolean comfortContact() { return comfortTicks > 0 && comfortNear > 0; }
    /** A parent hurries to a newborn that fell hard, worried, nuzzles it and licks it (project original; nuzzling is Wiki E06). */
    public void comfort(YukkuriEntity baby){
        if(entity.level().isClientSide||baby==null||baby==entity||!adult()||entity.inert()||!entity.isAlive())return;
        comfortBaby=baby.getUUID();comfortTicks=COMFORT;comfortNear=0;
        Performances.play(entity, "sad.comfort_child", Facts.of(""));
    }
    /** Only the COMFORT task may advance contact or steer. */
    private void tickComfort(){
        if(comfortTicks--==COMFORT)BirthStaging.caption(entity,"亲油走向哭泣的新生儿");
        var baby=comfortBaby!=null&&level().getEntity(comfortBaby) instanceof YukkuriEntity found&&found.isAlive()?found:null;
        if(baby==null||!adult()){comfortTicks=0;comfortNear=0;return;}
        double near=(entity.getBbWidth()+baby.getBbWidth())*.5+.12;
        // Her outlet is no comfort stand while a child is still inside her: standing there holds the whole delivery.
        var outlet=birthOutlet(baby);
        boolean inside=outlet!=null&&inBirthOutlet(outlet,entity.position());
        if(Participation.beingTended(baby,entity)){
            comfortNear=0;entity.getLookControl().setLookAt(baby,20,20);
            double watch=near+Math.max(1.2,entity.getBbWidth()+.4),gap=entity.position().subtract(baby.position()).multiply(1,0,1).length();
            if(inside||gap>watch+.3){
                var stand=SurfaceApproach.beside(entity,baby,watch,.4,Double.POSITIVE_INFINITY,at->outlet==null||!inBirthOutlet(outlet,at));
                if(stand==null)SurfaceApproach.halt(entity);else SurfaceApproach.walkAround(entity,stand,baby,1.0);
            }else SurfaceApproach.halt(entity);
            GameplayLog.limited(entity,"comfort","wait_turn."+baby.getUUID(),200,
                    "comfort waits at watch distance while child is tended baby={} distance={}",baby.getUUID(),Math.round(gap*100)/100.0);
            return;
        }
        if(inside||entity.position().subtract(baby.position()).multiply(1,0,1).length()>near+.2||Math.abs(entity.getY()-baby.getY())>.35||!entity.hasLineOfSight(baby)
                ||!supported()||!baby.family().supported()){
            comfortNear=0;entity.getLookControl().setLookAt(baby,20,20);
            var stand=SurfaceApproach.beside(entity,baby,near,.35,Double.POSITIVE_INFINITY,at->outlet==null||!inBirthOutlet(outlet,at));
            if(inside)GameplayLog.limited(entity,"comfort","birth_outlet."+baby.getUUID(),200,
                    "comfort stand in the mother's outlet space; stepping out baby={} mother={} stand={}",
                    baby.getUUID(),baby.family().mother(),stand);
            if(stand==null)SurfaceApproach.halt(entity);else SurfaceApproach.walkAround(entity,stand,baby,1.1);
            return;
        }
        // Close by, they rub cheeks: the same real contact as every other care. Where that does not come about (it is wet, she has another within
        // her, no ground for it) she stays beside it and looks at it.
        var rub=outlet==null?entity.careApproach().tick(baby,CareAct.Work.RUB):CareApproach.Result.FAILED;
        if(rub==CareApproach.Result.APPROACHING)return;
        if(rub==CareApproach.Result.FAILED){
            // The head looks where the body turns: a head left on an older target drags the body yaw back off the turn every tick, restarting it.
            SurfaceApproach.halt(entity);entity.getLookControl().setLookAt(baby,20,20);turnTo(baby);
        }
        comfortNear++;
        if(comfortNear==10){Performances.play(entity, "joy.comfort_nuzzle", Facts.of("nuzzle_comfort_child"));BirthStaging.affection(entity);BirthStaging.caption(entity,"蹭脸安抚");}
        if(comfortNear==70){Performances.play(entity, "joy.home_glad", Facts.of(""));BirthStaging.affection(entity);BirthStaging.caption(entity,"轻轻舔舐安抚");}
        if(comfortNear>=130||rub==CareApproach.Result.CONTACT&&entity.careApproach().actOver()){comfortTicks=0;comfortNear=0;entity.careApproach().cancel();}
    }
    /**
     * The room a labouring mother's outlet needs right now, at the yaw she holds: the next unborn child's release box (the box
     * {@link LiveBirthGeometry#clear} refuses a living body in) grown into her own body, so a stand in either is in the outlet's way.
     * Null when the hurt one's mother has no live child left inside her (the comfort is then nobody's obstruction).
     */
    private AABB birthOutlet(YukkuriEntity baby){
        if(!(baby.family().mother() instanceof UUID mom)||!(level().getEntity(mom) instanceof YukkuriEntity mother))return null;
        var brood=mother.family().brood();
        if(brood==null||brood.cancelled||brood.complete()||brood.kind!=FamilyData.BirthKind.LIVE)return null;
        int index=0;while(brood.children.get(index).born||brood.children.get(index).eggLost)index++;
        return LiveBirthGeometry.childDimensions(brood.children.get(index),mother.getScale())
                .makeBoundingBox(LiveBirthGeometry.position(mother,index)).minmax(mother.getBoundingBox());
    }
    /** Whether this body, stood at {@code stand}, would lie in that outlet space (the tolerance {@link LiveBirthGeometry#clear} reads bodies with). */
    private boolean inBirthOutlet(AABB outlet,Vec3 stand){
        return entity.getBoundingBox().move(stand.subtract(entity.position())).inflate(.015).intersects(outlet);
    }
    // ==== hat chore and growth ====
    /** A catch hat this body set down that no running birth uses any more, or a dead owner's hat with this body's own young aboard. */
    private PlacedHatEntity hatChore(){
        if(Conductor.roleOf(entity)!=null)return null;
        var own=PlacedHatEntity.find(entity);
        var hat=own!=null&&own.catches()?own:foreignHat();
        return hat!=null&&choreFailed!=null&&choreFailed.equals(choreWorld(hat))?null:hat;
    }
    private PlacedHatEntity foreignHat(){
        return level().getEntitiesOfClass(PlacedHatEntity.class,entity.getBoundingBox().inflate(48),hat->hat.catches()&&hat.ownerYukkuri()!=null&&!hat.ownerYukkuri().equals(entity.getUUID())
                        &&FamilyData.get(level()).person(hat.ownerYukkuri()) instanceof FamilyData.Person owner&&owner.status==FamilyData.Status.DEAD
                        &&hat.getPassengers().stream().anyMatch(rider->rider instanceof YukkuriEntity young&&young.isAlive()&&!young.family().adult()&&Bonds.parentOf(entity,young)))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }
    /** The hat errand: unload the young this body may unload (a survivor only its own), then take its own hat back on. */
    private void tickHatChore(){
        var hat=choreHat;
        boolean own=hat.ownsPhysicalHat(entity);
        if(chore==null){
            if(hat.isRemoved()||!hat.catches()){stop();return;}
            var unload=new Unload(hat,entity,!own);
            Intent next=!unload.satisfied()?unload:own?LiveBirth.takeHat(entity,hat,level().getGameTime()+600):null;
            if(next==null){stop();return;}
            chore=new IntentRunner(entity,next,"hat_chore");chore.start();
            GameplayLog.limited(entity,"family","catch.cleanup",200,"catch cleanup started hat={} passengers={} foreign={}",hat.getUUID(),hat.getPassengers().size(),!own);
        }
        chore.tick();
        if(chore.result()==IntentRunner.Result.RUNNING)return;
        var ended=chore;chore=null;
        GameplayLog.event(entity,"family","catch cleanup {} hat={} passengers={} foreign={} step={} result={}",ended.result()==IntentRunner.Result.DONE?"advanced":"interrupted",
                hat.getUUID(),hat.getPassengers().size(),!own,ended.intent().id(),ended.result());
        if(ended.result()!=IntentRunner.Result.DONE){choreFailed=choreWorld(hat);stop();}
    }
    /** The world a hat step is tried in: the young aboard (the nearest one's place), the hat's place and the bodies in the way. */
    private WorldSignature choreWorld(PlacedHatEntity hat){
        var at=hat.youngPassengers().stream().map(Entity::position).min(Comparator.comparingDouble(p->p.distanceToSqr(entity.position()))).orElse(entity.position());
        return WorldSignature.of(at,hat.position(),Encounter.hostBlockers(entity,hat));
    }
    /** The nest bed whose real supported floor carries this body (INSIDE_SUPPORTED), or null on bare ground. */
    private BedContainer carryingBed(){
        if(!entity.onGround()||entity.isInWaterOrBubble())return null;
        var box=entity.getBoundingBox();
        for(var pos:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY-.01,box.minZ),BlockPos.containing(box.maxX,box.maxY,box.maxZ))){
            var bed=BedContainer.of(entity,pos);
            if(bed!=null&&Occupancy.of(entity,bed)==Occupancy.INSIDE_SUPPORTED)return bed;
        }
        return null;
    }
    /** Called once when a real sleep completes. Neither observation nor time-of-day commands grow the entity. */
    public boolean woke() {
        if(entity.level().isClientSide||entity.life().nutrition()<35||Custody.view(entity).role()==Custody.Role.STOCK)return false;
        return grow(true);
    }
    /** Stage changes only follow the fixed loaded-time clock. Nourishment only controls how far that stage can grow. */
    private boolean grow(boolean slept) {
        // The size standard (GrowthSize): one curve over nourishment, capped by the time stage reached, never shrinking.
        float desired=Math.max(scale,GrowthSize.scale(stage,nourishment,maturity,adultScale,entity.profile().houseBody(),birthScale));
        if(Math.abs(desired-scale)<=.001f)return false;
        var size=LiveBirthGeometry.bodyDimensions(entity,desired*entity.subspecies().formScale(),liveBelly()).scale(entity.getScale());
        if(!level().noCollision(entity,size.makeBoundingBox(entity.position()))||!entity.subspecies().leavesWayOut(size,entity.position()))return false;
        scale=desired;
        entity.syncFamily();
        if(entity.getRootVehicle() instanceof SurfaceHost host)host.loadChanged(entity,"growth");
        // Only a real waking shows a growth the body notices; the passive increments of a loaded tick are silent (stage changes under
        // advanceStage have their own line). A child cheering every few minutes read as a repeated gag, not as growing (PD-08).
        if(slept&&entity.drivenOut().phase()!=DrivenOut.Phase.GOING&&!entity.moldExile().active()&&!entity.mind().feeling().mourning())
            Performances.play(entity, "joy.child_grown", Facts.of("grown"),
                    ()->entity.drivenOut().phase()!=DrivenOut.Phase.GOING&&!entity.moldExile().active()&&!entity.mind().feeling().mourning());
        return true;
    }
    /** Scenario hook: the loaded time this body needs to reach {@code reached} nourishment has passed, and the ordinary growth step
     *  (the same {@link #grow}, with its own size curve and collision refusal) runs now instead of at the next interval. */
    public boolean growNow(long reached){
        nourishment=Math.max(nourishment,reached);
        return grow(false);
    }
    private static Stage stageForAge(long value) {
        return value<GrowthTiming.BABY_END?Stage.BABY:value<GrowthTiming.ADULT_START?Stage.JUVENILE:Stage.ADULT;
    }
    /** Advance age qualification even when hunger or collision prevents a visible size increase. */
    private boolean advanceStage() {
        Stage next=stageForAge(age);if(next==stage)return false;
        Stage previous = stage;
        stage=next;entity.syncFamily();
        GameplayLog.event(entity, "growth", "stage={} -> {} age={} nourishment={} scale={}", previous, stage, age, nourishment, scale);
        if(next!=Stage.BABY&&entity.drivenOut().phase()!=DrivenOut.Phase.GOING&&!entity.moldExile().active()&&!entity.mind().feeling().mourning())
            Performances.play(entity, "joy.child_grown", Facts.of("grown"),
                    ()->entity.drivenOut().phase()!=DrivenOut.Phase.GOING&&!entity.moldExile().active()&&!entity.mind().feeling().mourning());
        return next==Stage.ADULT;
    }
    /** Scenario and natural-population setup use a real age, rather than writing a stage label by itself. */
    public void initializeGrowthAge(long value) {
        initialized=true;maturity=GrowthTiming.ADULT_START;lifespan=GrowthTiming.LIFESPAN;
        age=Math.clamp(value,0,GrowthTiming.LIFESPAN-1);stage=stageForAge(age);
        scale=GrowthSize.scale(stage,nourishment,maturity,adultScale,entity.profile().houseBody(),birthScale);
        entity.syncFamily();
    }
    private static final int GROW_INTERVAL=100;
    private void updateMovement() {
        var speed=entity.getAttribute(Attributes.MOVEMENT_SPEED);if(speed==null)return;
        // Vanilla applies the control value twice. The growth curve describes the stride on the ground.
        double factor=Math.sqrt(BodyAbility.growthPace(entity));
        if(factor>=1)speed.removeModifier(GROWTH_SPEED);
        else speed.addOrUpdateTransientModifier(new AttributeModifier(GROWTH_SPEED,factor-1,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }
    /** Observable growth: 0..1 from birth to a full adult, limited by whichever of age and nourishment is further behind. */
    public float growthProgress() {
        long m=Math.max(1,maturity);
        return Math.clamp(Math.min(age/(float)(m+1),nourishment/(m*.75f)),0f,1f);
    }
    /** Loaded ticks to the next fixed stage; hunger and injury do not delay the age transition. */
    public long stageRemainingTicks() {
        return switch(stage){
            case BABY -> Math.max(0,GrowthTiming.BABY_END-age);
            case JUVENILE -> Math.max(0,GrowthTiming.ADULT_START-age);
            case ADULT -> 0;
        };
    }
    // ==== conception and courtship ====
    public void newborn(FamilyData.Child child,FamilyData.Brood brood) {
        initialized=true;mother=brood.mother;father=brood.father;birthId=brood.id;adultScale=child.adultScale;lifespan=GrowthTiming.LIFESPAN;
        maturity=GrowthTiming.ADULT_START;
        age=0;nourishment=0;stage=GrowthSize.birthStage(brood.kind);
        birthScale=GrowthSize.birth(brood.kind,child);scale=birthScale;
        awaitingLanding=brood.kind!=FamilyData.BirthKind.EGG;
        juvenileVoice=new Random(child.id.getLeastSignificantBits()).nextInt(10)==0;
        entity.childhood().newborn();
        if(awaitingLanding)entity.showNewborn(activity());
        entity.syncFamily();
    }
    public void conceived(UUID brood,UUID other) {
        boolean resolvedHeat=inBreedingPeriod();
        endBreedingPeriod();if(!gestations.contains(brood))gestations.add(brood);conceptions++;recovery=FamilyConfig.RECOVERY.get();
        // A conception inside a still-running period resolves it: the relief beat replaces the plain expecting reaction.
        if(resolvedHeat)entity.agitation().markRelieved(true);
        entity.setPersistenceRequired(); }
    /** Preconditions of a checked aftermath reservation. Existing live/egg pregnancies and partners are never replaced; up to three stalks may stack. */
    public boolean canReceiveAftermath() {
        return !entity.level().isClientSide && canConceive(FamilyData.BirthKind.STEM) && entity.isAlive() && !entity.inert() && adult() && !elder()
                && !entity.body().dying() && entity.body().coreIntact()
                && !entity.profile().houseBody() && !entity.profile().dangerToYukkuri()
                && FamilyData.mateWearRefusal(entity, null) == null
                && (gestations.isEmpty() ? recovery==0 : canAddStalkWhileCarrying()) && !awaitingLanding && !birthDuty();
    }
    /** The victim's own side of an aftermath (its deciding pass): it carries the recorded STEM brood(s), and is hurt and frightened by each. The source gains no partner or care role. */
    public void noticeAftermath() {
        if(entity.tickCount%20!=0||!adult())return;
        var incoming=FamilyData.get(level()).unreceivedAftermaths(entity.getUUID(),Set.copyOf(gestations));
        if(incoming.isEmpty())return;
        for(var brood:incoming){
            if(gestations.size()>=StalkRules.MAX_STALKS)break;
            endBreedingPeriod();gestations.add(brood.id);conceptions++;recovery=FamilyConfig.RECOVERY.get();
            spentStemCount=0;
            entity.conditions().spike(MalnutritionRule.ID,MalnutritionRule.AFTERMATH_SPIKE,"aftermath");
        }
        stop();entity.setPersistenceRequired();
        entity.life().applyEnvironment(0,0,8);entity.pet().addStress(25);
        entity.mind().felt(EmotionEvent.FRIGHTENED);Performances.play(entity,"fear.aftermath",Facts.of("aftermath_shock"));
        entity.syncFamily();
    }
    public boolean growingStem(){
        for(var b:broods())if(attachedStem(b)&&b.elapsed<b.duration)return true;
        return false;
    }
    private boolean wouldDeplete() {
        float total=0;
        for(var b:broods())if(attachedStem(b)&&b.elapsed<b.duration)total+=b.draw(b.unpaidTicks());
        if(total<=0)return false;
        float budget=entity.life().nutrition()+entity.getHealth()*StemDrain.NUTRITION_PER_HEALTH;
        return total>budget;
    }
    public boolean stemFoodUrgent() {
        return growingStem()&&(entity.life().nutrition()<StemDrain.WEAK_NUTRITION||wouldDeplete());
    }
    public boolean stemDepletionWarning() {
        // From the first visible shoot: the stem now grows for seconds before any fruit, and the drain already runs.
        for(var b:broods())if(attachedStem(b)&&b.fastStem&&b.elapsed>0&&b.elapsed<b.duration)return wouldDeplete();
        return false;
    }
    private static boolean attachedStem(FamilyData.Brood b){
        return b!=null&&b.kind==FamilyData.BirthKind.STEM&&!b.cancelled&&!b.complete();
    }
    /** Active aftermath stem carrying: 0 none, 1 carrying. Chronic depletion lives in {@code Conditions}. */
    public int drainStage() {
        return StemDrain.stage(broods().stream().anyMatch(b->attachedStem(b)&&b.incidentSource!=null));
    }
    /** Manufactured filling has no identified father and does not create or replace a partner. */
    public void assisted(UUID brood) {
        if(!gestations.isEmpty())return;
        endBreedingPeriod();gestations.add(brood);conceptions++;recovery=FamilyConfig.RECOVERY.get();spentStemCount=0;
        stop();entity.setPersistenceRequired();entity.syncFamily();
    }
    public boolean readyForAssistance() {
        return !entity.level().isClientSide&&canConceive(FamilyData.BirthKind.LIVE)&&!entity.profile().houseBody()&&!entity.profile().dangerToYukkuri()
                &&!entity.inert()&&gestations.isEmpty()&&adult()&&!elder()&&recovery==0
                &&entity.isAlive()&&!entity.isPanicking()&&!entity.isCommandPlaying()&&!entity.predator().active()
                &&(!entity.operations().active()||entity.operations().pose()==OperationLife.Pose.ASSIST)
                &&!entity.dailyLife().active()
                &&!entity.isInWaterOrBubble()&&!entity.isOnFire()&&supported()
                &&!entity.life().hasUrgentNeed()&&!entity.life().isSleeping()&&entity.life().mealTicks()==0
                &&entity.life().nutrition()>=65&&entity.life().energy()>=50&&entity.life().hygiene()>=40
                &&entity.getHealth()>=entity.getMaxHealth()*.8&&entity.body().condition().readyForReproduction()
                &&!entity.conditions().blocksConception()
                &&FamilyData.mateWearRefusal(entity,null)==null
                &&nestStand()!=null;
    }
    public void partnerConceived(UUID other) {
        boolean resolvedHeat=inBreedingPeriod();
        endBreedingPeriod();recovery=FamilyConfig.RECOVERY.get();
        if(resolvedHeat)entity.agitation().markRelieved(false);
        entity.setPersistenceRequired(); }
    /** An already-born juvenile in a naturally discovered household, not a simulated conception. */
    public void generatedChild(YukkuriEntity first, YukkuriEntity second) {
        maturity = GrowthTiming.ADULT_START; lifespan = GrowthTiming.LIFESPAN;
        age = GrowthTiming.BABY_END+(GrowthTiming.SUBADULT_START-GrowthTiming.BABY_END)/2; nourishment = age;
        stage = Stage.JUVENILE; adultScale = 1; scale = GrowthSize.scale(stage, nourishment, maturity, adultScale, entity.profile().houseBody());
        entity.subspecies().initializeBirth(SubspeciesLife.birthFlags(entity.getUUID(),entity.getVariant(),first.subspecies().kind(),second==null?null:second.subspecies().kind()));
        entity.life().personality().applyBirthProfile(YukkuriPersonality.inheritBirth(entity.getUUID(),entity.getVariant(),first.life().personality(),
                second==null?null:second.life().personality(),entity.subspecies().congenital()!=SubspeciesLife.Congenital.NORMAL,entity.subspecies().kind()));
        linkParents(first, second);
    }
    /** The breeder's parents are known only by identity. Affinity is with the actual littermates. */
    public void wholesaleLitter(UUID mother, UUID father) {
        this.mother = mother;
        this.father = father;
        var family = FamilyData.get(level());
        family.register(entity);
        var relations = YukkuriWorldData.get(level());
        for (var sibling : family.children(mother)) {
            if (sibling.equals(entity.getUUID())) continue;
            relations.relate(entity.getUUID(), sibling, 30);
            relations.relate(sibling, entity.getUUID(), 30);
        }
        entity.syncFamily();
        GameplayLog.event(entity, "family", "wholesale litter mother={} father={} siblings={}", mother, father, family.children(mother));
    }

    /** Records parentage and initial mutual affinity for an existing child. */
    public void linkParents(YukkuriEntity first, YukkuriEntity second) {
        initialized = true; mother = first.getUUID(); father = second == null ? null : second.getUUID();
        entity.syncFamily();
        var relations = YukkuriWorldData.get(level());
        for (YukkuriEntity parent : second == null ? List.of(first) : List.of(first, second)) {
            relations.relate(entity.getUUID(), parent.getUUID(), 30);
            relations.relate(parent.getUUID(), entity.getUUID(), 30);
        }
    }
    public boolean introduce(YukkuriEntity other) { return courtship.introduce(other); }
    public boolean ready() { return courtship.ready(); }
    public boolean ready(boolean needHome) { return courtship.ready(needHome); }
    boolean ready(boolean needHome, boolean allowStalkRecovery) { return courtship.ready(needHome, allowStalkRecovery); }
    boolean ready(boolean needHome, boolean allowStalkRecovery, YukkuriEntity peer) { return courtship.ready(needHome, allowStalkRecovery, peer); }
    boolean carrierAffordedWith(YukkuriEntity peer) { return courtship.affordedWith(peer); }
    boolean ready(boolean needHome, boolean allowStalkRecovery, YukkuriEntity peer, boolean allowBellyCutHouseFather) {
        return courtship.ready(needHome, allowStalkRecovery, peer, allowBellyCutHouseFather);
    }
    public void arrange(UUID other){ courtship.arrange(other); }
    /** Shop service check: can the two mate if brought together, ignoring distance, homes, recognition and affinity. */
    public static boolean arrangedMatch(YukkuriEntity a,YukkuriEntity b) { return Courtship.arrangedMatch(a,b); }
    /** Long-lived compatibility for breeding permits: species rules and fertility, not momentary condition. */
    public boolean compatibleWith(YukkuriEntity other) { return courtship.compatibleWith(other); }
    public boolean singleAdult() { return courtship.singleAdult(); }
    public double singleGreetBonus(YukkuriEntity other) { return courtship.singleGreetBonus(other); }
    public double singleStayScore(YukkuriEntity other) { return courtship.singleStayScore(other); }
    public double singleWishFocus() { return courtship.singleWishFocus(); }
    public double washUrgency(boolean waterNear) { return courtship.washUrgency(waterNear); }
    public boolean recentlyRefusedDirty() { return courtship.recentlyRefusedDirty(); }
    public void heldCourtship(YukkuriEntity other, Choice choice) {
        addPentUp(PentUpMath.HELD, choice.name());
        PetScenes.courtshipHeld(entity, other);
    }
    public boolean courting(YukkuriEntity other) {
        return (task == Task.COURT || task == Task.RECEIVE_COURT) && target == other;
    }
    /** Both are already attending the meeting. The same two tasks own contact, consent and any resulting brood. */
    public boolean beginTrystCourt(YukkuriEntity other) {
        if (!courtship.mayStart(other) || !canReproduceWith(other) || !allowCourt(other)) return false;
        target = other;
        beginCourt(false, null);
        other.family().target = entity;
        other.family().receiveCourt();
        return true;
    }
    private void beginCourt(boolean declined, String releasedGoal) {
        task = Task.COURT; courtship.beginRound(declined, releasedGoal); taskTicks = 0;
        if (!entity.reactingTo("courtship")) Performances.play(entity, "joy.home_match", Facts.of("courtship"), () -> task == Task.COURT);
    }
    private void receiveCourt() {
        task = Task.RECEIVE_COURT; courtship.beginReceiving(); taskTicks = 0;
        if (!entity.reactingTo("courtship")) Performances.play(entity, "joy.home_match", Facts.of("courtship"), () -> task == Task.RECEIVE_COURT);
    }
    private boolean allowCourt(YukkuriEntity other) { return courtship.allowCourt(other); }
    public boolean canReproduceWith(YukkuriEntity other) { return courtship.canReproduceWith(other); }
    private void finishStem(FamilyData.Brood brood) {
        var drops=ShedStemDrops.get(level());drops.queue(entity,brood);
        recovery=Math.max(recovery,FamilyConfig.RECOVERY.get());
        if(brood.elapsed<brood.duration+StemDrop.over(brood.children.size())){brood.elapsed++;FamilyData.get(level()).setDirty();}
        if(!drops.resolve(level(),brood.id))return;
        spentStemCount=0;
        gestations.remove(brood.id);stemWarningBroods.remove(brood.id);
        if(gestations.isEmpty())stop();
        entity.syncFamily();
        GameplayLog.event(entity,"family","stem delivery complete brood={} children={} remainingStalks={} recovery={}",
                brood.id,brood.children.size(),attachedStalks(),recovery);
    }
    public FamilyData.BirthKind naturalBirthKind(YukkuriEntity other){
        long seed=entity.getUUID().getMostSignificantBits()^other.getUUID().getLeastSignificantBits()^conceptions^0x4c495645L;
        var way=FertilityRules.pickNatural(SterilizationTarget.wayOf(entity.profile().birth()),attachedStalks()>0,
                stalkCut,bellyCut,entity.subspecies().deficient(),new Random(seed).nextDouble()<FamilyConfig.LIVE_BIRTH_CHANCE.get());
        return way==null?null:switch(way){
            case STEM -> FamilyData.BirthKind.STEM;
            case LIVE -> FamilyData.BirthKind.LIVE;
            case EGG -> FamilyData.BirthKind.EGG;
        };
    }
    /** Birth duties that come before first-stool licking and mash feeding: a part in a running birth, or a hurt newborn to comfort. */
    public boolean birthDuty(){return inBirthBeat()||comfortTicks>0;}
    /** A host supports pregnancy and greetings, never labour or courtship. */
    private boolean onHost(){return Attach.of(entity) instanceof AttachState.OnHost;}
    boolean supported(){
        // A zero-displacement physics step can clear onGround for one tick while the sole still touches a block.
        return entity.onGround()||Math.abs(entity.getDeltaMovement().y)<.09
                &&entity.level().getBlockCollisions(entity,entity.getBoundingBox().move(0,-.025,0)).iterator().hasNext();
    }
    /** The assigned nest anchor; FamilyNest resolves the actual supported resting position. */
    public BlockPos nestStand(){return entity.life().homeStand();}
    /** Where a new brood is anchored for the population budget: her nest, else where she stands. */
    public BlockPos birthAnchor(){var nest=nestStand();return nest!=null?nest:entity.blockPosition();}
    public boolean attending() { return task==Task.ATTEND; }
    /** This body's own previous-tick lost state, for its own reunion beat (KinAbsence); never another body's evidence. */
    boolean selfLostLastTick() { return separation.selfLostLastTick(); }
    private boolean freeForFamily() {
        return !entity.dailyLife().active()&&!entity.isPanicking()&&!entity.isCommandPlaying()
                &&entity.life().mealTicks()==0&&!awaitingLanding
                &&(!urgentNeed()||offeringPhysicalReady()&&(task==Task.ATTEND&&activeAttendee==offeringAttendance&&offeringAttendance.isRecipient()
                        ||offeringAttendance.hasRecipientCall()));
    }
    private boolean offeringPhysicalReady() {
        return !entity.isInWaterOrBubble()&&!entity.isOnFire()&&!entity.life().isSleeping()
                &&!entity.body().dying()&&!entity.operations().active()&&!entity.isPassenger();
    }
    /** An adult with a dependent young out of reach goes to find it before standing round a labour. */
    private boolean searchDue() { return childSearchCandidate()!=null; }
    /** A young this parent knows where to pick up before the family moves on: taking it along is part of the march, not a rival of it. */
    public boolean youngToTakeAlong() {
        var search = childSearchCandidate();
        return search != null && !search.elsewhere();
    }
    // ==== goal hub ====
    /** Pure: the next family errand this body would take up, highest priority first (at most one, since every branch here is
     *  mutually exclusive); empty while none applies. Mirrors the deleted first-match chain and {@code AttendGoal} exactly,
     *  as read-only peeks over the same finder calls {@link #begin} re-runs to commit. Never writes state. */
    public List<Desire> offers() {
        if(!freeForFamily()||receivingComfortFromSearchTarget())return List.of();
        // A shared ability (ParentCarry.beginCarry) sets task directly rather than through this executor's own begin: offer it
        // as-is so a fresh admission (this body's own task, not yet held by this executor) picks it up at once, exactly as the
        // deleted first-match chain's own "task != NONE" first line did. Once held, wants() re-offers this same key every tick.
        // A passive errand gives way to a call this body itself perceives (its own decision, not a poke from the caller).
        boolean callingErrand=errand()&&!searchDue()&&call.heard()==null&&(offeringAttendance.pick()!=null||birthAttendance.pick()!=null||lateBirthAttendance.pick()!=null);
        if(task!=Task.NONE&&!callingErrand)return List.of(familyOffer("resume",97,"resume_"+task.name().toLowerCase(Locale.ROOT)));
        if(comfortTicks>0&&adult())return List.of(familyOffer("comfort",97,"comfort"));
        if(offeringAttendance.hasRecipientCall())return List.of(familyOffer("attend_offering",95,"attend"));
        var motherPrep=motherPrepOffer();
        if(motherPrep!=null)return List.of(motherPrep);
        var catchOffer=catchBirthOffer();
        if(catchOffer!=null)return List.of(catchOffer);
        if(!searchDue()&&call.heard()==null){
            var centre=offeringAttendance.pick();
            String kind="offering";
            if(centre==null){centre=birthAttendance.pick();kind="birth";}
            if(centre==null){centre=lateBirthAttendance.pick();kind="late_birth";}
            if(centre==null){centre=welcomeAttendance.pick();kind="welcome";}
            if(centre!=null)return List.of(familyOffer("attend_"+kind,95,"attend"));
        }
        // Its mother just denied it to a person: strong enough to turn it away from its own talk with that person (YukkuriSocial.humanWant, up to 84).
        if(denialResponse()!=null)return List.of(familyOffer("answer_denial",97,"denial_call"));
        var heard = adult() ? null : call.heard();
        var pregnancy=brood();
        // Early pregnancy: home to tend the brood; a mother carrying 1–2 stalks who wishes to mate again weighs courtship against brooding.
        if(pregnant(pregnancy)&&!entity.getVariant().isPredator()&&!birth.active()&&!nearTermPrep(pregnancy)
                &&!entity.pet().busy()&&!entity.pet().discovery().leavesNest(entity,pregnancy)){
            var offers=new ArrayList<Desire>(2);
            if(broodPlace())offers.add(familyOffer("brood",75,"brood"));
            if(adult()&&canAddStalkWhileCarrying()&&maxStemTicks()<=StemDrop.HEAVY&&courtshipCandidateDesire()>0)
                offers.add(familyOffer("courtship",80,"courtship").aside(0.25));
            if(!offers.isEmpty())return offers;
        }
        return !adult() ? childOffers(heard) : adultOffers();
    }
    private double callWant(boolean shaking) { return shaking ? 74 + 14 * (1 - maturity()) : 74; }
    private double followWant(boolean shaking) { return shaking ? 58 + 22 * (1 - maturity()) : 58; }
    /** Called, a newborn that already hops comes the last few blocks by itself; one that crawls, or is farther off, answers and waits to be fetched. */
    private boolean comesWhenCalled(YukkuriEntity parent) {
        return FamilyDutyMath.followsCall(Fetch.prefersLift(entity),
                tether.holdsBackFromFollow(parent) && (entity.crawler() || entity.distanceToSqr(parent) > 16));
    }
    private boolean heldBackFromFollow(YukkuriEntity parent) {
        return tether.holdsBackFromFollow(parent)
                && !(entity.mind().feeling().shaking() && !entity.crawler() && Senses.sees(entity, parent) && entity.distanceToSqr(parent) <= 16);
    }
    private List<Desire> childOffers(YukkuriEntity heard) {
        var foster = fosterParent();
        if (foster != null && !ParentCarry.awaitsCarrier(entity)) {
            var caregiver = closestParent();
            if (caregiver != null && !withinFollowDistance(caregiver) && !tether.holdsBackFromFollow(caregiver) && followAdmits(caregiver)
                    && (Bonds.parentOf(caregiver, entity)
                    || caregiver.life().nutrition() >= 35 && !ParentCarry.needsCarry(entity)))
                return List.of(followOffer("foster_follow",62,caregiver,"foster_follow"));
        }
        if(emergencyForaging())return List.of();
        boolean shaking = entity.mind().feeling().shaking();
        if((heard!=null&&heardBeckon(heard))
                ||(followingCall&&task==Task.FOLLOW&&target!=null&&target.isAlive()
                        &&target.level()==entity.level()&&entity.distanceToSqr(target)<256&&comesWhenCalled(target)))
            return List.of(familyOffer("answer_call",callWant(shaking),heard!=null&&heardBeckon(heard)?"beckon":"beckon_follow"));
        if(subadult() && feeding.canCare())return List.of(mealOffer("child_feed",70,Tier.ORDINARY,"sibling_feed"));
        var helpOffer=helpCallOffer();
        if(helpOffer!=null)return List.of(helpOffer);
        if(absence().canStart())return List.of(familyOffer("absence",78,"kin_overdue"));
        if(ordinaryLandFree(entity) && watch.canStart())return List.of(familyOffer("watch_home",72,"watch_home"));
        if(seekingFamilyHelp() && !familyTravelling() && closestParent()==null) {
            var helper=closestFamilyHelp();
            if(helper!=null&&!withinFollowDistance(helper)&&followAdmits(helper))
                return List.of(followOffer("seek_help",48,helper,"seek_help"));
        }
        if(exploring()&&!familyTravelling()&&!entity.life().hasUrgentNeed())return List.of();
        if(!entity.childhood().shouldStayWithParents())return List.of();
        if(entity.getVehicle() instanceof YukkuriEntity || onHost())return List.of();
        // A baby a parent is coming to carry waits for the pickup, also on its way home: a walking baby slips the parent's mouth.
        if(ParentCarry.awaitsCarrier(entity)) {
            GameplayLog.limited(entity,"family","wait.carrier",1200,"baby waits for parent carry");
            return List.of();
        }
        var home=earlyHomeStand();
        if(home!=null) {
            if(tether.leavingParent()!=null)return List.of(familyOffer("watch_leave",45,"watch_leave"));
            // Eating from the home store is staying home too: the bed waits until the meal is taken.
            if(needsBedReturn(home)&&!entity.habitat().meal()&&stayHomeAdmits(home))return List.of(familyOffer("stay_home",42,"stay_home"));
            return List.of();
        }
        // A travelling child that can locate its escort follows the live body before answering an old call.
        if(familyTravelling()){
            var escort=migrationEscort();
            if(escort!=null&&!withinFollowDistance(escort)&&!tether.holdsBackFromFollow(escort)&&followAdmits(escort))return List.of(followOffer("migration_follow",60,escort,"migration_follow"));
        }
        // A child hearing its parent's call answers so she knows where it is; a newborn beyond follow reach still stays put to be fetched.
        if(heard!=null)return List.of(familyOffer("answer_call",callWant(shaking),"parent_call"));
        var parent=closestParent();
        // a young that watched her sail off (or was told to wait) keeps to its spot instead of walking after her along the bank
        if(tether.staying())
            return tether.leavingParent()!=null?List.of(familyOffer("watch_leave",45,"watch_leave")):List.of();
        if(parent!=null&&!withinFollowDistance(parent)&&!heldBackFromFollow(parent)&&followAdmits(parent))return List.of(followOffer("follow_parent",followWant(shaking),parent,"follow_parent"));
        return tether.leavingParent()!=null?List.of(familyOffer("watch_leave",45,"watch_leave")):List.of();
    }
    /** An adult's errands compete by strength: every one that applies is offered, and the chooser takes the strongest
     *  (a missing kin or a lost child outbids routine feeding; watching home outbids a meal that can wait). */
    private List<Desire> adultOffers() {
        if(hatChore()!=null)return List.of(familyOffer("fetch_hat",58,"hat_chore"));
        // Finish collecting and depositing the real load before routine care can send the parent home again.
        if(entity.forageTrip()!=null&&entity.forageTrip().outing())return List.of();
        var offers=new ArrayList<Desire>();
        boolean firstMeal=feeding.canFirstMealCare();
        // With food at hand it is urgent: ahead of every ordinary errand, her own way to food included, and behind any danger.
        if(feeding.firstMealAtHand())offers.add(mealOffer("first_meal",FIRST_MEAL_URGENT,Tier.URGENT,"first_meal_at_hand"));
        else if(firstMeal)offers.add(mealOffer("first_meal",88,Tier.ORDINARY,"first_meal"));
        boolean land=ordinaryLandFree(entity);
        // Under way with the group, the march's carry owns only a dependent she knows needs carrying (not an unrelated lost-child search).
        var search = land ? childSearchCandidate() : null;
        if (search != null) {
            var pull = searchPull(search.child(), visibleChild(search.child()), headcount().assess(search.child()), entity.settlement().underway());
            offers.add(familyOffer("land_search", pull.desire(),
                    entity.settlement().underway() ? "migration_carry" : pull.why()).on(search.child()).as(pull.tier()));
        }
        // A merely hungry young waits for the parent's next pause; a starving one she can feed takes her from her errand, the march included.
        if(feeding.canCare())offers.add(mealOffer("feed_child",68,!firstMeal&&feeding.canFeedStarving()?Tier.URGENT:Tier.ORDINARY,"feed_child"));
        var helpOffer=helpCallOffer();
        if(helpOffer!=null)offers.add(helpOffer);
        if(land) {
            // A caring parent glances at its young: one that drifts to the band edge is called back before it is lost.
            if(tether.canWatch())offers.add(familyOffer("watch_child",50,"watch_child"));
            if(absence().canStart())offers.add(familyOffer("absence",78,"kin_overdue"));
            if(watch.canStart())offers.add(familyOffer("watch_home",72,"watch_home"));
        } else if(childToWaitFor()!=null) offers.add(familyOffer("wait_child",40,"wait_child"));
        double courtScore = courtshipCandidateDesire();
        if (courtScore > 0) offers.add(familyOffer("courtship", courtScore, "courtship").aside(0.25));
        return offers;
    }
    /** Whether a live brood is in the stretch before term (twice {@link LiveBirth#APPROACH_LEAD}, covering pre-lead water life). */
    public boolean nearTerm(){
        var b=brood();
        return b!=null&&!b.cancelled&&!b.complete()&&b.kind==FamilyData.BirthKind.LIVE
                &&b.elapsed>=b.duration-2*LiveBirth.APPROACH_LEAD;
    }
    private boolean nearTermPrep(FamilyData.Brood b){
        return b!=null&&b.kind==FamilyData.BirthKind.LIVE&&b.elapsed>=b.duration-LiveBirth.APPROACH_LEAD
                &&!cabinBirth()&&!shoreLanding();
    }
    /** The last ticks before a live labour are spent at the birth site: an errand now would stop the pregnancy clock and lead her catcher away.
     *  Where her belly has no room the clock stands still, so she is not held there. */
    private boolean awaitsTerm(FamilyData.Brood b){
        return b.kind==FamilyData.BirthKind.LIVE&&b.elapsed>=b.duration-LiveBirth.NEST_GRACE&&deliveryGrounded()&&bellyRoom(b);
    }
    /** Pre-labour offer for an expectant mother to choose, walk to and wait at her birth site (pure read). */
    private Desire motherPrepOffer(){
        var b=brood();
        if(!pregnant(b)||birth.active()||cabinBirth()||shoreLanding()||entity.isPassenger())return null;
        boolean live=b.kind==FamilyData.BirthKind.LIVE;
        if(live&&b.elapsed<b.duration-LiveBirth.APPROACH_LEAD)return null;
        if(entity.getVariant().isPredator()&&entity.predator().needsBroodFlight())return null;
        var site=LiveBirth.motherSite(this,b,live,LiveBirth.catcher(entity,b),false);
        if(site==null)return awaitsTerm(b)?familyOffer("birth_site",96,"await_term"):null;
        var sig=WorldSignature.of(entity.position(),site.at(),Set.of());
        if(birthSiteFailed!=null&&birthSiteFailed.equals(sig))return null;
        return familyOffer("birth_site",96,"birth_site");
    }
    /** Pre-labour offer for a hatted Marisa father to come and wait beside an expectant mother (pure read). */
    private Desire catchBirthOffer(){
        if(entity.getVariant()!=YukkuriVariant.MARISA||!adult()||laboring()||pregnant(brood())
                ||Conductor.roleOf(entity)!=null||entity.life().isSleeping()||!ordinaryLandFree(entity)
                ||carry.carrying()||!HatProp.usable(entity)||PlacedHatEntity.find(entity)!=null)return null;
        var mom=findCatchMother();
        if(mom==null)return null;
        var sig=WorldSignature.of(entity.position(),mom.position(),Set.of());
        if(catchBirthFailed!=null&&catchBirthFailed.equals(sig))return null;
        return familyOffer("catch_birth",96,"catch_birth");
    }
    private YukkuriEntity findCatchMother(){
        return level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(Choreography.ROLE_RADIUS),
                m->m!=entity&&m.isAlive()&&m.family().preLabour()&&Bonds.eitherMate(m,entity)&&entity.life().canRecognize(m)
                        &&Senses.perceives(entity,m.getEyePosition(),null,Cue.LABOUR)!=null)
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }
    private Desire helpCallOffer() {
        double[] score = {0};
        var h = call.bestHelp(score);
        if (h == null || score[0] <= 0) return null;
        return familyOffer("answer_help", score[0], "help_call").on(h.caller());
    }

    private Desire familyOffer(String intentId,double desire,String why) {
        return Desire.offer("family",intentId,null,desire,0,Tier.ORDINARY,()->entity.blockPosition(),()->why);
    }
    /** A follow keyed on the target body so a failed walk refuses that target until either body moves or the refusal lapses. */
    private Desire followOffer(String intentId, double desire, YukkuriEntity other, String why) {
        UUID otherId = other.getUUID();
        return Desire.offer("family", intentId, otherId, desire, 0, Tier.ORDINARY, () -> {
            var live = level().getEntity(otherId);
            return live == null ? List.of(entity.blockPosition()) : List.of(entity.blockPosition(), live.blockPosition());
        }, () -> why);
    }
    /** A young's meal: one that found no food in reach is not looked for again on the same facts. */
    private Desire mealOffer(String intentId,double desire,Tier tier,String why) {
        return Desire.offer("family",intentId,null,desire,0,tier,()->feeding.facts("first_meal".equals(intentId)),()->why);
    }
    /** Whether the family act of this tick failed on the facts its offer carried; asked once. */
    public boolean takeFailed() {
        boolean failed = followFailed;
        followFailed = false;
        return failed || feeding.takeFailed();
    }
    /** Commits the one offer {@link #offers} chose: re-derives its target through the same pure finders used to peek
     *  it (same tick, so no staleness) and performs the exact mutation the deleted first-match chain used to. */
    public boolean begin(Desire offer) {
        followFailed = false;
        return switch(offer.intentId()) {
            case "resume" -> task!=Task.NONE;
            case "comfort" -> { if(!(comfortTicks>0&&adult()))yield false; task=Task.COMFORT;taskTicks=0;yield true; }
            case "birth_site" -> beginBirthSite();
            case "catch_birth" -> beginCatchBirth();
            case "attend_offering" -> beginAttend(offeringAttendance);
            case "attend_birth" -> beginAttend(birthAttendance);
            case "attend_late_birth" -> beginAttend(lateBirthAttendance);
            case "attend_welcome" -> beginAttend(welcomeAttendance);
            case "answer_denial" -> { var caller=denialResponse(); if(caller==null)yield false;
                target=caller;task=Task.FOLLOW;taskTicks=0;yield true; }
            case "brood" -> { task=Task.BROOD;taskTicks=0;yield true; }
            case "foster_follow" -> { var caregiver=closestParent(); if(caregiver==null)yield false;
                target=caregiver;task=Task.FOLLOW;taskTicks=0;yield true; }
            case "answer_call" -> { var heard=adult()?null:call.heard(); if(heard==null)yield false;
                answerParentCall(heard);yield true; }
            case "child_feed","feed_child" -> feeding.startCare();
            case "answer_help" -> {
                var h = call.bestHelp(null);
                if (h == null) yield false;
                helpCaller = h.caller();
                helpAt = h.heardAt();
                task = Task.HELP_CALL;
                taskTicks = 0;
                yield true;
            }
            case "absence" -> startAbsence();
            case "watch_home" -> startHomeWatch();
            case "seek_help" -> seekingFamilyHelp() && !familyTravelling() && closestParent()==null && startFamilyHelp();
            case "watch_leave" -> startWatchLeave();
            case "stay_home" -> { task=Task.STAY_HOME;target=null;taskTicks=0;yield true; }
            case "migration_follow" -> { var escort=migrationEscort(); if(escort==null||withinFollowDistance(escort)||!followAdmits(escort))yield false;
                target=escort;task=Task.FOLLOW;taskTicks=0;yield true; }
            case "follow_parent" -> { var parent=closestParent(); if(parent==null||onHost()||ParentCarry.awaitsCarrier(entity)||earlyHomeStand()!=null||entity.distanceToSqr(parent)>=256||withinFollowDistance(parent)||heldBackFromFollow(parent)||!followAdmits(parent))yield false;
                tether.edgeCue(tether.leash(),false);target=parent;task=Task.FOLLOW;taskTicks=0;yield true; }
            case "fetch_hat" -> { choreHat=hatChore(); if(choreHat==null)yield false;task=Task.FETCH_HAT;taskTicks=0;yield true; }
            case "first_meal" -> feeding.startFirstMealCare();
            case "land_search" -> {
                if(!ordinaryLandFree(entity))yield false;
                var candidate=childSearchCandidate();
                yield candidate!=null&&startLandChildSearch(candidate.child(),candidate.elsewhere());
            }
            case "watch_child" -> startWatchChild();
            case "wait_child" -> {
                var child=childToWaitFor();
                if(child==null)yield false;
                task=Task.WAIT_CHILD;target=child;taskTicks=0;
                var matter="wait_child:"+child.getUUID();
                if(!entity.speechMatterOpened(matter,1) && Performances.play(entity, "sad.wait_child", Facts.of("wait_family_wait_child").to(child)))
                    entity.openSpeechMatter(matter,1);
                yield true;
            }
            case "courtship" -> commitCourtship();
            default -> false;
        };
    }
    private boolean beginBirthSite(){
        var b=brood();
        if(!pregnant(b)||birth.active()||cabinBirth()||shoreLanding()||entity.isPassenger())return false;
        boolean live=b.kind==FamilyData.BirthKind.LIVE;
        var site=LiveBirth.motherSite(this,b,live,LiveBirth.catcher(entity,b),true);
        if(site==null&&!awaitsTerm(b))return false;
        birthSiteTarget=site;task=Task.BIRTH_SITE;taskTicks=0;return true;
    }
    private boolean beginCatchBirth(){
        var mom=findCatchMother();
        if(mom==null)return false;
        target=mom;catchStand=null;catchAnchor=null;catchSite=null;catchWaiting=false;
        task=Task.CATCH_BIRTH;taskTicks=0;
        Performances.play(entity,"fear.labour_noticed",Facts.of(""));
        BirthStaging.caption(entity,"父油察觉母油临产，走向她面前的出口");
        return true;
    }
    private boolean beginAttend(TableauAttendee chosen) {
        var centre=chosen.pick();
        if(centre==null)return false;
        leaveErrand();
        activeAttendee=chosen;
        activeAttendee.begin(centre);target=centre;task=Task.ATTEND;taskTicks=0;return true;
    }
    private boolean canCourtNow() {
        if(entity.profile().houseBody()||!(FamilyConfig.NATURAL_PAIRING.get()||partner()!=null||sexDrive>0))return false;
        boolean needHome=!courtship.singleAdult();
        var data=FamilyData.get(level());
        if(canAddStalkWhileCarrying())return wishfulForAnotherStalk()&&ready(needHome,true);
        UUID mate=partner();
        if(mate!=null&&level().getEntity(mate) instanceof YukkuriEntity mateBody&&mateBody.family().canAddStalkWhileCarrying()
                &&(mateBody.family().wishfulForAnotherStalk()||mateBody.family().target()==entity))
            return !data.fatherHasExclusiveBrood(entity.getUUID(),mate)&&ready(needHome,true);
        return !data.busyParent(entity.getUUID())&&ready(needHome);
    }
    private boolean mayInitiateCourt(YukkuriEntity other) {
        return StalkRules.mayInitiate(canAddStalkWhileCarrying(),other.family().canAddStalkWhileCarrying(),
                entity.getUUID().compareTo(other.getUUID())<0);
    }
    private boolean canCourtPeer(FamilyData data, YukkuriEntity other) {
        if(other.family().task()!=Task.NONE||other.holdsExclusiveMove())return false;
        if(canAddStalkWhileCarrying())return !data.fatherHasExclusiveBrood(other.getUUID(),entity.getUUID());
        if(other.family().canAddStalkWhileCarrying())return other.family().wishfulForAnotherStalk()&&other.getUUID().equals(partner());
        return !data.busyParent(other.getUUID());
    }
    /** Read-only mirror of {@link #commitCourtship}'s guard and candidate search; returns the best desire score (0 when none). */
    private double courtshipCandidateDesire() {
        if(!canCourtNow())return 0;
        var data=FamilyData.get(level());
        var incoming = level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(3),other->
                other.family().task()==Task.COURT&&other.family().target()==entity&&canReproduceWith(other))
                .stream().mapToDouble(courtship::suitScore).max().orElse(0);
        if(incoming>0)return incoming;
        if(level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(3),
                other->other.family().target()==entity&&Courtship.askingForRefusal(other)).stream().findAny().isPresent())
            return PairingWish.BASE_COURT_DESIRE;
        var back=courtship.comeback();
        if(back!=null)return courtship.suitScore(back);
        if(SettlementSeasons.mayCourtQuietly(entity)) {
            double scan = courtship.singleAdult() ? PairingWish.COURT_SIGHT : 3;
            double best = level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(scan),other->
                    mayInitiateCourt(other)
                            &&canCourtPeer(data,other)
                            &&courtship.mayStart(other)
                            &&courtship.pairingAllowed(other)
                            &&(courtship.withinCourtReach(other)||courtship.singleApproachable(other)))
                    .stream().mapToDouble(courtship::suitScore).max().orElse(0);
            if(best>0)return best;
        }
        return level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(3),other->
                canCourtPeer(data,other)&&courtship.refusedPairing(other))
                .stream().findAny().isPresent()?PairingWish.BASE_COURT_DESIRE:0;
    }
    /** Verbatim commit of the deleted courtship tail: self-contained (re-finds its own target), guarded again on entry. */
    private boolean commitCourtship() {
        if(!canCourtNow())return false;
        var data=FamilyData.get(level());
        target=level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(3),other->
                other.family().task()==Task.COURT&&other.family().target()==entity&&canReproduceWith(other))
                .stream().max(Comparator.comparingDouble(courtship::suitScore)).orElse(null);
        if(target!=null) { receiveCourt();return true; }
        // A candidate she cannot pair with while her partner stands still gets a real answer: she turns her back on him.
        target=level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(3),
                other->other.family().target()==entity&&Courtship.askingForRefusal(other)).stream().findFirst().orElse(null);
        if(target!=null) { task=Task.RECEIVE_COURT;courtship.resetAttempt();taskTicks=0;return true; }
        target=courtship.comeback();
        boolean comeback=target!=null,declined=false;
        if(target==null&&SettlementSeasons.mayCourt(entity)) {
            double scan = courtship.singleAdult() ? PairingWish.COURT_SIGHT : 3;
            target=level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(scan),other->
                    mayInitiateCourt(other)
                            &&canCourtPeer(data,other)
                            &&courtship.mayStart(other)
                            &&courtship.pairingAllowed(other)
                            &&(courtship.withinCourtReach(other)||courtship.singleApproachable(other)))
                    .stream().max(Comparator.comparingDouble(courtship::suitScore)
                            .thenComparingDouble(o -> -entity.distanceToSqr(o))).orElse(null);
        }
        // Nobody free will have him: an adult whose partner still stands is courted anyway, and answers with her back.
        if(target==null) {
            target=level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(3),other->
                canCourtPeer(data,other)&&courtship.refusedPairing(other))
                .stream().findFirst().orElse(null);
            declined=target!=null;
        }
        var releasedGoal=comeback?courtship.consumeComeback():null;
        if(target!=null&&!declined&&!allowCourt(target)){target=null;return false;}
        if(target!=null) { beginCourt(declined,releasedGoal);return true; }
        return false;
    }
    /** An urgent need puts family aside, except a dependent young's hunger: that keeps it with its parents, who feed it or find food with it. */
    private boolean urgentNeed(){
        var life=entity.life();
        // A tired marcher still lifts and feeds its young (the same rule ParentCarry keeps); only rest ends the march.
        if(!life.hasUrgentNeed()||entity.settlement().marchTiredOnly())return false;
        boolean hungerOnly=life.nutrition()<30&&life.energy()>=25&&life.toiletPressure() < 90&&life.wetness()<=40
                &&!entity.isInWaterOrBubble()&&!entity.isOnFire();
        return adult()||!hungerOnly||!entity.childhood().shouldStayWithParents();
    }
    private boolean startWatchChild() {
        var child=tether.watchTarget();
        if(child==null)return false;
        call.beginBeckon(child.getUUID());
        task=Task.WATCH_CHILD;target=child;taskTicks=0;
        return true;
    }
    private boolean startWatchLeave() {
        var parent=tether.leavingParent();
        if(parent==null)return false;
        tether.beginWatchLeave(parent);
        task=Task.WATCH_LEAVE;target=parent;taskTicks=0;
        return true;
    }

    private boolean startLandChildSearch(UUID child, boolean elsewhere) {
        var seen = separation.lastSeen(child);
        if (!canSearchDuty() || !canSearchForChild(child) || seen == null && !elsewhere) return false;
        boolean coldCry = call.hearsColdCry(child);
        if (coldCry) GameplayLog.event(entity, "family", "heard cold cry child={} heardFrom={}", child, GameplayLog.at(seen));
        var prevEp = headcount().existing(child);
        boolean wasApart = prevEp != null && prevEp.apart;
        var evidence = headcount().assess(child);
        if (!evidence.settled() || evidence.sight() == Sight.Line.GLASS || coldCry)
            headcount().episode(child).apart = true;
        entity.duty().replace(Kind.SEARCH,1400,0,coldCry ? "child_cold" : "child_lost",Kind.WATCH,Kind.RULES);
        task=Task.SEARCH;searchChild=child;target=visibleChild(child);taskTicks=0;searchStart=entity.position();
        reunionAt=null;reunionSeenAt=-1;reunionAvoidId=null;
        searchAt=elsewhere?separation.nextPlace(child):seen;passedOver=elsewhere?seen:null;
        resumingSearch=call.missed(child)||wasApart;
        if(elsewhere)GameplayLog.event(entity,"family","child search goes on child={} at={} worry={}",child,GameplayLog.at(searchAt),call.worry());
        // The first look round; a search taken up again goes on where her worry had got to. The words are the call's (ChildCall).
        if (!resumingSearch)
            Performances.play(entity, "sad.search_child", Facts.of(""));
        return true;
    }

    private boolean startAbsence() {
        if(!canSearchDuty()||!absence().start())return false;
        var p=entity.life().personality();
        entity.duty().replace(Kind.SEARCH,600*(FamilyDutyMath.searchWaypoints(p.attachment(),p.selfControl())+3),0,"kin_overdue",Kind.WATCH,Kind.RULES);
        task=Task.ABSENCE;taskTicks=0;return true;
    }

    private boolean startHomeWatch() {
        if(!claimHomeWatch())return false;
        task=Task.WATCH_HOME;taskTicks=0;
        return true;
    }

    private YukkuriEntity denialResponse() {
        if(adult() || entity.isPassenger() || entity.life().isSleeping() || entity.childhood().needsNewbornCare()) return null;
        var mother = call.denyingMother();
        return mother != null && (entity.distanceToSqr(mother)<=4 || !ParentCarry.needsCarry(entity)) ? mother : null;
    }

    public boolean canAnswerDenial() {
        return denialResponse()!=null && !entity.isPanicking() && !entity.isCommandPlaying() && !urgentNeed()
                && entity.life().mealTicks()==0 && !awaitingLanding;
    }

    public boolean claimHomeWatch() { return watch.start(); }


    /** The bold lost child's own walk home; false when it has nowhere to walk or cannot (afloat, carried, busy), and it cries instead. */
    boolean startBraveHome(Vec3 goal) {
        if (goal == null || entity.distanceToSqr(goal) < 2 || task != Task.NONE || !ordinaryLandFree(entity) || !route.admits(entity, goal)) return false;
        task = Task.SEARCH;
        searchChild = null;
        target = null;
        searchAt = goal;
        taskTicks = 0;
        GameplayLog.event(entity, "family", "child brave home started toward={}", GameplayLog.at(goal));
        return true;
    }
    private void answerParentCall(YukkuriEntity parent) {
        var at = call.answer(parent);
        if (!comesWhenCalled(parent)) {
            // Answer in place so the parent hears the reply, then stay put for pickup instead of walking past the newborn limit.
            task = Task.FOLLOW;
            target = parent;
            searchAt = null;
            followingCall = false;
            taskTicks = 0;
            return;
        }
        // One it can see it goes to; a call from out of sight it follows to where it came from.
        boolean direct = call.answeringBeckon() || Senses.sees(entity, parent);
        task = direct ? Task.FOLLOW : Task.SEARCH;
        target = direct ? parent : null;
        searchAt = direct ? null : at;
        followingCall = direct && call.answeringBeckon();
        taskTicks = 0;
    }

    /** An older dependant who has made its search can approach someone familiar before a greeting. */
    public boolean seekingFamilyHelp() {
        return !adult() && canEatIndependently() && absence().movedOn() && entity.life().nutrition()<60;
    }

    private boolean startFamilyHelp() {
        var helper=closestFamilyHelp();
        if(helper==null||withinFollowDistance(helper)||!followAdmits(helper))return false;
        target=helper;task=Task.FOLLOW;taskTicks=0;
        GameplayLog.limited(entity,"family","kin.help",600,"missing kin seeking company adult={} nutrition={}",
                helper.getUUID(),entity.life().nutrition());
        return true;
    }

    private YukkuriEntity closestFamilyHelp() {
        var relations=YukkuriWorldData.get(level());
        return level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(12,4,12),other ->
                other!=entity&&other.isAlive()&&other.family().adult()&&ordinaryLandFree(other)
                &&entity.life().canRecognize(other)&&entity.hasLineOfSight(other)
                &&(Bonds.careKin(entity,other)||relations.affinity(entity.getUUID(),other.getUUID())>=10))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }
    public YukkuriEntity closestParent() {
        if(familyTravelling())return migrationEscort();
        var parent = level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(12),other->other.isAlive()
                &&(other.getUUID().equals(mother)||other.getUUID().equals(father))&&expectsCare(other.getUUID())&&entity.life().canRecognize(other)
                &&!other.moldExile().leavesCareToResident(entity)&&!entity.moldExile().exiledFrom(other))
                .stream().sorted(Comparator.comparingDouble(entity::distanceToSqr))
                .filter(other->ParentCarry.needsCarry(entity)||gatherAt(other)!=null||entity.life().reachable(other.blockPosition(),false)).findFirst().orElse(null);
        if (parent != null) return parent;
        UUID fosterId = fosterParent();
        return fosterId != null && level().getEntity(fosterId) instanceof YukkuriEntity foster && isActiveFoster(foster)
                && foster.life().nutrition() >= 35 && entity.distanceToSqr(foster) < 12 * 12
                && (ParentCarry.needsCarry(entity) || gatherAt(foster) != null || entity.life().reachable(foster.blockPosition(), false))
                ? foster : null;
    }
    /** Use the same real parent for a travelling child's follow and the parents' search decisions. */
    YukkuriEntity migrationEscort() {
        YukkuriEntity first=null,second=null;
        for(var id:new UUID[]{mother(),father()})if(id!=null&&expectsCare(id)&&level().getEntity(id) instanceof YukkuriEntity parent
                &&ordinaryLandFree(parent)&&parent.family().adult()&&ParentCarry.mayEscort(parent,entity)
                &&(parent.settlement().familyMarching()||entity.settlement().returningToSettledParent(parent))
                &&entity.distanceToSqr(parent)<FAMILY_SEARCH_RANGE*FAMILY_SEARCH_RANGE
                &&entity.life().canRecognize(parent)&&parent.life().canRecognize(entity)) {
            if(first==null)first=parent;else second=parent;
        }
        // Retain an actual rendezvous until it finishes; neither parent may pull against the child's running follow.
        if(task==Task.FOLLOW&&(target==first||target==second))return target;
        boolean firstSearching=first!=null&&first.family().searchingFor(entity.getUUID());
        boolean secondSearching=second!=null&&second.family().searchingFor(entity.getUUID());
        if(firstSearching&&secondSearching)return first.getUUID().compareTo(second.getUUID())<0?first:second;
        if(firstSearching)return first;
        if(secondSearching)return second;
        if(first==null)return null;
        // A baby that needs carrying goes to the parent who can take it, a Reimu who can hold several before the rest.
        int firstRank=ParentCarry.carryRank(first,entity),secondRank=second==null?0:ParentCarry.carryRank(second,entity);
        if(second!=null&&(secondRank>firstRank||secondRank==firstRank&&(entity.distanceToSqr(second)<entity.distanceToSqr(first)
                ||entity.distanceToSqr(second)==entity.distanceToSqr(first)&&second.getUUID().compareTo(first.getUUID())<0))) {
            var swap=first;first=second;second=swap;
        }
        // The usual local route probe cannot cover a march gap. FOLLOW tests its actual route.
        return first;
    }
    private boolean escortsMigratingChild(YukkuriEntity child) {
        return !child.family().familyTravelling()||child.family().migrationEscort()==entity;
    }
    /**
     * The existing 1.5-block dependent-child follow baseline is scaled by the shared exploration
     * formula. Attachment only narrows or releases the radius while the child is still dependent;
     * independent subadults never enter this follow/search path.
     */
    boolean exploring() { return entity.expedition().active() && !entity.expedition().separated(); }
    /** The follow radius must leave room to stand beside the child's full square footprint. */
    private double reunionRadius(YukkuriEntity child) {
        double side = (entity.getBbWidth() + child.getBbWidth()) * .5;
        return Math.max(child.family().followRadius(), Math.sqrt(2) * (side + SurfaceApproach.ARRIVAL * 2));
    }
    boolean reached(YukkuriEntity child) {
        double reach = reunionRadius(child);
        return entity.distanceToSqr(child) <= reach * reach && entity.hasLineOfSight(child);
    }
    private boolean reunionStandFree(YukkuriEntity child, Vec3 at) {
        var body = entity.getBoundingBox().move(at.subtract(entity.position())).deflate(.005);
        return !body.intersects(child.getBoundingBox())
                && level().getEntitiesOfClass(YukkuriEntity.class, body,
                        other -> other != entity && other != child && other.isAlive() && other.isPushable() && !other.isPassenger()).isEmpty();
    }
    private Vec3 reunionStand(YukkuriEntity child) {
        double reach = reunionRadius(child) - SurfaceApproach.ARRIVAL;
        return SurfaceApproach.beside(entity, child, reach, reach, reach, at -> reunionStandFree(child, at)
                && level().clip(new ClipContext(at.add(0, entity.getEyeHeight(), 0), child.getEyePosition(),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity)).getType() == HitResult.Type.MISS);
    }
    /** The same arrival distance that ends this child's ordinary land follow. */
    public boolean withinFollowDistance(YukkuriEntity parent) {
        return withinFollowDistance(parent, gatherAt(parent));
    }
    private boolean withinFollowDistance(YukkuriEntity parent, Vec3 at) {
        return at == null ? entity.distanceToSqr(parent) < familyRadiusSqr() : SurfaceApproach.arrived(entity, at);
    }
    private boolean parentGathering(YukkuriEntity parent) {
        return !entity.isPassenger() && (parent.family().isBeckoning() && heardBeckon(parent)
                || FamilyTether.settingOut(parent) && Senses.sees(entity, parent));
    }
    private Vec3 gatherAt(YukkuriEntity parent) {
        return parentGathering(parent)
                ? SurfaceApproach.beside(entity, parent, (entity.getBbWidth() + parent.getBbWidth()) / 2 + .05, 1.2) : null;
    }
    private void callAcrossWater(YukkuriEntity peer) {
        long now = level().getGameTime();
        if (now < nextAfloatCall || !entity.quiet() || entity.status().reactions().threat().aware()) return;
        nextAfloatCall = now + AFLOAT_CALL_COOLDOWN;
        entity.getLookControl().setLookAt(peer, 30, 30);
        var kin = SpeciesLife.kinAddress(entity, peer);
        var line = kin != null ? SpeechAddress.kin(kin)
                : entity.family().expectsCare(entity.family().mother()) ? SpeechAddress.kin(SpeechAddress.Kin.MOTHER)
                : entity.family().expectsCare(entity.family().father()) ? SpeechAddress.kin(SpeechAddress.Kin.FATHER) : "caregiver";
        entity.speakResolved(line, spoken -> {
            if (!spoken) return;
            call.deliverReply(null, Cue.TETHER_CALL);
            GameplayLog.limited(entity, "family", "bank.call_afloat", AFLOAT_CALL_COOLDOWN,
                    "bank call to afloat peer={} distance={}", peer.getUUID(), Math.round(entity.distanceTo(peer)));
        });
    }
    /** Early movement practice yields to an actual parent's beckon this child heard, or a parent it sees visibly preparing or boarding a hat; ordinary family-follow owns the approach. */
    boolean gathering() {
        for(var id:new UUID[]{mother,father})if(id!=null&&level().getEntity(id) instanceof YukkuriEntity parent
                &&parent.isAlive()&&entity.distanceToSqr(parent)<FAMILY_SEARCH_RANGE*FAMILY_SEARCH_RANGE
                &&parentGathering(parent))return true;
        return false;
    }
    private double familyRadiusSqr() {
        if(!ordinaryLandFree(entity))return FAMILY_FOLLOW_DISTANCE_SQR;
        var personality=entity.life().personality();
        double radius=FAMILY_FOLLOW_DISTANCE*personality.exploreMultiplier();
        if(entity.childhood().shouldStayWithParents())radius*=1.20-.004*personality.attachment();
        return radius*radius;
    }
    public double followRadius() { return Math.sqrt(familyRadiusSqr()); }
    /** The new mutual search is only for ordinary land families that can all move freely; independent young are never recalled.
     *  A child near in the separation sense is watched, not searched: the search starts beyond it and ends at {@link #reached}. */
    /** {@code elsewhere}: not where she saw it last, but wherever else it may be. */
    private record ChildSearch(UUID child,boolean glassVigil,boolean elsewhere) {}
    private static final int CHILD_SEARCH_SCAN_INTERVAL=10;
    private long childSearchChecked=Long.MIN_VALUE;
    private ChildSearch childSearch;

    private boolean aquaticCountOrDeparture() {
        var key = entity.drive().activeKey();
        return key != null && "aquatic".equals(key.domain())
                && ("set_out".equals(key.intentId()) || "count_young".equals(key.intentId()));
    }

    private ChildSearch childSearchCandidate() {
        if(!adult()||!ordinaryLandFree(entity)||aquaticCountOrDeparture()||!canSearchDuty())return null;
        long now=level().getGameTime();
        // While nobody needs a search, the ordinary goals share the same scan interval as the previous glass check.
        if(childSearch==null&&now<childSearchChecked+CHILD_SEARCH_SCAN_INTERVAL)return null;
        if(childSearchChecked!=now){
            childSearchChecked=now;
            // Under way with the group, only a young that has to be taken along is gone after.
            childSearch=scanChildSearch(entity.settlement().underway());
        }
        return childSearch;
    }

    private ChildSearch scanChildSearch(boolean pickupOnly) {
        ChildSearch closest = null;
        double best = Double.MAX_VALUE;
        for (var id : headcount().roster()) {
            if (!canSearchForChild(id)) continue;
            if (!pickupOnly && headcount().seeking(id)) continue;
            var child = visibleChild(id);
            var at = separation.lastSeen(id);
            var a = headcount().assess(id);
            // Nothing more to learn where she saw it, or no way there for now: one she misses she looks for elsewhere.
            boolean elsewhere = at == null || !a.visible() && route.failed()
                    && !route.admits(entity, SurfaceApproach.lookStand(entity, at) instanceof Vec3 stand ? stand : at);
            if (elsewhere && (pickupOnly || !separation.looksOn(id))) continue;
            boolean clear = a.sight() == Sight.Line.CLEAR;
            if (a.visible() && child.family().exploring() && !child.life().hasUrgentNeed()) continue;
            boolean pickup = clear && carry.pickupWanted(child);
            boolean reunion = clear && carry.needsReunion(child);
            boolean gather = bedtimeGather(id, a) || migrationGather(id, a);
            if (!pickupOnly && call.hearsColdCry(id) && (!clear || !reached(child))) return new ChildSearch(id, false, elsewhere);
            if (pickupOnly && !pickup && !gather) continue;
            if (clear && !pickup && !reunion && (child.settlement().canCatchUpOnFoot() || followingOnMarch(child))) continue;
            var admission = separation.admission(id, child, entity.duty().holds(Kind.WATCH));
            var pull = searchPull(id, child, a, pickupOnly);
            if (!pickup && !reunion && !gather && (!admission.warrantsSearch() || !pull.warrants())) continue;
            double distance = elsewhere ? Double.MAX_VALUE : entity.distanceToSqr(at);
            if (closest == null || distance < best) { closest = new ChildSearch(id, admission.startsVigil(), elsewhere); best = distance; }
        }
        return closest;
    }

    boolean calmAtHome(UUID id) {
        return !searchPull(id, visibleChild(id), headcount().assess(id), false).warrants();
    }

    private FamilySearchPolicy.SearchPull searchPull(UUID id, YukkuriEntity child, FamilySearchPolicy.Assessment a, boolean pickupOnly) {
        var entry = headcount().memory().entry(id);
        var episode = headcount().existing(id);
        long outOfSightTicks = entry == null ? 0 : Math.max(0, entry.age(level().getGameTime()));
        boolean needsCarry = entry != null && entry.observation().needsCarry();
        double maturity = child != null ? child.family().maturity() : needsCarry ? 0.0 : 0.35;
        boolean dangerKnown = call.hearsColdCry(id)
                || entry != null && FamilySearchPolicy.freshCry(entry.cry(), entry.lastTick(), level().getGameTime())
                || episode != null && episode.danger
                || child != null && (FamilySeparation.inDanger(child) || child.coldStiff());
        boolean clear = a.sight() == Sight.Line.CLEAR;
        boolean visiblePickupOrReunion = clear && (carry.pickupWanted(child) || carry.needsReunion(child));
        boolean bedtimeOrMigration = pickupOnly || bedtimeGather(id, a) || migrationGather(id, a);
        var p = entity.life().personality();
        return FamilySearchPolicy.urgency(needsCarry, maturity, outOfSightTicks, dangerKnown,
                p.attachment(), p.boldness(), p.selfControl(), entity.danger().acuteAlert(),
                onOwnGround(id), visiblePickupOrReunion, bedtimeOrMigration);
    }

    private boolean onOwnGround(UUID childId) {
        var entry = headcount().memory().entry(childId);
        var lastPos = entry == null ? null : entry.lastPos();
        if (lastPos == null) return false;
        return withinOwnGround(entity.position()) && withinOwnGround(lastPos);
    }

    /** The wait for a young is over once it is here, or it is no young to wait for any more; one that steps out of reach or sight
     *  and back is still the same wait. */
    public boolean waitChildResolved(String id) {
        UUID uuid;
        try { uuid = UUID.fromString(id); } catch (IllegalArgumentException ignored) { return true; }
        return !(level().getEntity(uuid) instanceof YukkuriEntity child) || !child.isAlive()
                || !child.childhood().shouldStayWithParents() || entity.distanceToSqr(child) < WAIT_THERE * WAIT_THERE;
    }

    // Offering, beginning and going on with a wait read the same two tests: a wait that could not go on is never begun.
    private static final double WAIT_REACH = 10, WAIT_APART = 2.5, WAIT_THERE = 2;
    private boolean freeToWait() {
        return !ordinaryLandFree(entity) && !entity.profile().landSettler() && !entity.predator().rearing()
                && !entity.isPanicking() && entity.life().mealTicks() == 0 && !entity.isCommandPlaying() && !urgentNeed();
    }
    private boolean waitsFor(YukkuriEntity child) {
        return child != null && child.isAlive() && child.level() == entity.level() && !child.family().adult()
                && !headcount().stayingHere(child.getUUID())
                && !headcount().leftHereForFull(child.getUUID(), entity.blockPosition())
                && child.childhood().shouldStayWithParents() && Bonds.parentOf(entity, child) && entity.life().canRecognize(child)
                && entity.distanceToSqr(child) <= WAIT_REACH * WAIT_REACH && entity.hasLineOfSight(child);
    }
    /** The nearest young it would stand and wait for now, or null. */
    private YukkuriEntity childToWaitFor() {
        if (!freeToWait()) return null;
        return level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(WAIT_REACH),
                        other -> entity.distanceToSqr(other) > WAIT_APART * WAIT_APART && waitsFor(other))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }

    /** It misses a kin: a young that has lost her, or one searching for a mate or kin that has not come back. */
    public boolean missesKin() { return separation.selfLostLastTick() || absence().missing(); }

    public boolean childSearchResolved(String id) {
        UUID uuid;
        try { uuid = UUID.fromString(id); } catch (IllegalArgumentException ignored) { return true; }
        var ep = headcount().existing(uuid);
        return ep == null || ep.worry == 0;
    }

    private boolean withinOwnGround(Vec3 at) {
        var shelter = entity.habitat().shelter();
        if (shelter != null && shelter.contains(BlockPos.containing(at))) return true;
        double rSq = TravelRange.LEISURE_RADIUS * TravelRange.LEISURE_RADIUS;
        var home = entity.life().homeStand();
        if (home != null && at.distanceToSqr(Vec3.atBottomCenterOf(home)) <= rSq) return true;
        var entrance = FamilyProvision.entrance(entity);
        return entrance != null && at.distanceToSqr(Vec3.atBottomCenterOf(entrance)) <= rSq;
    }

    /** Her own bedtime: a young she last saw outside its home and cannot see now (a wall, the dark) is still where she saw it;
     *  she goes to look and gather it by her own memory instead of lying down short of a young (目击原则: remembered, not read).
     *  One she saw leave exploring is where it meant to go. */
    private boolean bedtimeGather(UUID id, FamilySearchPolicy.Assessment a) {
        var seen = headcount().memory().entry(id);
        return FamilySearchPolicy.bedtimeGatherDue(entity.life().drowsy(), a.visible(), headcount().lying(id),
                a.protectedNear(), a.remembered(), seen != null && seen.observation().home(), headcount().out(id));
    }

    /** While the village moves, a dependent she knows needs carrying (remembered by her own memory, not visible now) is the
     *  move's carry: on the march, and after her own arrival too, when she could bring only some of them. One she remembers on the new
     *  ground is where the family was going. */
    private boolean migrationGather(UUID id, FamilySearchPolicy.Assessment a) {
        var move = entity.settlement();
        if (!(move.familyMarching() || move.migrating() && move.migrationLanded()) || a.visible()) return false;
        var seen = headcount().memory().entry(id);
        return seen != null && seen.observation().needsCarry() && !move.onNewGround(seen.lastPos());
    }

    static boolean withinSearch(YukkuriEntity body, Vec3 at) { return withinSearch(body, at, FAMILY_SEARCH_RANGE); }
    static boolean withinSearch(YukkuriEntity body, Vec3 at, double range) { return body.distanceToSqr(at) < range * range; }

    /** Arrived with the moving village, she still has a young at the far end that she could not bring along, too far off to go looking from here:
     *  where she saw it last, which she marches back to. Null when there is none. */
    public BlockPos youngLeftBehind() {
        if (!adult() || carry.carrying() || !entity.settlement().migrating() || !entity.settlement().migrationLanded()) return null;
        var memory = headcount().memory();
        for (var id : headcount().roster()) {
            var at = headcount().searchingAllowed(id) && !memory.current(id) ? separation.remembered(id) : null;
            if (at != null && !withinSearch(entity, at) && memory.entry(id).observation().needsCarry()) return BlockPos.containing(at);
        }
        return null;
    }

    private YukkuriEntity visibleChild(UUID id) {
        return headcount().memory().current(id) && level().getEntity(id) instanceof YukkuriEntity child && child.isAlive()
                ? child : null;
    }

    private boolean canSearchForChild(UUID id) {
        if (!headcount().searchingAllowed(id) || sentOff(id) || withCoParent(id)) return false;
        if (!headcount().memory().current(id)) return !carry.carrying();
        var child = visibleChild(id);
        if (child == null) return false;
        return ordinaryLandFree(child) && carry.canSearchWhileCarrying(child) && escortsMigratingChild(child)
                && !safeInSharedHome(child);
    }
    /** Another living care-parent this body sees calmly right beside where the child was last seen (and not missing/seeking it itself):
     *  the child is with that parent, so this parent need not launch a duplicate search. */
    private boolean withCoParent(UUID id) {
        var entry = headcount().memory().entry(id);
        var lastAt = entry == null ? null : entry.lastPos();
        if (lastAt == null || !headcount().memory().local(entry) || call.hearsColdCry(id)) return false;
        if (FamilySearchPolicy.freshCry(entry.cry(), entry.lastTick(), level().getGameTime())) return false;
        var data = FamilyData.get(level());
        var person = data.person(id);
        if (person == null) return false;
        for (var parentId : new UUID[]{person.mother, person.father}) {
            if (parentId == null || parentId.equals(entity.getUUID())) continue;
            if (!(level().getEntity(parentId) instanceof YukkuriEntity other) || !other.isAlive()) continue;
            if (!Senses.sees(entity, other) || other.life().isSleeping() || other.isPanicking()
                    || other.family().searchingFor(id) || other.family().headcount().seeking(id)) continue;
            if (other.distanceToSqr(lastAt) <= 4.0 * 4.0 && other.family().headcount().memory().current(id)) return true;
        }
        return false;
    }
    /** She told this young herself to go and it is on its way: out of her sight is where she sent it, not lost. */
    private boolean sentOff(UUID id) {
        return level().getEntity(id) instanceof YukkuriEntity child && entity.getUUID().equals(child.drivenOut().driver());
    }
    private boolean followingOnMarch(YukkuriEntity child) {
        return child.family().familyTravelling() && child.family().task == Task.FOLLOW
                && child.family().target == entity && Senses.sees(entity, child) && walking(child);
    }
    /** What the parent sees of a body: it is moving along the ground this tick. */
    private static boolean walking(YukkuriEntity other) {
        double dx = other.getX() - other.xo, dz = other.getZ() - other.zo;
        return dx * dx + dz * dz > 1e-5;
    }
    private static final int AFLOAT_CALL_COOLDOWN = 400;
    private long nextAfloatCall;
    /** True when {@code other} floats on water and {@code entity} stands ashore with no direct dry contact stand around it. */
    private boolean bankOnlyFor(YukkuriEntity other) {
        return !SurfaceApproach.overWater(entity) && SurfaceApproach.overWater(other) && gatherAt(other) == null;
    }
    /** Where a follower walks to: a parent's own gathering stand, the caller it hears (hearing counts as seeing), the nearest bank
     *  stand when the peer floats over water, the body it sees now, else the place it last saw it (the companion memory). */
    private Vec3 followStand(YukkuriEntity other) {
        var gather=gatherAt(other);
        if(gather!=null)return gather;
        if(bankOnlyFor(other))return SurfaceApproach.bankStandToward(entity,other.position(),12);
        if(call.answeringBeckon()||other==denialResponse()||Senses.sees(entity,other))return other.position();
        var seen=headcount().memory().entry(other.getUUID());
        return headcount().memory().local(seen)?seen.lastPos():null;
    }
    /** Where a follow under way ends. A body that stands is come up to well inside the distance a follow starts at, so the follower stays put
     *  until it really leaves; one on its way is walked along with. */
    private boolean followReached(YukkuriEntity other,Vec3 stand) {
        if(bankOnlyFor(other))return SurfaceApproach.arrived(entity,stand);
        if(!Senses.sees(entity,other))return SurfaceApproach.arrived(entity,stand);
        var gather=gatherAt(other);
        return gather!=null?SurfaceApproach.arrived(entity,gather)
                :!walking(other)&&entity.distanceTo(other)<FOLLOW_CLOSE*followRadius()
                &&(!entity.onGround()||entity.isInWaterOrBubble()||SurfaceApproach.stands(entity,entity.position()));
    }
    /** A follower steps out while it lags and falls in with the other's pace as it comes up: the gap settles where both go equally fast. Along
     *  the way it waddles; it breaks into the hopping run only a good two blocks behind. */
    double followPace(YukkuriEntity other) {
        double heel=(entity.getBbWidth()+other.getBbWidth())/2,radius=followRadius(),gap=entity.distanceTo(other);
        if(gap<=radius)return Mth.clampedLerp(.4,1,(gap-heel)/(radius-heel));
        double chase=adult()?1:FamilyTetherMath.ramp(maturity());
        return 1+(Math.min(1.15,1+.075*(gap-radius))-1)*chase;
    }
    /** Offered only when the walk to that other has not already been reached and is not the one that just found no route (a changed stand, start or occupant reopens it). */
    private boolean followAdmits(YukkuriEntity other) {
        var stand=followStand(other);
        if(stand==null||followReached(other,stand))return false;
        return route.admits(entity,stand);
    }
    /** O(1) offer guard: do not re-offer stay_home to a bed spot that navigation or retry memory already refused. */
    private boolean stayHomeAdmits(BlockPos home) {
        var at=FamilyNest.restPosition(entity,home);
        return at!=null&&!route.refusedOrFailed(entity,at);
    }
    /** Water, boarding, delivery and braid work retain their dedicated family paths instead of being taken over by land-child search. */
    static boolean ordinaryLandFree(YukkuriEntity member) {
        var family=member.family();
        return member.isAlive()&&!member.inert()&&!member.profile().houseBody()&&!member.profile().dangerToYukkuri()
                &&!member.isInWaterOrBubble()&&!member.isPassenger()&&!member.isCommandPlaying()&&!member.operations().active()
                &&!family.awaitingLanding()&&!family.laboring()&&!family.birthDuty();
    }
    /** Early children wait by their real shared shelter instead of continually chasing a foraging parent. */
    private BlockPos earlyHomeStand() {
        if(familyTravelling()||exploring()||emergencyForaging())return null;
        var care=FamilyNest.care(entity);if(care!=null)return care.getBlockPos();
        if(readyForOwnNest()&&!parentKeepingYoungHome(mother)&&!parentKeepingYoungHome(father))return null;
        var home=entity.habitat().shelter();
        return home!=null&&home.usable(entity)?home.bed(entity.getUUID()):null;
    }
    /** The nest has room for her, or she is in it already: a full one she does not press into. */
    private boolean broodPlace() {
        var home=nestStand();
        return home!=null&&(FamilyNest.restPosition(entity,home)!=null||FamilyNest.bedOccupancy(entity,home)==Occupancy.INSIDE_SUPPORTED);
    }
    private boolean needsBedReturn(BlockPos home) {
        // A canopy learner returns from its practice branch by hopping or flying.
        if (entity.childhood().nestling() && level().getBlockState(home).is(ModBlocks.PREDATOR_NEST.get())) return false;
        // A newborn practising its first crawl right beside the nest is staying home.
        if (entity.childhood().isNewborn() && !entity.childhood().crawled() && entity.childhood().firstToiletDone()
                && entity.distanceToSqr(Vec3.atBottomCenterOf(home)) <= 9) return false;
        var occupancy=FamilyNest.bedOccupancy(entity,home);
        if(occupancy==null?entity.distanceToSqr(Vec3.atBottomCenterOf(home))<=4:occupancy==Occupancy.INSIDE_SUPPORTED)return false;
        var at=FamilyNest.restPosition(entity,home);
        return at!=null&&(!route.failed()||route.admits(entity,at));
    }
    /** Dependent walkers follow their real family on the march and on an aborted move's return route. */
    public boolean familyTravelling() {
        if(entity.settlement().migrating())return entity.settlement().familyMarching();
        if(entity.settlement().familyMarching())return true;
        for(var id:new UUID[]{mother(),father()})if(id!=null&&expectsCare(id)&&level().getEntity(id) instanceof YukkuriEntity parent
                &&parent.isAlive()&&parent.settlement().familyMarching())return true;
        return false;
    }
    private boolean parentKeepingYoungHome(UUID id) {
        return id!=null&&level().getEntity(id) instanceof YukkuriEntity parent&&parent.isAlive()
                &&(parent.habitat().movingHome()||parent.forageTrip()!=null&&parent.forageTrip().outing())&&entity.habitat().shelter()!=null
                &&entity.habitat().shelter()==parent.habitat().shelter();
    }
    private boolean safeInSharedHome(YukkuriEntity child) {
        if(!headcount().perceivesNow(child)||FamilyNest.rimNest(child)!=null)return false;
        if(entity.settlement().familyMarching()&&entity.settlement().underway())return false;
        if(FamilyNest.sameNest(entity,child)&&FamilyNest.atAssignedNest(child))return true;
        var home=entity.habitat().shelter();
        return home!=null&&home==child.habitat().shelter()&&home.usable(child)&&home.holds(child)
                &&!child.isPanicking()&&!child.isInWaterOrBubble()&&!child.isOnFire();
    }
    public boolean hasDependentYoung() { return FamilyData.get(level()).dependents(entity) > 0; }

    /** An adult whose own BABY-stage young live at the same home: while they are unweaned she keeps near them (outings, strolls, leisure);
     *  hunger still sends her to forage through the ordinary need, and she comes back. */
    public boolean tendsUnweaned() {
        return nearestUnweanedYoung()!=null;
    }
    /** True when this adult has an own BABY-stage young at the same home (or nursing range) that is not safely settled and perceived there. */
    public boolean hasUnsafeUnweanedYoung() {
        if(!adult())return false;
        var home=entity.life().homeStand();
        var shelter=entity.habitat().shelter();
        double nurseRangeSqr=TravelRange.NURSE_RADIUS*TravelRange.NURSE_RADIUS;
        for(var id:FamilyData.get(level()).children(entity.getUUID())){
            if(!(level().getEntity(id) instanceof YukkuriEntity child)||!child.isAlive()
                    ||child.family().stage()!=Stage.BABY||!caresFor(child))continue;
            boolean atSameHome=home==null?child.life().homeStand()==null&&entity.distanceToSqr(child)<=nurseRangeSqr
                    :home.equals(child.life().homeStand())||shelter!=null&&shelter==child.habitat().shelter();
            if(!atSameHome)continue;
            boolean safe=safeInSharedHome(child)&&!child.childhood().needsNewbornCare()
                    &&!child.leafSwaddle().needsCare()&&!child.life().hasUrgentNeed()&&!Participation.distressed(child);
            if(!safe)return true;
        }
        return false;
    }
    /** Whom an idle adult keeps within {@link io.github.longshou.mcyukkuri.life.TravelRange#nurseRadius}: its nearest unweaned young, else its
     *  mate in the last ticks before her labour, where it last saw her. The young that follow it are then at hand when she cries out. */
    public BlockPos strollAnchor() {
        var young=entity.life().homeStand()==null?unhousedUnweanedYoung():nearestUnweanedYoung();
        if(young!=null)return young;
        var mate=partner();
        return mate!=null&&level().getEntity(mate) instanceof YukkuriEntity mother&&mother.isAlive()&&mother.family().nearTermPrep(mother.family().brood())
                ?absence().lastSeen(mate):null;
    }
    /** A family with no home yet: where this parent last saw its closest unweaned young that has none either, so it does not
     *  stroll off from a newborn in the open. Only the stroll reads it; {@link #nearestUnweanedYoung()} serves {@link #tendsUnweaned()}. */
    private BlockPos unhousedUnweanedYoung() {
        if(!adult())return null;
        BlockPos nearest=null;double best=Double.MAX_VALUE;
        for(var id:FamilyData.get(level()).children(entity.getUUID()))
            if(level().getEntity(id) instanceof YukkuriEntity child&&child.isAlive()&&child.family().stage()==Stage.BABY&&child.life().homeStand()==null){
                var seen=headcount().lastSeen(id);
                if(seen==null)continue;
                double d=entity.distanceToSqr(Vec3.atBottomCenterOf(seen));
                if(d<best){best=d;nearest=seen;}
            }
        return nearest;
    }
    /** The closest of this parent's own unweaned BABY young at the same home stand, or within nursing range when homeless (see {@link #tendsUnweaned}). */
    private BlockPos nearestUnweanedYoung() {
        if(!adult())return null;
        var home=entity.life().homeStand();
        var shelter=entity.habitat().shelter();
        double nurseRangeSqr=TravelRange.NURSE_RADIUS*TravelRange.NURSE_RADIUS;
        YukkuriEntity nearest=null;double best=Double.MAX_VALUE;
        for(var id:FamilyData.get(level()).children(entity.getUUID()))
            if(level().getEntity(id) instanceof YukkuriEntity child&&child.isAlive()&&child.family().stage()==Stage.BABY
                    &&caresFor(child)
                    &&(home==null?child.life().homeStand()==null&&entity.distanceToSqr(child)<=nurseRangeSqr
                        :home.equals(child.life().homeStand())||shelter!=null&&shelter==child.habitat().shelter())){
                double d=entity.distanceToSqr(child);
                if(d<best){best=d;nearest=child;}
            }
        return nearest==null?null:nearest.blockPosition();
    }
    /** A dependent young this home or nest already holds: its idle walking is inside it, so a family anchor adds nothing. */
    public boolean keptHome() { return earlyHomeStand() != null; }
    /** Idle roaming must not immediately undo the child's decision to wait in the family shelter. */
    public boolean allowsIdleWalk(Vec3 destination) {
        return adult()?carry.allowsIdleWalk(destination):allowsYoungWalk(destination);
    }
    public boolean absenceGone(UUID id) { return absence().gone(id); }
    /** True when this body still believes at least one close kin (mate, expected parent, foster, or unconfirmed child) is alive. */
    public boolean hasLivingKnownKin() {
        var abs = absence();
        var p = partner();
        if (p != null && !abs.gone(p)) return true;
        if (mother != null && expectsCare(mother) && !abs.gone(mother)) return true;
        if (father != null && expectsCare(father) && !abs.gone(father)) return true;
        var foster = fosterParent();
        if (foster != null && !abs.gone(foster)) return true;
        var data = FamilyData.get(level());
        for (var id : data.children(entity.getUUID())) {
            if (data.acknowledgesChild(entity.getUUID(), id) && !abs.confirmed(id)) return true;
        }
        return false;
    }
    /** A parent's hunger can take her out of idle watching range; starving solid-eating young may also leave the nest to forage. */
    public boolean allowsForageWalk(Vec3 destination) {
        if (adult() || !ParentCarry.awaitsCarrier(entity) && !needsMash()
                && entity.childhood().canEatSolid() && entity.life().nutrition() < HungerDrive.STARVING)
            return true;
        return allowsYoungWalk(destination);
    }
    private boolean allowsYoungWalk(Vec3 destination) {
        if(ParentCarry.awaitsCarrier(entity))return false;
        var bed=earlyHomeStand();
        // Vanilla idle routes start by leaving the rimmed bed. A settled dependent rests
        // there when it has arrived on its own or a nearby parent has set it down.
        if(entity.childhood().shouldStayWithParents()&&settledInFamilyBed(bed))return false;
        if(stage==Stage.BABY)return TravelRange.babyDestination(entity,BlockPos.containing(destination));
        if(!entity.childhood().shouldStayWithParents()||bed==null)return true;
        var home=entity.habitat().shelter();
        return home!=null&&home.contains(BlockPos.containing(destination));
    }
    private boolean settledInFamilyBed(BlockPos assigned) {
        if(assigned==null&&(exploring()||familyTravelling()||emergencyForaging()))return false;
        var bed=NestDoorway.at(entity,entity.position());
        // Release has reached the supported surface before vanilla sets the free child's onGround flag.
        if(bed==null||!entity.onGround()&&!SurfaceApproach.stands(entity,entity.position()))return false;
        if(assigned!=null)return assigned.equals(bed.getBlockPos());
        for(var id:new UUID[]{mother,father})
            if(id!=null&&bed.owns(id)&&level().getEntity(id) instanceof YukkuriEntity parent&&parent.isAlive()&&FamilySeparation.near(entity,parent))return true;
        return false;
    }
    /** A failed conception-time path does not move either parent; retry only while this father's brood is pending. */
    private void retryMotherBurrow() {
        UUID partner=partner();
        if(partner==null||!(level().getEntity(partner) instanceof YukkuriEntity mother)||mother==entity)return;
        var brood=mother.family().brood();
        if(brood==null||brood.cancelled||brood.complete()||!entity.getUUID().equals(brood.father))return;
        var home=mother.habitat().shelter();
        if(FamilyData.ordinaryWildBurrow(mother,entity,home)&&!home.owns(entity.getUUID()))entity.habitat().choose(home);
    }
    /** Pure progress through the active land child search approach on {@code 0..1}. */
    public double progress() {
        if (task == Task.SEARCH && searchChild != null && searchAt != null && searchStart != null
                && lookedFrom < 0 && !glass.active() && target == null) {
            return DriveMath.wayCovered(searchStart.distanceTo(searchAt), entity.position().distanceTo(searchAt));
        }
        return 0;
    }

    public boolean canContinue() {
        if(courtship.concluding())return true;
        if(task==Task.NONE||entity.isPanicking()||entity.life().mealTicks()>0||entity.isCommandPlaying())return false;
        if(task!=Task.COMFORT&&comfortTicks>0&&adult()&&yieldsTask())return false;
        if(task==Task.FEED_CHILD)return feeding.canContinue();
        boolean offeringRecipient=task==Task.ATTEND&&activeAttendee==offeringAttendance&&offeringAttendance.isRecipient();
        if(offeringRecipient?!offeringPhysicalReady():urgentNeed()&&!courtship.finishingContact())return false;
        if(task==Task.ABSENCE)return absence().active();
        if(task==Task.HELP_CALL)return helpCaller!=null&&helpAt!=null&&taskTicks<400&&!entity.isPassenger()
                &&entity.life().nutrition()>=15f&&entity.life().energy()>=15f
                &&!entity.status().reactions().threat().responding()&&entity.danger().alert()<0.55;
        if(task==Task.WATCH_HOME)return watch.active();
        if(task==Task.WATCH_CHILD)return tether.watchContinues(target);
        if(task==Task.WATCH_LEAVE)return tether.watchLeaveContinues(target,taskTicks);
        if(task==Task.COURT&&(courtship.receiverInterrupted()||!courtship.stillWanted()))return false;
        if(task==Task.RECEIVE_COURT&&!courtship.canReceive())return false;
        if(task==Task.FETCH_HAT)return (chore!=null||!choreHat.isRemoved()&&choreHat.catches())&&taskTicks<2400&&Conductor.roleOf(entity)==null;
        if(task==Task.COMFORT)return comfortTicks>0;
        if(task==Task.BIRTH_SITE){var b=brood();return pregnant(b)&&!birth.active()&&!cabinBirth()&&!shoreLanding()&&!entity.isPassenger()&&(birthSiteTarget!=null||awaitsTerm(b))&&taskTicks<1200;}
        if(task==Task.CATCH_BIRTH)return target!=null&&target.isAlive()&&!target.family().birthActive()&&Conductor.roleOf(entity)==null
                &&HatProp.usable(entity)&&PlacedHatEntity.find(entity)==null&&target.family().preLabour()
                &&Bonds.eitherMate(target,entity)&&taskTicks<2400;
        // A young one called home leaves the tableau: a call elsewhere ends it like any family errand.
        if(task==Task.ATTEND)return activeAttendee!=null&&call.heard()==null&&activeAttendee.canContinue()&&(taskTicks%40!=39||!searchDue());
        // Early nest tending yields to a booked exam (the pet lock) and to near-term birth site preparation.
        if(task==Task.BROOD){var pregnancy=brood();return pregnancy!=null&&!pregnancy.cancelled&&!pregnancy.complete()&&!birth.active()
                &&motherPrepOffer()==null&&!entity.pet().busy()&&!entity.pet().discovery().leavesNest(entity,pregnancy)&&broodPlace();}
        if((task==Task.FOLLOW||task==Task.SEARCH||task==Task.STAY_HOME)&&ParentCarry.awaitsCarrier(entity)) {
            GameplayLog.limited(entity,"family","wait.carrier",1200,"baby waits for parent carry task={} ticks={}",task,taskTicks);
            return false;
        }
        if(task==Task.STAY_HOME) {
            var home=earlyHomeStand();return home!=null&&needsBedReturn(home);
        }
        if (task == Task.FOLLOW && target != null) {
            if (onHost()) return false;
            if (target == denialResponse()) return true;
            if (call.answeringBeckon()) return target.isAlive() && target.level() == entity.level();
            if (followingCall) return target.isAlive() && target.level() == entity.level() && entity.distanceToSqr(target) < 256;
            UUID foster = fosterParent();
            if (target.getUUID().equals(foster)) {
                if (!isActiveFoster(target) || target.life().nutrition() < 35) return false;
            } else if ((foster == null || !Bonds.parentOf(target, entity))
                    && earlyHomeStand()!=null&&(!seekingFamilyHelp()||Bonds.parentOf(target,entity))) return false;
        }
        if(task==Task.CARRY)return carry.carrying()&&taskTicks<2400;
        if(searchingChild())return ordinaryLandFree(entity)
                &&((carry.lifting()||target!=null&&target.getUUID().equals(searchChild)&&target.getVehicle()==entity)&&target!=null&&target.level()==entity.level()&&target.isAlive()&&caresFor(target)&&target.childhood().shouldStayWithParents()
                &&(ordinaryLandFree(target)||target.getVehicle()==entity||carry.rescueColdCandidate(target))
                ||canSearchForChild(searchChild)&&(glass.active()||separation.lastSeen(searchChild)!=null||separation.looksOn(searchChild)));
        if(task==Task.SEARCH&&call.waitingAtGlass())return true;
        // Her other family errands are weighed only between stretches of a wait; the next stretch is the same wait (its matter stays open).
        if(task==Task.WAIT_CHILD)return taskTicks<240&&freeToWait()&&waitsFor(target);
        double followRange = task == Task.FOLLOW && familyTravelling() ? FAMILY_SEARCH_RANGE * FAMILY_SEARCH_RANGE : 256;
        int timeCap = switch (task) {
            case COURT, RECEIVE_COURT -> courtship.roundTimeCap();
            case FOLLOW, SEARCH -> Integer.MAX_VALUE; // the walk ends itself
            case WATCH_LEAVE -> FamilyTether.watchLeaveTicks();
            default -> 240;
        };
        return taskTicks<timeCap
                &&(task==Task.SEARCH||target!=null&&target.isAlive()&&target.level()==entity.level()&&entity.distanceToSqr(target)<followRange);
    }
    public void tickGoal() {
        if(!canContinue()){
            if(task==Task.COURT&&taskTicks>=courtship.roundTimeCap())courtship.courtStopped("time_cap");
            stop();return;
        }
        taskTicks++;
        if(task==Task.SEARCH&&taskTicks==1) {
            var evidence = searchChild == null ? null : headcount().assess(searchChild);
            GameplayLog.limited(entity,"family","search.started",1200,
                    "family search started target={} lastKnownPosition={} mother={} father={} nutrition={} energy={} sight={} settled={}",
                    searchChild,searchAt,mother,father,entity.life().nutrition(),entity.life().energy(),
                    evidence == null ? null : evidence.sight(), evidence == null ? null : evidence.settled());
        }
        // A child out looking for a parent (or following one) that hears her call answers it and goes where the call came from.
        if(!adult()&&(task==Task.FOLLOW||task==Task.SEARCH&&target==null)){
            var escort=familyTravelling()?migrationEscort():null;
            if (escort == null && fosterParent() != null) {
                var caregiver = closestParent();
                if (caregiver != null && (Bonds.parentOf(caregiver, entity) || !ParentCarry.needsCarry(entity))) escort = caregiver;
            }
            if(escort!=null){
                if(task!=Task.FOLLOW||target!=escort){task=Task.FOLLOW;target=escort;followingCall=false;taskTicks=1;call.stop();}
            }else{
                var heard=call.heard();
                if(heard!=null)answerParentCall(heard);
                if(call.tickAnswer())return;
            }
        }
        switch(task) {
            case BROOD -> {
                // Early pregnancy: home to the nest to tend the brood (the last APPROACH_LEAD ticks are LiveBirth's site beat).
                BlockPos home=nestStand();
                var shelter=entity.habitat().shelter();
                if(shelter!=null&&shelter.prepareLargeBed(entity)){SurfaceApproach.halt(entity);entity.showReaction("pursed","",FaceRules.Tier.SHORT);return;}
                if(home==null){stop();return;}
                var resting=FamilyNest.restPosition(entity,home);
                // All the way to her place, like anyone who lies down: whoever stands at its place in the bed counts as lying there (BedSpot).
                if(resting==null||SurfaceApproach.walk(entity,resting,.9)) {
                    entity.getNavigation().stop();
                    var care=FamilyNest.care(entity);
                    var out=care!=null?care.centre().add(NestDoorway.shape(care).offset(0,2)):shelter!=null?Vec3.atCenterOf(shelter.entrance()):null;
                    if(out!=null)entity.getLookControl().setLookAt(out.x,entity.getEyeY(),out.z,10,10);
                }
            }
            case COURT -> courtship.tickCourt();
            case RECEIVE_COURT -> courtship.tickReceiver();
            case FOLLOW -> {
                boolean denial = target == denialResponse();
                if(denial&&call.addressMother(target)){stop();return;}
                var stand=followStand(target);
                boolean called=followingCall||call.calledFor(target.getUUID())||heardBeckon(target);
                boolean holdBack=!denial&&(called?!comesWhenCalled(target):heldBackFromFollow(target));
                if(!denial&&(!entity.life().canRecognize(target)||tether.staying()||holdBack)||stand==null||!denial&&followReached(target,stand)){
                    if(!denial&&stand!=null&&bankOnlyFor(target)&&SurfaceApproach.arrived(entity,stand))callAcrossWater(target);
                    if(!denial&&taskTicks==0&&stand==null)followFailed=true;
                    stop();return;
                }
                if(!(entity.getNavigation() instanceof io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation gy && gy.yielding()))
                    entity.getLookControl().setLookAt(target,20,20);
                var other=target;  // the walk's test outlives this task: it must not read the field stop() clears
                // Only avoid the body when walking to an offset gathering stand; other.position() itself lies inside its inflated box.
                var avoid=gatherAt(other)!=null?other:null;
                double pace=other.family().searchingFor(entity.getUUID())?1+(RUN-1)*(adult()?1:FamilyTetherMath.ramp(maturity())):followPace(other);
                boolean wide=Senses.sees(entity,other)&&gatherAt(other)==null&&!bankOnlyFor(other);
                var result=wide?route.tickPassing("follow",entity,stand,pace,()->followReached(other,stand),avoid)
                        :route.tick("follow",entity,stand,pace,()->followReached(other,stand),avoid);
                if(result!=IntentRunner.Result.RUNNING){
                    if(result==IntentRunner.Result.DONE&&bankOnlyFor(other)&&SurfaceApproach.arrived(entity,stand))callAcrossWater(other);
                    else if(result==IntentRunner.Result.EXHAUSTED||result==IntentRunner.Result.LOST)followFailed=true;
                    stop();
                }
            }
            case STAY_HOME -> {
                var leaving=taskTicks%10==1?tether.leavingParent():null;
                if(leaving!=null){SurfaceApproach.halt(entity);tether.beginWatchLeave(leaving);task=Task.WATCH_LEAVE;target=leaving;taskTicks=0;return;}
                var home=earlyHomeStand();
                if(home==null){stop();return;}
                var at=FamilyNest.restPosition(entity,home);
                if(at==null){stop();return;}
                if(route.tick("stay_home",entity,at,1,()->SurfaceApproach.arrived(entity,at))!=IntentRunner.Result.RUNNING)stop();
            }
            case FEED_CHILD -> feeding.tickCare();
            case ABSENCE -> absence().tick();
            case HELP_CALL -> {
                var dest = helpAt;
                if (dest == null) { stop(); return; }
                var res = route.tick("help_call", entity, dest, 1.0, () -> entity.position().distanceToSqr(dest) <= 9.0, null);
                if (res != IntentRunner.Result.RUNNING) {
                    GameplayLog.event(entity, "family", "help call ended from={} result={} distance={}",
                            helpCaller, res, Math.round(entity.position().distanceTo(dest)));
                    call.clearHelp(helpCaller);
                    stop();
                }
            }
            case WATCH_HOME -> watch.tick();
            case WAIT_CHILD -> {
                entity.getNavigation().stop();entity.getLookControl().setLookAt(target,20,20);
                if(entity.distanceToSqr(target)<4||!entity.life().canRecognize(target)||entity.predator().rearing())stop();
            }
            case WATCH_CHILD -> {
                // One call round from where the parent stands; the young answers and comes back on its own.
                entity.getNavigation().stop();
                var at = headcount().memory().entry(target.getUUID()).lastPos();
                face(SurfaceApproach.yaw(entity.position(), at));
                entity.getLookControl().setLookAt(at.x, at.y, at.z);
                if(!call.tickBeckon(target.getUUID())&&call.beckonRounds()>0){stop();return;}
            }
            case WATCH_LEAVE -> {
                entity.getNavigation().stop();face(SurfaceApproach.yaw(entity.position(),target.position()));entity.getLookControl().setLookAt(target,20,20);
            }
            case FETCH_HAT -> tickHatChore();
            case BIRTH_SITE -> tickBirthSite();
            case CATCH_BIRTH -> tickCatchBirth();
            case COMFORT -> tickComfort();
            case ATTEND -> { if (activeAttendee != null) activeAttendee.tick(); }
            case CARRY -> { if(!carry.tickHome(taskTicks))stop(); }
            case SEARCH -> {
                if(searchChild!=null)tickLandChildSearch();
                else {
                    if(searchAt==null||entity.distanceToSqr(searchAt)<2){stop();return;}
                    var at=searchAt;
                    var result=route.tick("search_walk",entity,at,.9,()->entity.distanceToSqr(at)<2);
                    if(result!=IntentRunner.Result.RUNNING)stop();
                }
            }
            default -> { }
        }
    }
    private void tickBirthSite(){
        // At her place she waits for the labour (pushed off it, she steps back); validity ends the wait.
        if(birthSiteTarget==null)birthSiteTarget=LiveBirth.motherSite(this,brood(),true,LiveBirth.catcher(entity,brood()),false);
        var site=birthSiteTarget;
        if(site==null){SurfaceApproach.halt(entity);return;}
        boolean atPos=SurfaceApproach.arrived(entity,site.at());
        if(atPos){
            SurfaceApproach.halt(entity);
            if(Float.isNaN(site.yaw())||GoTo.at(entity,site.at(),site.yaw())){birthSiteTarget=null;birthSiteFailed=null;}
            else face(site.yaw());
            return;
        }
        var result=route.tick("birth_site",entity,site.at(),1.0,()->SurfaceApproach.arrived(entity,site.at()));
        if(result==IntentRunner.Result.RUNNING)return;
        if(result==IntentRunner.Result.DONE){
            if(Float.isNaN(site.yaw())||GoTo.at(entity,site.at(),site.yaw())){birthSiteTarget=null;birthSiteFailed=null;}
            else face(site.yaw());
            return;
        }
        birthSiteFailed=WorldSignature.of(entity.position(),site.at(),Set.of());
        stop();
    }
    private void tickCatchBirth(){
        var mom=target;
        var b=mom.family().brood();
        if(b==null){stop();return;}
        boolean live=b.kind==FamilyData.BirthKind.LIVE;
        if(catchAnchor==null||catchAnchor.distanceToSqr(mom.position())>.25){
            catchAnchor=mom.position();
            catchWaiting=false;
            catchSite=LiveBirth.findMeetingSite(mom,entity,b,live,true);
            catchStand=catchSite!=null?catchSite.b()
                    :SurfaceApproach.beside(entity,mom.position(),Math.max(1.8,mom.getBbWidth()+entity.getBbWidth()),at->true);
        }
        if(catchStand==null){catchBirthFailed=WorldSignature.of(entity.position(),mom.position(),Set.of());stop();return;}
        entity.getLookControl().setLookAt(mom.getX(),mom.getY()+mom.getBbHeight()*.4,mom.getZ(),20,20);
        if(catchWaiting){
            face(SurfaceApproach.yaw(entity.position(),mom.position()));
            if(entity.position().subtract(catchStand).horizontalDistance()>.8)catchWaiting=false;
            return;
        }
        var stand=catchStand;
        var result=route.tick("catch_approach",entity,stand,1.0,()->SurfaceApproach.arrived(entity,stand),mom);
        if(result==IntentRunner.Result.RUNNING)return;
        if(result==IntentRunner.Result.DONE){
            catchWaiting=true;catchBirthFailed=null;
            BirthStaging.caption(entity,"接生者守在母油身旁看着她，快生了才摘帽");
        }else{
            catchBirthFailed=WorldSignature.of(entity.position(),mom.position(),Set.of());
            stop();
        }
    }
    private void tickLandChildSearch() {
        if(receivingComfortFromSearchTarget())return;
        if (level().getEntity(searchChild) instanceof YukkuriEntity candidate) headcount().memory().look(candidate);
        if (!carry.lifting()) target = visibleChild(searchChild);
        var sight=headcount().assess(searchChild).sight();
        boolean visible=sight!=Sight.Line.HIDDEN;
        var seen=separation.lastSeen(searchChild);
        if(seen!=null&&!seen.equals(passedOver)&&!seen.equals(searchAt)){searchAt=seen;searchStart=entity.position();passedOver=null;lookedFrom=-1;}
        long now=level().getGameTime();
        if(visible)reunionSeenAt=now;
        boolean keepReunion=!visible&&FamilySearchPolicy.keepReunion(reunionAt!=null,headcount().memory().vacant(searchChild),
                reunionAt!=null&&SurfaceApproach.arrived(entity,reunionAt),
                reunionSeenAt<0?Long.MAX_VALUE:now-reunionSeenAt,entity.life().personality().intelligence());
        if(!visible&&!keepReunion){reunionAt=null;reunionSeenAt=-1;reunionAvoidId=null;}
        if(glass.active()&&glass.tick(sight))return;
        if(sight==Sight.Line.GLASS&&!carry.lifting()&&taskTicks%10==1&&separation.admission(searchChild,target,entity.duty().holds(Kind.WATCH)).startsVigil()){
            stopSearchRoute();
            glass.start(target);
            return;
        }
        if(!carry.lifting()&&target!=null&&target.getUUID().equals(searchChild)&&target.getVehicle()==entity) {
            endChildSearch(End.DONE,"child_picked_up");
            return;
        }
        if(carry.lifting()) {
            // A Grab in progress owns the child through the custody transfer.
            if(carry.tickPickup(target,route)==ParentCarry.Step.FAILED)endChildSearch(End.FAILED,"pickup_failed");
            else if(!carry.lifting()&&target!=null&&target.getVehicle()==entity)endChildSearch(End.DONE,"child_picked_up");
            return;
        }
        if(call.tickParent(searchChild,searchAt,visible||keepReunion)){stopSearchRoute();return;}
        if(!visible&&keepReunion){
            if(!supported())return;
            var at=reunionAt;
            if(route.tick("child_search",entity,at,call.running(searchChild)?RUN:Math.min(RUN,1.05*call.worry().speed()),()->SurfaceApproach.arrived(entity,at),searchWalkAvoid(null))==IntentRunner.Result.EXHAUSTED){
                reunionAt=null;reunionSeenAt=-1;reunionAvoidId=null;
            }
            return;
        }
        if(visible) {
            boolean clear=sight==Sight.Line.CLEAR,near=clear&&reached(target);
            if(clear&&target.family().exploring()&&!target.life().hasUrgentNeed()&&!carry.pickupWanted(target)){
                if(!headcount().out(searchChild))headcount().sawOut(target);
                endChildSearch(End.DONE,"child_exploring");
                return;
            }
            if(clear&&call.spots(target)){stopSearchRoute();return;}
            if(clear&&carry.pickupWanted(target)){
                // The words come before the grip: a mouth that holds the little one can say nothing.
                if(near&&call.missed(searchChild))separation.reunited(target,FamilySeparation.Reunion.SIGHT);
                if(near&&entity.hasReaction()){stopSearchRoute();SurfaceApproach.halt(entity);entity.getLookControl().setLookAt(target,30,30);return;}
                if(carry.tickPickup(target,route)==ParentCarry.Step.FAILED)endChildSearch(End.FAILED,"pickup_failed");
                else if(!carry.lifting()&&target!=null&&target.getVehicle()==entity)endChildSearch(End.DONE,"child_picked_up");
                return;
            }
            if(near){
                // A young that runs to her presses into her side (WoundComfort); she stands and waits for its last steps.
                if(call.missed(searchChild)&&target.woundComfort().runsTo(entity)&&++reunionWait<=RUN_IN_WAIT){
                    stopSearchRoute();
                    SurfaceApproach.halt(entity);
                    face(SurfaceApproach.yaw(entity.position(),target.position()));
                    entity.getLookControl().setLookAt(target,30,30);
                    return;
                }
                reuniteWithChild(FamilySeparation.Reunion.SIGHT);
                return;
            }
            // The search is about the child: keep the face on it while walking to the stand and while standing blocked.
            entity.getLookControl().setLookAt(target,20,20);
            if(!supported())return;
            if(reunionAt==null||taskTicks%10==1||!reunionStandFree(target,reunionAt)||!SurfaceApproach.supported(entity,reunionAt))
                reunionAt=reunionStand(target);
            if(reunionAt==null){
                if(!target.motor().stepsAside()){
                    stopSearchRoute();
                    SurfaceApproach.halt(entity);
                    return;
                }
                endChildSearch(End.FAILED,"no_reunion_stand");return;
            }
            var at=reunionAt;
            var child=target;
            if(route.tick("child_search",entity,at,call.running(searchChild)?RUN:Math.min(RUN,1.05*call.worry().speed()),()->reached(child)||SurfaceApproach.arrived(entity,at),searchWalkAvoid(target))==IntentRunner.Result.EXHAUSTED)
                endChildSearch(End.FAILED,"no_reunion_route");
            return;
        }
        if(call.askPeerNearby(searchChild)){stopSearchRoute();return;}
        if(lookedFrom>=0) {
            // She has called from here, listened and looked round: on to the next place, unless something presses her more just now.
            SurfaceApproach.halt(entity);
            if(call.calledSince(lookedFrom)||level().getGameTime()-lookedFrom>LOOK_ROUND) {
                if(passedOver!=null)separation.advancePlace(searchChild);
                endChildSearch(End.FAILED,"child_not_here");
                childSearch=null;childSearchChecked=Long.MIN_VALUE;
                entity.drive().urgent();
            }
            return;
        }
        // Play the warning only when first leaving; a resumed search continues directly without pausing again.
        if (!resumingSearch && taskTicks <= 80 && entity.hasReaction()) { SurfaceApproach.halt(entity); return; }
        // A child last seen at a nest's rim or a wall is not a spot her body fits on: she goes to a stand beside it and looks from there.
        if(sightStandFor==null||!sightStandFor.equals(searchAt)){
            sightStandFor=searchAt;
            sightStand=SurfaceApproach.lookStand(entity,searchAt);
        }
        var stand=sightStand==null?searchAt:sightStand;
        var result=route.tick("child_search",entity,stand,Math.min(RUN,1.0*call.worry().speed()),()->SurfaceApproach.arrived(entity,stand),searchWalkAvoid(null));
        boolean stopped=result==IntentRunner.Result.EXHAUSTED||result==IntentRunner.Result.LOST;
        if(result!=IntentRunner.Result.DONE&&!stopped)return;
        // Neighbours in the lane say nothing about the child: she still knows where she saw it, and goes again once the way changed.
        boolean there=!stopped||entity.distanceToSqr(searchAt)<=36&&Senses.sees(entity,searchAt.add(0,.3,0),BlockPos.containing(searchAt),null);
        if(there&&searchAt.equals(separation.lastSeen(searchChild))) {
            GameplayLog.event(entity,"family","child search checked last sight child={} at={} outcome={}",searchChild,GameplayLog.at(searchAt),result);
            separation.searchedLastSight(searchChild);
        }
        if(!separation.looksOn(searchChild)){
            if(passedOver!=null)separation.advancePlace(searchChild);
            endChildSearch(End.FAILED,there?"checked_last_sight":"no_way_to_last_sight");
            return;
        }
        lookedFrom=level().getGameTime();
        call.callsHere();
    }
    private Entity searchWalkAvoid(YukkuriEntity candidate) {
        if (!route.active()) reunionAvoidId = candidate == null ? null : candidate.getUUID();
        return reunionAvoidId != null && level().getEntity(reunionAvoidId) instanceof Entity e && e.isAlive() ? e : null;
    }
    private void stopSearchRoute() {
        route.stop();
        reunionAvoidId = null;
    }
    /** How long she looks round where she came to when she has no breath to call from there (ticks). */
    private static final int LOOK_ROUND=100;
    private void endChildSearch(End end, String reason) {
        entity.duty().release(Kind.SEARCH,end,reason);
        resumingSearch=false;
        stop();
    }
    private boolean receivingComfortFromSearchTarget() {
        return searchingChild() && entity.woundComfort().receivingFrom(searchChild);
    }
    /** Comfort already owns both mouths. Its first contact is a reunion only for the child being searched for. */
    public void metChildAtComfortContact(YukkuriEntity child) {
        if (child.getUUID().equals(searchChild) && entity.woundComfort().receivingFrom(child) && caresFor(child)) {
            target = child;
            headcount().memory().look(child);
            reuniteWithChild(FamilySeparation.Reunion.COMFORT_CONTACT);
        }
    }
    private void reuniteWithChild(FamilySeparation.Reunion via) {
        separation.reunited(target,via);
        endChildSearch(End.DONE,"child_reunited");
    }
    public void interruptCourtship() {
        if(task==Task.COURT||task==Task.RECEIVE_COURT)stop();
    }

    /** The receiver goal takes movement while the searched-for child comes to the parent. The search can resume after a failed approach. */
    public void stopGoal() {
        if(receivingComfortFromSearchTarget()&&canContinue()){
            call.stop();
            SurfaceApproach.halt(entity);
        }else stop();
    }

    public void stop() {
        route.stop();
        glass.stop();
        call.stop();
        tether.cancelHop();
        if(task==Task.WATCH_CHILD)call.endBeckon();
        // The duty lasts as long as the search: an interrupted one is given back, and an ordinary offer takes it up again.
        if(searchingChild()){
            var a = headcount().assess(searchChild);
            if (carry.lifting() || a.contact() || a.visible() && headcount().memory().entry(searchChild).observation().home())
                entity.duty().release(Kind.SEARCH,End.DONE,"child_safe");
            else if(!headcount().searchingAllowed(searchChild))
                entity.duty().release(Kind.SEARCH,End.FAILED,"search_target_lost");
            else entity.duty().release(Kind.SEARCH,End.YIELDED,"search_interrupted");
            if(!carry.lifting())SurfaceApproach.halt(entity);
        }
        if(task==Task.COURT||task==Task.RECEIVE_COURT)entity.getNavigation().stop();
        if(task==Task.ABSENCE){
            var end=absence().outcome();
            absence().stop();
            entity.duty().release(Kind.SEARCH,end==null?End.YIELDED:end,end==null?"search_interrupted":"kin_search_over");
        }
        if(task==Task.WATCH_HOME)watch.finishIfDue();
        if(task==Task.BROOD||task==Task.STAY_HOME||task==Task.ABSENCE||task==Task.WATCH_HOME||task==Task.HELP_CALL)SurfaceApproach.stopWalking(entity);
        if(chore!=null){chore.stop("family_goal_stopped");chore=null;}
        choreHat=null;
        if(task==Task.COMFORT)comfortNear=0;
        if(task==Task.BIRTH_SITE){birthSiteTarget=null;SurfaceApproach.halt(entity);}
        if(task==Task.CATCH_BIRTH){catchStand=null;catchAnchor=null;catchSite=null;catchWaiting=false;SurfaceApproach.halt(entity);}
        if(task==Task.ATTEND&&activeAttendee!=null){activeAttendee.stop();activeAttendee=null;}
        if(task!=Task.NONE&&task!=Task.FOLLOW&&task!=Task.STAY_HOME&&task!=Task.WAIT_CHILD)GameplayLog.limited(entity,"family","task.stop."+task,200,
                "task stopped task={} target={} ticks={} carriedFood={}",
                task,searchChild!=null?searchChild:target==null?null:target.getUUID(),taskTicks,feeding.carrying());
        courtship.reset();
        reunionAt=null;reunionSeenAt=-1;reunionAvoidId=null;reunionWait=0;sightStand=null;sightStandFor=null;
        if(task==Task.FEED_CHILD||task==Task.COMFORT)entity.careApproach().cancel();task=Task.NONE;target=null;followingCall=false;searchAt=null;searchStart=null;passedOver=null;lookedFrom=-1;searchChild=null;helpCaller=null;helpAt=null;taskTicks=0;feeding.reset();
        wait=Math.max(wait,40);
    }
    /** Called before RemainsStem capture on death: children on any stalk at 80%+ own growth survive stunted. */
    public void releaseSurvivingStalks(DamageSource source) {
        if(entity.level().isClientSide)return;
        var stalks=stemBroods();
        if(stalks.isEmpty())return;
        var seats=new HashMap<UUID,FamilyGeometry.Seat>();
        for(int s=0;s<stalks.size();s++)seats.put(stalks.get(s).id,FamilyGeometry.seat(stalks.size(),s));
        var data=FamilyData.get(level());
        for(var b:stalks){
            if(b.cancelled||b.complete()||!StalkRules.survivesEarlyFall(b.progress()))continue;
            var seat=seats.getOrDefault(b.id,FamilyGeometry.Seat.CENTER);
            for(int i=0;i<b.children.size();i++){
                var child=b.children.get(i);
                if(child.born||child.eggLost)continue;
                var at=FamilyGeometry.toWorld(entity,StemLine.release(b.children.size(),i,entity.growthScale(),b.variation,
                        entity.getVariant(),child.variant,GrowthSize.physicalBirth(b.kind,child),
                        point->LiveBirthGeometry.carried(entity,point),seat));
                var born=data.birthEarly(b,i,level(),at,"mother_died");
                if(born==null)born=data.birthEarly(b,i,level(),entity.position().add(0,.05,0),"mother_died");
                if(born!=null)GameplayLog.event(born,"family","early fall survival brood={} index={} progress={} mother={} cause=mother_died",
                        b.id,i,String.format(Locale.ROOT,"%.2f",b.progress()),entity.getUUID());
            }
            if(b.complete()){
                var drops=ShedStemDrops.get(level());
                drops.queue(entity,b);
                drops.resolve(level(),b.id);
            }
        }
    }
    // ==== death and save ====
    public void died(DamageSource source) {
        feeding.died();
        var data=FamilyData.get(level());data.died(entity);
        // Pending unborn reservations are cancelled above; completed births and detached stems
        // remain in the world ledger. The dead body must not retain their live presentation.
        gestations.clear();stemWarningBroods.clear();deferredStemDamage=0f;spentStemCount=0;endBreedingPeriod();stop();birth.stop("mother_died");entity.syncFamily();
        var witnesses = new LinkedHashSet<YukkuriEntity>();
        var lastCry = source.getEntity() instanceof LivingEntity && !entity.coldStiff() ? Cue.DEATH_SCREAM : Cue.DYING_CRY;
        if (entity.expedition().active()) {
            for (var witness : Senses.witnesses(level(), entity.getEyePosition(), null, lastCry, entity)) {
                var other = witness.body();
                if (other.component(YukkuriComponents.COMPANION_MEMORY).together(entity) && Senses.awake(other) && other.life().canRecognize(entity))
                    witnesses.add(other);
            }
        }
        var killer = source.getEntity() instanceof LivingEntity living && living != entity ? living : null;
        boolean tortured = !entity.coldStiff() && (entity.operations().pose() == OperationLife.Pose.PIN
                || entity.operations().pose() == OperationLife.Pose.FIXED
                || entity.operations().pose() == OperationLife.Pose.HOOK
                || Pin.predatorHeld(entity) != null || ParentCarry.predatorHeld(entity) != null
                || PunishmentReaction.isHuman(killer));
        double kinRange = lastCry.loud ? 32 : 16;
        for(var other:level().getEntitiesOfClass(YukkuriEntity.class,entity.getBoundingBox().inflate(kinRange),other->other!=entity&&other.isAlive())) {
            boolean hearsCry = !other.life().isSleeping() || lastCry.loud && other.life().wakeableByVoice();
            if(age<1200&&Bonds.parentOf(other, entity)&&other.life().canRecognize(entity)&&hearsCry
                    &&Senses.perceives(other,entity.getEyePosition(),null,lastCry)!=null) {
                if (other.life().isSleeping()) other.life().wakeForDanger("kin_death");
                other.family().headcount().forget(entity.getUUID());
                // A newborn lost at birth: the parents stare blankly, then cry.
                witnesses.remove(other);
                other.life().personality().experienced(Trait.BOLDNESS, -3, "birth_loss");
                other.bereave(EmotionEvent.BIRTH_LOSS,entity.getUUID(),entity.blockPosition(),tortured);
            } else if(deathKin(other)&&hearsCry
                    &&(lastCry.loud||entity.distanceToSqr(other)<100)&&other.life().canRecognize(entity)
                    &&(Senses.perceives(other,entity.getEyePosition(),null,lastCry)!=null || PunishmentReaction.isHuman(source.getEntity())
                        && source.getEntity() instanceof LivingEntity punisher && Senses.sawHarm(other, entity, punisher))) {
                witnesses.add(other);
            } else if (other.life().isSleeping() && deathKin(other) && other.life().canRecognize(entity)) {
                other.life().feelDisturbance(entity, 1.40, 10.0, io.github.longshou.mcyukkuri.life.SleepWakeMath.WakeCause.ALARM, true);
            }
        }
        var killerKind = PunishmentReaction.isHuman(killer) ? io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind.HUMAN
                : killer instanceof YukkuriEntity peer && peer.profile().dangerToYukkuri()
                        ? io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind.PREDATOR
                        : killer != null ? io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind.PEER
                                : io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind.POINT;
        boolean settlementReported = false;
        for (var other : witnesses) {
            if (other.life().isSleeping()) other.life().wakeForDanger("kin_death");
            if (deathKin(other)) {
                // Only deaths caused by a real killer create a lasting danger; hunger/age/cold/illness are grief only.
                if (killer != null) {
                    boolean atHome = io.github.longshou.mcyukkuri.settlement.HomeGround.harmAtHome(other, entity.blockPosition());
                    other.danger().recordDeath(killer, killerKind, entity.blockPosition(), atHome);
                    // Report each non-predator kill at most once per settlement (Migration.attacked handles predator kills).
                    if (atHome && !settlementReported
                            && killerKind != io.github.longshou.mcyukkuri.perception.DangerMath.SourceKind.PREDATOR) {
                        settlementReported = true;
                        io.github.longshou.mcyukkuri.settlement.HomeGround.reportSettlementHarm(other, entity.blockPosition(), 3);
                    }
                }
                other.family().absence().witness(entity.getUUID(),entity.blockPosition());
                other.life().personality().experienced(Trait.BOLDNESS, -3, "kin_death");
                other.expedition().witnessedDeath(entity, true);
                other.bereave(EmotionEvent.FAMILY_DEATH,entity.getUUID(),entity.blockPosition(),tortured);
                GameplayLog.event(other,"family","witnessed kin death dead={} distance={} mate={}",entity.getUUID(),Math.round(other.distanceTo(entity)*10)/10.0,Bonds.eitherMate(entity, other));
            } else other.expedition().witnessedDeath(entity, false);
        }
    }
    private boolean deathKin(YukkuriEntity other) {
        return Bonds.careOrMate(entity, other) || other.getUUID().equals(fosterParent()) && orphaned()
                || other.family().headcount().memory().entry(entity.getUUID()) != null
                || entity.getUUID().equals(other.family().fosterParent()) && other.family().orphaned();
    }
    private void tickPressure() {
        if (entity.conditions().blocksConception()) return;
        var life = entity.life();
        var body = entity.body();
        var liked = visibleLikedAdult();
        boolean healthy = entity.getHealth() >= entity.getMaxHealth() * .8 && body.condition().readyForReproduction();
        float rate = PentUpMath.rate(life.nutrition() >= 65, healthy, entity.mind().stage() != MindLife.Stage.CALM,
                life.nutrition() < 40, body.mold() > 0 || body.toxin() > 0,
                liked != null, entity.getVariant() == YukkuriVariant.ALICE);
        pentUp = PentUpMath.add(pentUp, 20 * rate);
        if (entity.tickCount % 300 == 0 && !entity.agitation().active() && !inBreedingPeriod()
                && entity.pet().calm() && !entity.hasReaction() && !entity.mind().active()) {
            if (liked != null && pentUp >= 40 && entity.pet().isPet()) entity.pet().glanceAt(liked, 40);
            if (repressed() && entity.tickCount % 600 == 0) Performances.play(entity, "sad.heat_unmet", Facts.of("heat_unmet"));
        }
    }

    private YukkuriEntity visibleLikedAdult() {
        if (entity.life().isSleeping()) return null;
        var mate = partner();
        var relations = YukkuriWorldData.get(level());
        return level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8),
                other -> other != entity && other.isAlive() && entity.distanceToSqr(other) <= 64
                        && (other.getUUID().equals(mate) || relations.affinity(entity.getUUID(), other.getUUID()) >= BondLevels.AFFINITY_COOPERATIVE)
                        && other.status().identity().canConceive() && compatibleWith(other)
                        && entity.life().canRecognize(other) && GlassSight.sees(entity, other))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }

    public CompoundTag save() {
        CompoundTag tag=new CompoundTag();tag.putInt("Version",5);tag.putLong("Maturity",GrowthTiming.ADULT_START);tag.putString("Stage",stage.name());tag.putLong("Age",age);tag.putLong("Nourishment",nourishment);
        tag.putLong("Lifespan",GrowthTiming.LIFESPAN);tag.putFloat("AdultScale",adultScale);tag.putFloat("Scale",scale);tag.putFloat("BirthScale",birthScale);tag.putInt("Conceptions",conceptions);tag.putInt("Recovery",recovery);
        tag.putBoolean("Initialized",initialized);tag.putBoolean("AwaitingLanding",awaitingLanding);tag.putBoolean("JuvenileVoice",juvenileVoice);
        tag.putBoolean("StalkCut",stalkCut);tag.putBoolean("BellyCut",bellyCut);tag.putInt("Stimulation",stimulation);
        tag.putFloat("PentUp", pentUp);
        tag.putBoolean("BabyTalk",babyTalk);tag.putInt("SexDrive",sexDrive);
        if(awaitingLanding&&launch!=null)tag.put("BirthLaunch",BirthLaunch.save(launch));
        if(awaitingLanding&&launch!=null&&launched)tag.putBoolean("BirthLaunched",true);
        birth.save(tag);
        if(cabinCheckedBrood!=null)tag.putUUID("CabinCheckedBrood",cabinCheckedBrood);
        if(cabinHatId!=null)tag.putUUID("CabinHat",cabinHatId);
        tag.putInt("SpentStemCount",spentStemCount);tag.putFloat("SpentStemVariation",spentStemVariation);
        if(deferredStemDamage>0f)tag.putFloat("DeferredStemDamage",deferredStemDamage);
        tag.put("CareDecisions",careDecisions.save());tag.put("Carry",carry.save());
        feeding.save(tag);
        separation.save(tag);
        courtship.save(tag);
        entity.drivenOut().save(tag);
        if(mother!=null)tag.putUUID("Mother",mother);if(father!=null)tag.putUUID("Father",father);if(birthId!=null)tag.putUUID("BirthId",birthId);
        UUID partner=partner();
        if(!gestations.isEmpty()){
            ListTag ids=new ListTag();
            for(var id:gestations){var entry=new CompoundTag();entry.putUUID("Id",id);ids.add(entry);}
            tag.put("Gestations",ids);
        }
        if(partner!=null)tag.putUUID("Partner",partner);return tag;
    }
    public void load(CompoundTag tag) {
        // A saved body never resumes half of a live two-party handshake.
        task=Task.NONE;target=null;courtship.resetAttempt();
        lifespan=GrowthTiming.LIFESPAN;age=Math.clamp(tag.getLong("Age"),0,GrowthTiming.LIFESPAN);nourishment=Math.max(0,tag.getLong("Nourishment"));
        maturity=GrowthTiming.ADULT_START;stage=stageForAge(age);
        birthScale=tag.getFloat("BirthScale");adultScale=Math.clamp(tag.getFloat("AdultScale"),.64f,1.2f);scale=Math.clamp(tag.getFloat("Scale"),.1f,1.2f);
        conceptions=Math.max(0,tag.getInt("Conceptions"));recovery=Math.max(0,tag.getInt("Recovery"));initialized=tag.getBoolean("Initialized");
        awaitingLanding=tag.getBoolean("AwaitingLanding");juvenileVoice=tag.getBoolean("JuvenileVoice");
        stalkCut=tag.getBoolean("StalkCut");bellyCut=tag.getBoolean("BellyCut");stimulation=Math.clamp(tag.getInt("Stimulation"),0,1200);
        pentUp = pressureEligible() ? Math.clamp(tag.getFloat("PentUp"), 0, 100) : 0;
        babyTalk=tag.getBoolean("BabyTalk");sexDrive=Math.clamp(tag.getInt("SexDrive"),0,BREEDING_PERIOD_TICKS);
        launch=awaitingLanding&&tag.contains("BirthLaunch",Tag.TAG_COMPOUND)
                ?BirthLaunch.load(tag.getCompound("BirthLaunch")):null;
        launched=launch!=null&&tag.getBoolean("BirthLaunched");
        // Dry stems are no longer kept on the body.
        spentStemCount=0;spentStemVariation=Math.clamp(tag.getFloat("SpentStemVariation"),.85f,1.15f);
        deferredStemDamage=tag.contains("DeferredStemDamage",Tag.TAG_FLOAT)?Math.max(0f,tag.getFloat("DeferredStemDamage")):0f;
        careDecisions.load(tag.getCompound("CareDecisions"));carry.load(tag.getCompound("Carry"));
        feeding.load(tag);
        separation.load(tag);
        courtship.load(tag);
        entity.drivenOut().load(tag);
        mother=tag.hasUUID("Mother")?tag.getUUID("Mother"):null;father=tag.hasUUID("Father")?tag.getUUID("Father"):null;
        birthId=tag.hasUUID("BirthId")?tag.getUUID("BirthId"):null;partner=tag.hasUUID("Partner")?tag.getUUID("Partner"):null;
        gestations.clear();
        for(Tag entry:tag.getList("Gestations",Tag.TAG_COMPOUND)){
            var item=(CompoundTag)entry;
            if(item.hasUUID("Id")&&gestations.size()<StalkRules.MAX_STALKS){
                var id=item.getUUID("Id");
                if(!gestations.contains(id))gestations.add(id);
            }
        }
        if(!entity.level().isClientSide&&!entity.status().identity().canConceive()){
            for(var stocked:new ArrayList<>(broods())){
                if(attachedStem(stocked)){
                    FamilyData.get(level()).cancel(stocked,entity,"stock_cannot_conceive");
                    gestations.remove(stocked.id);
                }
            }
            endBreedingPeriod();
        }
        // The birth after the gestation it belongs to; past the last child it keeps only its post-labour beats.
        cabinCheckedBrood=tag.hasUUID("CabinCheckedBrood")?tag.getUUID("CabinCheckedBrood"):null;
        cabinHatId=tag.hasUUID("CabinHat")?tag.getUUID("CabinHat"):null;
        birth.load(tag,saved->{if(entity.level().isClientSide)return null;var b=brood();
            String savedBeat=saved.getString("Beat");
            boolean live=b==null?!savedBeat.equals("drop"):b.kind==FamilyData.BirthKind.LIVE;
            return new LiveBirth(this,b==null?null:b.id,live,savedBeat.isEmpty()?(live?"exit":"stem_site"):savedBeat);});
        stop();entity.syncFamily();
    }
}
