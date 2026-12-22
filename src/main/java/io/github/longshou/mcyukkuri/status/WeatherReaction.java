package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.intent.Attempts;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.ExcitedLeak;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.SideContact;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.BanditLook;
import io.github.longshou.mcyukkuri.settlement.FoundShelter;
import io.github.longshou.mcyukkuri.settlement.SearchBudget;
import io.github.longshou.mcyukkuri.social.EcologyPresentation;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import java.util.EnumSet;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

/**
 * Rain, storm and wet fur, from what this body feels where it stands. In the open it looks for a roof (RUN, SEARCH) and a
 * thunder clap makes it flinch on the way. A wet body on a dry spot shakes the water off (SHAKE: arriving under a roof, the
 * rain stopping, out of the water after the breath). Under a roof while it rains, a cold or frightened one that is otherwise
 * idle presses beside a kin or friend who will have it, the other holding still (HUDDLE with a partner), or alone trembles in
 * rain and cowers in a storm. A clap startles a pressed pair together, and they nestle in again after it.
 */
public final class WeatherReaction {
    public enum Stage { NONE, RUN, WAIT, SEARCH, SHAKE, HUDDLE, FLOOD }
    /** Wetness above which a body on a dry spot shakes the water off (rain adds 3 per 20 ticks). */
    static final float SHAKE_WETNESS = 10;
    /** A body shakes once per wetting, not every time it is still a little damp: ticks after a shake before the next. */
    static final int SHAKE_REST = 400;
    /** A sheltered huddle or cower lasts at most this long, then this long passes before the next (project design). */
    static final int HUDDLE_LIMIT = 1200, HUDDLE_REST = 600;
    /** How far a sheltered body looks for someone to press against, how long it tries to reach them, and the fear that
     *  keeps two apart (as for a nuzzle). */
    static final int HUDDLE_SIGHT = 8, HUDDLE_APPROACH = 200, HUDDLE_FEAR = 60;
    /** How long the one that went over waits for the other to answer (to press in beside it, by its own choice) before it looks elsewhere. */
    static final int HUDDLE_ANSWER = 60;
    /** A lone sheltered body looks around for kin or a friend this often (ticks). */
    static final int PARTNER_SCAN = 60;
    /** How far a pressed body may be pushed off its stand before it walks back in (blocks). */
    static final double HUDDLE_SLACK = .12;
    /** Brief settle under cover looking out at the rain before releasing to routine dry-area life or huddling. */
    static final int SETTLE_TICKS = 30;
    static final int SHAKE_TICKS = EcologyPresentation.duration(Behaviors.RAIN_SHAKE),
            STARTLE_TICKS = EcologyPresentation.duration(Behaviors.THUNDER_STARTLE);
    private final YukkuriEntity y;
    Stage stage = Stage.NONE;
    private Stage planned = Stage.NONE;
    private Sky sky = Sky.CLEAR;
    private BlockPos cover;
    private CoverChoice chosenCover;
    private float outwardYaw;
    /** Shelter approach retry gate: a failed cell is not retried until its world signature changes. */
    private Attempts shelterAttempts = new Attempts();
    /** The search on foot walked its last random leg: the next one is taken as soon as it ends. */
    private boolean searchLeg;
    private final GoTo.Travel searchWalk = new GoTo.Travel();
    private BlockPos searchTarget;
    /** Random search destinations that failed under their world signature: skipped until facts change or rain ends. */
    private final Map<BlockPos, WorldSignature> failedSearch = new HashMap<>();
    private String pendingBeat, pendingLine;
    /** The queued beat found an encounter open and waits for it to end (the encounter's face is cleared then, so the beat shows as declared). */
    private boolean beatWaits;
    private long searchAfter, shakeAfter, huddleAfter, partnerScanAfter, startled = Long.MIN_VALUE / 2;
    int ticks;
    private boolean spoke, shakeAfterWater;
    /** HUDDLE: who it presses beside (null alone), whether it walked over (the other holds still), the tick the pair pressed
     *  together (their shared clip clock, -1 before), which side the partner is on and the way both face. Each of the two decides and
     *  writes only its own: the one that walked over declares who it goes to, the other answers by taking that one in (or not) when it
     *  sees it coming, and mirrors the pressed clock the leader keeps. */
    YukkuriEntity partner;
    private YukkuriEntity unreachable;
    boolean leads;
    /** The other has taken the leader in (the leader's knowledge; the one that holds still answered by joining). */
    private boolean answered;
    private boolean partnerLeft, onRight;
    private Vec3 stand;
    long pressedAt = -1;
    /** The huddle tick at which it set out toward its partner (its approach is timed from there). */
    private int approachFrom;
    private float facing;

    WeatherReaction(YukkuriEntity y) { this.y = y; }

    public Stage stage() { return stage; }
    /** Still on its way to cover (running or searching), not yet standing in one. */
    boolean running() { return stage == Stage.RUN || stage == Stage.SEARCH; }
    public Sky sky() { return sky; }
    /** Behavior id of the running response (PresentationGoals.WEATHER, EcologyPresentation). */
    public String activity() {
        if (startledNow() && (stage == Stage.RUN || stage == Stage.SEARCH || stage == Stage.HUDDLE)) return Behaviors.THUNDER_STARTLE;
        return switch (stage) {
            case RUN, SEARCH, FLOOD -> Behaviors.RAIN_RUN;
            case WAIT -> shaken() ? Behaviors.RAIN_WAIT : Behaviors.IDLE;
            case SHAKE -> Behaviors.RAIN_SHAKE;
            case HUDDLE -> pressedAt >= 0 ? partnerLeft ? Behaviors.RAIN_HUDDLE_LEFT : Behaviors.RAIN_HUDDLE_RIGHT
                    : partner != null ? leads ? Behaviors.RAIN_WAIT : Behaviors.IDLE
                    : Sky.open(y.level(), y.blockPosition()) == Sky.STORM ? Behaviors.COWER : Behaviors.RAIN_WAIT;
            default -> Behaviors.IDLE;
        };
    }
    /** The pressed pair's shared clip start, so both shiver in step; -1 when not pressed (or flinching). */
    public long huddleClock() { return stage == Stage.HUDDLE && pressedAt >= 0 && !startledNow() ? pressedAt : -1; }
    /** Pressed against its partner right now (the comfort of company, MindLife). */
    public boolean huddled() { return stage == Stage.HUDDLE && partner != null && pressedAt >= 0; }
    private boolean startledNow() { return y.level().getGameTime() - startled < STARTLE_TICKS; }
    String describe() { return "weather:" + stage.name().toLowerCase(Locale.ROOT) + " sky=" + sky.name().toLowerCase(Locale.ROOT)
            + " searchRadius=" + TravelRange.search(y, 16) + " keepDry=" + keepDry(y)
            + " hungryRain=" + (y.life().nutrition() < 20) + (cover == null ? "" : " cover=" + cover.toShortString())
            + (partner == null ? "" : " partner=#" + partner.getId() + (leads ? " leads" : " holds") + " pressed=" + (pressedAt >= 0)); }

