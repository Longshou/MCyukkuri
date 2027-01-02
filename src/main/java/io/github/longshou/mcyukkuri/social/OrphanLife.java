package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.dialogue.SpeechTurn;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.CareApproach;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyFeedingContact;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Push;
import io.github.longshou.mcyukkuri.motor.geom.ContactStand;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Self-driven orphan and taking-in moments (user 2026-12-30, 2027-01-01): every clip is a competing voluntary drive
 * with no fixed sequence, no mode, no lock and no age limit. Two-body clips ({@code shy_lean}/{@code shy_lean_met},
 * {@code sniff_over}/{@code sniffed_over}) share one {@link PairContactClock} and the existing {@code carePartnerId}
 * + {@code careContact} skin-to-skin path. Quiet by rule: soft sobs are spaced and never echoed.
 *
 * <p>No save store is added: durable facts live in {@code FamilyData}, {@code MindLife} and {@code YukkuriWorldData}.</p>
 */
public final class OrphanLife extends DriveGoal implements MotorOwner {
    public static final String DOMAIN = "orphan";

    private enum Mode {
        NONE, LONE_SOB, TRAIL_STOP, WEIGH, REFUSE_MILD, REFUSE_HARD, HOPE_FALLS,
        TROT_AWAY, NUZZLE, SNIFF, SIBLING_GREET, ORPHAN_ANSWER_GREET, SIBLING_HIDE, SIBLING_PUSH
    }

    private final YukkuriEntity body;
    private final GoTo.Travel travel = new GoTo.Travel();
    private final Map<UUID, Long> refusedUntil = new HashMap<>();
    private final Map<UUID, Integer> kindnessCount = new HashMap<>();
    private final Set<UUID> nuzzledWith = new HashSet<>();
    private final Set<UUID> sniffedWith = new HashSet<>();
    private final OrphanBalance.StageSpeech stageSpeech = new OrphanBalance.StageSpeech();

    private Mode mode = Mode.NONE;
    private Mode pendingMode = Mode.NONE;
    private UUID pendingPeer;

    private String clipId;
    private String faceOverride;
    private long clipStart = -1;
    private int clipLength;
    private int ticks;
    private boolean markerDone, sobDone;
    private int sobRounds;
    private long nextSobAt;
    private long lastHeardSobTick = -1;
    private long lostSinceTick = -1;
    private UUID peerId;
    private boolean isPairOwner;
    private PairContactClock pairClock;
    private OrphanLife pairHost;
    private String pairClip;
    private long pairStart = -1;
    private int pairHostId = -1;
    private Vec3 moveTarget;

    /** Transient adult callback when {@code torn_look} finishes without interruption. */
    private UUID weighTargetId;
    private boolean weighResolved;

    public OrphanLife(YukkuriEntity body) {
        super(body);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        this.body = body;
    }

    @Override public String ownerId() { return DOMAIN; }
    @Override public boolean active() { return mode != Mode.NONE || pairHost != null; }
    @Override public Commitment commitment() { return Commitment.NONE; }
    public String activity() {
        if (pairHost != null && pairClip != null) return pairClip;
        return clipId != null ? clipId : Behaviors.IDLE;
    }

    /** Shown clip and start tick consumed by {@code PresentationArbiter} right beside {@code CareApproach.shown()}. */
    public CareApproach.Shown shown() {
        if (pairHost != null && pairClip != null && pairStart >= 0) {
            return new CareApproach.Shown(pairClip, pairStart);
        }
        if (clipId != null && clipStart >= 0) {
            return new CareApproach.Shown(clipId, clipStart);
        }
        return null;
    }

    /** True while this body is showing an orphan clip whose own authored face (or {@link #faceOverride}) should stand. */
    public boolean activePose() { return shown() != null; }

    /** Optional face override for faceless clips (e.g. {@code holding_tears} when trotting off after refusal). */
    public String faceOverride() { return faceOverride; }

    /** Entity ID of the live two-body partner for {@code YukkuriSync.syncCare()} skin-to-skin alignment, or -1. */
    public int pairPartnerId() {
        if (pairHost != null && pairHost.pairClock != null) return pairHostId;
        if (isPairOwner && pairClock != null && peerId != null && body.level() instanceof ServerLevel level
                && level.getEntity(peerId) instanceof YukkuriEntity peer && peer.isAlive()) {
            return peer.getId();
        }
        return -1;
    }

    /** True while cheek-to-cheek in {@code shy_lean} so {@code MindLife.comforted()} eases grief through {@code EmotionCourse}. */
    public boolean inPairContact() {
        return mode == Mode.NUZZLE && pairClock != null
                || pairHost != null && pairHost.mode == Mode.NUZZLE && pairHost.pairClock != null;
    }

    // ==== hooks called by Kindness / MindLife / clock ====

