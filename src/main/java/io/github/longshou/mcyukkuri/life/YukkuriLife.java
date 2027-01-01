package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechTiming;
import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.play.JuiceTub;
import io.github.longshou.mcyukkuri.pet.CommandMath;
import io.github.longshou.mcyukkuri.pet.PetAftermath;
import io.github.longshou.mcyukkuri.pet.WashProgression;
import io.github.longshou.mcyukkuri.family.KinWitness;
import io.github.longshou.mcyukkuri.interaction.CareAction;
import io.github.longshou.mcyukkuri.interaction.HandHold;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.HumanSight;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Choice;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.BondLevels;

import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.shop.ShopKind;
import io.github.longshou.mcyukkuri.shop.ShopTrade;
import io.github.longshou.mcyukkuri.social.Contest;
import io.github.longshou.mcyukkuri.social.HungerFace;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.social.YukkuriSocial;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.social.WakeMath;

import io.github.longshou.mcyukkuri.settlement.GroupPits;
import io.github.longshou.mcyukkuri.settlement.SettlementData;
import io.github.longshou.mcyukkuri.settlement.FoundShelter;
import io.github.longshou.mcyukkuri.settlement.GarbageSearch;
import io.github.longshou.mcyukkuri.settlement.Diet;
import io.github.longshou.mcyukkuri.settlement.ForageThreat;
import io.github.longshou.mcyukkuri.settlement.Grazing;
import io.github.longshou.mcyukkuri.settlement.PitSlave;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.human.GarbageBinBlockEntity;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.family.ShoreCare;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.pose.DishFit;
import io.github.longshou.mcyukkuri.pose.HandTouch;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthGates;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthReach.Take;
import io.github.longshou.mcyukkuri.motor.action.GlassPress;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.ExcitedLeak;

import io.github.longshou.mcyukkuri.status.CoverSearch;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.LearnedFear;
import io.github.longshou.mcyukkuri.status.RainShelter;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.cognition.SkillMath.Attempt;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcs;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.SceneHold;
import io.github.longshou.mcyukkuri.entity.SpeciesProfile;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.DetachedItems;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.BodyLife;
import io.github.longshou.mcyukkuri.headwear.HatCustody;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.FixtureBelief;
import io.github.longshou.mcyukkuri.perception.Knowledge;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.rare.RareForms;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffects;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;

/**
 * Loaded-time physiology and interruptible, server-authoritative life activities.
 *
 * <p>MAP (sections in file order; list them with {@code grep -n '// ==== '}):
 * <pre>
 * state                - Task/BegPhase, every field, constructor
 * rest and wake        - sleepDuration, fatigue rest, wake for danger/scold/peer/service
 * needs and relief     - nutrition, consumption, need meters, bed boarding, toilet release, weakness, doses, hygiene
 * food and need checks - offered-food notice, perceived food, urgent needs, sleep and wake predicates
 * tick and body care   - activity, paper cover, rain/soaking, the tick, wash and care facilities
 * task hub             - plan and its helpers, rest/bed/winter priorities, toilet plan, tickGoal, shelter reply
 * drink and dish guard - beginDrink/tickDrink, dish claim/wait, bowl stand, meetDish, supply checks
 * food behind glass    - window stand, seekFoodAtGlass, look-beg
 * hungry beg           - eligibility, find player, plan/tick/facing, give-up
 * food seeking         - waitsForServing/permitServing, seekFood, bowl/braid/ground handoffs, refusals
 * home and paths       - stopGoal, contests, beds/home approach, path/reach/travel/navigate
 * save and load        - save/load and the bounded helper
 * </pre>
 */
public final class YukkuriLife {
    // ==== state ====
    private enum Task { NONE, FOOD, FOOD_GLASS, FOOD_BEG, WINTER_FOOD, HOME, CLAIM_BED, TOILET, GROUND_TOILET, SLEEP, DRINK, TEMPERATURE,
        GARBAGE, CROP, STALL, RAID, NAP, LEAK_CARE }
    private enum BegPhase { APPROACH, TURN, HOLD, CARRY_OFF, GIVE_UP }
    private final YukkuriEntity entity;
    private final SurfaceApproach approach = new SurfaceApproach();
    private final TemperatureLife temperature;
    private final FoundShelter foundCover;
    private final GarbageSearch garbage;
    private final StallTheft stallTheft;
    private final DenRaid denRaid;
    private final YukkuriPersonality personality;
    private float nutrition = 60, energy = 80, hygiene = 100, wetness;
    private final ToiletNeeds toiletNeeds = new ToiletNeeds();
    /** 舌肥 (FG-03): how choosey this body is about ordinary and coarse food; innate from the UUID, then moved by meals. */
    private float pickiness;
    private long ageTicks;
    private int metabolismTicks, energyTicks, hygieneTicks;
    private int immersionTicks, dryTicks;
    private static final int DRY_RESET_TICKS = 40;
    /** Project design: the asleep stretch of a full life sleep before the wake clip (about 31 s); a sleep taken at the body's rest time goes on past it. */
    private static final int SLEEP_TICKS = 620;
    private final LifeMeal meal = new LifeMeal(this);
    private final LifeHome home = new LifeHome(this);
    final BedSpot bedSpot;
    private int homeWait, planWait, restWait = 200, sleepTicks, toiletTicks;
    /** Project design: the {@link #sleepTicks} at which the wake clip has run out and the body gets up; 0 while the sleep is still asleep. */
    private int wakeAt;
    /** What ended a sleep that got up before its own wake tick (hunger, a real need, a child waiting); null for the rested wake. */
    private String wakeCause;
    private boolean outingRest;
    private Task task = Task.NONE;
    private ItemEntity targetFood;
    private final ItemContact.Stand itemStand = new ItemContact.Stand();
    private Entity foodGlassTarget;
    private Vec3 foodGlassStand;
    private BlockPos foodGlassPane;
    /** The stand is past the pane's face height: the body can only be seen and beg at a distance, not press its face. */
    private boolean foodGlassLook;
    /** Game time the look-beg at the window ends; 0 while still walking to the stand. */
    private long foodGlassBegUntil;
    /** Runtime-only hungry beg at an approaching player: the social BegLatch prevents wait-expire-wait loops; fields reset in endFoodBeg. */
    private UUID begPlayer;
    private HungryBeg.Stance begStance;
    private BegPhase begPhase;
    private double begStandDist, begEngageRange, begCourage, begLastDist;
    private int begHoldLimit, begPhaseTicks, begApproachTicks, begUnseenTicks, begStageWalk, begStagePause, begStageTicks;
    private boolean begSawFood, begBackstepTried, begFoodApproached, begPaused, begSnatchTried;
    private Vec3 begApproachStand, begStandAnchor, begCarryDest;
    /** The held-food warning beat: who was noticed and when, and how long the body stands still looking. */
    private UUID noticedPlayer;
    private long noticedAt = Long.MIN_VALUE / 2, noticeBeatUntil;
    /** The food whose first sight already put this starved body beside itself: a loose portion or the hand that holds one by id, a dish by place. */
    private Object wildFor;
    private long lastWashAt = Long.MIN_VALUE / 2;
    private int washStreak;
    /** What it shows next in the wipe that goes on (runtime only), at which game time, and to whom. */
    private Runnable washNext;
    private long washNextAt;
    private static final int NOTICE_COOLDOWN = 600;
    /** A pane takes at most this many begging bodies at its stand; extras take another stand or watch from farther. */
    private static final int PANE_HOLDERS = 2;
    private record GlassPlan(Vec3 stand, BlockPos pane, boolean press) {}
    private final MotorOwner foodGlass = new MotorOwner() {
        @Override public String ownerId() { return Behaviors.SEEK_FOOD; }
        @Override public boolean active() { return task == Task.FOOD_GLASS; }
    };
    private BlockPos targetBlock;
    private final Map<BlockPos, Long> avoidedFields = new HashMap<>();
    private long cropSearchAfter;
    private int cropLook;
    private ItemContact.BowlStand bowlStand;
    private MealRoute foodRoute;
    /** Only rejected food destinations in reach of the present approach origin. */
    private final Map<BlockPos, Vec3> refusedServings = new HashMap<>();
    private Vec3 refusedServingFrom;
    // Refusals a body caused: each also lifts as soon as that body no longer holds the way, without the eater moving.
    private final Map<BlockPos, BooleanSupplier> heldServings = new HashMap<>();
    /** Dry stand beside its large nest when it finds no room there tonight. */
    private Vec3 overflowSpot;
    private Vec3 walkStart;
    private int pursuitTicks, queueTicks, queueBudget, winterNeedCheckAt;
    private boolean useBowlNicely;
    /** True while the body's current PUFF reaction is its own dish guard (a warn at an approacher or a claim on arrival). */
    private boolean dishPuffing;
    /** Whether this session's one-shot arrival claim at the dish has already been attempted. */
    private boolean claimedDish;
    /** Approachers this body warned at the dish this session, by game time, for the per-approacher warn cooldown. */
    private final Map<UUID, Long> dishWarnedAt = new HashMap<>();
    /** The guard this body is waiting out at the dish: one continuous wait until that guard's session there ends or the patience runs out. */
    private UUID dishWaitOn;
    private Choice foodChoice;
    private int permissionWait;
    private long servingWaitAt;
    private long foodRuleAfter;
    /** It means to have what it may not as soon as its owner looks away. */
    private boolean biding;
    private final LifeAccessory accessory;
    private int socialWait;
    private float dryness;
    private int drinkTicks;
    private long streetDrinkAfter;
    private final LifeDoses doses = new LifeDoses(this);
    private int exerciseReliefTicks;
    private boolean toiletAccident;
    private ToiletNeeds.Kind toiletKind;
    private int urgeStage;
    private String shownUrge = "", urgeLine = "";
    private boolean leaked;
    private final WrapStrain wrapStrain = new WrapStrain();
    /** Ticks until the wrapped body calls again (for help, or about its stuck belly). */
    private int wrapCallWait;
    private int wrapUnanswered;
    /** The game tick up to which a helper who unwrapped it is taking it to its place: the ground will do at any real urge. */
    private long takenToToiletUntil;

    private long lastUrineReliefAt = Long.MIN_VALUE / 2;
    private UUID leakCareChild;
    private BlockPos leakCarePuddle;
    private boolean leakCareClean;
    private long leakCareUntil;

    public void selectToiletNeed(ToiletNeeds.Kind kind) { toiletKind = kind; }
    public boolean urinating() { return toiletKind == ToiletNeeds.Kind.URINE; }
    public float dischargeUrine(float amount) { return toiletNeeds.dischargeUrine(amount); }
    public void relievedUrine() { lastUrineReliefAt = entity.level().getGameTime(); }
    public long ticksSinceUrineRelief() {
        return lastUrineReliefAt <= Long.MIN_VALUE / 4 ? Long.MAX_VALUE
                : Math.max(0L, entity.level().getGameTime() - lastUrineReliefAt);
    }
    public void queueLeakCare(UUID childId, BlockPos puddlePos, boolean clean) {
        if (childId == null || entity.level().isClientSide || !entity.family().adult()) return;
        leakCareChild = childId;
        leakCarePuddle = puddlePos;
        leakCareClean = clean;
        leakCareUntil = entity.level().getGameTime() + 400;
        replanNow();
    }

    private boolean available(ToiletNeeds.Kind kind) {
        return kind == ToiletNeeds.Kind.URINE || !dryConstipated() && entity.childhood().firstToiletDone();
    }
    /** The current ground toilet trip goes to the community's waste pit (settlement/GroupPits), not to nearby ground. */
    private boolean toiletPit;
    /** The pit cell the portion is meant for while {@link #toiletPit}: the member stands on the bank beside it, never in it. */
    private BlockPos toiletPitCell;
    /** The holding face is shown this long before a body lets go where it stands (1.5 s: readable, far inside a tolerable hold). */
    private static final int URGE_TICKS = 30;
    private final HotFloorEscape hotFloor;
    private int starvingTicks, fatigueTicks, fatigueLength;
    private boolean observedNeedSlowness;
    private boolean napReady, fullFatigueSleep;
    /** A full night rest taken on a carrier that bears the body (a hull afloat), asked for by the carrier's own domain: it stands in for the
     *  bed. {@link #carrierRestUntil} is the game tick the ask lapses; {@link #carrierRest} is set while the rest it started runs. Not saved. */
    private long carrierRestUntil;
    private boolean carrierRest;
    /** The ask (and the rest it starts) told this body it has no way to act on its own hunger right now: the periodic wake check
     *  skips that cause too, the same as the entry hold. Not saved. */
    private boolean carrierRestStrandedAsk, carrierRestStranded;
    /** How long (ticks) an ask for a carrier rest waits for the goal to take it; the awake ticks after a carrier rest that a need, a danger or the rain cut short. */
    private static final int CARRIER_REST_ASK = 40, CARRIER_REST_RETRY = 400;
    /** Game tick of the last carrier rest ended by cold (transient; not saved). */
    private long carrierColdWakeAt = Long.MIN_VALUE;
    /** Project design: awake ticks that must pass after a short nap before the next roll; transient, not saved. */
    private int napCooldown;
    private static final int NAP_MIN_GAP = 300;
    /** Project design: baseline thirst, +1 dryness per minute awake (two for the young), i.e. the drink threshold of 40 after about 40 minutes; severe thirst only slows. */
    private static final int THIRST_INTERVAL = 1200;
    public static final float THIRST_THRESHOLD = 40;
    public static final int DRINK_TICKS = 40;
    private static final float SEVERE_THIRST = 90;
    public static final int PAPER_COVER_WEAR_BIT = 1 << 13;
    private final List<ItemStack> paperCover = new ArrayList<>(3);
    private int thirstTicks;
    /** Predator circadian clock shift: 0 = wild dusk/night hours, 1 = people's daytime hours. Persisted so adopt/release never jumps. */
    private double predatorClockShift;
    private boolean predatorClockInit;

    public YukkuriLife(YukkuriEntity entity) {
        this.entity = entity;
        bedSpot = new BedSpot(entity);
        // Hat custody captures the owner during construction, so bind the entity first.
        accessory = new LifeAccessory(this);
        temperature = new TemperatureLife(entity);
        foundCover = new FoundShelter(entity);
        garbage = new GarbageSearch(entity);
        stallTheft = new StallTheft(entity);
        denRaid = new DenRaid(entity);
        personality = new YukkuriPersonality(entity);
        pickiness = Taste.innate(entity.getUUID());
        hotFloor = new HotFloorEscape(entity);
    }
    public HotFloorEscape hotFloor() { return hotFloor; }
    SurfaceApproach approach() { return approach; }
    public float nutritionDemand() { return HungerDrive.demand(entity.family().stage(), entity.family().subadult(), entity.subspecies().deficient()); }
    /** Estimated ticks until starvation kills this body from current nutrition, health, demand, and hunger interval. */
    public double starveTicksLeft() {
        return ThermalComfort.starveTicksLeft(nutrition, entity.getHealth(), nutritionDemand(), YukkuriConfig.HUNGER_INTERVAL.get());
    }
    // ==== rest and wake ====
    public int sleepDuration() { return 200 + 4 * personality.boldness(); }
    public String fatigueDetail() { return "ready="+napReady+" gap="+napCooldown+" ticks="+fatigueTicks+" duration="+fatigueLength+" full="+fullFatigueSleep+" starvation="+starvingTicks; }
    public boolean fatigueActive() { return fatigueTicks > 0; }
    public boolean canFatigueRest() { return canFatigueRest(carrierRest); }
    public boolean canFatigueRest(boolean carrier) { return fatigueRestBlock(carrier) == null; }
    /** First reason fatigue rest is refused right now, or null when allowed ({@code carrier}: on a bearing seat rather than ground). */
    public String fatigueRestBlock(boolean carrier) {
        if (!entity.isAlive()) return "dead";
        if (entity.inert()) return "inert";
        if (entity.mind().nonYukkuri()) return "non_yukkuri";
        if (carrier ? !entity.isPassenger() : entity.isPassenger() || !entity.onGround()) return "seat";
        if (entity.isPanicking()) return "panic";
        if (entity.isCommandPlaying()) return "command";
        if (entity.operations().active()) return "operation";
        if (entity.family().awaitingLanding()) return "landing";
        if (entity.family().laboring() || entity.family().birthDuty()) return "labor";
        if (entity.isOnFire()) return "fire";
        if (entity.inHostileWater()) return "water";
        if (hotFloor.active()) return "hot_floor";
        if (entity.body().dying()) return "dying";
        if (rainOnBody() && !SleepWakeMath.carrierRainSleepAllowed(carrier, fatigueActive(), energy)) return "rain";
        if (temperature.unsafeSleep() && !SleepWakeMath.carrierTempSleepAllowed(carrier, fatigueActive(), energy, temperature.curlingCold() || temperature.hot())) return "temperature";
        if (inStorm() && !fatigueActive() && !SleepWakeMath.carrierStormSleepAllowed(carrier, fatigueActive(), energy)) return "storm";
        return null;
    }
    /** A nap is leisure: a body that really needs food stays awake to eat it; only a full sleep at energy 0 still starts.
     *  A body still walking to or resting at a warmth refuge does not nap over it: it warms first and the refuge hands it over to sleep. */
    public boolean wantsFatigueRest() { return wantsCollapse() || canNap(); }
    /** The sleep nothing else may outrank when calm and safe: the body is spent (energy 0), or its carrier's own domain asked for the night rest on its seat. */
    public boolean wantsCollapse() {
        boolean asked = carrierRestAsked();
        return !isSleeping() && mayLieDown() && !entity.family().stemFoodUrgent() && !temperature.active()
                && (asked || energy <= 0) && canFatigueRest(asked);
    }
    private boolean carrierRestAsked() { return level().getGameTime() < carrierRestUntil; }
    /** The carrier's own domain asks for the night rest on its seat: the fatigue goal takes it within {@link #CARRIER_REST_ASK} ticks. */
    public void askCarrierRest() { askCarrierRest(false); }
    /** {@code strandedHunger}: as {@link #readyForCarrierRest(boolean)}, carried into the rest itself so the periodic wake check
     *  does not cut it short for the same hunger the entry hold already let pass. */
    public void askCarrierRest(boolean strandedHunger) {
        carrierRestUntil = level().getGameTime() + CARRIER_REST_ASK;
        carrierRestStrandedAsk = strandedHunger;
    }
    /** The ask is open or its rest runs: the carrier's domain offers nothing more to do. */
    public boolean carrierRestOpen() { return carrierRestAsked() && canFatigueRest(true) || carrierRest && isSleeping(); }
    /** Exactly what the fatigue goal needs to take a carrier rest now: its rest time (or tiredness), no need that would wake it at once,
     *  nothing to eat, no recent rest cut short ({@code restWait}), and a seat that bears it. */
    public boolean readyForCarrierRest() { return readyForCarrierRest(false); }
    /** {@code strandedHunger}: the caller already knows this body has no way to act on its hunger right now (AQUATIC rest_aboard:
     *  the bank refuses, nothing is in reach to eat), so being hungry alone does not refuse the rest here, as a hunting predator
     *  too spent to pounce sleeps through its own hunger ({@link #needWakeCause}); a child awaiting feed or another real need
     *  still does. */
    public boolean readyForCarrierRest(boolean strandedHunger) { return carrierRestHold(strandedHunger) == null; }
    /** What keeps the body from lying down on its carrier now (the first reason), or null when it can. */
    public String carrierRestHold() { return carrierRestHold(false); }
    public String carrierRestHold(boolean strandedHunger) {
        boolean skipHunger = strandedHunger || energy <= 0;
        if (isSleeping()) return "asleep";
        if (!mayLieDown()) return knownDangerNear() ? "danger" : dazed() ? "dazed" : wokenByPeer() ? "woken_by_peer" : strongFeeling() ? "feeling" : "alert";
        if (restWait > 0 && energy > 0) return "rest_wait";
        if (!drowsy()) return "not_drowsy";
        if (entity.family().stemFoodUrgent()) return "stem_food";
        if (entity.family().mealAwaits() || mealTicks() > 0) return "meal";
        var need = needWakeCause();
        if (need != null && !(skipHunger && "hunger".equals(need))) return "need_" + need;
        if (temperature.active()) return "temperature";
        return fatigueRestBlock(true);
    }
    public void startFatigueRest() {
        interrupt();
        entity.keepsake().releaseForSleep();
        carrierRest = carrierRestAsked();
        carrierRestUntil = 0;
        carrierRestStranded = carrierRest && carrierRestStrandedAsk;
        fullFatigueSleep = carrierRest || energy <= 0;
        fatigueLength = fullFatigueSleep ? sleepDuration() : 20 + entity.getRandom().nextInt(41);
        sleepStartEnergy = energy;
        fatigueTicks = 1; napReady = false;
        SurfaceApproach.halt(entity);
        GameplayLog.event(entity,"sleep","begin source=fatigue full={} duration={} boldness={} energy={} carrier={}",fullFatigueSleep,fatigueLength,personality.boldness(),energy,carrierRest);
        if (carrierRest) {
            entity.speak("sleep_carrier");
            GameplayLog.event(entity,"sleep","beat=lie_down face=sleep line=sleep_carrier carrier=true");
        }
    }
    public void tickFatigueRest() {
        // An ended rest stays ended: the goal may still be ticked once before its continue check, and counting on from zero there
        // would start a nap of its own that no start ever logged and that never ends.
        if (fatigueTicks == 0) return;
        if (!fullFatigueSleep && foundCover.tryBetterCover()) {
            stopFatigueRest("better_shelter");
            return;
        }
        SurfaceApproach.halt(entity);
        // A nap is leisure: real hunger ends it so the body can eat (a full sleep at energy 0 goes on to the end).
        if (!fullFatigueSleep && nutrition < 30) { stopFatigueRest("hunger"); return; }
        energy = Math.min(100, energy + (fullFatigueSleep ? 100f/fatigueLength : .05f));
        if (fullFatigueSleep) entity.keepsake().onSleepTick(fatigueTicks, false);
        fatigueTicks++;
        if (!fullFatigueSleep) {
            if (fatigueTicks > fatigueLength) stopFatigueRest();
            return;
        }
        // A full sleep at energy 0 ends by the same decisions as the ordinary life sleep: a real need ends it at once, and at the
        // body's own sleep time it goes on until that time is over instead of ending at its full length.
        // A spent carrier rest started in rain, storm or mild cold wakes as soon as enough strength returns to paddle for cover or shore.
        if (carrierRest && energy >= SleepWakeMath.RAIN_ESCAPE_ENERGY) {
            if (rainOnBody()) { stopFatigueRest("rain"); return; }
            if (inStorm()) { stopFatigueRest("storm"); return; }
            if (temperature.unsafeSleep()) { stopFatigueRest("temperature"); return; }
        }
        String need = fatigueTicks % 20 == 0 ? needWakeCause() : null;
        if (carrierRest && "hunger".equals(need) && (carrierRestStranded || sleepStartEnergy <= 0 && energy < SleepWakeMath.RAIN_ESCAPE_ENERGY)) need = null;
        if (need != null) stopFatigueRest(need);
        else if (fatigueTicks > fatigueLength && !sleepsOn()) stopFatigueRest("rested");
    }
    public void stopFatigueRest() { stopFatigueRest(null); }
    /** Ends the rest; {@code cause} names the real reason when one ended it, and the [sleep] end line then says night= too. */
    private void stopFatigueRest(String cause) {
        if(fatigueTicks == 0)return;
        accountEnvironmentalWake();
        if (cause == null) GameplayLog.event(entity,"sleep","end source=fatigue full={} ticks={} energy={}",fullFatigueSleep,fatigueTicks,energy);
        else GameplayLog.event(entity,"sleep","end source=fatigue full={} cause={} night={} ticks={} energy={}",
                fullFatigueSleep,cause,level().isNight(),fatigueTicks,energy);
        boolean rested = fullFatigueSleep && fatigueTicks > fatigueLength;
        if(!fullFatigueSleep) napCooldown = NAP_MIN_GAP;
        fatigueTicks = 0; napReady = false;
        boolean carried = carrierRest;
        carrierRest = false;
        boolean grew = false;
        if(rested) { restWait = restInterval(); grew = entity.family().woke(); }
        else if (carried) {
            restWait = Math.max(restWait, CARRIER_REST_RETRY);
            if ("temperature".equals(cause) && temperature.cold()) carrierColdWakeAt = level().getGameTime();
        }
        if (carried) {
            // a rested wake greets the morning (the face and the line the bed sleep gives); a need, a danger or the rain that cut it short says nothing of it
            String wake = "rested".equals(cause) ? SpeechTiming.awakeEvent(level().getDayTime()) : "";
            boolean greeted = "rested".equals(cause) && !grew && Performances.play(entity, "neutral.wake", Facts.of(wake));
            GameplayLog.event(entity,"sleep","beat=wake face={} line={} carrier=true cause={}",greeted ? "neutral" : "none", greeted ? wake : "none",
                    cause == null ? "interrupted" : cause);
        }
    }
    /**
     * Hands an evening/tired pet already settled in its nest directly into real Task.SLEEP (F16 chain 11).
     */
    public boolean bedtimeSleep(BlockPos stand) {
        if (stand == null || isSleeping() || !entity.isAlive() || entity.isPanicking() || mealTicks() > 0 || !mayLieDown()) return false;
        stopGoal();
        targetBlock = stand;
        task = Task.SLEEP;
        sleepStartEnergy = energy;
        resetSleep();
        GameplayLog.event(entity, "petting", "sleep nest={} energy={} day_time={}",
                stand, Math.round(energy), Math.floorMod(level().getDayTime(), 24000L));
        return true;
    }

    /** Pure read: true after a spent carrier rest was cut short by cold while still aboard and holding energy to escape ashore. */
    public boolean coldWakeEscapeActive() {
        return carrierColdWakeAt != Long.MIN_VALUE && temperature.cold() && entity.isPassenger()
                && !entity.onGround() && energy > 0;
    }

    public void wakeForDanger(String reason) {
        if (!inSleepTask()) return;
        if (carrierRest && "environment".equals(reason) && temperature.cold()) carrierColdWakeAt = level().getGameTime();
        var cause = "damage".equals(reason) ? SleepWakeMath.WakeCause.DAMAGE
                : "environment".equals(reason) || "hot_floor".equals(reason) ? SleepWakeMath.WakeCause.ENVIRONMENT
                : SleepWakeMath.WakeCause.DANGER;
        wakeUnified(cause, reason, null, SleepWakeMath.grantsWakeEnergy(cause, carrierRest), 0, true);
    }

    private static boolean mortalAttacker(LivingEntity attacker) {
        return attacker instanceof YukkuriEntity peer
                && (peer.profile().dangerToYukkuri() || peer.cannibalism().hunting());
    }

    /**
     * Wakes a sleeping body struck by {@code attacker}, or shortens an active waking daze on a subsequent blow.
     * Returns true when this blow woke the body into a daze.
     */
    public boolean wakeForStrike(LivingEntity attacker, float amount, float maxHealth) {
        double pain = Math.clamp(amount / Math.max(1f, maxHealth), 0.0, 1.0);
        boolean sleeping = inSleepTask();
        if (attacker != null || sleeping) {
            sleepAlert = Math.max(sleepAlert, (float) SleepWakeMath.wakeAlert(
                    SleepWakeMath.WakeCause.DAMAGE, pain, personality.boldness(), !entity.family().adult()));
        }
        if (sleeping) {
            var daze = wakeUnified(SleepWakeMath.WakeCause.DAMAGE, "damage", attacker, false, pain, true);
            return !daze.snapped();
        }
        long now = entity.level().getGameTime();
        if (dazedFromStrike() && now > dazeStartedAt) {
            int before = dazeTicksLeft();
            int after = SleepWakeMath.shortenDaze(before, pain);
            groggyUntil = after > 0 ? now + after : -100;
            if (after == 0) groggySpeed = 1.0;
            else groggySpeed = Math.max(groggySpeed, 0.82);
            GameplayLog.event(entity, "sleep", "daze shortened reason=second_blow remaining={} -> {} pain={}",
                    before, after, Math.round(pain * 100) / 100.0);
            return false;
        }
        boolean justWoke = !wakeBlowTaken && (dazed()
                || disturbedWakeAt >= 0 && now - disturbedWakeAt <= SleepWakeMath.justWokeWindow(dazeSleepDepth));
        if (justWoke) {
            String prev = dazeCause == null ? "snapped" : dazeCause.name().toLowerCase(java.util.Locale.ROOT);
            var daze = SleepWakeMath.daze(SleepWakeMath.WakeCause.DAMAGE, dazeSleepDepth, energy,
                    personality.boldness(), personality.intelligence(), !entity.family().adult(), pain, false,
                    mortalAttacker(attacker));
            wakeBlowTaken = true;
            restWait = Math.max(restWait, SleepWakeMath.calmWait(SleepWakeMath.WakeCause.DAMAGE, personality.boldness(), true));
            if (!daze.snapped()) {
                groggyUntil = now + daze.ticks();
                dazeStartedAt = now;
                groggyDuration = daze.ticks();
                groggySpeed = daze.speedScale();
                dazeCause = SleepWakeMath.WakeCause.DAMAGE;
                groggyPlayer = attacker == null ? null : attacker.getUUID();
                groggyRefocused = false;
                cancelGroggyScold();
                GameplayLog.event(entity, "sleep", "daze promoted reason=first_blow_after_wake prev={} ticks={} pain={}",
                        prev, daze.ticks(), Math.round(pain * 100) / 100.0);
                return true;
            }
        }
        return false;
    }

    /** Wakes a sleeping body that heard a loud kin alarm or nearby blow through the shared perception layer. */
    public boolean wakeForAlarm(LivingEntity danger, String reason) {
        if (!wakeableByVoice() || entity.coldStiff()) return false;
        var daze = wakeUnified(SleepWakeMath.WakeCause.ALARM, reason, danger, false, 0, true);
        if (daze.snapped()) Performances.play(entity, "fear.wake_startled", Facts.of("wake_startle_alarm"));
        else Performances.play(entity, "fear.wake_dazed", Facts.of("wake_dazed_alarm"));
        return true;
    }

    /** Wakes a sleeping body touched or lifted without harm, with mild alertness and a dazed wake clip. */
    public boolean wakeForContact(LivingEntity actor, String reason) {
        if (!inSleepTask() || drugSleep() > 0) return false;
        wakeUnified(SleepWakeMath.WakeCause.APPROACH, reason, actor, false, 0, false);
        Performances.play(entity, "fear.wake_dazed", Facts.of("wake_dazed_touch"));
        return true;
    }

    /** Wakes a sleeping body greeted directly so its sleepy greeting reflex plays without being overwritten by wake_dazed. */
    public boolean wakeForGreeting(LivingEntity actor) {
        if (!inSleepTask() || drugSleep() > 0 || entity.coldStiff()) return false;
        wakeUnified(SleepWakeMath.WakeCause.APPROACH, "greeting", actor, false, 0, false);
        return true;
    }

    private long scoldWokeAt = -100;
    private long groggyUntil = -100;
    private long dazeStartedAt = -100;
    private long disturbedWakeAt = -100;
    private SleepWakeMath.WakeCause dazeCause;
    private double dazeSleepDepth;
    private double groggySpeed = 1.0;
    private float sleepStartEnergy = 100f;
    private float sleepAlert;
    private UUID groggyPlayer;
    private int groggyDuration;
    private boolean groggyScoldPending, groggyRefocused, wakeBlowTaken;
    private long approachNextAt = -100;
    private long sleepTwitchLookAt = -100;

    /** It was woken by its owner's scold this very moment: the wake face stands in for the scold's own first reaction. */
    public boolean justWoken() { return entity.level().getGameTime() - scoldWokeAt < 2; }
    /** True while still dazed/groggy after being woken (scold, blow, alarm or startled approach). */
    public boolean dazed() { return entity.level().getGameTime() < groggyUntil; }
    /** Alias for {@link #dazed()} kept for existing callers. */
    public boolean groggy() { return dazed(); }
    /** True while still in the waking daze caused by a physical blow in sleep. */
    public boolean dazedFromStrike() { return dazed() && dazeCause == SleepWakeMath.WakeCause.DAMAGE; }
    /** Remaining ticks of the active waking daze, or 0 when clear. */
    public int dazeTicksLeft() { return (int) Math.max(0, groggyUntil - entity.level().getGameTime()); }
    /** Current sleep depth in [0, 1] (0 when not in a sleep task, 1.0 in drugged sleep). */
    public double sleepDepth() {
        if (!inSleepTask()) return 0;
        int slept = fatigueActive() ? fatigueTicks : Math.max(sleepTicks, 0);
        int len = fatigueActive() ? fatigueLength : sleepDuration();
        return SleepWakeMath.depth(slept, len, sleepStartEnergy, drugSleep() > 0, sleepTime());
    }
    /** True during a thunderstorm or while still frightened by a recent thunderclap. */
    public boolean inStorm() {
        return Sky.open(level(), entity.blockPosition()) == Sky.STORM
                || entity.status().reactions().weather().thunderFrightened(level().getGameTime());
    }
    /** Combined arousal in [0, 1] from post-wake alertness, perceived person alertness, mood activation and storm tension. */
    public double sleepArousal() {
        double base = Math.max(Math.max(sleepAlert, entity.person().alert()),
                Math.clamp((entity.mind().mood().activation() - 0.6) / 2.4, 0.0, 1.0));
        // Grief is unrest, not danger: it keeps a rested body up and gives way as it ebbs or the body tires.
        var feeling = entity.mind().feeling();
        if (feeling.kind() == EmotionCourse.Kind.GRIEF) base = Math.max(base, feeling.pull());
        return inStorm() ? Math.max(base, 0.35) : base;
    }
    /** True while a strong emotion course (terror, rage, grief, parting) is still active beyond its fading tail. */
    private boolean strongFeeling() {
        var feeling = entity.mind().feeling();
        var kind = feeling.kind();
        return kind != null && kind != EmotionCourse.Kind.JOY && kind != EmotionCourse.Kind.GRIEF
                && feeling.stage() != EmotionCourse.Stage.FADING;
    }
    /** True while this body knows of a live or freshly remembered danger, a shunned person in sight, a person who harmed it still in mind, a fresh blow, or active terror. */
    public boolean knownDangerNear() {
        var threat = entity.status().reactions().threat();
        var feeling = entity.mind().feeling();
        var hurtBy = entity.getLastHurtByMob();
        boolean recentBlow = hurtBy != null && hurtBy.isAlive()
                && entity.tickCount - entity.getLastHurtByMobTimestamp() < 100;
        return entity.isPanicking() || threat.stage() != io.github.longshou.mcyukkuri.status.ThreatReaction.Stage.NONE
                || threat.remembered() != null || entity.person().knowsHarm() || entity.person().shunsPerceived() || recentBlow
                || feeling.kind() == EmotionCourse.Kind.TERROR && feeling.stage() != EmotionCourse.Stage.FADING;
    }
    /** Single gate for every way into sleep: nobody lies down while dazed, woken by a peer, in a strong active feeling, knowing a danger near, or still too aroused. */
    public boolean mayLieDown() {
        return !wokenByPeer() && !dazed() && !strongFeeling() && wantsSleepNow()
                && (energy <= SleepWakeMath.dozeEnergy(personality.boldness()) || !DomainHooks.away(entity));
    }
    /** Current rest desire weighed against arousal and known danger. */
    public double currentRestDesire() {
        return NeedDesire.rest(energy, restTime(), sleepArousal(), knownDangerNear());
    }
    /** True when the weighed sleep desire clears the entry floor. */
    public boolean wantsSleepNow() {
        return currentRestDesire() >= SleepWakeMath.SLEEP_ENTRY_FLOOR;
    }
    /** Movement pace multiplier while groggy/dazed (1.0 when clear). */
    public double groggySpeed() { return dazed() ? groggySpeed : 1.0; }
    public boolean groggyScoldPending() { return groggyScoldPending; }
    /** Clears any queued post-groggy scold (for example when scolded again while still clearing her head). */
    public void cancelGroggyScold() {
        groggyScoldPending = false;
        groggyPlayer = null;
        groggyRefocused = false;
    }
    /** Whether a loud sound or word can wake it now: in any sleep task (including wake stretch), and not in a drugged sleep. */
    public boolean wakeableByVoice() { return inSleepTask() && drugSleep() <= 0; }

