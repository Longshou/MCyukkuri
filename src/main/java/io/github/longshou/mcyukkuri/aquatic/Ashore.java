package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.Fetch;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.family.ShoreCare;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.EscapeWater;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MouthGates;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.WaterEntry;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.motor.action.PushOff;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.action.WadeAcross;
import io.github.longshou.mcyukkuri.motor.action.Right;
import io.github.longshou.mcyukkuri.motor.action.StepIn;
import io.github.longshou.mcyukkuri.motor.action.TakeProp;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/** Land with the family, take the empty hat back, or reclaim it from a reachable bank.
 * The landing brings every young of hers off the hull: docked, she takes up each one that cannot leave by itself while she still has
 * a hold for it (one already in her braid, the next in her mouth), carries them ashore with those riding her head and sets each down.
 * The empty hull is then left moored where it lies for the errand ashore; only weather that ends her time on the water takes it up
 * with her, and her own reclaim takes it back by choice. A call keeps her aboard at the bank her young is on, calling it to board.
 * A sailor without a bank action swims directly to the hat; an unsailed young yields to normal goals. */
final class Ashore implements Intent {
    /** The whole landing and unload; the whole reclaim; the call of a young ashore from the moored hull; the longest wait for young
     *  to hop off or for the hat to drift into reach (ticks). */
    private static final int COME = 2400, RECLAIM = 1600, CALL = 1200, WAIT = 300;
    /** The boredom an outing on the water takes away, as much as a song or a dance. */
    private static final int OUTING = 30;
    /** Route-leg arrival distance. */
    private static final double ARRIVE = .6;
    /** The landing's care beat (PD-08): the nearest young she landed with within this reach (blocks), held at least this long and
     *  waiting at most this long for it to come close, at this gap. */
    private static final double CARE_RANGE = 8, CARE_NEAR = 4;
    private static final int CARE_MIN = 30, CARE_MAX = 140;
    /** Within this of its dock (blocks) the hull lies against the bank, its rim or its first rider's body touching it; the
     *  paddle's own no-contact limit is 0.05, and a rider's body stops the hull up to a tenth of its width short of the rim. */
    private static final double DOCKED = .1;

    private final YukkuriEntity owner;
    private enum Purpose { COME, RECLAIM, CALL }
    private final Purpose purpose;
    private final long started;
    /** The young a call is meant for (a {@link Purpose#CALL} only): it comes aboard by its own way from the bank. */
    private final UUID calling;
    private long callUntil;
    private boolean callingStarted, answered, givingUp;
    private Waters.Edge landing;
    /** Stands whose previous come_ashore episode ended without reaching shore: retried only after every untried bank (PD-29). */
    private static final int MAX_FAILED_STANDS = 6;
    private static final Map<YukkuriEntity, java.util.LinkedHashSet<BlockPos>> FAILED_STANDS = new WeakHashMap<>();

    private static Set<BlockPos> failedStands(YukkuriEntity owner) {
        var set = FAILED_STANDS.get(owner);
        return set == null ? Set.of() : set;
    }

    private static void strike(YukkuriEntity owner, BlockPos stand) {
        var set = FAILED_STANDS.computeIfAbsent(owner, ignored -> new java.util.LinkedHashSet<>());
        set.remove(stand);
        set.add(stand.immutable());
        while (set.size() > MAX_FAILED_STANDS) {
            var it = set.iterator();
            it.next();
            it.remove();
        }
        GameplayLog.event(owner, "aquatic", "land avoids failed stand={} remembered={}",
                GameplayLog.at(Vec3.atCenterOf(stand)), set.size());
    }

    private static void settled(YukkuriEntity owner) { FAILED_STANDS.remove(owner); }

    /** Landings already paddled in against without a hop ashore coming in reach: the next one is another, at most this many. */
    private final Set<BlockPos> tried = new HashSet<>();
    /** Failed physical first actions in this landing run: never repeat a failed push direction, paddle waypoint, seat hop, or release. */
    private final List<Vec3> failedPushes = new ArrayList<>();
    private final List<Vec3> failedMoves = new ArrayList<>();
    private Vec3 activePush, activeMove;
    private long activePushTick = Long.MIN_VALUE, activeMoveTick = Long.MIN_VALUE;
    private boolean seatAttempted;
    private final Set<UUID> attemptedReleases = new HashSet<>();
    /** Landings where she has already given the hull its one bounded wait to come to rest. */
    private final Set<BlockPos> settledAt = new HashSet<>();
    private static final int LANDINGS = 5;
    private final Ferry.Beckoning beckoning = new Ferry.Beckoning();
    /** The one water way has been derived; ending anywhere but aboard gives this reclaim up. */
    private boolean waterTried;
    private boolean outOfReachNoticed;
    /** She has already poled off and re-seated once in this run: a second wedge is left to the intent's own fallbacks. */
    private boolean reseated;
    /** The landing's care beat (PD-08): the disposition has been read even when no young was landed beside her. */
    private boolean careDecided, careDone;
    private UUID careChild;
    private long careMin, careMax;
    private double startDist = -1;

    private Ashore(YukkuriEntity owner, Purpose purpose) {
        this(owner, purpose, null);
    }

    private Ashore(YukkuriEntity owner, Purpose purpose, UUID calling) {
        this.owner = owner;
        this.purpose = purpose;
        this.calling = calling;
        this.started = owner.level().getGameTime();
    }

    /** Only the water way of a reclaim: a rescuer on a bank her hull cannot be boarded from goes in after it (hop and stroke out of reach
     *  from every bank stand), so she is aboard to lift from. */
    private boolean swimOnly;

    static Ashore come(YukkuriEntity owner) { return new Ashore(owner, Purpose.COME); }

    /** The landing she makes for a bank she has in mind (the food she is hungry for across the water, the child she left on the far
     *  bank): the edge nearest {@code toward}, not the nearest to the hull. */
    static Ashore come(YukkuriEntity owner, BlockPos toward) {
        return come(owner, toward, false);
    }

    /** As {@link #come(YukkuriEntity, BlockPos)}; when {@code leaveBare} is true, stepping ashore marks the left water cell bare. */
    static Ashore come(YukkuriEntity owner, BlockPos toward, boolean leaveBare) {
        var out = new Ashore(owner, Purpose.COME);
        out.toward = toward;
        if (leaveBare) {
            var hat = AquaticLife.hat(owner);
            if (hat != null) out.leftCell = hat.blockPosition();
        }
        return out;
    }
    /** The bank she means to land on, or null for the nearest. */
    private BlockPos toward;
    /** Water cell she leaves behind because no food was found there; marked bare once she actually steps ashore. */
    private BlockPos leftCell;
    static Ashore reclaim(YukkuriEntity owner) { return new Ashore(owner, Purpose.RECLAIM); }

    /** Paddled in against the bank her young is on, she stays aboard and calls it: it comes aboard by itself (its own boarding checks
     *  decide), and she does not land and walk back for it. */
    static Ashore call(YukkuriEntity owner, BlockPos toward, UUID child) {
        var out = new Ashore(owner, Purpose.CALL, child);
        out.toward = toward;
        return out;
    }

    static Ashore swimOut(YukkuriEntity owner) {
        var out = new Ashore(owner, Purpose.RECLAIM);
        out.swimOnly = true;
        return out;
    }
    private boolean reclaim() { return purpose == Purpose.RECLAIM; }
    /** She calls a young aboard from the hull she lies in, rather than landing on the bank. */
    boolean calling() { return purpose == Purpose.CALL; }
    /** She is carrying out a landing ashore (not a reclaim or a call from the water). */
    boolean landing() { return purpose == Purpose.COME; }

