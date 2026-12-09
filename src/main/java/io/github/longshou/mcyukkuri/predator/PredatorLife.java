package io.github.longshou.mcyukkuri.predator;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.predator.PredatorFlight.Task;
import io.github.longshou.mcyukkuri.predator.PredatorFlight.Visit;
import static io.github.longshou.mcyukkuri.predator.PredatorFlight.OTHER_TASK_LIMIT;
import java.util.function.Predicate;

import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.coordination.DeadlineMap;
import io.github.longshou.mcyukkuri.world.SearchBudget;
import io.github.longshou.mcyukkuri.world.SearchBudget.Result;

import io.github.longshou.mcyukkuri.mind.EmotionEvent;

import io.github.longshou.mcyukkuri.life.CombatCourage;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.EcologyRoutine;
import io.github.longshou.mcyukkuri.life.EcologyRoutines;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import net.minecraft.world.entity.EntityDimensions;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.body.FillingResource;
import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.SceneHold;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.human.HumanCommerce;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.settlement.DenBarrier;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import java.util.Comparator;
import java.util.EnumSet;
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
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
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
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.motor.action.Push;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.ShelfApproach;
import io.github.longshou.mcyukkuri.motor.geom.SweptBody;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.EventHooks;

/** A bounded, interruptible hunt. Movement uses the engine's flying paths and block collision. */
public final class PredatorLife implements EcologyRoutine, MotorOwner {
    /** Acquisition stays within a loaded local view; an active hunt uses bounded path segments to continue past it. */
    private static final double HUNT_RANGE = 60;
    /** Prey this close is taken before carrion; below this nutrition (the same line a foul corpse is still eaten at) carrion comes first. */
    private static final double NEAR_PREY_RANGE = 24, CARRION_NUTRITION = 15;
    /** Leave margin below the predator-only follow range so a moving target is still reachable by each path search. */
    private static final double FLIGHT_PATH_SEGMENT = 24;
    private static final double PATROL_RADIUS = 60;
    /** Prowl: spots within 8 blocks (the reach of one look around), walked at the pace of a walk to carcass, with a one second look at each. */
    private static final int PROWL_RADIUS = 8, PROWL_LOOK = 20;
    private static final double PROWL_SPEED = .85;
    public enum Order { NATURAL, PEACEFUL, HUNT, RETURN }
    /** One attack run: climb above the target, stoop onto it, pull away, circle back (project design, after the Phantom's swoop). */
    private enum Pass { APPROACH, STOOP, WITHDRAW }
    /** A combat strike (driving off a blocker) hurts 1.5 so the blocker survives several passes (project design). The tearing bite of a
     *  hunt hurts 2.5: four bites fell a healthy adult, which is what a hungry hunter has to finish before it eats. A hunt's bite only
     *  wounds: the flesh stays on the prey's body and is eaten from the remains after it falls (playtest 11-25, WT-06). */
    private static final float BITE_DAMAGE = 2.5f, COMBAT_DAMAGE = 1.5f;
    /** Ticks a predator stays and eats after the kill, and stays settled after a combat kill (project design). */
    private static final int EAT_PAUSE = 160, KILL_PAUSE = 100;
    private static final int SWOOP_GAP = 40, CONTACT_HOLD = 5;
    /** Horizontal reach (blocks) inside which a hunter below its rest line still finishes a prey it has already wounded: the 6-block pull-away
     *  after a bite plus a wounded young's flight meanwhile (project design). Beyond it the exhaustion end applies. */
    private static final double FINISH_REACH = 12;
    /** A 6-block pull-away with up to 4.5 blocks of lift needs time to accelerate and brake. */
    private static final int WITHDRAW_LIMIT = 64;
    private static final double SWOOP_HEIGHT = 4.5;
    /** The nutrition band below {@link #huntLine()} where a landed contact plays instead of killing: the ordinary span,
     *  widened by a patient self-control (ramp 25..85) and by a bold, friendly willingness (boldness+friendliness
     *  average, ramp 30..80). A hungrier hunter (nutrition under the widened floor) hunts as it always has. */
    private static final double PLAY_SPAN_BASE = 15, PLAY_SPAN_PATIENT = 15, PLAY_SPAN_WARMTH = 10;
    /** Play-tick budget, same shift: a hunter at the comfortable (huntLine) edge of the band gets the full budget, one
     *  at the hungry (floor) edge gets half, and a patient, sociable hunter gets more of either. */
    private static final int PLAY_TICKS_BASE = 240, PLAY_TICKS_PATIENT = 180, PLAY_TICKS_WARMTH = 120;
    /** The playful withdraw gives the prey a real head start: further and longer than the ordinary pull-away. */
    private static final double PLAY_WITHDRAW_DISTANCE = 10;
    private static final int PLAY_WITHDRAW_LIMIT = 120;
    /** A play nip is a light bite and a wing swat a blunt blow (user 12-08: "轻咬伤害 1.25、拍打 1.5 钝伤（仍可致死）"):
     *  a healthy 10-health young takes eight nips where the tearing bite needs four, and either can still finish a worn
     *  prey (user 12-06: play may kill, the kill is eaten). */
    private static final float NIP_DAMAGE = 1.25f, SWAT_DAMAGE = 1.5f;
    /** Where a nip's low pass cuts in: slightly ahead of the prey's run (in the hunter's own body widths) and a fixed
     *  berth (blocks) to its side, outside the 2 blocks within which a quick turn reads as a snap, so the hunter overtakes
     *  it low with its body already held on it and then closes in sideways to a visible hover at its front flank. */
    private static final double NIP_LEAD = 1.1, NIP_BERTH = 2.5;
    /** Horizontal surface standoff for a nip's hover pause and its darting peck beat (blocks). */
    private static final double NIP_HOVER_GAP = .35, NIP_PECK_GAP = .10;
    /** The swat's level pass along the prey's flank (project design: a side skim, never the stoop), in blocks: the run-in
     *  before the prey, the gap kept between the two bodies side by side, the skim sweep speed (brisk enough to overtake
     *  a fleeing prey through windup), the run-out beyond the prey, and the sweeping wing's reach out of the body's side. */
    private static final double SKIM_RUN_IN = 4, SKIM_GAP = .08, SKIM_SWEEP_SPEED = 1.1, SKIM_RUN_OUT = 3,
            WING_REACH = .50;
    /** The authored playful clips; their beat timings are read from {@link ClipMarkers}, never restated here. */
    private static final String SWAT_CLIP = "predator_tease_swat", PIN_CLIP = "predator_tease_pin", DROP_CLIP = "predator_tease_drop",
            NIP_CLIP = "predator_tease_nip";
    private final YukkuriEntity animal;
    private final NestBuild nestBuild;
    private final StoopProgress stoop = new StoopProgress();
    private BlockPos lostNest;
    private long lostNestUntil;
    private Task task = Task.NONE;
    private Visit visiting;
    private final DeadlineMap<Visit> failedVisits = new DeadlineMap<>();
    private Order order = Order.NATURAL;
    private UUID commander;
    private YukkuriEntity prey;
    private ItemEntity food;
    private RemainsEntity corpse;
    private Vec3 destination;
    private BlockPos landingStand;
    /** Stands whose flight this landing attempt already had refused; offering the same one again cannot change the outcome. */
    private final Set<BlockPos> refusedStands = new HashSet<>();
    private BlockPos lastDryStand;
    private long nextLandingSearch;
    private int landingSearchRadius = 8;
    private Long lastPerch, previousPerch;
    private int watchTicks;
    private long nextPerchSearch;
    private int ticks, cooldown, biteTicks, patrolWait = 160, reactWait, restrainWait, prowlPause;
    /** A beaten fighter's landing search keeps this far from the body that beat it. */
    private static final int WITHDRAW_CLEARANCE_SQR = 256;
    private static final double ARMED_PREY_PENALTY = 60;
    private Vec3 landingAvoid;
    /** Combat (true) is a continuous defensive fight that never feeds or depends on hunger; predation (false) is bite, then eat. */
    private boolean retaliation;
    private Pass pass = Pass.APPROACH;
    private int passTicks, lastHit = -SWOOP_GAP, hits, restTicks, pendingRest, unseenTicks;
    /** Where the hunter last made out its prey: prey hidden in cover that it cannot make out ({@link PreyEyes#seen}) is looked for there, not where it really stands. */
    private Vec3 madeOut;
    private YukkuriEntity madeOutPrey;
    /** Stoops since the last landed bite that pulled away without one; each one moves the next approach to the other side. */
    private int missedStoops;
    private String restReason = "";
    private boolean contactHold;
    /** The current withdraw follows a stoop that found no bite (blocked or missed), not a landed strike. */
    private boolean thwarted;
    private String shownBeat = "";
    private Vec3 withdrawGoal;
    /** The current direct flight command, consumed by travel after the engine has updated its controls. */
    private Vec3 flightGoal;
    private Vec3 takeoffExit;
    private double flightSpeed;
    private int flightGoalTick = -1;
    private RemainsEntity eatRemains;
    private Push clearingPad;
    private LivingEntity territoryTarget, warnedIntruder;
    private BlockPos drivenFrom;
    private long avoidTerritoryUntil;
    private YukkuriEntity bittenPrey;
    private long bittenAt;
    /** Prey with an owner that has already been reported to that owner (game time until which the alert is quiet). */
    private static final DeadlineMap<UUID> ALERTED = new DeadlineMap<>();
    private boolean naturalSpawn;
    /** True from the start of a not-very-hungry pursuit through its play budget: the whole pursuit reads as play, every
     *  landed contact is a play move, and the withdraw leg is the longer, lazier playful one. Decided once per pursuit
     *  ({@link #intendPlay}); its budget clock starts at the first landed play move ({@link #beginPlayClock}). */
    private boolean playful, playStarted;
    private int playNips, playStart, playUntil;
    /** The move this pass's play takes and the one before it (anti-repetition). */
    private PredatorPlayMove.Move playMove, lastPlayMove;
    /** Ticks into the nip clip (wind-back -> peck -> recoil -> head-cock sway), -1 outside it; whether its peck landed. */
    private int nipTicks = -1;
    private boolean nipDealt;
    /** Ticks into the pre-peck teasing hover pause right in front of the prey, -1 outside it. */
    private int nipHoverTicks = -1;
    /** Ticks left hanging back and watching the just-released prey before the next pass is picked; -1 outside it. */
    private int nipWatchTicks = -1;
    /** The swat pass's own level line (the prey rides on its right); null outside a swat pass. */
    private Vec3 skimHeading;
    /** Horizontal unit heading recorded during the stoop/skim before contact braking, seeding the withdraw arc (audit #4). */
    private Vec3 stoopHeading;
    /** Alternates each withdraw so the wide bank does not always turn the same way. */
    private int withdrawSide = 1;
    /** Ticks into the current wing swat, -1 outside one; whether its one impact has been resolved. */
    private int swatTicks = -1;
    private boolean swatHit;
    /** The predator's pin in progress; the motor owns the actual hold and the prey's own goal reads it. */
    private Pin activePin;
    /** She came down to the ground for a pin; she takes off again once that pin is over, however it ended. */
    private boolean pinGrounded;
    /** Ticks she has walked toward a pin's pounce since landing; past {@link #PIN_WALK_LIMIT} the pin is missed. */
    private int pinWalkTicks;
    private static final int PIN_WALK_LIMIT = 60;
    /** The lift-and-drop after a snatch: -1 outside it, the stage (0 climb, 1 hover, 2 drop clip), the prey's own ground and the taunting hover left. */
    private int liftTicks = -1, liftStage, liftHover;
    private double liftGround;