    /** Observes the actual face published by {@code PresentationArbiter} and logs the queued beat with the face shown. */
    public void observeFace(String shown) {
        if (pendingBeat == null) return;
        // While an encounter is open it owns the face: the beat waits and is shown (and logged) once the encounter has ended.
        if (y.getNavigation() instanceof YukkuriGroundNavigation g && g.encountering()) { beatWaits = true; return; }
        GameplayLog.event(y, "weather", "beat={} shown={} line={} depth={} preferred={} cover={}",
                pendingBeat, shown, pendingLine,
                chosenCover == null ? 0 : chosenCover.depth(),
                chosenCover == null ? "0.00" : String.format(Locale.ROOT, "%.2f", chosenCover.preferred()),
                cover == null ? "none" : cover.toShortString());
        pendingBeat = null;
    }

    /** A queued beat waits for its face: a new event, so the arbiter does not hold it behind the face before it. */
    public boolean beatPending() { return pendingBeat != null; }

    private void queueBeat(String beat, String line) {
        pendingBeat = beat;
        beatWaits = false;
        pendingLine = line;
    }

    void scan() {
        sky = Reactions.prey(y) ? Sky.at(y.level(), y.blockPosition()) : Sky.CLEAR;
        if (sky == Sky.CLEAR && stage == Stage.NONE && !y.level().isRaining()) {
            spoke = false;
            shelterAttempts = new Attempts();
        }
    }
    public static boolean rainAt(YukkuriEntity animal, BlockPos pos) {
        return Sky.at(animal.level(), pos).wet();
    }
    /** Hunger below this outranks staying dry: the body walks out into the rain to eat, and comes back in when fed. */
    static final float DRY_NUTRITION = 30;
    public static boolean keepDry(YukkuriEntity animal) {
        return Reactions.prey(animal) && animal.level().isRaining() && animal.life().nutrition() >= DRY_NUTRITION
                && !rainAt(animal, animal.blockPosition()) && !BehaviorContinuity.emergency(animal)
                && !animal.family().birthDuty() && !animal.life().leavingFoundShelter()
                && !animal.social().fetchingOwnHat();
    }
    public static boolean allowsStep(YukkuriEntity animal, BlockPos destination) {
        return !keepDry(animal) || !rainAt(animal, destination);
    }
    private boolean bothered() {
        if (sky == Sky.SNOW) return y.life().temperature().cold();
        if (!sky.wet()) return false;
        return y.life().wetPastTolerance();
    }
    /** Body needs are the life goal's business, and one out in the rain for its own hat went there on purpose ({@link #keepDry}): this
     *  goal neither holds a hungry individual under a roof nor turns back one fetching its hat. */
    private boolean pressing() {
        var life = y.life();
        return life.nutrition() < DRY_NUTRITION || life.toiletPressure() >= 90 || life.energy() < 10 || y.social().fetchingOwnHat();
    }
    /** Something it is already doing comes first: a meal or other life task, its family, company, play, comfort; null when idle. */
    private static String busy(YukkuriEntity e) {
        if (!e.life().activity().equals(Behaviors.IDLE)) return "life:" + e.life().activity();
        // Nobody dozes off through a thunderstorm (the darkened sky counts as night for sleep).
        if (e.life().drowsy() && Sky.open(e.level(), e.blockPosition()) != Sky.STORM) return "drowsy";
        if (e.family().active()) return "family";
        if (e.dailyLife().active()) return "daily";
        if (e.social().active()) return "social";
        if (e.groupInteraction().active()) return "group";
        if (e.playLife().active()) return "play";
        return e.woundComfort().active() ? "comfort" : null;
    }
    /** Cold, or more uneasy than its boldness and age bear, or a timid one in a thunderstorm. */
    private boolean shaken() {
        var personality = y.life().personality();
        float bearable = MindLife.UNEASY * (.5f + personality.boldness() / 100f) * (y.family().adult() ? 1 : .75f);
        return y.life().temperature().cold() || y.mind().unease() >= bearable
                || Sky.open(y.level(), y.blockPosition()) == Sky.STORM && personality.temperament().is(Gate.TIMID);
    }
    /** Pure: what it would do now (NONE when nothing; RUN stands for any shelter run, whether or not a cover is known yet). Commits nothing. */
    Stage wouldStart() {
        long now = y.level().getGameTime();
        if (!Reactions.free(y) || y.isPanicking()) return Stage.NONE;
        // A swimmer wading in for her own hat is going to the water on purpose.
        if (!y.social().ownsBodyInWater() && approachingWater(3) != null) return Stage.FLOOD;
        if (y.life().leavingFoundShelter()) return Stage.NONE;
        if (bothered()) return pressing() ? Stage.NONE : Stage.RUN;
        if (BehaviorContinuity.emergency(y) || y.life().isSleeping() || !y.onGround()) return Stage.NONE;
        if (y.life().wetness() >= SHAKE_WETNESS && now >= shakeAfter) return Stage.SHAKE;
        if (!pressing() && y.level().isRaining() && Sky.sheltered(y.level(), y.blockPosition()) && suitor() != null) return Stage.HUDDLE;
        if (now < huddleAfter || pressing() || !Sky.sheltered(y.level(), y.blockPosition()) || !shaken() || busy(y) != null) return Stage.NONE;
        return Stage.HUDDLE;
    }
    /** The executor won the choice: plan the stage (a shelter run spends the search budget and picks its cover). False when it cannot be planned now. */
    boolean commitPlan() {
        var stage = wouldStart();
        if (stage == Stage.NONE) return false;
        if (stage == Stage.RUN) {
            long now = y.level().getGameTime();
            if (now >= searchAfter) {
                if (!SearchBudget.take((ServerLevel) y.level())) return false;
                pickCover();
                searchAfter = now + 80;
            }
            stage = cover != null ? Stage.RUN : Stage.SEARCH;
        }
        planned = stage;
        return true;
    }
    boolean keeps() {
        if (stage == Stage.NONE) return false;
        if (!Reactions.free(y) || y.isPanicking()) return false;
        if (stage == Stage.FLOOD) return true;
        if (pressing()) return false;
        return stage == Stage.SHAKE || stage == Stage.HUDDLE || y.level().isRaining();
    }
    void start() {
        ticks = 0;
        stage = planned;
        switch (stage) {
            case SHAKE -> {
                y.cancelReaction();
                shakeAfterWater = y.waterDistress().closedWithin(200);
                queueBeat("rain_shake", "none");
                GameplayLog.limited(y, "weather", "shake.start", 600, "shaking water off wetness={} after={}", () -> new Object[]{
                        y.life().wetness(), shakeAfterWater ? "water" : y.level().isRaining() ? "rain" : "rain_stopped"});
            }
            case HUDDLE -> beginHuddle();
            default -> {
                y.life().wakeForDanger("weather");
                y.life().interrupt();
                if (stage != Stage.FLOOD || approachingWater(1) == null)
                    y.family().carry().startFlight(stage == Stage.FLOOD ? "rising_water" : "weather", null);
                GameplayLog.limited(y, "weather", "start", 1200, "shelter response started sky={} stage={} cover={}", sky, stage, cover);
                if (chosenCover != null) logCoverChosen("chosen");
                if (!spoke) {
                    spoke = true;
                    boolean storm = sky == Sky.STORM;
                    if (y.life().wetness() > 0 || y.life().temperature().cold()) y.mind().felt(EmotionEvent.CHILLED); // running from rain is not cold
                    String runFace = storm ? "surprise" : BanditLook.restCondition(y) != null ? EcologyPresentation.bandHurryFace(y) : RainShelter.face(y);
                    String runLine = stage == Stage.FLOOD ? "afraid" : RainShelter.line();
                    y.showReaction(runFace, runLine, FaceRules.Tier.MEDIUM);
                    queueBeat("rain_run", runLine);
                }
            }
        }
    }
    void end() {
        y.family().carry().endFlight();
        if (stage == Stage.SHAKE && ticks < SHAKE_TICKS) shakeAfter = y.level().getGameTime() + SHAKE_TICKS; // cut off: it shakes again soon
        if (stage == Stage.HUDDLE) {
            GameplayLog.limited(y, "weather", "huddle.end", 600, "huddle ended partner={} pressed={} ticks={} unease={} cold={}", () -> new Object[]{
                        partner == null ? null : partner.getUUID(), pressedAt >= 0, ticks, Math.round(y.mind().unease()), y.life().temperature().cold()});
            huddleAfter = y.level().getGameTime() + HUDDLE_REST;
            partner = null; pressedAt = -1;
        } else if (stage != Stage.NONE) GameplayLog.limited(y, "weather", "end", 1200,
                "shelter response ended stage={} phaseTicks={} cover={} at={}", stage, ticks, cover, y.blockPosition().toShortString());
        if (!y.level().isRaining() || Sky.at(y.level(), y.blockPosition()) == Sky.CLEAR) {
            shelterAttempts = new Attempts();
            failedSearch.clear();
        }
        stage = Stage.NONE; ticks = 0; cover = null; chosenCover = null; searchLeg = false; searchTarget = null; searchWalk.stop(); pendingBeat = null; beatWaits = false; shakeAfterWater = false;
        y.getNavigation().stop();
    }