    /** An unsailed young only asks for its hat when it can do something from a reachable stand. */
    static boolean canReclaim(YukkuriEntity body, PlacedHatEntity hat) {
        return body.childhood().canSail() || (!AquaticLife.onWater(hat)
                ? SurfaceApproach.beside(body, hat, body.getBbWidth() / 2 + .3, 1.2) != null : Waters.bankEdge(body, hat) != null);
    }

    @Override public String id() {
        return purpose == Purpose.CALL ? "call_aboard" : reclaim() ? "resolve_own_hat" : "come_ashore";
    }
    @Override public boolean ownsBodyInWater() { return reclaim() && waterTried; }
    @Override public long deadline() { return started + (reclaim() ? RECLAIM : purpose == Purpose.CALL ? CALL : COME); }
    @Override public Commitment commitment() {
        if (reclaim() || purpose == Purpose.CALL) return Commitment.SOFT;
        var hat = AquaticLife.hat(owner);
        // Only the bounded landing transition (unseated on the hull, or once ashore releasing a carried/head rider and the care beat) is HARD.
        if (hat != null && AquaticLife.aboard(owner, hat) && !hat.settled(owner)
                || AquaticLife.ashore(owner) && (AquaticLife.carried(owner) != null || !owner.getPassengers().isEmpty() || careDue(hat)))
            return Commitment.HARD;
        return Commitment.SOFT;
    }

    @Override public double progress() {
        var hat = AquaticLife.hat(owner);
        if (hat == null || purpose != Purpose.COME || !AquaticLife.aboard(owner, hat)) return 0;
        if (docked() || Waters.brimAshore(hat, owner) != null) return 0.9;
        if (landing == null || startDist <= 0.1) return 0;
        double dist = Waters.surface(owner.level(), landing.water()).subtract(hat.position()).horizontalDistance();
        return DriveMath.wayCovered(startDist, dist);
    }

    /** Ashore, and all are off the hull: the care beat ({@link #careBeat}) comes before the food she lands for, and she weighs her hunger in it herself. */
    private boolean careDue(PlacedHatEntity hat) {
        return !careDone && hat != null && !hat.upsideDown() && !youngAboard(hat);
    }

    @Override public boolean satisfied() {
        if (owner.motor().current() != null && !owner.motor().current().interruptible()) return false;
        var hat = AquaticLife.hat(owner);
        if (purpose == Purpose.CALL) return sawBoarding() || owner.family().headcount().lastSeen(calling) == null
                || hat == null || !AquaticLife.aboard(owner, hat);
        if (reclaim()) return owner.life().custody().worn() || hat != null && hat.settled(owner);
        // Ashore with the young off the hull, the landing is done: a hull still on the water is left moored where it lies for the errand
        // ashore (her own reclaim takes it up when she leaves for good by choice), and only weather that ends her time on the water
        // takes it up with her (once a hungry young has had the stores the take-up would spill). A hat she wears, or one off the water,
        // is taken up by the last step.
        return landed(owner, hat) && owner.motor().current() == null
                // the young she landed with get their care beat before the errand (PD-08)
                && careDone;
    }

    /** True once the owner and her young are off the hull and the hull itself needs no further landing step (either worn,
     *  or moored empty on fair water for the errand ashore). Shared by {@link #satisfied()} and {@code AquaticGoal}'s
     *  birth-lead offer so a completed landing with a moored hull does not loop forever. */
    static boolean landed(YukkuriEntity owner, PlacedHatEntity hat) {
        return AquaticLife.ashore(owner) && AquaticLife.carried(owner) == null
                && owner.getPassengers().isEmpty()
                && (owner.life().custody().worn() || hat != null && AquaticLife.afloat(hat)
                && (!AquaticLife.weatherAshore(owner) || AquaticGoal.feedDue(owner, hat))
                && !youngAboard(owner, hat));
    }

    UUID callee() { return calling; }

    /** Once out of sight the exchange continues by identity and the last observed point. */
    private YukkuriEntity callChild() {
        return calling != null && owner.level() instanceof ServerLevel level
                && level.getEntity(calling) instanceof YukkuriEntity child
                && owner.family().headcount().perceivesNow(child) ? child : null;
    }

    private boolean sawBoarding() {
        var child = callChild();
        return child != null && child.isPassenger();
    }

    @Override public List<Method> methods() {
        if (purpose == Purpose.CALL) return List.of(Plan.of("call", this::deriveCall));
        // A hop refused for a body on the stand is retried from another stand or landing (derive changes the take-off first).
        var land = reclaim() ? Plan.of("take_back", this::beckonable, this::derive)
                : new Plan("land", Feasibility::pass, Set.of(Reason.NO_PROGRESS, Reason.NO_CONTACT, Reason.TOO_FAR, Reason.TARGET_MOVED, Reason.NO_ROOM), this::derive);
        if (!reclaim()) {
            // A blocked dock or brim turn switches to a genuinely distinct, feasible first step (release a blocked held child,
            // an untried reseat/seat, or moving to an untried landing stand) rather than repeating an unchanged action or falling back to derive().
            var relocated = new boolean[1];
            var another = new Plan("another_bank", this::canRelocate,
                    Set.of(Reason.NO_PROGRESS, Reason.NO_SUPPORT, Reason.NO_ROOM, Reason.NO_CONTACT, Reason.TOO_FAR, Reason.TOO_HIGH, Reason.TARGET_MOVED),
                    () -> {
                        if (!relocated[0]) {
                            relocated[0] = true;
                            var plan = planRelocate();
                            return plan == null ? null : commitRelocate(plan);
                        }
                        return derive();
                    });
            return List.of(land, another);
        }
        if (waterTried) return List.of();
        var swim = new Plan("swim_to_hat", this::swimmable, Set.of(Reason.NO_PROGRESS, Reason.NO_CONTACT, Reason.TOO_FAR), this::swim);
        return swimOnly ? List.of(swim) : List.of(land, swim);
    }

    private sealed interface Relocation {
        record ReleaseHeld(PlacedHatEntity hat, YukkuriEntity held) implements Relocation {}
        record Reseat(PlacedHatEntity hat, Waters.Edge bank) implements Relocation {}
        record Seat(PlacedHatEntity hat) implements Relocation {}
        record PushToAnother(PlacedHatEntity hat, Waters.Edge bank, Waters.Edge next) implements Relocation {}
        record PaddleToAnother(PlacedHatEntity hat, Waters.Edge next, List<Vec3> route, Vec3 waypoint) implements Relocation {}
    }

    /** Pure: whether a blocked landing aboard has a physically distinct, feasible first step that changes conditions. */
    private Feasibility canRelocate() {
        var hat = AquaticLife.hat(owner);
        if (hat == null || hat.isRemoved() || !AquaticLife.aboard(owner, hat) || hat.capsized())
            return Feasibility.of(Reason.NO_SUPPORT, 0, "not_aboard");
        return planRelocate() != null ? Feasibility.pass() : Feasibility.of(Reason.NO_PATH, 0, "no_distinct_action");
    }

