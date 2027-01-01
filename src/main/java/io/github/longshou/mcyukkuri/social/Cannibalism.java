package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.settlement.ForageThreat;
import io.github.longshou.mcyukkuri.settlement.SettlementSeasons;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.body.FillingResource;
import io.github.longshou.mcyukkuri.body.HalfFood;
import io.github.longshou.mcyukkuri.body.RemainsCause;
import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.life.EcologyMovement;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.GriefMath;
import io.github.longshou.mcyukkuri.mind.GriefVow.Lost;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.DangerMath;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.pathfinder.Path;
import net.neoforged.neoforge.event.EventHooks;

/**
 * The smell of the dead and the taboo of eating one's own kind (komicolle 11518847: eating one's kind is forbidden yet not rare; the dead give off
 * a stench only yukkuri smell). User ruling 2026-10-18: a kind's corpse reeks to every ordinary yukkuri (a predator smells only predator bodies), hat or no hat, fresh or not, so there is no
 * "hatless remains as a sweet". Everything below is project design built on that:
 * <ul>
 * <li>Avoid: any idle individual walks out of remains' smell once it exceeds what it bears (the gradient and tolerance are in
 *     {@link RemainsRot}: kin and mourners bear more, a rotten body outstinks every tolerance, yet kin of the dead stay put while they still mourn it; what an observer smells is
 *     {@link RemainsRot#reeks}); the wish to leave grows with the excess, which sets how far, how fast and how soon it looks again.
 *     The unease itself is in {@code MindLife.surroundings}. One that was starving
 *     enough to consider a body and turned it down looks at it for about a second first, or plays the reaction once in place if there is no way out.</li>
 * <li>Carrion: only a starved free adult (below 4 nutrition) may eat a fresh or stale body of an ordinary kind, never a rotten one ({@link CorpseFood#edible}, not even an offered one) or a predator's,
 *     and only when {@link CannibalDrive#carrion} says so (hunger, friendliness, self-control, kinship, fondness, guard fear and stench above its own shared tolerance from {@link RemainsRot}: most refuse even at zero),
 *     with a heavy rise in unease ("cannibal_guilt"). While pushing into a corpse's smell it slows, cringes at the first strong whiff, and may turn back out of the smell (with a cooldown and condition-changed retry); at reach it sniffs and cringes, then lowers its mouth ({@code corpse_eater_tempt}) and emits {@link Cue#CARRION_ATTEMPT} before biting and chewing reluctantly. Pets, owned and house individuals never take part, and the remains of kept
 *     individuals are never eaten. <b>Exception:</b> a body its owner offered to this very child ({@code social/SelfOffering}) is eaten
 *     without disgust, by anyone of that child's age, with grief instead, if it can bring itself to it ({@link CannibalDrive#acceptScore}: need,
 *     the instinct to live, composure and selfishness for it, clinging attachment and timidity against it); otherwise it weeps beside the body
 *     ({@code Mode.REFUSE}) and weighs the meal again soon, its instinct for life rising as its health falls. The offered body lies in two
 *     halves: each bite comes from one half only ({@link CorpseFood}), the half not being eaten by one it sees, else the nearer.</li>
 * <li>Guard: a kin of the dead (adult, free) reacts only when it perceives {@link Cue#CARRION_ATTEMPT} via {@link Senses} (emitted when
 *     the eater lowers its mouth to probe or bites) and actually sees the kin remains (hearing alone turns it to look and still requires sight of the body).
 *     It weighs its will by the tie to the dead, its own friendliness, attachment, boldness and self-control, and its hunger ({@link CannibalDrive#guard}). Willing, it guards: a timid
 *     one stands by the body and puffs every 75 ticks until the eater is out of 7 blocks or has fled, or it gives up (a persistence of 480-720
 *     ticks, or the eater's puffs frighten it into flight, or the body is empty); a bold one chases and strikes past each knockback until
 *     the eater is out of 7 blocks or cowers beyond 4.5 blocks. Against a predator nobody stands up: the kin only
 *     looks on, and the ordinary fear of it drives it away by its own values (user ruling 2026-12-24). Unwilling, it only stares (witness) and says so. The eater itself decides its
 *     120-480 tick wait from its own fear when driven off or fleeing a guard, and weighs that fear against the meal when it returns ({@link CannibalDrive#carrion}).</li>
 * <li>Hunt: below 12 nutrition with no food in sight, a free adult may bite a living, adult, free-living yukkuri that the intelligence-based
 *     recognition treats as fair game (an unrecognized hatless individual that it does not fear as a monster) and eat what leaks.</li>
 * </ul>
 */
public final class Cannibalism extends DriveGoal {
    private enum Mode { NONE, AVOID, CARRION, HUNT, GUARD, WITNESS, REFUSE }
    private final YukkuriEntity entity;
    private Mode mode = Mode.NONE;
    private RemainsEntity body;
    /** Dropped remains stack being guarded or witnessed when the eater fed on a carried/dropped REMAINS item instead of a RemainsEntity. */
    @Nullable private ItemEntity guardDrop;
    private YukkuriEntity prey;
    /** The corpse eater being guarded against or witnessed (ordinary yukkuri or predator yukkuri). */
    private LivingEntity eater;
    /** How it gets at the eater it guards against, or at its prey. */
    private final CloseIn closeIn;
    /** Short glance-back window after hearing {@link Cue#CARRION_ATTEMPT} with clear line of sight so a listener facing away can turn and verify by sight. */
    @Nullable private LivingEntity heardEater;
    @Nullable private Entity heardBody;
    private CannibalDrive.IntentCue heardCue = CannibalDrive.IntentCue.OPEN_MOUTH;
    private long heardUntil;
    private static final int HEARD_LOOK_TICKS = 20;
    /** Unified guard observation memory for suspects near kin remains, plus remembered prior offenses (once-deceived). */
    private static final class Watch {
        LivingEntity eater;
        Entity corpse;
        Senses.Via via;
        long lastSeenTick;
        int lingerTicks;
        boolean seenSniff, seenOpenMouth, seenBite, warned, offenseRecorded;
        double lastSuspicion, distance;
        Watch(LivingEntity eater, Entity corpse, Senses.Via via, long now) {
            this.eater = eater; this.corpse = corpse; this.via = via; this.lastSeenTick = now;
        }
    }
    private final Map<UUID, Watch> watches = new HashMap<>();
    private final Map<UUID, Integer> priorOffenses = new HashMap<>();
    private long warnCooldownUntil;
    private static final int WATCH_EVERY = 10, WATCH_FADE_AFTER = 60, WATCH_DROP_AFTER = 140, WARN_COOLDOWN = 120;
    private static final double WATCH_RANGE_SQ = 12.25;
    /** The way out of the smell it walks (AVOID); null once it has gone as far as it can. */
    private Path away;
    /** The point it leaves (AVOID). */
    private Vec3 smellAt;
    /** Where it stands at the body it goes to ({@link #bodyStand()}). */
    private Vec3 bodyStand;
    /** The places at the body it could not get to while it went for it: not tried again. */
    private final List<Vec3> blockedStands = new ArrayList<>();
    private int elapsed, biteClock, bites, scanWait, smellWait;
    /** Ticks still to look at a refused body before walking out of its smell (AVOID only; the body is {@link #body}). */
    private int glance;
    /** Readable close-range carrion sequence: look around &amp; sniff -> speak temptation -> lower mouth -> bite. */
    private enum ProbePhase { NONE, LOOK_ROUND, TEMPT, OPEN_MOUTH }
    private boolean stenchFlinched, lookPending, peeks;
    private ProbePhase probePhase = ProbePhase.NONE;
    private int flinchTicks, probeTotal, temptWait, temptReadTicks;
    private boolean temptAsked, temptSpoken, temptSettled;
    private CannibalDrive.TemptStyle temptStyle = CannibalDrive.TemptStyle.PLAIN;
    /** The body it has already bitten: coming back to it, it does not talk itself into it again (runtime only). */
    @Nullable private UUID tastedBody;
    @Nullable private RemainsRot.Source carrionStench;
    private double carrionStenchExcess;
    /** Last body this eater backed away from due to stench, and the nutrition/body-peak excess then (condition-changed retry, runtime only). */
    @Nullable private UUID stenchRefusedBody;
    private float stenchRefusedNutrition;
    private double stenchRefusedPeakExcess;
    /** Below this nutrition a body of its kind comes up as food at all; who then eats is {@link CannibalDrive#carrion}. */
    private static final int CARRION_NUTRITION = 4;
    /** The visible refusal: about a second looking at the body it will not eat. */
    private static final int GLANCE_TICKS = 20;
    /** After leaving (or bearing) a smell the next errand is not a second walk at once. */
    private static final int SMELL_WAIT = 600;
    /** Remaining loaded ticks, so unloading pauses the cooldown just as it did before persistence. */
    private static final String HUNT_COOLDOWN = "CannibalHuntCooldown";
    private int huntCooldown() { return entity.getPersistentData().getInt(HUNT_COOLDOWN); }
    private boolean plantFoodCached;
    private long plantFoodCheckedAt = -1000;
    @Nullable private BlockPos plantFoodPos;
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
    /** How a guard's watch ended (set where it is decided, spoken and logged in {@link #end}); null while it goes on or when it was only preempted. */
    private String guardEnd;
    /** Guard counters: puffs, strikes made, ticks to the next puff, ticks the eater has stayed away fleeing. */
    private int puffs, strikes, puffClock, awayTicks, witnessTicks;
    private final StrikeWindup strikeWindup = new StrikeWindup();
    /** Whether the guard's last perceived fix showed the eater yielding/fleeing (read by {@link #activity()}). */
    private boolean eaterFleeing;
    /** The smell it is walking out of (null for a leaf swaddle) and how badly it wants out: set at AVOID's start, they set its pace, face and next wait. */
    private RemainsRot.Source avoiding;
    private boolean planningAvoid;
    private double avoidDesire, avoidSpeed;

    /** Maximum distance (squared) from the remains at which a kin starts or continues a guard watch (12 blocks). */
    private static final double GUARD_RANGE_SQ = 144;
    /** An eater driven beyond this radius (squared) from the body is out of reach (7 blocks). */
    private static final double INTRUSION_SQ = 49;
    /** The timid guard's protest cycle, its stand from the body (squared 2.2 blocks) and the first puff's delay after it has said what it saw. */
    private static final int PUFF_EVERY = 75, FIRST_PUFF = 15;
    private static final double GUARD_STAND_SQ = 4.84;
    /**
     * The eater that has given up for this many ticks ({@link YukkuriEntity#yields}) is driven out, wherever a small pen keeps it: the timid
     * guard believes it soon (puffing on at a fleeing body only adds fright), the bold one watches it longer, without another blow.
     */
    private static final int TIMID_AWAY_TICKS = 40, BOLD_AWAY_TICKS = 80;
    /** The guard's looks: kept after it gave up, after it only stared, after finding no way to the eater, after driving the eater out. */
    private static final int GAVE_UP_COOLDOWN = 300, WITNESS_COOLDOWN = 400, NO_WAY_COOLDOWN = 200, RELENT_COOLDOWN = 100;
    /** The witness stands back from the eater by about a block, then stares a while. */
    private static final int WITNESS_STAND = 20;
    /** The whole watch, bold or timid, ends by this many ticks (decided in {@link #guard()} so it is spoken and cooled down). */
    private static final int GUARD_LIMIT = 900;