    private void searchOnFoot() {
        stage = Stage.SEARCH; ticks = 0; cover = null; chosenCover = null; searchLeg = false; searchTarget = null; searchWalk.stop();
        y.getNavigation().stop();
    }

    private static String coverKey(BlockPos pos) { return "cover:" + pos.getX() + "," + pos.getY() + "," + pos.getZ(); }

    private WorldSignature shelterSignature(BlockPos target) {
        Vec3 targetVec = target == null ? null : Vec3.atBottomCenterOf(target);
        return WorldSignature.of(targetVec, y.position(), Encounter.occupantIds(y, targetVec));
    }

    private void recordShelterFailure(BlockPos cell, Reason reason) {
        if (cell == null) return;
        String key = coverKey(cell);
        var sig = shelterSignature(cell);
        if (!shelterAttempts.excluded(key, sig)) shelterAttempts.fail(key, reason, 0, sig);
    }

    private void pickCover() { pickCover(true); }

    private void pickCover(boolean allowOccupied) {
        var parent = ParentCarry.flightEscort(y, null);
        if (parent != null) {
            var shelter = parent.status().reactions().weather().cover;
            if (shelter != null && !Encounter.occupied(y, Vec3.atBottomCenterOf(shelter)) && y.life().reachable(shelter, false)) {
                var level = (ServerLevel) y.level();
                chosenCover = new CoverChoice(shelter, CoverSearch.coverDepth(level, shelter), CoverSearch.preferredDepth(y, level), 0);
                cover = shelter;
                return;
            }
        }
        if (shelterAttempts.exhausted()) { chosenCover = null; cover = null; return; }
        chosenCover = CoverSearch.chooseCover(y, null, 0, pos -> !shelterAttempts.excluded(coverKey(pos), shelterSignature(pos)), allowOccupied);
        cover = chosenCover == null ? null : chosenCover.pos();
    }

