package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.body.RemainsRot;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.life.EcologyMovement;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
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
 *     without disgust, by anyone of that child's age, with grief instead.</li>
 * <li>Hunt: below 12 nutrition with no food in sight, a free adult may bite a living, adult, free-living yukkuri that the intelligence-based
 *     recognition treats as fair game (an unrecognized hatless individual that it does not fear as a monster) and eat what leaks.</li>
 * </ul>
 */
public final class Cannibalism extends Goal {
    private enum Mode { NONE, AVOID, CARRION, HUNT, GUARD }
    private final YukkuriEntity entity;
    private Mode mode = Mode.NONE;
    private RemainsEntity body;
    private YukkuriEntity prey;
    private Path away;
    private int elapsed, biteClock, bites, scanWait, smellWait;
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
    private String lastReason = "idle";
    private boolean running;
    private double decisionScore;
    private String decision = "none";
    private int guardCooldown;
    private boolean guardAttacks;
    private int guardQuietTicks;
    /** The smell it is walking out of (null for a leaf swaddle) and how badly it wants out: set at AVOID's start, they set its pace, face and next wait. */
    private RemainsRot.Source avoiding;
    private double avoidDesire, avoidSpeed;

    public Cannibalism(YukkuriEntity entity) { this.entity = entity; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); scanWait = 40 + entity.getRandom().nextInt(60); }

    private ServerLevel level() { return (ServerLevel) entity.level(); }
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
                    : entity.distanceToSqr(body) > CARRION_CONTACT_BASE + body.getBbWidth() * body.getBbWidth()
                    ? Behaviors.CANNIBAL_APPROACH : Behaviors.CANNIBAL_WAIT;
            case GUARD -> prey != null && prey.isAlive() ? guardAttacks ? Behaviors.SELF_DEFENSE : Behaviors.SANCTION_DECLARE : null;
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
        return entity.isAlive() && !entity.inert() && !entity.isPanicking() && !entity.isCommandPlaying() && !entity.profile().houseBody()
                && !entity.profile().dangerToYukkuri() && !entity.life().isSleeping() && !entity.body().dying() && !entity.operations().active()
                && !entity.isPassenger()
                && !entity.playLife().active() && !entity.isInWaterOrBubble() && !entity.mind().nonYukkuri();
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
    /** Whether it is running its defence of this very body (its guard raises the stench it bears, body/RemainsRot). */
    public boolean guards(RemainsEntity remains) { return running && mode == Mode.GUARD && body == remains; }
    private CannibalDrive carrionDrive(RemainsEntity remains) {
        var p = entity.life().personality();
        int affection = remains.data().hasUUID("Identity")
                ? YukkuriWorldData.get(level()).affinity(entity.getUUID(), remains.data().getUUID("Identity")) : 0;
        return CannibalDrive.carrion(entity.life().nutrition(), RemainsRot.stage(remains.data()), p.friendliness(), p.selfControl(),
                relatedBody(remains), affection);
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
    private boolean eatingBody(RemainsEntity remains) { return running && mode == Mode.CARRION && body == remains; }
    private boolean beginGuard() {
        if (guardCooldown > 0 || !free() || !entity.family().adult()) return false;
        for (var eater : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(10, 3, 10),
                y -> y != entity && y.isAlive() && entity.hasLineOfSight(y))) {
            var other = eater.cannibalism();
            var remains = other.body;
            if (remains == null || !remains.isAlive() || !other.eatingBody(remains) || !relatedBody(remains)
                    || other.offeredToMe(remains.data()) || !entity.hasLineOfSight(remains)) continue;
            var p = entity.life().personality();
            int affection = YukkuriWorldData.get(level()).affinity(entity.getUUID(), remains.data().getUUID("Identity"));
            double score = p.friendliness() * .7 + p.selfControl() * .2 + Math.max(0, affection) * .2
                    - Math.max(0, 15 - entity.life().nutrition()) * 1.5;
            if (!decide("guard", eater, new CannibalDrive(score, 50), entity.body().healthRatio() > .2f && entity.life().energy() >= 10)) {
                guardCooldown = 100;
                return false;
            }
            guardAttacks = p.boldness() - p.fear(eater.getUUID()) * .5 + powerDifference(eater) >= 50 && combatFit();
            guardQuietTicks = 0;
            body = remains; prey = eater;
            return begin(Mode.GUARD, guardAttacks ? "guard_attack" : "guard_puff");
        }
        return false;
    }
    private boolean kin(UUID dead, UUID deadPartner) {
        return Bonds.corpseKin(entity, dead, deadPartner);
    }

    @Override public boolean canUse() {
        if (active()) return true;
        if (scanWait > 0 || !eligible()) return false;
        scanWait = 40 + entity.getRandom().nextInt(40);
        if (beginGuard()) return true;
        float nutrition = entity.life().nutrition();
        boolean foodAvailable = ordinaryFoodAvailable();
        RemainsEntity refused = null;
        if (entity.life().canEat() && !foodAvailable && nutrition < 40) {
            var meal = level().getEntitiesOfClass(RemainsEntity.class, entity.getBoundingBox().inflate(12, 4, 12), this::mayEat).stream()
                    .filter(this::reachable).min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
            if (meal != null) {
                if (offeredToMe(meal.data()) || decide("carrion", meal, carrionDrive(meal), true)) {
                    body = meal; offeredBody = offeredToMe(meal.data());
                    return begin(Mode.CARRION, offeredBody ? "offered" : "carrion");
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
        mode = next; elapsed = 0; bites = 0; biteClock = 20; lastReason = reason;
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
        if (!eligible() || elapsed > (mode == Mode.AVOID ? 240 : 600)) return false;
        return switch (mode) {
            // It stops walking where the smell has fallen to what it bears, which lies short of the destination (leaveDistance adds room): no flapping at the edge.
            case AVOID -> glance > 0 || !entity.getNavigation().isDone() && entity.getNavigation().getPath() == away
                    && (elapsed % 10 != 0 || RemainsRot.worst(RemainsRot.sources(entity, entity.position(), 0), entity.position()) != null);
            case CARRION -> body != null && body.isAlive() && mayEat(body);
            case HUNT -> prey != null && prey.isAlive() && !prey.body().dying() && bites < 6 && entity.life().nutrition() < 30
                    && combatFit() && Headwear.fairGame(entity, prey) && !Recognition.grotesque(prey);
            case GUARD -> body != null && body.isAlive() && prey != null && prey.isAlive()
                    && (guardAttacks ? combatFit() : entity.body().healthRatio() > .2f && entity.life().energy() >= 10)
                    && guardQuietTicks < 60 && elapsed < 240 && entity.distanceToSqr(body) <= 144;
            default -> false;
        };
    }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    @Override public void start() {
        running = true;
        entity.life().interrupt(); entity.social().stop();
        if (mode == Mode.AVOID) { if (glance == 0) retreat(); }
        else if (mode == Mode.HUNT) entity.showReaction("neutral", "hunt_sweet", FaceTier.Tier.MEDIUM);
        else if (mode == Mode.GUARD) entity.showReaction("angry", "puff", FaceTier.Tier.MEDIUM);
        GameplayLog.limited(entity, "cannibal", "start." + mode, 200, "started mode={} body={} prey={} nutrition={}",
                mode, body == null ? null : body.getUUID(), prey == null ? null : prey.getUUID(), entity.life().nutrition());
    }
    @Override public void tick() {
        elapsed++;
        if (biteClock > 0) biteClock--;
        switch (mode) {
            case AVOID -> { if (glance > 0) lookAtRefused(); }
            case CARRION -> carrion();
            case HUNT -> hunt();
            case GUARD -> guard();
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
        if (entity.distanceToSqr(body) > 1.6 + body.getBbWidth() * body.getBbWidth()) {
            if (EcologyMovement.approachResult(entity, body, 1) != SurfaceApproach.Result.ARRIVED) lastReason = "approaching_contact";
            return;
        }
        EcologyMovement.halt(entity);
        if (biteClock > 0 || entity.life().mealTicks() > 0 || !entity.life().canAcceptBodyFood()) return;
        var data = body.data();
        boolean offered = offeredToMe(data);
        int stage = RemainsRot.stage(data);
        BodyFood.Bite bite = body.biteFood();
        if (bite.isEmpty() || !entity.life().acceptBodyFood(bite)) {
            // canAcceptBodyFood above is exact, so this is only a safety net; a refused take never costs the remains a portion.
            boolean returned = !bite.isEmpty() && CorpseFood.give(body, bite);
            GameplayLog.limited(entity, "cannibal", "carrion.refused", 200,
                    "body meal refused body={} portions={} reason={} returned={}", body.getUUID(), bite.portions(),
                    bite.isEmpty() ? "empty_bite" : "meal_rejected", returned);
            mode = Mode.NONE; return;
        }
        bites++; biteClock = 70;
        GameplayLog.event(entity, "cannibal", "body meal handed off body={} offered={} rot={} bite={} portions={} nutrition={}",
                body.getUUID(), offered, RemainsRot.id(stage), bites, bite.portions(), entity.life().nutrition());
        if (bites == 1) {
            if (offered) { entity.mind().add(25, "offered_meal"); entity.showReaction("teary", "offer_eat", FaceTier.Tier.MEDIUM); }
            else { entity.mind().add(25 + stage * 5, "cannibal_guilt"); entity.showReaction("teary", "eat_kin", FaceTier.Tier.MEDIUM); }
        }
    }
    private void guard() {
        // A hit interrupts feeding. Keep driving the intruder beyond the body instead of
        // interpreting that interruption as a completed expulsion.
        boolean intruding = prey.distanceToSqr(body) <= 36;
        if (prey.cannibalism().eatingBody(body) || guardAttacks && intruding) guardQuietTicks = 0;
        else guardQuietTicks++;
        entity.getLookControl().setLookAt(prey, 30, 30);
        if (!guardAttacks) {
            // A timid protector protests beside the body without being promoted to an attacker.
            if (entity.distanceToSqr(body) > 2.25) EcologyMovement.approach(entity, body, 1);
            else EcologyMovement.halt(entity);
            if (elapsed % 80 == 1 && entity.distanceToSqr(prey) <= 36 && entity.hasLineOfSight(prey))
                Provocation.puffAt(entity, prey);
            return;
        }
        if (!intruding) { EcologyMovement.halt(entity); lastReason = "guard_driven_out"; return; }
        double reach = (entity.getBbWidth() + prey.getBbWidth()) * .5 + .18;
        if (entity.distanceToSqr(prey) > reach * reach || !entity.hasLineOfSight(prey)) {
            if (EcologyMovement.approachResult(entity, prey, 1.2) == SurfaceApproach.Result.BLOCKED) {
                lastReason = "guard_contact_blocked";
                stop();
                return;
            }
            lastReason = "guard_approach";
            return;
        }
        EcologyMovement.halt(entity);
        if (biteClock > 0 || !entity.life().spendEnergy(2)) return;
        biteClock = 30;
        float before = prey.getHealth();
        boolean accepted = prey.hurt(entity.damageSources().mobAttack(entity), 1);
        if (accepted) {
            prey.knockback(.35, body.getX() - prey.getX(), body.getZ() - prey.getZ());
            prey.hurtMarked = true;
        }
        GameplayLog.event(entity,"cannibal","guard strike target={} body={} accepted={} health={} -> {}",
                prey.getUUID(),body.getUUID(),accepted,before,prey.getHealth());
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
        boolean wasGuard = mode == Mode.GUARD;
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
        if (mode == Mode.CARRION && bites > 0 && offeredBody) { entity.mind().add(15, "offered_grief"); entity.showReactionDelayed("blank_cry", "offer_grief", 100, 20); }
        offeredBody = false;
        mode = Mode.NONE; body = null; prey = null; away = null; avoiding = null; glance = 0;
        EcologyMovement.halt(entity);
        scanWait = wasGuard ? 10 : 60;
    }
}