    public void clock() {
        if (!(body.level() instanceof ServerLevel level) || !body.isAlive()) return;
        long now = level.getGameTime();
        if (body.family().orphaned()) {
            if (lostSinceTick < 0) lostSinceTick = now;
        } else {
            lostSinceTick = -1;
        }
        if (pairHost != null && (!pairHost.validPairWith(body) || pairHost.pairClock == null || pairHost.pairClock.finished(now))) {
            clearReceiver();
        }
        if (now % 20 == 0) {
            refusedUntil.values().removeIf(until -> until <= now);
        }
    }

    /** Whether {@code adult} recently refused this orphan (so it stays disappointed and tries another later). */
    public boolean refusedBy(YukkuriEntity adult) {
        if (adult == null || !(body.level() instanceof ServerLevel level)) return false;
        Long until = refusedUntil.get(adult.getUUID());
        return until != null && until > level.getGameTime();
    }

    /** Pure weighing bridge for {@code Kindness}. */
    public static OrphanBalance.AdultAnswer weighAdult(YukkuriEntity giver, YukkuriEntity target) {
        if (!(giver.level() instanceof ServerLevel level)) return OrphanBalance.AdultAnswer.REFUSE_MILD;
        return OrphanBalance.weighAdult(adultInputs(level, giver, target));
    }

    public static OrphanBalance.AdultInputs adultInputs(ServerLevel level, YukkuriEntity giver, YukkuriEntity target) {
        int kids = livingChildrenCount(level, giver);
        boolean foodNear = giver.habitat().shelter() != null && giver.habitat().shelter().pile() != null
                && giver.habitat().shelter().pile().food() > 0;
        boolean perceives = Senses.sees(giver, target) || target.speaking() && Senses.hears(giver, target.getEyePosition(), null, Cue.FAMILY_CALL);
        return new OrphanBalance.AdultInputs(
                giver.life().personality().temperament(),
                giver.life().nutrition(),
                kids,
                giver.mind().unease(),
                giver.body().weak(),
                giver.profile().dangerToYukkuri(),
                foodNear,
                perceives);
    }

    /** Queue {@code torn_look} / {@code torn_look_left} for a grown one weighing an orphan. */
    public void requestWeigh(YukkuriEntity orphan) {
        if (active()) return;
        pendingMode = Mode.WEIGH;
        pendingPeer = orphan.getUUID();
        body.drive().urgent();
    }

    /** Ordinary passing-by outcome: adult neither turns nor hesitates; a seeing orphan notices and is disappointed. */
    public void ignoreOrphan(YukkuriEntity orphan) {
        GameplayLog.event(body, DOMAIN, "ignored orphan={}", orphan.getUUID());
        if (orphan.isAlive() && Senses.sees(orphan, body)) {
            orphan.component(YukkuriComponents.ORPHAN).sawIgnored(body);
        }
    }

