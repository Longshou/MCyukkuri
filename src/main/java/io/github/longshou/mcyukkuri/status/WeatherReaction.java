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
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.intent.Attempts;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SleepWakeMath;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.life.WinterPolicy;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.SideContact;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.RaincoatRules;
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
import net.minecraft.world.level.Level;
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
    /** For this long after its water incident closed a body still counts as just out of the water. */
    static final int AFTER_WATER = 200;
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
    /** Shelter approach retry gate: a failed cell is not retried until its world signature changes (reset if moved far or much wetter). */
    private Attempts shelterAttempts = new Attempts();
    /** Cover cells that failed with NO_PATH from a given origin; skipped while still within 3 blocks of that origin (even across wet bands). */
    private final Map<BlockPos, BlockPos> blockedCoverFrom = new HashMap<>();
    private BlockPos exhaustedAt;
    private int exhaustedWetBand = -1;
    /** The search on foot walked its last random leg: the next one is taken as soon as it ends. */
    private boolean searchLeg;
    private final GoTo.Travel searchWalk = new GoTo.Travel();
    private BlockPos searchTarget;
    /** Random search destinations that failed under their world signature: skipped until facts change or rain ends. */
    private final Map<BlockPos, WorldSignature> failedSearch = new HashMap<>();
    private long searchAfter, shakeAfter, huddleAfter, partnerScanAfter, startled = Long.MIN_VALUE / 2;
    private int searchStalls;
    private long searchGiveUpUntil, lastSearchHelpAt;
    private BlockPos searchFailedAt;
    private int recentClaps;
    private long lastClapAt = Long.MIN_VALUE / 2, seekParentUntil = Long.MIN_VALUE / 2;
    private long rainStartedAt = -1, lastWetOpenAt = Long.MIN_VALUE / 2;
    private static final int FLOOD_AVOID_TICKS = 400;
    private static final int FULL_COVER_TICKS = 400;
    private final FloodProgress floodProgress = new FloodProgress();
    private final java.util.Map<BlockPos, Long> floodAvoidedWater = new java.util.HashMap<>();
    private final java.util.Map<BlockPos, Long> fullCoverUntil = new java.util.HashMap<>();
    private BlockPos floodRefusedOrigin, floodRefusedWater, activeFloodWater;
    private long floodRefusedUntil;
    private int floodRefusedCount;
    int ticks;
    private boolean spoke, shakeAfterWater, chilledThisSpell;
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
    private Vec3 stand, partnerAt;
    long pressedAt = -1;
    /** The huddle tick at which it set out toward its partner (its approach is timed from there). */
    private int approachFrom;
    private float facing;

    WeatherReaction(YukkuriEntity y) { this.y = y; }

    public Stage stage() { return stage; }
    /** Still on its way to cover (running or searching), not yet standing in one. */
    public boolean running() { return stage == Stage.RUN || stage == Stage.SEARCH; }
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
    /** A land body that has just come out of the water, its recovery included. */
    private boolean freshFromWater() {
        var water = y.waterDistress();
        return !y.profile().aquatic() && (water.phase() == WaterDistress.Phase.RECOVER || water.closedWithin(AFTER_WATER));
    }
    private double shakeDesireNow() {
        var p = y.life().personality();
        return RainShelter.shakeDesire(y.life().wetness(), RainShelter.tolerance(p.boldness(), p.intelligence()));
    }
    private boolean startledNow() { return y.level().getGameTime() - startled < STARTLE_TICKS; }
    String describe() { return "weather:" + stage.name().toLowerCase(Locale.ROOT) + " sky=" + sky.name().toLowerCase(Locale.ROOT)
            + " searchRadius=" + TravelRange.search(y, 16) + " keepDry=" + keepDry(y)
            + " hungryRain=" + (y.life().nutrition() < 20) + (cover == null ? "" : " cover=" + cover.toShortString())
            + (partner == null ? "" : " partner=#" + partner.getId() + (leads ? " leads" : " holds") + " pressed=" + (pressedAt >= 0)); }

    private int rainRunTicks() {
        return rainStartedAt < 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, Math.max(0, y.level().getGameTime() - rainStartedAt));
    }
    void scan() {
        long now = y.level().getGameTime();
        if (Sky.open(y.level(), y.blockPosition()).wet()) {
            if (rainStartedAt < 0) rainStartedAt = now;
            lastWetOpenAt = now;
        } else if (now - lastWetOpenAt > 200) {
            rainStartedAt = -1;
        }
        sky = Reactions.weatherListener(y) ? Sky.atBody(y) : Sky.CLEAR;
        if (floodRefusedOrigin != null && (approachingWater(3) == null
                || !floodRefusedOrigin.equals(y.blockPosition()) && (now >= floodRefusedUntil || y.blockPosition().distSqr(floodRefusedOrigin) >= 16))) {
            floodRefusedOrigin = floodRefusedWater = null;
            floodRefusedUntil = 0;
            floodRefusedCount = 0;
        }
        floodAvoidedWater.values().removeIf(until -> now >= until);
        fullCoverUntil.values().removeIf(until -> now >= until);
        if (now - lastClapAt >= ThunderFear.HABITUATION_RESET_TICKS) recentClaps = 0;
        if (sky == Sky.CLEAR && stage == Stage.NONE && !y.level().isRaining() && !y.habitat().leaking()) {
            spoke = false;
            if (y.life().wetness() <= 0 && !y.life().temperature().cold()) chilledThisSpell = false;
            resetShelterAttempts();
            blockedCoverFrom.clear();
            fullCoverUntil.clear();
        }
    }
    public static boolean rainAt(YukkuriEntity animal, BlockPos pos) {
        return Sky.rainOnStand(animal, pos);
    }
    /** Hunger below this allows a brief dash into rain for nearby food while still dry ({@link RainShelter#dashWetLimit}). */
    static final float DRY_NUTRITION = RainShelter.DRY_NUTRITION;
    public static boolean keepDry(YukkuriEntity animal) {
        if (!Reactions.prey(animal) || !animal.level().isRaining() || Sky.rainOn(animal)
                || animal.pet().care().raincoated()
                || animal.status().reactions().weather().running()) return false;
        if (BehaviorContinuity.emergency(animal) || animal.family().birthDuty()
                || animal.life().leavingFoundShelter() || animal.social().fetchingOwnHat()
                || animal.cannibalism().avoidingSmell()) return false;
        var life = animal.life();
        return life.nutrition() >= DRY_NUTRITION
                || life.wetness() >= RainShelter.dashWetLimit(life.nutrition(), animal.body().healthRatio(), animal.level().isThundering());
    }
    public static boolean allowsStep(YukkuriEntity animal, BlockPos destination) {
        return !keepDry(animal) || !rainAt(animal, destination);
    }
    private boolean bothered() {
        if (sky == Sky.SNOW) return false;
        if (!sky.wet()) return false;
        boolean darkening = y.level().getRainLevel(1.0f) >= 0.35f || sky == Sky.STORM;
        var p = y.life().personality();
        float tol = RainShelter.tolerance(p.boldness(), p.intelligence());
        return RaincoatRules.fleesRain(y.pet().care().raincoated(), y.life().wetness(), tol,
                RainShelter.darkeningEarlyCover(darkening, sky == Sky.STORM, p.intelligence(), y.family().adult()));
    }
    private double coverDesireNow() {
        var p = y.life().personality();
        float tol = RainShelter.tolerance(p.boldness(), p.intelligence());
        boolean storm = sky == Sky.STORM || y.level().isThundering();
        return RainShelter.coverDesire(y.life().wetness(), tol, y.body().healthRatio(), storm,
                y.life().nutrition(), rainRunTicks(), p.intelligence(), y.family().adult());
    }
    private double runningCoverDesireNow() {
        var p = y.life().personality();
        float tol = RainShelter.tolerance(p.boldness(), p.intelligence());
        boolean storm = sky == Sky.STORM || y.level().isThundering();
        return RainShelter.coverDesire(y.life().wetness(), tol, y.body().healthRatio(), storm,
                RainShelter.DRY_NUTRITION, rainRunTicks(), p.intelligence(), y.family().adult());
    }
    private static final float FRENZY_WET_TRIGGER = 20f;
    private boolean coverUrgentNow() {
        var p = y.life().personality();
        float tol = RainShelter.tolerance(p.boldness(), p.intelligence());
        boolean storm = sky == Sky.STORM || y.level().isThundering();
        return RainShelter.coverUrgent(y.life().wetness(), tol, y.body().healthRatio(), storm, y.life().nutrition(), y.family().adult());
    }
    /** True when stepping out into falling rain or a leak would immediately trigger urgent shelter and pull the body back in. */
    public boolean urgentCoverBlocksExit() {
        return (Sky.open(y.level(), y.blockPosition()).wet() && y.life().rainWetGain() > 0f || y.habitat().leaking()) && coverUrgentNow();
    }
    /** During stage-1 frenzy, soaking rain or thunder takes shelter first; once dry or sheltered, frenzy/company resumes. */
    public boolean urgentShelterInFrenzy() {
        if (!y.mind().inFrenzy()) return false;
        if (stage == Stage.RUN || stage == Stage.SEARCH || stage == Stage.FLOOD || stage == Stage.SHAKE) return true;
        boolean wetHazard = (y.level().isRaining() || y.habitat().leaking()) && Sky.rainOn(y);
        return wetHazard && (y.level().isThundering() || y.life().wetness() >= FRENZY_WET_TRIGGER);
    }
    /** Body needs are the life goal's business, and one out in the rain for its own hat went there on purpose ({@link #keepDry}): this
     *  goal neither holds a hungry individual under a roof nor turns back one fetching its hat. */
    private boolean pressing() {
        var life = y.life();
        return life.nutrition() < DRY_NUTRITION || life.toiletPressure() >= 90 || life.energy() < 10 || y.social().fetchingOwnHat();
    }
    /** Something it is already doing comes first: a meal or other life task, its family, company, play, comfort, duty, or distress from a target; null when idle. */
    private static String busy(YukkuriEntity e) {
        if (!e.life().activity().equals(Behaviors.IDLE)) return "life:" + e.life().activity();
        // Nobody dozes off through a thunderstorm (the darkened sky counts as night for sleep).
        if (e.life().drowsy() && Sky.open(e.level(), e.blockPosition()) != Sky.STORM) return "drowsy";
        var s = Participation.snapshot(e);
        var threat = e.status().reactions().threat();
        // Thunder/rain chill lets sheltered kin huddle together; grief, rage, parting gaze, pain, weakness, or targeted danger keep them out.
        if (!s.physicalBase(false, false, false) || s.reserved() || s.laboring() || s.carrying()
                || s.weak() || s.pain() || s.grieving() || s.raging() || s.partingGaze()
                || e.mind().feeling().kind() == EmotionCourse.Kind.TERROR && e.mind().feeling().about() != null
                || threat.stage() != ThreatReaction.Stage.NONE || threat.holdingStance()) return "participation";
        if (e.duty().claimed()) return "duty";
        if (e.predator().active()) return "predator";
        if (e.family().active()) return "family";
        if (e.dailyLife().active()) return "daily";
        if (e.social().active()) return "social";
        if (e.groupInteraction().active()) return "group";
        if (e.playLife().active() || e.playLife().waiting()) return "play";
        if (e.house().active()) return "house";
        if (e.habitat().active()) return "habitat";
        if (e.settlement().active() || e.settlement().duties().active()) return "settlement";
        if (e.forageTrip().outing()) return "forage_trip";
        if (e.independence().active()) return "independence";
        if (e.keepsake().active()) return "keepsake";
        if (e.childhood().active()) return "childhood";
        if (e.leafSwaddle().active()) return "swaddle";
        return e.woundComfort().active() ? "comfort" : null;
    }
    private boolean seekingParent() { return y.level().getGameTime() < seekParentUntil; }
    /** Cold, or more uneasy than its boldness and age bear, or a timid one in a thunderstorm, or a young one seeking its parent after thunder. */
    private boolean shaken() {
        var personality = y.life().personality();
        float bearable = MindLife.UNEASY * (.5f + personality.boldness() / 100f) * (y.family().adult() ? 1 : .75f);
        return y.life().temperature().cold() || y.mind().unease() >= bearable || seekingParent()
                || Sky.open(y.level(), y.blockPosition()) == Sky.STORM && personality.temperament().is(Gate.TIMID);
    }
    private boolean coldSheltered() { return coldSheltered(y); }
    private static boolean coldSheltered(YukkuriEntity e) {
        return Sky.sheltered(e) || (e.life().temperature().cold() && Sky.bodyCovered(e));
    }
    private boolean coldShelteredStand(BlockPos pos) {
        return Sky.shelteredStand(y, pos) || (y.life().temperature().cold() && Sky.standCovered(y, pos));
    }
    public static boolean welcomesColdHuddle(YukkuriEntity self, YukkuriEntity other, boolean cold, boolean freezing) {
        var p = self.life().personality();
        return WinterPolicy.welcomesColdHuddle(Reactions.kin(self, other), p.trust(other.getUUID()),
                p.fear(other.getUUID()), cold, freezing, p.friendliness(), p.attachment(), p.boldness());
    }
    /** Pure: what it would do now (NONE when nothing; RUN stands for any shelter run, whether or not a cover is known yet). Commits nothing. */
    Stage wouldStart() {
        if (y.isPanicking()) return Stage.NONE;
        if (Reactions.freeForWeather(y)) return wouldStartFree();
        // Still catching its breath on the bank, the one thing it may start is its own shake.
        return Reactions.freeOnBreath(y) && wouldStartFree() == Stage.SHAKE ? Stage.SHAKE : Stage.NONE;
    }
    private Stage wouldStartFree() {
        long now = y.level().getGameTime();
        // A swimmer wading in for her own hat is going to the water on purpose.
        var floodWater = y.social().ownsBodyInWater() ? null : approachingWater(3);
        if (floodWater != null && !floodRefused(floodWater, now))
            return Stage.FLOOD;
        if (y.life().leavingFoundShelter()) return Stage.NONE;
        if (bothered()) return y.social().fetchingOwnHat()
                || now < searchGiveUpUntil && y.blockPosition().equals(searchFailedAt) ? Stage.NONE : Stage.RUN;
        if (BehaviorContinuity.emergency(y) || y.life().isSleeping() || !y.onGround()) return Stage.NONE;
        if (y.life().wetness() >= SHAKE_WETNESS && now >= shakeAfter && !y.duty().claimed()) return Stage.SHAKE;
        if (y.profile().dangerToYukkuri()) return Stage.NONE;
        if (!pressing() && !y.duty().claimed() && (y.level().isRaining() || y.life().temperature().cold()) && coldSheltered() && suitor() != null)
            return Stage.HUDDLE;
        if (now < huddleAfter && !seekingParent() || pressing() || !coldSheltered() || !shaken() || busy(y) != null) return Stage.NONE;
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
        if (!Reactions.freeForWeather(y) || y.isPanicking()) return false;
        if (stage == Stage.FLOOD) return true;
        if (stage == Stage.RUN || stage == Stage.SEARCH)
            return (y.level().isRaining() || y.habitat().leaking()) && !y.social().fetchingOwnHat()
                    && (!y.pet().care().raincoated() || y.life().wetPastTolerance());
        // Let a wet body finish shaking off lethal water before pressing needs pull it back toward forage.
        if (stage == Stage.SHAKE) return true;
        if (pressing()) return false;
        return stage == Stage.HUDDLE || y.level().isRaining();
    }
    void start() {
        ticks = 0;
        stage = planned;
        switch (stage) {
            case SHAKE -> {
                y.cancelReaction();
                y.waterDistress().endBreath();
                shakeAfterWater = y.waterDistress().closedWithin(AFTER_WATER);
                y.beat("rain_shake", "");
                GameplayLog.limited(y, "weather", "shake.start", 600, "shaking water off wetness={} after={}", () -> new Object[]{
                        y.life().wetness(), shakeAfterWater ? "water" : y.level().isRaining() ? "rain" : "rain_stopped"});
            }
            case HUDDLE -> beginHuddle();
            default -> {
                y.life().wakeForDanger("weather");
                y.life().interrupt();
                if (stage == Stage.FLOOD) {
                    activeFloodWater = approachingWater(3);
                    floodProgress.reset(activeFloodWater == null ? 0 : y.position().distanceToSqr(Vec3.atCenterOf(activeFloodWater)), y.getY());
                }
                if (stage != Stage.FLOOD || approachingWater(1) == null)
                    y.family().carry().startFlight(stage == Stage.FLOOD ? "rising_water" : "weather", null);
                GameplayLog.limited(y, "weather", "start", 1200, "shelter response started sky={} stage={} cover={}", sky, stage, cover);
                if (chosenCover != null) logCoverChosen("chosen");
                if (!spoke) {
                    spoke = true;
                    boolean storm = sky == Sky.STORM;
                    if (stage != Stage.FLOOD && !chilledThisSpell && (y.life().wetness() > 0 || y.life().temperature().cold())) {
                        chilledThisSpell = true;
                        y.mind().felt(EmotionEvent.CHILLED); // fire once per cold/wet spell; continuous exposure is sampled in MindLife
                    }
                    String runFace = storm ? "surprise" : BanditLook.restCondition(y) != null ? EcologyPresentation.bandHurryFace(y) : RainShelter.face(y);
                    String runLine = stage == Stage.FLOOD ? "afraid_flood" : RainShelter.line();
                    y.showReaction(runFace, runLine, FaceRules.Tier.MEDIUM);
                    y.beat("rain_run", runLine);
                }
            }
        }
    }
    void end() {
        y.family().carry().endFlight();
        if (stage == Stage.FLOOD && activeFloodWater != null && !Reactions.freeForWeather(y)) {
            refuseFloodWater(activeFloodWater);
        }
        if (stage == Stage.SHAKE && ticks < SHAKE_TICKS) shakeAfter = y.level().getGameTime() + SHAKE_TICKS; // cut off: it shakes again soon
        if (stage == Stage.HUDDLE) {
            GameplayLog.limited(y, "weather", "huddle.end", 600, "huddle ended partner={} pressed={} ticks={} unease={} cold={}", () -> new Object[]{
                        partner == null ? null : partner.getUUID(), pressedAt >= 0, ticks, Math.round(y.mind().unease()), y.life().temperature().cold()});
            huddleAfter = y.level().getGameTime() + HUDDLE_REST;
            partner = null; partnerAt = null; pressedAt = -1; answered = false;
        } else if (stage != Stage.NONE) GameplayLog.limited(y, "weather", "end", 1200,
                "shelter response ended stage={} phaseTicks={} cover={} at={}", stage, ticks, cover, y.blockPosition().toShortString());
        if (!y.level().isRaining() && !y.habitat().leaking() || !Sky.rainOn(y)) {
            resetShelterAttempts();
            blockedCoverFrom.clear();
            failedSearch.clear();
        }
        stage = Stage.NONE; ticks = 0; cover = null; chosenCover = null; activeFloodWater = null; searchLeg = false; searchTarget = null; searchStalls = 0; searchWalk.stop(); shakeAfterWater = false;
        y.getNavigation().stop();
    }

    private void searchOnFoot() {
        stage = Stage.SEARCH; ticks = 0; cover = null; chosenCover = null; searchLeg = false; searchTarget = null; searchStalls = 0; searchWalk.stop();
        y.getNavigation().stop();
    }

    private static String coverKey(BlockPos pos) { return "cover:" + pos.getX() + "," + pos.getY() + "," + pos.getZ(); }

    private WorldSignature shelterSignature(BlockPos target) {
        Vec3 targetVec = target == null ? null : Vec3.atBottomCenterOf(target);
        return WorldSignature.of(targetVec, y.position(), Encounter.occupantIds(y, targetVec));
    }

    /** Room occupancy signature independent of small body shifts so micro-drift does not retry the same occupied or blocked cell. */
    private WorldSignature coverSignature(BlockPos target) {
        Vec3 targetVec = target == null ? null : Vec3.atBottomCenterOf(target);
        return WorldSignature.of(targetVec, null, Encounter.occupantIds(y, targetVec));
    }

    private boolean coverAllowed(BlockPos pos) {
        var failedFrom = blockedCoverFrom.get(pos);
        if (failedFrom != null && y.blockPosition().distSqr(failedFrom) < 9) return false;
        Long fullUntil = fullCoverUntil.get(pos);
        if (fullUntil != null && y.level().getGameTime() < fullUntil) return false;
        return !shelterAttempts.excluded(coverKey(pos), coverSignature(pos));
    }

    /** True when this body recently avoided a rising/flowing water cell (read-only). */
    public boolean hasAvoidedFloodWater() { return !floodAvoidedWater.isEmpty(); }

    /** True while this cell or an adjacent cell was just fled from rising flood water (read-only). */
    public boolean avoidsFloodWater(BlockPos pos) {
        if (pos == null || floodAvoidedWater.isEmpty()) return false;
        long now = y.level().getGameTime();
        for (var entry : floodAvoidedWater.entrySet()) {
            if (now < entry.getValue() && pos.distSqr(entry.getKey()) <= 2.0) return true;
        }
        return false;
    }

    private void rememberFloodCell(BlockPos water) {
        long until = y.level().getGameTime() + FLOOD_AVOID_TICKS;
        if (floodAvoidedWater.size() >= 16) floodAvoidedWater.values().removeIf(t -> y.level().getGameTime() >= t);
        if (floodAvoidedWater.size() < 16) {
            floodAvoidedWater.put(water.immutable(), until);
            floodAvoidedWater.put(y.blockPosition().immutable(), until);
        }
    }

    private void resetShelterAttempts() {
        shelterAttempts = new Attempts();
        exhaustedAt = null;
        exhaustedWetBand = -1;
    }

    private void refreshShelterAttempts() {
        if (!shelterAttempts.exhausted()) return;
        int wetBand = (int) (y.life().wetness() / 30f);
        if (exhaustedAt == null || y.blockPosition().distSqr(exhaustedAt) >= 9 || wetBand > exhaustedWetBand) {
            resetShelterAttempts();
        }
    }

    private void noteExhausted() {
        if (shelterAttempts.exhausted() && exhaustedAt == null) {
            exhaustedAt = y.blockPosition();
            exhaustedWetBand = (int) (y.life().wetness() / 30f);
        }
    }

    private void recordShelterFailure(BlockPos cell, Reason reason) {
        if (cell == null) return;
        if (reason == Reason.NO_PATH) blockedCoverFrom.put(cell.immutable(), y.blockPosition().immutable());
        else if (reason == Reason.NO_ROOM) fullCoverUntil.put(cell.immutable(), y.level().getGameTime() + FULL_COVER_TICKS);
        String key = coverKey(cell);
        var sig = coverSignature(cell);
        if (!shelterAttempts.excluded(key, sig)) shelterAttempts.fail(key, reason, 0, sig);
        noteExhausted();
    }

    private void pickCover() {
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
        refreshShelterAttempts();
        if (shelterAttempts.exhausted()) { chosenCover = null; cover = null; return; }
        Vec3 dangerAt = dangerPos();
        chosenCover = CoverSearch.chooseCover(y, dangerAt, 0, this::coverAllowed, false);
        if (chosenCover == null && y.life().wetness() >= 60f)
            chosenCover = CoverSearch.chooseCover(y, dangerAt, 0, this::coverAllowed, true);
        cover = chosenCover == null ? null : chosenCover.pos();
    }

    private Vec3 dangerPos() {
        var fix = y.status().reactions().threat().evidence();
        return fix == null ? null : fix.at();
    }

    private boolean retargetCover(Reason reason) {
        BlockPos previous = cover;
        recordShelterFailure(previous, reason);
        refreshShelterAttempts();
        if (shelterAttempts.exhausted()) return false;
        Vec3 dangerAt = dangerPos();
        var next = CoverSearch.chooseCover(y, dangerAt, 0, this::coverAllowed, false);
        if (next == null && y.life().wetness() >= 60f)
            next = CoverSearch.chooseCover(y, dangerAt, 0, this::coverAllowed, true);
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
            y.beat("rain_shake", "");
            GameplayLog.limited(y, "weather", "shake.arrival", 1200,
                    "shaking the rain off on arrival; wetness={} cover={}", y.life().wetness(), cover);
        } else {
            stage = Stage.WAIT; ticks = 0;
            y.beat("rain_settle", "");
        }
    }

    /** Water at foot level that runs toward this dry stand and has the height left to reach it (it loses one a block). Still pools,
     *  water below a bank and the edge of a stream that already lies as far as it runs do not start a flight. */
    private BlockPos approachingWater(int range) {
        return approachingWaterAt(y.level(), y.blockPosition(), range);
    }
    /** Water at foot level that runs toward {@code origin} and has the height left to reach it (it loses one a block). */
    public static BlockPos approachingWaterAt(Level level, BlockPos origin, int range) {
        for (int distance = 1; distance <= range; distance++) {
            for (var direction : Direction.Plane.HORIZONTAL) {
                var at = origin.relative(direction, distance);
                var fluid = level.getFluidState(at);
                if (!fluid.is(FluidTags.WATER) || fluid.getAmount() <= distance) continue;
                var flow = fluid.getFlow(level, at);
                if (flow.x * direction.getStepX() + flow.z * direction.getStepZ() >= 0) continue;
                // Water behind a solid wall or above a sunken basin (like a fountain pillar spilling into a recessed pool) cannot reach this stand.
                boolean openLevel = true;
                for (int k = 1; k < distance; k++) {
                    var step = origin.relative(direction, k);
                    if (!level.getBlockState(step).getCollisionShape(level, step).isEmpty()
                            || level.getBlockState(step.below()).getCollisionShape(level, step.below()).isEmpty()) {
                        openLevel = false;
                        break;
                    }
                }
                if (openLevel) return at;
            }
        }
        return null;
    }
    private BlockPos findHigherGround(BlockPos water, int range) {
        var origin = y.blockPosition();
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dx = -range; dx <= range; dx++) for (int dz = -range; dz <= range; dz++) {
            for (int dy = 1; dy <= 2; dy++) {
                var pos = origin.offset(dx, dy, dz);
                if (pos.distSqr(water) <= origin.distSqr(water) || approachingWaterAt(y.level(), pos, 3) != null) continue;
                if (!y.life().dryStand(pos) || !TravelRange.babyDestination(y, pos)) continue;
                double d = origin.distSqr(pos);
                if (d < bestDistSq && y.life().reachable(pos, false)) { bestDistSq = d; best = pos; }
            }
        }
        return best;
    }
    private boolean floodRefused(BlockPos water, long now) {
        return floodRefusedOrigin != null && FloodProgress.refusalHolds(water.equals(floodRefusedWater),
                y.blockPosition().equals(floodRefusedOrigin), y.blockPosition().distSqr(floodRefusedOrigin), now, floodRefusedUntil, 16);
    }

    private void refuseFloodWater(BlockPos water) {
        rememberFloodCell(water);
        floodRefusedOrigin = y.blockPosition();
        floodRefusedWater = water;
        floodRefusedUntil = y.level().getGameTime() + FLOOD_AVOID_TICKS;
        floodRefusedCount++;
    }

    private void giveUpFlood(BlockPos water, String reason) {
        refuseFloodWater(water);
        GameplayLog.limited(y, "weather", "flood.hold", 400,
                "flood flight ended reason={} stallTicks={} at={} water={} count={}",
                reason, floodProgress.stallTicks(), y.blockPosition().toShortString(), water.toShortString(), floodRefusedCount);
        y.showReaction("afraid", "afraid_flood", FaceRules.Tier.MEDIUM);
        y.family().carry().endFlight();
        end();
    }

    void tick() {
        if ((stage == Stage.RUN || stage == Stage.SEARCH) && y.family().carry().tickFlight(null)) return;
        ticks++;
        var level = (ServerLevel) y.level();
        var life = y.life();
        boolean raining = level.isRaining();
        // A thunder clap: it flinches where it is, on the run or pressed under a roof.
        if (startledNow() && stage != Stage.SHAKE) { SurfaceApproach.halt(y); return; }
        // In SEARCH (no chosen target yet), reaching a roof triggers choosing a proper interior cover cell.
        if (stage == Stage.SEARCH && (raining || y.habitat().leaking()) && !Sky.rainOn(y)
                && life.covered(y.blockPosition()) && FoundShelter.streetCoverFree(y, y.blockPosition()) && ticks > 20) {
            pickCover();
            if (cover != null) { stage = Stage.RUN; ticks = 0; logCoverChosen("chosen"); return; }
            arriveCover(level);
            return;
        }
        if (stage != Stage.SEARCH) searchWalk.stop();
        switch (stage) {
            case FLOOD -> {
                // Keep fleeing two blocks past the range-3 entry lip so a body never stops on the exact trigger edge.
                var water = approachingWater(5);
                if (water == null) {
                    floodRefusedOrigin = floodRefusedWater = null;
                    floodRefusedUntil = 0;
                    floodRefusedCount = 0;
                    y.family().carry().reachedCover();
                    end();
                    return;
                }
                rememberFloodCell(water);
                floodProgress.step(y.position().distanceToSqr(Vec3.atCenterOf(water)), y.getY());
                if (floodProgress.stalled()) {
                    giveUpFlood(water, "no_progress");
                    return;
                }
                if (approachingWater(1) != null) y.family().carry().endFlight();
                else if (y.family().carry().tickFlight(null)) return;
                if (ticks % 10 == 1 || y.getNavigation().isDone()) {
                    var away = y.status().reactions().threat().flight().destination(Vec3.atCenterOf(water), 8);
                    if (away != null) SurfaceApproach.startRetreat(y, life.path(BlockPos.containing(away), false), 1.4);
                    else {
                        var climb = findHigherGround(water, 6);
                        if (climb != null) SurfaceApproach.startRetreat(y, life.path(climb, false), 1.4);
                        else if (ticks >= 20) giveUpFlood(water, "no_route");
                    }
                }
            }
            case RUN -> {
                if (cover == null || !life.dryStand(cover) || !FoundShelter.streetCoverFree(y, cover)) {
                    if (!retargetCover(Reason.NO_ROOM)) searchOnFoot();
                    return;
                }
                Vec3 spot = Vec3.atBottomCenterOf(cover);
                double reach = y.distanceToSqr(spot);
                if (Encounter.occupied(y, spot)) {
                    if (retargetCover(Reason.NO_ROOM)) return;
                    if (!Sky.rainOn(y) && life.covered(y.blockPosition())
                            && !Encounter.occupied(y, y.position()) && FoundShelter.streetCoverFree(y, y.blockPosition())) {
                        arriveCover(level); return;
                    }
                    // No free cell: look for other cover instead of standing in the rain.
                    if (reach < 9) { searchOnFoot(); return; }
                }
                double pace = sky == Sky.STORM ? 1.5 : 1.3;
                var result = SurfaceApproach.walkResult(y, spot, null, pace);
                if ((result == SurfaceApproach.Result.ARRIVED || reach < .04 && !Sky.rainOn(y))
                        && !Encounter.occupied(y, spot) && FoundShelter.streetCoverFree(y, y.blockPosition())) {
                    arriveCover(level);
                    return;
                }
                if (result == SurfaceApproach.Result.BLOCKED) {
                    if (retargetCover(Reason.NO_PATH)) return;
                    if (!Sky.rainOn(y) && life.covered(y.blockPosition())
                            && !Encounter.occupied(y, y.position()) && FoundShelter.streetCoverFree(y, y.blockPosition())) {
                        arriveCover(level); return;
                    }
                    searchOnFoot();
                }
            }
            case WAIT -> {
                SurfaceApproach.halt(y);
                if (!y.activeGoalLook() && !y.holdingAddressLook()) SurfaceApproach.face(y, outwardYaw);
                if ((raining || y.habitat().leaking()) && Sky.rainOn(y) && ticks > 10) {
                    if (cover == null) searchOnFoot(); else { stage = Stage.RUN; ticks = 0; }
                    return;
                }
                if (!raining && !y.habitat().leaking()) {
                    if (life.wetness() >= SHAKE_WETNESS && level.getGameTime() >= shakeAfter) {
                        stage = Stage.SHAKE; ticks = 0;
                        y.beat("rain_shake", "");
                    } else end();
                } else if (ticks >= SETTLE_TICKS) end();
            }
            case SEARCH -> {
                long now = level.getGameTime();
                if (now >= searchAfter && SearchBudget.take(level)) {
                    pickCover();
                    searchAfter = now + 80;
                    if (cover != null) { stage = Stage.RUN; ticks = 0; logCoverChosen("chosen"); return; }
                }
                // Start the first search leg immediately (tick 1), and take another right after a walked leg ends (else at the search
                // cadence), excluding destinations that already failed under the same world signature.
                boolean legDone = false;
                if (searchLeg) {
                    var stand = Vec3.atBottomCenterOf(searchTarget);
                    legDone = searchWalk.tick("rain_search", y, stand, sky == Sky.STORM ? 1.7 : 1.4,
                            () -> SurfaceApproach.arrived(y, stand)) != IntentRunner.Result.RUNNING;
                }
                if (legDone) {
                    if (searchTarget != null && y.blockPosition().distSqr(searchTarget) > 4)
                        failedSearch.put(searchTarget, shelterSignature(searchTarget));
                    searchTarget = null;
                    searchLeg = false;
                }
                if (legDone || !searchLeg && ticks % 20 == 1) {
                    int range = Math.max(14, TravelRange.search(y, 14));
                    for (int dy : new int[]{3, 8}) {
                        for (int attempt = 0; attempt < 6 && !searchLeg; attempt++) {
                            var next = DefaultRandomPos.getPos(y, range, dy);
                            if (next == null || y.distanceToSqr(next) < 4) continue;
                            var pos = BlockPos.containing(next);
                            var sig = shelterSignature(pos);
                            if (sig.equals(failedSearch.get(pos))) continue;
                            // Escaping rain ignores voluntary baby home radius (TravelRange).
                            if (life.dryStand(pos) && searchWalk.admits(y, Vec3.atBottomCenterOf(pos))) {
                                searchLeg = true;
                                searchTarget = pos;
                                searchStalls = 0;
                                GameplayLog.limited(y, "weather", "search.leg", 400,
                                        "search leg started target={} wetness={} range={} dy={}", pos.toShortString(), Math.round(life.wetness()), range, dy);
                            } else {
                                failedSearch.put(pos, sig);
                            }
                        }
                        if (searchLeg) break;
                    }
                    if (!searchLeg && tryFallbackShelterLeg(level)) {
                        searchStalls = 0;
                    } else if (!searchLeg) {
                        searchStalls++;
                        String stuckReason = life.energy() <= 0f ? "energy_zero" : "penned_no_route";
                        GameplayLog.limited(y, "weather", "search.none", 400,
                                "search leg unavailable at={} wetness={} failed={} exhausted={} stalls={} reason={} energy={}",
                                y.blockPosition().toShortString(), Math.round(life.wetness()), failedSearch.size(),
                                shelterAttempts.exhausted(), searchStalls, stuckReason, Math.round(life.energy()));
                        if (now - lastSearchHelpAt >= 200) {
                            lastSearchHelpAt = now;
                            if (!y.family().adult()) y.family().coldCry();
                            Performances.play(y, "sad.need_care", Facts.of(""));
                        }
                        if (searchStalls >= 3) {
                            searchFailedAt = y.blockPosition().immutable();
                            searchGiveUpUntil = now + 160;
                            failedSearch.clear();
                            end();
                            return;
                        }
                    }
                }
                if (!raining && !y.habitat().leaking()) { stage = Stage.SHAKE; ticks = 0; y.beat("rain_shake", ""); }
            }
            case SHAKE -> {
                SurfaceApproach.halt(y);
                if (ticks < SHAKE_TICKS) return;
                float before = life.shakeOff();
                shakeAfter = level.getGameTime() + SHAKE_REST;
                GameplayLog.limited(y, "weather", "shake.done", 600, "shook the water off wetness={} -> {}", before, life.wetness());
                boolean relievedAfterWater = shakeAfterWater && !y.profile().aquatic();
                if ((raining || y.habitat().leaking()) && !Sky.rainOn(y)) {
                    outwardYaw = CoverSearch.outwardRainYaw(level, y.blockPosition());
                    stage = Stage.WAIT; ticks = 0; shakeAfterWater = false;
                    y.beat("rain_settle", "");
                } else {
                    end();
                    if (relievedAfterWater) Performances.play(y, "bittersweet.water_relief", Facts.of(""));
                }
            }
            case HUDDLE -> huddle(level);
            default -> { }
        }
    }

    /** Fallback escape when random shelter legs find nowhere: nearby cover/higher dry ground/wall side, parent, or home. */
    private boolean tryFallbackShelterLeg(ServerLevel level) {
        var origin = y.blockPosition();
        var life = y.life();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
            for (int dy = 4; dy >= -1; dy--) {
                var pos = origin.offset(dx, dy, dz);
                if (pos.equals(origin) || !level.hasChunkAt(pos)) continue;
                var sig = shelterSignature(pos);
                if (sig.equals(failedSearch.get(pos)) || !life.dryStand(pos)) continue;
                boolean roofed = life.covered(pos) || !Sky.rainOnStand(y, pos);
                boolean higher = pos.getY() > origin.getY();
                boolean byWall = false;
                for (var dir : Direction.Plane.HORIZONTAL) {
                    var side = pos.relative(dir);
                    if (level.getBlockState(side).isSolidRender(level, side)) { byWall = true; break; }
                }
                if (!roofed && !higher && !byWall) continue;
                double score = Math.sqrt(pos.distSqr(origin)) + (roofed ? 0.0 : higher ? 6.0 : 12.0);
                if (score >= bestScore) continue;
                if (searchWalk.admits(y, Vec3.atBottomCenterOf(pos))) {
                    bestScore = score;
                    best = pos.immutable();
                } else {
                    failedSearch.put(pos.immutable(), sig);
                }
            }
        }
        if (best == null && !y.family().adult()) {
            var parent = y.family().closestParent();
            if (parent != null && parent.blockPosition().distSqr(origin) >= 4
                    && !shelterSignature(parent.blockPosition()).equals(failedSearch.get(parent.blockPosition()))
                    && searchWalk.admits(y, parent.position())) best = parent.blockPosition().immutable();
        }
        if (best == null) {
            var home = life.homeStand();
            if (home != null && home.distSqr(origin) >= 4
                    && !shelterSignature(home).equals(failedSearch.get(home))
                    && searchWalk.admits(y, Vec3.atBottomCenterOf(home))) best = home.immutable();
        }
        if (best == null) return false;
        searchLeg = true;
        searchTarget = best;
        GameplayLog.limited(y, "weather", "search.fallback", 400,
                "search fallback leg target={} wetness={} higher={} covered={}",
                best.toShortString(), Math.round(life.wetness()), best.getY() > origin.getY(), life.covered(best));
        return true;
    }

    private void logStreetCover(ServerLevel level) {
        var at = y.blockPosition();
        var roof = FoundShelter.roofKind(level, at);
        if (roof != null && FoundShelter.streetUser(y) && y.onGround() && !Sky.rainOn(y))
            GameplayLog.event(y, "weather", "street rain cover reached spot={} at={}", roof, at.toShortString());
    }

    // ---- huddle --------------------------------------------------------------------------------------------------

    /** Who it would press beside, or why the nearest one in sight is not that one (for the log). */
    private record Seek(YukkuriEntity partner, String nearest) {}
    /** Kin first, then the most trusted friend in sight under the same rain. Kin are always sought; a friend only when it
     *  feels like company this time (attachment, as for any outing together). Not the one it could not reach this time. */
    private Seek seekPartner() {
        boolean company = y.life().temperature().cold() || !y.family().adult()
                || y.getRandom().nextFloat() < y.life().personality().companionshipProbability();
        YukkuriEntity best = null;
        int bestScore = Integer.MIN_VALUE;
        String nearest = "none";
        double nearestDistance = Double.MAX_VALUE;
        for (var other : y.level().getEntitiesOfClass(YukkuriEntity.class, y.getBoundingBox().inflate(HUDDLE_SIGHT, 2, HUDDLE_SIGHT),
                o -> o != y && o != unreachable && y.hasLineOfSight(o))) {
            boolean kin = Reactions.kin(y, other);
            boolean parent = seekingParent() && other.family().careParentOf(y);
            var refusal = !kin && !parent && !company ? "no_company" : refusal(other, y);
            if (refusal != null) {
                if (y.distanceToSqr(other) < nearestDistance) { nearestDistance = y.distanceToSqr(other); nearest = other.getUUID() + ":" + refusal; }
                continue;
            }
            int score = (parent ? 2000 : 0) + (kin ? 1000 : 0) + y.life().personality().trust(other.getUUID()) - (int) y.distanceTo(other);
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
        if (!coldSheltered(other)) return "not_sheltered";
        if (!other.life().canRecognize(asker) || !asker.life().canRecognize(other)) return "unrecognized";
        boolean cold = other.life().temperature().cold() || asker.life().temperature().cold();
        boolean freezing = other.life().temperature().freezing() || asker.life().temperature().freezing();
        if (other.life().personality().fear(asker.getUUID()) >= HUDDLE_FEAR || asker.life().personality().fear(other.getUUID()) >= HUDDLE_FEAR)
            return "afraid";
        if (welcomesColdHuddle(other, asker, cold, freezing) && welcomesColdHuddle(asker, other, cold, freezing)) return null;
        return Reactions.kin(other, asker) || other.life().personality().trust(asker.getUUID()) > 0 ? "afraid" : "stranger";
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
        partner = suitor; leads = false; answered = true; pressedAt = -1; stand = partnerAt = null;
        GameplayLog.limited(y, "weather", "huddle.accept", 600, "huddle accepted partner={} kin={} trust={} distance={}", () -> new Object[]{
                suitor.getUUID(), Reactions.kin(y, suitor), y.life().personality().trust(suitor.getUUID()), Math.round(y.distanceTo(suitor) * 10) / 10.0});
    }
    private void beginHuddle() {
        pressedAt = -1; partner = unreachable = null; leads = answered = false; stand = partnerAt = null;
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
        partner = other; leads = true; answered = false; stand = partnerAt = null; facing = other.getYRot(); pressedAt = -1; approachFrom = ticks;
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
            if (leads && theirs.leads && y.getUUID().compareTo(partner.getUUID()) > 0) { leads = false; stand = partnerAt = null; pressedAt = -1; }
            return Reactions.free(partner);
        }
        if (theirs.stage == Stage.HUDDLE && theirs.partner != null && theirs.partner != y) return false;
        return leads && !answered && ticks - approachFrom <= HUDDLE_ANSWER && refusal(partner, y) == null;
    }
    private void huddle(ServerLevel level) {
        long now = level.getGameTime();
        if (!level.isRaining() && !y.life().temperature().cold()) {
            // The rain is over: a wet body shakes it off, a dry one goes about its day.
            if (y.life().wetness() >= SHAKE_WETNESS && now >= shakeAfter) {
                GameplayLog.limited(y, "weather", "huddle.end", 600, "huddle ended partner={} pressed={} ticks={} reason=rain_stopped",
                        partner == null ? null : partner.getUUID(), pressedAt >= 0, ticks);
                partner = null; pressedAt = -1; huddleAfter = now + HUDDLE_REST;
                stage = Stage.SHAKE; ticks = 0;
                y.beat("rain_shake", "");
            } else end();
            return;
        }
        if (Sky.rainOn(y) && ticks > 20) { end(); return; } // in the rain again: look for a roof
        if (partner != null && !paired()) {
            // The other left (its own need, a fright) or never took it in: a leader still shaken stays put alone, the one that held still is free.
            if (leads && !answered) {
                unreachable = partner;
                GameplayLog.limited(y, "weather", "huddle.unanswered", 600, "huddle not taken in partner={} ticks={}", () -> new Object[]{
                        unreachable.getUUID(), ticks - approachFrom});
            }
            partner = null; partnerAt = null; pressedAt = -1; answered = false;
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
        if (leads && pressedAt >= 0 && (y.position().subtract(stand).horizontalDistanceSqr() > HUDDLE_SLACK * HUDDLE_SLACK
                || partnerAt != null && partner.position().subtract(partnerAt).horizontalDistanceSqr() > HUDDLE_SLACK * HUDDLE_SLACK)) {
            pressedAt = -1; // either body shifted off its spot: re-seat beside the partner's new position
            stand = partnerAt = null;
        }
        if (leads && pressedAt < 0) {
            // Someone else sitting on its place or a partner who drifted sends it to re-pick a free side.
            if (stand == null || occupied(level, stand)
                    || partnerAt != null && partner.position().subtract(partnerAt).horizontalDistanceSqr() > HUDDLE_SLACK * HUDDLE_SLACK) {
                stand = chooseStand(level);
                partnerAt = partner.position();
            }
            if (stand == null || ticks - approachFrom > HUDDLE_APPROACH) {
                GameplayLog.limited(y, "weather", "huddle.stand", 600,
                        "huddle stand unavailable partner={} reason={} ticks={} distance={} stand={}", () -> new Object[]{partner.getUUID(),
                        stand == null ? "no_free_side" : "not_reached", ticks - approachFrom, Math.round(y.distanceTo(partner) * 10) / 10.0, stand});
                // The other is released by its own next check; this one trembles alone and looks to someone else this time.
                unreachable = partner; partner = null; stand = partnerAt = null; answered = false;
                SurfaceApproach.halt(y);
                return;
            }
            if (!SurfaceApproach.walkAround(y, stand, partner, .8)) return;
            if (!answered) { SurfaceApproach.halt(y); return; }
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
            if (at == null || Math.abs(at.y - partner.getY()) > .5 || !coldShelteredStand(BlockPos.containing(at)) || occupied(level, at)) continue;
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
        partnerAt = partner.position();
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
    /** A thunder clap it perceived through the shared perception layer: distance-, courage-, age-, habituation-, and wall-muffle-scaled;
     *  young seek their parents, and bodies in a run/search/huddle flinch in place. */
    void clap(long now, double distance, Senses.Via via, boolean muffled, String source) {
        if (!Reactions.thunderListener(y) || y.isInWaterOrBubble()) return;
        int boldness = y.life().personality().boldness();
        boolean young = !y.family().adult();
        if (now - lastClapAt >= ThunderFear.HABITUATION_RESET_TICKS) recentClaps = 0;
        recentClaps++;
        lastClapAt = now;
        float loudness = ThunderFear.clapLoudness(distance, io.github.longshou.mcyukkuri.perception.Cue.THUNDER.loudness,
                boldness, young, recentClaps, muffled);
        boolean woke = false;
        if (y.life().inSleepTask()) {
            if (!y.life().wakeableByVoice() || loudness < 0.30f
                    || !SleepWakeMath.thunderWakes(y.life().sleepDepth(), distance, boldness, young)) {
                return;
            }
            woke = y.life().wakeForAlarm(null, "thunder");
        }
        if (loudness >= 0.25f) startled = now;
        if (ThunderFear.seeksParent(loudness, boldness, young) && y.childhood().shouldStayWithParents() && !y.isPassenger()) {
            seekParentUntil = now + ThunderFear.clapHold(boldness);
            huddleAfter = 0;
        }
        y.mind().feltWithStimulus(EmotionEvent.FRIGHTENED, loudness, 0.95f, false, "thunder", null);
        if (pressedAt >= 0 && loudness >= 0.25f) pressedAt = now + STARTLE_TICKS;
        if (!woke && loudness >= 0.25f
                && (stage == Stage.NONE || stage == Stage.RUN || stage == Stage.SEARCH || stage == Stage.HUDDLE)
                && (!y.isPassenger() || Reactions.freeInHat(y)) && !y.life().dazed())
            Performances.play(y, "fear.thunder_clap", Facts.of("thunder"));
        GameplayLog.limited(y, "weather", "thunder", 600,
                "thunder clap heard source={} distance={} via={} muffled={} claps={} loudness={} stage={} partner={}",
                () -> new Object[]{source, Math.round(distance), via, muffled, recentClaps,
                        String.format(Locale.ROOT, "%.2f", loudness), stage, partner == null ? null : partner.getUUID()});
    }

    /** Search on foot, reach dry ground, then release routine movement: an urgent offer for rain and rising water, an ordinary one for shaking off and huddling. */
    public static final class WeatherGoal extends DriveGoal {
        private final YukkuriEntity y;
        public WeatherGoal(YukkuriEntity y) { super(y); this.y = y; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        private WeatherReaction weather() { return y.status().reactions().weather(); }
        @Override protected boolean eligible() { return weather().stage != Stage.NONE ? weather().keeps() : weather().wouldStart() != Stage.NONE; }
        @Override protected List<Desire> wants() {
            var held = y.drive().held();
            var activeStage = weather().stage;
            if (held != null && held.executor() == this && stillValid()) {
                if (activeStage != Stage.RUN && activeStage != Stage.SEARCH) return List.of(held.desire());
                // Once already running for cover, hunger must not drop urgency and pull the body back out into rain mid-run.
                return List.of(Desire.offer("weather", "shelter", null, weather().runningCoverDesireNow(), 0,
                        Tier.URGENT, () -> List.of(y.blockPosition(), activeStage),
                        () -> "weather " + activeStage.name().toLowerCase(Locale.ROOT)));
            }
            var stage = weather().wouldStart();
            if (stage == Stage.NONE) return List.of();
            boolean urgent = stage == Stage.FLOOD || stage == Stage.RUN && weather().coverUrgentNow();
            boolean sought = stage == Stage.HUDDLE && weather().sought();
            // Out of the water a shake is one of the first things wanted, and it is done right where the body stands.
            boolean drench = stage == Stage.SHAKE && weather().freshFromWater();
            double strength = stage == Stage.FLOOD ? 95 : stage == Stage.RUN ? weather().coverDesireNow()
                    : drench ? weather().shakeDesireNow() : stage == Stage.SHAKE ? 30 : 35;
            var desire = Desire.offer("weather", stage == Stage.FLOOD ? "flood" : stage == Stage.RUN ? "shelter" : stage == Stage.SHAKE ? "shake" : "huddle",
                    null, strength, 0, urgent ? Tier.URGENT : Tier.ORDINARY,
                    () -> List.of(y.blockPosition(), stage), () -> "weather " + stage.name().toLowerCase(Locale.ROOT));
            return List.of(sought || drench ? desire.aside(0) : desire);
        }
        // A body settled into its huddle is not drawn off by a calmer errand (a vagrant's house-hunting); it ends itself.
        @Override public Commitment commitment() {
            var stage = weather().stage;
            return stage == Stage.HUDDLE || stage == Stage.RUN || stage == Stage.SEARCH || stage == Stage.SHAKE ? Commitment.SOFT : Commitment.NONE;
        }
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