    private boolean retargetCover(ServerLevel level, Reason reason) {
        return retargetCover(level, reason, Double.POSITIVE_INFINITY);
    }

    private boolean retargetCover(ServerLevel level, Reason reason, double maxDistFromCurrent) {
        BlockPos previous = cover;
        recordShelterFailure(previous, reason);
        if (shelterAttempts.exhausted()) return false;
        double limitSqr = Double.isFinite(maxDistFromCurrent) ? maxDistFromCurrent * maxDistFromCurrent : Double.POSITIVE_INFINITY;
        var next = CoverSearch.chooseCover(y, null, 0,
                pos -> !shelterAttempts.excluded(coverKey(pos), shelterSignature(pos))
                        && (previous == null || !Double.isFinite(limitSqr) || pos.distSqr(previous) <= limitSqr),
                false);
        if (next != null && !next.pos().equals(previous)) {
            chosenCover = next;
            cover = next.pos();
            logRetarget(previous, reason);
            return true;
        }
        return false;
    }

    private void logRetarget(BlockPos previous, Reason reason) {
        GameplayLog.event(y, "weather", "cover retargeted from={} pos={} reason={} depth={} preferred={} crowd={} boldness={} unease={} wetness={}",
                previous == null ? "none" : previous.toShortString(), chosenCover.pos().toShortString(), reason,
                chosenCover.depth(), String.format(Locale.ROOT, "%.2f", chosenCover.preferred()),
                String.format(Locale.ROOT, "%.2f", chosenCover.crowd()),
                y.life().personality().boldness(), Math.round(y.mind().unease()), Math.round(y.life().wetness()));
    }

    /**
     * Asks the settled body standing in {@code cell} (its own cell, the one this body wants or must pass through) to shift to a free
     * covered stand clear of that cell, by the shared {@link Encounter#makeRoom}: it turns, then walks; this body then takes the cell.
     * False when there is no such body or stand (a body still walking in is not asked), and this body looks for another cover.
     */
    private boolean askRoom(ServerLevel level, YukkuriEntity occupant, BlockPos cell) {
        if (occupant == null || occupant.status().reactions().weather().running()) return false;
        if (!Encounter.makeRoom(occupant, y, Vec3.atBottomCenterOf(cell), occupant.position().subtract(y.position()),
                at -> Sky.at(level, BlockPos.containing(at)) == Sky.CLEAR && y.life().covered(BlockPos.containing(at)))) return false;
        if (!cell.equals(cover)) {
            var previous = cover;
            cover = cell;
            chosenCover = new CoverChoice(cell, CoverSearch.coverDepth(level, cell), CoverSearch.preferredDepth(y, level), 0);
            logRetarget(previous, Reason.NO_ROOM);
        }
        SurfaceApproach.halt(y);
        return true;
    }

    private void logCoverChosen(String action) {
        if (chosenCover == null) return;
        GameplayLog.event(y, "weather", "cover {} pos={} depth={} preferred={} crowd={} boldness={} unease={} wetness={}",
                action, chosenCover.pos().toShortString(), chosenCover.depth(),
                String.format(Locale.ROOT, "%.2f", chosenCover.preferred()),
                String.format(Locale.ROOT, "%.2f", chosenCover.crowd()),
                y.life().personality().boldness(), Math.round(y.mind().unease()), Math.round(y.life().wetness()));
    }

    private void arriveCover(ServerLevel level) {
        SurfaceApproach.halt(y);
        y.family().carry().reachedCover();
        logStreetCover(level);
        y.cancelReaction();
        outwardYaw = CoverSearch.outwardRainYaw(level, y.blockPosition());
        long now = level.getGameTime();
        if (y.life().wetness() >= SHAKE_WETNESS && now >= shakeAfter) {
            stage = Stage.SHAKE; ticks = 0;
            queueBeat("rain_shake", "none");
            GameplayLog.limited(y, "weather", "shake.arrival", 1200,
                    "shaking the rain off on arrival; wetness={} cover={}", y.life().wetness(), cover);
        } else {
            stage = Stage.WAIT; ticks = 0;
            queueBeat("rain_settle", "none");
        }
    }

    /** Water at foot level that runs toward this dry stand and has the height left to reach it (it loses one a block). Still pools,
     *  water below a bank and the edge of a stream that already lies as far as it runs do not start a flight. */
    private BlockPos approachingWater(int range) {
        var origin = y.blockPosition();
        var level = y.level();
        for (int distance = 1; distance <= range; distance++) {
            for (var direction : Direction.Plane.HORIZONTAL) {
                var at = origin.relative(direction, distance);
                var fluid = level.getFluidState(at);
                if (!fluid.is(FluidTags.WATER) || fluid.getAmount() <= distance) continue;
                var flow = fluid.getFlow(level, at);
                if (flow.x * direction.getStepX() + flow.z * direction.getStepZ() < 0) return at;
            }
        }
        return null;
    }

