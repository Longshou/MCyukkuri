package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.CoverSearch;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.interaction.InteractionDispatch;
import io.github.longshou.mcyukkuri.headwear.Contempt;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.item.AccessoryItem;
import io.github.longshou.mcyukkuri.item.OperationToolItem;
import io.github.longshou.mcyukkuri.life.EcologyMovement;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SpeciesLife;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.WaterDistress;
import io.github.longshou.mcyukkuri.pet.rules.Penance;
import io.github.longshou.mcyukkuri.pet.social.BadgeSocial;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.GreetingStance;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthReach.Take;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.NudgeToy;
import io.github.longshou.mcyukkuri.motor.action.StepIn;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.play.PlayWant;
import io.github.longshou.mcyukkuri.play.RollingToyEntity;
import io.github.longshou.mcyukkuri.play.RollingToyPhysics;
import io.github.longshou.mcyukkuri.settlement.SettlementSociety;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.cognition.SkillMath.Attempt;
import io.github.longshou.mcyukkuri.pet.PetLife;
import io.github.longshou.mcyukkuri.pet.PetStudy;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.status.LearnedFear;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Optional social goals yield to physiology, commands and danger.
 *
 * <p>MAP (sections in file order; list them with {@code grep -n '// ==== '}):
 * <pre>
 * state                - constants, Task, fields
 * greeting             - greetClicks/greeting/greetForPractice, greetingBody, clickedTalk
 * memory               - greeting memory, quarrel, jealousy and apology fields
 * owner verdict and crowding - jealousOf, crowd target/contact/give-up, ownerVerdict, apology, quarrels, beginPlay
 * tick, save and talk  - tick, save/load, meal notes, Talked and talk
 * human goal           - canUse, HumanCandidate, findHuman
 * human requests       - tryHuman/startHuman, food request, tool notice, contact, social availability
 * accessory            - own hat recall and the accessory task
 * tick goal            - tickGoal and its step helpers
 * greetings            - greetReason, greetingDue, start/answer/receive, approach and contact
 * stop                 - stop
 * </pre>
 */
public final class YukkuriSocial implements MotorOwner {
    // ==== state ====
    private static final double HUMAN_CONTACT = 1.5, FOOD_HANDOFF = 2.5;
    private static final int CONTACT_APPROACH = 200;
    /** Where a torn pet stops short of its returning owner. */
    private static final double TORN_STOP = 3.5;
    private static final float ASK_NUTRITION_MIN = 30, ASK_NUTRITION_MAX = 50, FED_NUTRITION = 55;
    /** COWER: a scolded pet that dreads its owner shrinks in place instead of walking up to its face (see {@link SocialDisposition#ownerDread}). */
    private enum Task { NONE, PLAYER, OWNER_RETURN, TOOL, PEER, TOY, ACCESSORY, ANSWER, STUDY, COWER }
    private final YukkuriEntity entity;
    private Task task = Task.NONE;
    private Entity target;
    private UUID protectedContact;
    private int elapsed, duration;
    private boolean greeted;
    private boolean retreat;
    private boolean cautious;
    private double observedDistance;
    private float lastFoodRequest = -1;
    private final BegLatch begs = new BegLatch();
    private boolean humanMayAsk;
    /** The last visitor it received, when, and whether it was civil. */
    private UUID guest;
    private long receivedAt;
    private boolean civil;
    private long replyUntil;
    private boolean foodDemand;
    private double humanRetreatRoll = 1.0;
    private Vec3 humanEscapeStand;
    private final Set<LivingEntity> seenTools = new HashSet<>();
    /** A loose-accessory retrieval: one budget for the whole trip (the walk to a bank stand, the step in and the swim), since a
     *  route round a bank corner is longer than the social tasks' short beat. */
    private static final int ACCESSORY = 1200;
    /** The bank stands this retrieval already stepped in from (the swim did not reach the item): not chosen again. */
    private final Set<BlockPos> triedStands = new HashSet<>();
    private final GoTo.Travel itemTravel = new GoTo.Travel();
    private final ItemContact.Stand itemStand = new ItemContact.Stand();
    private record ContactWait(int until, long lastInteraction) {}
    private final Map<UUID, ContactWait> contactWaits = new HashMap<>();
    private int toyContact, toyTouches, toyPushWait, toyUnreachable, toyOutOfSight;
    private PetStudy.Exercise exercise;
    private int greetClicks;
    private long greetUntil;
    private String greetClip = "greet";
    private UUID greetAfterCaller;
    private long greetAfterAt = -1;
    private GreetingReflex.After greetAfterKind;
    private long greetAnswerUntil = -1;
    private UUID greetHailCaller;
    private long greetHailAt = -1;
    private long greetWitnessAt = Long.MIN_VALUE / 2;
    private String returnClip;
    private ContactPhase welcomePhase = ContactPhase.APPROACH;
    /** A stopped retrieval is not restarted on the next goal evaluation: one that failed (no way to the hat) waits, one cut short by
     *  something else (a flight, a wound) resumes as soon as the body is free. */
    private long accessoryRetry;
    private boolean accessoryFailed, surveyingOwnHat;
    /** Where it last saw its own accessory (its set-down hat-boat, or the lost thing lying loose): kept while that is out of its sight,
     *  dropped once it went there, looked and found nothing. */
    private Vec3 ownHatAt;
    /** The way back to that place and the look there; null when it goes for a hat it sees. */
    private IntentRunner hatLook;
    /** Its walk to the bank stand it means to swim out from. */
    private Walk hatWalk;
    private UUID recalled;
    private long recalledUntil;
    private static final int ACCESSORY_RESUME = 20, ACCESSORY_GIVE_UP = 200, HAT_SCAN = 10, RECALL = 1200;
    /** How far she notices her own loose accessory and still goes for it: the reach of her placed hat, so a hat a stream carried on
     *  stays hers to fetch. The search and the walk share it, or an errand starts that ends on its next tick. */
    private static final double ACCESSORY_REACH = 16;
    public int greetClicks() { return greetClicks; }
    public boolean greeting() { return entity.level().getGameTime() < greetUntil; }
    // ==== greeting ====
    public boolean greetForPractice(Entity guest) {
        if (!(guest instanceof LivingEntity person) || !availableForSocial() || !visitor(person) || !contactReady(person)) return false;
        stop();
        return tryHuman(person, personality().relation(person.getUUID()), false);
    }
    /** A person says hello to it: it comes up and answers as well as it has learnt to. False while it has something else in hand. */
    public boolean spokenTo(LivingEntity person) {
        if (contactWith(person)) return true;
        if (!availableForSocial() || !visitor(person)) return false;
        stop();
        return tryHuman(person, personality().relation(person.getUUID()), false);
    }
    /** How it has received this visitor since then: true for a civil greeting, false for shying off or a rude one, null while it has done neither. */
    public Boolean received(Entity person, long since) {
        return person.getUUID().equals(guest) && receivedAt >= since ? civil : null;
    }
    private void receives(Entity person, boolean civil) {
        guest = person.getUUID();
        receivedAt = entity.level().getGameTime();
        this.civil = civil;
    }
    public long greetStart() { return greetUntil - ClipMarkers.of(greetClip).length(); }
    public String greetingClip() { return greetClip; }
    /** Presentation request only: no command goal and no interruption of the current leisure session. */
    private void greetingBody(String clip) {
        greetClip = clip;
        greetUntil = entity.level().getGameTime() + ClipMarkers.of(clip).length();
    }
    void applyGreetingBody(String clip) { greetingBody(clip); }
    String peerGreetingFaceFor(YukkuriEntity peer) { return peerGreetingFace(peer); }
    void stopPlayIfActive() {
        if (task == Task.TOY) stop();
    }
    boolean canLogGreetWitness(long now, int interval) { return now - greetWitnessAt >= interval; }
    void markGreetWitness(long now) { greetWitnessAt = now; }
    void scheduleGreetAfter(UUID caller, long at, GreetingReflex.After after) {
        greetAfterCaller = caller;
        greetAfterAt = at;
        greetAfterKind = after;
    }
    void clearGreetAfter() {
        greetAfterCaller = null;
        greetAfterAt = -1;
        greetAfterKind = null;
    }
    void markGreetAnswer(long until) {
        if (until > greetAnswerUntil) greetAnswerUntil = until;
        entity.mind().forcedCall().holdUntil(until);
    }
    boolean answeringPlayer(long now) {
        if (greetAfterKind != null) {
            if (GreetingReflex.canSpeak(entity) && !entity.life().isSleeping()) return true;
            clearGreetAfter();
        }
        return now < greetAnswerUntil && GreetingReflex.canSpeak(entity);
    }
    void scheduleHail(UUID caller, long at) {
        greetHailCaller = caller;
        greetHailAt = at;
    }
    void clearHail() {
        greetHailCaller = null;
        greetHailAt = -1;
    }
    boolean hailScheduled(long now) {
        if (greetHailCaller == null) return false;
        if (GreetingReflex.canSpeak(entity) && !entity.life().isSleeping() && now < greetHailAt + 20) return true;
        clearHail();
        return false;
    }

