package io.github.longshou.mcyukkuri.play;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.WaitImpatience;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.PlayMotion;
import io.github.longshou.mcyukkuri.motor.TrampolineMotion;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Choice;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Contest;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Interruptible physical routes driven by {@link PlayWant} and {@link PlayMotion}. No route teleports or advances unloaded. */
public final class PlayLife {
    /** Where a finished body stands clear of the exit lane: a body width (.8) plus margin beside it and half a body past it. */
    private static final double ASIDE_X = 1.1, ASIDE_Z = .6;
    private static final double WAIT_SIDE_TRAMPOLINE = 2.1, WAIT_SIDE_OTHER = 1.7;
    private static final double[] WAIT_OFFSETS_Z = {0, -.8, .8};
    /** Maximum consecutive repeat passes on a single slide or tube before re-evaluating the park. */
    private static final int MAX_REPEAT_ROUNDS = 4;
    /** Maximum approach distance squared for a chosen facility (covers a full park from the owner's bench). */
    private static final double MAX_APPROACH_SQR = 24 * 24;
    private static final double MAX_VALID_SQR = 28 * 28;
    private static final int MAX_REMEMBERED_GIVEUPS = 16;
    /** Sulk window after giving up a wait before a now-free stray station may be retaken if no other station is in local scan. */
    private static final int GIVE_UP_HOLD_TICKS = 200;
    /** Brief beat hold after wait_give_up so its face/line settles visibly before switching directly to another free station. */
    private static final int WAIT_SWITCH_HOLD_TICKS = 20;
    /** The longest a wait is prolonged to let its impatience performance finish before the give-up. */
    private static final int IMPATIENCE_FINISH_TICKS = 60;
    /** A body that lost a station contest plays nowhere for this long: half the 600-tick session cap, so the winner is well into its first round. */
    private static final int LOSS_COOLDOWN = 300;
    /** The window of one interior waypoint (ticks). */
    private static final long INTERIOR_WAYPOINT_TICKS = 100;
    /** The aside is a suggested clear spot: pressed this long within a body width of it, the body stands where it is. */
    private static final int ASIDE_ARRIVE_TICKS = 10;
    /** A walk that ends within three blocks of the owner is not routed round the owner's body (its stand lies beside it). */
    private static final double OWNER_BERTH_SQR = 9;

    /** A station given up: boredom it was given up at, the sulk hold, and the tick the body's memory of it fades. */
    private record Skip(int boredom, long holdUntil, long forgetAt) {}
    /** A facility this body found itself too big for: body width at the attempt and the tick it forgets. */
    private record TooBig(double width, long until) {}
    /** Opening-probe sequence when a body discovers at the entrance that it does not fit. */
    private enum Probe { NONE, PUSH, REACT, BACK_STEP, BACK_OFF }
    private static final int PROBE_PUSH_MIN = 16, PROBE_PUSH_MAX = 40;
    private static final int PROBE_BACK_STEP_MAX = 30, PROBE_BACK_OFF_MIN = 45, PROBE_BACK_OFF_MAX = 70;
    private static final int PROBE_REACT_BOLD_FIRST = 45, PROBE_REACT_BOLD_SECOND = 35;
    private static final int PROBE_REACT_VAIN = 50, PROBE_REACT_PARENT = 65;

    /** The drive domain of the playground executor: one choice per facility. */
    public static final String DOMAIN = "play";

    private final YukkuriEntity entity;
    /** The memoised scan of {@link #scanned}: a cache of what stands near, not a decision. */
    private List<PlayBlockEntity> scan = List.of();
    private long scanAt = Long.MIN_VALUE;
    private BlockPos scanFrom;
    private boolean scanDay;
    private final Map<BlockPos, Skip> gaveUp = new HashMap<>();
    private final Map<BlockPos, Integer> refusedAt = new HashMap<>();
    private final Map<BlockPos, TooBig> tooBigAt = new HashMap<>();
    private Probe probe = Probe.NONE;
    private PlayFit.Reaction probeReaction;
    private UUID probeYoung;
    private int probeTicks, probeAttempt;
    private Vec3 probeMouth, probeBack, probeAside;
    private PlayBlockEntity facility, waitingFor;
    private BlockPos lastFacility;
    /** The station this body last won in a contest and the game time its win counts until (see {@link StationWin}). */
    private PlayBlockEntity wonStation;
    private long wonUntil;
    private List<Vec3> route = List.of();
    private List<Vec3> interiorLocal = List.of();
    private Vec3 waitStand;
    private final GoTo.Travel approachWalk = new GoTo.Travel();
    private long waypointDeadline, asideDeadline;
    private int cooldown, elapsed, waypoint, entryAt, interiorAt, bounces, rounds;
    /** Route index of the owner-side exit aside (-1 when the route has none); it is a suggested spot, not a strict target. */
    private int asideAt = -1;
    private int waitTicks, waitLimit, waitElapsed, lastWaitElapsed, waitSwitchTicks;
    /** A tub session: the route index of the seat (-1 elsewhere), the ticks soaked there and the state at the start of the soak. */
    private int soakAt = -1, soakTicks;
    private float soakHealth, soakUnease;
    private int soakWounds, soakJuice;
    private boolean soakHurt;
    private HouseRule soakRule;
    private int lastElapsed;
    private String refused, stopReason;
    private boolean completed, springing, peakVoiced, playVoiced, waitWatching, waitFaced, waitImpatient, waitImpatientRefused;

    public PlayLife(YukkuriEntity entity) { this.entity = entity; }

    public boolean active() { return facility != null; }
    /** Real occupancy authority: whether this body is the one actually playing {@code target} right now. */
    public boolean isPlayingAt(PlayBlockEntity target) { return facility == target; }
    /**
     * The facility itself carries the body through its own interior now (the slide chute, the tunnel, the trampoline bed, the tub
     * route), not the walk to it: its authored clip holds for that movement instead of the ground walk clip.
     */
    public boolean inFacilityMovement() {
        if (probe != Probe.NONE) return probe == Probe.PUSH;
        if (facility == null || waypoint <= entryAt) return false;
        return switch (facility.kind()) {
            case SLIDE -> waypoint - interiorAt == 6;
            case CERAMIC, POOL -> true;
            case TRAMPOLINE -> springing;
        };
    }
    public boolean waiting() { return waitingFor != null; }
    public boolean isWaitingFor(PlayBlockEntity target) { return waitingFor != null && waitingFor == target; }
    public boolean completed() { return completed; }
    public int bounces() { return bounces; }
    public int rounds() { return rounds; }
    public String refused() { return refused; }

    public void resetScan() { scanAt = Long.MIN_VALUE; }

    public void resetParkMemory() {
        lastFacility = null;
        gaveUp.clear();
        refusedAt.clear();
        cooldown = 0;
        scanAt = Long.MIN_VALUE;
    }

    private static double halfWidth(PlayBlock.Kind kind) {
        return switch (kind) {
            case TRAMPOLINE -> 1.25;
            case CERAMIC -> 1.05;
            case SLIDE -> 0.85;
            case POOL -> 1.15;
        };
    }

    private static double halfDepth(PlayBlock.Kind kind) {
        return switch (kind) {
            case TRAMPOLINE -> 1.25;
            case CERAMIC -> 1.45;
            case SLIDE -> 2.35;
            case POOL -> 1.15;
        };
    }

    /** World position of the entry approach point for {@code target}, used by strays walking to a playground. */
    public static Vec3 entryStand(PlayBlockEntity target) {
        Vec3 local = switch (target.kind()) {
            case CERAMIC -> new Vec3(0, 0, -2);
            case SLIDE -> new Vec3(0, 0, -2.8);
            case TRAMPOLINE -> new Vec3(0, 0, -1.7);
            case POOL -> new Vec3(0, 0, -1.8);
        };
        return PlayGeometry.world(target.getBlockPos(), target.facing(), local.x, local.y, local.z);
    }

    public String activityFace() {
        return waiting() && waitWatching && waitSwitchTicks == 0 ? waitWatchFace() : "";
    }

    /** The face of the watch at a facility's queue: a body this bored looks eager, the rest only stare. */
    private String waitWatchFace() { return StateOverrides.activity("play.wait_watch", entity.dailyLife().boredom() >= 75 ? "bored" : ""); }

