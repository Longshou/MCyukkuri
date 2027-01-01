package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.life.ColdRescuePolicy;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.perception.CompanionMemory;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.SceneHold;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.entity.component.SyncSlot;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.BodyDriver;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.ContactGeometry.Reach;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.TimelineClock;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.action.Stow;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.motor.geom.CarryGeometry;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.geom.PlaceGeometry;
import io.github.longshou.mcyukkuri.motor.geom.FloorSearch;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.motor.surface.HostMove;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence.Fix;
import io.github.longshou.mcyukkuri.pose.Belly;
import io.github.longshou.mcyukkuri.predator.PreyEyes;
import io.github.longshou.mcyukkuri.social.PersonMath;
import io.github.longshou.mcyukkuri.status.CoverSearch;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * A parent carries a dependent young over land as a real passenger, in the hold the shared Grab chose for it:
 * a hatted Marisa's braid lifts it onto her brim while the brim has free room, then one more goes in her mouth; Chen holds
 * one on each tail; Reimu holds several in her mouth within a volume budget; a hatless Marisa takes one in her mouth or at
 * her braid tip; everyone else one in the mouth (project design). A retrieval lifts every nearby dependent the live holds can
 * still carry before it leaves, and a hit on a carrying parent can shake one loose ({@link #struck}). The walk home is the shared Walk; the put-down is the
 * shared Release at the child's own position for a real reason (a brim or tail child is first lowered to the ground with
 * the braid or tail), never copied, never teleported to a goal. The only record is {@link #HOLDS}: which hold each child is
 * in. Client code reads it with the synced riders through {@link #rawSeat} / {@link #mouthLane} / {@link #brimSeat}; the
 * drawn pose follows the live carrier model in client ParentCarryPresentation.
 *
 * <p>MAP (sections in file order; list them with {@code grep -n '// ==== '}):
 * <pre>
 * state             - Purpose/Step/Leg/Hold/Tail/Pause/FailedHome, carry fields, the motor owner
 * hold record       - predatorHeld, write, nestSpot, plan, predator holds, pinned and rider reads
 * hold geometry     - model-space turns, seats, mouth lift, braid sets and every seat query
 * braid-tip lifts   - braided lift, rise ticks, way-points along the braid tip
 * brim lifts        - brim route, ride, walk and hop
 * brim free room    - hat and head poses, head supports, headwear radius, free head places
 * capacity and rules - needsCarry, holdsFor, capacityProblem, canSeat, ready, ranks, room
 * pick-up           - pickup due and tick, purpose, stand, the shared Grab
 * flight gathering  - startFlight, decide, bind, patience, tickFlight, leave-behind
 * bound threat flight - flightGoal, tickBound, run/refuge/hide, finish
 * carrying          - tick/ours/prune/adopt/aboard, set-down goal, walk home, let-go points, lowering
 * struck and load   - shedHead, letGone, struck, load, describe
 * </pre>
 */
public final class ParentCarry {
    // ==== state ====
    public enum Purpose { MIGRATE, RETRIEVE, NEST_RIM, PROTECT, ERRAND, RESCUE_COLD }
    public enum Step { WORKING, FAILED }
    /** The bound threat flight: gather the young within her patience, run with them to the nest (or, with none, to cover or away), set each down there; at a refuge that is no nest she then stays low beside them (HIDE). */
    private enum Leg { GATHER, RUN, SET, HIDE }
    /** How one carried child is held. */
    public enum Hold {
        MOUTH, BRIM, TAIL_LEFT, TAIL_RIGHT, BRAID, HEAD;
        /** What reaches the child for this hold: the braid for the brim and the braid tip, the mouth's rule for the rest. */
        public Reach reach() { return this == BRIM || this == BRAID || this == HEAD ? Reach.BRAID : Reach.MOUTH; }
        public boolean tail() { return this == TAIL_LEFT || this == TAIL_RIGHT; }
        public String key() { return name().toLowerCase(Locale.ROOT); }
    }
    /**
     * The one record of how each carried child is held, keyed by child UUID: {@code H} the hold, {@code X}/{@code Z} its spot
     * on the brim (a braid-tip child's set-down beside the carrier), {@code D} the tick its set-down began (with the reason
     * {@code R} and re-lift pause {@code P}), and for a Grab's target still being lifted its entity id {@code I} and low lean
     * {@code L}; a braid-tip child's rise ({@link #braided}) adds {@code T}, {@code Y}, {@code PX}/{@code PY}/{@code PZ} and {@code PH}; a brim
 * lift ({@link #brimLifted}) adds its clip's start {@code T}, the young's offset off the braid's grip {@code EX}/{@code EY}/{@code EZ} and
 * its walk on the brim {@code W}, which a brim lowering ({@link #BRIM_LOWER}) records again.
     * A mouth lift shares the start and height keys, with duration {@code U}; a lowering's duration is {@code N}.
     * A predator's play hold adds {@code P} and its own start {@code PT}: the prey hangs at the lips, but it is no family child.
     * A lowering uses host {@code S}, local endpoint {@code DX}/{@code DY}/{@code DZ}, start {@code LX}/{@code LY}/{@code LZ}
     * and pace {@code LV}; a nest's world cushion target uses {@code NX}/{@code NY}/{@code NZ}.
     * Synced, and saved with the family.
     */
    public static final SyncSlot<CompoundTag> HOLDS = new SyncSlot<>(EntityDataSerializers.COMPOUND_TAG, CompoundTag::new);
    /** Pause before the same child is picked up again after an interruption; feeding gets longer. */
    static final int HOLD_TICKS = 100, FEED_HOLD_TICKS = 200;
    /** A retrieval has arrived home within this distance of its centre (blocks): the walk ends and the children go onto its pad
     *  (project design: a nest and the doorway stand in front of it). */
    private static final double HOME_REACH = 2.5;
    private static final int MAX_CARRY_TICKS = 12000;
    /** A loaded adult at about one block/s needs 96 seconds for a long march, plus room for detours. */
    private static final int MARCH_CARRY_TICKS = 2400;
    /** A mouth or braid-tip hold takes a child up to this share of the carrier's volume, scaled by strength (project design). */
    static final double HOLD_FRACTION = .20;
    /** Reimu's mouth cavity (measured on her model, project design): the summed volume of the babies in it stays within this
     *  fraction of her own, scaled by strength; a baby also has to pass her lips, whose width is this share of her own. */
    static final double MOUTH_LOAD_FRACTION = .05, LIP_WIDTH_FRACTION = .28;
    /** Chen's tails: one baby per tail, each up to this fraction of her volume times strength (project design, measured so the two babies clear each other and her body). */
    static final double TAIL_BABY_FRACTION = .027;
    /** The last fifth of the working load gives a visible warning before the hold is full. */
    private static final double STRAIN_LOAD = .8;
    /** A retrieval takes the dependents this close before it leaves, for at most this many ticks of its walk (project design). */
    private static final double GATHER_RANGE = 8;
    private static final int GATHER_TICKS = 600;
    /**
     * Flight gathering (project design): the parent's patience to start another child is {@code FLIGHT_BASE + FLIGHT_PER_MARGIN * margin}
     * ticks, margin = (boldness + attachment) / 2 - (30 + fear / 3), capped at {@code FLIGHT_MAX} for a real threat ({@code SHELTER_GATHER_TICKS}
     * for rain/flood/relocation) and never longer than the threat needs to cover the gap to {@link #IMMEDIATE_DANGER} at its real closing speed.
     * A child already being fetched gets its own travel (distance at the urgent gait) plus {@code GRAB_ALLOWANCE} for the lift, also bounded by
     * the threat's closing time.
     */
    private static final int FLIGHT_BASE = 10, FLIGHT_PER_MARGIN = 3, FLIGHT_MAX = 160, SHELTER_GATHER_TICKS = 80, GRAB_ALLOWANCE = 60;
    /**
     * One decision per danger: the choice is not asked again for the same threat within a gather's longest span plus a lift and the
     * re-lift pause (320 ticks; a strike reopens it, {@link #struck}). The bound flight carries at most {@code MAX_TRIPS} trips per
     * decision: the first gather and one more for the young she could not take. A bound flight stays dormant for {@code ARM_GRACE}
     * ticks at most when its goal cannot start (a hazard goal holds the body), see {@link #tick}.
     */
    private static final int DECISION_MEMORY = FLIGHT_MAX + GRAB_ALLOWANCE + HOLD_TICKS, MAX_TRIPS = 2, ARM_GRACE = 20;
    /** Walk request of a parent running for a child in danger: at or above {@code Gait.FAST_REQUEST} (1.15), the running gait. */
    private static final double URGENT_GAIT = 1.2;
    /** A parent who leaves a child behind stops to look back for {@code CALL_BASE_TICKS} + attachment / {@code CALL_PER_ATTACHMENT} ticks (31 -> 18, 85 -> 29). */
    private static final int CALL_BASE_TICKS = 12, CALL_PER_ATTACHMENT = 5;
    /** An attached parent (50 or more) calls to the child; a loosely attached one only cries out in fear. */
    private static final int CALLING_ATTACHMENT = 50;
    private static final double FLIGHT_GATHER_RANGE = 6.0, IMMEDIATE_DANGER = 4;
    /** A flight with no nest looks for cover (tall grass) or open ground this far from where she stands, the reach the design gives a hiding place; she arrives within {@code REFUGE_ARRIVED} of the stand. */
    private static final double REFUGE_REACH = 16, REFUGE_ARRIVED = .3;
    /** On open ground she runs on with the young while she still senses the danger at a stand, at most this many legs more (4 x 16 blocks). */
    private static final int MAX_OPEN_LEGS = 3;
    /** How long she lies low with the young while the danger is still in her senses before she stirs and chooses again: the patience of a steady body, {@code HIDE_BASE + HIDE_PER_CONTROL * selfControl} ticks (200 to 600). */
    private static final int HIDE_BASE = 200, HIDE_PER_CONTROL = 4;
    /** The young she lies low with: those within this of her (the set-down puts them beside her). */
    private static final double HIDE_REACH = 4;
    /** Reimu lets a baby out of her mouth by this clip: it opens, the baby leaves by {@code release} and the lips shut by {@code closed}. */
    public static final String MOUTH_RELEASE = "mouth_release";
    /** Tail seat: the shelf of the curled tail behind and beside the body (model units, idle pose, full curl). */
    private record Tail(float x, float y, float z) {}
    /** One seat per tail (left, right), model units; matches the curl drawn by ParentCarryPresentation (the client follows the live tail). */
    private static final Map<String, Tail[]> TAILS = Map.of(
            "chen", new Tail[]{new Tail(-3.52f, 6.46f, 8.01f), new Tail(3.52f, 6.46f, 8.01f)},
            "chen_longtail", new Tail[]{new Tail(-2.93f, 6.82f, 9.05f), new Tail(2.93f, 6.82f, 9.05f)},
            "chen_roundtail", new Tail[]{new Tail(-2.95f, 4.99f, 8.78f), new Tail(2.95f, 4.99f, 8.78f)});
    /**
     * Mouth lanes (project design): children hang side by side across the lips in boarding order, each gripped at the
     * top-rear of its head; the closed lips stretch a little for each extra child, and a child whose lane lies past them is
     * held by its inner side lock instead (lower on the head, so it rides a little higher and fans outward). Carrier model units.
     */
    static final double LANE_GAP = .12, MOUTH_HALF = 1.6, LIP_STRETCH = .25, GRIP_SIDE = 5.2, GRIP_DROP = 3.2, LANE_FAN = 12;
    /** The grip on a child's head: top-rear of the head, the scruff; the braid tip closes there too. Measured on the standard
     *  body, and on any other shape the same place of it ({@link BodyShape#at}). */
    private static final double GRIP_Y = 8.2, GRIP_Z = 4.0;
    /** This child's scruff above its feet (its own model units, its back toward +z). */
    public static Vec scruff(YukkuriView child) { return BodyShape.of(child.assetId()).at(0, GRIP_Y, GRIP_Z); }
    /** How high this child's scruff is above its feet (blocks). */
    public static double scruffHeight(YukkuriView child) { return scruff(child).y() * size(child) / 16; }
    /** The bite sits this far in front of the lip plane (carrier model units), so the hanging back clears the face; lanes
     *  out at the cheeks come forward a little more (per squared lane offset) to clear the side locks. */
    public static final double LIP_GAP = .8, LANE_FORWARD = .035;
    /** Forward offset of a lane's bite from the lip plane (carrier model units). */
    public static double biteForward(MouthLane lane) { return LIP_GAP + LANE_FORWARD * lane.side() * lane.side(); }
    /** The lowest a hanging child's feet are above the carrier's feet (carrier model units). */
    public static final double MOUTH_FLOOR = .2;
    private record PickupFacts(WorldSignature scene, boolean ready, boolean childFree, Reason refusal) {}
    private record Pause(long until, String reason, PickupFacts failedPickup, FailedHome failedHome, CarryPause lasting) {}

    private PickupFacts pickupFacts(YukkuriEntity child) {
        var scene = WorldSignature.of(child.position(), carrier.position(), Encounter.hostBlockers(carrier, child));
        return new PickupFacts(scene, ready() && carrier.motor().current() == null,
                pickupFree(child, child.coldStiff()) && child.life().mealTicks() == 0 && !child.isPanicking(), new Grab(child).check(carrier).reason());
    }

    /** A failed route shared by the young headed to that home. Recheck it while considering a new retrieval. */
    private static final class FailedHome {
        final BlockPos home, from;
        final Vec3 stand;
        long checkAt;
        boolean routeMissing;

        FailedHome(YukkuriEntity carrier, BlockPos home, Vec3 stand, boolean routeMissing) {
            this.home = home;
            this.stand = stand;
            this.from = carrier.blockPosition();
            this.routeMissing = routeMissing;
            this.checkAt = carrier.level().getGameTime() + HOLD_TICKS;
        }

        boolean reachableAgain(YukkuriEntity carrier, BlockPos destination) {
            if (!home.equals(destination)) return true;
            long now = carrier.level().getGameTime();
            if (now < checkAt) return false;
            checkAt = now + HOLD_TICKS;
            var next = carrier.life().homeApproach(home);
            if (next == null || !SurfaceApproach.canApproach(carrier, next)) {
                routeMissing = true;
                return false;
            }
            return routeMissing || !next.equals(stand) || !from.equals(carrier.blockPosition());
        }
    }

    private final YukkuriEntity carrier;
    private final Map<UUID, Pause> pauses = new HashMap<>();
    /** Grip-time diagnostics only, bounded by this carrier's passengers; never saved. */
    private final Map<UUID, String> holdChoices = new HashMap<>();
    private Purpose purpose;
    private long since;
    /** She was already hungry when she lifted it: that hunger is why she is going, and does not end the carry. */
    private boolean liftedHungry;
    /** Homeless errand carry: the far destination last seen (kept across the pickup detour) and the last tick an errand drove it. */
    private Vec3 errandAim;
    private long errandSeen = -1;
    private UUID lifting;
    /** As a rider: the carrier it last yielded its own goals to. */
    private UUID yieldedTo;
    /** The dependent this retrieval goes for next, recomputed every tick while it still has holds for one (no reservation: the
     *  child's own wait for a carrying parent reads it, {@link #awaitsCarrier}). */
    private UUID gathering;
    /** Flight gathering: no new child is started after {@code flightUntil}; the child being fetched ({@code flightTarget}) has until
     *  {@code childUntil}; {@code callUntil} is the end of the look-back beat of a parent leaving a child behind (0 = no beat). */
    private long flightUntil, childUntil, callUntil;
    private boolean flightThreat;
    private UUID flightTarget;
    /** Young that are running along beside this fleeing parent (too big or full to carry), and young left behind for a second carry trip. */
    private final List<UUID> followYoung = new ArrayList<>();
    private final List<UUID> missedYoung = new ArrayList<>();
    private long shieldUntil;
    /** Where the bound threat flight is (null: none, see {@link #flightGoal}), when it was armed, its trips so far and the danger it flees. */
    private Leg leg;
    private long armedAt;
    private int trips;
    /** The danger the bound flight flees: read back from the body's threat evidence while it still holds it ({@link #danger}). */
    private UUID dangerId;
    /** The place a flight with no nest runs the young to (chosen once when she runs; null before), whether this flight had no nest to run
     *  to, whether the refuge is cover, the tick she lay low there and since when the danger is out of her senses (0 while she senses it). */
    private Vec3 refuge;
    /** The danger she last lay low from until it left her senses, or that outlasted her patience twice: she leaves the place for it. */
    private UUID lostDanger;
    /** The danger whose presence ran out her patience in the hide last time (the first time she only moves deeper). */
    private UUID outlasted;
    private boolean homeless, refugeCover, hidePlayed;
    private long hideSince, hideLostSince;
    private int openLegs;
    /** The flight goal is running; whether it already logged its first set-down. */
    private boolean flightRunning, setLogged;
    /** The one decision per danger: whom it was about and when (the choice is not asked again for the same danger until a strike). */
    private UUID decidedFor;
    private long decidedAt = Long.MIN_VALUE / 2;
    private Release settingDown;
    /** The last set-down of one of her children that failed, whoever ran it; an ended intent's handoff inherits it. */
    private Release failedRelease;
    /** Destination of the carry's own Walk and the failure that ends its trip. */
    private Vec3 walkTo;
    private BlockPos walkHome;
    private BlockPos rainCover;
    private boolean rainCoverTried;
    private FailedHome failedHome;
    private String giveUp, settingWhy, settingNeedCause;
    /** The set-down goal is running. */
    private boolean setting;
    /** The carry as the motor owner: active while a lift runs, a set-down runs, or the family carry task walks the child home. */
    private final MotorOwner owner = new MotorOwner() {
        @Override public String ownerId() { return "family_carry"; }
        @Override public boolean active() { return lifting != null || setting || leg != null || purpose != null && carrier.family().task() == FamilyLife.Task.CARRY; }
        @Override public void finished(Action action, Outcome outcome) {
            if (action instanceof Walk && outcome instanceof Outcome.Blocked blocked) {
                if (refuge != null && walkHome == null) refugeWalkFailed(blocked.reason(), blocked.detail());
                else homeWalkFailed(blocked.reason(), blocked.detail(), false);
            }
        }
    };
    /** NEST_RIM: the nest whose rim the child lay on; its baby cushion target is synced in the hold record. */
    private BlockPos rimNest;

    ParentCarry(YukkuriEntity carrier) { this.carrier = carrier; }

    // ==== hold record ====

    private static CompoundTag entry(YukkuriView carrier, UUID child) { return carrier.carryHolds().getCompound(child.toString()); }
    private static Hold holdOf(CompoundTag e) { return e.contains("H") ? Hold.values()[Math.clamp(e.getByte("H"), 0, Hold.values().length - 1)] : Hold.MOUTH; }
    /** How this carrier holds this child (a passenger without a record hangs in the mouth). */
    public static Hold hold(YukkuriView carrier, YukkuriView child) { return holdOf(entry(carrier, child.getUUID())); }
    /** Whether this carrier has an explicit hold record for {@code child} in {@link #HOLDS}. */
    public static boolean hasHoldRecord(YukkuriView carrier, YukkuriView child) { return entry(carrier, child.getUUID()).contains("H"); }
    /** A completed saved hold (not a live pre-mount Grab plan), so reload always re-attaches a recorded rider. */
    private static boolean savedHold(YukkuriView carrier, YukkuriView child) {
        var e = entry(carrier, child.getUUID());
        return e.contains("H") && !e.contains("I");
    }
    /** Whether this record is a predator's play hold (a live prey at the lips), not a family carry. */
    public static boolean isPredatorHold(YukkuriView carrier, YukkuriView prey) { return entry(carrier, prey.getUUID()).getBoolean("P"); }
    /** The predator whose mouth holds this body for play, or null. */
    public static YukkuriEntity predatorHeld(YukkuriEntity body) {
        return body.getVehicle() instanceof YukkuriEntity carrier && isPredatorHold(carrier, body) ? carrier : null;
    }
    /** Ticks this body has hung in a predator's mouth (the hold's own clock), or -1 when no predator holds it. */
    public static float predatorHeldTicks(YukkuriEntity body) {
        if (!(body.getVehicle() instanceof YukkuriEntity carrier)) return -1;
        var e = entry(carrier, body.getUUID());
        return e.getBoolean("P") ? carrier.level().getGameTime() - e.getLong("PT") : -1;
    }
    private static void write(YukkuriEntity carrier, UUID child, CompoundTag e) {
        var all = carrier.carryHolds().copy();
        if (e == null) all.remove(child.toString()); else all.put(child.toString(), e);
        carrier.syncComponentData(HOLDS, all);
    }
    private static Vec3 nestSpot(YukkuriView carrier, YukkuriView child) {
        var e = entry(carrier, child.getUUID());
        return e.contains("NX") ? new Vec3(e.getFloat("NX"), e.getFloat("NY"), e.getFloat("NZ")) : null;
    }
    public static Vec3 nestDestination(YukkuriView carrier, YukkuriView child) { return nestSpot(carrier, child); }
    public static void nestSpot(YukkuriEntity carrier, YukkuriEntity child, Vec3 spot) {
        var e = entry(carrier, child.getUUID()).copy();
        e.putFloat("NX", (float) spot.x); e.putFloat("NY", (float) spot.y); e.putFloat("NZ", (float) spot.z);
        write(carrier, child.getUUID(), e);
    }
    /** A Grab of this carrier starts lifting {@code child} into {@code hold}: its brim spot is chosen now, among the brim's children. */
    public static void plan(YukkuriEntity carrier, YukkuriEntity child, Hold hold, boolean lean, SurfaceHost source) {
        if (hold(carrier, child) == Hold.HEAD) {
            var head = entry(carrier, child.getUUID()).copy();
            head.putInt("I", child.getId());
            write(carrier, child.getUUID(), head);
            return;
        }
        var e = new CompoundTag();
        e.putByte("H", (byte) hold.ordinal());
        e.putInt("I", child.getId());
        if (lean) e.putBoolean("L", true);
        var spot = hold == Hold.BRIM ? freeBrimSpot(carrier, child, brimDiscs(carrier, child)) : null;
        if (spot != null) { e.putFloat("X", spot[0]); e.putFloat("Z", spot[1]); }
        // The host the child is lifted off (or the one beside it then), kept for this carry: its surface holds the child up.
        var on = Attach.of(child) instanceof AttachState.OnHost ride ? ride.host().entity() : null;
        var host = source != null ? source.entity() : on != null ? on : carrier.level().getEntities(child, child.getBoundingBox().inflate(2, 1, 2), near -> near instanceof SurfaceHost)
                .stream().min(Comparator.comparingDouble(child::distanceToSqr)).orElse(null);
        if (host != null) { e.putInt("S", host.getId()); if (on != null) e.putBoolean("SO", true); }
        write(carrier, child.getUUID(), e);
    }
    /** A predator takes a live small prey in its mouth for play: one record, marked as the predator's, never a family child. */
    public static void predatorHold(YukkuriEntity carrier, YukkuriEntity prey) {
        var e = new CompoundTag();
        e.putByte("H", (byte) Hold.MOUTH.ordinal());
        e.putBoolean("P", true);
        e.putLong("PT", carrier.level().getGameTime());
        write(carrier, prey.getUUID(), e);
    }
    /** The predator lets the prey out of its mouth; the record goes before the dismount, so no family carry adopts it. */
    public static void endPredatorHold(YukkuriEntity carrier, YukkuriEntity prey) {
        if (isPredatorHold(carrier, prey)) write(carrier, prey.getUUID(), null);
    }
    /** How far (blocks) under the carry's host surface held feet are still pinned to it when the carry did not begin on it. */
    private static final double PIN = .3;
    /** The lowest a held child's feet may be here: on its carry host's surface under them (Occupancy.surfaceUnder), always for
     *  the host it was lifted off, within {@link #PIN} for the one beside it then, so it goes over a brim, never through it. */
    public static double pinned(YukkuriView carrier, YukkuriView child, Vec3 feet) {
        var e = entry(carrier, child.getUUID());
        if (!e.contains("S") || !(carrier.level().getEntity(e.getInt("S")) instanceof SurfaceHost host)) return feet.y;
        if (e.contains("DX") && e.contains("D")) return feet.y;
        double top = Occupancy.surfaceUnder(host, child.getBbWidth(), feet);
        return top > feet.y && (e.getBoolean("SO") || top - feet.y <= PIN) ? top : feet.y;
    }
    /** The host this carry began on or beside, while it is in the world (the client's lift path reads its surface). */
    public static SurfaceHost carryHost(YukkuriView carrier, YukkuriView child) {
        var e = entry(carrier, child.getUUID());
        int id = e.contains("S") ? e.getInt("S") : carrier.vehicleId();
        return carrier.level().getEntity(id) instanceof SurfaceHost host ? host : null;
    }
    /** The riders in one hold, in boarding order. */
    public static List<YukkuriView> riders(YukkuriView carrier, Hold hold) {
        var out = new ArrayList<YukkuriView>();
        for (var rider : carrier.passengerViews()) if (hold(carrier, rider) == hold) out.add(rider);
        return out;
    }
    /** The body this carrier's Grab is lifting into a braid hold (the brim or the braid tip), or null. */
    public static YukkuriView braidTarget(YukkuriView carrier) {
        if (!carrier.motorAction().equals(Grab.ID)) return null;
        var all = carrier.carryHolds();
        for (var key : all.getAllKeys()) {
            var e = all.getCompound(key);
            if (e.contains("I") && holdOf(e).reach() == Reach.BRAID
                    && (holdOf(e) == Hold.HEAD || !carrier.hasPassengerId(UUID.fromString(key)))) return carrier.yukkuriView(e.getInt("I"));
        }
        return null;
    }
    /** Whether the braid reaches for this target in its low lean (clip braid_reach_low). */
    public static boolean braidLean(YukkuriView carrier, YukkuriView target) { return entry(carrier, target.getUUID()).getBoolean("L"); }
    /** Mouth carry closes the carrier's mouth on the child. */
    public static boolean mouthCarrying(YukkuriView carrier) { return carrier.isVehicle() && !riders(carrier, Hold.MOUTH).isEmpty(); }
    /** A child sits on the brim or hangs from the braid: the braid cannot carry the hat on or off. */
    public static boolean braidBusy(YukkuriView carrier) {
        if (carrier.foodOnBraid()) return true;
        if (!carrier.isVehicle()) return false;
        for (var rider : carrier.passengerViews()) if (hold(carrier, rider) != Hold.HEAD && hold(carrier, rider).reach() == Reach.BRAID) return true;
        return false;
    }
    /** The braid itself grips a child now: one hanging at its tip, one it is still carrying onto the brim or lowering off the brim or
     *  head, or the one a Grab's braid closes on. A child sitting on the brim or the head leaves the braid free. */
    public static boolean braidGripping(YukkuriView carrier) {
        if (braidTarget(carrier) != null) return true;
        if (!carrier.isVehicle()) return false;
        for (var rider : carrier.passengerViews()) {
            var hold = hold(carrier, rider);
            if (hold == Hold.BRAID || hold.reach() == Reach.BRAID && (placing(carrier, rider, 0) || lowering(carrier, rider, 0) >= 0)) return true;
        }
        return false;
    }
    /** A child sits on the brim: the carrier keeps a steady idle or walk, the brim pose the server places it on (not while the braid is
     *  still setting one there, nor while it plays a brim clip for another). */
    public static boolean brimCarrying(YukkuriView carrier) {
        String clip = carrier.getAnimationId();
        if (!carrier.isVehicle() || clip.equals(BRIM_LIFT) || clip.equals(BRIM_LOWER)) return false;
        for (var rider : riders(carrier, Hold.BRIM)) if (!placing(carrier, rider, 0)) return true;
        return false;
    }
    /** This brim young is still on its way to its spot (riding the braid's lift, then walking on the brim): drawn there, not yet seated. */
    public static boolean placing(YukkuriView carrier, YukkuriView child, float partial) {
        var e = entry(carrier, child.getUUID());
        return holdOf(e) == Hold.BRIM && e.contains("T") && brimRide(carrier, child, e, partial) != null;
    }
    /** The steady pose a brim carrier is drawn and measured in. */
    public static String carryAction(YukkuriView carrier) {
        String clip = carrier.getAnimationId();
        return YukkuriAction.gait(clip) ? clip : YukkuriAction.IDLE.id();
    }
    /** Ticks a brim or tail child takes to come down to the ground: the braid clip's set-down, its place to release markers. */
    public static int lowerTicks() {
        var clip = ClipMarkers.of(Grab.BRAID_LIFT);
        return Math.max(1, clip.ticks("release", 46) - clip.ticks("place", 38));
    }
    /** The tick a lowered child's set-down began, or -1 when it is not being set down. */
    public static long setDownTick(YukkuriView carrier, YukkuriView child) { var e = entry(carrier, child.getUUID()); return e.contains("D") ? e.getLong("D") : -1; }
    /** Ticks into Reimu's release clip for this baby (the clip's own clock), or -1 when she is not letting it out of her mouth. */
    public static float mouthReleaseTicks(YukkuriView carrier, YukkuriView child, float partial) {
        long since = multi(carrier) && hold(carrier, child) == Hold.MOUTH ? setDownTick(carrier, child) : -1;
        return since < 0 ? -1 : carrier.level().getGameTime() - since + partial;
    }
    /**
     * How far a baby Reimu lets out has dropped from her lips to the ground (0..1, falling from rest), or -1 when she is not letting
     * one out: it stays at her lips until her mouth_release clip's release marker, then drops by its closed marker.
     */
    public static float mouthDrop(YukkuriView carrier, YukkuriView child, float partial) {
        float out = mouthReleaseTicks(carrier, child, partial);
        if (out < 0) return -1;
        var clip = ClipMarkers.of(MOUTH_RELEASE);
        int release = clip.ticks("release", 20);
        float q = Math.clamp((out - release) / Math.max(1, clip.ticks("closed", 26) - release), 0, 1);
        return q * q;
    }
    /** Ticks of Reimu's release clip still to play, the lips shutting by its end; 0 for every other hold. */
    public static int mouthReleaseLeft(YukkuriView carrier, YukkuriView child) {
        float played = mouthReleaseTicks(carrier, child, 0);
        return played < 0 ? 0 : Math.max(0, ClipMarkers.of(MOUTH_RELEASE).length() - (int) played);
    }
    /** How much of Reimu's mouth cavity this baby fills (1: the whole cavity), strength aside; the cheeks swell by the sum. */
    public static double cavityShare(YukkuriView carrier, YukkuriView child) {
        return volume(child) / (MOUTH_LOAD_FRACTION * volume(carrier));
    }
    /** How far a lowered child has come down (0 seated .. 1 on the ground), or -1 when it is not being set down. */
    public static float lowering(YukkuriView carrier, YukkuriView child, float partial) {
        var e = entry(carrier, child.getUUID());
        return e.contains("D") ? Math.clamp((carrier.level().getGameTime() - e.getLong("D") + partial) / e.getInt("N"), 0, 1) : -1;
    }
    public static boolean riding(YukkuriEntity carrier, Entity child) { return child instanceof YukkuriEntity && carrier.hasPassenger(child); }
    /** The carry looks after this rider (it lifted it itself, or took it over): a hit draws for it instead of letting it go. */
    public static boolean keeps(YukkuriEntity carrier, YukkuriEntity child) { return entry(carrier, child.getUUID()).getBoolean("C"); }
    /** This young rides in a parent's carry (family carry or a predator carrying its own young): it cannot bolt, so a fright pulse does not make it try. */
    public static boolean carriedByParent(YukkuriEntity child) {
        return child.getVehicle() instanceof YukkuriEntity carrier && riding(carrier, child)
                && (keeps(carrier, child) || carrier.profile().dangerToYukkuri()
                        && !isPredatorHold(carrier, child) && carrier.family().caresFor(child));
    }
    /** This young is held in a Reimu's mouth, where it is not drawn. */
    public static boolean hiddenInMouth(YukkuriEntity child) {
        return child.getVehicle() instanceof YukkuriEntity carrier && riding(carrier, child) && multi(carrier)
                && hold(carrier, child) == Hold.MOUTH && !retainedLowering(carrier, child);
    }

    /** A stopped lowering retains its measured offset; mouth/tail continuations use that source instead of their rest anchor. */
    public static boolean retainedLowering(YukkuriView carrier, YukkuriView child) {
        var e = entry(carrier, child.getUUID());
        return e.contains("LX") && (!e.contains("D") || holdOf(e).reach() != Reach.BRAID);
    }
    private static double size(YukkuriView v) { return v.growthScale() * v.getScale(); }
    /** Reimu carries babies in her mouth, several at once; every other mouth carrier holds one. */
    public static boolean multi(YukkuriView carrier) { return carrier.getVariant() == YukkuriVariant.REIMU; }
    private static float ease(float q) { q = Math.clamp(q, 0, 1); return q * q * (3 - 2 * q); }

    // ==== hold geometry ====

    private static float yaw(YukkuriView carrier, float partial) {
        return carrier.level().isClientSide ? Mth.rotLerp(partial, carrier.previousBodyYaw(), carrier.bodyYaw()) : carrier.bodyYaw();
    }
    /** A point in the carrier's model units as a world position, the carrier turned to {@code yaw}. */
    private static Vec3 world(YukkuriView carrier, float partial, Vector3f model, float yaw) {
        model.mul((float) size(carrier) / 16).rotateY((180 - yaw) * Mth.DEG_TO_RAD);
        var base = carrier.level().isClientSide ? carrier.getPosition(partial) : carrier.position();
        return base.add(model.x, model.y, model.z);
    }
    /** The same on the server, the point left unchanged. */
    private static Vec3 worldAt(YukkuriEntity carrier, float yaw, Vector3f model) { return world(carrier, 1, new Vector3f(model), yaw); }
    /** A world point in the carrier's model units with it turned to {@code yaw}. */
    private static Vector3f modelAt(YukkuriView carrier, float yaw, Vec3 world) {
        return modelAt(carrier, carrier.position(), yaw, world);
    }
    private static Vector3f modelAt(YukkuriView carrier, Vec3 stand, float yaw, Vec3 world) {
        var d = world.subtract(stand);
        return new Vector3f((float) d.x, (float) d.y, (float) d.z).rotateY(-(180 - yaw) * Mth.DEG_TO_RAD).mul(16 / (float) size(carrier));
    }

    /** Feet of the carried child before any collision adjustment, by its hold; a child being set down on its way to the ground. */
    public static Vec3 rawSeat(YukkuriView carrier, YukkuriView child, float partial) {
        return rawSeat(carrier, child, partial, yaw(carrier, partial));
    }
    /** The same with the carrier turned to {@code yaw}: the passenger update and Release's turn admission read this one seat. */
    private static Vec3 rawSeat(YukkuriView carrier, YukkuriView child, float partial, float yaw) {
        var record = entry(carrier, child.getUUID());
        if (!record.contains("D") && record.contains("LX"))
            return world(carrier, partial, new Vector3f(record.getFloat("LX"), record.getFloat("LY"), record.getFloat("LZ")), yaw);
        if (record.contains("D") && BRIM_LOWER.equals(record.getString("LC")))
            return world(carrier, partial, brimDown(carrier, child, record, partial, modelAt(carrier, yaw, letGoPoint(carrier, child, yaw))), yaw);
        if (record.contains("D") && record.contains("LX") && hold(carrier, child).reach() == Reach.BRAID) {
            return transferPoint(carrier, child, record, letGoPoint(carrier, child, yaw),
                    carrier.level().getGameTime() - record.getLong("D") + partial, partial, yaw);
        }
        var hold = hold(carrier, child);
        Vector3f model;
        switch (hold) {
            case HEAD -> model = headPoint(carrier, child, partial);
            case BRIM -> {
                var seat = brimSeat(carrier, child);
                if (seat == null) model = ground(carrier, child, hold);
                else {
                    // On its way up it rides the braid's tuft and then walks from the brim edge to its spot.
                    model = brimPoint(carrier, child, partial);
                    var e = entry(carrier, child.getUUID());
                    var way = e.contains("T") ? brimRide(carrier, child, e, partial) : null;
                    if (way != null) return world(carrier, partial, way, yaw);
                }
            }
            case TAIL_LEFT, TAIL_RIGHT -> model = tail(carrier, hold);
            case BRAID -> {
                // On its way out it is drawn at the yaw the way was recorded with, the same on server and client.
                var e = entry(carrier, child.getUUID());
                var way = wayPoint(carrier, e, partial);
                if (way != null) return pinnedAt(carrier, child, world(carrier, partial, way, e.getFloat("Y")));
                model = setDown(e);
            }
            default -> model = mouthSeat(carrier, child);
        }
        if (hold == Hold.MOUTH && mouthLiftProgress(carrier, child, partial) < 1) model = mouthPoint(entry(carrier, child.getUUID()), model,
                carrier.level().getGameTime() + partial);
        if (record.contains("LX")) model = new Vector3f(record.getFloat("LX"), record.getFloat("LY"), record.getFloat("LZ"));
        float down = lowering(carrier, child, partial), drop = mouthDrop(carrier, child, partial);
        var at = world(carrier, partial, model, yaw);
        if (down >= 0) {
            var to = letGoPoint(carrier, child, yaw);
            at = at.lerp(to, drop >= 0 ? drop : ease(down));
        }
        return pinnedAt(carrier, child, at);
    }
    private static Vec3 pinnedAt(YukkuriView carrier, YukkuriView child, Vec3 at) {
        return new Vec3(at.x, pinned(carrier, child, at), at.z);
    }
    private static Vector3f mouthSeat(YukkuriView carrier, YukkuriView child) {
        var lane = mouthLane(carrier, child);
        var mouth = MouthPlacement.anchor(carrier);
        double rho = size(child) / size(carrier);
        return new Vector3f((float) lane.side(), (float) Math.max(MOUTH_FLOOR, mouth.y - lane.gripY() * rho),
                (float) (mouth.z + .35 - biteForward(lane) - lane.gripZ() * rho));
    }

    /** Shared passenger/render path, timed by path length and the carrier's ability. */
    public static float mouthLiftProgress(YukkuriView carrier, YukkuriView child, float partial) {
        var e = entry(carrier, child.getUUID());
        return e.contains("T") ? Math.clamp((carrier.level().getGameTime() - e.getLong("T") + partial) / e.getInt("U"), 0, 1) : 1;
    }
    /** Ticks since a mouth lift brought this child to the lips (negative while it is still on its way; large without a recorded lift). */
    public static float sinceMouthLift(YukkuriView carrier, YukkuriView child, float partial) {
        var e = entry(carrier, child.getUUID());
        return e.contains("T") ? carrier.level().getGameTime() - e.getLong("T") - e.getInt("U") + partial : Float.MAX_VALUE;
    }
    private static Vec vector(Vector3f p) { return new Vec(p.x, p.y, p.z); }
    private static Vector3f mouthPoint(CompoundTag e, Vector3f to, double tick) {
        var from = new Vec(e.getFloat("PX"), e.getFloat("PY"), e.getFloat("PZ"));
        var at = CarryGeometry.liftPoint(from, vector(to), e.getFloat("PH"), Math.clamp((tick - e.getLong("T")) / e.getInt("U"), 0, 1));
        return new Vector3f((float) at.x(), (float) at.y(), (float) at.z());
    }
    /** Records a checked mouth lift just before mounting; -1 means the real route is obstructed. */
    public static int mouthLift(YukkuriEntity carrier, YukkuriEntity child) {
        float yaw = carrier.bodyYaw();
        var from = modelAt(carrier, yaw, child.position());
        var to = mouthSeat(carrier, child);
        var host = carryHost(carrier, child);
        float high = Math.max(from.y, to.y);
        for (int i = 0; host != null && i <= WAY_SAMPLES; i++) {
            var p = new Vector3f(from).lerp(to, i / (float) WAY_SAMPLES);
            double top = Occupancy.surfaceUnder(host, child.getBbWidth(), worldAt(carrier, yaw, p).add(0, 1, 0));
            if (top > carrier.getY()) high = Math.max(high, (float) ((top - carrier.getY() + child.getBbHeight()) * 16 / size(carrier)));
        }
        int ticks = CarryGeometry.motionTicks(CarryGeometry.liftLength(vector(from), vector(to), high) * size(carrier) / 16,
                BodyAbility.of(carrier).walkSpeed());
        var e = entry(carrier, child.getUUID()).copy();
        e.putLong("T", carrier.level().getGameTime()); e.putInt("U", ticks); e.putFloat("PH", high);
        e.putFloat("PX", from.x); e.putFloat("PY", from.y); e.putFloat("PZ", from.z);
        for (int i = 1; i <= ticks; i++) if (!clear(carrier, child, worldAt(carrier, yaw, mouthPoint(e, to, e.getLong("T") + i)))) return -1;
        write(carrier, child.getUUID(), e);
        return ticks;
    }
    /** The ground endpoint in model units: in front of the mouth, at the braid's checked set-down, or under the tail. */
    private static Vector3f ground(YukkuriView carrier, YukkuriView child, Hold hold) {
        if (hold.tail()) return tail(carrier, hold).mul(1, 0, 1);
        if (hold == Hold.MOUTH) {
            var point = mouthSeat(carrier, child);
            double apart = (Occupancy.foot(carrier.getBbWidth()) + Occupancy.foot(child.getBbWidth())) * 16 / size(carrier);
            point.z = (float) Math.min(point.z, -apart);
            return point.mul(1, 0, 1);
        }
        // A brim young comes down where the braid's lowering clip leaves it, beside her braid side.
        if (hold == Hold.BRIM && brimSeat(carrier, child) != null) return groundTuft().mul(1, 0, 1);
        if (hold == Hold.HEAD) {
            var point = restTip();
            double length = Math.hypot(point.x, point.z);
            double apart = (carrier.getBbWidth() / 2 + headwearRadius(child)) * 16 / size(carrier);
            return point.mul((float) (Math.max(length, apart) / length), 0, (float) (Math.max(length, apart) / length));
        }
        return (hold == Hold.BRAID ? setDown(entry(carrier, child.getUUID())) : restTip()).mul(1, 0, 1);
    }
    private static Vector3f restTip() { var tip = ContactGeometry.braidTipModel(); return new Vector3f((float) tip.x, (float) MOUTH_FLOOR, (float) tip.z); }
    /** The braid tip's set-down beside her braid side, clear of her body and of the child's headwear (carrier model units). */
    private static Vector3f braidRest(YukkuriView carrier, YukkuriView child) {
        var rest = restTip();
        rest.x = Math.max(rest.x, (float) (CarryGeometry.BODY_HIGH.x() + headwearRadius(child) * 16 / size(carrier) + .3));
        return rest;
    }
    private static Vector3f setDown(CompoundTag e) {
        return e.contains("X") ? new Vector3f(e.getFloat("X"), e.contains("RY") ? e.getFloat("RY") : e.getFloat("PH"), e.getFloat("Z")) : restTip();
    }

    // ==== braid-tip lifts ====

    /** Points of a mouth lift tested against blocks before it is taken. */
    private static final int WAY_SAMPLES = 6;
    /**
     * The yaw a Grab turns the carrier to before its braid reaches for {@code child}: the bearing that puts the braid side on the
     * child (user 2026-11-05: she turns to her braid side), so the braid never reaches across her own body.
     */
    public static float braidTurn(YukkuriEntity carrier, YukkuriEntity child) { return ContactGeometry.braidYaw(carrier, child); }

    /**
     * The braid has closed on a braid-tip or head {@code child} (just before it is mounted): its rise goes into the hold record.
     * False when there is no clear rise: the Grab then ends without lifting it. Release chooses the support only after the child is held.
     */
    public static boolean braided(YukkuriEntity carrier, YukkuriEntity child, boolean lean) {
        var from = modelAt(carrier, carrier.bodyYaw(), child.position());
        double s = size(carrier);
        var water = child.blockPosition();
        while (!child.level().getFluidState(water.above()).isEmpty()) water = water.above();
        var fluid = child.level().getFluidState(water);
        double floor = Math.max(carrier.getY(), fluid.isEmpty() ? child.getY() : water.getY() + fluid.getHeight(child.level(), water));
        var host = carryHost(carrier, child);
        if (host != null) floor = Math.max(floor, carrier.getY() + host.container().rimY() - host.container().floorY());
        double surface = host == null ? floor : Occupancy.surfaceUnder(host, child.getBbWidth(), child.position().add(0, 1, 0));
        float high = (float) ((CarryGeometry.liftHeight(child.getY(), floor, surface, child.getBbHeight()) - carrier.getY()) * 16 / s);
        var raised = worldAt(carrier, carrier.bodyYaw(), new Vector3f(from.x, high, from.z));
        if (!clear(carrier, child, raised, null) || carrier.level().getBlockCollisions(child,
                child.getBoundingBox().expandTowards(raised.subtract(child.position())).deflate(.02)).iterator().hasNext()) return false;
        var e = entry(carrier, child.getUUID()).copy();
        boolean head = holdOf(e) == Hold.HEAD;
        e.putByte("H", (byte) Hold.BRAID.ordinal());
        if (head) e.putString("LC", "braid_head_take");
        e.putBoolean("L", lean);
        e.putFloat("Y", carrier.bodyYaw());
        e.putFloat("PX", from.x); e.putFloat("PY", from.y); e.putFloat("PZ", from.z);
        var rest = braidRest(carrier, child);
        e.putFloat("X", rest.x); e.putFloat("Z", rest.z); e.putFloat("PH", high);
        e.putFloat("RY", (float) Math.max(MOUTH_FLOOR, (floor + child.getBbHeight() - carrier.getY()) * 16 / s));
        e.putLong("T", carrier.level().getGameTime() + (head ? 0 : BraidFetch.marker(BraidFetch.HOLD, "lift_start") - BraidFetch.marker(BraidFetch.HOLD, "grip")));
        write(carrier, child.getUUID(), e);
        return true;
    }
    /** Ticks a braid-tip rise takes: its clip's lift_start to lift_end. */
    private static int riseTicks(CompoundTag e) {
        String clip = e.contains("LC") ? e.getString("LC") : BraidFetch.HOLD;
        return BraidFetch.marker(clip, "lift_end") - BraidFetch.marker(clip, "lift_start");
    }
    /** A braid-tip child's place on its rise to its set-down (carrier model units, drawn at the recorded yaw {@code Y}), or null once it
     *  is there. */
    private static Vector3f wayPoint(YukkuriView carrier, CompoundTag e, float partial) {
        if (!e.contains("T")) return null;
        float t = Math.max(0, carrier.level().getGameTime() - e.getLong("T") + partial);
        return t < riseTicks(e) ? risePoint(e, t / riseTicks(e)) : null;
    }
    /** The braid-tip lift: up off the host, across, down to the braid's set-down height, in one motion. */
    private static Vector3f risePoint(CompoundTag e, float u) {
        var at = CarryGeometry.liftPoint(new Vec(e.getFloat("PX"), e.getFloat("PY"), e.getFloat("PZ")), vector(setDown(e)), e.getFloat("PH"), u);
        return new Vector3f((float) at.x(), (float) at.y(), (float) at.z());
    }

    // ==== brim lifts ====

    /**
     * The braid's brim clips (standards lore braid_keys.py, clearance-gated offline against her body and hat): the braid curls
     * under the young beside her braid side, swings it out and up outside her body and holds it level with the brim just outside its
     * edge, where the young steps onto the brim and walks to its spot (user 2026-11-05: the braid only touches the hat, the young
     * moves onto it itself); the lowering is its own loop (up beside the cheek, out and down), never retracing. The young rides the clip's tuft end ({@code tip}).
     */
    public static final String BRIM_LIFT = "braid_brim_lift", BRIM_LOWER = "braid_brim_lower";
    /** How far (blocks) a young's ground may lie above or below the carrier's (a cushion, a slab) for the braid's grip: the tuft
     *  ride's offset eases that out as it lifts (project design). */
    private static final double BRIM_STEP = .15;
    /** Whether this carrier's form has the brim clips (they are authored per model; another form carries in its mouth). */
    private static boolean brimClips(YukkuriView carrier) { return ClipMarkers.tipped(carrier.assetId(), BRIM_LIFT); }
    /** The tuft end of a brim clip {@code ticks} into it (carrier model units): where the young rides. */
    private static Vector3f tuft(String clip, float ticks) {
        var p = ClipMarkers.of(clip).tip(ticks / 20);
        return new Vector3f((float) p.x(), (float) p.y(), (float) p.z());
    }
    private static int mark(String clip, String marker) { return BraidFetch.marker(clip, marker); }
    /** Where the braid holds a young beside the brim edge (carrier model units): the lift's place. */
    private static Vector3f edge() { return tuft(BRIM_LIFT, mark(BRIM_LIFT, "place")); }
    /** Where the braid takes or leaves a young on the ground (carrier model units): the lift's grip, the lowering's place. */
    private static Vector3f groundTuft() { return tuft(BRIM_LIFT, mark(BRIM_LIFT, "lift_start")); }
    /** How far from the carrier (blocks, horizontally) the braid takes a young off the ground. */
    public static double brimReach(YukkuriView carrier) { var g = groundTuft(); return Math.hypot(g.x, g.z) * size(carrier) / 16; }
    /** The yaw that brings the braid's ground grip onto {@code at} for the carrier standing at {@code stand}. */
    public static float brimYaw(Vec3 stand, Vec3 at) {
        var g = groundTuft();
        return SurfaceApproach.yaw(stand, at) - SurfaceApproach.yaw(Vec3.ZERO, new Vec3(-g.x, 0, -g.z));
    }
    /** How far (blocks) the young lies off the braid's ground grip for the carrier standing at {@code stand} and turned to it: its
     *  distance off the grip's reach, or its height past {@link #BRIM_STEP} off the carrier's ground. */
    public static double brimGap(YukkuriView carrier, Vec3 stand, YukkuriView child) {
        var at = child.position();
        return Math.max(Math.abs(at.y - stand.y) - BRIM_STEP, Math.abs(Math.hypot(at.x - stand.x, at.z - stand.z) - brimReach(carrier)));
    }
    /** The same tuft ride checked before the clip starts, from a proposed stand. */
    public static boolean brimRouteClear(YukkuriEntity carrier, YukkuriEntity child, Vec3 stand, float yaw) {
        return brimRideClear(carrier, child, stand, yaw, modelAt(carrier, stand, yaw, child.position()).sub(groundTuft()));
    }
    /** The young rides the tuft from the lift's grip to its place, its own offset from the grip ({@code off}) easing out by lift_end. */
    private static Vector3f liftFeet(Vector3f off, float t) {
        int start = mark(BRIM_LIFT, "lift_start"), end = mark(BRIM_LIFT, "lift_end");
        return tuft(BRIM_LIFT, Math.clamp(t, start, mark(BRIM_LIFT, "place"))).add(new Vector3f(off).mul(1 - ease((t - start) / (end - start))));
    }
    /** The young rides the tuft from the lowering's grip to its place, its offset to the real endpoint {@code to} easing in from over_end. */
    private static Vector3f lowerFeet(Vector3f to, float t) {
        int over = mark(BRIM_LOWER, "over_end"), place = mark(BRIM_LOWER, "place");
        var end = tuft(BRIM_LOWER, place);
        return tuft(BRIM_LOWER, Math.clamp(t, mark(BRIM_LOWER, "lift_start"), place)).add(new Vector3f(to).sub(end).mul(ease((t - over) / (place - over))));
    }
    /** The walk on the brim between the braid at the edge and the spot, at the young's own pace. */
    private static int brimWalk(YukkuriEntity carrier, YukkuriEntity child) {
        return CarryGeometry.motionTicks(edge().distance(brimRest(carrier, child)) * size(carrier) / 16, BodyAbility.of(child).walkSpeed());
    }
    private static Vector3f brimRest(YukkuriView carrier, YukkuriView child) {
        var motion = brimMotion(carrier, child);
        if (motion.isEmpty() || motion.getBoolean("Done")) return brimSeat(carrier, child) == null ? edge() : brimPoint(carrier, child, 0);
        var at = Hop.carriedPosition(motion, carrier.level().getGameTime());
        return new Vector3f((float) at.x, (float) at.y, (float) at.z);
    }
    /** Every tick of a tuft ride clear of blocks, the carrier at {@code stand} turned to {@code yaw}: the feet the ride itself takes. */
    private static boolean rideClear(YukkuriEntity carrier, YukkuriEntity child, Vec3 stand, float yaw, IntFunction<Vector3f> feet, int from, int to) {
        Vec3 previous = null;
        for (int t = from; t <= to; t++) {
            var p = feet.apply(t).mul((float) size(carrier) / 16).rotateY((180 - yaw) * Mth.DEG_TO_RAD);
            var at = stand.add(p.x, p.y, p.z);
            var box = child.getDimensions(child.getPose()).makeBoundingBox(at).deflate(.02);
            if (child.level().getBlockCollisions(child, previous == null ? box : box.expandTowards(previous.subtract(at))).iterator().hasNext()) return false;
            previous = at;
        }
        return true;
    }
    private static boolean brimRideClear(YukkuriEntity carrier, YukkuriEntity child, Vec3 stand, float yaw, Vector3f off) {
        return rideClear(carrier, child, stand, yaw, t -> liftFeet(off, t), mark(BRIM_LIFT, "lift_start"), mark(BRIM_LIFT, "place"));
    }
    /**
     * The braid's lift clip began at {@code start} and its tuft has closed under the young (lift_start): the ride and the young's walk
     * to its spot go into the hold record, the carrier where it stands. False when the ride would pass through a block.
     */
    public static boolean brimLifted(YukkuriEntity carrier, YukkuriEntity child, long start) {
        if (brimSeat(carrier, child) == null) return false;
        var off = modelAt(carrier, carrier.bodyYaw(), child.position()).sub(groundTuft());
        if (!brimRideClear(carrier, child, carrier.position(), carrier.bodyYaw(), off))
            return false;
        var e = entry(carrier, child.getUUID()).copy();
        e.putLong("T", start);
        e.putFloat("EX", off.x); e.putFloat("EY", off.y); e.putFloat("EZ", off.z);
        if (BodyAbility.of(child).canJump()) {
            var motion = new CompoundTag();
            var edge = edge();
            motion.putDouble("X", edge.x); motion.putDouble("Y", edge.y); motion.putDouble("Z", edge.z);
            e.put("BH", motion);
        } else e.putInt("W", brimWalk(carrier, child));
        write(carrier, child.getUUID(), e);
        GameplayLog.event(carrier, "family", "brim lift child={} spot={} walk={} offset={}", child.getUUID(),
                GameplayLog.at(worldAt(carrier, carrier.bodyYaw(), brimPoint(carrier, child, 0))), e.getInt("W"),
                String.format(Locale.ROOT, "%.3f", off.length() * size(carrier) / 16));
        return true;
    }
    /** A brim young on its way up: riding the tuft until the lift's place, then walking from the edge to its spot; null once it sits.
     *  The whole way is sampled on {@link TimelineClock}, so the client draws each hop as the one arc the server committed. */
    private static Vector3f brimRide(YukkuriView carrier, YukkuriView child, CompoundTag e, float partial) {
        float t = (float) TimelineClock.elapsed(carrier.level(), e.getLong("T"), partial);
        int place = mark(BRIM_LIFT, "place");
        if (t < place) return liftFeet(new Vector3f(e.getFloat("EX"), e.getFloat("EY"), e.getFloat("EZ")), t);
        var motion = e.getCompound("BH");
        // A newborn that has not learned to jump still travels on its feet, at its real walking pace.
        if (motion.isEmpty()) {
            int walk = e.getInt("W");
            return t < place + walk ? edge().lerp(brimPoint(carrier, child, partial), (t - place) / walk) : null;
        }
        if (motion.getBoolean("Done")) return null;
        double now = TimelineClock.now(carrier.level(), partial);
        if (motion.getBoolean("Walk") && now >= motion.getLong("Start") + motion.getInt("Ticks")) return null;
        var at = Hop.carriedPosition(motion, now);
        return new Vector3f((float) at.x, (float) at.y, (float) at.z);
    }
    /** The retained-passenger seat motion, committed only by Hop's motor execution. */
    public static CompoundTag brimMotion(YukkuriView carrier, YukkuriView child) { return entry(carrier, child.getUUID()).getCompound("BH"); }
    public static void brimMotion(YukkuriEntity carrier, YukkuriEntity child, CompoundTag motion) {
        var e = entry(carrier, child.getUUID()).copy();
        e.put("BH", motion); write(carrier, child.getUUID(), e);
    }
    /** A refused hop yields once to the existing walking seat motion, from the actual retained point. */
    public static void brimWalkInstead(YukkuriEntity carrier, YukkuriEntity child, String reason) {
        var from = Hop.carriedPosition(brimMotion(carrier, child), carrier.level().getGameTime());
        var to = brimDestination(carrier, child);
        if (to == null) return;
        int ticks = CarryGeometry.motionTicks(from.distanceTo(to) * size(carrier) / 16, BodyAbility.of(child).walkSpeed());
        var motion = new CompoundTag();
        motion.putDouble("X", from.x); motion.putDouble("Y", from.y); motion.putDouble("Z", from.z);
        motion.putDouble("TX", to.x); motion.putDouble("TY", to.y); motion.putDouble("TZ", to.z);
        motion.putLong("Start", carrier.level().getGameTime()); motion.putInt("Ticks", ticks); motion.putBoolean("Walk", true);
        brimMotion(carrier, child, motion);
        GameplayLog.event(carrier, "family", "brim hop walk child={} reason={} from={} spot={} ticks={}",
                child.getUUID(), reason, from, to, ticks);
    }
    public static Vec3 brimDestination(YukkuriView carrier, YukkuriView child) {
        if (brimSeat(carrier, child) == null) return null;
        var at = brimPoint(carrier, child, 0);
        return new Vec3(at.x, at.y, at.z);
    }
    public static boolean brimHopReady(YukkuriView carrier, YukkuriView child) {
        var e = entry(carrier, child.getUUID());
        return e.contains("BH") && !e.getCompound("BH").getBoolean("Walk")
                && carrier.level().getGameTime() - e.getLong("T") >= mark(BRIM_LIFT, "place");
    }
    public static boolean brimHopping(YukkuriView carrier, YukkuriView child) {
        var motion = brimMotion(carrier, child);
        return motion.contains("Start") && !motion.getBoolean("Walk") && !motion.getBoolean("Done") && !entry(carrier, child.getUUID()).contains("D");
    }
    public static float brimHopClock(YukkuriView carrier, YukkuriView child, float partial) {
        return Hop.carriedClock(brimMotion(carrier, child), TimelineClock.now(carrier.level(), partial));
    }
    public static float brimHopFacing(YukkuriView carrier, YukkuriView child, float partial, float outward) {
        return Hop.carriedFacing(brimMotion(carrier, child), TimelineClock.now(carrier.level(), partial), outward);
    }
    /** Ticks still to go of a brim young's way onto the brim (the lift clip to its end and its own walk to its spot); 0 for any other hold. */
    public static int placingLeft(YukkuriView carrier, YukkuriView child) {
        var e = entry(carrier, child.getUUID());
        if (holdOf(e) != Hold.BRIM || !e.contains("T")) return 0;
        var motion = e.getCompound("BH");
        if (motion.getBoolean("Walk")) return (int) Math.max(0, Math.max(motion.getLong("Start") + motion.getInt("Ticks"),
                e.getLong("T") + ClipMarkers.of(BRIM_LIFT).length()) - carrier.level().getGameTime());
        if (e.contains("BH") && !e.getCompound("BH").getBoolean("Done"))
            return (int) Math.max(1, mark(BRIM_LIFT, "place") - (carrier.level().getGameTime() - e.getLong("T")));
        int end = Math.max(ClipMarkers.of(BRIM_LIFT).length(), mark(BRIM_LIFT, "place") + e.getInt("W"));
        return (int) Math.max(0, end - (carrier.level().getGameTime() - e.getLong("T")));
    }
    /** The waddle clip's time in seconds while this brim young walks to its spot or back to the braid, or -1 between walks. */
    public static float brimWalkClock(YukkuriView carrier, YukkuriView child, float partial) {
        var e = entry(carrier, child.getUUID());
        if (holdOf(e) != Hold.BRIM) return -1;
        int walk = e.getInt("W");
        if (e.contains("D")) {
            if (!BRIM_LOWER.equals(e.getString("LC"))) return -1;
            long now = carrier.level().getGameTime();
            float on = now - e.getLong("D") + partial - lowerStart(e) - mark(BRIM_LOWER, "lift_start");
            return on >= -walk && on < 0 ? (now + partial) / 20f : -1;
        }
        if (!e.contains("T")) return -1;
        double now = TimelineClock.now(carrier.level(), partial);
        float t = (float) TimelineClock.elapsed(carrier.level(), e.getLong("T"), partial) - mark(BRIM_LIFT, "place");
        if (t < 0) return -1;
        var motion = e.getCompound("BH");
        boolean walking = motion.getBoolean("Walk")
                ? now >= motion.getLong("Start") && now < motion.getLong("Start") + motion.getInt("Ticks") : t < walk;
        return walking ? (float) (now / 20) : -1;
    }
    /** Ticks into a brim young's set-down at which the lowering clip starts: its walk to the edge ends as the tuft is there (lift_start). */
    private static int lowerStart(CompoundTag e) { return Math.max(0, e.getInt("W") - (mark(BRIM_LOWER, "lift_start") - mark(BRIM_LOWER, "contact"))); }
    /** The tick a brim young's lowering clip starts, or -1 when none is under way. */
    public static long brimLowerStart(YukkuriView carrier, YukkuriView child) {
        var e = entry(carrier, child.getUUID());
        return e.contains("D") && BRIM_LOWER.equals(e.getString("LC")) ? e.getLong("D") + lowerStart(e) : -1;
    }
    /** A brim young on its way down: walking from its spot to the edge, then riding the tuft to its endpoint {@code to} (model units). */
    private static Vector3f brimDown(YukkuriView carrier, YukkuriView child, CompoundTag e, float partial, Vector3f to) {
        float t = carrier.level().getGameTime() - e.getLong("D") + partial;
        int clip = lowerStart(e), on = clip + mark(BRIM_LOWER, "lift_start"), walk = e.getInt("W");
        if (t < on) return brimRest(carrier, child).lerp(tuft(BRIM_LOWER, mark(BRIM_LOWER, "lift_start")), Math.clamp((t - on + walk) / walk, 0, 1));
        return lowerFeet(to, t - clip);
    }
    /** Whether a brim young's endpoint lies level enough with the carrier's stand for the tuft ride to set it there ({@link #BRIM_STEP}). */
    public static boolean brimLevel(Vec3 stand, Vec3 at) { return Math.abs(at.y - stand.y) <= BRIM_STEP; }
    /** Release's check of a brim lowering from {@code stand} turned to {@code yaw} onto {@code endpoint}: the same ride, clear of blocks. */
    public static boolean clearLowering(YukkuriEntity carrier, YukkuriEntity child, Vec3 stand, float yaw, Vec3 endpoint) {
        var d = endpoint.subtract(stand);
        var to = new Vector3f((float) d.x, (float) d.y, (float) d.z).rotateY(-(180 - yaw) * Mth.DEG_TO_RAD).mul(16 / (float) size(carrier));
        return rideClear(carrier, child, stand, yaw, t -> lowerFeet(to, t), mark(BRIM_LOWER, "lift_start"), mark(BRIM_LOWER, "place"));
    }
    private static Vector3f tail(YukkuriView carrier, Hold hold) {
        var tail = TAILS.getOrDefault(carrier.assetId(), TAILS.get("chen"))[hold == Hold.TAIL_LEFT ? 0 : 1];
        return new Vector3f(tail.x(), tail.y(), tail.z());
    }
    /** Where one mouth-held child hangs: lane centre across the lips, grip on its head, outward fan and side tilt (degrees). */
    public record MouthLane(double side, double gripX, double gripY, double gripZ, float fan, float roll) {}
    /** The lane of this child among the carrier's mouth-held riders (boarding order; a child not yet aboard comes last). */
    public static MouthLane mouthLane(YukkuriView carrier, YukkuriView child) {
        var riders = riders(carrier, Hold.MOUTH);
        if (riders.stream().noneMatch(rider -> rider.getUUID().equals(child.getUUID()))) riders.add(child);
        int n = riders.size(), me = 0;
        double carrierSize = Math.max(1e-6, size(carrier)), width = (n - 1) * LANE_GAP;
        double[] half = new double[n];
        for (int i = 0; i < n; i++) {
            half[i] = HatGeometry.formHalfWidth(riders.get(i).assetId()) * size(riders.get(i)) / carrierSize;
            width += half[i] * 2;
            if (riders.get(i).getUUID().equals(child.getUUID())) me = i;
        }
        double x = -width / 2, side = 0;
        for (int i = 0; i <= me; i++) { side = x + half[i]; x += half[i] * 2 + LANE_GAP; }
        double rho = size(child) / carrierSize, lips = MOUTH_HALF * (1 + LIP_STRETCH * Math.max(0, n - 1));
        var shape = BodyShape.of(child.assetId());
        double cheek = shape.at(GRIP_SIDE, 0, 0).x(), grip = Mth.clamp((Mth.clamp(side, -lips, lips) - side) / Math.max(1e-6, rho), -cheek, cheek);
        double edge = grip / cheek;
        var held = shape.at(0, GRIP_Y - GRIP_DROP * edge * edge, GRIP_Z - .8 * edge * edge);
        float fan = n < 2 ? 0 : (float) (side / Math.max(1e-6, width / 2) * LANE_FAN);
        return new MouthLane(side, grip, held.y(), held.z(), fan, (float) (edge * 3));
    }

    // ==== brim free room ====

    /** A brim takes children only while the hat is visibly worn. */
    public static boolean brimmed(YukkuriView carrier) { return carrier.hasVisibleAccessory() && HatGeometry.brim(carrier) != null; }
    /** Why no child gets up on her brim, whichever child it is; null when she lifts them there. */
    private static String brimRefusal(YukkuriView carrier) {
        return !brimmed(carrier) ? "no_brim" : !brimClips(carrier) ? "no_brim_clip" : !ContactGeometry.braided(carrier) ? "no_braid" : null;
    }
    /** The hat bone of the carrier's steady carry pose (idle or walk), model units. */
    public static Matrix4f hatPose(YukkuriView carrier, float partial) {
        float elapsed = Math.max(0, (carrier.level().getGameTime() - carrier.getAnimationStartTick() + partial) / 20f);
        var pose = new Matrix4f(WoundSurface.get(carrier.assetId()).pose(carryAction(carrier), elapsed)[HatGeometry.brim(carrier).get("bone").getAsInt()]);
        var anchor = HatGeometry.anchor();
        return pose.translate(anchor).scale(HatScale.factor(carrier.subspeciesFlags())).translate(anchor.negate());
    }
    /** The bone that carries the bare head's top (hat_interactions head.bone): the hair the head supports were measured on. */
    public static int headBone(YukkuriView carrier) { return HatGeometry.worn(carrier.assetId()).getAsJsonObject("head").get("bone").getAsInt(); }
    /** That bone in the carrier's clip, as the server poses it (the hat's own bone and scale play no part on a bare head). */
    public static Matrix4f headPose(YukkuriView carrier, float partial) {
        float elapsed = Math.max(0, (carrier.level().getGameTime() - carrier.getAnimationStartTick() + partial) / 20f);
        return new Matrix4f(WoundSurface.get(carrier.assetId()).pose(carrier.bodyFrame(elapsed))[headBone(carrier)]);
    }
    private static final Map<String, List<double[]>> HEAD_TOPS = new ConcurrentHashMap<>();
    private static List<double[]> headSupports(YukkuriView carrier) {
        return HEAD_TOPS.computeIfAbsent(carrier.assetId(), id -> {
            var out = new ArrayList<double[]>();
            for (var value : HatGeometry.worn(id).getAsJsonObject("head").getAsJsonArray("supports")) {
                var a = value.getAsJsonArray();
                out.add(new double[]{a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble(), a.get(3).getAsDouble(), a.get(4).getAsDouble()});
            }
            return List.copyOf(out);
        });
    }
    public static double headwearRadius(YukkuriView child) {
        double foot = Occupancy.foot(child.getBbWidth());
        if (!child.hasVisibleAccessory()) return foot;
        double half = HatGeometry.worn(child.assetId()) == null ? HatGeometry.formHalfWidth(child.assetId())
                : HatGeometry.wornForm(child).wornBrim()[0] * HatScale.factor(child.subspeciesFlags());
        return Math.max(foot, half * size(child) / 16);
    }
    private static boolean headAvailable(YukkuriEntity carrier) {
        var hat = HatGeometry.worn(carrier.assetId());
        return !carrier.life().hasAccessory() && hat != null && hat.has("head");
    }
    public static List<Vec3> headPlaces(YukkuriEntity carrier, YukkuriEntity child) {
        return headPlaces(carrier, child, Integer.MAX_VALUE);
    }
    public static List<Vec3> headPlaces(YukkuriEntity carrier, YukkuriEntity child, int limit) {
        if (!headAvailable(carrier)) return List.of();
        var supports = headSupports(carrier);
        double x0 = supports.stream().mapToDouble(p -> p[0]).min().orElseThrow(), x1 = supports.stream().mapToDouble(p -> p[2]).max().orElseThrow();
        double z0 = supports.stream().mapToDouble(p -> p[1]).min().orElseThrow(), z1 = supports.stream().mapToDouble(p -> p[3]).max().orElseThrow();
        var out = new ArrayList<Vec3>();
        for (double x = x0; x <= x1; x += FloorSearch.GRID_CELL) for (double z = z0; z <= z1; z += FloorSearch.GRID_CELL) {
            if (out.size() >= limit) return out;
            double y = headSupport(carrier, child, x, z);
            if (Double.isFinite(y) && headRoom(carrier, child, new Vec3(x, y, z)) && Motor.clearAt(child, headWorld(carrier, new Vec3(x, y, z), 1)))
                out.add(new Vec3(x, y, z));
        }
        return out;
    }
    private static double headSupport(YukkuriView carrier, YukkuriView child, double x, double z) {
        return PlaceGeometry.head(headSupports(carrier), x, z, Occupancy.foot(child.getBbWidth()) * 16 / size(carrier),
                HatGeometry.worn(carrier.assetId()).getAsJsonObject("head").get("margin").getAsDouble());
    }
    public static boolean headRoom(YukkuriEntity carrier, YukkuriEntity child, Vec3 at) {
        if (!headAvailable(carrier) || !Double.isFinite(headSupport(carrier, child, at.x, at.z))) return false;
        double radius = headwearRadius(child) * 16 / size(carrier);
        for (var other : riders(carrier, Hold.HEAD)) if (!other.getUUID().equals(child.getUUID())) {
            var e = entry(carrier, other.getUUID());
            if (Math.hypot(at.x - e.getFloat("X"), at.z - e.getFloat("Z")) < radius + headwearRadius(other) * 16 / size(carrier) + .3) return false;
        }
        return true;
    }
    /** A head rider's spot on the head support (rest-pose carrier model units: x, the support top under its foot, z). */
    public static Vec3 headSeat(YukkuriView carrier, YukkuriView child) {
        var e = entry(carrier, child.getUUID());
        return new Vec3(e.getFloat("X"), e.getFloat("PH"), e.getFloat("Z"));
    }
    private static Vector3f headPoint(YukkuriView carrier, YukkuriView child, float partial) {
        return headPoint(carrier, headSeat(carrier, child), partial);
    }
    private static Vector3f headPoint(YukkuriView carrier, Vec3 local, float partial) {
        return headPoint(carrier.assetId(), headPose(carrier, partial), local, carrier.livePregnancyProgress(), 0);
    }
    /**
     * Where a head spot is on a posed head bone (carrier model units): the bone carries the rest-pose point as it carries the hair
     * there, on the pregnant body as far on as that hair (Belly.crown). The server poses the bone from the
     * clip; the client puts the young on the bone and belly its carrier was just drawn with, so it rests on the drawn hair.
     */
    public static Vector3f headPoint(String carrier, Matrix4f head, Vec3 local, float belly, float contraction) {
        return head.transformPosition(Belly.of(carrier).crown(belly, contraction, new Matrix4f()).transformPosition(local.toVector3f()));
    }
    public static Vec3 headWorld(YukkuriView carrier, Vec3 local, float partial) {
        return world(carrier, partial, headPoint(carrier, local, partial), yaw(carrier, partial));
    }
    public static void seatedHead(YukkuriEntity carrier, YukkuriEntity child, Vec3 at) {
        var e = new CompoundTag();
        e.putByte("H", (byte) Hold.HEAD.ordinal());
        e.putFloat("X", (float) at.x); e.putFloat("PH", (float) at.y); e.putFloat("Z", (float) at.z);
        write(carrier, child.getUUID(), e);
    }
    /** The child's fixed brim-local seat in carrier model space. */
    private static Vector3f brimPoint(YukkuriView carrier, YukkuriView child, float partial) {
        var seat = brimSeat(carrier, child);
        return hatPose(carrier, partial).transformPosition(new Vector3f(seat[0], seat[1], seat[2]));
    }
    /** The orientation of a brim child: the carrier, its hat bone, then the child's own outward facing (degrees). */
    public static Matrix4f brimRotation(YukkuriView carrier, float partial, float facing) {
        return new Matrix4f().rotationY((180 - yaw(carrier, partial)) * Mth.DEG_TO_RAD).mul(hatPose(carrier, partial)).setTranslation(0, 0, 0)
                .rotateY(facing * Mth.DEG_TO_RAD);
    }

    /** The settled seat's outward heading, before the rider turns to a landing (carrier yaw when it has no brim seat). */
    public static float brimYaw(YukkuriEntity carrier, YukkuriEntity child) {
        var seat = brimSeat(carrier, child);
        if (seat == null) return carrier.bodyYaw();
        var forward = brimRotation(carrier, 0, seat[3]).transformDirection(new Vector3f(0, 0, -1));
        return SurfaceApproach.yaw(Vec3.ZERO, new Vec3(forward.x, 0, forward.z));
    }

    public static Vec3 seatAfterTurn(YukkuriEntity carrier, YukkuriEntity child, float yaw) {
        return rawSeat(carrier, child, 0, yaw);
    }

    /** Sweep the carried riders as their parent turns to present a brim seat to the landing. */
    public static boolean clearSeatTurn(YukkuriEntity carrier, float yaw) {
        float span = Mth.wrapDegrees(yaw - carrier.bodyYaw());
        int steps = Math.max(1, Mth.ceil(Math.abs(span) / BodyAbility.of(carrier).turnRate()));
        for (var passenger : carrier.getPassengers()) if (passenger instanceof YukkuriEntity child) {
            var previous = child.position();
            for (int i = 1; i <= steps; i++) {
                var at = seatAfterTurn(carrier, child, carrier.bodyYaw() + span * i / steps);
                var box = child.getBoundingBox().move(previous.subtract(child.position())).expandTowards(at.subtract(previous));
                if (!carrier.level().noCollision(child, box)) return false;
                previous = at;
            }
        }
        return true;
    }

    /** A hop clears the worn hat's crown and gets its footprint past the brim before descending through brim height. */
    public static Predicate<Vec3> brimExitClearance(YukkuriEntity carrier, YukkuriEntity child, float yaw) {
        var hat = HatGeometry.brim(carrier);
        var faces = tops(hat, carrier.assetId());
        var obstacles = new ArrayList<float[]>();
        for (var box : hat.getAsJsonArray("obstacles")) obstacles.add(floats(box.getAsJsonArray()));
        var inverse = hatPose(carrier, 0).invert();
        var stand = carrier.position();
        float r = radius(carrier, child);
        float h = (float) (child.getBbHeight() * 16 / (size(carrier) * HatScale.factor(carrier.subspeciesFlags())));
        return at -> {
            var p = inverse.transformPosition(modelAt(carrier, stand, yaw, at));
            if (!clearOf(obstacles, p.x, p.z, p.y, r, h)) return false;
            for (var face : faces)
                if (p.y < face[4] && discOverlaps(p.x, p.z, r, face[0], face[1], face[2], face[3])) return false;
            return true;
        };
    }
    private static float[] floats(JsonArray a) { var out = new float[a.size()]; for (int i = 0; i < out.length; i++) out[i] = a.get(i).getAsFloat(); return out; }
    private static final Map<String, List<float[]>> BRIM_TOPS = new ConcurrentHashMap<>();
    /** The brim's top faces (x0, z0, x1, z1, top; hat-bone model units). */
    private static List<float[]> tops(JsonObject hat, String id) {
        return BRIM_TOPS.computeIfAbsent(id, key -> { var out = new ArrayList<float[]>(); for (var s : hat.getAsJsonObject("ring").getAsJsonArray("supports")) out.add(floats(s.getAsJsonArray())); return out; });
    }
    /** The highest brim face under a point, inset by {@code margin}; NaN off the brim. */
    private static float top(List<float[]> faces, float x, float z, float margin) {
        float top = Float.NaN;
        for (var s : faces) if (x >= s[0] + margin && x <= s[2] - margin && z >= s[1] + margin && z <= s[3] - margin) top = Float.isNaN(top) ? s[4] : Math.max(top, s[4]);
        return top;
    }
    private static final Map<String, float[][]> BRIM_SPOTS = new ConcurrentHashMap<>();
    /**
     * The brim spots (hat-bone model units x, z, top) where a footprint disc of radius {@code r} stands on the brim top, clear of
     * the crown, band and bow boxes up to {@code h} above it, that a young let go at {@code from} (the brim edge beside her braid,
     * {@link #edge}) reaches by walking straight along the brim, farthest first: each young walks past free spots only and the edge
     * stays free for the next (project design). The crown and the front bow leave the far side out of reach. Pure, cached per form,
     * size and edge.
     */
    private static float[][] brimSpots(JsonObject hat, String id, float r, float h, Vector3f from) {
        String key = id + "|" + Math.round(r * 20) + "|" + Math.round(h * 4) + "|" + Math.round(from.x * 4) + "|" + Math.round(from.z * 4);
        var cached = BRIM_SPOTS.get(key);
        if (cached != null) return cached;
        var faces = tops(hat, id);
        float margin = hat.get("margin").getAsFloat();
        var boxes = new ArrayList<float[]>();
        for (var b : hat.getAsJsonArray("obstacles")) boxes.add(floats(b.getAsJsonArray()));
        var out = new ArrayList<float[]>();
        for (float x = -12; x <= 12; x += .25f) for (float z = -10; z <= 10; z += .25f) {
            float top = top(faces, x, z, margin);
            boolean ok = !Float.isNaN(top);
            for (int k = 0; k < 12 && ok; k++) ok = !Float.isNaN(top(faces, x + r * Mth.cos(k * Mth.PI / 6), z + r * Mth.sin(k * Mth.PI / 6), margin));
            double length = Math.hypot(x - from.x, z - from.z);
            for (int i = 0, n = (int) Math.ceil(length / .25); ok && i <= n; i++)
                ok = clearOf(boxes, from.x + (x - from.x) * i / Math.max(1, n), from.z + (z - from.z) * i / Math.max(1, n), top, r, h);
            if (ok) out.add(new float[]{x, z, top + .02f});
        }
        out.sort(Comparator.comparingDouble((float[] p) -> -Math.hypot(p[0] - from.x, p[1] - from.z)));
        if (BRIM_SPOTS.size() > 256) BRIM_SPOTS.clear();
        var spots = out.toArray(float[][]::new);
        BRIM_SPOTS.put(key, spots);
        return spots;
    }
    /** A disc of radius {@code r} at ({@code x}, {@code z}) standing at {@code top} keeps clear of the crown, band and bow boxes up to {@code h}. */
    private static boolean clearOf(List<float[]> boxes, float x, float z, float top, float r, float h) {
        for (var b : boxes)
            if (b[1] < top + h && b[4] > top && discOverlaps(x, z, r, b[0], b[2], b[3], b[5])) return false;
        return true;
    }
    private static boolean discOverlaps(float x, float z, float r, float x0, float z0, float x1, float z1) {
        float dx = Math.max(Math.max(x0 - x, 0), x - x1), dz = Math.max(Math.max(z0 - z, 0), z - z1);
        return dx * dx + dz * dz < r * r;
    }
    /** A child's footprint on the brim: the shared footprint radius ({@link Occupancy#foot}), in the carrier's model units. */
    private static float radius(YukkuriView carrier, YukkuriView child) {
        return (float) (Occupancy.foot(child.getBbWidth()) * 16 / (size(carrier) * HatScale.factor(carrier.subspeciesFlags())));
    }
    /** The first brim spot ({@link #brimSpots}) this child fits beside the given discs (x, z, radius), or null when the brim has no room for it. */
    private static float[] freeBrimSpot(YukkuriView carrier, YukkuriView child, List<float[]> taken) {
        var hat = HatGeometry.brim(carrier);
        if (hat == null) return null;
        float r = radius(carrier, child);
        var from = new Matrix4f(hatPose(carrier, 0)).invert().transformPosition(edge());
        for (var p : brimSpots(hat, carrier.assetId(), r,
                (float) (child.getBbHeight() * 16 / (size(carrier) * HatScale.factor(carrier.subspeciesFlags()))), from)) {
            boolean free = true;
            for (var t : taken) if ((p[0] - t[0]) * (p[0] - t[0]) + (p[1] - t[1]) * (p[1] - t[1]) < (r + t[2]) * (r + t[2])) { free = false; break; }
            if (free) return p;
        }
        return null;
    }
    /** The footprints the brim's children take (a child being set down has left them), the given child excepted. */
    private static List<float[]> brimDiscs(YukkuriView carrier, YukkuriView except) {
        var out = new ArrayList<float[]>();
        var all = carrier.carryHolds();
        for (var key : all.getAllKeys()) {
            var e = all.getCompound(key);
            if (holdOf(e) != Hold.BRIM || !e.contains("X") || e.contains("D") || key.equals(except.getUUID().toString())) continue;
            YukkuriView rider = null;
            for (var p : carrier.passengerViews()) if (p.getUUID().toString().equals(key)) rider = p;
            // An id with no passenger counts only for the Grab still lifting it (not a stale one after a reload or an aborted grab).
            if (rider == null && e.contains("I") && carrier.motorAction().equals(Grab.ID)) rider = carrier.yukkuriView(e.getInt("I"));
            if (rider != null) out.add(new float[]{e.getFloat("X"), e.getFloat("Z"), radius(carrier, rider)});
        }
        return out;
    }
    /** A brim child's spot (hat-bone model units x, y, z) and its outward facing (degrees), or null when it has none. */
    public static float[] brimSeat(YukkuriView carrier, YukkuriView child) {
        var hat = HatGeometry.brim(carrier);
        var e = entry(carrier, child.getUUID());
        if (hat == null || !e.contains("X")) return null;
        float x = e.getFloat("X"), z = e.getFloat("Z"), top = top(tops(hat, carrier.assetId()), x, z, 0);
        return new float[]{x, Float.isNaN(top) ? hat.getAsJsonArray("seat").get(1).getAsFloat() : top + .02f, z, (float) Math.toDegrees(Math.atan2(-x, -z))};
    }

    /** Seat used by the passenger position update: the raw seat (a mouth, tail or braid seat pulled toward the carrier's own cell until the child fits). */
    public static Vec3 seat(YukkuriEntity carrier, YukkuriEntity child) {
        var hold = hold(carrier, child);
        // The client has already moved the carrier this tick: use its current pose (partial 1) so the child does not trail it.
        var raw = rawSeat(carrier, child, hold == Hold.BRIM ? 0 : 1);
        if (hold == Hold.BRAID) return clear(carrier, child, raw) ? raw : null;
        if ((hold == Hold.BRIM || hold == Hold.HEAD) && lowering(carrier, child, 0) < 0) return raw;
        for (double t : SEAT_PULL) {
            var at = new Vec3(Mth.lerp(t, raw.x, carrier.getX()), raw.y, Mth.lerp(t, raw.z, carrier.getZ()));
            if (clear(carrier, child, at)) return at;
        }
        return null;
    }
    /** How far a held seat is pulled toward the carrier's middle, in turn, until the child fits there. */
    private static final double[] SEAT_PULL = {0, .35, .7, 1};
    private static boolean clear(YukkuriEntity carrier, YukkuriEntity child, Vec3 at) {
        var e = entry(carrier, child.getUUID());
        var host = carryHost(carrier, child);
        return clear(carrier, child, at, e.contains("D") || e.contains("T") && (holdOf(e) == Hold.BRIM ? brimRide(carrier, child, e, 0) : wayPoint(carrier, e, 0)) != null
                || host != null && host.shelters(child) ? host : null);
    }
    private static boolean clear(YukkuriEntity carrier, YukkuriEntity child, Vec3 at, SurfaceHost destination) {
        var box = child.getDimensions(child.getPose()).makeBoundingBox(at).deflate(.02);
        if (carrier.level().getBlockCollisions(child, box).iterator().hasNext()) return false;
        if (destination != null) return true;
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            var fluid = carrier.level().getFluidState(pos);
            if (!fluid.isEmpty() && box.minY < pos.getY() + fluid.getHeight(carrier.level(), pos)) return false;
        }
        return true;
    }

    // ==== capacity and rules ====

    /** Dependents that cannot keep up on their own: babies, and young crawlers (hurt foot, not yet able to jump). */
    public static boolean needsCarry(YukkuriEntity child) {
        return dependentYoung(child)
                && (child.family().stage() == FamilyLife.Stage.BABY || child.canCrawlNow());
    }
    private static boolean dependentYoung(YukkuriEntity child) {
        return child.isAlive() && !child.family().awaitingLanding() && child.childhood().shouldStayWithParents();
    }
    private static double volume(YukkuriView e) { return e.getBbWidth() * e.getBbWidth() * e.getBbHeight(); }
    private static double strength(YukkuriEntity carrier) {
        double commitment = .9 + carrier.life().personality().attachment() / 500.0;
        return Math.clamp((carrier.life().energy() - 8) / 60.0, .2, 1)
                * Math.clamp(carrier.species().traits().might(), .8, 1.5) * commitment;
    }
    public static boolean fitsSingleMouth(YukkuriEntity carrier, double width, double height) {
        return width * width * height <= HOLD_FRACTION * strength(carrier) * volume(carrier);
    }
    private static double load(YukkuriEntity carrier, YukkuriEntity child, Hold hold, boolean ongoing) {
        double carriedVolume = volume(child);
        if (hold == Hold.BRIM || hold == Hold.MOUTH && multi(carrier)) {
            for (var rider : riders(carrier, hold)) {
                if (rider == child) { if (ongoing) break; continue; }
                carriedVolume += volume(rider);
            }
        }
        double fraction = hold.tail() ? TAIL_BABY_FRACTION
                : hold == Hold.MOUTH && multi(carrier) ? MOUTH_LOAD_FRACTION : HOLD_FRACTION;
        return carriedVolume / (fraction * strength(carrier) * volume(carrier));
    }
    private static boolean mouthFree(YukkuriEntity carrier) {
        return carrier.component(YukkuriComponents.MOUTH).canCarryYoung();
    }
    /** Why this carrier could not hold this child at all, whatever the hold (stage, kind, an occupied body); null when it might. */
    private static String common(YukkuriEntity carrier, YukkuriEntity child) {
        if (carrier == child) return "self";
        if (!carrier.isAlive() || !child.isAlive()) return "dead";
        if (carrier.level() != child.level()) return "level";
        if (!carrier.family().adult() || child.family().adult()) return "stage";
        if (carrier.profile().houseBody() || carrier.profile().dangerToYukkuri() && !carrier.family().caresFor(child)) return "carrier_kind";
        // A carrier standing on a host (her own boat) holds as on the ground; one carried or riding anything else does not.
        if (carrier.isPassenger() && !(carrier.getVehicle() instanceof SurfaceHost)) return "carrier_boarded";
        if (child.isVehicle()) return "child_carrying";
        // A body standing on a host (the placed catch hat) is lifted straight off it (OnHost -> Held).
        if (child.isPassenger() && child.getVehicle() != carrier && !(child.getVehicle() instanceof SurfaceHost)) return "child_boarded";
        if (carrier.livePregnancyProgress() > 0) return "pregnant";
        return null;
    }
    /**
     * Why this carrier could not hold this child in {@code hold}; null when it can. For a rider already held ({@code ongoing})
     * only the riders ahead of it in the same hold count, and a brim child keeps its spot.
     */
    public static String holdProblem(YukkuriEntity carrier, YukkuriEntity child, Hold hold, boolean ongoing) {
        return holdProblem(carrier, child, hold, ongoing, carryHost(carrier, child));
    }
    public static String holdProblem(YukkuriEntity carrier, YukkuriEntity child, Hold hold, boolean ongoing, SurfaceHost destination) {
        var problem = common(carrier, child);
        if (problem != null) return problem;
        if (!ongoing && hold.reach() == Reach.BRAID && carrier.foodOnBraid()) return "braid_occupied";
        switch (hold) {
            case HEAD -> {
                var e = entry(carrier, child.getUUID());
                return headRoom(carrier, child, new Vec3(e.getFloat("X"), e.getFloat("PH"), e.getFloat("Z"))) ? null : "head_full";
            }
            case TAIL_LEFT, TAIL_RIGHT -> {
                if (carrier.getVariant() != YukkuriVariant.CHEN) return "no_tail";
                if (load(carrier, child, hold, ongoing) > 1) return "too_big";
                for (var rider : riders(carrier, hold)) if (rider != child) return "occupied";
                return null;
            }
            case BRIM -> {
                var refusal = brimRefusal(carrier);
                // One already up there stays when the braid is lost.
                if (refusal != null && !(ongoing && refusal.equals("no_braid"))) return refusal;
                if (load(carrier, child, hold, ongoing) > 1) return "too_big";
                return ongoing || freeBrimSpot(carrier, child, brimDiscs(carrier, child)) != null ? null : "brim_full";
            }
            case BRAID -> {
                if (!ContactGeometry.braided(carrier)) return "no_braid";
                // A hatted Marisa's braid lifts onto her brim instead.
                if (brimmed(carrier)) return "brim";
                if (load(carrier, child, hold, ongoing) > 1) return "too_big";
                for (var rider : riders(carrier, hold)) if (rider != child) return "occupied";
                return null;
            }
            default -> {
                if (carrier.getVariant() == YukkuriVariant.CHEN) return "tails";
                if (!mouthFree(carrier)) return "mouth_full";
                if (!multi(carrier)) {
                    if (load(carrier, child, hold, ongoing) > 1) return "too_big";
                    for (var rider : riders(carrier, Hold.MOUTH)) if (rider != child) return "occupied";
                    return null;
                }
                if (child.getBbWidth() > LIP_WIDTH_FRACTION * carrier.getBbWidth()) return "lips";
                return load(carrier, child, hold, ongoing) > 1 ? "mouth_load" : null;
            }
        }
    }
    /** A worn brim takes the child first while it has room, then the mouth; the others prefer the mouth; Chen uses her two tails. */
    private static Hold[] order(YukkuriEntity carrier) {
        if (carrier.getVariant() == YukkuriVariant.CHEN) return new Hold[]{Hold.TAIL_LEFT, Hold.TAIL_RIGHT};
        return brimmed(carrier) ? new Hold[]{Hold.BRIM, Hold.MOUTH} : new Hold[]{Hold.MOUTH, Hold.BRAID};
    }
    /**
     * All holds with capacity, in preference order; Grab takes the first with a reachable, clear route.
     */
    public static List<Hold> holdsFor(YukkuriEntity carrier, YukkuriEntity child) {
        var out = new ArrayList<Hold>(2);
        for (var hold : order(carrier)) if (holdProblem(carrier, child, hold, false) == null) out.add(hold);
        return out;
    }
    /** Why none of the carrier's holds could take this child now (the first hold's reason, the last one's beside it); null when one can. */
    public static String capacityProblem(YukkuriEntity carrier, YukkuriEntity child) {
        if (!holdsFor(carrier, child).isEmpty()) return null;
        var order = order(carrier);
        String first = holdProblem(carrier, child, order[0], false), last = holdProblem(carrier, child, order[order.length - 1], false);
        return first.equals(last) || last.equals("no_braid") ? first : first + "/" + last;
    }
    /** Vanilla passenger acceptance uses the same carry capacity and operation rules. */
    public static boolean canSeat(YukkuriEntity carrier, Entity passenger) {
        return passenger instanceof YukkuriEntity child && (isPredatorHold(carrier, child) || hold(carrier, child) == Hold.HEAD
                || carrier.profile().dangerToYukkuri() && savedHold(carrier, child) || capacityProblem(carrier, child) == null)
                && !carrier.operations().active() && !child.operations().active();
    }

    /** The carrier is not busy with something that needs its body, mouth or attention right now. */
    private boolean ready() {
        var life = carrier.life();
        return FamilyLife.ordinaryLandFree(carrier) && !carrier.isPanicking() && !carrier.isOnFire() && !life.isSleeping()
                && life.mealTicks() == 0 && (!life.hasUrgentNeedBesidesWet() || carrier.settlement().marchTiredOnly());
    }
    /** Structural ability only (size, form, a free hold); the child waits for such a carrier instead of walking off. */
    public boolean capable(YukkuriEntity child) { return capacityProblem(carrier, child) == null; }

    /** Dry, free young that can stand still for a parent's Grab (includes predator young, unlike land-only FamilyLife search). */
    private static boolean pickupFree(YukkuriEntity child) {
        return pickupFree(child, false);
    }
    private static boolean pickupFree(YukkuriEntity child, boolean allowColdStiff) {
        var family = child.family();
        return child.isAlive() && !(allowColdStiff ? SceneHold.inert(child) : child.inert()) && !child.profile().houseBody()
                && !child.isInWaterOrBubble() && !child.isPassenger() && !child.isCommandPlaying()
                && !child.operations().active() && !family.awaitingLanding() && !family.laboring() && !family.birthDuty();
    }

    /** A dry child stops its own movement while its parent's accepted Grab is reaching for it, a young that has to be carried already
     *  while she walks to the stand beside it (it would crawl into that stand; after a failed pickup it comes to her instead),
     *  and while it lies low beside a parent hiding with it from a danger (a young keeps still as its mother does; a blow on it
     *  frees it). */
    public static boolean bracingForPickup(YukkuriEntity child) {
        if (!(child.level() instanceof ServerLevel level) || child.family().adult() || !pickupFree(child)
                || child.isOnFire() || child.hurtTime > 0) return false;
        for (var id : child.family().caregiverIds())
            if (id != null && level.getEntity(id) instanceof YukkuriEntity parent) {
                var carry = parent.family().carry();
                boolean reaching = parent.motor().current() instanceof Grab grab && grab.target() == child
                        || parent.motor().current() instanceof Walk walk && walk.partner() == child && needsCarry(child) && !carry.blocked(child);
                // A parent running for this child in a flight is reaching for it from the first step: the stand must not move away.
                if (reaching && (!child.isPanicking() || carry.protectiveGrip(child)) || carry.reachingInFlight(child) || carry.hidingWith(child)) return true;
            }
        return false;
    }

    public boolean protectiveGrip(YukkuriEntity child) {
        return purpose == Purpose.PROTECT && ownsLift(child);
    }

    /** The family carry's current transfer, including the period between contact and reaching its seat. */
    public boolean ownsLift(YukkuriEntity child) { return child.getUUID().equals(lifting); }

    /** A dependent baby waits for a parent who is marching or coming to carry it, instead of crawling after that parent. */
    public static boolean awaitsCarrier(YukkuriEntity child) {
        if (!(child.level() instanceof ServerLevel level)) return false;
        if (bracingForPickup(child)) return true;
        if (!needsCarry(child)) return false;
        for (var id : child.family().caregiverIds())
            if (id != null && level.getEntity(id) instanceof YukkuriEntity parent && parent.isAlive() && parent.family().adult()) {
                var carry = parent.family().carry();
                // A parent turning in for the night brings the babies still out of the nest rather than leaving them to hop after her.
                // It waits only while it sees that parent awake and free to come: asleep, out of sight or already carrying another young, it goes
                // home by itself. One that has come as far as the nest's rim steps in rather than wait on it.
                boolean coming = !parent.life().isSleeping() && carry.room(child) > 0 && Senses.sees(child, parent);
                boolean incoming = coming && (parent.family().searchingFor(child.getUUID())
                        || parent.life().drowsy() && parent.distanceToSqr(child) <= FLIGHT_GATHER_RANGE * FLIGHT_GATHER_RANGE * 4 && FamilyNest.rimNest(child) == null
                        || parent.family().task() == FamilyLife.Task.CARRY && child.getUUID().equals(carry.gathering));
                boolean escort = parent.family().task() != FamilyLife.Task.SEARCH && child.family().familyTravelling()
                        && child.family().migrationEscort() == parent && carry.pickupDue(child);
                if ((incoming || escort) && carry.ready() && carry.pickupWanted(child) && child.life().canRecognize(parent)
                        && parent.life().canRecognize(child))
                    return true;
            }
        return false;
    }
    /** Migration escorts must be able to carry a child that cannot walk with them. */
    public static boolean mayEscort(YukkuriEntity parent, YukkuriEntity child) {
        return !needsCarry(child) || parent.family().carry().capable(child) || parent.hasPassenger(child);
    }
    /** Escort preference for a baby that needs carrying: how many more babies like it this parent can still take (0: none). */
    public static int carryRank(YukkuriEntity parent, YukkuriEntity child) {
        return needsCarry(child) ? parent.family().carry().room(child) : 0;
    }
    /**
     * A mouth-carrier with babies to carry keeps the mouth for them and packs no food: the mother always does, unless her
     * brim, tails or braid alone take them; the father only when the mother cannot take them all (project design, so one
     * parent still brings the rations).
     */
    public static boolean reservesMouth(YukkuriEntity parent) {
        if (!parent.family().adult() || !(parent.level() instanceof ServerLevel level)) return false;
        var kids = level.getEntitiesOfClass(YukkuriEntity.class, parent.getBoundingBox().inflate(24),
                c -> c != parent && needsCarry(c) && parent.family().careParentOf(c));
        if (kids.size() <= parent.family().carry().seatsFor(kids, false)) return false;
        if (kids.stream().anyMatch(c -> parent.getUUID().equals(c.family().mother()) || c.family().isActiveFoster(parent))) return true;
        var first = kids.get(0);
        var mother = first.family().mother() != null && level.getEntity(first.family().mother()) instanceof YukkuriEntity m && m.isAlive()
                && m.family().adult() ? m : null;
        return kids.size() > (mother == null ? 0 : mother.family().carry().seatsFor(kids, true));
    }

    /** Whether this carrier holds {@code kid} in {@code hold} already, or could take it there from now. */
    private boolean fits(YukkuriEntity kid, Hold hold) {
        return carrier.hasPassenger(kid) ? hold(carrier, kid) == hold : holdProblem(carrier, kid, hold, false) == null;
    }
    /** Babies like {@code child} this carrier could take from now on, this one included: 0 if it cannot take it. */
    int room(YukkuriEntity child) {
        if (common(carrier, child) != null) return 0;
        if (carrier.getVariant() == YukkuriVariant.CHEN)
            return (holdProblem(carrier, child, Hold.TAIL_LEFT, false) == null ? 1 : 0) + (holdProblem(carrier, child, Hold.TAIL_RIGHT, false) == null ? 1 : 0);
        int mouth = 0;
        if (holdProblem(carrier, child, Hold.MOUTH, false) == null) {
            double load = 0;
            var riders = riders(carrier, Hold.MOUTH);
            for (var rider : riders) load += volume(rider);
            int byVolume = (int) Math.floor((MOUTH_LOAD_FRACTION * strength(carrier) * volume(carrier) - load) / Math.max(1e-6, volume(child)));
            mouth = multi(carrier) ? Math.max(1, byVolume) : 1;
        }
        if (!brimmed(carrier)) return mouth + (holdProblem(carrier, child, Hold.BRAID, false) == null ? 1 : 0);
        if (brimRefusal(carrier) != null) return mouth;
        // Copies of this baby added round the brim beside the children already there, until it has no more room.
        var taken = brimDiscs(carrier, child);
        int fit = 0;
        for (float[] spot; fit < 12 && (spot = freeBrimSpot(carrier, child, taken)) != null; fit++) taken.add(new float[]{spot[0], spot[1], radius(carrier, child)});
        return fit + mouth;
    }

    /** How many of these babies this carrier could hold at once from empty, with or without its mouth (the father's share is what is left). */
    int seatsFor(List<YukkuriEntity> kids, boolean mouth) {
        if (carrier.getVariant() == YukkuriVariant.CHEN) {
            // Chen keeps her mouth free: only her two tails carry.
            int tails = (int) kids.stream().filter(kid -> fits(kid, Hold.TAIL_LEFT) || fits(kid, Hold.TAIL_RIGHT)).count();
            return mouth ? Math.min(2, tails) : Integer.MAX_VALUE;
        }
        if (multi(carrier)) {
            if (!mouth) return 0;
            double budget = MOUTH_LOAD_FRACTION * strength(carrier) * volume(carrier), load = 0;
            int count = 0;
            for (var kid : kids) {
                if (!fits(kid, Hold.MOUTH) || load + volume(kid) > budget) continue;
                load += volume(kid);
                count++;
            }
            return count;
        }
        int other = 0;
        if (brimmed(carrier)) {
            var taken = new ArrayList<float[]>();
            boolean lifts = brimRefusal(carrier) == null;
            for (var kid : kids) {
                var spot = lifts || fits(kid, Hold.BRIM) ? freeBrimSpot(carrier, kid, taken) : null;
                if (spot != null) { taken.add(new float[]{spot[0], spot[1], radius(carrier, kid)}); other++; }
            }
        } else if (kids.stream().anyMatch(kid -> fits(kid, Hold.BRAID))) other = 1;
        return Math.min(kids.size(), other + (mouth && kids.stream().anyMatch(kid -> fits(kid, Hold.MOUTH)) ? 1 : 0));
    }

    // ==== pick-up ====

    /** The first rider (the one a retrieval walk and the readout follow). */
    public YukkuriEntity carried() { return carrier.getFirstPassenger() instanceof YukkuriEntity y ? y : null; }
    public boolean carrying() { return carried() != null; }
    public Purpose purpose() { return purpose; }
    /** Finish the current delivery unless another child can join the same carry. */
    boolean canSearchWhileCarrying(YukkuriEntity child) {
        return purpose != Purpose.MIGRATE || !carrying() || capable(child) && purposeFor(child) == Purpose.MIGRATE;
    }
    /** Every yukkuri riding this carrier. */
    public List<YukkuriEntity> riders() {
        var out = new ArrayList<YukkuriEntity>();
        for (var rider : carrier.getPassengers()) if (rider instanceof YukkuriEntity y) out.add(y);
        return out;
    }
    /** The mouth is taken by a child, so mash feeding and food packing cannot use it. */
    public boolean mouthBusy() { return mouthCarrying(carrier); }

    private boolean blocked(YukkuriEntity child) { return blocked(child, true); }

    private boolean blocked(YukkuriEntity child, boolean ordinary) {
        var pause = pauses.get(child.getUUID());
        if (pause == null) return false;
        // A home route refusal only gates another retrieval to that home.
        if (pause.failedHome() != null) return false;
        long now = carrier.level().getGameTime();
        if (pause.lasting() != null) {
            // Fleeing (threat, rain, flood, cold night) never consults the ordinary set-down reason.
            if (!ordinary) return false;
            if (pause.lasting().stillHolds(pauseFacts(child, pause.lasting().needCause(), now))) return true;
            pauses.remove(child.getUUID());
            return false;
        }
        if (now < pause.until()) return true;
        // The rest ends on the clock. An unchanged failed grip stays excluded until the pair or its access changes.
        if (pause.failedPickup() != null && pause.failedPickup().equals(pickupFacts(child))) return true;
        pauses.remove(child.getUUID());
        return false;
    }

    private CarryPause.Facts pauseFacts(YukkuriEntity child, String needCause, long now) {
        var home = destination(child);
        var life = carrier.life();
        var childLife = child.life();
        boolean needActive = !carrier.settlement().marchTiredOnly()
                && (needCause.isEmpty() ? life.hasUrgentNeedBesidesFood() : life.urgentNeedActive(needCause));
        boolean danger = carrier.status().reactions().threat().evidence() != null
                || carrier.status().reactions().weather().running()
                || carrier.isPanicking()
                || carrier.isInWaterOrBubble()
                || carrier.isOnFire()
                || child.isPanicking()
                || child.isInWaterOrBubble()
                || child.isOnFire()
                || FamilySeparation.inDanger(child);
        boolean feedingPossible = carrier.family().task() == FamilyLife.Task.FEED_CHILD && carrier.family().target() == child
                || carrier.family().feeding().hasCarriedOpportunity(child);
        var seen = carrier.family().headcount().memory().entry(child.getUUID());
        boolean crying = child.childhood().crying()
                || carrier.family().call().hearsColdCry(child.getUUID())
                || seen != null && FamilySearchPolicy.freshCry(seen.cry(), seen.lastTick(), now);
        return new CarryPause.Facts(
                now,
                child.getX(), child.getY(), child.getZ(),
                carrier.getX(), carrier.getY(), carrier.getZ(),
                home != null, home == null ? 0 : home.getX(), home == null ? 0 : home.getY(), home == null ? 0 : home.getZ(),
                childLife.nutrition(),
                feedingPossible,
                needActive,
                life.mealTicks() > 0,
                life.inSleepTask() || life.restTime() && life.wantsSleepNow(),
                carrier.mind().nonYukkuri(),
                danger,
                carrier.settlement().familyMarching(),
                errandDestination(carrier) != null,
                childLife.wetness() > 40 || childLife.rainOnBody(),
                childLife.temperature().cold(),
                crying,
                carrier.level().isNight()
        );
    }
    /** The gap this child would lose on the walk compared with the distance it normally follows at. */
    public boolean fallsBehind(YukkuriEntity child, double distance) {
        if (needsCarry(child)) return distance > 4;
        double relativePace = BodyAbility.of(child).walkSpeed() / BodyAbility.of(carrier).walkSpeed();
        return distance * (1 - relativePace) > child.family().followRadius();
    }

    /** Where a parent's own current walk or navigation is headed, using shared motor/navigation APIs only. */
    private static Vec3 errandDestination(YukkuriEntity parent) {
        if (parent.motor().current() instanceof Walk w && w.target() != null) return w.target();
        var nav = parent.getNavigation().getTargetPos();
        return nav == null ? null : Vec3.atBottomCenterOf(nav);
    }

    /** Another awake, free adult caregiver stays within gathering range of this child with no far errand of its own. */
    private boolean otherParentStays(YukkuriEntity child) {
        var level = (ServerLevel) carrier.level();
        for (var id : child.family().caregiverIds()) {
            if (id == null || id.equals(carrier.getUUID())) continue;
            if (!(level.getEntity(id) instanceof YukkuriEntity other) || !other.isAlive() || !other.family().adult()) continue;
            if (other.life().isSleeping() || other.isPassenger() || other.isInWaterOrBubble()) continue;
            if (other.distanceToSqr(child) > GATHER_RANGE * GATHER_RANGE) continue;
            var otherAim = errandDestination(other);
            if (otherAim == null || !fallsBehind(child, otherAim.distanceTo(child.position()))) return true;
        }
        return false;
    }

    /** Whether this parent's active errand goes beyond {@code child}'s reach (remembers the aim across the pickup detour). */
    private boolean errandBeyond(YukkuriEntity child) {
        long now = carrier.level().getGameTime();
        var live = errandDestination(carrier);
        if (live != null && fallsBehind(child, live.distanceTo(child.position()))) {
            errandAim = live;
            errandSeen = now;
            return true;
        }
        if (errandAim != null && now - errandSeen <= 400 && fallsBehind(child, errandAim.distanceTo(child.position()))
                && (child.getUUID().equals(lifting) || carrier.family().searchingFor(child.getUUID()))) return true;
        return false;
    }

    /** True when this body sees or heard a call for a cold-stiffened non-adult child and weighs rescuing it positively. */
    boolean rescueColdCandidate(YukkuriEntity child) {
        return rescueColdAllowed(child) && capable(child) && !blocked(child);
    }
    private boolean rescueColdAllowed(YukkuriEntity child) {
        if (!child.coldStiff() || child.family().adult() || !carrier.family().adult()) return false;
        if (child.isPassenger() || child.life().temperature().rewarming()) return false;
        var goal = carrier.family().coldRescue();
        boolean called = goal != null && goal.heardCallFor(child.getUUID());
        if (!called && !Senses.sees(carrier, child)) return false;
        var in = goal != null ? goal.weighInput(child, called) : null;
        if (in == null || !ColdRescuePolicy.willing(in)) return false;
        return !alreadyBeingRescued(child) && warmRescueStand(child) != null;
    }
    /** Cached warm destination for an active cold rescue so the carrier does not jitter while walking. */
    private BlockPos rescueWarmTarget;
    /** Pure lookup for a warm stand near a stiffened child (9 blocks first, expanding to {@link ColdRescuePolicy#RESCUE_WARM_RADIUS}). */
    BlockPos warmRescueStand(YukkuriEntity child) {
        var near = carrier.life().temperature().warmRescueStand(child.blockPosition(), TravelRange.NURSE_RADIUS);
        if (near != null) return near;
        return carrier.life().temperature().warmRescueStand(child.blockPosition(), ColdRescuePolicy.RESCUE_WARM_RADIUS);
    }
    boolean rescuingCold() { return purpose == Purpose.RESCUE_COLD; }
    boolean pickupPaused(YukkuriEntity child) {
        var pause = pauses.get(child.getUUID());
        return pause != null && carrier.level().getGameTime() < pause.until();
    }
    boolean alreadyBeingRescued(YukkuriEntity child) {
        return child.isPassenger() || alreadyBeingRescuedByOther(carrier, child);
    }
    boolean alreadyBeingRescuedByOther(YukkuriEntity self, YukkuriEntity child) {
        if (child.isPassenger() && child.getVehicle() != self) return true;
        if (fetchedByOther(child)) return true;
        if (!(self.level() instanceof ServerLevel level)) return false;
        UUID cid = child.getUUID();
        for (var other : level.getEntitiesOfClass(YukkuriEntity.class, child.getBoundingBox().inflate(ColdRescuePolicy.HELP_SEARCH_RANGE))) {
            if (other == self || !other.isAlive()) continue;
            if (cid.equals(other.family().carry().lifting)) return true;
            var otherGoal = other.family().coldRescue();
            if (otherGoal != null && otherGoal.isRescuing(cid)) return true;
        }
        return false;
    }

    /** Why this child should be carried now: during a family march, home after straying, rescuing from cold, or along on a homeless errand. */
    Purpose purposeFor(YukkuriEntity child) {
        if (child.coldStiff() && !child.family().adult() && !child.isPassenger() && !blocked(child)
                && !carrier.life().isSleeping() && !carrier.mind().nonYukkuri() && rescueColdAllowed(child)) {
            return Purpose.RESCUE_COLD;
        }
        if (!dependentYoung(child) || child.isPassenger() || child.settlement().canCatchUpOnFoot() || blocked(child)) return null;
        if (carrier.life().isSleeping() || carrier.mind().nonYukkuri()) return null;
        if (carrier.life().hasUrgentNeedBesidesFood() && !carrier.settlement().marchTiredOnly()) return null;
        boolean marching = carrier.settlement().familyMarching();
        boolean moves = child.family().familyTravelling()
                && (marching || carrier.settlement().migrating() && child.settlement().returningToSettledParent(carrier))
                || marching && child.settlement().strayedFromNewGround(carrier);
        if (moves && (needsCarry(child) || fallsBehind(child, GATHER_RANGE))) return Purpose.MIGRATE;
        if (needsCarry(child) && FamilyNest.rimNest(child) != null) return Purpose.NEST_RIM;
        // During a march the old den is not where anyone is going: a lift back to it would undo the march (the MIGRATE purpose above is the carry).
        var home = carrier.settlement().migrating() ? null : destination(child);
        // A child she counts at her side, or left on purpose, is with her and not left behind a home it is not heading for: one owner
        // of where the child belongs (her count), unless she is herself going home or is already out fetching this child (walking up
        // to it must not turn the decided pickup into company).
        if (home != null && fallsBehind(child, child.position().distanceTo(Vec3.atBottomCenterOf(home)))
                && !fetchedByOther(child) && canRetryHome(child, home)
                && (carrier.habitat().movingHome() || carrier.life().drowsy() || carrier.family().searchingFor(child.getUUID())
                || carrier.kinWitness().fetches(child)
                || !carrier.family().headcount().accompanies(child))) return Purpose.RETRIEVE;
        boolean beyond = home == null && needsCarry(child) && !fetchedByOther(child) && errandBeyond(child);
        boolean otherStays = beyond && otherParentStays(child);
        boolean mouthBlocksMeal = carrier.life().needsFood()
                && holdsFor(carrier, child).stream().findFirst().orElse(null) == Hold.MOUTH;
        if (FamilyDutyMath.carriesOnErrand(home != null, needsCarry(child), fetchedByOther(child), otherStays, beyond, mouthBlocksMeal))
            return Purpose.ERRAND;
        return null;
    }

    private boolean canRetryHome(YukkuriEntity child, BlockPos home) {
        var pause = pauses.get(child.getUUID());
        if (pause == null || pause.failedHome() == null) return true;
        if (!pause.failedHome().reachableAgain(carrier, home)) return false;
        GameplayLog.event(carrier, "family", "carry home retry available child={} oldHome={} home={}",
                child.getUUID(), pause.failedHome().home, home);
        pauses.remove(child.getUUID());
        return true;
    }

    /** While the way home is closed, ordinary strolls stay within following distance of a child she put down. */
    boolean allowsIdleWalk(Vec3 destination) {
        var level = (ServerLevel) carrier.level();
        for (var id : pauses.keySet()) {
            if (level.getEntity(id) instanceof YukkuriEntity child && watchingAfterSetDown(child)
                    && FamilySeparation.near(carrier, child)) {
                double follow = child.family().followRadius();
                if (child.distanceToSqr(destination) > Math.max(follow * follow, carrier.distanceToSqr(child))) return false;
            }
        }
        return true;
    }

    /** After attending to a need, come back within contact range through ordinary family search. */
    boolean needsReunion(YukkuriEntity child) {
        return watchingAfterSetDown(child) && !carrier.family().reached(child);
    }

    private boolean watchingAfterSetDown(YukkuriEntity child) {
        var pause = pauses.get(child.getUUID());
        return pause != null && pause.failedHome() != null && dependentYoung(child) && !child.isPassenger()
                && pause.failedHome().home.equals(destination(child)) && !FamilyNest.atAssignedNest(child);
    }

    private BlockPos destination(YukkuriEntity child) {
        if (purpose == Purpose.RESCUE_COLD) {
            if (rescueWarmTarget != null && !carrier.life().temperature().coldAt(rescueWarmTarget)) return rescueWarmTarget;
            rescueWarmTarget = warmRescueStand(child);
            if (rescueWarmTarget != null) return rescueWarmTarget;
        }
        var home = child.family().carryHome();
        return home == null ? carrier.life().homeStand() : home;
    }
    /** One lifter: the child's other parent is already going for it to carry it, gathering it, or lifting it. */
    private boolean fetchedByOther(YukkuriEntity child) {
        for (var id : child.family().caregiverIds())
            if (id != null && !id.equals(carrier.getUUID()) && ((ServerLevel) carrier.level()).getEntity(id) instanceof YukkuriEntity other && other.isAlive()) {
                var family = other.family();var carry = family.carry();
                if (child.getUUID().equals(carry.lifting) || child.getUUID().equals(carry.gathering)
                        || child.getUUID().equals(carry.flightTarget)
                        || family.searchingFor(child.getUUID()) && carry.capable(child)) return true;
            }
        return false;
    }
    /** A search for this child should end in a lift rather than in waiting for it to walk over. */
    boolean pickupWanted(YukkuriEntity child) { return (purposeFor(child) != null || child.getUUID().equals(lifting)) && capable(child); }
    /** During a march a baby near the parent still has to be lifted before the parent walks on. */
    boolean pickupDue(YukkuriEntity child) {
        var why = purposeFor(child);
        return (why == Purpose.MIGRATE || why == Purpose.NEST_RIM || why == Purpose.ERRAND) && capable(child) && ready();
    }

    /** Standing over a child and counting down its lift (shown as the lean-down of carry_lift, or the braid's reach). */
    boolean lifting() { return lifting != null; }
    /** One tick of walking to the child, standing over it and lifting it with the shared Grab (into the hold it chooses). A failed
     *  pickup leaves the child alone a while ({@link #HOLD_TICKS}): it comes home by itself, and the next try starts from where it is. */
    Step tickPickup(YukkuriEntity child, GoTo.Travel way) {
        return tickPickup(child, purposeFor(child), way);
    }

    Step tickPickup(YukkuriEntity child, Purpose intent, GoTo.Travel way) {
        var step = pickupStep(child, intent, way);
        if (step == Step.FAILED)
            pauses.put(child.getUUID(), new Pause(carrier.level().getGameTime() + HOLD_TICKS, "pickup_failed", pickupFacts(child), null, null));
        return step;
    }
    private Step pickupStep(YukkuriEntity child, Purpose intent, GoTo.Travel way) {
        if (child.getUUID().equals(lifting)) {
            // This carrier's own Grab is the pickup: still lifting, or finished with an outcome to read here.
            if (carrier.motor().current() instanceof Grab) return Step.WORKING;
            if (gripKept(child)) return Step.WORKING;
            lifting = null;
            return grabOutcome(child);
        }
        var problem = capacityProblem(carrier, child);
        boolean urgent = intent == Purpose.PROTECT || intent == Purpose.RESCUE_COLD;
        boolean ready = urgent ? FamilyLife.ordinaryLandFree(carrier) && !carrier.isOnFire() : ready();
        if (problem != null || !ready) {
            GameplayLog.limited(carrier, "family", "carry.refused", 400, "carry pickup refused child={} reason={} ready={}", child.getUUID(),
                    problem == null ? "carrier_busy" : problem, ready);
            return Step.FAILED;
        }
        if (child.life().mealTicks() > 0 || !urgent && child.isPanicking() || child.isInWaterOrBubble() || child.operations().active())
            return Step.FAILED;
        return lift(child, owner, intent, flightUntil != 0 && flightThreat ? URGENT_GAIT : 1.1, way);
    }

    /** A flying parent chooses the departure and landing. On the ground it uses the same lift. */
    public Step liftForFlight(YukkuriEntity child, MotorOwner flight) {
        long now = carrier.level().getGameTime();
        boolean ran = child.getUUID().equals(flightLift) && now - flightLiftSeen <= 5;
        flightLiftSeen = now;
        if (ran && !(carrier.motor().current() instanceof Grab)) {
            // The caller's own Grab has ended: it is aboard (the caller reads the hold itself) or this is its real failure.
            flightLift = null;
            return carrier.hasPassenger(child) ? Step.WORKING : grabOutcome(child);
        }
        var step = lift(child, flight, null, 1, null);
        if (step == Step.WORKING && carrier.motor().current() instanceof Grab grab && grab.target() == child) flightLift = child.getUUID();
        return step;
    }
    /** The child a flying caller's own Grab is lifting (its outcome is read by the caller's next lift call) and when it last asked. */
    private UUID flightLift;
    private long flightLiftSeen;

    /** {@code way} is the caller's walk up to the child, null where the caller itself counts the time it gives this child. */
    private Step lift(YukkuriEntity child, MotorOwner executor, Purpose intent, double speed, GoTo.Travel way) {
        if (carrier.motor().current() instanceof Grab active && active.target() == child) return Step.WORKING;
        if (carrier.motor().current() != null && (way == null || !way.active())) return Step.FAILED;
        var grip = new Grab(child).grip(carrier);
        carrier.getLookControl().setLookAt(child, 30, 30);
        if (grip.stand() != null) {
            var stand = grip.stand();
            var result = way == null ? SurfaceApproach.walkResult(carrier, stand, child, speed)
                    : switch (way.tick("child_lift", carrier, stand, speed, () -> SurfaceApproach.arrived(carrier, stand), child)) {
                        case RUNNING -> SurfaceApproach.Result.MOVING;
                        case DONE -> SurfaceApproach.Result.ARRIVED;
                        default -> SurfaceApproach.Result.BLOCKED;
                    };
            if (result == SurfaceApproach.Result.MOVING || result == SurfaceApproach.Result.WAITING) return Step.WORKING;
            if (result == SurfaceApproach.Result.BLOCKED) return Step.FAILED;
            grip = new Grab(child).grip(carrier);
        }
        if (way != null) way.stop();
        SurfaceApproach.halt(carrier);
        if (!grip.check().ok()) {
            GameplayLog.limited(carrier, "family", "carry.grab", 100, "carry grab refused child={} reason={} {}",
                    child.getUUID(), grip.check().reason(), grip.check().detail());
            return Step.FAILED;
        }
        var grab = grip.grab();
        if (executor == owner) lifting = child.getUUID();
        // Only an accepted Grab lifts the child: a refusal here is this pickup's real failure, never an unchanged retry.
        if (!carrier.motor().run(executor, grab)) {
            if (executor == owner) lifting = null;
            return Step.FAILED;
        }
        // The accepted lift commits the carry: the purpose and its clock start with the Grab, so the passive tick cannot re-adopt it.
        if (executor != owner) return Step.WORKING;
        if (purpose == null) begin(intent, child);
        GameplayLog.event(carrier, "family", "carry lift started hold={} reach={} purpose={} child={} childPos={} carrierPos={} nutrition={}",
                grab.hold().key(), grab.hold().reach().name().toLowerCase(Locale.ROOT), intent, child.getUUID(), child.blockPosition().toShortString(),
                carrier.blockPosition().toShortString(), child.life().nutrition());
        return Step.WORKING;
    }

    // ==== flight gathering ====
    /**
     * The one decision of a flight, made when the danger is perceived: gather the young at hand within her patience, or flee alone.
     * A real threat binds the stretch from here to "set down inside the nest" into one performance this carry owns ({@link #flightGoal});
     * rain, flood and relocation only gather inside their own goal ({@link #tickFlight}).
     */
    public void startFlight(String cause, Fix threat) {
        if (leg != null || !carrier.family().adult() || !FamilyLife.ordinaryLandFree(carrier) || carrier.isOnFire()) return;
        boolean aboard = !ours().isEmpty() || lifting != null && carrier.motor().owner() == owner && carrier.motor().current() instanceof Grab;
        if (aboard) {
            // A child already aboard (an ordinary retrieve) becomes a protected one: the log shows the same pickup line a lift in flight gives.
            if (purpose != Purpose.PROTECT) for (var child : ours())
                GameplayLog.event(carrier, "family", "carry pickup hold={} purpose=PROTECT child={} childStage={} adopted=true aboard={}",
                        hold(carrier, child).key(), child.getUUID(), child.family().stage(), carrier.getPassengers().size());
            purpose = Purpose.PROTECT;
        }
        long now = carrier.level().getGameTime();
        var who = threat == null ? null : threat.id();
        if (Objects.equals(who, decidedFor) && now - decidedAt < DECISION_MEMORY) return;
        boolean setDownRefused = aboard && setDownStillRefused();
        if (flightYoung().isEmpty() && leftBehind().isEmpty()) {
            if (!ours().isEmpty() && threat != null && !setDownRefused) bind(threat, Leg.RUN, cause, 1);
            return;
        }
        if (setDownRefused && flightYoung().stream().noneMatch(this::fetchable)) return;
        decide(cause, threat, who, now, 1);
    }

    /** The choice itself: continuously weighs attachment, boldness, child distance, danger proximity, geometry and fear. */
    private void decide(String cause, Fix threat, UUID who, long now, int trip) {
        var personality = carrier.life().personality();
        int boldness = personality.boldness();
        int attachment = personality.attachment();
        int resolve = (boldness + attachment) / 2;
        int fear = threat == null ? 0 : personality.fear(who);
        int margin = resolve - (30 + fear / 3);
        var candidates = flightYoung().stream().filter(child -> fetchable(child)
                && (trip <= 1 || purposeFor(child) == Purpose.RETRIEVE || missedYoung.contains(child.getUUID())))
                .sorted(Comparator.comparingDouble(child -> FlightCarryMath.candidateOrder(carrier.distanceTo(child), needsCarry(child))))
                .toList();
        boolean gather;
        long patience;
        double score;
        if (candidates.isEmpty()) {
            gather = false;
            score = 0;
            patience = 0;
        } else {
            var nearest = candidates.get(0);
            double childDist = carrier.distanceTo(nearest);
            double dangerDist = threat == null ? 99.0 : threat.distance(carrier);
            boolean behind = threat != null && FlightCarryMath.childBehindDanger(
                    carrier.getX(), carrier.getZ(), nearest.getX(), nearest.getZ(), threat.at().x, threat.at().z);
            boolean onWay = threat == null || FlightCarryMath.onFlightWay(
                    carrier.getX(), carrier.getZ(), nearest.getX(), nearest.getZ(), threat.at().x, threat.at().z);
            float harm = threat == null ? 0f : carrier.danger().offenseOf(who).strength();
            var choice = FlightCarryMath.weighGather(new FlightCarryMath.Inputs(
                    boldness, attachment, fear, childDist, dangerDist, behind, onWay, harm, threat == null, closingTicks(threat)));
            gather = choice.gather();
            score = choice.score();
            patience = choice.patience();
        }
        // A second trip is only made when she would gather again: it never plays the abandon beat twice.
        if (trip > 1 && !gather) return;
        // Record any young that cannot be carried right now so they are called to run along with this flight.
        followYoung.clear();
        if (trip <= 1) missedYoung.clear();
        for (var child : leftBehind()) {
            if (!capable(child) && !child.isPassenger()) followYoung.add(child.getUUID());
        }
        decidedFor = who;
        decidedAt = now;
        GameplayLog.event(carrier, "family", "carry flight choice cause={} gather={} resolve={} fear={} margin={} score={} patience={} follow={}",
                cause, gather, resolve, fear, margin, String.format(Locale.ROOT, "%.1f", score), patience, followYoung.size());
        flightThreat = threat != null;
        flightUntil = now + patience;
        childUntil = 0;
        callUntil = 0;
        flightTarget = null;
        if (threat != null) bind(threat, Leg.GATHER, cause, trip);
    }

    /** Arms the bound flight: from here the carry's own goal holds the body until its young are set down or a real break ends it. */
    private void bind(Fix threat, Leg first, String cause, int trip) {
        leg = first;
        armedAt = carrier.level().getGameTime();
        dangerId = threat.id();
        trips = trip;
        setLogged = false;
        walkTo = null;
        walkHome = null;
        refuge = null;
        homeless = false;
        refugeCover = false;
        rainCover = null;
        rainCoverTried = false;
        openLegs = 0;
        GameplayLog.event(carrier, "family", "carry flight bound cause={} leg={} trip={} aboard={} danger={}", cause, first, trip, ours().size(), threat.id());
    }

    /** Ticks until {@code threat} reaches {@link #IMMEDIATE_DANGER} at its current closing speed, or {@link Long#MAX_VALUE} if not closing. */
    private long closingTicks(Fix threat) {
        // Only a danger she sees now can be seen closing; one out of sight closes nothing she knows of.
        if (threat == null || !threat.perceived()) return Long.MAX_VALUE;
        double dx = carrier.getX() - threat.at().x, dz = carrier.getZ() - threat.at().z;
        double distance = Math.hypot(dx, dz);
        var motion = threat.live().getDeltaMovement();
        double closing = distance < 1e-6 ? 0 : (motion.x * dx + motion.z * dz) / distance;
        if (closing <= 1e-3) return Long.MAX_VALUE;
        return (long) Math.max(0, (distance - IMMEDIATE_DANGER) / closing);
    }

    /**
     * True while this parent's threat flight is gathering and {@code child} is the one it is reaching for, or one it will still fetch
     * within its patience: the child stands still for the lift ({@link #bracingForPickup}), so the stand does not move away and nobody
     * runs off during a long brim lift. On the way out of rain or flood only a young that crawls or has not learned to move yet
     * waits, and only while she is coming for it: it would creep away from her hold; the others keep moving on their own.
     */
    public boolean reachingInFlight(YukkuriEntity child) {
        if (flightUntil == 0 || callUntil != 0) return false;
        if (child.getUUID().equals(flightTarget)) return flightThreat || child.canCrawlNow() || child.childhood().needsCare();
        return flightThreat && carrier.level().getGameTime() < flightUntil && carrier.distanceToSqr(child) <= FLIGHT_GATHER_RANGE * FLIGHT_GATHER_RANGE
                && capable(child) && !blocked(child, false) && !fetchedByOther(child);
    }

    /**
     * Flight gathers one reachable young at a time at the urgent gait (for threats) or ordinary approach (for shelter). The turn
     * she makes toward the child counts in the reach. Each child fetched gets its own travel allowance
     * bounded by the threat's closing time; the parent's patience only decides whether another child is started. A parent that leaves
     * a child behind in danger plays the look-back beat first.
     */
    public boolean tickFlight(Fix threat) {
        if (flightUntil == 0) return false;
        if (callUntil != 0) return tickLookBack(threat);
        var level = (ServerLevel) carrier.level();
        long now = level.getGameTime();
        // A lift that has begun finishes: the patience, the child's allowance and the threat's distance only stop her from starting one.
        if (carrier.motor().owner() == owner && carrier.motor().current() instanceof Grab) return true;
        boolean close = tooClose(threat);
        if (close && !ours().isEmpty()) return leaveBehind(threat);
        long closing = closingTicks(threat);
        if (flightTarget != null && now >= childUntil) return leaveBehind(threat);
        YukkuriEntity next = null;
        if (lifting != null && level.getEntity(lifting) instanceof YukkuriEntity child) next = child;
        else {
            var fetchable = flightYoung().stream().filter(child -> fetchable(child)
                    && (ours().isEmpty() || !close || inReach(child))
                    && (trips <= 1 || purposeFor(child) == Purpose.RETRIEVE || missedYoung.contains(child.getUUID()))).toList();
            // The child being fetched stays the one until it is aboard or given up; two parents split nearest-first.
            next = fetchable.stream().filter(child -> child.getUUID().equals(flightTarget)).findFirst()
                    .orElseGet(() -> fetchable.stream().min(Comparator.comparingDouble(
                            child -> FlightCarryMath.candidateOrder(carrier.distanceTo(child), needsCarry(child)))).orElse(null));
        }
        if (next == null) { logNoCandidate(); return leaveBehind(threat); }
        double pace = BodyAbility.of(carrier).walkSpeed() * (flightThreat ? URGENT_GAIT : 1.1);
        long travel = CarryGeometry.motionTicks(carrier.position().distanceTo(next.position()), pace);
        float heading = SurfaceApproach.yaw(carrier.position(), next.position());
        boolean fresh = !next.getUUID().equals(flightTarget);
        long turn = turnTicks(carrier, heading);
        // Only abort for closing time on an extra detour while already carrying someone; otherwise snatch the first child in passing.
        if (lifting == null && !ours().isEmpty() && !close && closing < travel + turn) return leaveBehind(threat);
        if (fresh) {
            if (now >= flightUntil) return leaveBehind(threat);
            flightTarget = next.getUUID();
            childUntil = now + travel + turn + GRAB_ALLOWANCE;
            GameplayLog.event(carrier, "family", "carry flight reaching child={} distance={} until={} turn={}", next.getUUID(),
                    String.format(Locale.ROOT, "%.1f", carrier.distanceTo(next)), childUntil - now, turn);
        }
        // Keep the same target and absolute childUntil through a hop or a motor action already in progress.
        // Check danger and closing time above on every tick, before committing to a Grab.
        if (lifting == null && (carrier.motor().current() != null || Grab.awaitingLanding(next))) return true;
        if (tickPickup(next, Purpose.PROTECT, null) == Step.WORKING) return true;
        flightTarget = null;
        return leaveBehind(threat);
    }

    /** Ticks a standing turn to {@code heading} takes at the body's own rate, to the shared facing tolerance; 0 when it already faces that way. */
    private static long turnTicks(YukkuriEntity body, float heading) {
        double span = Math.abs(Mth.wrapDegrees(heading - body.bodyYaw())) - Face.FACE_ARRIVED;
        return span <= 0 ? 0 : Mth.ceil(span / BodyAbility.of(body).turnRate());
    }

    /** Diagnostic for a gather that found nobody to fetch: which predicate turned away each young in range, or that none were in range at all. */
    private void logNoCandidate() {
        var young = flightYoung();
        if (young.isEmpty()) {
            GameplayLog.event(carrier, "family", "carry flight no candidate reason=no_young_in_range leg={} trip={}", leg, trips);
            return;
        }
        for (var child : young) {
            String reason = blocked(child, false) ? "blocked" : fetchedByOther(child) ? "fetched_by_other" : !capable(child) ? "not_capable"
                    : trips > 1 && purposeFor(child) != Purpose.RETRIEVE ? "not_retrieve_on_second_trip" : "ok";
            GameplayLog.event(carrier, "family", "carry flight candidate rejected child={} reason={} distance={}",
                    child.getUUID(), reason, String.format(Locale.ROOT, "%.1f", carrier.distanceTo(child)));
        }
    }

    /** The gathering is over with young still on their own feet: in real danger the parent looks back and calls, then flees. */
    private boolean leaveBehind(Fix threat) {
        cancelUnmountedGrab();
        flightTarget = null;
        // Only a flight a real threat began calls back, and only on its first trip; a threat out of sight this tick (null) is still the danger being fled.
        if (!flightThreat || trips > 1) { closeGather(); return false; }
        var walkers = leftBehind();
        if (walkers.isEmpty()) { closeGather(); return false; }
        for (var w : walkers) {
            if (!followYoung.contains(w.getUUID())) followYoung.add(w.getUUID());
            if (!missedYoung.contains(w.getUUID())) missedYoung.add(w.getUUID());
            // Witness-only: refresh sight if visible right now, and mark this separation as happening in danger.
            carrier.family().headcount().memory().look(w);
            carrier.family().headcount().leftInDanger(w.getUUID());
        }
        var personality = carrier.life().personality();
        int attachment = personality.attachment();
        boolean calls = attachment >= CALLING_ATTACHMENT;
        String line = calls ? "protect_child_worry" : "protect_child_flee";
        var left = walkers.stream().min(Comparator.comparingDouble(carrier::distanceToSqr)).get();
        long hesitation = tooClose(threat) ? 0 : CALL_BASE_TICKS + attachment / CALL_PER_ATTACHMENT;
        // If another parent right beside us is actively lifting a child, hold briefly with free hands between them and the danger.
        if (ours().isEmpty() && shieldUntil == 0 && otherParentGathering() && threat != null && personality.boldness() + attachment >= 90) {
            shieldUntil = carrier.level().getGameTime() + 30;
        }
        // Call the running-along young so they hear and sprint with the parent instead of scattering.
        if (calls) {
            for (var w : walkers) {
                if (w.isAlive() && !w.isPassenger()) w.family().call().heardFlightCall(carrier);
            }
        }
        // A give-up beat (FaceRules.Tier.MEDIUM): the one this performance means to show, not a leftover alarm "surprise" the
        // same tier running underneath it. A legitimately refused repeat (a fresh struck reaction holds the face bound) must
        // not log a beat that never reaches the screen, so the beat is only noted when the performance actually shows it.
        var call = Facts.of(line).band(calls ? "calling" : "silent");
        if (Performances.play(carrier, "sad.leave_child_call", call))
            carrier.beat("abandon_look", line);
        GameplayLog.event(carrier, "family", "carry flight leaves child={} left={} aboard={} attachment={} hold={} line={}",
                left.getUUID(), walkers.size(), ours().size(), attachment, hesitation, line);
        if (hesitation == 0) { closeGather(); return false; }
        callUntil = carrier.level().getGameTime() + hesitation;
        return tickLookBack(threat);
    }

    private boolean tickLookBack(Fix threat) {
        var walkers = leftBehind();
        if (carrier.level().getGameTime() >= callUntil || walkers.isEmpty() || tooClose(threat)) { closeGather(); return false; }
        SurfaceApproach.halt(carrier);
        carrier.getLookControl().setLookAt(walkers.get(0), 30, 30);
        return true;
    }

    private void cancelUnmountedGrab() {
        if (carrier.motor().owner() == owner && carrier.motor().current() instanceof Grab grab && !carrier.hasPassenger(grab.target())) {
            carrier.motor().cancel(owner, "flight_departing");
            lifting = null;
        }
    }

    /** A goal of rain, flood or relocation ends its gathering; the bound threat flight ends only by its own exits ({@link #finish}, {@link #breakOff}). */
    public void endFlight() {
        if (leg == null) closeGather();
    }

    private void closeGather() {
        if (flightUntil == 0) return;
        flightUntil = 0;
        flightThreat = false;
        callUntil = 0;
        flightTarget = null;
        cancelUnmountedGrab();
        GameplayLog.event(carrier, "family", "carry flight pickup ended aboard={} follow={}", ours().size(),
                leftBehind().stream().map(Entity::getUUID).toList());
    }

    // ==== bound threat flight ====

    /** A threat flight with the young is bound to this carry: no fright pulse, response, course or grief decision takes the body from it. */
    public boolean bound() { return leg != null; }

    /**
     * Carryable young at hand right now: GriefLife defers to this (never a closing-time forecast, which disagreed with
     * {@link #tickFlight}'s own, later check) so the ordinary carry flight gets the first try; if that try gives up without
     * taking anyone (gather concludes with nobody aboard while this predator is still a threat), GriefLife reconsiders
     * protection on its very next tick instead of staying declined.
     */
    public boolean flightCandidate() { return flightYoung().stream().anyMatch(this::fetchable); }

    /** The one test of a young this parent can really lift right now: the gather and {@link #flightCandidate} both use it. */
    private boolean fetchable(YukkuriEntity child) { return !blocked(child, false) && !fetchedByOther(child) && capable(child); }

    /**
     * The threat flight as one performance this carry owns (project design). The decision stays stat-driven and is made once when the
     * danger is perceived ({@link #startFlight}); from there to "the young are set down inside the nest" the stretch is fixed:
     * GATHER (reach a child, lift it, another one while her patience lasts, the look-back for those left) -> RUN (home with them at
     * the urgent gait) -> SET (each child down in the nest). The goal sits above every response, course and decision and does not
     * depend on the panic, FleeGoal or the Threat response staying alive; a lift or set-down in progress is finished, the patience only
     * stops her from starting another lift. Exits, each logged as {@code carry flight bound end reason=}: {@code set_down} (every child
     * down; then a second trip while she may, {@link #finish}), {@code nobody_aboard} (nothing taken or the last child gone: she flees
     * on alone), {@code set_down_refused} (the world refuses the put-down: the ordinary set-down waits for a changed world),
     * {@code goal_stopped} / {@code not_started} (the goal could not hold the body), and the body's own hard reasons ({@link #breakReason}).
     * A strike only interrupts the action under way, which this flight issues again; her fear shows in face, voice and speed.
     */
    public Goal flightGoal() {
        return new Goal() {
            { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
            @Override public boolean canUse() { return leg != null && breakReason() == null; }
            @Override public boolean canContinueToUse() { return leg != null; }
            @Override public boolean requiresUpdateEveryTick() { return true; }
            @Override public void start() { flightRunning = true; }
            @Override public void tick() { tickBound(); }
            @Override public void stop() {
                flightRunning = false;
                if (leg != null) breakOff("goal_stopped");
            }
        };
    }

    /** What the priority-0 hazard goals and the body's hard reasons would take her for; the flight yields only to these. */
    private String breakReason() {
        if (!carrier.isAlive()) return "dead";
        if (carrier.inert()) return "inert";
        if (carrier.mind().nonYukkuri()) return "carrier_broken";
        if (carrier.isOnFire()) return "burning";
        if (carrier.isInWaterOrBubble()) return "water";
        if (carrier.isPassenger()) return "boarded";
        if (carrier.operations().active()) return "operation";
        if (carrier.body().dying()) return "dying";
        if (carrier.life().hotFloor().active()) return "hot_floor";
        if (carrier.life().nutrition() < HungerDrive.STARVING) return "starving";
        return null;
    }

    /** The bound flight's danger as this body's own evidence holds it (perceived, or the point it was last perceived at), or null. */
    private Fix danger() {
        var person = carrier.person().fix();
        if (person != null && person.id().equals(dangerId)) return person;
        var fix = carrier.status().reactions().threat().remembered();
        return fix != null && fix.id().equals(dangerId) ? fix : null;
    }

    private void tickBound() {
        String why = breakReason();
        if (why != null) { breakOff(why); return; }
        // She keeps in mind the danger she flees with the young while the flight runs (cover hides her from it, not it from her mind); the
        // hide then holds on that memory and ends when it has gone quiet for the memory window. Human threats live in PersonAwareness.
        if (leg != Leg.HIDE && dangerId != null && !carrier.person().knows(dangerId))
            carrier.status().reactions().threat().remember(dangerId);
        if (leg == Leg.GATHER) {
            if (tickFlight(danger())) return;
            leg = Leg.RUN;
        }
        if (shieldUntil > carrier.level().getGameTime() && ours().isEmpty() && otherParentGathering()) {
            var threat = danger();
            if (threat != null) {
                SurfaceApproach.halt(carrier);
                carrier.getLookControl().setLookAt(threat.at().x, threat.at().y + 1, threat.at().z, 30, 30);
                return;
            }
        }
        if (leg == Leg.RUN && !tickRun()) return;
        if (leg == Leg.SET) tickSet();
        else if (leg == Leg.HIDE) tickHide();
    }

    /** Run home with the young at the urgent gait (easing slightly for runners following behind); at the nest the set-down begins. */
    private boolean tickRun() {
        var all = ours();
        if (all.isEmpty() && followYoung.isEmpty()) { end("nobody_aboard"); return false; }
        if (all.isEmpty()) return runToRefuge();
        var home = destination(all.get(0));
        if (home == null || overrun(all.get(0), home) || carrier.danger().homeEvacuated()) return runToRefuge();
        if (runToRainCover(home, danger())) return false;
        if (rainCover != null) { leg = Leg.SET; setLogged = false; return true; }
        if (giveUp == null && !atHome(home) && !standReached()) walkHome(home, 1, runPace());
        // A way that cannot be walked ends the trip here: the set-down below lowers the young at the best cover reached.
        if (giveUp == null && !atHome(home) && !standReached()) return false;
        leg = Leg.SET;
        setLogged = false;
        return true;
    }

    /** Escort pace matching any walking-along young in {@link #followYoung} when danger is not directly upon the parent. */
    private double runPace() {
        var threat = danger();
        if (followYoung.isEmpty() || tooClose(threat) || !(carrier.level() instanceof ServerLevel sl)) return URGENT_GAIT;
        double maxGap = 0;
        double slowRatio = 1.0;
        double selfSpeed = Math.max(0.05, BodyAbility.of(carrier).walkSpeed());
        for (var id : followYoung) {
            if (!(sl.getEntity(id) instanceof YukkuriEntity kid) || !kid.isAlive() || kid.isPassenger()) continue;
            double gap = carrier.distanceTo(kid);
            if (gap > 14) continue;
            maxGap = Math.max(maxGap, gap);
            slowRatio = Math.min(slowRatio, BodyAbility.of(kid).walkSpeed() / selfSpeed);
        }
        return FlightCarryMath.escortPace(URGENT_GAIT, maxGap, slowRatio);
    }

    /** In open rain while soaked far from home, detour to closer dry cover safe from the threat instead of marching through rain. */
    private boolean runToRainCover(BlockPos home, Fix threat) {
        if (rainCover == null) {
            if (rainCoverTried || !carrier.life().rainOnBody() || carrier.life().wetness() < 40) return false;
            double homeDist = carrier.position().distanceTo(Vec3.atBottomCenterOf(home));
            if (homeDist <= 6) return false;
            rainCoverTried = true;
            var cover = CoverSearch.findCoverForRain(carrier, threat == null ? null : threat.at(), 0);
            if (cover == null || cover.distSqr(home) <= 4) return false;
            var spot = Vec3.atBottomCenterOf(cover);
            if (carrier.position().distanceTo(spot) + 3 >= homeDist) return false;
            if (threat != null && spot.distanceToSqr(threat.at()) <= 16) return false;
            rainCover = cover;
            homeless = true;
            refugeCover = true;
            walkTo = spot;
            // Cancel an active walk home (her own Walk only) so the detour starts instead of keeping the home route.
            if (carrier.motor().current() instanceof Walk && carrier.motor().owner() == owner)
                carrier.motor().cancel(owner, "rain_cover_detour");
            GameplayLog.event(carrier, "family", "carry flight rain cover detour cover={} home={} wetness={}",
                    rainCover, home, carrier.life().wetness());
        }
        boolean arrived = standReached();
        if (arrived) return false;
        if (falling()) return true;
        var motor = carrier.motor();
        if (motor.current() instanceof Walk && motor.owner() == owner) return true;
        walkTo = Vec3.atBottomCenterOf(rainCover);
        boolean runOk = motor.run(owner, Walk.stand(walkTo, runPace(), REFUGE_ARRIVED));
        var refusal = motor.refusal();
        var step = FlightCarryMath.rainCoverStep(false, runOk, motor.refusedBusy(), refusal != null);
        if (step == FlightCarryMath.RainCoverStep.KEEP_GOING) return true;
        if (refusal instanceof Outcome.Blocked blocked) {
            GameplayLog.event(carrier, "family", "carry rain cover walk blocked cover={} reason={} detail={}",
                    rainCover, blocked.reason(), blocked.detail());
        } else {
            GameplayLog.event(carrier, "family", "carry rain cover walk refused cover={} refusal={}",
                    rainCover, refusal);
        }
        rainCover = null;
        homeless = false;
        refugeCover = false;
        walkTo = null;
        return false;
    }

    private boolean otherParentGathering() {
        if (!(carrier.level() instanceof ServerLevel sl)) return false;
        for (var other : sl.getEntitiesOfClass(YukkuriEntity.class, carrier.getBoundingBox().inflate(6),
                o -> o != carrier && o.isAlive() && o.family().adult() && o.family().carry().flightTarget != null)) {
            if (other.family().partner() != null && other.family().partner().equals(carrier.getUUID())) return true;
        }
        return false;
    }

    /**
     * With no nest to run to she does not put the young down where she stands: she takes them to the nearest tall grass she can reach
     * without passing the danger and farther from it than she is, else as far from it as the open ground lets her run
     * ({@link io.github.longshou.mcyukkuri.status.FlightPlanner#coverStand}, {@code destination}), and sets them down there (user:
     * grass first, open ground only when there is none). On open ground she runs on while the danger is still in her senses at the
     * stand ({@link #MAX_OPEN_LEGS} more legs at most). A refuge that cannot be found or walked ends the run where she is; she stays
     * with the young there all the same ({@link #finish}).
     */
    private boolean runToRefuge() {
        var threat = danger();
        homeless = true;
        if (refuge == null) {
            if (falling()) return false;
            if (!planRefuge(threat, false)) return true;
        }
        if (giveUp == null && !standReached()) walkRefuge();
        if (giveUp == null && !standReached()) return false;
        if (giveUp == null && !refugeCover && threat != null && sensed(threat) != null && openLegs < MAX_OPEN_LEGS) {
            openLegs++;
            refuge = null;
            walkTo = null;
            if (!planRefuge(threat, true)) return true;
            walkRefuge();
            if (giveUp == null && !standReached()) return false;
        }
        leg = Leg.SET;
        setLogged = false;
        return true;
    }

    private boolean planRefuge(Fix threat, boolean extended) {
        var flight = carrier.status().reactions().threat().flight();
        // Slipping away from a hunter she sees asleep, from one that came back to where she hid, or from one that has outlasted her
        // patience twice, she goes far (the open-ground run, on while she still senses it), not a step deeper.
        boolean leave = threat != null && (seenAsleep(threat) || threat.id().equals(lostDanger));
        var stand = threat == null || leave ? null : flight.coverStand(threat.at(), REFUGE_REACH);
        refugeCover = stand != null;
        if (stand == null && threat != null) stand = flight.destination(threat.at(), REFUGE_REACH);
        if (stand == null) {
            giveUp = "no_refuge";
            GameplayLog.event(carrier, "family", "carry flight refuge none danger={}", threat == null ? null : threat.id());
            leg = Leg.SET;
            setLogged = false;
            return false;
        }
        refuge = stand;
        GameplayLog.event(carrier, "family", "carry flight refuge kind={} leg={} stand={} distance={} danger={} aboard={}",
                refugeCover ? "cover" : "away", extended ? openLegs : 0, GameplayLog.at(stand),
                String.format(Locale.ROOT, "%.1f", carrier.position().distanceTo(stand)), threat.id(), ours().size());
        return true;
    }

    private void walkRefuge() {
        if (falling()) return;
        var motor = carrier.motor();
        if (motor.current() instanceof Walk && motor.owner() == owner) return;
        walkTo = refuge;
        if (motor.run(owner, Walk.stand(refuge, runPace(), REFUGE_ARRIVED))) return;
        if (!(motor.refusal() instanceof Outcome.Blocked blocked)) return;
        refugeWalkFailed(blocked.reason(), blocked.detail());
    }

    private void refugeWalkFailed(Reason reason, String detail) {
        giveUp = "refuge_unreachable";
        GameplayLog.event(carrier, "family", "carry refuge walk blocked stand={} reason={} detail={}", GameplayLog.at(refuge), reason, detail);
    }

    /** Whether a danger is in her own senses now: seen, heard, or only just out of sight ({@code PersonAwareness#fix} or {@code ThreatReaction#evidence}). */
    private Fix sensed(Fix threat) {
        if (threat == null) return null;
        if (carrier.person().knows(threat.id()))
            return threat.perceived() || threat.age(carrier.level().getGameTime()) < ThreatReaction.SIGHT_MEMORY
                    && threat.distanceSqr(carrier) < 576 ? threat : null;
        return carrier.status().reactions().threat().evidence();
    }

    /**
     * Set down at a refuge that is no nest she lies low and still beside the young, and they keep still with her ({@link #hidingWith}),
     * for as long as the danger is in her senses. What ends it is what she perceives, never the hunter's own state: the danger out of
     * her senses for {@link ThreatReaction#GONE_AFTER} ticks ({@code danger_gone}); a blow on her or on a young she hides
     * ({@code found}); her patience run out ({@code hid_out}: always running, longer while it is awake and upon them, shorter while she sees it asleep). Each end reopens her choice, so what she
     * does next (now, or when the danger comes back into her senses) is decided afresh by the same numbers ({@link #decide}, the
     * protection will): carry them on, draw it off, or flee with the look-back call. She watches the danger while she senses it, else where she last did.
     */
    private void tickHide() {
        long now = carrier.level().getGameTime();
        var threat = danger();
        var sensed = sensed(threat);
        if (sensed != null) hideLostSince = 0;
        else if (hideLostSince == 0) hideLostSince = now;
        boolean gone = threat == null || hideLostSince != 0 && now - hideLostSince > ThreatReaction.GONE_AFTER;
        boolean found = !gone && (carrier.hurtTime > 0 || youngWithin(HIDE_REACH).stream().anyMatch(kid -> kid.hurtTime > 0));
        // Her patience always runs, scaled by the threat she feels: twice as long while it is awake and upon them or coming at them
        // (stirring now would give them away, and there is no time to lift), half as long while she sees it asleep (the chance to
        // slip away). It never holds her forever.
        long patience = HIDE_BASE + (long) HIDE_PER_CONTROL * carrier.life().personality().selfControl();
        if (!gone && (tooClose(threat) || closingTicks(threat) != Long.MAX_VALUE)) patience *= 2;
        else if (!gone && seenAsleep(threat)) patience /= 2;
        boolean stirs = !gone && !found && now - hideSince >= patience;
        if (gone || found || stirs) {
            // Whatever comes next is a new look at the danger: one that left her senses and comes back is met with a fresh choice too.
            decidedAt = Long.MIN_VALUE / 2;
            // A danger that left her senses, or that outlasts her patience a second time, is one she leaves the place for.
            UUID who = threat == null ? null : threat.id();
            lostDanger = gone || stirs && who != null && who.equals(outlasted) ? who : null;
            outlasted = stirs ? who : null;
            end(gone ? "danger_gone" : found ? "found" : "hid_out");
            // Out of patience with the danger still in her senses, she chooses again at once by her numbers (the young she would lift
            // stay braced for her): carry them on (deeper, or away from a dozing hunter), or, with an awake one upon them, the
            // look-back call and flight. No tick in which they are free to bolt before her next step.
            if (stirs) decide("hid_out", threat, threat.id(), now, 1);
            return;
        }
        SurfaceApproach.halt(carrier);
        carrier.getLookControl().setLookAt(threat.at().x, threat.at().y + 1, threat.at().z, 30, 30);
        if (!hidePlayed) {
            hidePlayed = true;
            if (hidingInCover()) {
                if (carrier.quiet()) carrier.speakCue("narrate_hide");
            } else Performances.play(carrier, "fear.cower", Facts.of("narrate_hide"));
        }
    }

    /** A young set down beside this parent while she lies low with it: it keeps still with her ({@link #bracingForPickup}). */
    private boolean hidingWith(YukkuriEntity child) { return leg == Leg.HIDE && carrier.distanceToSqr(child) <= HIDE_REACH * HIDE_REACH; }

    /** She lies low beside the young she set down ({@link #tickHide}): a fright pulse does not make her bolt. */
    public boolean lyingLow() { return leg == Leg.HIDE; }

    /** She is lying low inside foliage cover (a chosen grass/fern refuge or her own current cover block). */
    public boolean hidingInCover() {
        return leg == Leg.HIDE && (refugeCover || PreyEyes.hides(carrier.level().getBlockState(carrier.blockPosition()), carrier));
    }

    /** Presentation activity of the bound flight goal: deep cover-hiding or open hiding when lying low, null on travel legs so walk/grab clips own them. */
    public String flightActivity() {
        return leg == Leg.HIDE ? (hidingInCover() ? Behaviors.COVER_HIDE : Behaviors.THREAT_HIDE) : null;
    }

    /** True while this young is lying low beside a parent in {@link Leg#HIDE} (presentation shows hiding motion instead of generic cower/idle). */
    public static boolean hidingBesideParent(YukkuriEntity child) {
        if (!(child.level() instanceof ServerLevel level) || child.family().adult() || !pickupFree(child)
                || child.isOnFire() || child.hurtTime > 0) return false;
        for (var id : child.family().caregiverIds())
            if (id != null && level.getEntity(id) instanceof YukkuriEntity parent && parent.family().carry().hidingWith(child))
                return true;
        return false;
    }

    /** True while this young is hiding beside a parent in grass/fern cover (or stands in cover itself while lying low beside her). */
    public static boolean hidingInCoverBesideParent(YukkuriEntity child) {
        if (!(child.level() instanceof ServerLevel level) || child.family().adult() || !pickupFree(child)
                || child.isOnFire() || child.hurtTime > 0) return false;
        boolean selfCover = PreyEyes.hides(level.getBlockState(child.blockPosition()), child);
        for (var id : child.family().caregiverIds())
            if (id != null && level.getEntity(id) instanceof YukkuriEntity parent) {
                var carry = parent.family().carry();
                if (carry.hidingWith(child) && (carry.hidingInCover() || selfCover)) return true;
            }
        return false;
    }

    private boolean standReached() { return walkTo != null && carrier.position().subtract(walkTo).horizontalDistance() <= .3; }

    private void tickSet() {
        if (ours().isEmpty()) { finish("set_down"); return; }
        // A hop or a lift still holds her: the set-down follows it.
        if (requestedSetDown() == null) return;
        var next = due();
        if (next == null) {
            if (dangerId != null) {
                decidedFor = dangerId;
                decidedAt = carrier.level().getGameTime();
            }
            end("set_down_refused");
            return;
        }
        if (!setLogged) {
            setLogged = true;
            GameplayLog.event(carrier, "family", "carry set down started reason={} child={}", next.getValue(), next.getKey().getUUID());
        }
        tickSetDown(next.getKey(), next.getValue());
    }

    /** The young are down: at a refuge that is no nest she stays low beside them ({@link #tickHide}); at the nest a second trip when she may, else done. */
    private void finish(String how) {
        var threat = danger();
        int trip = trips + 1;
        if (homeless && threat != null) {
            leg = Leg.HIDE;
            hideSince = carrier.level().getGameTime();
            hideLostSince = 0;
            hidePlayed = false;
            // She stops bolting to lie low: the panic the run carried ends here (its run clip would play on a still body).
            carrier.setPanicTicks(0);
            var hiddenYoung = youngWithin(HIDE_REACH);
            for (var kid : hiddenYoung) kid.setPanicTicks(0);
            long covered = hiddenYoung.stream().filter(kid -> PreyEyes.hides(carrier.level().getBlockState(kid.blockPosition()), kid)).count();
            GameplayLog.event(carrier, "family", "carry flight hide begun kind={} at={} danger={} reason={} young={} young_covered={}",
                    refugeCover ? "cover" : "open", GameplayLog.at(carrier.position()), threat.id(), how, hiddenYoung.size(), covered);
            return;
        }
        end(how);
        if (trip <= MAX_TRIPS && threat != null && !fetchableOnSecondTrip().isEmpty() && !tooClose(threat))
            decide("second_trip", threat, threat.id(), carrier.level().getGameTime(), trip);
    }

    /** The young a second trip goes for: those the ordinary retrieval would fetch too (more than four blocks from home), not one at the nest's rim. */
    private List<YukkuriEntity> fetchableOnSecondTrip() {
        return flightYoung().stream().filter(child -> purposeFor(child) == Purpose.RETRIEVE).toList();
    }

    private void breakOff(String why) { end(why); }

    /** Releases an empty-handed bound threat flight when the parent turns to protect an endangered child instead. */
    public void yieldForProtection() { if (leg != null && !carrying() && !lifting()) breakOff("protect"); }

    /** Ends a bound threat flight on a terminal death path that reaches {@code terminalKill} directly. */
    public void onTerminalDeath() {
        if (leg != null) end("dying");
    }

    private void end(String why) {
        GameplayLog.event(carrier, "family", "carry flight bound end reason={} leg={} trips={} aboard={}", why, leg, trips, ours().size());
        closeGather();
        leg = null;
        dangerId = null;
        refuge = null;
        homeless = false;
        refugeCover = false;
        rainCover = null;
        rainCoverTried = false;
        openLegs = 0;
        shieldUntil = 0;
        followYoung.clear();
        // Ordinary drives (the response to the same danger, the panic's run) take over at once.
        carrier.status().reactions().threat().resume();
    }

    /** A young she can lift right where she stands, without walking off to fetch it when a threat is already upon her. */
    private boolean inReach(YukkuriEntity child) {
        return capacityProblem(carrier, child) == null
                && (ContactGeometry.inMouthReach(carrier, child)
                || ContactGeometry.braided(carrier) && !carrier.foodOnBraid() && ContactGeometry.braidGap(carrier, child, false) <= 0);
    }

    /** The danger is upon her: within {@link #IMMEDIATE_DANGER}, and not a hunter she sees asleep (a dozing one is near, not upon her). */
    private boolean tooClose(Fix threat) {
        return threat != null && carrier.position().distanceToSqr(threat.at()) < IMMEDIATE_DANGER * IMMEDIATE_DANGER && !seenAsleep(threat);
    }

    /** True when a perceived active threat (not seen asleep) or visible awake hunter stands near {@code at}. */
    public static boolean nearThreat(YukkuriEntity carrier, Vec3 at) {
        double rangeSqr = IMMEDIATE_DANGER * IMMEDIATE_DANGER;
        var threat = carrier.status().reactions().threat().evidence();
        if (threat != null && threat.at().distanceToSqr(at) <= rangeSqr && !carrier.family().carry().seenAsleep(threat))
            return true;
        var person = carrier.person().knowsHarm() ? carrier.person().fix() : null;
        if (person != null && person.perceived() && person.at().distanceToSqr(at) <= rangeSqr) return true;
        for (var other : carrier.level().getEntitiesOfClass(YukkuriEntity.class,
                new AABB(at, at).inflate(IMMEDIATE_DANGER + 1),
                e -> e != carrier && e.isAlive() && e.profile().dangerToYukkuri() && !e.life().isSleeping())) {
            if (other.position().distanceToSqr(at) <= rangeSqr && Senses.sees(carrier, other)) return true;
        }
        return false;
    }

    /** She sees the danger lying asleep: what she perceives of a dozing hunter lowers the threat she feels from it. */
    private boolean seenAsleep(Fix threat) {
        return threat.live() instanceof YukkuriEntity hunter && hunter.life().isSleeping() && Senses.sees(carrier, hunter);
    }

    /** Young at hand to be gathered. */
    private List<YukkuriEntity> flightYoung() { return youngWithin(FLIGHT_GATHER_RANGE); }

    /** Young the parent still sees on their own feet when it leaves (the look-back and the follow call reach farther than a lift). */
    private List<YukkuriEntity> leftBehind() { return youngWithin(GATHER_RANGE); }

    private List<YukkuriEntity> youngWithin(double range) {
        return carrier.level().getEntitiesOfClass(YukkuriEntity.class, carrier.getBoundingBox().inflate(range),
                child -> dependentYoung(child) && FamilyLife.ordinaryLandFree(child) && carrier.family().careParentOf(child)
                        && carrier.distanceToSqr(child) <= range * range
                        && (!FamilyNest.atAssignedNest(child) || overrun(child, child.blockPosition())) && carrier.life().canRecognize(child));
    }

    /** An open nest with the danger standing at it is no refuge: the young are fetched out of it, and nobody is run home to it. A den keeps its own door. */
    private boolean overrun(YukkuriEntity child, BlockPos home) {
        var threat = leg != null ? danger() : carrier.status().reactions().threat().remembered();
        if (threat == null && leg == null && carrier.person().knowsHarm()) threat = carrier.person().fix();
        var den = child.habitat().shelter();
        return threat != null && (den == null || !den.holds(child)) && Vec3.atBottomCenterOf(home).distanceToSqr(threat.at()) <= 25;
    }

    /** A walking child can follow a recognised parent (up to 24 m) or an older fleeing sibling moving clear of the same threat. */
    public static YukkuriEntity flightEscort(YukkuriEntity child, Fix threat) {
        if (!dependentYoung(child)) return null;
        var level = (ServerLevel) child.level();
        var parent = level.getEntitiesOfClass(YukkuriEntity.class, child.getBoundingBox().inflate(24),
                p -> (threat == null || !p.getUUID().equals(threat.id())) && p.isAlive() && p.family().careParentOf(child)
                        && child.life().canRecognize(p)
                        && (threat == null || p.family().carry().bound() || p.fleeing()
                        || p.position().distanceToSqr(threat.at()) > child.position().distanceToSqr(threat.at())))
                .stream().min(Comparator.comparingDouble(child::distanceToSqr)).orElse(null);
        if (parent != null) return parent;
        // Without a nearby parent, smaller young run along with an older sibling heading away.
        return level.getEntitiesOfClass(YukkuriEntity.class, child.getBoundingBox().inflate(16),
                s -> s != child && (threat == null || !s.getUUID().equals(threat.id())) && s.isAlive()
                        && s.getBbWidth() > child.getBbWidth() * 1.15f && !s.family().adult()
                        && (child.family().mother() != null && child.family().mother().equals(s.family().mother())
                        || child.family().father() != null && child.family().father().equals(s.family().father()))
                        && (threat == null || s.position().distanceToSqr(threat.at()) > child.position().distanceToSqr(threat.at())))
                .stream().min(Comparator.comparingDouble(child::distanceToSqr)).orElse(null);
    }

    public boolean shelteredFrom(Fix threat) {
        if (purpose != Purpose.PROTECT || !carrying()) return false;
        var home = destination(carried());
        // Nothing hunts her: the rain drives her, and it falls beside her home as well. Only its roof is the refuge.
        return atHome(home) && (threat == null ? !WeatherReaction.rainAt(carrier, carrier.blockPosition())
                : Vec3.atBottomCenterOf(home).distanceToSqr(threat.at()) > 25);
    }

    public void reachedCover() {
        if (purpose == Purpose.PROTECT && carrying()) giveUp = "reached_cover";
    }

    /** The lift commits the carry: the purpose and its clock start when the Grab starts, so the passive tick cannot re-adopt it. */
    private void begin(Purpose intent, YukkuriEntity child) {
        purpose = intent == null ? Purpose.RETRIEVE : intent;
        since = carrier.level().getGameTime();
        liftedHungry = carrier.life().nutrition() < HungerDrive.URGENT;
        if (purpose == Purpose.ERRAND) errandSeen = since;
        walkTo = null;
        walkHome = null;
        failedHome = null;
        giveUp = null;
        var rim = purpose == Purpose.NEST_RIM ? FamilyNest.rimNest(child) : null;
        rimNest = rim == null ? null : rim.getBlockPos();
        rescueWarmTarget = purpose == Purpose.RESCUE_COLD ? warmRescueStand(child) : null;
    }

    /** This carry's own Grab ended short of the seat (a wall beside it) with the child already off the ground: the child is aboard, and the
     *  carry's own rules say where it comes down. Left without an owner it would hang there and hold the carrier still. */
    private boolean gripKept(YukkuriEntity child) {
        if (!carrier.hasPassenger(child)) return false;
        pickupCompleted(carrier, child);
        return true;
    }

    /** A failed Grab ends this pickup and releases the child to move or be picked up by another adult. */
    private Step grabOutcome(YukkuriEntity child) {
        var outcome = carrier.motor().last();
        GameplayLog.event(carrier, "family", "carry grab failed child={} outcome={} reason={}", child.getUUID(),
                outcome.label(), outcome.reason());
        return Step.FAILED;
    }

    /** Only the completed grip hands a child to the carrier. */
    public static void pickupCompleted(YukkuriEntity carrier, YukkuriEntity child) {
        var carry = carrier.family().carry();
        boolean familyLift = child.getUUID().equals(carry.lifting);
        if (!familyLift && !carrier.profile().dangerToYukkuri()) return;
        // Predator flight owns the same physical pickup until it explicitly hands the rider to finish().
        var e = entry(carrier, child.getUUID()).copy();
        if (familyLift) e.putBoolean("C", true);
        e.remove("I");
        e.remove("L");
        write(carrier, child.getUUID(), e);
        carrier.setPersistenceRequired();
        child.setPersistenceRequired();
        child.fallDistance = 0;
        if (familyLift) carry.aboard(child);
    }

    /** The rider's own side of a lift (its deciding pass): finding itself carried, it lets go of what it was doing, once per ride. */
    public void yieldToLift() {
        UUID ride = carrier.getVehicle() instanceof YukkuriEntity v && riding(v, carrier) ? v.getUUID() : null;
        if (Objects.equals(ride, yieldedTo)) return;
        yieldedTo = ride;
        if (ride == null) return;
        carrier.life().interrupt();
        carrier.family().stop();
        carrier.social().stop();
        carrier.dailyLife().stop();
        carrier.getNavigation().stop();
    }

    private void aboard(YukkuriEntity child) {
        lifting = null;
        // The purpose already started with the Grab; only a carry that lost it meanwhile begins it here.
        if (purpose == null) begin(null, child);
        // Grant the full errand-walk grace from pickup so the handoff out of land_search does not drop the child immediately.
        else if (purpose == Purpose.ERRAND) errandSeen = carrier.level().getGameTime();
        pauses.remove(child.getUUID());
        GameplayLog.event(carrier, "family", "carry pickup hold={} purpose={} child={} childStage={} seat={} nutrition={} volume={}/{} aboard={}",
                hold(carrier, child).key(), purpose, child.getUUID(), child.family().stage(), child.position(), child.life().nutrition(),
                String.format(Locale.ROOT, "%.3f", volume(child)), String.format(Locale.ROOT, "%.3f", volume(carrier)), carrier.getPassengers().size());
        // The child in its seat ends the carrier's own search or wait for it, so that beat does not hold back the lift.
        if (io.github.longshou.mcyukkuri.dialogue.NativeDialogue.isWaitFamily(carrier.reactionEvent())) carrier.cancelReaction();
        var hold = hold(carrier, child);
        boolean strained = load(carrier, child, hold, true) >= STRAIN_LOAD;
        // Only an ordinary lift is glad: a flight with the young is no time for "so happy", and effort is not a refusal.
        boolean fleeing = purpose == Purpose.PROTECT;
        boolean coldRescue = purpose == Purpose.RESCUE_COLD;
        // A flight pickup is as real a beat of this performance as the look-back (FaceRules.Tier.MEDIUM): it must show over
        // the same-tier alarm "surprise" still running underneath it, and is only noted when it actually shows.
        var pickup = !strained && !fleeing ? Facts.of("")
                : Facts.of("").band(strained ? (fleeing ? "strained_flee" : "strained") : (fleeing ? "flee" : "calm"));
        boolean shown = coldRescue ? Performances.play(carrier, "sad.pickup_under_load", Facts.of("").band("calm"))
                : !strained && !fleeing ? Performances.play(carrier, "joy.parent_lift", pickup)
                : Performances.play(carrier, "sad.pickup_under_load", pickup);
        if (fleeing && shown) carrier.beat("pickup", "");
        if (child.getUUID().equals(flightTarget)) flightTarget = null;
        if (strained) GameplayLog.event(carrier, "family", "carry strain hold={} child={} load={}", hold.key(),
                child.getUUID(), load(carrier, child, hold, true));
    }

    // ==== carrying ====

    /**
     * Per tick on the carrier (a passive clock): it only watches. A hard reason (fire, an operation, death) goes
     * through the MOTOR interrupt bridge, which lets the children go where they are; every ordinary put-down is the set-down
     * goal's Release ({@link #setDownGoal}). A hit is no hard reason: the panic it causes keeps the riders, and {@link #struck} draws.
     */
    void tick() {
        prune();
        if (leg != null && !flightRunning && carrier.level().getGameTime() - armedAt > ARM_GRACE) breakOff("not_started");
        if (lifting != null && !(carrier.motor().current() instanceof Grab) && flightUntil == 0
                && carrier.family().task() != FamilyLife.Task.SEARCH && carrier.family().task() != FamilyLife.Task.CARRY
                && !(((ServerLevel) carrier.level()).getEntity(lifting) instanceof YukkuriEntity child && gripKept(child))) lifting = null;
        var all = riders();
        if (all.isEmpty()) {
            if (purpose != null && lifting == null) { purpose = null; rescueWarmTarget = null; }
            if (lifting == null && carrier.family().task() != FamilyLife.Task.SEARCH) {
                errandAim = null;
                errandSeen = -1;
            }
            if (leg == null) giveUp = null;
            return;
        }
        long now = carrier.level().getGameTime();
        var ours = ours();
        if (purpose == null && !ours.isEmpty()) adopt(ours.get(0), now);
        String hard = !carrier.isAlive() ? "carrier_died" : carrier.isOnFire() ? "carrier_burning" : carrier.operations().active() ? "operation" : null;
        if (hard != null) { carrier.motor().interrupt(hard); return; }
        for (var child : all) {
            String childHard = !child.isAlive() ? "died" : child.operations().active() ? "operation" : null;
            if (childHard != null) child.motor().interrupt(childHard);
        }
        if (CarryPause.shouldBeginCarry(!ours.isEmpty(), purpose == Purpose.MIGRATE || purpose == Purpose.ERRAND,
                carrier.isPanicking(), carrier.profile().dangerToYukkuri(), giveUp != null,
                carrier.family().carryUrgentNeed(), carrier.life().isSleeping(), carrier.isCommandPlaying(),
                carrier.life().mealTicks() > 0, setDownDue() || setDownStillRefused())) carrier.family().beginCarry();
    }

    /** The riders this carry looks after: lifted by its own pick-up (and kept so over a reload), or found with no record at all. */
    private List<YukkuriEntity> ours() {
        var out = new ArrayList<YukkuriEntity>();
        for (var child : riders()) {
            var e = entry(carrier, child.getUUID());
            if (!e.getBoolean("P") && (!e.contains("H") || e.getBoolean("C"))) out.add(child);
        }
        return out;
    }

    /** True while this shared set-down owner holds at least one rider exclusively. */
    public boolean ownsRider() { return !ours().isEmpty(); }

    /** Drops records of bodies no longer held (released elsewhere, gone, a Grab that did not mount); the Grab still lifting keeps its own. */
    private void prune() {
        var all = carrier.carryHolds();
        if (all.isEmpty()) return;
        String lifted = carrier.motor().current() instanceof Grab grab ? grab.target().getUUID().toString() : null;
        CompoundTag next = null;
        for (var key : all.getAllKeys())
            if (!key.equals(lifted) && !carrier.hasPassengerId(UUID.fromString(key))) { if (next == null) next = all.copy(); next.remove(key); }
        if (next != null) carrier.syncComponentData(HOLDS, next);
    }

    /** A passenger found without live state (reloaded save, another pick-up such as the hat unload): carry on with the rule that applies now. */
    private void adopt(YukkuriEntity child, long now) {
        var threat = carrier.status().reactions().threat().evidence();
        var person = carrier.person().fix();
        if (threat == null && person != null && person.perceived()
                && (carrier.person().knowsHarm() || carrier.person().shunsPerceived()))
            threat = person;
        if (threat != null && !carrier.profile().dangerToYukkuri() && carrier.family().adult()
                && FamilyLife.ordinaryLandFree(carrier) && !carrier.isOnFire()) {
            purpose = Purpose.PROTECT;
            since = now;
            walkTo = null;
            walkHome = null;
            failedHome = null;
            giveUp = null;
            GameplayLog.event(carrier, "family", "carry resumed hold={} purpose=PROTECT child={} danger={}",
                    hold(carrier, child).key(), child.getUUID(), threat.id());
            bind(threat, Leg.RUN, "reload", 1);
            return;
        }
        purpose = carrier.settlement().familyMarching() ? Purpose.MIGRATE : Purpose.RETRIEVE;
        since = now;
        walkTo = null;
        walkHome = null;
        failedHome = null;
        giveUp = carrier.profile().dangerToYukkuri() ? "predator_set_down" : null;
        GameplayLog.event(carrier, "family", "carry resumed hold={} purpose={} child={}", hold(carrier, child).key(), purpose, child.getUUID());
        if (purpose == Purpose.RETRIEVE && !carrier.profile().dangerToYukkuri()
                && CarryPause.shouldBeginCarry(true, false, carrier.isPanicking(), false, giveUp != null,
                carrier.family().carryUrgentNeed(), carrier.life().isSleeping(), carrier.isCommandPlaying(),
                carrier.life().mealTicks() > 0, setDownDue() || setDownStillRefused())) carrier.family().beginCarry();
    }

    /** Ordinary reasons that end the whole carry: the carrier's own state, or the shared destination rule. */
    private String carrierReason(long now) {
        var life = carrier.life();
        if (purpose == Purpose.MIGRATE) {
            if (carrier.settlement().atMigrationReleaseGround()) return "arrived_destination";
            if (now - since >= MARCH_CARRY_TICKS) return "timeout";
            if (!carrier.settlement().familyMarching()) return "migration_ended";
        }
        if (purpose == Purpose.ERRAND) {
            if (errandDestination(carrier) != null) errandSeen = now;
            else if (errandSeen < 0 || now - errandSeen > 40) return "errand_ended";
        }
        if (life.isSleeping() || life.goingToSleep() && !carrier.isPassenger()) return "carrier_sleeping";
        if (carrier.mind().nonYukkuri()) return "carrier_broken";
        if (purpose != Purpose.MIGRATE && life.mealTicks() > 0 && mouthBusy()) return "carrier_eating";
        boolean need = CarryPause.carrierNeedDue(
                purpose == Purpose.RESCUE_COLD, liftedHungry, life.nutrition(), life.energy(),
                carrier.life().temperature().exposureShare(), life.hasUrgentNeedBesidesFood(),
                carrier.settlement().marchTiredOnly(), HungerDrive.URGENT, HungerDrive.STARVING);
        if (need) return "carrier_need";
        if (now - since > MAX_CARRY_TICKS) return "timeout";
        if (giveUp != null) return giveUp;
        return null;
    }

    /** Ordinary reasons that end the ride of one child only, its own home or cushion reached among them. */
    private String childReason(YukkuriEntity child, long now) {
        var hold = hold(carrier, child);
        var problem = holdProblem(carrier, child, hold, true);
        if (problem != null) return problem;
        // A brim seat is fixed to the carrier's own hat and follows its route: a wall beside it is a clip, not a reason to let go.
        if (now % 5 == 0 && hold != Hold.BRIM && seat(carrier, child) == null) return "seat_blocked";
        if (child.life().nutrition() < 30 && carrier.family().feeding().hasCarriedOpportunity(child)) return "feeding";
        if (purpose == Purpose.RETRIEVE && atHome(destination(child))) return "arrived_home";
        if (purpose == Purpose.RESCUE_COLD && rescueArrived(child))
            return "rescued_warm";
        if (purpose == Purpose.RETRIEVE && failedDestination(child)) return "home_unreachable";
        if (purpose == Purpose.PROTECT && (leg == Leg.SET || shelteredFrom(leg != null ? danger() : carrier.status().reactions().threat().evidence()))) return "reached_nest";
        if (purpose == Purpose.NEST_RIM) return "nest_rim_to_cushion";
        return null;
    }

    /** True when the carried child's last Release failed and nothing about its host, home or surrounding ground has changed. */
    private boolean setDownStillRefused() {
        return settingDown != null && !ours().isEmpty()
                && ours().stream().anyMatch(child -> settingDown.child() == child)
                && !settingDown.changed(carrier, setDownHost(), setDownHome(settingDown.child()));
    }

    /** The next child to set down and why (the one being set down first), or null: a pure read of the carry's state. */
    private Map.Entry<YukkuriEntity, String> due() {
        var next = requestedSetDown();
        if (next != null && settingDown != null && settingDown.child() == next.getKey()
                && !settingDown.changed(carrier, setDownHost(), setDownHome(next.getKey()))) return null;
        return next;
    }

    private Map.Entry<YukkuriEntity, String> requestedSetDown() {
        // A running jump or airborne predator flight holds the child: wait for landing before lowering it.
        if (carrier.motorAction().equals(Hop.ID) || carrier.predatorFlying()) return null;
        var all = ours();
        if (all.isEmpty() || lifting != null || carrier.isPassenger() && giveUp == null) return null;
        // A reloaded fallback may still be perched on the refused aerie, with its flight flag cleared.
        if (carrier.profile().dangerToYukkuri() && carrier.predator().needsSetDownFlight()) return null;
        // Brim young come down nearest the brim edge first, so each walks to the braid past free spots only.
        all.sort(Comparator.comparingDouble(child -> hold(carrier, child) == Hold.BRIM && brimSeat(carrier, child) != null
                ? edge().distance(brimPoint(carrier, child, 0)) : 0));
        if (settingDown != null && carrier.motor().current() == settingDown) return Map.entry(settingDown.child(), settingWhy);
        // A set-down already under way (resumed after a reload or a stopped goal) is finished first.
        for (var child : all) if (entry(carrier, child.getUUID()).contains("D"))
            return Map.entry(child, settingDown != null && settingDown.child() == child ? settingWhy : "release");
        long now = carrier.level().getGameTime();
        String why = carrierReason(now);
        if (why != null) return Map.entry(all.get(0), why);
        for (var child : all) { String childWhy = childReason(child, now); if (childWhy != null) return Map.entry(child, childWhy); }
        return null;
    }

    /** The family goal must yield to its own ordinary put-down goal when this reason becomes due. */
    public boolean setDownDue() { return due() != null; }

    /** An ended carry whose hull placement failed still needs the carrier to reach dry ground. */
    public YukkuriEntity childForShore() {
        var all = ours();
        return carrier.isPassenger() && giveUp != null && !all.isEmpty() && !setDownDue() ? all.getFirst() : null;
    }

    /** Next physical operation for a transfer. The live hold is the only progress record.
     * A head rider must first be lifted down. A loaded carrier moves to a supported cabin before lowering. */
    public Action transfer(SurfaceHost source, Release release) {
        var child = release.child();
        if (child.getVehicle() != carrier || hold(carrier, child) == Hold.HEAD && release.host() != null)
            return pickup(child, source);
        var destination = release.host();
        if (destination != null && !destination.settled(carrier) && !destination.places(child, 1).isEmpty())
            return HostMove.board(carrier, destination);
        return release;
    }

    /** A passenger keeps her support. A ground carrier can walk to a different feasible stand first.
     * Without a correction the driver receives the actual Grab and records its refusal once. */
    public Action pickup(YukkuriEntity child, SurfaceHost source) {
        return new Grab(child, source).grip(carrier).action();
    }

    /** A Release of hers failed ({@link Release#changed} keeps its gate); the next handoff of that child inherits it. */
    public void releaseFailed(Release release) { failedRelease = release; }

    /** An ended intent hands its real passenger to the existing set-down goal, never to a forced drop, together with the last
     *  failed Release of that child: its unchanged-world gate holds under the new owner. */
    public void finish(YukkuriEntity child, String why) {
        var e = entry(carrier, child.getUUID()).copy();
        e.putBoolean("C", true);
        write(carrier, child.getUUID(), e);
        if (purpose == null) adopt(child, carrier.level().getGameTime());
        giveUp = why;
        if (failedRelease != null && failedRelease.child() == child
                && (carrier.getVehicle() instanceof SurfaceHost || failedRelease.allowsBesideFallback())) {
            settingDown = failedRelease;
            settingWhy = why;
            settingNeedCause = null;
        } else if (failedRelease != null && failedRelease.child() == child) {
            failedRelease = null;
        }
    }

    /** The set-down goal (priority 2, above daily life): whenever the carry has an ordinary reason, it runs the shared Release. */
    public Goal setDownGoal() {
        return new Goal() {
            private Map.Entry<YukkuriEntity, String> admitted;
            private boolean finishingSleep;
            { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
            private boolean needsMouthFreeForFood() {
                return carrier.life().nutrition() < HungerDrive.URGENT
                        && !ours().isEmpty()
                        && Stow.freeMouth(carrier, "hunger") != null;
            }
            @Override public boolean canUse() {
                admitted = due();
                return admitted != null || needsMouthFreeForFood();
            }
            private boolean dangerEndedSleep() {
                return carrier.isPanicking() || carrier.status().reactions().threat().evidence() != null
                        || carrier.status().reactions().weather().running()
                        || carrier.isInWaterOrBubble() || carrier.isOnFire();
            }
            @Override public boolean canContinueToUse() {
                if (finishingSleep && dangerEndedSleep()) return false;
                if (due() != null || needsMouthFreeForFood()) return true;
                return finishingSleep && carrying() && !(settingDown != null && carrier.motor().current() != settingDown
                        && !settingDown.changed(carrier, setDownHost(), setDownHome(settingDown.child())));
            }
            @Override public boolean requiresUpdateEveryTick() { return true; }
            @Override public void start() {
                setting = true;
                finishingSleep = admitted != null && "carrier_sleeping".equals(admitted.getValue());
                if (admitted != null)
                    GameplayLog.event(carrier, "family", "carry set down started reason={} child={}", admitted.getValue(), admitted.getKey().getUUID());
            }
            @Override public void tick() {
                var next = due();
                if (next != null) { tickSetDown(next.getKey(), next.getValue()); return; }
                if (needsMouthFreeForFood() && carrier.motor().current() == null) {
                    var stow = Stow.freeMouth(carrier, "hunger");
                    if (stow != null) carrier.motor().run(owner, stow);
                    return;
                }
                if (finishingSleep && carrying()) tickSetDown(ours().getFirst(), "carrier_sleeping");
            }
            @Override public void stop() {
                if (carrier.motor().current() instanceof Release || carrier.motor().current() instanceof Walk) carrier.motor().cancel(owner, "set_down_stopped");
                setting = false;
                finishingSleep = false;
            }
        };
    }

    /** Release owns placement, approach and lowering. A failed action is reported, never rerun unchanged or forced. */
    private void tickSetDown(YukkuriEntity child, String reason) {
        if (falling()) return;
        var motor = carrier.motor();
        if (motor.current() != null) return;
        var home = setDownHome(child);
        var host = setDownHost();
        if (settingDown != null && settingDown.child() == child && !settingDown.changed(carrier, host, home)) return;
        settingDown = host != null ? new Release(child, host)
                : carrier.profile().dangerToYukkuri() ? Release.atNest(child, home)
                : Release.atNest(child, home).withBesideFallback();
        settingWhy = reason;
        boolean excludeFood = liftedHungry && carrier.life().nutrition() >= HungerDrive.STARVING;
        settingNeedCause = "carrier_need".equals(reason) ? carrier.life().urgentCarryNeedCause(excludeFood) : null;
        motor.run(owner, settingDown);
    }

    /** The hull she rides, which a set-down while aboard puts the child on; null on the ground. */
    private SurfaceHost setDownHost() { return carrier.getVehicle() instanceof SurfaceHost host ? host : null; }

    /** The surface a set-down asks for belongs to the request, never to the hold or the reason: the rim child's nest, the child's
     *  home while the carrier stands at it, else the ground beside her; on her own hull,
     *  the hull. */
    private BlockPos setDownHome(YukkuriEntity child) {
        if (carrier.getVehicle() instanceof SurfaceHost) return null;
        if (carrier.profile().dangerToYukkuri() && giveUp != null) return null;
        if (purpose == Purpose.NEST_RIM) return rimNest;
        if (purpose == Purpose.MIGRATE || purpose == Purpose.ERRAND) return null;
        var home = destination(child);
        return atHome(home) ? home : null;
    }

    private boolean rescueArrived(YukkuriEntity child) {
        var warm = destination(child);
        boolean warmHere = !carrier.life().temperature().cold();
        return warmHere && (Sky.bodyCovered(carrier) || warm != null && carrier.distanceToSqr(Vec3.atBottomCenterOf(warm)) <= 1.5 * 1.5)
                || warm != null && carrier.distanceToSqr(Vec3.atBottomCenterOf(warm)) <= 1.0;
    }

    private boolean atHome(BlockPos home) {
        return home != null && carrier.distanceToSqr(Vec3.atBottomCenterOf(home)) <= HOME_REACH * HOME_REACH;
    }

    /**
     * Before the retrieval leaves, it lifts every nearby dependent the live holds can still carry (each Grab picks its hold, a
     * failed lift leaves that one for a later trip); then it walks home with the children on the shared Walk, and the set-down
     * goal puts them down on arrival. False once the walk is over.
     */
    boolean tickHome(int taskTicks) {
        var child = carried();
        if (child == null || giveUp != null) return false;
        if (purpose == Purpose.NEST_RIM) return true;
        if (purpose == Purpose.ERRAND) return errandDestination(carrier) != null;
        if (failedHome != null) {
            // The set-down goal finishes the riders for the blocked destination before the next leg.
            if (ours().stream().anyMatch(this::failedDestination)) return false;
            failedHome = null;
        }
        var more = purpose != Purpose.PROTECT && (lifting != null || walkTo == null && taskTicks < GATHER_TICKS) ? dependent() : null;
        // The dependent this retrieval goes for next stops its own walking and waits for the lift ({@link #awaitsCarrier}).
        if (more != null && !more.getUUID().equals(gathering)) SurfaceApproach.stopWalking(more);
        gathering = more == null ? null : more.getUUID();
        if (more != null) {
            tickPickup(more, null);
            return true;
        }
        if (purpose == Purpose.RESCUE_COLD && rescueArrived(child)) return true;
        var home = destination(child);
        if (home == null) { giveUp = "no_home"; return false; }
        if (atHome(home)) return true;
        return walkHome(home, taskTicks);
    }

    /** The dependent under this carrier's Grab, else the nearest within reach that the retrieval would lift now and the live holds can carry. */
    private YukkuriEntity dependent() {
        var level = (ServerLevel) carrier.level();
        if (lifting != null) {
            if (level.getEntity(lifting) instanceof YukkuriEntity lifted) return lifted;
            lifting = null;
        }
        if (purpose == Purpose.RESCUE_COLD) return null;
        return level.getEntitiesOfClass(YukkuriEntity.class, carrier.getBoundingBox().inflate(GATHER_RANGE),
                kid -> kid != carrier && carrier.family().careParentOf(kid) && purposeFor(kid) == purpose && capable(kid) && carrier.life().canRecognize(kid))
                .stream().min(Comparator.comparingDouble(carrier::distanceToSqr)).orElse(null);
    }

    /** Mid-fall off a ledge (feet on nothing, not afloat, not riding): a Walk is planned from solid ground only and a set-down judges
     *  the air under her as no room, and either refusal is kept until the world changes, which the landing does not. The carry waits
     *  for the landing before it plans or lets go. */
    private boolean falling() {
        return !carrier.onGround() && !carrier.isPassenger() && !carrier.isInLiquid() && !carrier.onClimbable();
    }

    /** A physical stand can disappear while a child is aboard; a refused or blocked Walk ends the trip. */
    private boolean walkHome(BlockPos home, int taskTicks) { return walkHome(home, taskTicks, 1); }

    private boolean walkHome(BlockPos home, int taskTicks, double speed) {
        if (falling()) return true;
        var motor = carrier.motor();
        if (motor.current() instanceof Walk && motor.owner() == owner) return true;
        if (home.equals(walkHome) && taskTicks % 10 != 1) return true;
        walkHome = home;
        walkTo = carrier.life().homeApproach(home);
        if (walkTo == null) {
            homeWalkFailed(Reason.NO_PATH, "no_supported_approach", true);
            return false;
        }
        if (motor.run(owner, Walk.stand(walkTo, speed, 0))) return true;
        if (!(motor.refusal() instanceof Outcome.Blocked blocked)) return true;
        homeWalkFailed(blocked.reason(), blocked.detail(), blocked.reason() == Reason.NO_PATH);
        return false;
    }

    private void homeWalkFailed(Reason reason, String detail, boolean routeMissing) {
        if (purpose == Purpose.RETRIEVE)
            failedHome = new FailedHome(carrier, walkHome, walkTo, routeMissing);
        else giveUp = "home_unreachable";
        GameplayLog.event(carrier, "family", "carry home walk blocked home={} stand={} reason={} detail={}",
                walkHome, walkTo, reason, detail);
    }

    private boolean failedDestination(YukkuriEntity child) {
        return failedHome != null && failedHome.home.equals(destination(child));
    }

    /** Where this child would be let go, with its carrier facing the given yaw. */
    public static Vec3 letGoPoint(YukkuriView carrier, YukkuriView child, float yaw) {
        var e = entry(carrier, child.getUUID());
        if (e.contains("NX")) return nestSpot(carrier, child);
        if (e.getBoolean("HeadTo")) return headWorld(carrier, new Vec3(e.getFloat("DX"), e.getFloat("DY"), e.getFloat("DZ")), 1);
        if (e.contains("DX")) return carryHost(carrier, child).frame().toWorld(new Vec3(e.getFloat("DX"), e.getFloat("DY"), e.getFloat("DZ")));
        return world(carrier, 1, ground(carrier, child, hold(carrier, child)), yaw);
    }
    public static Vec3 letGoPoint(YukkuriEntity carrier, YukkuriEntity child) {
        return letGoPoint(carrier, child, carrier.bodyYaw());
    }

    /** Natural ground endpoint relative to the carrier, independent of a selected nest cushion. */
    public static Vec3 groundPoint(YukkuriView carrier, YukkuriView child, float yaw) {
        return world(carrier, 1, ground(carrier, child, hold(carrier, child)), yaw);
    }

    /** Whether a mouth child finds its place as the passenger update gives it ({@link #seat}: its raw seat — a stopped lowering's
     *  retained offset, else the mouth seat — or that pulled toward her middle) with the carrier standing at {@code stand} turned to
     *  {@code yaw}: Release's turn sweep tests the same seat. */
    public static boolean mouthSeatable(YukkuriEntity carrier, YukkuriEntity child, Vec3 stand, float yaw) {
        var raw = rawSeat(carrier, child, 1, yaw).add(stand.subtract(carrier.position()));
        for (double t : SEAT_PULL)
            if (clear(carrier, child, new Vec3(Mth.lerp(t, raw.x, stand.x), raw.y, Mth.lerp(t, raw.z, stand.z)))) return true;
        return false;
    }

    /** Release starts lowering from the hold to the ground; a braid-tip hold already there opens over its clip markers. */
    public static void lower(YukkuriEntity carrier, YukkuriEntity child) { lower(carrier, child, null); }
    public static void lower(YukkuriEntity carrier, YukkuriEntity child, SeatTarget destination) {
        var e = entry(carrier, child.getUUID());
        if (e.contains("D") && destination == null) return;
        var brim = brimLocal(carrier, child);
        var next = e.copy();
        int ticks;
        if (destination == null && holdOf(e) == Hold.BRIM) {
            // It walks from its spot to the brim edge, steps onto the braid's tuft there and rides the lowering clip to the ground.
            var at = letGoPoint(carrier, child);
            next.putDouble("NX", at.x); next.putDouble("NY", at.y); next.putDouble("NZ", at.z);
            next.putString("LC", BRIM_LOWER);
            next.putInt("W", brimWalk(carrier, child));
            ticks = lowerStart(next) + ClipMarkers.of(BRIM_LOWER).length();
        } else if (destination != null || holdOf(e).reach() == Reach.BRAID) {
            var from = modelAt(carrier, carrier.bodyYaw(), child.position());
            if (destination != null) {
                next.putInt("S", destination.host().entity().getId());
                next.putFloat("DX", (float) destination.local().x); next.putFloat("DY", (float) destination.local().y); next.putFloat("DZ", (float) destination.local().z);
                next.putBoolean("HeadTo", destination.kind() == SeatTarget.Kind.HEAD);
            } else {
                var at = letGoPoint(carrier, child);
                next.putDouble("NX", at.x); next.putDouble("NY", at.y); next.putDouble("NZ", at.z);
            }
            next.putFloat("LX", (float) from.x); next.putFloat("LY", (float) from.y); next.putFloat("LZ", (float) from.z);
            String clip = destination != null ? destination.kind() == SeatTarget.Kind.HEAD ? "braid_head_set" : BraidFetch.HOLD
                    : holdOf(e) == Hold.HEAD ? "braid_head_take" : Grab.BRAID_LIFT;
            next.putString("LC", clip);
            next.putByte("FromHold", (byte) holdOf(e).ordinal());
            next.putByte("H", (byte) Hold.BRAID.ordinal());
            ticks = BraidFetch.marker(clip, "place") - BraidFetch.marker(clip, "lift_start") + BraidFetch.marker(BraidFetch.SETTLE, "release");
        } else if (holdOf(e) != Hold.MOUTH) {
            ticks = lowerTicks();
        } else if (multi(carrier)) {
            // Reimu: the baby slides out to her lips by her release clip's release marker and is on the ground by its closed marker;
            // Release holds the beat to the clip's end.
            ticks = ClipMarkers.of(MOUTH_RELEASE).ticks("closed", 26);
        } else {
            ticks = CarryGeometry.motionTicks(child.position().distanceTo(letGoPoint(carrier, child)), BodyAbility.of(carrier).walkSpeed());
        }
        next.putLong("D", carrier.level().getGameTime());
        next.putInt("N", ticks);
        write(carrier, child.getUUID(), next);
        GameplayLog.event(carrier, "family", "carry lowering hold={} child={} from={} ticks={}{} clip={}", holdOf(e).key(), child.getUUID(),
                GameplayLog.at(child.position()), ticks, brim, next.getString("LC"));
    }
    public static String lowerClip(YukkuriView carrier, YukkuriView child) { return entry(carrier, child.getUUID()).getString("LC"); }

    private static Vec3 transferPoint(YukkuriView carrier, YukkuriView child, CompoundTag e, Vec3 destination, double tick, float partial) {
        return transferPoint(carrier, child, e, destination, tick, partial, yaw(carrier, partial));
    }
    private static Vec3 transferPoint(YukkuriView carrier, YukkuriView child, CompoundTag e, Vec3 destination, double tick, float partial, float facing) {
        var from = new Vec(e.getFloat("LX"), e.getFloat("LY"), e.getFloat("LZ"));
        var to = vector(modelAt(carrier, facing, destination));
        var root = ContactGeometry.braidRootModel(e.getBoolean("L"));
        String clip = e.getString("LC");
        double childHeight = child.getBbHeight() * 16 / size(carrier);
        double bodyTop = Math.max(CarryGeometry.BODY_HIGH.y(), carrier.getBbHeight() * 16 / size(carrier));
        boolean fromHead = "braid_head_take".equals(clip)
                || e.contains("FromHold") && e.getByte("FromHold") == Hold.HEAD.ordinal();
        double height = CarryGeometry.transferHeight(from.y(), to.y(), childHeight, fromHead, bodyTop);
        int start = BraidFetch.marker(clip, "lift_start");
        var at = CarryGeometry.transfer(from, to, new Vec(root.x, root.y, root.z), CarryGeometry.BODY_LOW, CarryGeometry.BODY_HIGH,
                headwearRadius(child) * 16 / size(carrier) + .3, height, tick,
                BraidFetch.marker(clip, "lift_end") - start, BraidFetch.marker(clip, "over_end") - start, BraidFetch.marker(clip, "place") - start);
        return world(carrier, partial, new Vector3f((float) at.x(), (float) at.y(), (float) at.z()), facing);
    }
    /** Release's check of a head young's lowering from {@code stand} turned to {@code yaw} onto {@code endpoint}: the route the lowering
     *  itself takes ({@link #transferPoint}), clear of her body and of blocks. */
    public static boolean clearHeadLowering(YukkuriEntity carrier, YukkuriEntity child, Vec3 stand, float yaw, Vec3 endpoint) {
        var shift = stand.subtract(carrier.position());
        var e = trialLowering(carrier, child, "braid_head_take");
        var body = carrier.getBoundingBox().move(shift);
        int ticks = BraidFetch.marker("braid_head_take", "place") - BraidFetch.marker("braid_head_take", "lift_start");
        for (int i = 1; i <= WAY_SAMPLES; i++) {
            var at = transferPoint(carrier, child, e, endpoint.subtract(shift), ticks * i / (double) WAY_SAMPLES, 1, yaw).add(shift);
            var box = child.getDimensions(child.getPose()).makeBoundingBox(at);
            if (box.intersects(body) || child.level().getBlockCollisions(child, box).iterator().hasNext()) return false;
        }
        return true;
    }
    /** A trial lowering record of {@code clip} from where the child is now. */
    private static CompoundTag trialLowering(YukkuriEntity carrier, YukkuriEntity child, String clip) {
        var e = new CompoundTag();
        var from = modelAt(carrier, carrier.bodyYaw(), child.position());
        e.putFloat("LX", from.x); e.putFloat("LY", from.y); e.putFloat("LZ", from.z);
        e.putBoolean("L", braidLean(carrier, child));
        e.putString("LC", clip);
        if (hasHoldRecord(carrier, child)) e.putByte("FromHold", (byte) hold(carrier, child).ordinal());
        return e;
    }
    public static boolean transferClear(YukkuriEntity carrier, YukkuriEntity child, SeatTarget target, float facing) {
        String clip = target.kind() == SeatTarget.Kind.HEAD ? "braid_head_set" : BraidFetch.HOLD;
        var e = trialLowering(carrier, child, clip);
        int ticks = BraidFetch.marker(clip, "place") - BraidFetch.marker(clip, "lift_start");
        var previous = child.position();
        for (int tick = 0; tick <= ticks; tick++) {
            var at = transferPoint(carrier, child, e, target.world(), tick, 1, facing);
            var box = child.getDimensions(child.getPose()).makeBoundingBox(at);
            var grip = at.add(0, scruffHeight(child), 0);
            if (!CarryGeometry.clearsBody(vector(modelAt(carrier, facing, at)), child.getBbWidth() * 8 / size(carrier),
                    child.getBbHeight() * 16 / size(carrier))
                    || child.level().getBlockCollisions(child, box.expandTowards(previous.subtract(at))).iterator().hasNext()
                    || transferGap(carrier, grip, facing) > 0) return false;
            previous = at;
        }
        return true;
    }
    /** The actual braid-side roots at this yaw, without turning a hypothetical root toward the destination. */
    public static double transferGap(YukkuriEntity carrier, Vec3 grip, float facing) {
        var point = modelAt(carrier, facing, grip);
        var at = new Vec3(point.x, point.y, point.z);
        return (Math.min(at.distanceTo(ContactGeometry.braidRootModel(false)), at.distanceTo(ContactGeometry.braidRootModel(true)))
                - ContactGeometry.braidLength()) * size(carrier) / 16;
    }
    /** Presentation observes actual arrival before the authored opening beat. */
    public static float braidShare(YukkuriView carrier, YukkuriView child, float partial) {
        var e = entry(carrier, child.getUUID());
        if (!e.contains("D")) return 1;
        if (!e.contains("LC")) return 1 - ease(Math.max(0, lowering(carrier, child, partial)));
        if (child.position().distanceTo(letGoPoint(carrier, child, yaw(carrier, partial))) > .02) return 1;
        int place = BraidFetch.marker(e.getString("LC"), "place") - BraidFetch.marker(e.getString("LC"), "lift_start");
        return 1 - ease((carrier.level().getGameTime() - e.getLong("D") + partial - place) / BraidFetch.marker(BraidFetch.SETTLE, "release"));
    }

    /** Keep the child at its actual height and carrier-relative offset when lowering has no destination left. */
    public static void stopLowering(YukkuriEntity carrier, YukkuriEntity child) {
        var e = entry(carrier, child.getUUID());
        if (!e.contains("D")) return;
        var next = e.copy();
        var at = modelAt(carrier, carrier.bodyYaw(), child.position());
        next.putFloat("LX", at.x); next.putFloat("LY", at.y); next.putFloat("LZ", at.z);
        if (holdOf(e) == Hold.BRIM) next.putByte("H", (byte) Hold.BRAID.ordinal());
        // A brim or head child stopped on the braid is a braid-tip child now: its let-go point is the braid's own set-down, not its
        // old spot on the brim or the head.
        if (holdOf(next) == Hold.BRAID) {
            var rest = braidRest(carrier, child);
            next.putFloat("X", rest.x); next.putFloat("Z", rest.z);
        }
        next.remove("D"); next.remove("T"); next.remove("LV"); next.remove("FromHold");
        next.remove("RY");
        next.remove("DX"); next.remove("DY"); next.remove("DZ");
        next.remove("LC"); next.remove("HeadTo"); next.remove("NX"); next.remove("NY"); next.remove("NZ");
        write(carrier, child.getUUID(), next);
        GameplayLog.event(carrier, "family", "carry lowering stopped child={} at={}", child.getUUID(), child.position());
    }

    /** Every dismount from a carrier ends here (the Release action, the interrupt bridge, an ended intent): the record goes at once. */
    public static void released(YukkuriEntity carrier, YukkuriEntity child, String cause) { carrier.family().carry().letGone(child, cause); }

    // ==== struck and load ====
    /** Most tilt (degrees, pitch plus roll) a carried body leans within. */
    public static final float HOLD_TILT = 12;

    /** The young on her head lose their hold and fall with {@code velocity}: a real dismount, then the normal escape or rescue. */
    public static void shedHead(YukkuriEntity carrier, Vec3 velocity, String cause) {
        for (var child : carrier.family().carry().riders()) {
            if (hold(carrier, child) != Hold.HEAD) continue;
            released(carrier, child, cause);
            Motor.dismount(child, child.position(), velocity, cause);
            CompanionMemory.changedCompany(child, false, carrier);
            GameplayLog.event(carrier, "family", "head rider shed child={} cause={} velocity={}", child.getUUID(), cause, GameplayLog.at(velocity));
        }
    }

    public static void gripped(YukkuriEntity carrier, YukkuriEntity child, String rejected, int travelTicks) {
        CompanionMemory.changedCompany(child, false);
        var choices = carrier.family().carry().holdChoices;
        choices.keySet().removeIf(id -> !carrier.hasPassengerId(id));
        choices.put(child.getUUID(), rejected);
        GameplayLog.event(carrier, "family", "carry grip child={} uuid={} travelTicks={} {}", child.getId(), child.getUUID(), travelTicks,
                carryReadout(carrier, child, letGoPoint(carrier, child), rejected));
    }

    private static String carryReadout(YukkuriEntity carrier, YukkuriEntity child, Vec3 endpoint, String rejected) {
        double yaw = Math.toRadians(carrier.bodyYaw()), dx = endpoint.x - carrier.getX(), dz = endpoint.z - carrier.getZ();
        return String.format(Locale.ROOT, "hold=%s parent=(%.3f,%.3f,%.3f) yaw=%.2f entityYaw=%.2f endpoint=(%.3f,%.3f,%.3f) forward=%.3f right=%.3f rejected=%s%s",
                hold(carrier, child).key(), carrier.getX(), carrier.getY(), carrier.getZ(), carrier.bodyYaw(), carrier.getYRot(),
                endpoint.x, endpoint.y, endpoint.z, -dx * Math.sin(yaw) + dz * Math.cos(yaw), -dx * Math.cos(yaw) - dz * Math.sin(yaw), rejected,
                brimLocal(carrier, child));
    }

    private static String brimLocal(YukkuriEntity carrier, YukkuriEntity child) {
        if (hold(carrier, child) != Hold.BRIM) return "";
        var seat = brimSeat(carrier, child);
        return seat == null ? "" : String.format(Locale.ROOT, " brimLocal=(%.3f,%.3f,%.3f)", seat[0], seat[1], seat[2]);
    }

    /** The bookkeeping of one let-go: the hold record, the re-lift pause, the log, and the end of the carry when it was the last. */
    private void letGone(YukkuriEntity child, String cause) {
        var hold = hold(carrier, child);
        String readout = carryReadout(carrier, child, child.position(), holdChoices.remove(child.getUUID()));
        if (hold == Hold.BRAID) {
            float chosenYaw = entry(carrier, child.getUUID()).getFloat("Y"), delta = Mth.wrapDegrees(carrier.bodyYaw() - chosenYaw);
            readout += Math.abs(delta) > 1 ? String.format(Locale.ROOT, " turned=true chosenYaw=%.2f yawDelta=%.2f", chosenYaw, delta) : " turned=false";
        }
        write(carrier, child.getUUID(), null);
        boolean ours = settingDown != null && settingDown.child() == child;
        String reason = ours ? settingWhy : cause;
        String needCause = ours ? settingNeedCause : null;
        if (ours) { settingDown = null; settingWhy = null; settingNeedCause = null; }
        if (failedRelease != null && failedRelease.child() == child) failedRelease = null;
        if (child.getUUID().equals(lifting)) lifting = null;
        child.fallDistance = 0;
        long now = carrier.level().getGameTime();
        var failed = reason.equals("home_unreachable") && failedDestination(child) ? failedHome : null;
        long settleUntil = now + (reason.equals("feeding") ? FEED_HOLD_TICKS : HOLD_TICKS);
        var home = destination(child);
        var lasting = failed != null ? null : new CarryPause(
                settleUntil, reason, needCause,
                child.getX(), child.getY(), child.getZ(),
                carrier.getX(), carrier.getY(), carrier.getZ(),
                home != null, home == null ? 0 : home.getX(), home == null ? 0 : home.getY(), home == null ? 0 : home.getZ());
        pauses.put(child.getUUID(), new Pause(settleUntil, reason, null, failed, lasting));
        GameplayLog.event(carrier, "family", "carry put down reason={} hold={} cause={} purpose={} child={} at={} carriedTicks={} nutrition={} remaining={} nest={} {}",
                reason, hold.key(), cause, purpose, child.getUUID(), GameplayLog.at(child.position()), now - since, child.life().nutrition(),
                carrier.getPassengers().size(), FamilyNest.bedOccupancy(child, child.family().carryHome()), readout);
        if (!carrying()) {
            purpose = null;
            giveUp = null;
            gathering = null;
            if (carrier.motor().current() instanceof Walk && carrier.motor().owner() == owner) carrier.motor().cancel(owner, "carry_ended");
            carrier.family().endCarry();
        }
    }

    /**
     * One accepted hit on this carrying parent (project design, user 2026-11-04): one draw, at most one young shaken loose. The
     * chance is the hit's share of her max health, scaled down by her self-control; the last one aboard goes through the shared
     * Release where it hangs and falls to its real support. Command and other interruptions keep their own meaning.
     */
    public void struck(float loss) {
        // A blow reopens the choice: the next response to the danger decides again with what she now fears.
        decidedAt = Long.MIN_VALUE / 2;
        var all = ours();
        if (all.isEmpty()) return;
        int control = carrier.life().personality().selfControl();
        float chance = Math.clamp(loss / carrier.getMaxHealth(), 0, 1) * (1 - control / 100f), roll = carrier.getRandom().nextFloat();
        var child = all.get(all.size() - 1);
        boolean dropped = roll < chance && Release.releaseAtSupport(carrier, child, "hit");
        GameplayLog.event(carrier, "family", "carry hit drop chance={} roll={} loss={} selfControl={} dropped={} child={} hold={} aboard={}",
                chance, roll, loss, control, dropped, child.getUUID(), hold(carrier, child).key(), all.size());
    }

    /** The hold record with the family save, so a reload keeps every child in its hold. */
    CompoundTag save() { return carrier.carryHolds().copy(); }
    /** Restore the attached seats without resuming an old lift or an uncommitted lowering. */
    void load(CompoundTag tag) {
        var all = tag.copy();
        for (var key : all.getAllKeys()) {
            var hold = all.getCompound(key);
            for (String transientKey : List.of("I", "S", "SO", "T", "U", "W", "BH", "PX", "PY", "PZ", "EX", "EY", "EZ"))
                hold.remove(transientKey);
            if (hold.contains("D")) {
                if (hold.contains("FromHold")) hold.putByte("H", hold.getByte("FromHold"));
                else if (hold.getString("LC").equals("braid_head_take")) hold.putByte("H", (byte) Hold.HEAD.ordinal());
                for (String transientKey : List.of("D", "N", "FromHold", "LC", "LX", "LY", "LZ", "DX", "DY", "DZ", "NX", "NY", "NZ", "HeadTo", "LV"))
                    hold.remove(transientKey);
            }
        }
        carrier.syncComponentData(HOLDS, all);
    }

    String describe() {
        var all = riders();
        if (!all.isEmpty()) {
            var next = due();
            var ids = new StringBuilder();
            for (var child : all) ids.append(ids.length() == 0 ? "" : ",").append(child.getUUID()).append('/').append(hold(carrier, child).key());
            return "carrying count=" + all.size() + " children=" + ids + " purpose=" + purpose + " ticks="
                    + (carrier.level().getGameTime() - since) + " landed=" + carrier.settlement().migrationLanded()
                    + (next == null ? "" : " due=" + next.getValue() + "/" + next.getKey().getUUID())
                    + (settingDown == null ? "" : " setting_down=" + settingDown.child().getUUID() + "(" + settingWhy + ")");
        }
        if (carrier.getVehicle() instanceof YukkuriEntity parent && riding(parent, carrier))
            return "carried_by=" + parent.getUUID() + " hold=" + hold(parent, carrier).key();
        return "none pauses=" + pauses.size();
    }
}