    /** The single waking path for every cause: computes depth, daze and alertness, ends sleep, and logs what happened. */
    private SleepWakeMath.Daze wakeUnified(SleepWakeMath.WakeCause cause, String reason, LivingEntity source,
                                           boolean giveEnergy, double painFraction, boolean startled) {
        float before = energy;
        int sleptTicks = fatigueActive() ? fatigueTicks : Math.max(sleepTicks, 0);
        int sleepLen = fatigueActive() ? fatigueLength : sleepDuration();
        double depth = cause == SleepWakeMath.WakeCause.SCOLD
                ? (sleepLen <= 0 ? 0 : Math.round(sleptTicks * 100.0 / sleepLen) / 100.0)
                : SleepWakeMath.depth(sleptTicks, sleepLen, sleepStartEnergy, drugSleep() > 0, sleepTime());
        SleepWakeMath.Daze daze = switch (cause) {
            case SCOLD -> SleepWakeMath.scoldDaze(before, sleptTicks, sleepLen,
                    personality.boldness(), personality.intelligence(), !entity.family().adult());
            case APPROACH -> startled
                    ? SleepWakeMath.daze(cause, depth, before, personality.boldness(), personality.intelligence(),
                            !entity.family().adult(), 0, false)
                    : new SleepWakeMath.Daze(SleepWakeMath.HALF_AWAKE_TICKS, 0.72, depth);
            default -> SleepWakeMath.daze(cause, depth, before, personality.boldness(), personality.intelligence(),
                    !entity.family().adult(), painFraction, false,
                    cause == SleepWakeMath.WakeCause.DAMAGE && mortalAttacker(source));
        };
        if (giveEnergy) energy = Math.max(50, energy);
        float alert = (float) (cause == SleepWakeMath.WakeCause.APPROACH && !startled
                ? SleepWakeMath.halfAwakeAlert(personality.boldness())
                : SleepWakeMath.wakeAlert(cause, painFraction, personality.boldness(), !entity.family().adult()));
        sleepAlert = Math.max(sleepAlert, alert);
        int calm = SleepWakeMath.calmWait(cause, personality.boldness(), startled);
        if (calm > 0) restWait = Math.max(restWait, calm);
        if (cause == SleepWakeMath.WakeCause.SCOLD) {
            String face = startled ? "startle" : "grumpy";
            GameplayLog.event(entity, "sleep",
                    "woke by=owner_scold wake_face={} groggy_ticks={} groggy_speed={} sleep_depth={} sleepiness={} -> {}",
                    face, daze.ticks(), Math.round(daze.speedScale() * 100) / 100.0, depth, 100 - before, 100 - energy);
        } else if (cause == SleepWakeMath.WakeCause.PEER) {
            GameplayLog.event(entity, "sleep", "woke by=peer waker=#{} waker_uuid={} style={} energy={} grace={}",
                    source == null ? -1 : source.getId(), source == null ? "none" : source.getUUID(),
                    startled ? WakeMath.Style.ROUGH : WakeMath.Style.GENTLE, energy, WakeMath.GRACE);
        } else {
            GameplayLog.event(entity, "sleep",
                    "woken by danger reason={} sleepiness={} -> {} sleep_depth={} groggy_ticks={} groggy_speed={} alert={}",
                    reason, 100 - before, 100 - energy,
                    Math.round(depth * 100) / 100.0, daze.ticks(), Math.round(daze.speedScale() * 100) / 100.0,
                    Math.round(sleepAlert * 100) / 100.0);
        }
        if (cause == SleepWakeMath.WakeCause.DAMAGE || cause == SleepWakeMath.WakeCause.DANGER
                || cause == SleepWakeMath.WakeCause.ENVIRONMENT) doses.stopSedation();
        stopFatigueRest();
        interrupt();
        if (entity.house().sleeping() || entity.house().enteringSleep()) entity.house().stop();
        long now = entity.level().getGameTime();
        dazeSleepDepth = depth;
        if (cause == SleepWakeMath.WakeCause.DAMAGE) {
            wakeBlowTaken = true;
            disturbedWakeAt = -100;
        } else {
            wakeBlowTaken = false;
            disturbedWakeAt = now;
        }
        if (daze.snapped()) {
            groggyUntil = -100;
            groggySpeed = 1.0;
            dazeCause = null;
            groggyDuration = 0;
            cancelGroggyScold();
        } else {
            groggyUntil = now + daze.ticks();
            dazeStartedAt = now;
            groggyDuration = daze.ticks();
            groggySpeed = daze.speedScale();
            dazeCause = cause;
            groggyRefocused = false;
            if (cause == SleepWakeMath.WakeCause.SCOLD && source != null) {
                groggyPlayer = source.getUUID();
                groggyScoldPending = true;
            } else {
                groggyPlayer = source == null ? null : source.getUUID();
                groggyScoldPending = false;
            }
        }
        return daze;
    }

    /**
     * The owner's scold woke it: comes out with its own face (startled and afraid, or grumpy). A tired, deep-sleeping, timid or
     * young sleeper stays groggy and slowed for a while before the scold lands (returns true when the scold is deferred).
     */
    public boolean wakeForScold(Player scolder, boolean startled) {
        if (!wakeableByVoice()) return false;
        var daze = wakeUnified(SleepWakeMath.WakeCause.SCOLD, "owner_scold", scolder, false, 0, startled);
        scoldWokeAt = entity.level().getGameTime();
        if (scolder != null) entity.getLookControl().setLookAt(scolder, 12, 12);
        if (startled) Performances.play(entity, "fear.scold_woken", Facts.of("wake_startle"));
        else Performances.play(entity, "anger.wake_grumpy", Facts.of("wake_grumpy"));
        if (daze.snapped() || scolder == null) {
            cancelGroggyScold();
            return false;
        }
        return true;
    }
    private void tickGroggy() {
        long now = entity.level().getGameTime();
        boolean scold = dazeCause == SleepWakeMath.WakeCause.SCOLD;
        boolean struckDaze = dazeCause == SleepWakeMath.WakeCause.DAMAGE;
        // Real danger clears her head at once, so a groggy pace never slows an escape; a blow's own waking daze outlasts that blow's
        // hurt flash and is shortened by a second one.
        if (dazed() && (entity.fallDistance > 1 || entity.inHostileWater() || entity.isOnFire() || entity.isPanicking()
                || !struckDaze && (entity.hurtTime > 0
                        || entity.status().reactions().threat().stage() == io.github.longshou.mcyukkuri.status.ThreatReaction.Stage.RETREAT)
                || scold && BehaviorContinuity.hazard(entity, groggyPlayer))) {
            if (groggyScoldPending) GameplayLog.event(entity, "sleep", "groggy ended scold_cancelled reason=alarm player={}", groggyPlayer);
            groggyUntil = -100;
            groggySpeed = 1.0;
            dazeCause = null;
            cancelGroggyScold();
        }
        if (dazed() && !struckDaze && !groggyRefocused && now >= groggyUntil - groggyDuration / 2) {
            groggyRefocused = true;
            var p = groggyPlayer == null ? null : level().getEntity(groggyPlayer);
            if (p == null && groggyPlayer != null) p = level().getPlayerByUUID(groggyPlayer);
            if (p != null && p.isAlive() && !p.isSpectator() && p.level() == level()) {
                entity.getLookControl().setLookAt(p, 12, 12);
            }
            if (scold) entity.showReaction("waking", "", FaceRules.Tier.SHORT);
        }
        if (!groggyScoldPending) return;
        if (now < groggyUntil) return;
        UUID pid = groggyPlayer;
        int waited = groggyDuration;
        groggyUntil = -100;
        groggySpeed = 1.0;
        dazeCause = null;
        cancelGroggyScold();
        var p = pid == null ? null : level().getPlayerByUUID(pid);
        if (p == null || !p.isAlive() || p.isRemoved() || p.isSpectator() || p.level() != level() || entity.isPanicking()) {
            GameplayLog.event(entity, "sleep", "groggy ended scold_cancelled reason=player_gone_or_panic after={} player={}", waited, pid);
            return;
        }
        entity.getLookControl().setLookAt(p, 30, 30);
        GameplayLog.event(entity, "sleep", "groggy ended scold_landed after={} player={}", waited, pid);
        var talked = entity.social().talk(p, false);
        if (talked == YukkuriSocial.Talked.APPLIED) {
            entity.pet().lessons().reprimand(p, CareAction.COLD);
            entity.pet().care().reprimand(p, CareAction.COLD);
            entity.mind().senseStimulus(0.60f, 0.85f, false, "scold_wake", "scold", 60L);
        }
        if (talked.answered()) KinWitness.seen(entity, p, KinWitness.Act.SCOLD);
    }

    /** Passive continuous decay of post-wake alertness and peaceful approach habituation. */
    private void tickSleepAlert() {
        if (sleepAlert > 0) {
            boolean wounded = entity.body().weak() || entity.getHealth() < entity.getMaxHealth() * 0.9f;
            float decay = SleepWakeMath.alertDecayPerTick(personality.boldness(), wounded, knownDangerNear());
            sleepAlert = Math.max(0f, sleepAlert - decay);
        }
    }

    /** Checks whether a nearby moving/looming person or predator disturbs a sleeper (depth, temper, habituation and guard). */
    private void tickSleepApproach() {
        if (!inSleepTask() || wakeAt > 0 || drugSleep() > 0 || entity.inert() || entity.coldStiff()) return;
        long now = level().getGameTime();
        if (now < approachNextAt || entity.tickCount % 5 != 0) return;
        LivingEntity nearest = null;
        double bestDistSq = 8.0 * 8.0;
        for (var actor : level().getEntitiesOfClass(LivingEntity.class, entity.getBoundingBox().inflate(8.0, 6, 8.0),
                e -> e != entity && e.isAlive() && !e.isSpectator()
                        && (e instanceof Player || e instanceof HumanNpc
                                || e instanceof YukkuriEntity y && y.profile().dangerToYukkuri() && !entity.profile().dangerToYukkuri()
                                        && !y.life().isSleeping() && entity.status().reactions().threat().couldMenace(y)))) {
            double d = entity.distanceToSqr(actor);
            if (d < bestDistSq) { bestDistSq = d; nearest = actor; }
        }
        if (nearest == null) return;
        boolean person = nearest instanceof Player || nearest instanceof HumanNpc;
        double loudness, maxRange;
        if (person) {
            boolean sneaking = nearest.isShiftKeyDown();
            boolean sprinting = nearest.isSprinting();
            // A player's own delta movement is not tracked on the server; its accepted packet movement is.
            boolean moving = nearest.getKnownMovement().horizontalDistanceSqr() > 0.0004 || sprinting;
            boolean quiet = sneaking || !moving;
            maxRange = sprinting ? 7.5 : quiet ? 2.5 : 5.5;
            loudness = sprinting ? 1.45 : quiet ? 0.35 : 1.0;
        } else {
            // A silent flying predator may slip closer to a deep sleeper than one walking on the ground, but not always.
            boolean airborne = !nearest.onGround();
            maxRange = airborne ? 7.0 : 8.0;
            loudness = airborne ? 0.85 : 1.15;
        }
        feelDisturbance(nearest, loudness, maxRange, person ? SleepWakeMath.WakeCause.APPROACH : SleepWakeMath.WakeCause.ALARM, person, false);
    }

    /**
     * One shared sleep-disturbance path (loudness, distance, depth, boldness, age, habit and guard) for people, predators,
     * nearby blows, lifted young and cries.
     */
    public boolean feelDisturbance(LivingEntity source, double loudness, double maxRange, SleepWakeMath.WakeCause cause) {
        return feelDisturbance(source, loudness, maxRange, cause, source instanceof Player || source instanceof HumanNpc, false);
    }

    /** As above, allowing a newly dead source (such as dying kin in {@code FamilyLife#died}) to still be heard. */
    public boolean feelDisturbance(LivingEntity source, double loudness, double maxRange, SleepWakeMath.WakeCause cause, boolean allowDead) {
        return feelDisturbance(source, loudness, maxRange, cause, source instanceof Player || source instanceof HumanNpc, allowDead);
    }

    private boolean feelDisturbance(LivingEntity source, double loudness, double maxRange, SleepWakeMath.WakeCause cause, boolean isPerson, boolean allowDead) {
        if (!inSleepTask() || wakeAt > 0 || drugSleep() > 0 || entity.inert() || entity.coldStiff()) return false;
        double proximity = allowDead
                ? Senses.approachProximity(entity, source.position(), Senses.soundPoint(source), maxRange)
                : Senses.approachProximity(entity, source, maxRange);
        if (proximity <= 0) return false;
        long now = level().getGameTime();
        UUID id = source.getUUID();
        double hab = isPerson && entity.person().knows(id) ? entity.person().quiet() : 0.0;
        boolean familiar = entity.pet().ownedBy(id);
        if (!familiar && isPerson) {
            var contact = SocialDisposition.contact(entity, source);
            familiar = contact.closeness() >= BondLevels.TRUST_FAMILIAR && contact.fear() < BondLevels.AFFECTION_FEAR_LIMIT;
        }
        double guard = Math.max(sleepAlert, Math.max(entity.person().alert(), personality.fear(id) / 100.0));
        double depth = sleepDepth();
        var result = SleepWakeMath.disturb(depth, proximity, loudness,
                personality.boldness(), familiar, hab, guard, !entity.family().adult());
        // After SLEEP_ON or a mere TWITCH, listen again at the next 5t clock; only a half or full wake closes the ear for 40t.
        approachNextAt = now + (result.outcome().ordinal() >= SleepWakeMath.ApproachOutcome.HALF_AWAKE.ordinal() ? 40 : 5);
        // A mere twitch makes nothing of who came: else its own twitch would put it on its guard and wake it at the next look.
        if (isPerson && result.outcome().ordinal() >= SleepWakeMath.ApproachOutcome.HALF_AWAKE.ordinal()) entity.person().noteApproach(source, true);
        GameplayLog.limited(entity, "sleep", "approach:" + result.outcome(), 40,
                "approach outcome={} actor={} reason={} depth={} hab={} guard={} prox={} loud={} score={}",
                result.outcome().name().toLowerCase(java.util.Locale.ROOT), id, result.reason(),
                Math.round(depth * 100) / 100.0, Math.round(hab * 100) / 100.0,
                Math.round(guard * 100) / 100.0, Math.round(proximity * 100) / 100.0,
                Math.round(loudness * 100) / 100.0, Math.round(result.score() * 100) / 100.0);
        switch (result.outcome()) {
            case SLEEP_ON -> { return false; }
            case TWITCH -> {
                if (now >= sleepTwitchLookAt) {
                    sleepTwitchLookAt = now + 30;
                    entity.getLookControl().setLookAt(source, 12, 12);
                }
                return false;
            }
            case HALF_AWAKE -> {
                wakeUnified(cause, "disturb_half_awake", source, false, 0, false);
                entity.getLookControl().setLookAt(source, 15, 15);
                Performances.play(entity, "fear.wake_dazed", Facts.of("wake_dazed"));
                if (source instanceof YukkuriEntity y && y.profile().dangerToYukkuri()) entity.status().reactions().threat().heardPredator(source, now);
                return true;
            }
            case START_UP -> {
                wakeUnified(cause, "disturb_startle", source, false, 0, true);
                entity.mind().mood().spike(2.2f);
                entity.getLookControl().setLookAt(source, 30, 30);
                Performances.play(entity, "fear.wake_startled", Facts.of("wake_startle_approach"));
                if (source instanceof YukkuriEntity y && y.profile().dangerToYukkuri()) entity.status().reactions().threat().heardPredator(source, now);
                return true;
            }
        }
        return false;
    }

    /** Until this tick a peer-woken body does not lie down again, and whom it answered by keeping its place (not saved: a reload forgets both). */
    private long wokenUntil;
    private UUID holdsAgainst;
    /** A peer woke it a moment ago: it is still tired (nothing is given back) but stays up for {@link WakeMath#GRACE}. */
    public boolean wokenByPeer() { return level().getGameTime() < wokenUntil; }
    /** It was woken by this body and answered that it keeps its place: an asked sidestep from that body does not move it for the same while. */
    public boolean holdsPlaceAgainst(Entity other) { return wokenByPeer() && other.getUUID().equals(holdsAgainst); }
    /** It answers a peer's wake by keeping its place (null: gives it up): the ordinary sidestep ask does not move it for the rest of the wake window. */
    public void holdPlaceAgainst(Entity other) { holdsAgainst = other == null ? null : other.getUUID(); }
    /**
     * A peer woke it (entity/PeerWake): the sleep ends as a scold's does, but no energy is given back (a body woken at zero energy is
     * still at zero) and for {@link WakeMath#GRACE} ticks it does not lie down again. Not a drugged sleep, and not a body frozen stiff.
     * Returns whether it woke; the visible answer is the caller's.
     */
    public boolean wakeByPeer(YukkuriEntity waker, WakeMath.Style style) {
        if (!wakeableByVoice() || entity.coldStiff()) return false;
        wakeUnified(SleepWakeMath.WakeCause.PEER, "peer", waker, false, 0, style == WakeMath.Style.ROUGH);
        wokenUntil = level().getGameTime() + WakeMath.GRACE;
        restWait = Math.max(restWait, WakeMath.GRACE);
        holdsAgainst = null;
        return true;
    }

    /** Labour gets through any sleep, a drugged one too. */
    public void wakeForLabour() {
        if (!inSleepTask()) return;
        doses.stopSedation();
        interrupt();
    }

    public void wakeForService() {
        if (!wakeableByVoice()) return;
        float before = energy;
        energy = Math.max(50, energy);
        GameplayLog.event(entity, "sleep", "woken by=service sleepiness={} -> {}", 100 - before, 100 - energy);
        stopFatigueRest();
        interrupt();
        if (entity.house().sleeping()) entity.house().stop();
    }
    private void accountEnvironmentalWake() {
        if (carrierRest || energy >= 50 || !inSleepTask()) return;
        if(entity.isPanicking() || entity.isOnFire() || entity.inHostileWater() || hotFloor.active()
                || rainOnBody() || temperature.unsafeSleep() && !coldPaperSleepAllowed()) {
            GameplayLog.event(entity,"sleep","woken during interruption sleepiness={} -> 50",100-energy);
            energy=50;
        }
    }
    YukkuriEntity entity() { return entity; }
    HomeProvider homeProvider() { return HomeProvider.forEntity(entity); }
    LifeDoses doses() { return doses; }
    // ==== needs and relief ====
    void addNutrition(float amount) {
        float before = nutrition; nutrition = Math.min(100, nutrition + amount);
        if (nutrition > before) entity.social().ate(nutrition);
        nutritionBoundary(before, "intake");
    }
    void drank() { toiletNeeds.drank(); }
    void ate(float nutritionGain) { toiletNeeds.ate(nutritionGain); }
    void increaseDryness(float amount) { dryness = Math.min(100, dryness + amount); }
    void relieveDryness(float amount) { dryness = Math.max(0, dryness - amount); }
    void leaked() { toiletNeeds.passStool();hygiene=Math.max(0,hygiene-15); }
    /** No sleep bookkeeping outlives a sleep: the next one starts from the enter clip with no wake tick. */
    private void resetSleep() { sleepTicks = 0; wakeAt = 0; wakeCause = null; bedRead = null; outingRest = false; }
    /** The graded bed it is sleeping in, read from its own values (NestComfort) each time the sleep checks it lies inside; null
     *  when it is not asleep in its own graded bed. Not saved: a reloaded sleep reads its bed again at the next check. */
    private NestComfort.Read bedRead;
    public NestComfort.Read bedRead() { return bedRead; }
    /** The last bed it looked over on lying down, and whether it refused it then (NestComfort.settle). Not saved. */
    private record BedLook(BlockPos bed, int grade, long tick, int delay, boolean refused) {}
    private BedLook bedLook;
    /** A look this recent is not repeated when it lies down again (woken and back, a nap after the night). */
    private static final int BED_LOOK_MEMORY = 6000;
    /** The sleep ends at this very tick because something real ended it; [sleep] end names it. */
    private void wakeNow(String cause) { wakeAt = sleepTicks; wakeCause = cause; }
    void beginConsumption() {
        resetSleep();
        if (!garbage.rummaging() && task != Task.RAID) task = Task.NONE;
    }
    void beginDrugSleep() { task=Task.SLEEP;resetSleep(); }
    /** A wild predator has landed on its covered sleeping branch. Life owns the sleep and its usual wake causes. */
    public void roost() { targetBlock = null; task = Task.SLEEP; resetSleep(); }
    boolean beginDoseMeal(ItemStack one, UUID player, boolean returnBottle) {
        return meal.beginDose(one, player, returnBottle);
    }
    void deferHomeMaintenance() { homeWait = 200; }
    public void seekHomeNow() { homeWait = 0; }

    /** Read the live final walk (or the sleep it handed off to) only on the resident's occupied bedding. */
    public float boardingDistance(BlockPos bed) {
        if (bed == null) return NestLayout.INACTIVE;
        if (goingToSleep()) return NestLayout.SETTLED;
        var ground = entity.getNavigation() instanceof YukkuriGroundNavigation nav ? nav : null;
        boolean homeStep = task == Task.HOME && bed.equals(targetBlock) && ground != null && ground.walking();
        var walk = approach.walkingStand(entity);
        if (!homeStep && walk == null) return NestLayout.INACTIVE;
        var stand = FamilyNest.restPosition(entity, bed);
        if (stand == null) return NestLayout.INACTIVE;
        if (homeStep && Double.isFinite(ground.way(stand))
                || walk != null && walk.distanceToSqr(stand) < SurfaceApproach.ARRIVAL * SurfaceApproach.ARRIVAL)
            return (float)entity.distanceToSqr(stand.x, entity.getY(), stand.z);
        return NestLayout.INACTIVE;
    }

    /** Its free spot in this bed of its own ({@link FamilyNest#restPosition}). */
    public Vec3 bedSpot(BlockPos bed, CareBlockEntity care) { return bedSpot.in(bed, care); }

    void finishMeal() {
        if (task == Task.RAID) denRaid.mealFinished();
        else finishConsumption();
    }
    void finishConsumption() { resetDishGuardState(); task = Task.NONE; planWait = 20; }
    public TemperatureLife temperature() { return temperature; }
    public YukkuriPersonality personality() { return personality; }
    public int pickiness() { return Math.round(pickiness); }
    public void setPickiness(int value) {
        int before = pickiness();
        pickiness = Math.clamp(value, 0, 100);
        GameplayLog.limited(entity, "meal", "taste.set", 200, "taste set pickiness={} -> {}", () -> new Object[]{before, pickiness()});
    }
    public void adjustPickiness(int delta) { setPickiness(pickiness() + delta); }
    public float nutrition() { return nutrition; }
    /** Food burned beside the metabolism (a kotatsu's heat and its stew). */
    public void burnNutrition(float amount) {
        float before = nutrition; nutrition = Math.max(0, nutrition - amount);
        nutritionBoundary(before, "kotatsu");
    }
    public double kotatsuDeficit() { return temperature.kotatsuDeficit(); }
    public boolean coldNow() { return temperature.cold(); }
    public double feltTemperature() { return temperature.felt(); }
    public boolean spendNutrition(float amount) {
        if(!Float.isFinite(amount)||amount<0||nutrition<amount)return false;
        float before = nutrition; nutrition-=amount; nutritionBoundary(before, "spent"); return true;
    }
    private static int nutritionBand(float value) { return value <= 0 ? 0 : value < 10 ? 1 : value < 30 ? 2 : 3; }
    private void nutritionBoundary(float before, String cause) {
        if (nutritionBand(before) == nutritionBand(nutrition)) return;
        GameplayLog.limited(entity, "needs", "nutrition." + nutritionBand(nutrition), 200,
                "nutrition threshold before={} after={} cause={} lifeTask={} mealTicks={} energy={}",
                before, nutrition, cause, task, mealTicks(), energy);
    }
    public float energy() { return energy; }
    /** Tired past the warn line (energy below 40) or overheated: the two states a friend answers by coming to stand beside it. */
    public boolean faltering() { return energy < 40 || temperature.hot(); }
    public boolean spendEnergy(float amount) {
        if(!Float.isFinite(amount)||amount<0||energy<amount)return false;energy-=amount;return true;
    }
    public void applyEnvironment(int extraWetness,int hygieneLoss,int energyCost) {
        wetness=Math.clamp(wetness+extraWetness,0,100);hygiene=Math.max(0,hygiene-hygieneLoss);energy=Math.max(0,energy-energyCost);
    }
    /** Controlled write used by the status registry (scenarios, commands); everything else reacts to the new value through the ordinary logic. */
    public boolean setNeed(String need, float value) {
        if (!Float.isFinite(value)) return false;
        float v = Math.clamp(value, 0, 100);
        switch (need) {
            case "nutrition" -> nutrition = v;
            case "energy" -> energy = v;
            case "hygiene" -> hygiene = v;
            case "bladder", "bowel" -> toiletNeeds.bowel = v;
            case "urine" -> toiletNeeds.urine = v;
            case "wetness" -> wetness = v;
            case "dryness" -> dryness = v;
            default -> { return false; }
        }
        return true;
    }
    public float hygiene() { return hygiene; }
    public float bowel() { return toiletNeeds.bowel; }
    public float urine() { return toiletNeeds.urine; }
    /** The hunger anyone can read off the body (its warning tell), not the meter itself. */
    public boolean looksHungry() { return (needWarnings(0).mask() & NeedWarnings.Need.HUNGER.bit()) != 0; }
    public NeedWarnings needWarnings(int alreadyTold) {
        return NeedWarnings.sample(urine(), bowel(), dryness, energy, nutrition, temperature.felt(),
                temperature.coldLimit(), temperature.hotLimit(), entity.family().inBreedingPeriod(), alreadyTold);
    }
    public ToiletNeeds.Kind leadingToiletNeed() {
        return toiletNeeds.leading(available(ToiletNeeds.Kind.STOOL));
    }
    public float toiletPressure() { return wrappedUp() ? 0 : toiletNeeds.pressure(leadingToiletNeed()); }
    // ==== wrapped too long (docs/features/care-and-life.md, 裹久了便秘) ====
    /** A closed leaf swaddle or a cloth swaddle: it cannot get to relieving itself; someone has to take the wrap off. */
    public boolean wrappedUp() { return entity.leafSwaddle().wrapped() || entity.pet().care().swaddled(); }
    /** Stuck from being wrapped too long; it lasts until the held stool leaves the unwrapped body. */
    public boolean wrapStuck() { return wrapStrain.stuck(); }
    /** How far a stuck body has rounded out, 0..1. */
    public float wrapSwelling() { return wrapStrain.swelling(); }
    /** It has something to say: wrapped with a load past what its character waits for, or already stuck in the wrap. */
    public boolean wrapAsking() {
        return wrappedUp() && (wrapStrain.stuck()
                || Math.max(toiletNeeds.bowel, toiletNeeds.urine) >= WrapStrain.askAt(personality.temperament()));
    }
    /** Toughness of this body's own making: strong, slow to tire and self-controlled hold out longer. */
    public double constitution() {
        return entity.profile().traits().might() / entity.profile().traits().fatigue() * (.9 + personality.selfControl() / 500.0);
    }
    /** A new leaf or cloth wrap starts with no held-over strain. */
    public void beginWrap() { wrapStrain.beginWrap(); }
    /** Ends constipation when the child was already empty and not dry-constipated after care. */
    public void releaseEmptyWrap() { if (toiletNeeds.bowel < WrapStrain.EMPTY && !dryConstipated()) wrapStrain.released(); }
    /** Someone unwrapped it to take it to its place: it goes now, on the ground there if there is nothing better. */
    public void takeToToilet() { takenToToiletUntil = level().getGameTime() + 600; replanNow(); }
    private boolean takenToToilet() { return level().getGameTime() < takenToToiletUntil; }
    public boolean goingToToilet() { return task == Task.TOILET || task == Task.GROUND_TOILET; }