    /** Pure: picks one physically distinct, currently feasible first step to break a blocked landing, or null if none exists. */
    private Relocation planRelocate() {
        var hat = AquaticLife.hat(owner);
        if (hat == null || hat.isRemoved() || !AquaticLife.aboard(owner, hat) || hat.capsized()) return null;
        var held = putBack();
        if (held != null && isCarriedHopRefused() && !setDown.contains(held.getUUID()) && !attemptedReleases.contains(held.getUUID())
                && hat.restSpot(held) != null && Release.counted(held, hat).check(owner).ok())
            return new Relocation.ReleaseHeld(hat, held);
        if (!reseated) {
            var pinned = Ferry.pinnedBank(owner, hat);
            if (pinned != null && !samePush(pinned.normal()) && new PushOff(pinned.normal()).check(owner).ok())
                return new Relocation.Reseat(hat, pinned);
            if (!seatAttempted && PlayAboard.onBrim(owner, hat) && new Hop(hat).check(owner).ok())
                return new Relocation.Seat(hat);
        }
        var target = nextDistinctPaddle(hat);
        if (target == null) return null;
        var bank = bankNear(hat);
        if (bank != null && !samePush(bank.normal()) && new PushOff(bank.normal()).check(owner).ok())
            return new Relocation.PushToAnother(hat, bank, target.next());
        return target;
    }

    /** Commits the physically distinct relocation step and records its actual physical action so it is never repeated. */
    private List<Supplier<Step>> commitRelocate(Relocation plan) {
        settleActiveActions();
        return switch (plan) {
            case Relocation.ReleaseHeld(var hat, var held) -> {
                carriedHopRefused();
                setDown.add(held.getUUID());
                attemptedReleases.add(held.getUUID());
                GameplayLog.limited(owner, "aquatic", "land.carry_refused", WAIT,
                        "land hop with held child refused child={} first=true reason={}", held.getUUID(), owner.motor().last());
                yield List.of(() -> new Step.Do(Release.counted(held, hat)));
            }
            case Relocation.Reseat(var hat, var bank) -> {
                var reseat = Ferry.reseat(owner, hat);
                if (reseat == null) yield null;
                reseated = true;
                recordPush(bank.normal());
                yield reseat;
            }
            case Relocation.Seat(var hat) -> {
                var seat = Ferry.seat(owner, hat);
                if (seat == null) yield null;
                reseated = true;
                seatAttempted = true;
                yield seat;
            }
            case Relocation.PushToAnother(var hat, var bank, var next) -> {
                markPreviousLandingTried(hat);
                landing = next;
                recordPush(bank.normal());
                yield List.of(() -> new Step.Do(new PushOff(bank.normal())));
            }
            case Relocation.PaddleToAnother(var hat, var next, var route, var waypoint) -> {
                markPreviousLandingTried(hat);
                landing = next;
                recordMove(waypoint);
                if (route.size() > 1) yield List.of(() -> new Step.Do(new Paddle(waypoint, ARRIVE)));
                yield List.of(() -> new Step.Do(dockPaddle(hat, waypoint)));
            }
        };
    }

    private static Vec3 unitXZ(Vec3 dir) {
        double len = Math.hypot(dir.x, dir.z);
        return len < 1e-6 ? Vec3.ZERO : new Vec3(dir.x / len, 0, dir.z / len);
    }

    private boolean lastBlocked(String actionId, long sinceTick) {
        var driver = owner.motor();
        return driver.last() instanceof Outcome.Blocked && actionId.equals(driver.lastAction()) && driver.lastTick() >= sinceTick;
    }

    private void settleActiveActions() {
        if (activePush != null) {
            if (lastBlocked(PushOff.ID, activePushTick)) failedPushes.add(activePush);
            activePush = null;
        }
        if (activeMove != null) {
            if (lastBlocked(Paddle.ID, activeMoveTick)) failedMoves.add(activeMove);
            activeMove = null;
        }
    }

    /** Pure: true when {@code normal} pushes along the same direction (within ~31 deg) as a PushOff that failed in this run. */
    private boolean samePush(Vec3 normal) {
        var dir = unitXZ(normal);
        if (dir.equals(Vec3.ZERO)) return true;
        for (var prev : failedPushes) if (prev.dot(dir) > 0.85) return true;
        return activePush != null && lastBlocked(PushOff.ID, activePushTick) && activePush.dot(dir) > 0.85;
    }

    private void recordPush(Vec3 normal) {
        var dir = unitXZ(normal);
        if (!dir.equals(Vec3.ZERO)) {
            activePush = dir;
            activePushTick = owner.level().getGameTime();
        }
    }

    /** Pure: true when {@code waypoint} targets the same first paddle point (within 1 block) as one that failed in this run. */
    private boolean sameMove(Vec3 waypoint) {
        for (var prev : failedMoves) if (prev.subtract(waypoint).horizontalDistanceSqr() < 1.0) return true;
        return activeMove != null && lastBlocked(Paddle.ID, activeMoveTick) && activeMove.subtract(waypoint).horizontalDistanceSqr() < 1.0;
    }

    private void recordMove(Vec3 waypoint) {
        activeMove = waypoint;
        activeMoveTick = owner.level().getGameTime();
    }

    private Set<BlockPos> baseSkip(PlacedHatEntity hat) {
        var skip = new HashSet<BlockPos>(tried);
        if (landing != null) skip.add(landing.stand());
        var exit = Waters.brimAshore(hat, owner);
        if (exit != null) skip.add(BlockPos.containing(exit.bank()));
        return skip;
    }

    private void markPreviousLandingTried(PlacedHatEntity hat) {
        var exit = Waters.brimAshore(hat, owner);
        if (exit != null && Hop.ID.equals(owner.motor().lastAction())) Waters.setAside(hat, owner, exit);
        if (landing != null) {
            tried.add(landing.stand());
            landing = null;
        } else if (exit != null) {
            tried.add(BlockPos.containing(exit.bank()));
        }
    }

    /** Skip set widened by orthogonal neighbors of already-tried stands so relocating leaves a jammed shore corner. */
    private Set<BlockPos> spreadSkip(Set<BlockPos> skip) {
        if (tried.isEmpty()) return skip;
        var out = new HashSet<BlockPos>(skip);
        for (var p : tried) {
            out.add(p.north());
            out.add(p.south());
            out.add(p.east());
            out.add(p.west());
        }
        return out;
    }

    /** Pure: another bank landing whose actual first paddle waypoint is both feasible and distinct from every attempted move. */
    private Relocation.PaddleToAnother nextDistinctPaddle(PlacedHatEntity hat) {
        var skip = baseSkip(hat);
        var failed = failedStands(owner);
        if (!failed.isEmpty()) {
            var avoid = new HashSet<BlockPos>(skip);
            avoid.addAll(failed);
            var spreadAvoid = spreadSkip(avoid);
            var found = spreadAvoid == avoid ? null : findDistinctPaddle(hat, spreadAvoid);
            if (found != null) return found;
            found = findDistinctPaddle(hat, avoid);
            if (found != null) return found;
        }
        var spread = spreadSkip(skip);
        var found = spread == skip ? null : findDistinctPaddle(hat, spread);
        return found != null ? found : findDistinctPaddle(hat, skip);
    }

    private Relocation.PaddleToAnother findDistinctPaddle(PlacedHatEntity hat, Set<BlockPos> skip) {
        var found = new Waters.Edge[1];
        return WatersKeys.pickNew(skip, LANDINGS, s -> (found[0] = Waters.landing(hat, owner, s, toward)) == null ? null : found[0].stand(), stand -> {
            var route = Waters.route(hat, found[0].water());
            if (route.isEmpty()) return null;
            var waypoint = route.size() > 1 ? Waters.leg(hat, route) : dockPoint(hat, found[0]);
            if (sameMove(waypoint)) return null;
            var firstPaddle = route.size() > 1 ? new Paddle(waypoint, ARRIVE) : dockPaddle(hat, waypoint);
            return firstPaddle.check(owner).ok() ? new Relocation.PaddleToAnother(hat, found[0], route, waypoint) : null;
        });
    }

