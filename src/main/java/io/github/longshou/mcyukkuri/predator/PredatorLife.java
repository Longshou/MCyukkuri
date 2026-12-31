package io.github.longshou.mcyukkuri.predator;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.predator.PredatorFlight.Task;
import io.github.longshou.mcyukkuri.predator.PredatorFlight.Visit;
import static io.github.longshou.mcyukkuri.predator.PredatorFlight.OTHER_TASK_LIMIT;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.coordination.DeadlineMap;
import io.github.longshou.mcyukkuri.world.SearchBudget;
import io.github.longshou.mcyukkuri.world.SearchBudget.Result;


import io.github.longshou.mcyukkuri.life.CombatCourage;
import io.github.longshou.mcyukkuri.intent.Attempts;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.predator.PredatorHuntChoice.RecoveryPlan;
import io.github.longshou.mcyukkuri.predator.PredatorHuntChoice.RoofContext;
import io.github.longshou.mcyukkuri.predator.PredatorHuntChoice.RoofOpening;
import io.github.longshou.mcyukkuri.predator.PredatorHuntChoice.RoofTactic;
import io.github.longshou.mcyukkuri.predator.PredatorHuntChoice.StruckOutcome;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.house.HouseholdEcology;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.ActivityClock;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.EcologyRoutine;
import io.github.longshou.mcyukkuri.life.EcologyRoutines;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.family.FamilyDutyMath;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import net.minecraft.world.entity.EntityDimensions;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.body.FillingResource;
import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.SceneHold;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.RainShelter;
import io.github.longshou.mcyukkuri.human.HumanCommerce;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.settlement.DenBarrier;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Cannibalism;
import io.github.longshou.mcyukkuri.social.PeerDefense;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.nbt.CompoundTag;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Push;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.ShelfApproach;
import io.github.longshou.mcyukkuri.motor.geom.SweptBody;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import java.util.Objects;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.EventHooks;

/** A bounded, interruptible hunt. Movement uses the engine's flying paths and block collision. */
public final class PredatorLife implements EcologyRoutine, MotorOwner {
    /** Acquisition stays within a loaded local view; an active hunt uses bounded path segments to continue past it. */
    private static final double HUNT_RANGE = 60;
    /** Prey this close is taken before carrion; below this nutrition (the same line a foul corpse is still eaten at) carrion comes first. */
    private static final double NEAR_PREY_RANGE = 24, CARRION_NUTRITION = 15, CARRION_RANGE = 10;
    /** Leave margin below the predator-only follow range so a moving target is still reachable by each path search. */
    private static final double FLIGHT_PATH_SEGMENT = 24;
    private static final double PATROL_RADIUS = 60;
    /** Prowl: spots within 8 blocks (the reach of one look around), walked at the pace of a walk to carcass, with a full look_around scan at each. */
    private static final int PROWL_RADIUS = 8;
    private static final double PROWL_SPEED = .85;
    private static int prowlLookTicks() { return YukkuriAction.LOOK_AROUND.durationTicks(); }
    public enum Order { NATURAL, PEACEFUL, HUNT, RETURN }
    /** One attack run: climb above the target, stoop onto it, pull away, circle back (project design, after the Phantom's swoop). */
    enum Pass { APPROACH, STOOP, WITHDRAW }
    /** A combat strike (driving off a blocker) hurts 1.5 so the blocker survives several passes (project design). The tearing bite of a
     *  hunt hurts 2.5: four bites fell a healthy adult, which is what a hungry hunter has to finish before it eats. A hunt's bite only
     *  wounds: the flesh stays on the prey's body and is eaten from the remains after it falls (playtest 11-25, WT-06). */
    static final float BITE_DAMAGE = 2.5f;
    private static final float COMBAT_DAMAGE = 1.5f;
    /** Health ratio at which a blocker counts as driven off. */
    private static final float DRIVEN_OFF = .55f;
    /** Ticks a predator stays and eats after the kill, and stays settled after a combat kill (project design). */
    static final int EAT_PAUSE = 160;
    private static final int KILL_PAUSE = 100;
    private static final int SWOOP_GAP = 40, CONTACT_HOLD = 2, SCREECH_GAP = 100;
    /** Horizontal reach (blocks) inside which a hunter below its rest line still finishes a prey it has already wounded: the 6-block pull-away
     *  after a bite plus a wounded young's flight meanwhile (project design). Beyond it the exhaustion end applies. */
    private static final double FINISH_REACH = 12;
    private static final double SWOOP_HEIGHT = 4.5;
    /** A first-flight ring point is flown once the body comes within this distance (1.2 blocks). */
    private static final double FIRST_FLIGHT_REACH_SQR = 1.44;