    void tick() {
        if ((stage == Stage.RUN || stage == Stage.SEARCH) && y.family().carry().tickFlight(null)) return;
        ticks++;
        var level = (ServerLevel) y.level();
        var life = y.life();
        boolean raining = level.isRaining();
        // A make-room exchange at the cover (asking, or being asked) is walked by the encounter alone; any other encounter on the way is
        // the encounter's own business and the rain run goes on walking.
        if (y.getNavigation() instanceof YukkuriGroundNavigation g) {
            if (g.makingRoom()) { SurfaceApproach.halt(y); return; }
            if (beatWaits && !g.encountering()) { beatWaits = false; y.cancelReaction(); }
        }
        // A thunder clap: it flinches where it is, on the run or pressed under a roof.
        if (startledNow() && stage != Stage.SHAKE) { SurfaceApproach.halt(y); return; }
        // In SEARCH (no chosen target yet), reaching a roof triggers choosing a proper interior cover cell.
        if (stage == Stage.SEARCH && raining && Sky.at(level, y.blockPosition()) == Sky.CLEAR
                && life.covered(y.blockPosition()) && FoundShelter.streetCoverFree(y, y.blockPosition()) && ticks > 20) {
            pickCover();
            if (cover != null) { stage = Stage.RUN; ticks = 0; logCoverChosen("chosen"); return; }
            arriveCover(level);
            return;
        }
        if (stage != Stage.SEARCH) searchWalk.stop();
        switch (stage) {
            case FLOOD -> {
                var water = approachingWater(3);
                if (water == null) {
                    y.family().carry().reachedCover();
                    end();
                    return;
                }
                if (approachingWater(1) != null) y.family().carry().endFlight();
                else if (y.family().carry().tickFlight(null)) return;
                if (ticks % 10 == 1 || y.getNavigation().isDone()) {
                    var away = y.status().reactions().threat().flight().destination(Vec3.atCenterOf(water), 8);
                    if (away != null) SurfaceApproach.startRetreat(y, life.path(BlockPos.containing(away), false), 1.4);
                }
            }
            case RUN -> {
                if (cover == null || !life.dryStand(cover) || !FoundShelter.streetCoverFree(y, cover)) {
                    if (!retargetCover(level, Reason.NO_ROOM)) searchOnFoot();
                    return;
                }
                Vec3 spot = Vec3.atBottomCenterOf(cover);
                double reach = y.distanceToSqr(spot);
                if (Encounter.occupied(y, spot)) {
                    if (retargetCover(level, Reason.NO_ROOM, 6.0)) return;
                    if (reach < 9 && askRoom(level, Encounter.standingOccupant(y, spot), cover)) return;
                    if (retargetCover(level, Reason.NO_ROOM)) return;
                    if (Sky.at(level, y.blockPosition()) == Sky.CLEAR && life.covered(y.blockPosition())
                            && !Encounter.occupied(y, y.position()) && FoundShelter.streetCoverFree(y, y.blockPosition())) {
                        arriveCover(level); return;
                    }
                    // No free cell and occupant could not make room: look for other cover instead of standing in the rain.
                    if (reach < 9) { searchOnFoot(); return; }
                }
                // Before walking into a standing body that blocks a narrow covered entrance on the way to spot, ask it to shift deeper.
                if (reach > .25 && reach < 9) {
                    Vec3 stepDir = spot.subtract(y.position()).multiply(1, 0, 1);
                    if (stepDir.lengthSqr() > 1e-6) {
                        Vec3 dir = stepDir.normalize();
                        var ahead = Encounter.standingOccupant(y, y.position().add(dir.scale(1.1)));
                        // The body in the lane holds the cell this one would pass through: that cell becomes the target, and the body
                        // is asked to shift to the free covered stand beyond it (the old target).
                        if (ahead != null && Sky.at(level, ahead.blockPosition()) == Sky.CLEAR && life.covered(ahead.blockPosition())
                                && ahead.getNavigation().isDone() && askRoom(level, ahead, ahead.blockPosition())) return;
                    }
                }
                double pace = sky == Sky.STORM ? 1.5 : 1.3;
                var result = SurfaceApproach.walkResult(y, spot, null, pace);
                if ((result == SurfaceApproach.Result.ARRIVED || reach < .04 && Sky.at(level, y.blockPosition()) == Sky.CLEAR)
                        && !Encounter.occupied(y, spot) && FoundShelter.streetCoverFree(y, y.blockPosition())) {
                    arriveCover(level);
                    return;
                }
                if (result == SurfaceApproach.Result.BLOCKED) {
                    if (retargetCover(level, Reason.NO_PATH, 6.0)) return;
                    if (reach < 9) {
                        Vec3 stepDir = spot.subtract(y.position()).multiply(1, 0, 1);
                        Vec3 ahead = stepDir.lengthSqr() > 1e-6 ? y.position().add(stepDir.normalize()) : spot;
                        var blocker = Encounter.standingOccupant(y, ahead);
                        if (blocker == null) blocker = Encounter.standingOccupant(y, spot);
                        if (blocker != null && askRoom(level, blocker, blocker.blockPosition())) return;
                    }
                    if (retargetCover(level, Reason.NO_PATH)) return;
                    if (Sky.at(level, y.blockPosition()) == Sky.CLEAR && life.covered(y.blockPosition())
                            && !Encounter.occupied(y, y.position()) && FoundShelter.streetCoverFree(y, y.blockPosition())) {
                        arriveCover(level); return;
                    }
                    searchOnFoot();
                }
            }
            case WAIT -> {
                SurfaceApproach.halt(y);
                SurfaceApproach.face(y, outwardYaw);
                if (raining && Sky.at(level, y.blockPosition()) != Sky.CLEAR && ticks > 10) {
                    if (cover == null) searchOnFoot(); else { stage = Stage.RUN; ticks = 0; }
                    return;
                }
                if (!raining) {
                    if (life.wetness() >= SHAKE_WETNESS && level.getGameTime() >= shakeAfter) {
                        stage = Stage.SHAKE; ticks = 0;
                        queueBeat("rain_shake", "none");
                    } else end();
                } else if (ticks >= SETTLE_TICKS) end();
            }
            case SEARCH -> {
                long now = level.getGameTime();
                if (now >= searchAfter && SearchBudget.take(level)) {
                    pickCover(false);
                    searchAfter = now + 80;
                    if (cover != null) { stage = Stage.RUN; ticks = 0; logCoverChosen("chosen"); return; }
                }
                // Start the first search leg immediately (tick 1), and take another right after a walked leg ends (else at the search
                // cadence), excluding destinations that already failed under the same world signature.
                boolean legDone = false;
                if (searchLeg) {
                    var stand = Vec3.atBottomCenterOf(searchTarget);
                    legDone = searchWalk.tick("rain_search", y, stand, sky == Sky.STORM ? 1.7 : 1.4, level.getGameTime() + 400,
                            () -> SurfaceApproach.arrived(y, stand)) != IntentRunner.Result.RUNNING;
                }
                if (legDone) {
                    if (searchTarget != null && y.blockPosition().distSqr(searchTarget) > 4)
                        failedSearch.put(searchTarget, shelterSignature(searchTarget));
                    searchTarget = null;
                    searchLeg = false;
                }
                if (legDone || !searchLeg && ticks % 80 == 1) {
                    for (int attempt = 0; attempt < 3 && !searchLeg; attempt++) {
                        var next = DefaultRandomPos.getPos(y, TravelRange.search(y, 14), 3);
                        if (next == null || y.distanceToSqr(next) < 4) continue;
                        var pos = BlockPos.containing(next);
                        var sig = shelterSignature(pos);
                        if (sig.equals(failedSearch.get(pos))) continue;
                        if (life.dryStand(pos) && TravelRange.babyDestination(y, pos)
                                && searchWalk.admits(y, Vec3.atBottomCenterOf(pos))) {
                            searchLeg = true;
                            searchTarget = pos;
                        } else {
                            failedSearch.put(pos, sig);
                        }
                    }
                }
                if (!raining) { stage = Stage.SHAKE; ticks = 0; queueBeat("rain_shake", "none"); }
            }
            case SHAKE -> {
                SurfaceApproach.halt(y);
                if (ticks < SHAKE_TICKS) return;
                float before = life.shakeOff();
                shakeAfter = level.getGameTime() + SHAKE_REST;
                GameplayLog.limited(y, "weather", "shake.done", 600, "shook the water off wetness={} -> {}", before, life.wetness());
                boolean relievedAfterWater = shakeAfterWater && !y.profile().aquatic();
                if (raining && Sky.at(level, y.blockPosition()) == Sky.CLEAR) {
                    outwardYaw = CoverSearch.outwardRainYaw(level, y.blockPosition());
                    stage = Stage.WAIT; ticks = 0; shakeAfterWater = false;
                    queueBeat("rain_settle", "none");
                } else {
                    end();
                    if (relievedAfterWater) Performances.play(y, "bittersweet.water_relief", Facts.of(""));
                }
            }
            case HUDDLE -> huddle(level);
            default -> { }
        }
    }