    private Waters.Edge bankNear(PlacedHatEntity hat) {
        double reach = Math.max(owner.getBbWidth(), hat.getBbWidth() / 2) + .5;
        return Waters.edges(owner, hat.position(), 2, false).stream().findFirst()
                .filter(e -> e.edge().subtract(hat.position()).multiply(1, 0, 1).length() < reach).orElse(null);
    }

    /** A reachable stand with a real contact or stroke; otherwise the water method is considered immediately. */
    private Feasibility beckonable() {
        var hat = AquaticLife.hat(owner);
        if (hat == null || hat.isRemoved()) return Feasibility.of(Reason.TARGET_GONE, 0, "hat_gone");
        if (!AquaticLife.onWater(hat)) return Feasibility.pass();
        return Waters.bankEdge(owner, hat) != null ? Feasibility.pass() : Feasibility.of(Reason.NO_PATH, 0, "no_bank_action");
    }

    private List<Supplier<Step>> derive() {
        settleActiveActions();
        var hat = AquaticLife.hat(owner);
        if (hat == null || hat.isRemoved()) return null;
        var held = AquaticLife.carried(owner);
        var dependent = dependentAboard(hat);
        String carryProblem = dependent == null ? null : ParentCarry.capacityProblem(owner, dependent);
        if (AquaticLife.aboard(owner, hat)) {
            // On the brim stand with no way off from it (a launch hop that fell short, a turn the bank refuses), she steps in to her rest place first.
            if (!reseated && Waters.brimAshore(hat, owner) == null) {
                var pinned = Ferry.pinnedBank(owner, hat);
                if (pinned != null && !samePush(pinned.normal())) {
                    var reseat = Ferry.reseat(owner, hat);
                    if (reseat != null) {
                        reseated = true;
                        recordPush(pinned.normal());
                        return reseat;
                    }
                }
            }
            // Paddled in against the bank, she lets the hull come to rest before anyone leaves it: a hop off is judged, and taken,
            // from a hull lying still. One bounded wait per docking; when it ends she goes on.
            if (docked() && !Waters.moored(hat) && settledAt.add(landing.stand()))
                return List.of(() -> new Step.Wait(() -> Waters.moored(hat), WAIT, Behaviors.BOAT_DRIFT));
            // A hungry head rider is out of her mouth's reach and is fed on the bank, where the hull's stores are out of it too: with her
            // mouth free she takes one portion from the stores now, the care food she lands with (a busy mouth takes none).
            var portion = headFeedPortion(hat);
            if (portion != null) return Provision.reach(new Pick(portion, owner.family()::holdCareFood));
            boolean canLand = youngCanLand(hat) && Waters.brimAshore(hat, owner) != null && bankWanted(hat);
            // A young of hers that leaves by its own power goes first, she after it (one at the brim place her own hop leaves from
            // would keep her aboard): with her way off, or docked, she waits while one has its own way ashore or is taking it.
            if ((canLand || docked()) && youngLeaving(hat))
                return List.of(() -> new Step.Wait(() -> !youngLeaving(hat),
                        (int) Math.max(1, deadline() - owner.level().getGameTime()), Behaviors.BOAT_DRIFT));
            // No bank in hop reach: the hull is paddled in, with a stick or a free braid. A child hanging in her braid (carried through a
            // capsize, say) keeps it busy, so it is set down on the hull's place for it first: it weighs on the hull already (the load
            // rule judges a young she would add, and a full hull is exactly why she brings it ashore), so the set-down is the way to
            // free the braid for the paddle that takes the whole family in. No place for it: the paddle's own NO_TOOL says so.
            if (!canLand && held != null && !attemptedReleases.contains(held.getUUID()) && hat.restSpot(held) != null
                    && new Paddle(hat.position(), ARRIVE).check(owner).reason() == Reason.NO_TOOL) {
                attemptedReleases.add(held.getUUID());
                GameplayLog.limited(owner, "aquatic", "land.release_held", WAIT,
                        "land sets down held child={} reason=no_free_braid hull_full={}", held.getUUID(), hat.loadRefusal(owner, held) != null);
                return List.of(() -> new Step.Do(Release.counted(held, hat)));
            }
            if (!canLand) return paddle(hat);
            // Docked: a young that cannot leave by itself (cannot hop, or no dry stand in its hop reach) is taken up while she still
            // has a hold for it, whatever she holds already.
            // One she set back down after a refused hop comes on a later trip, once what she still holds is ashore.
            if (dependent != null && carryProblem == null && (held == null || !setDown.contains(dependent.getUUID())))
                return grabStill(hat, dependent);
            if (held == null && dependent == null && youngAboard(hat))
                return List.of(() -> new Step.Wait(() -> !youngAboard(hat), WAIT, Behaviors.BOAT_DRIFT));
            if (carryProblem != null) GameplayLog.limited(owner, "aquatic", "land.carry", WAIT,
                    "land without dependent child={} reason={}", dependent.getUUID(), carryProblem);
            // A young that hopped off first stands on the bank stand her own hop lands on (both leave from the same brim): that stand is
            // set aside and she lands on another one, or paddles to another landing (never back to cruising in the rain).
            var onLanding = landingOccupant(hat);
            if (onLanding != null) {
                var exit = Waters.brimAshore(hat, owner);
                Waters.setAside(hat, owner, exit);
                GameplayLog.limited(owner, "aquatic", "land.stand_set_aside", WAIT, "land sets aside the stand a young holds child={} stand={}",
                        onLanding.getUUID(), GameplayLog.at(exit.bank()));
                return Waters.brimAshore(hat, owner) != null && landingOccupant(hat) == null ? List.of(Ferry.hopAshore(owner)) : paddle(hat);
            }
            // The stand was taken in the instant of the hop (a young stepping onto it): that take-off is set aside and she lands elsewhere.
            if (hopCrowded()) {
                var crowded = Waters.brimAshore(hat, owner);
                if (crowded != null) Waters.setAside(hat, owner, crowded);
                GameplayLog.limited(owner, "aquatic", "land.stand_crowded", WAIT, "land hop refused by a body on the stand, lands elsewhere");
                return paddle(hat);
            }
            // Her hop with a child in her mouth was refused by the world (the held body does not clear the flight): it is set down on the
            // hull again to leave by its own hop; a second refusal for the same child sets the take-off aside and lands elsewhere.
            var putBack = putBack();
            if (putBack != null && carriedHopRefused()) {
                var exit = Waters.brimAshore(hat, owner);
                boolean first = setDown.add(putBack.getUUID());
                GameplayLog.limited(owner, "aquatic", "land.carry_refused", WAIT, "land hop with held child refused child={} first={} reason={}",
                        putBack.getUUID(), first, owner.motor().last());
                if (first && hat.restSpot(putBack) != null && Release.counted(putBack, hat).check(owner).ok()) {
                    attemptedReleases.add(putBack.getUUID());
                    return List.of(() -> new Step.Do(Release.counted(putBack, hat)));
                }
                if (exit != null) Waters.setAside(hat, owner, exit);
                return paddle(hat);
            }
            return List.of(Ferry.hopAshore(owner));
        }
        if (!AquaticLife.ashore(owner)) return null;
        if (held != null) return List.of(() -> new Step.Do(new Release(held).withBesideFallback()));
        for (var passenger : owner.getPassengers()) if (passenger instanceof YukkuriEntity child)
            return List.of(() -> new Step.Do(new Release(child).withBesideFallback()));
        if (hat.upsideDown()) return fromBank(hat, () -> new Right(hat, "reclaim"), () -> new Step.Wait(hat::steady, 60, "hat_settles"));
        if (AquaticLife.afloat(hat) && dependent != null) {
            // This pickup is for carrying it ashore. Do not go for it only to be unable to carry the same child.
            if (carryProblem != null) {
                GameplayLog.limited(owner, "aquatic", "land.pickup", WAIT,
                        "land pickup refused child={} reason={}", dependent.getUUID(), carryProblem);
                return null;
            }
            // A young on the brim by the bank is taken over the rim from a bank stand a hold reaches it from (the Grab's own
            // reach); one out of reach from the bank she boards for and takes from her seat.
            var grip = new Grab(dependent).grip(owner);
            if (!grip.possible()) return Ferry.hopAboard(owner, hat, beckoning);
            return List.of(() -> new Step.Do(owner.family().carry().pickup(dependent, null)));
        }
        if (youngAboard(hat)) return List.of(() -> new Step.Wait(() -> !youngAboard(hat), WAIT, null));
        // The young she landed with get their care beat once all are off the hull: warm parents call them along, cold or
        // starving ones only glance and hurry to the food (PD-08). Skip warm land-care when she landed for a capsize
        // severance verdict or while subdued/panicking (T1/E6/E7: never smile right before severing a child).
        if (!reclaim() && !careDone) {
            var courseKind = owner.mind().feeling().kind();
            if (LeaveBehind.wantsAshore(owner) || owner.isPanicking()
                    || (courseKind != null && courseKind != EmotionCourse.Kind.JOY)) {
                careDecided = true;
                careDone = true;
                var look = owner.isPanicking() ? null : LeaveBehind.lookAshore(owner);
                if (look != null) return List.of(() -> new Step.Do(look));
                if (satisfied()) return List.of(() -> new Step.Wait(() -> true, 1, null));
            } else {
                var landed = landedYoung();
                if (landed != null) return careBeat(landed);
                if (careChild != null) {
                    owner.family().endBeckon();
                    GameplayLog.event(owner, "aquatic", "land care done child={} distance=-1", careChild);
                }
                careDecided = true;
                careDone = true;
                if (satisfied()) return List.of(() -> new Step.Wait(() -> true, 1, null));
            }
        }
        // She takes the hat up when the water is done with her (the weather, or a reclaim); a hull still afloat after a plain errand
        // ashore is left moored and the landing ends there (satisfied).
        return fromBank(hat, () -> new TakeProp(new HatProp(owner, true, AquaticLife.afloat(hat))));
    }