    private void wrapTick() {
        if (ageTicks % 20 != 0) return;
        boolean wrapped = wrappedUp(), before = wrapStrain.stuck();
        if (wrapped) wrapStrain.wrapped(toiletNeeds.bowel, constitution(), 20);
        else wrapStrain.open(20);
        if (!before && wrapStrain.stuck())
            GameplayLog.event(entity, "needs", "wrap stuck bowel={} constitution={}", toiletNeeds.bowel, constitution());
        if (!wrapped) wrapUnanswered = 0;
        if (!wrapped && wrapStrain.stuck()) {
            if (toiletNeeds.bowel < WrapStrain.EMPTY && !dryConstipated() && !entity.leafSwaddle().caringParentActive()) {
                wrapStrain.released();
                wrapUnanswered = 0;
                GameplayLog.event(entity, "needs", "wrap let go bowel={}", toiletNeeds.bowel);
            } else letGo();
        }
        if (entity.leafSwaddle().caringParentActive()) wrapUnanswered = 0;
        boolean awake = !isSleeping() && !entity.isPanicking();
        if (wrapped && awake && toiletNeeds.urine >= 100) {
            // Nobody came: a full bladder wets the wrap through the shared leak reaction (no ground puddle, no bare flow).
            float released = dischargeUrine(toiletNeeds.urine);
            relievedUrine();
            changeHygiene(-10);
            entity.mind().wetWrap(released);
            GameplayLog.event(entity, "needs", "wrap wet caught_by={} amount={} hygiene={}",
                    entity.pet().care().swaddled() ? "cloth" : "leaf", released, hygiene);
        }
        if (wrapStrain.stuck()) {
            entity.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 0, false, false, true));
            entity.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 0, false, false, true));
            if (ageTicks % 600 == 0) spendEnergy(1);
        }
        if (wrapCallWait > 0) { wrapCallWait -= 20; return; }
        if (!awake) return;
        // A pet in cloth asks its nearby owner via its request card; everyone else calls out through shared hearing.
        boolean inCloth = entity.pet().care().swaddled();
        boolean ownerListening = inCloth && entity.pet().care().requests().ownerListening();
        boolean calls = wrapAsking() && !inCloth || wrapStrain.stuck() && !ownerListening;
        if (!calls) return;
        if (!Performances.play(entity, wrapStrain.stuck() ? "sad.wrap_stuck" : "sad.need_care",
                Facts.of(wrapStrain.stuck() ? "wrap_stuck" : "wrap_ask"))) {
            wrapCallWait = 100;
            return;
        }
        int heard = inCloth ? (ownerListening ? 1 : 0)
                : entity.family().wrapCall(wrapStrain.stuck(), WrapStrain.callVolume(personality.temperament(), wrapStrain.stuck()));
        wrapUnanswered = heard > 0 ? 0 : Math.min(6, wrapUnanswered + 1);
        wrapCallWait = WrapStrain.askEvery(personality.temperament(), wrapStrain.stuck(), wrapUnanswered);
        GameplayLog.event(entity, "needs", "wrap call stuck={} bowel={} urine={} askAt={} unanswered={}", wrapStrain.stuck(),
                toiletNeeds.bowel, toiletNeeds.urine, WrapStrain.askAt(personality.temperament()), wrapUnanswered);
    }
    /** Unwrapped and able to: the stool held all that time comes out, and it is well again. */
    private void letGo() {
        boolean canReleaseHere = entity.onGround() && !entity.isPassenger() && !entity.isInWaterOrBubble() && !isSleeping() && mealTicks() <= 0;
        if (!WrapStrain.mayLetGo(wrappedUp(), wrapStrain.stuck(), dryConstipated(), entity.leafSwaddle().caringParentActive(), canReleaseHere)) return;
        if (toiletNeeds.bowel >= WrapStrain.EMPTY) {
            if (!ToiletContact.drop(entity, ToiletContact.anus(entity, 0))) return;
            toiletNeeds.passStool(); personality.relieveFear();
            Performances.play(entity, "joy.toilet_relief", Facts.of("toilet_done"));
        }
        wrapStrain.released();
        GameplayLog.event(entity, "needs", "wrap let go bowel={}", toiletNeeds.bowel);
    }
    /** A newborn's first stool is already stored at birth; only the assisted contact below may retire it. */
    public void primeFirstStool() { toiletNeeds.bowel = Math.max(toiletNeeds.bowel, 12); }
    /** Only the completed newborn-care contact may retire this first bowel load. */
    public boolean completeAssistedFirstToilet(YukkuriEntity parent){
        if (!(entity.level() instanceof ServerLevel) || !entity.childhood().assistedReleaseReady(parent)
                || toiletNeeds.bowel < 10 || !entity.isAlive() || entity.isPanicking() || entity.isOnFire()
                || entity.isInWaterOrBubble() || isSleeping() || mealTicks() > 0) return false;
        var rear = ToiletContact.anus(entity, 0);
        if (rear == null) return false;
        if (!ToiletContact.drop(entity, rear)) return false;
        toiletNeeds.passStool(); personality().relieveFear(); wrapStrain.released();
        Performances.play(entity, "joy.toilet_relief", Facts.of("toilet_done"));
        return true;
    }
    /** Leaf swaddle (family/LeafSwaddle): one load goes into the closed wrap, with the same bowel and hygiene cost as a leak. */
    public void releaseIntoWrap() { leaked(); }
    /** Leaf swaddle care: after the parent's verified rear contact the opened child releases any ready stool and/or urine. */
    public boolean assistedRelease() {
        if (!(entity.level() instanceof ServerLevel) || !entity.isAlive() || entity.isPanicking() || entity.isOnFire()
                || entity.isInWaterOrBubble() || isSleeping() || mealTicks() > 0 || wrappedUp()) return false;
        boolean didStool = false, didUrine = false;
        if (toiletNeeds.bowel >= WrapStrain.EMPTY && !dryConstipated() && ToiletContact.drop(entity, ToiletContact.anus(entity, 0))) {
            toiletNeeds.passStool(); wrapStrain.released(); didStool = true;
        }
        if (toiletNeeds.urine >= WrapStrain.URINE_ASSIST && ToiletContact.urinate(entity, entity.blockPosition(), true, false)) {
            toiletNeeds.dischargeUrine(toiletNeeds.urine); relievedUrine(); didUrine = true;
        }
        if (!didStool && !didUrine) return false;
        if (toiletNeeds.bowel < WrapStrain.EMPTY && !dryConstipated()) wrapStrain.released();
        personality.relieveFear();
        Performances.play(entity, "joy.toilet_relief", Facts.of("toilet_done"));
        return true;
    }
    /**
     * Afloat (aquatic/BoatToilet): the body strains over the water and the stool leaves its rear at {@code at} with {@code velocity}
     * (blocks per tick); the same load and relief as a ground toilet. The flying item, or null when nothing left the body.
     */
    public ItemEntity relieveOutboard(Vec3 at, Vec3 velocity) {
        if (!(entity.level() instanceof ServerLevel) || toiletNeeds.bowel < 10 || dryConstipated() || !entity.isAlive() || isSleeping() || mealTicks() > 0) return null;
        var stool = ToiletContact.launch(entity, at, velocity);
        if (stool == null) return null;
        float before = toiletNeeds.bowel;
        toiletNeeds.passStool(); personality.relieveFear(); wrapStrain.released();
        Performances.play(entity, "joy.toilet_relief", Facts.of("toilet_done_boat"));
        GameplayLog.event(entity, "needs", "relieved source=boat at={} bladder={} -> {}", GameplayLog.at(at), before, toiletNeeds.bowel);
        return stool;
    }
    /** A real cleaning or soiling of the body surface, bounded like every other hygiene change. */
    public void changeHygiene(float delta) { if (Float.isFinite(delta)) hygiene = Math.clamp(hygiene + delta, 0, 100); }
    public float wetness() { return wetness; }
    /** A dry brush takes the wet off the coat (the plant brush): no water left and a little cleaner. */
    public void cleanDry() { wetness = 0; hygiene = Math.min(100, hygiene + 5); }
    public float dryness(){return dryness;}
    void addDryness(float amount) { if (Float.isFinite(amount) && amount > 0) dryness = Math.min(100, dryness + amount); }
    /** Stuck: from thirst (drink and exercise help) or from being wrapped too long (unwrap helps). */
    public boolean constipated(){return dryConstipated() || wrapStrain.stuck();}
    public boolean dryConstipated(){return dryness>=70 && exerciseReliefTicks==0;}
    public int exerciseReliefTicks(){return exerciseReliefTicks;}
    /** Exercise helps the young empty their bowel; it does not hydrate or remove stored waste. */
    public void finishExercise(){
        if (!entity.childhood().canExercise()) return;
        spendEnergy(3);
        if(!entity.family().adult())exerciseReliefTicks=1200;
    }
    public int spicyTicks(){ return doses.spicyTicks(); }
    public int sprayDelay(){ return doses.sprayDelay(); }
    public int drugSleep(){ return doses.drugSleep(); }
    public static final float WEAKNESS_WARNING = .20f;
    /** Nutrition under this is starvation: the Weakness effect begins and the body can no longer spring (BodyAbility.frail). */
    public static final float STARVING_NUTRITION = 10;
    /** The starvation-weak state: the one the Weakness effect and Slowness below follow, and the one BodyAbility.frail reads. */
    public boolean starving() { return nutrition < STARVING_NUTRITION; }
    /** Existing urgent-need bands contribute together. An active harmful effect alone exceeds basket resistance. */
    public float weakness() {
        for (var effect : entity.getActiveEffects()) {
            if (effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) return 1;
        }
        var body = entity.body();
        float injury = Math.clamp((.85f - body.healthRatio()) / (.85f - BodyLife.WEAK_HEALTH_RATIO), 0, 1)
                + .20f * body.openWoundSeverity();
        float fatigue = Math.max(0, (25 - energy) / 25);
        float hunger = Math.max(0, (20 - nutrition) / 20);
        float bowel = constipated() ? .35f + .40f * Math.max(0, dryness - 70) / 30 : 0;
        float drugDistress = spicyTicks() > 0 ? .40f : 0;
        return Math.min(1, injury + fatigue + hunger + bowel + drugDistress);
    }
    public void drink(float relief){ doses.drink(relief); }
    public boolean canTakeDose(ItemStack dose){ return doses.canTakeDose(dose); }
    public boolean beginDose(ItemStack one,UUID player,boolean returnBottle){ return doses.beginDose(one, player, returnBottle); }
    public boolean canSpray(){ return doses.canSpray(); }
    /** Waiting for or deep in the spray's drugged sleep: it cannot resist being handled. */
    public boolean sedated(){ return doses.sedated(); }
    /** A keeper's drop-off lets a sedated animal sleep only a little longer in its pen. */
    public void shortenDrugSleep(int ticks){ doses.shortenDrugSleep(ticks); }
    /** The single reading point of emotional load for involuntary release: PetLife.stress today (the unified unease of the mood system plugs in here). */
    public int distress(){ return doses.distress(); } // the shared unease (mind/MindLife), for every individual
    public static final int DISTRESS_LEAK=80;
    /**
     * Sudden fright or extreme distress makes the body let go by itself (komicolle 11518802), adults included.
     * The chance grows with bowel fullness; {@code force} skips the roll (status tool, scenes).
     */
    public boolean involuntaryRelease(String cause, boolean force){ return doses.involuntaryRelease(cause, force); }
    /** Wheat flour powder: filling, but dries the throat. */
    public boolean takeFlour(){ return doses.takeFlour(); }
    private void emotionTick(){ doses.emotionTick(); }
    public boolean spray(){ return doses.spray(); }
    public void poolRinse(){hygiene=Math.min(100,hygiene+15);wetness=Math.min(100,wetness+5);}
    /** Nearest visible, safely reachable open-water block within {@code reach} blocks for rinsing off dirt (null if none). */
    public BlockPos nearestRinseWater(int reach) {
        return entity.isPassenger() ? null : home.nearestDrink(false, reach, io.github.longshou.mcyukkuri.perception.Knowledge.KNOWN_STOCKED);
    }
    /** Safe dry bank stand beside {@code water}, or null if unreachable or unsafe. */
    public BlockPos waterBankStand(BlockPos water) {
        return water == null ? null : home.drinkStand(water);
    }
    /** A step of a juice soak: cleaner, and the marks fade a grade now and then. Orange juice is not water, so it does not wet the body. */
    public void juiceSoakStep(boolean washMarks){hygiene=Math.min(100,hygiene+JuiceTub.HYGIENE_STEP);if(washMarks)entity.status().marks().washed();}
    /** A finished shake throws half the water off the body (project design); returns the wetness before. */
    public float shakeOff(){float before=wetness;wetness=wetness/2;return before;}
    public long ageTicks() { return ageTicks; }
    public GlobalPos home(){ return home.home(); }
    public boolean naturalHome(){ return home.naturalHome(); }
    public boolean hasHumanCareBed(){ return home.hasHumanCareBed(); }
    public ItemStack mouth(){ return meal.mouth(); }
    /** A non-item mouthful taken from a living body or remains. */
    public BodyFood.Bite mouthBodyFood() { return meal.mouthBodyFood(); }
    public boolean hasMouthFood() { return meal.hasMouthFood(); }
    public int mealTicks(){ return meal.mealTicks(); }
    public boolean activeEatingMouth() { return meal.activeEatingMouth(); }
    public UUID swallowGiver() { return meal.swallowGiver(); }
    /** Own task state for meal, expulsion and camp coordination. */
    public BlockPos raidDen() { return task == Task.RAID ? denRaid.den() : null; }
    /** Best visible/smelled raid target score for a hungry band member weighing whether to stay before moving camp. */
    public double perceivedRaidScore() { return denRaid.perceivedRaidScore(); }
    DenRaid raid() { return denRaid; }
    public BanditMath.TargetKind raidTargetKind() { return task == Task.RAID ? denRaid.targetKind() : BanditMath.TargetKind.DEN_PILE; }
    public void interruptRaidForBreakup(String reason, BlockPos site, int avoidTicks) {
        if (site != null) avoidField(site, avoidTicks);
        if (task == Task.RAID) {
            denRaid.breakupEnded(reason);
            stopGoal();
        }
    }
    boolean waitingOnRaid() { return task == Task.RAID && denRaid.waiting(); }
    public String watchMoment() { return denRaid.watchMoment(); }
    public boolean grippingFood() {
        return entity.component(YukkuriComponents.MOUTH).purpose() == MouthOccupancy.Purpose.STALL_FOOD;
    }
    public boolean seesRaid(YukkuriEntity peer, BlockPos site) { return peer.life().denRaid.visibleTo(entity, site); }
    /** The den this raid has just called its band to; a hearer decides to answer through its own raid want. */
    BlockPos rallyCall() { return task == Task.RAID ? denRaid.rallyCall() : null; }
    BanditMath.TargetKind rallyTargetKind() { return task == Task.RAID ? denRaid.targetKind() : BanditMath.TargetKind.DEN_PILE; }
    boolean drivenFromRaid(YukkuriEntity guard) { return task == Task.RAID && denRaid.drivenOff(guard); }
    /** The den's keeper out-puffed this thief: its mouthful lies where it stood and it runs from {@code guard}. */
    public void raidRepelled(UUID guard) {
        if (task == Task.RAID && ((ServerLevel) entity.level()).getEntity(guard) instanceof YukkuriEntity keeper) denRaid.repelled(keeper);
    }
    /** The thief out-puffed its keeper: the escape with the mouthful starts afresh after the stand-off. */
    public void raidHeld() { if (task == Task.RAID) denRaid.held(); }
    /** The stand-off opens: the thief puts the mouthful held in its lips down beside it, so its mouth is free to puff. */
    public void raidStandOff() { if (task == Task.RAID) denRaid.standOff(); }
    /** The stand-off ended without a verdict: the thief takes back the mouthful it put down, if it still lies there. */
    public void raidStandOffEnded() { if (task == Task.RAID) denRaid.standOffEnded(); }
    public String braidMealClip() { return meal.braidClip(); }
    public long braidMealStart() { return meal.braidStart(); }
    public boolean braidHasFood() { return meal.braidHasFood(); }
    public BlockPos braidMealBin() { return meal.braidMealBin(); }
    /** This body is heading for a meal now (a rival at the same portion may have to wait for it). */
    boolean contestsFood() { return task == Task.FOOD; }
    /** The rival's own say whether it stands to contest a portion: a starving body never does, it just takes it (so a hungry-looking body cannot pull it into one). */
    boolean standsToContestFood() { return nutrition >= FoodOrder.STARVING_BELOW; }
    /** The visible loose portion this walk stops at. A braid stand beyond the food still needs passage. */
    public ItemEntity foodAhead(Vec3 heading) {
        if (!contestsFood() || targetFood == null || !targetFood.isAlive() || targetFood.hasPickUpDelay()
                || planWait > 0 || permissionWait > 0 || queueTicks > 0 || mealTicks() > 0) return null;
        var at = targetFood.position();
        if (at.subtract(entity.position()).dot(heading) <= 0
                || foodRoute != null && at.subtract(foodRoute.stand()).dot(heading) < 0) return null;
        return Senses.sees(entity, targetFood, Cue.Need.FOOD) ? targetFood : null;
    }
    public boolean hasAccessory(){ return accessory.hasAccessory(); }
    /** The hat is simply not worn (a young who has none yet): no token, nothing to be returned. */
    public void removeAccessory(){ accessory.removeAccessory("removed"); }
    /** The hat is gone for the stated cause (destroyed, burned, sunk, owner died). */
    public void removeAccessory(String cause){ accessory.removeAccessory(cause); }
    public int socialWait() { return socialWait; }
    public void deferSocial(int ticks) { socialWait = Math.max(socialWait, ticks); }
    /** Recognition by accessory, or past a missing one by intellect alone (headwear.Recognition; kin are no exception). */
    public boolean canRecognize(YukkuriEntity target) { return Recognition.recognizes(entity, target); }
    public boolean needsFood(){ return meal.needsFood(); }
    /** Its belly is full for {@code food}: a treat still goes in where a meal does not. */
    public boolean fed(ItemStack food) { return nutrition > (Sweets.is(food) ? Sweets.FULL : LifeMeal.FULL); }
    private boolean edible(ItemStack food){ return meal.edible(food); }
    public boolean seeksFood(ItemStack food) { return meal.seeksFood(food); }
    boolean seeksFood(ItemStack food, UUID giver) { return meal.seeksFood(food, giver); }
    // ==== food and need checks ====
    public boolean seeksOfferedFood(LivingEntity giver) {
        return seeksOfferedFood(giver.getMainHandItem(), giver) || seeksOfferedFood(giver.getOffhandItem(), giver);
    }
    private boolean seeksOfferedFood(ItemStack food, LivingEntity giver) {
        return FoodTable.feedableTo(food, entity) && meal.seeksFood(food, giver.getUUID());
    }
    /** True when the living entity holds any food this body can eat in either hand. */
    public boolean holdsFoodFor(LivingEntity holder) {
        return holder != null && (FoodTable.feedableTo(holder.getMainHandItem(), entity) || FoodTable.feedableTo(holder.getOffhandItem(), entity));
    }
    public boolean isWeakForHandFeed() { return meal.isWeakForHandFeed(); }
    public boolean beginWeakHandMeal(ItemStack one, UUID fromPlayer) {
        boolean fed = meal.beginWeakHandMeal(one, fromPlayer);
        if (fed && task == Task.FOOD_BEG) endFoodBeg(false);
        return fed;
    }
    /** A free stray with no one's lead sees held food from afar; pets, house bodies and the wild keep the plain reach. */
    public boolean widensFoodNotice() { return entity.status().identity() == Identity.STRAY && entity.getLeashHolder() == null; }
    /** Whether food before its eyes finds this body starved to its limit. */
    public boolean faintForFood() { return HungerFace.starved(nutrition, personality.temperament()); }

    /** How far this body takes a held serving as an invitation now (see {@link HungerDrive#noticeRange}). */
    public double foodNoticeRange() {
        return widensFoodNotice() ? HungerDrive.noticeRange(nutrition, personality.boldness(),
                level().isNight() || level().isRainingAt(entity.blockPosition())) : HungerDrive.PLAIN_NOTICE;
    }
    /**
     * The one warning beat before a stray moves toward or begs at a food holder: it stops, turns to the hand and drools for
     * 10 ticks (bold and hungry) to 40 (timid and fed). True while the beat holds the body. Each player is noticed once per
     * {@value #NOTICE_COOLDOWN} ticks, and never while asleep, chewing or panicking.
     */
    public boolean noticing(Player player) {
        long now = level().getGameTime();
        if (player.getUUID().equals(noticedPlayer) && now < noticeBeatUntil) return true;
        if (player.getUUID().equals(noticedPlayer) && now - noticedAt < NOTICE_COOLDOWN || isSleeping() || mealTicks() > 0 || entity.isPanicking()) return false;
        double drive = (personality.boldness() / 100.0 + 1 - SocialDisposition.ramp(nutrition, 15, LifeMeal.FULL)) / 2;
        int wild = wildAt(player.getUUID());
        int beat = Math.max(wild, 10 + (int) Math.round(30 * (1 - drive)));
        noticedPlayer = player.getUUID();
        noticedAt = now;
        noticeBeatUntil = now + beat;
        if (wild == 0) Performances.play(entity, "body.food_notice_drool", Facts.of(""));
        GameplayLog.limited(entity, "meal", "food_noticed", NOTICE_COOLDOWN, "noticed a held serving player={} distance={} beat={} nutrition={} boldness={}",
                player.getUUID(), entity.distanceTo(player), beat, nutrition, personality.boldness());
        return true;
    }
    /** Food at last: a body starved to its limit shouts and hops where it stands at the first sight of {@code food}, once for the same food.
     *  The ticks it stands there; 0 when this food is no news or the body does not starve. */
    private int wildAt(Object food) {
        if (food.equals(wildFor) || !faintForFood()) return 0;
        wildFor = food;
        return Performances.play(entity, "body.food_notice_drool", Facts.of("").band("starved")) ? YukkuriAction.JOY_JUMP.durationTicks() : 0;
    }
    /** Whether the portion it goes for, or a dish with something in it, is before its eyes now. */
    private boolean seesMealAhead() {
        return targetFood != null ? Senses.sees(entity, targetFood, Cue.Need.FOOD)
                : targetBlock != null && level().getBlockEntity(targetBlock) instanceof CareBlockEntity bowl && bowl.hasFood(this::seeksFood)
                        && Senses.sees(entity, targetBlock, Cue.Need.FOOD);
    }
    public boolean acceptsFood(ItemStack food){ return meal.acceptsFood(food); }
    private boolean readyForFood(){ return meal.readyForFood(); }
    /** Food gathered or offered as a normal meal is for a child that can chew independently. */
    public boolean canEat(){ return meal.canEat(); }
    /** Caring resident feeding: accepts solid food for chewers or mashed portion for dependent babies, consuming one portion on success. */
    public boolean beginCareMeal(ItemStack portion, UUID giver) {
        return entity.family().needsMash() ? meal.beginStaffMeal(portion, giver) : meal.beginMeal(portion, giver, true);
    }
    public boolean beggingAt(LivingEntity person) {
        return task == Task.FOOD_BEG && begPhase == BegPhase.HOLD && person != null && person.getUUID().equals(begPlayer);
    }
    public void endBegFed() { if (task == Task.FOOD_BEG) endFoodBeg(false); }
    public void endBegRefused() { if (task == Task.FOOD_BEG) endFoodBeg(true); }
    public boolean pursuingFoodOnLead() { return task == Task.FOOD && targetFood != null && entity.pet().isPet() && entity.getLeashHolder() != null; }
    /** True while heading toward a specific food this body actually perceives (loose food, a bowl remembered stocked,
     *  food behind a pane, a visible crop, a produce crate, or a visible stocked den); false when searching or checking an unseen bowl. */
    public boolean perceivedFood() {
        return switch (task) {
            case FOOD -> targetFood != null && targetFood.isAlive()
                    || targetBlock != null && entity.component(YukkuriComponents.FIXTURE_BELIEF).believesStocked(targetBlock, Cue.Need.FOOD);
            case FOOD_GLASS -> foodGlassTarget != null && foodGlassTarget.isAlive();
            case CROP -> targetBlock != null;
            case STALL -> stallTheft.active();
            case RAID -> denRaid.perceivesFood();
            default -> false;
        };
    }
    /** Checks mouth capacity and current eating state before a source resource is consumed. */
    public boolean canAcceptBodyFood() { return meal.canAcceptBodyFood(); }
    public boolean canAcceptBodyFood(BodyFood.Bite bite) { return meal.canAcceptBodyFood(bite); }
    /** Starts chewing a body bite. Its nutrition is granted only at the swallow tick. */
    public boolean acceptBodyFood(BodyFood.Bite bite) { return meal.acceptBodyFood(bite); }
    /** A sweet is taken on top of a meal ("second stomach") as long as the pet is not completely full. */
    public boolean canTakeSweet(ItemStack food){ return meal.canTakeSweet(food); }
    public boolean canTakeAnySweet(){ return meal.canTakeAnySweet(); }
    public boolean holdsSweet(LivingEntity holder){ return holder != null && (Sweets.is(holder.getMainHandItem()) || Sweets.is(holder.getOffhandItem())); }
    /** A parent may select this child for a real serving even while ordinary self-feeding is unavailable. */
    public boolean canReceiveCareFood(){ return meal.canReceiveCareFood(); }
    public boolean canReceiveCareFood(ItemStack food){ return meal.canReceiveCareFood(food); }
    public boolean hasUrgentNeed() { return hasUrgentNeedBesidesWet() || soaked(); }
    /** The urgent needs a body cannot answer with a young in its hold. Soaked is none: it heads for a roof with the young it carries. */
    public boolean hasUrgentNeedBesidesWet() { return nutrition < 30 || entity.family().stemFoodUrgent() || bodyNeedUrgent(); }
    /** {@link #hasUrgentNeedBesidesWet} for one who knows she is hungry and is going on anyway. */
    public boolean hasUrgentNeedBesidesFood() { return entity.family().stemFoodUrgent() || bodyNeedUrgent(); }
    /** The specific urgent need preventing ordinary carrying right now, or null if none applies. */
    public String urgentCarryNeedCause(boolean excludeFood) {
        if (!excludeFood && nutrition < 30) return "hunger";
        if (entity.family().stemFoodUrgent()) return "stem_food";
        if (entity.isOnFire()) return "fire";
        if (entity.inHostileWater()) return "water";
        if (toiletPressure() >= 90) return "toilet";
        if (energy < 25) return "energy";
        return null;
    }
    /** Whether the specific urgent need recorded by {@link #urgentCarryNeedCause} still holds. */
    public boolean urgentNeedActive(String cause) {
        return switch (cause) {
            case "hunger" -> nutrition < 30;
            case "stem_food" -> entity.family().stemFoodUrgent();
            case "fire" -> entity.isOnFire();
            case "water" -> entity.inHostileWater();
            case "toilet" -> toiletPressure() >= 90;
            case "energy" -> energy < 25;
            default -> hasUrgentNeedBesidesWet();
        };
    }
    public boolean hasUrgentNonFoodNeed() { return bodyNeedUrgent() || soaked(); }
    private boolean bodyNeedUrgent() { return energy < 25 || toiletPressure() >= 90 || entity.inHostileWater() || entity.isOnFire(); }
    private boolean soaked() { return wetness > 40; }
    /** Thirst at the threshold the daytime plan drinks by (dryness 40 or something spicy in the mouth), and only with a free mouth and a drink really in reach. */
    private boolean mouthFree() { return oral().freeForExternalWork(); }
    private MouthOccupancy oral() { return entity.component(YukkuriComponents.MOUTH); }
    private boolean needsDrink() { return MouthGates.needsDrink(dryness >= THIRST_THRESHOLD || spicyTicks() > 0, mouthFree()); }
    private boolean thirstUrgent() { return needsDrink() && hasDrink(Knowledge.WORTH_A_LOOK); }
    /** Actionable toilet pressure at {@link #hasUrgentNeed()}'s threshold, and only when the daytime toilet plan has somewhere to go, so waking always ends in relief. */
    private boolean toiletUrgent() {
        return toiletPressure() >= 90 && !entity.isPassenger() && !wrappedUp()
                && (dryStand(entity.blockPosition()) && !GroupPits.inCells(GroupPits.avoidedCells(entity), entity.blockPosition())
                || home.nearestToilet(leadingToiletNeed()) != null);
    }
    /** The real need that ends any full life sleep at once (same thresholds the daytime plan uses), or null: a drink in reach, a full
     * toilet pressure with somewhere to go, or an own hungry child awake within the family care range. */
    private String needWakeCause() {
        if (thirstUrgent()) return "thirst";
        if (toiletUrgent()) return "toilet";
        if (hungerCalls()) return "hunger";
        if (entity.family().hasChildAwaitingFeed()) return "child_hungry";
        return null;
    }
    /** Hungry enough to get up for food, with the strength to go for it. */
    private boolean hungerCalls() { return hungryAwake() && !spentHungry(); }
    private boolean hungryAwake() { return nutrition < HungerDrive.wakeLevel(personality.boldness()) && canEat(); }
    /** Energy at which a worn-out hungry body that has lain down gets up again for food. */
    private static final float FOOD_TRIP_ENERGY = 50;
    /**
     * Hungry, but too worn out to go for food (it neither hops a step nor keeps a pace): it has nothing to get up for, sleeps first where
     * it is, and once lying goes on until it has the strength for the way. A hunter goes by its own rest line (PredatorLife#spent); a
     * young one is fed by its parents and stays awake to call them.
     */
    private boolean spentHungry() {
        if (EcologyRoutines.predator(entity)) return entity.predator().spent();
        return hungryAwake() && !entity.childhood().shouldStayWithParents() && energy < (isSleeping() ? FOOD_TRIP_ENERGY : BodyAbility.TIRED_ENERGY);
    }
    /** The one question for whether this body is actively asleep (eyes closed, not entering or mid-stretch). A drugged sleep counts wherever the body is. */
    public boolean isSleeping() { return drugSleep() > 0 || fatigueActive() || (task == Task.SLEEP || foundCover.sleeping()) && sleepTicks >= 20 && wakeAt == 0 || entity.house().sleeping(); }
    /** True whenever this body holds any sleep task (entering, asleep, finishing its wake stretch, or drugged sleep). */
    public boolean inSleepTask() { return drugSleep() > 0 || fatigueActive() || task == Task.SLEEP || foundCover.sleeping() || entity.house().sleeping() || entity.house().enteringSleep(); }
    /** Lying down to sleep or already asleep (the settling steps of the sleep task count). */
    public boolean goingToSleep() { return (task == Task.SLEEP || foundCover.sleeping()) && wakeAt == 0 || isSleeping(); }
    public boolean outingResting() { return outingRest; }
    public void wakeForStemFood() {
        if (drugSleep()>0) return;
        if (fatigueActive()) stopFatigueRest("stem_food");
        if (task==Task.SLEEP) stopGoal();
        planWait=0;
    }
    /** The house goal owns the physical entry and waking sequence; only real grounded rest restores energy. */
    public void restInHouse() {
        if (!entity.level().isClientSide && entity.house().sleeping() && !entity.isPanicking()
                && !entity.inHostileWater() && !entity.isOnFire() && mealTicks() == 0) energy = Math.min(100, energy + .5f);
    }
    /** Grounded recovery between short hops (e.g. catching breath in rain before hopping to cover), reusing the fatigue-rest rate. */
    public void recoverBreath(float amount) {
        if (!entity.level().isClientSide && entity.onGround() && !entity.isPanicking()
                && !entity.inHostileWater() && !entity.isOnFire() && mealTicks() == 0) energy = Math.min(100, energy + amount);
    }
    public void wakeInHat() {
        if (!wakeableByVoice()) return;
        wakeUnified(SleepWakeMath.WakeCause.ENVIRONMENT, "lifted_from_hat", null, false, 0, false);
    }
    public boolean wantsCrawl() {
        return task == Task.FOOD && mealTicks() == 0 && targetFood != null && targetFood.isAlive()
                && entity.distanceToSqr(targetFood) < 1;
    }
    // ==== tick and body care ====
    public String activity() {
        if (fatigueActive()) return Behaviors.SLEEP;
        if (guardingDish()) return Behaviors.FUME;
        if (!braidMealClip().isEmpty()) return braidMealClip();
        if (garbage.rummaging()) return Behaviors.BIN_NOSE_IN;
        if (mealTicks() > 0) {
            int swallowAt = meal.swallowTick();
            if (mealTicks() >= swallowAt + LifeMeal.SWALLOW_TICKS) return meal.afterActivity();
            if (meal.preparedMeal()) return Behaviors.RECEIVE_MASH;
            if (mealTicks() < LifeMeal.TAKE_TICKS) return Behaviors.TAKE_FOOD;
            return mealTicks() < swallowAt ? meal.chewActivity() : Behaviors.SWALLOW;
        }
        if (oral().isDown() && (takingFromDish() || task == Task.FOOD && targetFood != null)) return Behaviors.TAKE_FOOD;
        if (task == Task.SLEEP) return sleepTicks < 20 ? Behaviors.SLEEP_ENTER : wakeAt > 0 ? Behaviors.WAKE : Behaviors.SLEEP;
        if (task == Task.FOOD && (planWait > 0 || permissionWait > 0) || queueTicks > 0 && targetBlock != null && targetFood == null
                && (task == Task.FOOD || task == Task.DRINK)) return Behaviors.WAIT;
        return switch (task) { case FOOD, FOOD_GLASS, CROP -> Behaviors.SEEK_FOOD;
            case FOOD_BEG -> begPhase == BegPhase.GIVE_UP ? Behaviors.FORAGE_BEG_GIVEUP
                    : begStance == HungryBeg.Stance.TIMID ? Behaviors.FORAGE_BEG_TIMID
                    : begStance == HungryBeg.Stance.WEARY ? Behaviors.FORAGE_BEG_WEARY
                    : Behaviors.FORAGE_BEG;
            case WINTER_FOOD -> Behaviors.SHELTER_STOCK; case HOME, CLAIM_BED -> Behaviors.RETURN_HOME; case TOILET -> toiletTicks > 0
                ? Behaviors.TOILET : Behaviors.SEEK_TOILET;
            case GROUND_TOILET -> toiletTicks > 0 ? toiletAccident ? Behaviors.TOILET_ACCIDENT : Behaviors.GROUND_TOILET : Behaviors.SEEK_TOILET;
            case DRINK -> drinkTicks>0?Behaviors.DRINK:Behaviors.SEEK_WATER; case TEMPERATURE -> temperature.activity();
            case GARBAGE -> garbage.activity(); case STALL -> stallTheft.activity(); case RAID -> denRaid.activity();
            case LEAK_CARE -> Behaviors.NUZZLE;
            default -> Behaviors.IDLE; };
    }
    public FoundShelter foundCover() { return foundCover; }
    public ShelterBlockEntity foundShelter() { return foundCover.inside(); }
    public boolean leadingToFoundShelter(YukkuriEntity child) { return foundCover.leads(child); }
    public boolean usingFoundCover() { return foundCover.active(); }
    boolean restingInFoundCover() { return foundCover.resting(); }
    public boolean restingInPlainGap() { return foundCover.restingInPlainGap(); }
    public boolean restingInPlainGapAt(BlockPos pos) { return foundCover.restingInPlainGapAt(pos); }
    public boolean paperCoverFits() { return foundCover.paperCoverFits(); }
    public boolean usingPaperBedding(BlockPos pos) { return foundCover.usingPaperAt(pos); }
    boolean usingPaperCoverAt(BlockPos pos) { return hasPaperCover() && foundCover.restingInPlainGapAt(pos); }
    public boolean holdingPaperCover() { return !paperCover.isEmpty(); }
    public int paperCoverCount() {
        int count = 0;
        for (var stack : paperCover) count += stack.getCount();
        return count;
    }
    public int paperCoverSheets() { return entity.family().adult() ? 3 : entity.family().subadult() ? 2 : 1; }
    public boolean hasPaperCover() { return !paperCover.isEmpty() && paperCoverCount() >= paperCoverSheets(); }
    public int paperCoverWearBits() { return hasPaperCover() ? PAPER_COVER_WEAR_BIT : 0; }
    public boolean canAcceptPaperCover() { return paperCover.isEmpty() && keepsPaperCover(); }
    public boolean acceptPaperCover(List<ItemStack> sheets) {
        if (sheets.stream().mapToInt(ItemStack::getCount).sum() != paperCoverSheets() || !canAcceptPaperCover()) return false;
        paperCover.addAll(sheets);
        entity.syncWear();
        return true;
    }
    public ListTag paperCoverItems() {
        var items = new ListTag();
        for (var stack : paperCover) items.add(stack.save(entity.registryAccess()));
        return items;
    }
    public void clearPaperCoverForRemains() {
        paperCover.clear();
        entity.syncWear();
    }
    public boolean releasePaperCover(String reason) {
        if (paperCover.isEmpty()) return true;
        var at = entity.position().add(0, .02, 0);
        var drops = new ArrayList<UUID>();
        int before = paperCoverCount();
        PaperSheets.release(paperCover, stack -> {
            var drop = ItemContact.release(entity, stack, at, Vec3.ZERO);
            if (drop == null) return false;
            drops.add(drop.getUUID());
            return true;
        });
        if (!drops.isEmpty()) {
            entity.syncWear();
            GameplayLog.event(entity, "habitat", "paper cover drop item={} count={} reason={} drop={}",
                    Items.PAPER, before - paperCoverCount(), reason, drops.size() == 1 ? drops.getFirst() : drops);
        }
        return paperCover.isEmpty();
    }
    private boolean keepsPaperCover() {
        return entity.isAlive() && !entity.isRemoved()
                && !entity.isPanicking() && !entity.isOnFire() && !entity.isInWaterOrBubble()
                && !rainOnBody() && wetness < 50
                && !entity.isCommandPlaying() && !entity.operations().active() && !entity.pet().busy()
                && mealTicks() == 0 && drinkTicks == 0 && toiletTicks == 0
                && FoundShelter.canWearPaperCover(entity)
                && foundCover.restingInPlainGapAt(entity.blockPosition()) && foundCover.paperCoverFits();
    }
    boolean coldPaperSleepAllowed() {
        return usingPaperCoverAt(entity.blockPosition()) && !temperature.hot();
    }
    public boolean targetingFoundShelter(BlockPos pos) { return foundCover.targeting(pos); }
    public boolean leavingFoundShelter() { return foundCover.exiting(); }
    public boolean usingGarbage(BlockPos pos) { return garbage.targeting(pos); }
    public boolean ownsStreetCover(BlockPos pos) { return foundCover.ownsStreetCover(pos); }
    public long yieldFoundShelter(BlockPos pos) { return foundCover.yield(pos); }
    public void foundShelterRemoved(BlockPos pos, boolean wet) {
        foundCover.removed(pos, wet);
    }
    /** The one rain judgement of land and water bodies alike: wet past what this personality bears (timid and clever early, bold once soaked). */
    public boolean wetPastTolerance() {
        return wetness >= RainShelter.tolerance(personality.boldness(), personality.intelligence());
    }
    /** Wetness gained per second from rain reaching the skin (0 while wearing a raincoat). */
    public float rainWetGain() {
        return entity.pet().care().raincoated() ? 0f : entity.subspecies().waterGain(3);
    }
    /** The one shared question for every body: does rain fall on this body's skin (whole footprint, hat height, leaking shelter; blocked by a raincoat)? */
    public boolean rainOnBody() {
        return rainWetGain() > 0f && Sky.rainOn(entity);
    }

    ServerLevel level() { return (ServerLevel)entity.level(); }
    /** Rain or leaks softening the skin: attrition, not an attack and not drowning (a bite of the death record said "drown" for it). */
    public static final ResourceKey<DamageType> SOAKING =
            ResourceKey.create(Registries.DAMAGE_TYPE, MCYukkuri.id("soaking"));
    public static boolean isSoaking(DamageSource source) { return source.typeHolder().is(SOAKING); }
    /** Damage that comes from being in water (drowning, soaking): it only takes health, it never interrupts, startles or pushes anything. */
    public static boolean isWaterDamage(DamageSource source) { return source.is(DamageTypeTags.IS_DROWNING); }
    private DamageSource soaking() {
        return new DamageSource(entity.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(SOAKING));
    }
    private int restThreshold() { return entity.family().needsMash() ? 65 : 35; }
    private int restInterval() { return entity.family().needsMash() ? 200 : 1200; }
    /** Tired enough, or it is its rest time: sleep, not some other pastime, is what it wants next. */
    public boolean drowsy() { return energy <= restThreshold() || restTime(); }
    public boolean isRestTime() { return restTime(); }
    public boolean restTime() { return sleepTime() || RareForms.summerDormant(entity); }
    /** True when this body is owned, in a shop, pending staff, or kept in a human-placed bed (unconditionally people's hours). */
    public boolean keepsPeopleHours() {
        var custody = Custody.view(entity);
        return entity.pet().isPet() || custody.role() == Custody.Role.STOCK || Custody.humanKept(entity);
    }
    /** Shared activity clock shift in [0, 1]: 0 = wild dusk/night, 1 = people's daytime hours (no trust scaling). */
    public double predatorClockShift() {
        if (entity.profile().ecology() != SpeciesProfile.Ecology.PREDATOR) return 0.0;
        if (!predatorClockInit && !entity.level().isClientSide) {
            predatorClockShift = ActivityClock.predatorTarget(keepsPeopleHours());
            predatorClockInit = true;
        }
        return predatorClockShift;
    }
    private void tickPredatorClock() {
        if (entity.profile().ecology() != SpeciesProfile.Ecology.PREDATOR) return;
        boolean kept = keepsPeopleHours();
        if (!predatorClockInit) {
            predatorClockShift = ActivityClock.predatorTarget(kept);
            predatorClockInit = true;
            return;
        }
        double before = predatorClockShift;
        predatorClockShift = ActivityClock.stepClockShift(before, kept, personality.selfControl(), personality.attachment());
        if (before != predatorClockShift && (before == 0.0 || before == 1.0 || predatorClockShift == 0.0 || predatorClockShift == 1.0)) {
            GameplayLog.event(entity, "life", "predator clock shift kept={} value={} -> {} transitionTicks={}",
                    kept, before, predatorClockShift, ActivityClock.transitionTicks(kept, personality.selfControl(), personality.attachment()));
        }
    }
    private boolean sleepTime() {
        return ActivityClock.restTime(entity.profile().ecology(), level().isNight(), level().getDayTime(), predatorClockShift());
    }
    /** A full sleep lasts through the sleep time, except away from home: that one is light and ends with one stretch. */
    private boolean sleepsOn() { return sleepTime() && !DomainHooks.away(entity); }
    /** True while it is this body's own night/day sleep window (used to keep fed bodies from waking resting nest-mates). */
    public boolean inSleepTime() { return sleepTime(); }

    public void tick() {
        if (entity.level().isClientSide || !entity.isAlive()) return;
        // Body contact with water hurts every species, even with AI disabled.
        // The soak timer only clears after 40 continuous dry ticks, so the dry ticks of a climb cannot cancel drowning damage.
        // A scene start hold (SceneHold) freezes the soak clock too, so the body leaves the countdown with the health it was summoned with.
        if (SceneHold.held(entity)) { /* clock and damage wait for the release */ }
        else if (entity.profile().amphibious()) { dryTicks = 0; immersionTicks = 0; }
        else if (!entity.isInWaterOrBubble()) { if (++dryTicks >= DRY_RESET_TICKS) immersionTicks = 0; }
        else {
            dryTicks = 0;
            if (++immersionTicks >= immersionInterval()) {
                immersionTicks = 0;
                entity.hurt(level().damageSources().drown(), 1);
            }
        }
        if (!entity.isAlive()) return;
        tickGroggy();
        tickSleepAlert();
        tickSleepApproach();
        accessory.tick();
        tickWash();
        denRaid.look();
        foundCover.look();
        if (!paperCover.isEmpty() && (!hasPaperCover() || !keepsPaperCover())) releasePaperCover("state_changed");
        var mouth = entity.component(YukkuriComponents.MOUTH);
        if (mouth.purpose() == MouthOccupancy.Purpose.PAPER && !foundCover.carryingPaper()) {
            mouth.releaseItems(MouthOccupancy.Purpose.PAPER, 20);
        }
        // A child or homeless body that ran off with a mouthful eats or sets it down once safe again.
        if (meal.ranOffWithMouthful()) {
            var trip = entity.forageTrip();
            if (trip == null || trip.carried() == 0) meal.clearRanOffWithMouthful();
            else if (trip.phase() == io.github.longshou.mcyukkuri.settlement.ForageTrip.Phase.NONE
                    && task != Task.FOOD_BEG
                    && (!entity.family().adult() || entity.habitat().shelter() == null)
                    && !entity.isPanicking() && !entity.status().reactions().threat().responding()
                    && entity.onGround() && mealTicks() == 0 && !isSleeping()) {
                meal.clearRanOffWithMouthful();
                if (!beginCarriedMeal(MouthOccupancy.Purpose.FORAGE))
                    mouth.releaseItems(MouthOccupancy.Purpose.FORAGE, 20);
            }
        }
        // A stiff body is inert, so nutrition, water, energy, wetness and age wait; the temperature layer alone runs on (it ignores a held or NoAI body).
        if (entity.inert()) { temperature.tick(); return; }
        garbage.look();
        entity.wintering().look();
        entity.homeTerritory().look();
        entity.homeClaim().look();
        ageTicks++;
        personality.tick();
        tickPredatorClock();
        if(exerciseReliefTicks>0)exerciseReliefTicks--;
        wrapTick();
        if (socialWait > 0) socialWait--;
        if (restWait > 0) restWait--;
        if (planWait > (task == Task.FOOD && entity.hasDelayedLine() ? 1 : 0)) planWait--; // a contest winner claims its portion first
        if (homeWait > 0) homeWait--;
        doses.tickSpice();
        emotionTick();
        if (++metabolismTicks >= Math.max(20, YukkuriConfig.HUNGER_INTERVAL.get() * entity.profile().hungerIntervalMultiplier())) {
            float before = nutrition;
            metabolismTicks = 0; nutrition = Math.max(0, nutrition - HungerDrive.burn(isSleeping(), nutritionDemand()));
            nutritionBoundary(before, "metabolism");
        }
        // An actively growing stem draws from the body itself whenever nutrition runs out.
        if (nutrition > 0 || entity.family().growingStem()) starvingTicks = 0;
        else if (++starvingTicks >= Math.max(1200, YukkuriConfig.HUNGER_INTERVAL.get()*5)) {
            starvingTicks=0;
            float before=entity.getHealth();
            boolean accepted=entity.hurt(level().damageSources().starve(),1);
            if (accepted) {
                personality.experienced(Trait.INTELLIGENCE, -1, "starvation");
                personality.experienced(Trait.FRIENDLINESS, -1, "starvation");
            }
            GameplayLog.event(entity,"needs","starvation damage accepted={} health={} -> {}",accepted,before,entity.getHealth());
        }
        if (ageTicks % 20 == 0) {
            if (nutrition >= 45 || nutrition >= 36 && !entity.family().needsMash())
                entity.clearSpeechMatter("hungry");
            if(starving())entity.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,40,0,false,false,true));
            boolean slow = starving() || energy <= 25 && !BodyAbility.runsOnAdrenaline(entity) || dryness >= SEVERE_THIRST;
            if(slow)entity.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,40,1,false,false,true));
            if(slow != observedNeedSlowness) {
                observedNeedSlowness = slow;
                GameplayLog.event(entity,"needs","slowness renewal={} nutrition={} energy={} effect={}",slow,nutrition,energy,entity.getEffect(MobEffects.MOVEMENT_SLOWDOWN));
            }
        }
        if (entity.profile().amphibious() && entity.isInWaterOrBubble()) {
            thirstTicks = 0;
            dryness = 0;
        } else if (!isSleeping() && ++thirstTicks >= (entity.family().adult() ? THIRST_INTERVAL : THIRST_INTERVAL * 2)) {
            thirstTicks = 0; addDryness(1); toiletNeeds.awakeInterval();
            if (dryness == 40 || dryness == SEVERE_THIRST) GameplayLog.event(entity,"needs","thirst baseline dryness={} threshold={}",dryness,dryness >= SEVERE_THIRST ? "severe" : "drink");
        }
        if(energy > 25)napReady=false;
        else if(napCooldown > 0) { if(!isSleeping()) napCooldown--; }
        else if(!isSleeping() && !napReady && entity.getRandom().nextInt(300)==0)napReady=true;
        if (++energyTicks >= Math.max(20,
                Math.round(YukkuriConfig.ENERGY_INTERVAL.get() / ((entity.family().needsMash() ? 2f : 1f) * entity.conditions().effects().energyDrain())))) { energyTicks = 0; if (!isSleeping()) energy = Math.max(0, energy - entity.species().drain()); }
        if (++hygieneTicks >= YukkuriConfig.HYGIENE_INTERVAL.get()) { hygieneTicks = 0; hygiene = Math.max(0, hygiene - 1); }
        if (ageTicks % 20 == 0) {
            if (entity.profile().amphibious()) {
                wetness = 0;
            } else {
                if (entity.isInWaterOrBubble()) wetness = Math.min(100, wetness + entity.subspecies().waterGain(8));
                else if (rainOnBody()) wetness = Math.min(100, wetness + rainWetGain());
                else wetness = Math.max(0, wetness - 3);
                if (!entity.isInWaterOrBubble() && wetness >= YukkuriConfig.WET_DAMAGE_THRESHOLD.get() && ageTicks % 100 == 0) {
                    float before = entity.getHealth();
                    boolean accepted = entity.hurt(soaking(), 1);
                    GameplayLog.event(entity,"needs","soaking damage wetness={} aquatic={} accepted={} health={} -> {}",wetness,entity.profile().aquatic(),accepted,before,entity.getHealth());
                }
            }
        }
        temperature.tick();
        if (carrierColdWakeAt != Long.MIN_VALUE && (!entity.isPassenger() || !temperature.cold()))
            carrierColdWakeAt = Long.MIN_VALUE;
        if (!entity.isAlive() || entity.inert()) return;
        if(inSleepTask() && (entity.isPanicking() || entity.isOnFire() || entity.inHostileWater()
                || rainOnBody() && !SleepWakeMath.carrierRainSleepAllowed(carrierRest, fatigueActive(), energy)
                || temperature.unsafeSleep() && !coldPaperSleepAllowed()
                        && !SleepWakeMath.carrierTempSleepAllowed(carrierRest, fatigueActive(), energy, temperature.curlingCold() || temperature.hot()))) wakeForDanger("environment");
        if (entity.isPanicking() || entity.isOnFire() || entity.inHostileWater()) {
            if (sprayDelay() > 0 || drugSleep() > 0) doses.stopSedation();
            if (mealTicks() > 0 || task != Task.NONE || foundCover.active()) interrupt();
            return;
        }
        doses.tickSpray();
        doses.tickDrugSleep();
        if (!garbage.rummaging() && !meal.tickChew()) return;
        if (homeWait == 0) { homeWait = 200; if(maintainHome())homeWait=20; }
    }

    /** The caller commits exactly one real portion when the mouth accepts it. */
    public boolean beginMeal(ItemStack transferred, UUID fromPlayer, boolean alreadyShared){ return meal.beginMeal(transferred, fromPlayer, alreadyShared); }
    public boolean beginWaitTreat(ItemStack sweet, UUID owner, boolean waited) { return meal.beginWaitTreat(sweet, owner, waited); }
    public boolean beginBinMeal(ItemStack transferred) { return meal.beginBinMeal(transferred); }
    public boolean takeBinWithBraid(MealRoute route, Vec3 contact, GarbageBinBlockEntity bin,
                                   Predicate<Predicate<ItemStack>> hand) {
        return meal.beginTuftMeal(route, new MealRoute.Serving(() -> contact, hand::test,
                one -> MealRoute.restore(entity, bin, one), false, bin.getBlockPos()), null);
    }
    public boolean beginOfferedMeal(ItemStack food, Player giver) {
        boolean fed = meal.beginOfferedMeal(food, giver.getUUID(), !giver.getAbilities().instabuild);
        if (fed && task == Task.FOOD_BEG) endFoodBeg(false);
        return fed;
    }
    public boolean beginCropMeal(ItemStack serving, BooleanSupplier harvest) { return meal.beginHarvestMeal(serving, harvest); }
    public void warnedAtCrop(UUID guard, BlockPos crop) {
        avoidField(crop);
        meal.warnedAtCrop(guard);
    }
    public boolean avoidsField(BlockPos at) {
        return scolded() && avoidedFields.keySet().stream().anyMatch(site -> site.distSqr(at) <= 64);
    }
    /** A scold or shooing is still fresh: the body keeps off the street spell and away from that field. */
    public boolean scolded() {
        long now = entity.level().getGameTime();
        avoidedFields.values().removeIf(until -> until <= now);
        return !avoidedFields.isEmpty();
    }
    public int avoidedFieldCount() {
        scolded();
        return avoidedFields.size();
    }
    public void avoidField(BlockPos at) {
        // The shortest existing street scold memory allows a hungry adult to lose only ten more nutrition at the default rate.
        avoidField(at, 1200);
    }
    public static void memberStruck(YukkuriEntity victim, LivingEntity attacker, float loss, boolean dead) {
        DenRaid.memberStruck(victim, attacker, loss, dead);
    }
    public static void memberLifted(YukkuriEntity victim, Player player) {
        DenRaid.memberLifted(victim, player);
    }
    public static void heardBanditThreat(ServerLevel level, Vec3 pos, LivingEntity actor, double threatStrength, String cause) {
        DenRaid.heardThreat(level, pos, actor, threatStrength, cause);
    }
    void avoidField(BlockPos at, int ticks) {
        avoidedFields.merge(at.immutable(), level().getGameTime() + ticks, Math::max);
    }
    /** A body with a fixed duty can take a reachable portion through the ordinary meal owner without walking. */
    public void eatAtStand() {
        if (entity.tickCount % 10 != 0 && !oral().isDown() || !canEat() || !EventHooks.canEntityGrief(level(), entity)) return;
        var items = level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(.5), item ->
                seeksFood(item.getItem()) && ItemContact.reaches(entity,item));
        var food = items.stream().min(Comparator.comparingDouble((ItemEntity it) -> -FoodTaste.preference(it.getItem(), entity))
                .thenComparingDouble(entity::distanceToSqr)).orElse(null);
        if (food != null) {
            var contact = groundFoodContact(food);
            var route = MealRoute.choose(entity, contact, entity.yBodyRot, false);
            takeGroundFood(food, route != null && route.reaches(entity, contact) ? route : null, null);
        }
    }
    public boolean beginCarriedMeal(MouthOccupancy.Purpose source) { return meal.beginCarriedMeal(source); }
    /** A player can offer an already prepared serving, but a dependent child still cannot pick it up alone. */
    public boolean beginPreparedMeal(ItemStack prepared, UUID fromPlayer){ return meal.beginPreparedMeal(prepared, fromPlayer); }
    public boolean beginStaffMeal(ItemStack portion, UUID staff){ return meal.beginStaffMeal(portion, staff); }
    /** A biological parent must physically reach the child before transferring its prepared serving. */
    public boolean beginParentMeal(YukkuriEntity caregiver, ItemStack prepared){ return meal.beginParentMeal(caregiver, prepared); }
    public boolean beginKindnessMeal(YukkuriEntity giver, ItemStack food) { return meal.beginKindnessMeal(giver, food); }
    public boolean prepareKindnessFood() { return meal.prepareKindnessFood(); }
    public static boolean kindnessFood(ItemStack food) { return LifeMeal.kindnessFood(food); }
    public boolean canOfferMeal() { return meal.canOfferMeal(); }
    public boolean canOfferMeal(boolean handFed) { return meal.canOfferMeal(handFed); }
    public boolean prepareKindnessFood(boolean handFed) { return meal.prepareKindnessFood(handFed); }
    public boolean passCarriedMeal(YukkuriEntity peer, boolean share) { return meal.passCarriedMeal(peer, share); }
    public boolean fedBy(UUID actor) { return meal.fedBy(actor); }
    public boolean finishCarriedMeal(UUID giver) { return meal.beginCarriedMeal(MouthOccupancy.Purpose.KINDNESS, giver, true); }
    /** A bully takes the serving out of this mouth (headwear.Sanction): it eats it if it can, otherwise the bite is knocked out. */
    public boolean snatchedBy(YukkuriEntity thief){ return meal.snatchedBy(thief); }
    private void tryShare(){ meal.tryShare(); }
    public void releaseMouthForDeath() { meal.releaseForInterrupt(); }
    /** The hand closes on a body that is chewing: what it has in its mouth falls out. */
    public void chokeOnMeal() { if (meal.mealTicks() > 0 && meal.releaseForInterrupt()) meal.clearInterrupted(); }

    public void interrupt() {
        accountEnvironmentalWake();
        stopFatigueRest();
        temperature.stop();
        entity.dailyLife().stop();
        if (!meal.releaseForInterrupt()) return;
        foundCover.stop();
        releasePaperCover("interrupt");
        garbage.stop();
        stallTheft.stop();
        denRaid.stop();
        if((task==Task.SLEEP || foundCover.sleeping())&&sleepTicks>=20)GameplayLog.limited(entity,"sleep","interrupt",200,
                "interrupted source=life ticks={} energy={} nutrition={} panic={} water={} fire={}", () -> new Object[]{
                    sleepTicks,energy,nutrition,entity.isPanicking(),entity.isInWaterOrBubble(),entity.isOnFire()});
        meal.clearInterrupted(); doses.clearReturnBottle();
        drinkTicks=0;
        endFoodGlass();
        endFoodBeg(false);
        resetSleep(); toiletTicks = 0; task = Task.NONE; targetFood = null; targetBlock = null; walkStart = null;
        planWait = 20; entity.getNavigation().stop();
    }
    public boolean wash(UUID player) {
        var actor = level().getEntity(player);
        if (actor == null) actor = level().getPlayerByUUID(player);
        return wash(player, actor);
    }

    public long lastWashAt() { return lastWashAt; }

    private void washNext(int ticks, Runnable next) {
        washNext = next;
        washNextAt = level().getGameTime() + ticks;
    }
    private void tickWash() {
        if (washNext == null || level().getGameTime() < washNextAt) return;
        var next = washNext;
        washNext = null;
        if (!entity.isPanicking() && !isSleeping() && !entity.body().dying()) next.run();
    }

    public boolean wash(Player player) { return wash(player.getUUID(), player); }

    private boolean wash(UUID player, Entity actor) {
        var marks = entity.status().marks();
        int dirt = marks.dirt();
        boolean interruptingRub = entity.operations().rubbing() && !entity.operations().cooling();
        if ((hygiene >= 99 && marks.grime() == 0) || entity.isInWaterOrBubble() || entity.isOnFire()
                || isSleeping() || entity.isPanicking() || !interruptingRub && (!entity.operations().ready() || entity.isCommandPlaying())
                || entity.family().birthDuty() || entity.body().dying()) return false;
        if (entity.pet().ownedBy(player)) entity.ownerAction();
        entity.operations().stopForWash();
        var contact = SocialDisposition.contact(entity, actor);
        var response = contact.response(true);
        float welcome = -.7f;
        releasePaperCover("wash");
        float before = hygiene;
        hygiene = Math.min(100, hygiene + WashProgression.HYGIENE_PER_WIPE); wetness = Math.min(100, wetness + 5);
        marks.washed();
        personality.washed(player);
        boolean cleanNow = hygiene >= 99 && marks.grime() == 0;
        if (response == SocialDisposition.Response.GUARDED) {
            washStreak = 0;
            Performances.play(entity, "sad.wash_refused_guarded", Facts.of("wash_refused_guarded").to(actor));
        } else if (response == SocialDisposition.Response.DEFIANT) {
            washStreak = 0;
            Performances.play(entity, "anger.wash_refuse", Facts.of("wash_refuse").to(actor));
        } else {
            long now = level().getGameTime();
            washStreak = now - lastWashAt <= WashProgression.SESSION_WINDOW ? washStreak + 1 : 1;
            lastWashAt = now;
            if (entity.pet().ownedBy(player)) entity.pet().contact(player, true);
            // It keeps still under its owner's cloth and turns to them for as long as the hand is on it.
            if (actor instanceof Player owner && entity.pet().ownedBy(player)) entity.pet().conscience().attend(owner, HandTouch.Kind.WIPE.stay + HandTouch.Kind.WIPE.leave);
            boolean beautyAccessory = hasAccessory() && switch (entity.getVariant()) {
                case ALICE, PATCHOULI, MARISA, REMILIA -> true;
                default -> false;
            };
            var subject = new WashProgression.Subject(
                    SocialDisposition.ownerDread(entity, player), contact.wariness(),
                    personality.boldness(), personality.attachment(), personality.friendliness(),
                    personality.temperament().cocky(), beautyAccessory, hasAccessory(),
                    entity.getUUID().getLeastSignificantBits());
            var beat = WashProgression.decide(subject, washStreak, cleanNow);
            int wipes = HandTouch.Kind.WIPE.stay;
            welcome = switch (beat.stage()) {
                case FLINCH -> -.55f;
                case EASE -> .5f;
                case FRESH_CHEER -> .8f;
            };
            if (beat.stage() != WashProgression.Stage.FLINCH) entity.mind().soothe(cleanNow ? 2 : 1, "wash");
            if (cleanNow) entity.dailyLife().comfort(12);
            var first = WashProgression.decide(subject, washStreak, false);
            String bears = WashProgression.underCloth(subject, first.stage());
            // It holds still under the cloth: only the first cold touch makes it start; once pleasant, it eases once.
            boolean flinches = first.stage() == WashProgression.Stage.FLINCH;
            boolean eases = first.stage() == WashProgression.Stage.EASE && !cleanNow && washStreak == first.flinchCap() + 1;
            String line = flinches || eases ? first.line() : "";
            if (flinches ? entity.showReaction(first.clip(), first.face(), line, first.clipTicks(), FaceRules.Tier.MEDIUM, actor)
                    : entity.showReaction(bears, line, FaceRules.Tier.MEDIUM, actor))
                entity.beat("wash_" + first.stage().id(), line);
            // The hand is at work for a while: it bears the rest of it, or is glad once it is clean and the cloth has gone.
            if (cleanNow) washNext(wipes, () -> {
                boolean shown = response == SocialDisposition.Response.GRATEFUL
                        ? Performances.play(entity, "joy.thank_help", Facts.of("request_thanks_wash").to(actor))
                        : !beat.bigCheer() && !beat.accessorySway()
                        ? Performances.play(entity, "joy.wash_joy", Facts.of(beat.line()).to(actor))
                        : entity.showReaction(beat.clip(), beat.face(), beat.line(), beat.clipTicks(), FaceRules.Tier.MEDIUM, actor);
                if (shown) entity.beat("wash_" + beat.stage().id(), response == SocialDisposition.Response.GRATEFUL ? "request_thanks" : beat.line());
            });
            else if (flinches) washNext(first.clipTicks(), () -> entity.showReaction(bears, "", FaceRules.Tier.MEDIUM, actor));
            GameplayLog.event(entity, "wash",
                    "stage={} streak={} flinch_cap={} clip={} face={} accessory_sway={} big_cheer={} clean={} hygiene={} dirt={} player={}",
                    beat.stage().id(), washStreak, beat.flinchCap(), beat.clip().id(), beat.face(),
                    beat.accessorySway(), beat.bigCheer(), cleanNow, Math.round(hygiene), marks.dirt(), player);
        }
        HandHold.touch(entity, actor, HandTouch.Kind.WIPE, welcome, new ItemStack(ModItems.WASH_CLOTH.get()));
        GameplayLog.event(entity, "interaction", "wash player={} response={} esteem={} wariness={} hygiene={}->{} dirt={}->{}",
                player, response.id(), contact.esteem(), contact.wariness(), before, hygiene, dirt, marks.dirt());
        return true;
    }
    /** The worn hat leaves the head as the placed hat {@code hat}; returns the custody token it carries. */
    public UUID stowAccessory(UUID hat){ return accessory.stowAccessory(hat); }
    public UUID redeployAccessory(UUID hat){ return accessory.redeployAccessory(hat); }
    public UUID takeAccessory(UUID player){ return accessory.takeAccessory(player); }
    public UUID takeAccessory(UUID player,UUID token){ return accessory.takeAccessory(player, token); }
    public boolean returnAccessory(UUID owner, UUID token, UUID player){ return accessory.returnAccessory(owner, token, player); }
    /** Receive a compatible loose physical accessory and its repair progress after releasing any held fragments. */
    public boolean receiveAccessory(ItemStack stack,UUID player){ return accessory.receiveAccessory(stack,player); }
    /** Read-only refusal category for a different intact accessory. */
    public String accessoryReceiptRefusalReason(){ return accessory.accessoryReceiptRefusalReason(); }
    /** Retire a loaded former owner's token immediately after an accepted whole-accessory transfer. */
    public boolean retireTransferredAccessory(UUID token,UUID recipient){ return accessory.retireTransferredAccessory(token,recipient); }
    /** Its own accessory is whole on its head again (pieces knit together, headwear.Headwear): no token was involved. */
    public boolean wearAccessory(){ return accessory.wearAccessory(); }
    public boolean matchesAccessory(UUID owner,UUID token){ return accessory.matchesAccessory(owner, token); }
    /** Where the hat is: the one record every read of its whereabouts goes through. */
    public HatCustody custody(){ return accessory.custody(); }
    /** A stowed, token-matched physical hat is still this individual's accessory. */
    public boolean accessoryCustodied(){ return accessory.custodied(); }
    public boolean relinquishCustody(UUID owner,UUID token,UUID player,String cause){ return accessory.relinquishCustody(owner, token, player, cause); }

    public boolean protectsStep() {
        return mealTicks() > 0 || meal.playingTuftMeal() || task == Task.SLEEP || toiletTicks > 0 || task == Task.DRINK && drinkTicks > 0;
    }

    /** Food was just seen by another goal: let the next plan run now instead of after its wait. */
    public void replanNow() { planWait = 0; }
    /** Loose food the meal plan could not walk to; remembered for a while (and until the body moves on) so it is not fixated on. */
    private final HungerDrive.Rejections rejectedFood = new HungerDrive.Rejections();
    public boolean foodRejected(ItemEntity item) {
        return rejectedFood.rejected(item.getUUID(), level().getGameTime(), entity.getX(), entity.getZ());
    }
    public boolean canUseCareFacility(CareBlock.Kind kind) {
        return nearestCare(kind, kind == CareBlock.Kind.BOWL) != null;
    }

    private void seekBetterCoverFromSleep() {
        if (drugSleep() > 0 || targetBlock != null || outingRest || temperature.hasTemporarySleepSite()
                || !foundCover.tryBetterCover()) return;
        if (sleepTicks >= 20) GameplayLog.event(entity, "sleep", "end source=life cause=better_shelter ticks={} energy={}", sleepTicks, energy);
        resetSleep();
        task = Task.NONE;
    }

    // ==== task hub ====
    /** The domain of every offer of the ordinary-life executor. */
    public static final String DOMAIN = "life";

    /**
     * What the body can pull on, each a separate offer of the one chooser (the id is the intent). Strengths come from the body's own
     * meters ({@link NeedDesire}); an offer reads cheap facts only, and the search for where and how runs when the want is chosen.
     */
    private enum Want {
        RESUME, STALL_CARRY, GARBAGE_CARRY, DRUG_SLEEP, DRINK, RAIN_HOME, RELIEF, LEAK_CARE, WARMTH, WINTER_MEAL, MEAL,
        CROP, STALL, RAID, GARBAGE, BEG, BED_CLAIM, OUTING_REST, REST, NAP;
        /** An errand that hopes to come by food somewhere. */
        boolean seeksFood() { return this == CROP || this == STALL || this == RAID || this == GARBAGE || this == BEG; }
        String id() { return name().toLowerCase(java.util.Locale.ROOT); }
        static Want of(String id) {
            for (var want : values()) if (want.id().equals(id)) return want;
            return null;
        }
    }
    public static int band(float meter) { return Math.round(meter / 5); }

    public boolean eligibleBase() {
        // A broken mind keeps no ordinary life: no errand to a bowl, a toilet or a bed (it stays where it stands until it dies).
        if (entity.mind().nonYukkuri()) return false;
        // A bout holds the body (a bed contest stands both claimants down from their errand); the errand starts again after it.
        if (entity.groupInteraction().active() || entity.family().awaitingLanding() || entity.predator().active()) return false;
        if (entity.isPanicking() || entity.isCommandPlaying() || entity.inHostileWater()) return false;
        return !(BadgeArcs.running(entity) && (!hasUrgentNeed() || BadgeArcs.handlesFoodHunger(entity)));
    }
    /** Whether ordinary life may hold this body at all right now. Reads only. */
    public boolean eligible() {
        if (entity.mind().nonYukkuri() || entity.groupInteraction().active() || entity.family().awaitingLanding() || entity.predator().active())
            return false;
        if (entity.isPanicking() || entity.isCommandPlaying() || entity.inHostileWater()) return false;
        if (mealTicks() > 0) return true;
        return !(BadgeArcs.running(entity) && (!hasUrgentNeed() || BadgeArcs.handlesFoodHunger(entity)));
    }
    public int planWaitTicks() { return planWait; }
    public boolean isPenned() { return penned(); }
    public boolean wakeDue() { return wakeAt > 0; }
    public void beginCoverSleep() { targetBlock = null; resetSleep(); }
    public void endCoverSleep() { resetSleep(); }
    public void endCoverSleepLogged(String cause) {
        if (sleepTicks >= 20) GameplayLog.event(entity, "sleep", "end source=life cause={} ticks={} energy={}", cause, sleepTicks, energy);
        resetSleep();
    }
    public String sleepActivity() { return sleepTicks < 20 ? Behaviors.SLEEP_ENTER : wakeAt > 0 ? Behaviors.WAKE : Behaviors.SLEEP; }
    public boolean handToRealWarmth() {
        if (!temperature.planRealWarmth()) return false;
        walk.stop();
        resetSleep();
        task = Task.TEMPERATURE;
        return true;
    }
    /** Returns false once the sleep finished waking and the body should get up. */
    public boolean tickCoverSleep(FoundShelter cover) {
        if (rainOnBody()) { doses.clearDrugSleep(); resetSleep(); return false; }
        entity.getNavigation().stop();
        sleepTicks++;
        if (sleepTicks == 1) entity.speak("sleep_cover");
        entity.keepsake().onSleepTick(sleepTicks, wakeAt > 0);
        boolean drugged = drugSleep() > 0;
        if (drugged) { doses.tickDrugSleep(); sleepTicks = Math.min(sleepTicks, 600); }
        if (sleepTicks == 20) {
            GameplayLog.event(entity, "sleep", "begin source=life occupancy=none bed=none energy={} nutrition={} drugTicks={} reason={}",
                    energy, nutrition, drugSleep(), restTime() ? "rest_time" : "energy");
        }
        if (sleepTicks >= 20 && wakeAt == 0) {
            float rest = .5f;
            energy = Math.min(100, energy + (entity.family().repressed() && !drugged ? .8f * rest : rest));
        }
        int stretch = ClipMarkers.of(Behaviors.WAKE).length();
        if (drugged && drugSleep() == 0) { wakeAt = sleepTicks + stretch; wakeCause = "drug_ended"; }
        else if (wakeAt == 0 && drugSleep() == 0) {
            String need = sleepTicks % 20 == 0 ? needWakeCause() : null;
            if (sleepTicks >= 20 && cover.humanNearBench()) wakeNow("human_near");
            else if (sleepTicks >= sleepDuration() && nutrition < 15) wakeNow("hunger");
            else if (need != null) wakeNow(need);
            else if (sleepTicks >= SLEEP_TICKS && (!sleepsOn() || cover.restingAtBench())) wakeAt = sleepTicks + stretch;
        }
        if (wakeAt > 0 && sleepTicks >= wakeAt) {
            String cause = wakeCause != null ? wakeCause : sleepTicks > SLEEP_TICKS + stretch ? "rested_dawn" : "rested";
            int slept = sleepTicks;
            GameplayLog.event(entity, "sleep", "end source=life cause={} night={} ticks={} energy={} nutrition={} stretched={}",
                    cause, level().isNight(), slept, energy, nutrition, slept > SLEEP_TICKS);
            temperature.stop();
            restWait = restInterval();
            resetSleep();
            if (cause.startsWith("rested")) entity.mind().feeling().easedBySleep(slept);
            if (!entity.family().woke()) Performances.play(entity, "neutral.wake", Facts.of(cause.startsWith("rested") ? SpeechTiming.awakeEvent(level().getDayTime()) : ""));
            return false;
        }
        return true;
    }

    /** A task is under way, or a meal is being chewed: the body is held by its ordinary life. */
    private boolean running() { return task != Task.NONE || mealTicks() > 0; }
    public boolean valid() { return running(); }
    /** A step is indivisible while it chews, relieves or sleeps; otherwise a stronger want may take the body. */
    public Commitment commitment() { return protectsStep() ? Commitment.HARD : Commitment.SOFT; }
    public boolean interruptible() {
        return BehaviorContinuity.emergency(entity) || entity.family().carry().setDownDue() || !protectsStep();
    }

    /** True when hunger itself should preempt recurring ordinary errands (nutrition alone, never speech state). */
    public boolean hungryUrgent() {
        return canEat() && nutrition < HungerDrive.STARVING;
    }

    private static boolean isFoodWant(Want want) {
        return want == Want.MEAL || want == Want.WINTER_MEAL || want == Want.CROP
                || want == Want.STALL || want == Want.GARBAGE || want == Want.RAID || want == Want.BEG;
    }

    private Tier wantTier(Want want) {
        if (want == Want.WARMTH && temperature.urgentWarmthTier()) return Tier.URGENT;
        return foodTier(want);
    }

    private Tier foodTier(Want want) {
        return hungryUrgent() && isFoodWant(want) ? Tier.URGENT : Tier.ORDINARY;
    }

    private double offerStrength(Want want) {
        double base = strength(want);
        if (foodTier(want) != Tier.URGENT) return base;
        // Tier.URGENT already beats ordinary errands; cap below first_meal (45), land_search (56-70), keep_off (88) and kin (95).
        double cap = want == Want.WINTER_MEAL ? 42 : want == Want.MEAL ? 40 : 38;
        return Math.min(base, cap);
    }

    /** The offers of this body now: each want it feels, or while a task runs that task's own at its present strength and, unless its step is
     *  indivisible, the wants for a thing near enough to take it from there. Reads only. */
    public List<Desire> offers() {
        if (entity.level().isClientSide || !eligible()) return List.of();
        var out = new ArrayList<Desire>(4);
        if (!running()) {
            collectWants(out);
            return out;
        }
        var doing = heldWant();
        if (doing != Want.RESUME && !protectsStep() && planWait == 0 && !entity.family().hearsColdCry() && !inFoundShelter()) {
            drinkWant(out, doing);
            if (!homeProvider().routineDue(this)) foodWants(out, doing);
            if (doing != Want.WARMTH && temperature.wantsRefuge() && temperature.urgentWarmthTier()) {
                want(out, Want.WARMTH, "return_warmth", temperature.feltBand(), temperature.unsafeSleep(),
                        temperature.urgentColdNow(), temperature.heatSourceCount());
            }
        }
        out.add(Desire.offer(DOMAIN, doing.id(), doing == Want.RESUME ? null : entity.drive().held().key().target(),
                offerStrength(doing), 0, wantTier(doing),
                () -> List.of(task, entity.blockPosition()), () -> "task=" + task));
        return out;
    }

    /** The want the running task was chosen for, or RESUME for a task the chooser does not hold. */
    private Want heldWant() {
        var held = entity.drive().held();
        var want = held != null && DOMAIN.equals(held.key().domain()) ? Want.of(held.key().intentId()) : null;
        return want == null ? Want.RESUME : want;
    }

    /** How strongly this body wants it now, the same whether it is still to be chosen or under way. */
    private double strength(Want want) {
        var t = personality().temperament();
        return switch (want) {
            case RESUME, DRUG_SLEEP -> 100;
            case STALL_CARRY, GARBAGE_CARRY -> 98;
            case DRINK -> NeedDesire.drink(dryness, needsDrink());
            case RAIN_HOME -> {
                var p = personality();
                float tol = RainShelter.tolerance(p.boldness(), p.intelligence());
                boolean storm = level().isThundering();
                double cover = RainShelter.coverDesire(wetness, tol, entity.body().healthRatio(), storm, nutrition, 0, p.intelligence(), entity.family().adult());
                yield Math.max(24, cover - 2);
            }
            case RELIEF -> NeedDesire.relief(toiletPressure());
            case LEAK_CARE -> 35;
            case WARMTH -> {
                boolean recovering = temperature.recoveringWarmth();
                boolean foodFirst = !recovering && temperature.cold() && !temperature.urgentWarmthTier()
                        && (nutrition < HungerDrive.STARVING || temperature.activeFoodTrip());
                yield NeedDesire.warmth(temperature.unsafeSleep(), temperature.cold(), temperature.freezing(),
                        temperature.exposureShare(), temperature.shouldHeadHomeForWarmth(), foodFirst, recovering, temperature.caution());
            }
            case WINTER_MEAL -> NeedDesire.meal(nutrition) + 2 + stormPrepBonus();
            case MEAL -> NeedDesire.meal(nutrition) + stormPrepBonus();
            case CROP -> NeedDesire.cropErrand(nutrition, 1 - t.timid());
            case STALL -> NeedDesire.stallErrand(nutrition, 1 - t.timid(), t.patient());
            case RAID -> NeedDesire.raidErrand(nutrition, 1 - t.timid(), t.selfish());
            case GARBAGE -> NeedDesire.garbageErrand(nutrition, pickiness());
            case BEG -> NeedDesire.begErrand(nutrition, t.attached(), t.caring());
            case BED_CLAIM -> NeedDesire.bedClaim(energy, restTime());
            case OUTING_REST -> NeedDesire.outingRest(energy);
            case REST -> NeedDesire.rest(energy, restTime(), sleepArousal(), knownDangerNear());
            case NAP -> NeedDesire.nap(energy);
        };
    }

    private double stormPrepBonus() {
        boolean darkening = rainOutside() || level().isThundering() || level().getRainLevel(1.0f) >= 0.25f;
        return !rainOnBody() && RainShelter.preparesForStorm(darkening, personality.intelligence(), entity.family().adult(), nutrition) ? 12 : 0;
    }

    /** An offer of one want. Its refusal facts are the body's block and what that want itself turns on: its own need band and the target
     *  the offer already found. A start that fails is not tried again until one of them changes. */
    private void want(List<Desire> out, Want want, String why, Object... facts) {
        var world = new ArrayList<Object>(facts.length + 2);
        world.add(entity.blockPosition());
        world.add(hasUrgentNeed());
        Collections.addAll(world, facts);
        out.add(Desire.offer(DOMAIN, want.id(), null, offerStrength(want), 0, wantTier(want), () -> world, () -> why));
    }

    /** The same for a thing whose place it knows, that far aside as a share of its search reach. */
    private void wantAt(Vec3 place, List<Desire> out, Want want, String why, Object... facts) {
        want(out, want, why, facts);
        out.add(out.removeLast().aside(aside(place)));
    }

    private double aside(Vec3 place) { return Math.min(1, entity.position().distanceTo(place) / TravelRange.search(entity, 8)); }

    /** How many blocks aside the thing of a want may lie and still take this body from the want it follows ({@code doing}, null while it follows
     *  none): the chooser's own rule read backwards, so nothing is looked for that would not be gone to. 0 when none can. */
    private int reachOf(Want want, Want doing) {
        int search = TravelRange.search(entity, 8);
        if (want == Want.MEAL && nutrition < HungerDrive.STARVING && entity.forage().desperateForWaste())
            search = (int) Math.round(search * HungerDrive.reachScale(nutrition));
        if (doing == null) return search;
        double over = doing == want ? 0 : strength(want) / strength(doing) - 1;
        // To an errand that hopes for food somewhere, the food it sees is never out of the way.
        return over > 0 && want == Want.MEAL && doing.seeksFood() ? search : (int) Math.ceil(Math.clamp(over, 0, 1) * search);
    }

    private boolean inFoundShelter() {
        return !entity.isPassenger() && ShelterBlock.foundInterior(level(), entity.blockPosition()) != null;
    }

    private void drinkWant(List<Desire> out, Want doing) {
        if (!needsDrink()) return;
        int reach = reachOf(Want.DRINK, doing);
        var water = doing == null ? home.nearestDrink(true) : reach == 0 ? null : home.nearestDrink(true, reach, Knowledge.WORTH_A_LOOK);
        if (water != null) wantAt(Vec3.atCenterOf(water), out, Want.DRINK, "thirst", true, band(dryness), water);
    }

    /** The food it knows the place of: a portion or a bowl, a crop, a stall, a bin. */
    private void foodWants(List<Desire> out, Want doing) {
        if (penned()) return;
        int reach = reachOf(Want.MEAL, doing);
        if (reach > 0 && maySeekFood()) {
            boolean ownLoad = meal.ownLoadFeeds();
            var plan = ownLoad ? null : mealPlan(reach);
            var place = ownLoad ? entity.position() : plan == null ? null : plan.place();
            if (place != null && doing != null && doing.seeksFood()) place = entity.position();
            String why = "nutrition=" + Math.round(nutrition);
            if (place != null) wantAt(place, out, Want.MEAL, why, band(nutrition), true);
            else if (doing == null && (plan != null || EventHooks.canEntityGrief(level(), entity) && !refusedServingAtReach().isEmpty()))
                want(out, Want.MEAL, why, band(nutrition), plan != null);
            else if (doing == null && EventHooks.canEntityGrief(level(), entity)) {
                var host = entity.forageTrip().pilfer().picnicToAsk(reach);
                if (entity.forageTrip().pilfer().canAsk(host)) want(out, Want.MEAL, "picnic_ask", band(nutrition), false, host.getUUID());
            }
        }
        if (!EventHooks.canEntityGrief(level(), entity)) return;
        if (nutrition < 30 && canEat() && level().getGameTime() >= cropSearchAfter && Grazing.streetForager(entity)) {
            var crop = Grazing.nearbyCrop(entity, reachOf(Want.CROP, doing));
            if (crop != null) wantAt(Vec3.atCenterOf(crop), out, Want.CROP, "crop", band(nutrition), crop);
        }
        if (entity.family().followsShelterLead()) return;
        if (!entity.forageTrip().provisioningFirst() && reachOf(Want.STALL, doing) > 0) {
            var crate = stallTheft.wantedCrate();
            if (crate != null) errand(out, Want.STALL, "stall", crate, () -> stallTheft.facts(crate));
        }
        if (reachOf(Want.GARBAGE, doing) > 0) {
            var bin = garbage.wantedTarget();
            if (bin != null) errand(out, Want.GARBAGE, "bin", bin, () -> garbage.facts(bin));
        }
    }

    /** An errand to the one thing at {@code at}: given up, it is refused apart from the others of its kind, for as long as {@code facts} hold. */
    private void errand(List<Desire> out, Want want, String why, BlockPos at, Supplier<Object> facts) {
        out.add(Desire.offer(DOMAIN, want.id(), at, offerStrength(want), 0, foodTier(want), facts, () -> why).aside(aside(Vec3.atBottomCenterOf(at))));
    }

    private void collectWants(List<Desire> out) {
        if (planWait == 0 && entity.family().hearsColdCry()) return;
        if (stallTheft.carrying() && stallTheft.resumeCarry()) want(out, Want.STALL_CARRY, "stall_loot");
        if (garbage.canResumeCarry()) want(out, Want.GARBAGE_CARRY, "bin_loot");
        if (drugSleep() > 0) want(out, Want.DRUG_SLEEP, "drugged");
        if (inFoundShelter() || planWait > 0) return;
        boolean penned = penned();
        drinkWant(out, null);
        if (!needsDrink() && wantsStreetRinse()) {
            var water = home.nearestDrink(false);
            if (water != null) want(out, Want.DRINK, "rinse", false, band(dryness), water);
        }
        // Getting out of the rain is the status module's weather reaction (WeatherReaction.WeatherGoal); here only the walk back to the own nest.
        if (!entity.isPassenger() && rainOutside() && !covered(entity.blockPosition()) && !entity.settlement().underway()
                && !ParentCarry.awaitsCarrier(entity) && !comfortDue()
                && (!entity.pet().care().raincoated() || wetPastTolerance())) {
            var nest = homeStand();
            if (nest != null && !fliesHome(nest) && covered(nest)) want(out, Want.RAIN_HOME, "rain", nest, comfortDue(), covered(nest), shutOut(nest));
        }
        float pressure = toiletPressure();
        if (pressure >= 40 && !entity.isPassenger() && !wrappedUp() && toiletTripWorthIt()
                && !entity.status().reactions().threat().seal().opensForToilet())
            // A trip that ended in a crowd is tried again when the company around it has changed.
            want(out, Want.RELIEF, "pressure=" + Math.round(pressure), band(pressure), leadingToiletNeed(),
                    Encounter.hostBlockers(entity, entity));
        if (leakCareChild != null && entity.level().getGameTime() < leakCareUntil && !entity.isPassenger())
            want(out, Want.LEAK_CARE, "leak_care", leakCareChild);
        // The house body's own routine outranks every errand of the day; a body that cannot sleep as it is warms first.
        boolean routine = homeProvider().routineDue(this);
        if (temperature.wantsRefuge() && (!routine || temperature.unsafeSleep()))
            want(out, Want.WARMTH, temperature.unsafeSleep() ? "unsafe" : "uncomfortable",
                    temperature.feltBand(), temperature.unsafeSleep(), temperature.urgentColdNow(), temperature.heatSourceCount());
        if (routine) return;
        if (!penned && canEat()) {
            // A pending care of the young is not pushed aside by a long walk to the winter stock.
            if (temperature.unsafeSleep() || hasUrgentNeed() || !familyCareDue()) {
                var winterTarget = entity.wintering().mealTarget();
                if (winterTarget != null) want(out, Want.WINTER_MEAL, "winter_stock", band(nutrition), winterTarget);
            }
        }
        foodWants(out, null);
        if (entity.family().followsShelterLead()) return;
        if (!penned && !entity.forageTrip().provisioningFirst()) {
            var raidSite = denRaid.wantedSite();
            if (raidSite != null) want(out, Want.RAID, "den", band(nutrition), raidSite);
        }
        var begged = eligibleForFoodBeg() ? findBegPerson() : null;
        if (begged != null) want(out, Want.BEG, "beg", band(nutrition), begged.getUUID());
        if (!penned && !entity.isPassenger() && !entity.settlement().underway() && !hasUrgentNeed() && !entity.social().canContinue()
                && !comfortDue() && home.mayLookForBed()) {
            var bed = home.claimableBed(wantsOrdinarySleep() || restTime() || rainOutside() && !covered(entity.blockPosition()));
            if (bed != null) want(out, Want.BED_CLAIM, "bed", bed, band(energy), restTime(), comfortDue());
        }
        // Asleep it says nothing: a line that waits for its turn is said before it settles down, as before a stroll.
        if (entity.hasDelayedLine()) return;
        if (!entity.isPassenger() && homeProvider().ordinaryRestAllowed(this) && mayLieDown() && entity.outing().restsHere()) want(out, Want.OUTING_REST, "outing", band(energy), rainOnBody(), foothold(entity.blockPosition()), SurfaceApproach.supportedGround(entity, entity.position()));
        if (mayRest()) {
            var here = entity.blockPosition();
            want(out, Want.REST, "energy=" + Math.round(energy), band(energy), restTime(), temperature.unsafeSleep(),
                    bedLook, comfortDue(), here, homeStand(), dryStand(here), restable(here),
                    entity.family().homeCarryDue(), quietSite(here));
        }
        if (canNap()) want(out, Want.NAP, "nap", band(energy));
    }

    /** A pending care of the young the family goal would take: read only, so the winter meal waits without waking that goal. */
    private boolean familyCareDue() { return entity.family().stockedChildMealDue() || entity.family().hasExecutableChildCare(); }

    /** The first commit of a chosen want (the surviving tick): what the old planner did when it reached that branch. */
    public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var want = Want.of(offer.desire().intentId());
        if (want == null) return false;
        if (want == Want.RESUME) return running();
        boolean started = start(want);
        if (!started) { targetBlock = null; walkStart = null; }
        else walkStart = targetBlock != null || overflowSpot != null ? entity.position() : null;
        return started;
    }

    private boolean start(Want want) {
        switch (want) {
            case STALL_CARRY -> {
                if (!stallTheft.carrying() || !stallTheft.resumeCarry()) return false;
                task = Task.STALL;
                return true;
            }
            case GARBAGE_CARRY -> {
                if (!garbage.resumeCarry()) return false;
                task = Task.GARBAGE;
                return true;
            }
            case DRUG_SLEEP -> {
                if (drugSleep() <= 0) return false;
                task = Task.SLEEP; resetSleep(); sleepTicks = 20;
                return true;
            }
            case DRINK -> {
                var water = home.nearestDrink(needsDrink());
                if (water == null) return false;
                beginDrinkAt(water);
                return true;
            }
            case RAIN_HOME -> { return startRainHome(); }
            case RELIEF -> { return planToilet(); }
            case LEAK_CARE -> {
                if (leakCareChild == null || entity.level().getGameTime() >= leakCareUntil) return false;
                task = Task.LEAK_CARE; pursuitTicks = 0; return true;
            }
            case WARMTH -> {
                if (!temperature.plan()) return false;
                walk.stop();
                task = Task.TEMPERATURE;
                return true;
            }
            case WINTER_MEAL -> {
                if (!entity.wintering().planMeal()) return false;
                task = Task.WINTER_FOOD; pursuitTicks = 0; winterNeedCheckAt = 20;
                return true;
            }
            case MEAL -> { return startMeal(); }
            case CROP -> {
                cropSearchAfter = level().getGameTime() + 80;
                targetBlock = Grazing.nearbyCrop(entity, TravelRange.search(entity, 8));
                if (targetBlock == null) return false;
                task = Task.CROP; cropLook = pursuitTicks = 0;
                return true;
            }
            case STALL -> {
                if (!stallTheft.plan()) return false;
                task = Task.STALL;
                return true;
            }
            case RAID -> {
                if (!denRaid.plan()) return false;
                task = Task.RAID;
                return true;
            }
            case GARBAGE -> {
                if (!garbage.plan()) return false;
                task = Task.GARBAGE;
                return true;
            }
            case BEG -> { return planFoodBeg(); }
            case BED_CLAIM -> { return planBedClaim(penned(), wantsOrdinarySleep()); }
            case OUTING_REST -> { return startOutingRest(); }
            case REST -> { return startRest(); }
            case NAP -> {
                if (!canNap()) return false;
                startFatigueRest();
                task = Task.NAP;
                return true;
            }
            default -> { return false; }
        }
    }

    private boolean startRainHome() {
        if (yieldsToComfort()) return false;
        targetBlock = homeStand();
        if (targetBlock == null) return false;
        boolean bedRefused = shutOut(targetBlock);
        if (bedRefused) overflowSpot = findOverflowSpot(FamilyNest.care(entity), true);
        if (bedRefused ? overflowSpot == null : !covered(targetBlock)) return false;
        task = Task.HOME; pursuitTicks = 0;
        return true;
    }

    /** What the meal search found: a loose portion and/or a bowl to walk to, else a window to beg at. */
    private record MealPlan(ItemEntity food, BlockPos bowl, Entity glassFood, GlassPlan glass) {
        /** Where it eats; null at a window, which only shows the food. */
        Vec3 place() { return food != null ? food.position() : bowl != null ? Vec3.atCenterOf(bowl) : null; }
    }

    /** The meal within {@code reach} blocks: one pass in the species' own order (taste, then nearness) over the portions it can see; the first one
     *  it can really walk to is the meal, else a bowl, else, with nothing else to do, a pane to press at. Reads only, so the offer can ask it;
     *  null when there is nothing to go to. */
    /** O(1) read of food already held in the body's own mouth right now. */
    boolean mouthHasFood() { return meal.ownLoadFeeds(); }

    /** O(1) read of food already held in the mouth, actively pursued by foraging, or stored in a usable home shelter (no scan, no budget, no log). */
    public boolean hasImmediateOtherFood() {
        if (meal.ownLoadFeeds() || entity.forage().perceivedFood()) return true;
        var shelter = entity.habitat().shelter();
        return shelter != null && shelter.usable(entity) && shelter.hasFoodFor(entity);
    }

    /**
     * Budgeted check of whether anything else to eat is held, stored, in a reachable granary, remembered, seen, or growing where it could go.
     * Called from the running clock only (never from {@code offers()}); a refused budget returns {@link PitSlave.OtherFood#UNKNOWN}.
     */
    public PitSlave.OtherFood checkOtherFood() {
        if (hasImmediateOtherFood()) return PitSlave.OtherFood.FOUND;
        PitSlave.OtherFood granary = entity.habitat().checkGranaryMeal();
        if (granary == PitSlave.OtherFood.FOUND) return PitSlave.OtherFood.FOUND;
        int reach = TravelRange.search(entity, 12);
        for (var player : level().players())
            if (!player.isSpectator() && entity.distanceToSqr(player) <= reach * reach && seeksOfferedFood(player)
                    && Senses.sees(entity, player, Cue.Need.FOOD)) return PitSlave.OtherFood.FOUND;
        if (entity.profile().diet() == Diet.ORDINARY
                && entity.forageTrip().pilfer().recall(reach, pos -> level().hasChunkAt(pos)
                        && !ForageThreat.threatZone(entity, pos)
                        && (!level().isRaining() || !Sky.rainOnStand(entity, pos))) != null)
            return PitSlave.OtherFood.FOUND;
        // Checking routes and plants costs the shared search budget; until it has looked, it does not know.
        if (!io.github.longshou.mcyukkuri.world.SearchBudget.take(level(), entity, io.github.longshou.mcyukkuri.world.SearchBudget.Purpose.FORAGE))
            return PitSlave.OtherFood.UNKNOWN;
        if (mealPlan(reach) != null) return PitSlave.OtherFood.FOUND;
        var diet = entity.profile().diet();
        if (!diet.picks()) return PitSlave.LastResortFood.combine(granary, PitSlave.OtherFood.NONE);
        var plants = new ArrayList<BlockPos>();
        var centre = entity.blockPosition();
        for (int dx = -reach; dx <= reach; dx++) for (int dz = -reach; dz <= reach; dz++)
            if (level().hasChunkAt(centre.getX() + dx, centre.getZ() + dz))
                diet.column(level(), centre.getX() + dx, centre.getZ() + dz, centre.getY(), entity.profile().amphibious(), plants::add);
        var finds = diet == Diet.ORDINARY ? entity.forageTrip().pilfer().rank(plants, reach, true).finds() : plants;
        PitSlave.OtherFood forage = finds.stream().limit(6).anyMatch(plant -> {
            var stand = diet.stand(entity, plant);
            return stand != null && reachable(stand, false);
        }) ? PitSlave.OtherFood.FOUND : PitSlave.OtherFood.NONE;
        return PitSlave.LastResortFood.combine(granary, forage);
    }

    /** Food of its own lies right by it: it eats that before it asks anyone for theirs. */
    public boolean foodAtHand() { return mealPlan(4) != null; }
    private MealPlan mealPlan(int reach) {
        boolean canCollect = EventHooks.canEntityGrief(level(), entity);
        var offered = level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(reach), item ->
                item.isAlive() && seeksFood(item.getItem()) && Senses.sees(entity, item, Cue.Need.FOOD)
                        && !entity.forageTrip().pilfer().leavesPicnic(item));
        boolean ignoresScraps = entity.pet().care().walk().ignoresScraps();
        boolean mayPress = !ignoresScraps && !running();
        Entity glassFood = null;
        GlassPlan glassPlan = null;
        ItemEntity food = null;
        int delayed = 0, outOfBabyRange = 0, unreachable = 0;
        for (var item : offered.stream().sorted(Comparator.comparingDouble((ItemEntity it) -> -FoodTaste.preference(it.getItem(), entity))
                .thenComparingDouble(entity::distanceToSqr)).toList()) {
            if (!TravelRange.babyDestination(entity, item.blockPosition())) { outOfBabyRange++; continue; }
            if (foodRejected(item)) { unreachable++; continue; }
            if (canCollect && canApproachFood(item)) {
                food = item;
                break;
            }
            if (mayPress && glassFood == null) {
                glassPlan = foodWindowStand(item);
                if (glassPlan != null && !reachable(item.blockPosition(), false)) glassFood = item;
            }
            if (closedYet(item)) delayed++;
            else unreachable++;
        }
        if (canCollect && food == null && !offered.isEmpty()) GameplayLog.limited(entity, "meal", "food_plan_refused", 400,
                "loose food in reach but not planned items={} pickupDelay={} outOfBabyRange={} unreachable={} task={} nutrition={}",
                offered.size(), delayed, outOfBabyRange, unreachable, task, nutrition);
        // A household's dish is no band member's own: it takes it by raid (which weighs the guard and gives its signs), or starving.
        boolean raidsDishes = entity.habitat().roaming() && nutrition >= HungerDrive.STARVING;
        var bowl = canCollect && !raidsDishes ? home.nearestBowl(reach) : null;
        if (ignoresScraps) food = null;
        if (food != null || bowl != null) return new MealPlan(food, bowl, null, null);
        if (canCollect && !raidsDishes && !ignoresScraps && nutrition < HungerDrive.URGENT) {
            BlockPos remembered = meal.recalledGoodFood(reach);
            if (remembered != null && TravelRange.babyDestination(entity, remembered) && reachable(remembered, false))
                return new MealPlan(null, remembered, null, null);
        }
        if (mayPress && glassFood == null) {
            double range = foodNoticeRange();
            for (var player : level().getEntitiesOfClass(Player.class, entity.getBoundingBox().inflate(range),
                    p -> entity.distanceToSqr(p) <= range * range && seesOfferedWindowFood(p)).stream()
                    .sorted(Comparator.comparingDouble(entity::distanceToSqr)).toList()) {
                glassPlan = foodWindowStand(player);
                if (glassPlan != null && !reachable(player.blockPosition(), false)) { glassFood = player; break; }
            }
        }
        return glassFood == null ? null : new MealPlan(null, null, glassFood, glassPlan);
    }

    private boolean startMeal() {
        if (meal.eatOwnLoad()) return true;
        var plan = mealPlan(TravelRange.search(entity, 8));
        targetFood = null;
        if (plan == null) {
            targetBlock = null;
            if (EventHooks.canEntityGrief(level(), entity)) {
                refuseReachableServing();
                var pilfer = entity.forageTrip().pilfer();
                pilfer.ask(pilfer.picnicToAsk(TravelRange.search(entity, 8)));
            }
            return false;
        }
        if (plan.glassFood() == null) {
            beginFood(plan.food(), plan.bowl());
            return true;
        }
        var glassFood = plan.glassFood();
        var glassPlan = plan.glass();
        targetBlock = null;
        foodGlassTarget = glassFood;
        foodGlassStand = glassPlan.stand();
        foodGlassPane = glassPlan.pane();
        foodGlassLook = !glassPlan.press();
        foodGlassBegUntil = 0;
        task = Task.FOOD_GLASS;
        pursuitTicks = 0;
        int suppressed = GameplayLog.admit(entity, "meal", "glass_food_planned", 400);
        if (suppressed >= 0) GameplayLog.limitedEvent(entity, "meal", suppressed,
                "food behind glass target={} kind={} stand={} pane={} paneBase={} look={} nutrition={} boldness={} distance={}",
                glassFood.getUUID(), glassFood instanceof ItemEntity ? "loose" : "held", GameplayLog.at(glassPlan.stand()),
                glassPlan.pane().toShortString(), glassPlan.pane().getY() - Mth.floor(glassPlan.stand().y), foodGlassLook,
                nutrition, personality.boldness(), entity.distanceTo(glassFood));
        return true;
    }

    private boolean startOutingRest() {
        var here = entity.blockPosition();
        if (!mayLieDown() || !foothold(here) || !SurfaceApproach.supportedGround(entity, entity.position()) || rainOnBody()) return false;
        targetBlock = null;
        task = Task.SLEEP;
        sleepStartEnergy = energy;
        resetSleep();
        outingRest = true;
        GameplayLog.event(entity, "pet", "outing rest begin energy={} band={}", energy, entity.outing().restBand());
        return true;
    }

    /** Lying down: in the own bed when it has one, else where it stands when that is all it has. */
    private boolean startRest() {
        boolean penned = penned();
        // On a migration there is no burrow to walk back to: rest on dry ground where it stands, then walk on.
        if (entity.settlement().underway()) {
            if (foothold(entity.blockPosition()) && restable(entity.blockPosition())) { task = Task.SLEEP; resetSleep(); return true; }
            return false;
        }
        // A slave kept in the waste pit has no bed to go to: it sleeps where it is once it cannot go on (energy 10 or less).
        boolean awaitsCarrier = ParentCarry.awaitsCarrier(entity);
        if (awaitsCarrier && energy > 10) return false;
        targetBlock = penned || awaitsCarrier ? null : homeStand();
        if (targetBlock != null && entity.family().homeCarryDue()) return false;
        boolean bedRefused = targetBlock != null && shutOut(targetBlock);
        if (bedRefused) {
            var nest = FamilyNest.care(entity);
            if (FamilyNest.onOverflowSpot(entity, nest) && !rainOnBody()
                    && quietSite(entity.blockPosition())) {
                SurfaceApproach.halt(entity);
                sleepBeside(nest);
                return true;
            }
            if (yieldsToComfort()) return false;
            var beside = findOverflowSpot(nest, false);
            if (beside != null && walkable(beside)) { overflowSpot = beside; task = Task.HOME; pursuitTicks = 0; return true; }
        }
        var nestOccupancy = targetBlock == null ? null : FamilyNest.bedOccupancy(entity, targetBlock);
        boolean shared = nestOccupancy != null && FamilyNest.shared(entity,targetBlock);
        var spot = nestOccupancy == null ? null : FamilyNest.restPosition(entity, targetBlock);
        boolean atPlace = spot != null && nestOccupancy == Occupancy.INSIDE_SUPPORTED && SurfaceApproach.at(entity, spot);
        // With no free spot in reach it lies down where it is; in its bed that is its place.
        boolean restShort = bedRefused && SurfaceApproach.supportedGround(entity, entity.position()) && !rainOnBody();
        boolean restsHere = restShort && nestOccupancy == Occupancy.PARTIAL || nestOccupancy == Occupancy.INSIDE_SUPPORTED
                && (spot == null || entity.childhood().shouldStayWithParents() && (!shared || atPlace));
        if (bedRefused && !restsHere) targetBlock = null;
        if (targetBlock != null && !restsHere && ( (shared ? !atPlace : entity.distanceToSqr(Vec3.atBottomCenterOf(targetBlock)) > .16) || !restable(entity.blockPosition())
                || nestOccupancy != null && nestOccupancy != Occupancy.INSIDE_SUPPORTED)) {
            if (spentHere(entity.blockPosition())) targetBlock = null;
            else if (yieldsToComfort()) return false;
            else { task = Task.HOME; pursuitTicks = 0; return true; }
        }
        // A slave in the open pit, or shop stock kept without a bed (the oni shop's pens), curls up where it stands at rest
        // time: dry ground is all it has.
        boolean penSleep = (penned || targetBlock == null && entity.status().identity() == Identity.STOCK)
                && dryStand(entity.blockPosition()) && !rainOnBody();
        if (targetBlock != null && !restsHere && settleIntoBed()) {
            if (targetBlock == null) return false;
            task = Task.HOME; pursuitTicks = 0; return true;
        }
        boolean shelteredPerch = homeProvider() == HomeProvider.PREDATOR && targetBlock == null && canFatigueRest();
        if (!quietSite(entity.blockPosition())) return false;
        if (targetBlock != null || energy <= 10 || penSleep || restShort || spentHere(entity.blockPosition())
                || entity.profile().amphibious() && entity.isInWaterOrBubble() && foothold(entity.blockPosition())
                || (shelteredPerch || entity.family().needsMash() && entity.childhood().landed())
                && dryStand(entity.blockPosition()) && restable(entity.blockPosition())) { task = Task.SLEEP; resetSleep(); return true; }
        return false;
    }

    /** A nap is the body's own choice at the end of its tether, not a reflex: the collapse at energy 0 stays the fatigue goal's. */
    private boolean canNap() {
        boolean encountering = entity.getNavigation() instanceof YukkuriGroundNavigation g && g.encountering();
        return !isSleeping() && restWait == 0 && mayLieDown() && !entity.family().stemFoodUrgent() && !temperature.active()
                && napReady && energy > 0 && energy <= 25 && nutrition >= 30 && !encountering && canFatigueRest(false);
    }

    // ---- running task

    /** One tick of the running task (the old goal's continuation, then its step); DONE once the body is free again. */
    public ExecutorGate.Step advance() {
        if (!continueTask()) return ExecutorGate.Step.DONE;
        walkFailed = false;
        tickGoal();
        if (walkFailed) { walkFailed = false; return ExecutorGate.Step.FAILED; }
        return running() ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
    }

    /** Whether the running task still holds; some tasks hand the body to the next one (a sleep to warmth, a nap to a better cover). */
    private boolean continueTask() {
        if (mealTicks() > 0) {
            if (task == Task.FOOD_BEG) endFoodBeg(false);
            return true;
        }
        if (task == Task.NONE) return false;
        if (task == Task.HOME && ParentCarry.awaitsCarrier(entity)) { stopGoal(); return false; }
        if (task == Task.NAP) {
            if (fatigueActive() && canFatigueRest()) return true;
            stopGoal();
            return false;
        }
        if (task == Task.WINTER_FOOD) {
            if (entity.wintering().continueMeal()) {
                if (pursuitTicks >= winterNeedCheckAt) {
                    winterNeedCheckAt = pursuitTicks + 20;
                    if (planWinterPriority()) return true;
                }
                if (!hasUrgentNeed() && familyCareDue()) { stopGoal(); return false; }
                return true;
            }
            stopGoal(); planWait = 0;
            return false;
        }
        if (task == Task.SLEEP && temperature.hasTemporarySleepSite() && !temperature.canSleepAtRefuge()) {
            stopGoal(); return false;
        }
        if (task == Task.TEMPERATURE) {
            if (temperature.canHold()) return true;
            stopGoal(); planWait = 0;
            return false;
        }
        if ((task == Task.SLEEP || task == Task.HOME) && drugSleep() == 0 && temperature.unsafeSleep() && temperature.plan()) {
            walk.stop();
            task = Task.TEMPERATURE; resetSleep(); return true;
        }
        if (task == Task.SLEEP) seekBetterCoverFromSleep();
        if ((task == Task.FOOD || task == Task.FOOD_GLASS || task == Task.FOOD_BEG) && entity.forageTrip().provisioningFirst()) { stopGoal(); return false; }
        // A hurt kin it can see is comforted before the ordinary trip home or bed claim; the comfort goal owns the choice and the session.
        if ((task == Task.HOME || task == Task.CLAIM_BED) && yieldsToComfort()) { stopGoal(); return false; }
        return true;
    }

    /** The winter meal yields to a thirst, a full bowel or a cold that can really be answered. */

    /** Pure progress through the active meal, nap or walk on {@code 0..1}. */
    public double progress() {
        if (mealTicks() > 0) return Math.clamp(mealTicks() / (double) Math.max(1, meal.mealEnd()), 0, 1);
        if (task == Task.NAP && fatigueLength > 0) return Math.clamp(fatigueTicks / (double) fatigueLength, 0, 1);
        if (task == Task.SLEEP || task == Task.NAP || queueTicks > 0 || walkStart == null) return 0;
        var dest = overflowSpot != null ? overflowSpot : targetBlock != null ? Vec3.atBottomCenterOf(targetBlock) : null;
        return dest == null ? 0 : DriveMath.wayCovered(walkStart.distanceTo(dest), entity.position().distanceTo(dest));
    }

    /** Pure mirror of {@link #startRest()}'s cheap gates so {@code life:rest} is not offered only to be declined at begin. */
    private boolean canRestNow() {
        var here = entity.blockPosition();
        if (entity.settlement().underway()) return foothold(here) && restable(here);
        boolean awaitsCarrier = ParentCarry.awaitsCarrier(entity);
        if (awaitsCarrier && energy > 10) return false;
        boolean penned = penned();
        var bed = penned || awaitsCarrier ? null : homeStand();
        if (bed != null && entity.family().homeCarryDue()) return false;
        boolean bedRefused = bed != null && shutOut(bed);
        if (bedRefused) {
            var nest = FamilyNest.care(entity);
            if (FamilyNest.onOverflowSpot(entity, nest) && !rainOnBody() && quietSite(here)) return true;
            if (comfortDue()) return false;
        }
        var nestOccupancy = bed == null ? null : FamilyNest.bedOccupancy(entity, bed);
        boolean shared = nestOccupancy != null && FamilyNest.shared(entity, bed);
        var spot = nestOccupancy == null ? null : FamilyNest.restPosition(entity, bed);
        boolean atPlace = spot != null && nestOccupancy == Occupancy.INSIDE_SUPPORTED && SurfaceApproach.at(entity, spot);
        boolean restShort = bedRefused && SurfaceApproach.supportedGround(entity, entity.position()) && !rainOnBody();
        boolean restsHere = restShort && nestOccupancy == Occupancy.PARTIAL || nestOccupancy == Occupancy.INSIDE_SUPPORTED
                && (spot == null || entity.childhood().shouldStayWithParents() && (!shared || atPlace));
        if (bedRefused && !restsHere) bed = null;
        if (bed != null && !restsHere && ((shared ? !atPlace : entity.distanceToSqr(Vec3.atBottomCenterOf(bed)) > .16)
                || !restable(here) || nestOccupancy != null && nestOccupancy != Occupancy.INSIDE_SUPPORTED)) {
            if (!spentHere(here)) return !comfortDue();
            bed = null;
        }
        if (bed != null) return quietSite(here);
        boolean penSleep = (penned || entity.status().identity() == Identity.STOCK) && dryStand(here) && !rainOnBody();
        boolean shelteredPerch = homeProvider() == HomeProvider.PREDATOR && canFatigueRest();
        return quietSite(here) && (energy <= 10 || penSleep || restShort || spentHere(here)
                || entity.profile().amphibious() && entity.isInWaterOrBubble() && foothold(here)
                || (shelteredPerch || entity.family().needsMash() && entity.childhood().landed()) && dryStand(here) && restable(here));
    }

    /** Sleepy, and nothing keeps it from lying down now: what its want to rest is offered on. */
    boolean mayRest() {
        return !entity.inert() && !entity.isPassenger() && homeProvider().ordinaryRestAllowed(this) && wantsOrdinarySleep()
                && (!temperature.unsafeSleep() || coldPaperSleepAllowed()) && (!ParentCarry.awaitsCarrier(entity) || energy <= 10)
                && canRestNow();
    }
    /** Whether the life sleep would accept this spot now (and stay asleep here), so another goal that holds it up (a prowl) lets go. */
    public boolean wantsRest() {
        var here = entity.blockPosition();
        return wantsOrdinarySleep() && homeProvider().ordinaryRestAllowed(this)
                && (!temperature.unsafeSleep() || coldPaperSleepAllowed())
                && quietSite(here) && !rainOnBody()
                && (energy <= 10 || spentHere(here) || entity.profile().amphibious() && entity.isInWaterOrBubble() && foothold(here));
    }
    /** Too spent to go for food, on valid footing: it lies down there, no roof or home needed. */
    private boolean spentHere(BlockPos here) {
        return spentHungry() && foothold(here) && !rainOnBody();
    }
    private boolean wantsOrdinarySleep() {
        return !entity.family().stemFoodUrgent() && restWait == 0 && drowsy() && mayLieDown()
                && !(inStorm() && energy > 15)
                && !entity.family().mealAwaits() && needWakeCause() == null;
    }

    /**
     * A hurt kin this body can see takes it before an ordinary trip home or bed claim: the errand does not start, and the comfort
     * goal decides on the next planning tick (it owns the roll and the session). An urgent need never yields.
     */
    private boolean yieldsToComfort() {
        if (!comfortDue()) return false;
        entity.woundComfort().noticeNow();
        return true;
    }
    /** A hurt kin in sight would be comforted first; an urgent need of its own never yields. Reads only. */
    private boolean comfortDue() { return !hasUrgentNeed() && entity.woundComfort().kinToComfort(); }

    private boolean planBedClaim(boolean penned, boolean wantsRest) {
        if (penned || entity.isPassenger() || entity.settlement().underway() || hasUrgentNeed() || entity.social().canContinue()) return false;
        if (yieldsToComfort()) return false;
        var bed = home.unclaimedSingleBed(wantsRest || restTime() || rainOutside() && !covered(entity.blockPosition()));
        if (bed == null) return false;
        targetBlock = bed;
        task = Task.CLAIM_BED; pursuitTicks = 0;
        GameplayLog.event(entity,"home","approaching unclaimed bed nest={} side={}",targetBlock,
                NestDoorway.bed(entity,targetBlock).entrance());
        return true;
    }

    /**
     * Lying down in its own graded bed it first looks it over (NestComfort.settle): true while that reaction plays, the body
     * staying in the bed and lying down after it, or when it refused the bed and stays up for now (restWait); the next look
     * after a refusal gives in. A recent look is not repeated.
     */
    private boolean settleIntoBed() {
        var bed = FamilyNest.care(entity);
        if (bed == null || !bed.getBlockPos().equals(targetBlock) || bed.grade() == 0) return false;
        long now = level().getGameTime();
        boolean recent = bedLook != null && bedLook.bed().equals(bed.getBlockPos())
                && bedLook.grade() == bed.grade() && now - bedLook.tick() < BED_LOOK_MEMORY;
        if (recent && !bedLook.refused()) return looksOver(targetBlock);
        var look = NestComfort.settle(entity, bed, recent, energy);
        bedLook = new BedLook(bed.getBlockPos(), bed.grade(), now, look.delay(), look.refused());
        if (look.refused()) { restWait = look.delay(); targetBlock = null; }
        return look.delay() > 0;
    }
    /** That look is under way: the body has its place in this bed, where it came to in it. */
    boolean looksOver(BlockPos bed) {
        return bedLook != null && !bedLook.refused() && bedLook.bed().equals(bed) && level().getGameTime() - bedLook.tick() < bedLook.delay();
    }
    /** Unmet needs are not prohibitions on food: only an executable higher-priority plan takes over. */
    private boolean planWinterPriority() {
        if (needsDrink()) {
            var water = home.nearestDrink(true);
            if (water != null) {
                entity.wintering().stopMeal();
                beginDrinkAt(water);
                return true;
            }
        }
        if (toiletPressure() >= 70 && planToilet()) { entity.wintering().stopMeal(); return true; }
        if (temperature.unsafeSleep() && temperature.plan()) {
            walk.stop();
            entity.wintering().stopMeal(); task = Task.TEMPERATURE; pursuitTicks = 0; return true;
        }
        return false;
    }
    private boolean followsRule(Ability ability) {
        if (!entity.pet().isPet() || nutrition < 15 || energy < 15) return true;
        return entity.skills().attempt(ability) == Attempt.DONE;
    }
    /** A need for which even a resident that shut itself in goes out. */
    public boolean toiletCalls() { return toiletPressure() >= 70 && !entity.isPassenger() && toiletTripWorthIt(); }
    /** Whether either urge has somewhere to go: a toilet it can use, or a hold already so hard that the ground will do. Reads only. */
    private boolean toiletTripWorthIt() {
        boolean pet = Custody.view(entity).owner() != null || home() != null && !naturalHome();
        for (var kind : ToiletNeeds.Kind.values()) {
            float pressure = toiletNeeds.pressure(kind);
            if (pressure >= 40 && available(kind) && (pressure >= (takenToToilet() ? 40 : pet ? 90 : 70) || home.nearestToilet(kind) != null)) return true;
        }
        return false;
    }
    private boolean planToilet() {
        // A wrapped body cannot go by itself; someone has to take the wrap off.
        if (entity.isPassenger() || wrappedUp()) return false;
        var first = leadingToiletNeed();
        var other = first == ToiletNeeds.Kind.STOOL ? ToiletNeeds.Kind.URINE : ToiletNeeds.Kind.STOOL;
        boolean planned = planToilet(first) || planToilet(other);
        // The urge starts with the real trip (or the decision to go on the spot): one trigger for face, line and movement.
        if (planned) {
            urgeStage = urgeStage();
            leaked = false;
            sayUrge(toiletKind == ToiletNeeds.Kind.URINE ? "need_toilet_urine" : "need_toilet");
        }
        return planned;
    }

    /** The urge announcements are performance lines (priority 2), not held back by a neighbour's quiet gap; the leak line ranks 3 by its own event
     *  (an involuntary accident), so it breaks in on the urge line it follows. */
    private void sayUrge(String event) { if (entity.speakCue(event, null, 2)) urgeLine = event; }
    /** How hard the hold is: the real pressure picks the band, a young body one band harder. */
    private int urgeStage() {
        float pressure = toiletNeeds.pressure(toiletKind);
        int stage = pressure < 60 ? 0 : pressure < 85 ? 1 : 2;
        return Math.min(2, entity.family().adult() ? stage : stage + 1);
    }
    private boolean walkingToToilet() { return (task == Task.TOILET || task == Task.GROUND_TOILET) && toiletTicks == 0; }
    /** The holding face of the walk (ACTIVITY rank), "" when the body is not on a toilet trip. */
    public String urgeFace() {
        if (!walkingToToilet() || entity.isPassenger()) return "";
        return StateOverrides.activity("toilet.urge", switch (urgeStage()) {
            case 0 -> "mild";
            case 1 -> personality.selfControl() < 50 ? "squirm" : "endure";
            default -> "desperate";
        });
    }
    private void tickLeakCare() {
        if (!(level() instanceof ServerLevel server) || leakCareChild == null || server.getGameTime() >= leakCareUntil
                || !(server.getEntity(leakCareChild) instanceof YukkuriEntity child) || !child.isAlive()) {
            leakCareChild = null; leakCarePuddle = null; stopGoal(); return;
        }
        double reach = (entity.getBbWidth() + child.getBbWidth()) * 0.5 + 0.55;
        if (entity.distanceToSqr(child) > reach * reach) {
            if (!walkTo(child.blockPosition(), 1.0, () -> entity.distanceToSqr(child) <= reach * reach)) {
                leakCareChild = null; leakCarePuddle = null; stopGoal();
            }
            return;
        }
        SurfaceApproach.halt(entity);
        entity.getLookControl().setLookAt(child, 30, 30);
        child.life().changeHygiene(leakCareClean ? 25f : 10f);
        child.mind().add(-6f, "parent_leak_care");
        int wiped = leakCareClean && leakCarePuddle != null ? UrinePuddles.cleanNear(server, leakCarePuddle, 1.5) : 0;
        Performances.play(entity, "joy.pee_parent_comfort", Facts.of("pee_parent_comfort").to(child));
        GameplayLog.event(entity, "leak", "parent_care child={} clean={} puddle_wiped={}", child.getUUID(), leakCareClean, wiped);
        leakCareChild = null; leakCarePuddle = null; leakCareUntil = 0;
        stopGoal();
    }

    private void tickUrge() {
        holdOrLeak();
        int stage = urgeStage();
        if (stage <= urgeStage || !walkingToToilet()) return;
        urgeStage = stage; // a bolder body announces each harder band again; a timid one only squirms
        if (NeedWarnings.insistence(personality.temperament()) >= Temperament.LOW35)
            sayUrge(toiletKind == ToiletNeeds.Kind.URINE ? "need_toilet_urine" : "need_toilet");
    }
    /** A body that is holding a full load and cannot reach its place lets go where it stands, after a self-control wait. */
    private void holdOrLeak() {
        if (toiletNeeds.pressure(toiletKind) < 100 || toiletAccident && task == Task.GROUND_TOILET && entity.blockPosition().equals(targetBlock)) return;
        if (pursuitTicks < 20 + personality.selfControl()) return;
        var here = entity.blockPosition();
        if (!dryStand(here)) return;
        GameplayLog.event(entity, "needs", "toilet leak on the way pressure={} kind={} self_control={} walked={}",
                toiletNeeds.pressure(toiletKind), toiletKind, personality.selfControl(), pursuitTicks);
        targetBlock = here; task = Task.GROUND_TOILET; toiletTicks = pursuitTicks = 0;
        toiletPit = false; toiletPitCell = null; toiletAccident = true; leaked = true;
        sayUrge("leak");
        entity.mind().wetLeak();
    }
    /** One log line per beat of the toilet performance with the face the arbiter showed for it. */
    public void observeUrge(String shown) {
        String beat, line;
        // The release tick still counts its toilet ticks: the relief reaction is the beat the body actually shows.
        String reacted = entity.reactionEvent();
        if (NativeDialogue.isToiletDone(reacted)) { beat = "relief"; line = reacted; }
        else if (walkingToToilet()) { beat = leaked ? "leak" : "urge"; line = urgeLine; }
        else if (toiletTicks > 0) { beat = toiletAccident ? "accident" : "strain"; line = ""; }
        else { shownUrge = ""; urgeLine = ""; return; }
        long traceAt = entity.leakTraceAt();
        boolean skin = traceAt >= 0 && ExcitedLeak.opacity(entity.level().getGameTime() - traceAt) > 0;
        String key = beat + "/" + shown + "/" + urgeStage + "/" + line + "/" + skin;
        if (key.equals(shownUrge)) return;
        shownUrge = key;
        GameplayLog.event(entity, "needs", "beat={} face={} line={} kind={} pressure={} self_control={} adult={} skin={}",
                beat, shown, line.isEmpty() ? "none" : line, toiletKind, toiletKind == null ? 0 : toiletNeeds.pressure(toiletKind),
                personality.selfControl(), entity.family().adult(), skin ? "flow" : "none");
    }

    private boolean planToilet(ToiletNeeds.Kind kind) {
        float pressure = toiletNeeds.pressure(kind);
        if (pressure < 40 || !available(kind)) return false;
        toiletKind = kind;
        var toilet = home.nearestToilet(kind);
        var here = entity.blockPosition();
        boolean pet = Custody.view(entity).owner() != null || home() != null && !naturalHome();
        var spot = kind == ToiletNeeds.Kind.STOOL && toilet == null && !pet && pressure >= 70 ? GroupPits.spot(entity) : null;
        var destination = toilet != null ? toilet : spot != null ? spot.stand() : null;
        boolean groundReady = pressure >= 70 && !takenToToilet() && dryStand(here) && !GroupPits.inCells(GroupPits.avoidedCells(entity), here);
        if (groundReady && destination != null) {
            double distance = Math.sqrt(here.distSqr(destination));
            double impatience = .40 + .25 * SocialDisposition.ramp(distance, 1, 8)
                    + .20 * SocialDisposition.ramp(pressure, 70, 100);
            // A colony that keeps a pit slave prefers the pit: the self-control that holds back soiling the ground is asked 20 points less.
            int shift = SettlementData.get((ServerLevel)level()).hasSlave(entity.settlement().group(), entity.getUUID()) ? 20 : 0;
            double restraint = .30 + .55 * SocialDisposition.ramp(personality.selfControl(), 35 - shift, 70 - shift)
                    + .45 * SocialDisposition.ramp(entity.skills().grade(Ability.TOILET), 0, 3);
            if (impatience > restraint) {
                targetBlock = here;
                task = Task.GROUND_TOILET; toiletTicks = pursuitTicks = 0;
                toiletPit = false; toiletPitCell = null; toiletAccident = true;
                GameplayLog.event(entity, "needs", "toilet skipped destination={} ground={} pressure={} impatience={} restraint={}",
                        destination, here, pressure, impatience, restraint);
                return true;
            }
        }
        if (toilet != null) {
            targetBlock = toilet;
            task = Task.TOILET; toiletTicks = pursuitTicks = 0; toiletAccident = false; return true;
        }
        if (pressure < (takenToToilet() ? 40 : pet ? 90 : 70)) return false;
        targetBlock = null; toiletPit = false; toiletPitCell = null;
        // A community member goes to the group's pit; lone wild yukkuri and families use ground away from home.
        if (spot != null) {
            targetBlock = spot.stand(); toiletPit = true; toiletPitCell = spot.pit(); toiletAccident = false;
            task = Task.GROUND_TOILET; toiletTicks = pursuitTicks = 0;
            GameplayLog.event(entity,"needs","toilet pit trip start pit={} stand={} distance={} bladder={} portions={}",spot.pit(),spot.stand(),
                    String.format("%.1f",Math.sqrt(spot.stand().distSqr(entity.blockPosition()))),pressure,GroupPits.waste((ServerLevel)level(),spot.pit()));
            return true;
        }
        var found = foundShelter();
        if (found != null && dryStand(found.entrance()) && reachable(found.entrance(), false)) {
            targetBlock = found.entrance(); task = Task.GROUND_TOILET; toiletTicks = pursuitTicks = 0; toiletAccident = false;
            return true;
        }
        if (!pet) {
            var avoidedPit = GroupPits.avoidedCells(entity);
            var candidates = new ArrayList<BlockPos>();
            for (BlockPos candidate : BlockPos.betweenClosed(entity.blockPosition().offset(-4,0,-4),entity.blockPosition().offset(4,0,4))) {
                if (home() != null && home().dimension().equals(level().dimension()) && candidate.distSqr(home().pos()) < 16) continue;
                if (GroupPits.inCells(avoidedPit, candidate) || !dryStand(candidate)) continue;
                if (!level().getEntitiesOfClass(ItemEntity.class,new AABB(candidate).inflate(1),i->acceptsFood(i.getItem())).isEmpty()) continue;
                candidates.add(candidate.immutable());
            }
            candidates.sort(Comparator.comparingDouble(c -> c.distSqr(entity.blockPosition())));
            for (int i = 0; i < Math.min(6, candidates.size()) && targetBlock == null; i++) if (reachable(candidates.get(i), false)) targetBlock = candidates.get(i);
        }
        toiletAccident = pet || targetBlock == null;
        if (targetBlock == null && groundReady) targetBlock = here;
        if (targetBlock == null) return false;
        task = Task.GROUND_TOILET; toiletTicks = pursuitTicks = 0; return true;
    }
    public void tickGoal() {
        // The goal selector stops this goal only at its next full tick (every second tick); a bout that took the body does not wait for it.
        if (entity.groupInteraction().active()) return;
        if (mealTicks() > 0 && !garbage.rummaging()) { entity.getNavigation().stop(); return; }
        if (entity.isPanicking() || entity.isCommandPlaying() || entity.inHostileWater()) { stopGoal(); return; }
        if (guardingDish()) { SurfaceApproach.halt(entity); return; }
        pursuitTicks++;
        if (walkingToToilet()) tickUrge();
        switch (task) {
            case GARBAGE -> { if (!garbage.tick()) stopGoal(); }
            case LEAK_CARE -> tickLeakCare();
            case STALL -> { if (!stallTheft.tick()) { walkFailed = stallTheft.failed(); stopGoal(); } }
            case RAID -> { if (!denRaid.tick()) stopGoal(); }
            case CROP -> {
                if (!Grazing.streetForager(entity) || !canEat() || !Grazing.cropAt(entity, targetBlock)) {
                    stopGoal();
                } else if (Grazing.reachesCrop(entity, targetBlock)) {
                    entity.getNavigation().stop();
                    entity.getLookControl().setLookAt(targetBlock.getX()+.5, targetBlock.getY()+.25, targetBlock.getZ()+.5);
                    if (++cropLook >= 20 && !Grazing.biteCrop(entity, targetBlock)) stopGoal();
                } else {
                    cropLook = 0;
                    if (!walkTo(targetBlock, 1, () -> Grazing.reachesCrop(entity, targetBlock))) stopGoal();
                }
            }
            case TEMPERATURE -> {
                if (!temperature.tickGoal()) stopGoal();
                else if (!entity.family().stemFoodUrgent() && restWait == 0 && drowsy() && mayLieDown()
                        && temperature.beginSleepAtRefuge()) {
                    task = Task.SLEEP; resetSleep(); targetBlock = null;
                }
            }
            case NAP -> {
                tickFatigueRest();
                if (!fatigueActive() && task == Task.NAP) task = Task.NONE;
            }
            case DRINK -> tickDrink();
            case FOOD -> seekFood();
            case FOOD_GLASS -> seekFoodAtGlass();
            case FOOD_BEG -> tickFoodBeg();
            case WINTER_FOOD -> { if (!entity.wintering().tickMeal()) stopGoal(); }
            case HOME -> {
                if (entity.isPassenger()) { stopGoal(); homeWait = 0; return; }
                boolean passing = entity.getNavigation() instanceof YukkuriGroundNavigation g && g.passing();
                // Under way as at the start it goes first for a young that waits to be carried in: that one may stand in the way in.
                if (targetBlock == null || hungerCalls() && !passing || pursuitTicks % 10 == 1 && entity.family().homeCarryDue(true)) {
                    stopGoal(); homeWait = 0; return;
                }
                if (overflowSpot != null) {
                    var care = FamilyNest.care(entity);
                    var spotCell = BlockPos.containing(overflowSpot);
                    if (care == null || !care.getBlockPos().equals(targetBlock) || Sky.rainOnStand(entity, spotCell) || !quietSite(spotCell)) {
                        stopGoal(); homeWait = 0; return;
                    }
                    if (SurfaceApproach.at(entity, overflowSpot) && FamilyNest.onOverflowSpot(entity, care)) {
                        walk.stop();
                        SurfaceApproach.halt(entity);
                        if (wantsOrdinarySleep()) sleepBeside(care);
                        else {
                            SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), care.centre()));
                            task = Task.NONE; targetBlock = null; overflowSpot = null; planWait = 0;
                        }
                    } else if (SurfaceApproach.arrived(entity, overflowSpot) || FamilyNest.crowdedOverflowSpot(entity, overflowSpot)
                            || !leads(overflowSpot, 1, () -> SurfaceApproach.arrived(entity, overflowSpot))) {
                        stopGoal(); homeWait = 0;
                    }
                    return;
                }
                var nestOccupancy = FamilyNest.bedOccupancy(entity, targetBlock);
                boolean inBed = nestOccupancy == Occupancy.INSIDE_SUPPORTED, shared = nestOccupancy != null && FamilyNest.shared(entity,targetBlock);
                var spot = FamilyNest.restPosition(entity,targetBlock);
                // In the bed without room to move, a body curls up where it stands; so does a dependent in a bed it shares with nobody.
                boolean restingHere = inBed && (spot == null || !shared && entity.childhood().shouldStayWithParents());
                if (!restable(targetBlock) || !restingHere && (spot == null || !shared && !dryStand(targetBlock))) { stopGoal(); homeWait = 0; return; }
                // Vanilla pathing ends up to ~0.55 block short of the last node, so the final step is steered
                // on the supported surface; otherwise the 0.4-block arrival test below could never be met.
                if (!restingHere && !settled(targetBlock, spot, shared)) {
                    if (leads(spot, 1.15, () -> settled(targetBlock, spot, shared))) return;
                    // Held up in the bed it lies down where it is; trapped in another nest behind a blocked exit it sleeps beside the blocker when sleepy and safe.
                    if (!inBed) {
                        var trapped = NestDoorway.leaving(entity);
                        if (trapped != null && entity.getNavigation() instanceof YukkuriGroundNavigation g && g.refuses(spot)) {
                            if (wantsOrdinarySleep() && SurfaceApproach.supportedGround(entity, entity.position())
                                    && !rainOnBody() && quietSite(entity.blockPosition())) {
                                walk.stop();
                                SurfaceApproach.halt(entity);
                                GameplayLog.event(entity, "home", "nest exit sleep beside nest={} at={} reason=exit_blocked",
                                        trapped.getBlockPos(), GameplayLog.at(entity.position()));
                                targetBlock = null; overflowSpot = null; task = Task.SLEEP; resetSleep();
                                return;
                            }
                            walkFailed = true;
                        }
                        stopGoal();
                        return;
                    }
                }
                if (!restingHere && !restable(entity.blockPosition())) { stopGoal(); return; }
                walk.stop();
                SurfaceApproach.halt(entity);
                if (wantsOrdinarySleep()) {
                    if (planBedClaim(penned(), true)) return;
                    // Arrived to sleep: it looks its own bed over first (it may stay up a while, see settleIntoBed).
                    if (!settleIntoBed()) { task = Task.SLEEP; resetSleep(); }
                    else if (targetBlock == null) { task = Task.NONE; planWait = 0; }
                }
                // Awake arrival ends the trip, even while rain continues above the roof.
                else { task = Task.NONE; targetBlock = null; planWait = 0; }
            }
            case CLAIM_BED -> {
                if (entity.isPassenger()) { stopGoal(); return; }
                approachUnclaimedBed();
            }
            case TOILET -> {
                if (wrappedUp() || !available(toiletKind)) { stopGoal(); return; }
                if (targetBlock == null || !(level().getBlockEntity(targetBlock) instanceof CareBlockEntity care) || care.kind() != CareBlock.Kind.TOILET) {
                    stopGoal(); return;
                }
                if (toiletTicks < ToiletContact.DROP_TICKS && (toiletNeeds.pressure(toiletKind) < 40 || ToiletContact.facilitySeat(entity, targetBlock, toiletKind) == null)) { stopGoal(); return; }
                if (toiletTicks >= ToiletContact.DROP_TICKS || ToiletContact.approachFacility(entity, targetBlock, toiletKind,
                        seat -> walkTo(seat, 1, () -> SurfaceApproach.arrived(entity, seat)), walk::stop)) {
                    toiletTicks++;
                    // The stool leaves the anus at the end of the second push; the clip then relaxes for a few ticks.
                    if (toiletTicks == ToiletContact.DROP_TICKS) {
                        float before = toiletNeeds.pressure(toiletKind);
                        if (ToiletContact.facilityContact(entity, targetBlock, toiletKind) && toiletNeeds.release(toiletKind,
                                () -> care.relieve(DetachedItems.waste(entity)), () -> ToiletContact.urinate(entity, targetBlock, false, false))) {
                            if (toiletKind == ToiletNeeds.Kind.STOOL) wrapStrain.released();
                            personality.relieveFear();
                            Performances.play(entity, "joy.toilet_relief", Facts.of("toilet_done"));
                            entity.pet().routineCompleted(Ability.TOILET);
                            GameplayLog.event(entity,"needs","relieved source=facility at={} kind={} pressure={} -> {} volume={}",targetBlock,toiletKind,before,toiletNeeds.pressure(toiletKind),care.waste());
                        } else { stopGoal(); return; }
                    }
                    if (toiletTicks >= ToiletContact.RELEASE_TICKS) stopGoal();
                } else toiletTicks = 0;
            }
            case GROUND_TOILET -> {
                if (wrappedUp() || !available(toiletKind)) { stopGoal(); return; }
                if (targetBlock == null || !dryStand(targetBlock)) {
                    if (toiletPit && targetBlock != null) GroupPits.refuse(entity, "cell_lost", targetBlock);
                    stopGoal(); return;
                }
                if (toiletTicks >= ToiletContact.DROP_TICKS) {
                    if (++toiletTicks >= ToiletContact.RELEASE_TICKS) stopGoal();
                    return;
                }
                // Another one gets to that edge first: it goes to a free one.
                if (toiletPit && toiletTicks == 0 && pursuitTicks % 20 == 0 && GroupPits.taken(entity, targetBlock)
                        && GroupPits.spot(entity) instanceof GroupPits.Spot free) {
                    walk.stop();
                    targetBlock = free.stand(); toiletPitCell = free.pit();
                    GameplayLog.event(entity, "needs", "toilet pit stand changed pit={} stand={}", toiletPitCell, targetBlock);
                }
                if (toiletPit && toiletPitCell != null && !pitBankReady()) { toiletTicks = 0; return; }
                if (toiletPit && toiletPitCell != null || pursuitTicks >= URGE_TICKS && entity.onGround() && atGroundStand()) {
                    SurfaceApproach.halt(entity);
                    if (++toiletTicks == 1) {
                        if (toiletPit) GameplayLog.event(entity,"needs","toilet pit edge reached stand={} pit={} portions={}",targetBlock,toiletPitCell,
                                GroupPits.waste((ServerLevel)level(),toiletPitCell));
                    }
                    if (toiletTicks == ToiletContact.DROP_TICKS) {
                        // From the anus of this very model at this moment of the clip (see ToiletContact.anus); at the pit the portion lands in the pit cell behind it.
                        float before = toiletNeeds.pressure(toiletKind);
                        if (toiletNeeds.release(toiletKind,
                                () -> ToiletContact.drop(entity, ToiletContact.anus(entity, ToiletContact.DROP_TICKS), toiletPit ? toiletPitCell : null),
                                () -> ToiletContact.urinate(entity, targetBlock, true, toiletAccident))) {
                            if (toiletKind == ToiletNeeds.Kind.STOOL) wrapStrain.released();
                            personality.relieveFear();
                            GameplayLog.event(entity,"needs","relieved source={} at={} kind={} pressure={} -> {} accident={}",toiletPit?"pit":"ground",targetBlock,toiletKind,before,toiletNeeds.pressure(toiletKind),toiletAccident);
                            if (toiletAccident) {
                                hygiene = Math.max(0,hygiene-20);
                                entity.pet().lessons().performed(Ability.TOILET, false);
                                if (entity.pet().isPet()) entity.mind().feeling().petAftermath(PetAftermath.Kind.TOILET, targetBlock);
                            }
                            if(toiletAccident)Performances.play(entity, "sad.toilet_accident", Facts.of("toilet_accident")); // an accident is not relief
                            else Performances.play(entity,"joy.toilet_done",Facts.of("toilet_done"));
                            if (toiletPit) {
                                entity.settlement().society().pitExcreted();
                                entity.skills().practise(Ability.TOILET, 1, "daily");
                            }
                        } else { stopGoal(); return; }
                    }
                    if (toiletTicks >= ToiletContact.RELEASE_TICKS) stopGoal();
                } else {
                    toiletTicks=0;
                    if(!walkTo(targetBlock,1,this::atGroundStand)){ if(toiletPit)pitWalkFailed(); stopGoal(); }
                }
            }
            case SLEEP -> {
                if (temperature.hasTemporarySleepSite() && !temperature.canSleepAtRefuge()) { stopGoal(); break; }
                if(rainOnBody()){doses.clearDrugSleep();stopGoal();homeWait=0;break;}
                entity.getNavigation().stop(); sleepTicks++;
                if (sleepTicks == 1) { sleepStartEnergy = energy; entity.speak("sleep"); }
                entity.keepsake().onSleepTick(sleepTicks, wakeAt > 0);
                boolean drugged = drugSleep() > 0;
                if(drugged){doses.tickDrugSleep();sleepTicks=Math.min(sleepTicks,600);}
                // Where it lies in its bed is its place: only rolling or being pushed onto the rim or off it ends the sleep.
                // Sampled once a second, not every tick, so a sleeping body costs no geometry work per tick.
                var site = targetBlock != null ? targetBlock : entity.blockPosition();
                boolean sampleBed = sleepTicks % 20 == 0;
                if (sampleBed && !drugged && !quietSite(entity.blockPosition())) { stopGoal(); break; }
                var nestOccupancy = sampleBed ? FamilyNest.bedOccupancy(entity, site) : null;
                // One that found no room lies as close to its bed as it got.
                if (targetBlock == null && nestOccupancy != Occupancy.INSIDE_SUPPORTED && homeStand() != null) nestOccupancy = null;
                if (nestOccupancy != null && !nestOccupancy.entered()) {
                    GameplayLog.limited(entity, "home", "nest_not_inside", 200,
                            "sleep stopped reason=nest_not_inside nest={} occupancy={} ticks={}", site, nestOccupancy, sleepTicks);
                    stopGoal(); break;
                }
                if (sampleBed) {
                    var bed = nestOccupancy == null ? null : FamilyNest.care(entity);
                    bedRead = bed != null && bed.getBlockPos().equals(site) && bed.grade() > 0 ? NestComfort.read(entity, bed.grade()) : null;
                }
                if (sleepTicks == 20) {
                    GameplayLog.event(entity,"sleep","begin source=life occupancy={} bed={} at={} energy={} nutrition={} drugTicks={} reason={}",
                            nestOccupancy == null ? "none" : nestOccupancy.name(), nestOccupancy == null ? "none" : site, GameplayLog.at(entity.position()),
                            energy,nutrition,drugSleep(),restTime()?"rest_time":"energy");
                }
                if (sleepTicks >= 20 && wakeAt == 0) {
                    float rest = .5f * (bedRead == null ? 1 : bedRead.rest());
                    energy = Math.min(100, energy + (entity.family().repressed() && !drugged ? .8f * rest : rest));
                }
                // Waking rested it lies there one long stretch and yawn (the wake clip); hunger gets it straight up to eat.
                int stretch = ClipMarkers.of(Behaviors.WAKE).length();
                if (drugged && drugSleep() == 0) { wakeAt = sleepTicks + stretch; wakeCause = "drug_ended"; } // a drug's sleep wakes right as it wears off, never as rested
                else if (wakeAt == 0 && drugSleep() == 0) {
                    // Real needs end a sleep at once, with the thresholds the daytime plan uses (checked once a second, like the nest sample).
                    String need = sleepTicks % 20 == 0 ? needWakeCause() : null;
                    if (outingRest && !entity.outing().escorted()) wakeNow("outing_ended");
                    else if (sleepTicks >= sleepDuration() && nutrition < 15) wakeNow("hunger");
                    else if (need != null) wakeNow(need);
                    // A sleep taken at its own rest time (the night, or a house body's day) goes on past the full stretch, so a night sleep
                    // lasts until that time is over; the rested wake clip then runs as usual.
                    else if (sleepTicks >= SLEEP_TICKS && !sleepsOn()) wakeAt = sleepTicks + stretch;
                }
                if (wakeAt > 0 && sleepTicks >= wakeAt) {
                    // The sleep ran past a full one only because its sleep time was still on, so it got up at that time's end (dawn; dusk for a
                    // house body). [sleep] end is the one line a playtest asks "why did it wake" of.
                    String cause = wakeCause != null ? wakeCause : sleepTicks > SLEEP_TICKS + stretch ? "rested_dawn" : "rested";
                    int slept = sleepTicks;
                    GameplayLog.event(entity,"sleep","end source=life cause={} night={} ticks={} energy={} nutrition={} stretched={}",
                            cause,level().isNight(),slept,energy,nutrition,slept > SLEEP_TICKS);
                    temperature.stop();
                    task = Task.NONE; restWait = restInterval(); resetSleep();
                    if (cause.startsWith("rested")) entity.mind().feeling().easedBySleep(slept);
                    // "Good morning" greets a rested wake only; a hunger, thirst, toilet or child's call that broke the sleep says nothing of it.
                    if(!entity.family().woke())Performances.play(entity, "neutral.wake", Facts.of(cause.startsWith("rested") ? SpeechTiming.awakeEvent(level().getDayTime()) : ""));
                }
            }
            default -> { }
        }
    }

    public boolean freeToAnswerShelter() {
        return !penned() && !ParentCarry.awaitsCarrier(entity) && !entity.family().active()
                && !thirstUrgent() && !toiletUrgent() && !foundCover.seekingStreetRoof();
    }
    /** Only a missing way gives the pit up for a while. Bodies in the lane or on the stand move on: the next trip may find it open. */
    private void pitWalkFailed() {
        if (!SurfaceApproach.groundLeadsTo(entity, Vec3.atBottomCenterOf(targetBlock))) GroupPits.refuse(entity, "no_path", targetBlock);
    }
    /**
     * The pit trip's last steps: reach the bank cell, step to its brink and turn the back to the pit. False while still on the way
     * (the caller waits); a member that comes no nearer to the brink lets go where it stands on the bank.
     */
    private boolean pitBankReady() {
        boolean resident = entity.settlement().duties().pit().slave();
        if (!resident && targetBlock.getY() <= toiletPitCell.getY()) { stopGoal(); return false; }
        BooleanSupplier onBank = () -> entity.onGround() && entity.position().subtract(Vec3.atBottomCenterOf(targetBlock)).horizontalDistanceSqr() <= 1.0;
        if (!onBank.getAsBoolean()) {
            if (!walkTo(targetBlock, 1, onBank)) { pitWalkFailed(); stopGoal(); }
            return false;
        }
        var edge = GroupPits.edgePoint(entity, targetBlock, toiletPitCell);
        BooleanSupplier onBrink = () -> SurfaceApproach.arrived(entity, edge);
        if (toiletTicks == 0 && !onBrink.getAsBoolean()) {
            if (walk.admits(entity, edge) && leads(edge, 1, onBrink)) return false;
            // The brink stays out of reach: only the rim cell itself will do instead.
            if (!resident && !targetBlock.equals(entity.blockPosition())) { pitWalkFailed(); stopGoal(); return false; }
        }
        SurfaceApproach.halt(entity);
        float away = SurfaceApproach.yaw(entity.position(), entity.position().add(targetBlock.getX() - toiletPitCell.getX(), 0, targetBlock.getZ() - toiletPitCell.getZ()));
        SurfaceApproach.face(entity, away);
        return Math.abs(Mth.wrapDegrees(entity.getYRot() - away)) <= 6;
    }
    /** The bank cell of the group's pit it is going to or stands on, or null. */
    public BlockPos pitStand() { return task == Task.GROUND_TOILET && toiletPit ? targetBlock : null; }
    /** A slave kept in its group's waste pit lives on what lies there (settlement/PitSlave): no food or bed errands outside it. */
    private boolean penned() { return entity.settlement().duties().pit().penned(); }

    boolean servingRouteAvailable(Vec3 source) {
        var block = BlockPos.containing(source);
        var held = heldServings.get(block);
        if (held != null && !held.getAsBoolean()) {
            heldServings.remove(block);
            refusedServings.remove(block);
        }
        if (refusedServingFrom == null || entity.distanceToSqr(refusedServingFrom) >= 4) return true;
        var refused = refusedServings.get(block);
        return refused == null || refused.distanceToSqr(source) >= .16;
    }

    // ==== drink and dish guard ====
    private void beginDrinkAt(BlockPos water) {
        targetBlock = water;
        task = Task.DRINK;
        drinkTicks = pursuitTicks = queueTicks = 0;
        resetDishGuardState();
        queueBudget = personality.waitingTicks();
        bowlStand = null;
    }

    private void tickDrink() {
        if (!MouthGates.allowsDrink(mouthFree())) { stopGoal(); return; }
        var source = home.drinkSource(targetBlock);
        if (source == null) { stopGoal(); return; }
        // An empty dish is only known once the body sees it; until then it keeps walking.
        if (source.empty() && Senses.sees(entity, targetBlock, Cue.Need.WATER)) { refuseEmptyDrink(); return; }
        var waterer = source.waterer();
        if (waterer != null) {
            if (!drinkAtWaterer()) return;
        } else {
            if (entity.status().reactions().weather().avoidsFloodWater(targetBlock)
                    || io.github.longshou.mcyukkuri.status.WeatherReaction.approachingWaterAt(level(), entity.blockPosition(), 2) != null) {
                stopGoal();
                return;
            }
            // Arriving a little off the stand's middle she can hang over the water; she steps in to the middle of the cell, where the
            // sole is held on every side, before she drinks (and so before anything else moves her from that rim).
            if (entity.onGround() && SurfaceApproach.overWater(entity)
                    && SurfaceApproach.tryStraightStep(entity, Vec3.atBottomCenterOf(entity.blockPosition()), 1)) {
                drinkTicks = 0;
                return;
            }
            if (!atDrink()) {
                drinkTicks = 0;
                var stand = home.drinkStand(targetBlock);
                if (stand == null || !walkTo(stand, 1, this::atDrink)) stopGoal();
                return;
            }
            entity.getNavigation().stop();
            entity.getLookControl().setLookAt(targetBlock.getX()+.5,targetBlock.getY()+.4,targetBlock.getZ()+.5,20,20);
        }
        if (++drinkTicks < DRINK_TICKS) return;
        int waterBefore = waterer == null ? 0 : waterer.water();
        if (!source.spendWater()) { refuseEmptyDrink(); return; }
        float before = dryness;
        drink(30);
        if (waterer != null) {
            GameplayLog.event(entity, "needs", "drink source={} kind=waterer water={} -> {} dryness={} -> {}",
                    targetBlock, waterBefore, waterer.water(), before, dryness);
        } else {
            if (FoundShelter.streetUser(entity)) {
                if (hygiene < 60) poolRinse();
                streetDrinkAfter = level().getGameTime() + 2400;
            }
            GameplayLog.event(entity,"needs","drink source={} dryness={} -> {}",targetBlock,before,dryness);
        }
        task = Task.NONE;
        drinkTicks = 0;
        releaseDishGuard();
        planWait = DRINK_TICKS;
        entity.gameEvent(GameEvent.DRINK);
    }

    private boolean drinkAtWaterer() {
        if (!entity.component(YukkuriComponents.MOUTH).freeForExternalWork()) { stopGoal(); return false; }
        // A descending body has no grounded last step to test yet.
        if (!entity.onGround()) { drinkTicks = 0; return false; }
        if (drinkTicks == 0 && waitsAtSupply(SupplyGuard.WATER)) return false;
        if (bowlStand == null) bowlStand = ItemContact.bowlStand(entity, targetBlock);
        if (bowlStand == null) { refuseDishRoute("no_reachable_dish_stand"); return false; }
        if (!meetDish()) { drinkTicks = 0; return false; }
        if (claimDish(SupplyGuard.WATER, dryness)) return false;
        return true;
    }

    private boolean usingSupply(SupplyGuard supply, BlockPos dish) {
        if (!dish.equals(targetBlock)) return false;
        boolean claimed = claimedDish && bowlStand != null && bowlStand.at(entity);
        return supply == SupplyGuard.WATER ? task == Task.DRINK && (drinkTicks > 0 || guardingDish() || claimed)
                : takingFromDish() && (oral().isDown() || guardingDish() || claimed) || meal.fromBowl() && mealTicks() > 0;
    }

    boolean guardingDish() {
        return dishPuffing && targetBlock != null && entity.reactionAction() == YukkuriAction.PUFF;
    }

    /** A stat-guard arriving at its dish with a peer in sight plants itself with a claim beat before its first bite: once per session
     *  (whether or not the conditions below hold), skipped when no peer is seen or its own stats would not guard. Returns whether the
     *  claim beat is showing this tick (the caller holds its own bite/sip until it finishes). */
    private boolean claimDish(SupplyGuard supply, float need) {
        if (claimedDish) return false;
        claimedDish = true;
        var peer = level().getEntitiesOfClass(YukkuriEntity.class, new AABB(targetBlock).inflate(5),
                o -> o != entity && o.isAlive() && Senses.sees(entity, o)).stream().findFirst().orElse(null);
        if (peer == null) return false;
        boolean spoiledBully = supply == SupplyGuard.BOWL && entity.pet().spoilStep() == io.github.longshou.mcyukkuri.pet.SpoilSteps.Step.BULLY;
        if (!supply.guards(personality.temperament(), entity.skills().grade(Ability.FOOD_GUARD), peer.family().careParentOf(entity), need, spoiledBully))
            return false;
        entity.getLookControl().setLookAt(peer, 30, 30);
        dishPuffing = Performances.play(entity, "anger.dish_guard", Facts.of("dish_guard_claim"));
        GameplayLog.event(entity, "meal", "dish claimed supply={} kind={} peer={} accepted={}", targetBlock,
                supply == SupplyGuard.WATER ? "water" : "bowl", peer.getUUID(), dishPuffing);
        return dishPuffing;
    }

    /** An approacher this body warned at the dish, still alive and within reach of it: the guard has not yet let it have its turn. */
    private boolean dishPeerWaiting() {
        return targetBlock != null && !dishWarnedAt.isEmpty() && !level().getEntitiesOfClass(YukkuriEntity.class,
                new AABB(targetBlock).inflate(2), o -> o.isAlive() && dishWarnedAt.containsKey(o.getUUID())).isEmpty();
    }

    /** The guard finishes at the dish: a short release beat when it warned someone still waiting there, then the session's guard state clears. */
    void releaseDishGuard() {
        if (dishPeerWaiting()) {
            boolean shown = Performances.play(entity, "neutral.dish_guard_release", Facts.of("dish_guard_release"));
            GameplayLog.event(entity, "meal", "dish released supply={} waiting={} shown={}", targetBlock, dishWarnedAt.size(), shown);
        }
        resetDishGuardState();
    }

    private void resetDishGuardState() {
        dishPuffing = false;
        claimedDish = false;
        dishWaitOn = null;
        dishWarnedAt.clear();
    }

    /** The body is at its dish or has just put its mouth to it: a bite or sip may pause for a tick without the dish being free. */
    private boolean holdsSupply(SupplyGuard supply, BlockPos dish) {
        return usingSupply(supply, dish) || dish.equals(targetBlock) && targetFood == null
                && task == (supply == SupplyGuard.WATER ? Task.DRINK : Task.FOOD) && bowlStand != null && bowlStand.at(entity);
    }

    /** The one wait at a guarded dish: it starts when a guard is seen using the dish close by, holds (halted, facing it) wherever the body
     *  is moved to until that guard's session ends, and ends with a visible give-up when the personality's patience runs out first. */
    private boolean waitsAtSupply(SupplyGuard supply) {
        if (dishWaitOn != null) {
            var kept = level().getEntitiesOfClass(YukkuriEntity.class, new AABB(targetBlock).inflate(2),
                    y -> y.getUUID().equals(dishWaitOn) && y.isAlive() && y.life().holdsSupply(supply, targetBlock));
            if (kept.isEmpty()) {
                GameplayLog.event(entity, "meal", "dish wait over supply={} guard={} waited={}", targetBlock, dishWaitOn, queueTicks);
                dishWaitOn = null;
                queueTicks = 0;
                return false;
            }
            return holdWait(supply, kept.get(0));
        }
        if (fromDish().lengthSqr() > 4) return false;
        for (var other : level().getEntitiesOfClass(YukkuriEntity.class, new AABB(targetBlock).inflate(2),
                y -> y != entity && y.isAlive() && y.life().usingSupply(supply, targetBlock) && entity.hasLineOfSight(y))) {
            var shop = ShopTrade.shopOfStock(other);
            if (shop != null && shop.kind == ShopKind.ONI) continue;
            var occupant = other.life();
            var traits = occupant.personality.temperament();
            boolean spoiledBully = supply == SupplyGuard.BOWL && other.pet().spoilStep() == io.github.longshou.mcyukkuri.pet.SpoilSteps.Step.BULLY;
            boolean guards = supply.guards(traits, other.skills().grade(Ability.FOOD_GUARD), entity.family().careParentOf(other),
                    supply == SupplyGuard.WATER ? occupant.dryness : occupant.nutrition, spoiledBully);
            if (!guards && supply == SupplyGuard.BOWL) continue;
            dishWaitOn = other.getUUID();
            queueTicks = 0;
            if (guards) {
                String answered = "none";
                // A per-approacher cooldown (the guard's own waitingTicks, personality-shifted) replaces a one-shot warn: with 3+ bodies
                // every approacher still gets warned once, and a returning one is not re-puffed inside its own last warn's cooldown.
                long now = level().getGameTime();
                Long lastWarn = occupant.dishWarnedAt.get(entity.getUUID());
                if (lastWarn == null || now - lastWarn >= occupant.personality.waitingTicks()) {
                    SurfaceApproach.face(other, SurfaceApproach.yaw(other.position(), entity.position()));
                    other.getLookControl().setLookAt(entity, 30, 30);
                    // A guard already puffing its claim beat is already warning the approacher; keep that puff intact.
                    boolean warned = occupant.guardingDish() || Performances.play(other, "anger.dish_guard", Facts.of("dish_guard_claim"));
                    // The warning is a directed puff: the approacher answers it by its own stats (it may back off, puff back or run).
                    if (warned) {
                        occupant.dishPuffing = true;
                        occupant.dishWarnedAt.put(entity.getUUID(), now);
                        answered = Provocation.puffAt(other, entity);
                        if (spoiledBully) {
                            io.github.longshou.mcyukkuri.social.GroupInteractionGoal.shove(entity, other, BodyAbility.shoveSpeed(other, entity) * .35);
                            GameplayLog.event(other, "spoil", "bowl push target={} bowl={}", entity.getUUID(), targetBlock.toShortString());
                        }
                    }
                }
                if (answered.equals("flee") || answered.equals("puff_back") || answered.equals("attack")) { stopGoal(); return true; }
                var waiting = personality.temperament();
                if (answered.equals("none") || answered.equals("danger_first"))
                    Performances.play(entity, "sad.dish_wait",
                            Facts.of("dish_wait_timid").band(waiting.is(Gate.WARY) ? "wary" : waiting.is(Gate.BOLDISH) ? "boldish" : "plain"));
                GameplayLog.event(other, "meal", "supply guarded supply={} kind={} guard={} approacher={} reason={}", targetBlock,
                        supply == SupplyGuard.WATER ? "water" : "bowl", other.getUUID(), entity.getUUID(), traits.is(Gate.HARSH) ? "harsh" : "need");
            }
            return holdWait(supply, other);
        }
        return false;
    }

    private Vec3 fromDish() { return entity.position().subtract(Vec3.atBottomCenterOf(targetBlock)).multiply(1, 0, 1); }

    /** One tick of the wait: spends the personality's queue budget, backs off from a close guard if there is room, else stands still
     *  looking at it; out of patience it gives up with a beat and the dish is refused for the planner, so the next errand goes elsewhere
     *  and does not queue here again. */
    private boolean holdWait(SupplyGuard supply, YukkuriEntity guard) {
        walk.stop();
        var away = fromDish();
        if (++queueTicks >= queueBudget) {
            var waiting = personality.temperament();
            Performances.play(entity, "sad.dish_gave_up", Facts.of("dish_wait_giveup").band(waiting.is(Gate.WARY) ? "wary" : "plain"));
            GameplayLog.event(entity, "meal", "dish wait gave_up supply={} guard={} waited={}", targetBlock, guard.getUUID(), queueTicks);
            var block = targetBlock.immutable();
            var dish = Vec3.atBottomCenterOf(block);
            refuseDishRoute("dish_guarded");
            heldServings.put(block, () -> guard.isAlive() && !guard.isRemoved() && guard.distanceToSqr(dish) <= 4);
            return true;
        }
        entity.getLookControl().setLookAt(guard, 30, 30);
        boolean guardBully = supply == SupplyGuard.BOWL && guard.pet().spoilStep() == io.github.longshou.mcyukkuri.pet.SpoilSteps.Step.BULLY;
        if (supply.guards(guard.life().personality.temperament(), guard.skills().grade(Ability.FOOD_GUARD), entity.family().careParentOf(guard),
                supply == SupplyGuard.WATER ? guard.life().dryness : guard.life().nutrition, guardBully) && away.lengthSqr() < 1.5 * 1.5) {
            var stand = SurfaceApproach.retreatFloor(entity, Vec3.atBottomCenterOf(targetBlock).add(away.normalize().scale(1.75)));
            if (stand != null && SurfaceApproach.retreatResult(entity, stand, guard, 1) != SurfaceApproach.Result.BLOCKED) return true;
        }
        SurfaceApproach.halt(entity);
        return true;
    }

    private boolean meetDish() {
        if (!bowlStand.at(entity)) {
            // A body standing on the stand is walked round; another free side of the dish is taken if there is one.
            var holder = SurfaceApproach.occupant(entity, bowlStand.feet());
            if (holder != null && pursuitTicks % 10 == 1) {
                var free = ItemContact.bowlStand(entity, targetBlock);
                if (free != null) bowlStand = free;
                holder = SurfaceApproach.occupant(entity, bowlStand.feet());
            }
            var feet = bowlStand.feet();
            // No free side: close by it waits for the holder to leave; farther off it keeps walking.
            if (holder instanceof YukkuriEntity other && entity.position().subtract(feet).horizontalDistanceSqr() < 6.25) {
                holdWait(task == Task.DRINK ? SupplyGuard.WATER : SupplyGuard.BOWL, other);
                return false;
            }
            queueTicks = 0;
            if (!closesIn(feet, 1, () -> bowlStand != null && bowlStand.at(entity))) refuseDishRoute(SurfaceApproach.why(entity, feet));
            return false;
        }
        SurfaceApproach.halt(entity);
        if (!bowlStand.clearFrom(entity, entity.position())) { refuseDishRoute("muzzle_path_blocked"); return false; }
        SurfaceApproach.face(entity, bowlStand.yaw());
        return bowlStand.facing(entity);
    }

    private boolean takingFromDish() {
        return task == Task.FOOD && targetBlock != null && targetFood == null && bowlStand != null && foodRoute == null;
    }

    /** World contact point during the visible sip or bite, or null when there is no dish contact. */
    public Vec3 dishContactPoint() {
        if (guardingDish()) return null;
        if (bowlStand != null && targetBlock != null && (task == Task.DRINK && drinkTicks > 0 || takingFromDish() && oral().isDown()
                || meal.fromBowl() && mealTicks() > 0 && mealTicks() < LifeMeal.TAKE_TICKS)
                && bowlStand.reaches(entity)) return bowlStand.contact();
        return null;
    }

    /** How far over the feet the mouth is down now, at a dish, at water, at remains or at a thing it takes; NaN while it is up. */
    public float mouthDown() {
        var dish = dishContactPoint();
        if (dish == null && (task == Task.DRINK && drinkTicks > 0 && !guardingDish() || !oral().bite().isEmpty() && mealTicks() < LifeMeal.TAKE_TICKS)) return .06f;
        return (float) ((dish != null ? dish.y : oral().downAt()) - entity.getY());
    }

    /** The body is looking at its dish: keep what it holds before the walk stops, so turning away does not lose the look. */
    private void lookAtDish() {
        if (targetBlock != null && level().getBlockEntity(targetBlock) instanceof CareBlockEntity dish && dish.kind() != CareBlock.Kind.NEST
                && Senses.sees(entity, targetBlock, FixtureBelief.need(dish.kind()))) entity.component(YukkuriComponents.FIXTURE_BELIEF).noticed(dish);
    }

    private void refuseEmptyDrink() {
        lookAtDish();
        GameplayLog.limited(entity, "needs", "water_empty", 200, "drink refused source={} reason=source_empty dryness={}", targetBlock, dryness);
        stopGoal();
        replanNow();
    }

    /** Walking to food paces with the dependent young it leads (PD-08): a tending parent keeps the pace of the slowest child that walks
     *  beside it, easing while one trails; a cold or starving one keeps the errand's own hurry. A child that has to be carried waits where it is:
     *  she does not run from it, but creeping off at its own pace would only keep it waiting longer. */
    private double foodPace() {
        if (!entity.family().adult()) return ShoreCare.HURRY_REQUEST;
        var personality = entity.life().personality();
        var decision = ShoreCare.decide(personality.attachment(), personality.friendliness(), entity.life().nutrition());
        return decision.disposition() == ShoreCare.Disposition.TEND ? youngsPace() : ShoreCare.HURRY_REQUEST;
    }

    /** The walk its dependent young beside it keep up with; the errand's own hurry when there is none. */
    public double youngsPace() {
        double slowest = Double.POSITIVE_INFINITY;
        boolean tended = false, lagging = false;
        for (var child : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(ShoreCare.LAG + 5),
                child -> child != entity && child.isAlive() && !child.isPassenger() && !child.isInWaterOrBubble()
                        && !child.life().isSleeping() && entity.family().caresFor(child)
                        && child.childhood().shouldStayWithParents() && entity.life().canRecognize(child))) {
            tended = true;
            if (ParentCarry.needsCarry(child)) continue;
            slowest = Math.min(slowest, BodyAbility.of(child).walkSpeed());
            lagging |= entity.distanceTo(child) > ShoreCare.LAG;
        }
        return tended ? ShoreCare.beside(BodyAbility.groundTravel(entity, 1), slowest, lagging) : ShoreCare.HURRY_REQUEST;
    }

    private void refuseDishRoute(String reason) {
        refuseServingRoute(Vec3.atBottomCenterOf(targetBlock), bowlStand == null ? null : bowlStand.feet(), reason);
    }

    private void refuseServingRoute(Vec3 source, Vec3 stand, String reason) {
        // Two blocks means a new approach origin, beyond the small motions at a blocked last step.
        if (refusedServingFrom == null || entity.distanceToSqr(refusedServingFrom) >= 4) {
            refusedServingFrom = entity.position();
            refusedServings.clear();
            heldServings.clear();
        }
        var block = BlockPos.containing(source);
        refusedServings.put(block, source);
        heldServings.remove(block);
        if ("given_up".equals(reason) && stand != null && entity.getNavigation() instanceof YukkuriGroundNavigation walking)
            heldServings.put(block, () -> walking.refuses(stand));
        boolean drink = task == Task.DRINK;
        String category = drink ? "needs" : "meal";
        int suppressed = GameplayLog.admit(entity, category, drink ? "water_route" : "food_route", 200);
        if (suppressed >= 0) GameplayLog.limitedEvent(entity, category, suppressed,
                "{} approach refused source={} stand={} reason={}", drink ? "water" : "food",
                GameplayLog.at(source), stand == null ? "-" : GameplayLog.at(stand), reason);
        SurfaceApproach.stopWalking(entity);
        stopGoal();
        replanNow();
    }

    // ==== food behind glass ====
    /**
     * Where this body goes to beg at the window it sees {@code food} through: the wall stand when the pane is at its face height
     * (a press), else a stand two to four blocks out with a clear single-glass line (a look). Null when the begging latch holds
     * this pane back or no supported stand exists. A stand already holding {@link #PANE_HOLDERS} bodies is not used.
     */
    private GlassPlan foodWindowStand(Entity food) {
        var hit = GlassSight.glassBetween(entity, entity.getEyePosition(), food);
        if (hit == null) return null;
        var pane = hit.getBlockPos();
        if (!entity.social().begs().allows(level().getGameTime(), nutrition, pane.asLong())) return null;
        var wall = GlassSight.stand(entity, food, pane);
        boolean press = wall != null && GlassSight.faceHeight(entity, pane, wall) && !crowdedStand(wall);
        var stand = press ? wall : GlassSight.lookStand(entity, food, pane, s -> !crowdedStand(s));
        return stand != null && TravelRange.babyDestination(entity, BlockPos.containing(stand)) ? new GlassPlan(stand, pane, press) : null;
    }

    private boolean crowdedStand(Vec3 stand) {
        return level().getEntitiesOfClass(YukkuriEntity.class, new AABB(stand, stand).inflate(1.2, 1, 1.2),
                other -> other != entity && other.life().foodGlassPane() != null).size() >= PANE_HOLDERS;
    }

    /** The pane this body is at the window of, or null when it is not begging at one. */
    public BlockPos foodGlassPane() { return task == Task.FOOD_GLASS ? foodGlassPane : null; }

    private boolean seesOfferedWindowFood(Player player) {
        return !player.isSpectator() && seeksOfferedFood(player) && (LearnedFear.hungerOverrides(entity)
                || !LearnedFear.waryOf(entity, player));
    }

    private void seekFoodAtGlass() {
        boolean begging = foodGlassBegUntil > 0;
        if (!canEat() || begging && level().getGameTime() >= foodGlassBegUntil || !foodGlassTarget.isAlive()
                || foodGlassTarget.level() != level() || foodGlassInterrupted()
                || !(foodGlassTarget instanceof ItemEntity item ? seeksFood(item.getItem()) : seesOfferedWindowFood((Player) foodGlassTarget))) {
            stopGoal();
            replanNow();
            return;
        }
        if (begging) {
            // The look-beg: it sits at the stand facing the window and drools; nothing moves it but the end of the beg.
            SurfaceApproach.halt(entity);
            entity.getLookControl().setLookAt(foodGlassTarget, 30, 30);
            if (level().getGameTime() % 40 == 0) Performances.play(entity, "body.look_beg", Facts.of(""));
            return;
        }
        if (entity.motor().owner() == foodGlass) return;
        if (foodGlassTarget instanceof Player holder && noticing(holder)) {
            walk.stop();
            SurfaceApproach.halt(entity);
            entity.getLookControl().setLookAt(holder, 30, 30);
            return;
        }
        if (foodGlassStand != null) {
            var stand = foodGlassStand;
            if (SurfaceApproach.arrived(entity, stand)) {
                walk.stop();
                foodGlassStand = null;
                if (foodGlassLook) { beginLookBeg(); return; }
                var press = GlassPress.toward(entity, foodGlassTarget);
                if (press != null && entity.motor().run(foodGlass, press)) return;
            } else if (leads(stand, 1.15, () -> SurfaceApproach.arrived(entity, stand))) return;
        }
        stopGoal();
        replanNow();
    }

    /** Reasons to give up the window at once, through {@link #endFoodGlass}: the ordinary life needs and dangers. */
    private boolean foodGlassInterrupted() {
        return BehaviorContinuity.emergency(entity) || hasUrgentNonFoodNeed() || temperature.unsafeSleep()
                || rainOnBody();
    }

    /** At the stand with the pane too high to press: 120 to 400 ticks of looking in, longer when hungry and bold, shorter when afraid. */
    private void beginLookBeg() {
        double fear = foodGlassTarget instanceof Player holder
                ? SocialDisposition.ramp(personality.fear(holder.getUUID()), 0, BondLevels.SOCIAL_FEAR_LIMIT) : 0;
        double drive = ((1 - SocialDisposition.ramp(nutrition, 15, LifeMeal.FULL)) + personality.boldness() / 100.0) / 2 * (1 - .5 * fear);
        int ticks = 120 + (int) Math.round(280 * drive);
        foodGlassBegUntil = level().getGameTime() + ticks;
        pursuitTicks = 0;
        Performances.play(entity, "body.look_beg", Facts.of(""));
        GameplayLog.limited(entity, "meal", "glass_look_beg", 400, "begging at a pane too high to press pane={} ticks={} fear={} nutrition={} boldness={}",
                foodGlassPane.toShortString(), ticks, fear, nutrition, personality.boldness());
    }

    private void endFoodGlass() {
        if (task != Task.FOOD_GLASS) return;
        entity.social().begs().ended(level().getGameTime(), nutrition, foodGlassPane.asLong());
        foodGlassTarget = null;
        foodGlassStand = null;
        foodGlassPane = null;
        foodGlassLook = false;
        foodGlassBegUntil = 0;
        entity.motor().cancel(foodGlass, "food_glass_ended");
        SurfaceApproach.halt(entity);
    }

    // ==== hungry beg ====
    /** True while this body is in the single hungry-beg path. */
    public boolean begging() { return task == Task.FOOD_BEG; }

    /** Read-only check for loose edible items visible nearby (if it finds food itself, it eats instead of begging). */
    public boolean hasLooseFoodNear() {
        return !level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(8),
                item -> item.isAlive() && seeksFood(item.getItem()) && Senses.sees(entity, item, Cue.Need.FOOD)).isEmpty();
    }

    /** Whether this hungry body may stop and beg at a player it sees. */
    private boolean eligibleForFoodBeg() {
        return !penned() && canEat() && nutrition - entity.conditions().effects().hungerBonus() < HungerDrive.URGENT
                && !entity.profile().houseBody() && !entity.profile().dangerToYukkuri()
                && entity.status().identity() != Identity.STOCK && !entity.settlement().society().slave()
                && !entity.isPassenger() && !entity.isLeashed()
                && !entity.family().keepsToParent() && !entity.forageTrip().provisioningFirst()
                && (entity.component(YukkuriComponents.MOUTH).purpose() == null || begPhase == BegPhase.CARRY_OFF)
                && !foodBegInterrupted();
    }

    private boolean foodBegInterrupted() {
        // Starvation (< 15) and low energy (< 15) are why HungryBeg runs (incl. WEARY), not reasons to abort it;
        // an unharmed player is weighed inside HungryBeg.weigh rather than treated as a world hazard.
        var threat = entity.status().reactions().threat().perceived();
        boolean nonBegThreat = threat != null && (!(threat instanceof Player || threat instanceof HumanNpc)
                || entity.person().knowsHarm() || "came_running".equals(entity.person().reason()))
                && (threat instanceof YukkuriEntity predator && predator.predator().prey() == entity
                || entity.hasLineOfSight(threat) && entity.distanceToSqr(threat)
                        <= Math.pow(personality.threatDistance(personality.fear(threat.getUUID())), 2));
        return entity.isCommandPlaying() || entity.isPanicking() || entity.operations().controlling()
                || entity.status().reactions().threat().hasHomeRequest()
                || !entity.isAlive() || entity.isRemoved() || entity.body().dying() || entity.mind().nonYukkuri()
                || hotFloor().active() || nonBegThreat || entity.waterDistress().active()
                || isSleeping() || mealTicks() > 0
                || toiletPressure() >= 90 || entity.inHostileWater() || entity.isOnFire() || wetness > 40
                || temperature.unsafeSleep() || rainOnBody();
    }

    private LivingEntity resolveBegPerson() {
        if (begPlayer == null) return null;
        var player = level().getPlayerByUUID(begPlayer);
        if (player != null) return player.isAlive() && !player.isSpectator() ? player : null;
        return level().getEntity(begPlayer) instanceof HumanNpc npc && npc.isAlive() ? npc : null;
    }

    private LivingEntity findBegPerson() {
        if (hasLooseFoodNear()) return null;
        long now = level().getGameTime();
        LivingEntity best = null;
        double bestDistSq = Double.MAX_VALUE;
        float begNut = Math.max(0f, nutrition - entity.conditions().effects().hungerBonus());
        var people = new java.util.ArrayList<LivingEntity>(level().players());
        people.addAll(level().getEntitiesOfClass(HumanNpc.class, entity.getBoundingBox().inflate(10, 4, 10),
                npc -> npc.isAlive() && npc.isStreetActive() && !npc.isSleeping()));
        for (var person : people) {
            if (!person.isAlive() || person instanceof Player p && p.isSpectator()) continue;
            var relation = personality.relation(person.getUUID());
            double wary = entity.person().knows(person.getUUID())
                    ? entity.person().feltWariness() : SocialDisposition.humanWariness(entity, person, relation);
            boolean holdingFood = person instanceof Player p && seeksOfferedFood(p);
            boolean harmed = entity.person().knowsHarm() && entity.person().knows(person.getUUID());
            if (HungryBeg.weigh(begNut, wary, personality.boldness(), holdingFood, false, harmed) <= 0) continue;
            if (!entity.social().begs().allows(now, nutrition, person.getUUID().getLeastSignificantBits())) continue;
            double engage = HungryBeg.engageRange(begNut, personality.boldness(), personality.attachment(), holdingFood);
            double distSq = entity.distanceToSqr(person);
            if (distSq > engage * engage || distSq >= bestDistSq) continue;
            if (!Senses.sees(entity, person, Cue.Need.FOOD)) continue;
            best = person;
            bestDistSq = distSq;
        }
        return best;
    }

    private boolean planFoodBeg() {
        if (!eligibleForFoodBeg()) return false;
        LivingEntity person = findBegPerson();
        if (person == null) return false;
        boolean holdingFood = person instanceof Player p && seeksOfferedFood(p);
        int fear = personality.fear(person.getUUID());
        float begNut = Math.max(0f, nutrition - entity.conditions().effects().hungerBonus());
        double wary = entity.person().knows(person.getUUID())
                ? entity.person().feltWariness() : SocialDisposition.humanWariness(entity, person, personality.relation(person.getUUID()));
        double courage = HungryBeg.weigh(begNut, wary, personality.boldness(), holdingFood, false, false);
        var plan = HungryBeg.plan(new HungryBeg.Context(
                begNut, energy, personality.boldness(), personality.attachment(),
                personality.selfControl(), fear, holdingFood));
        begPlayer = person.getUUID();
        begStance = plan.stance();
        begStandDist = plan.standDistance();
        begEngageRange = plan.engageRange();
        begHoldLimit = plan.holdTicks();
        begCourage = courage;
        begStageWalk = plan.stageWalkTicks();
        begStagePause = plan.stagePauseTicks();
        begStageTicks = 0;
        begPaused = false;
        begSnatchTried = false;
        begCarryDest = null;
        begSawFood = holdingFood;
        begFoodApproached = holdingFood;
        begBackstepTried = false;
        begApproachStand = null;
        begStandAnchor = null;
        begPhaseTicks = 0;
        begApproachTicks = 0;
        begUnseenTicks = 0;
        double dist = entity.distanceTo(person);
        begLastDist = dist;
        boolean shouldApproach = begStance == HungryBeg.Stance.TIMID
                ? dist < begStandDist - 0.5
                : begStance != HungryBeg.Stance.WEARY && dist > begStandDist + 0.35;
        begPhase = shouldApproach ? BegPhase.APPROACH : BegPhase.TURN;
        task = Task.FOOD_BEG;
        pursuitTicks = 0;
        SurfaceApproach.halt(entity);
        GameplayLog.event(entity, "forage",
                "hungry beg started player={} stance={} phase={} dist={} stand={} hold={} courage={} nutrition={} energy={} fear={} bold={} attach={} food={}",
                begPlayer, begStance, begPhase, Math.round(dist * 10) / 10.0,
                Math.round(begStandDist * 10) / 10.0, begHoldLimit, Math.round(begCourage * 100) / 100.0,
                nutrition, energy, fear, personality.boldness(), personality.attachment(), holdingFood);
        return true;
    }

    private void tickFoodBeg() {
        if (!eligibleForFoodBeg()) {
            endFoodBeg(false);
            return;
        }
        if (begPhase == BegPhase.CARRY_OFF) {
            tickFoodBegCarryOff();
            return;
        }
        if (begPhase == BegPhase.GIVE_UP) {
            SurfaceApproach.halt(entity);
            if (++begPhaseTicks >= HungryBeg.GIVE_UP_TICKS) endFoodBeg(true);
            return;
        }
        LivingEntity person = resolveBegPerson();
        if (person == null) {
            enterFoodBegGiveUp("player_gone");
            return;
        }
        boolean holdingFood = person instanceof Player p && seeksOfferedFood(p);
        float begNut = Math.max(0f, nutrition - entity.conditions().effects().hungerBonus());
        double wary = SocialDisposition.humanWariness(entity, person, personality.relation(begPlayer));
        boolean harmed = entity.person().knowsHarm() && entity.person().knows(begPlayer);
        begCourage = HungryBeg.weigh(begNut, wary, personality.boldness(), holdingFood, false, harmed);
        if (begCourage <= 0) {
            endFoodBeg(true);
            return;
        }
        if (holdingFood) begSawFood = true;
        double dist = entity.distanceTo(person);
        double stayRange = begEngageRange + HungryBeg.LEAVE_MARGIN;
        boolean nearAndSeen = dist <= stayRange
                && (begPhase == BegPhase.TURN ? GlassSight.sees(entity, person) : Senses.sees(entity, person, Cue.Need.FOOD));
        if (!nearAndSeen) {
            if (++begUnseenTicks >= 15) {
                enterFoodBegGiveUp("player_left");
                return;
            }
        } else {
            begUnseenTicks = 0;
        }
        switch (begPhase) {
            case APPROACH -> tickFoodBegApproach(person, dist);
            case TURN -> {
                SurfaceApproach.halt(entity);
                faceBegPlayer(person);
                if (facingBegPlayer(person, 8f) || ++begPhaseTicks >= 20) enterFoodBegHold(person);
            }
            case HOLD -> {
                SurfaceApproach.halt(entity);
                faceBegPlayer(person);
                if (holdingFood && !begFoodApproached && begStance == HungryBeg.Stance.PLEAD && dist > 2.1) {
                    var updated = HungryBeg.plan(new HungryBeg.Context(
                            begNut, energy, personality.boldness(), personality.attachment(),
                            personality.selfControl(), personality.fear(begPlayer), true));
                    begFoodApproached = true;
                    begStance = updated.stance();
                    begStandDist = updated.standDistance();
                    begEngageRange = updated.engageRange();
                    begPhase = BegPhase.APPROACH;
                    begApproachTicks = 0;
                    begStageTicks = 0;
                    begPaused = false;
                    begApproachStand = null;
                    begStandAnchor = null;
                    return;
                }
                if (person instanceof Player p && begPhaseTicks >= 40 && !begSnatchTried && !entity.pet().ownedBy(begPlayer) && trySnatchAndCarry(p, dist)) return;
                if (++begPhaseTicks >= begHoldLimit) enterFoodBegGiveUp("timeout");
            }
            case CARRY_OFF, GIVE_UP -> {}
        }
        begLastDist = dist;
    }

    private void tickFoodBegApproach(LivingEntity player, double dist) {
        ++begApproachTicks;
        // Back off if the person steps inside its comfort margin while cautious.
        if (begStagePause > 0 && dist < begLastDist - 0.25 && dist < begStandDist - 0.2 && !begBackstepTried) {
            begBackstepTried = true;
            Vec3 away = entity.position().subtract(player.position()).multiply(1, 0, 1);
            if (away.lengthSqr() > 1e-4) {
                Vec3 back = SurfaceApproach.retreatFloor(entity, player.position().add(away.normalize().scale(begStandDist + 0.8)));
                if (back != null) SurfaceApproach.retreatResult(entity, back, player, 1.0);
            }
            begPaused = true;
            begStageTicks = 0;
            return;
        }
        // Comes in stages: short burst, pause to look, then onward.
        if (begStagePause > 0) {
            ++begStageTicks;
            if (begPaused) {
                SurfaceApproach.halt(entity);
                faceBegPlayer(player);
                if (begStageTicks >= begStagePause) { begPaused = false; begStageTicks = 0; }
                return;
            }
            if (begStageTicks >= begStageWalk) {
                SurfaceApproach.halt(entity);
                faceBegPlayer(player);
                begPaused = true;
                begStageTicks = 0;
                return;
            }
        }
        if (begStance == HungryBeg.Stance.TIMID) {
            if (dist >= begStandDist - 0.2 || begApproachTicks > 60) { beginFoodBegTurn(); return; }
            if (!begBackstepTried) {
                begBackstepTried = true;
                Vec3 away = entity.position().subtract(player.position()).multiply(1, 0, 1);
                if (away.lengthSqr() < 1e-4) { beginFoodBegTurn(); return; }
                Vec3 goal = player.position().add(away.normalize().scale(begStandDist));
                begApproachStand = SurfaceApproach.retreatFloor(entity, goal);
            }
            if (begApproachStand == null) { beginFoodBegTurn(); return; }
            var res = SurfaceApproach.retreatResult(entity, begApproachStand, player, 1.0);
            if (res == SurfaceApproach.Result.ARRIVED || res == SurfaceApproach.Result.BLOCKED) beginFoodBegTurn();
            return;
        }
        if (dist <= begStandDist + 0.35 || begApproachTicks > 120) { beginFoodBegTurn(); return; }
        if (begApproachStand == null || begStandAnchor == null || player.position().distanceToSqr(begStandAnchor) > 0.5625) {
            begStandAnchor = player.position();
            begApproachStand = SurfaceApproach.beside(entity, player, begStandDist, begStandDist + 0.35, begStandDist + 0.6);
        }
        if (begApproachStand == null) { beginFoodBegTurn(); return; }
        var res = SurfaceApproach.walkResult(entity, begApproachStand, player, 1.0);
        if (res == SurfaceApproach.Result.ARRIVED || res == SurfaceApproach.Result.BLOCKED) beginFoodBegTurn();
    }

    /** Snatches one edible portion from the player's held stack when bold/desperate enough and close, then carries it off to eat. */
    private boolean trySnatchAndCarry(Player player, double dist) {
        if (!seeksOfferedFood(player) || dist > 2.4 || begCourage < 0.25) return false;
        var mouth = entity.component(YukkuriComponents.MOUTH);
        if (!mouth.freeForExternalWork()) return false;
        ItemStack hand = seeksOfferedFood(player.getMainHandItem(), player) ? player.getMainHandItem() : player.getOffhandItem();
        if (hand.isEmpty()) return false;
        begSnatchTried = true;
        ItemStack one = hand.split(1);
        mouth.set(MouthOccupancy.Purpose.FORAGE, one);
        begCarryDest = CoverSearch.escapeStand(entity, player, 7, java.util.Set.of());
        begPhase = BegPhase.CARRY_OFF;
        begPhaseTicks = 0;
        GameplayLog.event(entity, "forage", "hungry beg snatched player={} item={} holder=mouth dest={}",
                begPlayer, one.getItem(), begCarryDest == null ? "here" : GameplayLog.at(begCarryDest));
        return true;
    }

    private void tickFoodBegCarryOff() {
        ++begPhaseTicks;
        Player player = begPlayer == null ? null : level().getPlayerByUUID(begPlayer);
        if (begCarryDest != null && begPhaseTicks < 100 && player != null) {
            var res = SurfaceApproach.retreatResult(entity, begCarryDest, player, 1.15);
            if (res == SurfaceApproach.Result.MOVING) return;
        }
        SurfaceApproach.halt(entity);
        if (!beginCarriedMeal(MouthOccupancy.Purpose.FORAGE))
            entity.component(YukkuriComponents.MOUTH).releaseItems(MouthOccupancy.Purpose.FORAGE, 20);
        endFoodBeg(false);
    }

    private void beginFoodBegTurn() {
        begPhase = BegPhase.TURN;
        begPhaseTicks = 0;
        begApproachStand = null;
        begStandAnchor = null;
        SurfaceApproach.halt(entity);
    }

    private void faceBegPlayer(LivingEntity player) {
        Vec3 delta = player.position().subtract(entity.position());
        if (delta.horizontalDistanceSqr() >= 0.04) {
            float targetYaw = SurfaceApproach.yaw(entity.position(), player.position());
            if (Math.abs(Mth.wrapDegrees(targetYaw - entity.getYRot())) > 3.0f) SurfaceApproach.face(entity, targetYaw);
        }
        entity.getLookControl().setLookAt(player, 20, 30);
    }

    private boolean facingBegPlayer(LivingEntity player, float toleranceDeg) {
        Vec3 delta = player.position().subtract(entity.position());
        if (delta.horizontalDistanceSqr() < 0.04) return true;
        float targetYaw = SurfaceApproach.yaw(entity.position(), player.position());
        return Math.abs(Mth.wrapDegrees(targetYaw - entity.getYRot())) <= toleranceDeg;
    }

    private void enterFoodBegHold(LivingEntity player) {
        begPhase = BegPhase.HOLD;
        begPhaseTicks = 0;
        boolean insolent = entity.person().attitude() == io.github.longshou.mcyukkuri.social.PersonMath.Attitude.INSOLENT;
        boolean holdingFood = player instanceof Player p && seeksOfferedFood(p);
        String line = HungryBeg.holdEvent(begStance, entity.pet().ownedBy(player.getUUID()), holdingFood, insolent);
        entity.speakCueTo(line, null, player);
        entity.beat("forage_beg", line);
        GameplayLog.event(entity, "forage", "hungry beg hold player={} stance={} line={} dist={} nutrition={}",
                begPlayer, begStance, line, Math.round(entity.distanceTo(player) * 10) / 10.0, nutrition);
    }

    private void enterFoodBegGiveUp(String reason) {
        begPhase = BegPhase.GIVE_UP;
        begPhaseTicks = 0;
        SurfaceApproach.halt(entity);
        LivingEntity player = resolveBegPerson();
        String line = HungryBeg.giveUpEvent();
        entity.speakCueTo(line, null, player);
        entity.beat("forage_beg_giveup", line);
        GameplayLog.event(entity, "forage", "hungry beg gave up player={} stance={} reason={} line={} nutrition={}",
                begPlayer, begStance, reason, line, nutrition);
    }

    private void endFoodBeg(boolean gaveUp) {
        if (task != Task.FOOD_BEG) return;
        if (gaveUp && begPlayer != null) {
            long now = level().getGameTime();
            entity.social().begs().ended(now, nutrition, begPlayer.getLeastSignificantBits());
        }
        GameplayLog.event(entity, "forage", "hungry beg ended player={} stance={} gaveUp={} nutrition={}",
                begPlayer, begStance, gaveUp, nutrition);
        begPlayer = null;
        begStance = null;
        begPhase = null;
        begApproachStand = null;
        begStandAnchor = null;
        begCarryDest = null;
        begPhaseTicks = 0;
        begApproachTicks = 0;
        begUnseenTicks = 0;
        begStageTicks = 0;
        begSawFood = false;
        begBackstepTried = false;
        begFoodApproached = false;
        begPaused = false;
        begSnatchTried = false;
        task = Task.NONE;
        SurfaceApproach.halt(entity);
    }

    // ==== food seeking ====
    private boolean maySeekFood() {
        return canEat() && !stallTheft.carrying() && !entity.forageTrip().provisioningFirst()
                && (nutrition <= 10 || level().getGameTime() >= foodRuleAfter || biding && HumanSight.offGuard(entity)
                || !entity.pet().conscience().binds(HouseRule.NO_EATING_UNASKED));
    }

    /** What a mouth let go of is nobody's for a moment. A person's throw is closed only for the thrower's sake: a hungry one sets out for it
     *  at once and is there when it opens. */
    private static boolean closedYet(ItemEntity item) { return item.hasPickUpDelay() && !(item.getOwner() instanceof Player); }

    private boolean canApproachFood(ItemEntity item) {
        // Laid out for somebody else (vanilla's reserved items): it leaves that alone.
        return !closedYet(item) && (item.getTarget() == null || item.getTarget().equals(entity.getUUID())) && servingRouteAvailable(item.position())
                && (entity.distanceToSqr(item) < .5 && entity.hasLineOfSight(item) || reachable(item.blockPosition(), false));
    }

    private void beginFood(ItemEntity food, BlockPos bowl) {
        targetBlock = bowl;
        useBowlNicely = bowl != null && followsRule(Ability.FOOD_GUARD);
        targetFood = useBowlNicely && entity.pet().isPet() ? null : food;
        itemStand.clear();
        bowlStand = null;
        resetDishGuardState();
        foodChoice = null;
        permissionWait = 0;
        foodRoute = targetFood == null ? null : groundFoodRoute(targetFood);
        task = Task.FOOD;
        planWait = pursuitTicks = queueTicks = 0;
        queueBudget = personality.waitingTicks();
    }

    /** One decision at an accessible portion. The wait ends while the source still owns the food. */
    private boolean waitsForServing(Vec3 point) {
        var conscience = entity.pet().conscience();
        if (foodChoice == null) {
            boolean chance = biding && level().getGameTime() < foodRuleAfter && conscience.binds(HouseRule.NO_EATING_UNASKED) && HumanSight.offGuard(entity);
            foodChoice = chance ? Choice.BREAK
                    : conscience.tempted(HouseRule.NO_EATING_UNASKED, 1 - nutrition / 100, RulesMath.starvingGuard(nutrition));
            biding = foodChoice == Choice.WAIT;
            if (chance) GameplayLog.event(entity, "rules", "bided its time rule=no_eating_unasked source={}", GameplayLog.at(point));
            if (foodChoice == Choice.HOLD) {
                permissionWait = RulesMath.servingWait(queueBudget, entity.skills().grade(Ability.WAIT));
                servingWaitAt = level().getGameTime();
                Performances.play(entity, "body.serving_wait_drool", Facts.of("rule_hold_eat"));
                GameplayLog.event(entity, "rules", "waiting rule=no_eating_unasked ticks={} source={}", permissionWait, GameplayLog.at(point));
            }
        }
        if (foodChoice != Choice.HOLD && foodChoice != Choice.WAIT) return false;
        if (!conscience.binds(HouseRule.NO_EATING_UNASKED) || nutrition <= 10) {
            foodChoice = nutrition <= 10 ? Choice.BREAK : Choice.ALLOW;
            permissionWait = 0;
            return false;
        }
        if (foodChoice == Choice.WAIT || --permissionWait == 0) {
            foodRuleAfter = level().getGameTime() + 400;
            stopGoal();
        } else {
            SurfaceApproach.stopWalking(entity);
            entity.getLookControl().setLookAt(point.x, point.y, point.z);
        }
        return true;
    }

    public boolean waitingForServing() { return task == Task.FOOD && foodChoice == Choice.HOLD && permissionWait > 0; }
    /** Game tick when the current wait at food began (distinguishes successive waits for the wheel's full-wheel toggle). */
    public long servingWaitAt() { return servingWaitAt; }

    public boolean permitServing(Player owner) {
        if (!waitingForServing() || !entity.pet().owned(owner)) return false;
        Vec3 contact;
        if (targetFood != null) {
            if (!targetFood.isAlive() || targetFood.hasPickUpDelay() || !seeksFood(targetFood.getItem())) return false;
            contact = groundFoodContact(targetFood);
        } else {
            if (bowlStand == null || !(level().getBlockEntity(targetBlock) instanceof CareBlockEntity bowl) || !bowl.hasFood(this::seeksFood)) return false;
            contact = bowlStand.aboveLip();
        }
        if (!(foodRoute != null ? foodRoute.reaches(entity, contact) : targetFood != null ? ItemContact.reaches(entity, targetFood)
                : bowlStand.reaches(entity))) return false;
        foodChoice = Choice.ALLOW;
        permissionWait = 0;
        entity.pet().lessons().performed(Ability.WAIT, true);
        GameplayLog.event(entity, "rules", "permitted rule=no_eating_unasked owner={} source={}", owner.getUUID(), GameplayLog.at(contact));
        seekFood();
        return true;
    }

    private void seekFood() {
        if (!canEat() || !EventHooks.canEntityGrief(level(), entity)) { stopGoal(); return; }
        if (targetFood != null && (!targetFood.isAlive() || closedYet(targetFood) || !seeksFood(targetFood.getItem()))) {
            if (foodChoice != null) { stopGoal(); return; }
            targetFood = null;
            foodRoute = null;
        }
        if (planWait == 0 && entity.onGround() && faintForFood() && seesMealAhead()) planWait = wildAt(targetFood != null ? targetFood.getUUID() : targetBlock);
        // The contest winner watches the portion through the claim beat, a starved body stands before the food for its shout. It can still be taken away.
        if (planWait > 0 && (targetFood != null || targetBlock != null)) {
            var at = targetFood != null ? targetFood.position() : Vec3.atCenterOf(targetBlock);
            SurfaceApproach.halt(entity);
            SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), at));
            entity.getLookControl().setLookAt(at.x, at.y, at.z, 20, 20);
            return;
        }
        if (targetFood != null) {
            if (foodRoute == null) entity.getLookControl().setLookAt(targetFood, 20, 20);
            else if (!braidAtFood(groundFoodContact(targetFood))) return;
            var way = foodRoute != null || meal.inspecting(targetFood) ? IntentRunner.Result.DONE : itemStand.come("life_walk", entity, targetFood, foodPace(), walk);
            if (way == IntentRunner.Result.DONE) {
                if (meal.inspectsStrangeFood(targetFood, foodRoute == null)) return;
                var rivals = level().getEntitiesOfClass(YukkuriEntity.class, targetFood.getBoundingBox().inflate(1.5), other ->
                        other != entity && other.isAlive() && other.life().canEat() && Senses.sees(entity, other)
                                && !other.life().foodRejected(targetFood)
                                && (!other.life().contestsFood() || targetFood.equals(other.life().targetFood)));
                int wait=nutrition<FoodOrder.STARVING_BELOW?0:queueBudget;
                // Only a portion too small for everyone is contested. Two fed-enough adults stage a contest at it (the verdict lands in
                // foodVerdict); a starving body never stands to contest and takes it, and a pair that cannot stage one (a child, a pair
                // that contested a moment ago) keeps the order: the one that looks hungrier goes first, equal looks split by id, and the
                // one behind spends its waiting budget (20..220 ticks, self-control) and then goes, so it never waits for good.
                boolean scarce = targetFood.getItem().getCount() <= rivals.size();
                boolean looksHungry = looksHungry();
                // A fed body does not pull a rival that visibly looks hungry into a contest: that one goes first by the order below.
                if (scarce && nutrition >= FoodOrder.STARVING_BELOW && rivals.stream().anyMatch(rival -> rival.life().contestsFood()
                        && targetFood.equals(rival.life().targetFood) && rival.life().standsToContestFood()
                        && (looksHungry || !rival.life().looksHungry())
                        && entity.groupInteraction().contest(rival, ContestPrizes.food(targetFood)))) return;
                boolean behindRival = scarce && rivals.stream().anyMatch(rival ->
                        rival.life().contestsFood() && FoodOrder.yieldsTo(looksHungry, entity.getUUID(), rival.life().looksHungry(), rival.getUUID()));
                if (behindRival && queueTicks++ < wait) {
                    entity.getNavigation().stop();
                    if (queueTicks == 1) {
                        personality.decided("wait_food"); Performances.play(entity, "neutral.wait_turn", Facts.of("wait_turn_food"));
                        GameplayLog.event(entity, "meal", "food_order wait_behind rivals={} stack={} nutrition={} budget={}",
                                rivals.size(), targetFood.getItem().getCount(), nutrition, wait);
                    }
                    return;
                }
                if (waitsForServing(groundFoodContact(targetFood))) return;
                if (takeGroundFood(targetFood, foodRoute, foodChoice == Choice.BREAK ? entity.pet().owner() : null)) {
                    if (!useBowlNicely && targetBlock != null
                            && level().getBlockEntity(targetBlock) instanceof CareBlockEntity bowl && bowl.hasFood(this::seeksFood)) {
                        GameplayLog.event(entity, "lesson", "bowl skipped for loose food bowl={}", targetBlock);
                        entity.pet().lessons().performed(Ability.FOOD_GUARD, false);
                    }
                }
            } else if (way == IntentRunner.Result.EXHAUSTED) refuseServingRoute(targetFood.position(), null, "no_mouth_contact");
        } else if (targetBlock != null && !avoidsField(targetBlock)
                && level().getBlockEntity(targetBlock) instanceof CareBlockEntity bowl
                // An empty bowl is only known once the body sees it: until then it keeps walking there (as at a waterer).
                && (bowl.hasFood(this::seeksFood) || !Senses.sees(entity, targetBlock, Cue.Need.FOOD))) {
            if (!entity.onGround()) return;
            if (!oral().isDown() && waitsAtSupply(SupplyGuard.BOWL)) return;
            if (bowlStand == null) {
                bowlStand = ItemContact.bowlStand(entity, targetBlock);
                if (bowlStand != null && useBowlNicely)
                    foodRoute = MealRoute.choose(entity, bowlStand.aboveLip(), bowlStand.yaw(), false);
            }
            if (bowlStand == null) {
                refuseDishRoute("no_reachable_dish_stand");
                return;
            }
            if (foodRoute != null && !braidAtFood(bowlStand.aboveLip())) return;
            if (foodRoute == null && !meetDish()) return;
            if (waitsForServing(bowlStand.aboveLip())) return;
            if (foodRoute == null && claimDish(SupplyGuard.BOWL, nutrition)) return;
            if (foodRoute == null && !oral().goDown(bowlStand.contact(), DishFit.firstContact(ClipMarkers.of("eat").length(), false))) return;
            UUID breachOwner = foodChoice == Choice.BREAK ? entity.pet().owner() : null;
            if (useBowlNicely) {
                if (foodRoute != null) {
                    var contact = bowlStand.aboveLip();
                    if (!meal.beginTuftMeal(foodRoute, new MealRoute.Serving(() -> contact,
                            receiver -> handBowlFood(bowl, receiver, "braid"),
                            one -> MealRoute.restore(entity, bowl, one), true, null), breachOwner)) stopGoal();
                    return;
                }
                boolean taken = handBowlFood(bowl, one -> {
                    if (!beginMeal(one, null, false)) return false;
                    meal.bowlMeal();
                    return true;
                }, "mouth");
                if (!taken) stopGoal();
                else if (entity.pet().ownedBy(breachOwner)) entity.pet().conscience().breach(HouseRule.NO_EATING_UNASKED);
            } else {
                Performances.play(entity, "fear.bowl_hand_feed", Facts.of(""));
                if (bowl.handFood(this::seeksFood, one -> {
                    var dropped = ItemContact.release(entity, one, 0);
                    if (dropped == null) return false;
                    targetFood = dropped;
                    wildFor = dropped.getUUID();
                    foodRoute = groundFoodRoute(dropped);
                    GameplayLog.event(entity, "meal", "bowl spilled item={} source={} drop={} count={}",
                            one.getItem(), bowl.getBlockPos(), dropped.getUUID(), one.getCount());
                    return true;
                })) {
                    HumanNpc.witnessedBowlTake(entity, bowl.getBlockPos());
                    entity.pet().lessons().performed(Ability.FOOD_GUARD, false);
                    targetBlock = null;
                } else stopGoal();
            }
        } else if (targetBlock != null && !(level().getBlockEntity(targetBlock) instanceof CareBlockEntity)) {
            Vec3 spot = Vec3.atBottomCenterOf(targetBlock);
            boolean arrived = entity.distanceToSqr(spot) <= 2.5 * 2.5;
            if (arrived || (Senses.sees(entity, targetBlock, Cue.Need.FOOD) && entity.distanceToSqr(spot) <= 6.0 * 6.0
                    && level().getEntitiesOfClass(ItemEntity.class, new AABB(targetBlock).inflate(2.5),
                    i -> i.isAlive() && seeksFood(i.getItem())).isEmpty())) {
                meal.forgetGoodFood(targetBlock);
                stopGoal();
            } else if (!closesIn(spot, foodPace(), () -> entity.distanceToSqr(spot) <= 2.5 * 2.5)) {
                meal.forgetGoodFood(targetBlock);
                stopGoal();
            }
        } else { lookAtDish(); stopGoal(); }
    }
    private boolean handBowlFood(CareBlockEntity bowl, Predicate<ItemStack> receiver, String holder) {
        if (bowl.isRemoved()) return false;
        boolean taken = bowl.handFood(this::seeksFood, one -> {
            if (!receiver.test(one)) return false;
            GameplayLog.event(entity, "meal", "pickup item={} count=1 source={} holder={}", one.getItem(), bowl.getBlockPos(), holder);
            return true;
        });
        if (taken) HumanNpc.witnessedBowlTake(entity, bowl.getBlockPos());
        return taken;
    }

    /** A serving already at mouth reach can draw a complaint. */
    private void refuseReachableServing() {
        var serving = refusedServingAtReach();
        if (!serving.isEmpty()) meal.refuseAtReach(serving, null);
    }

    /** Read-only: a serving within mouth reach that this body refuses and has not yet complained about (the offer's fact). */
    private ItemStack refusedServingAtReach() {
        for (var item : level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(.6), item ->
                item.isAlive() && !item.hasPickUpDelay() && acceptsFood(item.getItem()) && entity.hasLineOfSight(item)
                        && ItemContact.reaches(entity, item))) {
            if (meal.complaintDue(item.getItem())) return item.getItem();
        }
        var feet = entity.blockPosition();
        for (var at : BlockPos.betweenClosed(feet.offset(-1, -1, -1), feet.offset(1, 1, 1))) {
            if (!(level().getBlockEntity(at) instanceof CareBlockEntity bowl)) continue;
            var food = bowl.peekFood(this::acceptsFood);
            if (food.isEmpty()) continue;
            var stand = ItemContact.bowlStand(entity, at);
            if (stand != null && stand.reaches(entity) && meal.complaintDue(food)) return food;
        }
        return ItemStack.EMPTY;
    }

    private static Vec3 groundFoodContact(ItemEntity food) { return food.position().add(0, .06, 0); }

    private MealRoute groundFoodRoute(ItemEntity food) {
        var contact = groundFoodContact(food);
        return MealRoute.choose(entity, contact, SurfaceApproach.yaw(entity.position(), contact), false);
    }

    private boolean braidAtFood(Vec3 contact) {
        if (foodRoute.reaches(entity, contact)) return true;
        var stand = foodRoute.stand();
        if (SurfaceApproach.arrived(entity, stand)) {
            SurfaceApproach.face(entity, foodRoute.yaw());
            if (Math.abs(Mth.wrapDegrees(entity.yBodyRot - foodRoute.yaw())) <= 3 && !foodRoute.reaches(entity, contact)) foodRoute = null;
        } else if (!closesIn(stand, 1.15, () -> SurfaceApproach.arrived(entity, stand))) foodRoute = null;
        return false;
    }

    private boolean takeGroundFood(ItemEntity food, MealRoute route, UUID breachOwner) {
        if (route != null) return meal.beginTuftMeal(route, new MealRoute.Serving(() -> groundFoodContact(food),
                receiver -> braidGroundFood(food, receiver), one -> false, false, null), breachOwner);
        var item = food.getItem().getItem();
        UUID thrower = food.getOwner() instanceof Player p && p.isAlive() && food.tickCount < 600 ? p.getUUID() : null;
        boolean taken = EventHooks.canEntityGrief(level(), entity)
                && ItemContact.take(entity, food, one -> beginMeal(one, thrower, false)) == Take.TAKEN;
        if (taken) {
            logGroundFood(food, item, "mouth");
            if (thrower != null) {
                var giver = level().getPlayerByUUID(thrower);
                if (giver != null) entity.danger().easedByFood(thrower, entity.distanceTo(giver));
                GameplayLog.event(entity, "meal", "thrown_food_taken item={} thrower={} nutrition={}", item, thrower, nutrition);
            }
        }
        if (taken && entity.pet().ownedBy(breachOwner)) entity.pet().conscience().breach(HouseRule.NO_EATING_UNASKED);
        return taken;
    }

    private boolean braidGroundFood(ItemEntity food, Predicate<ItemStack> receiver) {
        if (!food.isAlive() || food.hasPickUpDelay() || !EventHooks.canEntityGrief(level(), entity)) return false;
        var one = food.getItem().copyWithCount(1);
        if (!receiver.test(one)) return false;
        ItemContact.debit(food);
        logGroundFood(food, one.getItem(), "braid");
        return true;
    }

    private void logGroundFood(ItemEntity food, Item item, String holder) {
        entity.forageTrip().pilfer().tookPicnic(food, new ItemStack(item));
        GameplayLog.event(entity, "meal", "pickup item={} count=1 source={} remaining={} holder={}", item, food.getUUID(),
                food.getItem().getCount(), holder);
    }
    private boolean clearContact(BlockPos pos) {
        return level().clip(new ClipContext(entity.getEyePosition(), Vec3.atCenterOf(pos),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity)).getBlockPos().equals(pos)
                || entity.blockPosition().distManhattan(pos) <= 1;
    }
    // ==== home and paths ====
    public void stopGoal() {
        // A bout that took the body is about the raid's own mouthful: the raid waits for the verdict, so the out-puffed thief
        // still has its loot to put down and its keeper's prize can settle. The goal ticks again when the bout ends.
        if (task == Task.RAID && entity.groupInteraction().active()) return;
        accountEnvironmentalWake();
        if(task==Task.SLEEP&&sleepTicks>=20)GameplayLog.limited(entity,"sleep","stop",200,
                "stopped source=life ticks={} energy={} nutrition={} panic={} water={} rain={}", () -> new Object[]{
                    sleepTicks,energy,nutrition,entity.isPanicking(),entity.isInWaterOrBubble(),level().isRainingAt(entity.blockPosition())});
        if (task == Task.NAP) stopFatigueRest();
        walk.stop();
        temperature.stop();
        garbage.stop();
        stallTheft.stop();
        denRaid.stop();
        entity.wintering().stopMeal();
        endFoodGlass();
        endFoodBeg(false);
        resetDishGuardState();
        foodRoute = null;
        overflowSpot = null;
        walkStart = null;
        task = Task.NONE; targetFood = null; targetBlock = null; toiletPitCell = null; resetSleep(); toiletTicks = drinkTicks = 0; planWait = 30;
        entity.getNavigation().stop();
    }

    /** It is not in this bed, and there is no room for it or its walk there got nowhere, not only for a crowd in the way: it sleeps beside it. */
    private boolean shutOut(BlockPos bed) {
        var spot = FamilyNest.restPosition(entity, bed);
        return (spot == null || !walkable(spot) && !bedSpot.crowded(bed)) && FamilyNest.bedOccupancy(entity, bed) != Occupancy.INSIDE_SUPPORTED;
    }
    boolean walkable(Vec3 spot) { return !walk.failed() || walk.admits(entity, spot); }
    /** At its spot in this bed, wholly inside where the bed is a nest. */
    private boolean settled(BlockPos bed, Vec3 spot, boolean shared) {
        var here = FamilyNest.bedOccupancy(entity, bed);
        return (here == null || here == Occupancy.INSIDE_SUPPORTED) && (shared ? SurfaceApproach.at(entity, spot) : entity.distanceToSqr(spot) < .16);
    }

    private void sleepBeside(CareBlockEntity nest) {
        SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), nest.centre()));
        GameplayLog.event(entity, "home", "nest overflow sleep nest={} at={} reason={}", nest.getBlockPos(),
                GameplayLog.at(entity.position()), FamilyNest.restPosition(entity, nest) == null ? "no_space_tonight" : "shut_out");
        targetBlock = null; overflowSpot = null; task = Task.SLEEP; resetSleep();
    }

    private Vec3 findOverflowSpot(CareBlockEntity care, boolean requireCover) {
        return FamilyNest.overflowSpot(entity, care,
                pos -> quietSite(pos) && !Sky.rainOnStand(entity, pos) && (!requireCover || covered(pos)),
                this::covered);
    }

    public boolean dryStand(BlockPos pos){ return home.dryStand(pos); }
    public boolean foothold(BlockPos pos){ return home.foothold(pos); }
    public boolean gentleRoom(BlockPos pos){ return home.gentleRoom(pos); }
    public boolean boutHazardFree(BlockPos pos){ return home.boutHazardFree(pos); }

    /**
     * The verdict of a bed contest played at the lip: the winner takes the bed the way an uncontested arrival does; the loser leaves
     * and does not look for a bed again until the same wait a yielded bed always costs, so it ends at another free bed or waits.
     */
    public void bedVerdict(BlockPos bed, boolean won, UUID rival) {
        if (!won) {
            home.yieldedBed();
            GameplayLog.event(entity, "home", "yielded contested bed nest={} rival={}", bed, rival);
            return;
        }
        var care = NestDoorway.bed(entity, bed);
        if (care != null && care.canClaim(entity)) assignHome(GlobalPos.of(level().dimension(), bed));
    }

    /** A visible prize is the winner's next meal target. The loser leaves this portion for a while. */
    public void foodVerdict(ItemEntity food, boolean won, UUID rival) {
        if (!won) {
            rejectedFood.reject(food.getUUID(), level().getGameTime(), entity.getX(), entity.getZ());
            GameplayLog.event(entity, "meal", "yielded contested food item={} at={} rival={} nutrition={}", food.getItem().getItem(), food.blockPosition(), rival, nutrition);
        } else if (!penned() && maySeekFood() && !entity.pet().care().walk().ignoresScraps()
                && food.isAlive() && seeksFood(food.getItem()) && Senses.sees(entity, food, Cue.Need.FOOD)
                && !foodRejected(food) && EventHooks.canEntityGrief(level(), entity) && canApproachFood(food)) {
            beginFood(food, null);
            GameplayLog.event(entity, "meal", "pursuing contested food source={} rival={} pause={}", food.getUUID(), rival, Contest.GLOAT_TICKS);
        }
        planWait = Contest.GLOAT_TICKS;
    }

    private void approachUnclaimedBed() {
        var bed = NestDoorway.bed(entity, targetBlock);
        var stand = bed == null ? null : home.entrance(targetBlock);
        if (bed == null || hasUrgentNeed() || home() != null && !naturalHome() || entity.social().canContinue()) {
            stopGoal(); return;
        }
        var snap = entity.drive().snapshot();
        if (snap != null && snap.top() != null && "home_claim".equals(snap.top().key().domain())
                && "occupy".equals(snap.top().key().intentId()) && targetBlock.equals(snap.top().key().target())) {
            stopGoal(); return;
        }
        // Two bodies at a one-body lip cannot both put their centres on its approach point.
        BooleanSupplier atLip = () -> targetBlock != null && entity.distanceToSqr(stand) <= entity.getBbWidth() * entity.getBbWidth()
                && clearContact(targetBlock);
        if (stand == null || !atLip.getAsBoolean()) {
            if (stand == null || SurfaceApproach.at(entity, stand) || !closesIn(stand, 1, atLip)) {
                walkFailed = true;
                stopGoal();
            }
            return;
        }
        var rival = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(2),
                y -> y != entity && (y.life().task == Task.CLAIM_BED && targetBlock.equals(y.life().targetBlock)
                                || !bed.canClaim(entity) && bed.owns(y.getUUID()))
                        && y.distanceToSqr(stand) <= Math.pow(y.getBbWidth() + entity.getBbWidth(), 2)
                        && entity.hasLineOfSight(y)).stream().findFirst();
        // Two claimants at one lip contest it in a bout (the verdict lands in bedVerdict), also when the other came a moment sooner and has
        // just taken the bed, which was free when this one set out; a pair that cannot stage one settles it silently by the same odds,
        // so exactly one of them yields.
        var prize = ContestPrizes.bed(targetBlock);
        if (rival.isPresent() && entity.groupInteraction().contest(rival.get(), prize)) return;
        boolean beaten = rival.isPresent() && !Contest.beats(entity, rival.get(), prize);
        if (beaten || !bed.canClaim(entity)) {
            var winner = beaten ? rival.get().getUUID() : bed.resident();
            Performances.play(entity, "sad.bed_yielded", Facts.of("wait_turn_bed").band(personality.temperament().is(Gate.WARY) ? "wary" : "boldish"));
            home.yieldedBed();
            GameplayLog.event(entity,"home","yielded contested bed nest={} rival={}",targetBlock,winner);
        } else assignHome(GlobalPos.of(level().dimension(),targetBlock));
        stopGoal();
    }
    private boolean restable(BlockPos pos){ return home.restable(pos); }
    public boolean covered(BlockPos pos){ return home.covered(pos); }
    private boolean rainOutside(){ return home.rainOutside(); }
    public BlockPos entrance(BlockPos nest){ var at=home.entrance(nest); return at==null?null:BlockPos.containing(at); }
    /** The supported stand at its real coordinates, for callers that walk to it. */
    public Vec3 homeApproach(BlockPos nest) {
        var bed = NestDoorway.bed(entity, nest);
        if (bed != null) return NestDoorway.stand(entity, bed);
        var entrance = home.entrance(nest);
        var near = entrance == null ? Vec3.atBottomCenterOf(nest) : entrance;
        return SurfaceApproach.restingFloor(entity, near.add(0, .1, 0));
    }
    public boolean assignHome(GlobalPos selected){ return home.assignHome(selected); }
    public Vec3 homeEntrance(BlockPos nest) { return home.entrance(nest); }
    public boolean assignNaturalHome(BlockPos selected){ return home.assignNaturalHome(selected); }
    /** Check every route before changing any address, then release the former den beds. */
    public static boolean assignNaturalHomeTogether(BlockPos selected,List<YukkuriEntity> members) {
        if(members.stream().anyMatch(y->!y.life().home.canAssignNaturalHome(selected)))return false;
        for(var member:members)member.life().home.commitNaturalHome(selected);
        for(var member:members)member.habitat().release();
        return true;
    }
    public void releaseHome(){ home.releaseHome(); }
    public void bedRemoved(BlockPos pos) {
        if((task==Task.SLEEP || task==Task.HOME) && pos.equals(targetBlock)) stopGoal();
    }
    void nestRemoved(BlockPos pos) {
        bedRemoved(pos);
        homeProvider().lostHome(entity,pos);
        releaseHome();
    }
    /** An individual without an address takes the nearest free nest its stage and body fit (also the shared nest's release of a grown child). */
    boolean claimNearestNest(){ return home.claimNearestNest(); }
    public BlockPos homeStand(){ return home.homeStand(); }
    /** Whether its way to {@code to} is a flight home, which its own hunting life offers: then no walk home is planned. */
    public boolean fliesHome(BlockPos to) { return homeProvider().fliesHome(entity, to); }
    public Predicate<BlockPos> quietSites(BlockPos centre, int radius) {
        return homeProvider().quietSites(entity, centre, radius);
    }
    public boolean quietSite(BlockPos site) { return quietSites(site, 0).test(site); }
    private boolean maintainHome(){ return home.maintainHome(); }
    private BlockPos nearestCare(CareBlock.Kind kind, boolean requireFood){ return home.nearestCare(kind, requireFood); }
    /** Whether a drink is reachable under this reading of what the body knows (belief, or the world's truth for scoring only). */
    public boolean hasDrink(Knowledge knowledge) { return home.nearestDrink(true, knowledge) != null; }
    public boolean hasBowlFood(Knowledge knowledge) { return nearestCare(CareBlock.Kind.BOWL, true, knowledge) != null; }
    private BlockPos nearestCare(CareBlock.Kind kind, boolean requireFood, Knowledge knowledge) { return home.nearestCare(kind, requireFood, knowledge); }
    private boolean wantsStreetRinse() {
        return hygiene < 60 && nutrition >= 30 && !rainOutside() && FoundShelter.streetUser(entity)
                && level().getGameTime() >= streetDrinkAfter && MouthGates.allowsDrink(mouthFree());
    }
    public Path path(BlockPos target, boolean escapeWater) {
        // A nest occupies the feet cell with a fractional-height floor. Vanilla's walk node
        // sits at floor(y + collisionShape.max(Y) + .5), which for a low nest is the nest cell itself.
        BlockState targetState = level().getBlockState(target);
        if(targetState.getBlock() instanceof CareBlock care&&care.kind()==CareBlock.Kind.NEST) {
            VoxelShape shape = targetState.getCollisionShape(level(), target);
            if(!shape.isEmpty()) target = new BlockPos(target.getX(), (int)Math.floor(target.getY() + shape.max(Direction.Axis.Y) + .5), target.getZ());
        }
        float old = entity.getPathfindingMalus(PathType.WATER);
        if (escapeWater) entity.setPathfindingMalus(PathType.WATER, 0);
        Path path;
        try { path = entity.getNavigation().createPath(target, 0); }
        finally { if (escapeWater) entity.setPathfindingMalus(PathType.WATER, old); }
        if (path == null || !path.canReach()) return null;
        if (!entity.profile().amphibious()) {
            boolean leftWater = !escapeWater;
            for (int i=0; i<path.getNodeCount(); i++) {
                var node = path.getNode(i);
                boolean wet = !level().getFluidState(new BlockPos(node.x,node.y,node.z)).isEmpty();
                if (wet && leftWater) return null;
                if (!wet) leftWater = true;
            }
        }
        return path;
    }
    /** Set only while a household moves into a home it has already inspected: the pathfinder's short range must not veto a walk of a few dozen blocks. */
    private boolean trustRoutes;
    public void trustRoutes(boolean value) { trustRoutes = value; }
    /** Drop cached route answers after this body reshapes terrain beside itself. */
    public void forgetReach() { reachMemo.clear(); }
    /** Answers of the last {@link #REACH_MEMO} ticks from this block: asking again about an unchanged target costs no new route plan. */
    private static final int REACH_MEMO = 40;
    private final java.util.HashMap<Long, Boolean> reachMemo = new java.util.HashMap<>();
    private BlockPos reachFrom;
    private long reachSince;
    public boolean reachable(BlockPos target, boolean escapeWater) {
        if (trustRoutes) return true;
        if (SurfaceApproach.airborne(entity)) {
            var stand = SurfaceApproach.floor(entity, Vec3.atBottomCenterOf(target));
            return stand != null && SurfaceApproach.canApproach(entity, stand);
        }
        long now = level().getGameTime();
        var here = entity.blockPosition();
        if (!here.equals(reachFrom) || now - reachSince > REACH_MEMO || reachMemo.size() >= 32) { reachMemo.clear(); reachFrom = here; reachSince = now; }
        return reachMemo.computeIfAbsent(target.asLong() * 4 + (escapeWater ? 1 : 0), key -> path(target, escapeWater) != null);
    }
    /**
     * A walk of choice (a stroll, a search leg), not of need: reachable, and not down a ledge the body cannot climb back. A drop
     * past its step plus hop height leaves it in whatever lies below, so the walk is taken only when, for every such drop on the
     * route, a dry route leads from the destination back to that drop's top (a slope round the cliff). Without one the pocket below
     * is a trap with no exit.
     */
    public boolean reachableAndBack(BlockPos target) {
        if (trustRoutes) return true;
        if (SurfaceApproach.airborne(entity)) return false;
        long now = level().getGameTime();
        var here = entity.blockPosition();
        if (!here.equals(reachFrom) || now - reachSince > REACH_MEMO || reachMemo.size() >= 32) { reachMemo.clear(); reachFrom = here; reachSince = now; }
        return reachMemo.computeIfAbsent(target.asLong() * 4 + 2, key -> {
            var route = path(target, false);
            return route != null && comesBack(route);
        });
    }
    private boolean comesBack(Path route) {
        double regain = entity.getAttributeValue(Attributes.STEP_HEIGHT) + BodyAbility.of(entity).hopHeight();
        double safeDrop = BodyAbility.of(entity).safeDrop(entity.family().adult());
        var end = route.getNodePos(route.getNodeCount() - 1);
        for (int i = 1; i < route.getNodeCount(); i++) {
            var top = route.getNodePos(i - 1);
            int drop = top.getY() - route.getNodePos(i).getY();
            if (drop > safeDrop) {
                GameplayLog.limited(entity, "move", "unsafe_drop", 400,
                        "walk refused: drop of {} blocks at {} exceeds safe drop {}", () -> new Object[]{drop, top, safeDrop});
                return false;
            }
            if (drop <= regain) continue;
            if (dryRouteFrom(end, Set.of(top))) continue;
            GameplayLog.limited(entity, "move", "one_way_drop", 400,
                    "walk refused: drop of {} blocks at {} cannot be climbed back from the destination {}", () -> new Object[]{drop, top, end});
            return false;
        }
        return true;
    }

    /** Full dry route for a land march. Planning leaves the actor's current movement alone. */
    public Path dryTravelPath(Set<BlockPos> targets) {
        var navigation = (YukkuriGroundNavigation)entity.getNavigation();
        return dryTravel(navigation.createTravelPath(targets));
    }

    /** Full route allowing water nodes for amphibious bodies. Planning leaves the actor's current movement alone. */
    public Path travelPath(Set<BlockPos> targets) {
        var navigation = (YukkuriGroundNavigation)entity.getNavigation();
        var route = navigation.createTravelPath(targets);
        return route != null && route.canReach() ? route : null;
    }

    public boolean dryRouteFrom(BlockPos from, Set<BlockPos> targets) {
        var navigation = (YukkuriGroundNavigation)entity.getNavigation();
        return dryStand(from) && dryTravel(navigation.surveyTravelPath(from, targets)) != null;
    }

    private Path dryTravel(Path route) {
        if (route == null || !route.canReach()) return null;
        for (int i = 0; i < route.getNodeCount(); i++) {
            var node = route.getNodePos(i);
            var floor = node.below();
            // A soaked but solid floor (a flooded den's) carries it dry-shod; only water it would stand in or float on is no way.
            if (!level().hasChunkAt(node) || !level().getFluidState(node).isEmpty() || !level().getFluidState(floor).isEmpty()
                    && !level().getBlockState(floor).isFaceSturdy(level(), floor, Direction.UP)) return null;
        }
        return route;
    }
    /** Walk to a dry target on land: full paths within range, partial paths farther away until the full check comes near.
     * A step or short fall continues on landing; a genuinely unreachable destination still fails. */
    private final GoTo.Travel walk = new GoTo.Travel();

    /** One walk to a stand cell through {@link GoTo}, ended by the caller's own arrival fact (the same test its next step reads, so the
     *  walk never stops where that step would not start). False when it leads no nearer: the want itself is refused on that. */
    private boolean walkTo(BlockPos cell, double speed, BooleanSupplier arrived) {
        return walkTo(Vec3.atBottomCenterOf(cell), speed, arrived);
    }
    private boolean walkTo(Vec3 stand, double speed, BooleanSupplier arrived) {
        boolean leads = leads(stand, speed, arrived);
        if (!leads) walkFailed = true;
        return leads;
    }
    /** The same walk for a want that may turn to another source or stand when this one is out of reach. */
    private boolean leads(Vec3 stand, double speed, BooleanSupplier arrived) {
        // The walk asks once more as it stops, and the step may have dropped its cell by then: most arrival tests read that cell.
        boolean aimed = targetBlock != null;
        var result = walk.tick("life_walk", entity, stand, speed, () -> (!aimed || targetBlock != null) && arrived.getAsBoolean());
        return result != IntentRunner.Result.EXHAUSTED && result != IntentRunner.Result.LOST;
    }
    /** The same walk up to a contact: the last clear stretch is one straight step, right onto the spot. */
    private boolean closesIn(Vec3 stand, double speed, BooleanSupplier contact) {
        if (!SurfaceApproach.tryStraightStep(entity, stand, speed)) return leads(stand, speed, contact);
        walk.stop();
        return true;
    }
    /** A walk of this tick found no route: the step ends FAILED, so the chooser refuses the want on its facts. */
    private boolean walkFailed;
    /** At the ground toilet stand: the place the release starts from. */
    private boolean atGroundStand() {
        return entity.distanceToSqr(Vec3.atBottomCenterOf(targetBlock)) <= .25 && SurfaceApproach.supported(entity, entity.position());
    }
    /** Close enough to the water, in sight of it and on firm ground to drink. */
    private boolean atDrink() {
        return entity.distanceToSqr(Vec3.atCenterOf(targetBlock)) < 2.25 && home.seesWater(targetBlock) && SurfaceApproach.supportedGround(entity, entity.position());
    }
    public boolean navigate(BlockPos target, double speed, boolean escapeWater) {
        // This is a movement request, unlike reachable(): failure must not leave an earlier destination running.
        return entity.getNavigation().moveTo(path(target, escapeWater), speed);
    }

    // ==== save and load ====
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag(); tag.putInt("Version", 1);
        tag.putFloat("Nutrition", nutrition); tag.putFloat("Energy", energy); tag.putFloat("Hygiene", hygiene);
        tag.putFloat("Bladder", toiletNeeds.bowel); tag.putFloat("Urine", toiletNeeds.urine); tag.putFloat("Wetness", wetness); tag.putLong("AgeTicks", ageTicks);
        tag.putInt("ImmersionTicks", immersionTicks);
        tag.put("Temperature", temperature.save());
        tag.put("Wintering", entity.wintering().save());
        tag.putInt("ExerciseReliefTicks",exerciseReliefTicks);
        tag.putFloat("Dryness",dryness);doses.save(tag);
        tag.putFloat("WrapStrain", wrapStrain.strain()); tag.putBoolean("WrapStuck", wrapStrain.stuck());
        tag.putInt("HungerProgress", metabolismTicks); tag.putInt("EnergyProgress", energyTicks); tag.putInt("HygieneProgress", hygieneTicks);
        tag.putInt("StarvingTicks", starvingTicks);
        tag.putInt("RestWait", restWait); tag.putInt("SocialWait", socialWait);
        if (scolded()) {
            var fields = new ListTag();
            avoidedFields.forEach((site, until) -> {
                var field = new CompoundTag();
                field.putLong("Site", site.asLong());
                field.putLong("Until", until);
                fields.add(field);
            });
            tag.put("AvoidedFields", fields);
        }
        denRaid.save(tag);
        meal.save(tag);
        home.save(tag);
        accessory.save(tag);
        if (!paperCover.isEmpty()) {
            var cover = new CompoundTag();
            cover.put("Items", paperCoverItems());
            tag.put("PaperCover", cover);
        }
        tag.putFloat("Pickiness", pickiness);
        if (predatorClockInit) tag.putDouble("PredatorClockShift", predatorClockShift);
        tag.put("Personality", personality.save()); return tag;
    }
    private static float bounded(CompoundTag tag, String name, float fallback) {
        float value = tag.contains(name, Tag.TAG_ANY_NUMERIC) ? tag.getFloat(name) : fallback;
        return Float.isFinite(value) ? Math.clamp(value, 0, 100) : fallback;
    }
    /** Aquatic Marisa still drowns, but takes three ordinary immersion intervals to lose each health point. */
    private int immersionInterval() { return entity.profile().aquatic() ? 60 : 20; }
    public void load(CompoundTag tag) {
        nutrition = bounded(tag,"Nutrition",60); energy = bounded(tag,"Energy",80); hygiene = bounded(tag,"Hygiene",100);
        toiletNeeds.bowel = bounded(tag,"Bladder",0); toiletNeeds.urine = bounded(tag,"Urine",0); wetness = bounded(tag,"Wetness",0); ageTicks = Math.max(0,tag.getLong("AgeTicks"));
        immersionTicks = Math.clamp(tag.getInt("ImmersionTicks"), 0, immersionInterval()-1);
        temperature.load(tag.getCompound("Temperature"));
        entity.wintering().load(tag.getCompound("Wintering"));
        exerciseReliefTicks=Math.clamp(tag.getInt("ExerciseReliefTicks"),0,1200);
        dryness=bounded(tag,"Dryness",0);doses.load(tag);
        wrapStrain.load(tag.getFloat("WrapStrain"), tag.getBoolean("WrapStuck"));
        metabolismTicks = Math.clamp(tag.getInt("HungerProgress"),0,23999); energyTicks = Math.clamp(tag.getInt("EnergyProgress"),0,23999);
        starvingTicks = Math.clamp(tag.getInt("StarvingTicks"),0,Math.max(1200,YukkuriConfig.HUNGER_INTERVAL.get()*5)-1);
        fatigueTicks=0; napReady=false;
        hygieneTicks = Math.clamp(tag.getInt("HygieneProgress"),0,23999); restWait = Math.clamp(tag.getInt("RestWait"),0,1200);
        socialWait = Math.clamp(tag.getInt("SocialWait"),0,2400);
        avoidedFields.clear();
        for (var entry : tag.getList("AvoidedFields", Tag.TAG_COMPOUND)) {
            var field = (CompoundTag) entry;
            avoidedFields.put(BlockPos.of(field.getLong("Site")), field.getLong("Until"));
        }
        meal.load(tag);
        home.load(tag); accessory.load(tag);
        paperCover.clear();
        var cover = tag.getCompound("PaperCover");
        if (cover.contains("Items", Tag.TAG_LIST)) {
            for (var entry : cover.getList("Items", Tag.TAG_COMPOUND)) {
                var stack = ItemStack.parseOptional(entity.registryAccess(), (CompoundTag) entry);
                if (!stack.isEmpty()) paperCover.add(stack);
            }
        } else if (!cover.isEmpty()) {
            // Older covers were saved as a single stack directly in this compound.
            var stack = ItemStack.parseOptional(entity.registryAccess(), cover);
            if (!stack.isEmpty()) paperCover.add(stack);
        }
        entity.syncWear();
        pickiness=bounded(tag,"Pickiness",Taste.innate(entity.getUUID()));
        if (tag.contains("PredatorClockShift", Tag.TAG_ANY_NUMERIC)) {
            double loadedShift = tag.getDouble("PredatorClockShift");
            predatorClockShift = Double.isFinite(loadedShift) ? Math.clamp(loadedShift, 0.0, 1.0) : 0.0;
            predatorClockInit = true;
        } else {
            predatorClockShift = 0.0;
            predatorClockInit = false;
        }
        personality.load(tag.getCompound("Personality"));
        task=denRaid.load(tag) ? Task.RAID : Task.NONE;
        targetFood=null; targetBlock=null; walkStart=null; refusedServings.clear(); heldServings.clear(); refusedServingFrom=null;
        resetSleep(); toiletTicks=0; homeWait=20; planWait=0;
    }
}