    private void logStreetCover(ServerLevel level) {
        var at = y.blockPosition();
        var roof = FoundShelter.roofKind(level, at);
        if (roof != null && FoundShelter.streetUser(y) && y.onGround() && Sky.at(level, at) == Sky.CLEAR)
            GameplayLog.event(y, "weather", "street rain cover reached spot={} at={}", roof, at.toShortString());
    }

    // ---- huddle --------------------------------------------------------------------------------------------------

    /** Who it would press beside, or why the nearest one in sight is not that one (for the log). */
    private record Seek(YukkuriEntity partner, String nearest) {}
    /** Kin first, then the most trusted friend in sight under the same rain. Kin are always sought; a friend only when it
     *  feels like company this time (attachment, as for any outing together). Not the one it could not reach this time. */
    private Seek seekPartner() {
        boolean company = !y.family().adult() || y.getRandom().nextFloat() < y.life().personality().companionshipProbability();
        YukkuriEntity best = null;
        int bestScore = Integer.MIN_VALUE;
        String nearest = "none";
        double nearestDistance = Double.MAX_VALUE;
        for (var other : y.level().getEntitiesOfClass(YukkuriEntity.class, y.getBoundingBox().inflate(HUDDLE_SIGHT, 2, HUDDLE_SIGHT),
                o -> o != y && o != unreachable && y.hasLineOfSight(o))) {
            boolean kin = Reactions.kin(y, other);
            var refusal = !kin && !company ? "no_company" : refusal(other, y);
            if (refusal != null) {
                if (y.distanceToSqr(other) < nearestDistance) { nearestDistance = y.distanceToSqr(other); nearest = other.getUUID() + ":" + refusal; }
                continue;
            }
            int score = (kin ? 1000 : 0) + y.life().personality().trust(other.getUUID()) - (int) y.distanceTo(other);
            if (score > bestScore) { bestScore = score; best = other; }
        }
        return new Seek(best, nearest);
    }
    /** The other's own choice: sheltered and otherwise idle, nobody pressed against it yet, and it has this one (kin, or a
     *  trusted friend), neither afraid of the other. Null when it welcomes the asker, else why not. */
    private static String refusal(YukkuriEntity other, YukkuriEntity asker) {
        var theirs = other.status().reactions().weather();
        if (!Reactions.prey(other) || !Reactions.free(other) || !other.onGround() || other.life().isSleeping() || other.isPanicking()) return "unavailable";
        var busy = busy(other);
        if (busy != null) return "busy_" + busy;
        if (theirs.stage != Stage.NONE && (theirs.stage != Stage.HUDDLE || theirs.partner != null)) return "weather_" + theirs.stage;
        if (!Sky.sheltered(other.level(), other.blockPosition())) return "not_sheltered";
        if (!other.life().canRecognize(asker) || !asker.life().canRecognize(other)) return "unrecognized";
        if (other.life().personality().fear(asker.getUUID()) >= HUDDLE_FEAR || asker.life().personality().fear(other.getUUID()) >= HUDDLE_FEAR)
            return "afraid";
        return Reactions.kin(other, asker) || other.life().personality().trust(asker.getUUID()) > 0 ? null : "stranger";
    }
    /** A body in sight that has set out to press beside this one and that this one would have (its own choice). */
    private YukkuriEntity suitor() {
        for (var other : y.level().getEntitiesOfClass(YukkuriEntity.class, y.getBoundingBox().inflate(HUDDLE_SIGHT, 2, HUDDLE_SIGHT),
                o -> o != y && y.hasLineOfSight(o))) {
            var theirs = other.status().reactions().weather();
            if (theirs.stage == Stage.HUDDLE && theirs.leads && theirs.partner == y && refusal(y, other) == null) return other;
        }
        return null;
    }
    /** Someone is coming over to press beside it and it would have them. */
    boolean sought() { return suitor() != null; }
    /** It takes the one coming over in: the pair holds from here, the other pressing in beside it. */
    private void accept(YukkuriEntity suitor) {
        partner = suitor; leads = false; answered = true; pressedAt = -1; stand = null;
        GameplayLog.limited(y, "weather", "huddle.accept", 600, "huddle accepted partner={} kin={} trust={} distance={}", () -> new Object[]{
                suitor.getUUID(), Reactions.kin(y, suitor), y.life().personality().trust(suitor.getUUID()), Math.round(y.distanceTo(suitor) * 10) / 10.0});
    }
    private void beginHuddle() {
        pressedAt = -1; partner = unreachable = null; leads = answered = false;
        var suitor = suitor();
        if (suitor != null) { accept(suitor); return; }
        var seek = seekPartner();
        partnerScanAfter = y.level().getGameTime() + PARTNER_SCAN;
        if (seek.partner() != null) { pair(seek.partner()); return; }
        GameplayLog.limited(y, "weather", "hunker.start", 600, "sheltered alone pose={} unease={} cold={} boldness={} attachment={} nearest={}", () -> new Object[]{
                    Sky.open(y.level(), y.blockPosition()) == Sky.STORM ? "cower" : "tremble", Math.round(y.mind().unease()),
                    y.life().temperature().cold(), y.life().personality().boldness(), y.life().personality().attachment(), seek.nearest()});
    }
    /** It goes to press beside {@code other}, who holds still for it if it takes it in. */
    private void pair(YukkuriEntity other) {
        partner = other; leads = true; answered = false; stand = null; facing = other.getYRot(); pressedAt = -1; approachFrom = ticks;
        GameplayLog.limited(y, "weather", "huddle.start", 600,
                "huddle sought partner={} kin={} trust={} distance={} unease={} cold={} storm={}", () -> new Object[]{other.getUUID(), Reactions.kin(y, other),
                y.life().personality().trust(other.getUUID()), Math.round(y.distanceTo(other) * 10) / 10.0,
                Math.round(y.mind().unease()), y.life().temperature().cold(), Sky.open(y.level(), y.blockPosition()) == Sky.STORM});
    }
    /** Both still hold each other as partners, close enough to keep it up. */
    private boolean paired() {
        if (partner == null || !partner.isAlive() || partner.isRemoved() || partner.level() != y.level()
                || y.distanceToSqr(partner) > (HUDDLE_SIGHT + 2) * (HUDDLE_SIGHT + 2)) return false;
        var theirs = partner.status().reactions().weather();
        if (theirs.stage == Stage.HUDDLE && theirs.partner == y) {
            answered = true;
            // Two that set out toward each other at once: the lower id keeps leading, the other takes it in.
            if (leads && theirs.leads && y.getUUID().compareTo(partner.getUUID()) > 0) { leads = false; stand = null; pressedAt = -1; }
            return Reactions.free(partner);
        }
        return leads && !answered && ticks - approachFrom <= HUDDLE_ANSWER;
    }
    private void huddle(ServerLevel level) {
        long now = level.getGameTime();
        if (!level.isRaining()) {
            // The rain is over: a wet body shakes it off, a dry one goes about its day.
            if (y.life().wetness() >= SHAKE_WETNESS && now >= shakeAfter) {
                GameplayLog.limited(y, "weather", "huddle.end", 600, "huddle ended partner={} pressed={} ticks={} reason=rain_stopped",
                        partner == null ? null : partner.getUUID(), pressedAt >= 0, ticks);
                partner = null; pressedAt = -1; huddleAfter = now + HUDDLE_REST;
                stage = Stage.SHAKE; ticks = 0;
                queueBeat("rain_shake", "none");
            } else end();
            return;
        }
        if (Sky.at(level, y.blockPosition()).wet() && ticks > 20) { end(); return; } // in the rain again: look for a roof
        if (partner != null && !paired()) {
            // The other left (its own need, a fright) or never took it in: a leader still shaken stays put alone, the one that held still is free.
            if (leads && !answered) {
                unreachable = partner;
                GameplayLog.limited(y, "weather", "huddle.unanswered", 600, "huddle not taken in partner={} ticks={}", () -> new Object[]{
                        unreachable.getUUID(), ticks - approachFrom});
            }
            partner = null; pressedAt = -1;
            if (!leads) { end(); return; }
        }
        if (ticks > HUDDLE_LIMIT || leads && ticks > 100 && !shaken()) { end(); return; }
        if (partner == null) {
            // Alone it keeps an eye out: a kin or friend who comes in out of the rain or finishes what it was doing is sought.
            SurfaceApproach.halt(y);
            if ((now + y.getId()) % 5 == 0) {
                var suitor = suitor();
                if (suitor != null) { accept(suitor); ticks = 0; return; }
            }
            if (now < partnerScanAfter) return;
            partnerScanAfter = now + PARTNER_SCAN;
            var seek = seekPartner();
            if (seek.partner() == null) return;
            pair(seek.partner());
        }
        if (leads && pressedAt >= 0 && y.position().subtract(stand).horizontalDistanceSqr() > HUDDLE_SLACK * HUDDLE_SLACK)
            pressedAt = -1; // pushed off its place: it walks back in (the other, mirroring the clock, is free of it too)
        if (leads && pressedAt < 0) {
            // Someone else sitting on its place sends it to the partner's other side.
            if (stand == null || occupied(level, stand)) stand = chooseStand(level);
            if (stand == null || ticks - approachFrom > HUDDLE_APPROACH) {
                GameplayLog.limited(y, "weather", "huddle.stand", 600,
                        "huddle stand unavailable partner={} reason={} ticks={} distance={} stand={}", () -> new Object[]{partner.getUUID(),
                        stand == null ? "no_free_side" : "not_reached", ticks - approachFrom, Math.round(y.distanceTo(partner) * 10) / 10.0, stand});
                // The other is released by its own next check; this one trembles alone and looks to someone else this time.
                unreachable = partner; partner = null; stand = null;
                SurfaceApproach.halt(y);
                return;
            }
            if (!SurfaceApproach.walkAround(y, stand, partner, .8)) return;
            press(now);
        }
        SurfaceApproach.halt(y);
        if (!leads) {
            // The one that holds still keeps the leader's pressed clock, its side and the way it faces.
            var theirs = partner.status().reactions().weather();
            pressedAt = theirs.pressedAt;
            if (pressedAt >= 0) { partnerLeft = !theirs.onRight; facing = theirs.facing; }
        }
        if (pressedAt >= 0) SurfaceApproach.face(y, facing);
    }
    /** The nearer of the two sheltered stands pressed against the partner's sides, both facing the way it already faces. */
    private Vec3 chooseStand(ServerLevel level) {
        Vec3 best = null;
        for (boolean right : new boolean[] {true, false}) {
            var at = SurfaceApproach.floor(y, SideContact.beside(y, partner, facing, right));
            if (at == null || Math.abs(at.y - partner.getY()) > .5 || !Sky.sheltered(level, BlockPos.containing(at)) || occupied(level, at)) continue;
            if (best == null || y.distanceToSqr(at) < y.distanceToSqr(best)) { best = at; onRight = right; }
        }
        return best;
    }
    /** Another body (not this one or its partner) sits where this one would stand at {@code at}. */
    private boolean occupied(ServerLevel level, Vec3 at) {
        var body = y.getBoundingBox().move(at.subtract(y.position())).deflate(.005);
        return !level.getEntitiesOfClass(LivingEntity.class, body, o -> o != y && o != partner && o.isAlive()).isEmpty();
    }
    /** Pressed together at its stand: on the partner's right it has the partner on its left, and both face the same way. */
    private void press(long now) {
        partnerLeft = onRight;
        pressedAt = now;
        int suppressed = GameplayLog.admit(y, "weather", "huddle.pressed", 600);
        if (suppressed < 0) return;
        var to = partner.position().subtract(y.position());
        GameplayLog.limitedEvent(y, "weather", suppressed, "huddle pressed partner={} side={} centres={} afterTicks={}",
                partner.getUUID(), partnerLeft ? "left" : "right", Math.round(to.horizontalDistance() * 100) / 100.0, ticks);
    }
    /** Whether a perceived thunder clap still frightens this individual (boldness-scaled interval and storm cap). */
    public boolean thunderFrightened(long now) {
        return ThunderFear.active(now, startled, y.level().isThundering(), y.life().personality().boldness());
    }
    /** A thunder clap it perceived through the shared perception layer: it flinches; a pressed pair, startled together, nestles in again after it. */
    void clap(long now, double distance, Senses.Via via) {
        if (!Reactions.thunderListener(y) || y.life().isSleeping() || y.isInWaterOrBubble()) return;
        startled = now;
        y.mind().felt(EmotionEvent.FRIGHTENED, ExcitedLeak.Stimulus.LOUD_NOISE);
        if (pressedAt >= 0) pressedAt = now + STARTLE_TICKS;
        if (stage == Stage.NONE && !y.isPassenger()) Performances.play(y, "fear.thunder_clap", Facts.of("thunder"));
        GameplayLog.limited(y, "weather", "thunder", 600, "thunder clap heard distance={} via={} stage={} partner={}", () -> new Object[]{
                    Math.round(distance), via, stage, partner == null ? null : partner.getUUID()});
    }