    /** The empty-hand click greets every individual, the own pet included; stroking, forgiving, praising and allowing food live in the wheel. */
    public void clickedTalk(Player player) {
        var reply = GreetingReflex.answerPlayer(entity, player);
        boolean accepted = reply.spoke();
        if (accepted) greetClicks++;
        GameplayLog.event(entity, "interaction", "greet click player={} accepted={} clicks={}", player.getUUID(), accepted, greetClicks);
    }
    // ==== memory ====
    /** Greeting memory (runtime only): last contact per peer, the pending morning greeting and the answer a greeted peer owes. Project design. */
    private static final int REUNION_GAP = 6000, ANSWER_BASE = 20, ANSWER_SPREAD = 11, ANSWER_HOLD = 40, ANSWER_EXPIRY = 200;
    private final Map<UUID, Long> lastContact = new HashMap<>();
    private boolean wasSleeping, morningPending;
    private long morningDay = -1, answerUntil;
    private String greetWhy, answerWhy;
    /** The last real quarrel (runtime only): the peer and its expiry. A reload forgets it, like the rest of the greeting memory. */
    private static final int QUARREL_MEMORY = 2400;
    private UUID quarrelPeer;
    private long quarrelUntil;
    private boolean peerBlocked;
    private int answerDelay;
    /** Jealousy (runtime only): the stroked housemate this body means to crowd, and until when the urge lasts. */
    private static final int CROWD_URGE = 200, APOLOGY_EXPIRY = 1200;
    private UUID crowdPeer, instigated;
    private long crowdUntil;
    /** An apology the owner's verdict made this body owe the peer it quarrelled with, and when it sets out. */
    private UUID apologyPeer;
    private long apologyAt;
    public YukkuriSocial(YukkuriEntity entity) { this.entity = entity; }
    // ==== owner verdict and crowding ====
    /**
     * The owner strokes a housemate this body perceived ({@link OwnerAttention}). A pet that dreads the owner hangs back; an attached,
     * impulsive one that does not fear the stroked pet crowds in on it (it sets out from its next free tick); the rest wait.
     */
    void jealousOf(YukkuriEntity attended, Player owner) {
        if (attended == entity || task != Task.NONE || !availableForSocial() || Participation.distressed(entity)
                || !entity.childhood().canLearn() || entity.isPassenger()) return;
        var temperament = personality().temperament();
        double dread = SocialDisposition.ownerDread(entity, owner.getUUID());
        double wariness = SocialDisposition.wariness(entity, personality().relation(attended.getUUID()));
        String step = dread >= OwnerFear.REFUGE_DREAD ? "hang_back"
                : temperament.is(Gate.ATTACHED) && temperament.is(Gate.IMPULSIVE) && wariness < .5 ? "urge" : "wait";
        GameplayLog.event(entity, "jealous", "attended={} step={} attachment={} selfControl={} dread={}", attended.getUUID(), step,
                personality().attachment(), personality().selfControl(), dread);
        if (!step.equals("urge")) return;
        crowdPeer = attended.getUUID();
        crowdUntil = entity.level().getGameTime() + CROWD_URGE;
    }
    private YukkuriEntity crowdTarget() {
        if (crowdPeer == null) return null;
        if (crowdUntil <= entity.level().getGameTime()) return null;
        return entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(OwnerAttention.CLOSE + 2),
                peer -> peer.getUUID().equals(crowdPeer) && peerPresent(peer, true) && Senses.sight(entity, peer, null) == Sight.Line.CLEAR)
                .stream().findFirst().orElse(null);
    }
    /** The share of a full shove a jealous body puts into making itself room. */
    private static final double JEALOUS_SHOVE = .35;
    /** Contact at the stroked housemate: a cheek puff and, from a restless body, a shove; the puffed one answers by its own stats. */
    private void crowdContact(YukkuriEntity peer) {
        if (!peerPresent(peer, true)) { stop(); return; }
        greeted = true;
        boolean shove = personality().temperament().is(Gate.RESTLESS);
        Performances.play(entity, "anger.jealous_puff", Facts.of(shove ? "jealous_shove" : "jealous_puff"));
        String answer = Provocation.puffAt(entity, peer);
        if (shove) GroupInteractionGoal.shove(peer, entity, BodyAbility.shoveSpeed(entity, peer) * JEALOUS_SHOVE);
        quarrelled(entity, peer);
        instigated = peer.getUUID();
        GameplayLog.event(entity, "jealous", "attended={} step=puff answer={} shove={}", peer.getUUID(), answer, shove);
        stop();
    }
    /** The crowding walk ended without reaching the housemate (no stand to take, or the urge spent on the way): it sulks in view, never drops silently. */
    private void crowdGaveUp(String why) {
        Performances.play(entity, "sad.jealous_gave_up", Facts.of("jealous_gave_up"));
        GameplayLog.event(entity, "jealous", "attended={} step=gave_up why={} distance={}", target.getUUID(), why, entity.distanceTo(target));
    }
    /**
     * The owner's verdict on this body (a scold, a stroke or a kind word): a live quarrel this body started with a housemate is settled
     * by the owner's word, and it owes that peer an apology, set out sooner by self-control and friendliness. The crowded one, stroked
     * or scolded, owes nothing.
     */
    public void ownerVerdict(Player owner, String how) {
        var peerId = quarrelPeer;
        boolean started = peerId != null && peerId.equals(instigated);
        long now = entity.level().getGameTime();
        quarrelPeer = null;
        instigated = null;
        if (!started || quarrelUntil <= now || !entity.pet().ownedBy(owner.getUUID())
                || !(((ServerLevel) entity.level()).getEntity(peerId) instanceof YukkuriEntity peer) || !peer.pet().ownedBy(owner.getUUID())) return;
        var p = personality();
        double slow = (1 - Temperament.ramp(p.selfControl(), 20, 80)) * (1 - .5 * Temperament.ramp(p.friendliness(), 30, 70));
        int delay = 40 + (int) (160 * slow);
        apologyPeer = peerId;
        apologyAt = now + delay;
        GameplayLog.event(entity, "quarrel", "owner verdict={} peer={} delay={} selfControl={} friendliness={}", how, peerId, delay,
                p.selfControl(), p.friendliness());
    }
    /** An owed apology whose time has come and whose peer is in reach; it may start even in low spirits. */
    public boolean apologyDue() { return apologyPeer != null && task == Task.NONE && apologyTarget() != null; }
    private YukkuriEntity apologyTarget() {
        if (apologyPeer == null) return null;
        long now = entity.level().getGameTime();
        if (now >= apologyAt + APOLOGY_EXPIRY) return null;
        if (now < apologyAt) return null;
        return entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8),
                peer -> peer.getUUID().equals(apologyPeer) && peerPresent(peer, false) && entity.hasLineOfSight(peer))
                .stream().findFirst().orElse(null);
    }
    /** A real quarrel (food claim, a bout that ended badly, a peer driven off a home) leaves both bodies a record of each other. */
    public static void quarrelled(YukkuriEntity a, YukkuriEntity b) {
        a.social().rememberQuarrel(b);
        b.social().rememberQuarrel(a);
        a.independence().notedQuarrel(b);
        b.independence().notedQuarrel(a);
    }
    private void rememberQuarrel(YukkuriEntity peer) {
        quarrelPeer = peer.getUUID();
        instigated = null; // the jealous one that started this one is named right after (crowdContact)
        quarrelUntil = entity.level().getGameTime() + QUARREL_MEMORY;
        entity.drive().urgent();
        GameplayLog.event(entity, "social", "quarrel recorded peer={} until={}", peer.getUUID(), quarrelUntil);
    }
    public boolean remembersQuarrelWith(YukkuriEntity peer) {
        return peer.getUUID().equals(quarrelPeer) && entity.level().getGameTime() < quarrelUntil;
    }
    /** The warm one makes up: a recognised, reachable, not-feared peer of a live quarrel, still above the hostile line. */
    private YukkuriEntity quarrelToMend() {
        if (quarrelPeer == null || quarrelPeer.equals(instigated)) return null;
        if (quarrelUntil <= entity.level().getGameTime()) return null;
        if (!personality().temperament().is(Gate.WARM)) return null;
        var relations = YukkuriWorldData.get((ServerLevel) entity.level());
        return entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(10), peer -> peer.getUUID().equals(quarrelPeer)
                && visiblePeer(peer) && contactReady(peer) && entity.life().canRecognize(peer)
                && relations.affinity(entity.getUUID(), peer.getUUID()) > BondLevels.AFFINITY_RECONCILABLE
                && SocialDisposition.wariness(entity, relations.relation(entity.getUUID(), peer.getUUID())) < .5
                && !SettlementSociety.avoids(entity, peer)).stream().findFirst().orElse(null);
    }
    private YukkuriPersonality personality() { return entity.life().personality(); }
    public String activity() { return switch(task) { case NONE -> Behaviors.NONE; case PLAYER, TOOL, COWER -> Behaviors.PLAYER;
            case OWNER_RETURN -> Behaviors.SEEK_AFFECTION; case PEER -> Behaviors.PEER;
            case TOY -> Behaviors.TOY; case ACCESSORY -> Behaviors.ACCESSORY; case ANSWER -> Behaviors.PEER; case STUDY -> Behaviors.TEACH; }; }
    public boolean active() { return task != Task.NONE; }

    public boolean humanContact() { return task == Task.PLAYER || task == Task.OWNER_RETURN; }
    public boolean contactWith(Entity person) { return humanContact() && target == person; }
    public boolean welcoming(Entity person) { return task == Task.OWNER_RETURN && target == person; }
    /** The actual completed contact in the current social goal, without probing eligibility. */
    public UUID observedGreeting() {
        return (humanContact() || task == Task.PEER) && greeted && !retreat ? target.getUUID() : null;
    }
    @Override public String ownerId() { return task == Task.TOY ? "social:toy" : "social:accessory"; }
    public boolean ownsBodyInWater() { return task == Task.ACCESSORY && BodyAbility.swims(entity); }
    public int toyTouches() { return toyTouches; }
    public boolean playingWith(Entity toy) { return task == Task.TOY && target == toy; }
    public boolean beginPlay(RollingToyEntity toy) {
        if (!entity.childhood().canExercise() || entity.level().isClientSide || toy.level() != entity.level()
                || !toy.isAlive() || toy.toy().isEmpty() || toy.isInWaterOrBubble()
                || entity.distanceToSqr(toy) > 14 * 14 || !Senses.sees(entity, toy, Cue.Need.PLAY)
                || !PlayWant.bodyReady(entity, false, false) || PlayWant.tired(entity)
                || entity.dailyLife().active() || entity.playLife().active()) return false;
        stop();
        task = Task.TOY;
        target = toy;
        duration = 600 + personality().selfControl() * 2;
        elapsed = toyContact = toyTouches = toyPushWait = toyUnreachable = toyOutOfSight = 0;
        GameplayLog.limited(entity, "social", "toy.started", 1200, "toy session started toy={} item={} duration={}",
                toy.getUUID(), toy.toy().getItem(), duration);
        return true;
    }
    // ==== tick, save and talk ====
    public void tick() {
        entity.kindness().clock();
        long nowTick = entity.level().getGameTime();
        if (greetHailCaller != null && nowTick >= greetHailAt) {
            var caller = greetHailCaller;
            clearHail();
            if (entity.level().getPlayerByUUID(caller) instanceof Player player && player.isAlive() && !player.isSpectator()
                    && !entity.life().isSleeping()) {
                GreetingReflex.answerHail(entity, player);
            }
        }
        if (greetAfterKind != null && nowTick >= greetAfterAt) {
            var after = greetAfterKind;
            var caller = greetAfterCaller;
            clearGreetAfter();
            GreetingReflex.playAfter(entity, caller, after);
        }
        seenTools.removeIf(person -> person.level() != entity.level() || !person.isAlive()
                || Senses.sees(entity, person) && !holdingTool(person));
        if (entity.life().isSleeping()) wasSleeping = true;
        else if (wasSleeping) {
            wasSleeping = false;
            long day = entity.level().getDayTime() / 24000L;
            if (entity.level().isDay() && day != morningDay) { morningPending = true; morningDay = day; }
        }
        if (active() && (entity.isPanicking() || urgent() || entity.isCommandPlaying())) stop();
        if (entity.life().hasAccessory()) {
            // It has its hat back while on its way to look for it: the errand ends with the memory it walks by.
            if (hatLook != null) stop();
            ownHatAt = null;
        } else if (entity.tickCount % HAT_SCAN == 0) {
            var boat = entity.life().custody().boat();
            var hull = boat == null ? null : ((ServerLevel) entity.level()).getEntity(boat);
            var seen = hull != null && (entity.getVehicle() == hull || Senses.sees(entity, hull)) ? hull : ownHatInSight();
            if (seen != null) ownHatAt = seen.position();
        }
    }
    public void save(CompoundTag tag) {
        if (lastFoodRequest >= 0) tag.putFloat("LastFoodRequestNutrition", lastFoodRequest);
    }
    public void load(CompoundTag tag) {
        lastFoodRequest = tag.contains("LastFoodRequestNutrition") ? tag.getFloat("LastFoodRequestNutrition") : -1;
    }
    public void ate(float nutrition) {
        if (nutrition >= FED_NUTRITION) lastFoodRequest = -1;
        begs.fed(nutrition);
    }
    /** The one budget of silent begs (window looks, drooling at a hand that cannot be asked) in a hunger round. */
    public BegLatch begs() { return begs; }
    public void mealStarted() {
        if (humanContact()) stop();
    }
    public boolean busyForTalk() { return busyForTalk(false); }
    /** {@code waking}: the talk is a scold that has just woken it, so being asleep is no longer a reason to refuse. */
    public boolean busyForTalk(boolean waking) {
        return entity.isPanicking() || !waking && entity.life().isSleeping()
                || entity.life().hasUrgentNeed() || entity.life().mealTicks() > 0;
    }
    /** What a talk did: refused (the pet is busy), echoed (answered on screen inside its cooldown, no lasting change), or applied. */
    public enum Talked {
        REFUSED, ECHOED, APPLIED;
        public boolean answered() { return this != REFUSED; }
    }
    public Talked talk(Player player, boolean gentle) {
        if (entity.pet().ownedBy(player.getUUID())) entity.ownerAction();
        // A scolded child: its parent that is paying penance to this owner takes the scold as its verdict, whatever the child answers.
        if (!gentle) entity.pet().conscience().treatedBy(player, Penance.Verdict.PUNISHED, false);
        if (!gentle && entity.pet().conscience().judged(player, Penance.Verdict.PUNISHED, false)) {
            // Scolded while paying penance: the lesson lands as for any scold (damped on rapid repeats), and the penance
            // answers it, not the stranger retreat.
            float factor = personality().talk(player.getUUID(), false);
            if (factor <= 0) return Talked.ECHOED;
            entity.mind().feltScaled(EmotionEvent.COLD_TREATMENT, factor, player.getUUID(),
                    "owner_act:" + player.getUUID() + ":" + entity.level().getGameTime());
            entity.pet().contact(player.getUUID(), false);
            return Talked.APPLIED;
        }
        if (gentle && busyForTalk(entity.life().justWoken())) {
            Performances.play(entity, "fear.talk_busy", Facts.of("busy")); return Talked.REFUSED;
        }
        if (entity.dailyLife().active()) entity.dailyLife().stop();
        float factor = personality().talk(player.getUUID(), gentle);
        boolean applied = factor > 0;
        if(gentle&&applied)entity.dailyLife().comfort(Math.round(5 * factor));
        stop();
        // A pet that dreads its owner shrinks where it stands; on gentle touch, a torn or broken pet answers by its owner stance.
        double ownerDread = SocialDisposition.ownerDread(entity, player.getUUID());
        var ownerStance = entity.pet().ownedBy(player.getUUID()) ? SocialDisposition.ownerStance(entity, player.getUUID()) : null;
        double dread = gentle ? 0 : ownerDread;
        boolean cowers = dread >= OwnerFear.SHRINK_DREAD;
        entity.getLookControl().setLookAt(player, 30, 30);
        if (applied) {
            if (gentle) entity.mind().easeScaled(Math.abs(EmotionEvent.COMFORTED.delta()), factor, "warm", player.getUUID());
            else entity.mind().feltScaled(EmotionEvent.COLD_TREATMENT, factor, player.getUUID(),
                    "owner_act:" + player.getUUID() + ":" + entity.level().getGameTime());
        }
        if (cowers) {
            boolean plead = dread >= OwnerFear.PLEAD_DREAD;
            Performances.play(entity, "sad.scolded_cower", Facts.of("scolded").band(plead ? "plead" : "tremble").to(player));
            GameplayLog.event(entity, "social", "scold cower owner={} dread={} response={}", player.getUUID(), dread, plead ? "plead" : "tremble");
        } else if (gentle && ownerStance == OwnerFear.Stance.BROKEN) {
            entity.showReaction(YukkuriAction.COWER, "teary_frown", "gentle_owner_flinch", 45, FaceRules.Tier.MEDIUM, player);
            GameplayLog.event(entity, "social", "gentle owner={} dread={} torn={} stance=broken", player.getUUID(),
                    Math.round(ownerDread * 100) / 100.0, Math.round(SocialDisposition.ownerTorn(entity, player.getUUID()) * 100) / 100.0);
        } else if (gentle && ownerStance == OwnerFear.Stance.TORN) {
            entity.showReaction(YukkuriAction.SHY, "teary_smile", "gentle_owner_torn", 45, FaceRules.Tier.MEDIUM, player);
            GameplayLog.event(entity, "social", "gentle owner={} dread={} torn={} stance=torn", player.getUUID(),
                    Math.round(ownerDread * 100) / 100.0, Math.round(SocialDisposition.ownerTorn(entity, player.getUUID()) * 100) / 100.0);
        } else if (gentle || !entity.life().justWoken()) {
            if (gentle) Performances.play(entity, "joy.human_gentle", Facts.of("gentle").to(player));
            else Performances.play(entity, "fear.scolded_startle", Facts.of("scolded").to(player));
        }
        if (applied) ownerVerdict(player, gentle ? "kind_word" : "scold");
        else quarrelPeer = null;
        if (applied) entity.pet().contact(player.getUUID(), gentle);
        // An own pet's scold is the beat of its aftermath (each one in a row deeper, also inside the lesson's cooldown): its onset replaces the generic answer above.
        if (!gentle) entity.mind().feeling().disciplined(player, EmotionCourse.Discipline.SCOLD, EmotionCourse.Discipline.SCOLD.power);
        // The contact that plays the answer runs in SocialGoal, which low spirits (this scold's own aftermath or an earlier grief) or busy
        // domains keep from starting: answer in place without leaving a stale Task.COWER or Task.PLAYER behind.
        if (!entity.isPassenger() && !entity.mind().feeling().subdued()) {
            if (!gentle && !cowers) {
                entity.person().sentAway(player);
            } else if (socialReady(false)) {
                if (cowers) {
                    task = Task.COWER;
                    target = player;
                    duration = 60;
                } else {
                    startHuman(player, false);
                    duration = 60;
                }
            }
        }
        return applied ? Talked.APPLIED : Talked.ECHOED;
    }
    // ==== peer offers and replies ====
    public boolean peerTask() { return task == Task.PEER || task == Task.ANSWER; }

    private boolean peerPresent(YukkuriEntity peer, boolean allowRubbing) {
        if (peer == entity || peer.level() != entity.level() || attachedTo(peer)) return false;
        var s = Participation.snapshot(peer);
        boolean opOk = !s.operating() || allowRubbing && peer.operations().rubbing();
        return opOk && s.alive() && !s.removed() && s.awake() && !s.inert()
                && (!s.passenger() || Participation.sameHost(entity, peer))
                && !s.inWater() && !s.onFire() && !s.panicking()
                && !s.dying() && !s.sedated() && !s.nonYukkuri() && !s.reserved();
    }

    private boolean visiblePeer(YukkuriEntity peer) {
        return peerPresent(peer, false) && Senses.sight(entity, peer, null) == Sight.Line.CLEAR;
    }

    private Desire peerOffer(String kind, YukkuriEntity peer, double score) {
        return Desire.offer("social", kind, peer.getUUID(), score, entity.distanceTo(peer), Tier.ORDINARY,
                () -> List.of(entity.blockPosition(), peer.blockPosition(), personality().lastInteraction(peer.getUUID())),
                () -> "trust=" + personality().trust(peer.getUUID()));
    }

    /** A greeting between two is worth as much to the one that gives it as to the one that answers: only a stronger want ends it. */
    private double answerWant() { return 72 + .17 * personality().friendliness(); }

    /** The greeting is spoken, or the other has already turned to it. */
    private boolean greetedBack() {
        return greeting() || target instanceof YukkuriEntity peer && peer.social().task == Task.ANSWER && peer.social().target == entity;
    }

    /** No roll, peer writes, contact consumption or motion until this body's own executor wins. */
    public List<Desire> peerOffers() {
        if (peerTask()) {
            var held = entity.drive().held();
            if (!canContinue() || held == null) return List.of();
            return List.of(greetedBack() && held.desire().desire() < answerWant()
                    ? peerOffer(held.desire().intentId(), (YukkuriEntity) target, answerWant()) : held.desire());
        }
        if (active() || entity.dailyLife().active() || !entity.childhood().canLearn() || !availableForSocial() || entity.isPassenger()) return List.of();
        var offers = new ArrayList<Desire>();
        boolean calm = !Participation.distressed(entity);
        var apology = apologyTarget();
        if (apology != null && visiblePeer(apology)) offers.add(peerOffer("apology", apology, 78));
        var mend = calm ? quarrelToMend() : null;
        if (mend != null) offers.add(peerOffer("reconcile", mend, 50 + .25 * personality().friendliness()));
        var crowd = calm ? crowdTarget() : null;
        if (crowd != null) offers.add(peerOffer("crowd", crowd, 50 + .2 * personality().attachment()));
        boolean regular = calm && entity.life().nutrition() >= 40;
        var reunion = regular ? entity.moldExile().reunionPeer() : null;
        if (reunion != null && contactReady(reunion)) offers.add(peerOffer("reunion", reunion, 54));
        double peerScan = entity.family().singleAdult() ? io.github.longshou.mcyukkuri.family.PairingWish.GREET_SIGHT : 8;
        for (var peer : entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(peerScan), this::visiblePeer)) {
            double distSqr = entity.distanceToSqr(peer);
            boolean within8 = distSqr <= 64;
            boolean incoming = within8 && approachedBy(peer);
            if (incoming && freeToAnswer(peer)) {
                offers.add(peerOffer("answer", peer, answerWant()));
                continue;
            }
            var dislike = SocialDisposition.strayDislike(entity, peer, incoming);
            if (within8 && dislike.avoids() && !entity.outing().onEscortLead() && !entity.isLeashed() && entity.life().nutrition() >= 15
                    && entity.distanceTo(peer) < dislike.keepDistance() && contactReady(peer)) {
                offers.add(peerOffer("avoid_stray", peer, StrayDislike.avoidScore(dislike.distaste())));
            }
            if (!regular || !contactReady(peer) || remembersQuarrelWith(peer) || SettlementSociety.avoids(entity, peer)) continue;
            if (within8 && morningPending && distSqr <= 36 && Bonds.careKin(entity, peer)) {
                offers.add(peerOffer("morning", peer, 46));
            } else if (entity.life().socialWait() <= 0 && personality().trust(peer.getUUID()) >= 0
                    && (!Recognition.unrecognizedHatless(entity, peer) || entity.headwear().readyForHatlessContact(peer))) {
                double pairBonus = entity.family().singleGreetBonus(peer);
                if (distSqr <= 25 || pairBonus > 0) {
                    double greetScore = 10 + 20 * personality().companionshipProbability()
                            + .1 * personality().trust(peer.getUUID())
                            + pairBonus
                            - StrayDislike.greetPenalty(dislike.distaste());
                    if (greetScore > 0) offers.add(peerOffer("greet", peer, greetScore));
                }
            }
        }
        return offers;
    }

    public boolean beginPeer(Desire offer) {
        if (!(((ServerLevel) entity.level()).getEntity((UUID) offer.target()) instanceof YukkuriEntity peer)) return false;
        var why = offer.intentId();
        target = peer;
        peerBlocked = false;
        if (why.equals("answer")) {
            task = Task.ANSWER;
            elapsed = answerDelay = 0;
            greeted = false;
            duration = ANSWER_EXPIRY;
            answerUntil = entity.level().getGameTime() + ANSWER_EXPIRY;
            GameplayLog.limited(entity, "social", "noticed." + peer.getUUID(), 200, "approach noticed from={} distance={}",
                    peer.getUUID(), entity.distanceTo(peer));
            return true;
        }
        // One approach per incident. Spend it on the surviving tick even if contact is lost on the way.
        switch (why) {
            case "apology" -> {
                apologyPeer = null;
                contactWaits.remove(peer.getUUID());
                GameplayLog.event(entity, "quarrel", "apology to={} affinity={}", peer.getUUID(), personality().trust(peer.getUUID()));
            }
            case "crowd" -> {
                crowdPeer = null;
                GameplayLog.event(entity, "jealous", "attended={} step=approach distance={}", peer.getUUID(), entity.distanceTo(peer));
            }
            case "reconcile" -> {
                quarrelPeer = null;
                GameplayLog.event(entity, "social", "reconcile approach peer={} affinity={}", peer.getUUID(),
                        personality().trust(peer.getUUID()));
            }
            case "morning" -> morningPending = false;
            case "greet" -> entity.life().deferSocial(240 - personality().attachment());
            case "avoid_stray" -> {
                task = Task.PEER;
                duration = 120;
                elapsed = 0;
                greeted = false;
                retreat = true;
                greetWhy = "avoid_stray";
                protectContact(peer);
                return true;
            }
        }
        approachPeer(why.equals("greet") ? null : why);
        return true;
    }

    public Step stepPeer() {
        tickGoal();
        if (peerTask() && elapsed >= duration && !holdingPeerGreeting()) stop();
        return peerBlocked ? Step.FAILED : peerTask() ? Step.RUNNING : Step.DONE;
    }

    /** Read-only peek for Drive offer collection: whether human/tool/welcome/study/play social work has a live target now. */
    public boolean canOfferHuman() {
        if (peerTask() || entity.dailyLife().active()) return false;
        if (task != Task.NONE) return canContinue();
        if (!entity.childhood().canLearn() || !availableForSocial()) return false;
        if (hasToolNotice() || entity.pet().hasOwnerWelcome()) return true;
        boolean regular = entity.life().nutrition() >= 40;
        boolean canAsk = canRequestFood();
        if (!regular && !canAsk) return false;
        if (entity.pet().lessons().practicing(Ability.GREETING)) {
            var guest = PetStudy.visitor(entity);
            if (guest != null && contactReady(guest)) return true;
        }
        if (entity.life().socialWait() > 0) return false;
        if (entity.pet().lessons().canStudyExample()) return true;
        if (canAsk && hasHumanCandidate(true)) return true;
        if (!regular) return false;
        if (PlayWant.wants(entity) && hasVisibleToy()) return true;
        return (!canAsk || !entity.status().identity().free()) && hasHumanCandidate(false);
    }

    private boolean hasVisibleToy() {
        double sight = Math.min(14, Sight.range(personality().intelligence(), true));
        return !entity.level().getEntitiesOfClass(RollingToyEntity.class, entity.getBoundingBox().inflate(sight, 3, sight),
                t -> t.isAlive() && !t.toy().isEmpty() && !t.isInWaterOrBubble() && Senses.sees(entity, t, Cue.Need.PLAY)).isEmpty();
    }

    private boolean hasHumanCandidate(boolean ask) {
        return !entity.level().getEntitiesOfClass(LivingEntity.class, entity.getBoundingBox().inflate(6),
                person -> (person instanceof Player player && !player.isSpectator() || person instanceof HumanNpc)
                        && person.isAlive() && contactReady(person) && entity.hasLineOfSight(person)
                        && entity.distanceToSqr(person) <= 36
                        && personality().relation(person.getUUID()).closeness() >= 0 && !entity.person().shuns(person)
                        && !entity.danger().isHostile(person.getUUID())
                        && (ask || visitor(person) || !entity.person().knows(person.getUUID()))
                        && !(entity.person().knows(person.getUUID()) && entity.person().wariness() >= .5)
                        && (!ask || mayRequestFrom(person) && !LearnedFear.waryOf(entity, person))).isEmpty();
    }

    /** Pure priority-free strength for the human/social offer. */
    public static double humanWant(boolean contact, boolean welcome, boolean tool,
                                   double attached, double caring, double curious, double timid, float nutrition) {
        if (contact) return 66 + 10 * Math.clamp(attached, 0, 1) + 8 * Math.clamp(caring, 0, 1);
        if (welcome) return 62 + 16 * Math.clamp(attached, 0, 1) + 6 * Math.clamp(caring, 0, 1);
        if (tool) return 60 + 14 * Math.clamp(curious, 0, 1) + 10 * Math.clamp(timid, 0, 1);
        double hunger = Math.clamp((100 - nutrition) / 100.0, 0, 1);
        return 30 + 12 * Math.clamp(caring, 0, 1) + 10 * hunger;
    }

    public double humanOfferWant() {
        var t = personality().temperament();
        return humanWant(humanContact(), entity.pet().hasOwnerWelcome(), hasToolNotice(),
                t.attached(), t.caring(), t.curious(), t.timid(), entity.life().nutrition());
    }

    private boolean hasToolNotice() {
        if (entity.profile().houseBody() || entity.profile().dangerToYukkuri()
                || entity.settlement().society().slave() || entity.status().identity() == Identity.STOCK
                || entity.isPassenger() || entity.isLeashed()) return false;
        return !entity.level().getEntitiesOfClass(LivingEntity.class, entity.getBoundingBox().inflate(4),
                other -> (other instanceof Player || other instanceof HumanNpc) && holdingTool(other)
                        && !seenTools.contains(other) && entity.distanceToSqr(other) <= 16 && Senses.sees(entity, other)).isEmpty();
    }

    /** Pure priority-free strength for retrieving the body's own lost accessory or recalled hat, the stronger the nearer it lies: one a
     *  few steps away is taken up before a search or an errand, one across the meadow waits for them. */
    public static double accessoryWant(double attached, double cocky, float nutrition, boolean recalling, double distance) {
        double fed = Math.clamp((nutrition - 25) / 55.0, 0, 1), near = Math.max(0, 1 - distance / (ACCESSORY_REACH / 2));
        return (recalling ? 68 : 60) + 12 * attached + 8 * cocky + 8 * fed + 30 * near;
    }

    public double accessoryWant() {
        var t = personality().temperament();
        return accessoryWant(t.attached(), t.cocky(), entity.life().nutrition(), recallingOwnHat(),
                entity.position().distanceTo(task == Task.ACCESSORY && target != null ? target.position() : ownHatAt));
    }

    /** Read-only peek for Drive offer collection: whether it is free to go for its own lost accessory and knows where it lies. */
    public boolean canOfferAccessory() { return ownHatAt != null && freeForAccessory(); }

    private boolean freeForAccessory() {
        return task == Task.NONE && entity.tickCount >= accessoryRetry && !entity.life().hasAccessory() && !entity.life().accessoryCustodied()
                && entity.childhood().canLearn() && !entity.isPanicking() && !entity.life().isSleeping() && !entity.isPassenger()
                && !entity.life().hasUrgentNeedBesidesWet() && entity.life().mealTicks() == 0
                && (!entity.waterDistress().active() || entity.waterDistress().phase() == WaterDistress.Phase.RECOVER)
                && !entity.isCommandPlaying() && !entity.operations().active();
    }

    /** The nearest accessory of its own that it sees now, loose or set down on the water by a player; null when it sees none. */
    private Entity ownHatInSight() {
        return Stream.concat(looseHats().stream(), placedHats().stream()).min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }
    private List<ItemEntity> looseHats() {
        return entity.level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(ACCESSORY_REACH),
                item -> item.isAlive() && entity.distanceToSqr(item) < ACCESSORY_REACH * ACCESSORY_REACH
                        && AccessoryItem.matches(entity, item.getItem()) && AccessoryItem.isMine(entity, item.getItem()) && Senses.sees(entity, item));
    }
    private List<PlacedHatEntity> placedHats() {
        return entity.level().getEntitiesOfClass(PlacedHatEntity.class, entity.getBoundingBox().inflate(ACCESSORY_REACH),
                hat -> hat.recognisableBy(entity) && Senses.sees(entity, hat));
    }

    // ==== human goal ====
    public boolean canUse() {
        if (peerTask() || entity.dailyLife().active()) return false;
        if (task != Task.NONE) return canContinue();
        if (!entity.childhood().canLearn() || !availableForSocial()) return false;
        if (noticeTool()) return true;
        var returning = entity.pet().takeOwnerWelcome();
        if (returning != null) {
            returnClip = entity.pet().ownerWelcomeClip();
            startHuman(returning, false);
            task = Task.OWNER_RETURN;
            double distance = entity.distanceTo(returning);
            duration = welcomeTravelBudget(distance, returnClip.equals("joy_jump") ? ownerNuzzleReach() : HUMAN_CONTACT);
            GameplayLog.event(entity, "pet", "owner return approach owner={} clip={} distance={} budget={}",
                    returning.getUUID(), returnClip, distance, duration);
            GameplayLog.event(entity, "greet", "welcome owner={} kind={} dread={} torn={} attachment={} friendliness={}", returning.getUUID(),
                    returnClip.equals("joy_jump") ? "leap" : returnClip.equals("shy_torn") ? "torn" : returnClip,
                    Math.round(SocialDisposition.ownerDread(entity, returning.getUUID()) * 100) / 100.0,
                    Math.round(SocialDisposition.ownerTorn(entity, returning.getUUID()) * 100) / 100.0,
                    personality().attachment(), personality().friendliness());
            return true;
        }
        boolean regular = entity.life().nutrition() >= 40;
        boolean canAsk = canRequestFood();
        if (!regular && !canAsk) return false;
        if (entity.pet().lessons().practicing(Ability.GREETING)) {
            var guest = PetStudy.visitor(entity);
            if (guest != null && contactReady(guest)) {
                startHuman(guest, false);
                return true;
            }
        }
        if (entity.life().socialWait() > 0) return false;
        entity.life().deferSocial(240 - personality().attachment());
        exercise = entity.pet().lessons().studyExample();
        if (exercise != null) {
            task = Task.STUDY;
            duration = ClipMarkers.of("think").length();
            elapsed = 0;
            return true;
        }
        var level = entity.level();
        if (canAsk && findHuman(true)) return true;
        if (!regular) return false;
        if (PlayWant.wants(entity)) {
            double sight = Math.min(14, Sight.range(personality().intelligence(), true));
            var toy = level.getEntitiesOfClass(RollingToyEntity.class, entity.getBoundingBox().inflate(sight, 3, sight),
                    t -> t.isAlive() && !t.toy().isEmpty() && !t.isInWaterOrBubble() && Senses.sees(entity, t, Cue.Need.PLAY))
                    .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
            if (toy != null && beginPlay(toy)) return true;
        }
        return (!canAsk || !entity.status().identity().free()) && findHuman(false);
    }

    private record HumanCandidate(LivingEntity person, YukkuriWorldData.Relation relation) {}

    private boolean findHuman(boolean ask) {
        var candidates = entity.level().getEntitiesOfClass(LivingEntity.class, entity.getBoundingBox().inflate(6),
                        person -> (person instanceof Player player && !player.isSpectator() || person instanceof HumanNpc)
                                && person.isAlive() && contactReady(person) && entity.hasLineOfSight(person)
                                && entity.distanceToSqr(person) <= 36).stream()
                .map(person -> new HumanCandidate(person, personality().relation(person.getUUID())))
                .filter(candidate -> candidate.relation().closeness() >= 0 && !entity.person().shuns(candidate.person())
                        && !entity.danger().isHostile(candidate.person().getUUID())
                        // A stranger it has noticed has had its greeting from the meeting (social/PersonGoal).
                        && (ask || visitor(candidate.person()) || !entity.person().knows(candidate.person().getUUID()))
                        && !(entity.person().knows(candidate.person().getUUID()) && entity.person().wariness() >= .5)
                        && (!ask || mayRequestFrom(candidate.person())))
                .sorted(Comparator.comparing((HumanCandidate candidate) -> ask && offersFood(candidate.person())).reversed()
                        .thenComparing(Comparator.comparingInt((HumanCandidate candidate) -> candidate.relation().closeness()).reversed())
                        .thenComparingDouble(candidate -> entity.distanceToSqr(candidate.person())))
                .toList();
        for (var candidate : candidates) {
            if (tryHuman(candidate.person(), candidate.relation(), ask)) return true;
        }
        return false;
    }

    private boolean tryHuman(LivingEntity person, YukkuriWorldData.Relation relation, boolean ask) {
        if(ask&&LearnedFear.waryOf(entity,person))return false;
        if (!atHumanContact(person) && humanStand(person, HUMAN_CONTACT) == null) {
            GameplayLog.limited(entity, "social", "human_unreachable", 200,
                    "human contact blocked target={} reason=no_dry_stand", person.getUUID());
            return false;
        }
        startHuman(person, ask);
        return true;
    }

    // ==== human requests ====
    private void startHuman(LivingEntity person, boolean ask) {
        task = Task.PLAYER;
        target = person;
        elapsed = 0;
        duration = CONTACT_APPROACH;
        humanMayAsk = ask;
        humanRetreatRoll = entity.getRandom().nextDouble();
        protectContact(person);
    }

    /** The food approach already has this player in view. Release its movement only at a real social contact. */
    public boolean takeFoodApproach(Player player) {
        if (humanContact() && target == player) return true;
        if (active() || entity.distanceToSqr(player) > FOOD_HANDOFF * FOOD_HANDOFF || entity.life().socialWait() > 0
                || !availableForSocial() || !canRequestFood() || !contactReady(player) || !entity.hasLineOfSight(player)) return false;
        var relation = personality().relation(player.getUUID());
        return relation.closeness() >= 0 && tryHuman(player, relation, true);
    }

    private boolean canRequestFood() {
        float nutrition = entity.life().nutrition();
        return lastFoodRequest < 0 && nutrition >= ASK_NUTRITION_MIN && nutrition < ASK_NUTRITION_MAX
                && entity.status().identity() != Identity.STOCK && !entity.profile().houseBody()
                && !entity.profile().dangerToYukkuri() && !entity.settlement().society().slave()
                && entity.childhood().canLiveIndependently() && entity.life().canEat()
                && entity.component(YukkuriComponents.MOUTH).purpose() == null;
    }

    private boolean mayRequestFrom(LivingEntity person) {
        if (person instanceof HumanNpc resident && resident.attendingKiosk()) return resident.offersKioskFoodTo(entity);
        return entity.life().seeksOfferedFood(person) || entity.status().identity() == Identity.STRAY;
    }

    private boolean offersFood(LivingEntity person) {
        return entity.life().seeksOfferedFood(person) || person instanceof HumanNpc resident && resident.offersKioskFoodTo(entity);
    }

    private static boolean holdingTool(LivingEntity person) {
        return person.isAlive() && !person.isSpectator() && person.getMainHandItem().getItem() instanceof OperationToolItem;
    }

    private boolean noticeTool() {
        if (entity.profile().houseBody() || entity.profile().dangerToYukkuri()
                || entity.settlement().society().slave() || entity.status().identity() == Identity.STOCK
                || entity.isPassenger() || entity.isLeashed()) return false;
        var person = entity.level().getEntitiesOfClass(LivingEntity.class, entity.getBoundingBox().inflate(4),
                other -> (other instanceof Player || other instanceof HumanNpc) && holdingTool(other)
                        && !seenTools.contains(other) && entity.distanceToSqr(other) <= 16 && Senses.sees(entity, other))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
        if (person == null) return false;
        task = Task.TOOL;
        target = person;
        duration = ClipMarkers.of(YukkuriAction.BEG.id()).length();
        return true;
    }

    private void reactToTool(LivingEntity person) {
        seenTools.add(person);
        var contact = SocialDisposition.contact(entity, person);
        var thing = SocialDisposition.thingDisposition(entity, person, true);
        String tone = SocialDisposition.tone(entity, person, Disposition.Target.THING, true);
        var p = personality();
        double toolFear = entity.pet().ownedBy(person.getUUID())
                ? SocialDisposition.ownerDread(entity, person.getUUID()) * 100.0 : contact.fear();
        double appeal = SocialDisposition.confidence(contact.esteem()) * (1 - SocialDisposition.ramp(p.selfControl(), 35, 62))
                * (1 - SocialDisposition.ramp(toolFear, 30, 65));
        double caution = .30 * thing.guard() + .50 * SocialDisposition.ramp(toolFear, 15, 60)
                + .45 * (1 - SocialDisposition.ramp(p.boldness(), 25, 55));
        boolean plead = appeal > .25 + caution;
        var clip = plead ? YukkuriAction.BEG : YukkuriAction.SHY;
        if (!plead) humanEscapeStand = CoverSearch.escapeStand(entity, person, 4, Set.of());
        duration = ClipMarkers.of(clip.id()).length();
        if (plead) entity.showReaction(clip, "teary_smile", "tool_appease", clip.durationTicks(), FaceRules.Tier.MEDIUM, person);
        else Performances.play(entity, "fear.tool_seen", Facts.of("person_tool_in_hand").to(person).reason("tool_in_hand").phase("wary").tone(tone));
        GameplayLog.event(entity, "social", "tool response target={} tool={} choice={} tone={} appeal={} caution={} escape={}",
                person.getUUID(), ((OperationToolItem) person.getMainHandItem().getItem()).tool().id,
                plead ? "plead" : "withdraw", tone, appeal, caution, humanEscapeStand);
    }

    private boolean atHumanContact(Entity person) { return atContact(person, HUMAN_CONTACT); }

    private boolean atContact(Entity person, double reach) {
        return entity.distanceToSqr(person) <= reach * reach && EcologyMovement.supported(entity)
                && SurfaceApproach.supportedGround(entity, entity.position());
    }

    private Vec3 humanStand(Entity person, double reach) {
        return SurfaceApproach.beside(entity, person, Math.min(1.25, reach - .04), reach, reach);
    }
    /** Nothing of its own under way (needs, leisure, errands, events): it may take up a social goal now. */
    private boolean freeForSocial() {
        return entity.life().nutrition() >= 40 && availableForSocial();
    }
    private boolean socialReady(boolean requireEnergy) {
        var s = Participation.snapshot(entity);
        return s.physicalBase(s.aboard(), false, false) && !s.reserved() && !s.urgentNeed()
                && !entity.waterDistress().active() && entity.life().mealTicks() == 0
                && (!requireEnergy || entity.life().energy() >= 35)
                && !entity.groupInteraction().active() && !entity.playLife().active()
                && !entity.family().active() && !entity.habitat().active()
                && !entity.settlement().active() && !entity.settlement().duties().active()
                && !entity.forageTrip().outing() && !entity.independence().active();
    }
    private boolean availableForSocial() { return socialReady(true); }
    /** Retrieving the real accessory has headwear priority, independent of optional greetings and their cooldown. */
    public boolean retrievingAccessory() { return task == Task.ACCESSORY; }
    /** Out for its own hat (or surveying the way to it): rain a body keeps dry of is walked into for it ({@code WeatherReaction.keepDry}). */
    public boolean fetchingOwnHat() { return task == Task.ACCESSORY || surveyingOwnHat || recallingOwnHat(); }
    // ==== accessory ====
    /** It just knew its own placed hat on the water and is going for it (the aquatic reclaim runs it): a high errand that the grief
     *  of losing the hat does not hold the body from, for a bounded spell. */
    public boolean recallingOwnHat() {
        return recalled != null && entity.tickCount < recalledUntil && recalled.equals(entity.life().custody().boat()) && !entity.isPassenger();
    }

    public boolean startAccessory() {
        if (!canOfferAccessory()) return false;
        // Its own hat set down on the water by a player: seeing it, it knows it, and the ordinary reclaim of its set-down hat runs.
        for (var hat : placedHats()) if (hat.recognisedBy(entity)) {
            recalled = hat.getUUID();
            recalledUntil = entity.tickCount + RECALL;
            Performances.play(entity, "fear.hat_recalled", Facts.of(""));
            return false;
        }
        if (ownHatInSight() != null) return goForHat();
        // Out of its sight (its back is to it, a bank's edge hides it, it was called away): it goes back to where it lay and looks.
        var stand = SurfaceApproach.lookStand(entity, ownHatAt);
        var from = stand == null ? entity.position() : stand;
        hatLook = new IntentRunner(entity, new GoTo("look_for_hat", entity, from, entity.level().getGameTime() + ACCESSORY)
                .facing(SurfaceApproach.yaw(from, ownHatAt)).until(() -> ownHatInSight() != null), ownerId());
        hatLook.start();
        task = Task.ACCESSORY; duration = ACCESSORY; elapsed = 0;
        return true;
    }

    /** On its way back to where its hat lay: it goes for it as soon as it sees it, and puts it out of its mind when it looked there in vain. */
    private void lookForHat() {
        hatLook.tick();
        if (hatLook.active()) return;
        var result = hatLook.result();
        hatLook = null;
        GameplayLog.event(entity, "headwear", "looked for own accessory where it lay at={} result={}", GameplayLog.at(ownHatAt), result);
        if (result == IntentRunner.Result.DONE && goForHat()) return;
        if (result == IntentRunner.Result.EXHAUSTED) ownHatAt = null;
        // Seen but no way to it is a failure; its own placed hat in sight is not: the next start recognises it.
        accessoryFailed = result == IntentRunner.Result.DONE && placedHats().isEmpty();
        stop();
    }

    /** Picks the nearest loose hat of its own that it sees and has a way to; false when there is none. */
    private boolean goForHat() {
        // Its own hat lying loose, seen (a hat nobody lost is anyone's): a high errand, not blocked by rain it would keep dry of.
        surveyingOwnHat = true;
        try {
            target=looseHats().stream().filter(item->{
                boolean reachable=ContactGeometry.inMouthReach(entity,item)
                        ||!item.isInWater()&&!entity.isInWaterOrBubble()&&ItemContact.reachable(entity,item.position())!=null
                        ||SurfaceApproach.swimApproach(entity,item,Set.of())!=null;
                if (!reachable) {
                    int suppressed = GameplayLog.admit(entity, "headwear", "accessory_unreachable", 200);
                    if (suppressed >= 0) {
                        GameplayLog.limitedEvent(entity, "headwear", suppressed,
                            "loose accessory unreachable item={} at={} sight={} in_water={}",item.getUUID(),GameplayLog.at(item.position()),entity.hasLineOfSight(item),item.isInWater());
                        // it cannot get to its own hat: the give-up is seen
                        Performances.play(entity, "sad.accessory_unreachable", Facts.of("accessory_unreachable"));
                    }
                }
                return reachable;
            }).min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
        } finally { surveyingOwnHat = false; }
        if(target==null)return false;
        task=Task.ACCESSORY;duration=ACCESSORY;elapsed=0;triedStands.clear();
        GameplayLog.event(entity,"headwear","loose accessory retrieval started item={} at={}",target.getUUID(),GameplayLog.at(target.position()));
        return true;
    }
    /**
     * The walk to a person's side may go round a low obstacle (a newspaper stack, a counter) that hides them for a moment: only the
     * contact itself needs sight, and only the walk decides that it brings nothing nearer.
     */
    private boolean walkingUpToHuman() { return task == Task.PLAYER && !greeted; }
    /** What it came to say to the person is still on its way: it stays until that is said. */
    private boolean addressingHuman() { return task == Task.PLAYER && greeted && entity.hasDelayedLine(); }
    public boolean canContinue() {
        if (WildEvents.reserved(entity)) return false;
        if (task == Task.STUDY) return elapsed < duration && freeForSocial() && !entity.pet().busy();
        if (hatLook != null) return !entity.life().isSleeping() && !entity.isPanicking() && !urgent()
                && entity.life().mealTicks() == 0 && !entity.isCommandPlaying();
        if (task == Task.OWNER_RETURN) return entity.pet().canWelcomeOwner() && target.isAlive()
                && target.level() == entity.level() && entity.pet().nearReturningOwner((LivingEntity) target)
                && !(target instanceof Player player && player.isSpectator()) && !urgent();
        if (task == Task.TOY) {
            return target instanceof RollingToyEntity toy && toy.isAlive() && toy.level() == entity.level()
                    && !toy.toy().isEmpty() && !toy.isInWaterOrBubble()
                    && entity.distanceToSqr(toy) < 16 * 16
                    && (toyOutOfSight <= 20 || Senses.sees(entity, toy, Cue.Need.PLAY))
                    && PlayWant.bodyReady(entity, false, true) && !PlayWant.tired(entity)
                    && entity.mind().unease() < PlayWant.scareCeiling(entity)
                    && !entity.dailyLife().active() && !entity.playLife().active()
                    && (entity.motor().owner() == this && entity.motor().current() instanceof NudgeToy
                            || elapsed < duration && entity.dailyLife().boredom() > PlayWant.boredomFloor(entity));
        }
        return task != Task.NONE && target != null && target.isAlive() && target.level() == entity.level()
                && !attachedTo(target)
                && (!peerTask() || !(target instanceof YukkuriEntity peerTarget)
                        || peerPresent(peerTarget, "crowd".equals(greetWhy)))
                && (task == Task.ACCESSORY || walkingUpToHuman() || entity.hasLineOfSight(target)) && (peerTask() || !entity.dailyLife().active()) && !entity.life().isSleeping()
                && entity.distanceToSqr(target) < (task == Task.ACCESSORY ? ACCESSORY_REACH * ACCESSORY_REACH : peerTask() ? 100 : 64)
                && !entity.isPanicking() && !urgent()
                && entity.life().mealTicks() == 0 && !entity.isCommandPlaying()
                && (replyUntil > 0 ? entity.level().getGameTime() < replyUntil
                        : elapsed < duration || walkingUpToHuman() || addressingHuman() || holdingPeerGreeting())
                && (!humanContact() || !entity.isPassenger() && !entity.life().hasUrgentNeed() && !entity.operations().active()
                        && !entity.waterDistress().active() && !(target instanceof Player player && player.isSpectator()))
                && (task != Task.TOOL || holdingTool((LivingEntity) target) && availableForSocial())
                && (task != Task.ANSWER || answerOpen() && (greeted || approachedBy(target)));
    }
    // ==== tick goal ====
    public void tickGoal() {
        if (!canContinue()) {
            // a hat walk spent without reaching its hat is a failure, not an interruption
            if (task == Task.ACCESSORY && elapsed >= duration) accessoryFailed = true;
            stop();
            return;
        }
        if (hatLook != null) { lookForHat(); return; }
        // The visible tool chooses the contact even before landing. The reaction needs footing.
        if (task == Task.TOOL && !entity.onGround()) return;
        var phase = contactPhase();
        if (task == Task.OWNER_RETURN && !phase.canTick(elapsed, duration)) {
            Performances.play(entity, "sad.owner_return_gave_up", Facts.of(""));
            GameplayLog.event(entity, "pet", "owner return gave up pursuit owner={} phase={} travelTicks={}", target.getUUID(), phase, elapsed);
            stop();
            return;
        }
        elapsed = phase.elapsedAfterTick(elapsed);
        if (task == Task.TOOL) {
            entity.getLookControl().setLookAt(target, 30, 30);
            if (elapsed == 1) {
                SurfaceApproach.halt(entity);
                reactToTool((LivingEntity) target);
            } else if (humanEscapeStand != null && entity.onGround()) {
                var movement = SurfaceApproach.retreatResult(entity, humanEscapeStand, target, 1.1);
                if (movement == SurfaceApproach.Result.ARRIVED || movement == SurfaceApproach.Result.BLOCKED) stop();
            }
            return;
        }
        if (task == Task.STUDY) {
            EcologyMovement.halt(entity);
            if (elapsed == 1) Performances.play(entity, "fear.study_confused", Facts.of(""));
            if (elapsed >= duration) {
                var actual = PetStudy.counting(entity);
                if (exercise.equals(actual)) PetStudy.answer(entity, actual);
            }
            return;
        }
        if (!(entity.getNavigation() instanceof io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation gy && gy.yielding()))
            entity.getLookControl().setLookAt(target, 25, 25);
        if (task == Task.COWER) { EcologyMovement.halt(entity); return; }
        if (task == Task.ANSWER) {
            tickAnswer((YukkuriEntity) target);
            return;
        }
        if (task == Task.TOY && target instanceof RollingToyEntity toy) {
            tickToyPlay(toy);
            return;
        }
        if(task==Task.ACCESSORY&&target instanceof ItemEntity item){
            if(!AccessoryItem.matches(entity,item.getItem())){accessoryFailed=true;stop();return;}
            if(ItemContact.touches(entity,item)){
                itemTravel.stop();SurfaceApproach.stopWalking(entity);
                if(!item.hasPickUpDelay()&&ItemContact.take(entity,item,one->AccessoryItem.receive(entity,one,null))!=Take.WAITING)stop();
                return;
            }
            var motor=entity.motor();
            if(motor.owner()==this&&motor.current()!=null)return;
            if(!item.isInWater()&&!entity.isInWaterOrBubble()&&itemStand.by(entity,item.position())!=null){
                if(itemStand.come("fetch_hat",entity,item,1,itemTravel)==IntentRunner.Result.EXHAUSTED){
                    GameplayLog.limited(entity,"headwear","accessory_no_way",200,"loose accessory retrieval ended item={} reason=no_way",item.getUUID());
                    accessoryFailed=true;stop();
                }
                return;
            }
            // No dry way to it: a body that swims (by its ability) strikes out from the nearest bank stand; the stroke itself is one motor action.
            // A walk that ended short of its bank stand is not walked again: the next nearest stand is.
            if(hatWalk!=null&&!SurfaceApproach.arrived(entity,hatWalk.target()))triedStands.add(BlockPos.containing(hatWalk.target()));
            var move=SurfaceApproach.swimApproach(entity,item,triedStands);
            hatWalk=move instanceof Walk walk?walk:null;
            if(move instanceof StepIn)triedStands.add(entity.blockPosition().immutable());
            if(move==null||!motor.run(this,move)){
                GameplayLog.limited(entity,"headwear","accessory_no_way",200,"loose accessory retrieval ended item={} stands={} reason={}",
                        item.getUUID(),triedStands.size(),move==null?"no_way":"refused");
                accessoryFailed=true;stop();return;
            }
            return;
        }
        if (humanContact()) {
            tickHumanContact();
            return;
        }
        if (task == Task.PEER && retreat) {
            if ("avoid_stray".equals(greetWhy) && target instanceof YukkuriEntity peer) {
                tickAvoidStray(peer);
                return;
            }
            if (!greeted) {
                greeted = true;
                boolean afraid = personality().fear(target.getUUID()) > BondLevels.FEAR_AT_15;
                String tone = SocialDisposition.tone(entity, target);
                var facts = Facts.of(afraid ? "peer_retreat_fear" : "shy_stranger").to(target).reason("peer_stranger").phase("draw_back").tone(tone);
                if (afraid) entity.mind().felt(EmotionEvent.FRIGHTENED);
                if (afraid) Performances.play(entity, "fear.peer_retreat", facts);
                else Performances.play(entity, "fear.peer_retreat_shy", facts);
            }
            if (elapsed % 10 == 1) {
                var route = entity.status().reactions().threat().flight().retreatRoute(target.position(), 5);
                if (route != null) SurfaceApproach.startRetreat(entity, route, 1.1);
                else SurfaceApproach.halt(entity);
            }
            return;
        }
        if (cautious) {
            double distance = entity.distanceTo(target);
            int watchTicks = 20 + 100 - personality().boldness();
            if (distance + 1 < observedDistance && elapsed < watchTicks || personality().fear(target.getUUID()) >= 60 && distance < 1.5) {
                retreat = true; cautious = false; return;
            }
            if (elapsed < watchTicks) { EcologyMovement.halt(entity); return; }
        }
        if (holdingPeerGreeting()) {
            EcologyMovement.halt(entity);
            return;
        }
        // A crowding body needs no greeting stance: it walks up close and faces the one it crowds.
        if (!greeted && task == Task.PEER && !"crowd".equals(greetWhy) && target instanceof YukkuriEntity peer && !entity.isPassenger()) {
            var arrival = GreetingStance.approach(entity, peer, 1.0, 1.5);
            if (arrival == SurfaceApproach.Result.BLOCKED) {
                peerBlocked = true;
                Performances.play(entity, "fear.approach_blocked", Facts.of(""));
                stop();
            }
            if (arrival != SurfaceApproach.Result.ARRIVED) return;
            if (!turnToFace(peer)) return;
        } else if (entity.distanceToSqr(target) > 2.25) {
            // approach reports arrival, not path acceptance. A walking partner must keep its goal until contact,
            // the existing duration limit or a real interruption, rather than abort on the first moving tick.
            // Every tick: the shared approach's last step is a one-tick MoveControl input, so a throttled call crawls.
            if (EcologyMovement.approachResult(entity, target, 1.0) == SurfaceApproach.Result.BLOCKED) {
                if ("crowd".equals(greetWhy) && !greeted) crowdGaveUp("no_stand");
                else Performances.play(entity, "fear.approach_blocked", Facts.of(""));
                stop();
            }
            return;
        }
        EcologyMovement.halt(entity);
        if (!greeted && task == Task.PEER && "crowd".equals(greetWhy) && target instanceof YukkuriEntity peer) {
            if (!turnToFace(peer) && elapsed < duration - 30) return;
            crowdContact(peer);
            return;
        }
        if (!greeted) {
            greeted = true;
            if (task == Task.PEER && target instanceof YukkuriEntity peer) {
                if (entity.life().canRecognize(peer)) {
                    YukkuriWorldData relations = YukkuriWorldData.get((ServerLevel)entity.level());
                    var bond = relations.relation(entity.getUUID(), peer.getUUID());
                    double wariness = SocialDisposition.wariness(entity, bond);
                    // A warm body mending a quarrel, or the crowder owing an apology after its owner's word: either may be refused.
                    boolean reconcile = "reconcile".equals(greetWhy) || "apology".equals(greetWhy);
                    if (wariness >= .5 || !reconcile && bond.closeness() < BondLevels.AFFINITY_NEUTRAL) {
                        var p = personality();
                        boolean defiant = SocialDisposition.insistence(p, SocialDisposition.selfEsteem(entity), wariness, bond) >= .2;
                        entity.mind().felt(EmotionEvent.REJECTED);
                        Performances.play(entity, "sad.peer_greeting_refused",
                                Facts.of("").band(wariness >= .5 ? "wary" : defiant ? "defiant" : "plain"));
                        stop(); return;
                    }
                    String why = greetReason(peer, relations);
                    if (why != null) {
                        startGreeting(peer, why);
                        duration = elapsed + ANSWER_BASE + ANSWER_SPREAD + ANSWER_HOLD;
                        if (!reconcile) relations.relate(entity.getUUID(), peer.getUUID(), 2);
                    }
                    else if (!BadgeSocial.greeting(entity, peer)) {
                        // Kin and its leader it calls by what they are to it, any other by how well it knows them.
                        var kin = SpeciesLife.kinAddress(entity, peer);
                        String peerLine = kin != null ? SpeechAddress.kin(kin)
                                : bond.closeness() >= BondLevels.AFFINITY_CLOSE ? "known_peer"
                                : bond.closeness() < BondLevels.AFFINITY_ACQUAINTED ? "peer_stranger_greet" : "peer";
                        entity.showReaction(peerGreetingFace(peer), peerLine, FaceRules.Tier.SHORT);
                        relations.relate(entity.getUUID(), peer.getUUID(), 2);
                    }

                } else if (Recognition.junkCovered(peer)) {
                    Performances.play(entity, "neutral.junk_greeting", Facts.of("junk_greeting"));
                } else if (Recognition.unrecognizedHatless(entity, peer)) {
                    // Walked up to greet and found no accessory: not taken for a yukkuri, and despised for it (headwear.Contempt).
                    Contempt.react((ServerLevel) entity.level(), entity, peer);
                    stop(); return;
                } else { entity.mind().felt(EmotionEvent.REJECTED); Performances.play(entity, "fear.greet_unrecognized", Facts.of("unrecognized")); }
            } else if (task == Task.TOY) { entity.mind().felt(EmotionEvent.PLAYED); Performances.play(entity, "joy.toy_joy", Facts.of("toy")); }
        }
    }
    private boolean holdingPeerGreeting() {
        if (task == Task.ANSWER) return greeted && greeting();
        if (task != Task.PEER || !greeted || retreat || !(target instanceof YukkuriEntity peer)) return false;
        var answer = peer.social();
        return greeting() || answer.task == Task.ANSWER && answer.target == entity && answer.answerDelay > 0 && answer.answerOpen();
    }

    private boolean answerOpen() { return ContactPhase.answerOpen(entity.level().getGameTime(), answerUntil, greeting()); }

    private ContactPhase contactPhase() {
        return task == Task.OWNER_RETURN ? welcomePhase : ContactPhase.APPROACH;
    }

    private void tickAvoidStray(YukkuriEntity peer) {
        if (!peer.isAlive() || peer.isRemoved() || !visiblePeer(peer)) {
            stop();
            return;
        }
        var dislike = SocialDisposition.strayDislike(entity, peer, approachedBy(peer));
        if (!dislike.avoids() || entity.distanceTo(peer) >= dislike.keepDistance() + 0.35) {
            stop();
            return;
        }
        if (!greeted) {
            greeted = true;
            entity.getLookControl().setLookAt(peer, 30, 30);
            var bond = personality().relation(peer.getUUID());
            if (dislike.speaks() && entity.headwear().readyForHatlessContact(peer)) {
                entity.showReaction("sneer", "pet_stray_disgust", FaceRules.Tier.MEDIUM, peer);
                Contempt.recordStrayShun(entity, peer);
                if (bond.closeness() > -10) personality().relationshipChanged(peer.getUUID(), -1, 0);
            } else if (!dislike.speaks()) {
                entity.showAmbient("pursed", "", 40);
            }
            GameplayLog.event(entity, "social", "stray avoid target={} distaste={} style={} keep={} dirt={} closeness={}",
                    peer.getUUID(), Math.round(dislike.distaste() * 100) / 100.0, dislike.style().id(),
                    Math.round(dislike.keepDistance() * 100) / 100.0, peer.status().marks().dirt(), bond.closeness());
        }
        if (elapsed % 10 == 1) {
            var route = entity.status().reactions().threat().flight().retreatRoute(peer.position(), dislike.keepDistance() + 0.5);
            if (route != null) SurfaceApproach.startRetreat(entity, route, 1.0);
            else {
                SurfaceApproach.halt(entity);
                stop();
            }
        }
    }

    private void tickHumanContact() {
        var relation = personality().relation(target.getUUID());
        if(humanMayAsk&&LearnedFear.waryOf(entity,target)){
            if (entity.pet().ownedBy(target.getUUID()) && SocialDisposition.ownerStance(entity, target.getUUID()) == OwnerFear.Stance.TORN) {
                entity.showReaction(YukkuriAction.DROOP, "confused_small", "owner_welcome_torn", 40, FaceRules.Tier.SHORT, target);
            }
            stop();return;
        }
        double wariness = SocialDisposition.humanWariness(entity, target, relation);
        if (greeted) {
            if (task == Task.OWNER_RETURN) tickOwnerWelcome(wariness);
            else if (!atHumanContact(target) && !addressingHuman()) stop();
            return;
        }
        boolean shies = elapsed == 1 && !humanMayAsk && visitor(target) && entity.skills().attempt(Ability.GREETING) != Attempt.DONE;
        if (task != Task.OWNER_RETURN && (shies || wariness > .5 && humanRetreatRoll < SocialDisposition.ramp(wariness, .62, .80))) {
            if (visitor(target)) {
                entity.pet().lessons().performed(Ability.GREETING, false);
                receives(target, false);
            }
            var person = (LivingEntity) target;
            stop();
            entity.person().sentAway(person);
            return;
        }
        if (task == Task.OWNER_RETURN && "shy_torn".equals(returnClip)) {
            // Comes forward and stops short of contact; the travel budget ends an approach to an owner who keeps moving off.
            if (!approachHuman(TORN_STOP)) return;
            double tornDread = SocialDisposition.ownerDread(entity, target.getUUID());
            entity.showReaction(YukkuriAction.DROOP, "confused_small", "owner_welcome_torn", 50, FaceRules.Tier.MEDIUM, target);
            GameplayLog.event(entity, "pet", "owner return torn owner={} dread={} torn={} distance={}",
                    target.getUUID(), Math.round(tornDread * 100) / 100.0,
                    Math.round(SocialDisposition.ownerTorn(entity, target.getUUID()) * 100) / 100.0, entity.distanceTo(target));
            stop();
            return;
        }
        if (wariness > .50) {
            if (task == Task.OWNER_RETURN) hesitateAtOwner(wariness);
            else {
                receives(target, false);
                if (target instanceof LivingEntity person) entity.person().noteApproach(person, false);
                stop();
            }
            return;
        }
        if (!approachGreeting()) return;
        if (task == Task.OWNER_RETURN) {
            greeted = true;
            welcomePhase = ContactPhase.GREETING;
            greetingBody(returnClip);
            Performances.play(entity, "joy.owner_welcome",
                    Facts.of(returnClip.equals("joy_jump") ? "owner_welcome_leap" : "owner_welcome_calm").to(target));
            entity.pet().ownerWelcomed(target.getUUID(), returnClip);
            GameplayLog.event(entity, "pet", "owner return greeted owner={} clip={} distance={}",
                    target.getUUID(), returnClip, entity.distanceTo(target));
            return;
        }
        if (humanMayAsk && canRequestFood() && mayRequestFrom((LivingEntity) target)) {
            // It ends its own sentence first; what the others say it does not wait for.
            if (entity.speaking()) {
                EcologyMovement.halt(entity);
                return;
            }
            greeted = true;
            askForFood(wariness, relation);
            return;
        }
        greeted = true;
        // However long the walk up took, the greeting itself is seen out.
        duration = Math.max(duration, elapsed + 40);
        boolean keeper = entity.status().identity().companion() && entity.pet().ownedBy(target.getUUID());
        if (keeper && target instanceof Player && entity.pet().lessons().studyWithOwner()) return;
        String line = keeper ? "caregiver" : relation.closeness() >= BondLevels.TRUST_AT_20 ? "person_known_near" : "person_stranger_near";
        boolean visitor = visitor(target);
        String tone = SocialDisposition.tone(entity, target);
        String reason = keeper || relation.closeness() >= BondLevels.TRUST_AT_20 ? "known_near" : "stranger_near";
        boolean bow = visitor || SocialDisposition.group(entity) == Disposition.Group.OWNED && "polite".equals(tone);
        greetingBody(bow ? "bow" : "greet");
        var greetFacts = Facts.of(line).to(target).reason(reason).phase("approached").tone(tone);
        if (wariness >= .32) Performances.play(entity, "fear.human_greeting_wary", greetFacts);
        else Performances.play(entity, "joy.human_greeting", greetFacts);
        if (visitor) entity.pet().lessons().performed(Ability.GREETING, true);
        receives(target, !"insolent".equals(tone));
        GameplayLog.limited(entity, "social", "human_greeting", 200, "human greeting identity={} player={} line={} tone={} wariness={}", () -> new Object[]{
                    entity.status().identity().id(), target.getUUID(), line, tone, wariness});
    }

    private void tickOwnerWelcome(double wariness) {
        if (welcomePhase != ContactPhase.CLOSE && !atHumanContact(target)) { stop(); return; }
        if (wariness > .50) { hesitateAtOwner(wariness); return; }
        if (welcomePhase == ContactPhase.NUZZLE && !ContactGeometry.inMouthReach(entity, target)) { stop(); return; }
        if (greeting()) return;
        if (welcomePhase == ContactPhase.NUZZLE) {
            GameplayLog.event(entity, "pet", "owner return nuzzle completed owner={} distance={}",
                    target.getUUID(), entity.distanceTo(target));
            stop();
            return;
        }
        if (welcomePhase == ContactPhase.GREETING) {
            if (!returnClip.equals("joy_jump")) { stop(); return; }
            welcomePhase = ContactPhase.CLOSE;
            elapsed = welcomePhase.elapsedAfterTick(0);
            duration = welcomeTravelBudget(entity.distanceTo(target), ownerNuzzleReach());
            GameplayLog.event(entity, "pet", "owner return closing owner={} distance={}", target.getUUID(), entity.distanceTo(target));
        }
        double reach = ownerNuzzleReach();
        if (!approachHuman(reach)) return;
        welcomePhase = ContactPhase.NUZZLE;
        greetingBody("nuzzle");
        GameplayLog.event(entity, "pet", "owner return nuzzle owner={} distance={} reach={}",
                target.getUUID(), entity.distanceTo(target), reach);
    }

    private boolean approachGreeting() {
        if (!"joy_jump".equals(returnClip)) return approachHuman(HUMAN_CONTACT);
        // Follow to rubbing distance if the owner is passing through. Start the stationary clip once they can stay in reach.
        double ownerStep = Math.hypot(target.getX() - target.xo, target.getZ() - target.zo);
        double greetingReach = HUMAN_CONTACT - ownerStep * ClipMarkers.of(returnClip).length();
        return approachHuman(Math.max(ownerNuzzleReach(), greetingReach)) && entity.distanceTo(target) <= greetingReach;
    }

    private double ownerNuzzleReach() { return (entity.getBbWidth() + target.getBbWidth()) * .5 + .10; }

    private int welcomeTravelBudget(double distance, double reach) {
        double walk = BodyAbility.of(entity).walkSpeed() * BodyAbility.carrying(entity);
        return CONTACT_APPROACH + ContactPhase.walkTicks(distance, reach, walk);
    }

    private void hesitateAtOwner(double wariness) {
        Performances.play(entity, "sad.owner_hesitation", Facts.of(PetLife.declinedWelcome(SocialDisposition.ownerDread(entity, target.getUUID()))));
        GameplayLog.event(entity, "pet", "owner return hesitation owner={} wariness={}", target.getUUID(), wariness);
        stop();
    }

    private boolean approachHuman(double reach) {
        if (atContact(target, reach)) {
            EcologyMovement.halt(entity);
            return faceContact(target);
        }
        Vec3 stand = humanStand(target, reach);
        if (stand == null || SurfaceApproach.walkResult(entity, stand, target, 1) == SurfaceApproach.Result.BLOCKED) {
            GameplayLog.limited(entity, "social", "human_route_ended", 200,
                    "human contact blocked target={} reason={}", target.getUUID(), stand == null ? "no_dry_stand" : "route_blocked");
            stop();
        }
        return false;
    }

    private boolean faceContact(Entity person) {
        float yaw = SurfaceApproach.yaw(entity.position(), person.position());
        if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) <= Face.FACE_ARRIVED) return true;
        if (!(entity.motor().current() instanceof Face)) entity.motor().run(this, new Face(yaw));
        return false;
    }

    private void askForFood(double wariness, YukkuriWorldData.Relation relation) {
        double esteem = SocialDisposition.selfEsteem(entity);
        double chance = SocialDisposition.demandProbability(personality(), esteem, wariness, relation, entity.life().nutrition());
        // A kept pet asks its own keeper in the pet's words (ask_food); the stranger-facing demand and "Mr. Human" are for everyone else.
        boolean keeper = entity.pet().ownedBy(target.getUUID());
        boolean demand = !keeper && entity.getRandom().nextDouble() < chance;
        String line = keeper ? "ask_food" : demand ? "human_food_demand" : "human_food_ask";
        String tone = SocialDisposition.tone(entity, target);
        // One that fears the person and likes people all the same begs with a smile it has to put on.
        boolean fawns = !demand && !keeper && wariness > .3 && personality().friendliness() >= 50;
        Performances.play(entity, "sad.beg_food", Facts.of("").to(target)
                .band(demand ? "demand" : !fawns ? "ask" : personality().selfControl() >= 50 ? "fawn_stiff" : "fawn_aside")
                .reason("food_in_hand").phase("approached").tone(tone));
        if (entity.subspecies().congenital() != SubspeciesLife.Congenital.NORMAL) {
            GameplayLog.limited(entity, "social", "food_request_unsaid", 200, "human food request unvoiced target={}", target.getUUID());
            stop();
            return;
        }
        final Entity asked = target;
        final float askedNutrition = entity.life().nutrition();
        // Wait up to 11s in the speech queue so neighbours' greetings do not drop the food request on the gap.
        duration = Math.max(duration, elapsed + 220);
        entity.speakCueQueued(line, null, 220, asked, () -> {
            if (!contactWith(asked)) return;
            lastFoodRequest = askedNutrition;
            foodDemand = demand;
            // Allow three to six seconds to respond after the actual line, with more patience at higher self-control.
            replyUntil = entity.speechEnd() + 60 + Math.round(.60 * personality().selfControl());
            GameplayLog.event(entity, "social", "human food request target={} nutrition={} esteem={} wariness={} chance={} line={} replyUntil={}",
                    asked.getUUID(), lastFoodRequest, esteem, wariness, chance, line, replyUntil);
        });
    }

    public boolean foodRequestTo(Entity person) {
        return contactWith(person) && replyUntil > entity.level().getGameTime()
                && canContinue() && atHumanContact(person);
    }

    public boolean demandingFoodFrom(Entity person) { return foodDemand && foodRequestTo(person); }
    public boolean canDismissFoodRequest(Player player) { return foodRequestTo(player); }

    public boolean dismissFoodRequest(Player player) {
        if (!canDismissFoodRequest(player)) return false;
        var relations = YukkuriWorldData.get((ServerLevel) entity.level());
        var before = personality().relation(player.getUUID());
        var after = relations.interact(entity.getUUID(), player.getUUID(), -4, 8);
        stop();
        entity.person().sentAway(player);
        GameplayLog.event(entity, "social", "human food dismissed target={} closeness={}->{} fear={}->{}",
                player.getUUID(), before.closeness(), after.closeness(), before.fear(), after.fear());
        return true;
    }

    // ==== greetings ====
    /** Why this arrival is a greeting, or null: a first meeting, a return after a real separation, or the first morning contact of a kin. */
    private String greetReason(YukkuriEntity peer, YukkuriWorldData relations) {
        String reason = greetingDue(peer, relations);
        noteContact(peer);
        greetWhy = reason;
        return reason;
    }
    private String greetingDue(YukkuriEntity peer, YukkuriWorldData relations) {
        long now = entity.level().getGameTime();
        Long last = lastContact.get(peer.getUUID());
        if ("reconcile".equals(greetWhy) || "apology".equals(greetWhy)) return greetWhy;
        if ("morning".equals(greetWhy)) return last == null || last / 24000L != now / 24000L ? greetWhy : null;
        // Family is never a stranger: kin met with no contact remembered greet as a reunion.
        if (last == null) return Bonds.careKin(entity, peer) || relations.affinity(entity.getUUID(), peer.getUUID()) >= BondLevels.AFFINITY_ACQUAINTED
                ? "reunion" : "first_meet";
        return now - last >= REUNION_GAP ? "reunion" : null;
    }
    /** A real contact with this peer (a nuzzle, a mating): meeting it again soon after is no reunion. */
    public void noteContact(YukkuriEntity peer) {
        if (lastContact.size() >= 64 && !lastContact.containsKey(peer.getUUID())) lastContact.remove(lastContact.keySet().iterator().next());
        lastContact.put(peer.getUUID(), entity.level().getGameTime());
    }
    /** Read why a nuzzle should open with a greeting. The session records contact after reaching its stand. */
    public String greetingDue(YukkuriEntity peer) {
        return greetingDue(peer, YukkuriWorldData.get((ServerLevel) entity.level()));
    }
    public void startGreeting(YukkuriEntity peer, String why) {
        greetingBody("greet");
        String line = "apology".equals(why) ? "quarrel_apology" : "first_meet".equals(why) ? "peer_stranger_greet" : "hello";
        entity.showReaction("apology".equals(why) ? "side_teary" : peerGreetingFace(peer), line, FaceRules.Tier.SHORT);
        logGreet(peer, why);
    }
    private String peerGreetingFace(YukkuriEntity peer) {
        var p = personality();
        var bond = p.relation(peer.getUUID());
        var answer = SocialDisposition.disposition(entity, peer, bond, Disposition.Target.PEER, false);
        double wary = SocialDisposition.peerWariness(entity, peer, bond);
        if (wary >= .4) return "teary";
        double esteem = SocialDisposition.selfEsteem(entity);
        if (!Bonds.careOrMate(entity, peer)
                && (answer.insolence() >= .38 || SocialDisposition.insistence(p, esteem, wary, bond) >= .52)) return "smug";
        return SocialDisposition.confidence(esteem) >= .55 || bond.closeness() >= BondLevels.AFFINITY_CLOSE
                || Bonds.careKin(entity, peer) ? "happy" : "closed_smile";
    }
    public void answerGreeting(YukkuriEntity peer, String clip, String why) {
        entity.getLookControl().setLookAt(peer, 30, 30);
        if ("apology".equals(why)) {
            greetingBody(clip);
            entity.showReaction(peerGreetingFace(peer), "quarrel_apology_answered", FaceRules.Tier.SHORT);
        } else {
            GreetingReflex.answerPeer(entity, peer, why);
        }
        noteContact(peer);
        GameplayLog.limited(entity, "social", "answer." + peer.getUUID(), 200,
                "greet answer from={} to={} why={} answer={}", entity.getUUID(), peer.getUUID(), why, clip);
        entity.settlement().society().welcome(peer);
    }
    private void logGreet(YukkuriEntity other, String why) {
        int suppressed = GameplayLog.admit(entity, "social", "greet." + other.getUUID(), 200);
        if (suppressed < 0) return;
        double gap = entity.position().subtract(other.position()).horizontalDistance();
        GameplayLog.limitedEvent(entity, "social", suppressed,
                "greet from={} to={} why={} spacing={} minimum={}", entity.getUUID(), other.getUUID(), why,
                Math.round(gap * 1000) / 1000.0, Math.round(GreetingStance.visualDistance(entity, other) * 1000) / 1000.0);
    }
    private void approachPeer(String why) {
        task = Task.PEER; duration = CONTACT_APPROACH; elapsed = 0; greeted = false; greetWhy = why;
        choosePeerApproach(target);
    }
    /**
     * One motor turn of the whole body toward the peer it answers: the look control only tilts the head, so a reply from a body
     * still facing away is delivered with its back to the greeter. Requested once per missing facing, at the ability's turn rate.
     */
    private boolean turnToFace(YukkuriEntity peer) {
        float yaw = SurfaceApproach.yaw(entity.position(), peer.position());
        if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) <= Face.FACE_ARRIVED) return true;
        if (entity.motor().current() instanceof Face) return false;
        GameplayLog.limited(entity, "social", "answer_face." + peer.getUUID(), ANSWER_EXPIRY,
                "answer face turn to={} yaw={} bodyYaw={}", () -> new Object[]{peer.getUUID(), Math.round(yaw * 10) / 10.0,
                Math.round(entity.yBodyRot * 10) / 10.0});
        entity.motor().run(this, new Face(yaw));
        return false;
    }
    /** Only a visible approach or greeting actually directed here is an invitation. */
    private boolean approachedBy(Entity other) {
        if (!(other instanceof YukkuriEntity peer) || !visiblePeer(peer)) return false;
        var sender = peer.social();
        return sender.task == Task.PEER && sender.target == entity && !sender.retreat && !"crowd".equals(sender.greetWhy)
                && (!sender.greeted || sender.greetWhy != null && sender.greeting()
                        && lastContact.getOrDefault(peer.getUUID(), Long.MIN_VALUE) < sender.greetStart());
    }
    private boolean answers(YukkuriEntity peer) { return approachedBy(peer) && freeToAnswer(peer); }
    /** Whether someone it sees is walking up to greet it and it is free to stop for that one. */
    public boolean greetingComes() {
        return !active() && availableForSocial() && !entity.level().getEntitiesOfClass(YukkuriEntity.class,
                entity.getBoundingBox().inflate(8), peer -> peer.social().target == entity && answers(peer)).isEmpty();
    }
    private boolean freeToAnswer(YukkuriEntity from) {
        var s = Participation.snapshot(entity);
        return !entity.level().isClientSide && s.physicalBase(false, false, false) && !s.reserved()
                && !s.laboring() && !s.urgentNeed() && !s.grieving() && !s.subdued() && !s.frightened()
                && entity.life().mealTicks() == 0 && !entity.groupInteraction().active()
                && !entity.playLife().active() && !attachedTo(from) && entity.hasLineOfSight(from);
    }
    /** A receiver owns its watch, timing, recognition and answer. The sender can walk away before contact. */
    private void tickAnswer(YukkuriEntity peer) {
        // Greeted while it was walking, it may have come to rest too close for the two bows: it makes room first.
        if (greeted && !GreetingStance.clear(entity, entity.position(), peer)) {
            if (GreetingStance.approach(entity, peer, 1.0, 1.5) == SurfaceApproach.Result.BLOCKED) stop();
            return;
        }
        SurfaceApproach.halt(entity);
        boolean facing = turnToFace(peer);
        if (!greeted) {
            var sender = peer.social();
            if (!sender.greeted || !sender.greeting() || sender.greetWhy == null) return;
            greeted = true;
            answerWhy = sender.greetWhy;
            answerDelay = elapsed + ANSWER_BASE + entity.getRandom().nextInt(ANSWER_SPREAD);
            duration = answerDelay + ANSWER_HOLD;
            answerUntil = entity.level().getGameTime() + ANSWER_EXPIRY;
        }
        if (answerDelay == 0 || elapsed < answerDelay || !facing) return;
        if (!freeToAnswer(peer) || !peer.social().peerTask() || peer.social().target != entity
                || !GreetingStance.inReach(entity, peer, 1.5)) { stop(); return; }
        answerDelay = 0;
        if (Recognition.unrecognizedHatless(entity, peer)) {
            Contempt.react((ServerLevel) entity.level(), entity, peer);
            return;
        }
        var relations = YukkuriWorldData.get((ServerLevel)entity.level());
        int affinity = relations.affinity(entity.getUUID(), peer.getUUID());
        boolean reconcile = "reconcile".equals(answerWhy) || "apology".equals(answerWhy);
        if (reconcile) {
            boolean accepted = entity.life().canRecognize(peer) && affinity >= BondLevels.AFFINITY_DISLIKED;
            GameplayLog.event(entity, "social", "reconcile answered peer={} accepted={} peerAffinity={}", peer.getUUID(), accepted, affinity);
            if (peer.getUUID().equals(quarrelPeer)) quarrelPeer = null;
            if (!accepted) {
                Performances.play(entity, "neutral.reconcile_unmade", Facts.of("reconcile_refuse"));
                return;
            }
            relations.relate(peer.getUUID(), entity.getUUID(), 2);
        }
        answerGreeting(peer, "greet", answerWhy);
        if (reconcile || entity.life().canRecognize(peer) && affinity >= BondLevels.AFFINITY_NEUTRAL)
            relations.relate(entity.getUUID(), peer.getUUID(), 1);
    }
    private boolean urgent() {
        return entity.life().nutrition() < 15 || entity.life().energy() < 15 || entity.inHostileWater()&&!ownsBodyInWater()
                || entity.isOnFire() || entity.mind().nonYukkuri();
    }
    private boolean contactReady(Entity other) {
        var wait = contactWaits.get(other.getUUID());
        return !attachedTo(other) && (wait == null || entity.tickCount >= wait.until()
                || personality().lastInteraction(other.getUUID()) != wait.lastInteraction());
    }
    /** Turning toward one's rider or carrier turns the contact target along with the body. */
    private boolean attachedTo(Entity other) {
        return other.getVehicle() == entity || entity.getVehicle() == other;
    }
    private void protectContact(Entity other) {
        if (protectedContact != null) personality().releaseRelation(protectedContact);
        protectedContact = other.getUUID(); personality().protectRelation(protectedContact);
    }
    private void choosePeerApproach(Entity other) {
        protectContact(other);
        var bond = personality().relation(other.getUUID());
        double wariness = other instanceof YukkuriEntity peer
                ? SocialDisposition.peerWariness(entity, peer, bond)
                : SocialDisposition.wariness(entity, bond);
        cautious = bond.closeness() > 0 && wariness >= .4;
        retreat = bond.closeness() <= 0 && wariness >= .62;
        observedDistance = entity.distanceTo(other);
    }
    private boolean visitor(Entity other) {
        return (other instanceof Player || other instanceof HumanNpc) && entity.pet().isPet() && !entity.pet().ownedBy(other.getUUID());
    }
    // ==== rolling toy play ====
    private void tickToyPlay(RollingToyEntity toy) {
        if (Senses.sees(entity, toy, Cue.Need.PLAY)) toyOutOfSight = 0;
        else toyOutOfSight++;
        if (entity.motor().owner() == this && entity.motor().current() instanceof NudgeToy) return;
        if (toyPushWait > 0) toyPushWait--;
        double dist = entity.position().subtract(toy.position()).horizontalDistance();
        double dy = Math.abs(entity.getY() - toy.getY());
        double touchReach = (entity.getBbWidth() + toy.getBbWidth()) * .5 + .22;
        if (dist <= touchReach && dy < .7 && entity.onGround()) {
            toyContact++;
            toyUnreachable = 0;
            if (toyPushWait <= 0 && !toy.isMovingAwayFast(entity)) {
                if (chooseToyPushDirection(toy) == null
                        || !entity.motor().run(this, new NudgeToy(toy, () -> applyToyPush(toy)))) stop();
            } else {
                SurfaceApproach.halt(entity);
            }
            return;
        }
        if (toyPushWait > 0) {
            SurfaceApproach.halt(entity);
            return;
        }
        Vec3 dest = SurfaceApproach.floor(entity, toy.position());
        if (dest == null) {
            double beside = (entity.getBbWidth() + toy.getBbWidth()) * .5 + .08;
            dest = SurfaceApproach.beside(entity, toy.position(), beside, at -> true);
            if (dest == null) dest = SurfaceApproach.beside(entity, toy.position(), beside + .14, at -> true);
        }
        if (dest == null) {
            if (++toyUnreachable >= 20) stop();
            else SurfaceApproach.halt(entity);
            return;
        }
        double pace = toy.isRolling() && !BodyAbility.cannotSpring(entity) ? 1.15 : 1.0;
        if (SurfaceApproach.walkResult(entity, dest, null, pace) == SurfaceApproach.Result.BLOCKED) {
            if (++toyUnreachable >= 20) stop();
        } else {
            toyUnreachable = 0;
        }
    }

    private boolean applyToyPush(RollingToyEntity toy) {
        if (!toy.isAlive() || toy.level() != entity.level() || toy.isInWaterOrBubble()) return false;
        Vec3 dir = chooseToyPushDirection(toy);
        if (dir == null || !entity.life().spendEnergy(1)) return false;
        double speed = RollingToyPhysics.yukkuriPushSpeed(
                BodyAbility.of(entity).walkSpeed(), entity.species().traits().might(),
                entity.growthScale() * entity.getScale(), toy.kind());
        toy.push(entity, "yukkuri", dir, speed);
        toyTouches++;
        toyPushWait = 6;
        entity.dailyLife().entertained(4);
        entity.mind().felt(EmotionEvent.PLAYED);
        Performances.play(entity, "joy.play_together", Facts.of(toyTouches == 1 ? "toy" : ""));
        return true;
    }

    /** Picks a clear dry direction for the ball: straight away when open, otherwise the clearest lane away from walls and own body. */
    private Vec3 chooseToyPushDirection(RollingToyEntity toy) {
        if (Senses.sight(entity, toy, Cue.Need.PLAY) != Sight.Line.CLEAR) return null;
        Vec3 away = toy.position().subtract(entity.position()).multiply(1, 0, 1);
        away = away.lengthSqr() < 1e-4 ? Vec3.directionFromRotation(0, entity.yBodyRot) : away.normalize();
        if (toyRunwayClear(toy, away) >= 1.4) return away;
        int sign = (entity.tickCount & 1) == 0 ? 1 : -1;
        double[] angles = { 0, 35 * sign, -35 * sign, 70 * sign, -70 * sign, 95 * sign, -95 * sign,
                120 * sign, -120 * sign, 145 * sign, -145 * sign };
        Vec3 best = null;
        double bestClear = 0;
        for (double deg : angles) {
            double rad = Math.toRadians(deg);
            double c = Math.cos(rad), s = Math.sin(rad);
            Vec3 candidate = new Vec3(away.x * c - away.z * s, 0, away.x * s + away.z * c);
            double clear = toyRunwayClear(toy, candidate);
            if (clear > bestClear) {
                bestClear = clear;
                best = candidate;
            }
        }
        return bestClear >= .30 ? best : null;
    }

    private double toyRunwayClear(RollingToyEntity toy, Vec3 dir) {
        var level = entity.level();
        Vec3 toSelf = entity.position().subtract(toy.position()).multiply(1, 0, 1);
        if (toSelf.lengthSqr() > 1e-4 && dir.dot(toSelf.normalize()) > 0.65) return 0;
        var coreBox = entity.getBoundingBox().deflate(.08);
        double[] probes = { .30, .65, 1.2, 2.0, 3.0 };
        double clear = 0;
        for (double d : probes) {
            Vec3 at = toy.position().add(dir.scale(d));
            var ballBox = toy.getBoundingBox().move(dir.x * d, .02, dir.z * d);
            if (!level.noCollision(toy, ballBox) || coreBox.intersects(ballBox)) break;
            BlockPos cell = BlockPos.containing(at.x, at.y + .05, at.z);
            BlockPos below = BlockPos.containing(at.x, at.y - .15, at.z);
            if (!level.getFluidState(cell).isEmpty() || !level.getFluidState(below).isEmpty()) break;
            if (level.getBlockState(below).getCollisionShape(level, below).isEmpty()) break;
            clear = d;
        }
        return clear;
    }
    // ==== stop ====
    /** Only the releasing MOVE executor owns the route. A remote cancellation just withdraws the activity. */
    public void endFromGoal() {
        stop();
        SurfaceApproach.halt(entity);
    }

    public void stop() {
        entity.motor().cancel(this,"social_stop");
        // The goal's own end reaches here once the approach time is spent: a crowder that never got to its housemate sulks in view.
        if (task == Task.PEER && "crowd".equals(greetWhy) && !greeted && !retreat && target != null && elapsed >= duration) crowdGaveUp("time_spent");
        if(humanContact()||task==Task.PEER)GameplayLog.limited(entity,"social","contact.ended",200,
                "social contact ended target={} greeted={} retreat={} elapsed={}/{} phase={}", () -> new Object[]{
                    target.getUUID(),greeted,retreat,elapsed,duration,contactPhase()});
        if (task == Task.TOY) GameplayLog.limited(entity, "social", "toy.stopped", 1200,
                "toy session stopped toy={} elapsed={} contactTicks={} touches={}",
                target == null ? null : target.getUUID(), elapsed, toyContact, toyTouches);
        if (task == Task.ACCESSORY) accessoryRetry = entity.tickCount + (accessoryFailed ? ACCESSORY_GIVE_UP : ACCESSORY_RESUME);
        accessoryFailed = false;
        boolean avoidStray = task == Task.PEER && "avoid_stray".equals(greetWhy);
        if (task != Task.NONE && !avoidStray) entity.life().deferSocial(600);
        if (target != null && (humanContact() || task == Task.PEER)) {
            contactWaits.entrySet().removeIf(e -> e.getValue().until() <= entity.tickCount);
            if (contactWaits.size() >= 64) contactWaits.remove(contactWaits.keySet().iterator().next());
            if (!avoidStray) {
                contactWaits.put(target.getUUID(), new ContactWait(entity.tickCount + 600, personality().lastInteraction(target.getUUID())));
            } else {
                contactWaits.put(target.getUUID(), new ContactWait(entity.tickCount + 60, personality().lastInteraction(target.getUUID())));
            }
        }
        if (protectedContact != null) { personality().releaseRelation(protectedContact); protectedContact = null; }
        if (task == Task.OWNER_RETURN) greetUntil = 0;
        task = Task.NONE; target = null; exercise = null; elapsed = 0; greeted = false; retreat = false; cautious = false; greetWhy = null;
        replyUntil = 0; foodDemand = false;
        humanEscapeStand = null;
        returnClip = null;
        welcomePhase = ContactPhase.APPROACH;
        toyPushWait = toyUnreachable = toyOutOfSight = 0;
        triedStands.clear();
        itemTravel.stop();
        itemStand.clear();
        if (hatLook != null) { hatLook.stop("social_ended"); hatLook = null; }
        hatWalk = null;
    }
}