    /** Called when an orphan notices an adult passing by without turning to look at it. */
    public void sawIgnored(YukkuriEntity adult) {
        if (!(body.level() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        int cooldown = OrphanBalance.disappointmentTicks(body.life().personality().temperament());
        refusedUntil.put(adult.getUUID(), now + cooldown);
        GameplayLog.event(body, DOMAIN, "ignored_seen by={} cooldown={}", adult.getUUID(), cooldown);
        if (!active()) {
            pendingMode = Mode.HOPE_FALLS;
            pendingPeer = adult.getUUID();
            body.drive().urgent();
        }
    }

    /** Queue mild ({@code sulk}) or hard ({@code puff}, never predator) refusal and let a seeing orphan react. */
    public void refuseOrphan(YukkuriEntity orphan, boolean hard) {
        boolean actualHard = hard && !body.profile().dangerToYukkuri();
        if (!active()) {
            pendingMode = actualHard ? Mode.REFUSE_HARD : Mode.REFUSE_MILD;
            pendingPeer = orphan.getUUID();
            body.drive().urgent();
        }
        if (actualHard) {
            body.level().playSound(null, body.getX(), body.getY() + body.getBbHeight() * 0.5, body.getZ(),
                    SoundEvents.PUFFER_FISH_BLOW_UP, SoundSource.NEUTRAL, 0.35f, 1.1f);
        }
        GameplayLog.event(body, DOMAIN, "refuse hard={} orphan={}", actualHard, orphan.getUUID());
        // Sight rule (目击原则): the orphan only reacts if it sees the refusal.
        if (orphan.isAlive() && Senses.sees(orphan, body)) {
            orphan.component(YukkuriComponents.ORPHAN).sawRefusal(body, actualHard);
        }
        alertOnlookers(orphan.position(), body, orphan);
    }

    /** Called when an orphan sees an adult turn it away. */
    public void sawRefusal(YukkuriEntity adult, boolean hard) {
        if (!(body.level() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        var temp = body.life().personality().temperament();
        int cooldown = OrphanBalance.disappointmentTicks(temp);
        refusedUntil.put(adult.getUUID(), now + cooldown);
        GameplayLog.event(body, DOMAIN, "disappointed by={} hard={} cooldown={}", adult.getUUID(), hard, cooldown);
        if (!active()) {
            pendingMode = Mode.HOPE_FALLS;
            pendingPeer = adult.getUUID();
            body.drive().urgent();
        }
    }

    /** Called when {@code orphan} receives food or a lick/rub from {@code giver}. May lead to the one-time {@code shy_lean}. */
    public void noteKindness(YukkuriEntity giver) {
        if (giver == null || !body.family().orphaned() || nuzzledWith.contains(giver.getUUID())) return;
        int count = kindnessCount.merge(giver.getUUID(), 1, Integer::sum);
        if (OrphanBalance.nuzzleReady(count, body.life().personality().temperament()) && !active()) {
            pendingMode = Mode.NUZZLE;
            pendingPeer = giver.getUUID();
            body.drive().urgent();
        }
    }

    /** Called after {@code foster} adopts {@code orphan}: a child of the house may sniff it over once at home. */
    public void noteAdopted(YukkuriEntity foster) {
        if (foster == null || !(body.level() instanceof ServerLevel level)) return;
        var sibling = findHouseChildToSniff(level, foster);
        if (sibling != null) {
            sibling.component(YukkuriComponents.ORPHAN).requestSniff(body);
        }
        GameplayLog.event(body, DOMAIN, "adopted by={} sibling={}", foster.getUUID(), sibling == null ? null : sibling.getUUID());
    }

    private void requestSniff(YukkuriEntity orphan) {
        if (sniffedWith.contains(orphan.getUUID()) || active() || otherSiblingSniffing(orphan)) return;
        pendingMode = Mode.SNIFF;
        pendingPeer = orphan.getUUID();
        body.drive().urgent();
    }

    /** Called when an orphan following {@code adult} is turned toward by {@code adult}. */
    public void onFollowedLookedAt(YukkuriEntity adult) {
        if (active() || !body.family().orphaned() || refusedBy(adult)) return;
        var temp = body.life().personality().temperament();
        if (!OrphanBalance.shouldTrailStop(temp, body.getRandom().nextDouble())) return;
        pendingMode = Mode.TRAIL_STOP;
        pendingPeer = adult.getUUID();
        body.drive().urgent();
    }

    /** Record a heard soft sob so nearby orphans stay quiet instead of echoing. */
    public void heardSoftSob(long now) { lastHeardSobTick = now; }

    /** Resolve an adult's queued {@code torn_look} decision when the clip ends naturally. */
    public boolean consumeWeighDecision(UUID orphanId) {
        if (!weighResolved || orphanId == null || !orphanId.equals(weighTargetId)) return false;
        weighResolved = false;
        weighTargetId = null;
        return true;
    }

    // ==== DriveGoal ====

    @Override
    protected boolean eligible() {
        if (body.level().isClientSide || !body.isAlive() || body.inert() || body.body().dying()
                || body.isPassenger() || body.isInWaterOrBubble() || body.isOnFire()
                || body.life().isSleeping() || body.isPanicking() || body.profile().houseBody()
                || body.component(YukkuriComponents.FAREWELL).active()
                || body.life().hasUrgentNeed() || body.life().mealTicks() > 0) {
            return false;
        }
        return Participation.allowsPartner(Participation.snapshot(body), Participation.Kind.COMFORT, true, false);
    }

    @Override
    protected List<Desire> wants() {
        if (!(body.level() instanceof ServerLevel level)) return List.of();
        if (active()) {
            if (mode == Mode.NONE) return List.of();
            return List.of(offer(mode, peerId, weightFor(mode)));
        }
        if (pendingMode != Mode.NONE) {
            if (pendingPeer != null && (!(level.getEntity(pendingPeer) instanceof YukkuriEntity p) || !p.isAlive())) {
                clearPending();
            } else {
                return List.of(offer(pendingMode, pendingPeer, weightFor(pendingMode)));
            }
        }
        // Ambient lone_sob for an orphan with no grown one in sight (long pauses, growing longer as days pass).
        long now = level.getGameTime();
        if (body.family().orphaned() && !body.family().adult() && now >= nextSobAt && noGrownOneInSight(level)) {
            double grief = griefStrength();
            float alone = body.mind().aloneness();
            if (grief > 0.05 || alone > 0.05f || body.mind().unease() > 15f) {
                double w = OrphanBalance.loneSobWeight(alone, grief, body.life().nutrition());
                return List.of(offer(Mode.LONE_SOB, null, w));
            }
        }
        return List.of();
    }

    private Desire offer(Mode m, UUID target, double weight) {
        String id = m.name().toLowerCase(Locale.ROOT);
        return Desire.offer(DOMAIN, id, target, weight, 0, Tier.ORDINARY,
                () -> List.of(body.blockPosition(), String.valueOf(target)), () -> id);
    }

    private double weightFor(Mode m) {
        var temp = body.life().personality().temperament();
        return switch (m) {
            case LONE_SOB -> OrphanBalance.loneSobWeight(body.mind().aloneness(), griefStrength(), body.life().nutrition());
            case TRAIL_STOP -> OrphanBalance.orphanSeekWeight(body.mind().aloneness(), body.life().nutrition(), 0.25f, 0.4f, false);
            case HOPE_FALLS, TROT_AWAY -> Math.min(OrphanBalance.MAX_ORPHAN_ACT_WEIGHT, 38.0 + 10.0 * temp.attached());
            case WEIGH, REFUSE_MILD, REFUSE_HARD -> Math.min(OrphanBalance.MAX_ADULT_OFFER_WEIGHT, 46.0 + 10.0 * temp.willingToGive());
            case NUZZLE -> 50.0;
            case SNIFF -> 44.0;
            case SIBLING_GREET, ORPHAN_ANSWER_GREET, SIBLING_HIDE, SIBLING_PUSH -> 42.0;
            case NONE -> 0.0;
        };
    }

    @Override
    public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!(body.level() instanceof ServerLevel level)) return false;
        Mode chosen;
        try {
            chosen = Mode.valueOf(offer.desire().intentId().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return false;
        }
        UUID target = offer.desire().target() instanceof UUID id ? id : null;
        if (pendingMode == chosen) clearPending();
        clearPair();
        travel.stop();
        ticks = 0;
        markerDone = sobDone = false;
        faceOverride = null;
        moveTarget = null;
        peerId = target;
        mode = chosen;
        long now = level.getGameTime();
        switch (chosen) {
            case LONE_SOB -> startSolo("lone_sob", null, now);
            case TRAIL_STOP -> startSolo("trail_stop", null, now);
            case WEIGH -> {
                if (target != null && level.getEntity(target) instanceof YukkuriEntity orphan) {
                    boolean left = childrenOnLeft(level, body);
                    startSolo(left ? "torn_look_left" : "torn_look", null, now);
                    weighTargetId = target;
                    weighResolved = false;
                    body.getLookControl().setLookAt(orphan, 30, 30);
                } else return abortBegin();
            }
            case REFUSE_MILD -> startSolo("sulk", null, now);
            case REFUSE_HARD -> startSolo("puff", null, now);
            case HOPE_FALLS -> startSolo("hope_falls", null, now);
            case TROT_AWAY -> {
                startSolo("walk_look_back", "holding_tears", now);
                if (target != null && level.getEntity(target) instanceof YukkuriEntity adult) {
                    Vec3 away = body.position().subtract(adult.position()).multiply(1, 0, 1);
                    Vec3 dir = away.lengthSqr() > 1e-4 ? away.normalize() : new Vec3(0, 0, 1);
                    moveTarget = SurfaceApproach.floor(body, body.position().add(dir.scale(4.0)));
                }
            }
            case NUZZLE -> {
                if (!(target != null && level.getEntity(target) instanceof YukkuriEntity adult) || !adult.isAlive()
                        || nuzzledWith.contains(target) || adult.component(YukkuriComponents.ORPHAN).active()) {
                    return abortBegin();
                }
                if (!startPair(adult, "shy_lean", "shy_lean_met", OrphanBalance.NUZZLE_STAND_EXTRA, now)) {
                    return abortBegin();
                }
            }
            case SNIFF -> {
                if (!(target != null && level.getEntity(target) instanceof YukkuriEntity orphan) || !orphan.isAlive()
                        || sniffedWith.contains(target) || orphan.component(YukkuriComponents.ORPHAN).active()
                        || otherSiblingSniffing(orphan)) {
                    return abortBegin();
                }
                if (!startPair(orphan, "sniff_over", "sniffed_over", OrphanBalance.SNIFF_STAND_EXTRA, now)) {
                    return abortBegin();
                }
            }
            case SIBLING_GREET -> {
                if (!(target != null && level.getEntity(target) instanceof YukkuriEntity orphan) || !orphan.isAlive()) {
                    return abortBegin();
                }
                // Classic yukkuri greeting (ゆっくりしていってね), quiet: one greeting, not a chorus.
                body.social().startGreeting(orphan, "welcome");
                clipId = "greet";
                clipStart = now;
                clipLength = Math.max(20, ClipMarkers.of(body.subspecies().assetId(), "greet").ceilTicks());
                SurfaceApproach.halt(body);
            }
            case ORPHAN_ANSWER_GREET -> {
                if (!(target != null && level.getEntity(target) instanceof YukkuriEntity greeter) || !greeter.isAlive()) {
                    return abortBegin();
                }
                body.social().answerGreeting(greeter, "greet", "welcome");
                clipId = "greet";
                clipStart = now;
                clipLength = Math.max(20, ClipMarkers.of(body.subspecies().assetId(), "greet").ceilTicks());
                SurfaceApproach.halt(body);
            }
            case SIBLING_HIDE -> {
                startSolo("waddle", "confused_small", now);
                if (target != null && level.getEntity(target) instanceof YukkuriEntity parent) {
                    Vec3 back = Vec3.directionFromRotation(0, parent.yBodyRot).multiply(-1, 0, -1).normalize();
                    moveTarget = SurfaceApproach.floor(body, parent.position().add(back.scale(1.4)));
                }
            }
            case SIBLING_PUSH -> {
                if (!(target != null && level.getEntity(target) instanceof YukkuriEntity orphan) || !orphan.isAlive()) {
                    return abortBegin();
                }
                clipId = "push";
                faceOverride = "down_angry";
                clipStart = now;
                clipLength = ClipMarkers.of(body.subspecies().assetId(), "push").ceilTicks();
                body.motor().run(this, new Push(orphan));
            }
            default -> { return abortBegin(); }
        }
        GameplayLog.event(body, DOMAIN, "begin mode={} clip={} peer={}", mode, clipId, peerId);
        return true;
    }

    private boolean abortBegin() {
        mode = Mode.NONE;
        peerId = null;
        clipId = null;
        clipStart = -1;
        return false;
    }

    private void startSolo(String clip, String face, long now) {
        clipId = clip;
        faceOverride = face;
        clipStart = now;
        clipLength = Math.max(20, ClipMarkers.of(body.subspecies().assetId(), clip).ceilTicks());
        SurfaceApproach.halt(body);
    }

    private boolean startPair(YukkuriEntity peer, String myClip, String theirClip, double standExtra, long now) {
        double dist = ContactStand.feeding(body.getBbWidth(), peer.getBbWidth()) + standExtra;
        double gap = body.position().subtract(peer.position()).horizontalDistance();
        if (gap > dist + 3.0) return false;
        isPairOwner = true;
        clipId = myClip;
        clipStart = now;
        clipLength = Math.max(20, ClipMarkers.of(body.subspecies().assetId(), myClip).ceilTicks());
        pairClock = new PairContactClock(clipLength);
        var other = peer.component(YukkuriComponents.ORPHAN);
        other.attachReceiver(this, body.getId(), theirClip, now);
        SurfaceApproach.halt(body);
        SurfaceApproach.halt(peer);
        alertOnlookers(body.position().lerp(peer.position(), 0.5), body, peer);
        return true;
    }

    private void attachReceiver(OrphanLife host, int hostEntityId, String clip, long now) {
        clearReceiver();
        pairHost = host;
        pairHostId = hostEntityId;
        pairClip = clip;
        pairStart = now;
    }

    private void clearReceiver() {
        pairHost = null;
        pairHostId = -1;
        pairClip = null;
        pairStart = -1;
    }

    private boolean validPairWith(YukkuriEntity peer) {
        return isPairOwner && peerId != null && peerId.equals(peer.getUUID())
                && body.isAlive() && !body.isPanicking() && !body.life().hasUrgentNeed();
    }

    @Override
    public boolean stillValid() {
        if (mode == Mode.NONE) return false;
        if (!eligible()) return false;
        if (isPairOwner && body.level() instanceof ServerLevel level) {
            if (!(peerId != null && level.getEntity(peerId) instanceof YukkuriEntity peer) || !peer.isAlive()
                    || peer.isPanicking() || peer.life().isSleeping() || peer.life().hasUrgentNeed()
                    || peer.component(YukkuriComponents.FAREWELL).active()
                    || peer.component(YukkuriComponents.ORPHAN).pairHost != this) {
                return false;
            }
            if (body.distanceToSqr(peer) > 6.0 * 6.0) return false;
        }
        return true;
    }

    @Override
    public Step advance() {
        if (!(body.level() instanceof ServerLevel level)) return Step.DONE;
        ticks++;
        long now = level.getGameTime();
        return switch (mode) {
            case LONE_SOB -> tickLoneSob(level, now);
            case TRAIL_STOP -> tickTrailStop(level);
            case WEIGH -> tickWeigh(level);
            case REFUSE_MILD, REFUSE_HARD -> tickSimpleClip();
            case HOPE_FALLS -> tickHopeFalls(level, now);
            case TROT_AWAY, SIBLING_HIDE -> tickMoveAway();
            case NUZZLE -> tickNuzzle(level, now);
            case SNIFF -> tickSniff(level, now);
            case SIBLING_GREET -> tickGreet(level);
            case ORPHAN_ANSWER_GREET, SIBLING_PUSH -> tickSimpleClip();
            case NONE -> Step.DONE;
        };
    }

    private Step tickLoneSob(ServerLevel level, long now) {
        if (!noGrownOneInSight(level)) return Step.DONE;
        SurfaceApproach.halt(body);
        var clip = ClipMarkers.of(body.subspecies().assetId(), "lone_sob");
        int sobTick = clip.ticks("sob", 21);
        if (!sobDone && ticks >= sobTick) {
            sobDone = true;
            emitSoftSob(level, now, false, "lone_sob", null);
        }
        if (ticks >= clipLength) {
            sobRounds++;
            long elapsed = lostSinceTick < 0 ? 0 : now - lostSinceTick;
            int pause = OrphanBalance.loneSobPauseTicks(elapsed, griefStrength(),
                    body.life().personality().temperament().attached());
            nextSobAt = now + pause;
            return Step.DONE;
        }
        return Step.RUNNING;
    }

    private Step tickTrailStop(ServerLevel level) {
        var clip = ClipMarkers.of(body.subspecies().assetId(), "trail_stop");
        int backTick = clip.ticks("back", 92);
        if (peerId != null && level.getEntity(peerId) instanceof YukkuriEntity adult && adult.isAlive()) {
            if (!markerDone && ticks >= backTick) {
                markerDone = true;
                double dist = OrphanBalance.trailBackDistance(body.getBbHeight());
                Vec3 away = body.position().subtract(adult.position()).multiply(1, 0, 1);
                if (away.lengthSqr() > 1e-4) {
                    Vec3 aim = body.position().add(away.normalize().scale(dist));
                    SurfaceApproach.tryStraightStep(body, aim, 0.55);
                }
            }
            if (ticks < backTick) {
                SurfaceApproach.halt(body);
                SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), adult.position()));
            }
        }
        return ticks >= clipLength ? Step.DONE : Step.RUNNING;
    }