    public String activity() {
        if (!active()) return Behaviors.IDLE;
        int rel = waypoint - interiorAt;
        return switch (facility.kind()) {
            case SLIDE -> rel == 6 ? Behaviors.SLIDE_DOWN : Behaviors.SLIDE_CLIMB;
            case TRAMPOLINE -> Behaviors.TRAMPOLINE;
            case POOL -> soaking() ? Behaviors.JUICE_SOAK : Behaviors.TUB_CLIMB;
            case CERAMIC -> Behaviors.TUNNEL;
        };
    }

    private boolean soaking() { return soakAt >= 0 && waypoint == soakAt; }

    private int waitBudget() {
        var personality = entity.life().personality();
        return Math.max(60, (int) Math.round(personality.waitingTicks() * (1.5 + personality.temperament().patient())));
    }

    /** The face first, so the line spoken over it extends its hold (the face never drops to the default before the words end). A beat is
     *  the performance's own next frame: it replaces its own previous beat whatever the tier. */
    private void emitBeat(String name, String face, String line, FaceRules.Tier tier, PlayBlock.Kind kind) {
        entity.forceReaction(face, "", tier);
        if (!"none".equals(line)) entity.speakCue(line);
        entity.beat(name, line, "kind=" + kind);
    }

    private void rememberGiveUp(BlockPos pos, int holdTicks) {
        if (gaveUp.size() >= MAX_REMEMBERED_GIVEUPS) gaveUp.clear();
        long now = entity.level().getGameTime();
        // A wary body keeps away from a yielded station for a while its own boldness sets (a timid one remembers longest), then forgets it.
        long memory = 1800 + Math.round(4200 * entity.life().personality().temperament().timid());
        gaveUp.put(pos.immutable(), new Skip(entity.dailyLife().boredom(), now + holdTicks, now + memory));
    }

    /** A finished session lets the body try again what it gave up, except a wary one: it keeps away from a station it yielded until its memory of it fades (see {@link #rememberGiveUp}). */
    private void forgetGiveUps() {
        if (!entity.life().personality().temperament().is(Temperament.Gate.WARY)) gaveUp.clear();
    }

    private boolean giveUpActive(BlockPos pos) {
        Skip s = gaveUp.get(pos);
        return s != null && entity.dailyLife().boredom() <= s.boredom() + 10;
    }

    private boolean giveUpHeld(BlockPos pos) {
        Skip s = gaveUp.get(pos);
        return s != null && entity.level().getGameTime() < s.holdUntil();
    }

    private boolean tooBigRemembered(BlockPos pos) {
        TooBig s = tooBigAt.get(pos);
        return s != null && entity.level().getGameTime() < s.until() && entity.getBbWidth() >= s.width() - 1e-3;
    }

    private void rememberTooBig(BlockPos pos) {
        if (tooBigAt.size() >= MAX_REMEMBERED_GIVEUPS) tooBigAt.clear();
        long until = entity.level().getGameTime() + PlayFit.cooldownTicks(entity.life().personality().temperament().timid());
        tooBigAt.put(pos.immutable(), new TooBig(entity.getBbWidth(), until));
    }

    /** True when {@code target} was refused, found too small, or recently given up on (still occupied, or within the post-give-up sulk hold). */
    public boolean avoids(PlayBlockEntity target) {
        var pos = target.getBlockPos();
        if (skipped(refusedAt, pos) || tooBigRemembered(pos)) return true;
        return giveUpActive(pos) && (target.occupiedByOther(entity) || giveUpHeld(pos));
    }

    private void rememberSkip(Map<BlockPos, Integer> map, BlockPos pos) {
        if (map.size() >= MAX_REMEMBERED_GIVEUPS) map.clear();
        map.put(pos.immutable(), entity.dailyLife().boredom());
    }

    private boolean skipped(Map<BlockPos, Integer> map, BlockPos pos) {
        Integer at = map.get(pos);
        return at != null && entity.dailyLife().boredom() <= at + 10;
    }

    public void clock() {
        // Expire these facts once, independently of how many executors compare the same facility.
        if (!gaveUp.isEmpty()) {
            long now = entity.level().getGameTime();
            gaveUp.values().removeIf(skip -> entity.dailyLife().boredom() > skip.boredom() + 10 || now >= skip.forgetAt());
        }
        if (!tooBigAt.isEmpty()) {
            long now = entity.level().getGameTime();
            tooBigAt.values().removeIf(s -> now >= s.until() || entity.getBbWidth() < s.width() - 1e-3);
        }
        if (!refusedAt.isEmpty()) refusedAt.values().removeIf(at -> entity.dailyLife().boredom() > at + 10);
        if (wonStation != null && wonStation() == null) wonStation = null;
        if (cooldown > (wonStation != null && entity.hasDelayedLine() ? 1 : 0)) cooldown--; // a contest winner claims its station first
        if (!active() && !waiting() && cooldown == 0 && !entity.outing().onOuting() && !entity.walkingToPlayground()) {
            refreshScan(entity.level().isDay());
        }
        if (active()) {
            if (elapsed == lastElapsed || !valid()) stop();
            lastElapsed = elapsed;
        } else if (waiting()) {
            if (waitElapsed == lastWaitElapsed || !waitValid()) stopWait("interrupted");
            lastWaitElapsed = waitElapsed;
        }
    }

    // ---- executor surface: offers are pure, the session is committed by beginOffer on the surviving tick

    /** One choice per facility: the use of it, or the wait beside it while another body is on it (the key does not change between the two). */
    public List<Desire> offers() {
        if (entity.level().isClientSide) return List.of();
        if (active() || waiting()) {
            if (!canContinue()) return List.of();
            var held = entity.drive().held();
            if (held != null && DOMAIN.equals(held.key().domain())) return List.of(held.desire());
            var at = active() ? facility : waitingFor;
            return List.of(offerAt(at, 75));
        }
        if (cooldown > 0 || entity.inert() || entity.groupInteraction().active() || entity.agitation().hunting()
                || Participation.distressed(entity)) return List.of();
        boolean outing = entity.outing().onOuting();
        boolean day = entity.level().isDay();
        List<PlayBlockEntity> candidates;
        var won = wonStation();
        if (outing) {
            candidates = entity.outing().parkPlayFacilities();
        } else {
            if (entity.walkingToPlayground() || !PlayWant.bodyReady(entity, true, false)
                    || entity.dailyLife().active() || entity.social().active()) return List.of();
            candidates = scanned(day);
            // A distant win stays the first choice of the ordinary playground walk. Admit it once the local scan reaches it.
            if (day && won != null && !candidates.contains(won)) return List.of();
        }
        var out = new ArrayList<Desire>();
        for (var f : candidates) {
            if (f.isRemoved() || skipped(refusedAt, f.getBlockPos()) || tooBigRemembered(f.getBlockPos())) continue;
            double score = PlayWant.preference(entity, f, lastFacility);
            if (score <= 0) continue;
            var pos = f.getBlockPos();
            if (f.occupiedByOther(entity)) {
                if (giveUpActive(pos)) continue;
                // Waiting for a taken station costs against a free one of nearly the same liking.
                score -= .12;
            } else if (giveUpActive(pos)) {
                // A wary body that gave a station up does not come back to it once the rival is gone, until it forgets.
                if (!outing && (giveUpHeld(pos) || entity.life().personality().temperament().is(Temperament.Gate.WARY))) continue;
                score -= .5;
            }
            // A station this body just won comes first, ahead of what its gaze happens to score highest.
            if (f == won) score += 2;
            out.add(offerAt(f, 55 + 20 * score));
        }
        return out;
    }

    private Desire offerAt(PlayBlockEntity f, double score) {
        var pos = f.getBlockPos();
        return Desire.offer(DOMAIN, "facility", pos, Math.max(1, score), 0, Tier.ORDINARY,
                () -> List.of(pos, f.isRemoved() ? "gone" : f.occupiedByOther(entity)), () -> "play " + f.kind());
    }

    public Commitment commitment() { return active() ? Commitment.HARD : waiting() ? Commitment.SOFT : Commitment.NONE; }

    /** The last scan refreshed by {@link #clock()}; pure read for offer collection. */
    private List<PlayBlockEntity> scanned(boolean day) {
        return scanDay == day ? scan : List.of();
    }

    private void refreshScan(boolean day) {
        long now = entity.level().getGameTime();
        var at = entity.blockPosition();
        long span = PlayWant.wants(entity) || PlayWant.wantsTub(entity) ? 40 : 160;
        if (scanAt == Long.MIN_VALUE || now - scanAt >= span || scanDay != day || !at.equals(scanFrom)) {
            scan = scanLocal(at, day);
            scanAt = now;
            scanFrom = at;
            scanDay = day;
        }
    }