    public Cannibalism(YukkuriEntity entity) {
        super(entity); this.entity = entity; closeIn = new CloseIn(entity); setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private ServerLevel level() { return (ServerLevel) entity.level(); }
    /** Distance (squared) from its feet to what it goes to: the body, or the centre of its half. */
    private double bodyDistanceSq() { return half == null ? entity.distanceToSqr(body) : entity.position().distanceToSqr(body.halfCentre(half)); }
    /** Contact reach (squared) at the body; a half is as wide as the living body was. */
    private double bodyReachSq() { return contactSq(bodyWidth()); }
    private static double contactSq(double width) { return CARRION_CONTACT_BASE + width * width; }
    private Vec3 bodyCentre() { return half == null ? body.position() : body.halfCentre(half); }
    private double bodyWidth() { return half == null ? body.getBbWidth() : body.getBbWidth() / RemainsCause.SPLIT_WIDTH_SCALE; }
    /** The nearest free place beside the body, kept until somebody stands there, the walk to it is given up or the body has moved; null when no side is free. */
    @Nullable private Vec3 bodyStand() {
        if (bodyStand == null || !freeAtBody(bodyStand))
            bodyStand = SurfaceApproach.beside(entity, bodyCentre(), (entity.getBbWidth() + bodyWidth()) * .5 + .1,
                    at -> freeAtBody(at) && at.equals(SurfaceApproach.stand(entity, at)));
        return bodyStand;
    }
    private boolean freeAtBody(Vec3 at) {
        return at.distanceToSqr(bodyCentre()) <= bodyReachSq() && !Encounter.occupied(entity, at) && !walkRefused(at)
                && blockedStands.stream().noneMatch(b -> b.distanceToSqr(at) < Walk.STAND_ARRIVED * Walk.STAND_ARRIVED);
    }
    private boolean walkRefused(Vec3 target) {
        return entity.getNavigation() instanceof YukkuriGroundNavigation g && g.refuses(target);
    }
    private boolean approachOrFail(double speed) {
        lastReason = "approaching_contact";
        if (SurfaceApproach.airborne(entity)) return false;
        var stand = bodyStand();
        var move = stand == null ? SurfaceApproach.Result.BLOCKED : SurfaceApproach.walkResult(entity, stand, null, speed);
        if (move == SurfaceApproach.Result.ARRIVED) return true;
        if (move == SurfaceApproach.Result.BLOCKED) {
            if (stand != null) blockedStands.add(stand);
            if (bodyStand() == null) { // no other side it can still get to from here
                lastReason = stand == null ? "no_free_side" : "approach_blocked";
                failed = true;
            }
        }
        return false;
    }
    public boolean active() { return mode != Mode.NONE; }
    /** Status observation: what it is doing and why not. */
    // Same contact boundaries as carrion()/hunt(); observation never performs another bite.
    private static final double CARRION_CONTACT_BASE = 1.6;

    /** Current phase only; the presentation arbiter separately requires this exact Goal to be running. */
    @Nullable public String activity() {
        if (mode == Mode.NONE) return null;
        if (entity.life().mealTicks() > 0) return entity.life().activity();
        return switch (mode) {
            case AVOID -> away == null || glance > 0 ? Behaviors.CANNIBAL_WAIT : Behaviors.CANNIBAL_AVOID;
            case CARRION -> body == null || !body.isAlive() ? null
                    : flinchTicks > 0 || bodyDistanceSq() <= bodyReachSq() ? Behaviors.CANNIBAL_WAIT : Behaviors.CANNIBAL_APPROACH;
            case REFUSE -> body == null || !body.isAlive() ? null
                    : bodyDistanceSq() > bodyReachSq() ? Behaviors.CANNIBAL_APPROACH : Behaviors.CANNIBAL_REFUSE;
            case GUARD -> eater != null && eater.isAlive()
                    ? guardAttacks && !eaterFleeing ? Behaviors.SELF_DEFENSE : Behaviors.PROTECT_PEER : null;
            case WITNESS -> eater != null && eater.isAlive() ? Behaviors.CANNIBAL_WAIT : null;
            case HUNT -> {
                if (prey == null || !prey.isAlive()) yield null;
                yield closeIn.reaches(prey) ? Behaviors.CANNIBAL_WAIT : Behaviors.CANNIBAL_HUNT;
            }
            default -> null;
        };
    }

    private LivingEntity targetEntity() { return mode == Mode.HUNT ? prey : eater; }
    @Nullable private Entity watchedBody() { return body != null ? body : guardDrop; }
    private static CompoundTag corpseData(@Nullable Entity corpse) {
        if (corpse instanceof RemainsEntity remains) return remains.data();
        if (corpse instanceof ItemEntity drop && drop.getItem().is(ModItems.REMAINS.get())) return FillingResource.data(drop.getItem());
        return new CompoundTag();
    }

    public String describe() {
        var target = targetEntity();
        var watched = watchedBody();
        return "mode=" + mode.name().toLowerCase() + " smellWait=" + smellWait + " scanWait=" + scanWait + " free=" + free() + " calm=" +
                calm() + " last=" + lastReason + " huntCooldown=" + huntCooldown()
                + " decision=" + decision + " score=" + Math.round(decisionScore) + " guardStyle=" + (guardAttacks ? "attack" : "puff")
                + " body=" + (watched == null ? null : watched.getUUID()) + " target=" + (target == null ? null : target.getUUID());
    }
    private boolean free() {
        return entity.status().identity().free();
    }
    private boolean calm() {
        return eligibleBase() && !entity.bereaving() && !entity.isPanicking();
    }
    private boolean eligibleBase() { return able() && !entity.isCommandPlaying(); }
    private boolean able() {
        return entity.isAlive() && !entity.inert()
                && !entity.profile().houseBody() && !entity.profile().dangerToYukkuri() && !entity.life().isSleeping()
                && !entity.body().dying() && !entity.operations().active()
                && !entity.isPassenger() && !entity.playLife().active() && !entity.isInWaterOrBubble() && !entity.mind().nonYukkuri();
    }
    /** True when another attacker (not {@code candidate}) recently dealt physical damage to this body. */
    private boolean struckByOther(@Nullable LivingEntity candidate) {
        var source = entity.getLastDamageSource();
        if (source == null) return false;
        Entity attacker = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
        return attacker != null && attacker != candidate;
    }
    /** A body in flight, held by a predator or struck by another than {@code candidate} is not watching over anything. */
    private boolean eligibleForGuard(LivingEntity candidate) {
        return able() && !entity.isPanicking() && Pin.predatorHeld(entity) == null && !struckByOther(candidate);
    }
    /** Prey never stands up to one of these over a body (user ruling 2026-12-24): it only looks on, or gets away by its own values. */
    private static boolean isPredator(@Nullable Entity candidate) {
        return candidate instanceof YukkuriEntity y && y.profile().dangerToYukkuri();
    }
    private static boolean eaterYields(LivingEntity candidate) {
        return candidate instanceof YukkuriEntity y && y.yields();
    }
    private static float eaterHealthRatio(LivingEntity candidate) {
        return candidate instanceof YukkuriEntity y ? y.body().healthRatio() : candidate.getHealth() / Math.max(1f, candidate.getMaxHealth());
    }
    /** Stench disgust face while pushing through corpse odor before chewing (yields to chewing's own reluctant moment). */
    public String activityFace() {
        if (!running || mode != Mode.CARRION || offeredBody || entity.life().mealTicks() > 0 || carrionStenchExcess <= 0) return "";
        var p = entity.life().personality();
        return StateOverrides.activity("carrion.stench", RemainsRot.desire(carrionStenchExcess) < .45 ? ""
                : CannibalDrive.drawnStyle(p.boldness(), p.selfControl()).equals("bold") ? "bold" : "craving");
    }

    /** Every tick from the entity. */
    public void clock() {
        if (entity.level().isClientSide) return;
        if (scanWait > 0) scanWait--;
        if (smellWait > 0) smellWait--;
        if (guardCooldown > 0) guardCooldown--;
        int cooldown = huntCooldown();
        if (cooldown > 1) entity.getPersistentData().putInt(HUNT_COOLDOWN, cooldown - 1);
        else if (cooldown == 1) entity.getPersistentData().remove(HUNT_COOLDOWN);
        if (heardBody != null) {
            long now = entity.level().getGameTime();
            if (now > heardUntil || active() || heardEater == null || !heardEater.isAlive() || !heardBody.isAlive()
                    || !eligibleForGuard(heardEater)) {
                clearHeardCue();
            } else {
                entity.getLookControl().setLookAt(heardBody, 45, 45);
                if (Senses.sees(entity, heardBody)) {
                    var e = heardEater; var b = heardBody; var cue = heardCue;
                    clearHeardCue();
                    onCarrionPerceived(e, b, Senses.Via.HEARD, cue);
                }
            }
        }
        if ((entity.tickCount + entity.getId()) % WATCH_EVERY == 0) observeKinRemains();
    }
    private void clearHeardCue() { heardEater = null; heardBody = null; heardUntil = 0; }

    /** Periodically observes visible bodies near kin remains so suspicion builds from real nearness and lingering (never foreknowledge). */
    private void observeKinRemains() {
        long now = entity.level().getGameTime();
        if (!watches.isEmpty()) {
            var it = watches.entrySet().iterator();
            while (it.hasNext()) {
                var w = it.next().getValue();
                long unseen = now - w.lastSeenTick;
                if (!w.eater.isAlive() || !w.corpse.isAlive() || unseen > WATCH_DROP_AFTER) {
                    it.remove();
                } else if (unseen > WATCH_FADE_AFTER) {
                    w.lingerTicks = Math.max(0, w.lingerTicks - WATCH_EVERY * 2);
                    w.seenSniff = false; w.seenOpenMouth = false; w.seenBite = false;
                    w.warned = false; w.offenseRecorded = false;
                }
            }
        }
        if (active() || guardCooldown > 0 || !free() || !entity.family().adult() || !able()
                || entity.isPanicking() || Pin.predatorHeld(entity) != null) return;
        var corpses = level().getEntitiesOfClass(RemainsEntity.class, entity.getBoundingBox().inflate(12, 4, 12),
                r -> r.isAlive() && entity.distanceToSqr(r) <= GUARD_RANGE_SQ && relatedCorpse(r) && CorpseFood.edible(r.data())
                        && Senses.sees(entity, r));
        if (corpses.isEmpty()) return;
        for (var corpse : corpses) {
            var nearby = level().getEntitiesOfClass(YukkuriEntity.class, corpse.getBoundingBox().inflate(3.5, 2, 3.5),
                    y -> y != entity && y.isAlive() && y.family().adult() && y.distanceToSqr(corpse) <= WATCH_RANGE_SQ
                            && !y.life().isSleeping() && !y.body().dying() && !isPredator(y) && Senses.sees(entity, y));
            for (var suspect : nearby) {
                if (!eligibleForGuard(suspect)) continue;
                var w = watches.computeIfAbsent(suspect.getUUID(), id -> new Watch(suspect, corpse, Senses.Via.SAW, now - WATCH_EVERY));
                boolean counted = w.lastSeenTick == now; // beside two kin bodies it is still one stretch of lingering
                w.eater = suspect; w.corpse = corpse; w.via = Senses.Via.SAW; w.lastSeenTick = now;
                double dist = Math.sqrt(suspect.distanceToSqr(corpse));
                w.distance = dist;
                if (!counted && dist <= CannibalDrive.SUSPICION_LINGER_RANGE) w.lingerTicks = Math.min(240, w.lingerTicks + WATCH_EVERY);
                evaluateWatch(w, now);
            }
        }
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
        return relatedCorpse(remains);
    }
    private boolean relatedCorpse(Entity corpse) {
        var data = corpseData(corpse);
        return data.hasUUID("Identity") && kin(data.getUUID("Identity"), data.hasUUID("Partner") ? data.getUUID("Partner") : null);
    }
    /** The half of this body it is eating from right now (null when it is not eating it, or the body is whole): a sibling that sees it takes the other. */
    @Nullable private HalfFood.Side eatingHalf(RemainsEntity remains) { return running && mode == Mode.CARRION && body == remains ? half : null; }
    private boolean eats(RemainsEntity remains) { return running && mode == Mode.CARRION && body == remains; }
    /** Whether this body is actively guarding a kin corpse (holds off ordinary sight-flight while the watch lasts). */
    public boolean guarding() { return active() && mode == Mode.GUARD; }
    /** Whether it is running its defence of this very body (its guard raises the stench it bears, body/RemainsRot). */
    public boolean guards(RemainsEntity remains) { return running && mode == Mode.GUARD && body == remains; }
    /** Whether it is defending this body against {@code other} (a puff or a flinch at it does not end the watch; only flight does). */
    public boolean guardingAgainst(Entity other) { return running && mode == Mode.GUARD && eater == other; }
    /** Whether this guard drives the eater (the bold watch) rather than only protesting: the band its guard performances select. */
    public boolean guardAttacks() { return guardAttacks; }
    /** The guard gives way before this one's puffs (it fled): its watch ends, spoken by whoever answered the puff, and it keeps off for a while. */
    public void guardYielded(Entity other) {
        if (guardingAgainst(other)) guardEnd = "yielded";
    }
    /** Eating, or going to eat, the body of its kind that it was not offered: read only by this body itself (e.g. PeerDefense answering a puff). */
    public boolean eatingCarrion() {
        return running && mode == Mode.CARRION && !offeredBody && body != null && body.isAlive();
    }
    private boolean mayConsiderCarrion() {
        return free() && entity.family().adult() && entity.life().nutrition() < CARRION_NUTRITION;
    }
    @Nullable private RemainsRot.Source stenchSource(RemainsEntity remains) {
        for (var source : RemainsRot.sources(entity, entity.position(), 0))
            if (source.remains() == remains) return source;
        return null;
    }
    private CannibalDrive carrionDrive(RemainsEntity remains, int guardFear, double stenchExcess) {
        var p = entity.life().personality();
        int affection = remains.data().hasUUID("Identity")
                ? YukkuriWorldData.get(level()).affinity(entity.getUUID(), remains.data().getUUID("Identity")) : 0;
        return CannibalDrive.carrion(entity.life().nutrition(), RemainsRot.stage(remains.data()), p.friendliness(), p.selfControl(),
                relatedBody(remains), affection, guardFear, stenchExcess);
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
    /** A puff (or the guard itself) forced it off its meal: the meal stops at once and this body waits by its own fear of that peer. */
    public void driven(YukkuriEntity by) {
        boolean meal = eatingCarrion();
        stop();
        if (meal || mayConsiderCarrion()) hesitate(by);
    }
    /** Fleeing from a peer (e.g. struck or frightened by a guard): this body sets its own wait from its own fear of that peer. */
    public void fledFrom(YukkuriEntity threat) { fledFrom(threat.getUUID()); }
    public void fledFrom(UUID threat) {
        boolean meal = eatingCarrion();
        if (meal) stop();
        if (meal || mayConsiderCarrion()) hesitate(entity.life().personality().fear(threat));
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
    /** Whether a sighting or an invitation to bully is also a chance to recognise prey: the same test as the hunt offer, read only (the body's own chooser commits the hunt). */
    public boolean wouldHuntOverScorn(YukkuriEntity target) {
        if (active()) return mode == Mode.HUNT && prey == target;
        return readyToHunt() && calm() && combatFit() && huntDrive(target).willing()
                && findPrey() == target && !ordinaryFoodAvailable() && !plantFoodNearby();
    }
    private double powerDifference(LivingEntity target) {
        double own = entity.getBbWidth() * entity.body().healthRatio() * entity.species().traits().might();
        double otherMight = target instanceof YukkuriEntity y ? y.species().traits().might() : 1.5;
        double other = target.getBbWidth() * eaterHealthRatio(target) * otherMight;
        return 20 * Math.clamp(own / Math.max(.01, other) - 1, -1, 1);
    }
    private boolean combatFit() {
        return entity.body().healthRatio() > .4f && entity.life().energy() >= 15
                && !entity.isOnFire() && !entity.body().footBurned();
    }
    /** The recorded decision: its log line (observation only, also for a choice it did not take). */
    private String logDecision(String kind, Entity target, CannibalDrive drive, boolean capable) {
        boolean accepted = capable && drive.willing();
        String said = kind + (accepted ? "_accepted" : capable ? "_unwilling" : "_unfit");
        var p = entity.life().personality();
        GameplayLog.limited(entity, "cannibal", said, 200,
                "decision={} target={} score={} threshold={} nutrition={} health={} energy={} friendliness={} selfControl={} boldness={}", () -> new Object[]{
                    said, target.getUUID(), drive.score(), drive.threshold(), entity.life().nutrition(), entity.body().healthRatio(),
                    entity.life().energy(), p.friendliness(), p.selfControl(), p.boldness()});
        return said;
    }
    private boolean decide(String kind, Entity target, CannibalDrive drive, boolean capable) {
        decisionScore = drive.score();
        decision = logDecision(kind, target, drive, capable);
        lastReason = decision;
        return capable && drive.willing();
    }
    /** Only actual running approach/feeding counts as a threat, not a candidate discovered by canUse. */
    /**
     * Eating a yukkuri's flesh, from a corpse (offered or not) or live prey: it takes no comfort from it, so the swallow keeps the guilty face and
     * is quiet (a corpse's apology already said what it feels).
     */
    public boolean eatingFlesh() { return running && (mode == Mode.CARRION || mode == Mode.HUNT); }
    /** True while actively hunting a live yukkuri. */
    public boolean hunting() { return running && mode == Mode.HUNT; }
    /**
     * Shared entry point for any living creature (ordinary yukkuri, predator yukkuri, or other mob) probing or biting a yukkuri corpse.
     * Emits {@link Cue#CARRION_ATTEMPT} through {@link Senses} so perceiving kin decide to guard or witness without foreknowledge.
     */
    public static int notifyCarrionAttempt(LivingEntity eater, RemainsEntity remains, boolean biting) {
        return notifyCarrionAttempt(eater, (Entity) remains, biting ? CannibalDrive.IntentCue.BITE : CannibalDrive.IntentCue.OPEN_MOUTH);
    }

    /** Shared entry point when a living creature feeds on a dropped {@code REMAINS} item stack. */
    public static int notifyCarrionAttempt(LivingEntity eater, ItemEntity droppedRemains, boolean biting) {
        if (droppedRemains == null || !droppedRemains.getItem().is(ModItems.REMAINS.get())) return 0;
        return notifyCarrionAttempt(eater, (Entity) droppedRemains, biting ? CannibalDrive.IntentCue.BITE : CannibalDrive.IntentCue.OPEN_MOUTH);
    }

    static int notifyCarrionAttempt(LivingEntity eater, RemainsEntity remains, CannibalDrive.IntentCue cue) {
        return notifyCarrionAttempt(eater, (Entity) remains, cue);
    }

    private static int notifyCarrionAttempt(LivingEntity eater, Entity corpse, CannibalDrive.IntentCue cue) {
        if (eater == null || !eater.isAlive() || corpse == null || !corpse.isAlive() || !(eater.level() instanceof ServerLevel level)) return 0;
        var witnesses = Senses.witnesses(level, eater.getEyePosition(), null, Cue.CARRION_ATTEMPT,
                eater instanceof YukkuriEntity y ? y : null);
        int alerted = 0;
        for (var witness : witnesses) {
            if (witness.body().cannibalism().onCarrionPerceived(eater, corpse, witness.via(), cue)) alerted++;
        }
        GameplayLog.event(eater, "cannibal", "carrion cue emitted kind={} body={} distance={} witnesses={} alerted={}",
                cue.logKind, corpse.getUUID(), eater.position().distanceTo(corpse.position()), witnesses.size(), alerted);
        return alerted;
    }

    /** What this body itself perceived of a corpse eater at a kin body: its own memory of the sighting, which the guard and witness wants are read from. */
    private record Seen(LivingEntity eater, Entity corpse, Senses.Via via, boolean biting, long until) {}
    /** A sighting stands for the bite cadence (a bite every 70 ticks renews it). */
    private static final int SEEN_TICKS = 100;
    @Nullable private Seen seen;

    /**
     * Sole cue entry for noting a carrion attempt: invoked only when this body perceives {@link Cue#CARRION_ATTEMPT} through {@link Senses}.
     * Updates this body's own observation memory and runs the single suspicion weighing against its own numbers (no fixed delay).
     */
    boolean onCarrionPerceived(LivingEntity candidate, Entity corpse, Senses.Via via, CannibalDrive.IntentCue cue) {
        if (candidate == null || candidate == entity || !candidate.isAlive() || corpse == null || !corpse.isAlive()) return false;
        boolean baseEligible = !active() && guardCooldown == 0 && free() && entity.family().adult() && eligibleForGuard(candidate);
        if (!baseEligible) return false;
        boolean inRange = entity.distanceToSqr(corpse) <= GUARD_RANGE_SQ;
        if (via == Senses.Via.HEARD && inRange) entity.getLookControl().setLookAt(candidate, 30, 30);
        boolean seesRemains = Senses.sees(entity, corpse);
        if (!seesRemains) {
            if (via == Senses.Via.HEARD && inRange && entity.hasLineOfSight(corpse)) {
                heardEater = candidate;
                heardBody = corpse;
                heardCue = cue;
                heardUntil = entity.level().getGameTime() + HEARD_LOOK_TICKS;
            }
            return false;
        }
        clearHeardCue();
        if (!CannibalDrive.guardTrigger(true, true, relatedCorpse(corpse), true, inRange)) return false;
        long now = entity.level().getGameTime();
        var w = watches.computeIfAbsent(candidate.getUUID(), id -> new Watch(candidate, corpse, via, now));
        if (w.corpse != corpse) {
            w.corpse = corpse; w.lingerTicks = 0; w.seenSniff = false; w.seenOpenMouth = false; w.seenBite = false;
            w.warned = false; w.offenseRecorded = false;
        }
        w.eater = candidate; w.via = via; w.lastSeenTick = now;
        w.distance = Math.sqrt(candidate.distanceToSqr(corpse));
        if (cue == CannibalDrive.IntentCue.SNIFF) w.seenSniff = true;
        else if (cue == CannibalDrive.IntentCue.OPEN_MOUTH) { w.seenSniff = true; w.seenOpenMouth = true; }
        else if (cue == CannibalDrive.IntentCue.BITE) { w.seenSniff = true; w.seenOpenMouth = true; w.seenBite = true; }
        boolean reacted = evaluateWatch(w, now);
        // Remember actual transgression only after evaluating this encounter, so first-time attempts count as prior=0 and returns as once-deceived.
        if ((w.seenOpenMouth || w.seenBite) && !w.offenseRecorded) {
            w.offenseRecorded = true;
            priorOffenses.merge(candidate.getUUID(), 1, (a, b) -> Math.min(3, a + b));
        }
        return reacted;
    }

    /** Single weighing for every guard: turns suspicion into watching, warning, or escalating to GUARD/WITNESS. */
    private boolean evaluateWatch(Watch w, long now) {
        var p = entity.life().personality();
        var data = corpseData(w.corpse);
        var dead = data.hasUUID("Identity") ? data.getUUID("Identity") : null;
        int affinity = YukkuriWorldData.get(level()).affinity(entity.getUUID(), w.eater.getUUID());
        int prior = priorOffenses.getOrDefault(w.eater.getUUID(), 0);
        // Never count an offense observed during this very encounter as a prior deception.
        if (w.offenseRecorded) prior = Math.max(0, prior - 1);
        final int priorShown = prior;
        boolean sameKin = w.eater instanceof YukkuriEntity y && dead != null
                && Bonds.corpseKin(y, dead, data.hasUUID("Partner") ? data.getUUID("Partner") : null);
        boolean peakGrief = dead != null && entity.mind().feeling().griefStageFor(dead) == EmotionCourse.Stage.PEAK;
        boolean lightGrief = dead != null && switch (entity.mind().feeling().griefStageFor(dead)) {
            case ONSET, EASING -> true;
            default -> false;
        };
        int griefWeight = CannibalDrive.griefWeight(peakGrief, lightGrief);
        int fear = p.fear(w.eater.getUUID());
        double suspicion = CannibalDrive.suspicion(w.distance, w.lingerTicks, w.seenSniff, w.seenOpenMouth, w.seenBite,
                affinity, priorShown, sameKin);
        double warnAt = CannibalDrive.warnThreshold(p.boldness(), p.selfControl(), fear, griefWeight);
        double actAt = CannibalDrive.actThreshold(p.boldness(), p.selfControl(), fear, griefWeight);
        w.lastSuspicion = suspicion;

        if (suspicion >= CannibalDrive.SUSPICION_WATCH_AT) {
            entity.getLookControl().setLookAt(w.eater, 30, 30);
            GameplayLog.limited(entity, "cannibal", "watch:" + w.eater.getUUID(), 40,
                    "guard watch suspect={} body={} suspicion={} warnAt={} actAt={} dist={} linger={} sniff={} mouth={} bite={} prior={}",
                    () -> new Object[]{w.eater.getUUID(), w.corpse.getUUID(), Math.round(suspicion), Math.round(warnAt), Math.round(actAt),
                        String.format(Locale.ROOT, "%.2f", w.distance), w.lingerTicks, w.seenSniff, w.seenOpenMouth, w.seenBite, priorShown});
        }

        boolean predator = isPredator(w.eater);
        boolean steps = CannibalDrive.stepsIn(suspicion, actAt, w.seenOpenMouth || w.seenBite);
        boolean willing = !predator && guardDrive(w.eater, w.corpse).willing();
        if (willing) {
            if (steps) {
                if (seen == null || now > seen.until() || (w.seenBite && !seen.biting())) {
                    seen = new Seen(w.eater, w.corpse, w.via, w.seenBite, now + SEEN_TICKS);
                }
                return true;
            }
            if ((w.seenOpenMouth || w.seenBite) && suspicion >= warnAt && !w.warned && now >= warnCooldownUntil) {
                warnSuspect(w, now, p, priorShown, suspicion, warnAt, actAt);
                return true;
            }
            return false;
        }
        // Unwilling kin (witness) or predator observer: never warns, only recoils and watches once intent is clear (bite, or act threshold for non-predator).
        if (w.seenBite || (!predator && steps)) {
            if (seen == null || now > seen.until() || (w.seenBite && !seen.biting())) {
                seen = new Seen(w.eater, w.corpse, w.via, w.seenBite, now + SEEN_TICKS);
            }
            return true;
        }
        return false;
    }

    private void warnSuspect(Watch w, long now, YukkuriPersonality p,
                             int priorShown, double suspicion, double warnAt, double actAt) {
        w.warned = true;
        warnCooldownUntil = now + WARN_COOLDOWN;
        String band = p.boldness() >= 65 ? "harsh" : p.boldness() < 35 ? "timid" : "plain";
        Performances.play(entity, "anger.corpse_guard_warn", Facts.of("corpse_guard_warn").band(band));
        entity.beat("corpse_guard_warn", "corpse_guard_warn");
        GameplayLog.event(entity, "cannibal",
                "guard warn suspect={} body={} suspicion={} warnAt={} actAt={} dist={} linger={} sniff={} mouth={} bite={} prior={} band={}",
                w.eater.getUUID(), w.corpse.getUUID(), Math.round(suspicion), Math.round(warnAt), Math.round(actAt),
                String.format(Locale.ROOT, "%.2f", w.distance), w.lingerTicks, w.seenSniff, w.seenOpenMouth, w.seenBite, priorShown, band);
    }
    private boolean kin(UUID dead, UUID deadPartner) {
        return Bonds.corpseKin(entity, dead, deadPartner);
    }

    // ==== the chooser's side: wants are read only; begin is the fresh decision and its writes

    private static final String DOMAIN = "cannibal";
    private static final String OFFERED = "offered", CARRION = "carrion", HUNT = "hunt", AVOID = "avoid", GUARD = "guard", WITNESS = "witness";
    /** The want the held work was committed from; offered back while it runs so the chooser keeps it until it ends itself. */
    @Nullable private Desire committed;
    /** The work ended itself: {@link #advance} reports it done (or failed, when it could not do what it set out to). */
    private boolean finished, failed;

    @Override protected boolean eligible() { return eligibleBase(); }

    @Override protected List<Desire> wants() {
        if (committed != null) return List.of(committed);
        var out = new ArrayList<Desire>();
        RemainsEntity turnedDown = null;
        if (calm() && scanWait == 0) {
            turnedDown = appetite(out);
            // Who eats is decided first: only a body with no meal or prey on offer wants out of the smell.
            if (smellWait == 0 && out.isEmpty()) smell(out, turnedDown);
        }
        guardWant(out);
        return out;
    }

    @Override public Commitment commitment() { return active() ? Commitment.HARD : Commitment.NONE; }

    private Desire want(String intent, Object target, double strength, Tier tier, Object... fact) {
        return Desire.offer(DOMAIN, intent, target, strength, 0, tier, () -> List.of(fact), () -> intent + " " + target);
    }
    private int nutritionBand() { return (int) Math.floor(entity.life().nutrition()); }

    /** The body of its kind it would eat and the one of its kind it would hunt; the remains it turned down are returned. Reads only. */
    @Nullable private RemainsEntity appetite(List<Desire> out) {
        float nutrition = entity.life().nutrition();
        if (nutrition >= 40 || ordinaryFoodAvailable()) return null;
        Boolean plants = null;
        RemainsEntity refused = null;
        if (entity.life().canEat()) {
            var meal = level().getEntitiesOfClass(RemainsEntity.class, entity.getBoundingBox().inflate(12, 4, 12), this::mayEat).stream()
                    .filter(this::reachable).min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
            if (meal != null) {
                if (offeredToMe(meal.data())) {
                    out.add(want(OFFERED, meal.getUUID(), CannibalDrive.OFFERED_STRENGTH, Tier.URGENT, meal.getUUID(), nutritionBand(),
                            (int) (entity.body().healthRatio() * 10)));
                    return null;
                }
                var stench = stenchSource(meal);
                double excess = stench == null ? 0 : stench.excess(entity.position());
                double peakExcess = stench == null ? 0 : stench.excess(meal.position());
                boolean blockedByStench = meal.getUUID().equals(stenchRefusedBody)
                        && !CannibalDrive.stenchRetryAllowed(stenchRefusedNutrition, nutrition, stenchRefusedPeakExcess, peakExcess);
                if (!blockedByStench && !walkRefused(meal.position())) {
                    var drive = carrionDrive(meal, guardFear(meal), excess);
                    if (drive.willing()) {
                        plants = plantFoodNearby();
                        if (!plants) {
                            logDecision("carrion", meal, drive, true);
                            out.add(want(CARRION, meal.getUUID(), drive.strength(), mealTier(), meal.getUUID(), nutritionBand()));
                        }
                    } else {
                        logDecision("carrion", meal, drive, true);
                        refused = meal;
                    }
                }
            }
        }
        if (readyToHunt()) {
            var target = findPrey();
            if (target != null) {
                var drive = huntDrive(target);
                boolean fit = combatFit();
                if (fit && drive.willing()) {
                    if (plants == null) plants = plantFoodNearby();
                    if (!plants) {
                        logDecision("hunt", target, drive, true);
                        out.add(want(HUNT, target.getUUID(), drive.strength(), mealTier(), target.getUUID(), nutritionBand()));
                    }
                } else {
                    logDecision("hunt", target, drive, fit);
                }
            }
        }
        return refused;
    }

    /** A meal it has in view, with no plant in reach, is as urgent as the hunger: a blind search for grass never outranks it. */
    private Tier mealTier() { return entity.life().hungryUrgent() ? Tier.URGENT : Tier.ORDINARY; }

    /** What it smells and how badly it wants out of it: the body that reeks (or the wrapped one), the point to leave, and the desire. */
    private record Smell(@Nullable RemainsRot.Source worst, @Nullable RemainsEntity source, @Nullable YukkuriEntity wrap, Vec3 at, double excess, double desire) {
        UUID id() { return source != null ? source.getUUID() : wrap.getUUID(); }
    }
    @Nullable private Smell smelled() {
        // What it feels is the smell above what it bears (tolerance of kin and mourners included): see body/RemainsRot.
        var sensed = RemainsRot.worst(RemainsRot.sources(entity, entity.position(), 0), entity.position());
        // RemainsRot.tolerance already scales continuously by kinship, attachment and grief stage (ONSET/PEAK -> EASING -> FADING -> NONE),
        // so fresh bodies keep mourners near while rotten bodies and easing grief let disgust win step by step without immunity.
        var smelt = sensed;
        var source = smelt == null ? null : smelt.remains();
        var wrap = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(3),
                other -> other != entity && other.isAlive() && other.leafSwaddle().smells()
                        && !entity.family().caresFor(other) && entity.distanceToSqr(other) <= 9).stream()
                .min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
        Vec3 at = source != null ? source.position() : wrap != null ? wrap.position() : null;
        if (at == null) return null;
        double excess = smelt == null ? 0 : smelt.excess(entity.position());
        return new Smell(smelt, source, wrap, at, excess, smelt == null ? 1 : RemainsRot.desire(excess));
    }
    private record AvoidKey(UUID smell, @Nullable UUID turnedDown) {}

    private double liveDangerPull() {
        var fix = entity.danger().threatFix();
        if (fix == null || !fix.perceived() || fix.live() == null || !fix.live().isAlive()) return 0.0;
        if (fix.predator() ? entity.myon().brave()
                : !(fix.human() && entity.danger().isHostile(fix.id()) || entity.danger().hasHarm(fix.id()))) return 0.0;
        return DangerMath.liveDangerPull(fix.predator(), entity.life().personality().fear(fix.id()), fix.distance(entity));
    }

    /** Walking out of a smell it bears badly (a body it just turned down is looked at first). Reads only; the route is found when it commits. */
    private void smell(List<Desire> out, @Nullable RemainsEntity turnedDown) {
        var smell = smelled();
        if (smell == null) return;
        float n = entity.life().nutrition();
        boolean soleFood = n < 30f && entity.habitat().pileHasFoodNear(smell.at(), 6.0);
        double dangerPull = liveDangerPull();
        double strength = CannibalDrive.avoidStrength(smell.desire(), n, soleFood, dangerPull);
        if (dangerPull > 0.0 && strength <= 0.0) return;
        var home = entity.habitat().shelter();
        boolean nearColdHome = entity.life().temperature().cold() && home != null
                && Vec3.atCenterOf(home.getBlockPos()).distanceToSqr(smell.at()) <= 10.0 * 10.0;
        if (nearColdHome) strength = Math.min(strength, entity.life().temperature().urgentWarmthTier() ? 20.0 : 35.0);
        Tier tier = dangerPull > 0.0 || nearColdHome || strength < 40.0 && n < 20f ? Tier.ORDINARY : Tier.URGENT;
        var key = new AvoidKey(smell.id(), turnedDown == null ? null : turnedDown.getUUID());
        out.add(want(AVOID, key, strength, tier, smell.id(), (int) (smell.excess() * 10)));
    }

    /** A corpse eater it saw at a kin body: a guard when willing, otherwise it only stares. */
    private void guardWant(List<Desire> out) {
        var want = guardOffer();
        if (want != null) out.add(want);
    }
    /** Whether it would take up the guard now (read only): the flight reaction yields to a willing guard, as it does to one under way. */
    public boolean wouldGuard() {
        var want = guardOffer();
        return want != null && want.intentId().equals(GUARD);
    }
    /** Whether guarding (running, or ready to start on a perceived cue) holds off ordinary sight-flight from {@code threat}; a predator is never stood up to. */
    public boolean holdsGroundFrom(@Nullable Entity threat) {
        return !isPredator(threat) && (guarding() || wouldGuard());
    }
    @Nullable private Desire guardOffer() {
        var s = seen;
        if (s == null || entity.level().getGameTime() > s.until() || !s.eater().isAlive() || !s.corpse().isAlive()
                || active() || guardCooldown > 0 || !free() || !entity.family().adult()) return null;
        if (!eligibleForGuard(s.eater())) return null;
        if (entity.body().healthRatio() <= .2f || entity.life().energy() < 10) return null;
        var drive = guardDrive(s.eater(), s.corpse());
        boolean guard = drive.willing() && !isPredator(s.eater());
        return want(guard ? GUARD : WITNESS, s.eater().getUUID(), guard ? drive.strength() : CannibalDrive.WITNESS_STRENGTH,
                guard ? Tier.URGENT : Tier.ORDINARY, s.corpse().getUUID(), s.biting());
    }
    private CannibalDrive guardDrive(LivingEntity eater, Entity corpse) {
        var p = entity.life().personality();
        var data = corpseData(corpse);
        var dead = data.getUUID("Identity");
        var deadPartner = data.hasUUID("Partner") ? data.getUUID("Partner") : null;
        var tie = Bonds.lostRelation(entity, dead, deadPartner);
        float closeness = Bonds.closeness(entity, dead, deadPartner);
        boolean mourning = switch (entity.mind().feeling().griefStageFor(dead)) {
            case ONSET, PEAK, EASING -> true;
            case NONE, FADING -> false;
        };
        return CannibalDrive.guard(CannibalDrive.bondBonus(tie == Lost.PARTNER, tie == Lost.CHILD, mourning, closeness), p.friendliness(),
                p.attachment(), p.boldness(), p.selfControl(), YukkuriWorldData.get(level()).affinity(entity.getUUID(), dead),
                entity.life().nutrition());
    }

    /** The fresh decision on the surviving tick: the same facts the offer read, revalidated, then the writes that start the work. */
    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var want = offer.desire();
        boolean started = switch (want.intentId()) {
            case OFFERED -> level().getEntity((UUID) want.target()) instanceof RemainsEntity meal && mayEat(meal) && beginOffered(meal);
            case CARRION -> level().getEntity((UUID) want.target()) instanceof RemainsEntity meal && beginCarrion(meal);
            case HUNT -> level().getEntity((UUID) want.target()) instanceof YukkuriEntity target && beginHunt(target);
            case AVOID -> beginAvoid((AvoidKey) want.target());
            default -> beginWatch((UUID) want.target(), want.intentId().equals(GUARD));
        };
        if (!started) return false;
        committed = want;
        running = true; finished = failed = false;
        startWork();
        return true;
    }
    private boolean beginCarrion(RemainsEntity meal) {
        if (plantFoodNearby()) return false;
        var stench = stenchSource(meal);
        double excess = stench == null ? 0 : stench.excess(entity.position());
        if (!decide("carrion", meal, carrionDrive(meal, guardFear(meal), excess), true)) return false;
        body = meal; offeredBody = false;
        enter(Mode.CARRION, "carrion");
        carrionStench = stench; carrionStenchExcess = excess;
        return true;
    }
    private boolean beginHunt(YukkuriEntity target) {
        if (plantFoodNearby()) return false;
        if (!decide("hunt", target, huntDrive(target), combatFit())) return false;
        prey = target;
        enter(Mode.HUNT, "hunt");
        return true;
    }
    /** True while planning or walking out of a reeking corpse smell so rain keepDry never traps the body in rot. */
    public boolean avoidingSmell() { return mode == Mode.AVOID || planningAvoid; }
    /** Finds the way out of the smell, or as far off as it can get. */
    private boolean beginAvoid(AvoidKey key) {
        var smell = smelled();
        if (smell == null) return false;
        double clear = smell.worst() == null ? 5 : RemainsRot.leaveDistance(smell.worst().tolerance(), smell.worst().progress(), smell.desire());
        planningAvoid = true;
        try {
            away = entity.status().reactions().threat().flight().retreatClear(smell.at(), clear, clear + 2);
        } finally {
            planningAvoid = false;
        }
        var turnedDown = key.turnedDown() != null && level().getEntity(key.turnedDown()) instanceof RemainsEntity r ? r : null;
        if (smell.worst() != null) GameplayLog.limited(entity, "cannibal", "avoid.decide", 100,
                "stench body={} rot={} distance={} intensity={} tolerance={} excess={} desire={} leaveTo={} route={}", () -> new Object[]{
                    smell.source().getUUID(), RemainsRot.id(smell.source().stage()), entity.position().distanceTo(smell.at()),
                    smell.worst().intensity(entity.position()), smell.worst().tolerance(), smell.excess(), smell.desire(), clear,
                    away == null ? "none" : String.format(Locale.ROOT, "%.1f", Vec3.atBottomCenterOf(away.getTarget()).distanceTo(smell.at()))});
        if (turnedDown != null) GameplayLog.limited(entity, "cannibal", "carrion.turned_down", 200, "carrion refused body={} then=avoid", turnedDown.getUUID());
        avoiding = smell.worst(); smellAt = smell.at();
        avoidDesire = smell.desire(); avoidSpeed = smell.worst() == null ? 1.1 : RemainsRot.leaveSpeed(smell.desire());
        enter(Mode.AVOID, "stench");
        if (turnedDown != null) { body = turnedDown; glance = GLANCE_TICKS; }
        return true;
    }
    /** Takes up the watch over the body it saw eaten: a guard, or only a witness. */
    private boolean beginWatch(UUID eaterId, boolean guard) {
        var s = seen;
        if (s == null || !s.eater().getUUID().equals(eaterId) || !s.eater().isAlive() || !s.corpse().isAlive()) return false;
        var eaterNow = s.eater();
        var drive = guardDrive(eaterNow, s.corpse());
        if (!decide("guard", eaterNow, drive, !isPredator(eaterNow)) && guard) return false;
        var p = entity.life().personality();
        body = s.corpse() instanceof RemainsEntity remains ? remains : null;
        guardDrop = s.corpse() instanceof ItemEntity drop ? drop : null;
        eater = eaterNow; guardEnd = null;
        closeIn.perceive(eaterNow);
        puffs = strikes = awayTicks = 0; puffClock = FIRST_PUFF;
        GameplayLog.event(entity, "cannibal", "carrion perceived via={} kind={} eater={} body={} eaterDistance={} willing={} score={}",
                s.via().name().toLowerCase(), s.biting() ? "bite" : "probe", eaterNow.getUUID(), s.corpse().getUUID(),
                Math.sqrt(eaterNow.distanceToSqr(s.corpse())), guard, Math.round(drive.score()));
        seen = null;
        if (!guard) {
            witnessTicks = 60 + entity.getRandom().nextInt(41);
            enter(Mode.WITNESS, "guard_witness");
            return true;
        }
        guardAttacks = !entity.family().carry().carrying()
                && CannibalDrive.guardAttacks(p.boldness(), p.fear(eaterNow.getUUID()), powerDifference(eaterNow), combatFit());
        enter(Mode.GUARD, guardAttacks ? "guard_attack" : "guard_puff");
        return true;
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
            enter(Mode.CARRION, "offered");
            hesitation = CannibalDrive.biteHesitation(score);
            return true;
        }
        refuseUntil = level().getGameTime() + CannibalDrive.refuseHold(t.attached(), need);
        refuseHealth = entity.getHealth();
        refuseEnd = null; wept = false;
        enter(Mode.REFUSE, "offer_refused");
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
    private boolean enter(Mode next, String reason) {
        mode = next; elapsed = 0; bites = 0; biteClock = 20; closeIn.breathe(20); lastReason = reason; hesitation = 0; arrived = peeks = false;
        stenchFlinched = false; lookPending = false; probePhase = ProbePhase.NONE; flinchTicks = 0; probeTotal = 0;
        temptWait = 0; temptReadTicks = 0; temptAsked = false; temptSpoken = false; temptSettled = false;
        temptStyle = CannibalDrive.TemptStyle.PLAIN;
        carrionStench = null; carrionStenchExcess = 0;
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
    /** Cached check for reachable wild grass within 8 blocks so starving bodies eat plants before turning on their own kind. */
    private boolean plantFoodNearby() {
        var diet = entity.profile().diet();
        if (!diet.picks()
                || !EventHooks.canEntityGrief(level(), entity)
                || SettlementSeasons.forageBlocked(entity)
                || entity.settlement().duties().pit().penned()
                || !entity.life().seeksFood(diet.sample())) return false;
        long now = level().getGameTime();
        var at = entity.blockPosition();
        if (now - plantFoodCheckedAt < 20 || now - plantFoodCheckedAt < 40 && plantFoodPos != null && at.distSqr(plantFoodPos) <= 4)
            return plantFoodCached;
        plantFoodCheckedAt = now;
        plantFoodPos = at;
        var level = level();
        var found = new ArrayList<BlockPos>();
        var probe = new BlockPos.MutableBlockPos();
        for (int dx = -8; dx <= 8; dx++) for (int dz = -8; dz <= 8; dz++) {
            int x = at.getX() + dx, z = at.getZ() + dz;
            if (!level.hasChunkAt(x, z)) continue;
            diet.column(level, x, z, at.getY(), plant -> { if (Math.abs(plant.getY() - at.getY()) <= 3) found.add(plant); });
            if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) > at.getY() + 3) {
                for (int y = at.getY(); y <= at.getY() + 1; y++) {
                    if (diet.grows(level, probe.set(x, y, z))) found.add(probe.immutable());
                }
            }
        }
        if (found.isEmpty()) { plantFoodCached = false; return false; }
        int tests = 0;
        var failed = new ArrayList<BlockPos>();
        for (var sites = ForageThreat.plantSites(entity, found).iterator(); sites.hasNext();) {
            var pos = sites.next();
            var stand = diet.stand(entity, pos);
            if (stand == null || !WeatherReaction.allowsStep(entity, stand) || !entity.life().dryStand(stand)
                    || !entity.family().allowsForageWalk(Vec3.atBottomCenterOf(stand))) continue;
            if (failed.stream().anyMatch(f -> f.distSqr(pos) <= 4)) continue;
            if (++tests > 3) break;
            if (entity.life().reachable(stand, false)) { plantFoodCached = true; return true; }
            failed.add(pos);
        }
        plantFoodCached = false;
        return false;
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

    private int limit() { return mode == Mode.AVOID ? 240 : mode == Mode.GUARD ? GUARD_LIMIT : 600; }
    /** Whether the held work still stands (a watch over its own conditions, the rest while calm); false ends it. */
    @Override public boolean stillValid() {
        if (!active()) return true;
        boolean ok = mode == Mode.GUARD
                ? eater != null && !entity.isCommandPlaying() && eligibleForGuard(eater)
                : calm();
        if (!ok || elapsed > limit()) return false;
        var watched = watchedBody();
        return switch (mode) {
            case AVOID -> liveDangerPull() <= 0.0 && (avoiding == null || avoiding.remains().isAlive());
            case CARRION -> body != null && body.isAlive() && mayEat(body);
            case REFUSE -> body != null && body.isAlive() && mayEat(body) && refuseEnd == null;
            case HUNT -> prey != null && prey.isAlive() && !prey.body().dying() && bites < 6 && entity.life().nutrition() < 30
                    && combatFit() && Headwear.fairGame(entity, prey) && !Recognition.grotesque(prey);
            case GUARD -> watched != null && watched.isAlive() && eater != null && eater.isAlive()
                    && (guardAttacks ? combatFit() : entity.body().healthRatio() > .2f && entity.life().energy() >= 10)
                    && guardEnd == null && entity.distanceToSqr(watched) <= GUARD_RANGE_SQ;
            case WITNESS -> watched != null && watched.isAlive() && eater != null && eater.isAlive() && elapsed < witnessTicks;
            default -> false;
        };
    }
    private void startWork() {
        entity.life().interrupt(); entity.social().stop();
        if (mode == Mode.AVOID) { if (glance == 0) retreat(); }
        else if (mode == Mode.HUNT) Performances.play(entity, "neutral.hunt_open", Facts.of("hunt_sweet"));
        else if (mode == Mode.GUARD) {
            // Desecration of a freshly dead kin breaks bereavement shock so the guard face and line play cleanly.
            if (entity.bereaving()) entity.cancelReaction();
            // What it saw, said at once: the face is forced over a mourning face (the tie to the dead is why it steps in).
            var seen = Facts.of("corpse_eater_seen").band(guardAttacks ? "harsh" : "plain");
            Performances.play(entity, "anger.corpse_guard_seen", seen);
            entity.beat("corpse_guard_seen", "corpse_eater_seen");
        } else if (mode == Mode.WITNESS) witnessOpens();
        var target = targetEntity();
        var watched = watchedBody();
        GameplayLog.limited(entity, "cannibal", "start." + mode, 200, "started mode={} body={} prey={} nutrition={}",
                mode, watched == null ? null : watched.getUUID(), target == null ? null : target.getUUID(), entity.life().nutrition());
    }
    @Override public ExecutorGate.Step advance() {
        elapsed++;
        if (biteClock > 0) biteClock--;
        switch (mode) {
            case AVOID -> avoid();
            case CARRION -> carrion();
            case REFUSE -> refuse();
            case HUNT -> hunt();
            case GUARD -> guard();
            case WITNESS -> witness();
            default -> { }
        }
        return failed ? ExecutorGate.Step.FAILED : finished || mode == Mode.NONE ? ExecutorGate.Step.DONE : ExecutorGate.Step.RUNNING;
    }
    /** The refused body is looked at where it stands; then the usual walk out of the smell. */
    private void lookAtRefused() {
        entity.getLookControl().setLookAt(body, 30, 30);
        EcologyMovement.halt(entity);
        if (--glance == 0) retreat();
    }
    private void retreat() {
        if (away == null) { bearsSmell(); return; }
        Performances.play(entity, "sad.stench_retreat", Facts.of("stench").band(avoidDesire >= .4 ? "tearful" : "plain"));
        SurfaceApproach.startRetreat(entity, away, avoidSpeed);
    }
    /** As far off as it could go, and the smell is still there. */
    private void bearsSmell() { Performances.play(entity, "sad.stench_refused", Facts.of("stench")); }
    /**
     * It looks at the body it turned down, walks off, and turns its back on a smell that still reaches it there. It stops walking where the
     * smell has fallen to what it bears, which lies short of the destination (leaveDistance adds room): no flapping at the edge.
     */
    private void avoid() {
        if (glance > 0) { lookAtRefused(); return; }
        if (away != null) {
            boolean walking = !entity.getNavigation().isDone();
            if (walking && elapsed % 10 != 0) return;
            boolean smells = smelled() != null;
            if (walking && smells) return;
            away = null;
            EcologyMovement.halt(entity);
            if (!smells) { finished = true; return; }
            bearsSmell();
        }
        float back = SurfaceApproach.yaw(smellAt, entity.position());
        SurfaceApproach.face(entity, back);
        finished = Math.abs(Mth.wrapDegrees(back - entity.getYRot())) <= Face.FACE_ARRIVED;
    }
    private void carrion() {
        entity.getLookControl().setLookAt(body, 30, 30);
        if (offeredBody) {
            carrionOffered();
            return;
        }
        var p = entity.life().personality();
        if (carrionStench == null || elapsed % 20 == 1) carrionStench = stenchSource(body);
        double excess = carrionStench == null ? 0 : carrionStench.excess(entity.position());
        double desire = RemainsRot.desire(excess);
        carrionStenchExcess = excess;
        if (flinchTicks > 0) {
            EcologyMovement.halt(entity);
            if (--flinchTicks == 0 && entity.life().mealTicks() == 0) checkCarrionDrive(excess, desire);
            return;
        }
        // Re-evaluate guard fear and live stench above shared tolerance every 20 ticks while not chewing.
        if (entity.life().mealTicks() == 0 && elapsed % 20 == 0 && !checkCarrionDrive(excess, desire)) return;
        if (bodyDistanceSq() > bodyReachSq()) {
            if (!stenchFlinched && excess >= CannibalDrive.flinchExcess(p.selfControl())) {
                stenchFlinched = true;
                flinchTicks = CannibalDrive.flinchTicks(desire, p.selfControl());
                EcologyMovement.halt(entity);
                String band = desire >= .7 ? "high" : desire >= .45 ? "mid" : "low";
                var facts = Facts.of("carrion_drawn").band(band);
                Performances.play(entity, "sad.carrion_flinch", facts);
                String face = Performances.face("sad.carrion_flinch", facts);
                entity.beat("carrion_stench_flinch", "carrion_drawn");
                GameplayLog.event(entity, "cannibal", "stench_flinch body={} distance={} excess={} desire={} ticks={} face={} action={}",
                        body.getUUID(), entity.position().distanceTo(body.position()), excess, desire, flinchTicks, face, Performances.clip("sad.carrion_flinch", facts));
                return;
            }
            approachOrFail(CannibalDrive.approachSpeed(desire));
            return;
        }
        EcologyMovement.halt(entity);
        if (bites > 0) {
            if (biteClock > 0 || entity.life().mealTicks() > 0 || !entity.life().canAcceptBodyFood()) return;
            takeCarrionBite(false);
            return;
        }
        // Readable sequence before the first bite: look around & sniff -> speak temptation (held to be read) -> lower mouth -> bite.
        // Hunger shortens every pause; on a body it has bitten before it goes straight to lowering its mouth.
        double haste = CannibalDrive.haste(entity.life().nutrition(), entity.body().healthRatio());
        if (!arrived) {
            arrived = true;
            if (body.getUUID().equals(tastedBody)) {
                temptStyle = CannibalDrive.TemptStyle.PLAIN;
                probeTotal = 0;
                lowerMouth(excess, p.selfControl(), haste);
                return;
            }
            probePhase = ProbePhase.LOOK_ROUND;
            probeTotal = CannibalDrive.hurried(CannibalDrive.probeTicks(desire, p.selfControl()), haste);
            biteClock = probeTotal;
            temptWait = 0;
            String band = desire >= .45 ? CannibalDrive.drawnStyle(p.boldness(), p.selfControl()) : "low";
            peeks = band.equals("controlled");
            String lookLine = entity.speechIdle() ? "carrion_look" : "";
            lookPending = lookLine.isEmpty();
            var facts = Facts.of(lookLine).band(band);
            Performances.play(entity, "sad.carrion_probe", facts);
            String sniffFace = Performances.face("sad.carrion_probe", facts);
            entity.beat("carrion_probe_sniff", lookLine);
            GameplayLog.event(entity, "cannibal", "probe_start body={} distance={} excess={} desire={} duration={} face={} action={} line={}",
                    body.getUUID(), entity.position().distanceTo(body.position()), excess, desire, probeTotal, sniffFace, Performances.clip("sad.carrion_probe", facts), lookLine);
            emitAttemptCue(CannibalDrive.IntentCue.SNIFF);
            return;
        }
        if (peeks) {
            if (probePhase == ProbePhase.LOOK_ROUND) SurfaceApproach.glanceAt(entity, body.position());
            else SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), body.position()));
        }
        switch (probePhase) {
            case LOOK_ROUND -> {
                if (lookPending) {
                    if (entity.speechIdle()) {
                        lookPending = false;
                        entity.speak("carrion_look");
                        entity.beat("carrion_probe_sniff", "carrion_look");
                    } else if (++temptWait < CannibalDrive.hurried(CannibalDrive.TEMPT_SPEAK_TIMEOUT, haste)) {
                        return;
                    } else {
                        lookPending = false;
                    }
                }
                if (biteClock > 0) return;
                probePhase = ProbePhase.TEMPT;
                temptWait = 0; temptReadTicks = 0; temptAsked = false; temptSpoken = false; temptSettled = false;
            }
            case TEMPT -> {
                if (!temptAsked) {
                    temptWait++;
                    if (!entity.speechIdle() && temptWait < CannibalDrive.hurried(CannibalDrive.TEMPT_SPEAK_TIMEOUT, haste)) return;
                    temptAsked = true;
                    temptWait = 0;
                    temptStyle = CannibalDrive.temptStyle(entity.life().nutrition(), entity.body().healthRatio(),
                            p.friendliness(), p.selfControl(), p.boldness(), p.attachment(),
                            entity.mind().unease(), entity.mind().mood().comfort());
                    var facts = Facts.of(temptStyle.event).band(temptStyle.band)
                            .whenSpoken(spoken -> { temptSpoken = spoken; temptSettled = true; });
                    // A refused performance reports no outcome of its own: the silent pause stands in at once.
                    if (!Performances.play(entity, "disgust.carrion_tempt", facts)) temptSettled = true;
                    entity.beat("carrion_tempt", temptStyle.event);
                    GameplayLog.event(entity, "cannibal", "tempt_start style={} event={} body={} nutrition={} unease={} comfort={}",
                            temptStyle.band, temptStyle.event, body.getUUID(), entity.life().nutrition(),
                            String.format(Locale.ROOT, "%.1f", entity.mind().unease()),
                            String.format(Locale.ROOT, "%.2f", entity.mind().mood().comfort()));
                    return;
                }
                if (!temptSettled) {
                    if (++temptWait < CannibalDrive.TEMPT_HOLD_TIMEOUT) return;
                    temptSettled = true;
                }
                // The reading pause starts when the words are over.
                if (temptSpoken && entity.speechRemaining() > 0 && ++temptWait < 2 * CannibalDrive.TEMPT_HOLD_TIMEOUT) return;
                int pause = temptSpoken ? CannibalDrive.readTicks(p.selfControl(), haste)
                        : CannibalDrive.hurried(CannibalDrive.TEMPT_READ_FALLBACK, haste);
                if (++temptReadTicks < pause) return;
                lowerMouth(excess, p.selfControl(), haste);
            }
            case OPEN_MOUTH -> {
                if (biteClock > 0 || entity.life().mealTicks() > 0 || !entity.life().canAcceptBodyFood()) return;
                takeCarrionBite(false);
            }
            default -> { }
        }
    }

    private void lowerMouth(double excess, int selfControl, double haste) {
        probePhase = ProbePhase.OPEN_MOUTH;
        biteClock = CannibalDrive.openMouthTicks(selfControl, haste);
        Performances.play(entity, "disgust.carrion_open_mouth", Facts.of(""));
        entity.beat("carrion_probe_attempt", "");
        GameplayLog.event(entity, "cannibal", "probe_attempt body={} distance={} excess={} probeElapsed={} biteIn={} style={}",
                body.getUUID(), entity.position().distanceTo(body.position()), excess, probeTotal, biteClock, temptStyle.band);
        emitAttemptCue(CannibalDrive.IntentCue.OPEN_MOUTH);
    }

    /** Offered fresh remains: no stench, no probe, no guard cue; preserves BD-20 two-half eating and hesitation. */
    private void carrionOffered() {
        // The half it was eating is empty: the next mouthful comes from the other (no bite ever spills across).
        if (half != null && CorpseFood.half(body.data(), half) <= 0) half = pickHalf(body);
        if (bodyDistanceSq() > bodyReachSq()) {
            approachOrFail(1);
            return;
        }
        EcologyMovement.halt(entity);
        // The pause before the first bite of a gift it can accept (readier, shorter: 5-40 ticks) starts when it arrives, not when it set out.
        if (!arrived) { arrived = true; biteClock = hesitation; }
        if (biteClock > 0 || entity.life().mealTicks() > 0 || !entity.life().canAcceptBodyFood()) return;
        takeCarrionBite(true);
    }

    /** Returns true if willing to continue; otherwise hesitates for guard fear or retreats from stench. */
    private boolean checkCarrionDrive(double excess, double desire) {
        int fear = guardFear(body);
        var drive = carrionDrive(body, fear, excess);
        if (drive.willing()) return true;
        if (fear > 0 && carrionDrive(body, 0, excess).willing()) {
            lastReason = "guard_perceived";
            GameplayLog.event(entity, "cannibal", "carrion hesitated body={} guardFear={} excess={} nutrition={}",
                    body.getUUID(), fear, excess, entity.life().nutrition());
            finished = true;
            hesitate(fear);
            return false;
        }
        retreatFromStench(carrionStench, excess, desire, drive.score());
        return false;
    }

    private void retreatFromStench(@Nullable RemainsRot.Source stench, double excess, double desire, double score) {
        RemainsEntity target = body;
        double peakExcess = stench == null ? excess : stench.excess(target.position());
        stenchRefusedBody = target.getUUID();
        stenchRefusedNutrition = entity.life().nutrition();
        stenchRefusedPeakExcess = peakExcess;
        int backoff = CannibalDrive.stenchBackoff(desire);
        boolean tearful = entity.life().personality().boldness() < 35 && desire >= .5;
        GameplayLog.event(entity, "cannibal", "carrion stench_retreat body={} distance={} excess={} desire={} score={} nutrition={} backoff={}",
                target.getUUID(), entity.position().distanceTo(target.position()), excess, desire, score, entity.life().nutrition(), backoff);
        lastReason = "stench_retreat";
        finished = true;
        scanWait = Math.max(scanWait, backoff);
        var walk = Facts.of("carrion_stench_retreat").band(tearful ? "tearful" : "plain");
        Performances.play(entity, "sad.carrion_stench_walk", walk);
        entity.beat("carrion_stench_retreat", "carrion_stench_retreat");
        // The walk out of the smell is its own want next (offered at once).
    }

    private void emitAttemptCue(CannibalDrive.IntentCue cue) {
        notifyCarrionAttempt(entity, body, cue);
    }

    private void takeCarrionBite(boolean offeredFlag) {
        var data = body.data();
        boolean offered = offeredFlag && offeredToMe(data);
        int stage = RemainsRot.stage(data);
        BodyFood.Bite bite = half == null ? body.biteFood() : body.biteFood(half);
        if (bite.isEmpty() || !entity.life().acceptBodyFood(bite)) {
            // canAcceptBodyFood above is exact, so this is only a safety net; a refused take never costs the remains a portion.
            boolean returned = !bite.isEmpty() && CorpseFood.give(body, bite);
            GameplayLog.limited(entity, "cannibal", "carrion.refused", 200,
                    "body meal refused body={} portions={} reason={} returned={}", body.getUUID(), bite.portions(),
                    bite.isEmpty() ? "empty_bite" : "meal_rejected", returned);
            failed = true; return;
        }
        bites++; biteClock = 70;
        stenchRefusedBody = null;
        if (!offered) tastedBody = body.getUUID();
        GameplayLog.event(entity, "cannibal", "body meal handed off body={} offered={} rot={} bite={} portions={} half={} nutrition={}",
                body.getUUID(), offered, RemainsRot.id(stage), bites, bite.portions(), bite.side(), entity.life().nutrition());
        if (!offered && CannibalDrive.emitsAttemptCue(false, arrived, probeTotal, true)) emitAttemptCue(CannibalDrive.IntentCue.BITE);
        if (bites == 1) {
            if (offered) {
                UUID parent = data.hasUUID("Identity") ? data.getUUID("Identity") : body.getUUID();
                var p = entity.life().personality();
                float biteMag = GriefMath.offerBite(p.attachment(), p.selfControl());
                if (entity.mind().feeling().kind() == EmotionCourse.Kind.GRIEF && parent.equals(entity.mind().feeling().about())) {
                    if (biteMag > 0) entity.mind().impulse(Sweetness.Channel.LOSS, biteMag, null, "cannibal_guilt",
                            GriefMath.offerBiteId(parent), GriefMath.LOSS_TAU, 100);
                } else {
                    UUID deadPartner = data.hasUUID("Partner") ? data.getUUID("Partner") : null;
                    float bond = Bonds.bondStrength(entity, parent, deadPartner);
                    entity.mind().emotionalBlow(bond, 1.15f, 1f, 1f, false, "offering", GriefMath.kinLossId(parent), null);
                    if (biteMag > 0) entity.mind().impulse(Sweetness.Channel.LOSS, biteMag, null, "cannibal_guilt",
                            GriefMath.offerBiteId(parent), GriefMath.LOSS_TAU, 100);
                }
                Performances.play(entity, "sad.offer_eat_kin", Facts.of("offer_eat"));
            } else {
                UUID dead = data.hasUUID("Identity") ? data.getUUID("Identity") : body.getUUID();
                UUID deadPartner = data.hasUUID("Partner") ? data.getUUID("Partner") : null;
                boolean isKin = kin(dead, deadPartner);
                if (isKin) {
                    float bond = Bonds.bondStrength(entity, dead, deadPartner);
                    entity.mind().emotionalBlow(bond, 1f, 1f, 1f, false, "cannibal_kin", "cannibal:" + body.getUUID(), null);
                } else {
                    entity.mind().impulse(Sweetness.Channel.LOSS, 25 + stage * 5, null, "cannibal_guilt",
                            "cannibal:" + body.getUUID(), GriefMath.LOSS_TAU, 100);
                }
                Performances.play(entity, "sad.eat_kin", Facts.of(isKin ? "eat_kin" : "eat_corpse"));
            }
        }
    }
    /** Weeping beside the halves of the body it was given (the instinct for life, not the clock alone, ends it: see {@link #beginOffered}). */
    private void refuse() {
        entity.getLookControl().setLookAt(body, 30, 30);
        if (bodyDistanceSq() > bodyReachSq()) {
            approachOrFail(1);
            return;
        }
        EcologyMovement.halt(entity);
        if (!wept) {
            wept = true;
            var facts = Facts.of("offer_refuse_corpse");
            boolean shown = Performances.play(entity, "sad.offer_refuse_corpse", facts);
            entity.beat("offer_refuse_corpse", "offer_refuse_corpse");
            GameplayLog.event(entity, "offering", "phase=REFUSE line=offer_refuse_corpse shown={} body={}", shown, body.getUUID());
        } else if (!entity.hasReaction()) {
            Performances.play(entity, "sad.offer_refuse_corpse", Facts.of(""));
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
        var watched = watchedBody();
        if (watched == null) return;
        boolean bold = entity.life().personality().boldness() >= 40;
        var facts = Facts.of("corpse_eater_unwilling").band(bold ? "bold" : "timid");
        Performances.play(entity, "sad.corpse_eater_unwilling", facts);
        String face = Performances.face("sad.corpse_eater_unwilling", facts);
        entity.beat("corpse_witness", "corpse_eater_unwilling");
        entity.mind().witnessedKinEaten(corpseData(watched), eater);
        // A block of recoil from what it sees, then it stands and stares.
        var route = entity.status().reactions().threat().flight().retreatRoute(eater.position(), 1);
        boolean back = route != null && SurfaceApproach.startRetreat(entity, route, 1);
        GameplayLog.event(entity, "cannibal", "guard witness eater={} body={} face={} stepBack={} stare={}",
                eater.getUUID(), watched.getUUID(), face, back, witnessTicks);
    }
    private void witness() {
        entity.getLookControl().setLookAt(eater, 30, 30);
        if (elapsed > WITNESS_STAND) EcologyMovement.halt(entity);
    }
    /** One tick of the watch: how it ends is decided here (the eater out of 7 blocks, cowering, hurt, or the guard's own limit), the rest is the timid or bold way. */
    private void guard() {
        if (guardEnd != null) return; // decided (here or by the eater's flight); the goal ends before its next tick
        var watched = watchedBody();
        if (watched == null) return;
        var fix = closeIn.watch(eater);
        if (fix == null) { guardEnds("driven_out", "out_of_sight"); return; }
        var p = entity.life().personality();
        double eaterAt = fix.at().distanceToSqr(watched.position());
        boolean yields = fix.perceived() && eaterYields(eater);
        eaterFleeing = yields;
        awayTicks = yields ? awayTicks + 1 : 0;
        if (CorpseFood.remaining(corpseData(watched)) <= 0) guardEnds("gave_up", "body_empty");
        else if (eaterAt > INTRUSION_SQ) guardEnds("driven_out", "out_of_range");
        else if (awayTicks >= (guardAttacks ? BOLD_AWAY_TICKS : TIMID_AWAY_TICKS)) guardEnds("driven_out", "fled");
        else if (guardAttacks && fix.perceived() && eaterHealthRatio(eater) <= PeerDefense.FLEE_HEALTH) guardEnds("driven_out", "eater_hurt");
        // At its own limit it gives up only if it still sees the non-fleeing eater at the body (own perception, never the eater's mode).
        else if (elapsed >= (guardAttacks ? GUARD_LIMIT : CannibalDrive.persistence(p.attachment(), p.selfControl())))
            guardEnds(CannibalDrive.guardSeesEaterAtBody(fix.perceived(), yields, eaterAt, INTRUSION_SQ) ? "gave_up" : "driven_out", "persistence");
        if (guardEnd != null) { strikeWindup.cancel(); return; }
        if (!yields && !guardAttacks) { strikeWindup.cancel(); protest(fix); }
        else if (!yields) strike(fix, watched);
        // It is driven off already: no blow or puff at its back, and the guard keeps a last look after it without leaving the body.
        else { strikeWindup.cancel(); closeIn.stop(); EcologyMovement.halt(entity); }
    }
    private void guardEnds(String end, String why) {
        guardEnd = end;
        lastReason = "guard_" + end;
        var watched = watchedBody();
        GameplayLog.event(entity, "cannibal", "guard ended end={} why={} style={} eater={} body={} eaterDistance={} elapsed={} puffs={} strikes={}",
                end, why, guardAttacks ? "attack" : "puff", eater.getUUID(), watched == null ? null : watched.getUUID(),
                watched == null ? 0 : Math.sqrt(eater.distanceToSqr(watched)), elapsed, puffs, strikes);
    }
    /** The timid guard stands beside the body facing the eater and puffs again and again, with tears while it mourns or is afraid of it. */
    private void protest(ThreatEvidence.Fix fix) {
        var watched = watchedBody();
        if (watched == null) return;
        if (entity.distanceToSqr(watched) > GUARD_STAND_SQ) EcologyMovement.approach(entity, watched, 1); else EcologyMovement.halt(entity);
        if (puffClock > 0) { puffClock--; return; }
        puffClock = PUFF_EVERY;
        puffs++;
        boolean tearful = entity.mind().feeling().mourning() || entity.life().personality().fear(fix.id()) >= 15;
        String line = puffs % 2 == 1 ? "corpse_guard_drive" : "";
        var facts = Facts.of(line).band(tearful ? "tearful" : "plain");
        Performances.play(entity, "sad.corpse_guard_drive", facts);
        entity.beat("corpse_guard_puff", line);
        entity.life().spendEnergy(1);
        String answer = fix.perceived() ? Provocation.puffAt(entity, fix.live()) : "none";
        GameplayLog.event(entity, "cannibal", "guard puff n={} eater={} answer={} tearful={} eaterDistance={}",
                puffs, fix.id(), answer, tearful, Math.sqrt(fix.at().distanceToSqr(watched.position())));
    }
    /**
     * The bold guard closes in on the eater and strikes it each time it is in reach, however far each blow throws it, until it is out of 7
     * blocks or gives up. With no way to it, an eater out of sight or out of reach of a bite has been driven off; at one still at the body the
     * guard puffs fierce from where it stands and gives up.
     */
    private void strike(ThreatEvidence.Fix fix, Entity watched) {
        if (strikeWindup.active()) {
            var stage = strikeWindup.tick(entity, eater);
            if (stage != StrikeCheck.Windup.IMPACT) return;
            boolean lands = StrikeCheck.landsAtImpact(closeIn.reaches(eater), closeIn.inFront(eater),
                    fix.perceived() && entity.hasLineOfSight(eater));
            if (!lands) { closeIn.breathe(StrikeWindup.RECOVERY_TICKS); return; }
            closeIn.breathe(30);
            strikes++;
            float before = eater.getHealth();
            boolean accepted = eater.hurt(entity.damageSources().mobAttack(entity), 1);
            if (accepted) {
                eater.knockback(.35, watched.getX() - eater.getX(), watched.getZ() - eater.getZ());
                eater.hurtMarked = true;
            }
            GameplayLog.event(entity, "cannibal", "guard strike n={} target={} body={} accepted={} health={} -> {}",
                    strikes, eater.getUUID(), watched.getUUID(), accepted, before, eater.getHealth());
            return;
        }
        var chase = closeIn.tick(fix, 1.25);
        if (chase == CloseIn.Result.CLOSING) return;
        if (chase != CloseIn.Result.READY) {
            if (!fix.perceived()) guardEnds("driven_out", "out_of_sight");
            else if (fix.at().distanceToSqr(watched.position()) > contactSq(watched.getBbWidth())) guardEnds("driven_out", "out_of_reach");
            else {
                Performances.play(entity, "anger.corpse_guard_chase", Facts.of(""));
                entity.beat("corpse_guard_puff", "");
                Provocation.puffAt(entity, fix.live());
                guardEnds("no_way", "eater_at_body");
            }
            return;
        }
        if (entity.life().energy() < 2 || !strikeWindup.prepare(entity, eater)) return;
        String line = strikes == 0 ? "corpse_guard_drive" : "";
        if (Performances.play(entity, "anger.corpse_guard_strike", Facts.of(line)) && entity.life().spendEnergy(2)) {
            strikeWindup.commit(entity, eater, false);
            entity.beat("corpse_guard_strike", line);
        }
    }
    /** What the watch's end says, and how long before the guard looks again; the eater sets its own hesitation from its own fear. */
    private void endGuard() {
        switch (guardEnd == null ? "" : guardEnd) {
            case "driven_out" -> {
                var t = entity.life().personality().temperament();
                switch (StrikeCheck.partingStyle(guardAttacks, t.is(Gate.HARSH), t.cocky())) {
                    case SNORT -> {
                        entity.forceReaction(YukkuriAction.MOOD_FLICK, "hmph", "corpse_guard_relent", null, "cocky");
                        entity.beat("corpse_guard_end", "corpse_guard_relent");
                    }
                    case PURSED -> say("pursed", "corpse_guard_relent", "plain");
                    case TEARY -> say("teary", "corpse_guard_relent", "timid");
                }
                guardCooldown = RELENT_COOLDOWN;
            }
            case "gave_up" -> { say(guardAttacks ? "teary" : "cry", "corpse_guard_give_up", "timid"); guardCooldown = GAVE_UP_COOLDOWN; }
            case "yielded" -> guardCooldown = GAVE_UP_COOLDOWN; // its flight spoke for it (PeerDefense)
            case "no_way" -> guardCooldown = NO_WAY_COOLDOWN;
            default -> { }
        }
    }
    private void say(String face, String line, String style) {
        entity.forceReaction(face, line, FaceRules.Tier.MEDIUM, null, style);
        entity.beat("corpse_guard_end", line);
    }
    private void hunt() {
        var target = prey;
        var fix = closeIn.watch(target);
        if (entity.life().mealTicks() > 0) return;
        var chase = closeIn.tick(fix, 1.25);
        if (chase == CloseIn.Result.CLOSING) return;
        if (chase != CloseIn.Result.READY) { end("hunt_unreachable"); return; }
        if (!entity.life().canAcceptBodyFood()) return;
        float healthBefore = target.getHealth();
        BodyFood.Bite bite = target.hurtBite(level().damageSources().mobAttack(entity), 2);
        if (bite.isEmpty() || !entity.life().acceptBodyFood(bite)) {
            GameplayLog.limited(entity, "cannibal", "hunt.refused", 200,
                    "hunt meal refused prey={} health={} -> {} portions={} reason={}",
                    target.getUUID(), healthBefore, target.getHealth(), bite.portions(), bite.isEmpty() ? "empty_bite" : "meal_rejected");
            closeIn.breathe(20); return;
        }
        bites++; closeIn.breathe(35);
        GameplayLog.event(entity, "cannibal", "hunt meal handed off prey={} health={} -> {} bite={} portions={}",
                target.getUUID(), healthBefore, target.getHealth(), bites, bite.portions());
        if (!target.isAlive()) bites = 99;
    }
    @Override public void end(String reason) {
        boolean wasRunning = running;
        committed = null;
        boolean wasGuard = mode == Mode.GUARD, watching = wasGuard || mode == Mode.WITNESS, refusing = mode == Mode.REFUSE;
        running = false;
        var target = targetEntity();
        var watched = watchedBody();
        var hurtBy = entity.getLastHurtByMob();
        boolean fleeingOther = entity.isPanicking() && (hurtBy != target || entity.isOnFire());
        if (wasRunning && (mode == Mode.HUNT || mode == Mode.GUARD) && target != null && target.isAlive()
                && !fleeingOther && !struckByOther(target)
                && !combatFit()) {
            lastReason = "combat_unfit";
            entity.fleeFrom(target);
        }
        if (wasRunning && mode != Mode.NONE) GameplayLog.limited(entity, "cannibal", "stop." + mode, 200,
                "stopped mode={} body={} prey={} elapsed={} bites={} last={} nutrition={}",
                mode, watched == null ? null : watched.getUUID(), target == null ? null : target.getUUID(), elapsed, bites, lastReason, entity.life().nutrition());
        if (wasRunning && mode == Mode.AVOID) {
            // Only after it has left (or given up); the harder a body's smell made it suffer the sooner it looks again (a leaf swaddle keeps the fixed wait).
            smellWait = avoiding == null ? SMELL_WAIT : RemainsRot.leaveWait(avoidDesire);
            if (avoiding != null) GameplayLog.limited(entity, "cannibal", "avoid.end", 100,
                    "stench avoid ended body={} distance={} intensity={} tolerance={} excess={} elapsed={} wait={}", () -> new Object[]{
                        avoiding.remains().getUUID(), entity.position().distanceTo(avoiding.remains().position()), avoiding.intensity(entity.position()),
                        avoiding.tolerance(), avoiding.excess(entity.position()), elapsed, smellWait});
        }
        if (wasRunning && mode == Mode.HUNT) entity.getPersistentData().putInt(HUNT_COOLDOWN, 3000);
        if (wasRunning && mode == Mode.CARRION && bites > 0 && offeredBody) Performances.play(entity, "sad.offer_grief", Facts.of("offer_grief"));
        if (wasRunning && wasGuard) {
            if (target != null) watches.remove(target.getUUID());
            endGuard();
        }
        // Whoever stood watch over the body it mourns goes back to its side (nothing starts again: the grief course keeps running).
        var watchedData = corpseData(watched);
        if (wasRunning && watching && watchedData.hasUUID("Identity") && watchedData.getUUID("Identity").equals(entity.mind().feeling().about()))
            entity.mind().feeling().returnToLoss();
        if (wasRunning && mode == Mode.WITNESS) guardCooldown = WITNESS_COOLDOWN; // it has seen this and said so: its stop's short wait must not bring it back at once
        offeredBody = false;
        guardEnd = null;
        eaterFleeing = false;
        strikeWindup.cancel();
        stenchFlinched = false; lookPending = false; probePhase = ProbePhase.NONE; flinchTicks = 0; probeTotal = 0;
        temptWait = 0; temptReadTicks = 0; temptAsked = false; temptSpoken = false; temptSettled = false;
        temptStyle = CannibalDrive.TemptStyle.PLAIN;
        carrionStench = null; carrionStenchExcess = 0;
        closeIn.stop();
        bodyStand = null; blockedStands.clear(); smellAt = null;
        mode = Mode.NONE; body = null; guardDrop = null; prey = null; eater = null; away = null; avoiding = null; glance = 0; witnessTicks = 0; half = null; refuseEnd = null;
        if (wasRunning) {
            EcologyMovement.halt(entity);
            // Never earlier than a hesitation it was already given (driven, hesitate): the meal is not retried on a fixed 60-tick loop.
            scanWait = Math.max(scanWait, watching ? 10 : 60);
            // A refusal is weighed again soon: a longer wait would be the same hold again; the health that falls in between is what answers.
            if (refusing) scanWait = 10;
        }
    }
}