    /** The nearest of her young she landed with still on dry ground beside her, or null. */
    private YukkuriEntity landedYoung() {
        return owner.family().headcount().perceivedNow().stream()
                .filter(y -> y.isAlive() && !y.isPassenger() && !y.isInWaterOrBubble() && owner.family().caresFor(y)
                        && y.childhood().shouldStayWithParents() && owner.distanceTo(y) <= CARE_RANGE)
                .min(Comparator.comparingDouble(owner::distanceToSqr)).orElse(null);
    }

    /** The landing's care beat (PD-08): the numbers she holds decide whether she turns to the young she landed, greets it and calls
     *  it along, or only glances and hurries to her food. The call is the shared family call; the beat is bounded. */
    private List<Supplier<Step>> careBeat(YukkuriEntity child) {
        long now = owner.level().getGameTime();
        if (!careDecided) {
            careDecided = true;
            var personality = owner.life().personality();
            var decision = ShoreCare.decide(personality.attachment(), personality.friendliness(), owner.life().nutrition());
            GameplayLog.event(owner, "aquatic",
                    "land care child={} disposition={} reason={} attachment={} friendliness={} nutrition={} distance={}",
                    child.getUUID(), decision.disposition(), decision.reason(), personality.attachment(),
                    personality.friendliness(), Math.round(owner.life().nutrition()),
                    Math.round(owner.distanceTo(child) * 10) / 10.0);
            if (decision.disposition() == ShoreCare.Disposition.HURRY) {
                careDone = true;
                return List.of(() -> new Step.Do(new Face(SurfaceApproach.yaw(owner.position(), child.position()))));
            }
            careChild = child.getUUID();
            careMin = now + CARE_MIN;
            careMax = now + CARE_MAX;
            owner.family().beginBeckon(child.getUUID());
            var facts = Facts.of("care_ashore");
            Performances.play(owner, "joy.call_aboard", facts);
            owner.beat("land_care", "caregiver");
        }
        if (caredEnough()) {
            if (!careDone) {
                careDone = true;
                owner.family().endBeckon();
                GameplayLog.event(owner, "aquatic", "land care done child={} distance={}", careChild,
                        Math.round(owner.distanceTo(child) * 10) / 10.0);
            }
            return List.of(() -> new Step.Wait(() -> true, 1, null));
        }
        float yaw = SurfaceApproach.yaw(owner.position(), child.position());
        if (Math.abs(Mth.wrapDegrees(yaw - owner.yBodyRot)) > Face.FACE_ARRIVED)
            return List.of(() -> new Step.Do(new Face(yaw)));
        return List.of(() -> new Step.Wait(() -> {
            if (caredEnough()) return true;
            if (!owner.family().beckonAnswered(careChild)) owner.family().beckon(careChild);
            return false;
        }, CARE_MAX + 20, Behaviors.BECKON_CHILD));
    }

    /** The call has had its time, the young is gone, or it has come close: the care beat is done. */
    private boolean caredEnough() {
        if (careChild == null) return true;
        long now = owner.level().getGameTime();
        if (now >= careMax) return true;
        return now >= careMin && owner.family().headcount().perceivedNow().stream()
                .anyMatch(child -> child.getUUID().equals(careChild) && owner.distanceTo(child) <= CARE_NEAR);
    }

    /** Aboard, paddled in against the bank her young is on: she turns to it and calls through the shared family call until it boards,
     *  comes at last, or her patience is spent (the landing then takes over and walks to it). */
    private List<Supplier<Step>> deriveCall() {
        settleActiveActions();
        var hat = AquaticLife.hat(owner);
        var child = callChild();
        var at = owner.family().headcount().lastSeen(calling);
        if (hat == null || at == null || givingUp || !AquaticLife.aboard(owner, hat)) return null;
        if (sawBoarding()) return List.of(() -> new Step.Wait(() -> true, 1, null));
        if (answered) return List.of(() -> new Step.Wait(() -> {
            if (sawBoarding()) return true;
            if (owner.level().getGameTime() >= callUntil) {
                givingUp = true;
                GameplayLog.event(owner, "aquatic", "fetch call unanswered child={} distance={}",
                        calling, Math.round(owner.position().distanceTo(Vec3.atCenterOf(at))));
                return true;
            }
            return false;
        }, (int) Math.max(1, callUntil - owner.level().getGameTime()) + 40, null));
        // A hull pressed to the bank keeps her on its brim where turns are refused: she steps in to her seat first.
        if (!reseated && Waters.brimAshore(hat, owner) == null) {
            var pinned = Ferry.pinnedBank(owner, hat);
            if (pinned != null && !samePush(pinned.normal())) {
                var reseat = Ferry.reseat(owner, hat);
                if (reseat != null) {
                    reseated = true;
                    recordPush(pinned.normal());
                    return reseat;
                }
            }
        }
        var seat = Ferry.seat(owner, hat);
        if (seat != null) {
            seatAttempted = true;
            return seat;
        }
        // A call is only a call when the young can hear it and come aboard: out of earshot, or with the hull not yet where the young
        // can board it, she paddles on toward the bank she saw it on first.
        boolean atBank = child != null ? Ferry.canBoard(child, hat) : Waters.moored(hat) && bankWanted(hat);
        if (!atBank || owner.distanceToSqr(Vec3.atCenterOf(at)) > FamilyLife.earshot() * FamilyLife.earshot()) return paddle(hat);
        return beckonCall(Vec3.atCenterOf(at));
    }

