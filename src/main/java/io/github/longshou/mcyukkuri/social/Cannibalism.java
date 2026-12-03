package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.body.HalfFood;
import io.github.longshou.mcyukkuri.body.RemainsCause;
import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.life.EcologyMovement;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.GriefMath;
import io.github.longshou.mcyukkuri.mind.GriefVow.Lost;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.perception.Senses;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.pathfinder.Path;

/**
 * The smell of the dead and the taboo of eating one's own kind (komicolle 11518847: eating one's kind is forbidden yet not rare; the dead give off
 * a stench only yukkuri smell). User ruling 2026-10-18: a kind's corpse reeks to every ordinary yukkuri (a predator smells only predator bodies), hat or no hat, fresh or not, so there is no
 * "hatless remains as a sweet". Everything below is project design built on that:
 * <ul>
 * <li>Avoid: any idle individual walks out of remains' smell once it exceeds what it bears (the gradient and tolerance are in
 *     {@link RemainsRot}: kin and mourners bear more, a rotten body outstinks every tolerance; what an observer smells is
 *     {@link RemainsRot#reeks}); the wish to leave grows with the excess, which sets how far, how fast and how soon it looks again.
 *     The unease itself is in {@code MindLife.surroundings}. One that was starving
 *     enough to consider a body and turned it down looks at it for about a second first, or plays the reaction once in place if there is no way out.</li>
 * <li>Carrion: only a starved free adult (below 4 nutrition) may eat a fresh or stale body of an ordinary kind, never a rotten one ({@link CorpseFood#edible}, not even an offered one) or a predator's,
 *     and only when {@link CannibalDrive#carrion} says so (hunger, friendliness, self-control, kinship and fondness: most refuse even at zero),
 *     with a heavy rise in unease ("cannibal_guilt"). Pets, owned and house individuals never take part, and the remains of kept
 *     individuals are never eaten. <b>Exception:</b> a body its owner offered to this very child ({@code social/SelfOffering}) is eaten
 *     without disgust, by anyone of that child's age, with grief instead, if it can bring itself to it ({@link CannibalDrive#acceptScore}: need,
 *     the instinct to live, composure and selfishness for it, clinging attachment and timidity against it); otherwise it weeps beside the body
 *     ({@code Mode.REFUSE}) and weighs the meal again soon, its instinct for life rising as its health falls. The offered body lies in two
 *     halves: each bite comes from one half only ({@link CorpseFood}), the half not being eaten by one it sees, else the nearer.</li>
 * <li>Guard: a kin of the dead (adult, free) that sees (see {@link Senses}) a carrion eater at the body weighs its will by the tie to the dead,
 *     its own friendliness, attachment, boldness and self-control, and its hunger ({@link CannibalDrive#guard}). Willing, it guards: a timid
 *     one stands by the body and puffs every 75 ticks until the eater is out of 7 blocks or has fled, or it gives up (a persistence of 480-720
 *     ticks, or the eater's puffs frighten it into flight, or the body is empty); a bold one chases and strikes past each knockback until
 *     the eater is out of 7 blocks or cowers beyond 4.5 blocks. Unwilling, it only stares (witness) and says so. The eater that is driven
 *     off waits 120-480 ticks by its fear of the guard and weighs that fear against the meal when it returns ({@link CannibalDrive#carrion}).</li>
 * <li>Hunt: below 12 nutrition with no food in sight, a free adult may bite a living, adult, free-living yukkuri that the intelligence-based
 *     recognition treats as fair game (an unrecognized hatless individual that it does not fear as a monster) and eat what leaks.</li>
 * </ul>
 */
public final class Cannibalism extends Goal {
    private enum Mode { NONE, AVOID, CARRION, HUNT, GUARD, WITNESS, REFUSE }
    private final YukkuriEntity entity;
    private Mode mode = Mode.NONE;
    private RemainsEntity body;
    private YukkuriEntity prey;
    private Path away;
    private int elapsed, biteClock, bites, scanWait, smellWait;
    /** Ticks until the next look for an eater at a kin body (every {@link #GUARD_SCAN} while one is near or it mourns, else every 40-80). */
    private int guardScan;
    /** Whether the last look found a kin body within {@link #WATCH_RANGE} blocks. */
    private boolean kinBodyNear;
    /** Ticks still to look at a refused body before walking out of its smell (AVOID only; the body is {@link #body}). */
    private int glance;
    /** Below this nutrition a body of its kind comes up as food at all; who then eats is {@link CannibalDrive#carrion}. */
    private static final int CARRION_NUTRITION = 4;
    /** The visible refusal: about a second looking at the body it will not eat. */
    private static final int GLANCE_TICKS = 20;
    /** After leaving (or bearing) a smell the next errand is not a second walk at once. */
    private static final int SMELL_WAIT = 600;
    /** Remaining loaded ticks, so unloading pauses the cooldown just as it did before persistence. */
    private static final String HUNT_COOLDOWN = "CannibalHuntCooldown";
    private int huntCooldown() { return entity.getPersistentData().getInt(HUNT_COOLDOWN); }
    private boolean offeredBody;
    /** The half of an offered body it eats from (null for whole remains), the first-contact pause before its first bite, and whether it has arrived. */
    private HalfFood.Side half;
    private int hesitation;
    private boolean arrived;
    /** REFUSE: the game tick its weeping hold ends, its health when it began, whether it has wept yet, whether a sibling it saw was already eating at the start, and why the hold ended (null while it goes on). */
    private long refuseUntil;
    private float refuseHealth;
    private boolean wept, siblingEating;
    private String refuseEnd;
    private String lastReason = "idle";
    private boolean running;
    private double decisionScore;
    private String decision = "none";
    private int guardCooldown;
    private boolean guardAttacks;
    /** How a guard's watch ended (set where it is decided, spoken and logged in {@link #stop()}); null while it goes on or when it was only preempted. */
    private String guardEnd;
    /** Guard counters: puffs and strikes made, ticks to the next puff, ticks the chase has not closed in, the closest it got, ticks the eater has stayed away fleeing, ticks it was airborne. */
    private int puffs, strikes, puffClock, blocked, awayTicks, airTicks, witnessTicks;
    private double closest;
    /** The smell it is walking out of (null for a leaf swaddle) and how badly it wants out: set at AVOID's start, they set its pace, face and next wait. */
    private RemainsRot.Source avoiding;
    private double avoidDesire, avoidSpeed;