    public PredatorLife(YukkuriEntity animal) { this.animal = animal; nestBuild = new NestBuild(animal, this); }
    /** Owner alerts never outlive their server. */
    public static void resetAlerts() { ALERTED.clear(); }
    public static void forget(Set<UUID> ids) { for (UUID id : ids) ALERTED.remove(id); }
    public boolean active() { return task != Task.NONE; }
    /** True while actively pursuing prey (takeoff, chase, dive), separate from feeding/scavenging. */
    public boolean pursuing() { return task.pursuit(); }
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
            case FIRST_FLIGHT, BROOD_FLIGHT, DELIVER, VISIT_YOUNG -> Behaviors.PREDATOR_FLY;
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
        // activity face keeps strongFace() true and the arbiter drops those faces as a decorative ambient (FacePrecedence).
        return (task == Task.SCAVENGE || task == Task.EAT) && animal.life().mealTicks() > 0 ? "" : face;
    }
    /** The face the hunt beat owns, before a meal yields it (what {@link #hunting} reads too). */
    private String huntFace() {
        // A playful pursuit (decided as it begins) holds the one amused fanged smile through the whole tease: the takeoff and
        // the first low pass, the dive, the swat, the pin, the lift, the nip and the watch after it. Never the hunting stare
        // or bite, so no angry low pins the face gate under the smile (design j7 tease-distinct, note 3).
        if (playful || liftTicks >= 0 || swatTicks >= 0 || activePin != null && activePin.contacted() || nipTicks >= 0 || nipWatchTicks > 0)
            return StateOverrides.activity("hunt.tease");
        // A kill stoop holds one focused face from takeoff through the dive; only the contact bite changes it, once.
        String bite = StateOverrides.activity("hunt.bite");
        if (biteTicks > 0 && (task == Task.CHASE || task == Task.DIVE)) return bite;
        // The finishing stoops after a play (its budget spent): the hunter is no hungrier and no less amused, only done with
        // the game, so it keeps the smile up to each kill bite instead of snapping to the hunting stare (design j7 note 3:
        // no angry stare anywhere in a playful pursuit). A real fight it is drawn into (retaliation) shows the stare.
        if (playNips > 0 && !retaliation && prey != null && (task == Task.TAKEOFF || task == Task.CHASE || task == Task.DIVE))
            return StateOverrides.activity("hunt.tease");
        return switch (task) {
            case TAKEOFF, CHASE -> prey == null ? "" : huntStare();
            case DIVE -> huntStare();
            case THREAT_DIVE -> bite;
            case SCAVENGE, EAT -> feedFace();
            // Landing to eat (a kill of its own hunt or a fight, carrion): the feeding face, whichever rest brought her down; a full
            // hunter lands content, as it chews (the eat pause does not feed a body past 75).
            case LAND -> pendingRest > 0 ? feedFace() : "";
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
        String face = activityFace();
        if (face.isEmpty()) { shownBeat = ""; return; }
        String beat = pass == Pass.WITHDRAW && thwarted && (task == Task.CHASE || task == Task.TAKEOFF) ? "thwarted" : activity();
        String key = beat + "/" + shown;
        if (key.equals(shownBeat)) return;
        shownBeat = key;
        GameplayLog.event(animal, "predator", "beat={} face={} line=none declared={} boldness={} nutrition={} health={}/{}",
                beat, shown, face, animal.life().personality().boldness(), animal.life().nutrition(), animal.getHealth(), animal.getMaxHealth());
    }
    public String animation() {
        if (task == Task.WARN || task == Task.YIELD_TERRITORY) return Behaviors.PREDATOR_FLAP;
        if (task == Task.FLAP && watchTicks > 0) return Behaviors.PREDATOR_FLAP;
        if (animal.fallDistance > 0 && animal.childhood().nestling() && animal.childhood().wingPractice() > 0
                && !animal.family().awaitingLanding()) return Behaviors.PREDATOR_FLAP;
        if (task == Task.PERCH && watchTicks > 0) return Behaviors.PREDATOR_PERCH;
        if (task == Task.FOUND) return nestBuild.animation();
        if (task == Task.LAND && animal.predatorFlying()) return animal.isInWaterOrBubble() ? "predator_fly" : "predator_land";
        // A playful stoop owns its authored clip: the swat through windup, impact and recover, the pin from its pounce to its
        // release, the drop at the end of a lift.
        if (liftTicks >= 0 && liftStage >= 2) return DROP_CLIP;
        if (swatTicks >= 0) return SWAT_CLIP;
        if (activePin != null) return activePin.contacted() ? PIN_CLIP : YukkuriAction.HOP_LEG.id();
        if (nipTicks >= 0) return NIP_CLIP;
        if (biteTicks > 0) return "predator_bite";
        if (!animal.predatorFlying()) return null;
        // A nip's and a swat's passes come in level and low, flown, never the nose-down stoop of a kill.
        boolean level = playMove == PredatorPlayMove.Move.NIP || playMove == PredatorPlayMove.Move.SWAT;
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
        stop(); order = requested; commander = player.getUUID(); cooldown = 0;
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
    private boolean restrain() {
        if (restrainWait > 0 || !obedient() || animal.isCommandPlaying() || animal.life().isSleeping()) return false;
        var tempting = level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(10), y -> huntable(y, false) && HumanCommerce.protectedAnimal(y) && animal.hasLineOfSight(y))
                .stream().min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
        if (tempting == null) return false;
        restrainWait = 1200; PetScenes.act(animal, "restrain", "neutral", "predator_restrain", 60, tempting);
        return true;
    }
    /** The owner of a yukkuri that a predator has started to chase hears of it; a pet near its owner runs to them. */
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
        if (!prey.life().isSleeping() && owner.distanceToSqr(prey) <= 256) { prey.mind().felt(EmotionEvent.FRIGHTENED); Performances.play(prey, "fear.predator_near", Facts.of("afraid")); }
    }
    private ServerLevel level() { return (ServerLevel)animal.level(); }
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
                && !animal.operations().active() && !animal.isOnFire() && !animal.life().isSleeping();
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
                && !animal.isInWaterOrBubble() && !animal.isOnFire();
    }
    public boolean wantsHunt() {
        return huntAllowed(huntEnergyLine()) && animal.life().nutrition() < huntLine();
    }
    /** Stamina a new hunt needs: the personality and hunger range of {@link PredatorStamina}, not one number. */
    private double huntEnergyLine() {
        return PredatorStamina.huntLine(animal.life().personality().boldness(), HungerDrive.reachScale(animal.life().nutrition()) - 1);
    }
    private boolean hungry() { return animal.life().canEat() && animal.life().nutrition() < huntLine(); }
    /**
     * A hungry hunter too spent to pounce lies down where it stands unless it has a real nest home it can still fly back to
     * (the life sleep takes it, and its hunger no longer wakes it): below its rest line, and once asleep for the whole sleep
     * (the life sleep's own hunger wake ends it), not a one-second nap that a fast sleep refill would end at the hunt line.
     * A temporary roof cover (naturalHome) is not a nest, and a hunter already at its nest or too spent to fly home still rests where it stands.
     */
    public boolean spent() {
        if (!EcologyRoutines.predator(animal) || !animal.family().adult() || !hungry()) return false;
        if (animal.life().isSleeping()) return true;
        var home = animal.life().homeStand();
        if (home != null && !animal.life().naturalHome() && !Task.RETURN.needsLanding(animal.life().energy())
                && !atHome(home)) return false;
        return animal.life().energy() < restLine();
    }
    private double restLine() { return PredatorStamina.restLine(animal.life().personality().boldness()); }
    /**
     * A hunt already under way does not end on food already swallowed or on hunger: the hunter sees the kill through, then eats it.
     * Only the real stops end it: a prey it can no longer see (lostPrey), a refuge or a defender (huntable), a broken will or a new
     * order (here), and its own stamina (the landing in PredatorFlight at its rest line).
     */
    private boolean stillHunting() {
        return huntAllowed(finishing() ? finishFloor() : PredatorFlight.REST_ENERGY);
    }
    /** A hunter below its rest line that has already wounded this prey, close by, does not fly off tired: it keeps stooping at it, low, until it is dead, out of reach, or down to its finish floor. */
    private boolean finishing() {
        double energy = animal.life().energy();
        return closing() && energy < PredatorFlight.REST_ENERGY && energy >= finishFloor();
    }
    private double finishFloor() { return PredatorStamina.finishFloor(animal.life().personality().boldness()); }
    /** A pursuit that has already wounded its prey, still alive within finishing reach, is not ended by the fixed activity clock: a
     *  wounded prey left behind only bleeds out unseen. Stamina bounds it (the hunter lands cleanly at its finish floor, or when the prey is out of reach). */
    private boolean closing() {
        return task.pursuit() && !retaliation && prey != null && hits > 0 && prey.isAlive()
                && prey.getHealth() < prey.getMaxHealth()
                && animal.position().subtract(prey.position()).horizontalDistanceSqr() <= FINISH_REACH * FINISH_REACH;
    }
    /** Everything hunting needs besides hunger; stamina below the given floor is where the hunter must land instead. */
    private boolean huntAllowed(double energy) {
        return ready() && animal.family().adult() && animal.life().energy() >= energy
                && CombatCourage.willing(animal) && order() != Order.PEACEFUL && order() != Order.RETURN;
    }
    /** Nutrition under which a new hunt is worth starting; being fed by the prey does not raise it (see stillHunting). */
    private double huntLine() {
        boolean midday = wildAdult() && PerchScore.midday(level().getDayTime(), !level().isRaining());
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
        // Repeated hits from the same attacker acknowledge the existing defence without restarting its phase or deadline.
        if (retaliation && prey == attacker && retaliationReady()) return true;
        if (!retaliationReady() || !visibleHuntable(attacker, true)
                || !canFlyTo(attacker.blockPosition()) || !safeHuntDestination(attacker)) {
            GameplayLog.limited(animal,"predator","retaliation_refused",200,
                    "retaliation refused; attacker={} health={}/{} energy={} order={} ready={}", () -> new Object[]{
                        attacker==null?"none":attacker.getUUID(),animal.getHealth(),animal.getMaxHealth(),animal.life().energy(),order(),retaliationReady()});
            return false;
        }
        interruptFounding();
        prey = attacker; food = null; corpse = null; destination = null;
        task = Task.TAKEOFF; mode(true, "struck_by " + attacker.getUUID());
        // The Goal may already be running for a previous target; reset its shared pursuit setup now.
        start();
        return true;
    }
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
        if (!active() && cooldown > 0) return "cooldown";
        return "none";
    }
    public boolean mayHunt(YukkuriEntity target) { return visibleHuntable(target, true) && safeHuntDestination(target); }
    private boolean safeHuntDestination(YukkuriEntity target) {
        if (target == null) return false;
        if (!target.isInWaterOrBubble()) return true;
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
    /** Whether the target remains legally huntable; respect=false ignores the protection an educated predator honours. */
    private boolean huntable(YukkuriEntity target, boolean respect) {
        if (target == animal || !target.isAlive() || target.body().dying() || target.isInvulnerable() || EcologyRoutines.predator(target)
                || EcologyRoutines.house(target) || target.isPassenger() && !heldForPlay(target) || target.operations().active()
                || target.getScale() * target.growthScale() > animal.getScale() * animal.growthScale() * 1.35) return false;
        if (target.mind().foulFilling() && animal.life().nutrition() >= 15) return false;
        // Educated animals respect protected pets; uneducated ones retain the wild risk after purchase.
        if (respect && obedient() && HumanCommerce.protectedAnimal(target)) return false;
        if (animal.family().caresFor(target) || target.getUUID().equals(animal.family().partner())) return false;
        var shelter = target.habitat().shelter();
        if (shelter != null && shelter.owns(target.getUUID()) && shelter.sound() && shelter.contains(target.blockPosition())) return false;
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
    @Override public void passiveTick() {
        releaseStaleHold();
        if (naturalSpawn && !SceneHold.held(animal)) { // a scene hold defers the one-shot nest request until release
            naturalSpawn = false;
            placeInitialNest();
        }
        if (bittenPrey != null && level().getGameTime() - bittenAt >= 100) bittenPrey = null;
        if (cooldown > 0) cooldown--;
        if (biteTicks > 0) biteTicks--;
        if (nipTicks >= 0 && ++nipTicks >= ClipMarkers.of(NIP_CLIP).length()) nipTicks = -1;
        if (patrolWait > 0) patrolWait--;
        if (reactWait > 0) reactWait--;
        if (restrainWait > 0) restrainWait--;
        if (active() && !runnable()) stop();
        if (!animal.blockPosition().equals(lastDryStand) && dryLanded()) lastDryStand = animal.blockPosition();
        if (animal.predatorFlying() && !active()) {
            if (dryLanded() || !canSustainFlight()) animal.setPredatorFlying(false);
            else land();
        }
        if (animal.predatorFlying() && !canSustainFlight()) {
            GameplayLog.limited(animal, "predator", "flight_incapable", 200,
                    "flight lost reason=body_or_energy energy={} health={}", animal.life().energy(), animal.getHealth());
            animal.setPredatorFlying(false);
            stop();
        }
        if (animal.inert()) { cancelNestSearch(); return; }
        if (animal.predatorFlying() && animal.tickCount % 20 == 0)
            animal.life().spendEnergy(Math.min(1, animal.life().energy()));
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
        var old = level.getBlockState(cell);
        var above = cell.above();
        var roof = level.getBlockState(above);
        boolean clearAbove = site.clearing().contains(above);
        if (clearAbove && !level.setBlock(above, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) return false;
        boolean placed = ((LargeNestBlock) ModBlocks.PREDATOR_NEST.get()).placeNatural(level, cell, Direction.NORTH);
        var actual = placed ? CanopySite.inspect(level, animal, cell) : null;
        if (actual != null && animal.life().assignHome(GlobalPos.of(level.dimension(), cell))) {
            Motor.relocate(animal, actual.pad(), SurfaceApproach.yaw(actual.pad(), actual.stand()), "spawn_nest_perch");
            return true;
        }
        if (placed) level.setBlock(cell, old, Block.UPDATE_ALL);
        if (clearAbove) level.setBlock(above, roof, Block.UPDATE_ALL);
        return false;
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
        return lostNest != null && level().getGameTime() < lostNestUntil && lostNest.distSqr(site) <= 16 ? .5 : 0;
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
        if (naturalSpawn || task == Task.FOUND || nestBuild.wantsSurvey()) { cancelNestSearch(); return Result.DEFERRED; }
        if (nestSearch != null && !nestSearch.current(level, animal)) cancelNestSearch();
        if (nestSearch == null) nestSearch = new PredatorNestSearch(level, animal, false);
        var result = nestSearch.advance(animal, pos -> false, pos -> 0);
        if (result != Result.DEFERRED) cancelNestSearch();
        return result;
    }
    private boolean canUse() {
        if (active()) return runnable();
        if (EcologyRoutines.predator(animal) && needsBroodFlight() && hasAirExit()) {
            destination = animal.family().canopyBirth().stand();
            task = Task.BROOD_FLIGHT;
            return true;
        }
        if (naturalSpawn || !ready()) return false;
        if (animal.childhood().nestling()) {
            if (animal.status().identity().wild() && choosePractice()) return true;
            if (cooldown > 0 || !animal.family().canEatIndependently()) return false;
            if (chooseFeeding()) return true;
            cooldown = 20;
            return false;
        }
        if (carryingPrey()) {
            if (!canSustainFlight() || provisionChild() == null) { releasePrey(null); return false; }
            if (cooldown > 0 || Task.DELIVER.needsLanding(animal.life().energy()) || !hasAirExit()) return false;
            task = Task.DELIVER;
            return true;
        }
        if (familyMealDue()) return false;
        var grounded = groundedChildren(broodPad());
        var visit = groundVisit(grounded);
        if (visit != null) {
            visiting = visit.course();
            destination = visit.stand();
            task = Task.VISIT_YOUNG;
            return true;
        }
        if (cooldown == 0 && chooseTerritoryWarning()) return true;
        // A hungry hunter eats the kill at hand before it flies back to its roost: the meal the hunt was for is never skipped.
        if (cooldown == 0 && order() != Order.RETURN && chooseCarrion()) return true;
        if (!hasAirExit()) return false;
        var home = animal.life().homeStand();
        boolean wildAdult = wildAdult();
        boolean roost = wildAdult && needsRoost(home);
        // A parent with its own seat in the shared nest goes home to sleep beside the young it rears; only a parent with no seat
        // there keeps provisioning (or roosts on a covered branch, see needsRoost).
        if (home != null && !roost && (hasNestSeat() || provisionChild() == null) && !Task.RETURN.needsLanding(animal.life().energy())
                && (order() == Order.RETURN || (!animal.life().naturalHome() || !hungry())
                        && (animal.life().energy() < 35 || level().isNight() || level().isRaining()))
                && !atHome(home)) {
            if (admitReturn(home)) return true;
            // Its seat is only covered for now: it waits on a branch beside the nest (perch) instead of giving the night away.
            // Chosen here, beside the refused return and before the after-stop cooldown, or another plan takes the body first.
            if (wildAdult && (level().isNight() || level().isRaining()) && !animal.life().hasUrgentNeed() && waitsForRoom(home)
                    && level().getGameTime() >= nextPerchSearch) {
                destination = PerchSearch.find(animal, home, lastPerch, previousPerch, false);
                nextPerchSearch = level().getGameTime() + 200;
                if (destination != null) { task = Task.PERCH; return true; }
            }
        }
        double pressure = animal.onGround() ? nestBuild.framePressure() : 0;
        if (cooldown > 0 && pressure == 0) return false;
        if (animal.life().energy() < 20) return chooseProwl();
        if (chooseLeftovers()) return true;
        // If even an available meal would lose, skip the food searches. Otherwise let a real target compete.
        boolean seekFood = !FoundingFrame.chooseWork(pressure, animal.life().nutrition(), true);
        if (seekFood && chooseFeeding()) return true;
        if (!grounded.isEmpty() && animal.distanceToSqr(grounded.getFirst()) <= 4) {
            animal.getLookControl().setLookAt(grounded.getFirst(),20,20);
            return false;
        }
        if (seekFood && wantsHunt() && restrain()) { cooldown = 20; return false; }
        if (pressure > 0) { task = Task.FOUND; return true; }
        if (animal.onGround()) {
            var nestWork = nestBuild.surveyAdmission().chooseWork(this::chooseLeftovers);
            if (nestWork != Task.NONE) { task = nestWork; return true; }
        }
        if (wildAdult && !nestBuild.wantsSurvey() && !animal.life().hasUrgentNeed()
                && (roost || animal.life().energy() >= 35 && !level().isNight() && !level().isRaining())
                && level().getGameTime() >= nextPerchSearch) {
            destination = PerchSearch.find(animal, home == null ? animal.blockPosition() : home, lastPerch, previousPerch, roost);
            nextPerchSearch = level().getGameTime() + 200;
            if (destination != null) { task = Task.PERCH; return true; }
        }
        if (patrolWait == 0 && order() != Order.RETURN && animal.family().adult() && animal.life().energy() > 45
                && !level().isNight() && !level().isRaining()) {
            var center = home == null ? animal.position() : Vec3.atBottomCenterOf(home);
            double angle = animal.getRandom().nextDouble() * 2 * Math.PI;
            double distance = 12 + animal.getRandom().nextDouble() * (PATROL_RADIUS - 12);
            var pos = BlockPos.containing(center.add(Math.cos(angle) * distance, 2 + animal.getRandom().nextInt(2), Math.sin(angle) * distance));
            if (canFlyTo(pos)) {
                patrolWait = 240 + animal.getRandom().nextInt(200);
                destination = Vec3.atCenterOf(pos); task = Task.PATROL; return true;
            }
            patrolWait = 80;
        }
        cooldown = 20;
        return chooseProwl();
    }
    /**
     * A hungry hunter with no prey or remains in sight and nothing better to do walks on instead of standing in a hungry droop: a slow
     * search of the ground around it, one leg at a time (see {@link #prowl}). Not while it is about to lie down (spent), not in the
     * air or the water.
     */
    private boolean chooseProwl() {
        if (!hungry() || order() == Order.RETURN || !dryLanded() || spent() && animal.life().wantsRest()) return false;
        var spot = spent() ? prowlRestSpot() : LandRandomPos.getPos(animal, PROWL_RADIUS, 3);
        if (spot == null) { cooldown = 20; return false; }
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
     * patrol flight, a visit to a grounded young or another prowl leg all still get their turn. On the way it looks for remains and prey
     * the way the idle pass does ({@link #chooseCarrion}, {@link #chooseFeeding}: the hunt still needs its stamina line) and hands over
     * to what it finds; it ends early when it is fed, when it must lie down (the life sleep takes it), or when the ground in front of it
     * is blocked (the next prowl picks another spot).
     */
    private void prowl() {
        if (!hungry() || !dryLanded() || spent() && animal.life().wantsRest()) { stop(); return; }
        if (ticks % 20 == 0 && (chooseCarrion() || chooseFeeding())) {
            GameplayLog.event(animal,"predator","prowl found task={} prey={} nutrition={} energy={} elapsed={}",
                    task,prey==null?"none":prey.getUUID(),animal.life().nutrition(),animal.life().energy(),ticks);
            start();
            return;
        }
        if (prowlPause > 0) {
            SurfaceApproach.halt(animal);
            if (--prowlPause == 0) stop();
            return;
        }
        switch (SurfaceApproach.walkResult(animal, destination, null, PROWL_SPEED)) {
            case ARRIVED -> prowlPause = PROWL_LOOK;
            case BLOCKED -> stop();
            default -> { }
        }
    }
    private boolean slowChild(YukkuriEntity target) {
        return !target.family().adult() && !target.family().subadult()
                && target.getAttributeValue(Attributes.MOVEMENT_SPEED) < Gait.GROUND_ATTRIBUTE;
    }
    public boolean practisingHop() { return task == Task.BRANCH_HOP; }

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
        var branches = new ArrayList<Vec3>();
        for (var side : Direction.Plane.HORIZONTAL) {
            var at = besideFootprint(pad, side);
            if (!CanopySite.tree(level().getBlockState(at.below()))) continue;
            var feet = landingFeet(at);
            if (feet != null && !SurfaceApproach.at(animal, feet)) branches.add(feet);
        }
        young.restWings();
        if (young.readyToFly() && !branches.isEmpty() && hasAirExit() && (onPad || onBranch || firstFlightLift() > Ballistic.GRAVITY)) {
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
    private double firstFlightLift() {
        return flightAcceleration() * Math.sqrt(animal.childhood().wingPractice()) * BodyAbility.fitness(animal);
    }
    /** Remains a hungry hunter can see at hand, taken before it flies back home: the kill it had to rest on is still its meal. */
    private boolean chooseCarrion() {
        if (!animal.life().canEat() || animal.life().nutrition() >= huntLine()) return false;
        var remains = level().getEntitiesOfClass(RemainsEntity.class, animal.getBoundingBox().inflate(10), this::edibleCorpse).stream()
                .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
        if (remains == null) return false;
        if (dryLanded() && animal.distanceToSqr(remains) <= 9) {
            // On the ground beside the kill the hunter walks the last steps and eats where it stands, however spent it is.
            rest(EAT_PAUSE, "carrion");
            return true;
        }
        if (!hasAirExit() || Task.SCAVENGE.needsLanding(animal.life().energy())) return false;
        corpse = remains;
        food = null;
        task = Task.SCAVENGE;
        return true;
    }
    private boolean chooseFeeding() {
        if (wantsHunt() && provisionChild() != null) {
            corpse = level().getEntitiesOfClass(RemainsEntity.class, animal.getBoundingBox().inflate(24), this::fetchable).stream()
                    .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
            if (corpse != null) { food = null; task = Task.SCAVENGE; return true; }
        }
        // Live prey close by comes first; carrion and cores are the fallback, or the meal of a body too starved to chase.
        if (wantsHunt() && animal.life().nutrition() >= CARRION_NUTRITION && choosePrey(NEAR_PREY_RANGE)) return true;
        if (animal.life().canEat()) {
            food = level().getEntitiesOfClass(ItemEntity.class, animal.getBoundingBox().inflate(10), this::edibleDrop).stream()
                    .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
            corpse = level().getEntitiesOfClass(RemainsEntity.class, animal.getBoundingBox().inflate(10), this::edibleCorpse).stream()
                    .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
            if (corpse != null && (food == null || animal.distanceToSqr(corpse) < animal.distanceToSqr(food))) {
                food = null; task = Task.SCAVENGE; return true;
            }
            corpse = null;
            if (food != null) { task = Task.SCAVENGE; return true; }
        }
        return wantsHunt() && choosePrey(HUNT_RANGE);
    }
    /** The best live yukkuri this hunter makes out within {@code range} (see {@link PreySight}); selecting it starts the hunt. */
    private boolean choosePrey(double range) {
        prey = level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(range, PerchScore.MAX_HEIGHT + 1, range),
                        y -> animal.distanceToSqr(y) <= range * range && mayHunt(y) && PreyEyes.seen(animal, y)).stream()
                .min(Comparator.<YukkuriEntity>comparingInt(y -> slowChild(y) ? 0 : 1)
                        .thenComparingDouble(y -> slowChild(y) ? y.getAttributeValue(Attributes.MOVEMENT_SPEED) : 0)
                        .thenComparingDouble(y -> animal.distanceToSqr(y) + y.getHealth() + (y.mind().nonYukkuri() ? 80 : 0)
                                + (fightsBack(y) ? ARMED_PREY_PENALTY : 0))).orElse(null);
        if (prey == null) return false;
        GameplayLog.event(animal,"predator","prey selected target={} stage={} speed={} slow_child={} range={} distance={} covered={}",
                prey.getUUID(),prey.family().stage(),prey.getAttributeValue(Attributes.MOVEMENT_SPEED),slowChild(prey),range,animal.distanceTo(prey),
                PreyEyes.covered(prey));
        task = Task.TAKEOFF; return true;
    }
    BlockPos broodPad() {
        if (!wildAdult()) return null;
        var own = animal.life().homeStand();
        return own != null && level().getBlockState(own).is(ModBlocks.PREDATOR_NEST.get()) ? own : null;
    }
    /** Every brood pad is a 2x2 predator aerie (life/LargeNestBlock), so {@code pad} is always its origin: the real
     *  centre (one block in from the origin, {@link LargeNestBlock#centreOf}), not the origin cell's own centre. */
    private static Vec3 padCentre(BlockPos pad) { return LargeNestBlock.centreOf(pad); }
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

    public boolean rearing() { return animal.getVariant().isPredator() && provisionChild()!=null; }

    private YukkuriEntity provisionChild() {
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
                && !CanopySite.tree(level().getBlockState(child.blockPosition().below())) && (animal.hasLineOfSight(child) || Senses.perceives(animal, child.getEyePosition(), null, Cue.NESTLING_CRY) != null)).stream()
                .sorted(Comparator.comparingDouble(animal::distanceToSqr)).toList();
    }

    private record GroundVisit(Visit course, Vec3 stand) {}
    private GroundVisit groundVisit(List<YukkuriEntity> children) {
        if (children.isEmpty() || animal.distanceToSqr(children.getFirst()) <= 4
                || Task.VISIT_YOUNG.needsLanding(animal.life().energy()) || !hasAirExit()) return null;
        for (var child : children) {
            var feet = visitStand(child);
            if (feet != null) return new GroundVisit(visitAt(child, feet), feet);
        }
        return null;
    }

    private Vec3 visitStand(YukkuriEntity child) {
        long now = level().getGameTime();
        return groundStand(child, feet -> !failedVisits.active(visitAt(child, feet), now));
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
        long now = level().getGameTime();
        long retryAt = PredatorFlight.visitRetryAt(now, ticks);
        failedVisits.prune(now);
        failedVisits.put(visiting, retryAt);
        GameplayLog.event(animal, "predator", "ground visit refused child={} reason={} ground={} stand={} retry_at={}",
                visiting.child(), reason, BlockPos.of(visiting.groundCell()), BlockPos.of(visiting.standCell()), retryAt);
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
            Performances.play(animal, "sad.land_beside_child", Facts.of("caregiver"));
            GameplayLog.event(animal,"predator","landed beside grounded young child={} feet={}",child.getUUID(),feet);
        }
        stop();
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
        return level().getEntitiesOfClass(RemainsEntity.class, child.getBoundingBox().inflate(1), body ->
                (body.blockPosition().equals(child.blockPosition()) || groundChild()==child && body.distanceToSqr(child)<1.5)
                        && edibleCorpse(body) && animal.distanceToSqr(body) < 2.25).stream()
                .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
    }

    private boolean familyMealDue() {
        var child = provisionChild();
        return child != null && child.family().needsMash() && child.life().canReceiveCareFood()
                && (!animal.family().carrying().isEmpty() || careSource(child) != null);
    }

    public boolean touchesPrey(RemainsEntity body) {
        var mouth = MouthPlacement.position(animal);
        var box = body.getBoundingBox();
        var closest = new Vec3(Mth.clamp(mouth.x,box.minX,box.maxX), Mth.clamp(mouth.y,box.minY,box.maxY),
                Mth.clamp(mouth.z,box.minZ,box.maxZ));
        return ItemContact.reaches(animal, closest, .025);
    }

    private boolean liftPrey(RemainsEntity body) {
        if (!fetchableBody(body) || !touchesPrey(body) || !animal.component(YukkuriComponents.MOUTH).freeForExternalWork()) return false;
        if (!animal.family().holdCareFood(body.remains())) return false;
        body.discard();
        task = Task.DELIVER; ticks = 0; corpse = null; eatRemains = null;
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
        var box = EntityDimensions.scalable(width,RemainsEntity.dimension(data,"Height",.35f)).makeBoundingBox(at);
        if (offered != null && !ItemContact.reaches(animal, at.add(0,.015,0), width / 2)
                || !level().getEntities(animal,box.deflate(.001), e -> e instanceof LivingEntity || e instanceof RemainsEntity).isEmpty()) return false;
        return animal.component(YukkuriComponents.MOUTH).handOne(Purpose.CARE,
                stack -> RemainsEntity.place(level(),at,animal.getYRot(),stack,true));
    }

    private void deliver() {
        var child = provisionChild();
        if (!carryingPrey() || child == null || !canSustainFlight()) {
            if (carryingPrey()) releasePrey(null);
            stop(); return;
        }
        if (child == groundChild()) { visitGroundChild(child); return; }
        var pad = broodPad();
        var entrance = animal.life().homeEntrance(pad);
        if (entrance == null) { stop(); return; }
        var centre = padCentre(pad);
        var outward = entrance.subtract(centre).multiply(1,0,1).normalize();
        var side = new Vec3(-outward.z,0,outward.x);
        var drop = padFeet(pad).add(outward.scale(.99));
        var stand = centre.add(outward.scale(1 + animal.getBbWidth()/2 + .005));
        var data = FillingResource.data(animal.family().carrying());
        var dimensions = EntityDimensions.scalable(RemainsEntity.dimension(data,"Width",.75f),RemainsEntity.dimension(data,"Height",.35f));
        for (double offset : new double[]{0,-.27,.27}) {
            var feet = stand.add(side.scale(offset));
            var at = drop.add(side.scale(offset));
            if (!freeStand(feet) || !level().getEntities(animal,dimensions.makeBoundingBox(at),
                    other -> other instanceof LivingEntity || other instanceof RemainsEntity).isEmpty()) continue;
            if (landingState(true,SurfaceApproach.at(animal,feet)) != ShelfApproach.Landing.TOUCHDOWN) {
                animal.setPredatorFlying(true); flyToFeet(feet,true); return;
            }
            animal.setPredatorFlying(false);
            Motor.face(animal,SurfaceApproach.yaw(feet,at));
            if (releasePrey(at)) {
                GameplayLog.event(animal,"predator","prey carried to nest child={} pad={} contact={}",child.getUUID(),pad,at);
                stop();
            }
            return;
        }
        stop();
    }

    private boolean wildAdult() {
        return animal.family().adult() && animal.status().identity().wild();
    }

    private boolean chooseLeftovers() {
        var pad = broodPad();
        if (pad == null || animal.life().hasUrgentNeed() || !animal.component(YukkuriComponents.MOUTH).freeForExternalWork()) return false;
        // Every body whose box lies over the nest floor, its rim included: what rests on the nest is judged by its box, not its cell.
        for (var body : level().getEntitiesOfClass(RemainsEntity.class, nest(pad).footprint(),
                remains -> remains.onGround() && (remains.stage() > RemainsRot.FRESH || CorpseFood.remaining(remains.data()) <= 0))) {
            for (var outward : Direction.Plane.HORIZONTAL) {
                double contact = (animal.getBbWidth() + body.getBbWidth()) / 2;
                var feet = SurfaceApproach.restingFloor(animal, body.position().relative(outward.getOpposite(), contact + .05));
                if (feet == null || !freeStand(feet) || !ContactGeometry.inMouthReach(animal, feet, body)
                        || !clearDrop(pad, body, feet) || !canDepart(feet, body) || shelfApproach(feet, body) == null) continue;
                corpse = body;
                destination = feet;
                task = Task.CLEAR_PAD;
                return true;
            }
        }
        return false;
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

    private static boolean inTerritory(BlockPos pad, Vec3 position) {
        var offset = position.subtract(padCentre(pad));
        return ThreatPass.inZone(offset.x, offset.z);
    }

    private boolean territoryIntruder(BlockPos pad, LivingEntity target) {
        if (target == animal || !target.isAlive() || target.isSpectator() || target.getY() < pad.getY() - 3) return false;
        if (target instanceof Player player) return player.distanceToSqr(padCentre(pad)) <= 25;
        var other = (YukkuriEntity) target;
        return EcologyRoutines.predator(other) && inTerritory(pad, other.position()) && !other.isPassenger()
                && !Bonds.careOrMate(animal, other) && !Bonds.biological(animal, other);
    }

    private boolean chooseTerritoryWarning() {
        var pad = broodPad();
        if (pad == null || !animal.onGround() || animal.getY() < pad.getY() - 3 || !inTerritory(pad, animal.position())) return false;
        if (warnedIntruder != null && !territoryIntruder(pad, warnedIntruder)) warnedIntruder = null;
        var area = new AABB(pad).inflate(ThreatPass.ZONE_RADIUS, 0, ThreatPass.ZONE_RADIUS);
        var canopy = new AABB(area.minX, pad.getY() - 3, area.minZ, area.maxX, level().getMaxBuildHeight(), area.maxZ);
        territoryTarget = level().getEntitiesOfClass(YukkuriEntity.class, canopy, other -> other != warnedIntruder
                && other.onGround() && territoryIntruder(pad, other) && animal.hasLineOfSight(other)
                && (CanopySite.tree(level().getBlockState(other.getBlockPosBelowThatAffectsMyMovement()))
                || level().getBlockState(other.blockPosition()).is(ModBlocks.PREDATOR_NEST.get()))).stream()
                .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
        if (territoryTarget == null) { var centre = padCentre(pad); territoryTarget = level().getNearestPlayer(centre.x, centre.y, centre.z, 5,
                target -> target instanceof Player player && player != warnedIntruder && territoryIntruder(pad, player)
                        && animal.hasLineOfSight(player)); }
        if (territoryTarget == null) return false;
        task = Task.WARN;
        return true;
    }

    private void screech(LivingEntity target) {
        Performances.play(animal, "anger.predator_screech", Facts.of(Behaviors.PREDATOR_SCREECH));
        animal.getLookControl().setLookAt(target, 30, 30);
        GameplayLog.event(animal, "predator", "territory screech target={} boldness={}",
                target.getUUID(), animal.life().personality().boldness());
    }

    private void warnIntruder() {
        var pad = broodPad();
        var target = territoryTarget;
        if (pad == null || !animal.onGround() || !territoryIntruder(pad, target)) { stop(); return; }
        SurfaceApproach.halt(animal);
        SurfaceApproach.face(animal, SurfaceApproach.yaw(animal.position(), target.position()));
        animal.getLookControl().setLookAt(target, 30, 30);
        if (ticks < YukkuriAction.PUFF.durationTicks()) return;
        if (Task.THREAT_APPROACH.needsLanding(animal.life().energy()) || !hasAirExit()
                || target instanceof Player && animal.life().personality().boldness() < 50 && provisionChild() == null) {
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
                    if (!chunk.getBlockState(cell).is(ModBlocks.PREDATOR_NEST.get())
                            || !(chunk.getBlockEntity(cell) instanceof CareBlockEntity nest) || nest.owns(owner)) continue;
                    if (nest.residentIds().stream().anyMatch(id -> !id.equals(mate)
                            && !ids.related(owner, id) && !ids.socialKin(owner, id))) zones.add(cell);
                }
            }
        }
        return zones;
    }

    static boolean outsideTerritories(List<BlockPos> zones, Vec3 feet) {
        return zones.stream().noneMatch(pad -> inTerritory(pad, feet));
    }

    public Predicate<BlockPos> quietSites(BlockPos centre, int radius) {
        var zones = foreignTerritories(centre, radius);
        return pos -> outsideTerritories(zones, Vec3.atBottomCenterOf(pos));
    }

    /** Night or rain, and: homeless, or the shared aerie has no supported sleeping slot for this one tonight
     *  (CareBlockEntity.claim's NO_SPACE_TONIGHT; an admitted resident shares the real nest instead, see FamilyNest). */
    private boolean needsRoost(BlockPos home) {
        if (!(level().isNight() || level().isRaining())) return false;
        if (home == null || animal.life().naturalHome()) return true;
        var care = FamilyNest.care(animal);
        return care == null || !care.hasRestingPlace(animal.getUUID());
    }

    private boolean hasNestSeat() {
        var care = FamilyNest.care(animal);
        return care != null && care.hasRestingPlace(animal.getUUID());
    }

    /** The flight home, admitted on its free landing (a nest resident's own seat, see nestLanding) away from foreign territory
     *  and with a way to take off; otherwise the real reason is logged and nothing starts. */
    private boolean admitReturn(BlockPos home) {
        Vec3 feet = landingFeet(home);
        boolean quiet = feet != null && outsideTerritories(foreignTerritories(home, 0), feet);
        if (quiet && canDepart(feet)) {
            landingStand = home; destination = feet; task = Task.RETURN; return true;
        }
        GameplayLog.limited(animal, "predator", "return_refused", 200, "return home refused reason={} home={} feet={}",
                feet == null ? "no_free_landing" : !quiet ? "foreign_territory" : "no_departure", home, feet);
        return false;
    }

    /** A resident with a seat in its nest, not on that floor, finds no landing there (nestLanding) while a nestmate on the floor is
     *  still awake: the floor is only covered for now (the young settle on their own seats when they go to sleep), so it waits on a
     *  branch beside the nest (perch) and flies home the moment the floor has room, instead of giving its night to another plan.
     *  Once every body on the floor sleeps and it still has no room, waiting changes nothing and it is over. */
    private boolean waitsForRoom(BlockPos home) {
        var care = FamilyNest.care(animal);
        if (home == null || care == null || !care.hasRestingPlace(animal.getUUID()) || atHome(home) || landingFeet(home) != null)
            return false;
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
            watchTicks = 600 + (int)(1200 * animal.life().personality().temperament().patient());
            GameplayLog.event(animal, "predator", "perch begin stand={} shade={} watch_ticks={}",
                    pos, animal.life().covered(pos), watchTicks);
        }
        if (admission != ShelfApproach.Landing.TOUCHDOWN) { stop(); return; }
        boolean dark = level().isNight() || level().isRaining();
        var home = animal.life().homeStand();
        boolean waiting = dark && waitsForRoom(home);
        if (ticks % 20 == 0) {
            if (familyMealDue() || groundVisit(groundedChildren(broodPad())) != null) { stop(); return; }
            if (chooseTerritoryWarning()) { start(); return; }
            if (!Task.CLEAR_PAD.needsLanding(animal.life().energy()) && chooseLeftovers()) { start(); return; }
            double pressure = nestBuild.framePressure();
            if (!FoundingFrame.chooseWork(pressure, animal.life().nutrition(), true) && chooseFeeding()) {
                watchTicks = 0;
                destination = null;
                start();
                return;
            }
            // A tired percher goes to rest, except one already waiting to go home to rest.
            if (pressure > 0 || nestBuild.wantsSurvey() || animal.life().hasUrgentNeed() || !waiting && animal.life().energy() < 35) {
                stop(); return;
            }
        }
        if (dark) {
            if (waiting) {
                // It keeps watch on its nest from here; the moment its seat is free it flies home (below).
                var centre = FamilyNest.care(animal).centre();
                animal.getLookControl().setLookAt(centre.x, centre.y, centre.z);
                GameplayLog.limited(animal, "predator", "return_wait", 200,
                        "return home waits beside nest reason=no_free_landing home={} perch={}", home, pos);
                return;
            }
            // A resident goes home from its perch in the same tick its seat is seen free: a stop first would hand the body to the
            // after-stop cooldown, and the young moving on the floor could cover the seat again before the next look.
            if (hasNestSeat() && !atHome(home) && !Task.RETURN.needsLanding(animal.life().energy()) && admitReturn(home)) {
                watchTicks = 0;
                start();
                return;
            }
            boolean sleep = needsRoost(home) && animal.life().covered(pos) && animal.life().canFatigueRest();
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
    private boolean fightsBack(YukkuriEntity target) {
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
        ticks = 0; pass = Pass.APPROACH; passTicks = 0; lastHit = -SWOOP_GAP; hits = 0; unseenTicks = 0; missedStoops = 0; madeOutPrey = null;
        playful = false; playStarted = false; playNips = 0; nipTicks = -1; nipDealt = false; nipHoverTicks = -1; nipWatchTicks = -1;
        playMove = lastPlayMove = null; skimHeading = null; stoopHeading = null; swatTicks = -1; swatHit = false; pinGrounded = false;
        if (task != Task.EAT) restTicks = 0; // a meal begun while choosing keeps its clock
        if (task != Task.LAND) pendingRest = 0;
        contactHold = false; withdrawGoal = null; flightGoal = null;
        if (task == Task.TAKEOFF && prey != null && !retaliation) intendPlay();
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
        if (task == Task.FOUND) { cancelNestSearch(); nestBuild.start(); }
        GameplayLog.event(animal,"predator","activity started; task={} prey={} food={} corpse={} retaliation={} nutrition={} energy={} destination={}",
                task,prey==null?"none":prey.getUUID(),food==null?"none":food.getUUID(),corpse==null?"none":corpse.getUUID(),
                retaliation,animal.life().nutrition(),animal.life().energy(),destination);
        if (task == Task.SCAVENGE && animal.childhood().nestling()) return;
        if (task == Task.CLEAR_PAD && dryLanded() && SurfaceApproach.at(animal, destination)) return;
        if (task != Task.FOUND && task != Task.EAT && task != Task.PROWL && (task != Task.SCAVENGE || CanopySite.tree(level().getBlockState(animal.blockPosition().below()))
                || (corpse != null ? corpse.getY() : food.getY()) > animal.getY() + 1))
            beginFlight();
    }

    private void beginFlight() {
        var feet = animal.position();
        var pos = BlockPos.containing(feet);
        if (!animal.predatorFlying() && animal.onGround() && (needsSideExit(pos) || task == Task.FIRST_FLIGHT)
                && (destination == null || !SurfaceApproach.at(animal, destination))) {
            takeoffExit = sideExit(pos, feet, prey != null ? prey.position() : destination, flightContact());
            if (takeoffExit == null) {
                GameplayLog.limited(animal, "predator", "takeoff_enclosed", 200, "takeoff refused reason=no_open_side stand={}", pos);
                if (task == Task.VISIT_YOUNG) rememberBlockedVisit("no_open_side");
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

    private Vec3 sideExit(BlockPos pos, Vec3 feet, Vec3 toward, Entity contact) {
        var entrance = level().getBlockState(pos).is(ModBlocks.PREDATOR_NEST.get()) ? animal.life().homeEntrance(pos) : null;
        var aim = entrance == null ? toward : entrance;
        var directions = new ArrayList<Vec3>();
        for (var side : Direction.Plane.HORIZONTAL) directions.add(new Vec3(side.getStepX(), 0, side.getStepZ()));
        if (aim != null) directions.sort(Comparator.comparingDouble(dir -> feet.add(dir).distanceToSqr(aim)));
        for (var dir : directions) {
            // Measure the clear leg from the entrance (or the branch edge), beyond the overhanging leaf.
            // The aerie is two cells across: its edge lies a full block from its own centre, not half a block from this cell's.
            var cell = level().getBlockState(pos);
            double edge = cell.getBlock() instanceof LargeNestBlock
                    ? 1 + LargeNestBlock.centreOf(LargeNestBlock.origin(cell, pos)).subtract(feet).dot(dir)
                    : .5 + Vec3.atBottomCenterOf(pos).subtract(feet).dot(dir);
            if (entrance != null) edge = Math.max(edge, entrance.subtract(feet).dot(dir));
            var exit = feet.add(dir.scale(edge + 1.5));
            if (flightSweepClear(feet, exit, contact) && flightSweepClear(exit, exit.add(0, 1.2, 0), contact)) return exit;
        }
        return null;
    }
    private void fly(Vec3 goal, double speed) { fly(goal, speed, 6.25); }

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
        if (ticks % 10 == 1 || animal.getNavigation().isDone()) {
            Vec3 pathGoal = flightPathGoal(goal);
            if (!followFlightPath(pathGoal, speed)) {
                GameplayLog.limited(animal,"predator","path_refused",200,"flight path refused; task={} prey={} destination={} elapsed={}",
                        task,prey==null?"none":prey.getUUID(),goal,ticks);
                if ((task == Task.LAND || task == Task.RETURN) && landingStand != null && destination != null
                        && goal.distanceToSqr(destination) < .0004) {
                    refusedStands.add(landingStand);
                    GameplayLog.event(animal, "predator", "landing stand refused; stand={} feet={} refused={}",
                            landingStand, destination, refusedStands.size());
                    destination = null;
                    nextLandingSearch = 0;
                }
                if (task == Task.FOUND || ticks > 60) flightBlocked();
            }
        }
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
        else if (task == Task.FIRST_FLIGHT) stop();
        // A pursuit keeps its pass: a leg the flight cannot route (a climb point inside the canopy, a pull-away behind
        // leaves) changes the stoop, and only the pass limits, the lost-prey clock or its rest line end the hunt.
        else if (!task.pursuit()) {
            if (task == Task.VISIT_YOUNG) rememberBlockedVisit("no_flight_route");
            land();
        }
    }
    private void directFlight(Vec3 goal, double speed) {
        animal.getNavigation().stop();
        flightGoal = goal; flightSpeed = speed; flightGoalTick = animal.tickCount;
        animal.getMoveControl().setWantedPosition(goal.x, goal.y, goal.z, speed);
    }
    /** Fly directly to {@code goal} while holding body yaw on {@code lookTarget} through the shared FlightMoveControl. */
    private void directFlightFacing(Vec3 goal, double speed, Entity lookTarget) {
        directFlight(goal, speed);
        holdFacing(lookTarget);
    }
    /** Keep the body's yaw (and gaze) on {@code lookTarget} through this tick's flight step. */
    private void holdFacing(Entity lookTarget) {
        if (lookTarget == null) return;
        animal.getLookControl().setLookAt(lookTarget, 30, 30);
        Vec3 toward = lookTarget.position().subtract(animal.position()).multiply(1, 0, 1);
        if (toward.lengthSqr() > 1e-6) Motor.flyFacing(animal, SurfaceApproach.yaw(animal.position(), lookTarget.position()));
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
    private double flightAcceleration() { return .12 * Math.sqrt(Math.max(.1, animal.life().energy() / 100.0)); }
    private AABB bodyAt(Vec3 feet) { return animal.getBoundingBox().move(feet.subtract(animal.position())); }
    /** Required sole height over real water columns under the whole body footprint. */
    private double flightFloor(Vec3 feet) {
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
    private boolean flightSweepClear(Vec3 from, Vec3 to) {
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
                body -> body != territoryTarget && body != contact && !body.isSpectator() && body.isAlive()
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
    private void land() { land(null); }
    /** @param avoid the beaten fighter lands well away from the one that beat it (see {@link #withdraw}) */
    private void land(Vec3 avoid) {
        endPadPush();
        if(task!=Task.LAND)GameplayLog.event(animal,"predator","landing started; previous_task={} prey={} elapsed={} energy={}",
                task,prey==null?"none":prey.getUUID(),ticks,animal.life().energy());
        if (task != Task.LAND || avoid != null && !avoid.equals(landingAvoid)) {
            visiting = null;
            landingStand = null;
            refusedStands.clear();
            nextLandingSearch = 0; landingSearchRadius = avoid == null ? 8 : 24; landingAvoid = avoid;
            animal.getNavigation().stop();
            if (animal.predatorFlying() && !dryLanded()) directFlight(animal.position().add(0, .8, 0), .85);
        }
        prey = null; food = null; corpse = null; territoryTarget = null; watchTicks = 0; mode(false, "landing"); task = Task.LAND;
        if (level().getGameTime() < nextLandingSearch) return;
        nextLandingSearch = level().getGameTime() + 40;
        int searchedRadius = landingSearchRadius;
        Landing landing = findDryLanding(animal.blockPosition(), searchedRadius, landingStand);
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
    private boolean canSustainFlight() { return animal.isAlive() && !animal.body().dying() && animal.life().energy() > 0
            && !animal.isPassenger() && animal.childhood().readyToFly(); }
    public boolean canCatchFall() {
        return EcologyRoutines.predator(animal) && !animal.childhood().nestling() && !animal.inert() && canSustainFlight();
    }
    public void catchFall() {
        if (animal.predatorFlying() || !canCatchFall()) return;
        interruptFounding();
        animal.life().wakeForDanger("fall");
        GameplayLog.event(animal, "predator", "fall recovery distance={}", animal.fallDistance);
        animal.setPredatorFlying(true);
        land();
    }
    /** Below its retreat ratio the beaten fighter leaves by air, not by dropping next to the one that beat it. */
    public boolean canWithdrawByAir() {
        return EcologyRoutines.predator(animal) && wildAdult() && !animal.childhood().nestling() && readyForLanding();
    }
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
    private Vec3 landingFeet(Vec3 at, YukkuriEntity peer) {
        var cell = BlockPos.containing(at);
        if (!level().hasChunkAt(cell) || !animal.life().dryStand(cell)) return null;
        if (level().getBlockEntity(cell) instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.NEST) return nestLanding(care, peer);
        var feet = SurfaceApproach.restingFloor(animal, at);
        return feet != null && freeStand(feet, peer) ? feet : null;
    }
    /** A nest resident lands on its own seat and nowhere else on the floor: it cannot reach that seat on foot from just anywhere
     *  (on the aerie the young asleep across the middle split the floor into two halves an adult cannot pass), so while its seat
     *  is covered it waits beside the nest instead (waitsForRoom). One freeStand test admits the landing and the touchdown alike.
     *  Without a seat tonight it keeps to its seat point alone (overflow sleeps beside the nest). */
    private Vec3 nestLanding(CareBlockEntity nest, YukkuriEntity peer) {
        var seat = FamilyNest.restPosition(animal, nest);
        return seat != null && freeStand(seat, peer) ? seat : null;
    }
    public boolean freeStand(Vec3 feet) { return freeStand(feet, null); }
    private boolean freeStand(Vec3 feet, YukkuriEntity peer) {
        if (!CanopySite.clearBody(level(), animal, feet) || !SurfaceApproach.supported(animal, feet)) return false;
        var cell = BlockPos.containing(feet);
        // One body per branch cell, except on the aerie: its four cells are one floor shared by real per-body seats, so only
        // overlapping boxes block a landing there.
        boolean oneBodyPerCell = !(level().getBlockState(cell).getBlock() instanceof LargeNestBlock);
        var box = bodyAt(feet);
        var min = Floor.vec(box.getMinPosition());
        var max = Floor.vec(box.getMaxPosition());
        return level().getEntities(animal, box.minmax(new AABB(cell)), other -> {
            if (other.isSpectator() || !(other instanceof LivingEntity || other instanceof RemainsEntity)) return false;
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
                        if (Math.abs(surface.getY() - animal.getY()) <= 16 && animal.life().dryStand(surface)) candidates.add(surface);
                    }
                }
            }
        }
        var ordered = new ArrayList<>(candidates);
        ordered.remove(occupiedStand);
        // This attempt already had these stands' flight refused; only a different stand can change the outcome.
        ordered.removeAll(refusedStands);
        // A beaten fighter does not come down at the victor's feet: those stands are not candidates for this landing.
        if (landingAvoid != null) ordered.removeIf(p -> Vec3.atCenterOf(p).distanceToSqr(landingAvoid) <= WITHDRAW_CLEARANCE_SQR);
        ordered.sort(Comparator.comparingDouble(p -> p.distSqr(center) + animal.distanceToSqr(Vec3.atBottomCenterOf(p)) * .1));
        int routeChecks = 0;
        for (BlockPos stand : ordered) {
            Vec3 feet = landingFeet(stand);
            if (feet == null || !outsideTerritories(zones, feet) || !fits.test(feet)) continue;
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
        if (drivenFrom != null && !inTerritory(drivenFrom, animal.position())) {
            GameplayLog.event(animal, "predator", "intruder left pad={} feet={} avoid_until={}",
                    drivenFrom, animal.position(), avoidTerritoryUntil);
            drivenFrom = null;
        }
        boolean timedOut = task.timedOut(ticks) && !closing();
        if (!runnable() || timedOut) {
            if (timedOut && task == Task.VISIT_YOUNG) rememberBlockedVisit("timeout");
            GameplayLog.event(animal,"predator","activity cancelled; reason={} elapsed={}",timedOut?"timeout":"not_ready",ticks);
            stop(); return;
        }
        if (task.needsLanding(animal.life().energy()) && !finishing()) {
            takeoffExit = null;
            landAvoidingFoe();
            return;
        }
        if (takeoffExit != null) {
            if (animal.distanceToSqr(takeoffExit) > .015) {
                if (!flightSweepClear(animal.position(), takeoffExit) || ticks > 60) {
                    takeoffExit = null;
                    if (task == Task.VISIT_YOUNG) rememberBlockedVisit("takeoff_blocked");
                    if (task == Task.FIRST_FLIGHT) stop(); else land();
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
        if (task == Task.WARN) { warnIntruder(); return; }
        if (task == Task.YIELD_TERRITORY) {
            if (!animal.onGround() || ticks >= YukkuriAction.PUFF.durationTicks()) {
                ticks = 0;
                leaveTerritory();
            } else SurfaceApproach.face(animal, SurfaceApproach.yaw(animal.position(), territoryTarget.position()));
            return;
        }
        if (task == Task.THREAT_APPROACH || task == Task.THREAT_DIVE) { threatPass(); return; }
        if (task == Task.CLEAR_PAD) { clearPad(); return; }
        if (task == Task.DELIVER) { deliver(); return; }
        if (task == Task.VISIT_YOUNG) {
            var child = groundedChildren(broodPad()).stream().filter(young -> young.getUUID().equals(visiting.child())).findFirst().orElse(null);
            if (child == null) stop(); else visitGroundChild(child);
            return;
        }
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
            if (!canSustainFlight() || !freeStand(destination) || !animal.onGround() && firstFlightLift() <= Ballistic.GRAVITY) {
                stop(); return;
            }
            var admission = landingState(true, SurfaceApproach.at(animal, destination));
            if (admission == ShelfApproach.Landing.TOUCHDOWN) {
                animal.childhood().fledged();
                GameplayLog.event(animal, "childhood", "first flight outcome=landed feet={}", animal.position());
                animal.setPredatorFlying(false);
                stop();
            } else flyToFeet(destination, true);
            return;
        }
        if (task == Task.NONE) return;
        if (task == Task.EAT) { eat(); return; }
        if (task.pursuit()) {
            boolean lost = prey != null && lostPrey();
            if (!(retaliation ? retaliationReady() : stillHunting()) || prey == null || !huntable(prey, true) || lost) {
                // A playful hunt ends here too; the end is logged before the pursuit line so a leak death between nips
                // (the prey died of its wounds, not the last hit) still reads play ended -> pursuit ended -> meal.
                boolean killed = !retaliation && prey != null && !prey.isAlive() && !lost;
                endPlay(killed ? "killed" : "ended");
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
                else landAvoidingFoe();
                return;
            }
            if (ticks % 20 == 1) alertPrey();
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
                    approachCarcass(corpse); return;
                }
                if (!edibleBody(corpse) || !animal.life().canAcceptBodyFood()) { stop(); return; }
                var feeding = corpse;
                approachCarcass(feeding);
                if (task != Task.SCAVENGE || corpse != feeding) return;
                double reach = (animal.getBbWidth() + corpse.getBbWidth()) * .5 + .18;
                if (animal.distanceToSqr(corpse) <= reach * reach && Senses.sees(animal, corpse, Cue.Need.FOOD)) {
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
                        GameplayLog.event(animal,"predator","remains feeding carried; remains={} portions={} remaining={} -> {} nutrition={}",
                                feeding.getUUID(),bite.portions(),before,CorpseFood.remaining(FillingResource.data(stack)),animal.life().nutrition());
                    }
                }
                stop();
            }
        } else if (task == Task.LAND || task == Task.RETURN) {
            // On the stand it chose: the same cell, or anywhere on the same 2x2 nest. A nest seat can lie exactly on the line
            // between two of its cells (the aerie's centre is their shared corner), so the cell the feet round into is no test.
            boolean arrived = destination != null && animal.position().distanceToSqr(destination) < .36
                    && standOf(animal.blockPosition()).equals(standOf(BlockPos.containing(destination)));
            var admission = landingState(currentLanding(), arrived);
            if (admission == ShelfApproach.Landing.REPICK) {
                if (destination != null) animal.getNavigation().stop();
                if (task == Task.RETURN) {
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
            if (task == Task.LAND && pendingRest > 0) beginRest(pendingRest, restReason);
            else { stop(); if (order() == Order.RETURN) order = Order.PEACEFUL; }
        } else {
            if (destination == null) { stop(); return; }
            fly(destination, .85);
            if (task == Task.PATROL && (animal.distanceToSqr(destination) < .36 || ticks > 200)) land();
        }
    }
    private void mode(boolean combat, String reason) {
        if (retaliation == combat) return;
        // A diversion onto a shield or a real strike on the hunter turns play into a real fight: the single choke
        // point for every way play can be preempted (struck_by, blocked_by), not a flag reset at each call site.
        if (combat) endPlay("diverted");
        retaliation = combat;
        GameplayLog.event(animal,"predator","mode {} -> {}; reason={} task={} prey={} nutrition={} health={}/{}",
                combat?"predation":"combat",combat?"combat":"predation",reason,task,prey==null?"none":prey.getUUID(),
                animal.life().nutrition(),animal.getHealth(),animal.getMaxHealth());
    }
    public void approachCarcass(RemainsEntity body) {
        Vec3 stand = ItemContact.approach(animal, body.position());
        stand = new Vec3(stand.x,body.getY(),stand.z);
        if (animal.position().distanceToSqr(stand) > .0004) {
            if (animal.predatorFlying()) fly(stand,1);
            else SurfaceApproach.walk(animal,stand,.85);
        }
        Motor.face(animal,SurfaceApproach.yaw(animal.position(),body.position()));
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
    }
    /** Stay and eat where the bite or the kill happened; land first if still in the air. */
    private void rest(int ticks, String reason) {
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
        if (animal.tickCount % 10 == 0 || eatRemains == null && ticks % 5 == 1)
            eatRemains = level().getEntitiesOfClass(RemainsEntity.class, animal.getBoundingBox().inflate(3), this::edibleCorpse).stream()
                    .min(Comparator.comparingDouble(animal::distanceToSqr)).orElse(null);
        if (eatRemains != null && (!eatRemains.isAlive() || CorpseFood.remaining(eatRemains.data()) <= 0)) eatRemains = null;
        if (eatRemains != null && provisionChild() != null && fetchableBody(eatRemains) && animal.life().mealTicks() == 0) {
            if (!liftPrey(eatRemains)) approachCarcass(eatRemains);
            return;
        }
        boolean wantsMore = eatRemains != null && animal.life().nutrition() <= 75;
        if (wantsMore) {
            double reach = (animal.getBbWidth() + eatRemains.getBbWidth()) * .5 + .18;
            if (animal.distanceToSqr(eatRemains) > reach * reach) {
                // A kill that fell just out of mouth reach: the hunter steps to it and goes on eating where it landed.
                approachCarcass(eatRemains);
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
                SurfaceApproach.face(animal, animal.getYRot() + 12);
        }
        if (--restTicks <= 0) {
            GameplayLog.event(animal,"predator","eat pause ended; reason={} meal_ticks={} nutrition={} remains_left={}",restReason,animal.life().mealTicks(),
                    animal.life().nutrition(),eatRemains==null?0:CorpseFood.remaining(eatRemains.data()));
            stop();
        }
    }
    /** Height the attack run may gain above a point before a ceiling. */
    private double clearHeight(Vec3 from) {
        Vec3 start = from.add(0, animal.getBbHeight(), 0);
        var hit = level().clip(new ClipContext(start, start.add(0, SWOOP_HEIGHT, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, animal));
        double free = hit.getType() == HitResult.Type.MISS ? SWOOP_HEIGHT : hit.getLocation().y - start.y;
        return Math.max(1.2, Math.min(SWOOP_HEIGHT, free + animal.getBbHeight() - .5));
    }
    private void setPass(Pass next) {
        pass = next; passTicks = 0; thwarted = false;
        nipHoverTicks = -1; nipDealt = false;
        if (next == Pass.APPROACH) stoopHeading = null;
    }
    private double mouthReach() { return .10 * animal.getScale() * animal.growthScale() + .12 * animal.getBbWidth(); }
    private Vec3 nearestBodyPoint(YukkuriEntity target, Vec3 point) {
        AABB body = target.getBoundingBox();
        return new Vec3(Math.clamp(point.x, body.minX, body.maxX), Math.clamp(point.y, body.minY, body.maxY),
                Math.clamp(point.z, body.minZ, body.maxZ));
    }
    /** Aim the mouth at the facing upper body edge, then raise the sole only as far as the real water requires. */
    private Vec3 biteApproach(YukkuriEntity target) { return biteApproach(target, .35); }
    private Vec3 biteApproach(YukkuriEntity target, double edgeShare) {
        Vec3 toward = target.position().subtract(animal.position()).multiply(1, 0, 1);
        if (toward.lengthSqr() < 1e-6) toward = MouthPlacement.outward(animal).multiply(1, 0, 1);
        if (toward.lengthSqr() < 1e-6) return null;
        toward = toward.normalize();
        Vec3 mouthOffset = MouthPlacement.position(animal).subtract(animal.position());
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
    private boolean mouthTouches(YukkuriEntity target) {
        Vec3 mouth = MouthPlacement.position(animal);
        Vec3 contact = nearestBodyPoint(target, mouth);
        Vec3 towards = target.getBoundingBox().getCenter().subtract(mouth).multiply(1, 0, 1);
        return mouth.distanceToSqr(contact) <= mouthReach() * mouthReach()
                && (towards.lengthSqr() < .0001 || MouthPlacement.outward(animal).dot(towards.normalize()) > .25)
                && level().clip(new ClipContext(mouth, contact, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, animal)).getType() == HitResult.Type.MISS;
    }
    /** A stoop that ended without its contact: the pass is over, and a playful hunter picks its next move afresh. */
    private void withdraw(String reason, YukkuriEntity target, Vec3 goal) {
        contactHold = false; withdrawGoal = null; phase(Task.CHASE); setPass(Pass.WITHDRAW); thwarted = true; missedStoops++;
        playMove = null; skimHeading = null; nipTicks = -1;
        GameplayLog.limited(animal, "predator", "stoop." + reason, 100,
                "stoop ended reason={} prey={} feet={} mouth={} contactGoal={} water={} energy={}", () -> new Object[]{reason, target.getUUID(),
                animal.position(), MouthPlacement.position(animal), goal, animal.isInWaterOrBubble(), animal.life().energy()});
    }
    /** The point the hunter flies at: its prey where it stands while it makes the prey out, else where it last did. */
    private Vec3 aim(YukkuriEntity target) {
        if (madeOutPrey != target || PreyEyes.seen(animal, target)) { madeOutPrey = target; madeOut = target.position(); }
        return madeOut;
    }
    /** Chase and attack as repeated runs: climb above the target, stoop, bite once, pull away, circle back. */
    private void swoop() {
        YukkuriEntity target = prey;
        Vec3 at = aim(target);
        double dx = at.x - animal.getX(), dz = at.z - animal.getZ(), horizontal = dx * dx + dz * dz;
        passTicks++;
        Motor.flyTurnLimit(animal);   // every pass: banking out of a stoop and circling back turn gradually, never a two-tick whip
        // Prey it cannot make out is looked for where it was last seen; the head does not track the hidden body. A pull-out
        // (WITHDRAW past its contact hold and nip watch) keeps its heading instead of turning back to look at the prey.
        if (pass != Pass.WITHDRAW || nipWatchTicks > 0 || contactHold && passTicks <= CONTACT_HOLD) {
            if (PreyEyes.seen(animal, target)) animal.getLookControl().setLookAt(target, 30, 30);
            else animal.getLookControl().setLookAt(at.x, at.y, at.z, 30, 30);
        }
        boolean cooled = ticks - lastHit >= SWOOP_GAP;
        // A pin phase that ended on the ground without its own release (an interrupt) takes off again; a pin still
        // choosing its pounce on foot keeps walking.
        if (pinGrounded && !animal.predatorFlying() && activePin == null
                && !(playMove == PredatorPlayMove.Move.PIN && pass == Pass.STOOP)) {
            pinGrounded = false;
            animal.setPredatorFlying(true);
            setPass(Pass.APPROACH);
            playMove = null;
        }
        // Finishing a wounded prey: no climb above it, the next run is a low stoop straight at it.
        if (finishing() && pass == Pass.APPROACH) {
            GameplayLog.limited(animal, "predator", "finishing", 400, "finishing wounded prey with low stoops prey={} health={} energy={} distance={}",
                    () -> new Object[]{target.getUUID(), target.getHealth(), animal.life().energy(), animal.distanceTo(target)});
            setPass(Pass.STOOP);
        }
        switch (pass) {
            case APPROACH -> {
                // A playful hunter picks every pass's move from its own preference right from pass 1 (audit #2).
                if (playful && playMove == null) choosePlayMove(target);
                if (playMove == PredatorPlayMove.Move.NIP) { nipApproach(target, cooled, horizontal); return; }
                if (playMove == PredatorPlayMove.Move.SWAT) { skimApproach(target, cooled, horizontal); return; }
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
                if (cooled && animal.hasLineOfSight(target) && PreyEyes.seen(animal, target)
                        && (horizontal < 36 && (high || passTicks > 60) || horizontal < 9 && height < 2))
                    setPass(Pass.STOOP);
            }
            case STOOP -> {
                phase(Task.DIVE);
                if (activePin != null) { pinStep(target); return; }
                if (playMove == PredatorPlayMove.Move.NIP) { nipStep(target, horizontal); return; }
                if (playMove == PredatorPlayMove.Move.SWAT) { swatStep(target, horizontal); return; }
                if (playMove == PredatorPlayMove.Move.PIN) { pinApproach(target); return; }
                if (playMove == PredatorPlayMove.Move.LIFT_DROP) { liftStep(target); return; }
                Vec3 contact = biteApproach(target);
                if (contact == null || !flightSweepClear(animal.position(), contact)) {
                    withdraw(contact == null ? "mouth_below_clearance" : "body_path_blocked", target, contact);
                    directFlight(animal.position().add(0, .8, 0), .85);
                    return;
                }
                // Record the dive's own forward approach heading before contact braking so pull-out never reverses (audit #4).
                if (horizontal > .25) stoopHeading = flatUnit(target.position().subtract(animal.position()));
                else if (stoopHeading == null) stoopHeading = flatUnit(animal.getDeltaMovement());
                if (mouthTouches(target) && biteTicks == 0 && animal.hasLineOfSight(target)) {
                    if (hit(target)) return;
                    // A play nip releases and watches instead of pressing for an immediate second bite.
                    contactHold = !playful; withdrawGoal = null; setPass(Pass.WITHDRAW);
                    if (!contactHold) phase(Task.CHASE);
                } else if (horizontal > 100 || stoop.stalled(passTicks, animal.position().distanceTo(contact), mouthReach())) {
                    withdraw("contact_missed", target, contact);
                    directFlight(animal.position().add(0, .8, 0), .85);
                } else directFlight(contact, 1.6);
            }
            case WITHDRAW -> {
                if (nipWatchTicks > 0) { watchNipped(target); return; }
                if (contactHold && passTicks <= CONTACT_HOLD) {
                    // Hold cleanly outside the prey's edge while facing it: never clip inside or reverse yaw (audit #4).
                    Vec3 hold = biteApproach(target, .50);
                    if (hold != null && flightSweepClear(animal.position(), hold)) {
                        phase(Task.DIVE); directFlightFacing(hold, .6, target); return;
                    }
                    contactHold = false;
                }
                phase(Task.CHASE);
                // A playful withdraw goes further and is allowed longer, so a toyed-with prey gets a real head start.
                double distance = playful ? PLAY_WITHDRAW_DISTANCE : 6;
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
                int limit = playful ? PLAY_WITHDRAW_LIMIT : WITHDRAW_LIMIT;
                if (task == Task.CHASE && prey == target
                        && (animal.distanceToSqr(withdrawGoal) < 1 || passTicks > CONTACT_HOLD + limit)) {
                    contactHold = false; withdrawGoal = null; setPass(Pass.APPROACH);
                }
            }
        }
    }
    /** A nip's pass: low over the prey's ground, it overtakes the running prey and cuts in beside and slightly ahead of
     *  its track, then lowers into a visible hover-in facing the prey (audit #1), never the hunting climb. */
    private void nipApproach(YukkuriEntity target, boolean cooled, double horizontal) {
        Vec3 at = target.position();
        Vec3 run = target.getDeltaMovement().multiply(1, 0, 1);
        Vec3 ahead = run.lengthSqr() > 1e-4 ? run.normalize() : flatUnit(at.subtract(animal.position()));
        // The side of the prey's track the hunter is already on, so the cut never crosses over the prey.
        Vec3 side = new Vec3(-ahead.z, 0, ahead.x);
        if (side.dot(animal.position().subtract(at)) < 0) side = side.scale(-1);
        double width = animal.getBbWidth();
        Vec3 cut = at.add(ahead.scale(width * NIP_LEAD)).add(side.scale(NIP_BERTH));
        double height = Math.min(clearHeight(cut), PredatorPlayMove.nipHeight(animal.life().personality().boldness()));
        Vec3 goal = cut.add(0, height, 0);
        phase(Task.CHASE);
        // Overtake at a wide berth with the body held on the prey, so the hunter arrives already facing it and the bearing
        // sweep of the pass happens outside the hover's 2 blocks (never back-first, then a fast swing, before the peck).
        if (flightSweepClear(animal.position(), goal)) directFlightFacing(goal, 1.15, target);
        else fly(goal, 1.15);
        if (task != Task.CHASE || prey != target) return;
        boolean arrived = animal.position().subtract(goal).horizontalDistanceSqr() < 1.2 && Math.abs(animal.getY() - goal.y) < 1.0;
        if (passTicks == 1)
            GameplayLog.event(animal, "predator", "nip pass low prey={} height={} lead={} distance={}",
                    target.getUUID(), height, width * NIP_LEAD, Math.sqrt(horizontal));
        if (cooled && animal.hasLineOfSight(target) && (arrived || passTicks > 70 && horizontal < 36)) setPass(Pass.STOOP);
    }
    /** Real horizontal velocity of the prey in blocks/tick (recovers grounded speed before vanilla friction). */
    private static Vec3 preyMotion(YukkuriEntity target) {
        Vec3 raw = target.onGround() ? BodyAbility.groundMotion(target) : target.getDeltaMovement().multiply(1, 0, 1);
        return raw.lengthSqr() > .09 ? raw.normalize().scale(.3) : raw;
    }
    /** Steers slightly ahead of a moving prey so flightStep's proportional gain paces it cleanly without lagging. */
    private Vec3 nipHoverLead(Vec3 hover, YukkuriEntity target) {
        Vec3 lead = hover.add(preyMotion(target).scale(2.5));
        return flightSweepClear(animal.position(), lead) ? lead : hover;
    }
    /** Hover spot right in front/beside the prey at mid-upper height, keeping surface clearance {@code gap}. */
    private Vec3 nipHoverSpot(YukkuriEntity target, double gap) {
        Vec3 fromPrey = flatUnit(animal.position().subtract(target.position()));
        double stand = (animal.getBbWidth() + target.getBbWidth()) * .5 + gap;
        Vec3 spot = target.position().add(fromPrey.scale(stand)).add(0, target.getBbHeight() * .55, 0);
        double floor = flightFloor(spot);
        for (var shape : level().getBlockCollisions(animal, bodyAt(spot)))
            if (!shape.isEmpty()) floor = Math.max(floor, shape.bounds().maxY + .04);
        return new Vec3(spot.x, Math.max(spot.y, floor), spot.z);
    }
    /** A teasing nip's close-in beat: slower low hover-in facing the prey, a readable pause before the peck, then
     *  predator_tease_nip with the light bite landing on the clip's nip marker before backing off still facing it. */
    private void nipStep(YukkuriEntity target, double horizontal) {
        var clip = ClipMarkers.of(NIP_CLIP);
        int nipAt = clip.ticks("nip", 6);
        if (nipTicks >= 0) {
            double gap = nipTicks >= Math.max(1, nipAt - 2) ? NIP_PECK_GAP : NIP_HOVER_GAP;
            Vec3 spot = nipHoverSpot(target, gap);
            Vec3 goal = nipHoverLead(spot, target);
            if (flightSweepClear(animal.position(), goal)) directFlightFacing(goal, 1.15, target);
            else if (flightSweepClear(animal.position(), spot)) directFlightFacing(spot, 1.15, target);
            else directFlightFacing(animal.position(), .6, target);
            if (!nipDealt && nipTicks >= nipAt) {
                double reach = (animal.getBbWidth() + target.getBbWidth()) * .5 + mouthReach() + .35;
                Vec3 delta = target.position().subtract(animal.position());
                boolean inReach = delta.horizontalDistanceSqr() <= reach * reach
                        && Math.abs(delta.y) <= animal.getBbHeight() + target.getBbHeight();
                if (inReach && animal.hasLineOfSight(target)) {
                    nipDealt = true;
                    if (nip(target)) return;
                    contactHold = false; withdrawGoal = null;
                    phase(Task.CHASE);
                    setPass(Pass.WITHDRAW);
                    return;
                }
                if (nipTicks >= nipAt + 3) {
                    nipDealt = true;
                    GameplayLog.event(animal, "predator", "play nip whiffed prey={} distance={}",
                            target.getUUID(), animal.distanceTo(target));
                    withdraw("nip_missed", target, goal);
                    return;
                }
            }
            return;
        }
        Vec3 hover = nipHoverSpot(target, NIP_HOVER_GAP);
        if (!flightSweepClear(animal.position(), hover)) {
            withdraw("body_path_blocked", target, hover);
            directFlight(animal.position().add(0, .8, 0), .85);
            return;
        }
        double dist = animal.position().distanceTo(hover);
        Vec3 steer = nipHoverLead(hover, target);
        if (nipHoverTicks < 0) {
            if (dist <= .55 && animal.hasLineOfSight(target)) {
                nipHoverTicks = 0;
                GameplayLog.event(animal, "predator", "nip hover pause prey={} distance={} height={}",
                        target.getUUID(), animal.distanceTo(target), animal.getY() - target.getY());
            } else if (horizontal > 100 || stoop.stalled(passTicks, dist, mouthReach())) {
                withdraw("contact_missed", target, hover);
                directFlight(animal.position().add(0, .8, 0), .85);
                return;
            }
            directFlightFacing(steer, 1.15, target);
            return;
        }
        directFlightFacing(steer, 1.15, target);
        int pauseTicks = PredatorPlayMove.nipHoverTicks(animal.life().personality().selfControl());
        if (++nipHoverTicks >= pauseTicks && dist <= .90 && animal.hasLineOfSight(target)) {
            nipHoverTicks = -1;
            nipTicks = 0;
            nipDealt = false;
            stoopHeading = flatUnit(target.position().subtract(animal.position()));
        } else if (nipHoverTicks > pauseTicks + 25) {
            withdraw("contact_missed", target, hover);
        }
    }
    /** A swat's pass lines up a level skim along the prey's flank with the prey on the hunter's right, leading the prey's
     *  movement along the exact flank tangent so the right wing's sweep carries cleanly across the flank. */
    private void skimApproach(YukkuriEntity target, boolean cooled, double horizontal) {
        Vec3 preyRun = preyMotion(target);
        Vec3 lead = target.position().add(preyRun.scale(10));
        Vec3 line = flankHeading(animal.position(), lead, flankApart(target), skimHeading);
        Vec3 entry = flankPoint(target, line).subtract(line.scale(Math.min(SKIM_RUN_IN, Math.max(2.0, Math.sqrt(horizontal) * .5))));
        phase(Task.CHASE);
        fly(entry, 1.3);
        if (task != Task.CHASE || prey != target) return;
        boolean lined = animal.position().subtract(entry).horizontalDistanceSqr() < 1.5 && Math.abs(animal.getY() - entry.y) < 1.0;
        if (cooled && animal.hasLineOfSight(target) && (lined || passTicks > 60 && horizontal < 36)) {
            skimHeading = line;
            setPass(Pass.STOOP);
        }
    }
    private double flankApart(YukkuriEntity target) { return (animal.getBbWidth() + target.getBbWidth()) * .5 + SKIM_GAP; }
    private Vec3 flankHeading(Vec3 from, Vec3 targetPos, double apart, Vec3 fallback) {
        Vec h = PredatorFlight.flankHeading(new Vec(from.x, 0, from.z), new Vec(targetPos.x, 0, targetPos.z), apart,
                fallback == null ? null : new Vec(fallback.x, 0, fallback.z));
        return new Vec3(h.x(), 0, h.z());
    }
    /** Beside the prey on the skim line's flank, the prey on the hunter's right: centre to centre the two half widths and
     *  the pass's gap, the feet a quarter of the prey's height over its own so the bodies pass side by side, never below
     *  the real floor or a water surface. */
    private Vec3 flankPoint(YukkuriEntity target, Vec3 line) { return flankPointAt(target.position(), target, line); }
    private Vec3 flankPointAt(Vec3 anchor, YukkuriEntity target, Vec3 line) {
        Vec3 out = new Vec3(line.z, 0, -line.x);
        double apart = flankApart(target);
        Vec3 point = new Vec3(anchor.x + out.x * apart, target.getY() + target.getBbHeight() * .25, anchor.z + out.z * apart);
        double floor = flightFloor(point);
        for (var shape : level().getBlockCollisions(animal, bodyAt(point)))
            if (!shape.isEmpty()) floor = Math.max(floor, shape.bounds().maxY + .04);
        return new Vec3(point.x, Math.max(point.y, floor), point.z);
    }
    private Vec3 flatUnit(Vec3 v) {
        Vec3 flat = v.multiply(1, 0, 1);
        if (flat.lengthSqr() < 1e-6) flat = animal.getLookAngle().multiply(1, 0, 1);
        return flat.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : flat.normalize();
    }
    /** After a nip the hunter does not turn its back: it backs off facing the prey through the shared FlightMoveControl
     *  and hangs there low, playing the nip clip's recoil and head-cock sway while watching the prey run off, then picks
     *  its next pass. Another nip goes straight back in low from here; any other move banks away on the playful withdraw. */
    private void watchNipped(YukkuriEntity target) {
        phase(Task.CHASE);
        if (withdrawGoal == null) withdrawGoal = watchSpot(target);
        directFlightFacing(withdrawGoal, .45, target);
        if (--nipWatchTicks > 0) return;
        withdrawGoal = null;
        if (playStarted && ticks >= playUntil) endPlay("budget");
        if (playful) choosePlayMove(target);
        setPass(playMove == PredatorPlayMove.Move.NIP ? Pass.APPROACH : Pass.WITHDRAW);
    }
    private Vec3 watchSpot(YukkuriEntity target) {
        Vec3 away = flatUnit(animal.position().subtract(target.position()));
        Vec3 spot = animal.position().add(away.scale(animal.getBbWidth() * .9)).add(0, animal.getBbHeight() * .45, 0);
        return flightSweepClear(animal.position(), spot) ? spot : animal.position();
    }
    /** Picks the next pass's playful move from the predator's personality, its kind's taste and what the prey's ground allows. */
    private void choosePlayMove(YukkuriEntity target) {
        var p = animal.life().personality();
        boolean swat = swatFeasible(target), pin = pinFeasible(target), lift = liftFeasible(target);
        double satiety = Temperament.ramp(animal.life().nutrition(), playFloor(), huntLine());
        var flavour = animal.getVariant() == YukkuriVariant.FLANDRE ? PredatorPlayMove.Flavour.INNOCENT : PredatorPlayMove.Flavour.HAUGHTY;
        PredatorPlayMove.Move previous = lastPlayMove;
        playMove = PredatorPlayMove.choose(flavour, previous, swat, pin, lift,
                p.boldness(), p.friendliness(), p.selfControl(), satiety, animal.getRandom().nextDouble());
        lastPlayMove = playMove;
        skimHeading = null;
        GameplayLog.event(animal, "predator", "play move chosen move={} swat={} pin={} lift={} last={} flavour={} boldness={} friendliness={} self_control={} satiety={}",
                playMove, swat, pin, lift, previous, flavour, p.boldness(), p.friendliness(), p.selfControl(), satiety);
    }
    /** The swat needs the prey clear of water and one body's height of open air above it. */
    private boolean swatFeasible(YukkuriEntity target) {
        return !target.isInWaterOrBubble() && clearHeight(target.position()) >= 1.5;
    }
    /** The pin needs free dry ground under the prey, a prey that will not fight back and a body it can mantle. */
    private boolean pinFeasible(YukkuriEntity target) {
        return !target.isPassenger() && !target.isVehicle() && !target.isInWaterOrBubble()
                && Hop.ground(target, target.position()) && !fightsBack(target)
                && target.getBbWidth() <= animal.getBbWidth() * 1.15
                && pinFeet(target) != null;
    }
    /** The lift needs a prey small enough for one mouth, a free mouth of its own, open air to hold it up and dry flat ground to drop it on. */
    private boolean liftFeasible(YukkuriEntity target) {
        return !target.isPassenger() && !target.isVehicle() && !target.isInWaterOrBubble() && !target.isInLava()
                && !animal.isInWaterOrBubble() && animal.getPassengers().isEmpty()
                && animal.component(YukkuriComponents.MOUTH).canCarryYoung()
                && ParentCarry.fitsSingleMouth(animal, target.getBbWidth(), target.getBbHeight())
                && clearHeight(target.position()) >= 4.2 // matches PredatorPlayMove.liftHeight()'s new 3.2..4.2 ceiling
                && dropGround(target);
    }
    /** Flat, dry, solid ground under the prey and its neighbours: no water, lava or step down the dropped body could catch. */
    private boolean dropGround(YukkuriEntity target) {
        Vec3 feet = target.position();
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                Vec3 at = new Vec3(feet.x + dx, feet.y, feet.z + dz);
                if (!Hop.ground(target, at)) return false;
                var cell = BlockPos.containing(at);
                if (!level().getFluidState(cell).isEmpty() || !level().getFluidState(cell.below()).isEmpty()) return false;
            }
        return true;
    }
    /** A prey this predator itself holds in its mouth for play (not a family child); the pursuit goes on through that hold. */
    private boolean heldForPlay(YukkuriEntity target) {
        return target.getVehicle() == animal && ParentCarry.predatorHeld(target) == animal;
    }
    /** The prey's own rear stand, just clear of its box, where the dive can end in the pounce; the ring is the fallback. */
    private Vec3 pinFeet(YukkuriEntity target) {
        Vec3 stand = Pin.stand(animal, target);
        Vec3 rear = new Vec3(stand.x - target.getX(), 0, stand.z - target.getZ());
        if (rear.lengthSqr() > 1e-9) {
            Vec3 feet = landingFeet(stand.add(rear.normalize().scale(.02)), target);
            if (feet != null) return feet;
        }
        BlockPos centre = BlockPos.containing(stand);
        Vec3 best = null;
        for (BlockPos cell : BlockPos.betweenClosed(centre.offset(-1, 0, -1), centre.offset(1, 0, 1))) {
            Vec3 feet = landingFeet(Vec3.atBottomCenterOf(cell), target);
            if (feet == null || feet.distanceToSqr(stand) > 4) continue;
            if (best == null || feet.distanceToSqr(stand) < best.distanceToSqr(stand)) best = feet;
        }
        return best;
    }
    /**
     * One swat pass, flown level along the prey's flank on the line fixed as the pass began: the run-in at full pace, the
     * clip's windup and sweep while gliding past the prey at its right, the blow landing on the first tick of the sweep
     * the prey is under the wing, then on out of the pass along the same line and up, never back. The withdraw arc that
     * follows carries the same heading on (user 12-07: no turning round on the spot).
     */
    private void swatStep(YukkuriEntity target, double horizontal) {
        phase(Task.DIVE);
        var clip = ClipMarkers.of(SWAT_CLIP);
        int impact = clip.ticks("impact", 9), follow = clip.ticks("follow", 12);
        Vec3 preyRun = preyMotion(target);
        if (swatTicks < 0) {
            // Re-aim along the exact flank tangent to the prey's predicted impact spot until windup starts (review #1 & audit #2).
            double apart = flankApart(target);
            Vec3 leadTarget = target.position().add(preyRun.scale(impact));
            if (skimHeading == null || animal.position().subtract(leadTarget).horizontalDistance() > apart + .55)
                skimHeading = flankHeading(animal.position(), leadTarget, apart, skimHeading);
            Vec3 line = skimHeading, leadBeside = flankPointAt(leadTarget, target, line), beside = flankPoint(target, line);
            Vec3 runOut = leadBeside.add(line.scale(SKIM_RUN_OUT));
            if (!flightSweepClear(animal.position(), leadBeside) || !flightSweepClear(leadBeside, runOut)) {
                withdraw("body_path_blocked", target, leadBeside);
                directFlight(animal.position().add(0, .8, 0), .85);
                return;
            }
            double leadBack = PredatorFlight.swatLeadDistance(BodyAbility.flightPace(animal, SKIM_SWEEP_SPEED), impact);
            Vec3 windup = leadBeside.subtract(line.scale(leadBack));
            Vec3 out = new Vec3(line.z, 0, -line.x);
            double latErr = Math.abs(animal.position().subtract(leadBeside).dot(out));
            double dy = Math.abs(animal.getY() - windup.y);
            double toLeadBeside = leadBeside.subtract(animal.position()).dot(line);
            double toBeside = beside.subtract(animal.position()).dot(line);
            if (toLeadBeside < .2 || toBeside < -.5) {
                withdraw("contact_missed", target, leadBeside);
                directFlight(animal.position().add(0, .8, 0), .85);
                return;
            }
            // 3D windup gate (review #1): require genuine flank offset and skim height before starting the wing-sweep clip.
            boolean onFlank = latErr <= .35 && dy <= .50;
            boolean inWindup = onFlank && (windup.distanceToSqr(animal.position()) <= .36
                    || toLeadBeside >= .75 && toLeadBeside <= leadBack + .35);
            if (!inWindup) {
                double dist = animal.position().distanceTo(windup);
                if (horizontal > 100 || stoop.stalled(passTicks, dist, mouthReach())) {
                    withdraw("contact_missed", target, windup);
                    directFlight(animal.position().add(0, .8, 0), .85);
                    return;
                }
                // Fly through windup at full pace once on the flank; otherwise aim straight onto windup to shed lateral/height error.
                Vec3 aim = onFlank && flightSweepClear(animal.position(), runOut) ? runOut : windup;
                directFlight(aim, 1.4);
                return;
            }
            swatTicks = 0; swatHit = false;
            GameplayLog.event(animal, "predator", "swat windup prey={} distance={} clip={} impact={} follow={} side_gap={} rise={}",
                    target.getUUID(), animal.distanceTo(target), SWAT_CLIP, impact, follow,
                    Math.abs(leadTarget.subtract(animal.position()).dot(out)), animal.getY() - target.getY());
        }
        Vec3 line = skimHeading, beside = flankPoint(target, line);
        if (swatTicks <= follow && !swatHit) {
            // Fly briskly past the live flank without braking short so a running prey cannot outrun the sweep.
            Vec3 sweepGoal = beside.add(line.scale(SKIM_RUN_OUT));
            directFlight(flightSweepClear(animal.position(), sweepGoal) ? sweepGoal : beside, SKIM_SWEEP_SPEED);
            if (swatTicks >= impact && swatBlow(target, line, swatTicks == follow)) return;
        } else {
            // Out of the pass along its own line and up, whether the blow landed or whiffed: never after the tossed prey.
            if (withdrawGoal == null) {
                Vec3 rise = new Vec3(0, animal.getBbHeight() * 2, 0), out = animal.position().add(line.scale(SKIM_RUN_OUT)).add(rise);
                withdrawGoal = flightSweepClear(animal.position(), out) ? out : animal.position().add(rise);
            }
            directFlight(withdrawGoal, 1.5);
        }
        if (++swatTicks >= clip.length()) {
            stoopHeading = line;
            swatTicks = -1; swatHit = false; playMove = null; skimHeading = null;
            contactHold = false; withdrawGoal = null;
            phase(Task.CHASE);
            setPass(Pass.WITHDRAW);
            if (playful && playStarted && ticks >= playUntil) endPlay("budget");
        }
    }
    /**
     * The swat's one blow, tried each tick of the clip's sweep until the prey is under the sweeping wing: beside the
     * hunter within the wing's reach and level with its body. A blunt hit (no bite mark) that throws the prey up and on the
     * way the wing swept it, along the pass and away from the hunter; {@code last} is the sweep's last tick, where a prey
     * still out of reach is a real whiff. Returns true when it killed and the hunter moved to its meal.
     */
    private boolean swatBlow(YukkuriEntity target, Vec3 line, boolean last) {
        Vec3 apart = target.position().subtract(animal.position());
        double reach = (animal.getBbWidth() + target.getBbWidth()) * .5 + WING_REACH;
        boolean alongside = apart.y <= animal.getBbHeight() && apart.y + target.getBbHeight() >= -WING_REACH;
        if (apart.horizontalDistanceSqr() > reach * reach || !alongside || !animal.hasLineOfSight(target)) {
            if (last) {
                swatHit = true;
                GameplayLog.event(animal, "predator", "swat whiffed prey={} distance={} reach={} rise={}",
                        target.getUUID(), Math.sqrt(apart.horizontalDistanceSqr()), reach, apart.y);
            }
            return false;
        }
        swatHit = true;
        hits++; lastHit = ticks; missedStoops = 0;
        beginPlayClock(PredatorPlayMove.Move.SWAT);
        playNips++;
        float before = target.getHealth();
        boolean accepted = target.hurtBlow(level().damageSources().mobAttack(animal), SWAT_DAMAGE);
        boolean goesOn = target.isAlive() && !target.body().dying();
        Vec3 toss = Vec3.ZERO;
        if (goesOn) {
            toss = Motor.toss(animal, target, line.add(flatUnit(apart).scale(.8)), "predator_swat");
            // When accepted, hurtBlow -> Reactions.Threat.struck -> StruckResponse owns the single sad.struck_plea/hurt_plea
            // reaction (audit #8a); only an unaccepted hit needs a fallback startle.
            if (!accepted) Performances.play(target, "fear.struck", Facts.of("afraid"));
        }
        GameplayLog.event(animal, "predator", "swat impact prey=#{} uuid={} accepted={} damage={} wound=blunt health={} -> {} alive={} toss={} toss_up={} distance={}",
                target.getId(), target.getUUID(), accepted, SWAT_DAMAGE, before, target.getHealth(), target.isAlive(),
                Math.sqrt(toss.horizontalDistanceSqr()), toss.y, Math.sqrt(apart.horizontalDistanceSqr()));
        if (goesOn) return false;
        stoopHeading = line;
        swatTicks = -1; swatHit = false; playMove = null; skimHeading = null; withdrawGoal = null;
        phase(Task.CHASE);
        endPlay("killed");
        rest(EAT_PAUSE, "prey_kill");
        return true;
    }
    /** One stoop of the pin: dive onto the prey's rear stand, and the dive itself ends in the pounce when it can reach. */
    private void pinApproach(YukkuriEntity target) {
        phase(Task.DIVE);
        if (!animal.predatorFlying()) { pinStep(target); return; }
        Vec3 feet = pinFeet(target);
        if (feet == null) { playMove = PredatorPlayMove.Move.NIP; return; }
        // A running arrival adds its step to the hop's reach, so the pounce may start before the prey's stand is reached.
        boolean grounded = animal.onGround() && !animal.isInWaterOrBubble() && freeStand(animal.position(), target);
        if (grounded && (SurfaceApproach.at(animal, feet) || pinCandidate(target).withinReach(animal))) {
            animal.setPredatorFlying(false);
            pinGrounded = true; pinWalkTicks = 0;
            GameplayLog.event(animal, "predator", "pin landed prey={} feet={} distance={}",
                    target.getUUID(), animal.position(), animal.distanceTo(target));
            pinStep(target);
            return;
        }
        flyToFeet(feet, true);
    }
    /** The pin this body would start on the prey from where it stands now. */
    private Pin pinCandidate(YukkuriEntity target) {
        return new Pin(animal, target, PredatorPlayMove.pinTicks(animal.life().personality().selfControl(),
                animal.life().personality().boldness()), "predator");
    }
    /** A grounded pounce: close the last step on foot, then let the motor own the hold; a refusal is a real miss. */
    private void pinStep(YukkuriEntity target) {
        if (activePin != null) {
            if (activePin.result() == null) return;
            pinRelease(target);
            return;
        }
        if (!target.isAlive() || target.body().dying()) return; // the pursuit end lands beside the body
        Pin candidate = pinCandidate(target);
        if (candidate.withinReach(animal)) {
            if (animal.motor().run(this, candidate)) { activePin = candidate; pinWalkTicks = 0; return; }
            var refusal = animal.motor().refusal();
            candidate.refused(animal, refusal != null ? refusal : new Outcome.Interrupted(animal.motor().startRefusal().reason()));
            animal.setPredatorFlying(true);
            withdraw("pin_refused", target, target.position());
            setPass(Pass.APPROACH);
            playMove = null;
            return;
        }
        // Wings are her real speed: a prey that keeps its lead on foot is a missed pin, and she takes to the air again.
        if (++pinWalkTicks > PIN_WALK_LIMIT) {
            GameplayLog.event(animal, "predator", "pin missed prey={} distance={} walked={}",
                    target.getUUID(), animal.distanceTo(target), pinWalkTicks);
            animal.setPredatorFlying(true);
            pinGrounded = false;
            withdraw("pin_missed", target, target.position());
            setPass(Pass.APPROACH);
            playMove = null;
            return;
        }
        SurfaceApproach.walk(animal, Pin.stand(animal, target), .85);
    }
    /** The pin ended: one last press for a hold carried to its end, then the prey is let go, or the kill goes to the meal. */
    private void pinRelease(YukkuriEntity target) {
        Pin pin = activePin;
        activePin = null;
        playMove = null;
        boolean held = pin.contacted(), completed = pin.result() instanceof Outcome.Done;
        if (held && completed && target.isAlive()) {
            hits++; lastHit = ticks; missedStoops = 0;
            beginPlayClock(PredatorPlayMove.Move.PIN);
            playNips++;
            float before = target.getHealth();
            boolean accepted = target.hurtBiteWound(level().damageSources().mobAttack(animal), BITE_DAMAGE);
            if (accepted) { animal.life().spendEnergy(2); bittenPrey = target; bittenAt = level().getGameTime(); }
            GameplayLog.event(animal, "predator", "pin press prey=#{} uuid={} accepted={} damage={} health={} -> {} alive={}",
                    target.getId(), target.getUUID(), accepted, BITE_DAMAGE, before, target.getHealth(), target.isAlive());
            if (!target.isAlive() || target.body().dying()) {
                endPlay("killed");
                rest(EAT_PAUSE, "prey_kill");
                return;
            }
        } else {
            if (held) { beginPlayClock(PredatorPlayMove.Move.PIN); playNips++; }
            GameplayLog.event(animal, "predator", "pin released prey={} held={} completed={} outcome={}",
                    target.getUUID(), held, completed, pin.result() == null ? "running" : pin.result().reason());
        }
        animal.setPredatorFlying(true);
        contactHold = false; withdrawGoal = null;
        phase(Task.CHASE);
        setPass(held && completed ? Pass.WITHDRAW : Pass.APPROACH);
        if (playful && playStarted && ticks >= playUntil) endPlay("budget");
    }
    /** One stoop of the lift-and-drop: snatch the small prey at the lips, climb over its own ground, hover, then let it fall. */
    private void liftStep(YukkuriEntity target) {
        if (liftTicks >= 0) { liftCarry(target); return; }
        phase(Task.DIVE);
        Vec3 contact = biteApproach(target);
        if (contact == null || !flightSweepClear(animal.position(), contact)) {
            withdraw(contact == null ? "mouth_below_clearance" : "body_path_blocked", target, contact);
            directFlight(animal.position().add(0, .8, 0), .85);
            return;
        }
        if (!mouthTouches(target) || !animal.hasLineOfSight(target)) { directFlight(contact, 1.6); return; }
        // The grab bite is the ordinary bite's damage, paid before the prey leaves the ground.
        hits++; lastHit = ticks; missedStoops = 0;
        beginPlayClock(PredatorPlayMove.Move.LIFT_DROP);
        playNips++;
        float before = target.getHealth();
        boolean accepted = target.hurtBiteWound(level().damageSources().mobAttack(animal), BITE_DAMAGE);
        if (accepted) { animal.life().spendEnergy(2); bittenPrey = target; bittenAt = level().getGameTime(); }
        boolean goesOn = target.isAlive() && !target.body().dying();
        GameplayLog.event(animal, "predator", "lift snatch prey=#{} uuid={} accepted={} damage={} health={} -> {} alive={}",
                target.getId(), target.getUUID(), accepted, BITE_DAMAGE, before, target.getHealth(), target.isAlive());
        if (!goesOn) {
            playMove = null;
            endPlay("killed");
            rest(EAT_PAUSE, "prey_kill");
            return;
        }
        liftGround = target.getY();
        ParentCarry.predatorHold(animal, target);
        int lift = ParentCarry.mouthLift(animal, target);
        if (lift < 0 || !Motor.mount(target, animal, "predator_play_lift")) {
            ParentCarry.endPredatorHold(animal, target);
            withdraw(lift < 0 ? "lift_blocked" : "lift_refused", target, target.position());
            directFlight(animal.position().add(0, .8, 0), .85);
            return;
        }
        contactHold = false; withdrawGoal = null;
        liftTicks = 0; liftStage = 0;
        liftHover = PredatorPlayMove.hoverTicks(animal.life().personality().selfControl());
        GameplayLog.event(animal, "predator", "lift mounted prey=#{} uuid={} ground={} height={} hover={} lift_ticks={}",
                target.getId(), target.getUUID(), liftGround,
                PredatorPlayMove.liftHeight(animal.life().personality().boldness()), liftHover, lift);
    }
    /** The held prey rises over its own ground, dangles through the hover clock and falls at the drop clip's release marker. */
    private void liftCarry(YukkuriEntity target) {
        // Once the release marker has let the prey go, the rest of the clip plays out without it.
        if (liftStage < 3 && (target.getVehicle() != animal || !ParentCarry.isPredatorHold(animal, target))) {
            liftTicks = -1; liftStage = 0; playMove = null;
            return;
        }
        if (!canSustainFlight() || animal.isInWaterOrBubble()) {
            // No flight or a soak ends the lift: the prey is let go where it really hangs.
            endPlay(animal.isInWaterOrBubble() ? "water" : "energy");
            stop();
            return;
        }
        phase(Task.CHASE);
        switch (liftStage) {
            case 0 -> {
                double aim = liftGround + PredatorPlayMove.liftHeight(animal.life().personality().boldness());
                double feet = ParentCarry.rawSeat(animal, target, 1f).y;
                if (feet >= aim - .05) {
                    liftStage = 1; liftTicks = 0;
                    GameplayLog.event(animal, "predator", "lift hover prey={} height={} ground={} ticks={}",
                            target.getUUID(), feet - liftGround, liftGround, liftHover);
                    return;
                }
                directFlight(animal.position().add(0, aim - feet, 0), .7);
            }
            case 1 -> {
                directFlight(animal.position(), .6);
                if (++liftTicks > liftHover) { liftStage = 2; liftTicks = 0; }
            }
            case 2 -> {
                directFlight(animal.position(), .6);
                int release = ClipMarkers.of(DROP_CLIP).ticks("release", 6);
                if (liftTicks == release) {
                    Vec3 at = target.position();
                    ParentCarry.endPredatorHold(animal, target);
                    Motor.dismount(target, at, Vec3.ZERO, "predator_play_drop");
                    target.frightenFrom(animal);
                    GameplayLog.event(animal, "predator", "lift drop prey=#{} uuid={} at={} clip={} release={} height={}",
                            target.getId(), target.getUUID(), GameplayLog.at(at), DROP_CLIP, release, at.y - liftGround);
                    liftStage = 3;
                }
                liftTicks++;
            }
            case 3 -> {
                // The tail of the drop clip: the hunter hangs over the fallen prey facing it, then takes its playful leave.
                directFlightFacing(animal.position(), .6, target);
                if (liftTicks > ClipMarkers.of(DROP_CLIP).length()) {
                    liftTicks = -1; liftStage = 0; playMove = null;
                    contactHold = false; withdrawGoal = null;
                    setPass(Pass.WITHDRAW);
                    if (playful && playStarted && ticks >= playUntil) endPlay("budget");
                    return;
                }
                liftTicks++;
            }
        }
    }
    /** One bite or combat strike at the end of a stoop; returns true when a kill moved on to its eat pause. */
    private boolean hit(YukkuriEntity target) {
        if (!retaliation && playful) return nip(target);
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
        rest(EAT_PAUSE, "prey_kill");
        return true;
    }
    /** Nutrition floor below {@link #huntLine()} under which a hunter that just caught its prey still finishes it
     *  outright (hungry predators hunt as always); above it, the catch plays first. */
    private double playFloor() {
        var p = animal.life().personality();
        double patience = Temperament.ramp(p.selfControl(), 25, 85);
        double warmth = Temperament.ramp((p.boldness() + p.friendliness()) / 2.0, 30, 80);
        return huntLine() - (PLAY_SPAN_BASE + PLAY_SPAN_PATIENT * patience + PLAY_SPAN_WARMTH * warmth);
    }
    /** How many hunt-elapsed {@link #ticks} a decided play lasts before the next landed hit is the real kill. */
    private int playBudget() {
        var p = animal.life().personality();
        double patience = Temperament.ramp(p.selfControl(), 25, 85);
        double warmth = Temperament.ramp((p.boldness() + p.friendliness()) / 2.0, 30, 80);
        double satiety = Temperament.ramp(animal.life().nutrition(), playFloor(), huntLine());
        return (int) Math.round((PLAY_TICKS_BASE + PLAY_TICKS_PATIENT * patience + PLAY_TICKS_WARMTH * warmth) * (.5 + .5 * satiety));
    }
    /** Decided once, as a predation pursuit begins (never a retaliation), from the hunter's own hunger: a not-very-hungry
     *  hunter (nutrition at or above {@link #playFloor()}) means to play with this catch, so the whole pursuit reads as play
     *  from takeoff (its face, its low first pass); a hungry one hunts as any hungry hunt does. A parent whose nestlings
     *  wait to be fed brings its catch home instead of playing with it (design j7 tease-distinct, note 6). */
    private void intendPlay() {
        double floor = playFloor();
        boolean rearing = provisionChild() != null;
        playful = !rearing && animal.life().nutrition() >= floor;
        playStarted = false;
        playStart = ticks;
        if (playful || rearing)
            GameplayLog.event(animal, "predator", "play intended={} nutrition={} floor={} rearing={}",
                    playful, animal.life().nutrition(), floor, rearing);
    }
    /** Starts the play budget clock on the first landed playful contact of whichever move opened play. */
    private void beginPlayClock(PredatorPlayMove.Move firstMove) {
        if (!playful || playStarted) return;
        playStarted = true;
        playStart = ticks; playUntil = ticks + playBudget();
        lastPlayMove = firstMove;
        GameplayLog.event(animal, "predator", "play started nutrition={} floor={} budget={} first_move={}",
                animal.life().nutrition(), playFloor(), playUntil - playStart, firstMove);
    }
    /** A playful landed contact is a light nip (user 12-08: 1.25, half the kill bite) fired on the nip clip's marker:
     *  after wind-back and dab, the clip continues through recoil and head-cock sway while {@link #watchNipped} hangs
     *  back facing the prey. A nip can still fell a worn prey (user 12-06): a kill ends play and moves to the eat pause. */
    private boolean nip(YukkuriEntity target) {
        biteTicks = 0;
        if (nipTicks < 0) nipTicks = 0;
        hits++; lastHit = ticks; missedStoops = 0;
        beginPlayClock(PredatorPlayMove.Move.NIP);
        boolean accepted = target.hurtBiteWound(level().damageSources().mobAttack(animal), NIP_DAMAGE);
        if (accepted) { animal.life().spendEnergy(2); bittenPrey = target; bittenAt = level().getGameTime(); }
        playNips++;
        boolean goesOn = target.isAlive() && !target.body().dying();
        GameplayLog.event(animal,"predator","play nip n={} prey_health={} damage={} accepted={} alive={}",
                playNips, target.getHealth(), NIP_DAMAGE, accepted, target.isAlive());
        if (!goesOn) { endPlay("killed"); rest(EAT_PAUSE, "prey_kill"); return true; }
        var p = animal.life().personality();
        nipWatchTicks = ClipMarkers.of(NIP_CLIP).length() + PredatorPlayMove.nipWatchExtra(p.selfControl(), p.friendliness());
        GameplayLog.event(animal, "predator", "play nip watch begin prey={} ticks={}", target.getUUID(), nipWatchTicks);
        return false;
    }
    /** Single reset point for play: no-ops once play is already over, logs once otherwise. Reached from the budget
     *  running out (after a nip's watch or a move), the pursuit ending in {@code tick}, any interruption ({@link #stop})
     *  and a switch into combat ({@link #mode}). */
    private void endPlay(String reason) {
        cancelPin(reason);
        releaseHeldPrey(reason);
        // The swat pass and the nip watch keep their own spot in withdrawGoal; a later ordinary withdraw picks its own.
        if (swatTicks >= 0 || nipWatchTicks > 0) withdrawGoal = null;
        swatTicks = -1; swatHit = false; playMove = null; skimHeading = null;
        liftTicks = -1; liftStage = 0; liftHover = 0;
        nipTicks = -1; nipDealt = false; nipHoverTicks = -1; nipWatchTicks = -1;
        playStarted = false;
        if (!playful) return;
        GameplayLog.event(animal,"predator","play ended reason={} nips={} ticks={}", reason, playNips, ticks - playStart);
        playful = false;
    }
    /** Every end of play lets a prey still in the mouth go where it really hangs, never through a family set-down. */
    private void releaseHeldPrey(String reason) {
        for (var rider : animal.getPassengers())
            if (rider instanceof YukkuriEntity prey && ParentCarry.predatorHeld(prey) == animal) {
                ParentCarry.endPredatorHold(animal, prey);
                Motor.dismount(prey, prey.position(), Vec3.ZERO, "predator_play_" + reason);
                GameplayLog.event(animal, "predator", "lift released prey={} reason={} at={}", prey.getUUID(), reason, prey.position());
            }
    }
    /** A held prey left over from a reload (no lift clock survives it) is set down once, where it is. */
    private void releaseStaleHold() {
        if (liftTicks >= 0) return;
        releaseHeldPrey("stale");
    }
    /** Every way play can end lets the held prey go: the pin's own cancel also releases the prey's Held. */
    private void cancelPin(String reason) {
        if (activePin == null) return;
        activePin = null;
        animal.motor().cancel(this, reason);
    }
    /** Prey within 8 blocks that see the pursuit bolt; seeing goes through the shared sight (view cone, no wall), not a bare ray. */
    private void alertPrey() {
        for (var target : level().getEntitiesOfClass(YukkuriEntity.class, animal.getBoundingBox().inflate(8),
                y -> !EcologyRoutines.predator(y) && y.isAlive() && !y.inert() && Senses.sees(y, animal)))
            target.frightenFrom(animal);
    }
    /** Prey out of sight for a real interval is lost; any sight of it starts the count again. */
    private boolean lostPrey() {
        if (ticks % 5 != 0) return false;
        unseenTicks = animal.hasLineOfSight(prey) && PreyEyes.seen(animal, prey) ? 0 : unseenTicks + 5;
        return unseenTicks > PerchScore.lostAfter(animal.life().personality().trait(Trait.BOLDNESS));
    }
    private void phase(Task next) {
        if(task!=next)GameplayLog.limited(animal,"predator","phase:"+next,100,"phase {} -> {}; prey={} elapsed={}",
                task,next,prey==null?"none":prey.getUUID(),ticks);
        task=next;
    }
    public void stop() {
        endPlay("interrupted");
        endPadPush();
        visiting = null;
        if (task == Task.BRANCH_HOP && animal.childhood().hopping()) animal.childhood().stopHop();
        if (task == Task.FIRST_FLIGHT && animal.childhood().nestling()) {
            GameplayLog.event(animal, "childhood", "first flight outcome={} feet={} energy={}",
                    animal.onGround() ? "interrupted" : "falling", animal.position(), animal.life().energy());
            animal.setPredatorFlying(false);
        }
        watchTicks = 0;
        takeoffExit = null;
        if (task == Task.FOUND) nestBuild.stop();
        if (animal.predatorFlying() && !dryLanded() && canSustainFlight()) {
            cancelNestSearch();
            if (task != Task.LAND) { pendingRest = 0; restTicks = 0; eatRemains = null; landAvoidingFoe(); }
            return;
        }
        if(task!=Task.NONE)GameplayLog.event(animal,"predator","activity stopped; task={} prey={} elapsed={} health={}/{} energy={}",
                task,prey==null?"none":prey.getUUID(),ticks,animal.getHealth(),animal.getMaxHealth(),animal.life().energy());
        if (task == Task.LAND && animal.onGround()) {
            animal.component(YukkuriComponents.MOUTH).releaseItems(Purpose.NEST, 20);
            if (landingAvoid != null && animal.position().distanceToSqr(landingAvoid) > WITHDRAW_CLEARANCE_SQR)
                animal.setPanicTicks(0);
        }
        landingAvoid = null;
        refusedStands.clear();
        cancelNestSearch();
        mode(false, "stopped");
        task = Task.NONE; prey = null; food = null; corpse = null; territoryTarget = null; destination = null; restTicks = pendingRest = 0; eatRemains = null;
        animal.getNavigation().stop(); animal.setPredatorFlying(false);
        cooldown = Math.max(cooldown, 20);
    }
    private void endPadPush() {
        if (clearingPad != null) {
            animal.motor().cancel(this, "pad_push_ended");
            clearingPad = null;
        }
    }
    public void interruptFounding() { if (task == Task.FOUND) stop(); }
    /** Hurt, fright, an order or fire ends the play and lets a held prey go. */
    public void interrupted() { interruptFounding(); endPlay("interrupted"); }
    /** A predator that died mid-pin leaves no prey held under it. */
    public void releaseAtDeath() { endPlay("death"); }
    public CompoundTag save() {
        var tag = new CompoundTag(); tag.putString("Order", order.name()); tag.putInt("Cooldown", cooldown);
        tag.putBoolean("NaturalSpawn", naturalSpawn); if (commander != null) tag.putUUID("Commander", commander);
        if (animal.level().getGameTime() < avoidTerritoryUntil) tag.putLong("AvoidTerritoryUntil", avoidTerritoryUntil);
        nestBuild.save(tag);
        if (failedVisits.size() > 0) {
            long now = animal.level().getGameTime();
            var cells = new ListTag();
            failedVisits.snapshot().forEach((visit, until) -> {
                if (until <= now) return;
                var blocked = new CompoundTag();
                blocked.putUUID("Child", visit.child());
                blocked.putLong("Ground", visit.groundCell());
                blocked.putLong("Stand", visit.standCell());
                blocked.putLong("Until", until);
                cells.add(blocked);
            });
            if (!cells.isEmpty()) tag.put("FailedVisits", cells);
        }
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
        cooldown = Math.clamp(tag.getInt("Cooldown"), 0, 400); naturalSpawn = tag.getBoolean("NaturalSpawn");
        avoidTerritoryUntil = tag.getLong("AvoidTerritoryUntil");
        nestBuild.load(tag);
        failedVisits.clear();
        for (var saved : tag.getList("FailedVisits", Tag.TAG_COMPOUND)) {
            var blocked = (CompoundTag)saved;
            if (!blocked.hasUUID("Child")) continue;
            var visit = new Visit(blocked.getUUID("Child"), blocked.getLong("Ground"), blocked.getLong("Stand"));
            failedVisits.put(visit, blocked.getLong("Until"));
        }
        var lost = tag.getCompound("LostNest");
        lostNest = lost.contains("Pos") ? BlockPos.of(lost.getLong("Pos")) : null;
        lostNestUntil = lost.getLong("Until");
    }
    public static final class BehaviorGoal extends Goal {
        private final YukkuriEntity animal;
        public BehaviorGoal(YukkuriEntity animal) { this.animal = animal; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return animal.predator().canUse(); }
        @Override public boolean canContinueToUse() { return animal.predator().active() && animal.predator().runnable(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() { animal.predator().start(); }
        @Override public void tick() { animal.predator().tickGoal(); }
        @Override public void stop() { animal.predator().stop(); }
    }
}