    private final YukkuriEntity animal;
    private final NestBuild nestBuild;
    private final PredatorPlay play;
    private final PredatorMigration migration;
    final StoopProgress stoop = new StoopProgress();
    private BlockPos lostNest;
    private long lostNestUntil;
    private Task task = Task.NONE;
    private Visit visiting;
    private Vec3 visitFrom;
    /** The memory tick of each young whose last-perceived place a sweep has already looked over: it is searched for again only after a new perception. */
    private final Map<UUID, Long> swept = new HashMap<>();
    /** The stands of the sweep that looks for the missed young. */
    /** The young the running search looks for, and whether a perceived young (not the end of the sweep) broke it off. */
    private UUID searching;
    private long searchedAt;
    /** The young the parent stays beside after landing, how long it has been calm, and the fall (ChildhoodLife#fellAt) each tended young was tended for. */
    private UUID tending;
    private int calmTicks;
    private final Map<UUID, Long> tended = new HashMap<>();
    /** A young must stay calm this long (ticks, the order of the comfort lick's own settle wait) before the parent takes it that the care is done. */
    private static final int CALM_HOLD = 60;
    private UUID tendedChild;
    private long tendedAt;
    /** Active carry-home / guard target, personality-shaped pre-lift pause, motor action outcome, and periodic feasibility recheck tick. */
    private YukkuriEntity carryChild;
    private int carryPauseTicks;
    /** The shared lift's Grab is running for the carried young: its outcome is read from the next lift call. */
    private boolean liftRunning;
    private Action carryAction;
    private Outcome carryActionOutcome;
    /** What she set out to do failed on the body's own try: the chooser refuses it, once she is down, until its facts change. */
    private boolean attemptFailed;
    /** The stands beside one fallen young where a lift already failed: a refused lift is tried again from another side, never from the same one. */
    private final java.util.Set<Long> liftTried = new java.util.HashSet<>();
    private java.util.UUID liftTriedFor;
    private final MotorOwner carryOwner = new MotorOwner() {
        @Override public String ownerId() { return "predator_carry_young"; }
        @Override public boolean active() { return task == Task.CARRY_YOUNG; }
        @Override public void finished(Action action, Outcome outcome) {
            carryAction = action;
            carryActionOutcome = outcome;
        }
    };
    /** The longest the parent lingers by a tended young (the comfort lick lasts 200 ticks, then the young eases). */
    private static final int STAY_WINDOW = 400;
    private List<Vec3> youngSweep = List.of();
    private int sweepIndex;
    private boolean sweepLooked;
    /** The ground visits that failed, each under the world it failed in: it returns once the predator or the young stands somewhere else, never because time passed. */
    private final Map<Visit, WorldSignature> failedVisits = new java.util.LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Visit, WorldSignature> eldest) { return size() > 16; }
    };
    private Order order = Order.NATURAL;
    private UUID commander;
    private YukkuriEntity prey;
    private ItemEntity food;
    private RemainsEntity corpse;
    private Vec3 destination;
    private BlockPos landingStand;
    /** Stands whose flight this landing attempt already had refused; offering the same one again cannot change the outcome. */
    private final Set<BlockPos> refusedStands = new HashSet<>();
    private record DropKey(Direction dir, int slot, boolean interior) {}
    private static final int REFUSED_DROP_TICKS = 200;
    /** Last refusal tick per delivery (side, slot, interior) spot: untried spots are always tried before expired refusals. */
    private final Map<DropKey, Long> refusedDrops = new HashMap<>();
    private DropKey activeDrop;
    private int dropTicks;
    private BlockPos lastDryStand;
    private long nextLandingSearch;
    private int landingSearchRadius = 8;
    private Long lastPerch, previousPerch;
    private int watchTicks;
    int ticks, landTicks, biteTicks;
    /** The nearest this flight home has come to its landing: while it still gains ground it is not out of time. */
    private double nearestYet = Double.MAX_VALUE;
    private static final double HOMEWARD_GAIN = 4;
    /** Progress watchdog for RETURN/LAND so partial or obstructed approaches refuse the stand instead of hovering to timeout. */
    private static final int LANDING_STALL_TICKS = 120;
    private static final double LANDING_STALL_GAIN = .5;
    private int stallTicks;
    private double stallBestDist = Double.MAX_VALUE;
    private Vec3 stallGoal;
    private int reactWait, restrainWait, prowlPause;
    /** A beaten fighter lands and strolls this far from the body that beat it. */
    private static final int WITHDRAW_CLEARANCE_SQR = 256;
    private static final double ARMED_PREY_PENALTY = 60;
    private static final double MALNOURISHED_PREY_BIAS = 32;
    private Vec3 landingAvoid;
    private BlockPos landingAvoidPad;
    /** Combat (true) is a continuous defensive fight that never feeds or depends on hunger; predation (false) is bite, then eat. */
    private boolean retaliation;
    Pass pass = Pass.APPROACH;
    int passTicks, lastHit = -SWOOP_GAP, lastScreech = -SCREECH_GAP, hits;
    private int restTicks, pendingRest;
    private double rainRestTarget;
    private boolean returnDiverted;
    /** Where the hunter last made out its prey: prey hidden in cover that it cannot make out ({@link PreyEyes#seen}) is looked for there, not where it really stands. */
    private final ThreatEvidence preyEvidence = new ThreatEvidence();
    /** How long a pursuit keeps the last made-out point (longer than the longest {@link PerchScore#lostAfter}, which ends the pursuit first). */
    private static final int PREY_MEMORY = 600;
    /** Where a pursued prey was last made out when the pursuit ended with it alive (carried off, gone into cover, lost): the hunter searches there until {@code searchUntil}, then leaves away from {@code searchAway}. */
    private Vec3 searchSpot, searchAway;
    private long searchUntil;
    /** Waypoints of an aerial prey-search orbit around {@code searchSpot} (WT-27). */
    private List<Vec3> searchSweep = List.of();
    private int searchIndex, searchLegTicks, searchLaps;
    private boolean aerialSearchDone;
    /** After breaking off from a blow, delays voluntary new hunts until settled/recovered and tracks wound licking. */
    private long breakOffUntil;
    private boolean recoveringFromBlow;
    private boolean blowLicked;
    private int lickTicks;
    /** Perceived roof opening and occupants when prey is last seen under a solid roof. */
    private record RoofProbe(Vec3 spot, Vec3 outside, Vec3 inside, RoofOpening opening,
                             Vec3 perch, int seenInside, int armedInside, YukkuriEntity otherPrey,
                             WorldSignature sig) {}
    private Attempts roofAttempts = new Attempts(5);
    private BlockPos roofAttemptsSpot;
    private RoofTactic roofTactic;
    private RoofProbe roofProbe;
    private boolean roofReachedInside;
    private int roofWalkTicks;
    /** Stoops since the last landed bite that pulled away without one; each one moves the next approach to the other side. */
    int missedStoops;
    private String restReason = "";
    boolean contactHold;
    /** The current withdraw follows a stoop that found no bite (blocked or missed), not a landed strike. */
    private boolean thwarted;
    private String shownBeat = "";
    Vec3 withdrawGoal;
    /** The current direct flight command, consumed by travel after the engine has updated its controls. */
    private Vec3 flightGoal;
    private Vec3 takeoffExit;
    /** The first flight's circuit of the aerie and the leg it is on; empty outside {@code FIRST_FLIGHT}. */
    private List<Vec3> firstFlightCircuit;
    private int firstFlightLeg;
    private int firstFlightLegTicks;
    /** The wings have begun to tire this flight: the rest of the circuit is dropped and the nearest perch is the goal. */
    private boolean wingsTired;
    /** How hard this first flight is on the wings (0..1), drawn when it starts; see {@link PredatorFlight#wingCost}. */
    private double wingStrain;
    private double flightSpeed;
    private int flightGoalTick = -1;
    private Vec3 lastFlightGoal;
    private Task lastFlightPathTask;
    private int lastFlightPathTick = Integer.MIN_VALUE;
    private RemainsEntity eatRemains;
    private Push clearingPad;
    private LivingEntity territoryTarget, warnedIntruder;
    private BlockPos drivenFrom;
    private long avoidTerritoryUntil;
    YukkuriEntity bittenPrey;
    long bittenAt;
    /** Prey with an owner that has already been reported to that owner (game time until which the alert is quiet). */
    private static final DeadlineMap<UUID> ALERTED = new DeadlineMap<>();
    private boolean naturalSpawn;

    /** Horizontal unit heading recorded during the stoop/skim before contact braking, seeding the withdraw arc (audit #4). */
    Vec3 stoopHeading;
    /** Alternates each withdraw so the wide bank does not always turn the same way. */
    private int withdrawSide = 1;

    public PredatorLife(YukkuriEntity animal) { this.animal = animal; nestBuild = new NestBuild(animal, this); play = new PredatorPlay(animal, this); migration = new PredatorMigration(animal, this); }
    PredatorMigration migration() { return migration; }
    void offerRelocate(List<Desire> out, Vec3 target, BooleanSupplier apply) {
        want(out, plan("migrate_perch", target, () -> {
            if (!apply.getAsBoolean()) return false;
            destination = target; task = Task.PATROL; return true;
        }), Tier.ORDINARY, PredatorNeeds.CARE - 5);
    }
    void flyRelocation(Vec3 target) { fly(target, .95); }
    void finishRelocationFlight() { land(); }
    /** Owner alerts never outlive their server. */
    public static void resetAlerts() { ALERTED.clear(); }
    public static void forget(Set<UUID> ids) { for (UUID id : ids) ALERTED.remove(id); }
    public boolean active() { return task != Task.NONE; }
    /** True while actively pursuing prey (takeoff, chase, dive), separate from feeding/scavenging. */
    public boolean pursuing() { return task.pursuit(); }
    /** True when this predator is observably menacing to prey: alive, adult (not nestling), awake and not inert. */
    public boolean menacing() {
        return EcologyRoutines.predator(animal) && animal.isAlive() && !animal.body().dying()
                && !animal.inert() && !animal.life().isSleeping()
                && animal.family().adult() && !animal.childhood().nestling();
    }
    /** True while visibly hunting, stalking, or attacking prey (excludes perching, eating, resting and nestling hops). */
    public boolean huntingNow() {
        return menacing() && (pursuing() || task == Task.SEARCH_PREY || task == Task.THREAT_DIVE
                || task == Task.PROWL && (searchingSpot() || roofTactic == RoofTactic.LAND_WALK_IN)
                || bittenPrey != null);
    }
    /** True while pressing a hunt, dive, or active prey search: never wears a crying or frightened face over the hunt. */
    public boolean pressingHunt() {
        return menacing() && !animal.isInWaterOrBubble() && !animal.isOnFire() && !animal.fleeing()
                && !animal.operations().active() && !animal.isLeashed() && !animal.isPassenger()
                && !animal.mind().nonYukkuri() && hunting()
                && (pursuing() || task == Task.SEARCH_PREY
                        || task == Task.PROWL && (searchingSpot() || roofTactic == RoofTactic.LAND_WALK_IN));
    }
    private boolean searchingSpot() {
        return searchSpot != null && animal.level().getGameTime() < searchUntil;
    }
    /** Shared prey-sight gate matching {@code PreyEyes} grass/fern concealment. */
    boolean seesPrey(YukkuriEntity target) {
        return animal.hasLineOfSight(target) && PreyEyes.seen(animal, target);
    }
    @Override public String ownerId() { return Behaviors.PREDATOR_CLEAR_PAD; }
    public Order order() { return obedient() && validCommander() ? order : Order.NATURAL; }
    public String activity() {
        return switch (task) {
            case TAKEOFF -> Behaviors.PREDATOR_TAKEOFF;
            case CHASE -> Behaviors.PREDATOR_CHASE;
            case DIVE -> Behaviors.PREDATOR_DIVE;
            case SCAVENGE -> Behaviors.PREDATOR_FEED;
            case EAT -> Behaviors.PREDATOR_FEED;
            case RETURN, LAND -> Behaviors.PREDATOR_RETURN;
            case PATROL -> Behaviors.PREDATOR_FLY;
            case PERCH -> watchTicks > 0 ? Behaviors.PREDATOR_PERCH : Behaviors.PREDATOR_FLY;
            case FLAP -> Behaviors.PREDATOR_FLAP;
            case WARN, YIELD_TERRITORY -> Behaviors.PREDATOR_SCREECH;
            case THREAT_APPROACH -> Behaviors.PREDATOR_FLY;
            case THREAT_DIVE -> Behaviors.PREDATOR_DIVE;
            case CLEAR_PAD -> Behaviors.PREDATOR_CLEAR_PAD;
            case BRANCH_HOP -> Behaviors.PREDATOR_PERCH;
            case FIRST_FLIGHT, BROOD_FLIGHT, DELIVER, VISIT_YOUNG, SEARCH_YOUNG -> Behaviors.PREDATOR_FLY;
            case SEARCH_PREY -> Behaviors.PREDATOR_SEARCH;
            case PROWL -> prowlPause > 0 ? Behaviors.WILD_LOOK_AROUND : Behaviors.ROAM;
            case CARRY_YOUNG -> animal.motorAction().equals(Grab.ID) ? Behaviors.CARRY_LIFT
                    : animal.predatorFlying() ? Behaviors.PREDATOR_RETURN : Behaviors.CAREGIVER;
            case GUARD_YOUNG -> animal.predatorFlying() ? Behaviors.PREDATOR_FLY : Behaviors.CAREGIVER;
            case FOUND -> nestBuild.activity();
            default -> Behaviors.IDLE;
        };
    }
    /**
     * The face of what the hunt is doing right now (the ACTIVITY rank of the face precedence), or "" outside a hunt.
     * A pure function of the current phase and the body's boldness, nutrition and health, so it holds for the whole phase
     * and releases when the phase ends. Fatigue and hunger never turn it teary: they are the reason for the hunt.
     */
    public String activityFace() {
        String face = huntFace();
        // Yield to LifeMeal's own chew/swallow/relish faces while a bite is actually in the mouth (mealTicks>0): otherwise this
        // activity face keeps strongFace() true and the arbiter drops those faces as a decorative ambient.
        return (task == Task.SCAVENGE || task == Task.EAT) && animal.life().mealTicks() > 0 ? "" : face;
    }
    /** The face the hunt beat owns, before a meal yields it (what {@link #hunting} reads too). */
    private String huntFace() {
        // A playful pursuit (decided as it begins) holds the one amused fanged smile through the whole tease: the takeoff and
        // the first low pass, the dive, the swat, the pin, the lift, the nip and the watch after a nip. Never the
        // hunting stare or bite, so no angry low pins the face gate under the smile (design j7 tease-distinct, note 3).
        if (play.teasing())
            return StateOverrides.activity("hunt.tease");
        // A kill stoop holds one focused face from takeoff through the dive; only the contact bite changes it, once.
        String bite = StateOverrides.activity("hunt.bite");
        if (biteTicks > 0 && (task == Task.CHASE || task == Task.DIVE)) return bite;
        // The finishing stoops after a play (its budget spent): the hunter is no hungrier and no less amused, only done with
        // the game, so it keeps the smile up to each kill bite instead of snapping to the hunting stare (design j7 note 3:
        // no angry stare anywhere in a playful pursuit). A real fight it is drawn into (retaliation) shows the stare.
        if (play.touchedPrey() && !retaliation && prey != null && (task == Task.TAKEOFF || task == Task.CHASE || task == Task.DIVE))
            return StateOverrides.activity("hunt.tease");
        String stopFace = play.stopFace();
        if (!stopFace.isEmpty() && !retaliation && (task == Task.CHASE || task == Task.LAND || task == Task.NONE)) return stopFace;
        return switch (task) {
            case TAKEOFF, CHASE -> prey == null ? "" : huntStare();
            case DIVE -> huntStare();
            case SEARCH_PREY -> huntStare();
            case PROWL -> searchingSpot() || roofTactic == RoofTactic.LAND_WALK_IN ? huntStare() : "";
            case THREAT_DIVE -> bite;
            case SCAVENGE, EAT -> "wound_lick".equals(restReason) ? "" : feedFace();
            // Landing to eat (a kill of its own hunt or a fight, carrion): the feeding face, whichever rest brought her down; a full
            // hunter lands content, as it chews (the eat pause does not feed a body past 75).
            case LAND -> pendingRest > 0 && !"wound_lick".equals(restReason) ? feedFace() : "";
            default -> biteTicks > 0 ? bite : "";
        };
    }
    private String feedFace() { return StateOverrides.activity("hunt.feed", animal.life().nutrition() >= 75 ? "fed" : ""); }
    private String huntStare() {
        String band = pass == Pass.WITHDRAW && thwarted ? "thwarted" : strained() ? "strained"
                : animal.life().personality().boldness() < 35 ? "timid" : "";
        return StateOverrides.activity("hunt.stare", band);
    }
    /** True while a hunt beat owns the face (takeoff to feed): a hunting body is not startled out of it by a puff. */
    public boolean hunting() { return !huntFace().isEmpty(); }
    /** A starving or badly hurt hunter still presses on but its stare is strained. */
    private boolean strained() {
        return animal.life().nutrition() < 10 || animal.getHealth() < animal.getMaxHealth() * .5f;
    }
    /** Logs each hunt beat once with the face the arbiter finally showed; the hunter speaks no line. */
    public void observeFace(String shown) {
        if (activityFace().isEmpty()) { shownBeat = ""; return; }
        String beat = pass == Pass.WITHDRAW && thwarted && (task == Task.CHASE || task == Task.TAKEOFF) ? "thwarted" : activity();
        String key = beat + "/" + shown;
        if (key.equals(shownBeat)) return;
        shownBeat = key;
        GameplayLog.event(animal, "predator", "beat={} face={} line=none boldness={} nutrition={} health={}/{}",
                beat, shown, animal.life().personality().boldness(), animal.life().nutrition(), animal.getHealth(), animal.getMaxHealth());
    }
    public String animation() {
        if (task == Task.WARN || task == Task.YIELD_TERRITORY) return Behaviors.PREDATOR_FLAP;
        if (task == Task.FLAP && watchTicks > 0) return Behaviors.PREDATOR_FLAP;
        if (animal.fallDistance > 0 && animal.childhood().nestling() && animal.childhood().wingPractice() > 0
                && !animal.family().awaitingLanding()) return Behaviors.PREDATOR_FLAP;
        if (task == Task.FIRST_FLIGHT && wingsTired && animal.predatorFlying()) return Behaviors.PREDATOR_FLAP;
        if (task == Task.PERCH && watchTicks > 0) return Behaviors.PREDATOR_PERCH;
        if (task == Task.FOUND) return nestBuild.animation();
        if (task == Task.LAND && animal.predatorFlying()) return animal.isInWaterOrBubble() ? "predator_fly" : "predator_land";
        // A playful stoop owns its authored clip: the swat through windup, impact and recover, the pin from its pounce to its
        // release, the drop at the end of a lift.
        String playClip = play.clip();
        if (playClip != null) return playClip;
        if (biteTicks > 0) return "predator_bite";
        if (!animal.predatorFlying()) return null;
        if (task == Task.SEARCH_PREY) return Behaviors.PREDATOR_SEARCH;
        // A nip's and a swat's passes come in level and low, flown, never the nose-down stoop of a kill.
        boolean level = play.levelPass();
        return task == Task.DIVE && !level || task == Task.THREAT_DIVE ? "predator_dive" : "predator_fly";
    }
    /** The certificate belongs to this animal; putting on someone else's token cannot teach commands. */
    public boolean obedient() {
        return EcologyRoutines.predator(animal) && animal.pet().effectiveGrade().id() >= BadgeGrade.SILVER.id()
                && animal.life().personality().knowsWait() && animal.life().personality().temperament().is(Gate.CLEVER);
    }
    private boolean validCommander() { return commander != null && HumanCommerce.ownedBy(animal, commander); }
    public boolean command(Player player, Order requested) {
        if (!obedient()) {
            GameplayLog.limited(animal,"predator","order_untrained",20,"order refused; player={} order={} reason=untrained",player.getUUID(),requested);
            defy(player); return false;
        }
        if (!animal.pet().near(player) || !HumanCommerce.ownedBy(animal, player.getUUID())
                || animal.pet().busy() || animal.operations().active() || animal.isCommandPlaying() && reactWait == 0) {
            GameplayLog.limited(animal,"predator","order_busy",20,"order refused; player={} order={} near={} owner={} pet_busy={} operation={} command_playing={}", () -> new Object[]{
                        player.getUUID(),requested,animal.pet().near(player),HumanCommerce.ownedBy(animal,player.getUUID()),animal.pet().busy(),animal.operations().active(),animal.isCommandPlaying()});
            return false;
        } // its own bow/ignore reaction does not block the next order
        if (requested == Order.RETURN && animal.life().homeStand() == null) {
            GameplayLog.event(animal,"predator","order refused; player={} order={} reason=no_home",player.getUUID(),requested);return false;
        }
        stop(); order = requested; commander = player.getUUID();
        GameplayLog.event(animal,"predator","order accepted; player={} order={}",player.getUUID(),requested);
        animal.setPersistenceRequired();
        if (reactWait == 0) { reactWait = 60; PetScenes.act(animal, "bow", "happy", "predator_obey", 40, player); }
        return true;
    }
    /** An untrained predator ignores its owner's order. */
    private void defy(Player player) {
        if (reactWait > 0 || !EcologyRoutines.predator(animal) || active() || !animal.pet().near(player) || !HumanCommerce.ownedBy(animal, player.getUUID()) || animal.pet().busy()
                || animal.operations().active() || animal.isCommandPlaying() || animal.isPanicking() || animal.life().isSleeping()) return;
        reactWait = 100; PetScenes.act(animal, "ignore", "hmph", "predator_defy", 40, null);
    }
    /** An obedient predator that sees a protected yukkuri it would otherwise go for holds itself back, once a minute at most. */
    private YukkuriEntity restrainTemptation() {
        if (restrainWait > 0 || !obedient() || animal.isCommandPlaying() || animal.life().isSleeping()) return null;
        return level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(10), y -> huntable(y, false) && HumanCommerce.protectedAnimal(y) && animal.hasLineOfSight(y))
                .stream().min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
    }
    private void restrain(YukkuriEntity tempting) {
        restrainWait = 1200; PetScenes.act(animal, "restrain", "neutral", "predator_restrain", 60, tempting);
    }
    /** The owner of a yukkuri that a predator has started to chase hears of it; the prey's own fear comes from what it perceives. */
    private void alertOwner() {
        if (prey == null || !prey.isAlive()) return;
        var id = prey.pet().owner(); if (id == null) return;
        var owner = level().getServer().getPlayerList().getPlayer(id);
        if (owner == null || owner.level() != level() || owner.distanceToSqr(prey) > 4096) return;
        long now = level().getGameTime();
        if (ALERTED.active(prey.getUUID(), now)) return;
        if (ALERTED.size() > 128) { ALERTED.prune(now); if (ALERTED.size() > 1024) ALERTED.clear(); }
        ALERTED.put(prey.getUUID(), now + 600);
        owner.displayClientMessage(Component.translatable("pet.mcyukkuri.predator.alert", prey.getDisplayName()), true);
    }
    ServerLevel level() { return (ServerLevel)animal.level(); }
    private boolean ready() {
        return readyExceptMeal() && animal.life().mealTicks() == 0;
    }
    /** An eat pause (or the landing that leads into it) is the very meal, so a mouthful does not end it. */
    public boolean needsBroodFlight() {
        if (task == Task.BROOD_FLIGHT) return true;
        var site = animal.family().canopyBirth();
        return site != null && !SurfaceApproach.at(animal, site.stand()) && broodFlightReady()
                && !Task.BROOD_FLIGHT.needsLanding(animal.life().energy()) && freeStand(site.stand());
    }

    private boolean broodFlightReady() {
        return canSustainFlight() && !animal.inert() && !animal.isPanicking() && !animal.isCommandPlaying()
                && !animal.operations().active() && !animal.pet().busy() && !animal.isPassenger()
                && !animal.isInWaterOrBubble() && !animal.isOnFire() && !animal.life().isSleeping()
                && !animal.isLeashed() && !animal.mind().nonYukkuri();
    }

    private boolean runnable() {
        if (task == Task.BROOD_FLIGHT) return broodFlightReady() && animal.family().canopyBirth() != null;
        return task == Task.LAND && animal.predatorFlying() ? readyForLanding()
                : task == Task.EAT ? readyExceptMeal() : ready();
    }
    /** An interrupted airborne hunt still owns its physical return; water and fright are reasons to land, not to stop flapping. */
    public boolean recoveringFlight() { return task == Task.LAND && animal.predatorFlying() && readyForLanding(); }
    private boolean readyForLanding() {
        return EcologyRoutines.predator(animal) && canSustainFlight() && !animal.inert()
                && !animal.isCommandPlaying() && !animal.operations().active() && !animal.pet().busy()
                && !animal.life().isSleeping() && (!animal.family().active() || animal.family().wildBrood());
    }
    private boolean readyExceptMeal() {
        return EcologyRoutines.predator(animal) && animal.isAlive() && !animal.inert() && !animal.isPassenger()
                && !animal.isPanicking() && !animal.isCommandPlaying() && !animal.operations().active()
                && !animal.pet().busy() && !animal.life().isSleeping()
                && !animal.family().active() && !animal.family().wildBrood()
                && !animal.isInWaterOrBubble() && !animal.isOnFire()
                && !animal.isLeashed() && !animal.mind().nonYukkuri();
    }
    public boolean wantsHunt() {
        if (recoveringFromBlow && level().getGameTime() < breakOffUntil && animal.life().nutrition() >= CARRION_NUTRITION)
            return false;
        return huntAllowed(huntEnergyLine()) && animal.life().nutrition() < huntLine();
    }
    /** Stamina a new hunt needs: the personality and hunger range of {@link PredatorStamina}, not one number. */
    private double huntEnergyLine() {
        return PredatorStamina.huntLine(animal.life().personality().boldness(), HungerDrive.reachScale(animal.life().nutrition()) - 1);
    }
    private boolean hungry() { return animal.life().canEat() && animal.life().nutrition() < huntLine(); }
    /**
     * A hunter too worn out lies down where it stands (the life sleep takes it, and its hunger no longer wakes it): below its rest line
     * unless it still flies home, or tired with its home farther off than its wings carry it. Once asleep it is spent for the whole sleep
     * (the life sleep's own hunger wake ends it), not for a one-second nap that a fast sleep refill would end at the hunt line. A kept one
     * that is fed walks to its bed as any pet does.
     */
    public boolean spent() {
        if (!EcologyRoutines.predator(animal) || !animal.family().adult() || !hungry() && !wildAdult()) return false;
        if (animal.life().isSleeping()) return true;
        double energy = animal.life().energy();
        var home = animal.life().homeStand();
        return energy < restLine() && flightHome() == null
                || wildAdult() && energy < PredatorNeeds.TIRED && home != null && !atHome(home) && !wingsCarryTo(home);
    }
    private double restLine() { return PredatorStamina.restLine(animal.life().personality().boldness()); }
    /**
     * A hunt already under way does not end on food already swallowed or on hunger: the hunter sees the kill through, then eats it.
     * Only the real stops end it: a prey it can no longer see (lostPrey), a refuge or a defender (huntable), a broken will or a new
     * order (here), and its own stamina (the landing in PredatorFlight at its rest line).
     */
    private boolean stillHunting() {
        if (recoveringFromBlow && level().getGameTime() < breakOffUntil && animal.life().nutrition() >= CARRION_NUTRITION)
            return false;
        return huntAllowed(finishing() ? finishFloor() : PredatorFlight.REST_ENERGY);
    }
    /** A hunter below its rest line that has already wounded this prey, close by, does not fly off tired: it keeps stooping at it, low, until it is dead, out of reach, or down to its finish floor. */
    private boolean finishing() {
        double energy = animal.life().energy();
        return closing() && energy < PredatorFlight.REST_ENERGY && energy >= finishFloor() && seesPrey(prey);
    }
    private double finishFloor() { return PredatorStamina.finishFloor(animal.life().personality().boldness()); }
    /** A pursuit that has already wounded its prey, still alive within finishing reach, is not ended by the fixed activity clock: a
     *  wounded prey left behind only bleeds out unseen. Stamina bounds it (the hunter lands cleanly at its finish floor, or when the prey is out of reach). */
    private boolean closing() {
        return task.pursuit() && !retaliation && prey != null && hits > 0 && prey.isAlive()
                && prey.getHealth() < prey.getMaxHealth()
                && animal.position().subtract(aim(prey)).horizontalDistanceSqr() <= FINISH_REACH * FINISH_REACH;
    }
    /** Everything hunting needs besides hunger; stamina below the given floor is where the hunter must land instead. */
    private boolean huntAllowed(double energy) {
        return ready() && animal.family().adult() && animal.life().energy() >= energy
                && nerveToHunt() && order() != Order.PEACEFUL && order() != Order.RETURN;
    }
    /** A hurt hunter holds back while it can afford to; a starving one hunts hurt, since it cannot heal without eating. */
    private boolean nerveToHunt() {
        return CombatCourage.willing(animal) || !animal.life().personality().temperament().is(Gate.TIMID)
                && animal.life().nutrition() < HungerDrive.URGENT;
    }
    /** Predator roost/sleep schedule (wild daytime sleep, kept people's hours, smooth shift on adopt/release) or rain. */
    private boolean roostTime() { return animal.life().inSleepTime() || level().isRaining(); }
    /** Nutrition under which a new hunt is worth starting; being fed by the prey does not raise it (see stillHunting). */
    double huntLine() {
        boolean midday = wildAdult() && ActivityClock.predatorMiddayShade(level().getDayTime(), !level().isRaining(),
                animal.life().predatorClockShift());
        double threshold = order() == Order.HUNT ? 75 : PerchScore.huntThreshold(animal.life().personality().trait(Trait.BOLDNESS), midday);
        if (provisionChild() != null) threshold += 75 + 10 * animal.life().personality().temperament().caring()
                - PerchScore.huntThreshold(animal.life().personality().trait(Trait.BOLDNESS), false);
        return threshold;
    }
    /**
     * Starts an ordinary pursuit against the individual that just physically hurt this predator.
     * This is deliberately separate from hunger: a full adult can still drive off an attacker.
     */
    public boolean retaliate(YukkuriEntity attacker) {
        // Every blow is weighed anew: boldness, wound, burns, hunger, and the shared standsUpTo check.
        boolean stands = standsUpTo(attacker);
        var cond = animal.body().condition();
        var outcome = PredatorHuntChoice.afterBlow(animal.life().personality().boldness(),
                animal.body().healthRatio(), cond.wound(), cond.burns(),
                animal.life().nutrition(), huntLine(), stands);
        boolean shakeOff = outcome == StruckOutcome.SHAKE_OFF;
        // Repeated hits from the same attacker acknowledge the existing defence without restarting its phase or deadline.
        if (shakeOff && retaliation && prey == attacker && retaliationReady()) return true;
        if (!shakeOff || !retaliationReady() || !visibleHuntable(attacker, true)
                || !canFlyTo(attacker.blockPosition()) || !safeHuntDestination(attacker)) {
            scheduleBreakOff(!shakeOff ? "blow_break_off" : "retaliation_refused");
            GameplayLog.limited(animal,"predator","retaliation_refused",200,
                    "retaliation refused; outcome={} attacker={} health={}/{} wound={} energy={} order={} ready={} stands={}", () -> new Object[]{
                        outcome,attacker.getUUID(),animal.getHealth(),animal.getMaxHealth(),cond.wound(),animal.life().energy(),order(),retaliationReady(),stands});
            return false;
        }
        breakOffUntil = 0; recoveringFromBlow = false; blowLicked = false; lickTicks = 0;
        GameplayLog.event(animal, "predator", "struck shake_off outcome=SHAKE_OFF attacker={} health={}/{} wound={} boldness={} nutrition={}",
                attacker.getUUID(), animal.getHealth(), animal.getMaxHealth(), cond.wound(),
                animal.life().personality().boldness(), animal.life().nutrition());
        interruptFounding();
        prey = attacker; food = null; corpse = null; destination = null;
        clearRoofState();
        task = Task.TAKEOFF; mode(true, "struck_by " + attacker.getUUID());
        // The Goal may already be running for a previous target; reset its shared pursuit setup now.
        start();
        return true;
    }
    private void scheduleBreakOff(String reason) {
        var p = animal.life().personality();
        var cond = animal.body().condition();
        int recover = PredatorHuntChoice.breakOffTicks(p.boldness(), cond.wound(), animal.body().healthRatio(),
                animal.life().nutrition(), huntLine());
        long until = level().getGameTime() + recover;
        if (until > breakOffUntil) breakOffUntil = until;
        recoveringFromBlow = true;
        blowLicked = false;
        searchSpot = searchAway = null;
        clearRoofState();
        GameplayLog.event(animal, "predator", "struck break_off outcome=BREAK_OFF reason={} health={}/{} wound={} boldness={} nutrition={} recover_ticks={}",
                reason, animal.getHealth(), animal.getMaxHealth(), cond.wound(), p.boldness(), animal.life().nutrition(), recover);
    }
    private void clearRoofState() {
        roofTactic = null;
        roofProbe = null;
        roofReachedInside = false;
        roofWalkTicks = 0;
    }
    private boolean standsUpTo(YukkuriEntity other) { return PeerDefense.standsUpTo(animal, other, PredatorNeeds.hunger(animal.life().nutrition())); }
    private boolean retaliationReady() {
        return ready() && animal.family().adult() && !animal.childhood().nestling() && CombatCourage.willing(animal)
                && animal.life().energy() >= 20 && order() != Order.PEACEFUL && order() != Order.RETURN;
    }
    /** Read-only status detail; StatusKey owns the command-facing key. */
    public String describe() {
        return "task=" + task.name().toLowerCase() + " mode=" + (retaliation ? "combat" : "predation") + " rest=" + restTicks + " target=" + (prey == null ? "none" : "#" + prey.getId())
                + " retaliation=" + retaliation + " boldness=" + animal.life().personality().boldness() + " retreatRatio=" + CombatCourage.retreatRatio(animal) + " huntRange=" + HUNT_RANGE
                + " preySpeed=" + (prey == null ? 0 : prey.getAttributeValue(Attributes.MOVEMENT_SPEED)) + " blocking=" + blocking();
    }
    private String blocking() {
        if (!EcologyRoutines.predator(animal)) return "not_predator";
        if (!animal.isAlive()) return "dead";
        if (animal.inert()) return "no_ai";
        if (animal.isPassenger()) return "passenger";
        if (animal.isPanicking()) return "panic";
        if (animal.isCommandPlaying()) return "command";
        if (animal.operations().active() || animal.pet().busy()) return "occupied";
        if (animal.life().isSleeping() || animal.life().mealTicks() != 0) return "life";
        if (!animal.family().adult()) return "not_adult";
        if (!CombatCourage.willing(animal)) return "courage_or_health";
        if (animal.life().energy() < PredatorFlight.REST_ENERGY) return "energy";
        if (order() == Order.PEACEFUL || order() == Order.RETURN) return "order_" + order().name().toLowerCase();
        return "none";
    }
    public boolean mayHunt(YukkuriEntity target) { return visibleHuntable(target, true) && safeHuntDestination(target); }
    private boolean safeHuntDestination(YukkuriEntity target) {
        if (target == null) return false;
        boolean overWater = target.isInWaterOrBubble() || target.onSurface() && target.getVehicle() != null
                && (target.getVehicle().isInWater()
                || !level().getFluidState(BlockPos.containing(target.getVehicle().getX(), target.getVehicle().getY() - .2, target.getVehicle().getZ())).isEmpty());
        if (!overWater) return true;
        if (biteApproach(target) == null) {
            GameplayLog.limited(animal, "predator", "water_prey_no_contact", 200,
                    "water prey refused target={} reason=mouth_below_clearance preyFeet={} preyHeight={} mouthReach={}", () -> new Object[]{
                        target.getUUID(), target.position(), target.getBbHeight(), mouthReach()});
            return false;
        }
        Landing escape = findDryLanding(target.blockPosition(), 24, null);
        if (escape != null) return true;
        GameplayLog.limited(animal, "predator", "water_prey_no_landing", 200,
                "water prey refused target={} reason=no_reachable_dry_landing", target.getUUID());
        return false;
    }
    /** The yukkuri this predator is currently chasing or diving at, or null. */
    public YukkuriEntity prey() { return task == Task.CHASE || task == Task.DIVE ? prey : null; }
    public boolean pursuing(YukkuriEntity target) {
        return prey == target && (task == Task.TAKEOFF || task == Task.CHASE || task == Task.DIVE);
    }
    /** A parent steps in front of its child (grief/GriefLife sacrifice): the chase turns to the parent if the predator would hunt it. */
    public boolean threatens(YukkuriEntity child) {
        return pursuing(child) || prey() == null && bittenPrey == child && level().getGameTime() - bittenAt < 100;
    }
    public boolean divert(YukkuriEntity shield, YukkuriEntity child) {
        if (!threatens(child) || !readyExceptMeal() || !animal.family().adult() || !CombatCourage.willing(animal)
                || animal.life().energy() < 20 || order() == Order.PEACEFUL || order() == Order.RETURN
                || !mayHunt(shield) || !animal.hasLineOfSight(shield)
                || animal.position().subtract(shield.position()).horizontalDistanceSqr() > 36) return false;
        // An audible taunt redirects the real attack at once, including just after a bite.
        // Interrupting a mouthful uses the same real-food interruption path as other threats.
        boolean chasing = prey() != null;
        animal.life().interrupt();
        prey = shield; mode(true, "blocked_by " + shield.getUUID()); food = null; corpse = null; destination = null;
        if (!chasing) { task = Task.TAKEOFF; start(); }
        GameplayLog.event(animal,"predator","taunt accepted child={} shield={} phase={} retaliation={}",
                child.getUUID(),shield.getUUID(),task,retaliation);
        return true;
    }
    /** A prey this predator itself holds in its mouth for play (not a family child); the pursuit goes on through that hold. */
    private boolean heldForPlay(YukkuriEntity target) {
        return target.getVehicle() == animal && ParentCarry.predatorHeld(target) == animal;
    }
    /** Whether the target remains legally huntable; respect=false ignores the protection an educated predator honours. */
    private boolean huntable(YukkuriEntity target, boolean respect) {
        if (target == animal || !target.isAlive() || target.body().dying() || target.isInvulnerable() || EcologyRoutines.predator(target)
                || EcologyRoutines.house(target) || target.isPassenger() && !heldForPlay(target) && !target.onSurface() || target.operations().active()
                || target.getScale() * target.growthScale() > animal.getScale() * animal.growthScale() * 1.35) return false;
        if (target.mind().foulFilling() && animal.life().nutrition() >= 15) return false;
        // Educated animals respect protected pets; uneducated ones retain the wild risk after purchase.
        if (respect && obedient() && HumanCommerce.protectedAnimal(target)) return false;
        if (animal.family().caresFor(target) || target.getUUID().equals(animal.family().partner())) return false;
        var shelter = target.habitat().shelter();
        if (shelter != null && shelter.owns(target.getUUID()) && shelter.sound() && shelter.holds(target)) return false;
        // A den whose mouth is screened with twigs shelters everyone inside it, residents or not (settlement/DenSeal).
        var screened = DenBarrier.shielding(target);
        if (screened != null) {
            GameplayLog.limited(animal, "predator", "barrier_reject", 200, "target rejected reason=barrier target={} den={} mouth={}", () -> new Object[]{
                        target.getUUID(), screened.getBlockPos().toShortString(), screened.entrance().toShortString()});
            return false;
        }
        return true;
    }
    /** New hunts require sight in the local search radius; an active hunt deliberately does not. */
    private boolean visibleHuntable(YukkuriEntity target, boolean respect) {
        return huntable(target, respect) && animal.distanceToSqr(target) <= HUNT_RANGE * HUNT_RANGE
                && animal.hasLineOfSight(target);
    }
    public void naturalSpawn() { naturalSpawn = true; }
    public void tick() { EcologyRoutines.tick(this); }
    @Override public boolean supportsPassiveTick() {
        return !animal.level().isClientSide && EcologyRoutines.predator(animal);
    }
    boolean founding() { return task == Task.FOUND; }
    @Override public void passiveTick() {
        nestBuild.clock();
        migration.clock();
        if (restlessAt == 0 && !SceneHold.held(animal)) restlessAt = level().getGameTime() + restTicks();
        PreyEyes.assess(animal);
        play.releaseStaleHold();
        if (naturalSpawn && !SceneHold.held(animal)) { // a scene hold defers the one-shot nest request until release
            naturalSpawn = false;
            placeInitialNest();
        }
        if (bittenPrey != null && level().getGameTime() - bittenAt >= 100) bittenPrey = null;
        if (biteTicks > 0) biteTicks--;
        if (recoveringFromBlow && lickTicks == 0 && level().getGameTime() >= breakOffUntil) recoveringFromBlow = false;
        play.tickNip();
        if (animal.tickCount % 20 == 0) hearYoung();
        if (reactWait > 0) reactWait--;
        if (restrainWait > 0) restrainWait--;
        if (active() && !runnable()) stop();
        if (!animal.blockPosition().equals(lastDryStand) && dryLanded()) lastDryStand = animal.blockPosition();
        if (animal.predatorFlying() && !active() && (dryLanded() || !canSustainFlight())) animal.setPredatorFlying(false);
        if (animal.predatorFlying() && !canSustainFlight()) {
            GameplayLog.limited(animal, "predator", "flight_incapable", 200,
                    "flight lost reason=body_or_energy energy={} health={}", animal.life().energy(), animal.getHealth());
            animal.setPredatorFlying(false);
            stop();
        }
        if (animal.inert()) { cancelNestSearch(); return; }
        if (animal.predatorFlying() && animal.tickCount % 20 == 0) {
            float cost = task == Task.FIRST_FLIGHT ? (float) PredatorFlight.wingCost(animal.childhood().wingPractice(), wingStrain) : 1;
            animal.life().spendEnergy(Math.min(cost, animal.life().energy()));
        }
    }

    private boolean playerNear(Vec3 feet) {
        return level().players().stream().anyMatch(player -> player.distanceToSqr(feet) <= 32 * 32);
    }

    /** Initial placement consumes the request once, including saved chunk-generation spawns. */
    private void placeInitialNest() {
        String refusal = initialNestRefusal();
        if (refusal != null) {
            GameplayLog.event(animal, "predator", "spawn nest refused reason={}", refusal);
            return;
        }
        var sites = PredatorNestSearch.initialSites(level(), animal);
        int siteChecks = 0;
        String reason = "no_site";
        for (var rank : sites) {
            var site = rank.site();
            if (playerNear(site.pad())) { reason = "player_near_site"; continue; }
            // A candidate and the ordinary home assignment can each make one flight check.
            if (++siteChecks > 4) break;
            if (!site.reachable(animal)) { reason = "no_flight_route"; continue; }
            if (!placeInitialNest(site)) { reason = "placement_or_claim_refused"; continue; }
            GameplayLog.event(animal, "predator", "spawn nest placed site={} tree_height={} score={} cleared_leaves={} candidates={}",
                    site.cell(), site.height(), rank.score(), site.clearing().size(), sites.size());
            return;
        }
        GameplayLog.event(animal, "predator", "spawn nest refused reason={} candidates={}", reason, sites.size());
    }

    private String initialNestRefusal() {
        if (animal.inert() || animal.isPassenger()) return "body_unavailable";
        if (playerNear(animal.position())) return "player_near_spawn";
        if (animal.life().home() != null || HumanCommerce.protectedAnimal(animal)) return "protected";
        if (!EventHooks.canEntityGrief(level(), animal)) return "mob_griefing";
        return null;
    }

    private boolean placeInitialNest(CanopySite site) {
        var level = level();
        var cell = site.cell();
        var saved = new java.util.LinkedHashMap<BlockPos, BlockState>();
        for (int part = 0; part < 4; part++) {
            var partCell = CanopySite.cellAt(cell, part).immutable();
            saved.put(partCell, level.getBlockState(partCell));
        }
        for (var clearPos : site.clearing()) {
            saved.putIfAbsent(clearPos.immutable(), level.getBlockState(clearPos));
            if (!level.setBlock(clearPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) {
                restoreBlocks(level, saved);
                return false;
            }
        }
        boolean placed = ((LargeNestBlock) ModBlocks.PREDATOR_NEST.get()).placeNatural(level, cell, Direction.NORTH);
        var actual = placed ? CanopySite.inspect(level, animal, cell) : null;
        if (actual != null && animal.life().assignHome(GlobalPos.of(level.dimension(), cell))) {
            Motor.relocate(animal, actual.pad(), SurfaceApproach.yaw(actual.pad(), actual.stand()), "spawn_nest_perch");
            return true;
        }
        restoreBlocks(level, saved);
        return false;
    }
    private static void restoreBlocks(ServerLevel level, java.util.Map<BlockPos, BlockState> saved) {
        for (var entry : saved.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
    }
    public boolean canFlyTo(BlockPos pos) {
        if (!level().hasChunkAt(pos) || !level().getFluidState(pos).isEmpty()) return false;
        var navigation = new FlyingPathNavigation(animal, level());
        navigation.setCanPassDoors(!TravelRange.staysBehindDoors(animal));
        SearchBudget.path(animal);
        var path = navigation.createPath(pos, 0);
        return path != null && path.canReach();
    }
    boolean canFlyToFeet(Vec3 feet) {
        return CanopySite.clearBody(level(), animal, feet)
                && (shelfApproach(feet) != null || canFlyTo(BlockPos.containing(feet)));
    }

    public boolean supportsCanopyStand(BlockPos support) {
        return CanopySite.leafTop(level(), support, level().getBlockState(support));
    }

    public void lostNest(BlockPos pos) {
        lostNest = pos.immutable();
        lostNestUntil = level().getGameTime() + 3 * 24000;
        GameplayLog.event(animal, "predator", "nest lost site={} avoid_until={}", pos, lostNestUntil);
    }
    double lostNestPenalty(BlockPos site) {
        double lost = lostNest != null && level().getGameTime() < lostNestUntil && lostNest.distSqr(site) <= 16 ? .5 : 0;
        return Math.max(lost, migration.avoidPenalty(site));
    }
    private PredatorNestSearch nestSearch;
    private void cancelNestSearch() {
        if (nestSearch != null) { nestSearch.cancel(animal); nestSearch = null; }
    }
    /** Claims real existing nests first; budget deferral retains the cursor and never reports absence. */
    public Result findNest() {
        if (!(animal.level() instanceof ServerLevel level) || !EcologyRoutines.predator(animal) || !animal.isAlive()) {
            cancelNestSearch(); return Result.NOT_FOUND;
        }
        if (animal.life().homeStand() != null || !animal.family().adult() && !animal.family().subadult()) {
            cancelNestSearch(); return Result.NOT_FOUND;
        }
        if (naturalSpawn || task == Task.FOUND) { cancelNestSearch(); return Result.DEFERRED; }
        if (nestBuild.wantsSurvey()) { cancelNestSearch(); return nestBuild.claimSeen() ? Result.FOUND : Result.DEFERRED; }
        if (nestSearch != null && !nestSearch.current(level, animal)) cancelNestSearch();
        if (nestSearch == null) nestSearch = new PredatorNestSearch(level, animal, false);
        var result = nestSearch.advance(animal, pos -> false, pos -> 0);
        if (result != Result.DEFERRED) cancelNestSearch();
        return result;
    }
    // ==== wants: what this body could do now, as offers of the body's one chooser (see PredatorExecutor)
    private static final String DOMAIN = "predator";

    /** One thing this body could do now. Its name and subject are its identity (a held choice is the same plan on the next evaluation);
     *  {@code apply} writes the start and runs only once the chooser commits it. A plan that finds nothing to do is refused on the
     *  facts it was read from; an {@code instant} one (a release, a held-back look) is complete once applied. */
    static final class Plan {
        final String name;
        final Object subject;
        final BooleanSupplier apply;
        final boolean instant;
        Plan(String name, Object subject, BooleanSupplier apply, boolean instant) {
            this.name = name; this.subject = subject; this.apply = apply; this.instant = instant;
        }
        @Override public boolean equals(Object other) {
            return other instanceof Plan p && name.equals(p.name) && Objects.equals(subject, p.subject);
        }
        @Override public int hashCode() { return Objects.hash(name, subject); }
        @Override public String toString() { return subject == null ? "" : subject.toString(); }
    }

    private Plan committed;
    private Task lastIdle = Task.NONE;
    /** A calm body rests on the ground before its next idle flight (a perch or a patrol), as it does after settling in or after the last one. */
    private long restlessAt;

    private long restTicks() { return 160 + (long) (280 * animal.life().personality().temperament().patient()); }

    private boolean blocksFlightInRain(Task next, BlockPos shelterTarget) {
        boolean coveredHere = animal.life().covered(animal.blockPosition());
        boolean shelterFlight = (next == Task.RETURN || next == Task.PERCH) && shelterTarget != null && animal.life().covered(shelterTarget);
        return PredatorFlight.rainFlightBlocked(level().isRaining(), coveredHere,
                Task.rainLethal(animal.life().wetness(), animal.body().healthRatio()), shelterFlight);
    }

    private Plan plan(String name, Object subject, Task next, Runnable set) {
        return new Plan(name, subject, () -> {
            BlockPos shelterTarget = next == Task.RETURN && subject instanceof BlockPos pos ? pos : null;
            if (!animal.predatorFlying() && blocksFlightInRain(next, shelterTarget)) return false;
            set.run(); task = next; return true;
        }, false);
    }

    private Plan plan(String name, Object subject, BooleanSupplier apply) { return new Plan(name, subject, apply, false); }

    /** A walk or watch that needs a spot found: it finds none, and the choice is refused until the facts change. */
    private Plan spotPlan(String name, Object subject, Task next, Supplier<Vec3> find) {
        return plan(name, subject, () -> {
            var spot = find.get();
            if (spot == null) return false;
            if (!animal.predatorFlying() && blocksFlightInRain(next, BlockPos.containing(spot))) return false;
            destination = spot; task = next;
            return true;
        });
    }

    private void want(List<Desire> out, Plan plan, Tier tier, double strength) {
        var at = animal.blockPosition();
        want(out, plan, tier, strength, () -> at);
    }

    /** {@code fact} is the world a refusal of this want is read against: it is offered again once that has changed. */
    private void want(List<Desire> out, Plan plan, Tier tier, double strength, Supplier<Object> fact) {
        var key = new DriveMath.Key(DOMAIN, plan.name, plan);
        for (var held : out) if (held.key().equals(key)) return;
        out.add(Desire.offer(DOMAIN, plan.name, plan, strength, 0, tier, fact, () -> plan.name + " " + plan));
    }

    /** The same for a thing she sees, that far aside as a share of the reach she looks for it in. */
    private void wantAt(List<Desire> out, Plan plan, double strength, net.minecraft.world.entity.Entity thing, double reach) {
        int before = out.size();
        want(out, plan, Tier.ORDINARY, strength);
        if (out.size() > before) out.add(out.removeLast().aside(Math.min(1, animal.distanceTo(thing) / reach)));
    }

    /** Whether the predator Goal may run now: its own task while that is runnable, otherwise any predator body (the offers decide what). */
    boolean eligible() { return active() ? runnable() : EcologyRoutines.predator(animal); }

    List<Desire> offers() {
        var out = new ArrayList<Desire>();
        if (active()) {
            var held = committed != null ? committed : new Plan("resume", null, () -> true, false);
            if (!task.idle()) {
                boolean open = task.open() && committed != null;
                want(out, held, Tier.URGENT, open ? animal.drive().held().score() : PredatorNeeds.FOLLOW_THROUGH);
                if (open) onTheWing(out);
                return out;
            }
            want(out, held, Tier.ORDINARY, task == Task.PERCH ? (roofTactic == RoofTactic.WAIT_PERCH || recoveringFromBlow ? PredatorNeeds.CARE : PredatorNeeds.PERCH)
                    : task == Task.PROWL ? (roofTactic == RoofTactic.LAND_WALK_IN ? PredatorNeeds.farPrey(animal.life().nutrition()) : PredatorNeeds.PROWL)
                    : task == Task.GUARD_YOUNG ? PredatorNeeds.CARE : PredatorNeeds.farPrey(animal.life().nutrition()) - 5);
        } else if (animal.predatorFlying()) {
            // Left in the air by a flight given up, she goes on to what she can take on the wing; else she comes down before any want.
            onTheWing(out);
            if (free()) homeward(out, Tier.URGENT);
            if (out.isEmpty()) want(out, plan("land", null, () -> { landAfterInterruption(); return task == Task.LAND; }),
                    Tier.URGENT, PredatorNeeds.FOLLOW_THROUGH);
            return out;
        }
        collect(out);
        return out;
    }

    /** Prey or a carcass in sight of a flying one. */
    private void onTheWing(List<Desire> out) {
        if (!free() || order() == Order.RETURN || animal.life().energy() < 20) return;
        var seen = new ArrayList<Desire>();
        feeding(seen);
        for (var want : seen) out.add(want.as(Tier.URGENT));
    }

    /** Nobody and nothing is on her wings, and no other part of her life holds her. */
    private boolean free() {
        return ready() && !animal.childhood().nestling() && !carryingPrey() && !animal.isVehicle();
    }

    /** Whether the held work still stands: a watch ends when something needs the body (nest work, an urgent need, tiredness). */
    boolean stillValid() { return !active() || task != Task.PERCH || perchWanted(); }

    private boolean perchWanted() {
        var home = animal.life().homeStand();
        boolean waiting = roostTime() && waitsForRoom(home);
        double pressure = animal.onGround() ? nestBuild.framePressure() : 0;
        boolean homeBeckons = roostTime() && !waiting && flightHome() != null;
        return pressure == 0 && !nestBuild.wantsSurvey() && !animal.life().hasUrgentNeed() && !homeBeckons
                && (waiting || animal.life().energy() >= PredatorNeeds.TIRED);
    }

    /** Only an indivisible beat holds the body HARD; the rest of a flight or errand is SOFT (a far stronger want takes it). */
    Commitment commitment() { return !active() || task.idle() ? Commitment.NONE : task.indivisible() ? Commitment.HARD : Commitment.SOFT; }

    boolean begin(Chooser.Offer<Drive.Executor> offer) {
        committed = (Plan) offer.desire().target();
        if (committed.apply.getAsBoolean() && active()) start();
        return true;
    }

    ExecutorGate.Step advance() {
        if (active()) {
            boolean homebound = homebound();
            tickGoal();
            // A flight home that comes down on the way found no way there, or no strength for it.
            if (homebound && task == Task.LAND) attemptFailed = true;
            if (attemptFailed && task != Task.LAND) { attemptFailed = false; return ExecutorGate.Step.FAILED; }
            return active() ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
        }
        return committed.instant ? ExecutorGate.Step.DONE : ExecutorGate.Step.FAILED;
    }

    void end(String reason) {
        if (committed != null && committed.name.equals("perch")) lastIdle = Task.PERCH;
        else if (committed != null && committed.name.equals("patrol")) lastIdle = Task.PATROL;
        if (committed != null && (committed.name.equals("perch") || committed.name.equals("patrol")))
            restlessAt = level().getGameTime() + restTicks();
        committed = null;
        attemptFailed = false;
        if (!active()) return;
        // Handing an idle walk or watch to another want, or an open flight to another flight, keeps the wings as they are; any other end lands.
        if (reason.startsWith("drive_switch") && task.idle() || reason.startsWith("drive_switch:" + DOMAIN + ":") && task.open()) {
            task = Task.NONE; watchTicks = 0; lickTicks = 0; searchSweep = List.of(); searchIndex = 0; searchLegTicks = 0;
            clearRoofState();
            return;
        }
        stop();
    }

    private void collect(List<Desire> out) {
        if (staysNearTended()) return;
        if (needsBroodFlight() && hasAirExit()) {
            var stand = animal.family().canopyBirth().stand();
            want(out, plan("brood_flight", null, Task.BROOD_FLIGHT, () -> destination = stand), Tier.URGENT, PredatorNeeds.BROOD);
            return;
        }
        if (naturalSpawn || !ready()) return;
        if (animal.childhood().nestling()) { nestling(out); return; }
        if (carryingPrey()) {
            if (!canSustainFlight() || provisionChild() == null)
                want(out, new Plan("drop_prey", null, () -> { releasePrey(null); return true; }, true), Tier.URGENT, PredatorNeeds.DELIVER);
            else if (!Task.DELIVER.needsLanding(animal.life().energy()) && hasAirExit())
                want(out, plan("deliver", null, Task.DELIVER, () -> {}), Tier.URGENT, PredatorNeeds.DELIVER);
            return;
        }
        if (animal.family().carry().ownsRider()) {
            if (needsSetDownFlight())
                want(out, plan("set_down", null, () -> { landOffNest(broodPad()); return task == Task.LAND; }), Tier.URGENT, PredatorNeeds.DELIVER);
            return;
        }
        var heldYoung = carriedYoung();
        if (heldYoung != null) { carryHeldYoung(out, heldYoung); return; }
        if (familyMealDue()) return;
        var pad = broodPad();
        var grounded = groundedChildren(pad);
        var visit = groundVisit(grounded);
        if (visit != null) {
            var stand = visit.stand();
            want(out, plan("visit_young", visit.course().child(), Task.VISIT_YOUNG, () -> {
                visiting = visit.course();
                visitFrom = animal.position();
                GameplayLog.event(animal, "predator", "fallen young perceived; going child={} stand={}", visiting.child(), stand);
                destination = stand;
            }), Tier.URGENT, PredatorNeeds.VISIT);
        }
        if (pad != null && !grounded.isEmpty()) tendFallen(out, pad, grounded);
        searchForMissedYoung(out);
        warnTrespasser(out, pad);
        feedFromRemains(out);
        if (!hasAirExit()) return;
        tail(out);
    }

    /** A hungry hunter eats the kill at hand before it flies back to its roost: the meal the hunt was for is never skipped. */
    private void feedFromRemains(List<Desire> out) {
        if (order() == Order.RETURN || !animal.life().canEat() || animal.life().nutrition() >= huntLine()) return;
        var remains = nearest(RemainsEntity.class, CARRION_RANGE, this::edibleCorpse);
        if (remains == null) return;
        double pull = PredatorNeeds.carrion(animal.life().nutrition(), animal.life().nutrition() < CARRION_NUTRITION);
        if (dryLanded() && animal.distanceToSqr(remains) <= 9) {
            // On the ground beside the kill the hunter walks the last steps and eats where it stands, however spent it is.
            wantAt(out, new Plan("eat_here", remains.getUUID(), () -> { rest(EAT_PAUSE, "carrion"); return true; }, true), pull, remains, CARRION_RANGE);
        } else if (hasAirExit() && !Task.SCAVENGE.needsLanding(animal.life().energy())) {
            wantAt(out, scavenge(remains, null), pull, remains, CARRION_RANGE);
        }
    }

    private <T extends net.minecraft.world.entity.Entity> T nearest(Class<T> type, double radius, Predicate<T> test) {
        return level().getEntitiesOfClass(type, animal.getBoundingBox().inflate(radius), test::test).stream()
                .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
    }

    private Plan scavenge(RemainsEntity remains, ItemEntity item) {
        return plan("scavenge", remains != null ? remains.getUUID() : item.getUUID(), Task.SCAVENGE, () -> { corpse = remains; food = item; });
    }

    private void nestling(List<Desire> out) {
        var pad = familyPad();
        if (pad != null && animal.onGround() && animal.getY() < pad.getY() - 2
                && !CanopySite.tree(level().getBlockState(animal.blockPosition().below()))
                && calmed(animal) && !ParentCarry.bracingForPickup(animal)) {
            var perch = reachableHomePerch(pad);
            if (perch != null) {
                want(out, plan("fledgling_home", pad, Task.RETURN, () -> {
                    landingStand = BlockPos.containing(perch);
                    destination = perch;
                    GameplayLog.event(animal, "childhood", "grounded fledgling flying home pad={} perch={} energy={} hold={}",
                            pad, perch, animal.life().energy(), hold());
                }), Tier.ORDINARY, PredatorNeeds.FLEDGLING_HOME);
            }
        }
        if (animal.status().identity().wild() && animal.childhood().practiceDue() && pad != null)
            want(out, plan("practice", pad, this::choosePractice), Tier.ORDINARY, PredatorNeeds.PRACTICE);
        if (animal.family().canEatIndependently()) feeding(out);
    }

    /** The fallen young: flown home when it can, guarded where it lies (and lifted when the carry is admitted), or left to rest. */
    private void tendFallen(List<Desire> out, BlockPos pad, List<YukkuriEntity> grounded) {
        boolean onGround = animal.onGround() && !CanopySite.tree(level().getBlockState(animal.blockPosition().below()));
        for (var child : grounded) {
            boolean attended = Long.valueOf(child.childhood().fellAt()).equals(tended.get(child.getUUID()));
            boolean beside = onGround && animal.distanceToSqr(child) <= 16;
            if (!attended && !beside) continue;
            if (child.predator().reachableHomePerch(pad) != null) {
                var feet = atHome(pad) || !fliesHome(pad) ? null : returnFeet(pad);
                if (feet != null) want(out, returnPlan(pad, feet), Tier.ORDINARY, PredatorNeeds.CARE, this::returnFacts);
                return;
            }
            if (needsCareBreak()) return;
            String problem = beside && calmed(child) ? carryProblem(child, pad) : "not_beside_calm";
            if (problem == null) {
                var p = animal.life().personality();
                want(out, plan("lift_young", child.getUUID(), () -> {
                    carryChild = child;
                    beginCarryYoung(child, nestCarryLanding(pad, child), PredatorFlight.carryDelay(p.attachment(), p.selfControl()));
                    return true;
                }), Tier.URGENT, PredatorNeeds.CARE + 5, () -> liftFact(child));
            } else if (beside && calmed(child)) logCarryRefused(child, pad, problem);
            want(out, plan("guard_young", child.getUUID(), Task.GUARD_YOUNG, () -> carryChild = child), Tier.URGENT, PredatorNeeds.CARE);
            return;
        }
    }

    /** What a failed lift is read against: where she and the young stand, and how much she has left. A second try from the same
     *  spot with nothing changed is not a new chance; the young moving, her moving or her recovering is. */
    private List<Object> liftFact(YukkuriEntity child) {
        return List.of(animal.blockPosition(), child.blockPosition(), (int) animal.life().energy() / 10, animal.getHealth() >= animal.getMaxHealth());
    }

    private void carryHeldYoung(List<Desire> out, YukkuriEntity heldYoung) {
        var pad = broodPad();
        boolean cared = animal.family().caresFor(heldYoung) && heldYoung.childhood().nestling();
        var landing = cared && pad != null ? nestCarryLanding(pad, heldYoung) : null;
        if (landing != null && canSustainFlight() && !Task.CARRY_YOUNG.needsLanding(animal.life().energy())
                && !parentHurtForCarry() && hasAirExit() && canFlyToFeet(landing)) {
            want(out, plan("carry_young", heldYoung.getUUID(), Task.CARRY_YOUNG, () -> beginCarryYoung(heldYoung, landing, 0)),
                    Tier.URGENT, PredatorNeeds.CARE);
        } else {
            want(out, new Plan("hand_off_young", heldYoung.getUUID(), () -> {
                handOffCarriedYoung(heldYoung, cared ? "carry_resumed_unable" : "care_ended", pad);
                return true;
            }, true), Tier.URGENT, PredatorNeeds.CARE);
        }
    }

    private void searchForMissedYoung(List<Desire> out) {
        if (!hasAirExit() || Task.SEARCH_YOUNG.needsLanding(animal.life().energy())) return;
        var seen = missedYoung();
        if (seen == null) return;
        var stands = youngSearchStands(seen.lastPos());
        if (stands.isEmpty()) return;
        want(out, plan("search_young", seen.id(), Task.SEARCH_YOUNG, () -> {
            searching = seen.id();
            searchedAt = seen.lastTick();
            GameplayLog.event(animal, "predator", "young missing child={} unseen_for={} last_seen={} stands={}",
                    searching, seen.age(level().getGameTime()), seen.lastPos(), stands.size());
            youngSweep = stands;
            sweepIndex = 0;
            sweepLooked = false;
        }), Tier.URGENT, PredatorNeeds.YOUNG_SEARCH);
    }

    private void warnTrespasser(List<Desire> out, BlockPos pad) {
        if (pad == null || !animal.onGround() || animal.getY() < pad.getY() - 3 || !inTerritory(pad, animal.position())) return;
        if (!hasAirExit()) return;
        // A warned one that has left the territory is a fresh intruder when it comes back (read here; nothing is written by an offer).
        var warned = warnedIntruder != null && territoryIntruder(pad, warnedIntruder) ? warnedIntruder : null;
        var area = new AABB(pad).inflate(ThreatPass.ZONE_RADIUS, 0, ThreatPass.ZONE_RADIUS);
        var canopy = new AABB(area.minX, pad.getY() - 3, area.minZ, area.maxX, level().getMaxBuildHeight(), area.maxZ);
        LivingEntity target = level().getEntitiesOfClass(YukkuriEntity.class, canopy, other -> other != warned
                && other.onGround() && territoryIntruder(pad, other) && animal.hasLineOfSight(other)
                && (CanopySite.tree(level().getBlockState(other.getBlockPosBelowThatAffectsMyMovement()))
                || level().getBlockState(other.blockPosition()).is(ModBlocks.PREDATOR_NEST.get()))).stream()
                .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
        if (target == null) {
            var centre = padCentre(pad);
            target = level().getNearestPlayer(centre.x, centre.y, centre.z, 5,
                    other -> other instanceof Player player && player != warned && territoryIntruder(pad, player)
                            && animal.hasLineOfSight(player));
        }
        if (target == null) return;
        var intruder = target;
        want(out, plan("warn", intruder.getUUID(), Task.WARN, () -> territoryTarget = intruder), Tier.URGENT, PredatorNeeds.TERRITORY);
    }

    private Plan returnPlan(BlockPos home, Vec3 feet) {
        return plan("return", home, Task.RETURN, () -> { landingStand = home; destination = feet; });
    }

    /** The flight home, as strong as home draws her. */
    private void homeward(List<Desire> out, Tier tier) {
        var feet = flightHome();
        var home = animal.life().homeStand();
        if (feet == null) return;
        boolean rainThreatens = Task.rainLethal(animal.life().wetness(), animal.body().healthRatio()) || animal.life().wetness() >= 40;
        boolean rainCoverHome = tier == Tier.ORDINARY && level().isRaining() && rainThreatens
                && !animal.life().covered(animal.blockPosition()) && animal.life().covered(home);
        Tier useTier = rainCoverHome ? Tier.URGENT : tier;
        double pull = rainCoverHome ? Math.max(homeCall(home), rainShelterStrength()) : homeCall(home);
        want(out, returnPlan(home, feet), useTier, pull, this::returnFacts);
    }

    private double rainShelterStrength() {
        var p = animal.life().personality();
        return Math.max(PredatorNeeds.CARE, RainShelter.coverDesire(
                animal.life().wetness(), RainShelter.tolerance(p.boldness(), p.intelligence()),
                animal.body().healthRatio(), level().isThundering(), animal.life().nutrition(), 0,
                p.intelligence(), animal.family().adult()));
    }

    private boolean homebound() { return task == Task.RETURN && committed.name.equals("return"); }

    private Object returnFacts() {
        var here = animal.blockPosition();
        var patch = new BlockPos(here.getX() >> 2, here.getY() >> 2, here.getZ() >> 2);
        return PredatorFlight.returnFacts(HouseholdEcology.covered(level(), here), patch, animal.life().energy());
    }

    /** Whether her way to {@code to} is a flight home that stands open: her wings carry her there, nothing closed is above her, nobody holds her
     *  lead, and it did not come to nothing from here. The walk home, and the sleep where she is, are for one that has not. */
    public boolean fliesHome(BlockPos to) {
        var home = animal.life().homeStand();
        return home != null && sameStand(to, home) && !animal.childhood().nestling() && !animal.isLeashed()
                && !blocksFlightInRain(Task.RETURN, home)
                && canSustainFlight() && wingsCarryTo(home) && hasAirExit()
                && !animal.drive().refused(new DriveMath.Key(DOMAIN, "return", returnPlan(home, null)), returnFacts());
    }

    /** Whether she flies to her own bed instead of lying down here. */
    public boolean fliesToBed() { return flightHome() != null; }

    /** Her landing on the flight home, or null: it does not draw her, she is there, it has no room for her, or she cannot fly there now. A parent
     *  with its own seat in the shared nest goes home to sleep beside the young it rears; only one with no seat there keeps provisioning
     *  (or roosts on a covered branch, see needsRoost). */
    private Vec3 flightHome() {
        var home = animal.life().homeStand();
        if (home == null || homeCall(home) == 0 || !fliesHome(home) || atHome(home) || wildAdult() && needsRoost(home)
                || !hasNestSeat() && provisionChild() != null) return null;
        return returnFeet(home);
    }

    /** How strongly home draws her now, 0 when it does not. A roof that is no nest is only a place to sleep, and nothing to a hungry one. */
    private double homeCall(BlockPos home) {
        boolean ordered = order() == Order.RETURN;
        if (!ordered && animal.life().naturalHome() && hungry()) return 0;
        double arrival = PredatorFlight.arrival(animal.life().energy(), distanceTo(home), BodyAbility.flightPace(animal, .9));
        boolean roostPull = level().isRaining() || animal.life().inSleepTime() && animal.life().nutrition() >= HungerDrive.URGENT;
        return PredatorNeeds.homePull(ordered, roostPull, homeComforts(home), arrival,
                strayed(home) ? NeedDesire.homeward(animal.life().personality().attachment()) : 0);
    }

    /** She cannot sleep as she is for the cold or heat, and at home she could. */
    private boolean homeComforts(BlockPos home) {
        var temperature = animal.life().temperature();
        return temperature.unsafeSleep() && temperature.comfortableAt(home);
    }

    /** Beyond the range a wild one keeps around its nest: its stroll's, or a parent's around unweaned young in it (beside young that are elsewhere
     *  it is in its place). On a branch it watches from it is home. */
    private boolean strayed(BlockPos nest) {
        if (!animal.status().identity().wild() || animal.life().naturalHome()) return false;
        double away = distanceTo(nest);
        if (away <= PerchSearch.RADIUS && CanopySite.tree(level().getBlockState(animal.blockPosition().below()))) return false;
        var young = animal.family().strollAnchor();
        return young == null ? away > TravelRange.stroll(animal) : sameStand(young, nest) && away > TravelRange.nurseRadius(animal);
    }

    private double distanceTo(BlockPos stand) { return animal.position().distanceTo(Vec3.atBottomCenterOf(stand)); }

    private boolean wingsCarryTo(BlockPos home) {
        return PredatorFlight.carries(animal.life().energy(), distanceTo(home), BodyAbility.flightPace(animal, .9),
                animal.life().personality().boldness());
    }

    /** The free landing of the way home, or null with the real reason logged: none free, foreign territory, or no way to take off. */
    private Vec3 returnFeet(BlockPos home) {
        Vec3 feet = landingFeet(home);
        boolean quiet = feet != null && outsideTerritories(foreignTerritories(home, 0), feet);
        if (quiet && canDepart(feet)) return feet;
        GameplayLog.limited(animal, "predator", "return_refused", 200, "return home refused reason={} home={} feet={}",
                feet == null ? "no_free_landing" : !quiet ? "foreign_territory" : "no_departure", home, feet);
        return null;
    }

    /** Needs and chores compete here by their strengths: hunger, a nest to found or clear, the pull of home, and the idle walks. */
    private void tail(List<Desire> out) {
        var home = animal.life().homeStand();
        boolean wildAdult = wildAdult();
        boolean roost = wildAdult && needsRoost(home);
        boolean dark = roostTime();
        double energy = animal.life().energy();
        homeward(out, Tier.ORDINARY);
        if (recoveringFromBlow && level().getGameTime() < breakOffUntil && animal.life().nutrition() >= CARRION_NUTRITION) {
            var cond = animal.body().condition();
            boolean wounded = cond.hasSkinOrBurnDamage() || animal.getHealth() < animal.getMaxHealth() * .95f;
            boolean alreadyHome = home != null && atHome(home);
            var flyHome = !alreadyHome && home != null && fliesHome(home) ? returnFeet(home) : null;
            var perch = !alreadyHome && !dark && !blowLicked && hasAirExit() && !Task.PERCH.needsLanding(energy)
                    ? PerchSearch.find(animal, home == null ? animal.blockPosition() : home, lastPerch, previousPerch, false) : null;
            var plan = PredatorHuntChoice.pickRecovery(home != null && !alreadyHome, flyHome != null, perch != null, wounded,
                    animal.body().healthRatio(), cond.wound(), animal.life().personality().boldness());
            if (plan == RecoveryPlan.GO_HOME && home != null && flyHome != null) {
                want(out, returnPlan(home, flyHome), Tier.ORDINARY, PredatorNeeds.CARE, this::returnFacts);
                return;
            }
            if (plan == RecoveryPlan.PERCH_LICK && perch != null) {
                want(out, plan("perch_recover", perch, Task.PERCH, () -> {
                    destination = perch;
                    lickTicks = wounded ? PredatorHuntChoice.woundLickTicks(cond.wound(), animal.body().healthRatio(),
                            animal.life().personality().selfControl()) : 0;
                }), Tier.ORDINARY, PredatorNeeds.CARE);
                return;
            }
            if (wounded && !blowLicked && dryLanded()) {
                int lick = PredatorHuntChoice.woundLickTicks(cond.wound(), animal.body().healthRatio(),
                        animal.life().personality().selfControl());
                want(out, new Plan("lick_wound", null, () -> {
                    lickTicks = lick;
                    blowLicked = true;
                    GameplayLog.event(animal, "predator", "wound lick begun on=ground ticks={} health={}/{} wound={}",
                            lick, animal.getHealth(), animal.getMaxHealth(), cond.wound());
                    beginRest(lick, "wound_lick");
                    return true;
                }, true), Tier.ORDINARY, PredatorNeeds.CARE);
                return;
            }
        }
        // Its seat is only covered for now: it waits on a branch beside the nest instead of giving the night away.
        if (wildAdult && dark && !roost && !Task.RETURN.needsLanding(energy) && !animal.life().hasUrgentNeed() && waitsForRoom(home))
            want(out, spotPlan("perch_wait", home, Task.PERCH, () -> PerchSearch.find(animal, home, lastPerch, previousPerch, false)),
                    Tier.ORDINARY, PredatorNeeds.homePull(false, true, homeComforts(home), energy, 0));
        rainShelterOffer(out);
        if (energy < 20) { prowlOffer(out); return; }
        double hunger = PredatorNeeds.hunger(animal.life().nutrition());
        var leftovers = leftoversAt(broodPad());
        if (leftovers != null)
            want(out, plan("clear_pad", leftovers.body().getUUID(), Task.CLEAR_PAD, () -> { corpse = leftovers.body(); destination = leftovers.feet(); }),
                    Tier.ORDINARY, PredatorNeeds.NEST_CHORE);
        feeding(out);
        migration.offer(out);
        if (searchSpot != null && !searchExpired()) {
            want(out, plan("search", searchSpot, this::chooseSearch), Tier.ORDINARY, hunger - 5);
        } else if (searchSpot != null && leaveSearchFeasible()) {
            want(out, plan("leave_search", searchSpot, () -> leaveSearch(giveUpSearch())), Tier.ORDINARY, PredatorNeeds.LEAVE_SEARCH);
        }
        double pressure = animal.onGround() ? nestBuild.framePressure() : 0;
        if (pressure > 0) want(out, plan("found", null, Task.FOUND, () -> {}), Tier.ORDINARY, pressure);
        else if (animal.onGround() && nestBuild.seesSite())
            want(out, plan("found", null, Task.FOUND, () -> {}), Tier.ORDINARY, PredatorNeeds.SURVEY);
        boolean rainGrounded = level().isRaining() && Task.rainLethal(animal.life().wetness(), animal.body().healthRatio());
        // Nothing to take from where it sits: a hungry one looks for new ground on the wing instead of starving on its branch,
        // round home first, then, once badly hungry, out from wherever it has got to, by night too.
        if (!rainGrounded && hungry() && order() != Order.RETURN && animal.family().adult() && energy >= PredatorNeeds.TIRED
                && (restlessAt == 0 || level().getGameTime() >= restlessAt)
                && (!dark || animal.life().nutrition() < HungerDrive.URGENT) && !animal.life().isSleeping()) {
            var from = animal.life().nutrition() < HungerDrive.URGENT ? null : home;
            want(out, spotPlan("patrol", "hunting_ground", Task.PATROL, () -> patrolSpot(from, 12, 9)), Tier.ORDINARY,
                    PredatorNeeds.ranging(animal.life().nutrition()), () -> List.of(animal.blockPosition(), restlessAt));
        }
        boolean restless = restlessAt > 0 && level().getGameTime() >= restlessAt;
        if (!rainGrounded && restless && wildAdult && !nestBuild.wantsSurvey() && !animal.life().hasUrgentNeed() && (roost || energy >= PredatorNeeds.TIRED && !dark))
            want(out, spotPlan("perch", roost, Task.PERCH, () -> PerchSearch.find(animal, home == null ? animal.blockPosition() : home,
                    lastPerch, previousPerch, roost)), Tier.ORDINARY, PredatorNeeds.perch(lastIdle == Task.PATROL));
        if (!rainGrounded && restless && order() != Order.RETURN && animal.family().adult() && energy > 45 && !dark)
            want(out, spotPlan("patrol", null, Task.PATROL, () -> patrolSpot(home, 4, 2)), Tier.ORDINARY, PredatorNeeds.patrol(lastIdle == Task.PERCH),
                    () -> List.of(animal.blockPosition(), restlessAt)); // After a rest it draws another way out, also from where it stands.
        prowlOffer(out);
    }

    /** Uncovered in rain without a full flight home: hop to nearest reachable cover (home first) by strength, or rest just long enough. */
    private void rainShelterOffer(List<Desire> out) {
        if (!level().isRaining() || animal.life().covered(animal.blockPosition()) || !hasAirExit()) return;
        if (!Task.rainLethal(animal.life().wetness(), animal.body().healthRatio()) && animal.life().wetness() < 40) return;
        var home = animal.life().homeStand();
        boolean coveredHome = home != null && !atHome(home) && animal.life().covered(home);
        if (coveredHome && flightHome() != null) return;
        boolean homeAllowed = coveredHome && !animal.drive().refused(new DriveMath.Key(DOMAIN, "return", returnPlan(home, null)), returnFacts());
        Landing cover = null;
        if (homeAllowed) {
            Vec3 homeFeet = returnFeet(home);
            if (homeFeet != null && canFlyToFeet(homeFeet)) cover = new Landing(home, homeFeet);
        }
        if (cover == null) cover = findCoveredLanding(12);
        if (cover == null) return;
        double dist = animal.position().distanceTo(cover.feet());
        double pace = BodyAbility.flightPace(animal, .9);
        double energy = animal.life().energy();
        var action = PredatorFlight.rainShelterAction(true, false, true, energy, dist, pace);
        double strength = rainShelterStrength();
        BlockPos stand = cover.stand();
        Vec3 feet = cover.feet();
        if (action == PredatorFlight.RainShelterAction.FLY_COVER) {
            want(out, new Plan("cover_flight", stand, () -> {
                landingStand = stand; destination = feet; task = Task.LAND; landTicks = 0; return true;
            }, false), Tier.URGENT, strength, () -> List.of(animal.blockPosition(), stand));
        } else if (action == PredatorFlight.RainShelterAction.REST_THEN_COVER && dryLanded()) {
            double needed = Math.min(100, PredatorFlight.coverHopEnergy(dist, pace) + 1.0);
            want(out, new Plan("rain_rest", stand, () -> {
                if (!dryLanded()) return false;
                rainRestTarget = needed;
                beginRest(400, "rain_rest");
                return true;
            }, false), Tier.URGENT, strength, () -> List.of(animal.blockPosition(), (int) energy));
        }
    }

    private void prowlOffer(List<Desire> out) {
        if (!hungry() || order() == Order.RETURN || !dryLanded() || spent() && animal.life().wantsRest()) return;
        want(out, plan("prowl", null, this::chooseProwl), Tier.ORDINARY, PredatorNeeds.PROWL);
    }

    /** An open point to fly out to, round home or round herself: {@code heights} levels are tried from two above it, one below
     *  and the rest over the crowns when the search is for new ground. */
    private Vec3 patrolSpot(BlockPos home, int attempts, int heights) {
        var center = home == null ? animal.position() : Vec3.atBottomCenterOf(home);
        for (int tries = 0; tries < attempts; tries++) {
            double angle = animal.getRandom().nextDouble() * 2 * Math.PI;
            double distance = 12 + animal.getRandom().nextDouble() * (PATROL_RADIUS - 12);
            int rise = heights > 2 ? animal.getRandom().nextInt(heights) - 2 : 2 + animal.getRandom().nextInt(heights);
            var pos = BlockPos.containing(center.add(Math.cos(angle) * distance, rise, Math.sin(angle) * distance));
            if (canFlyTo(pos) && !leadsToFeared(Vec3.atCenterOf(pos))) return Vec3.atCenterOf(pos);
        }
        return null;
    }

    /** Hunting, scavenging and taking drops compete by hunger; fetching a kill for the young is its own want. */
    private void feeding(List<Desire> out) {
        double nutrition = animal.life().nutrition();
        boolean hunt = wantsHunt();
        if (hunt && provisionChild() != null) {
            var fetch = nearest(RemainsEntity.class, 24, this::fetchable);
            if (fetch != null) want(out, scavenge(fetch, null), Tier.ORDINARY, PredatorNeeds.PROVISION);
        }
        var tempting = hunt ? restrainTemptation() : null;
        if (tempting != null)
            want(out, new Plan("restrain", tempting.getUUID(), () -> { restrain(tempting); return true; }, true), Tier.ORDINARY,
                    PredatorNeeds.nearPrey(nutrition) + 5);
        boolean stalk = hunt && feared().isEmpty();
        if (stalk && nutrition >= CARRION_NUTRITION) preyPlan(out, "hunt_near", NEAR_PREY_RANGE, PredatorNeeds.nearPrey(nutrition));
        if (animal.life().canEat()) {
            var item = nearest(ItemEntity.class, CARRION_RANGE, this::edibleDrop);
            var remains = nearest(RemainsEntity.class, CARRION_RANGE, this::edibleCorpse);
            double pull = PredatorNeeds.carrion(nutrition, nutrition < CARRION_NUTRITION) - 10;
            if (remains != null && (item == null || animal.distanceToSqr(remains) < animal.distanceToSqr(item)))
                wantAt(out, scavenge(remains, null), pull, remains, CARRION_RANGE);
            else if (item != null) wantAt(out, scavenge(null, item), pull, item, CARRION_RANGE);
        }
        if (stalk) preyPlan(out, "hunt", HUNT_RANGE, PredatorNeeds.farPrey(nutrition));
    }

    /** Those with a stick in its sight that it would not stand up to: before them it hunts nobody, until it is healed, over its fright or hungrier. */
    private List<YukkuriEntity> feared() {
        return level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(HUNT_RANGE, PerchScore.MAX_HEIGHT + 1, HUNT_RANGE),
                y -> fightsBack(y) && animal.hasLineOfSight(y) && !standsUpTo(y));
    }
    /** Its idle ways do not lead it back up to one it fears. */
    private boolean leadsToFeared(Vec3 spot) {
        return feared().stream().anyMatch(y -> y.distanceToSqr(spot) <= WITHDRAW_CLEARANCE_SQR && y.distanceToSqr(spot) < y.distanceToSqr(animal));
    }

    /** The best live yukkuri this hunter makes out within {@code range} (see {@link PreySight}); choosing it starts the hunt. */
    private void preyPlan(List<Desire> out, String name, double range, double strength) {
        var target = level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(range, PerchScore.MAX_HEIGHT + 1, range),
                        y -> animal.distanceToSqr(y) <= range * range && mayHunt(y) && PreyEyes.seen(animal, y)).stream()
                .min(Comparator.<YukkuriEntity>comparingInt(y -> slowChild(y) ? 0 : 1)
                        .thenComparingDouble(y -> slowChild(y) ? y.getAttributeValue(Attributes.MOVEMENT_SPEED) : 0)
                        .thenComparingDouble(y -> animal.distanceToSqr(y) + y.getHealth() + (y.mind().nonYukkuri() ? 80 : 0)
                                + (fightsBack(y) ? ARMED_PREY_PENALTY : 0)
                                - (y.malnourished() ? MALNOURISHED_PREY_BIAS : 0))).orElse(null);
        if (target == null) return;
        wantAt(out, plan(name, target.getUUID(), Task.TAKEOFF, () -> {
            prey = target;
            GameplayLog.event(animal, "predator", "prey selected target={} stage={} speed={} slow_child={} range={} distance={} covered={}",
                    prey.getUUID(), prey.family().stage(), prey.getAttributeValue(Attributes.MOVEMENT_SPEED), slowChild(prey), range,
                    animal.distanceTo(prey), PreyEyes.covered(prey));
        }), strength, target, HUNT_RANGE);
    }

    /** Whether the remembered search spot has outlived the hunter's patience, hunger, order or stamina (nothing is cleared by asking). */
    private boolean searchExpired() {
        return level().getGameTime() >= searchUntil || !hungry() || order() == Order.RETURN || spent();
    }

    /** The spot it has just given up, cleared once the walk away from it is chosen; returns the anchor to move away from. */
    private Vec3 giveUpSearch() {
        var left = searchSpot;
        var awayFrom = searchAway != null ? searchAway : left;
        searchSpot = searchAway = null;
        GameplayLog.event(animal, "predator", "search given up spot={} nutrition={} energy={}",
                left, animal.life().nutrition(), animal.life().energy());
        return awayFrom;
    }

    /** After giving up an empty search, a grounded hunter that will not fly off on patrol moves away from the empty patch instead of circling it. */
    private boolean leaveSearchFeasible() {
        return hungry() && order() != Order.RETURN && dryLanded() && !(spent() && animal.life().wantsRest())
                && !(animal.family().adult() && animal.life().energy() > 45 && !roostTime());
    }

    /** A pursuit that ended with its prey alive and last made out somewhere (carried off, gone into cover, lost) leaves a place to search. */
    private void beginSearch(boolean killed) {
        searchSpot = searchAway = null;
        aerialSearchDone = false; searchLaps = 0;
        roofTactic = null; roofProbe = null; roofReachedInside = false; roofWalkTicks = 0;
        var made = prey == null ? null : preyEvidence.fix(level().getGameTime());
        if (killed || retaliation || prey == null || !prey.isAlive() || made == null || !made.id().equals(prey.getUUID())) return;
        var spot = SurfaceApproach.restingFloor(animal, made.at());
        if (spot == null) return;
        var cell = BlockPos.containing(spot);
        if (roofAttemptsSpot == null || roofAttemptsSpot.distSqr(cell) > 4) {
            roofAttempts = new Attempts(5);
            roofAttemptsSpot = cell.immutable();
        }
        var me = animal.life();
        var delta = spot.subtract(animal.position());
        double dist = delta.horizontalDistance();
        searchSpot = spot;
        // Point past the dead-end spot along the approach so giving up sends the hunter back away from it instead of deeper past it on overshoot.
        searchAway = dist > .5 ? spot.add(delta.x / dist * 4, 0, delta.z / dist * 4) : spot;
        searchUntil = level().getGameTime() + PerchScore.searchTicks(me.personality().trait(Trait.BOLDNESS), me.nutrition(), huntLine(), me.energy())
                + (long) (dist * 25) + 80;
        GameplayLog.event(animal, "predator", "search begun spot={} prey={} for={} nutrition={} energy={}",
                spot, prey.getUUID(), searchUntil - level().getGameTime(), me.nutrition(), me.energy());
    }
    /** True when a solid non-leaf roof covers {@code spot} within swoop height (a shed, hut or shelter roof, not thin foliage). */
    private boolean hasRoof(Vec3 spot) {
        var pos = BlockPos.containing(spot);
        int maxY = (int) Math.ceil(spot.y + SWOOP_HEIGHT + 1.5);
        for (int y = pos.getY() + 1; y <= maxY; y++) {
            var p = new BlockPos(pos.getX(), y, pos.getZ());
            if (!level().hasChunkAt(p)) continue;
            var state = level().getBlockState(p);
            if (!(state.getBlock() instanceof LeavesBlock) && !state.getCollisionShape(level(), p).isEmpty()) return true;
        }
        return false;
    }
    private boolean columnPassable(BlockPos pos) {
        return level().hasChunkAt(pos) && level().getBlockState(pos).getCollisionShape(level(), pos).isEmpty();
    }
    private int columnOpenHeight(BlockPos base) {
        int h = 0;
        for (int i = 0; i < 5; i++) {
            if (!columnPassable(base.above(i))) break;
            h++;
        }
        return h;
    }
    private boolean corridorWalkable(Vec3 from, Vec3 to) {
        double dist = from.subtract(to).horizontalDistance();
        int steps = Math.max(2, (int) Math.ceil(dist * 2));
        int needH = Math.max(1, (int) Math.ceil(animal.getBbHeight()));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            var p = BlockPos.containing(Mth.lerp(t, from.x, to.x), from.y + .1, Mth.lerp(t, from.z, to.z));
            if (columnOpenHeight(p) < needH) return false;
        }
        return true;
    }
    /** Scans the four sides of a roofed spot using only perceived geometry, visible occupants, and visible outside prey. */
    private RoofProbe probeRoof(Vec3 spot) {
        var origin = BlockPos.containing(spot);
        int needH = Math.max(1, (int) Math.ceil(animal.getBbHeight() + .05));
        Vec3 bestOut = null, bestIn = null;
        RoofOpening bestOpen = RoofOpening.NONE;
        double bestScore = -1;
        for (var dir : Direction.Plane.HORIZONTAL) {
            BlockPos edge = null;
            for (int d = 1; d <= 5; d++) {
                var col = origin.relative(dir, d);
                if (!level().hasChunkAt(col)) break;
                if (!hasRoof(Vec3.atBottomCenterOf(col))) {
                    edge = origin.relative(dir, d - 1);
                    break;
                }
            }
            if (edge == null) continue;
            int h = columnOpenHeight(edge);
            int w = 0, flyW = 0;
            if (h >= needH) {
                w = 1;
                if (h >= 2) flyW = 1;
                var perp = dir.getClockWise();
                for (int side : new int[] {-1, 1}) {
                    boolean flyOpen = h >= 2;
                    for (int s = 1; s <= 2; s++) {
                        var adj = edge.relative(perp, side * s);
                        int adjH = columnOpenHeight(adj);
                        if (adjH >= needH) {
                            w++;
                            if (flyOpen && adjH >= 2) flyW++; else flyOpen = false;
                        } else break;
                    }
                }
            }
            var outCell = edge.relative(dir);
            var outFloor = SurfaceApproach.restingFloor(animal, Vec3.atBottomCenterOf(outCell));
            Vec3 out = outFloor != null ? outFloor : Vec3.atBottomCenterOf(outCell);
            if (outFloor != null) {
                var landFeet = landingFeet(BlockPos.containing(outFloor));
                if (landFeet != null) out = landFeet;
            }
            Vec3 in = Vec3.atBottomCenterOf(edge);
            boolean walkIn = w >= 1 && h >= needH && outFloor != null
                    && animal.life().dryStand(BlockPos.containing(outFloor)) && corridorWalkable(outFloor, spot);
            boolean flyIn = flyW >= 2 && h >= 2 && flightSweepClear(out.add(0, .9, 0), spot.add(0, .9, 0));
            double rank = (flyIn ? 100 : 0) + (walkIn ? 40 : 0) + w * 4 + h * 2 - animal.position().distanceTo(out) * .5;
            if (rank > bestScore) {
                bestScore = rank;
                bestOut = out;
                bestIn = in;
                bestOpen = new RoofOpening(w, h, flyIn, walkIn);
            }
        }
        // Only count occupants the predator actually sees (never read through solid walls or deep grass).
        var blockerIds = new HashSet<Integer>();
        int seenInside = 0, armedInside = 0;
        for (var other : level().getEntitiesOfClass(YukkuriEntity.class, new AABB(origin).inflate(5, 3, 5),
                y -> y != animal && y.isAlive() && !y.body().dying())) {
            if (!hasRoof(other.position()) || !seesPrey(other)) continue;
            seenInside++;
            blockerIds.add(other.getId());
            if (fightsBack(other)) armedInside++;
        }
        // Another visible huntable prey outside this roof.
        var otherPrey = level().getEntitiesOfClass(YukkuriEntity.class,
                animal.getBoundingBox().inflate(NEAR_PREY_RANGE, PerchScore.MAX_HEIGHT + 1, NEAR_PREY_RANGE),
                y -> mayHunt(y) && PreyEyes.seen(animal, y) && (!hasRoof(y.position()) || y.position().distanceToSqr(spot) > 36))
                .stream().min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
        Vec3 perch = null;
        if (bestOut != null && hasAirExit()) {
            perch = PerchSearch.find(animal, BlockPos.containing(bestOut), lastPerch, previousPerch, false);
            if (perch == null) {
                // Fall back to a clear roof-edge vantage overlooking the exit if supported and reachable.
                var roofTop = new BlockPos(origin.getX(), origin.getY() + (int) Math.ceil(bestOpen.openHeight()) + 1, origin.getZ());
                for (int r = 0; r <= 3 && perch == null; r++) {
                    for (var cand : BlockPos.betweenClosed(roofTop.offset(-r, -1, -r), roofTop.offset(r, 1, r))) {
                        var feet = landingFeet(cand);
                        if (feet != null && feet.y > spot.y + 1.5 && canFlyToFeet(feet)) { perch = feet; break; }
                    }
                }
            }
        }
        double bits = (bestOpen.flyInClear() ? 2 : 0) + (bestOpen.walkInClear() ? 1 : 0) + (otherPrey != null ? 4 : 0);
        var sig = WorldSignature.of(spot.x, spot.y, spot.z, bestOpen.openWidth(), bestOpen.openHeight(), bits, blockerIds);
        var probe = new RoofProbe(spot, bestOut, bestIn, bestOpen, perch, seenInside, armedInside, otherPrey, sig);
        GameplayLog.event(animal, "predator", "roof probed spot={} width={} height={} fly_in={} walk_in={} seen_inside={} armed={} perch={} other_prey={} sig={}",
                spot, bestOpen.openWidth(), bestOpen.openHeight(), bestOpen.flyInClear(), bestOpen.walkInClear(),
                seenInside, armedInside, perch != null, otherPrey != null ? otherPrey.getUUID() : "none", bits);
        return probe;
    }
    /** Selects and starts the next untried tactic for a roofed search spot, or falls back to open-air search. */
    private boolean beginSearchTactic() {
        if (searchSpot == null || !hungry() || order() == Order.RETURN || spent() || level().getGameTime() >= searchUntil)
            return false;
        if (hasRoof(searchSpot)) return startRoofTactic();
        return !aerialSearchDone && beginAerialSearch();
    }
    private boolean startRoofTactic() {
        if (searchSpot == null) return false;
        var probe = probeRoof(searchSpot);
        roofProbe = probe;
        var me = animal.life();
        var p = me.personality();
        double hunger = PredatorHuntChoice.hungerShare(me.nutrition(), huntLine());
        boolean tired = me.energy() < huntEnergyLine();
        var ctx = new RoofContext(hunger, p.intelligence(), p.selfControl(), me.energy(),
                probe.opening(), probe.seenInside(), probe.armedInside(), probe.perch() != null, probe.otherPrey() != null, tired);
        var tactic = roofAttempts.exhausted() ? RoofTactic.GIVE_UP
                : PredatorHuntChoice.chooseRoofTactic(ctx, t -> roofAttempts.excluded(t.name(), probe.sig()));
        roofTactic = tactic;
        roofReachedInside = false;
        roofWalkTicks = 0;
        GameplayLog.event(animal, "predator", "roof tactic chosen tactic={} spot={} width={} height={} fly_in={} walk_in={} seen={} armed={} other={} hunger={} clever={} patience={}",
                tactic, probe.spot(), probe.opening().openWidth(), probe.opening().openHeight(),
                probe.opening().flyInClear(), probe.opening().walkInClear(),
                probe.seenInside(), probe.armedInside(), probe.otherPrey() != null,
                hunger, p.intelligence(), p.selfControl());
        switch (tactic) {
            case FLY_IN -> {
                if (probe.outside() == null || !animal.predatorFlying() && !hasAirExit()) {
                    roofAttempts.fail(RoofTactic.FLY_IN.name(), Reason.NO_PATH, 0, probe.sig());
                    return startRoofTactic();
                }
                prey = null; food = null; corpse = null;
                destination = probe.outside().add(0, .9, 0);
                task = Task.SEARCH_PREY;
                ticks = 0;
                return true;
            }
            case LAND_WALK_IN -> {
                if (probe.outside() == null) {
                    roofAttempts.fail(RoofTactic.LAND_WALK_IN.name(), Reason.NO_PATH, 0, probe.sig());
                    return startRoofTactic();
                }
                prey = null; food = null; corpse = null;
                if (animal.predatorFlying() || !dryLanded()) {
                    task = Task.LAND;
                    landTicks = 0;
                    landingStand = BlockPos.containing(probe.outside());
                    destination = probe.outside();
                    ticks = 0;
                } else {
                    task = Task.PROWL;
                    destination = probe.spot();
                    ticks = 0;
                }
                return true;
            }
            case WAIT_PERCH -> {
                if (probe.perch() == null) {
                    roofAttempts.fail(RoofTactic.WAIT_PERCH.name(), Reason.NO_PATH, 0, probe.sig());
                    return startRoofTactic();
                }
                prey = null; food = null; corpse = null;
                destination = probe.perch();
                watchTicks = 0;
                task = Task.PERCH;
                ticks = 0;
                return true;
            }
            case OTHER_PREY -> {
                if (probe.otherPrey() == null || !mayHunt(probe.otherPrey())) {
                    roofAttempts.fail(RoofTactic.OTHER_PREY.name(), Reason.TARGET_GONE, 0, probe.sig());
                    return startRoofTactic();
                }
                var next = probe.otherPrey();
                searchSpot = searchAway = null;
                roofTactic = null; roofProbe = null;
                prey = next; food = null; corpse = null;
                task = Task.TAKEOFF;
                GameplayLog.event(animal, "predator", "roof tactic switched to other prey target={}", next.getUUID());
                return true;
            }
            case GIVE_UP -> {
                var left = giveUpSearch();
                roofTactic = null; roofProbe = null;
                if (animal.predatorFlying() || !dryLanded()) { land(); return true; }
                return leaveSearch(left);
            }
        }
        return false;
    }
    private void nextRoofTactic(String failedReason, Reason reason) {
        if (roofTactic != null && roofProbe != null) {
            roofAttempts.fail(roofTactic.name(), reason, 0, roofProbe.sig());
            GameplayLog.event(animal, "predator", "roof tactic failed tactic={} reason={} spot={}",
                    roofTactic, failedReason, roofProbe.spot());
        }
        clearRoofState();
        if (searchSpot != null && startRoofTactic()) {
            if (task != Task.LAND || roofTactic == RoofTactic.LAND_WALK_IN) start();
            return;
        }
        if (animal.predatorFlying()) land();
        else stop();
    }
    /** After giving up an empty search, a grounded hunter that will not fly off on patrol moves away from the empty patch instead of circling it. */
    private boolean leaveSearch(Vec3 left) {
        Vec3 away = null;
        for (int tries = 0; tries < 4; tries++) {
            var pick = LandRandomPos.getPosAway(animal, PROWL_RADIUS * 2, 3, left);
            if (pick != null && (away == null || pick.distanceToSqr(left) > away.distanceToSqr(left))) away = pick;
        }
        if (away == null) away = LandRandomPos.getPosAway(animal, PROWL_RADIUS, 3, left);
        if (away == null) return false;
        destination = away; prowlPause = 0;
        task = Task.PROWL;
        return true;
    }
    /** Searches around the last-seen place: under a roof picks a smart roof tactic; in the open circles aloft with
     *  {@code predator_search} (capped at 2 laps), then prowls on foot with {@code look_around} scans (WT-27). */
    private boolean chooseSearch() {
        if (searchSpot == null) return false;
        if (hasRoof(searchSpot)) return startRoofTactic();
        if (!aerialSearchDone && beginAerialSearch()) return true;
        if (!dryLanded()) return false;
        Vec3 leg = null;
        for (int tries = 0; tries < 6 && leg == null; tries++) {
            double reach = tries == 0 && animal.position().subtract(searchSpot).horizontalDistance() > 4 ? 0 : 3;
            var at = searchSpot.add((animal.getRandom().nextDouble() - .5) * 2 * reach, 0, (animal.getRandom().nextDouble() - .5) * 2 * reach);
            var feet = SurfaceApproach.restingFloor(animal, at);
            if (feet != null && SurfaceApproach.canApproach(animal, feet)) leg = feet;
        }
        if (leg == null) return false;
        destination = leg; prowlPause = 0;
        task = Task.PROWL;
        return true;
    }
    /** Starts a circling aerial scan around {@code searchSpot} when the hunter has stamina to stay aloft and scan. */
    private boolean beginAerialSearch() {
        if (searchSpot == null || aerialSearchDone || !hungry() || order() == Order.RETURN || spent()
                || level().getGameTime() >= searchUntil
                || animal.life().energy() < huntEnergyLine()
                || !animal.predatorFlying() && !hasAirExit()) return false;
        double scanHeight = Math.clamp(clearHeight(searchSpot), 1.8, 2.8);
        var points = new ArrayList<Vec3>();
        for (var pt : PredatorFlight.searchOrbit(Floor.vec(searchSpot), Floor.vec(animal.position()), scanHeight)) {
            Vec3 wp = Floor.point(pt);
            double floor = flightFloor(wp);
            if (wp.y < floor + 1.2) wp = new Vec3(wp.x, floor + 1.2, wp.z);
            if (level().hasChunkAt(BlockPos.containing(wp)) && canFlyTo(BlockPos.containing(wp))) points.add(wp);
        }
        if (points.isEmpty()) { aerialSearchDone = true; return false; }
        searchSweep = points;
        searchIndex = 0;
        searchLegTicks = 0;
        searchLaps = 0;
        prey = null; food = null; corpse = null;
        destination = points.getFirst();
        task = Task.SEARCH_PREY;
        GameplayLog.event(animal, "predator", "aerial search begun spot={} legs={} height={} energy={}",
                searchSpot, points.size(), scanHeight, animal.life().energy());
        return true;
    }
    /** Executes either a {@code FLY_IN} roof entry or a bounded open-air circling scan around {@code searchSpot}. */
    private void searchPrey() {
        if (roofTactic == RoofTactic.FLY_IN && roofProbe != null) {
            if (!hungry() || order() == Order.RETURN || spent() || level().getGameTime() >= searchUntil
                    || animal.life().energy() < huntEnergyLine()) {
                nextRoofTactic("tired_or_ordered", Reason.EXHAUSTED);
                return;
            }
            var insidePrey = level().getEntitiesOfClass(YukkuriEntity.class, new AABB(BlockPos.containing(roofProbe.spot())).inflate(5, 3, 5),
                    y -> mayHunt(y) && seesPrey(y)).stream().min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
            if (insidePrey != null) {
                Vec3 contact = biteApproach(insidePrey);
                if (roofReachedInside || contact != null && flightSweepClear(animal.position(), contact)) {
                    prey = insidePrey;
                    searchSpot = searchAway = null;
                    clearRoofState();
                    task = Task.CHASE;
                    GameplayLog.event(animal, "predator", "roof tactic spotted prey target={} via=FLY_IN", insidePrey.getUUID());
                    start();
                    return;
                }
            }
            roofWalkTicks++;
            Vec3 targetPt = roofReachedInside
                    ? roofProbe.spot().add(0, Math.min(.9, Math.max(.4, clearHeight(roofProbe.spot()) - .4)), 0)
                    : roofProbe.outside().add(0, .9, 0);
            animal.getLookControl().setLookAt(roofProbe.spot().x, roofProbe.spot().y + .3, roofProbe.spot().z, 30, 30);
            if (!roofReachedInside) {
                if (flightSweepClear(animal.position(), targetPt)) directFlight(targetPt, .95);
                else fly(targetPt, .95, 16);
            } else {
                if (!flightSweepClear(animal.position(), targetPt)) {
                    nextRoofTactic("entry_blocked", Reason.NO_PATH);
                    return;
                }
                directFlight(targetPt, .95);
            }
            boolean close = animal.position().subtract(targetPt).horizontalDistanceSqr() < 1.5
                    && Math.abs(animal.getY() - targetPt.y) < .75;
            if (close) {
                if (!roofReachedInside) {
                    roofReachedInside = true;
                } else {
                    var kill = level().getEntitiesOfClass(RemainsEntity.class, new AABB(BlockPos.containing(roofProbe.spot())).inflate(4, 2, 4),
                            this::edibleCorpse).stream().min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
                    if (kill != null) {
                        corpse = kill; food = null; prey = null;
                        searchSpot = searchAway = null;
                        clearRoofState();
                        task = Task.SCAVENGE;
                        start();
                        return;
                    }
                    nextRoofTactic("empty_inside", Reason.TARGET_GONE);
                }
            } else if (roofWalkTicks > 160) {
                nextRoofTactic("entry_blocked", Reason.NO_PATH);
            }
            return;
        }
        if (searchSpot == null || level().getGameTime() >= searchUntil || !hungry() || order() == Order.RETURN || spent()) {
            aerialSearchDone = true;
            land();
            return;
        }
        if (animal.life().energy() < huntEnergyLine() || searchSweep.isEmpty()) {
            aerialSearchDone = true;
            land();
            return;
        }
        Vec3 wp = searchSweep.get(searchIndex);
        animal.getLookControl().setLookAt(searchSpot.x, searchSpot.y + .3, searchSpot.z, 30, 30);
        fly(wp, .78, 16);
        searchLegTicks++;
        if (animal.position().subtract(wp).horizontalDistanceSqr() < 2.25 || searchLegTicks >= 80) {
            int next = (searchIndex + 1) % searchSweep.size();
            if (next == 0) {
                searchLaps++;
                if (searchLaps >= 2) {
                    aerialSearchDone = true;
                    GameplayLog.event(animal, "predator", "aerial search completed laps={} spot={} energy={}",
                            searchLaps, searchSpot, animal.life().energy());
                    land();
                    return;
                }
            }
            searchIndex = next;
            searchLegTicks = 0;
            destination = searchSweep.get(searchIndex);
            GameplayLog.event(animal, "predator", "aerial search leg={} lap={} spot={} distance={} energy={}",
                    searchIndex, searchLaps, searchSpot, animal.position().subtract(searchSpot).horizontalDistance(), animal.life().energy());
        }
    }
    private boolean chooseProwl() {
        if (!hungry() || order() == Order.RETURN || !dryLanded() || spent() && animal.life().wantsRest()) return false;
        if (searchSpot != null && searchExpired()) giveUpSearch();
        Vec3 spot = null;
        for (int tries = spent() ? 3 : 0; tries < 4 && spot == null; tries++) {
            var pick = spent() ? prowlRestSpot() : LandRandomPos.getPos(animal, PROWL_RADIUS, 3);
            if (pick != null && !leadsToFeared(pick) && SurfaceApproach.canApproach(animal, pick)) spot = pick;
        }
        if (spot == null) return false;
        destination = spot; prowlPause = 0;
        task = Task.PROWL;
        return true;
    }
    /**
     * When a spent hunter cannot lie down where it stands (rain, a foreign territory, unsafe temperature), look first for a nearby
     * dry, sheltered, quiet spot it can walk to, and otherwise step away from any foreign territory it stands in before falling back
     * to a random prowl leg.
     */
    private Vec3 prowlRestSpot() {
        var here = animal.blockPosition();
        var zones = foreignTerritories(here, PROWL_RADIUS);
        Predicate<BlockPos> quiet = pos -> outsideTerritories(zones, Vec3.atBottomCenterOf(pos));
        if (level().isRainingAt(here) || !quiet.test(here) || !animal.life().dryStand(here)) {
            var candidates = new ArrayList<BlockPos>();
            for (var pos : BlockPos.betweenClosed(here.offset(-PROWL_RADIUS, -2, -PROWL_RADIUS), here.offset(PROWL_RADIUS, 2, PROWL_RADIUS))) {
                if (!pos.equals(here) && quiet.test(pos) && !level().isRainingAt(pos) && animal.life().dryStand(pos))
                    candidates.add(pos.immutable());
            }
            candidates.sort(Comparator.comparingDouble(pos -> pos.distSqr(here)));
            var refused = new ArrayList<BlockPos>();
            for (var pos : candidates) {
                if (refused.stream().anyMatch(r -> r.distSqr(pos) <= 9)) continue;
                var feet = SurfaceApproach.restingFloor(animal, Vec3.atBottomCenterOf(pos));
                if (feet == null) continue;
                if (SurfaceApproach.canApproach(animal, feet)) return feet;
                refused.add(pos);
                if (refused.size() == 4) break;
            }
            var pad = zones.stream().filter(z -> inTerritory(z, animal.position()))
                    .min(Comparator.comparingDouble(z -> z.distSqr(here))).orElse(null);
            if (pad != null) {
                var away = LandRandomPos.getPosAway(animal, PROWL_RADIUS, 3, Vec3.atBottomCenterOf(pad));
                if (away != null) return away;
            }
        }
        return LandRandomPos.getPos(animal, PROWL_RADIUS, 3);
    }
    /**
     * Prowl: one slow walk to a nearby spot and a short look around there; the idle pass then chooses again, so a return home, a
     * patrol flight, a visit to a grounded young or another prowl leg all still get their turn. It ends early when it is fed, when it
     * must lie down (the life sleep takes it), or when the ground in front of it is blocked (the next prowl picks another spot).
     */
    private void prowl() {
        if (roofTactic == RoofTactic.LAND_WALK_IN && roofProbe != null) {
            if (!hungry() || !dryLanded() || order() == Order.RETURN || level().getGameTime() >= searchUntil
                    || spent() && animal.life().wantsRest()) {
                nextRoofTactic("tired_or_fed", Reason.EXHAUSTED);
                return;
            }
            var target = level().getEntitiesOfClass(YukkuriEntity.class, new AABB(BlockPos.containing(roofProbe.spot())).inflate(5, 2, 5),
                    y -> mayHunt(y) && seesPrey(y)).stream().min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
            if (target != null) {
                animal.getLookControl().setLookAt(target, 30, 30);
                if (mouthTouches(target) || animal.distanceToSqr(target) <= 1.82) {
                    SurfaceApproach.halt(animal);
                    if (ticks - lastHit >= SWOOP_GAP && biteTicks == 0) {
                        roofWalkTicks = 0;
                        if (hit(target)) {
                            searchSpot = searchAway = null;
                            clearRoofState();
                        }
                    }
                    return;
                }
                roofWalkTicks++;
                Vec3 goal = !roofReachedInside && roofProbe.inside() != null ? roofProbe.inside() : target.position();
                if (roofProbe.inside() != null && animal.position().subtract(roofProbe.inside()).horizontalDistanceSqr() < .64)
                    roofReachedInside = true;
                var chaseRes = SurfaceApproach.walkResult(animal, goal, roofReachedInside ? target : null, 1.0);
                if (chaseRes == SurfaceApproach.Result.BLOCKED && !roofReachedInside && goal != target.position())
                    chaseRes = SurfaceApproach.walkResult(animal, target.position(), target, 1.0);
                if (chaseRes == SurfaceApproach.Result.BLOCKED || roofWalkTicks > 200)
                    nextRoofTactic("walk_blocked", Reason.NO_PATH);
                return;
            }
            roofWalkTicks++;
            Vec3 goal = !roofReachedInside && roofProbe.inside() != null ? roofProbe.inside() : destination;
            if (roofProbe.inside() != null && animal.position().subtract(roofProbe.inside()).horizontalDistanceSqr() < .64)
                roofReachedInside = true;
            var res = SurfaceApproach.walkResult(animal, goal, null, 1.0);
            if (res == SurfaceApproach.Result.ARRIVED) {
                if (!roofReachedInside && goal != destination) roofReachedInside = true;
                else {
                    var kill = level().getEntitiesOfClass(RemainsEntity.class, new AABB(BlockPos.containing(roofProbe.spot())).inflate(4, 2, 4),
                            this::edibleCorpse).stream().min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
                    if (kill != null) {
                        corpse = kill; food = null; prey = null;
                        searchSpot = searchAway = null;
                        clearRoofState();
                        task = Task.SCAVENGE;
                        start();
                        return;
                    }
                    nextRoofTactic("empty_inside", Reason.TARGET_GONE);
                }
            } else if (res == SurfaceApproach.Result.BLOCKED || roofWalkTicks > 200) {
                nextRoofTactic("walk_blocked", Reason.NO_PATH);
            }
            return;
        }
        if (!hungry() || !dryLanded() || spent() && animal.life().wantsRest() || searchSpot != null && searchExpired()) { stop(); return; }
        if (prowlPause > 0) {
            SurfaceApproach.halt(animal);
            if (--prowlPause == 0) stop();
            return;
        }
        switch (SurfaceApproach.walkResult(animal, destination, null, PROWL_SPEED)) {
            case ARRIVED -> {
                prowlPause = prowlLookTicks();
                GameplayLog.limited(animal, "predator", "prowl_look", 40, "prowl scanning spot={} ticks={} energy={}",
                        animal.position(), prowlPause, animal.life().energy());
            }
            case BLOCKED -> stop();
            default -> { }
        }
    }
    private boolean slowChild(YukkuriEntity target) {
        return !target.family().adult() && !target.family().subadult()
                && target.getAttributeValue(Attributes.MOVEMENT_SPEED) < Gait.GROUND_ATTRIBUTE;
    }
    public boolean practisingHop() { return task == Task.BRANCH_HOP; }
    public boolean practisingFirstFlight() { return task == Task.FIRST_FLIGHT; }

    /** On this family's canopy predator nest or an adjacent nest-height branch (never when fallen to the ground below). */
    public boolean atNestTree() {
        if (!EcologyRoutines.predator(animal) || !(animal.level() instanceof ServerLevel)
                || animal.isInWaterOrBubble() || animal.isOnFire()) return false;
        var pad = familyPad();
        if (pad == null && animal.life().homeStand() != null
                && level().getBlockState(animal.life().homeStand()).is(ModBlocks.PREDATOR_NEST.get()))
            pad = animal.life().homeStand();
        return pad != null && Math.abs(animal.getY() - pad.getY()) <= 2.5 && animal.blockPosition().distSqr(pad) <= 16;
    }

    private BlockPos familyPad() {
        var pad = animal.childhood().padUnderfoot();
        if (pad != null) return pad;
        pad = animal.childhood().adjacentPad(animal.blockPosition());
        if (pad != null) return pad;
        for (var id : animal.family().caregiverIds()) {
            if (id != null && level().getEntity(id) instanceof YukkuriEntity parent) {
                var home = parent.life().homeStand();
                if (home != null && level().getBlockState(home).is(ModBlocks.PREDATOR_NEST.get())) return home;
            }
        }
        return null;
    }

    private boolean choosePractice() {
        var young = animal.childhood();
        if (!young.practiceDue()) return false;
        var pad = familyPad();
        if (pad == null) return false;
        var here = animal.blockPosition();
        boolean onPad = pad.equals(young.padUnderfoot());
        boolean onBranch = !onPad && CanopySite.tree(level().getBlockState(here.below())) && here.distSqr(pad) <= 4;
        var branches = branchStands(pad);
        branches.removeIf(feet -> SurfaceApproach.at(animal, feet));
        young.restWings();
        boolean wingsSpent = young.readyToFly() && !branches.isEmpty() && wingsTiring(branches.getFirst());
        if (wingsSpent) GameplayLog.limited(animal, "childhood", "first_flight_deferred", 200,
                "first flight deferred reason=wings_spent energy={} practice={}", animal.life().energy(), young.wingPractice());
        if (young.readyToFly() && !branches.isEmpty() && hasAirExit() && !wingsSpent) {
            destination = branches.getFirst();
            task = Task.FIRST_FLIGHT;
            return true;
        }
        if (onBranch || onPad && animal.getRandom().nextBoolean()) {
            for (var centre : onBranch ? List.of(padFeet(pad)) : branches) {
                // The pad's own half-width is the full aerie (1 block from its centre); a branch cell keeps the old .5.
                double inset = (onBranch ? 1 : .5) - animal.getBbWidth()/2 - SurfaceApproach.ARRIVAL;
                var feet = new Vec3(Mth.clamp(animal.getX(),centre.x-inset,centre.x+inset),centre.y,
                        Mth.clamp(animal.getZ(),centre.z-inset,centre.z+inset));
                if (!SurfaceApproach.supported(animal, feet) || !CanopySite.clearBody(level(), animal, feet)
                        || !new Hop(feet).check(animal, Hop.Search.admission()).ok()) continue;
                destination = feet;
                task = Task.BRANCH_HOP;
                return true;
            }
        }
        if (!young.canFlap()) return false;
        // Face and approach the open edge without putting the sole outside the pad.
        var edge = onPad && !branches.isEmpty() ? branches.getFirst().subtract(padCentre(pad)).multiply(1, 0, 1).normalize() : Vec3.ZERO;
        destination = onPad ? padFeet(pad).add(edge.scale(1 - SurfaceApproach.supportRadius(animal) - SurfaceApproach.ARRIVAL)) : animal.position();
        task = Task.FLAP;
        return true;
    }

    private Vec3 padFeet(BlockPos pad) {
        return padCentre(pad).add(0, level().getBlockState(pad).getCollisionShape(level(), pad).max(Direction.Axis.Y), 0);
    }
    /** Lift over gravity at {@code energy}: above 1 the wings hold the body up, at or under it they cannot. */
    private double holdAt(double energy) {
        return flightAcceleration(energy) * Math.sqrt(animal.childhood().wingPractice()) * BodyAbility.fitnessAt(animal, energy) / Ballistic.GRAVITY;
    }
    private double hold() { return holdAt(animal.life().energy()); }
    /** The last blocks of the way home: wings that give out here just settle the body onto the perch. */
    private boolean settlingOnPerch() {
        return destination != null && animal.position().subtract(destination).horizontalDistanceSqr() < 2.25
                && animal.getY() - destination.y < 1;
    }
    /** Free landing feet on the branches beside the aerie. */
    private List<Vec3> branchStands(BlockPos pad) {
        var stands = new ArrayList<Vec3>();
        for (var side : Direction.Plane.HORIZONTAL) {
            var at = besideFootprint(pad, side);
            if (!CanopySite.tree(level().getBlockState(at.below()))) continue;
            var feet = landingFeet(at);
            if (feet != null) stands.add(feet);
        }
        return stands;
    }
    /** The nearest place a fledgling can land that is free right now: its own seat on the aerie or a branch beside it. */
    private Vec3 nearestPerch() {
        var pad = familyPad();
        if (pad == null) return null;
        var perches = branchStands(pad);
        var seat = landingFeet(pad);
        if (seat != null) perches.add(seat);
        return perches.stream().min(Comparator.comparingDouble(animal.position()::distanceToSqr)).orElse(null);
    }
    /** The fledgling's own sense of its wings: whether what is left of them still covers the way to {@code perch} with the
     *  margin its boldness asks for (see {@link PredatorFlight#tiring}). A flight starts only while they do. */
    private boolean wingsTiring(Vec3 perch) {
        double reserve = PredatorFlight.wingReserve(animal.life().energy(), this::holdAt);
        return PredatorFlight.tiring(reserve, animal.position().distanceTo(perch), BodyAbility.flightPace(animal, .9),
                animal.life().personality().boldness());
    }
    BlockPos broodPad() {
        if (!wildAdult()) return null;
        var own = animal.life().homeStand();
        return own != null && level().getBlockState(own).is(ModBlocks.PREDATOR_NEST.get()) ? own : null;
    }
    /** Every brood pad is a 2x2 predator aerie (life/LargeNestBlock), so {@code pad} is always its origin: the real
     *  centre (one block in from the origin, {@link LargeNestBlock#centreOf}), not the origin cell's own centre. */
    private Vec3 padCentre(BlockPos pad) {
        var state = level().getBlockState(pad);
        var northWest = state.getBlock() instanceof LargeNestBlock ? LargeNestBlock.northWest(state, pad) : pad;
        return LargeNestBlock.centreOf(northWest);
    }
    /** The nest itself, which owns its footprint, floor and seats: a place on it is a body over its floor, never one of its cells. */
    private CareBlockEntity nest(BlockPos pad) { return (CareBlockEntity) level().getBlockEntity(pad); }
    /** The real branch just outside the footprint on {@code side}: east/south must clear the pad's own +x/+z partner
     *  cell first (LargeNestBlock's origin always extends toward world +x/+z), or the "branch" would be the aerie's own
     *  far cell. */
    private static BlockPos besideFootprint(BlockPos origin, Direction side) {
        return side == Direction.EAST || side == Direction.SOUTH ? origin.relative(side, 2) : origin.relative(side);
    }
    /** Already home: on its own nest's floor (the shared bed test every resident uses), or at a natural roost point. */
    private boolean atHome(BlockPos home) {
        return FamilyNest.care(animal) != null ? FamilyNest.occupiedBed(animal) != null
                : animal.distanceToSqr(Vec3.atBottomCenterOf(home)) <= .64;
    }
    /** The stand a body is on: the cell, or for any of a 2x2 nest's four cells the nest itself (its origin). */
    private BlockPos standOf(BlockPos cell) {
        var state = level().getBlockState(cell);
        return state.getBlock() instanceof LargeNestBlock ? LargeNestBlock.origin(state, cell) : cell;
    }

    private boolean sameStand(BlockPos a, BlockPos b) { return standOf(a).equals(standOf(b)); }

    public boolean rearing() { return animal.getVariant().isPredator() && provisionChild()!=null; }

    YukkuriEntity provisionChild() {
        var home = broodPad();
        if (home == null) return null;
        var fallen = groundChild(home);
        if (fallen != null) return fallen;
        return level().getEntitiesOfClass(YukkuriEntity.class, nest(home).footprint(), child -> !child.family().subadult()
                && !child.family().adult() && child.isAlive() && animal.family().caresFor(child)).stream()
                .min(Comparator.comparingDouble(child -> child.life().nutrition())).orElse(null);
    }

    private YukkuriEntity groundChild() { return groundChild(broodPad()); }
    private YukkuriEntity groundChild(BlockPos pad) {
        return groundedChildren(pad).stream().findFirst().orElse(null);
    }

    private List<YukkuriEntity> groundedChildren(BlockPos pad) {
        if (pad == null) return List.of();
        return level().getEntitiesOfClass(YukkuriEntity.class, new AABB(pad).inflate(7,12,7), child ->
                child.isAlive() && child.childhood().nestling() && child.onGround() && !child.isPassenger()
                && !child.isInWaterOrBubble() && child.getY() < pad.getY()-2 && animal.family().caresFor(child)
                && !CanopySite.tree(level().getBlockState(child.blockPosition().below())) && (animal.hasLineOfSight(child) || child.childhood().crying() && Senses.perceives(animal, child.getEyePosition(), null, Cue.NESTLING_CRY) != null)).stream()
                .sorted(Comparator.comparingDouble(animal::distanceToSqr)).toList();
    }

    private record GroundVisit(Visit course, Vec3 stand) {}
    private GroundVisit groundVisit(List<YukkuriEntity> children) {
        if (children.isEmpty() || animal.distanceToSqr(children.getFirst()) <= 4
                || Task.VISIT_YOUNG.needsLanding(animal.life().energy()) || !hasAirExit()) return null;
        for (var child : children) {
            // A young already tended for its fall is not visited again until it falls anew.
            if (Long.valueOf(child.childhood().fellAt()).equals(tended.get(child.getUUID()))) continue;
            var feet = visitStand(child);
            if (feet != null) return new GroundVisit(visitAt(child, feet), feet);
        }
        return null;
    }

    /** Where the predator set out from and where the young lies: the facts a visit's failure is keyed on. */
    private static WorldSignature visitWorld(Vec3 from, BlockPos groundCell) {
        return WorldSignature.of(from, Vec3.atBottomCenterOf(groundCell), Set.of());
    }
    private Vec3 visitStand(YukkuriEntity child) {
        var world = visitWorld(animal.position(), child.blockPosition());
        return groundStand(child, feet -> !world.equals(failedVisits.get(visitAt(child, feet))));
    }
    private Vec3 groundStand(YukkuriEntity child, Predicate<Vec3> allowed) {
        Vec3 closest = null;
        for (var side : Direction.Plane.HORIZONTAL) {
            var at = child.position().relative(side, (animal.getBbWidth()+child.getBbWidth())/2 + .18);
            var feet = SurfaceApproach.restingFloor(animal, at);
            if (feet != null && Math.abs(feet.y-child.getY()) < .5 && allowed.test(feet) && freeStand(feet)
                    && (closest == null || animal.distanceToSqr(feet)<animal.distanceToSqr(closest))) closest=feet;
        }
        return closest;
    }

    private Visit visitAt(YukkuriEntity child, Vec3 feet) {
        return new Visit(child.getUUID(), child.blockPosition().asLong(), BlockPos.containing(feet).asLong());
    }
    private void rememberBlockedVisit(String reason) {
        failedVisits.put(visiting, visitWorld(visitFrom, BlockPos.of(visiting.groundCell())));
        GameplayLog.event(animal, "predator", "ground visit refused child={} reason={} ground={} stand={}",
                visiting.child(), reason, BlockPos.of(visiting.groundCell()), BlockPos.of(visiting.standCell()));
    }
    /** The young this parent has not perceived for its absence expectation (the shared clock of FamilyLife#absenceExpectation) while it is
     *  near its nest, read from its companion memory: where it last perceived it, by sight, contact or the cry of one on the ground. */
    private CompanionMemory.Entry missedYoung() {
        var pad = broodPad();
        if (pad == null || !animal.family().adult() || animal.distanceToSqr(Vec3.atCenterOf(pad)) > 400) return null;
        var memory = animal.component(YukkuriComponents.COMPANION_MEMORY);
        long now = level().getGameTime();
        int wait = animal.family().absenceExpectation();
        for (var e : memory.children()) {
            if (!e.dependent() || !memory.local(e) || e.lastPos() == null || e.age(now) < wait
                    || Long.valueOf(e.lastTick()).equals(swept.get(e.id()))) continue;
            // Rely strictly on companion memory (never live world truth for a child killed or unloaded out of sight).
            return e;
        }
        return null;
    }

    /** Once a second: the cry of a young it cannot see is heard into its companion memory (sight is sampled there on the perception cadence). */
    private void hearYoung() {
        var pad = broodPad();
        if (pad == null || !animal.family().adult()) return;
        for (var child : level().getEntitiesOfClass(YukkuriEntity.class, new AABB(pad).inflate(16, 16, 16),
                young -> young.isAlive() && young.childhood().nestling() && animal.family().caresFor(young) && young.childhood().crying()))
            if (Senses.perceives(animal, child.getEyePosition(), null, Cue.NESTLING_CRY) != null)
                animal.component(YukkuriComponents.COMPANION_MEMORY).heard(child, Cue.NESTLING_CRY, null);
    }

    /** The dry stands round the column where the missed young was last perceived, a few of them, fewer for a body that counts less. */
    private List<Vec3> youngSearchStands(Vec3 seen) {
        var p = animal.life().personality();
        var offsets = FamilyDutyMath.searchSweep(0, 0, animal.getYRot(), 6, FamilyDutyMath.searchWaypoints(p.attachment(), p.selfControl()),
                FamilyDutyMath.searchSpread(p.intelligence()));
        var stands = new ArrayList<Vec3>();
        for (var offset : offsets) {
            var column = BlockPos.containing(seen.x + offset[0], seen.y, seen.z + offset[1]);
            if (!level().hasChunkAt(column)) continue;
            var feet = landingFeet(level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column));
            if (feet != null && canFlyToFeet(feet)) stands.add(feet);
        }
        return stands;
    }

    /** The one cleanup of a search, whatever ended it: what it looked for is not searched for again until it is perceived anew. */
    private void endYoungSearch() {
        if (searching != null) swept.put(searching, searchedAt);
        searching = null;
        youngSweep = List.of();
        sweepIndex = 0;
        sweepLooked = false;
    }

    /** One stand of the sweep at a time: it flies down, calls and looks round once, then the next. A perceived fallen young outranks it (the visit offer). */
    private void searchYoung() {
        if (sweepIndex >= youngSweep.size()) {
            GameplayLog.event(animal, "predator", "young search ended without finding child={}", searching);
            stop(); return;
        }
        var feet = youngSweep.get(sweepIndex);
        if (!freeStand(feet) || !canFlyToFeet(feet)) { sweepIndex++; sweepLooked = false; return; }
        if (landingState(true, SurfaceApproach.at(animal, feet)) != ShelfApproach.Landing.TOUCHDOWN) {
            animal.setPredatorFlying(true);
            flyToFeet(feet, true);
            return;
        }
        animal.setPredatorFlying(false);
        if (!sweepLooked) {
            sweepLooked = true;
            Performances.play(animal, "sad.child_lost", Facts.of("child_lost_call"));
            return;
        }
        if (animal.hasReaction()) return;
        sweepIndex++;
        sweepLooked = false;
    }

    private void visitGroundChild(YukkuriEntity child) {
        var feet = task == Task.VISIT_YOUNG ? visitStand(child) : groundStand(child, at -> true);
        if (feet == null) {
            if (task == Task.VISIT_YOUNG) rememberBlockedVisit("no_supported_stand");
            stop(); return;
        }
        if (task == Task.VISIT_YOUNG) visiting = visitAt(child, feet);
        if (landingState(true,SurfaceApproach.at(animal,feet)) != ShelfApproach.Landing.TOUCHDOWN) {
            flyToFeet(feet,true); return;
        }
        animal.setPredatorFlying(false);
        Motor.face(animal,SurfaceApproach.yaw(feet,child.position()));
        if (carryingPrey()) {
            if (!releasePrey(null)) return;
            GameplayLog.event(animal,"predator","prey delivered beside grounded young child={} feet={}",child.getUUID(),feet);
        } else {
            // It stays beside the young, with its worried face, until the young has calmed (no reaction, its emotion settled, no lick
            // going on or still to come) for CALM_HOLD ticks; only then is the care done and the visit marked as tended (stop).
            if (tending == null) {
                tending = child.getUUID();
                calmTicks = 0;
                GameplayLog.event(animal,"predator","landed beside grounded young child={} feet={}",child.getUUID(),feet);
            }
            SurfaceApproach.halt(animal);
            if (!animal.hasReaction()) Performances.play(animal, "sad.land_beside_child", Facts.of("land_beside_child"));
            calmTicks = calmed(child) && !animal.woundComfort().kinToComfort() ? calmTicks + 1 : 0;
            if (calmTicks >= CALM_HOLD) {
                GameplayLog.event(animal,"predator","tending done child={} calm_for={} elapsed={}",child.getUUID(),calmTicks,ticks);
                stop();
            }
            return;
        }
        stop();
    }

    /** The young shows no reaction, its emotion has settled and no comfort lick is going on with it. */
    private static boolean calmed(YukkuriEntity child) {
        var feeling = child.mind().feeling();
        return !child.hasReaction() && (feeling.kind() == null || feeling.fading()) && !child.woundComfort().receiving();
    }

    /**
     * After the care the parent does not fly off while the comfort lick it gives is still to come or going on, nor while the young
     * has not yet calmed from it (its smile easing to its plain face): it stays near, for at most {@link #STAY_WINDOW} ticks.
     * Once any comfort lick is done, a flightless young that is ready to be carried hands over straight to {@code CARRY_YOUNG},
     * which holds the parent beside the chick through the calm-down and personality beat instead of letting idle stroll wander away.
     */
    private boolean staysNearTended() {
        if (tendedChild == null) return false;
        long now = level().getGameTime();
        if (!(level().getEntity(tendedChild) instanceof YukkuriEntity young)
                || !young.isAlive() || animal.distanceToSqr(young) > 64) { tendedChild = null; return false; }
        if (now - tendedAt < STAY_WINDOW && (animal.woundComfort().active() || animal.woundComfort().kinToComfort())) return true;
        var pad = broodPad();
        if (pad != null && young.childhood().nestling() && young.onGround() && !young.isPassenger()
                && !young.isInWaterOrBubble() && young.getY() < pad.getY() - 2
                && young.predator().reachableHomePerch(pad) == null) {
            tendedChild = null;
            return false;
        }
        if (now - tendedAt < STAY_WINDOW && !calmed(young)) return true;
        tendedChild = null;
        return false;
    }

    /** A passenger with an explicit non-play hold record not yet owned by {@link ParentCarry} (resumes from HOLDS on reload). */
    private YukkuriEntity carriedYoung() {
        for (var passenger : animal.getPassengers())
            if (passenger instanceof YukkuriEntity child && !ParentCarry.isPredatorHold(animal, child)
                    && !ParentCarry.keeps(animal, child) && ParentCarry.hasHoldRecord(animal, child))
                return child;
        return null;
    }

    /** One reachable perch within this fledgling's current flight reserve. */
    private Vec3 reachableHomePerch(BlockPos pad) {
        if (!canSustainFlight() || !hasAirExit() || Task.RETURN.needsLanding(animal.life().energy()) || hold() <= 1) return null;
        var seat = landingFeet(pad);
        if (seat != null && canFlyToFeet(seat)) return wingsTiring(seat) ? null : seat;
        for (var feet : branchStands(pad)) if (canFlyToFeet(feet)) return wingsTiring(feet) ? null : feet;
        return null;
    }

    private boolean needsCareBreak() {
        return animal.woundComfort().active() || animal.woundComfort().kinToComfort() || animal.life().wantsRest();
    }

    private void beginCarryYoung(YukkuriEntity child, Vec3 landing, int delay) {
        carryChild = child;
        carryPauseTicks = delay;
        liftRunning = false;
        destination = landing;
        carryAction = null;
        carryActionOutcome = null;
        task = Task.CARRY_YOUNG;
        ticks = 0;
    }

    private boolean parentHurtForCarry() {
        return animal.body().weak() || animal.body().dying() || animal.hurtTime > 0
                || animal.getHealth() < animal.getMaxHealth() * .5f;
    }

    /** Why the pickup is not admitted now (null when it is), by the same landing and turn sweep the release will use. */
    private String carryProblem(YukkuriEntity child, BlockPos pad) {
        if (parentHurtForCarry()) return "parent_hurt";
        if (Task.CARRY_YOUNG.needsLanding(animal.life().energy())) return "low_energy";
        if (!hasAirExit()) return "no_air_exit";
        String cap = ParentCarry.capacityProblem(animal, child);
        if (cap != null) return cap;
        var landing = nestCarryLanding(pad, child);
        if (landing == null) return "nest_occupied";
        if (!canFlyToFeet(landing)) return "no_flight_route";
        var grip = new Grab(child).grip(animal);
        if (!grip.possible()) return "grab_refused:" + grip.check().detail();
        var stand = grip.check().ok() ? animal.position() : grip.stand();
        if (!grip.check().ok() && !SurfaceApproach.canApproach(animal, stand)) return "no_contact_stand";
        if (!ParentCarry.mouthSeatable(animal, child, stand, SurfaceApproach.yaw(stand, child.position())))
            return "mouth_seat_blocked";
        return null;
    }

    private void logCarryRefused(YukkuriEntity child, BlockPos pad, String reason) {
        GameplayLog.limited(animal, "predator", "carry_young_refused_" + child.getUUID() + "_" + reason, 200,
                "carry young refused child={} reason={} pad={} energy={} health={}/{}",
                child.getUUID(), reason, pad, animal.life().energy(), animal.getHealth(), animal.getMaxHealth());
    }

    private void carryFailed(BlockPos pad, String reason) {
        logCarryRefused(carryChild, pad, reason);
        if (carryChild.getVehicle() == animal) {
            handOffCarriedYoung(carryChild, reason, pad);
            return;
        }
        if (animal.predatorFlying()) { land(); return; }
        carryPauseTicks = 0;
        carryAction = null;
        carryActionOutcome = null;
        if (!carryChild.getUUID().equals(liftTriedFor)) { liftTried.clear(); liftTriedFor = carryChild.getUUID(); }
        liftTried.add(animal.blockPosition().asLong());
        task = Task.GUARD_YOUNG;
        attemptFailed = true;
        ticks = 0;
    }

    /** Hands a held young exclusively to {@link ParentCarry}'s set-down goal and lands off any refused aerie onto ground. */
    private void handOffCarriedYoung(YukkuriEntity child, String reason, BlockPos avoidPad) {
        animal.family().carry().finish(child, reason);
        carryChild = null;
        carryPauseTicks = 0;
        carryAction = null;
        carryActionOutcome = null;
        if (needsSetDownFlight()) landOffNest(avoidPad);
        else stop();
    }

    /** Stays beside a grounded flightless chick while carrying home is refused, and returns to pickup once feasible. */
    private void guardYoung() {
        var pad = broodPad();
        if (pad == null || carryChild == null || !carryChild.isAlive() || carryChild.isPassenger()
                || !carryChild.childhood().nestling() || carryChild.isInWaterOrBubble()
                || carryChild.getY() >= pad.getY() - 2
                || CanopySite.tree(level().getBlockState(carryChild.blockPosition().below()))
                || !animal.family().caresFor(carryChild)) {
            stop();
            return;
        }
        if (carryChild.predator().reachableHomePerch(pad) != null) {
            GameplayLog.limited(animal, "predator", "fallen_can_fly_" + carryChild.getUUID(), 200,
                    "fallen young can fly home; returning child={} pad={}", carryChild.getUUID(), pad);
            stop();
            return;
        }
        boolean onGround = animal.onGround() && !CanopySite.tree(level().getBlockState(animal.blockPosition().below()));
        if (!animal.predatorFlying() && (familyMealDue() || needsCareBreak())) {
            stop();
            return;
        }
        if (animal.predatorFlying() || !onGround || Math.abs(animal.getY() - carryChild.getY()) > 1.5) {
            var feet = groundStand(carryChild, at -> true);
            if (animal.predatorFlying()) {
                if (Task.VISIT_YOUNG.needsLanding(animal.life().energy()) || feet == null) { land(); return; }
                if (landingState(true, SurfaceApproach.at(animal, feet)) == ShelfApproach.Landing.TOUCHDOWN) {
                    animal.setPredatorFlying(false);
                    SurfaceApproach.halt(animal);
                } else flyToFeet(feet, true);
                return;
            }
            if (feet != null && !Task.VISIT_YOUNG.needsLanding(animal.life().energy())
                    && hasAirExit() && canFlyToFeet(feet)) {
                destination = feet;
                ticks = 0;
                beginFlight();
                if (task == Task.GUARD_YOUNG && animal.predatorFlying()) flyToFeet(feet, true);
                return;
            }
            SurfaceApproach.halt(animal);
            animal.getLookControl().setLookAt(carryChild, 20, 20);
            return;
        }
        // A lift refused where she stands stays refused until something changes: she moves to another side of the young and asks again there.
        if (animal.drive().failed(DOMAIN, "lift_young") && carryChild.getUUID().equals(liftTriedFor)) {
            var other = groundStand(carryChild, at -> !liftTried.contains(BlockPos.containing(at).asLong()));
            if (other != null) {
                SurfaceApproach.walkAround(animal, other, carryChild, 1.0);
                animal.getLookControl().setLookAt(carryChild, 20, 20);
                return;
            }
        }
        if (animal.distanceToSqr(carryChild) > 6.25) {
            var feet = groundStand(carryChild, at -> true);
            SurfaceApproach.walkAround(animal, feet != null ? feet : carryChild.position(), carryChild, 1.0);
            animal.getLookControl().setLookAt(carryChild, 20, 20);
            return;
        }
        SurfaceApproach.halt(animal);
        Motor.face(animal, SurfaceApproach.yaw(animal.position(), carryChild.position()));
        animal.getLookControl().setLookAt(carryChild, 20, 20);
    }

    /** A supported stand on the 2x2 aerie admitted by {@link Release#admitsInsideNestAt} (including its turn sweep). */
    private Vec3 nestCarryLanding(BlockPos pad, YukkuriEntity child) {
        if (pad == null || !(level().getBlockEntity(pad) instanceof CareBlockEntity care) || care.kind() != CareBlock.Kind.NEST) return null;
        var candidates = new ArrayList<Vec3>(10);
        var own = nestLanding(care, null);
        if (own != null) candidates.add(own);
        var floor = padFeet(pad);
        candidates.add(floor);
        for (double[] off : new double[][]{{-0.4, -0.4}, {0.4, -0.4}, {-0.4, 0.4}, {0.4, 0.4},
                {-0.4, 0}, {0.4, 0}, {0, -0.4}, {0, 0.4}})
            candidates.add(floor.add(off[0], 0, off[1]));
        for (var stand : candidates) {
            if (!freeStand(stand) || !canDepart(stand)) continue;
            float arrivalYaw = animal.position().subtract(stand).horizontalDistanceSqr() > .25
                    ? SurfaceApproach.yaw(animal.position(), stand) : animal.bodyYaw();
            if (Release.admitsInsideNestAt(animal, child, pad, stand, arrivalYaw)) return stand;
        }
        return null;
    }

    private void carryYoung() {
        var pad = broodPad();
        if (carryAction instanceof Release release) {
            if (release.released()) {
                var bed = pad == null ? null : BedContainer.of(carryChild, pad);
                var occupancy = bed == null ? null : Occupancy.at(bed, carryChild.position(), carryChild.getBbWidth(),
                        SurfaceApproach.supportedGround(carryChild, carryChild.position()));
                GameplayLog.event(animal, "predator", "carry young delivered child={} pad={} childPos={} occupancy={}",
                        carryChild.getUUID(), pad, GameplayLog.at(carryChild.position()),
                        occupancy == null ? "NONE" : occupancy);
                stop();
                return;
            }
            if (carryChild.getVehicle() == animal) carryFailed(pad, "nest_release_blocked:" + carryActionOutcome.label());
            else stop();
            return;
        }
        if (!carryChild.isAlive()) { stop(); return; }
        boolean holding = carryChild.getVehicle() == animal;
        if (parentHurtForCarry()) {
            carryFailed(pad, "parent_hurt");
            return;
        }
        if (!holding) {
            if (animal.predatorFlying()) { land(); return; }
            if (carryChild.isPassenger() || !carryChild.childhood().nestling() || carryChild.isInWaterOrBubble() || pad == null) {
                stop(); return;
            }
            if (carryChild.predator().reachableHomePerch(pad) != null) {
                GameplayLog.event(animal, "predator", "fallen young can fly home; returning child={} pad={}", carryChild.getUUID(), pad);
                stop(); return;
            }
            if (animal.woundComfort().active() || animal.woundComfort().kinToComfort()) { stop(); return; }
            boolean lifting = liftRunning;
            if (!lifting && (!calmed(carryChild) || carryPauseTicks > 0)) {
                SurfaceApproach.halt(animal);
                Motor.face(animal, SurfaceApproach.yaw(animal.position(), carryChild.position()));
                animal.getLookControl().setLookAt(carryChild, 30, 30);
                if (calmed(carryChild) && carryPauseTicks > 0) carryPauseTicks--;
                return;
            }
            if (!lifting && !animal.onGround()) return;
            // The shared lift runs and reads the grip: still lifting, or this try's own failure with the motor's outcome.
            boolean failed = animal.family().carry().liftForFlight(carryChild, carryOwner) == ParentCarry.Step.FAILED;
            liftRunning = !failed && animal.motor().current() instanceof Grab;
            if (failed) carryFailed(pad, lifting ? "grab_failed:" + animal.motor().last().label() : "grab_refused");
            else if (!lifting && animal.motor().current() instanceof Grab grab)
                GameplayLog.event(animal, "predator", "carry young lift started child={} hold={} pad={}",
                        carryChild.getUUID(), grab.hold().key(), pad);
            return;
        }
        // Holding the young in the mouth: finish any remaining Grab lift ticks before takeoff.
        if (animal.motor().current() instanceof Grab) return;
        if (pad == null || !canSustainFlight() || !animal.family().caresFor(carryChild) || !carryChild.childhood().nestling()) {
            handOffCarriedYoung(carryChild, pad == null ? "nest_gone" : !canSustainFlight() ? "cannot_fly" : "care_ended", pad);
            return;
        }
        if (animal.motor().current() instanceof Release rel && rel.child() == carryChild) return;
        if (!standOf(animal.blockPosition()).equals(pad) || !dryLanded()) {
            if (!standOf(BlockPos.containing(destination)).equals(pad) || !freeStand(destination)
                    || animal.onGround() && animal.position().distanceToSqr(destination) < .36) {
                destination = nestCarryLanding(pad, carryChild);
                if (destination == null) { carryFailed(pad, "nest_occupied"); return; }
            }
            if (!animal.predatorFlying()) {
                if (!hasAirExit()) { carryFailed(pad, "no_air_exit"); return; }
                if (!canFlyToFeet(destination)) { carryFailed(pad, "no_flight_route"); return; }
                GameplayLog.event(animal, "predator", "carry young takeoff child={} pad={} landing={} energy={}",
                        carryChild.getUUID(), pad, destination, animal.life().energy());
                beginFlight();
                if (task != Task.CARRY_YOUNG) return;
            }
            flyToFeet(destination, true);
            return;
        }
        if (animal.predatorFlying()) {
            animal.setPredatorFlying(false);
            animal.getNavigation().stop();
            GameplayLog.event(animal, "predator", "carry young landed at nest child={} pad={} feet={}",
                    carryChild.getUUID(), pad, animal.position());
        }
        SurfaceApproach.halt(animal);
        var release = Release.insideNest(carryChild, pad);
        if (animal.motor().run(carryOwner, release)) return;
        if (animal.motor().refusedBusy()) return;
        String why = animal.motor().last() != null ? animal.motor().last().label() : "release_refused";
        carryFailed(pad, "nest_release_blocked:" + why);
    }

    private boolean carryingPrey() { return animal.family().carrying().is(ModItems.REMAINS.get()); }

    private boolean fetchable(RemainsEntity body) {
        return fetchableBody(body) && Senses.sees(animal, body, Cue.Need.FOOD);
    }

    private boolean fetchableBody(RemainsEntity body) {
        var home = broodPad();
        var stage = body.data().getString("Stage");
        var grounded = groundChild();
        return (grounded == null || body.distanceToSqr(grounded) > 1.5) && !(home != null && nest(home).holds(body)) && edibleBody(body)
                && ("baby".equals(stage) || "juvenile".equals(stage))
                && ParentCarry.fitsSingleMouth(animal, body.getBbWidth(), body.getBbHeight() / .65);
    }

    public RemainsEntity careSource(YukkuriEntity child) {
        if (!animal.family().caresFor(child) || !child.family().needsMash()) return null;
        var childStand = standOf(child.blockPosition());
        return level().getEntitiesOfClass(RemainsEntity.class, child.getBoundingBox().inflate(2), body ->
                (standOf(body.blockPosition()).equals(childStand) || groundChild()==child && body.distanceToSqr(child)<1.5)
                        && edibleCorpse(body) && animal.distanceToSqr(body) < 6.25).stream()
                .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
    }

    private boolean familyMealDue() {
        var child = provisionChild();
        return child != null && child.family().needsMash() && child.life().canReceiveCareFood()
                && (!animal.family().carrying().isEmpty() && !carryingPrey() || careSource(child) != null);
    }

    private static Vec3 contactPoint(Vec3 mouth, AABB box) {
        double loY = box.minY + .015;
        return new Vec3(Mth.clamp(mouth.x, box.minX, box.maxX),
                Mth.clamp(mouth.y, loY, Math.max(loY, box.maxY)),
                Mth.clamp(mouth.z, box.minZ, box.maxZ));
    }

    private boolean touchesPoint(Vec3 mouth, Vec3 outward, Vec3 contact) {
        double reach = Math.max(.12 * animal.getScale() * animal.growthScale() + .025, mouthReach());
        if (mouth.distanceToSqr(contact) > reach * reach) return false;
        Vec3 offset = contact.subtract(mouth);
        if (offset.horizontalDistanceSqr() > .0025 && offset.dot(outward) < -.025) return false;
        return ItemContact.clear(animal, mouth, contact);
    }

    public boolean touchesPrey(RemainsEntity body) {
        var mouth = MouthPlacement.position(animal, body.getBoundingBox().maxY);
        return touchesPoint(mouth, MouthPlacement.outward(animal), contactPoint(mouth, body.getBoundingBox()));
    }

    private boolean liftPrey(RemainsEntity body) {
        if (!fetchableBody(body) || !touchesPrey(body) || !animal.component(YukkuriComponents.MOUTH).freeForExternalWork()) return false;
        if (!animal.family().holdCareFood(body.remains())) return false;
        body.discard();
        task = Task.DELIVER; ticks = 0; corpse = null; eatRemains = null;
        refusedDrops.clear(); activeDrop = null; dropTicks = 0;
        GameplayLog.event(animal,"predator","prey lifted remains={} cargo={}",body.getUUID(),animal.family().carrying());
        beginFlight();
        return true;
    }

    /** The release ray resolves the real floor. A refused placement leaves the mouth record intact. */
    public boolean releasePrey(Vec3 offered) {
        var mouth = MouthPlacement.position(animal);
        var at = ItemContact.releaseSurface(animal, offered == null ? mouth : offered.add(0,.1,0));
        if (at == null) return false;
        var data = FillingResource.data(animal.family().carrying());
        float width = RemainsEntity.dimension(data,"Width",.75f);
        float height = RemainsEntity.dimension(data,"Height",.35f);
        var box = EntityDimensions.scalable(width, height).makeBoundingBox(at);
        var lowered = MouthPlacement.position(animal, box.maxY);
        if (offered != null && (!touchesPoint(lowered, MouthPlacement.outward(animal), contactPoint(lowered, box))
                || box.deflate(.001).intersects(animal.getBoundingBox()))
                || !level().getEntities(animal,box.deflate(.001), e -> e instanceof LivingEntity || e instanceof RemainsEntity).isEmpty()) return false;
        boolean released = animal.component(YukkuriComponents.MOUTH).handOne(Purpose.CARE,
                stack -> RemainsEntity.place(level(), at, animal.getYRot(), stack, true));
        if (released) { refusedDrops.clear(); activeDrop = null; dropTicks = 0; }
        return released;
    }

    private boolean canReleaseFrom(Vec3 feet, Vec3 at, float width, float height, Vec3 mouthOffset) {
        if (!freeStand(feet)) return false;
        var surface = ItemContact.releaseSurface(animal, at.add(0, .1, 0), feet.y);
        if (surface == null || Math.abs(surface.y - at.y) > .05) return false;
        var box = EntityDimensions.scalable(width, height).makeBoundingBox(surface);
        if (box.deflate(.001).intersects(bodyAt(feet))
                || !level().getEntities(animal, box.deflate(.001),
                        other -> other instanceof LivingEntity || other instanceof RemainsEntity).isEmpty()) return false;
        var facing = flatUnit(surface.subtract(feet));
        var plannedMouth = feet.add(facing.scale(mouthOffset.horizontalDistance())).add(0, mouthOffset.y, 0);
        return touchesPoint(plannedMouth, facing, contactPoint(plannedMouth, box));
    }

    private void deliver() {
        var child = provisionChild();
        if (!carryingPrey() || child == null || !canSustainFlight()) {
            if (carryingPrey()) releasePrey(null);
            stop(); return;
        }
        if (child == groundChild()) { visitGroundChild(child); return; }
        var pad = broodPad();
        if (pad == null) { stop(); return; }
        var centre = padCentre(pad);
        var padTop = padFeet(pad);
        var data = FillingResource.data(animal.family().carrying());
        float preyWidth = RemainsEntity.dimension(data, "Width", .75f);
        float preyHeight = RemainsEntity.dimension(data, "Height", .35f);
        var mouthOffset = MouthPlacement.position(animal, animal.getY() + preyHeight).subtract(animal.position());
        var entrance = animal.life().homeEntrance(pad);
        var preferred = entrance == null ? null : Direction.getNearest(entrance.x - centre.x, 0, entrance.z - centre.z);
        var sides = new ArrayList<Direction>(4);
        if (preferred != null && preferred.getAxis().isHorizontal()) sides.add(preferred);
        for (var dir : Direction.Plane.HORIZONTAL) if (!sides.contains(dir)) sides.add(dir);

        // Candidate (stand, drop) pairs: prefer outer rim branch stands around all 4 sides of the 2x2 aerie with the
        // prey box fully inside the aerie rim (box near face at 0.99 clears the 3/16 rim wall and never overlaps the
        // carrier), then non-overlapping interior spots on the 2x2 aerie floor itself.
        record DropSpot(DropKey key, Vec3 feet, Vec3 at) {}
        var spots = new ArrayList<DropSpot>();
        double dropDist = Math.max(.20, 1.0 - preyWidth * .5 - .01);
        double standDist = 1.0 + animal.getBbWidth() * .5 + .005;
        double[] outerOffsets = {0, -.40, .40};
        for (var dir : sides) {
            var outward = new Vec3(dir.getStepX(), 0, dir.getStepZ());
            var side = new Vec3(-outward.z, 0, outward.x);
            for (int i = 0; i < outerOffsets.length; i++)
                spots.add(new DropSpot(new DropKey(dir, i, false),
                        centre.add(outward.scale(standDist)).add(side.scale(outerOffsets[i])),
                        padTop.add(outward.scale(dropDist)).add(side.scale(outerOffsets[i]))));
        }
        double innerStand = Math.max(.20, 1.0 - animal.getBbWidth() * .5 - .04);
        double innerDrop = innerStand - (animal.getBbWidth() * .5 + preyWidth * .5 + .02);
        double[] innerOffsets = {0, -.38, .38};
        for (var dir : sides) {
            var outward = new Vec3(dir.getStepX(), 0, dir.getStepZ());
            var side = new Vec3(-outward.z, 0, outward.x);
            for (int i = 0; i < innerOffsets.length; i++) {
                var feet = padTop.add(outward.scale(innerStand)).add(side.scale(innerOffsets[i]));
                var at = padTop.add(outward.scale(innerDrop)).add(side.scale(innerOffsets[i]));
                spots.add(new DropSpot(new DropKey(dir, i, true), feet, at));
            }
        }
        long now = level().getGameTime();
        // Always exhaust every untried candidate before retrying an expired refusal, and retry expired refusals oldest-first
        // so earlier expirations can never starve untried spots or preempt an active fallback.
        var ordered = new ArrayList<DropSpot>(spots.size());
        for (var spot : spots) if (!refusedDrops.containsKey(spot.key())) ordered.add(spot);
        spots.stream().filter(spot -> {
                    Long at = refusedDrops.get(spot.key());
                    return at != null && now - at >= REFUSED_DROP_TICKS;
                })
                .sorted(Comparator.comparingLong(spot -> refusedDrops.get(spot.key())))
                .forEach(ordered::add);
        for (var spot : ordered) {
            var feet = spot.feet();
            var at = spot.at();
            if (!canReleaseFrom(feet, at, preyWidth, preyHeight, mouthOffset)) continue;
            if (!spot.key().equals(activeDrop)) { activeDrop = spot.key(); dropTicks = 0; }
            else if (++dropTicks > 160) {
                refusedDrops.put(spot.key(), now);
                activeDrop = null; dropTicks = 0;
                continue;
            }
            if (landingState(true, SurfaceApproach.at(animal, feet)) != ShelfApproach.Landing.TOUCHDOWN) {
                animal.setPredatorFlying(true); flyToFeet(feet, true); return;
            }
            animal.setPredatorFlying(false);
            if (animal.position().subtract(feet).horizontalDistanceSqr() > .01) {
                Motor.step(animal, feet, .75);
                Motor.face(animal, SurfaceApproach.yaw(animal.position(), at));
                return;
            }
            float wantYaw = SurfaceApproach.yaw(animal.position(), at);
            Motor.face(animal, wantYaw);
            if (Math.abs(Mth.wrapDegrees(wantYaw - animal.bodyYaw())) > 15) return;
            if (releasePrey(at)) {
                GameplayLog.event(animal, "predator", "prey carried to nest child={} pad={} contact={}", child.getUUID(), pad, at);
                stop();
                return;
            }
            refusedDrops.put(spot.key(), now);
            activeDrop = null; dropTicks = 0;
        }
        stop();
    }

    private boolean wildAdult() {
        return animal.family().adult() && animal.status().identity().wild();
    }

    private record Leftover(RemainsEntity body, Vec3 feet) {}
    /** Remains lying on the nest floor that this body could clear off it, and the stand it would clear them from. */
    private Leftover leftoversAt(BlockPos pad) {
        if (pad == null || animal.life().hasUrgentNeed() || !animal.component(YukkuriComponents.MOUTH).freeForExternalWork()
                || Task.CLEAR_PAD.needsLanding(animal.life().energy())) return null;
        // Every body whose box lies over the nest floor, its rim included: what rests on the nest is judged by its box, not its cell.
        for (var body : level().getEntitiesOfClass(RemainsEntity.class, nest(pad).footprint(),
                remains -> remains.onGround() && (remains.stage() > RemainsRot.FRESH || CorpseFood.remaining(remains.data()) <= 0))) {
            for (var outward : Direction.Plane.HORIZONTAL) {
                double contact = (animal.getBbWidth() + body.getBbWidth()) / 2;
                var feet = SurfaceApproach.restingFloor(animal, body.position().relative(outward.getOpposite(), contact + .05));
                if (feet == null || !freeStand(feet) || !ContactGeometry.inMouthReach(animal, feet, body)
                        || !clearDrop(pad, body, feet) || !canDepart(feet, body) || shelfApproach(feet, body) == null) continue;
                return new Leftover(body, feet);
            }
        }
        return null;
    }

    private boolean clearDrop(BlockPos pad, RemainsEntity body, Vec3 stand) {
        var away = body.position().subtract(stand).multiply(1, 0, 1).normalize();
        var offset = body.position().subtract(padCentre(pad));
        double edge = 1 + body.getBbWidth() / 2;
        double travel = away.x != 0 ? (Math.copySign(edge, away.x) - offset.x) / away.x
                : (Math.copySign(edge, away.z) - offset.z) / away.z;
        var step = away.scale(travel + SurfaceApproach.ARRIVAL);
        var box = body.getBoundingBox();
        var swept = box.expandTowards(step);
        var drop = BlockPos.containing(body.position().add(step));
        int ground = CanopySite.groundY(level(), drop);
        return Entity.collideBoundingBox(body, step, box, level(), List.of()).distanceToSqr(step) < 1e-8
                && level().noCollision(body, box.move(step).expandTowards(0, ground - body.getY(), 0))
                && level().getEntities(body, swept, other -> other != animal
                        && (other instanceof LivingEntity || other instanceof RemainsEntity)).isEmpty();
    }

    /** How far the remains must still slide along {@code away} before their box has left the nest floor; zero once it has. The
     *  drive-off's own progress metric, so a push that stops gaining on the edge ends visibly (BodyDriver watchdog). */
    private static double leftOnNest(CareBlockEntity nest, Entity body, Vec3 away) {
        if (!nest.holds(body)) return 0;
        var floor = nest.footprint();
        var box = body.getBoundingBox();
        return Math.max(0, away.x) * (floor.maxX - box.minX) + Math.max(0, -away.x) * (box.maxX - floor.minX)
                + Math.max(0, away.z) * (floor.maxZ - box.minZ) + Math.max(0, -away.z) * (box.maxZ - floor.minZ);
    }

    private void clearPad() {
        var pad = broodPad();
        if (pad == null || !corpse.isAlive()) { stop(); return; }
        var nest = nest(pad);
        if (clearingPad != null) {
            if (corpse.getY() < pad.getY()) {
                GameplayLog.event(animal, "predator", "leftovers pushed off pad={} remains={} feet={}",
                        pad, corpse.getUUID(), corpse.position());
                stop();
            } else if (animal.motor().current() != clearingPad && corpse.onGround()
                    && corpse.getDeltaMovement().horizontalDistanceSqr() < 1e-4) {
                // The drive-off has ended (its outcome is the [action] end line) and the remains came to rest without falling.
                GameplayLog.event(animal, "predator", "leftovers push ended pad={} remains={} at={} on_nest={}",
                        pad, corpse.getUUID(), corpse.position(), nest.holds(corpse));
                stop();
            }
            return;
        }
        if (!corpse.onGround() || !nest.holds(corpse) || !freeStand(destination)
                || !ContactGeometry.inMouthReach(animal, destination, corpse) || !clearDrop(pad, corpse, destination)) {
            GameplayLog.limited(animal, "predator", "pad_clear_refused", 100,
                    "leftovers refused on_ground={} on_nest={} stand_free={} reach={} drop_clear={} pad={} stand={}", () -> new Object[]{
                            corpse.onGround(), nest.holds(corpse), freeStand(destination),
                            ContactGeometry.inMouthReach(animal, destination, corpse), clearDrop(pad, corpse, destination), pad, destination});
            stop(); return;
        }
        if (landingState(true, SurfaceApproach.at(animal, destination)) != ShelfApproach.Landing.TOUCHDOWN) {
            if (shelfApproach(destination) != null) flyToFeet(destination, true);
            else {
                GameplayLog.limited(animal, "predator", "pad_drop_route", 200,
                        "leftovers refused reason=no_clear_shelf_route pad={} stand={}", pad, destination);
                stop();
            }
            return;
        }
        animal.setPredatorFlying(false);
        SurfaceApproach.halt(animal);
        float yaw = SurfaceApproach.yaw(animal.position(), corpse.position());
        SurfaceApproach.face(animal, yaw);
        if (Math.abs(Mth.wrapDegrees(yaw - animal.bodyYaw())) > 15) return;
        // One drive-off from the stand chosen for a clear drop: one clip slides the remains about a block, the aerie is two blocks
        // across, so the push walks after them and shoves again until their box has left the floor (Push drive-off).
        var away = corpse.position().subtract(destination).multiply(1, 0, 1).normalize();
        var body = corpse;
        var push = new Push(body, () -> leftOnNest(nest, body, away));
        if (animal.motor().run(this, push)) clearingPad = push;
        else stop();
    }

    private boolean inTerritory(BlockPos pad, Vec3 position) {
        var offset = position.subtract(padCentre(pad));
        return ThreatPass.inZone(offset.x, offset.z);
    }

    private static boolean inTerritoryNorthWest(BlockPos northWest, Vec3 position) {
        var offset = position.subtract(LargeNestBlock.centreOf(northWest));
        return ThreatPass.inZone(offset.x, offset.z);
    }

    private boolean territoryIntruder(BlockPos pad, LivingEntity target) {
        if (target == animal || !target.isAlive() || target.isSpectator() || target.getY() < pad.getY() - 3) return false;
        if (target instanceof Player player) return player.distanceToSqr(padCentre(pad)) <= 25;
        var other = (YukkuriEntity) target;
        return EcologyRoutines.predator(other) && inTerritory(pad, other.position()) && !other.isPassenger()
                && !Bonds.careOrMate(animal, other) && !Bonds.biological(animal, other);
    }

    private void screech(LivingEntity target) {
        screech(target, "territory");
    }

    private void screech(LivingEntity target, String kind) {
        Performances.play(animal, "anger.predator_screech", Facts.of(Behaviors.PREDATOR_SCREECH));
        animal.getLookControl().setLookAt(target, 30, 30);
        GameplayLog.event(animal, "predator", "{} screech target={} boldness={}",
                kind, target.getUUID(), animal.life().personality().boldness());
    }

    /** The warning and yielding screech hold the beat they always had (the authored threat-display length), played with the wings and the stare, never the puff. */
    private static int screechTicks() { return YukkuriAction.PUFF.durationTicks(); }

    private void warnIntruder() {
        var pad = broodPad();
        var target = territoryTarget;
        if (pad == null || !animal.onGround() || !territoryIntruder(pad, target)) { stop(); return; }
        SurfaceApproach.halt(animal);
        SurfaceApproach.face(animal, SurfaceApproach.yaw(animal.position(), target.position()));
        animal.getLookControl().setLookAt(target, 30, 30);
        if (ticks < screechTicks()) return;
        boolean airExit = hasAirExit();
        if (Task.THREAT_APPROACH.needsLanding(animal.life().energy()) || !airExit
                || target instanceof Player && animal.life().personality().boldness() < 50 && provisionChild() == null) {
            GameplayLog.event(animal, "predator", "territory warn stopped target={} airExit={} energy={}",
                    target.getUUID(), airExit, animal.life().energy());
            if (!airExit) warnedIntruder = null;
            stop(); return;
        }
        phase(Task.THREAT_APPROACH);
        ticks = 0;
        destination = target.position();
        beginFlight();
    }

    private void threatPass() {
        var pad = broodPad();
        var target = territoryTarget;
        if (pad == null || !territoryIntruder(pad, target)) { land(); return; }
        var top = target.getBoundingBox().maxY;
        var pullUp = new Vec3(target.getX(), ThreatPass.pullUpY(top), target.getZ());
        animal.getLookControl().setLookAt(target, 30, 30);
        if (task == Task.THREAT_APPROACH) {
            if (ThreatPass.canDescend(animal.getY(), top) && animal.distanceToSqr(pullUp) < 36
                    && flightSweepClear(animal.position(), pullUp)) phase(Task.THREAT_DIVE);
            else { fly(pullUp.add(0, SWOOP_HEIGHT - 1.5, 0), 1.2); return; }
        }
        if (!flightSweepClear(animal.position(), pullUp)) { land(); return; }
        if (animal.distanceToSqr(pullUp) < .09) {
            GameplayLog.event(animal, "predator", "territory pull-up target={} feet={} target_top={}",
                    target.getUUID(), animal.position(), top);
            if (target instanceof YukkuriEntity intruder) intruder.predator().yieldTerritory(animal, pad);
            land();
        } else if (ThreatPass.canDescend(animal.getY(), top)) directFlight(pullUp, 1);
        else land();
    }

    private void yieldTerritory(YukkuriEntity resident, BlockPos pad) {
        if (drivenFrom != null || !ready() || !canSustainFlight() || animal.childhood().nestling() || !hasAirExit()) return;
        boolean alreadyActive = active();
        interruptFounding();
        drivenFrom = pad;
        avoidTerritoryUntil = level().getGameTime() + 24000;
        territoryTarget = resident;
        task = Task.YIELD_TERRITORY;
        if (alreadyActive) start();
    }

    private void leaveTerritory() {
        land();
        beginFlight();
    }

    /** Loaded claimed nests supply their zones. The deadline is the intruder's only lasting avoidance state. */
    List<BlockPos> foreignTerritories(BlockPos centre, int radius) {
        if (level().getGameTime() >= avoidTerritoryUntil) return List.of();
        int reach = radius + ThreatPass.ZONE_RADIUS;
        var ids = FamilyData.get(level());
        var owner = animal.getUUID();
        var mate = animal.family().partner();
        var zones = new ArrayList<BlockPos>();
        for (int z = (centre.getZ() - reach) >> 4; z <= (centre.getZ() + reach) >> 4; z++) {
            for (int x = (centre.getX() - reach) >> 4; x <= (centre.getX() + reach) >> 4; x++) {
                var chunk = level().getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var cell : chunk.getBlockEntitiesPos()) {
                    var cellState = chunk.getBlockState(cell);
                    if (!cellState.is(ModBlocks.PREDATOR_NEST.get())
                            || !(chunk.getBlockEntity(cell) instanceof CareBlockEntity nest) || nest.owns(owner)) continue;
                    if (nest.residentIds().stream().anyMatch(id -> !id.equals(mate)
                            && !ids.related(owner, id) && !ids.socialKin(owner, id)))
                        zones.add(LargeNestBlock.northWest(cellState, cell));
                }
            }
        }
        return zones;
    }

    static boolean outsideTerritories(List<BlockPos> zones, Vec3 feet) {
        return zones.stream().noneMatch(northWest -> inTerritoryNorthWest(northWest, feet));
    }

    public Predicate<BlockPos> quietSites(BlockPos centre, int radius) {
        var zones = foreignTerritories(centre, radius);
        return pos -> outsideTerritories(zones, Vec3.atBottomCenterOf(pos));
    }

    /** Night or rain, and: homeless, or the shared aerie has no room left for this one tonight. */
    private boolean needsRoost(BlockPos home) {
        if (!roostTime()) return false;
        if (home == null || animal.life().naturalHome()) return true;
        return !hasNestSeat();
    }

    private boolean hasNestSeat() {
        var care = FamilyNest.care(animal);
        return care != null && FamilyNest.restPosition(animal, care) != null;
    }

    /** A resident away from its nest that would find room there finds no landing (nestLanding) while a nestmate on the floor is
     *  still awake: the floor is only covered for now (the young lie down when they go to sleep), so it waits on a
     *  branch beside the nest (perch) and flies home the moment the floor has room, instead of giving its night to another plan.
     *  Once every body on the floor sleeps and it still has no room, waiting changes nothing and it is over. */
    private boolean waitsForRoom(BlockPos home) {
        var care = FamilyNest.care(animal);
        if (home == null || !hasNestSeat() || atHome(home) || landingFeet(home) != null) return false;
        return !level().getEntitiesOfClass(YukkuriEntity.class, care.footprint(),
                body -> body != animal && body.isAlive() && !body.life().isSleeping()).isEmpty();
    }

    private void perch() {
        var pos = BlockPos.containing(destination);
        var admission = landingState(CanopySite.tree(level().getBlockState(pos.below())) && destination.equals(landingFeet(pos)),
                SurfaceApproach.at(animal, destination));
        if (admission == ShelfApproach.Landing.REPICK) { stop(); return; }
        if (watchTicks == 0) {
            if (admission != ShelfApproach.Landing.TOUCHDOWN) {
                if (ticks > OTHER_TASK_LIMIT) stop(); else flyToFeet(destination, true);
                return;
            }
            animal.setPredatorFlying(false);
            animal.getNavigation().stop();
            previousPerch = lastPerch;
            lastPerch = pos.asLong();
            watchTicks = roofTactic == RoofTactic.WAIT_PERCH
                    ? PredatorHuntChoice.waitPerchTicks(animal.life().personality().selfControl(),
                            PredatorHuntChoice.hungerShare(animal.life().nutrition(), huntLine()), animal.life().energy())
                    : recoveringFromBlow ? (int) Math.max(120, breakOffUntil - level().getGameTime())
                    : 600 + (int)(1200 * animal.life().personality().temperament().patient());
            GameplayLog.event(animal, "predator", "perch begin stand={} shade={} watch_ticks={} roof_wait={} recover={}",
                    pos, animal.life().covered(pos), watchTicks, roofTactic == RoofTactic.WAIT_PERCH, recoveringFromBlow);
            if (recoveringFromBlow && lickTicks > 0) {
                blowLicked = true;
                GameplayLog.event(animal, "predator", "wound lick begun on=perch ticks={} health={}/{} wound={}",
                        lickTicks, animal.getHealth(), animal.getMaxHealth(), animal.body().condition().wound());
            }
        }
        if (admission != ShelfApproach.Landing.TOUCHDOWN) { stop(); return; }
        if (lickTicks > 0 && --lickTicks == 0)
            GameplayLog.event(animal, "predator", "wound lick ended on=perch health={}/{}", animal.getHealth(), animal.getMaxHealth());
        boolean dark = roostTime();
        var home = animal.life().homeStand();
        if (roofTactic == RoofTactic.WAIT_PERCH && roofProbe != null) {
            if (dark || !hungry() || order() == Order.RETURN || spent() || level().getGameTime() >= searchUntil) {
                clearRoofState();
                boolean sleep = dark && needsRoost(home) && animal.life().covered(pos) && animal.life().canFatigueRest() && animal.life().mayLieDown();
                stop();
                if (sleep) animal.life().roost();
                return;
            }
            var look = roofProbe.outside() != null ? roofProbe.outside() : roofProbe.spot();
            animal.getLookControl().setLookAt(look.x, look.y + .4, look.z, 30, 30);
            if (ticks % 10 == 0) {
                var emerged = level().getEntitiesOfClass(YukkuriEntity.class, new AABB(BlockPos.containing(look)).inflate(8, 3, 8),
                        y -> mayHunt(y) && seesPrey(y)).stream().min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
                if (emerged != null) {
                    prey = emerged;
                    searchSpot = searchAway = null;
                    clearRoofState();
                    task = Task.TAKEOFF;
                    GameplayLog.event(animal, "predator", "roof wait spotted prey target={}", emerged.getUUID());
                    start();
                    return;
                }
            }
            if (--watchTicks <= 0) nextRoofTactic("wait_timeout", Reason.NO_PROGRESS);
            return;
        }
        boolean waiting = dark && waitsForRoom(home);
        if (dark) {
            if (waiting) {
                // It keeps watch on its nest from here; the moment its seat is free it flies home (below).
                var centre = FamilyNest.care(animal).centre();
                animal.getLookControl().setLookAt(centre.x, centre.y, centre.z);
                GameplayLog.limited(animal, "predator", "return_wait", 200,
                        "return home waits beside nest reason=no_free_landing home={} perch={}", home, pos);
                return;
            }
            boolean sleep = needsRoost(home) && animal.life().covered(pos) && animal.life().canFatigueRest() && animal.life().mayLieDown();
            stop();
            if (sleep) animal.life().roost();
            return;
        }
        if (ticks % 40 == 1) {
            double angle = animal.getRandom().nextDouble() * 2 * Math.PI;
            animal.getLookControl().setLookAt(animal.getX() + 12 * Math.cos(angle), animal.getY() - 4,
                    animal.getZ() + 12 * Math.sin(angle));
        }
        if (--watchTicks == 0) stop();
    }
    /** A prey that will fight back is harder than one that only runs: the score of one with a stick is worth ~eight blocks. */
    boolean fightsBack(YukkuriEntity target) {
        return target.myon().hasKanroken() && CombatCourage.willing(target);
    }
    private boolean edibleDropItem(ItemEntity item) {
        return item.isAlive() && !item.hasPickUpDelay()
                && item.getItem().is(ModItems.REMAINS.get()) && edibleCorpseData(FillingResource.data(item.getItem()));
    }
    private boolean edibleDrop(ItemEntity item) {
        return edibleDropItem(item) && Senses.sees(animal, item, Cue.Need.FOOD);
    }
    private boolean edibleBody(RemainsEntity remains) {
        return remains.isAlive() && !remains.isRemoved() && edibleCorpseData(remains.data());
    }
    private boolean edibleCorpse(RemainsEntity remains) {
        return edibleBody(remains) && Senses.sees(animal, remains, Cue.Need.FOOD);
    }
    private boolean edibleCorpseData(CompoundTag data) {
        // Only fresh prey: hunger does not make a predator eat stale, rotten or spoiled bodies, nor a predator's own dead.
        if (CorpseFood.remaining(data) <= 0 || data.getBoolean("FoodFoul") || RemainsRot.stage(data) > RemainsRot.FRESH
                || RemainsRot.predator(data)) return false;
        if (obedient() && data.getBoolean("Kept")) return false;
        return !data.hasUUID("Identity") || !Bonds.corpseKin(animal,
                data.getUUID("Identity"), data.hasUUID("Partner") ? data.getUUID("Partner") : null);
    }
    private void start() {
        if (task != Task.CLEAR_PAD) endPadPush();
        if (task != Task.PROWL && task != Task.LAND && task != Task.SEARCH_PREY
                && !(task == Task.PERCH && roofTactic == RoofTactic.WAIT_PERCH)) {
            searchSpot = searchAway = null;
            roofTactic = null; roofProbe = null;
        }
        if (task != Task.SEARCH_PREY) { searchSweep = List.of(); searchIndex = 0; searchLegTicks = 0; }
        ticks = 0; pass = Pass.APPROACH; passTicks = 0; lastHit = -SWOOP_GAP; lastScreech = -SCREECH_GAP; hits = 0; missedStoops = 0; preyEvidence.clear();
        nearestYet = Double.MAX_VALUE;
        stallTicks = 0; stallBestDist = Double.MAX_VALUE; stallGoal = null;
        returnDiverted = false;
        if (task == Task.LAND) landTicks = 0;
        play.reset();
        stoopHeading = null;
        if (task != Task.EAT) restTicks = 0; // a meal begun while choosing keeps its clock
        if (task != Task.LAND) pendingRest = 0;
        contactHold = false; withdrawGoal = null; flightGoal = null; lastFlightGoal = null;
        if (task == Task.TAKEOFF && prey != null && !retaliation) { aim(prey); play.intendPlay(); }
        animal.life().interrupt(); animal.social().stop(); animal.groupInteraction().stop(); animal.playLife().stop();
        if (task == Task.FLAP) { animal.getNavigation().stop(); return; }
        if (task == Task.WARN) {
            watchTicks = 0;
            animal.getNavigation().stop();
            warnedIntruder = territoryTarget;
            screech(territoryTarget);
            return;
        }
        if (task == Task.YIELD_TERRITORY) {
            var resident = (YukkuriEntity) territoryTarget;
            if (animal.onGround() && animal.life().personality().boldness() > resident.life().personality().boldness()) {
                SurfaceApproach.halt(animal);
                screech(resident);
            } else leaveTerritory();
            return;
        }
        if (task == Task.BRANCH_HOP) {
            if (!animal.childhood().hopTo(destination)) stop();
            return;
        }
        if (task == Task.FOUND) {
            cancelNestSearch();
            if (!nestBuild.start()) { stop(); return; }
        }
        GameplayLog.event(animal,"predator","activity started; task={} prey={} food={} corpse={} retaliation={} nutrition={} energy={} destination={}",
                task,prey==null?"none":prey.getUUID(),food==null?"none":food.getUUID(),corpse==null?"none":corpse.getUUID(),
                retaliation,animal.life().nutrition(),animal.life().energy(),destination);
        if (task == Task.SCAVENGE && animal.childhood().nestling()) return;
        if (task == Task.CLEAR_PAD && dryLanded() && SurfaceApproach.at(animal, destination)) return;
        if (task != Task.FOUND && task != Task.EAT && task != Task.PROWL && task != Task.CARRY_YOUNG && task != Task.GUARD_YOUNG
                && (task != Task.SCAVENGE || CanopySite.tree(level().getBlockState(animal.blockPosition().below()))
                || (corpse != null ? corpse.getY() : food.getY()) > animal.getY() + 1))
            beginFlight();
        if (task == Task.FIRST_FLIGHT) planFirstFlightCircuit();
    }

    /** No perch is free: the fledgling has flown, so it comes down on its own wings to the ground instead of stopping in the air. */
    private void flutterDown() {
        animal.childhood().fledged();
        GameplayLog.event(animal, "childhood", "first flight outcome=fluttered feet={} energy={}", animal.position(), animal.life().energy());
        land();
    }

    /** A first flight is one circuit of the aerie: its ring grows with the fledgling's flight capability, and every leg is
     *  checked against the real air before it is flown, so a branch or crown of leaves simply drops that ring point. */
    private void planFirstFlightCircuit() {
        var pad = familyPad();
        Vec3 centre = pad == null ? animal.position() : padFeet(pad);
        Vec3 heading = takeoffExit != null ? takeoffExit : destination != null ? destination : centre.add(0, 0, 1);
        double capability = BodyAbility.flightCapability(animal);
        firstFlightCircuit = PredatorFlight.firstFlightCircuit(Floor.vec(centre), Floor.vec(heading), capability)
                .stream().map(Floor::point).toList();
        firstFlightLeg = 0;
        firstFlightLegTicks = 0;
        wingsTired = false;
        wingStrain = animal.getRandom().nextDouble();
        GameplayLog.event(animal, "childhood", "first flight circuit waypoints={} radius={} capability={} practice={} strain={} cost={}",
                firstFlightCircuit.size(), PredatorFlight.firstFlightRadius(capability), capability, animal.childhood().wingPractice(),
                wingStrain, PredatorFlight.wingCost(animal.childhood().wingPractice(), wingStrain));
    }

    /** The next ring point this wing can actually fly to; null once the circuit is done and only the landing call remains. */
    private Vec3 nextFirstFlightWaypoint() {
        while (firstFlightCircuit != null && firstFlightLeg < firstFlightCircuit.size()) {
            Vec3 waypoint = firstFlightCircuit.get(firstFlightLeg);
            if (animal.position().distanceToSqr(waypoint) <= FIRST_FLIGHT_REACH_SQR) {
                GameplayLog.event(animal, "childhood", "first flight leg={}/{} feet={}",
                        firstFlightLeg + 1, firstFlightCircuit.size(), animal.position());
                firstFlightLeg++;
                firstFlightLegTicks = 0;
                continue;
            }
            if (!blockSweepClear(waypoint, waypoint) || firstFlightLegTicks > 140) {
                firstFlightLeg++;
                firstFlightLegTicks = 0;
                continue;
            }
            firstFlightLegTicks++;
            return waypoint;
        }
        return null;
    }

    private void beginFlight() {
        if (!animal.predatorFlying() && animal.isLeashed()) {
            GameplayLog.limited(animal, "predator", "takeoff_leashed", 200, "takeoff refused reason=leashed");
            stop(); return;
        }
        var feet = animal.position();
        var pos = BlockPos.containing(feet);
        if (!animal.predatorFlying() && animal.onGround() && (needsSideExit(pos) || task == Task.FIRST_FLIGHT)
                && (destination == null || !SurfaceApproach.at(animal, destination))) {
            takeoffExit = sideExit(pos, feet, prey != null ? prey.position() : destination, flightContact());
            if (takeoffExit == null) {
                GameplayLog.limited(animal, "predator", "takeoff_enclosed", 200, "takeoff refused reason=no_open_side stand={}", pos);
                if (task == Task.VISIT_YOUNG) rememberBlockedVisit("no_open_side");
                if (task == Task.CARRY_YOUNG) { carryFailed(broodPad(), "no_open_side"); return; }
                stop(); return;
            }
        }
        animal.setPredatorFlying(true);
    }

    private boolean needsSideExit(BlockPos pos) {
        return animal.life().covered(pos) && (level().getBlockState(pos).is(ModBlocks.PREDATOR_NEST.get())
                || CanopySite.tree(level().getBlockState(pos.below())));
    }

    boolean canDepart(Vec3 feet) {
        return canDepart(feet, flightContact());
    }

    private boolean canDepart(Vec3 feet, Entity contact) {
        var pos = BlockPos.containing(feet);
        return !needsSideExit(pos) || sideExit(pos, feet, null, contact) != null;
    }

    private BlockPos nestCellAt(BlockPos pos, Vec3 feet) {
        if (level().getBlockState(pos).getBlock() instanceof LargeNestBlock) return pos;
        double half = Math.max(0, animal.getBbWidth() * .5 - 1e-3);
        for (var cell : BlockPos.betweenClosed(
                BlockPos.containing(feet.x - half, pos.getY(), feet.z - half),
                BlockPos.containing(feet.x + half, pos.getY(), feet.z + half))) {
            if (level().getBlockState(cell).getBlock() instanceof LargeNestBlock) return cell.immutable();
        }
        return pos;
    }

    private Vec3 sideExit(BlockPos pos, Vec3 feet, Vec3 toward, Entity contact) {
        // A body resting across a 2x2 aerie rim can have its centre fractionally outside the nest cell; measure from the straddled nest.
        var cellPos = nestCellAt(pos, feet);
        var cell = level().getBlockState(cellPos);
        var entrance = cell.is(ModBlocks.PREDATOR_NEST.get()) ? animal.life().homeEntrance(cellPos) : null;
        var aim = entrance == null ? toward : entrance;
        var directions = new ArrayList<Vec3>();
        for (var side : Direction.Plane.HORIZONTAL) directions.add(new Vec3(side.getStepX(), 0, side.getStepZ()));
        if (aim != null) directions.sort(Comparator.comparingDouble(dir -> feet.add(dir).distanceToSqr(aim)));
        for (var dir : directions) {
            // Measure the clear leg from the entrance (or the branch edge), beyond the overhanging leaf.
            // The aerie is two cells across: its edge lies a full block from its own centre, not half a block from this cell's.
            double edge = cell.getBlock() instanceof LargeNestBlock
                    ? 1 + LargeNestBlock.centreOf(LargeNestBlock.origin(cell, cellPos)).subtract(feet).dot(dir)
                    : .5 + Vec3.atBottomCenterOf(cellPos).subtract(feet).dot(dir);
            if (entrance != null) edge = Math.max(edge, entrance.subtract(feet).dot(dir));
            var exit = feet.add(dir.scale(edge + 1.5));
            if (flightSweepClear(feet, exit, contact) && flightSweepClear(exit, exit.add(0, 1.2, 0), contact)) return exit;
        }
        return null;
    }
    void fly(Vec3 goal, double speed) { fly(goal, speed, 64); }

    private Vec3 shelfApproach(Vec3 feet) {
        return shelfApproach(feet, flightContact());
    }

    private Vec3 shelfApproach(Vec3 feet, Entity contact) {
        if (animal.distanceToSqr(feet) > 64) return null;
        var leg = ShelfApproach.next(Floor.vec(animal.position()), Floor.vec(feet),
                (a, b) -> flightSweepClear(Floor.point(a), Floor.point(b), contact));
        return leg == null ? null : Floor.point(leg);
    }

    /** Final descent uses the same route and supported feet the founder checked. */
    boolean landForBuild(Vec3 feet) {
        var admission = landingState(freeStand(feet), SurfaceApproach.at(animal, feet));
        if (admission == ShelfApproach.Landing.REPICK) { nestBuild.failed("stand_obstructed", Reason.NO_ROOM); return false; }
        if (admission == ShelfApproach.Landing.TOUCHDOWN) {
            animal.setPredatorFlying(false);
            return true;
        }
        animal.setPredatorFlying(true);
        flyToFeet(feet, true);
        return false;
    }

    /** Fixed waypoints share their admission route. Only landing presses down on the final clear leg. */
    void flyToFeet(Vec3 feet, boolean landing) {
        if (recoveringFlight() && animal.isInWaterOrBubble()) { fly(feet, .85, 0); return; }
        var leg = shelfApproach(feet);
        if (leg == null) {
            fly(feet, .85, 0);
        } else {
            boolean descend = landing && leg.equals(feet) && animal.position().subtract(feet).horizontalDistanceSqr() < .16
                    && Math.abs(animal.getY() - feet.y) < .3;
            directFlight(descend ? feet.add(0, -.08, 0) : leg, .85);
        }
    }
    /** A clear line within directRange squared is flown straight instead of by path nodes. */
    private void fly(Vec3 goal, double speed, double directRange) {
        if (!level().hasChunkAt(BlockPos.containing(goal))) { flightBlocked(); return; }
        if (recoveringFlight() && animal.isInWaterOrBubble()) {
            // First lift the actual body clear. A diagonal path to a bank can scrape the water all the way there.
            Vec3 rise = animal.position().add(0, Math.max(.6, flightFloor(animal.position()) - animal.getY() + .35), 0);
            if (blockSweepClear(animal.position(), rise)) directFlight(rise, .85);
            else GameplayLog.limited(animal, "predator", "water_exit_blocked", 100,
                    "water exit blocked reason=ceiling feet={} wanted={} energy={}", animal.position(), rise, animal.life().energy());
            return;
        }
        // Path nodes end at block centers. Finish the last approach at the moving target's
        // exact position, otherwise the animal circles just outside bite or landing range.
        if (animal.distanceToSqr(goal) < directRange && flightSweepClear(animal.position(), goal)) {
            directFlight(goal, speed);
            return;
        }
        boolean needPath = animal.getNavigation().isDone() || lastFlightGoal == null || lastFlightPathTask != task
                || goal.distanceToSqr(lastFlightGoal) > 16.0 || animal.tickCount - lastFlightPathTick >= 80;
        if (needPath) {
            Vec3 pathGoal = flightPathGoal(goal);
            if (followFlightPath(pathGoal, speed)) {
                lastFlightGoal = goal;
                lastFlightPathTask = task;
                lastFlightPathTick = animal.tickCount;
            } else {
                lastFlightGoal = null;
                GameplayLog.limited(animal,"predator","path_refused",200,"flight path refused; task={} prey={} destination={} elapsed={}",
                        task,prey==null?"none":prey.getUUID(),goal,ticks);
                if ((task == Task.LAND || task == Task.RETURN) && landingStand != null && destination != null
                        && goal.distanceToSqr(destination) < .0004) {
                    refuseStand(landingStand);
                    GameplayLog.event(animal, "predator", "landing stand refused; stand={} feet={} refused={}",
                            landingStand, destination, refusedStands.size());
                    destination = null;
                    nextLandingSearch = 0;
                }
                if (task == Task.FOUND || (task == Task.DELIVER ? dropTicks > 40 : ticks > 60)) flightBlocked();
            }
        }
    }
    private void refuseStand(BlockPos stand) {
        if (stand != null) refusedStands.add(standOf(stand));
    }
    private boolean followFlightPath(Vec3 goal, double speed) {
        var navigation = animal.getNavigation();
        if (task != Task.FOUND) return navigation.moveTo(goal.x, goal.y, goal.z, speed);
        // A founder needs the actual survey point or supported stand. A partial path cannot complete that leg.
        var path = navigation.createPath(BlockPos.containing(goal), 0);
        return path != null && path.canReach() && navigation.moveTo(path, speed);
    }
    private void flightBlocked() {
        if (task == Task.FOUND) nestBuild.failed("no_flight_route", Reason.NO_PATH);
        else if (task == Task.FIRST_FLIGHT) {
            if (firstFlightCircuit != null && firstFlightLeg < firstFlightCircuit.size()) {
                firstFlightLeg++;
                firstFlightLegTicks = 0;
            } else stop();
        }
        else if (task == Task.DELIVER && activeDrop != null) {
            refusedDrops.put(activeDrop, level().getGameTime());
            activeDrop = null;
            dropTicks = 0;
            animal.getNavigation().stop();
        }
        else if (task == Task.SEARCH_PREY && roofTactic == RoofTactic.FLY_IN) {
            nextRoofTactic("no_flight_route", Reason.NO_PATH);
        }
        // A pursuit keeps its pass: a leg the flight cannot route (a climb point inside the canopy, a pull-away behind
        // leaves) changes the stoop, and only the pass limits, the lost-prey clock or its rest line end the hunt.
        else if (!task.pursuit()) {
            if (task == Task.VISIT_YOUNG) rememberBlockedVisit("no_flight_route");
            if (task == Task.CARRY_YOUNG) carryFailed(broodPad(), "no_flight_route");
            else land();
        }
    }
    void directFlight(Vec3 goal, double speed) {
        animal.getNavigation().stop();
        lastFlightGoal = null;
        flightGoal = goal; flightSpeed = speed; flightGoalTick = animal.tickCount;
        animal.getMoveControl().setWantedPosition(goal.x, goal.y, goal.z, speed);
    }
    /** Fly directly to {@code goal} while holding body yaw on {@code lookTarget} through the shared FlightMoveControl. */
    void directFlightFacing(Vec3 goal, double speed, Entity lookTarget) {
        directFlight(goal, speed);
        holdFacing(lookTarget);
    }
    /** Keep the body's yaw (and gaze) on {@code lookTarget} through this tick's flight step. */
    private void holdFacing(Entity lookTarget) {
        if (lookTarget == null) return;
        animal.getLookControl().setLookAt(lookTarget, 30, 30);
        Vec3 toward = lookTarget.position().subtract(animal.position()).multiply(1, 0, 1);
        double under = io.github.longshou.mcyukkuri.motor.FlightMoveControl.UNDER;
        if (toward.lengthSqr() > under * under) Motor.flyFacing(animal, SurfaceApproach.yaw(animal.position(), lookTarget.position()));
        else Motor.flyFacing(animal, animal.getYRot());
    }
    /** Null leaves path-node flight to vanilla. A direct command steers inertia instead of adding vanilla's forward thrust twice. */
    public Vec3 flightStep(Vec3 inertia) {
        if (flightGoal == null || flightGoalTick != animal.tickCount || !canSustainFlight()) return null;
        Vec3 delta = flightGoal.subtract(animal.position());
        double distance = delta.length();
        double maximum = BodyAbility.flightPace(animal, flightSpeed);
        double acceleration = flightAcceleration();
        // Include the next tick's displacement in the braking envelope. Weak flight starts braking earlier;
        // the ordinary .91 drag after travel only shortens this conservative no-drag stopping distance.
        double speed = Math.min(maximum, Math.min(distance * .35, brakingSpeed(distance, acceleration)));
        Vec3 desired = distance < 1e-6 ? Vec3.ZERO : delta.scale(speed / distance);
        // The target may move sideways while the predator is descending. Horizontal range must not buy
        // extra downward speed once the sole is close to its contact height. Spend braking effort here first.
        double verticalLimit = brakingSpeed(Math.abs(delta.y), acceleration);
        desired = new Vec3(desired.x, Math.clamp(desired.y, -verticalLimit, verticalLimit), desired.z);
        double verticalChange = Math.clamp(desired.y - inertia.y, -acceleration, acceleration);
        double horizontalBudget = Math.sqrt(Math.max(0, acceleration * acceleration - verticalChange * verticalChange));
        Vec3 horizontalChange = new Vec3(desired.x - inertia.x, 0, desired.z - inertia.z);
        if (horizontalChange.lengthSqr() > horizontalBudget * horizontalBudget)
            horizontalChange = horizontalChange.normalize().scale(horizontalBudget);
        if (speed >= Gait.ordinaryStroke(maximum))
            animal.motor().propulsion(horizontalChange.x, verticalChange, horizontalChange.z, maximum * (1 - Ballistic.AIR_DRAG));
        return inertia.add(horizontalChange).add(0, verticalChange, 0);
    }
    /** Solve v + v²/(2a) <= distance: one full next step plus the remaining finite braking distance. */
    private static double brakingSpeed(double distance, double acceleration) {
        return Math.sqrt(acceleration * acceleration + 2 * acceleration * Math.max(0, distance)) - acceleration;
    }
    private double flightAcceleration() { return flightAcceleration(animal.life().energy()); }
    private static double flightAcceleration(double energy) { return .12 * Math.sqrt(Math.max(.1, energy / 100.0)); }
    AABB bodyAt(Vec3 feet) { return animal.getBoundingBox().move(feet.subtract(animal.position())); }
    /** Required sole height over real water columns under the whole body footprint. */
    double flightFloor(Vec3 feet) {
        AABB box = bodyAt(feet);
        double floor = Double.NEGATIVE_INFINITY;
        for (int x = Mth.floor(box.minX); x < Mth.ceil(box.maxX); x++)
            for (int z = Mth.floor(box.minZ); z < Mth.ceil(box.maxZ); z++)
                for (int y = Mth.floor(feet.y) - 1; y <= Mth.floor(box.maxY) + 1; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!level().hasChunkAt(p)) continue;
                    var fluid = level().getFluidState(p);
                    if (fluid.is(FluidTags.WATER)) floor = Math.max(floor, y + fluid.getHeight(level(), p) + .04);
                }
        // A placed catch hat is a real surface too: a low approach clears its cap instead of slicing through it.
        for (var hat : level().getEntitiesOfClass(PlacedHatEntity.class, box.inflate(.1, 2, .1), h -> h.isAlive())) {
            Vec3 local = hat.toLocal(feet);
            double top = hat.profile().footprint(local.x, local.z, animal.getBbWidth() * .5 / hat.unit());
            if (Double.isFinite(top)) floor = Math.max(floor, hat.toWorld(new Vec3(local.x, top, local.z)).y + .04);
        }
        return floor;
    }
    private boolean blockSweepClear(Vec3 from, Vec3 to) {
        int count = Math.max(1, (int)Math.ceil(from.distanceTo(to) / .15));
        Vec3 previous = from;
        for (int i = 1; i <= count; i++) {
            Vec3 feet = from.lerp(to, (double)i / count);
            var pos = BlockPos.containing(feet);
            if (!level().hasChunkAt(pos) || !level().getWorldBorder().isWithinBounds(pos)) return false;
            var step = feet.subtract(previous);
            // Use vanilla's movement clipping, including its vertical-first step at a ceiling or ledge.
            if (Entity.collideBoundingBox(animal, step, bodyAt(previous), level(), List.of())
                    .distanceToSqr(step) > Shapes.EPSILON * Shapes.EPSILON) return false;
            previous = feet;
        }
        return true;
    }
    boolean flightSweepClear(Vec3 from, Vec3 to) {
        return flightSweepClear(from, to, flightContact());
    }

    private boolean flightSweepClear(Vec3 from, Vec3 to, Entity contact) {
        if (from.distanceToSqr(to) > 64) return false; // Longer trips belong to bounded path segments, never a remote body sweep.
        if (!blockSweepClear(from, to)) return false;
        if (!flightBodiesClear(from, to, contact)) return false;
        int count = Math.max(1, (int)Math.ceil(from.distanceTo(to) / .15));
        for (int i = 1; i <= count; i++) {
            Vec3 feet = from.lerp(to, (double)i / count);
            if (feet.y < flightFloor(feet)) return false;
        }
        return true;
    }

    private Entity flightContact() {
        return switch (task) {
            case DIVE -> prey;
            case SCAVENGE, CLEAR_PAD -> corpse;
            default -> null;
        };
    }

    private boolean flightBodiesClear(Vec3 from, Vec3 to, Entity contact) {
        var box = bodyAt(from);
        var step = to.subtract(from);
        var moving = sweptBox(box);
        var travel = Floor.vec(step);
        // A falling or flying warning target can enter the stroke from beyond the nearby-body search.
        if (territoryTarget != null && territoryTarget != contact && territoryTarget.level() == animal.level() && territoryTarget.isAlive()
                && !territoryTarget.isSpectator() && !clearsBody(moving, travel, territoryTarget)) return false;
        for (var other : level().getEntities(animal, box.expandTowards(step).inflate(1),
                body -> body != territoryTarget && body != contact && !animal.hasPassenger(body)
                        && !body.isSpectator() && body.isAlive()
                        && (body instanceof LivingEntity || body instanceof RemainsEntity))) {
            if (!clearsBody(moving, travel, other)) return false;
        }
        return true;
    }

    private static boolean clearsBody(SweptBody.Box moving, Vec travel, Entity other) {
        var obstacle = sweptBox(other.getBoundingBox());
        if (!SweptBody.clear(moving, travel, obstacle, Vec.ZERO)
                || !SweptBody.clear(moving, travel, obstacle, Floor.vec(other.getDeltaMovement()))) return false;
        // A player's accepted movement packets can move them even when their server velocity is zero.
        return !(other instanceof Player) || SweptBody.clear(moving, travel, obstacle,
                Floor.vec(other.position().subtract(other.getPosition(0))));
    }

    private static SweptBody.Box sweptBox(AABB box) {
        return new SweptBody.Box(Floor.vec(box.getMinPosition()), Floor.vec(box.getMaxPosition()));
    }

    /** Path-node flight and direct flight both recheck the actual stroke as nearby bodies move. */
    public Vec3 clearTerritoryFlightStep(Vec3 step) {
        if ((takeoffExit != null || task == Task.THREAT_APPROACH || task == Task.THREAT_DIVE
                || task == Task.CLEAR_PAD || drivenFrom != null)
                && !flightBodiesClear(animal.position(), animal.position().add(step), flightContact())) return Vec3.ZERO;
        return step;
    }
    /** A chase can cross the acquisition radius without ever asking vanilla's local pathfinder for an overlong route. */
    private Vec3 flightPathGoal(Vec3 goal) {
        Vec3 from = animal.position();
        Vec3 delta = goal.subtract(from);
        double distance = delta.length();
        return distance <= FLIGHT_PATH_SEGMENT ? goal : from.add(delta.scale(FLIGHT_PATH_SEGMENT / distance));
    }
    private void land() { land(null, task == Task.LAND ? landingAvoidPad : null); }
    /** @param avoid the beaten fighter lands well away from the one that beat it (see {@link #withdraw}) */
    private void land(Vec3 avoid) { land(avoid, null); }
    /** The shared set-down goal must let a reloaded rider reach ground before it starts lowering. */
    public boolean needsSetDownFlight() {
        if (!canSustainFlight()) return false;
        if (animal.predatorFlying() || !animal.onGround() && !animal.isInWaterOrBubble()) return true;
        var pad = broodPad();
        return pad != null && standOf(animal.blockPosition()).equals(pad) && hasAirExit();
    }

    private void landAfterInterruption() {
        if (animal.family().carry().ownsRider()) landOffNest(broodPad());
        else land();
    }

    /** Flies off a refused aerie onto supported ground beside the nest. */
    private void landOffNest(BlockPos pad) {
        land(null, pad);
        if (!animal.predatorFlying()) {
            ticks = 0;
            beginFlight();
        }
    }
    private void land(Vec3 avoid, BlockPos avoidPad) {
        endPadPush();
        BlockPos failedReturn = task == Task.RETURN && ticks > PredatorFlight.OTHER_TASK_LIMIT ? landingStand : null;
        if(task!=Task.LAND)GameplayLog.event(animal,"predator","landing started; previous_task={} prey={} elapsed={} energy={}",
                task,prey==null?"none":prey.getUUID(),ticks,animal.life().energy());
        if (task != Task.LAND || avoid != null && !avoid.equals(landingAvoid) || !Objects.equals(avoidPad, landingAvoidPad)) {
            if (task != Task.LAND) landTicks = 0;
            visiting = null;
            landingStand = null;
            refusedStands.clear();
            if (failedReturn != null) refuseStand(failedReturn);
            stallTicks = 0; stallBestDist = Double.MAX_VALUE; stallGoal = null;
            nextLandingSearch = 0; landingSearchRadius = avoid == null ? 8 : 24; landingAvoid = avoid; landingAvoidPad = avoidPad;
            animal.getNavigation().stop();
            if (animal.predatorFlying() && !dryLanded()) directFlight(animal.position().add(0, .8, 0), .85);
        }
        prey = null; food = null; corpse = null; territoryTarget = null; watchTicks = 0; mode(false, "landing"); task = Task.LAND;
        if (level().getGameTime() < nextLandingSearch) return;
        nextLandingSearch = level().getGameTime() + 40;
        int searchedRadius = landingSearchRadius;
        BlockPos center = landingAvoidPad == null ? animal.blockPosition()
                : landingAvoidPad.atY(CanopySite.groundY(level(), landingAvoidPad));
        Landing landing = landingAvoidPad == null
                ? findDryLanding(center, searchedRadius, landingStand)
                : findDryLanding(center, searchedRadius, landingStand,
                        feet -> !CanopySite.tree(level().getBlockState(BlockPos.containing(feet).below())));
        landingSearchRadius = Math.min(32, landingSearchRadius * 2);
        landingStand = landing == null ? null : landing.stand();
        destination = landing == null ? null : landing.feet();
        if (destination == null) GameplayLog.limited(animal, "predator", "landing.search", 200,
                "landing searching reason=no_dry_stand radius={} energy={} flying={}", searchedRadius, animal.life().energy(), animal.predatorFlying());
        else GameplayLog.limited(animal, "predator", "landing.route", 100,
                "landing route selected stand={} feet={} energy={} flying={}", landingStand, destination, animal.life().energy(), animal.predatorFlying());
    }
    private boolean dryLanded() {
        return animal.onGround() && !animal.isInWaterOrBubble() && freeStand(animal.position());
    }

    private ShelfApproach.Landing landingState(boolean standClear, boolean arrived) {
        boolean touching = arrived && animal.onGround();
        return ShelfApproach.landing(standClear, touching, standClear && touching && dryLanded());
    }
    boolean canSustainFlight() { return animal.isAlive() && !animal.body().dying() && !animal.inert() && animal.life().energy() > 0
            && animal.life().drugSleep() == 0 && !animal.isPassenger() && animal.childhood().readyToFly(); }
    public boolean canEscapeWater() {
        return PredatorFlight.shouldEscapeWater(EcologyRoutines.predator(animal), animal.predatorFlying(),
                animal.isInWaterOrBubble(), readyForLanding(), animal.isPassenger(),
                animal.isLeashed(), animal.isOnFire(), animal.mind().nonYukkuri(),
                animal.childhood().nestling());
    }

    /** Launch a swimming predator straight up into {@link Task#LAND} so it leaves deep water instead of drowning. */
    public boolean escapeWater() {
        if (!canEscapeWater()) return false;
        interruptFounding();
        animal.life().wakeForDanger("water");
        GameplayLog.event(animal, "predator", "water escape takeoff feet={} energy={} health={}",
                animal.position(), animal.life().energy(), animal.getHealth());
        animal.setPredatorFlying(true);
        landAfterInterruption();
        return task == Task.LAND;
    }

    public boolean canCatchFall() {
        return EcologyRoutines.predator(animal) && !animal.childhood().nestling() && !animal.inert() && canSustainFlight();
    }
    /** Spent wings still spread: they cannot carry her any further, but she comes down on them unhurt. */
    public boolean breaksFall() {
        return EcologyRoutines.predator(animal) && !animal.childhood().nestling() && !animal.inert() && !animal.body().dying()
                && animal.life().drugSleep() == 0 && animal.childhood().readyToFly();
    }
    public void catchFall() {
        if (animal.predatorFlying() || !canCatchFall()) return;
        interruptFounding();
        animal.life().wakeForDanger("fall");
        GameplayLog.event(animal, "predator", "fall recovery distance={}", animal.fallDistance);
        animal.setPredatorFlying(true);
        landAfterInterruption();
    }
    /** Below its retreat ratio the beaten fighter leaves by air, not by dropping next to the one that beat it. */
    public boolean canWithdrawByAir() {
        return EcologyRoutines.predator(animal) && wildAdult() && !animal.childhood().nestling() && readyForLanding();
    }
    /** On its way out of a fight or from an attacker, by air. */
    public boolean withdrawing() { return task == Task.LAND && landingAvoid != null; }
    public boolean hasAirExit() {
        return !animal.onGround() || canDepart(animal.position());
    }
    public void withdraw(LivingEntity foe) {
        interruptFounding();
        pendingRest = 0;
        GameplayLog.event(animal, "predator", "withdrawing by air; foe={} health={}/{} distance={}",
                foe.getUUID(), animal.getHealth(), animal.getMaxHealth(), animal.distanceTo(foe));
        land(foe.position());
        if (!animal.predatorFlying()) {
            ticks = 0; // A struck watcher starts its departure now, even after a long stay on the branch.
            beginFlight();
        }
    }
    /** A landing during a fight keeps its search away from the foe: a beaten or spent body does not come down at its feet. */
    private void landAvoidingFoe() {
        if (retaliation && prey != null && animal.distanceToSqr(prey) <= 64) withdraw(prey);
        else land();
    }
    private record Landing(BlockPos stand, Vec3 feet) {}
    private static final List<Heightmap.Types> LANDING_SURFACES = List.of(
            Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
    /** The candidate and the final flight use the same supported feet, including a nest's pad and assigned rest offset. */
    Vec3 landingFeet(BlockPos stand) {
        return landingFeet(Vec3.atBottomCenterOf(stand), null);
    }
    /** Supported free feet at {@code at}; a pin may stand in the prey's own cell while the boxes stay disjoint. */
    Vec3 landingFeet(Vec3 at, YukkuriEntity peer) {
        var cell = BlockPos.containing(at);
        if (!level().hasChunkAt(cell) || !animal.life().dryStand(cell)) return null;
        if (level().getBlockEntity(cell) instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.NEST) return nestLanding(care, peer);
        var feet = SurfaceApproach.restingFloor(animal, at);
        return feet != null && freeStand(feet, peer) ? feet : null;
    }
    /** A nest resident lands on the spot it would sleep on and nowhere else on the floor: it cannot walk there from just anywhere
     *  (on the aerie the young asleep across the middle split the floor into two halves an adult cannot pass), so while that spot
     *  is covered it waits beside the nest instead (waitsForRoom). One freeStand test admits the landing and the touchdown alike. */
    private Vec3 nestLanding(CareBlockEntity nest, YukkuriEntity peer) {
        var seat = FamilyNest.restPosition(animal, nest);
        return seat != null && freeStand(seat, peer) ? seat : null;
    }
    public boolean freeStand(Vec3 feet) { return freeStand(feet, null); }
    boolean freeStand(Vec3 feet, YukkuriEntity peer) {
        if (!CanopySite.clearBody(level(), animal, feet) || !SurfaceApproach.supported(animal, feet)) return false;
        var cell = BlockPos.containing(feet);
        // One body per branch cell, except on the aerie: its four cells are one floor shared by real per-body seats, so only
        // overlapping boxes block a landing there.
        boolean oneBodyPerCell = !(level().getBlockState(cell).getBlock() instanceof LargeNestBlock);
        var box = bodyAt(feet);
        var min = Floor.vec(box.getMinPosition());
        var max = Floor.vec(box.getMaxPosition());
        return level().getEntities(animal, box.minmax(new AABB(cell)), other -> {
            if (other.isSpectator() || animal.hasPassenger(other)
                    || !(other instanceof LivingEntity || other instanceof RemainsEntity)) return false;
            var bounds = other.getBoundingBox();
            return ShelfApproach.occupied(oneBodyPerCell && other != peer && cell.equals(other.blockPosition()), min, max,
                    Floor.vec(bounds.getMinPosition()), Floor.vec(bounds.getMaxPosition()));
        }).isEmpty();
    }
    private boolean currentLanding() {
        if (landingStand == null || destination == null) return false;
        Vec3 feet = landingFeet(landingStand);
        return feet != null && feet.distanceToSqr(destination) < .0004;
    }
    /** Loaded dry surfaces only, closest first; bounded path probes retain real collision and reachability. */
    private Landing findDryLanding(BlockPos center, int radius, BlockPos occupiedStand) {
        return findDryLanding(center, radius, occupiedStand, feet -> true);
    }

    public boolean reachableBroodStand(Vec3 feet) {
        return freeStand(feet) && (SurfaceApproach.at(animal,feet) || SurfaceApproach.canApproach(animal,feet) || hasAirExit() && canFlyToFeet(feet));
    }

    public boolean birthGroundAt(double x, double y, double z) {
        var cell = BlockPos.containing(x,y,z);
        if (!level().hasChunkAt(cell) || !level().getFluidState(cell).isEmpty()) return false;
        var floor = level().getBlockState(cell.below());
        return Math.abs(y-cell.getY()) < SurfaceApproach.ARRIVAL && !CanopySite.tree(floor)
                && level().getBlockState(cell).getCollisionShape(level(),cell).isEmpty() && !floor.is(ModBlocks.PREDATOR_NEST.get())
                && floor.isFaceSturdy(level(),cell.below(),Direction.UP);
    }

    public Vec3 broodGroundStand(Predicate<Vec3> fitsBrood) {
        if (!hasAirExit()) return null;
        var here = animal.blockPosition();
        var ground = here.atY(CanopySite.groundY(level(),here));
        var landing = findDryLanding(ground, 8, null, fitsBrood);
        return landing == null ? null : landing.feet();
    }

    private Landing findDryLanding(BlockPos center, int radius, BlockPos occupiedStand, Predicate<Vec3> fits) {
        var zones = foreignTerritories(center, radius);
        var candidates = new HashSet<BlockPos>();
        if (lastDryStand != null && level().hasChunkAt(lastDryStand) && animal.life().dryStand(lastDryStand)) candidates.add(lastDryStand);
        var home = animal.life().homeStand();
        if (home != null && level().hasChunkAt(home) && animal.life().dryStand(home)) candidates.add(home);
        for (int down = 0; down <= 8; down++)
            for (var p : BlockPos.betweenClosed(center.offset(-2,-down,-2), center.offset(2,-down,2)))
                if (level().hasChunkAt(p) && animal.life().dryStand(p)) candidates.add(p.immutable());
        for (int ring = 1; ring <= radius; ring++) {
            int stride = Math.max(1, ring / 8);
            for (int side = -ring; side <= ring; side += stride) {
                for (var p : new BlockPos[]{center.offset(side,0,-ring), center.offset(side,0,ring),
                        center.offset(-ring,0,side), center.offset(ring,0,side)}) {
                    if (!level().hasChunkAt(p) || !level().getWorldBorder().isWithinBounds(p)) continue;
                    for (var map : LANDING_SURFACES) {
                        var surface = level().getHeightmapPos(map, p);
                        if ((Math.abs(surface.getY() - animal.getY()) <= 16 || landingAvoidPad != null && Math.abs(surface.getY() - center.getY()) <= 8)
                                && animal.life().dryStand(surface)) candidates.add(surface);
                    }
                }
            }
        }
        var ordered = new ArrayList<>(candidates);
        ordered.remove(occupiedStand);
        // This attempt already had these stands' flight refused; only a different stand can change the outcome.
        ordered.removeIf(p -> refusedStands.contains(standOf(p)));
        // A beaten fighter does not come down at the victor's feet: those stands are not candidates for this landing.
        if (landingAvoid != null) ordered.removeIf(p -> Vec3.atCenterOf(p).distanceToSqr(landingAvoid) <= WITHDRAW_CLEARANCE_SQR);
        if (landingAvoidPad != null) ordered.removeIf(p -> standOf(p).equals(landingAvoidPad));
        boolean wantCover = animal.life().rainOnBody() || animal.life().wetness() >= 50;
        ordered.sort(Comparator.<BlockPos>comparingInt(p -> wantCover && !animal.life().covered(p) ? 1 : 0)
                .thenComparingDouble(p -> p.distSqr(center) + animal.distanceToSqr(Vec3.atBottomCenterOf(p)) * .1));
        int routeChecks = 0;
        for (BlockPos stand : ordered) {
            Vec3 feet = landingFeet(stand);
            if (feet == null || !outsideTerritories(zones, feet) || !fits.test(feet)) continue;
            if (canDepart(feet) && canFlyToFeet(feet)) return new Landing(stand, feet);
            if (++routeChecks == 8) break;
        }
        return null;
    }
    /** Nearest reachable dry stand with cover overhead (including beneath canopies and overhangs), for escaping open rain. */
    private Landing findCoveredLanding(int radius) {
        var center = animal.blockPosition();
        var zones = foreignTerritories(center, radius);
        var candidates = new HashSet<BlockPos>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                var col = center.offset(dx, 0, dz);
                if (!level().hasChunkAt(col) || !level().getWorldBorder().isWithinBounds(col)) continue;
                for (var map : LANDING_SURFACES) {
                    var surface = level().getHeightmapPos(map, col);
                    if (Math.abs(surface.getY() - animal.getY()) <= 16
                            && animal.life().dryStand(surface) && animal.life().covered(surface)) candidates.add(surface);
                }
                for (int down = 0; down <= 6; down++) {
                    var under = center.offset(dx, -down, dz);
                    if (animal.life().dryStand(under) && animal.life().covered(under)) candidates.add(under.immutable());
                }
            }
        }
        var ordered = new ArrayList<>(candidates);
        ordered.remove(center);
        ordered.removeIf(p -> refusedStands.contains(standOf(p)));
        ordered.sort(Comparator.comparingDouble(p -> p.distSqr(center)));
        int routeChecks = 0;
        for (BlockPos stand : ordered) {
            Vec3 feet = landingFeet(stand);
            if (feet == null || !outsideTerritories(zones, feet)) continue;
            if (canDepart(feet) && canFlyToFeet(feet)) return new Landing(stand, feet);
            if (++routeChecks == 8) break;
        }
        return null;
    }
    private void searchWhileFlying() {
        land();
        if (destination != null || !animal.predatorFlying()) return;
        // Continue searching a loaded, unobstructed sector while spending ordinary flight energy. No indefinite free hover.
        double yaw = Math.toRadians(animal.getYRot() + (ticks / 80 % 4) * 90);
        Vec3 next = lastDryStand != null ? Vec3.atBottomCenterOf(lastDryStand).add(0, 1, 0)
                : animal.position().add(-Math.sin(yaw) * 4, .25, Math.cos(yaw) * 4);
        next = flightPathGoal(next);
        if (level().hasChunkAt(BlockPos.containing(next))) fly(next, .65);
    }
    private void tickGoal() {
        ticks++;
        if (task == Task.LAND) landTicks++;
        if (drivenFrom != null && !inTerritory(drivenFrom, animal.position())) {
            GameplayLog.event(animal, "predator", "intruder left pad={} feet={} avoid_until={}",
                    drivenFrom, animal.position(), avoidTerritoryUntil);
            drivenFrom = null;
        }
        if ((task == Task.RETURN || task == Task.LAND) && destination != null) {
            if (stallGoal == null || stallGoal.distanceToSqr(destination) > .0004) {
                stallGoal = destination;
                stallBestDist = animal.position().distanceTo(destination);
                stallTicks = 0;
            } else {
                double dist = animal.position().distanceTo(destination);
                if (dist < stallBestDist - LANDING_STALL_GAIN) {
                    stallBestDist = dist;
                    stallTicks = 0;
                } else if (++stallTicks >= LANDING_STALL_TICKS) {
                    GameplayLog.event(animal, "predator", "flight stalled task={} stand={} feet={} dist={}",
                            task, landingStand, animal.position(), dist);
                    refuseStand(landingStand);
                    stallTicks = 0; stallBestDist = Double.MAX_VALUE; stallGoal = null;
                    if (task == Task.RETURN) {
                        Landing alt = !returnDiverted && landingStand != null ? findDryLanding(landingStand, 10, landingStand) : null;
                        if (alt != null) {
                            returnDiverted = true;
                            landingStand = alt.stand();
                            destination = alt.feet();
                            nearestYet = animal.position().distanceTo(destination);
                            stallGoal = destination;
                            stallBestDist = nearestYet;
                        } else {
                            if (homebound()) attemptFailed = true;
                            landAvoidingFoe();
                        }
                    } else {
                        destination = null;
                        nextLandingSearch = 0;
                    }
                    return;
                }
            }
        }
        if (task == Task.RETURN && destination != null && animal.position().distanceTo(destination) < nearestYet - HOMEWARD_GAIN) {
            nearestYet = animal.position().distanceTo(destination);
            ticks = 0;
        }
        boolean timedOut = task.timedOut(task == Task.LAND ? landTicks : ticks) && !closing();
        if (!runnable() || timedOut) {
            if (timedOut && task == Task.VISIT_YOUNG && tending == null) rememberBlockedVisit("timeout");
            if (timedOut && homebound()) attemptFailed = true;
            GameplayLog.event(animal,"predator","activity cancelled; reason={} elapsed={}",timedOut?"timeout":"not_ready",task==Task.LAND?landTicks:ticks);
            stop(timedOut && task == Task.LAND); return;
        }
        if (task.needsLanding(animal.life().energy()) && !finishing()) {
            if (task == Task.SEARCH_YOUNG) endYoungSearch();
            takeoffExit = null;
            if (task == Task.CARRY_YOUNG) carryFailed(broodPad(), "low_energy");
            else landAvoidingFoe();
            return;
        }
        boolean headingToCover = task == Task.RETURN && destination != null
                && !animal.life().covered(animal.blockPosition()) && animal.life().covered(BlockPos.containing(destination));
        if (animal.predatorFlying() && !headingToCover
                && task.needsRainAbort(animal.life().rainOnBody(), animal.life().wetness(), animal.body().healthRatio())
                && (!finishing() || animal.life().wetness() >= 90 || animal.body().healthRatio() <= .5f)) {
            GameplayLog.event(animal, "predator", "rain flight aborted task={} wetness={} health={}/{}",
                    task, animal.life().wetness(), animal.getHealth(), animal.getMaxHealth());
            if (task == Task.SEARCH_YOUNG) endYoungSearch();
            takeoffExit = null;
            if (task == Task.CARRY_YOUNG) carryFailed(broodPad(), "rain_abort");
            else landAvoidingFoe();
            return;
        }
        if (takeoffExit != null) {
            if (animal.distanceToSqr(takeoffExit) > .015) {
                if (!flightSweepClear(animal.position(), takeoffExit) || ticks > 60) {
                    takeoffExit = null;
                    if (task == Task.VISIT_YOUNG) rememberBlockedVisit("takeoff_blocked");
                    if (task == Task.CARRY_YOUNG) carryFailed(broodPad(), "takeoff_blocked");
                    else if (task == Task.FIRST_FLIGHT) stop();
                    else land();
                } else directFlight(takeoffExit, 1);
                return;
            }
            takeoffExit = null;
        }
        if (task == Task.FOUND) {
            if (animal.life().energy() < 15) stop(); else nestBuild.tick(OTHER_TASK_LIMIT);
            return;
        }
        if (task == Task.PERCH) { perch(); return; }
        if (task == Task.PROWL) { prowl(); return; }
        if (task == Task.SEARCH_PREY) { searchPrey(); return; }
        if (task == Task.WARN) { warnIntruder(); return; }
        if (task == Task.YIELD_TERRITORY) {
            if (!animal.onGround() || ticks >= screechTicks()) {
                ticks = 0;
                leaveTerritory();
            } else SurfaceApproach.face(animal, SurfaceApproach.yaw(animal.position(), territoryTarget.position()));
            return;
        }
        if (task == Task.THREAT_APPROACH || task == Task.THREAT_DIVE) { threatPass(); return; }
        if (task == Task.CLEAR_PAD) { clearPad(); return; }
        if (task == Task.DELIVER) { deliver(); return; }
        if (task == Task.SEARCH_YOUNG) { searchYoung(); return; }
        if (task == Task.VISIT_YOUNG) {
            var child = level().getEntity(visiting.child()) instanceof YukkuriEntity young && young.isAlive() && !young.isPassenger() ? young : null;
            if (child == null) stop(); else visitGroundChild(child);
            return;
        }
        if (task == Task.CARRY_YOUNG) { carryYoung(); return; }
        if (task == Task.GUARD_YOUNG) { guardYoung(); return; }
        if (task == Task.BROOD_FLIGHT) {
            destination = animal.family().canopyBirth().stand();
            if (!freeStand(destination)) { stop(); return; }
            if (landingState(true, SurfaceApproach.at(animal,destination)) == ShelfApproach.Landing.TOUCHDOWN) {
                animal.setPredatorFlying(false);
                GameplayLog.event(animal,"family","brood landed receiver={} feet={}","ground",animal.position());
                stop();
            } else flyToFeet(destination,true);
            return;
        }
        if (task == Task.FLAP) {
            if (!animal.onGround() || !SurfaceApproach.supported(animal, destination)) { stop(); return; }
            var pad = animal.childhood().padUnderfoot();
            var delta = pad == null ? Vec3.ZERO : animal.position().subtract(padCentre(pad));
            if (pad != null && Math.max(Math.abs(delta.x),Math.abs(delta.z)) < 1 - SurfaceApproach.supportRadius(animal) - .12
                    && !SurfaceApproach.at(animal,destination)) {
                watchTicks = 0;
                Motor.step(animal, destination, .75);
                return;
            }
            SurfaceApproach.halt(animal);
            if (++watchTicks >= ClipMarkers.of(Behaviors.PREDATOR_FLAP).length()) { animal.childhood().practise(false); stop(); }
            return;
        }
        if (task == Task.BRANCH_HOP) { if (!animal.childhood().hopping()) stop(); return; }
        if (task == Task.FIRST_FLIGHT) {
            boolean aloft = !animal.onGround();
            // The wings give out: no lift over gravity is the fall, and stop() lets the body drop.
            if (!canSustainFlight() || aloft && hold() <= 1 && !settlingOnPerch()) { stop(); return; }
            if (!freeStand(destination)) {
                // Someone has taken the landing spot: another perch, else a controlled flutter down to the ground.
                Vec3 other = nearestPerch();
                if (other != null) {
                    GameplayLog.event(animal, "childhood", "first flight perch taken={} instead={}", destination, other);
                    destination = other;
                } else if (aloft) { flutterDown(); return; }
                else { stop(); return; }
            }
            if (aloft && !wingsTired && wingsTiring(destination)) {
                wingsTired = true;
                firstFlightLeg = firstFlightCircuit.size();
                Vec3 nearest = nearestPerch();
                if (nearest != null) destination = nearest;
                GameplayLog.event(animal, "childhood", "first flight wings tiring hold={} reserve={} energy={} perch={}",
                        hold(), PredatorFlight.wingReserve(animal.life().energy(), this::holdAt), animal.life().energy(), destination);
            }
            Vec3 waypoint = nextFirstFlightWaypoint();
            if (waypoint != null) {
                fly(waypoint, .9);
                return;
            }
            var admission = landingState(true, SurfaceApproach.at(animal, destination));
            if (admission == ShelfApproach.Landing.TOUCHDOWN) {
                animal.childhood().fledged();
                GameplayLog.event(animal, "childhood", "first flight outcome=landed feet={}", animal.position());
                animal.setPredatorFlying(false);
                stop();
                return;
            }
            flyToFeet(destination, true);
            return;
        }
        if (task == Task.NONE) return;
        if (task == Task.EAT) { eat(); return; }
        if (task.pursuit()) {
            // Stoop after stoop that cannot reach it: this prey, where it is, is not to be had. She lets it go.
            if (!retaliation && !play.playing() && prey != null && prey.isAlive()
                    && missedStoops >= PredatorStamina.stoopPatience(animal.life().personality().boldness())) {
                GameplayLog.event(animal, "predator", "prey given up prey={} missed={} nutrition={} energy={}",
                        prey.getUUID(), missedStoops, animal.life().nutrition(), animal.life().energy());
                play.endPlay("ended");
                attemptFailed = true;
                land();
                return;
            }
            boolean lost = prey != null && lostPrey();
            // A fight is to drive a blocker off, not to kill: once it is badly hurt she leaves it.
            boolean beaten = retaliation && prey != null && prey.isAlive() && prey.body().healthRatio() <= DRIVEN_OFF;
            if (!(retaliation ? retaliationReady() : stillHunting()) || prey == null || !huntable(prey, true) || lost || beaten) {
                // A playful hunt ends here too; the end is logged before the pursuit line so a leak death between nips
                // (the prey died of its wounds, not the last hit) still reads play ended -> pursuit ended -> meal.
                boolean killed = !retaliation && prey != null && !prey.isAlive() && !lost;
                beginSearch(killed);
                play.endPlay(killed ? "killed" : "ended");
                GameplayLog.event(animal,"predator","pursuit ended; prey={} prey_alive={} lost={} retaliation={} energy={} nutrition={} health={}",
                        prey==null?"none":prey.getUUID(),prey!=null&&prey.isAlive(),lost,retaliation,animal.life().energy(),animal.life().nutrition(),animal.getHealth());
                // A fight that ended in a kill leaves the winner settled beside the body, not chasing the next target. A body
                // that could not go on leaves by air instead of dropping at the victor's feet.
                if (retaliation && prey != null && (!prey.isAlive() || prey.body().dying())) { rest(KILL_PAUSE, "combat_kill"); return; }
                // A chase that was witnessed to the end (not lost) but the prey died of its wounds between bites, not the
                // last bite itself: the kill is still hers, so she flies to that prey's fresh remains instead of forgetting
                // it. That body is found by identity, not by a fresh sight check: her gaze can already be turning away on
                // the tick its wounds kill it, and the corpse falls where the prey she was chasing stood.
                RemainsEntity kill = killed
                        ? level().getEntitiesOfClass(RemainsEntity.class, prey.getBoundingBox().inflate(10),
                                r -> edibleBody(r) && prey.getUUID().equals(r.identity())).stream()
                                .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null)
                        : null;
                if (kill != null) { corpse = kill; food = null; prey = null; task = Task.SCAVENGE; start(); }
                else if (!killed && !retaliation && beginSearchTactic()) { if (task != Task.LAND || roofTactic == RoofTactic.LAND_WALK_IN) start(); }
                else landAvoidingFoe();
                return;
            }
            if (task == Task.TAKEOFF) {
                YukkuriEntity target = prey;
                fly(animal.position().add(0, 1.2, 0), 1);
                // Straight up has no heading (vanilla would yaw the body to its zero-vector angle and whip it back): stay on the prey.
                holdFacing(target);
                if (task != Task.TAKEOFF || prey != target) return;
                if (ticks >= 15) { phase(Task.CHASE); alertOwner(); }
            } else swoop();
        } else if (task == Task.SCAVENGE) {
            if (corpse != null) {
                animal.getLookControl().setLookAt(corpse, 30, 30);
                if (provisionChild() != null && fetchableBody(corpse)) {
                    if (liftPrey(corpse)) return;
                    goToRemains(corpse); return;
                }
                if (!edibleBody(corpse) || !animal.life().canAcceptBodyFood()) { stop(); return; }
                var feeding = corpse;
                goToRemains(feeding);
                if (task != Task.SCAVENGE || corpse != feeding) return;
                if (atRemains(corpse) && Senses.sees(animal, corpse, Cue.Need.FOOD)) {
                    takeRemains(corpse, "scavenge");
                    stop();
                }
                return;
            }
            if (food == null || !edibleDropItem(food) || !animal.life().canEat()) { stop(); return; }
            animal.getLookControl().setLookAt(food, 30, 30);
            var feeding = food;
            approachFood(feeding.position());
            if (task != Task.SCAVENGE || food != feeding) return;
            if (animal.distanceToSqr(feeding) < 1 && Senses.sees(animal, feeding, Cue.Need.FOOD)) {
                var stack = feeding.getItem();
                if (animal.life().canAcceptBodyFood()) {
                    float before = CorpseFood.remaining(FillingResource.data(stack));
                    BodyFood.Bite bite = CorpseFood.take(stack, 1);
                    if (!bite.isEmpty() && animal.life().acceptBodyFood(bite)) {
                        feeding.setItem(stack.copy());
                        migration.noteMeal();
                        GameplayLog.event(animal,"predator","remains feeding carried; remains={} portions={} remaining={} -> {} nutrition={}",
                                feeding.getUUID(),bite.portions(),before,CorpseFood.remaining(FillingResource.data(stack)),animal.life().nutrition());
                        Cannibalism.notifyCarrionAttempt(animal, feeding, true);
                    }
                }
                stop();
            }
        } else if (task == Task.LAND || task == Task.RETURN) {
            if (task == Task.RETURN && animal.childhood().nestling() && !animal.onGround() && hold() <= 1 && !settlingOnPerch()) {
                stop(); return;
            }
            // On the stand it chose: the same cell, or anywhere on the same 2x2 nest. A nest seat can lie exactly on the line
            // between two of its cells (the aerie's centre is their shared corner), so the cell the feet round into is no test.
            boolean arrived = destination != null && animal.position().distanceToSqr(destination) < .36
                    && standOf(animal.blockPosition()).equals(standOf(BlockPos.containing(destination)));
            var admission = landingState(currentLanding(), arrived);
            if (admission == ShelfApproach.Landing.REPICK) {
                if (destination != null) animal.getNavigation().stop();
                if (task == Task.RETURN) {
                    if (level().isRaining() && ticks > 200) {
                        GameplayLog.event(animal, "predator", "return repick aborted in rain ticks={} home={} feet={}", ticks, landingStand, animal.position());
                        landAvoidingFoe();
                        return;
                    }
                    // Home first: its seat may be free again where a nestmate has moved since (see nestLanding).
                    Vec3 again = landingFeet(landingStand);
                    if (again != null) { destination = again; flyToFeet(destination, true); return; }
                    Landing alternative = findDryLanding(landingStand, 8, landingStand);
                    if (alternative != null) {
                        landingStand = alternative.stand(); destination = alternative.feet();
                        flyToFeet(destination, true); return;
                    }
                }
                destination = null;
                searchWhileFlying(); return;
            }
            if (admission == ShelfApproach.Landing.APPROACH) { flyToFeet(destination, true); return; }
            if (task == Task.RETURN && animal.childhood().nestling()) {
                animal.childhood().fledged();
                GameplayLog.event(animal, "childhood", "grounded fledgling returned to nest feet={}", animal.position());
            }
            if (task == Task.LAND && pendingRest > 0) beginRest(pendingRest, restReason);
            else if (task == Task.LAND && roofTactic == RoofTactic.LAND_WALK_IN && roofProbe != null) {
                animal.setPredatorFlying(false);
                animal.getNavigation().stop();
                destination = roofProbe.spot();
                roofWalkTicks = 0;
                ticks = 0;
                task = Task.PROWL;
                GameplayLog.event(animal, "predator", "roof tactic landed outside; walking in spot={}", roofProbe.spot());
            } else {
                if (task == Task.RETURN && homebound() && landingStand != null
                        && animal.life().homeStand() != null && !sameStand(landingStand, animal.life().homeStand()))
                    attemptFailed = true;
                stop();
                if (order() == Order.RETURN) order = Order.PEACEFUL;
            }
        } else {
            if (task == Task.PATROL && migration.tickFlight()) return;
            if (destination == null) { stop(); return; }
            fly(destination, .85);
            if (task == Task.PATROL && (animal.distanceToSqr(destination) < .36 || ticks > 200)) {
                if (hungry()) migration.noteEmptyFlight();
                land();
            }
        }
    }
    private void mode(boolean combat, String reason) {
        if (retaliation == combat) return;
        // A diversion onto a shield or a real strike on the hunter turns play into a real fight: the single choke
        // point for every way play can be preempted (struck_by, blocked_by), not a flag reset at each call site.
        if (combat) play.endPlay("diverted");
        retaliation = combat;
        GameplayLog.event(animal,"predator","mode {} -> {}; reason={} task={} prey={} nutrition={} health={}/{}",
                combat?"predation":"combat",combat?"combat":"predation",reason,task,prey==null?"none":prey.getUUID(),
                animal.life().nutrition(),animal.getHealth(),animal.getMaxHealth());
    }
    private boolean atRemains(RemainsEntity body) {
        double reach = (animal.getBbWidth() + body.getBbWidth()) * .5 + .18;
        return animal.distanceToSqr(body) <= reach * reach;
    }
    /** A body her feet find no way to she takes on the wing; one out of her wings' reach too is left until she stands elsewhere. */
    private void goToRemains(RemainsEntity body) {
        if (approachCarcass(body) || atRemains(body)) return;
        boolean flies = canSustainFlight() && hasAirExit() && !Task.SCAVENGE.needsLanding(animal.life().energy());
        GameplayLog.event(animal, "predator", "no way on foot to remains={}; on_the_wing={}", body.getUUID(), flies);
        if (!flies) { attemptFailed = true; stop(); return; }
        corpse = body; task = Task.SCAVENGE; ticks = 0;
        beginFlight();
    }
    /** One step towards the stand beside the body, flying or on foot; false when there is no way there on foot. */
    public boolean approachCarcass(RemainsEntity body) {
        // Stand cleanly outside the solid remains' foot-grown box along a cardinal face so SurfaceApproach.outside
        // never redirects the stand past mouth reach; prefer same-level unoccupied stands (e.g. on a 2x2 aerie floor).
        double standDist = body.getBbWidth() * .5 + Occupancy.foot(animal.getBbWidth()) + .01;
        Vec3 best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        boolean bestSameLevel = false, bestFree = false;
        for (var dir : Direction.Plane.HORIZONTAL) {
            Vec3 candidate = new Vec3(body.getX() + dir.getStepX() * standDist, body.getY(),
                    body.getZ() + dir.getStepZ() * standDist);
            Vec3 floor = SurfaceApproach.floor(animal, candidate);
            if (floor == null || Math.abs(floor.y - body.getY()) > .35) continue;
            boolean sameLevel = Math.abs(floor.y - body.getY()) <= .05;
            boolean free = SurfaceApproach.roomAt(animal, floor, body);
            double dist = animal.position().distanceToSqr(floor);
            if (best == null || (sameLevel != bestSameLevel ? sameLevel
                    : free != bestFree ? free : dist < bestDist)) {
                best = floor;
                bestDist = dist;
                bestSameLevel = sameLevel;
                bestFree = free;
            }
        }
        Vec3 stand = best;
        if (stand == null) {
            Vec3 away = animal.position().subtract(body.position()).multiply(1, 0, 1);
            if (away.lengthSqr() < 1e-6) away = MouthPlacement.outward(animal).scale(-1).multiply(1, 0, 1);
            Vec3 target = body.position().add(away.normalize().scale(standDist));
            Vec3 floor = SurfaceApproach.floor(animal, new Vec3(target.x, body.getY(), target.z));
            stand = floor != null && Math.abs(floor.y - body.getY()) <= .35 ? floor : new Vec3(target.x, body.getY(), target.z);
        }
        if (animal.position().distanceToSqr(stand) > .0004) {
            if (animal.predatorFlying()) fly(stand, 1);
            else if (SurfaceApproach.walkResult(animal, stand, body, .85) == SurfaceApproach.Result.BLOCKED) return false;
        }
        Motor.face(animal, SurfaceApproach.yaw(animal.position(), body.position()));
        return true;
    }
    private void approachFood(Vec3 at) {
        if (!animal.childhood().nestling()) fly(at, 1);
        else if (SurfaceApproach.walkResult(animal, at, null, 1) == SurfaceApproach.Result.BLOCKED) stop();
    }
    /** Mouthful of world remains by an eating or scavenging predator. */
    private void takeRemains(RemainsEntity remains, String via) {
        float before = CorpseFood.remaining(remains.data());
        BodyFood.Bite bite = CorpseFood.take(remains, 1);
        boolean taken = !bite.isEmpty() && animal.life().acceptBodyFood(bite);
        GameplayLog.event(animal,"predator","remains feeding via={} remains={} accepted={} portions={} remaining={} -> {} nutrition={}",
                via,remains.getUUID(),taken,bite.portions(),before,CorpseFood.remaining(remains.data()),animal.life().nutrition());
        if (taken) { migration.noteMeal(); Cannibalism.notifyCarrionAttempt(animal, remains, true); }
    }
    /** Stay and eat where the bite or the kill happened; land first if still in the air. */
    void rest(int ticks, String reason) {
        if (dryLanded()) { beginRest(ticks, reason); return; }
        animal.setPredatorFlying(true);
        land();
        if (task == Task.LAND) { pendingRest = ticks; restReason = reason; }
    }
    private void beginRest(int ticks, String reason) {
        mode(false, reason);
        prey = null; food = null; corpse = null; destination = null; pendingRest = 0; refusedStands.clear();
        task = Task.EAT; restTicks = ticks; restReason = reason; eatRemains = null;
        // The meal after a kill gets its own clock: a long chase must not use up the pause's activity timeout.
        this.ticks = 0;
        animal.getNavigation().stop(); animal.setPredatorFlying(false);
        GameplayLog.event(animal,"predator","eat pause started; reason={} ticks={} meal_ticks={} nutrition={} energy={}",
                reason,restTicks,animal.life().mealTicks(),animal.life().nutrition(),animal.life().energy());
    }
    /** The predator holds still while it chews, then keeps eating the nearby remains bite by bite until it is full or they are empty. */
    private void eat() {
        if ("wound_lick".equals(restReason)) {
            animal.getNavigation().stop();
            if (--restTicks <= 0) {
                lickTicks = 0;
                GameplayLog.event(animal, "predator", "wound lick ended on=ground health={}/{}", animal.getHealth(), animal.getMaxHealth());
                stop();
            }
            return;
        }
        if ("rain_rest".equals(restReason)) {
            animal.getNavigation().stop();
            animal.life().recoverBreath(.05f);
            if (!level().isRaining() || animal.life().covered(animal.blockPosition())
                    || animal.life().energy() >= rainRestTarget || --restTicks <= 0) {
                GameplayLog.event(animal, "predator", "rain rest ended energy={} target={} covered={} rain={}",
                        animal.life().energy(), rainRestTarget, animal.life().covered(animal.blockPosition()), level().isRaining());
                stop();
            }
            return;
        }
        if (animal.tickCount % 10 == 0 || eatRemains == null && ticks % 5 == 1)
            eatRemains = level().getEntitiesOfClass(RemainsEntity.class, animal.getBoundingBox().inflate(3), this::edibleCorpse).stream()
                    .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
        if (eatRemains != null && (!eatRemains.isAlive() || CorpseFood.remaining(eatRemains.data()) <= 0)) eatRemains = null;
        if (eatRemains != null && provisionChild() != null && fetchableBody(eatRemains) && animal.life().mealTicks() == 0) {
            if (!liftPrey(eatRemains)) goToRemains(eatRemains);
            return;
        }
        boolean wantsMore = eatRemains != null && animal.life().nutrition() <= 75;
        if (wantsMore) {
            if (!atRemains(eatRemains)) {
                // A kill that fell just out of mouth reach: the hunter steps to it and goes on eating where it landed.
                goToRemains(eatRemains);
                if (task != Task.EAT) return;
            } else {
                animal.getNavigation().stop();
                if (animal.life().mealTicks() == 0 && animal.life().canAcceptBodyFood()) takeRemains(eatRemains, "eat_pause");
            }
            restTicks = Math.max(restTicks, 1);
        } else {
            animal.getNavigation().stop();
            // After landing beside a kill, turn once to spot remains that fell just behind the hunter's view cone.
            if (eatRemains == null && ticks <= 30 && !"combat_kill".equals(restReason)
                    && animal.life().nutrition() <= 75 && animal.life().mealTicks() == 0)
                SurfaceApproach.face(animal, animal.getYRot() + 90);
        }
        if (--restTicks <= 0) {
            GameplayLog.event(animal,"predator","eat pause ended; reason={} meal_ticks={} nutrition={} remains_left={}",restReason,animal.life().mealTicks(),
                    animal.life().nutrition(),eatRemains==null?0:CorpseFood.remaining(eatRemains.data()));
            stop();
        }
    }
    /** Height the attack run may gain above a point before a ceiling. */
    double clearHeight(Vec3 from) {
        Vec3 start = from.add(0, animal.getBbHeight(), 0);
        var hit = level().clip(new ClipContext(start, start.add(0, SWOOP_HEIGHT, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, animal));
        double free = hit.getType() == HitResult.Type.MISS ? SWOOP_HEIGHT : hit.getLocation().y - start.y;
        return Math.max(1.2, Math.min(SWOOP_HEIGHT, free + animal.getBbHeight() - .5));
    }
    void setPass(Pass next) {
        pass = next; passTicks = 0; thwarted = false;
        play.resetPass();
        if (next == Pass.APPROACH) stoopHeading = null;
    }
    /** True while the current pass still chases {@code target} (a flight step or a phase change may have ended it). */
    boolean chasing(YukkuriEntity target) { return task == Task.CHASE && prey == target; }
    Vec3 flatUnit(Vec3 v) {
        Vec3 flat = v.multiply(1, 0, 1);
        if (flat.lengthSqr() < 1e-6) flat = animal.getLookAngle().multiply(1, 0, 1);
        return flat.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : flat.normalize();
    }
    double mouthReach() { return .10 * animal.getScale() * animal.growthScale() + .12 * animal.getBbWidth(); }
    private Vec3 nearestBodyPoint(YukkuriEntity target, Vec3 point) {
        AABB body = target.getBoundingBox();
        return new Vec3(Math.clamp(point.x, body.minX, body.maxX), Math.clamp(point.y, body.minY, body.maxY),
                Math.clamp(point.z, body.minZ, body.maxZ));
    }
    /** Aim the mouth at the facing upper body edge, then raise the sole only as far as the real water requires. */
    Vec3 biteApproach(YukkuriEntity target) { return biteApproach(target, .35); }
    Vec3 biteApproach(YukkuriEntity target, double edgeShare) {
        Vec3 toward = target.position().subtract(animal.position()).multiply(1, 0, 1);
        if (toward.lengthSqr() < 1e-6) toward = MouthPlacement.outward(animal).multiply(1, 0, 1);
        if (toward.lengthSqr() < 1e-6) return null;
        toward = toward.normalize();
        // A step or bank beside the prey can lift the sole out of mouth reach from one side and not from another: the
        // side it comes from first, then round it.
        for (float turn : BITE_BEARINGS) {
            Vec3 goal = biteFrom(target, edgeShare, toward.yRot(turn * Mth.DEG_TO_RAD));
            if (goal != null && (turn == 0 || shelfApproach(goal, target) != null)) return goal;
        }
        return null;
    }
    private static final float[] BITE_BEARINGS = {0, 45, -45, 90, -90, 135, -135, 180};
    private Vec3 biteFrom(YukkuriEntity target, double edgeShare, Vec3 toward) {
        Vec3 mouthOffset = MouthPlacement.position(animal, animal.getY()).subtract(animal.position());
        double back = target.getBbWidth() * edgeShare;
        Vec3 contact = new Vec3(target.getX() - toward.x * back, target.getBoundingBox().maxY, target.getZ() - toward.z * back);
        Vec3 goal = contact.subtract(toward.scale(mouthOffset.horizontalDistance())).add(0, -mouthOffset.y, 0);
        double floor = flightFloor(goal);
        // A small baby can be lower than the adult mouth. Keep the adult above the actual ground and
        // let only its measured bite reach bridge that remaining gap; never aim its sole through the floor.
        for (var shape : level().getBlockCollisions(animal, bodyAt(goal)))
            if (!shape.isEmpty()) floor = Math.max(floor, shape.bounds().maxY + .04);
        goal = new Vec3(goal.x, Math.max(goal.y, floor), goal.z);
        Vec3 plannedMouth = goal.add(toward.scale(mouthOffset.horizontalDistance())).add(0, mouthOffset.y, 0);
        return plannedMouth.distanceToSqr(nearestBodyPoint(target, plannedMouth)) <= mouthReach() * mouthReach() ? goal : null;
    }
    boolean mouthTouches(YukkuriEntity target) {
        Vec3 mouth = MouthPlacement.position(animal, target.getBoundingBox().maxY);
        Vec3 contact = nearestBodyPoint(target, mouth);
        Vec3 towards = target.getBoundingBox().getCenter().subtract(mouth).multiply(1, 0, 1);
        return mouth.distanceToSqr(contact) <= mouthReach() * mouthReach()
                && (towards.lengthSqr() < .0001 || MouthPlacement.outward(animal).dot(towards.normalize()) > .25)
                && level().clip(new ClipContext(mouth, contact, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, animal)).getType() == HitResult.Type.MISS;
    }
    /** Aims horizontally past {@code contact} at exact contact height once already level and closing, so
     *  {@link #flightStep}'s braking envelope never stalls a dive in front of stationary or fleeing prey while
     *  preserving contact height until mouth contact actually occurs (WT-27). */
    Vec3 levelCarryThrough(Vec3 contact, Vec3 heading) {
        if (heading == null || heading.horizontalDistanceSqr() < 1e-6) return contact;
        Vec3 flat = contact.subtract(animal.position());
        double ahead = flat.x * heading.x + flat.z * heading.z;
        if (Math.abs(animal.getY() - contact.y) <= .20 && ahead > .15 && flat.horizontalDistanceSqr() < 6.25) {
            Vec3 through = new Vec3(contact.x + heading.x * 1.4, contact.y, contact.z + heading.z * 1.4);
            if (flightSweepClear(animal.position(), through)) return through;
        }
        return contact;
    }
    /** A stoop that ended without its contact: the pass is over, and a playful hunter picks its next move afresh. */
    void withdraw(String reason, YukkuriEntity target, Vec3 goal) {
        contactHold = false; withdrawGoal = null; phase(Task.CHASE); setPass(Pass.WITHDRAW); thwarted = true; missedStoops++;
        play.forgetMove();
        GameplayLog.limited(animal, "predator", "stoop." + reason, 100,
                "stoop ended reason={} prey={} feet={} mouth={} contactGoal={} water={} energy={}", () -> new Object[]{reason, target.getUUID(),
                animal.position(), MouthPlacement.position(animal), goal, animal.isInWaterOrBubble(), animal.life().energy()});
    }
    /** Records the spot where a hidden prey gave itself away by sound (e.g. a reflex greeting from cover). */
    public void heardPrey(YukkuriEntity hidden) {
        if (hidden == null || !hidden.isAlive() || hidden.level() != animal.level()) return;
        long now = level().getGameTime();
        preyEvidence.perceivePoint(hidden.getUUID(), hidden.position(), now, PREY_MEMORY);
        searchSpot = hidden.position();
        if (searchUntil < now + 120) searchUntil = now + 200;
        animal.getLookControl().setLookAt(hidden.getX(), hidden.getEyeY(), hidden.getZ(), 25, 25);
        GameplayLog.limited(animal, "predator", "heard_hidden_prey", 60,
                "heard hidden prey={} at={}", hidden.getUUID(), GameplayLog.at(hidden.position()));
    }
    /** A hunter within hearing of a player's shout decides by hunger, courage and hour of day whether to come and look. */
    public void heardShout(LivingEntity shouter) {
        if (shouter == null || !shouter.isAlive() || shouter.level() != animal.level()) return;
        if (animal.life().isSleeping() || animal.inert() || animal.mind().nonYukkuri() || !animal.family().adult()) return;
        long now = level().getGameTime();
        // A hunter already pursuing, eating, searching or running a roof tactic is not started anew by repeat shouts.
        if (task == Task.TAKEOFF || task == Task.CHASE || task == Task.DIVE || task == Task.EAT || roofTactic != null
                || (searchSpot != null && now < searchUntil)) {
            GameplayLog.limited(animal, "predator", "heard_shout_busy", 40,
                    "heard_shout ignored reason=busy shouter={} task={} searchLeft={} roof={}",
                    shouter.getUUID(), task, searchSpot != null ? Math.max(0L, searchUntil - now) : 0L, roofTactic != null);
            return;
        }
        var me = animal.life();
        int boldness = me.personality().trait(Trait.BOLDNESS);
        double nutrition = me.nutrition();
        double line = huntLine();
        long dayTime = level().getDayTime();
        boolean clear = !level().isRaining();
        boolean willing = ready() && !spent() && nerveToHunt() && order() != Order.PEACEFUL && order() != Order.RETURN
                && PerchScore.investigatesShout(nutrition, line, boldness, dayTime, clear);
        animal.getLookControl().setLookAt(shouter.getX(), shouter.getEyeY(), shouter.getZ(), 25, 25);
        if (!willing) {
            String why = !ready() || spent() ? "unready"
                    : !nerveToHunt() ? "nerve"
                    : order() == Order.PEACEFUL || order() == Order.RETURN ? "order"
                    : nutrition >= line ? "full"
                    : ActivityClock.predatorMiddayShade(dayTime, clear, me.predatorClockShift()) ? "midday" : "timid";
            GameplayLog.event(animal, "predator", "heard_shout come=false reason={} shouter={} nutrition={} line={} boldness={} time={}",
                    why, shouter.getUUID(), Math.round(nutrition * 10) / 10f, Math.round(line * 10) / 10f, boldness, Math.floorMod(dayTime, 24000));
            return;
        }
        var spot = SurfaceApproach.restingFloor(animal, shouter.position());
        if (spot == null) spot = shouter.position();
        var delta = spot.subtract(animal.position());
        double dist = delta.horizontalDistance();
        searchSpot = spot;
        searchAway = dist > .5 ? spot.add(delta.x / dist * 4, 0, delta.z / dist * 4) : spot;
        searchUntil = Math.max(searchUntil, now + PerchScore.searchTicks(boldness, nutrition, line, me.energy()) + (long) (dist * 25) + 80);
        aerialSearchDone = false;
        searchLaps = 0;
        roofTactic = null;
        roofProbe = null;
        roofReachedInside = false;
        roofWalkTicks = 0;
        if (task == Task.PROWL || task == Task.PATROL) stop();
        GameplayLog.event(animal, "predator", "heard_shout come=true shouter={} spot={} for={} nutrition={} line={} boldness={} time={}",
                shouter.getUUID(), GameplayLog.at(spot), searchUntil - now, Math.round(nutrition * 10) / 10f, Math.round(line * 10) / 10f,
                boldness, Math.floorMod(dayTime, 24000));
    }
    /** The point the hunter flies at: its prey where it stands while it makes the prey out, else where it last did. */
    Vec3 aim(YukkuriEntity target) {
        return madeOut(target).at();
    }
    /** What the hunter has made of this prey: its place while seen (or when the pursuit has no sighting yet), else the last place it was made out. */
    private ThreatEvidence.Fix madeOut(YukkuriEntity target) {
        long now = level().getGameTime();
        var fix = preyEvidence.fix(now);
        if (fix == null || !fix.id().equals(target.getUUID()) || animal.hasLineOfSight(target) && PreyEyes.seen(animal, target)) {
            preyEvidence.perceive(target, now, PREY_MEMORY, false, false, false);
            fix = preyEvidence.fix(now);
        }
        return fix != null ? fix : ThreatEvidence.Fix.of(target, now, false, false); // a prey that has just died is no longer kept
    }
    /** Chase and attack as repeated runs: climb above the target, stoop, bite once, pull away, circle back. */
    private void swoop() {
        YukkuriEntity target = prey;
        Vec3 at = aim(target);
        double dx = at.x - animal.getX(), dz = at.z - animal.getZ(), horizontal = dx * dx + dz * dz;
        passTicks++;
        // Prey it cannot make out is looked for where it was last seen; the head does not track the hidden body. A pull-out
        // (WITHDRAW past its contact hold and nip watch) keeps its heading instead of turning back to look at the prey.
        if (pass != Pass.WITHDRAW || play.watching() || contactHold && passTicks <= CONTACT_HOLD) {
            if (seesPrey(target)) animal.getLookControl().setLookAt(target, 30, 30);
            else animal.getLookControl().setLookAt(at.x, at.y, at.z, 30, 30);
        }
        boolean cooled = ticks - lastHit >= SWOOP_GAP;
        // A pin phase that ended on the ground without its own release (an interrupt) takes off again; a pin still
        // choosing its pounce on foot keeps walking.
        play.liftOffInterruptedPin();
        // Finishing a wounded prey: no climb above it, the next run is a low stoop straight at it.
        if (finishing() && pass == Pass.APPROACH) {
            GameplayLog.limited(animal, "predator", "finishing", 400, "finishing wounded prey with low stoops prey={} health={} energy={} distance={}",
                    () -> new Object[]{target.getUUID(), target.getHealth(), animal.life().energy(), animal.distanceTo(target)});
            setPass(Pass.STOOP);
        }
        switch (pass) {
            case APPROACH -> {
                // A playful hunter picks every pass's move from its own preference right from pass 1 (audit #2).
                if (play.approachMove(target, cooled, horizontal)) return;
                // A stoop that ended without a bite meets the prey on the other side next time instead of repeating the same run.
                double offset = missedStoops == 0 ? 0
                        : (missedStoops % 2 == 1 ? 1 : -1) * Math.min(4, 1.5 * missedStoops);
                Vec3 aim = at;
                if (offset != 0) {
                    Vec3 side = horizontal < 1e-4 ? new Vec3(1, 0, 0) : new Vec3(-dz, 0, dx).normalize();
                    aim = at.add(side.scale(offset));
                    if (passTicks == 1)
                        GameplayLog.limited(animal, "predator", "approach shifted", 100,
                                "approach shifted after misses={} side={} offset={} prey={}",
                                missedStoops, offset > 0 ? "right" : "left", Math.abs(offset), target.getUUID());
                }
                double height = clearHeight(aim);
                phase(Task.CHASE);
                fly(aim.add(0, height, 0), 1.2);
                if (task != Task.CHASE || prey != target) return;
                boolean high = animal.getY() >= at.y + Math.min(height, 2.5) - .3;
                if (cooled && seesPrey(target)
                        && (horizontal < 36 && (high || passTicks > 60) || horizontal < 9 && height < 2)) {
                    if (!play.playing() && !animal.hasReaction() && ticks - lastScreech >= SCREECH_GAP) {
                        lastScreech = ticks;
                        screech(target, "swoop");
                    }
                    setPass(Pass.STOOP);
                }
            }
            case STOOP -> {
                phase(Task.DIVE);
                if (play.stoopMove(target, horizontal)) return;
                if (!seesPrey(target)) {
                    if (horizontal < 1.0 || stoop.stalled(passTicks, animal.position().distanceTo(at), mouthReach())) {
                        withdraw("prey_hidden", target, at);
                        directFlight(animal.position().add(0, .8, 0), .85);
                    } else {
                        Vec3 heading = stoopHeading != null ? stoopHeading : flatUnit(at.subtract(animal.position()));
                        directFlight(levelCarryThrough(at, heading), 1.4);
                    }
                    return;
                }
                Vec3 contact = biteApproach(target);
                // Where a rise or another body stands in the straight line, the way in is over or round it.
                Vec3 leg = contact == null ? null : flightSweepClear(animal.position(), contact) ? contact : shelfApproach(contact);
                if (leg == null) {
                    if (!retaliation && hasRoof(at) && !play.playing()) {
                        preyEvidence.perceive(target, level().getGameTime(), PREY_MEMORY, false, false, false);
                        beginSearch(false);
                        if (beginSearchTactic()) { if (task != Task.LAND || roofTactic == RoofTactic.LAND_WALK_IN) start(); return; }
                    }
                    withdraw(contact == null ? "mouth_below_clearance" : "body_path_blocked", target, contact);
                    directFlight(animal.position().add(0, .8, 0), .85);
                    return;
                }
                // Record the dive's own forward approach heading before contact braking so pull-out never reverses (audit #4).
                if (horizontal > .25) stoopHeading = flatUnit(at.subtract(animal.position()));
                else if (stoopHeading == null) stoopHeading = flatUnit(animal.getDeltaMovement());
                if (mouthTouches(target) && biteTicks == 0) {
                    // The playful nip rolls its own cover miss; the hunting bite rolls here so the pass ends without a hold.
                    if (!play.playing() && coverMissed(target)) return;
                    if (hit(target)) return;
                    // A play nip releases and watches instead of pressing for an immediate second bite.
                    contactHold = !play.playing(); withdrawGoal = null; setPass(Pass.WITHDRAW);
                    if (!contactHold) phase(Task.CHASE);
                } else if (horizontal > 100 || stoop.stalled(passTicks, animal.position().distanceTo(contact), mouthReach())) {
                    withdraw("contact_missed", target, contact);
                    directFlight(animal.position().add(0, .8, 0), .85);
                } else if (leg != contact) {
                    directFlight(leg, 1.4);
                } else if (contact.subtract(animal.position()).horizontalDistanceSqr() < .25) {
                    // Arrived from a side: the mouth turns to the prey.
                    directFlightFacing(contact, 1.0, target);
                } else {
                    // Carry through horizontally at exact contact height once level so flightStep's braking never stalls the dive before mouth contact (WT-27).
                    directFlight(levelCarryThrough(contact, stoopHeading), 1.6);
                }
            }
            case WITHDRAW -> {
                if (play.watch(target)) return;
                if (contactHold && passTicks <= CONTACT_HOLD && seesPrey(target)) {
                    // Hold cleanly outside the prey's edge while facing it: never clip inside or reverse yaw (audit #4).
                    Vec3 hold = biteApproach(target, .50);
                    if (hold != null && flightSweepClear(animal.position(), hold)) {
                        phase(Task.DIVE); directFlightFacing(hold, .6, target); return;
                    }
                    contactHold = false;
                }
                phase(Task.CHASE);
                // A playful withdraw goes further and is allowed longer, so a toyed-with prey gets a real head start.
                double distance = play.withdrawDistance();
                if (withdrawGoal == null) {
                    // Carry the dive's recorded forward approach heading into a wide, banking climb instead of flipping
                    // around in place on braked CONTACT_HOLD velocity (user 12-07 & audit #4).
                    withdrawSide = -withdrawSide;
                    Vec3 moving = animal.getDeltaMovement().multiply(1, 0, 1);
                    Vec3 facing = animal.getLookAngle().multiply(1, 0, 1);
                    Vec heading = PredatorFlight.pullOutHeading(
                            stoopHeading == null ? null : new Vec(stoopHeading.x, 0, stoopHeading.z),
                            new Vec(moving.x, 0, moving.z));
                    Vec arc = PredatorFlight.withdrawArcPoint(heading, new Vec(facing.x, 0, facing.z),
                            withdrawSide, distance);
                    Vec3 arcPoint = animal.position().add(arc.x(), 0, arc.z());
                    // Capped at an ordinary dive's own ceiling above the prey's ground, not the body's current altitude:
                    // starting a withdraw already elevated (straight out of a lift's own hover) or repeating one after a
                    // miss must not ratchet the climb higher each time (review 12-07: SWAT chosen after a lift climbed
                    // 64->80 over five straight misses and never got low enough to even try its own approach again).
                    double ceiling = at.y + SWOOP_HEIGHT;
                    double goalY = Math.min(arcPoint.y + clearHeight(arcPoint), ceiling);
                    withdrawGoal = new Vec3(arcPoint.x, goalY, arcPoint.z);
                }
                fly(withdrawGoal, 1.5, Math.max(64, distance * distance + 16));
                int limit = play.withdrawLimit();
                if (task == Task.CHASE && prey == target
                        && (animal.distanceToSqr(withdrawGoal) < 1 || passTicks > CONTACT_HOLD + limit)) {
                    contactHold = false; withdrawGoal = null; setPass(Pass.APPROACH);
                }
            }
        }
    }

    /** A strike at prey in cover can miss it: deeper cover and a craftier prey raise the chance, and a miss spends the
     *  swoop's cooldown and pulls away instead of giving the hunter another roll on the next tick. Combat with a body that
     *  fights back is not a hunt and does not read the grass. Returns true when the strike was slipped. */
    boolean coverMissed(YukkuriEntity target) {
        if (retaliation) return false;
        double chance = PreyEyes.attackAvoidChance(animal, target);
        if (chance <= 0) return false;
        double roll = animal.getRandom().nextDouble();
        if (roll >= chance) return false;
        lastHit = ticks;
        withdraw("cover_missed", target, target.position());
        directFlight(animal.position().add(0, .8, 0), .85);
        GameplayLog.event(animal, "predator", "stoop cover_missed prey={} cover_concealment={} chance={} roll={}",
                target.getUUID(), PreyEyes.concealment(target), chance, roll);
        return true;
    }

    /** One bite or combat strike at the end of a stoop; returns true when a kill moved on to its eat pause. */
    private boolean hit(YukkuriEntity target) {
        if (!retaliation && play.playing()) return play.nip(target);
        biteTicks = 16;
        int since = ticks - lastHit; lastHit = ticks; hits++;
        missedStoops = 0;
        float before = target.getHealth();
        if (retaliation) {
            // Combat wounds but never creates a mouthful or alters nutrition.
            boolean accepted = target.hurtBiteWound(level().damageSources().mobAttack(animal), COMBAT_DAMAGE);
            if (accepted) { animal.life().spendEnergy(2); bittenPrey = target; bittenAt = level().getGameTime(); }
            GameplayLog.event(animal,"predator","combat strike target=#{} uuid={} accepted={} damage={} health={} -> {} alive={} pass={} since_last={}",
                    target.getId(),target.getUUID(),accepted,COMBAT_DAMAGE,before,target.getHealth(),target.isAlive(),hits,since);
            return false;
        }
        // The hunt's bite wounds only: nothing is swallowed while the prey runs, so the kill stays whole for the meal after it falls.
        boolean accepted = target.hurtBiteWound(level().damageSources().mobAttack(animal), BITE_DAMAGE);
        if (accepted) { animal.life().spendEnergy(2); bittenPrey = target; bittenAt = level().getGameTime(); }
        boolean goesOn = target.isAlive() && !target.body().dying();
        GameplayLog.event(animal,"predator","prey bite target=#{} uuid={} accepted={} damage={} health={} -> {} alive={} pass={} since_last={}",
                target.getId(),target.getUUID(),accepted,BITE_DAMAGE,before,target.getHealth(),target.isAlive(),hits,since);
        if (goesOn) return false;
        migration.noteMeal();
        rest(EAT_PAUSE, "prey_kill");
        return true;
    }

    /** Prey out of sight for a real interval is lost; any sight of it starts the count again. */
    private boolean lostPrey() {
        if (ticks % 5 != 0) return false;
        return madeOut(prey).age(level().getGameTime()) > PerchScore.lostAfter(animal.life().personality().trait(Trait.BOLDNESS));
    }
    void phase(Task next) {
        if(task!=next)GameplayLog.limited(animal,"predator","phase:"+next,100,"phase {} -> {}; prey={} elapsed={}",
                task,next,prey==null?"none":prey.getUUID(),ticks);
        task=next;
    }
    public void stop() { stop(false); }
    private void stop(boolean forceLanding) {
        play.endPlay("interrupted");
        endPadPush();
        if (animal.motor().owner() == carryOwner) animal.motor().cancel(carryOwner, "carry_stopped");
        carryAction = null;
        carryActionOutcome = null;
        visiting = null;
        if (tending != null) {
            // Whatever ended the care (calm, time, a higher need), this fall is attended: no fly-away and come-back cycle for the same young.
            if (level().getEntity(tending) instanceof YukkuriEntity young) tended.put(tending, young.childhood().fellAt());
            tendedChild = tending;
            tendedAt = level().getGameTime();
            tending = null;
        }
        // A search ends once: found, swept, or out of time. What it looked for is forgotten until it is perceived again (no repeat loop).
        if (task == Task.SEARCH_YOUNG) endYoungSearch();
        if (task == Task.BRANCH_HOP && animal.childhood().hopping()) animal.childhood().stopHop();
        if (task == Task.FIRST_FLIGHT && animal.childhood().nestling()) {
            GameplayLog.event(animal, "childhood", "first flight outcome={} feet={} energy={} hold={} tired={}",
                    animal.onGround() ? "interrupted" : "falling", animal.position(), animal.life().energy(),
                    hold(), wingsTired);
            animal.setPredatorFlying(false);
        }
        watchTicks = 0;
        lickTicks = 0;
        clearRoofState();
        takeoffExit = null;
        firstFlightCircuit = null;
        firstFlightLeg = 0;
        firstFlightLegTicks = 0;
        wingsTired = false;
        if (task == Task.FOUND) nestBuild.stop();
        if (task == Task.CARRY_YOUNG) {
            var held = carriedYoung();
            if (held != null) animal.family().carry().finish(held, "carry_interrupted");
        }
        if (!forceLanding && animal.predatorFlying() && !dryLanded() && canSustainFlight()) {
            cancelNestSearch();
            if (task != Task.LAND) {
                pendingRest = 0; restTicks = 0; eatRemains = null;
                if (task == Task.CARRY_YOUNG && broodPad() != null) landOffNest(broodPad());
                else landAvoidingFoe();
            }
            return;
        }
        carryChild = null;
        carryPauseTicks = 0;
        if(task!=Task.NONE)GameplayLog.event(animal,"predator","activity stopped; task={} prey={} elapsed={} health={}/{} energy={}",
                task,prey==null?"none":prey.getUUID(),ticks,animal.getHealth(),animal.getMaxHealth(),animal.life().energy());
        if (task == Task.LAND && animal.onGround()) {
            animal.component(YukkuriComponents.MOUTH).releaseItems(Purpose.NEST, 20);
            if (landingAvoid != null && animal.position().distanceToSqr(landingAvoid) > WITHDRAW_CLEARANCE_SQR)
                animal.setPanicTicks(0);
            if (landingAvoid != null && !recoveringFromBlow) scheduleBreakOff("withdrew");
        }
        landingAvoid = null;
        landingAvoidPad = null;
        refusedStands.clear();
        if (!carryingPrey()) { refusedDrops.clear(); activeDrop = null; dropTicks = 0; }
        cancelNestSearch();
        mode(false, "stopped");
        searchSweep = List.of();
        searchIndex = 0;
        searchLegTicks = 0;
        clearRoofState();
        task = Task.NONE; prey = null; food = null; corpse = null; territoryTarget = null; destination = null; restTicks = pendingRest = 0; eatRemains = null;
        migration.stopped();
        animal.getNavigation().stop(); animal.setPredatorFlying(false);
    }
    private void endPadPush() {
        if (clearingPad != null) {
            animal.motor().cancel(this, "pad_push_ended");
            clearingPad = null;
        }
    }
    public void interruptFounding() { if (task == Task.FOUND) stop(); }
    /** Hurt, fright, an order or fire ends the play and lets a held prey go. */
    public void interrupted() {
        interruptFounding();
        boolean endPlayPursuit = PredatorPlayMove.stopsOnInterrupt(task.pursuit(), play.playing(), play.teasing(), play.touchedPrey());
        play.endPlay("interrupted");
        if (endPlayPursuit) stop();
    }
    /** A predator that died mid-pin leaves no prey held under it. */
    public void releaseAtDeath() { play.endPlay("death"); }
    public CompoundTag save() {
        var tag = new CompoundTag(); tag.putString("Order", order.name());
        tag.putBoolean("NaturalSpawn", naturalSpawn); if (commander != null) tag.putUUID("Commander", commander);
        if (animal.level().getGameTime() < avoidTerritoryUntil) tag.putLong("AvoidTerritoryUntil", avoidTerritoryUntil);
        if (recoveringFromBlow && animal.level().getGameTime() < breakOffUntil) tag.putLong("BreakOffUntil", breakOffUntil);
        nestBuild.save(tag);
        migration.save(tag);
        if (lostNest != null && animal.level().getGameTime() < lostNestUntil) {
            var lost = new CompoundTag(); lost.putLong("Pos", lostNest.asLong()); lost.putLong("Until", lostNestUntil);
            tag.put("LostNest", lost);
        }
        return tag;
    }
    public void load(CompoundTag tag) {
        // Vanilla may restore the former shared range from Attributes before this component loads.
        var followRange = animal.getAttribute(Attributes.FOLLOW_RANGE);
        if (EcologyRoutines.predator(animal) && followRange != null && followRange.getBaseValue() == 16)
            followRange.setBaseValue(32);
        stop(); try { order = Order.valueOf(tag.getString("Order")); } catch (IllegalArgumentException ignored) { order = Order.NATURAL; }
        commander = tag.hasUUID("Commander") ? tag.getUUID("Commander") : null;
        naturalSpawn = tag.getBoolean("NaturalSpawn");
        avoidTerritoryUntil = tag.getLong("AvoidTerritoryUntil");
        breakOffUntil = tag.getLong("BreakOffUntil");
        recoveringFromBlow = breakOffUntil > animal.level().getGameTime();
        blowLicked = false;
        lickTicks = 0;
        searchSpot = searchAway = null;
        aerialSearchDone = false;
        searchLaps = 0;
        roofAttempts = new Attempts(5);
        roofAttemptsSpot = null;
        clearRoofState();
        nestBuild.load(tag);
        migration.load(tag);
        failedVisits.clear();
        var lost = tag.getCompound("LostNest");
        lostNest = lost.contains("Pos") ? BlockPos.of(lost.getLong("Pos")) : null;
        lostNestUntil = lost.getLong("Until");
    }
    /** The predator's Goal: an executor of the body's one chooser. Its offers are {@link #offers}; what it was chosen for runs as {@link #tickGoal}. */
    public static final class PredatorExecutor extends DriveGoal {
        private final YukkuriEntity animal;
        public PredatorExecutor(YukkuriEntity animal) { super(animal); this.animal = animal; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override protected boolean eligible() { return animal.predator().eligible(); }
        @Override protected List<Desire> wants() { return animal.predator().offers(); }
        @Override public Commitment commitment() { return animal.predator().commitment(); }
        @Override public boolean stillValid() { return animal.predator().stillValid(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return animal.predator().begin(offer); }
        @Override public ExecutorGate.Step advance() { return animal.predator().advance(); }
        @Override public void end(String reason) { animal.predator().end(reason); }
    }
}