    /** Search on foot, reach dry ground, then release routine movement: an urgent offer for rain and rising water, an ordinary one for shaking off and huddling. */
    public static final class WeatherGoal extends DriveGoal {
        private final YukkuriEntity y;
        public WeatherGoal(YukkuriEntity y) { super(y); this.y = y; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        private WeatherReaction weather() { return y.status().reactions().weather(); }
        @Override protected boolean eligible() { return weather().stage != Stage.NONE ? weather().keeps() : weather().wouldStart() != Stage.NONE; }
        @Override protected List<Desire> wants() {
            var held = y.drive().held();
            if (held != null && held.executor() == this && stillValid()) return List.of(held.desire());
            var stage = weather().wouldStart();
            if (stage == Stage.NONE) return List.of();
            // One that has come over to press beside this body waits only HUDDLE_ANSWER for it, far less than a held errand takes to yield
            // to an ordinary want (ten evaluations), so the answer is urgent.
            boolean urgent = stage == Stage.FLOOD || stage == Stage.RUN || stage == Stage.HUDDLE && weather().sought();
            return List.of(Desire.offer("weather", stage == Stage.FLOOD ? "flood" : stage == Stage.RUN ? "shelter" : stage == Stage.SHAKE ? "shake" : "huddle",
                    null, stage == Stage.FLOOD ? 95 : stage == Stage.RUN ? 70 : stage == Stage.SHAKE ? 30 : 35, 0, urgent ? Tier.URGENT : Tier.ORDINARY,
                    () -> List.of(y.blockPosition(), stage), () -> "weather " + stage.name().toLowerCase(Locale.ROOT)));
        }
        // A body settled into its huddle is not drawn off by a calmer errand (a vagrant's house-hunting); it ends itself.
        @Override public Commitment commitment() { return weather().stage == Stage.HUDDLE ? Commitment.SOFT : Commitment.NONE; }
        @Override public boolean stillValid() { return weather().keeps(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
            if (!weather().commitPlan()) return false;
            weather().start();
            return true;
        }
        @Override public ExecutorGate.Step advance() {
            weather().tick();
            return ExecutorGate.Step.RUNNING;
        }
        @Override public void end(String reason) { if (weather().stage != Stage.NONE) weather().end(); }
    }
}