    private List<PlayBlockEntity> scanLocal(BlockPos center, boolean day) {
        var candidates = new ArrayList<PlayBlockEntity>();
        for (var pos : BlockPos.betweenClosed(center.offset(-8, -1, -8), center.offset(8, 1, 8))) {
            if (!entity.level().hasChunkAt(pos)) continue;
            if (entity.level().getBlockEntity(pos) instanceof PlayBlockEntity found) {
                // Strays leave playgrounds at night (a wounded body still uses a tub at any hour).
                if (!day && found.kind() != PlayBlock.Kind.POOL) continue;
                candidates.add(found);
            }
        }
        return candidates;
    }

    /** The surviving tick of a won offer: wait beside a taken station, or stage the contest the station asks for, or take it. */
    public boolean beginOffer(Desire offer) {
        if (!(offer.target() instanceof BlockPos pos) || !(entity.level().getBlockEntity(pos) instanceof PlayBlockEntity target)
                || target.isRemoved()) return false;
        // No clear, reachable stand beside the taken station is the blocked wait's give-up, so the chooser re-ranks instead of re-picking it.
        if (target.occupiedByOther(entity)) { if (beginWait(target)) return true; rememberGiveUp(pos, GIVE_UP_HOLD_TICKS); return false; }
        if (giveUpActive(pos)) gaveUp.remove(pos);
        // The bout took the body: this is no session, so the goal does not start.
        if (contestsStation(target)) return false;
        if (begin(target)) return true;
        if (!"cooldown".equals(refused) && !"occupied".equals(refused)) {
            rememberSkip(refusedAt, pos);
            if (entity.outing().onOuting()) {
                GameplayLog.limited(entity, "play", "park_refused:" + refused, 600,
                        "outing play refused reason={} kind={} at={}", refused, target.kind(), pos);
            }
        }
        return false;
    }

    public ExecutorGate.Step advance() {
        tickGoal();
        return active() || waiting() ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
    }

    /** True when no facility in {@code facilities} is both wanted and still untried/unexhausted. */
    public boolean parkExhausted(List<PlayBlockEntity> facilities) {
        for (var f : facilities) {
            if (f.isRemoved() || !PlayWant.wants(entity, f)) continue;
            if (skipped(refusedAt, f.getBlockPos()) || tooBigRemembered(f.getBlockPos())) continue;
            if (f.occupiedByOther(entity) && giveUpActive(f.getBlockPos())) continue;
            return false;
        }
        return true;
    }