    /** The call itself: her rounds through the shared call, held while the young is on its way; her patience spent is a real failure,
     *  and the ordinary landing is then free to walk the rest of the way. */
    private List<Supplier<Step>> beckonCall(Vec3 at) {
        if (!callingStarted) {
            callingStarted = true;
            long now = owner.level().getGameTime();
            callUntil = now + owner.family().beckonPatience();
            owner.family().beginBeckon(calling);
            // A call over to the bank is an encouragement, not a parting: a warm ordinary face when she is attached, a plain one otherwise.
            boolean attached = owner.life().personality().attachment() >= 50;
            var facts = Facts.of("call_aboard");
            String face = Performances.face(attached ? "joy.call_aboard" : "neutral.call_aboard", facts);
            if (attached) Performances.play(owner, "joy.call_aboard", facts);
            else Performances.play(owner, "neutral.call_aboard", facts);
            owner.beat("fetch_call", "call_aboard");
            GameplayLog.event(owner, "aquatic", "fetch call child={} at={} distance={} patience={} face={}", calling,
                    GameplayLog.at(at), Math.round(owner.position().distanceTo(at)), callUntil - now, face);
        }
        long until = callUntil;
        return List.of(() -> new Step.Do(new Face(SurfaceApproach.yaw(owner.position(), at))),
                () -> new Step.Wait(() -> {
                    if (sawBoarding()) {
                        owner.family().endBeckon();
                        return true;
                    }
                    if (owner.family().beckonRounds() > 0 && owner.family().beckonAnswered(calling)) {
                        answered = true;
                        owner.family().endBeckon();
                        GameplayLog.event(owner, "aquatic", "fetch call answered child={} distance={}",
                                calling, Math.round(owner.position().distanceTo(at)));
                        return true;
                    }
                    if (owner.level().getGameTime() >= until) {
                        givingUp = true;
                        owner.family().endBeckon();
                        GameplayLog.event(owner, "aquatic", "fetch call unanswered child={} distance={}",
                                calling, Math.round(owner.position().distanceTo(at)));
                        return true;
                    }
                    owner.family().beckon(calling);
                    return false;
                }, owner.family().beckonPatience() + 40, Behaviors.BOAT_CALL));
    }

    /** The stored portion a hungry head rider of hers could be fed from on the bank, while her mouth is free and holds nothing. */
    private Pick.Source headFeedPortion(PlacedHatEntity hat) {
        var larder = HullLarder.of(hat);
        if (larder == null || !MouthGates.allowsAshoreHeadFeed(owner.component(YukkuriComponents.MOUTH).freeForExternalWork())) return null;
        for (var child : AquaticLife.riders(owner, owner))
            if (ParentCarry.hold(owner, child) == ParentCarry.Hold.HEAD && AquaticGoal.hungryYoung(owner, child, hat))
                return larder.source(hat, owner, one -> child.life().canReceiveCareFood(one), "feed");
        return null;
    }

    /** Aboard and no bank in hop reach: paddle the next leg toward a landing over calm water. */
    private List<Supplier<Step>> paddle(PlacedHatEntity hat) {
        if (landing == null && tried.size() >= LANDINGS) return null;
        if (landing == null) {
            var failed = failedStands(owner);
            if (!failed.isEmpty()) {
                var avoid = new HashSet<BlockPos>(tried);
                avoid.addAll(failed);
                var spreadAvoid = spreadSkip(avoid);
                landing = spreadAvoid == avoid ? null : Waters.landing(hat, owner, spreadAvoid, toward);
                if (landing == null) landing = Waters.landing(hat, owner, avoid, toward);
            }
            if (landing == null) {
                var spread = spreadSkip(tried);
                landing = spread == tried ? null : Waters.landing(hat, owner, spread, toward);
                if (landing == null) landing = Waters.landing(hat, owner, tried, toward);
            }
            if (landing != null && startDist < 0)
                startDist = Waters.surface(owner.level(), landing.water()).subtract(hat.position()).horizontalDistance();
        }
        var route = landing == null ? List.<Vec3>of() : Waters.route(hat, landing.water());
        Waters.log(hat, owner, landing == null ? null : landing.water(), route, id());
        if (route.isEmpty()) { landing = null; return null; }
        var edge = landing;
        if (route.size() > 1) {
            var waypoint = Waters.leg(hat, route);
            if (sameMove(waypoint)) { tried.add(edge.stand()); landing = null; return paddle(hat); }
            recordMove(waypoint);
            return List.of(() -> new Step.Do(new Paddle(waypoint, ARRIVE)));
        }
        // at the landing water: paddle in against the bank, once; no hop in reach even then, and the next derive takes another.
        // Only touching the bank, or already lying still with a hop the live hull admits, counts as arrived: a planning exit seen from
        // a hull still half a block out is refused by its own arc a moment later, and that refused take-off is then asked again at
        // every drift of the berth.
        if (!tried.add(edge.stand())) { landing = null; return paddle(hat); }
        var dock = dockPoint(hat, edge);
        if (sameMove(dock)) { landing = null; return paddle(hat); }
        // Already lying at this dock: never issue a zero-tick paddle back onto it.
        if (dock.subtract(hat.position()).horizontalDistance() <= DOCKED) {
            if (!Waters.moored(hat) && settledAt.add(edge.stand()))
                return List.of(() -> new Step.Wait(() -> Waters.moored(hat), WAIT, Behaviors.BOAT_DRIFT));
            landing = null;
            return paddle(hat);
        }
        recordMove(dock);
        var paddle = dockPaddle(hat, dock);
        return List.of(() -> new Step.Do(paddle));
    }

    private Vec3 dockPoint(PlacedHatEntity hat, Waters.Edge edge) {
        return edge.out(HullAfloat.brimToward(hat, edge.edge()));
    }

    private Paddle dockPaddle(PlacedHatEntity hat, Vec3 dock) {
        return new Paddle(() -> dock, distance -> distance <= DOCKED
                || distance <= ARRIVE && youngCanLand(hat)
                    && (Waters.moored(hat) || distance <= DOCKED * 2.5)
                    && Waters.shoreHop(hat, owner) != null);
    }

    /** The bank her hop reaches from here is the one she means to land on: she has no bank in mind, it lies by the food or the child she
     *  is going to, or no other untried bank in reach lies nearer to it. Otherwise she paddles on to the bank she wants. */
    private boolean bankWanted(PlacedHatEntity hat) {
        var exit = Waters.brimAshore(hat, owner);
        if (exit == null) return true;
        // A bare islet is not the landing while land with a way on from it is within her paddle.
        if (Waters.bareIslet(owner, BlockPos.containing(exit.bank()), toward)) {
            var better = Waters.landing(hat, owner, tried, toward);
            if (better != null && !Waters.bareIslet(owner, better.stand(), toward)) return false;
        }
        if (toward == null) return true;
        if (exit.bank().distanceToSqr(Vec3.atCenterOf(toward)) < BANK_NEAR * BANK_NEAR) return true;
        // What she is hungry for may lie farther inland than BANK_NEAR: the bank she already reaches is then the nearest one she can
        // land on, and paddling on to a bank no nearer to it must not keep her off every bank (three tries ended the landing).
        var next = Waters.landing(hat, owner, tried, toward);
        return next == null || next.stand().distSqr(toward) >= BlockPos.containing(exit.bank()).distSqr(toward);
    }

    /** How near (blocks) the bank she would hop to is to the one she means to land on, for it to be that bank. */
    private static final double BANK_NEAR = 6;

    /** She has paddled in against the landing she chose. */
    private boolean docked() { return landing != null && tried.contains(landing.stand()); }