    /** A kin looks for an eater this often while a kin body is near or it mourns. */
    private static final int GUARD_SCAN = 15;
    /** The kin body within this many blocks keeps the guard's watch at {@link #GUARD_SCAN}. */
    private static final double WATCH_RANGE = 8;
    /** An eater this close (squared) to the body is at it: a guard begins, and drives it out of this radius (7 blocks). */
    private static final double INTRUSION_SQ = 49;
    /** The timid guard's protest cycle, its stand from the body (squared 2.2 blocks) and the first puff's delay after it has said what it saw. */
    private static final int PUFF_EVERY = 75, FIRST_PUFF = 20;
    private static final double GUARD_STAND_SQ = 4.84;
    /**
     * The eater in flight for this many ticks is driven out: before the timid guard at once (it ran from the puffs and has left the meal; a
     * small pen keeps it from getting far, and puffing on at a fleeing body only adds fright), before the bold one beyond 4.5 blocks for 80 ticks.
     */
    private static final double BOLD_AWAY_SQ = 20.25;
    private static final int TIMID_AWAY_TICKS = 40, BOLD_AWAY_TICKS = 80;
    /** A bold guard whose chase has not closed in for this many ticks tries the eater's flank, at the second it puffs fierce, at the third it stops. */
    private static final int FLANK_FROM = 10, FIERCE_AT = 40, BLOCKED_STOP = 80;
    /** A knocked-back eater is waited for this long before the guard walks to where it lies. */
    private static final int LANDING_WAIT = 40;
    /** The guard's looks: kept after it gave up, after it only stared, after a chase it could not close, after driving the eater out. */
    private static final int GAVE_UP_COOLDOWN = 300, WITNESS_COOLDOWN = 400, BLOCKED_COOLDOWN = 200, RELENT_COOLDOWN = 100;
    /** The witness stands back from the eater by about a block, then stares a while. */
    private static final int WITNESS_STAND = 20;
    /** The whole watch, bold or timid, ends by this many ticks (decided in {@link #guard()} so it is spoken and cooled down). */
    private static final int GUARD_LIMIT = 900;

    public Cannibalism(YukkuriEntity entity) {
        this.entity = entity; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        scanWait = 40 + entity.getRandom().nextInt(60);
        guardScan = 40 + entity.getRandom().nextInt(60);
    }

    private ServerLevel level() { return (ServerLevel) entity.level(); }
    /** Distance (squared) from its feet to what it goes to: the body, or the centre of its half. */
    private double bodyDistanceSq() { return half == null ? entity.distanceToSqr(body) : entity.position().distanceToSqr(body.halfCentre(half)); }
    /** Contact reach (squared) at the body; a half is as wide as the living body was. */
    private double bodyReachSq() {
        double width = half == null ? body.getBbWidth() : body.getBbWidth() / RemainsCause.SPLIT_WIDTH_SCALE;
        return CARRION_CONTACT_BASE + width * width;
    }
    private SurfaceApproach.Result approachBody() {
        return half == null ? EcologyMovement.approachResult(entity, body, 1) : SurfaceApproach.walkResult(entity, body.halfCentre(half), null, 1);
    }
    public boolean active() { return mode != Mode.NONE; }
    /** Status observation: what it is doing and why not. */
    // Same contact boundaries as carrion()/hunt(); observation never performs another bite.
    private static final double CARRION_CONTACT_BASE = 1.6;
    private static final double HUNT_CONTACT_MARGIN = .18;

    /** Current phase only; the presentation arbiter separately requires this exact Goal to be running. */
    @Nullable public String activity() {
        if (mode == Mode.NONE) return null;
        if (entity.life().mealTicks() > 0) return entity.life().activity();
        return switch (mode) {
            case AVOID -> away == null ? null : glance > 0 ? Behaviors.CANNIBAL_WAIT : Behaviors.CANNIBAL_AVOID;
            case CARRION -> body == null || !body.isAlive() ? null
                    : bodyDistanceSq() > bodyReachSq() ? Behaviors.CANNIBAL_APPROACH : Behaviors.CANNIBAL_WAIT;
            case REFUSE -> body == null || !body.isAlive() ? null
                    : bodyDistanceSq() > bodyReachSq() ? Behaviors.CANNIBAL_APPROACH : Behaviors.CANNIBAL_REFUSE;
            case GUARD -> prey != null && prey.isAlive() ? guardAttacks ? Behaviors.SELF_DEFENSE : Behaviors.SANCTION_DECLARE : null;
            case WITNESS -> prey != null && prey.isAlive() ? Behaviors.CANNIBAL_WAIT : null;
            case HUNT -> {
                if (prey == null || !prey.isAlive()) yield null;
                double reach = (entity.getBbWidth() + prey.getBbWidth()) * .5 + HUNT_CONTACT_MARGIN;
                yield entity.distanceToSqr(prey) > reach * reach ? Behaviors.CANNIBAL_HUNT : Behaviors.CANNIBAL_WAIT;
            }
            default -> null;
        };
    }

    public String describe() {
        return "mode=" + mode.name().toLowerCase() + " smellWait=" + smellWait + " scanWait=" + scanWait + " free=" + free() + " eligible=" +
                eligible() + " last=" + lastReason + " huntCooldown=" + huntCooldown()
                + " decision=" + decision + " score=" + Math.round(decisionScore) + " guardStyle=" + (guardAttacks ? "attack" : "puff")
                + " body=" + (body == null ? null : body.getUUID()) + " target=" + (prey == null ? null : prey.getUUID());
    }
    private boolean free() {
        return entity.status().identity().free();
    }
    private boolean eligible() {
        return entity.isAlive() && !entity.inert() && !entity.isPanicking() && !entity.isCommandPlaying() && !entity.bereaving()
                && !entity.profile().houseBody() && !entity.profile().dangerToYukkuri() && !entity.life().isSleeping()
                && !entity.body().dying() && !entity.operations().active() && !entity.isPassenger()
                && !entity.playLife().active() && !entity.isInWaterOrBubble() && !entity.mind().nonYukkuri();
    }
    /** Witnessed an offering parent's death: evaluate the split body as soon as the bereavement beat finishes (zero scan wait). */
    public void noticeOffered() { scanWait = 0; }

    /** Every tick from the entity. */
    public void clock() {
        if (entity.level().isClientSide) return;
        if (scanWait > 0) scanWait--;
        if (guardScan > 0) guardScan--;
        if (smellWait > 0) smellWait--;
        if (guardCooldown > 0) guardCooldown--;
        int cooldown = huntCooldown();
        if (cooldown > 1) entity.getPersistentData().putInt(HUNT_COOLDOWN, cooldown - 1);
        else if (cooldown == 1) entity.getPersistentData().remove(HUNT_COOLDOWN);
    }