    /**
     * Two bored adults in sight of each other who both want one free station do not race for it: they stage a contest at it (a bout
     * that stands both down), and the verdict lands in {@link #contested}. An occupied station is not contested; it is waited for.
     */
    private boolean contestsStation(PlayBlockEntity target) {
        if (entity.outing().onOuting() || target.kind() == PlayBlock.Kind.POOL) return false;
        var prize = new StationPrize(target);
        var pos = target.getBlockPos();
        var center = Vec3.atCenterOf(pos);
        return entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(6), o -> {
            if (o == entity || !Participation.partnerHolds(entity, o, Participation.Kind.CONTEST, false)
                    || o.outing().onOuting() || o.playLife().active() || o.playLife().waiting() || o.playLife().cooldown != 0)
                return false;
            var held = o.drive().held();
            if (held != null && DOMAIN.equals(held.key().domain()) && !pos.equals(held.key().target())) return false;
            return o.distanceToSqr(center) <= MAX_APPROACH_SQR && Senses.sees(entity, o)
                    && Senses.sees(o, center, p -> PlayBlock.facility(entity.level(), p) == target, Cue.Need.PLAY)
                    && PlayWant.wants(o, target);
        }).stream().anyMatch(rival -> entity.groupInteraction().contest(rival, prize));
    }

    /**
     * The verdict of a station contest: the winner starts its session after its smug beat; the loser lets this station be, sulks for
     * {@link #LOSS_COOLDOWN} ticks without playing anywhere and, once the station is free again, may take its turn. The wait is the
     * play cooldown, not the scan wait: a stray's walk to a playground zeroes the scan wait ({@code RoamingGoal.resetScan}), so the
     * station's first face would paint over the smug beat at once.
     */
    public void contested(PlayBlockEntity target, boolean won, UUID rival) {
        cooldown = won ? Contest.GLOAT_TICKS : LOSS_COOLDOWN;
        if (!won) rememberGiveUp(target.getBlockPos(), LOSS_COOLDOWN);
        if (won) {
            wonStation = target;
            wonUntil = StationWin.until(entity.level().getGameTime(), Contest.GLOAT_TICKS);
        }
        GameplayLog.event(entity, "play", "contested station {} kind={} at={} rival={} boredom={}", won ? "won" : "yielded",
                target.kind(), target.getBlockPos(), rival, entity.dailyLife().boredom());
    }

    /**
     * The station this body just won, while the win still counts: it is the first choice of the next pick (and counts as seen, since
     * the body knows where the thing it won is) but is not reserved. A third body may take it, then the ordinary wait budget applies;
     * the loser and others keep their ordinary access. Null once played, refused, given up, unwanted or out of time.
     */
    public PlayBlockEntity wonStation() {
        if (wonStation == null) return null;
        boolean present = !wonStation.isRemoved() && wonStation.getLevel() == entity.level();
        var pos = wonStation.getBlockPos();
        boolean skipped = present && (giveUpActive(pos) || skipped(refusedAt, pos));
        if (StationWin.carries(entity.level().getGameTime(), wonUntil, present, present && PlayWant.wants(entity, wonStation), skipped)) {
            return wonStation;
        }
        return null;
    }

    /** Stand beside an occupied facility and watch the player on it without reserving the facility. */
    public boolean beginWait(PlayBlockEntity target) {
        if (active() || waiting() || cooldown > 0) return false;
        if (target.getLevel() != entity.level() || target.isRemoved()) return false;
        if (!PlayWant.wants(entity, target)) return false;
        if (giveUpActive(target.getBlockPos())) return false;
        if (entity.distanceToSqr(Vec3.atCenterOf(target.getBlockPos())) > MAX_APPROACH_SQR) return false;
        Vec3 stand = findWaitStand(target);
        if (stand == null) return false;
        entity.social().stop();
        waitingFor = target;
        waitStand = stand;
        waitTicks = 0;
        waitLimit = waitBudget();
        waitWatching = false;
        waitFaced = false;
        waitImpatient = waitImpatientRefused = false;
        waitElapsed = 0;
        lastWaitElapsed = -1;
        waitSwitchTicks = 0;
        GameplayLog.limited(entity, "play", "wait_start:" + target.kind(), 600,
                "facility wait started kind={} at={} budget={} boredom={}",
                target.kind(), target.getBlockPos(), waitLimit, entity.dailyLife().boredom());
        return true;
    }

    private boolean clearOfOthers(Vec3 at) {
        var level = entity.level();
        var box = entity.getBoundingBox().move(at.subtract(entity.position()));
        var below = BlockPos.containing(at).below();
        return level.noCollision(entity, box)
                && level.getEntitiesOfClass(YukkuriEntity.class, box.inflate(.1, 0, .1), o -> o != entity).isEmpty()
                && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    private Vec3 findWaitStand(PlayBlockEntity target) {
        double sideX = target.kind() == PlayBlock.Kind.TRAMPOLINE ? WAIT_SIDE_TRAMPOLINE : WAIT_SIDE_OTHER;
        int preferred = preferredSide(target);
        for (int s : new int[]{preferred, -preferred}) {
            for (double z : WAIT_OFFSETS_Z) {
                var candidate = PlayGeometry.world(target.getBlockPos(), target.facing(), s * sideX, 0, z);
                if (!clearOfOthers(candidate)) continue;
                var path = entity.getNavigation().createPath(BlockPos.containing(candidate), 0);
                if (path != null && path.canReach()) return candidate;
            }
        }
        return null;
    }

    /** Side of {@code target} toward the escorting owner when on an outing, else toward the body's own side. */
    private int preferredSide(PlayBlockEntity target) {
        Vec3 ref = entity.outing().onOuting() ? entity.outing().ownerPosition() : entity.position();
        if (ref != null) {
            double lx = PlayGeometry.local(target.getBlockPos(), target.facing(), ref).x;
            if (Math.abs(lx) > 0.2) return lx >= 0 ? 1 : -1;
        }
        return (entity.getUUID().hashCode() & 1) == 0 ? 1 : -1;
    }

    private boolean waitValid() {
        return waiting() && PlayWant.wants(entity, waitingFor) && !waitingFor.isRemoved()
                && waitingFor.getLevel() == entity.level()
                && entity.level() instanceof ServerLevel level && level.hasChunkAt(waitingFor.getBlockPos())
                && level.getBlockEntity(waitingFor.getBlockPos()) == waitingFor
                && (!entity.outing().onOuting() || (entity.outing().parkFacilities().contains(waitingFor)
                        && !entity.outing().calledByOwner() && !entity.outing().tired()))
                && entity.distanceToSqr(Vec3.atCenterOf(waitingFor.getBlockPos())) < MAX_VALID_SQR;
    }

    private void tickWait() {
        if (entity.outing().onOuting() && entity.outing().calledByOwner()) {
            emitBeat("called_home", "surprise", "none", FaceRules.Tier.SHORT, waitingFor.kind());
            stopWait("called");
            return;
        }
        if (!waitValid()) { stopWait("interrupted"); return; }
        waitElapsed++;
        if (waitSwitchTicks > 0) {
            if (--waitSwitchTicks > 0 || entity.beatPending()) return;
            stopWait("patience");
            return;
        }
        if (!waitingFor.occupiedByOther(entity)) {
            var target = waitingFor;
            stopWait("free");
            if (PlayWant.wants(entity, target)) begin(target);
            return;
        }
        double dist = waitStand.subtract(entity.position()).horizontalDistance();
        if (dist > .35) {
            var result = SurfaceApproach.walkResult(entity, waitStand, null, 1.0);
            if (result == SurfaceApproach.Result.BLOCKED) {
                var from = waitingFor.getBlockPos();
                rememberGiveUp(from, GIVE_UP_HOLD_TICKS);
                stopWait("blocked");
                return;
            }
            return;
        }
        if (!waitWatching && !clearOfOthers(waitStand)) {
            Vec3 alt = findWaitStand(waitingFor);
            if (alt != null) { waitStand = alt; return; }
            var from = waitingFor.getBlockPos();
            rememberGiveUp(from, GIVE_UP_HOLD_TICKS);
            stopWait("blocked");
            return;
        }
        SurfaceApproach.stopWalking(entity);
        Vec3 focus = watchFocus(waitingFor);
        entity.getLookControl().setLookAt(focus.x, focus.y, focus.z, 30, 35);
        if (!waitFaced) {
            PlayMotion.faceToward(entity, focus);
            waitFaced = true;
        }
        if (!waitWatching) {
            waitWatching = true;
            String face = waitWatchFace();
            String line = entity.life().personality().temperament().patient() >= Temperament.TOP35 ? "wait_turn" : "none";
            emitBeat("wait_watch", face, line, FaceRules.Tier.SHORT, waitingFor.kind());
        }
        if (++waitTicks >= waitLimit) {
            // The give-up does not cut the impatience performance it follows: that beat is seen to its end (bounded).
            if (waitImpatient && waitTicks < waitLimit + IMPATIENCE_FINISH_TICKS && entity.hasReaction()
                    && entity.reactionEntry().startsWith("anger.wait_impatient")) return;
            double patient = entity.life().personality().temperament().patient();
            if (!waitImpatient && waitImpatientRefused) {
                GameplayLog.event(entity, "play", "play beat=wait_impatient dropped=held kind={} waited={}/{}", waitingFor.kind(), waitTicks, waitLimit);
            }
            emitBeat("wait_give_up", patient < Temperament.LOW35 ? "hmph" : "dull", "mood_bad", FaceRules.Tier.MEDIUM, waitingFor.kind());
            rememberGiveUp(waitingFor.getBlockPos(), GIVE_UP_HOLD_TICKS);
            waitSwitchTicks = WAIT_SWITCH_HOLD_TICKS;
        } else if (!waitImpatient && waitTicks >= WaitImpatience.triggerTick(entity, waitLimit)) {
            // A refusal (a longer hold, a bound clip, a neighbour's turn on the floor) does not consume the beat: it is retried each tick until the hold ends.
            var beat = WaitImpatience.audible(entity) ? WaitImpatience.perform(entity) : null;
            if (beat != null) {
                waitImpatient = true;
                entity.beat("wait_impatient", beat.line(), "kind=" + waitingFor.kind());
            } else {
                waitImpatientRefused = true;
            }
        }
    }

    /** The escorting owner's body when the walk does not end beside it: the route then goes round it (it is no obstacle to ground navigation). */
    private Entity routeAroundOwner(Vec3 target) {
        var owner = entity.outing().escortBody();
        return owner != null && owner.distanceToSqr(target) > OWNER_BERTH_SQR ? owner : null;
    }

    private Vec3 watchFocus(PlayBlockEntity target) {
        UUID occupant = target.occupant();
        if (occupant != null && entity.level() instanceof ServerLevel server
                && server.getEntity(occupant) instanceof YukkuriEntity bouncer && bouncer.isAlive()) {
            return bouncer.getEyePosition();
        }
        return target.getBlockPos().getCenter().add(0, PlayBlock.BED_HEIGHT + .5, 0);
    }

    private void stopWait(String reason) {
        if (waitingFor != null && reason != null) {
            GameplayLog.limited(entity, "play", "wait_ended:" + reason, 600,
                    "facility wait ended kind={} reason={} at={} waited={}/{} boredom={}",
                    waitingFor.kind(), reason, waitingFor.getBlockPos(), waitTicks, waitLimit, entity.dailyLife().boredom());
        }
        waitingFor = null; waitStand = null; waitTicks = waitLimit = waitElapsed = waitSwitchTicks = 0; lastWaitElapsed = -1;
        waitWatching = waitFaced = waitImpatient = waitImpatientRefused = false;
        SurfaceApproach.stopWalking(entity);
    }

    /** Builds the full waypoint list (shell-clearing approach + interior + owner-side exit aside) and sets {@code entryAt}/{@code interiorAt}. */
    private List<Vec3> buildRoute(PlayBlockEntity target, List<Vec3> local) {
        var approach = PlayMotion.approachWaypoints(entity, target.getBlockPos(), target.facing(),
                halfWidth(target.kind()), halfDepth(target.kind()), local.getFirst());
        if (approach.isEmpty()) return List.of();
        entryAt = approach.size() - 1;
        asideAt = -1;
        var points = new ArrayList<Vec3>(approach);
        Vec3 firstWorld = PlayGeometry.world(target.getBlockPos(), target.facing(),
                local.getFirst().x, local.getFirst().y, local.getFirst().z);
        if (points.getLast().distanceToSqr(firstWorld) > 0.04) {
            points.add(firstWorld);
            interiorAt = points.size() - 1;
        } else {
            interiorAt = entryAt;
        }
        for (int i = 1; i < local.size(); i++) {
            var v = local.get(i);
            points.add(PlayGeometry.world(target.getBlockPos(), target.facing(), v.x, v.y, v.z));
        }
        if (target.kind() == PlayBlock.Kind.CERAMIC || target.kind() == PlayBlock.Kind.TRAMPOLINE
                || target.kind() == PlayBlock.Kind.SLIDE) {
            var exit = local.getLast();
            double zDir = exit.z >= 0 ? 1.0 : -1.0;
            int side = preferredSide(target);
            outer:
            for (int s : new int[]{side, -side}) {
                for (double dx : new double[]{ASIDE_X, 1.7, 1.1}) {
                    for (double dz : new double[]{ASIDE_Z, 0.7}) {
                        var aside = PlayGeometry.world(target.getBlockPos(), target.facing(),
                                s * dx, exit.y, exit.z + zDir * dz);
                        if (clearOfOthers(aside) && !PlayMotion.unsafeDropAt(entity, aside, target.getBlockPos().getY())) {
                            points.add(aside);
                            asideAt = points.size() - 1;
                            break outer;
                        }
                    }
                }
            }
        }
        return points;
    }

    private List<Vec3> ceramicLocal(PlayBlockEntity target) {
        // Symmetric tunnel: enter from whichever mouth is closer to where the body currently stands; floor slab top is 3/16.
        double floorY = 3 / 16.0;
        double bz = PlayGeometry.local(target.getBlockPos(), target.facing(), entity.position()).z;
        if (bz > 0) {
            return List.of(new Vec3(0, 0, 2), new Vec3(0, floorY, 1), new Vec3(0, floorY, 0), new Vec3(0, floorY, -1), new Vec3(0, 0, -2));
        }
        return List.of(new Vec3(0, 0, -2), new Vec3(0, floorY, -1), new Vec3(0, floorY, 0), new Vec3(0, floorY, 1), new Vec3(0, 0, 2));
    }

    public boolean begin(PlayBlockEntity target) {
        if (active() || cooldown > 0) return refuse("cooldown");
        if (!PlayWant.bodyReady(entity, target.kind() == PlayBlock.Kind.POOL, false)) return refuse("unfit");
        if (target.getLevel() != entity.level() || target.isRemoved()) return refuse("gone");
        if (target.kind() == PlayBlock.Kind.TRAMPOLINE
                && (!entity.childhood().canJump() || BodyAbility.cannotSpring(entity))) return refuse("cannot_jump");
        if (entity.distanceToSqr(Vec3.atCenterOf(target.getBlockPos())) > MAX_APPROACH_SQR) return refuse("far");
        if (tooBigRemembered(target.getBlockPos())) return refuse("too_big");
        JuiceTub.Seat seat = null;
        boolean hurt = false;
        if (target.kind() == PlayBlock.Kind.POOL) {
            if (target.juice() == 0) return refuse("tub_empty");
            boolean poolTooBig = !PlayFit.fits(target.kind().id, entity.getBbWidth(), entity.getBbHeight());
            if (!poolTooBig) {
                var seats = JuiceTub.seatsFor(JuiceTub.layout(), entity.getBbWidth(), target.juice());
                if (seats.isEmpty()) return refuse("tub_shallow");
                seat = seats.get(Math.floorMod(entity.getUUID().hashCode(), seats.size()));
            }
            hurt = entity.body().hasJuiceTreatableWound();
            soakRule = null;
            if (!tubPermitted(hurt)) return refuse("house_rule");
        }
        var tub = seat == null ? null : JuiceTub.route(JuiceTub.layout(), seat);
        int localSeatAt = tub == null ? -1 : tub.seat();
        var local = switch (target.kind()) {
            case CERAMIC -> ceramicLocal(target);
            case SLIDE -> List.of(new Vec3(0, 0, -2.8), new Vec3(0, .25, -1.9), new Vec3(0, .5, -1.4),
                    new Vec3(0, .75, -.9), new Vec3(0, 1, -.4), new Vec3(0, 1, 0), new Vec3(0, 0, 2.8));
            case TRAMPOLINE -> List.of(new Vec3(0, 0, -1.7), new Vec3(0, PlayBlock.BED_HEIGHT, 0),
                    new Vec3(0, 0, Math.max(1.7, PlayBlock.RIM_RADIUS + entity.getBbWidth() / 2.0 + .22)));
            case POOL -> tub != null ? tub.points().stream().map(p -> new Vec3(p[0], p[1], p[2])).toList()
                    : List.of(new Vec3(0, 0, (JuiceTub.layout().stoolFrontZ() - 4) / 16.0),
                            new Vec3(0, 0, JuiceTub.layout().stoolFrontZ() / 16.0));
        };
        var points = buildRoute(target, local);
        if (points.isEmpty()) return refuse("blocked");
        if (hasUnsafeDrop(target, local, points, entryAt)) return refuse("unsafe_drop");
        var first = points.getFirst();
        var path = entity.getNavigation().createPath(BlockPos.containing(first), 0);
        if (path == null || !path.canReach()) return refuse("blocked");
        if (!target.claim(entity)) return refuse("occupied");
        entity.social().stop();
        facility = target;
        wonStation = null;
        interiorLocal = local;
        route = points;
        elapsed = waypoint = bounces = rounds = 0;
        waypointDeadline = asideDeadline = 0;
        approachWalk.stop();
        completed = springing = peakVoiced = playVoiced = false;
        stopReason = null;
        soakAt = localSeatAt < 0 ? -1 : interiorAt + localSeatAt;
        soakTicks = 0;
        soakHurt = hurt;
        lastElapsed = -1;
        boolean firstOrNew = lastFacility == null || !lastFacility.equals(target.getBlockPos());
        String chooseFace = target.kind() == PlayBlock.Kind.POOL && hurt ? "teary"
                : entity.dailyLife().boredom() >= 60 ? "sparkle" : "happy";
        String chooseLine = target.kind() == PlayBlock.Kind.POOL && hurt ? "none" : firstOrNew ? "toy" : "none";
        emitBeat("choose_facility", chooseFace, chooseLine, FaceRules.Tier.SHORT, target.kind());
        GameplayLog.event(entity, "play", "facility session started kind={} at={} energy={} boredom={}",
                target.kind(), target.getBlockPos(), entity.life().energy(), entity.dailyLife().boredom());
        return true;
    }

    private boolean hasUnsafeDrop(PlayBlockEntity target, List<Vec3> local, List<Vec3> points, int entryIdx) {
        if (entryIdx + 1 < points.size()) {
            Vec3 from = points.get(entryIdx), to = points.get(entryIdx + 1);
            if (PlayMotion.segmentHasUnsafeDrop(entity, from, to, from.y)) return true;
        }
        if (target.kind() == PlayBlock.Kind.TRAMPOLINE) {
            Vec3 exit = local.getLast();
            Vec3 farWorld = PlayGeometry.world(target.getBlockPos(), target.facing(), exit.x, exit.y, exit.z);
            if (PlayMotion.unsafeDropAt(entity, farWorld, target.getBlockPos().getY())) return true;
        }
        return false;
    }

    private boolean tubPermitted(boolean hurt) {
        HouseRule rule = JuiceTub.tubRule(hurt);
        double pressure = tubPressure(hurt);
        var choice = entity.pet().conscience().tempted(rule, pressure, 1);
        if (!JuiceTub.permitsSoak(choice)) {
            if (choice == Choice.HOLD) entity.pet().conscience().showHold(rule, pressure, null);
            GameplayLog.limited(entity, "play", "tub_rule:" + rule.key(), 1200,
                    "tub refused by house rule rule={} choice={} hurt={} obedience={}",
                    rule.key(), choice, hurt, entity.pet().obedience());
            return false;
        }
        if (choice == Choice.BREAK) soakRule = rule;
        return true;
    }

    private double tubPressure(boolean hurt) {
        return hurt
                ? Math.max(entity.body().condition().painSeverity() / 3.0, 1 - entity.body().healthRatio())
                : Math.max(entity.dailyLife().boredom() / 100.0, entity.mind().unease() / 100.0);
    }

    private boolean refuse(String reason) { refused = reason; return false; }

    private boolean valid() {
        return active() && PlayWant.bodyReady(entity, facility.kind() == PlayBlock.Kind.POOL, true)
                && !(facility.kind() == PlayBlock.Kind.TRAMPOLINE && BodyAbility.cannotSpring(entity))
                && elapsed < (facility.kind() == PlayBlock.Kind.POOL ? 600 + JuiceTub.SOAK_TICKS : 600)
                && !facility.isRemoved() && facility.getLevel() == entity.level()
                && entity.level() instanceof ServerLevel level && level.hasChunkAt(facility.getBlockPos())
                && level.getBlockEntity(facility.getBlockPos()) == facility
                && (!entity.outing().onOuting() || entity.outing().parkFacilities().contains(facility)
                        || (springing && entity.outing().calledByOwner()))
                && entity.distanceToSqr(Vec3.atCenterOf(facility.getBlockPos())) < MAX_VALID_SQR;
    }

    public boolean canContinue() { return active() ? valid() || exitingTunnel() : waitValid(); }

    private boolean insideTunnel() {
        if (facility == null || facility.kind() != PlayBlock.Kind.CERAMIC || waypoint <= entryAt) return false;
        var pos = entity.blockPosition();
        return PlayBlock.facility(entity.level(), pos) == facility
                && !entity.level().getBlockState(pos).isPathfindable(PathComputationType.LAND);
    }

    private boolean exitingTunnel() {
        return insideTunnel() && entity.isAlive() && !entity.isPassenger() && !entity.life().isSleeping()
                && elapsed < 600 + 120
                && !facility.isRemoved() && facility.getLevel() == entity.level()
                && entity.level() instanceof ServerLevel level && level.hasChunkAt(facility.getBlockPos())
                && level.getBlockEntity(facility.getBlockPos()) == facility;
    }

    private Vec3 nearestTunnelExit() {
        double localZ = PlayGeometry.local(facility.getBlockPos(), facility.facing(), entity.position()).z;
        return PlayGeometry.world(facility.getBlockPos(), facility.facing(), 0, 0, localZ >= 0 ? 2.0 : -2.0);
    }

    private void crawlOutOfTunnel(String reason) {
        if (stopReason == null) stopReason = reason;
        elapsed++;
        var exit = nearestTunnelExit();
        entity.getLookControl().setLookAt(exit.x, entity.getEyeY(), exit.z, 25, 25);
        PlayMotion.routeStep(entity, exit, 1.0);
    }

    boolean springingAt(BlockPos root) {
        return springing && stopReason == null && facility != null && facility.getBlockPos().equals(root);
    }

    boolean stoppingAt(BlockPos root) {
        return springing && stopReason != null && facility != null && facility.getBlockPos().equals(root);
    }

    private String trampolineStopReason() {
        if (BodyAbility.cannotSpring(entity)) return "frail";
        if (entity.outing().onOuting() && (!entity.outing().parkFacilities().contains(facility) || entity.outing().calledByOwner()))
            return "called";
        if (PlayWant.tired(entity)) return "tired";
        if (entity.mind().unease() >= PlayWant.scareCeiling(entity)) return "scared";
        if (entity.dailyLife().boredom() <= PlayWant.boredomFloor(entity)) return "enough";
        if (bounces >= 10 && hasBetterFreeAlternative(facility)) return "switch";
        return null;
    }

    private void markTrampolineStop(String reason) {
        if (stopReason != null) return;
        stopReason = reason;
        String face = switch (reason) {
            case "enough" -> "satisfied";
            case "tired" -> "sleepy";
            case "scared" -> "afraid";
            case "called" -> "surprise";
            case "switch" -> "happy";
            default -> "teary";
        };
        String line = "scared".equals(reason) ? "uneasy" : "none";
        String beat = "called".equals(reason) ? "called_home" : "stop_" + reason;
        emitBeat(beat, face, line, FaceRules.Tier.SHORT, PlayBlock.Kind.TRAMPOLINE);
    }

    void trampolineBounced() {
        bounces++;
        entity.life().spendEnergy(2);
        entity.dailyLife().entertained(3);
        double timid = entity.life().personality().temperament().timid();
        if (timid >= Temperament.TOP35) entity.mind().add((float) (timid * 5), "trampoline_height");
        entity.mind().felt(EmotionEvent.PLAYED);
        String reason = trampolineStopReason();
        if (reason != null) {
            markTrampolineStop(reason);
        } else if (bounces == 3 && !peakVoiced) {
            peakVoiced = true;
            String peakFace = entity.life().personality().temperament().is(Temperament.Gate.BOLD) ? "open_smile" : "happy";
            emitBeat("peak", peakFace, "glow", FaceRules.Tier.SHORT, PlayBlock.Kind.TRAMPOLINE);
        } else {
            emitBeat("bounce", "happy", "none", FaceRules.Tier.SHORT, PlayBlock.Kind.TRAMPOLINE);
        }
    }

    private boolean someoneWaitingFor(PlayBlockEntity target) {
        var box = entity.getBoundingBox().inflate(6, 2, 6);
        return !entity.level().getEntitiesOfClass(YukkuriEntity.class, box,
                o -> o != entity && o.isAlive() && o.playLife().isWaitingFor(target)).isEmpty();
    }

    private boolean hasBetterFreeAlternative(PlayBlockEntity current) {
        if (!entity.outing().onOuting()) return false;
        double repeatScore = PlayWant.preference(entity, current, current.getBlockPos());
        for (var other : entity.outing().parkFacilities()) {
            if (other == current || other.isRemoved() || other.occupiedByOther(entity)) continue;
            if (skipped(refusedAt, other.getBlockPos()) || giveUpActive(other.getBlockPos())) continue;
            if (PlayWant.preference(entity, other, current.getBlockPos()) > repeatScore) return true;
        }
        return false;
    }

    public void tickGoal() {
        if (waiting()) { tickWait(); return; }
        if (active() && entity.outing().onOuting() && entity.outing().calledByOwner() && !springing) {
            if (stopReason == null) emitBeat("called_home", "surprise", "none", FaceRules.Tier.SHORT, facility.kind());
            if (exitingTunnel()) { crawlOutOfTunnel("called"); return; }
            stopReason = "called";
            stop();
            return;
        }
        if (!valid()) {
            if (exitingTunnel()) {
                String why = entity.life().nutrition() < 15 ? "hungry"
                        : Participation.distressed(entity) ? "distressed" : "interrupted";
                crawlOutOfTunnel(why);
                return;
            }
            stop();
            return;
        }
        if (stopReason != null && insideTunnel()) {
            if (exitingTunnel()) { crawlOutOfTunnel(stopReason); return; }
            stop();
            return;
        }
        if (stopReason != null && !insideTunnel() && facility.kind() == PlayBlock.Kind.CERAMIC) {
            stop();
            return;
        }
        elapsed++;
        if (probe != Probe.NONE) { tickTooBigProbe(); return; }
        Vec3 target = route.get(waypoint);
        double distance = target.subtract(entity.position()).horizontalDistance();
        entity.getLookControl().setLookAt(target.x, entity.getEyeY(), target.z, 25, 25);
        int rel = waypoint - interiorAt;
        boolean trampoline = facility.kind() == PlayBlock.Kind.TRAMPOLINE;
        if (soaking() && distance < .22 && Math.abs(entity.getY() - target.y) < .6) {
            if (soak()) { waypoint++; waypointDeadline = asideDeadline = 0; }
            return;
        }
        if (trampoline && rel == 1) {
            if (springing) {
                if (stopReason == null) {
                    String liveStop = trampolineStopReason();
                    if ("called".equals(liveStop) || "frail".equals(liveStop)) markTrampolineStop(liveStop);
                }
                if (!entity.onGround() || stopReason == null) {
                    if (entity.onGround() && entity.getDeltaMovement().y <= 0 && stopReason == null) {
                        TrampolineMotion.hop(entity);
                    } else {
                        TrampolineMotion.steady(entity);
                    }
                    return;
                }
                springing = false;
                if (entity.getDeltaMovement().y <= 0) TrampolineMotion.hop(entity);
                waypoint++; waypointDeadline = asideDeadline = 0;
                target = route.get(waypoint);
                distance = target.subtract(entity.position()).horizontalDistance();
                rel = waypoint - interiorAt;
            } else if (distance < .22 && PlayBlock.onTrampolineBed(entity)) {
                entity.getNavigation().stop();
                if (entity.motor().current() == null) {
                    springing = true;
                    stopReason = null;
                    peakVoiced = false;
                    TrampolineMotion.hop(entity);
                    String mountFace = entity.life().personality().temperament().timid() >= Temperament.TOP35 ? "confused" : "happy";
                    emitBeat("mount", mountFace, "none", FaceRules.Tier.SHORT, PlayBlock.Kind.TRAMPOLINE);
                }
                return;
            }
        }
        boolean leavingTrampoline = trampoline && rel == 2;
        if (leavingTrampoline && distance < .22 && !entity.onGround()) {
            TrampolineMotion.steady(entity);
            return;
        }
        if (!playVoiced && facility.kind() == PlayBlock.Kind.SLIDE && rel == 6) {
            playVoiced = true;
            boolean bold = entity.life().personality().temperament().is(Temperament.Gate.BOLD);
            emitBeat("play", bold ? "open_smile" : "happy", bold ? "glow" : "none", FaceRules.Tier.SHORT, PlayBlock.Kind.SLIDE);
        } else if (!playVoiced && facility.kind() == PlayBlock.Kind.CERAMIC && rel == 2) {
            playVoiced = true;
            emitBeat("play", "happy", "none", FaceRules.Tier.SHORT, PlayBlock.Kind.CERAMIC);
        }
        double arriveDist = waypoint <= entryAt ? .45 : .22;
        // A peer may settle on the few centimetres of the exit aside: the body stands where it is rather than pressing on.
        boolean asideReached = false;
        if (waypoint == asideAt && distance < arriveDist + entity.getBbWidth()) {
            long now = entity.level().getGameTime();
            if (asideDeadline == 0) asideDeadline = now + ASIDE_ARRIVE_TICKS;
            else if (now >= asideDeadline) asideReached = true;
        }
        if ((distance < arriveDist || asideReached) && Math.abs(entity.getY() - target.y) < .6 && !(trampoline && rel == 1)
                && (!leavingTrampoline || PlayBlock.facility(entity.level(), entity.getOnPos()) != facility)) {
            waypoint++; waypointDeadline = asideDeadline = 0;
            if (waypoint >= route.size()) {
                finishPass(trampoline);
                return;
            }
            if (!entity.life().spendEnergy(.5f)) { stop(); return; }
            target = route.get(waypoint);
            rel = waypoint - interiorAt;
            distance = target.subtract(entity.position()).horizontalDistance();
        }
        // Approach phase (up to the standoff in front of the mouth): walk via GoTo.Travel around the shell, giving the
        // escorting owner's body a berth. The mouth and the interior are the body's own gait below.
        if (waypoint <= entryAt) {
            Vec3 aim = target;
            var res = approachWalk.tick("play_approach", entity, aim, 1.0,
                    () -> aim.subtract(entity.position()).horizontalDistance() < arriveDist && Math.abs(entity.getY() - aim.y) < .6,
                    routeAroundOwner(aim));
            if (res == IntentRunner.Result.EXHAUSTED || res == IntentRunner.Result.LOST) {
                rememberSkip(refusedAt, facility.getBlockPos());
                stopReason = "unreachable";
                stop();
            }
            return;
        }
        approachWalk.stop();
        if (waypoint == entryAt + 1 && !PlayFit.fits(facility.kind().id, entity.getBbWidth(), entity.getBbHeight())) {
            Vec3 mouth = PlayGeometry.world(facility.getBlockPos(), facility.facing(),
                    0, 0, PlayFit.mouthZ(facility.kind().id, interiorLocal.getFirst().z));
            if (entity.position().subtract(mouth).horizontalDistance() <= entity.getBbWidth() / 2.0 + 1.0
                    || distance <= 0.25) {
                beginTooBigProbe();
                return;
            }
        }
        // The facility's own route is no route of the navigation: pressed against a body on it, it asks the same way.
        if ((entity.horizontalCollision || entity.motor().contact.pushedThisTick(entity.level().getGameTime()))
                && entity.getNavigation() instanceof YukkuriGroundNavigation way) way.askWay(target);
        long now = entity.level().getGameTime();
        if (waypointDeadline == 0) waypointDeadline = now + INTERIOR_WAYPOINT_TICKS;
        // Interior phase (from the mouth through the authored facility route): turn first and drive with body gait.
        if (now >= waypointDeadline) {
            if (stopReason == null && exitingTunnel()) {
                waypointDeadline = now + 80;
                crawlOutOfTunnel("stalled");
                return;
            }
            GameplayLog.limited(entity, "play", "stalled", 1200,
                    "facility route stalled waypoint={} at={} target={} collided={} onGround={} navDone={} navTarget={} wanted={} speed={} motor={} leashed={} riding={}",
                    waypoint, GameplayLog.at(entity.position()), GameplayLog.at(target), entity.horizontalCollision, entity.onGround(),
                    entity.getNavigation().isDone(), entity.getNavigation().getTargetPos(), entity.getMoveControl().hasWanted(), entity.getSpeed(),
                    entity.motor().owner() == null ? "none" : entity.motor().owner().ownerId(), entity.isLeashed(), entity.isPassenger());
            rememberSkip(refusedAt, facility.getBlockPos());
            stop();
            return;
        }
        if (facility.kind() == PlayBlock.Kind.SLIDE && rel == 6) {
            PlayMotion.slideDescent(entity, target);
        } else {
            double effort = facility.kind() == PlayBlock.Kind.SLIDE && rel >= 1 && rel <= 5 ? 0.85 : 1.0;
            PlayMotion.routeStep(entity, target, effort);
        }
    }

    private YukkuriEntity findFittingYoung() {
        if (!entity.family().adult()) return null;
        var center = Vec3.atCenterOf(facility.getBlockPos());
        return entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8),
                y -> y != entity && y.isAlive() && !y.family().adult() && Bonds.parentOf(entity, y)
                        && y.distanceToSqr(center) <= 64
                        && PlayFit.fits(facility.kind().id, y.getBbWidth(), y.getBbHeight())
                        && Senses.sees(entity, y))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }

    private void beginTooBigProbe() {
        var entry = interiorLocal.getFirst();
        double mz = PlayFit.mouthZ(facility.kind().id, entry.z);
        probeMouth = PlayGeometry.world(facility.getBlockPos(), facility.facing(), 0, 0, mz);
        probeBack = route.get(entryAt);
        double backZ = entry.z + (entry.z >= 0 ? 1.0 : -1.0);
        int side = preferredSide(facility);
        probeAside = probeBack;
        for (int s : new int[]{side, -side}) {
            Vec3 cand = PlayGeometry.world(facility.getBlockPos(), facility.facing(), s * 1.35, 0, backZ);
            if (clearOfOthers(cand) && !entity.level().getBlockCollisions(entity,
                    entity.getBoundingBox().move(cand.subtract(entity.position()))).iterator().hasNext()) {
                probeAside = cand;
                break;
            }
        }
        probe = Probe.PUSH;
        probeReaction = null;
        probeYoung = null;
        probeTicks = 0;
        probeAttempt = 1;
        Performances.play(entity, "neutral.play_too_big_push", Facts.of(""));
    }

    private void tickTooBigProbe() {
        probeTicks++;
        switch (probe) {
            case PUSH -> {
                boolean moving = PlayMotion.probeOpening(entity, probeMouth, entity.getBbWidth() / 2.0 + 0.04);
                entity.getLookControl().setLookAt(probeMouth.x, entity.getEyeY(), probeMouth.z, 30, 30);
                if (moving && probeTicks < PROBE_PUSH_MAX || probeTicks < PROBE_PUSH_MIN) return;
                SurfaceApproach.stopWalking(entity);
                var env = PlayFit.envelope(facility.kind().id);
                if (probeAttempt == 1) {
                    var young = findFittingYoung();
                    probeYoung = young == null ? null : young.getUUID();
                    probeReaction = PlayFit.reaction(young != null, entity.life().personality().temperament());
                    GameplayLog.event(entity, "play", "too big at opening kind={} at={} width={} height={} clear={} reaction={} attempt={}",
                            facility.kind(), facility.getBlockPos(),
                            String.format(Locale.ROOT, "%.3f", entity.getBbWidth()),
                            String.format(Locale.ROOT, "%.3f", entity.getBbHeight()),
                            String.format(Locale.ROOT, "%.3f", env.clearWidthFor(entity.getBbHeight())),
                            probeReaction, probeAttempt);
                    switch (probeReaction) {
                        case BOLD -> {
                            Performances.play(entity, "anger.play_too_big_bold", Facts.of("play_too_big_bold"));
                            probe = Probe.REACT;
                        }
                        case VAIN -> {
                            Performances.play(entity, "anger.play_too_big_vain", Facts.of("play_too_big_vain"));
                            probe = Probe.REACT;
                        }
                        case PARENT_PROUD -> {
                            Performances.play(entity, "joy.play_too_big_parent", Facts.of("play_too_big_parent"));
                            probe = Probe.REACT;
                        }
                        case TIMID -> {
                            Performances.play(entity, "fear.play_too_big_timid", Facts.of("play_too_big_timid"));
                            probe = Probe.BACK_OFF;
                        }
                    }
                } else {
                    GameplayLog.event(entity, "play", "too big at opening kind={} at={} width={} height={} clear={} reaction={} attempt={}",
                            facility.kind(), facility.getBlockPos(),
                            String.format(Locale.ROOT, "%.3f", entity.getBbWidth()),
                            String.format(Locale.ROOT, "%.3f", entity.getBbHeight()),
                            String.format(Locale.ROOT, "%.3f", env.clearWidthFor(entity.getBbHeight())),
                            probeReaction, probeAttempt);
                    Performances.play(entity, "anger.play_too_big_bold", Facts.of("").band("again"));
                    probe = Probe.REACT;
                }
                probeTicks = 0;
            }
            case REACT -> {
                SurfaceApproach.stopWalking(entity);
                Vec3 look = probeMouth;
                if (probeReaction == PlayFit.Reaction.PARENT_PROUD && probeYoung != null
                        && entity.level() instanceof ServerLevel level
                        && level.getEntity(probeYoung) instanceof YukkuriEntity y && y.isAlive()) {
                    look = y.getEyePosition();
                    PlayMotion.faceToward(entity, y.position());
                }
                entity.getLookControl().setLookAt(look.x, look.y, look.z, 30, 30);
                int hold = switch (probeReaction) {
                    case PARENT_PROUD -> PROBE_REACT_PARENT;
                    case VAIN -> PROBE_REACT_VAIN;
                    case BOLD -> probeAttempt == 1 ? PROBE_REACT_BOLD_FIRST : PROBE_REACT_BOLD_SECOND;
                    case TIMID -> PROBE_BACK_OFF_MIN;
                };
                if (probeTicks < hold) return;
                if (probeReaction == PlayFit.Reaction.BOLD && probeAttempt == 1) {
                    probe = Probe.BACK_STEP;
                    probeTicks = 0;
                } else {
                    probe = Probe.BACK_OFF;
                    probeTicks = 0;
                }
            }
            case BACK_STEP -> {
                double dist = probeBack.subtract(entity.position()).horizontalDistance();
                if (dist > 0.35 && probeTicks < PROBE_BACK_STEP_MAX) {
                    PlayMotion.routeStep(entity, probeBack, 0.75);
                    return;
                }
                probeAttempt = 2;
                probe = Probe.PUSH;
                probeTicks = 0;
                Performances.play(entity, "neutral.play_too_big_push", Facts.of(""));
            }
            case BACK_OFF -> {
                Vec3 exit = probeReaction == PlayFit.Reaction.TIMID ? probeBack : probeAside;
                double dist = exit.subtract(entity.position()).horizontalDistance();
                if (dist > 0.35 && probeTicks < PROBE_BACK_OFF_MAX) {
                    PlayMotion.routeStep(entity, exit, 0.75);
                    return;
                }
                SurfaceApproach.stopWalking(entity);
                entity.getLookControl().setLookAt(probeMouth.x, entity.getEyeY(), probeMouth.z, 30, 30);
                if (probeReaction == PlayFit.Reaction.TIMID && probeTicks < PROBE_BACK_OFF_MIN) return;
                finishTooBig();
            }
            case NONE -> finishTooBig();
        }
    }

    private void finishTooBig() {
        rememberTooBig(facility.getBlockPos());
        stopReason = "too_big";
        stop();
    }

    private void finishPass(boolean trampoline) {
        rounds++;
        completed = !trampoline || bounces > 0;
        if (!completed) { stop(); return; }
        var kind = facility.kind();
        if (trampoline) {
            entity.dailyLife().entertained(5);
            entity.mind().felt(EmotionEvent.PLAYED);
            lastFacility = facility.getBlockPos();
            forgetGiveUps();
            if (!PlayWant.wants(entity) || "enough".equals(stopReason) || "tired".equals(stopReason)) {
                String face = PlayWant.tired(entity) || "tired".equals(stopReason) ? "sleepy" : "satisfied";
                emitBeat("had_enough", face, "none", FaceRules.Tier.MEDIUM, kind);
            } else {
                String dismountFace = "scared".equals(stopReason) ? "teary" : "happy";
                emitBeat("dismount", dismountFace, "none", FaceRules.Tier.MEDIUM, kind);
            }
            stop();
            return;
        }
        entity.dailyLife().entertained(28);
        entity.mind().felt(EmotionEvent.PLAYED);
        boolean canRepeat = (kind == PlayBlock.Kind.SLIDE || kind == PlayBlock.Kind.CERAMIC)
                && rounds < MAX_REPEAT_ROUNDS
                && (!entity.outing().onOuting() || !entity.outing().calledByOwner())
                && (entity.outing().onOuting() || entity.level().isDay())
                && PlayWant.wants(entity, facility)
                && !someoneWaitingFor(facility)
                && !hasBetterFreeAlternative(facility);
        if (canRepeat) {
            var nextLocal = kind == PlayBlock.Kind.CERAMIC ? ceramicLocal(facility) : interiorLocal;
            interiorLocal = nextLocal;
            route = buildRoute(facility, nextLocal);
            waypoint = 0;
            elapsed = 0;
            lastElapsed = -1;
            waypointDeadline = asideDeadline = 0;
            approachWalk.stop();
            playVoiced = false;
            emitBeat("go_again", "sparkle", "toy", FaceRules.Tier.SHORT, kind);
            return;
        }
        lastFacility = facility.getBlockPos();
        forgetGiveUps();
        if (kind == PlayBlock.Kind.POOL || !PlayWant.wants(entity)) {
            String face = PlayWant.tired(entity) ? "sleepy" : "satisfied";
            emitBeat("had_enough", face, "none", FaceRules.Tier.MEDIUM, kind);
        } else {
            emitBeat("dismount", "happy", "none", FaceRules.Tier.SHORT, kind);
        }
        stop();
    }

    private boolean soak() {
        var back = PlayGeometry.world(facility.getBlockPos(), facility.facing(), 0, 0, 1);
        entity.getNavigation().stop();
        entity.getMoveControl().setWantedPosition(entity.getX(), entity.getY(), entity.getZ(), 0);
        PlayMotion.faceToward(entity, back);
        if (soakTicks == 0) {
            soakHealth = entity.getHealth(); soakWounds = entity.body().wounds().size();
            soakJuice = facility.juice(); soakUnease = entity.mind().unease();
            if (soakRule != null) entity.pet().conscience().breach(soakRule);
            emitBeat("play", "closed_smile", "none", FaceRules.Tier.SHORT, PlayBlock.Kind.POOL);
            GameplayLog.event(entity, "play", "tub soak started at={} juice={} health={}/{} wounds={} hygiene={} hurt={} unease={}",
                    facility.getBlockPos(), soakJuice, entity.getHealth(), entity.getMaxHealth(), soakWounds,
                    entity.life().hygiene(), soakHurt, soakUnease);
        }
        if (facility.juice() == 0) { soakEnded(false); return true; }
        soakTicks++;
        if (soakTicks % JuiceTub.STEP_TICKS == 0) {
            int step = soakTicks / JuiceTub.STEP_TICKS;
            var payout = JuiceTub.payout(soakHurt, step);
            if (payout.heal()) entity.heal(JuiceTub.healthStep(entity.getMaxHealth()));
            if (payout.mend()) entity.body().soakMend();
            entity.life().juiceSoakStep(JuiceTub.washesMarks(step));
            entity.mind().add(-JuiceTub.uneaseStep(entity.life().personality().temperament().timid()), "juice_soak");
        }
        if (soakTicks < JuiceTub.SOAK_TICKS) return false;
        facility.soaked(); soakEnded(true); return true;
    }

    private void soakEnded(boolean used) {
        GameplayLog.event(entity, "play",
                "tub soak ended at={} used={} juice={} -> {} health={} -> {} wounds={} -> {} hygiene={} unease={} -> {}",
                facility.getBlockPos(), used, soakJuice, facility.juice(), soakHealth, entity.getHealth(),
                soakWounds, entity.body().wounds().size(), entity.life().hygiene(), soakUnease, entity.mind().unease());
    }

    public void stop() { stop(true); }

    private void stop(boolean log) {
        if (waitingFor != null) stopWait(log ? "interrupted" : null);
        if (facility != null) {
            if (soaking() && soakTicks > 0 && soakTicks < JuiceTub.SOAK_TICKS) soakEnded(false);
            if (log && entity.outing().onOuting() && entity.outing().calledByOwner() && stopReason == null) {
                stopReason = "called";
                emitBeat("called_home", "surprise", "none", FaceRules.Tier.SHORT, facility.kind());
            }
            facility.vacate(entity);
            if (log) {
                GameplayLog.event(entity, "play",
                        "facility session ended kind={} at={} completed={} reason={} elapsed={} waypoint={} rounds={} bounces={} nutrition={} energy={} boredom={}",
                        facility.kind(), facility.getBlockPos(), completed,
                        stopReason == null ? (completed ? "done" : "interrupted") : stopReason,
                        elapsed, waypoint, rounds, bounces,
                        entity.life().nutrition(), entity.life().energy(), entity.dailyLife().boredom());
                // Short pause while still wanting to play so the body re-evaluates smoothly; longer rest once satisfied.
                cooldown = PlayWant.wants(entity) ? 20 : 200;
            }
        }
        approachWalk.stop();
        waypointDeadline = asideDeadline = 0;
        probe = Probe.NONE; probeReaction = null; probeYoung = null; probeTicks = probeAttempt = 0; probeMouth = probeBack = probeAside = null;
        springing = false; peakVoiced = false; playVoiced = false; stopReason = null;
        facility = null; route = List.of(); interiorLocal = List.of(); entryAt = 0; interiorAt = 0; asideAt = -1; soakAt = -1; soakTicks = 0; soakHurt = false; soakRule = null;
        if (!log) { gaveUp.clear(); refusedAt.clear(); tooBigAt.clear(); lastFacility = null; }
        entity.getNavigation().stop();
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Cooldown", cooldown);
        return tag;
    }

    public void load(CompoundTag tag) {
        stop(false);
        cooldown = Math.clamp(tag.getInt("Cooldown"), 0, 24000);
        completed = false;
    }
}