    /** The family landing must also be reachable by the young who will leave under their own power. A hopper with no way off here
     *  that she has a hold for is no reason to paddle on: it is the dependent she takes up ({@link #dependentAboard}), as a newborn whose
     *  hop never reaches a bank from any brim would otherwise keep the whole family on the water. */
    private boolean youngCanLand(PlacedHatEntity hat) {
        for (var child : AquaticLife.riders(owner, hat))
            if (AquaticLife.jumper(child) && Waters.brimAshore(hat, child) == null && ParentCarry.capacityProblem(owner, child) != null)
                return false;
        return true;
    }

    private long crowdedHandled;

    /** Pure: whether her last hop ended refused because a body stands where it would land and has not yet been handled. */
    private boolean isHopCrowded() {
        var driver = owner.motor();
        return driver.last() instanceof Outcome.Blocked blocked && blocked.reason() == Reason.NO_ROOM
                && blocked.detail().startsWith("destination_occupied") && driver.lastTick() > crowdedHandled;
    }

    /** Her last hop ended refused because a body stands where it would land (once per refusal). */
    private boolean hopCrowded() {
        if (!isHopCrowded()) return false;
        crowdedHandled = owner.motor().lastTick();
        return true;
    }

    private long carryRefusedHandled;
    /** Young whose carried landing was refused once and was set down on the hull to leave by its own hop. */
    private final Set<UUID> setDown = new HashSet<>();

    /** Pure: whether her own hop (or its flight) was the last action and the world refused it, not yet handled: its arc, or the turn
     *  it takes with what she carries (a body standing on the landing stand is {@link #isHopCrowded}'s). */
    private boolean isCarriedHopRefused() {
        var driver = owner.motor();
        return driver.last() instanceof Outcome.Blocked blocked
                && (blocked.reason() == Reason.NO_SUPPORT || blocked.reason() == Reason.TOO_HIGH
                    || blocked.reason() == Reason.NO_ROOM && !blocked.detail().startsWith("destination_occupied"))
                && Hop.ID.equals(driver.lastAction()) && driver.lastTick() > carryRefusedHandled;
    }

    /** The young her refused hop carried that she sets back down on the hull first: the one in her mouth (taken up last, for this
     *  landing; it comes on a later trip), else the one she holds otherwise. */
    private YukkuriEntity putBack() {
        for (var p : owner.getPassengers())
            if (p instanceof YukkuriEntity y && y.isAlive() && ParentCarry.hold(owner, y) == ParentCarry.Hold.MOUTH) return y;
        return AquaticLife.carried(owner);
    }

    /** Her own hop (or its flight) was the last action and the world refused it: a refused grab or set-down is another failure (once per refusal). */
    private boolean carriedHopRefused() {
        if (!isCarriedHopRefused()) return false;
        carryRefusedHandled = owner.motor().lastTick();
        return true;
    }

    /** Take the dependent up, but only while it still has no way off of its own: a young that has meanwhile started its own hop ashore
     *  (its refused exit opened again as the hull moved) is waited for, never taken from the air or the brim. */
    private List<Supplier<Step>> grabStill(PlacedHatEntity hat, YukkuriEntity dependent) {
        return List.of(() -> dependentAboard(hat) == dependent && !youngLeaving(hat)
                ? new Step.Do(owner.family().carry().pickup(dependent, null)) : null);
    }

    /** A young of hers standing on the bank stand her hop off the hull lands on. */
    private YukkuriEntity landingOccupant(PlacedHatEntity hat) {
        var exit = Waters.brimAshore(hat, owner);
        if (exit == null) return null;
        for (var child : owner.family().headcount().perceivedNow()) {
            if (!child.isAlive() || child.isPassenger() || Math.abs(child.getY() - exit.bank().y) >= 1) continue;
            if (child.position().subtract(exit.bank()).horizontalDistance() < (owner.getBbWidth() + child.getBbWidth()) / 2) return child;
        }
        return null;
    }

    /** A young of hers on the hull leaving it by its own power: with a way ashore of its own, or already mid-hop off the brim. */
    private boolean youngLeaving(PlacedHatEntity hat) {
        for (var child : owner.family().headcount().perceivedNow()) {
            // one already in the air off the brim has left the hull but has not landed: she does not jump into its landing
            if (child.motor().current() instanceof Hop hop && hop.host() == hat && !child.onGround()) return true;
            if (child.getVehicle() == hat && leavesByItself(child, hat)) return true;
        }
        return false;
    }

    /** From the bank edge nearest the hat: walk there, face the hat, then the closing action ({@code close}, then {@code after}).
     *  On the water and not yet in its grip, the hat is drawn in to the bank with the braid first (Beckon). A reclaim whose hat
     *  drifted out of the braid's reach has no bank way then ({@code swim_to_hat} takes over); a coming-ashore owner calls for it
     *  and waits for it to drift in (the player's nudge too), saying why once. */
    @SafeVarargs
    private List<Supplier<Step>> fromBank(PlacedHatEntity hat, Supplier<Action> close, Supplier<Step>... after) {
        var edge = Waters.bankEdge(owner, hat);
        if (edge == null) {
            if (!AquaticLife.onWater(hat)) return beached(hat, close, after);
            return reclaim() ? null : List.of(() -> waiting(hat, null));
        }
        var approach = bankApproach(owner, hat, edge);
        if (!approach.isEmpty()) return approach;
        if (ContactGeometry.reachesHull(owner, hat, true, false) || !AquaticLife.onWater(hat)) {
            var closing = new ArrayList<Supplier<Step>>();
            closing.add(() -> new Step.Do(close.get()));
            closing.addAll(List.of(after));
            return closing;
        }
        // At the bank facing it: a paddling session if the braid really reaches water from here (the action's own check, the same one
        // that admits it); without one a reclaim has no bank way and goes into the water after the hat from this same stand, and a
        // coming-ashore owner calls for it to drift in.
        Step stroke = beckoning.step(owner, hat);
        if (stroke != null) return List.of(() -> stroke);
        if (!reclaim()) return List.of(() -> waiting(hat, edge));
        return owner.childhood().canSail() ? swim() : null;
    }

    /** The steps onto the bank edge nearest the hat and turned to it: walk there, then turn ({@code Face}, which completes on the body
     *  yaw, so a turn already made is never issued again). Empty when she stands there already turned, which is what a bank reach or a
     *  stroke is read from. */
    private static List<Supplier<Step>> bankApproach(YukkuriEntity owner, PlacedHatEntity hat, Waters.Edge edge) {
        var stand = edge.stand(owner.getBbWidth());
        float yaw = SurfaceApproach.yaw(owner.position(), hat.position());
        // Where her hold already reaches the hull she does not walk on to the exact stand: a young she just set down may be on it.
        boolean reaches = ContactGeometry.reachesHullFrom(owner, owner.position(), yaw, hat, true, false);
        // The hold was admitted from this very point: stopping a few centimetres short can leave the hull just out of it for good.
        if (!reaches && !SurfaceApproach.arrived(owner, stand)) return List.of(() -> new Step.Do(new Walk(stand)));
        if (Math.abs(Mth.wrapDegrees(yaw - owner.yBodyRot)) > Face.FACE_ARRIVED)
            return List.of(() -> new Step.Do(new Face(yaw)));
        return List.of();
    }

    /** Waiting for a hat out of the braid's reach to drift in, said once with its real reason and the calling clip. */
    private Step waiting(PlacedHatEntity hat, Waters.Edge edge) {
        noticeOutOfReach();
        GameplayLog.limited(owner, "headwear", "reclaim.wait", WAIT, "reclaim waiting reason={} hat={} form={} distance={}", () -> new Object[]{
                    edge == null ? "no_bank_edge" : "out_of_reach", hat.getUUID(), AquaticGoal.form(hat),
                    Math.round(hat.distanceTo(owner) * 10) / 10.0});
        return new Step.Wait(() -> edge == null ? Waters.bankEdge(owner, hat) != null
                : ContactGeometry.reachesHull(owner, hat, true, false) || beckoning.near(owner, hat), WAIT, null);
    }