    /** A body its owner offered to this very individual (social/SelfOffering). */
    private boolean offeredToMe(CompoundTag data) {
        if (!RemainsRot.offered(data)) return false;
        if (data.hasUUID("OfferedTo") && data.getUUID("OfferedTo").equals(entity.getUUID())) return true;
        // The same finite offered body can feed the donor's other dependent children too.
        return !entity.family().adult() && data.hasUUID("Identity")
                && (data.getUUID("Identity").equals(entity.family().mother()) || data.getUUID("Identity").equals(entity.family().father()));
    }
    /** Whether this individual could bring itself to eat these remains right now. */
    public boolean mayEat(RemainsEntity remains) {
        var data = remains.data();
        // Nobody takes a rotten or dissolved body, not even one offered to it (a stale offered body is no longer an offering).
        if (!CorpseFood.edible(data)) return false;
        if (offeredToMe(data)) return entity.isAlive();
        // A predator's body is no food for an ordinary kind.
        if (RemainsRot.predator(data)) return false;
        if (!free() || !entity.family().adult() || !YukkuriConfig.CANNIBAL_CARRION.get() || data.getBoolean("Kept")) return false;

        // Every corpse of a kind reeks; only starvation brings it up at all, and then the stats decide (CannibalDrive.carrion).
        return entity.life().nutrition() < CARRION_NUTRITION;
    }
    private boolean relatedBody(RemainsEntity remains) {
        var data = remains.data();
        return data.hasUUID("Identity") && kin(data.getUUID("Identity"), data.hasUUID("Partner") ? data.getUUID("Partner") : null);
    }
    /** The half of this body it is eating from right now (null when it is not eating it, or the body is whole): a sibling that sees it takes the other. */
    @Nullable private HalfFood.Side eatingHalf(RemainsEntity remains) { return running && mode == Mode.CARRION && body == remains ? half : null; }
    private boolean eats(RemainsEntity remains) { return running && mode == Mode.CARRION && body == remains; }
    /** Whether it is running its defence of this very body (its guard raises the stench it bears, body/RemainsRot). */
    public boolean guards(RemainsEntity remains) { return running && mode == Mode.GUARD && body == remains; }
    /** Whether it is defending this body against {@code eater} (a puff or a flinch at it does not end the watch; only flight does). */
    public boolean guardingAgainst(YukkuriEntity eater) { return running && mode == Mode.GUARD && prey == eater; }
    /** The face of its guard: fierce for the one that drives the eater, frowning through tears for the one that only protests. */
    public String guardFace() { return guardAttacks ? "fierce" : "teary_frown"; }
    /** The guard gives way before this one's puffs (it fled): its watch ends, spoken by whoever answered the puff, and it keeps off for a while. */
    public void guardYielded(YukkuriEntity eater) {
        if (guardingAgainst(eater)) guardEnd = "yielded";
    }
    /**
     * The remains of its kind this body is going to eat or eating (never an offering, never a hunt), or null: what a kin watching it perceives
     * as someone eating the dead.
     */
    @Nullable RemainsEntity intrusion() {
        return running && mode == Mode.CARRION && !offeredBody && body != null && body.isAlive() ? body : null;
    }
    /** Eating, or going to eat, the body of its kind that it was not offered: a puff at it answers with ashamed or defiant words. */
    public boolean eatingCarrion() { return intrusion() != null; }
    private CannibalDrive carrionDrive(RemainsEntity remains) { return carrionDrive(remains, guardFear(remains)); }
    private CannibalDrive carrionDrive(RemainsEntity remains, int guardFear) {
        var p = entity.life().personality();
        int affection = remains.data().hasUUID("Identity")
                ? YukkuriWorldData.get(level()).affinity(entity.getUUID(), remains.data().getUUID("Identity")) : 0;
        return CannibalDrive.carrion(entity.life().nutrition(), RemainsRot.stage(remains.data()), p.friendliness(), p.selfControl(),
                relatedBody(remains), affection, guardFear);
    }
    /** The worst fear it holds of any adult it sees within 4 blocks of the remains (a guard it perceives); 0 when none. */
    private int guardFear(RemainsEntity remains) {
        int worst = 0;
        var p = entity.life().personality();
        for (var other : level().getEntitiesOfClass(YukkuriEntity.class, remains.getBoundingBox().inflate(4, 2, 4),
                y -> y != entity && y.isAlive() && y.family().adult() && Senses.sees(entity, y)))
            worst = Math.max(worst, p.fear(other.getUUID()));
        return worst;
    }
    /** After being driven off, or running out of a guard it fears: no new errand of this kind for 120-480 ticks by its fear of that one. */
    public void hesitate(YukkuriEntity by) { hesitate(entity.life().personality().fear(by.getUUID())); }
    private void hesitate(int fear) { scanWait = Math.max(scanWait, CannibalDrive.hesitation(fear)); }
    /** A puff (or the guard itself) forced it off its meal: the meal stops at once and is not tried again before it has hesitated. */
    public void driven(YukkuriEntity by) {
        boolean meal = eatingCarrion();
        stop();
        if (meal) hesitate(by);
    }
    private CannibalDrive huntDrive(YukkuriEntity target) {
        var p = entity.life().personality();
        return CannibalDrive.hunt(entity.life().nutrition(), p.temperament(), p.fear(target.getUUID()),
                powerDifference(target), p.escalationScore());
    }
    private boolean readyToHunt() {
        return entity.life().nutrition() < 12 && free() && entity.family().adult() && huntCooldown() == 0
                && YukkuriConfig.CANNIBAL_UNRECOGNIZED.get() && !entity.sanction().active() && entity.life().canAcceptBodyFood();
    }
    /** A sighting or an invitation to bully is also a chance to recognise prey. */
    public boolean chooseHuntOverScorn(YukkuriEntity target) {
        if (active()) return mode == Mode.HUNT && prey == target;
        if (!readyToHunt() || !eligible() || !combatFit() || !huntDrive(target).willing()
                || findPrey() != target || ordinaryFoodAvailable()) return false;
        scanWait = 0;
        return true;
    }
    private double powerDifference(YukkuriEntity target) {
        double own = entity.getBbWidth() * entity.body().healthRatio() * entity.species().traits().might();
        double other = target.getBbWidth() * target.body().healthRatio() * target.species().traits().might();
        return 20 * Math.clamp(own / Math.max(.01, other) - 1, -1, 1);
    }
    private boolean combatFit() {
        return entity.body().healthRatio() > .4f && entity.life().energy() >= 15
                && !entity.isOnFire() && !entity.body().footBurned();
    }
    private boolean decide(String kind, Entity target, CannibalDrive drive, boolean capable) {
        decisionScore = drive.score();
        boolean accepted = capable && drive.willing();
        decision = kind + (accepted ? "_accepted" : capable ? "_unwilling" : "_unfit");
        var p = entity.life().personality();
        GameplayLog.limited(entity, "cannibal", decision, 200,
                "decision={} target={} score={} threshold={} nutrition={} health={} energy={} friendliness={} selfControl={} boldness={}", () -> new Object[]{
                    decision, target.getUUID(), drive.score(), drive.threshold(), entity.life().nutrition(), entity.body().healthRatio(),
                    entity.life().energy(), p.friendliness(), p.selfControl(), p.boldness()});
        lastReason = decision;
        return accepted;
    }
    /** Only actual running approach/feeding counts as a threat, not a candidate discovered by canUse. */
    /**
     * Eating a yukkuri's flesh, from a corpse (offered or not) or live prey: it takes no comfort from it, so the swallow keeps the guilty face and
     * is quiet (a corpse's apology already said what it feels).
     */
    public boolean eatingFlesh() { return running && (mode == Mode.CARRION || mode == Mode.HUNT); }
    /**
     * A kin of the dead that perceives (Senses) a carrion eater at the body, within {@link #INTRUSION_SQ} of it: willing, it guards the body,
     * otherwise it only stares at the eater (the witness reaction). The look is every {@link #GUARD_SCAN} ticks while a kin body is near.
     */
    private boolean beginGuard() {
        if (guardCooldown > 0 || !free() || !entity.family().adult()) return false;
        var near = entity.getBoundingBox().inflate(10, 3, 10);
        var bodies = level().getEntitiesOfClass(RemainsEntity.class, near, r -> r.isAlive() && relatedBody(r));
        kinBodyNear = bodies.stream().anyMatch(r -> entity.distanceToSqr(r) <= WATCH_RANGE * WATCH_RANGE);
        if (bodies.isEmpty()) return false;
        for (var eater : level().getEntitiesOfClass(YukkuriEntity.class, near,
                y -> y != entity && y.isAlive() && y.cannibalism().intrusion() != null && Senses.sees(entity, y))) {
            var remains = eater.cannibalism().intrusion();
            if (!bodies.contains(remains) || eater.distanceToSqr(remains) > INTRUSION_SQ || !Senses.sees(entity, remains)) continue;
            var p = entity.life().personality();
            var data = remains.data();
            var dead = data.getUUID("Identity");
            var deadPartner = data.hasUUID("Partner") ? data.getUUID("Partner") : null;
            var tie = Bonds.lostRelation(entity, dead, deadPartner);
            float closeness = Bonds.closeness(entity, dead, deadPartner);
            boolean mourning = switch (entity.mind().feeling().griefStageFor(dead)) {
                case ONSET, PEAK, EASING -> true;
                case NONE, FADING -> false;
            };
            var drive = CannibalDrive.guard(CannibalDrive.bondBonus(tie == Lost.PARTNER, tie == Lost.CHILD, mourning, closeness), p.friendliness(),
                    p.attachment(), p.boldness(), p.selfControl(), YukkuriWorldData.get(level()).affinity(entity.getUUID(), dead),
                    entity.life().nutrition());
            boolean capable = entity.body().healthRatio() > .2f && entity.life().energy() >= 10;
            boolean willing = decide("guard", eater, drive, capable);
            if (!capable) {
                guardCooldown = RELENT_COOLDOWN;
                return false;
            }
            body = remains; prey = eater; guardEnd = null;
            puffs = strikes = blocked = awayTicks = airTicks = 0; puffClock = FIRST_PUFF; closest = Double.MAX_VALUE;
            if (!willing) return begin(Mode.WITNESS, "guard_witness");
            guardAttacks = p.boldness() - p.fear(eater.getUUID()) * .5 + powerDifference(eater) >= 50 && combatFit();
            return begin(Mode.GUARD, guardAttacks ? "guard_attack" : "guard_puff");
        }
        return false;
    }
    private boolean kin(UUID dead, UUID deadPartner) {
        return Bonds.corpseKin(entity, dead, deadPartner);
    }