    private Step tickWeigh(ServerLevel level) {
        SurfaceApproach.halt(body);
        if (peerId != null && level.getEntity(peerId) instanceof YukkuriEntity orphan && orphan.isAlive()) {
            body.getLookControl().setLookAt(orphan, 30, 30);
        }
        if (ticks >= clipLength) {
            if (weighTargetId != null && level.getEntity(weighTargetId) instanceof YukkuriEntity orphan && orphan.isAlive()) {
                var after = OrphanBalance.weighAfterLook(adultInputs(level, body, orphan), body.getRandom().nextDouble());
                GameplayLog.event(body, DOMAIN, "weigh resolved answer={} orphan={}", after, orphan.getUUID());
                if (after == OrphanBalance.AdultAnswer.GO_STRAIGHT) {
                    weighResolved = true;
                    body.kindness().allowAfterWeigh();
                    body.drive().urgent();
                } else {
                    weighTargetId = null;
                    ignoreOrphan(orphan);
                }
            }
            return Step.DONE;
        }
        return Step.RUNNING;
    }

    private Step tickHopeFalls(ServerLevel level, long now) {
        SurfaceApproach.halt(body);
        var clip = ClipMarkers.of(body.subspecies().assetId(), "hope_falls");
        if (!sobDone && ticks >= clip.ticks("sob", 120)) {
            sobDone = true;
            emitSoftSob(level, now, true, "hope_falls", peerId);
        }
        if (ticks >= clipLength) {
            // High attachment: one quiet lone_sob first (no extra sound inside the quiet window), then trot away.
            if (body.life().personality().temperament().attached() >= Temperament.TOP35
                    && noGrownOneInSight(level)) {
                pendingMode = Mode.LONE_SOB;
                pendingPeer = null;
            } else {
                pendingMode = Mode.TROT_AWAY;
                pendingPeer = peerId;
            }
            return Step.DONE;
        }
        return Step.RUNNING;
    }

