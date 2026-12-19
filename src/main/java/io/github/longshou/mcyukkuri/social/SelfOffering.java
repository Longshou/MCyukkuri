package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.mind.GriefMath;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import javax.annotation.Nullable;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.life.EcologyMovement;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import java.util.Comparator;
import java.util.List;
import java.util.EnumSet;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.event.EventHooks;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * 「ゆっくりたべていってね」 ("please eat me"): the parent's last gift in a famine, a special mechanism of its own and not the ordinary dying
 * words ({@link GriefLife#dying}) nor the predator-blocking {@code sacrifice} (wiki E05 / E08, glossary 献身／おたべなさい; the project takes the
 * version in which the rite can be interrupted). Everything numeric is project design.
 * <ul>
 * <li>Trigger: a free adult (wild, stray, settler) whose own child (or, with no child in need, partner) within 12 blocks has been starving
 *     (nutrition at most 2, health at most half) for six scans in a row without an available meal or viable parental care. Friendliness and the
 *     familiar, urgent relationship determine willingness. A parent already dying near such a child offers its body too ({@link #dedicate}).</li>
 * <li>Chain: approach, ASK ({@code offer_ask}; the child hesitates and cries, unease up), INSIST ({@code offer_insist}), GIVE
 *     ({@code offer_give}): the parent's core gives out ({@code damageCore("offering")}) and the body is left marked
 *     {@code Offered}/{@code OfferedTo}. Feeding the child before the GIVE stops it ({@code offer_spared}).</li>
 * <li>The child then eats the body (social/Cannibalism): an offered body does not reek and the disgust does not stop it, the one exception to the
 *     stench rule; it still grieves ({@code offer_eat}, {@code offer_grief}, unease).</li>
 * </ul>
 */
public final class SelfOffering extends DriveGoal {
    /** GIVE remains an actual goal while the body uses its existing short dying state. */
    private enum Phase { NONE, APPROACH, ASK, INSIST, GIVE }
    private static final int INSIST_TICKS = 70;
    /** How long it has watched its child starve before the gift comes up at all: time enough for a meal or its other parent's care to come first. */
    private static final int PATIENCE = 600;
    private static final int MAX_WITNESS_PLEAS = 2;
    private static final int INSIST_CRY_TICK = 32, WAVER_TICK = 35;
    private final YukkuriEntity entity;
    private Phase phase = Phase.NONE;
    private YukkuriEntity child;
    private UUID recipient, offerId;
    /** The child it has watched starve (its own sighting) and since when; the gift is offered only after {@link #PATIENCE}. */
    private UUID starvingRecipient;
    private long starvingSince;
    private int lastChance = -1, lastRoll = -1;
    private int elapsed, phaseTicks, askTicks = 60, witnessPleas;
    /** The work ended itself: {@link #advance} reports it done, or failed when the gift could not be given (it refuses on the facts it read). */
    private boolean forced, forcedRun, finished, failed, declined, callEmitted, childRefused, waverRolled, giveShown, splitClipLogged, crackFired, splitBeatLogged;
    private String lastReason = "idle";

    public SelfOffering(YukkuriEntity entity) { super(entity); this.entity = entity; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }

    private ServerLevel level() { return (ServerLevel) entity.level(); }
    public boolean active() { return phase != Phase.NONE; }
    /** True while the offering ring is open (ASK, INSIST, GIVE). */
    public boolean gathering() { return phase == Phase.ASK || phase == Phase.INSIST || phase == Phase.GIVE; }
    /** True while irreversibly cleaving during the 80-tick dying state (normal GIVE or dying {@link #dedicate}). */
    public boolean giving() { return phase == Phase.GIVE && entity.body().dying(); }
    public boolean insisting() { return phase == Phase.INSIST; }
    public int phaseTicks() { return phaseTicks; }
    @Nullable public UUID offerId() { return offerId; }
    @Nullable public YukkuriEntity recipientEntity() {
        if (child != null && child.isAlive()) return child;
        return recipient != null && entity.level() instanceof ServerLevel level
                && level.getEntity(recipient) instanceof YukkuriEntity y && y.isAlive() ? y : null;
    }
    /** Allows up to two closest gathered kin to cry {@code offer_witness_plea} during INSIST. */
    public boolean claimWitnessPlea() {
        if (phase != Phase.INSIST || witnessPleas >= MAX_WITNESS_PLEAS) return false;
        witnessPleas++;
        return true;
    }
    public void markGiveShown(boolean shown) { giveShown = shown; }
    /** Observes the actual clip and face published by PresentationArbiter during GIVE/dedicate. */
    public void observePresentation(String clip, String face) {
        if (phase == Phase.GIVE && entity.body().dying() && !splitClipLogged) {
            splitClipLogged = true;
            GameplayLog.event(entity, "offering", "clip={} face={} phase=GIVE recipient={} cause={}",
                    clip, face, recipient, lastReason);
        }
    }
    /** Continuous ASK duration (60–97 ticks inside Gate.SELF_OFFER): timider parents hold longer before insisting. */
    static int askTicks(Temperament t) { return CannibalDrive.offerAskTicks(t); }
    /** Continuous borderline waver chance (~0.23 at gate edge, ~0.08 at boldness 60, 0 at boldness >= 80). */
    static double waverChance(Temperament t) { return CannibalDrive.offerWaverChance(t); }
    private double composure() {
        int affinity = recipient != null && entity.level() instanceof ServerLevel level
                ? YukkuriWorldData.get(level).affinity(entity.getUUID(), recipient) : 0;
        return CannibalDrive.offerComposure(entity.life().personality().temperament(), affinity);
    }
    /** Stat-chosen initial face for GIVE (0..1.5 s before crack): {@code teary_smile} or {@code cry}. */
    public String giveStartFace() { return CannibalDrive.offerGiveFace(composure()); }
    /** Authored moment row for GIVE matching {@link #giveStartFace()}. */
    public String giveMoment() { return CannibalDrive.offerGiveMoment(composure()); }
    /** Holds the stat-chosen ASK/INSIST face above nutrition-weakness baselines and decorative ambient flourishes. */
    public String activityFace() {
        if (phase == Phase.ASK) return CannibalDrive.offerAskFace(composure());
        if (phase == Phase.INSIST) {
            double c = composure();
            return phaseTicks >= INSIST_CRY_TICK ? CannibalDrive.offerInsistMidFace(c) : CannibalDrive.offerInsistStartFace(c);
        }
        return "";
    }
    private static boolean skipsWeepingRefusal(YukkuriEntity target) {
        return target.life().personality().temperament().is(Gate.SELFISH);
    }

    /** Each phase maps to its own authored moment row ({@code behavior_self_offer_*}). */
    @Nullable public String activity() {
        if (phase == Phase.NONE) return null;
        if (phase == Phase.GIVE) return entity.body().dying() ? Behaviors.SELF_OFFER_GIVE : null;
        if (entity.life().mealTicks() > 0) return entity.life().activity();
        if (child == null || !child.isAlive() || child.body().dying()) return null;
        return switch (phase) {
            case APPROACH -> Behaviors.SELF_OFFER_APPROACH;
            case ASK -> Behaviors.SELF_OFFER_ASK;
            case INSIST -> Behaviors.SELF_OFFER_INSIST;
            default -> null;
        };
    }

    /** Who this body was given to (set when the offering is made); read by {@code RemainsEntity.snapshot}. */
    public UUID recipient() { return recipient; }
    public String describe() { return "phase=" + phase.name().toLowerCase() + " recipient=" + recipient + " last=" + lastReason + " candidate=" + starvingRecipient + " since=" + starvingSince + " chance=" + lastChance + " roll=" + lastRoll; }
    /** Testing door: offer to the nearest own child (or partner) at once, hungry or not. */
    public void force() { forced = true; }

    private boolean free() {
        return entity.status().identity().free();
    }
    /** The dying body gives itself (its split is bound); otherwise the free adult's own state decides whether the gift can come up. */
    @Override protected boolean eligible() { return phase == Phase.GIVE || ready(); }
    private boolean ready() {
        return YukkuriConfig.SELF_OFFERING.get() && entity.isAlive() && !entity.inert() && !entity.isPanicking() && !entity.isCommandPlaying() && free() && entity.family().adult()
                && !entity.profile().dangerToYukkuri() && !entity.profile().houseBody() && !entity.life().isSleeping() && !entity.body().dying()
                && !entity.isPassenger()
                && !entity.operations().active() && !entity.playLife().active() && !entity.isInWaterOrBubble() && !entity.mind().nonYukkuri();
    }
    private boolean mine(YukkuriEntity other) {
        return Bonds.parentOf(entity, other);
    }
    /** A real current meal, never merely an item that happens to be nearby. */
    private boolean foodAvailable(YukkuriEntity target) {
        if (!target.life().canEat()) return false;
        var carried=target.habitat().carrying();
        if (!carried.isEmpty() && carried.is(YukkuriEntity.FOOD) && target.life().acceptsFood(carried)) return true;
        var home=target.habitat().shelter();
        var pile=home==null?null:home.pile();
        if (!target.settlement().underway() && home!=null && home.usable(target) && pile!=null && home.hasFoodFor(target,target)
                && target.life().reachable(pile.standCell(),false)) return true;
        return EventHooks.canEntityGrief(level(),target) && !level().getEntitiesOfClass(ItemEntity.class,
                target.getBoundingBox().inflate(8,3,8), item -> item.isAlive()&&!item.hasPickUpDelay()
                        && target.life().acceptsFood(item.getItem())
                        && (target.distanceToSqr(item)<.5&&target.hasLineOfSight(item)||target.life().reachable(item.blockPosition(),false))).isEmpty();
    }
    /** A parent may prevent the rite only through the existing, physically checked care path. */
    private boolean parentCanFeed(YukkuriEntity target, UUID parentId) {
        return parentId!=null && level().getEntity(parentId) instanceof YukkuriEntity parent && parent.isAlive()
                && parent.family().hasFeedingOpportunity(target);
    }
    private boolean anotherParentOffering(YukkuriEntity target, UUID parentId) {
        return parentId!=null&&!parentId.equals(entity.getUUID())&&level().getEntity(parentId) instanceof YukkuriEntity parent
                && parent.isAlive()&&parent.offering().active()&&target.getUUID().equals(parent.offering().recipient());
    }
    /** Do not replace food currently being eaten or the first parent's already active offering. */
    private boolean alreadyRescued(YukkuriEntity target) {
        if (target.life().mealTicks() > 0) return true;
        UUID mother=target.family().mother(), father=target.family().father();
        return anotherParentOffering(target,mother)||anotherParentOffering(target,father);
    }
    /** A real independent meal or an existing, physically checked care path can take over before GIVE. */
    private boolean remedyAvailable(YukkuriEntity target) {
        if (foodAvailable(target)) return true;
        UUID mother=target.family().mother(), father=target.family().father();
        return parentCanFeed(target,mother)||parentCanFeed(target,father);
    }
    private boolean desperate(YukkuriEntity target) {
        return target.life().nutrition() <= 2 && target.body().healthRatio() <= .5f;
    }
    private boolean willingState(YukkuriEntity target, Temperament t) {
        return entity.life().nutrition() <= 15 && t.is(Gate.SELF_OFFER)
                && YukkuriWorldData.get(level()).affinity(entity.getUUID(), target.getUUID()) >= 0;
    }
    /** The one to give oneself to: a starving child first, then the partner. */
    private boolean fits(YukkuriEntity y, boolean ignoreHunger) {
        return y != entity && y.isAlive() && entity.getBoundingBox().inflate(12, 4, 12).intersects(y.getBoundingBox())
                && !y.body().dying() && !y.profile().dangerToYukkuri() && !y.life().isSleeping() && y.hasLineOfSight(entity)
                && !alreadyRescued(y) && (ignoreHunger || desperate(y) && !remedyAvailable(y))
                && (mine(y) || y.getUUID().equals(entity.family().partner()));
    }
    private YukkuriEntity findRecipient(boolean ignoreHunger) {
        var near = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(12, 4, 12), y -> fits(y, ignoreHunger));
        return near.stream().min(Comparator.comparingInt((YukkuriEntity y) -> mine(y) ? 0 : 1).thenComparingDouble(entity::distanceToSqr)).orElse(null);
    }

    /** Percent chance of offering, from character, bond, own state and the children's need (see docs/FEATURES.md). */
    private int offerChance(YukkuriEntity target) {
        var per = entity.life().personality();
        int affinity = YukkuriWorldData.get(level()).affinity(entity.getUUID(), target.getUUID());
        double chance = 5 + Math.max(0, per.friendliness() - 70) * .8 + per.boldness() * .15
                + Math.max(0, affinity) * .15 + (1 - target.body().healthRatio()) * 15
                + Math.max(0, 15 - entity.life().nutrition()) * .5;
        return (int) Math.round(Math.clamp(chance, 5, 65));
    }

    /** Every tick from the entity. */
    public void clock() {
        if (entity.level().isClientSide) return;
        if (phase == Phase.NONE && entity.tickCount % (entity.life().nutrition() <= 15 ? 20 : 100) == 0) watchStarving();
        if (phase == Phase.GIVE && entity.body().dying() && YukkuriAction.OFFER_SPLIT.id().equals(entity.getAnimationId())) {
            long animElapsed = entity.level().getGameTime() - entity.getAnimationStartTick();
            var splitClip = ClipMarkers.of(YukkuriAction.OFFER_SPLIT.id());
            if (!crackFired && animElapsed >= splitClip.ticks("crack", 30)) {
                crackFired = true;
                entity.beat("self_offer_crack", "");
                var rec = recipientEntity();
                if (rec != null && !rec.body().dying() && rec.distanceToSqr(entity) <= 144) {
                    Performances.play(rec, "sad.offering_child_crack", Facts.of(""));
                    rec.beat("self_offer_child_crack", "");
                }
            }
            if (!splitBeatLogged && animElapsed >= splitClip.ticks("split", 44)) {
                splitBeatLogged = true;
                entity.beat("self_offer_split", "");
            }
        }
    }

    /** Its own sighting of a child it would give itself to: who, and since when (a record of what it saw; the gift is not started here). */
    private void watchStarving() {
        YukkuriEntity seen = null;
        if (ready()) {
            var near = findRecipient(false);
            var t = entity.life().personality().temperament();
            if (near != null && willingState(near, t)) seen = near;
            else if (near != null) GameplayLog.limited(entity, "offering", "own_state_or_willingness", 400,
                    "offering refused recipient={} nutrition={} friendliness={} boldness={} affinity={} caring={} timid={}", () -> new Object[]{near.getUUID(),
                    entity.life().nutrition(), t.friendliness(), t.boldness(), YukkuriWorldData.get(level()).affinity(entity.getUUID(), near.getUUID()),
                    String.format(Locale.ROOT, "%.2f", t.caring()), String.format(Locale.ROOT, "%.2f", t.timid())});
        }
        UUID id = seen == null ? null : seen.getUUID();
        if (!java.util.Objects.equals(id, starvingRecipient)) { starvingRecipient = id; starvingSince = entity.level().getGameTime(); }
    }

    private void emitCall() {
        callEmitted = true;
        var witnesses = Senses.witnesses(level(), entity.getEyePosition(), null, Cue.OFFERING_CALL, entity);
        for (var w : witnesses) w.body().family().nudgeAttend();
        GameplayLog.event(entity, "offering", "call emitted offerId={} recipient={} witnesses={}", offerId, recipient, witnesses.size());
    }

    // ==== the chooser's side: the want is read only; begin is the fresh decision, and only the split is bound

    private static final String DOMAIN = "offering", OFFER = "offer", GIVE = "give";
    @javax.annotation.Nullable private Desire committed;

    @Override protected List<Desire> wants() {
        if (committed != null) return List.of(committed);
        if (phase == Phase.GIVE) return List.of(want(GIVE, recipient, 100, 0, 0, 0));
        YukkuriEntity target = forced ? findRecipient(true) : candidate();
        if (target == null) return List.of();
        // The refusal of a gift reads this: the child's need and its own state, so a real change on either side is a new decision.
        return List.of(want(OFFER, target.getUUID(), 80, entity.life().nutrition(), target.life().nutrition(), target.body().healthRatio()));
    }
    private Desire want(String intent, UUID target, double strength, float ownNutrition, float childNutrition, float childHealth) {
        var fact = CannibalDrive.offerFact(ownNutrition, childNutrition, childHealth);
        return Desire.offer(DOMAIN, intent, target, strength, 0, Tier.URGENT, () -> List.of(target, fact), () -> intent + " " + target);
    }
    /** The child it has watched starve for {@link #PATIENCE} that it is willing to give itself to now, if it still fits. */
    @javax.annotation.Nullable private YukkuriEntity candidate() {
        if (starvingRecipient == null || level().getGameTime() - starvingSince < PATIENCE) return null;
        return level().getEntity(starvingRecipient) instanceof YukkuriEntity y && fits(y, false)
                && willingState(y, entity.life().personality().temperament()) ? y : null;
    }
    @Override public Commitment commitment() { return phase == Phase.GIVE ? Commitment.HARD : Commitment.NONE; }
    /** The split is bound: once the core gives out nothing yields. */
    @Override public boolean busy() { return phase == Phase.GIVE; }

    /** The fresh decision on the surviving tick: the child's need and its own willingness as they are now, then a roll the character weights. */
    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var want = offer.desire();
        if (want.intentId().equals(GIVE)) {
            if (phase != Phase.GIVE) return false;
            committed = want; finished = failed = declined = false;
            return true;
        }
        if (!(level().getEntity((UUID) want.target()) instanceof YukkuriEntity target) || !fits(target, forced)) return false;
        committed = want; finished = failed = declined = false;
        forcedRun = forced; forced = false;
        if (!forcedRun) {
            var t = entity.life().personality().temperament();
            if (!willingState(target, t)) { committed = null; return false; }
            int pct = offerChance(target);
            int roll = entity.getRandom().nextInt(100);
            lastChance = pct; lastRoll = roll;
            GameplayLog.limited(entity, "offering", "decision", 200,
                    "decision recipient={} nutrition={} recipientNutrition={} chance={} roll={} accepted={}",
                    target.getUUID(), entity.life().nutrition(), target.life().nutrition(), pct, roll, roll < pct);
            if (roll >= pct) { declined = true; lastReason = "declined (" + pct + "%)"; return true; }
        }
        child = target; recipient = target.getUUID(); offerId = UUID.randomUUID();
        phase = Phase.APPROACH; elapsed = 0; phaseTicks = 0; witnessPleas = 0;
        callEmitted = false; childRefused = false; waverRolled = false;
        giveShown = false; splitClipLogged = false; crackFired = false; splitBeatLogged = false;
        lastReason = "approach";
        entity.life().interrupt(); entity.social().stop();
        entity.beat("self_offer_approach", "");
        GameplayLog.event(entity, "offering", "approach recipient={} nutrition={} recipientNutrition={} carried={} group={}",
                child.getUUID(), entity.life().nutrition(), child.life().nutrition(), entity.habitat().carrying().getCount(),
                entity.settlement().groupId());
        return true;
    }
    /** Whether the held work still stands: the split goes on while the body dies, the rest while the child lives within the meeting's time. */
    @Override public boolean stillValid() {
        if (phase == Phase.NONE) return true;
        if (phase == Phase.GIVE) return entity.body().dying();
        return elapsed <= 900 && child != null && child.isAlive() && !child.body().dying();
    }
    @Override public ExecutorGate.Step advance() {
        if (declined) { declined = false; return ExecutorGate.Step.FAILED; }
        step();
        return failed ? ExecutorGate.Step.FAILED : finished ? ExecutorGate.Step.DONE : ExecutorGate.Step.RUNNING;
    }
    private void step() {
        elapsed++;
        if (phase == Phase.GIVE) {
            if (child != null && child.isAlive()) entity.getLookControl().setLookAt(child, 30, 30);
            EcologyMovement.halt(entity);
            return;
        }
        if (child == null) return;
        entity.getLookControl().setLookAt(child, 30, 30);
        boolean rescued = alreadyRescued(child);
        boolean remedy = remedyAvailable(child);
        // A new real meal or care opportunity takes over at every pre-GIVE phase, including the approach.
        if (!desperate(child) || rescued || remedy) {
            EcologyMovement.halt(entity);
            boolean shown = Performances.play(entity, "joy.rescued_joy", Facts.of("offer_spared"));
            entity.beat("self_offer_spared", "offer_spared");
            lastReason = !desperate(child) ? "spared (recipient no longer desperate)"
                    : rescued ? "spared (care already started)" : "spared (food available)";
            GameplayLog.event(entity, "offering", "spared recipient={} line=offer_spared shown={} nutrition={} phase={} elapsed={} reason={}",
                    child.getUUID(), shown, child.life().nutrition(), phase, elapsed, lastReason);
            phase = Phase.NONE; recipient = null; offerId = null;
            finished = true;
            return;
        }
        if (phase == Phase.APPROACH) {
            if (entity.distanceToSqr(child) > 6 || !entity.hasLineOfSight(child)) {
                if (EcologyMovement.approachResult(entity, child, 1.1) == SurfaceApproach.Result.BLOCKED) {
                    GameplayLog.event(entity, "offering", "approach ended recipient={} reason=no_reachable_meeting", recipient);
                    Performances.play(entity, "sad.offering_meeting_failed", Facts.of(""));
                    failed = true;
                }
                return;
            }
            EcologyMovement.halt(entity);
            askTicks = askTicks(entity.life().personality().temperament());
            phase = Phase.ASK; phaseTicks = 0; lastReason = "ask";
            if (!callEmitted) emitCall();
            child.life().interrupt();
            double c = composure();
            String askFace = CannibalDrive.offerAskFace(c);
            boolean shown = entity.showReaction(askFace, "offer_ask", FaceRules.Tier.SHORT);
            entity.beat("self_offer_ask", "offer_ask");
            GameplayLog.event(entity, "offering", "phase=ASK recipient={} line=offer_ask shown={} face={} composure={} askTicks={} elapsed={}",
                    recipient, shown, askFace, String.format(Locale.ROOT, "%.2f", c), askTicks, elapsed);
            if (!skipsWeepingRefusal(child)) {
                childRefused = true;
                Performances.play(child, "sad.offering_child_refused", Facts.of("offer_refuse"));
                child.beat("self_offer_child_ask", "offer_refuse");
            } else {
                childRefused = false;
                Performances.play(child, "sad.offering_child_asks", Facts.of(""));
                child.beat("self_offer_child_ask", "");
            }
            float askMag = GriefMath.offerAskMag(child.mind().deathMag(entity.getUUID(), entity.family().partner()));
            if (askMag > 0) child.mind().impulse(Sweetness.Channel.LOSS, askMag, null, "offering",
                    GriefMath.kinLossId(entity.getUUID()), GriefMath.LOSS_TAU, 100);
            return;
        }
        // The child stays via OfferingAttendance's front slot; this goal moves only the parent.
        EcologyMovement.halt(entity);
        if (entity.distanceToSqr(child) > 6 || !entity.hasLineOfSight(child)) {
            phase = Phase.APPROACH; phaseTicks = 0; lastReason = "recipient_moved"; return;
        }
        phaseTicks++;
        if (phase == Phase.ASK && phaseTicks >= askTicks) {
            // Insisting is a fresh decision from what the parent is now, not the next step of a script.
            if (!forcedRun && !willingState(child, entity.life().personality().temperament())) {
                GameplayLog.event(entity, "offering", "ask ended unwilling recipient={} nutrition={} elapsed={}", recipient, entity.life().nutrition(), elapsed);
                lastReason = "wavered";
                failed = true;
                return;
            }
            phase = Phase.INSIST; phaseTicks = 0; lastReason = "insist";
            double c = composure();
            String insistFace = CannibalDrive.offerInsistStartFace(c);
            boolean shown = entity.showReaction(insistFace, "offer_insist", FaceRules.Tier.SHORT);
            entity.beat("self_offer_insist", "offer_insist");
            GameplayLog.event(entity, "offering", "phase=INSIST recipient={} line=offer_insist shown={} face={} composure={} elapsed={}",
                    recipient, shown, insistFace, String.format(Locale.ROOT, "%.2f", c), elapsed);
            if (childRefused) {
                Performances.play(child, "sad.offering_child_insist", Facts.of("offer_refuse"));
                child.beat("self_offer_child_insist", "offer_refuse");
            } else {
                Performances.play(child, "sad.offering_child_asks", Facts.of(""));
                child.beat("self_offer_child_insist", "");
            }
            float insistMag = GriefMath.offerInsistMag(child.mind().deathMag(entity.getUUID(), entity.family().partner()));
            if (insistMag > 0) child.mind().impulse(Sweetness.Channel.LOSS, insistMag, null, "offering",
                    GriefMath.kinLossId(entity.getUUID()), GriefMath.LOSS_TAU, 100);
        } else if (phase == Phase.INSIST) {
            if (phaseTicks == INSIST_CRY_TICK) {
                String midFace = CannibalDrive.offerInsistMidFace(composure());
                entity.showReaction(midFace, "", FaceRules.Tier.SHORT);
                entity.beat("self_offer_insist_cry", "");
            }
            if (phaseTicks == WAVER_TICK && !waverRolled && childRefused) {
                waverRolled = true;
                double pWaver = waverChance(entity.life().personality().temperament());
                double roll = entity.getRandom().nextDouble();
                boolean wavered = pWaver > 0 && roll < pWaver;
                GameplayLog.event(entity, "offering", "waver check recipient={} chance={} roll={} wavered={}",
                        recipient, Math.round(pWaver * 1000) / 1000.0, Math.round(roll * 1000) / 1000.0, wavered);
                if (wavered) {
                    boolean shown = Performances.play(entity, "sad.offering_hesitate", Facts.of("offer_hesitate"));
                    entity.beat("self_offer_hesitate", "offer_hesitate");
                    GameplayLog.event(entity, "offering", "phase=HESITATE recipient={} line=offer_hesitate shown={} elapsed={}",
                            recipient, shown, elapsed);
                    lastReason = "wavered";
                    failed = true;
                    return;
                }
            }
            if (phaseTicks >= INSIST_TICKS) give();
        }
    }
    private void give() {
        lastReason = "given";
        if (entity.isCommandPlaying()) entity.playAction("idle");
        entity.setPanicTicks(0);
        giveShown = false; splitClipLogged = false; crackFired = false; splitBeatLogged = false;
        phase = Phase.GIVE; // recipient stays set for the snapshot taken at death and the Goal presents the final words
        double c = composure();
        String giveFace = CannibalDrive.offerGiveFace(c);
        entity.body().damageCore("offering");
        entity.beat("self_offer_give", "offer_give");
        GameplayLog.event(entity, "offering", "phase=GIVE recipient={} line=offer_give shown={} face={} composure={} dying={} recipientNutrition={} elapsed={}",
                recipient, giveShown, giveFace, String.format(Locale.ROOT, "%.2f", c), entity.body().dying(), child.life().nutrition(), elapsed);
    }
    /** A dying individual (core hurt for another reason) with a starving child close by gives that child its body too. */
    public boolean dedicate() {
        if (!YukkuriConfig.SELF_OFFERING.get() || !free() || !entity.family().adult()
                || entity.profile().dangerToYukkuri() || entity.profile().houseBody()
                || entity.isInWaterOrBubble() || entity.isOnFire() || entity.isPassenger()
                || entity.mind().nonYukkuri()) return false;
        var near = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(10, 3, 10), y -> y != entity && y.isAlive() && !y.body().dying()
                && !y.profile().dangerToYukkuri() && mine(y) && y.life().nutrition() < 10 && y.hasLineOfSight(entity)
                && !alreadyRescued(y));
        var target = near.stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
        if (target == null || remedyAvailable(target)) return false;
        int chance = offerChance(target), roll = entity.getRandom().nextInt(100);
        boolean accepted = entity.life().personality().temperament().is(Gate.DEVOTED) && roll < chance;
        lastChance = chance; lastRoll = roll;
        GameplayLog.event(entity,"offering","dying dedication decision recipient={} chance={} roll={} accepted={}",
                target.getUUID(),chance,roll,accepted);
        if (!accepted) return false;
        if (entity.isCommandPlaying()) entity.playAction("idle");
        entity.setPanicTicks(0);
        offerId = UUID.randomUUID();
        recipient = target.getUUID(); child = target; phase = Phase.GIVE; elapsed = phaseTicks = 0;
        witnessPleas = 0; callEmitted = false; childRefused = false; waverRolled = false;
        giveShown = false; splitClipLogged = false; crackFired = false; splitBeatLogged = false;
        lastReason = "dedicate";
        emitCall();
        double c = composure();
        String giveFace = CannibalDrive.offerGiveFace(c);
        entity.beat("self_offer_give", "offer_give");
        GameplayLog.event(entity, "offering", "dedicated recipient={} face={} composure={} recipientNutrition={} dying={}",
                recipient, giveFace, String.format(Locale.ROOT, "%.2f", c), target.life().nutrition(), entity.body().dying());
        return true;
    }
    @Override public void end(String reason) {
        committed = null;
        if (phase != Phase.NONE) GameplayLog.event(entity, "offering",
                "goal stopped phase={} recipient={} elapsed={} dying={} alive={} recipientAlive={} recipientDying={} panic={} water={} timeout={}",
                phase, recipient, elapsed, entity.body().dying(), entity.isAlive(), child != null && child.isAlive(),
                child != null && child.body().dying(), entity.isPanicking(), entity.isInWaterOrBubble(), phase != Phase.GIVE && elapsed > 900);
        if (phase != Phase.NONE && !"wavered".equals(lastReason)) lastReason = "interrupted";
        phase = Phase.NONE; EcologyMovement.halt(entity);
        if (entity.isAlive() && !entity.body().dying()) { recipient = null; child = null; offerId = null; }
    }
    public CompoundTag save() {
        var tag = new CompoundTag();
        if (recipient != null && entity.body().dying()) tag.putUUID("Recipient", recipient);
        return tag;
    }
    public void load(CompoundTag tag) { recipient = tag.hasUUID("Recipient") ? tag.getUUID("Recipient") : null; }
}