    @Override public boolean canUse() {
        if (active()) return true;
        boolean guardDue = guardScan == 0, errandDue = scanWait == 0;
        if (!guardDue && !errandDue || !eligible()) return false;
        if (guardDue) {
            // Near a kin body, or mourning, it watches closely for someone at it; elsewhere the look comes as seldom as an errand's.
            guardScan = kinBodyNear || entity.mind().feeling().mourning() ? GUARD_SCAN : 40 + entity.getRandom().nextInt(40);
            if (beginGuard()) return true;
        }
        if (!errandDue) return false;
        scanWait = 40 + entity.getRandom().nextInt(40);
        float nutrition = entity.life().nutrition();
        boolean foodAvailable = ordinaryFoodAvailable();
        RemainsEntity refused = null;
        if (entity.life().canEat() && !foodAvailable && nutrition < 40) {
            var meal = level().getEntitiesOfClass(RemainsEntity.class, entity.getBoundingBox().inflate(12, 4, 12), this::mayEat).stream()
                    .filter(this::reachable).min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
            if (meal != null) {
                if (offeredToMe(meal.data())) return beginOffered(meal);
                if (decide("carrion", meal, carrionDrive(meal), true)) {
                    body = meal; offeredBody = false;
                    return begin(Mode.CARRION, "carrion");
                }
                refused = meal;
            }
        }
        if (!foodAvailable && readyToHunt()) {
            var target = findPrey();
            if (target != null && decide("hunt", target, huntDrive(target), combatFit())) {
                prey = target; return begin(Mode.HUNT, "hunt");
            }
        }
        // Who eats has been decided above, so hunger no longer keeps it from leaving the smell; a body it just refused is looked at first.
        if (smellWait == 0) {
            // What it feels is the smell above what it bears (tolerance of kin and mourners included): see body/RemainsRot.
            var smelt = RemainsRot.worst(RemainsRot.sources(entity, entity.position(), 0), entity.position());
            var source = smelt == null ? null : smelt.remains();
            var wrap = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(3),
                    other -> other != entity && other.isAlive() && other.leafSwaddle().smells()
                            && !entity.family().caresFor(other) && entity.distanceToSqr(other) <= 9).stream()
                    .min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
            Vec3 smellAt = source != null ? source.position() : wrap != null ? wrap.position() : null;
            if (smellAt != null) {
                // The destination lies beyond the point where the smell has fallen to what it bears, further the more it suffers.
                double excess = smelt == null ? 0 : smelt.excess(entity.position());
                double desire = smelt == null ? 1 : RemainsRot.desire(excess);
                double clear = smelt == null ? 5 : RemainsRot.leaveDistance(smelt.tolerance(), smelt.progress(), desire);
                var route = entity.status().reactions().threat().flight().retreatRoute(smellAt, clear + 2);
                boolean out = route != null && Vec3.atBottomCenterOf(route.getTarget()).distanceToSqr(smellAt) >= clear * clear;
                var turnedDown = source == null ? null : refused;
                if (smelt != null) GameplayLog.limited(entity, "cannibal", "avoid.decide", 100,
                        "stench body={} rot={} distance={} intensity={} tolerance={} excess={} desire={} leaveTo={} route={}", () -> new Object[]{
                            source.getUUID(), RemainsRot.id(source.stage()), entity.position().distanceTo(smellAt), smelt.intensity(entity.position()),
                            smelt.tolerance(), excess, desire, clear, out ? "found" : "none"});
                if (turnedDown != null)
                    GameplayLog.limited(entity, "cannibal", "carrion.turned_down", 200, "carrion refused body={} then={}", () -> new Object[]{
                            turnedDown.getUUID(), out ? "avoid" : "stay"});
                if (out) {
                    away = route; avoiding = smelt;
                    avoidDesire = desire; avoidSpeed = smelt == null ? 1.1 : RemainsRot.leaveSpeed(desire);
                    if (turnedDown != null) { body = turnedDown; glance = GLANCE_TICKS; }
                    return begin(Mode.AVOID, "stench");
                }
                if (turnedDown != null) {
                    // No way out of the smell: the same reaction once, in place, then it bears it (smellWait limits the repeat).
                    entity.showReaction("teary", "stench", FaceTier.Tier.MEDIUM);
                    smellWait = SMELL_WAIT;
                }
            }
        }
        if (decision.equals("none")) lastReason = "nothing to do";
        return false;
    }
    /**
     * The body its parent gave it: it eats (a pause by how readily it does) or weeps beside it (a hold by how clingingly). The same facts
     * decide again each time, so what changes the answer is its health falling.
     */
    private boolean beginOffered(RemainsEntity meal) {
        var t = entity.life().personality().temperament();
        float nutrition = entity.life().nutrition(), health = entity.body().healthRatio();
        double need = CannibalDrive.needUrgency(nutrition, health), instinct = CannibalDrive.instinctFloor(health);
        int affinity = meal.data().hasUUID("Identity") ? YukkuriWorldData.get(level()).affinity(entity.getUUID(), meal.data().getUUID("Identity")) : 0;
        double score = CannibalDrive.acceptScore(need, instinct, t.patient(), t.selfish(), t.attached(), t.timid(), affinity);
        boolean accepts = score >= CannibalDrive.ACCEPT_AT;
        body = meal; offeredBody = true; decisionScore = score;
        decision = accepts ? "offered_accepted" : "offered_refused";
        GameplayLog.event(entity, "offering", "offered body decision={} body={} score={} need={} instinct={} nutrition={} health={} affinity={} half={}",
                decision, meal.getUUID(), Math.round(score), need, instinct, nutrition, health, affinity, CorpseFood.split(meal.data()) ? "split" : "whole");
        if (accepts) {
            half = pickHalf(meal);
            begin(Mode.CARRION, "offered");
            hesitation = CannibalDrive.biteHesitation(score);
            return true;
        }
        refuseUntil = level().getGameTime() + CannibalDrive.refuseHold(t.attached(), need);
        refuseHealth = entity.getHealth();
        refuseEnd = null; wept = false;
        begin(Mode.REFUSE, "offer_refused");
        siblingEating = siblingEats();
        return true;
    }
    /**
     * The half of an offered body it goes to: the only one with food; else the one the eater it sees at the body is not at; else the nearer
     * (the lower UUID takes the left on a tie). Null when the remains are whole.
     */
    @Nullable private HalfFood.Side pickHalf(RemainsEntity remains) {
        var data = remains.data();
        if (!CorpseFood.split(data)) return null;
        boolean left = CorpseFood.half(data, HalfFood.Side.LEFT) > 0, right = CorpseFood.half(data, HalfFood.Side.RIGHT) > 0;
        if (left != right) return left ? HalfFood.Side.LEFT : HalfFood.Side.RIGHT;
        for (var other : level().getEntitiesOfClass(YukkuriEntity.class, remains.getBoundingBox().inflate(4, 2, 4),
                y -> y != entity && y.isAlive() && y.cannibalism().eatingHalf(remains) != null && Senses.sees(entity, y)))
            return other.cannibalism().eatingHalf(remains).other();
        double l = entity.position().distanceToSqr(remains.halfCentre(HalfFood.Side.LEFT)), r = entity.position().distanceToSqr(remains.halfCentre(HalfFood.Side.RIGHT));
        if (Math.abs(l - r) < 1e-4) return entity.getUUID().compareTo(remains.getUUID()) < 0 ? HalfFood.Side.LEFT : HalfFood.Side.RIGHT;
        return l < r ? HalfFood.Side.LEFT : HalfFood.Side.RIGHT;
    }
    /** Only a target on the ground is reached by walking; nothing is bitten from across a gap. */
    private boolean reachable(Entity target) {
        return EcologyMovement.reachable(entity, target.blockPosition());
    }
    /** The mouth must meet the target's real body. */
    private boolean mouthTouches(Entity target) {
        Vec3 toward = target.position().subtract(entity.position());
        SurfaceApproach.face(entity, (float)(Math.toDegrees(Math.atan2(toward.z, toward.x)) - 90));
        Vec3 mouth = MouthPlacement.position(entity);
        var box = target.getBoundingBox();
        Vec3 point = new Vec3(Math.clamp(mouth.x, box.minX, box.maxX), Math.clamp(mouth.y, box.minY, box.maxY),
                Math.clamp(mouth.z, box.minZ, box.maxZ));
        return mouth.distanceToSqr(point) <= .04 && entity.level().clip(new ClipContext(mouth, point,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity)).getType() == HitResult.Type.MISS;
    }
    private boolean begin(Mode next, String reason) {
        mode = next; elapsed = 0; bites = 0; biteClock = 20; lastReason = reason; hesitation = 0; arrived = false;
        return true;
    }
    private boolean ordinaryFoodAvailable() {
        var carried = entity.habitat().carrying();
        if (!carried.isEmpty() && entity.life().acceptsFood(carried)) return true;
        var home = entity.habitat().shelter();
        var pile = home == null ? null : home.pile();
        if (!entity.settlement().underway() && home != null && home.usable(entity) && pile != null
                && home.hasFoodFor(entity, entity) && entity.life().reachable(pile.standCell(), false)) return true;
        return foodNearby() != null;
    }
    private ItemEntity foodNearby() {
        return level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(8, 3, 8),
                i -> i.isAlive() && !i.hasPickUpDelay() && entity.life().acceptsFood(i.getItem())
                        && reachable(i)).stream().findFirst().orElse(null);
    }
    /** A living adult, free-living, unrecognised hatless yukkuri that is not a pet and not a monster; kin and group get no exemption. */
    private YukkuriEntity findPrey() {
        return level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(10, 3, 10), y -> y != entity && y.isAlive()
                        && !y.profile().dangerToYukkuri() && !y.profile().houseBody() && y.family().adult()
                        && Headwear.fairGame(entity, y) && !y.isPassenger() && !y.body().dying()
                        && !Recognition.grotesque(y)
                        && y.getScale() * y.growthScale() <= entity.getScale() * entity.growthScale() * 1.25f
                        && entity.hasLineOfSight(y) && reachable(y)).stream()
                .min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }

    @Override public boolean canContinueToUse() {
        if (!eligible() || elapsed > (mode == Mode.AVOID ? 240 : mode == Mode.GUARD ? GUARD_LIMIT : 600)) return false;
        return switch (mode) {
            // It stops walking where the smell has fallen to what it bears, which lies short of the destination (leaveDistance adds room): no flapping at the edge.
            case AVOID -> glance > 0 || !entity.getNavigation().isDone() && entity.getNavigation().getPath() == away
                    && (elapsed % 10 != 0 || RemainsRot.worst(RemainsRot.sources(entity, entity.position(), 0), entity.position()) != null);
            case CARRION -> body != null && body.isAlive() && mayEat(body);
            case REFUSE -> body != null && body.isAlive() && mayEat(body) && refuseEnd == null;
            case HUNT -> prey != null && prey.isAlive() && !prey.body().dying() && bites < 6 && entity.life().nutrition() < 30
                    && combatFit() && Headwear.fairGame(entity, prey) && !Recognition.grotesque(prey);
            case GUARD -> body != null && body.isAlive() && prey != null && prey.isAlive()
                    && (guardAttacks ? combatFit() : entity.body().healthRatio() > .2f && entity.life().energy() >= 10)
                    && guardEnd == null && entity.distanceToSqr(body) <= 144;
            case WITNESS -> body != null && body.isAlive() && prey != null && prey.isAlive() && elapsed < witnessTicks;
            default -> false;
        };
    }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    @Override public void start() {
        running = true;
        entity.life().interrupt(); entity.social().stop();
        if (mode == Mode.AVOID) { if (glance == 0) retreat(); }
        else if (mode == Mode.HUNT) entity.showReaction("neutral", "hunt_sweet", FaceTier.Tier.MEDIUM);
        else if (mode == Mode.GUARD) {
            // What it saw, said at once: the face is forced over a mourning face (the tie to the dead is why it steps in).
            entity.forceReaction(guardFace(), "corpse_eater_seen", FaceTier.Tier.MEDIUM);
            entity.beat("corpse_guard_seen", guardFace(), "corpse_eater_seen");
        } else if (mode == Mode.WITNESS) witnessOpens();
        GameplayLog.limited(entity, "cannibal", "start." + mode, 200, "started mode={} body={} prey={} nutrition={}",
                mode, body == null ? null : body.getUUID(), prey == null ? null : prey.getUUID(), entity.life().nutrition());
    }
    @Override public void tick() {
        elapsed++;
        if (biteClock > 0) biteClock--;
        switch (mode) {
            case AVOID -> { if (glance > 0) lookAtRefused(); }
            case CARRION -> carrion();
            case REFUSE -> refuse();
            case HUNT -> hunt();
            case GUARD -> guard();
            case WITNESS -> witness();
            default -> { }
        }
    }
    /** The refused body is looked at where it stands; then the usual walk out of the smell. */
    private void lookAtRefused() {
        entity.getLookControl().setLookAt(body, 30, 30);
        EcologyMovement.halt(entity);
        if (--glance == 0) retreat();
    }
    private void retreat() {
        entity.showReaction(avoidDesire >= .4 ? "teary" : "pursed", "stench", FaceTier.Tier.MEDIUM);
        SurfaceApproach.startRetreat(entity, away, avoidSpeed);
        away = entity.getNavigation().getPath();
    }
    private void carrion() {
        entity.getLookControl().setLookAt(body, 30, 30);
        // A guard it sees beside the body and fears (its puffs and blows stay in the relation) weighs on the meal while it walks up or waits: it hesitates.
        if (!offeredBody && entity.life().mealTicks() == 0 && elapsed % 20 == 0) {
            int fear = guardFear(body);
            if (fear > 0 && !carrionDrive(body, fear).willing()) {
                lastReason = "guard_perceived";
                GameplayLog.event(entity, "cannibal", "carrion hesitated body={} guardFear={} nutrition={}", body.getUUID(), fear, entity.life().nutrition());
                stop();
                hesitate(fear);
                return;
            }
        }
        // The half it was eating is empty: the next mouthful comes from the other (no bite ever spills across).
        if (half != null && CorpseFood.half(body.data(), half) <= 0) half = pickHalf(body);
        if (bodyDistanceSq() > bodyReachSq()) {
            if (approachBody() != SurfaceApproach.Result.ARRIVED) lastReason = "approaching_contact";
            return;
        }
        EcologyMovement.halt(entity);
        // The pause before the first bite of a gift it can accept (readier, shorter: 5-40 ticks) starts when it arrives, not when it set out.
        if (!arrived) { arrived = true; biteClock = offeredBody ? hesitation : biteClock; }
        if (biteClock > 0 || entity.life().mealTicks() > 0 || !entity.life().canAcceptBodyFood()) return;
        var data = body.data();
        boolean offered = offeredToMe(data);
        int stage = RemainsRot.stage(data);
        BodyFood.Bite bite = half == null ? body.biteFood() : body.biteFood(half);
        if (bite.isEmpty() || !entity.life().acceptBodyFood(bite)) {
            // canAcceptBodyFood above is exact, so this is only a safety net; a refused take never costs the remains a portion.
            boolean returned = !bite.isEmpty() && CorpseFood.give(body, bite);
            GameplayLog.limited(entity, "cannibal", "carrion.refused", 200,
                    "body meal refused body={} portions={} reason={} returned={}", body.getUUID(), bite.portions(),
                    bite.isEmpty() ? "empty_bite" : "meal_rejected", returned);
            mode = Mode.NONE; return;
        }
        bites++; biteClock = 70;
        GameplayLog.event(entity, "cannibal", "body meal handed off body={} offered={} rot={} bite={} portions={} half={} nutrition={}",
                body.getUUID(), offered, RemainsRot.id(stage), bites, bite.portions(), bite.side(), entity.life().nutrition());
        if (bites == 1) {
            if (offered) {
                UUID parent = data.hasUUID("Identity") ? data.getUUID("Identity") : body.getUUID();
                var p = entity.life().personality();
                float biteMag = GriefMath.offerBite(p.attachment(), p.selfControl());
                if (entity.mind().feeling().kind() == EmotionCourse.Kind.GRIEF && parent.equals(entity.mind().feeling().about())) {
                    if (biteMag > 0) entity.mind().impulse(Sweetness.Channel.LOSS, biteMag, null, "offering",
                            GriefMath.offerBiteId(parent), GriefMath.LOSS_TAU, 100);
                } else {
                    UUID deadPartner = data.hasUUID("Partner") ? data.getUUID("Partner") : null;
                    float total = entity.mind().deathMag(parent, deadPartner) + biteMag;
                    if (total > 0) entity.mind().impulse(Sweetness.Channel.LOSS, total, null, "offering",
                            GriefMath.kinLossId(parent), GriefMath.LOSS_TAU, 100);
                }
                entity.showReaction("teary", "offer_eat", FaceTier.Tier.MEDIUM);
            } else {
                entity.mind().impulse(Sweetness.Channel.LOSS, 25 + stage * 5, null, "cannibal_guilt",
                        "cannibal:" + body.getUUID(), GriefMath.LOSS_TAU, 100);
                entity.showReaction("teary", "eat_kin", FaceTier.Tier.MEDIUM);
            }
        }
    }
    /** Weeping beside the halves of the body it was given (the instinct for life, not the clock alone, ends it: see {@link #beginOffered}). */
    private void refuse() {
        entity.getLookControl().setLookAt(body, 30, 30);
        if (bodyDistanceSq() > bodyReachSq()) {
            if (approachBody() != SurfaceApproach.Result.ARRIVED) lastReason = "approaching_contact";
            return;
        }
        EcologyMovement.halt(entity);
        if (!wept) {
            wept = true;
            boolean shown = entity.showReaction(YukkuriAction.DROOP, "blank_cry", "offer_refuse_corpse", 100, FaceTier.Tier.MEDIUM);
            entity.beat("offer_refuse_corpse", "blank_cry", "offer_refuse_corpse");
            GameplayLog.event(entity, "offering", "phase=REFUSE line=offer_refuse_corpse shown={} body={}", shown, body.getUUID());
        } else if (!entity.hasReaction()) {
            entity.showReaction("blank_cry", "", FaceTier.Tier.MEDIUM);
        }
        if (refuseEnd != null) return;
        if (entity.getHealth() < refuseHealth - .5f) refuseEnd = "health_fell";
        else if (level().getGameTime() >= refuseUntil) refuseEnd = "hold_over";
        // Only a sibling that starts eating after the refusal began changes anything (one already eating then is part of what it refused against).
        else if (!siblingEating && siblingEats()) refuseEnd = "sibling_eating";
        if (refuseEnd != null) {
            lastReason = "offer_refuse_" + refuseEnd;
            GameplayLog.event(entity, "offering", "refusal ended why={} body={} health={} held={} nutrition={}",
                    refuseEnd, body.getUUID(), entity.getHealth(), elapsed, entity.life().nutrition());
        }
    }
    private boolean siblingEats() {
        return !level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(6, 2, 6),
                y -> y != entity && y.isAlive() && y.cannibalism().eats(body) && Senses.sees(entity, y)).isEmpty();
    }
    private void witnessOpens() {
        String face = entity.life().personality().boldness() >= 40 ? "down_angry" : "teary_frown";
        entity.forceReaction(YukkuriAction.STARTLE, face, "corpse_eater_unwilling", FaceTier.Tier.MEDIUM);
        entity.beat("corpse_witness", face, "corpse_eater_unwilling");
        // A block of recoil from what it sees, then it stands and stares.
        var route = entity.status().reactions().threat().flight().retreatRoute(prey.position(), 1);
        boolean back = route != null && SurfaceApproach.startRetreat(entity, route, 1);
        witnessTicks = 60 + entity.getRandom().nextInt(41);
        GameplayLog.event(entity, "cannibal", "guard witness eater={} body={} face={} stepBack={} stare={}",
                prey.getUUID(), body.getUUID(), face, back, witnessTicks);
    }
    private void witness() {
        entity.getLookControl().setLookAt(prey, 30, 30);
        if (elapsed > WITNESS_STAND) EcologyMovement.halt(entity);
    }
    /** One tick of the watch: how it ends is decided here (the eater out of 7 blocks, cowering, hurt, or the guard's own limit), the rest is the timid or bold way. */
    private void guard() {
        if (guardEnd != null) return; // decided (here or by the eater's flight); the goal ends before its next tick
        entity.getLookControl().setLookAt(prey, 30, 30);
        var p = entity.life().personality();
        double eaterAt = prey.distanceToSqr(body);
        boolean cowering = prey.fleeing() && (!guardAttacks || eaterAt > BOLD_AWAY_SQ);
        awayTicks = cowering ? awayTicks + 1 : 0;
        if (CorpseFood.remaining(body.data()) <= 0) guardEnds("gave_up", "body_empty");
        else if (eaterAt > INTRUSION_SQ) guardEnds("driven_out", "out_of_range");
        else if (awayTicks >= (guardAttacks ? BOLD_AWAY_TICKS : TIMID_AWAY_TICKS)) guardEnds("driven_out", "fled");
        else if (guardAttacks && prey.body().healthRatio() <= PeerDefense.FLEE_HEALTH) guardEnds("driven_out", "eater_hurt");
        // At its own limit it gives up only if the eater is still at the body; an eater that has already backed off was driven out.
        else if (elapsed >= (guardAttacks ? GUARD_LIMIT : CannibalDrive.persistence(p.attachment(), p.selfControl())))
            guardEnds(prey.cannibalism().intrusion() == body ? "gave_up" : "driven_out", "persistence");
        if (guardEnd != null) return;
        if (guardAttacks) strike(); else protest();
    }
    private void guardEnds(String end, String why) {
        guardEnd = end;
        lastReason = "guard_" + end;
        GameplayLog.event(entity, "cannibal", "guard ended end={} why={} style={} eater={} body={} eaterDistance={} elapsed={} puffs={} strikes={}",
                end, why, guardAttacks ? "attack" : "puff", prey.getUUID(), body.getUUID(), Math.sqrt(prey.distanceToSqr(body)), elapsed, puffs, strikes);
    }
    /** The timid guard stands beside the body facing the eater and puffs again and again, with tears while it mourns or is afraid of it. */
    private void protest() {
        if (entity.distanceToSqr(body) > GUARD_STAND_SQ) EcologyMovement.approach(entity, body, 1); else EcologyMovement.halt(entity);
        if (puffClock > 0) { puffClock--; return; }
        puffClock = PUFF_EVERY;
        puffs++;
        boolean tearful = entity.mind().feeling().mourning() || entity.life().personality().fear(prey.getUUID()) >= 15;
        String face = tearful ? "puff_teary" : "cheek_puff";
        String line = puffs % 2 == 1 ? "corpse_guard_drive" : "";
        entity.forceReaction(tearful ? YukkuriAction.PUFF_TEARY : YukkuriAction.PUFF, face, line, FaceTier.Tier.MEDIUM);
        entity.beat("corpse_guard_puff", face, line);
        entity.life().spendEnergy(1);
        String answer = Provocation.puffAt(entity, prey);
        GameplayLog.event(entity, "cannibal", "guard puff n={} eater={} answer={} tearful={} eaterDistance={}",
                puffs, prey.getUUID(), answer, tearful, Math.sqrt(prey.distanceToSqr(body)));
    }
    /**
     * The bold guard chases the eater and strikes it each time it is in reach, however far each blow throws it (a knocked-back eater is waited for
     * while it is in the air, then followed on the ground), until it is out of 7 blocks or cowers.
     */
    private void strike() {
        double reach = (entity.getBbWidth() + prey.getBbWidth()) * .5 + .18;
        if (prey.onGround()) airTicks = 0;
        else if (airTicks++ < LANDING_WAIT) { EcologyMovement.halt(entity); lastReason = "guard_wait_landing"; return; }
        double gap = entity.distanceToSqr(prey);
        if (gap > reach * reach || !entity.hasLineOfSight(prey)) { chase(Math.sqrt(gap)); return; }
        blocked = 0; closest = Double.MAX_VALUE;
        EcologyMovement.halt(entity);
        if (biteClock > 0 || !entity.life().spendEnergy(2)) return;
        biteClock = 30;
        strikes++;
        String line = strikes == 1 ? "corpse_guard_drive" : "";
        entity.forceReaction(YukkuriAction.LUNGE_RAM, "fierce", line, FaceTier.Tier.MEDIUM);
        entity.beat("corpse_guard_strike", "fierce", line);
        float before = prey.getHealth();
        boolean accepted = prey.hurt(entity.damageSources().mobAttack(entity), 1);
        if (accepted) {
            prey.knockback(.35, body.getX() - prey.getX(), body.getZ() - prey.getZ());
            prey.hurtMarked = true;
        }
        GameplayLog.event(entity, "cannibal", "guard strike n={} target={} body={} accepted={} health={} -> {}",
                strikes, prey.getUUID(), body.getUUID(), accepted, before, prey.getHealth());
    }
    /** Closing in on the eater on the ground: a chase that gains nothing tries its flank, then puffs fierce, then stops. */
    private void chase(double distance) {
        if (distance < closest - .05) { closest = distance; blocked = 0; } else blocked++;
        // An eater that is fleeing or cowering out of reach and no longer going for the body (a starving guard walks slower than a frightened
        // eater runs) is driven off, not unreachable.
        if (blocked >= BLOCKED_STOP) {
            if (prey.fleeing() && prey.cannibalism().intrusion() != body) guardEnds("driven_out", "fled_out_of_reach");
            else guardEnds("contact_blocked", "no_progress");
            return;
        }
        lastReason = "guard_approach";
        if (blocked == FIERCE_AT) {
            entity.forceReaction(YukkuriAction.PUFF, "fierce", "", FaceTier.Tier.SHORT);
            entity.beat("corpse_guard_puff", "fierce", "");
            Provocation.puffAt(entity, prey);
        }
        if (distance < 4) { entity.getMoveControl().setWantedPosition(prey.getX(), prey.getY(), prey.getZ(), 1.25); return; }
        if (entity.tickCount % 8 != 0) return;
        BlockPos goal = prey.blockPosition();
        if (blocked >= FLANK_FROM && blocked < FIERCE_AT) {
            Vec3 across = prey.position().subtract(entity.position());
            Vec3 side = new Vec3(-across.z, 0, across.x).normalize().scale(blocked / 8 % 2 == 0 ? 1.5 : -1.5);
            goal = BlockPos.containing(prey.position().add(side));
        }
        entity.life().navigate(goal, 1.25, false);
    }
    /** What the watch's end says, and how long before the guard looks again; the eater driven out also waits out its fear of the guard. */
    private void endGuard() {
        switch (guardEnd == null ? "" : guardEnd) {
            case "driven_out" -> {
                say(guardAttacks ? "pursed" : "teary", "corpse_guard_relent");
                guardCooldown = RELENT_COOLDOWN;
                if (prey != null) prey.cannibalism().hesitate(entity);
            }
            case "gave_up" -> { say(guardAttacks ? "teary" : "cry", "corpse_guard_give_up"); guardCooldown = GAVE_UP_COOLDOWN; }
            case "yielded" -> guardCooldown = GAVE_UP_COOLDOWN; // its flight spoke for it (PeerDefense)
            case "contact_blocked" -> guardCooldown = BLOCKED_COOLDOWN;
            default -> { }
        }
    }
    private void say(String face, String line) {
        entity.forceReaction(face, line, FaceTier.Tier.MEDIUM);
        entity.beat("corpse_guard_end", face, line);
    }
    private void hunt() {
        entity.getLookControl().setLookAt(prey, 30, 30);
        double reach = (entity.getBbWidth() + prey.getBbWidth()) * .5 + .18;
        if (entity.life().mealTicks() > 0) return;
        if (entity.distanceToSqr(prey) > reach * reach || !entity.hasLineOfSight(prey)) {
            // The last blocks are walked straight at the target: path navigation ends beside it, still out of biting range.
            if (entity.distanceToSqr(prey) < 16) entity.getMoveControl().setWantedPosition(prey.getX(), prey.getY(), prey.getZ(), 1.25);
            else if (elapsed % 8 == 1) entity.getNavigation().moveTo(prey, 1.25);
            return;
        }
        if (biteClock > 0) return;
        if (!entity.life().canAcceptBodyFood()) return;
        float healthBefore = prey.getHealth();
        BodyFood.Bite bite = prey.hurtBite(level().damageSources().mobAttack(entity), 2);
        if (bite.isEmpty() || !entity.life().acceptBodyFood(bite)) {
            GameplayLog.limited(entity, "cannibal", "hunt.refused", 200,
                    "hunt meal refused prey={} health={} -> {} portions={} reason={}",
                    prey.getUUID(), healthBefore, prey.getHealth(), bite.portions(), bite.isEmpty() ? "empty_bite" : "meal_rejected");
            biteClock = 20; return;
        }
        bites++; biteClock = 35;
        GameplayLog.event(entity, "cannibal", "hunt meal handed off prey={} health={} -> {} bite={} portions={}",
                prey.getUUID(), healthBefore, prey.getHealth(), bites, bite.portions());
        if (!prey.isAlive()) bites = 99;
    }
    @Override public void stop() {
        boolean wasGuard = mode == Mode.GUARD, watching = wasGuard || mode == Mode.WITNESS, refusing = mode == Mode.REFUSE;
        running = false;
        if ((mode == Mode.HUNT || mode == Mode.GUARD) && prey != null && prey.isAlive() && !combatFit()) {
            lastReason = "combat_unfit";
            entity.fleeFrom(prey);
        }
        if (mode != Mode.NONE) GameplayLog.limited(entity, "cannibal", "stop." + mode, 200,
                "stopped mode={} body={} prey={} elapsed={} bites={} last={} nutrition={}",
                mode, body == null ? null : body.getUUID(), prey == null ? null : prey.getUUID(), elapsed, bites, lastReason, entity.life().nutrition());
        if (mode == Mode.AVOID) {
            // Only after it has left (or given up); the harder a body's smell made it suffer the sooner it looks again (a leaf swaddle keeps the fixed wait).
            smellWait = avoiding == null ? SMELL_WAIT : RemainsRot.leaveWait(avoidDesire);
            if (avoiding != null) GameplayLog.limited(entity, "cannibal", "avoid.end", 100,
                    "stench avoid ended body={} distance={} intensity={} tolerance={} excess={} elapsed={} wait={}", () -> new Object[]{
                        avoiding.remains().getUUID(), entity.position().distanceTo(avoiding.remains().position()), avoiding.intensity(entity.position()),
                        avoiding.tolerance(), avoiding.excess(entity.position()), elapsed, smellWait});
        }
        if (mode == Mode.HUNT) entity.getPersistentData().putInt(HUNT_COOLDOWN, 3000);
        if (mode == Mode.CARRION && bites > 0 && offeredBody) entity.showReactionDelayed("blank_cry", "offer_grief", 100, 20);
        if (wasGuard) endGuard();
        // Whoever stood watch over the body it mourns goes back to its side (nothing starts again: the grief course keeps running).
        if (watching && body.identity() != null && body.identity().equals(entity.mind().feeling().about())) entity.mind().feeling().returnToLoss();
        if (mode == Mode.WITNESS) guardCooldown = WITNESS_COOLDOWN; // it has seen this and said so: its stop's short wait must not bring it back at once
        offeredBody = false;
        guardEnd = null;
        mode = Mode.NONE; body = null; prey = null; away = null; avoiding = null; glance = 0; half = null; refuseEnd = null;
        EcologyMovement.halt(entity);
        // Never earlier than a hesitation it was already given (driven, hesitate): the meal is not retried on a fixed 60-tick loop.
        scanWait = Math.max(scanWait, watching ? 10 : 60);
        // A refusal is weighed again soon: a longer wait would be the same hold again; the health that falls in between is what answers.
        if (refusing) scanWait = 10;
    }
}