    /** A hat on dry ground: walk up beside it (the family pickup's stand), then the closing action. */
    @SafeVarargs
    private List<Supplier<Step>> beached(PlacedHatEntity hat, Supplier<Action> close, Supplier<Step>... after) {
        var steps = new ArrayList<Supplier<Step>>();
        steps.add(() -> {
            var at = SurfaceApproach.beside(owner, hat, owner.getBbWidth() / 2 + .3, 1.2);
            return at == null ? null : new Step.Do(Walk.stand(at, 1));
        });
        steps.add(() -> new Step.Do(new Face(SurfaceApproach.yaw(owner.position(), hat.position()))));
        steps.add(() -> new Step.Do(close.get()));
        steps.addAll(List.of(after));
        return steps;
    }

    /** Her hat afloat within the escape's own-hat range of a bank edge she can reach: going in after it is a way, for one that sails
     *  (one that does not could only struggle in the water). */
    private Feasibility swimmable() {
        var hat = AquaticLife.hat(owner);
        if (!owner.childhood().canSail()) return Feasibility.of(Reason.NO_TOOL, 0, "cannot_sail");
        if (hat == null || hat.distanceTo(owner) > 16 || !AquaticLife.ashore(owner)) return Feasibility.of(Reason.TOO_FAR, 0, "hat_out_of_range");
        var edge = Waters.swimEdge(hat, owner);
        if (edge == null) return Feasibility.of(Reason.NO_PATH, 0, "no_bank_with_open_water");
        // Like a wade: a swim her strength does not last through is not started.
        return WadeAcross.lasts(owner, (int) Math.ceil(Math.sqrt(hat.distanceToSqr(Waters.surface(owner.level(), edge.water())))))
                ? Feasibility.pass() : Feasibility.of(Reason.EXHAUSTED, 0, "swim_too_long");
    }


    /** Walk to the bank edge nearest the hat, step off it, then keep this intent's ownership through the swim and boarding. */
    private List<Supplier<Step>> swim() {
        var hat = AquaticLife.hat(owner);
        if (waterTried || hat == null || !AquaticLife.ashore(owner)) return null;
        var edge = Waters.swimEdge(hat, owner);
        if (edge == null) return null;
        if (!ContactGeometry.reachesHull(owner, hat, true, false)) noticeOutOfReach();
        waterTried = true;
        var e = edge;
        var water = Waters.surface(owner.level(), e.water());
        // What cannot stay dry here (on her head, in her braid, mouth or tail) is set down on the dry bank first: two holds at most.
        Supplier<Step> setDown = () -> {
            var release = WaterEntry.setDown(owner, water);
            return release == null ? null : new Step.Do(release);
        };
        return List.of(() -> SurfaceApproach.arrived(owner, e.stand(owner.getBbWidth())) ? null : new Step.Do(Walk.stand(e.stand(owner.getBbWidth()), 1)),
                setDown, setDown,
                () -> new Step.Do(new StepIn(water)),
                () -> new Step.Sub(new EscapeWater(owner, new HashMap<>(), !beckoning.tried())));
    }

    private void noticeOutOfReach() {
        if (outOfReachNoticed) return;
        outOfReachNoticed = true;
        owner.speakCue("hat_out_of_reach");
    }

    /** A young that can hop and actually has a dry landing stand in reach from {@code hat} (never reads its private Drive state). */
    private boolean leavesByItself(YukkuriEntity child, PlacedHatEntity hat) {
        return AquaticLife.jumper(child) && Waters.brimAshore(hat, child) != null
                && (!Fetch.prefersLift(child) || !Fetch.canLift(owner, child, hat));
    }

    /** Her nearest young aboard that cannot get off the hull by itself: one that cannot hop (frail, shelled) or has no dry stand in
     *  hop reach ({@link #leavesByItself}) has to be taken up first. One already riding her head is carried already: it comes ashore with
     *  her and her braid sets it down there. */
    private YukkuriEntity dependentAboard(PlacedHatEntity hat) {
        for (var y : AquaticLife.riders(owner, hat)) if (!leavesByItself(y, hat)) return y;
        return null;
    }

    private boolean youngAboard(PlacedHatEntity hat) { return youngAboard(owner, hat); }

    private static boolean youngAboard(YukkuriEntity owner, PlacedHatEntity hat) {
        return !AquaticLife.riders(owner, hat).isEmpty();
    }

    @Override public void ended(IntentRunner.Result result) {
        if (leftCell != null && AquaticLife.ashore(owner)) {
            owner.forageTrip().pilfer().noteBare(leftCell, owner.level().getGameTime());
            GameplayLog.event(owner, "aquatic", "left bare water at={}", leftCell.toShortString());
            leftCell = null;
        }
        if (result == IntentRunner.Result.DONE) {
            boolean seeking = owner.family().headcount().seekingAny() || owner.kinWitness().seekingKin();
            owner.family().headcount().look();
            owner.family().headcount().meet();
            // the outing is over and has done her good: the next one waits until she is bored ashore again;
            // stepping off only to fetch a missing child cut the departure short rather than finishing an outing
            if (purpose == Purpose.COME && !seeking) owner.dailyLife().entertained(OUTING);
        }
        if (careChild != null && !careDone) owner.family().endBeckon();
        if (purpose == Purpose.CALL) {
            owner.family().endBeckon();
            var child = callChild();
            GameplayLog.event(owner, "aquatic", "fetch ended result={} child={} aboard={} distance={}", result, calling,
                    child != null && child.isPassenger(), child == null ? -1 : Math.round(owner.distanceTo(child)));
            return;
        }
        var held = AquaticLife.carried(owner);
        if (result != IntentRunner.Result.DONE && held != null) {
            owner.family().carry().finish(held, id() + "_ended");
        }
        if (result == IntentRunner.Result.DONE && (reclaim() || outOfReachNoticed))
            owner.speakCue("hat_recovered");
        // A landing that failed at the very stand she chose is one strike against it; the same stand striking out
        // GIVE_UP_AFTER episodes running (nothing else tried between) is given up on until she tries another (PD-29).
        if (!reclaim()) {
            if (AquaticLife.ashore(owner)) settled(owner);
            else if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) {
                for (var stand : tried) strike(owner, stand);
                if (landing != null) strike(owner, landing.stand());
            }
        }
        if (!reclaim()) return;
        var hat = AquaticLife.hat(owner);
        if (result == IntentRunner.Result.DONE) {
            GameplayLog.event(owner, "headwear", "reclaim done how={} custody={}", owner.life().custody().worn() ? "worn" : "aboard",
                    owner.life().custody().state());
            return;
        }
        if (result == IntentRunner.Result.EXHAUSTED && hat != null && !hat.isRemoved()) noticeOutOfReach();
        String reason = hat == null || hat.isRemoved() ? "lost" : result == IntentRunner.Result.INTERRUPTED ? "interrupted"
                : owner.level().getGameTime() > deadline() ? "unreachable" : "no_way";
        GameplayLog.event(owner, "headwear", "reclaim expired reason={} result={} hat={} form={} distance={}",
                reason, result, hat == null ? "none" : hat.getUUID(), hat == null ? "none" : AquaticGoal.form(hat),
                hat == null ? -1 : Math.round(hat.distanceTo(owner) * 10) / 10.0);
    }
}