    private Step tickMoveAway() {
        if (moveTarget == null || ticks >= 100) return Step.DONE;
        var res = travel.tick("orphan_away", body, moveTarget, 0.72,
                () -> body.position().subtract(moveTarget).horizontalDistance() <= 0.4);
        return res == IntentRunner.Result.RUNNING ? Step.RUNNING : Step.DONE;
    }

    private Step tickNuzzle(ServerLevel level, long now) {
        if (!(peerId != null && level.getEntity(peerId) instanceof YukkuriEntity adult) || !adult.isAlive()) return Step.DONE;
        var clip = ClipMarkers.of(body.subspecies().assetId(), "shy_lean");
        double targetStand = ContactStand.feeding(body.getBbWidth(), adult.getBbWidth()) + OrphanBalance.NUZZLE_STAND_EXTRA;
        // Move only between step..stepped and step_again..stepped_again toward the stand.
        boolean inStep1 = ticks >= clip.ticks("step", 23) && ticks <= clip.ticks("stepped", 28);
        boolean inStep2 = ticks >= clip.ticks("step_again", 46) && ticks <= clip.ticks("stepped_again", 50);
        if (inStep1 || inStep2) {
            Vec3 toward = adult.position().subtract(body.position()).multiply(1, 0, 1);
            if (toward.length() > targetStand + 0.05) {
                SurfaceApproach.tryStraightStep(body, adult.position().subtract(toward.normalize().scale(targetStand)), 0.5);
            }
        } else {
            SurfaceApproach.halt(body);
        }
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), adult.position()));
        SurfaceApproach.face(adult, SurfaceApproach.yaw(adult.position(), body.position()));
        pairClock.publish(now, frame -> { clipStart = now - frame; }, frame -> {
            var other = adult.component(YukkuriComponents.ORPHAN);
            other.pairStart = now - frame;
        });
        if (pairClock.complete()) {
            nuzzledWith.add(adult.getUUID());
            adult.component(YukkuriComponents.ORPHAN).nuzzledWith.add(body.getUUID());
            // Existing relation & feeling stores: slight warmth, grief already eased by MindLife.comforted().
            body.mind().add(-2, "orphan_nuzzle");
            GameplayLog.event(body, DOMAIN, "nuzzle done adult={}", adult.getUUID());
            return Step.DONE;
        }
        return Step.RUNNING;
    }

    private Step tickSniff(ServerLevel level, long now) {
        if (!(peerId != null && level.getEntity(peerId) instanceof YukkuriEntity orphan) || !orphan.isAlive()) return Step.DONE;
        SurfaceApproach.halt(body);
        SurfaceApproach.halt(orphan);
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), orphan.position()));
        SurfaceApproach.face(orphan, SurfaceApproach.yaw(orphan.position(), body.position()));
        pairClock.publish(now, frame -> { clipStart = now - frame; }, frame -> {
            var other = orphan.component(YukkuriComponents.ORPHAN);
            other.pairStart = now - frame;
        });
        if (pairClock.complete()) {
            sniffedWith.add(orphan.getUUID());
            orphan.component(YukkuriComponents.ORPHAN).sniffedWith.add(body.getUUID());
            var reply = OrphanBalance.weighSibling(body.life().personality().temperament(), body.life().nutrition());
            GameplayLog.event(body, DOMAIN, "sibling reply={} orphan={}", reply, orphan.getUUID());
            switch (reply) {
                case ACCEPT -> { pendingMode = Mode.SIBLING_GREET; pendingPeer = orphan.getUUID(); }
                case HIDE -> {
                    UUID parent = body.family().mother() != null ? body.family().mother() : body.family().father();
                    if (parent != null) { pendingMode = Mode.SIBLING_HIDE; pendingPeer = parent; }
                }
                case PUSH -> { pendingMode = Mode.SIBLING_PUSH; pendingPeer = orphan.getUUID(); }
                case WATCH -> {}
            }
            return Step.DONE;
        }
        return Step.RUNNING;
    }

    /** The newcomer answers once it has heard the greeting out, so that it reads as call and reply. */
    private Step tickGreet(ServerLevel level) {
        if (ticks == clipLength * 3 / 4 && target != null && level.getEntity(target) instanceof YukkuriEntity orphan && orphan.isAlive()) {
            var o = orphan.component(YukkuriComponents.ORPHAN);
            if (!o.active() && orphan.life().personality().temperament().caring() >= Temperament.LOW35) {
                o.pendingMode = Mode.ORPHAN_ANSWER_GREET;
                o.pendingPeer = body.getUUID();
                orphan.drive().urgent();
            }
        }
        return tickSimpleClip();
    }

    private Step tickSimpleClip() {
        SurfaceApproach.halt(body);
        return ticks >= clipLength ? Step.DONE : Step.RUNNING;
    }

    private void emitSoftSob(ServerLevel level, long now, boolean forcedRefusal, String stage, UUID peer) {
        if (!stageSpeech.claim(stage, peer, now, OrphanBalance.SOB_QUIET_WINDOW)) return;
        if (!OrphanBalance.allowSoftSob(sobRounds, forcedRefusal, lastHeardSobTick, now, OrphanBalance.SOB_QUIET_WINDOW)) return;
        if (anyNeighborSpeaking(level)) return;
        lastHeardSobTick = now;
        level.playSound(null, body.getX(), body.getY() + body.getBbHeight() * 0.5, body.getZ(),
                SoundEvents.ALLAY_HURT, SoundSource.NEUTRAL, 0.18f, 1.55f);
        for (var witness : Senses.witnesses(level, body.getEyePosition(), null, Cue.RELEASED_CRY, body)) {
            witness.body().component(YukkuriComponents.ORPHAN).heardSoftSob(now);
        }
        GameplayLog.event(body, DOMAIN, "sob sound stage={} round={}", stage, sobRounds);
    }

    private boolean anyNeighborSpeaking(ServerLevel level) {
        return !level.getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(SpeechTurn.TURN_RADIUS),
                other -> other != body && other.isAlive() && other.speaking()).isEmpty();
    }

    private void alertOnlookers(Vec3 at, YukkuriEntity a, YukkuriEntity b) {
        if (!(body.level() instanceof ServerLevel level)) return;
        for (var watcher : level.getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(SpeechTurn.TURN_RADIUS),
                y -> y != a && y != b && y.isAlive() && !y.life().isSleeping() && Senses.sees(y, a))) {
            // Onlookers look silently; they never chime in aloud.
            watcher.getLookControl().setLookAt(at.x, at.y + 0.3, at.z, 20, 20);
        }
    }

    private boolean noGrownOneInSight(ServerLevel level) {
        return level.getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(14),
                y -> y != body && y.isAlive() && y.family().adult() && Senses.sees(body, y)).isEmpty();
    }

    private double griefStrength() {
        var feeling = body.mind().feeling();
        if (feeling.kind() != EmotionCourse.Kind.GRIEF) return 0.0;
        return switch (feeling.stage()) {
            case ONSET, PEAK -> 1.0;
            case EASING -> 0.65;
            case FADING -> 0.30;
            case NONE -> 0.0;
        };
    }

    private static int livingChildrenCount(ServerLevel level, YukkuriEntity parent) {
        int count = 0;
        for (var id : FamilyData.get(level).children(parent.getUUID())) {
            if (level.getEntity(id) instanceof YukkuriEntity child && child.isAlive() && !child.family().adult()) count++;
        }
        return count;
    }

    private static boolean childrenOnLeft(ServerLevel level, YukkuriEntity parent) {
        double sumDx = 0, sumDz = 0;
        int n = 0;
        for (var id : FamilyData.get(level).children(parent.getUUID())) {
            if (level.getEntity(id) instanceof YukkuriEntity child && child.isAlive() && !child.family().adult()) {
                sumDx += child.getX() - parent.getX();
                sumDz += child.getZ() - parent.getZ();
                n++;
            }
        }
        if (n == 0) return false;
        return OrphanBalance.childrenOnLeft(parent.yBodyRot, sumDx / n, sumDz / n);
    }

    private YukkuriEntity findHouseChildToSniff(ServerLevel level, YukkuriEntity foster) {
        return FamilyData.get(level).children(foster.getUUID()).stream()
                .map(id -> level.getEntity(id) instanceof YukkuriEntity y ? y : null)
                .filter(y -> y != null && y != body && y.isAlive() && !y.family().adult()
                        && !y.component(YukkuriComponents.ORPHAN).sniffedWith.contains(body.getUUID())
                        && y.distanceToSqr(body) <= 10 * 10 && Senses.sees(y, body))
                .min(Comparator.comparingDouble(y -> y.distanceToSqr(body)))
                .orElse(null);
    }

    private boolean otherSiblingSniffing(YukkuriEntity orphan) {
        if (!(body.level() instanceof ServerLevel level)) return false;
        return !level.getEntitiesOfClass(YukkuriEntity.class, orphan.getBoundingBox().inflate(10),
                y -> y != body && y.isAlive() && y.component(YukkuriComponents.ORPHAN).mode == Mode.SNIFF
                        && orphan.getUUID().equals(y.component(YukkuriComponents.ORPHAN).peerId)).isEmpty();
    }

    private void clearPending() {
        pendingMode = Mode.NONE;
        pendingPeer = null;
    }

    private void clearPair() {
        if (isPairOwner && peerId != null && body.level() instanceof ServerLevel level
                && level.getEntity(peerId) instanceof YukkuriEntity peer) {
            peer.component(YukkuriComponents.ORPHAN).clearReceiver();
        }
        isPairOwner = false;
        pairClock = null;
    }

    public void interrupt(String reason) {
        clearPending();
        clearReceiver();
        end(reason);
    }

    @Override
    public void end(String reason) {
        clearPair();
        travel.stop();
        if (mode != Mode.NONE) {
            SurfaceApproach.halt(body);
            GameplayLog.event(body, DOMAIN, "end mode={} reason={} ticks={}", mode, reason, ticks);
        }
        mode = Mode.NONE;
        clipId = null;
        faceOverride = null;
        clipStart = -1;
        clipLength = 0;
        peerId = null;
        moveTarget = null;
        ticks = 0;
    }
}
