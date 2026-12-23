package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.NestDoorway;
import io.github.longshou.mcyukkuri.life.PlacedDollEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthGates;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.motor.action.PlaceMouthItem;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import io.github.longshou.mcyukkuri.play.PlayWant;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * General keepsake behaviour in the same Goal: carrying one to the nest, a child's talk to it, a bully's grab of one a peer
 * keeps (the theft itself is the bullying bout's strike), and the answer of a body whose keepsake a player picked up.
 * Nothing about the keepsake or ownership is persisted: phases are derived from real world and mouth state.
 */
public final class KeepsakeLife implements MotorOwner {
    public enum Phase { IDLE, GRAB, CARRY_OFF, TALK }

    private static final int SCAN_INTERVAL = 160;
    private static final int CARRY_LIMIT = 600;
    private static final int REFUSED_COOLDOWN = 2400;
    private static final int DONE_COOLDOWN = 600;
    private static final int NOTICE_PAUSE = 15;
    private static final int PICK_FACE_TICKS = 15;
    private static final int TALK_TICKS = 60;
    private static final double TALK_RANGE = 4.0;
    private static final double PEER_GUARD_RANGE = 6.0;
    private static final int ANSWER_DELAY = 30;
    private static final int LEAVE_DELAY = 45;
    /** A beat waits this long for its face to settle before it is logged with the face shown (the arbiter's own wait). */
    private static final int BEAT_WAIT = 60;
    private static final double RIM_DROP_GAP = 0.32;
    private static final double SET_DOWN_MAX_RIM_DIST = 1.2;

    private record Beat(String name, String line, String where, String detail, long at) {}
    private record DropSpot(Vec3 stand, Vec3 dropPoint) {}

    private final YukkuriEntity entity;
    private Phase phase = Phase.IDLE;
    private PlacedDollEntity target;
    private final ItemContact.Stand itemStand = new ItemContact.Stand();
    private DropSpot dropSpot;
    private PlaceMouthItem placeAction;
    private BlockPos blockedDropAt;
    private int cooldown, talkCooldown, scanWait, elapsed, noticeTicks, carryTicks, talkTicks;
    /** The rival the smug claim beat keeps facing while the gloat wait runs (null outside it). */
    private UUID claimRival;
    private boolean picking, placing, carryLogged, dropRefused, talkAddressed;
    private Beat pendingBeat;
    /** The face published last, for a beat replaced while it waited for its own face. */
    private String lastShown = "";
    /** A grab in progress: the doll to take and the body it was kept by. */
    private PlacedDollEntity snatchItem;
    private YukkuriEntity robbed;
    private int leaveWait;
    /** The other side of a grabbed keepsake: who took it, and when it answers. */
    private YukkuriEntity snatchThief;
    private int answerWait;
    /** The dolls this body keeps beside it as it last saw them: one taken unseen shows as a bare place it later looks at. */
    private final KeptLook kept = new KeptLook();

    public KeepsakeLife(YukkuriEntity entity) {
        this.entity = entity;
    }

    @Override public String ownerId() { return "keepsake"; }
    @Override public boolean active() { return phase != Phase.IDLE || !carried().isEmpty(); }
    /** The mouth holds a keepsake right now, so the body will not take up a puff display over it. */
    public boolean carrying() { return !carried().isEmpty(); }
    /** Mid-pick or mid-place motor clip: non-urgent goals wait the few ticks until the mouth finishes taking or setting down the doll. */
    public boolean committing() { return picking || placing; }

    public String activity() {
        if (placing) return Behaviors.KEEPSAKE_SET;
        if (!carried().isEmpty()) return Behaviors.KEEPSAKE_CARRY;
        return phase != Phase.IDLE ? Behaviors.IDLE : null;
    }

    public String activityFace() {
        if (!carried().isEmpty() && !placing) return carryFace();
        return "";
    }

    private String carryFace() {
        return StateOverrides.activity("keepsake.carry", entity.life().personality().temperament().timid() >= Temperament.TOP35 ? "timid" : "");
    }

    private MouthOccupancy mouth() { return entity.component(YukkuriComponents.MOUTH); }
    private ItemStack carried() { return mouth().stack(Purpose.KEEPSAKE); }
    private ServerLevel level() { return (ServerLevel) entity.level(); }

    /** A keepsake beat waits for its face: a new beat, so the face asked for now is not held back by the hold of the one before. */
    public boolean beatPending() { return pendingBeat != null; }

    /**
     * Logs each keepsake beat with the actual face published by {@code PresentationArbiter}. A beat whose face a transition rule still
     * stands in for (the arbiter's {@code bridging}) waits, as the arbiter's own beats do, so the line names the face it settles on.
     */
    public void observeFace(String shown, boolean bridging) {
        lastShown = shown;
        if (pendingBeat == null) return;
        var beat = pendingBeat;
        if (bridging && level().getGameTime() - beat.at() < BEAT_WAIT) return;
        pendingBeat = null;
        logBeat(beat, shown);
    }

    /** One beat line with the face really shown. */
    private void logBeat(Beat beat, String shown) {
        int dolls = Keepsakes.countNearbyDolls(level(), entity.position(), 32);
        if (beat.detail().isEmpty()) {
            GameplayLog.event(entity, "keepsake", "beat={} shown={} line={} where={} dolls={}",
                    beat.name(), shown, beat.line(), beat.where(), dolls);
        } else {
            GameplayLog.event(entity, "keepsake", "beat={} shown={} line={} where={} dolls={} {}",
                    beat.name(), shown, beat.line(), beat.where(), dolls, beat.detail());
        }
    }

    /** Queues a beat; a beat still waiting for its face is logged with the face shown first, never dropped. */
    private void setPendingBeat(Beat beat) {
        if (pendingBeat != null) logBeat(pendingBeat, lastShown);
        pendingBeat = beat;
    }

    private void emitBeat(String name, String face, String line, String where, int holdTicks, String detail) {
        if (holdTicks > 0) entity.showReaction(face, "", FaceRules.Tier.ofTicks(holdTicks));
        if (!"none".equals(line)) entity.speakCue(line);
        setPendingBeat(new Beat(name, line, where, detail, level().getGameTime()));
    }

    /** A beat whose face the player must see: it ends any running hold instead of being refused by the last one. */
    private void emitForcedBeat(String name, String face, String line, String where, int holdTicks, String detail) {
        if (holdTicks > 0) entity.forceReaction(face, "", FaceRules.Tier.ofTicks(holdTicks));
        if (!"none".equals(line)) entity.speakCue(line);
        setPendingBeat(new Beat(name, line, where, detail, level().getGameTime()));
    }

    /** Shared beat logger for DailyLife doll nuzzle, LifeMeal held-out bite, and sleep-entry beats (their own faces show by their own sources). */
    public void emitExternalBeat(String name, String line, String where, boolean speak, String detail) {
        if (speak && !"none".equals(line)) entity.speakCue(line);
        setPendingBeat(new Beat(name, line, where, detail, level().getGameTime()));
    }

    private boolean bodyEligible(boolean allowDailyActive) {
        return entity.isAlive() && !entity.isRemoved() && !entity.inert()
                && !entity.life().isSleeping() && !entity.isPanicking()
                && !entity.isLeashed() && !entity.isPassenger()
                && !entity.isInWaterOrBubble() && !entity.isOnFire()
                && !entity.species().catchingBreath()
                && !WildEvents.reserved(entity) && !entity.isCommandPlaying()
                && !entity.operations().active() && (allowDailyActive || !entity.dailyLife().active())
                && !entity.playLife().active() && !entity.family().active()
                && !entity.house().active() && !entity.groupInteraction().active()
                && !entity.social().active() && !entity.habitat().active()
                && !entity.settlement().active() && !entity.settlement().duties().active()
                && !entity.forageTrip().outing() && !entity.independence().active()
                && !entity.predator().active() && !entity.pet().busy()
                && !entity.waterDistress().active()
                && entity.status().identity() != Identity.STOCK
                && !entity.profile().houseBody() && !entity.profile().dangerToYukkuri()
                && !ExamSession.running(entity);
    }

    /** Shared eligibility for doll comfort / talk (requires a free mouth; called from DailyLife too). */
    public boolean comfortEligible(boolean allowDailyActive) {
        return bodyEligible(allowDailyActive) && MouthGates.allowsKeepsakeComfort(mouth().freeForExternalWork());
    }

    /** Eligibility for offering the bite currently in the mouth ({@code Purpose.MEAL}) to a doll. */
    public boolean mealOfferEligible() {
        return bodyEligible(false);
    }

    private boolean talkEligible(boolean continuing) {
        return comfortEligible(false) && (continuing || entity.onGround());
    }

    private boolean carryBaseEligible(boolean continuing) {
        return bodyEligible(false) && mouth().canHold(Purpose.KEEPSAKE) && (continuing || entity.onGround());
    }

    private boolean carryEligible(boolean continuing) {
        return carryBaseEligible(continuing)
                && entity.family().stage() != FamilyLife.Stage.BABY
                && entity.body().condition().readyForPlay()
                && entity.childhood().canExercise()
                && !entity.life().hasUrgentNeed()
                && entity.life().nutrition() >= 50
                && entity.life().mealTicks() == 0;
    }

    private CareBlockEntity ownBed() {
        BlockPos home = entity.life().homeStand();
        return home == null ? null : NestDoorway.bed(entity, home);
    }

    public void clock() {
        if (entity.level().isClientSide || entity.inert() || !entity.isAlive()) return;
        if (cooldown > 0) cooldown--;
        if (talkCooldown > 0) talkCooldown--;
        if (scanWait > 0) scanWait--;
        if (snatchThief != null) {
            if (answerWait > 0) answerWait--;
            else answer();
        }
        if (leaveWait > 0 && --leaveWait == 0) leave();
        if (entity.tickCount % 10 == 0) for (var at : kept.lookOver(entity, keptDolls())) discoverLoss(at);
        // A body that kept a keepsake over water puts it down once it reaches dry ground outside the blocked cell.
        if (!carried().isEmpty() && phase == Phase.IDLE && !entity.blockPosition().equals(blockedDropAt)
                && entity.onGround() && !entity.isInWaterOrBubble()) {
            if (!carryEligible(true)) releaseOnSpot(false);
        }
    }

    /** Read-only peek for Drive offer collection; never drops items, mutates phase or consumes scan timers. */
    public boolean canOffer() {
        if (phase == Phase.GRAB) return canContinue();
        if (!carried().isEmpty()) return !entity.blockPosition().equals(blockedDropAt) && carryEligible(true) && ownBed() != null;
        if (phase != Phase.IDLE) return canContinue();
        if (canOfferTalk()) return true;
        if (cooldown > 0 || scanWait > 0 || !carryEligible(false) || !mouth().freeForExternalWork()) return false;
        return PlayWant.wants(entity) && TravelRange.nearHomeForLeisure(entity) && ownBed() != null
                && !Keepsakes.hasNearBed(level(), entity, ownBed().centre());
    }

    public double offerWant() {
        if (!carried().isEmpty()) return 72;
        return phase == Phase.GRAB ? 60 : 38;
    }

    public String phaseName() { return phase.name(); }

    private boolean canOfferTalk() {
        if (talkCooldown > 0 || entity.family().adult() || entity.motor().current() != null) return false;
        if (!talkEligible(false) || entity.life().hasUrgentNeed() || entity.life().nutrition() < 30
                || entity.life().mealTicks() > 0 || !Keepsakes.wantsComfort(entity)) return false;
        return !Keepsakes.hasAwakePeerNear(level(), entity, PEER_GUARD_RANGE)
                && Keepsakes.nearestVisibleDoll(level(), entity, TALK_RANGE, true) != null;
    }

    public boolean canUse() {
        if (phase == Phase.GRAB) {
            if (canContinue()) return true;
            finish();
            return false;
        }
        if (!carried().isEmpty()) {
            if (entity.blockPosition().equals(blockedDropAt)) return false;
            if (!carryEligible(true)) {
                releaseOnSpot(false);
                return false;
            }
            if (ownBed() == null) {
                releaseOnSpot(false);
                return false;
            }
            phase = Phase.CARRY_OFF;
            return true;
        }
        if (phase != Phase.IDLE) return canContinue();
        if (tryStartTalk()) return true;
        if (cooldown > 0 || scanWait > 0 || !carryEligible(false) || !mouth().freeForExternalWork()) return false;
        if (!PlayWant.wants(entity) || !TravelRange.nearHomeForLeisure(entity)) return false;
        CareBlockEntity bed = ownBed();
        if (bed == null || Keepsakes.hasNearBed(level(), entity, bed.centre())) return false;
        scanWait = SCAN_INTERVAL;

        var personality = entity.life().personality();
        double attach = SocialDisposition.ramp(personality.attachment(), 25, 70);
        if (attach <= 0) return false;
        double boredomPressure = SocialDisposition.ramp(entity.dailyLife().boredom(), PlayWant.boredomFloor(entity), 60);
        double curiosity = personality.temperament().curious();
        double chance = Math.min(1.0, attach * (.50 + .40 * boredomPressure + .25 * curiosity));
        double sightRange = Sight.range(personality.intelligence(), false);
        double maxCarry = 8.0 + personality.attachment() / 5.0 + entity.dailyLife().boredom() / 10.0;

        PlacedDollEntity best = level().getEntitiesOfClass(PlacedDollEntity.class,
                entity.getBoundingBox().inflate(sightRange, 3, sightRange),
                doll -> doll.isAlive() && Keepsakes.fond(entity, doll.doll())
                        && !doll.isInWater() && entity.life().dryStand(doll.blockPosition())
                        && Senses.sees(entity, doll)
                        && !Keepsakes.isWithSomeone(level(), doll, entity)
                        && doll.position().distanceTo(bed.centre()) <= maxCarry
                        && (ContactGeometry.inMouthReach(entity, doll)
                            || ItemContact.reachable(entity, doll.position()) != null))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
        if (best == null) return false;
        if (entity.getRandom().nextDouble() >= chance) return false;

        DropSpot spot = findDropSpot(bed);
        if (spot == null) {
            cooldown = REFUSED_COOLDOWN;
            return false;
        }

        target = best;
        itemStand.clear();
        dropSpot = spot;
        phase = Phase.CARRY_OFF;
        elapsed = 0;
        noticeTicks = NOTICE_PAUSE;
        carryTicks = 0;
        picking = false;
        placing = false;
        carryLogged = false;
        dropRefused = false;
        SurfaceApproach.halt(entity);
        entity.getLookControl().setLookAt(best, 30, 30);
        var notice = Facts.of("toy");
        Performances.play(entity, "joy.treasure_found", notice);
        emitExternalBeat("notice", "toy", "ground", false, "");
        return true;
    }

    private boolean tryStartTalk() {
        if (talkCooldown > 0 || entity.family().adult()) return false;
        // The turn to the doll is the first beat: a body whose motor another action holds would wait out the whole talk.
        if (entity.motor().current() != null) return false;
        if (!talkEligible(false) || entity.life().hasUrgentNeed()
                || entity.life().nutrition() < 30 || entity.life().mealTicks() > 0) return false;
        if (!Keepsakes.wantsComfort(entity)) return false;
        if (Keepsakes.hasAwakePeerNear(level(), entity, PEER_GUARD_RANGE)) return false;
        PlacedDollEntity doll = Keepsakes.nearestVisibleDoll(level(), entity, TALK_RANGE, true);
        if (doll == null) return false;
        target = doll;
        phase = Phase.TALK;
        elapsed = 0;
        talkTicks = 0;
        talkAddressed = false;
        SurfaceApproach.halt(entity);
        entity.getLookControl().setLookAt(doll, 30, 30);
        return true;
    }

    public boolean canContinue() {
        // The pick is atomic: the item is debited in the same tick the mouth takes it, so the running pick keeps the goal alive
        // (as in CARRY_OFF) until the next tick sees the mouth full and finishes the grab.
        if (phase == Phase.GRAB) return elapsed < CARRY_LIMIT && carryBaseEligible(true)
                && (picking || snatchItem != null && snatchItem.isAlive() && Keepsakes.fond(entity, snatchItem.doll()));
        if (phase == Phase.TALK) {
            return talkTicks < TALK_TICKS && elapsed < TALK_TICKS + 40
                    && talkEligible(true) && !entity.life().hasUrgentNeed()
                    && entity.life().nutrition() >= 30 && entity.life().mealTicks() == 0
                    && target != null && target.isAlive() && !target.isRemoved() && !target.isInWater()
                    && Keepsakes.kinDoll(entity, target.doll())
                    && entity.distanceToSqr(target) <= (TALK_RANGE + 0.5) * (TALK_RANGE + 0.5)
                    && !Keepsakes.hasAwakePeerNear(level(), entity, PEER_GUARD_RANGE);
        }
        if (phase != Phase.CARRY_OFF) return false;
        if (elapsed >= CARRY_LIMIT || !carryEligible(true)) return false;
        if (placing || picking) return true;
        if (!carried().isEmpty()) {
            return !entity.blockPosition().equals(blockedDropAt) && ownBed() != null;
        }
        return target != null && target.isAlive() && !target.isInWater() && Keepsakes.fond(entity, target.doll());
    }

    public void tickGoal() {
        if (!canContinue()) {
            stop();
            return;
        }
        elapsed++;
        if (phase == Phase.GRAB) {
            tickGrab();
        } else if (phase == Phase.TALK) {
            tickTalk();
        } else if (picking) {
            tickFetch();
        } else if (placing || !carried().isEmpty()) {
            tickCarryAndSetDown();
        } else {
            tickFetch();
        }
    }

    private void tickTalk() {
        SurfaceApproach.halt(entity);
        entity.getLookControl().setLookAt(target, 30, 30);
        if (!talkAddressed) {
            float yaw = SurfaceApproach.yaw(entity.position(), target.position());
            if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) > Face.FACE_ARRIVED) {
                if (entity.motor().owner() != this || entity.motor().current() == null) {
                    entity.motor().run(this, new Face(yaw));
                }
                return;
            }
            talkAddressed = true;
            talkTicks = 0;
            var talk = Facts.of("");
            Performances.play(entity, "joy.guard_keepsake", talk);
            emitBeat("address", Performances.face("joy.guard_keepsake", talk), "doll_talk", "ground", 0,
                    "doll=" + target.doll().getItem());
            return;
        }
        talkTicks++;
        if (talkTicks >= TALK_TICKS) {
            talkCooldown = talkRepeatGap();
            finish();
        }
    }

    /** How long a child waits before it speaks to a doll again; the same after a talk it never got to give. */
    private int talkRepeatGap() {
        return 600 + Math.round((100 - entity.life().personality().attachment()) * 6f);
    }

    /** A doll this body keeps right now: in its mouth, or lying beside it (the derived ownership of {@link Keepsakes}). */
    public static boolean keepsDoll(YukkuriEntity body) {
        var stack = body.component(YukkuriComponents.MOUTH).stack(Purpose.KEEPSAKE);
        if (!stack.isEmpty() && Keepsakes.fond(body, stack)) return true;
        return Keepsakes.nearestBeside((ServerLevel) body.level(), body, Keepsakes.WITH_RADIUS) != null;
    }

    /** Whether this body could take a doll for itself: an empty mouth and a nest to carry it to. */
    public boolean canSnatch() { return ownBed() != null && mouth().freeForExternalWork(); }

    /** Whether this body is on its way to that same ownerless doll, the other side of a doll contest. */
    public boolean goingFor(PlacedDollEntity doll) {
        return phase == Phase.CARRY_OFF && target == doll;
    }

    /** The mouth is still free during the notice and approach. Only a live, continuing fetch needs that opening. */
    boolean fetchingDoll() {
        return phase == Phase.CARRY_OFF && target != null && target.isAlive() && canContinue();
    }

    /** The other adult that came for the same ownerless doll and can still stage a contest with this body. */
    private YukkuriEntity dollRival(PlacedDollEntity doll) {
        return level().getEntitiesOfClass(YukkuriEntity.class, doll.getBoundingBox().inflate(5),
                other -> other != entity && other.isAlive() && !other.inert()
                        && other.family().adult() && other.keepsake().goingFor(doll)
                        && other.groupInteraction().cooldown() == 0 && !other.groupInteraction().active()
                        && entity.distanceToSqr(other) <= 25 && entity.hasLineOfSight(other))
                .stream().findFirst().orElse(null);
    }

    /**
     * The doll contest's verdict: the winner picks the doll up and carries it home as if it had come alone, once its smug
     * beat has run; the loser lets this doll be for a while instead of trailing the winner to it.
     */
    public void contested(PlacedDollEntity doll, boolean won, UUID rival) {
        if (!won) {
            // The loser gives up this walk so it cannot trail the winner and take the same doll after the bout.
            cooldown = DONE_COOLDOWN;
            stop();
        } else {
            // The winner keeps facing the rival through the verdict handoff and the claim's own proud clip (T3, rule 6 yaw):
            // holding less than that clip let it start walking mid-gesture, cutting and replaying the proud beat.
            int hold = Math.max(Contest.GLOAT_TICKS, YukkuriAction.PROUD.durationTicks());
            cooldown = hold;
            if (doll.isAlive() && phase == Phase.IDLE && carried().isEmpty()) {
                claimRival = rival;
                beginCarry(doll, hold);
            }
        }
        GameplayLog.event(entity, "keepsake", "contested doll={} won={} rival={} attachment={}",
                doll.getUUID(), won, rival, entity.life().personality().attachment());
    }

    /** Whether the winner's claim line is still waiting to start or still sounding. */
    private boolean claimSpeaking() {
        return entity.hasDelayedLine() || entity.speechBusyUntil() > entity.level().getGameTime();
    }

    /** Sets out for a doll already chosen by a contest, the walk and pick being the ordinary fetch after the gloat beat. */
    private void beginCarry(PlacedDollEntity doll, int waitTicks) {
        target = doll;
        dropSpot = null;
        phase = Phase.CARRY_OFF;
        elapsed = 0;
        noticeTicks = waitTicks;
        picking = false;
        placing = false;
        carryLogged = false;
        dropRefused = false;
        scanWait = 0;
        SurfaceApproach.halt(entity);
        // A contest winner's gloat keeps its gaze on the rival; the doll is looked at once the beat has run.
        if (waitTicks <= 0) entity.getLookControl().setLookAt(doll, 30, 30);
    }

    /** The claim that opens a bout fought over a peer's doll: the taker claims it aloud, and the victim only flinches so its speech clock stays open for the theft cry. */
    public void claim(YukkuriEntity victim) {
        if (phase != Phase.IDLE || !carried().isEmpty()) return;
        Performances.play(entity, "joy.doll_reclaim", Facts.of("doll_snatch_claim"));
        victim.peerCues().offer(entity, self -> {
            self.mind().felt(EmotionEvent.FRIGHTENED);
            Performances.play(self, "fear.doll_snatched", Facts.of(""));
        });
        setPendingBeat(new Beat("claim", "doll_snatch_claim", "peer", "victim=" + victim.getUUID(), level().getGameTime()));
    }

    /**
     * The bullying bout's strike at a body that keeps a doll: the doll is claimed, never hit for. A doll in the victim's mouth
     * changes holders in one step; a doll lying beside it is walked to and picked up by {@link #tickGrab()}.
     * Returns false when there is no doll to take, and the ordinary strike runs.
     */
    public boolean beginSnatch(YukkuriEntity victim) {
        if (victim == entity || phase != Phase.IDLE || !carried().isEmpty()) return false;
        var theirMouth = victim.component(YukkuriComponents.MOUTH);
        var theirDoll = theirMouth.stack(Purpose.KEEPSAKE);
        if (!theirDoll.isEmpty() && Keepsakes.fond(victim, theirDoll)) {
            if (!mouth().canHold(Purpose.KEEPSAKE)) return false;
            boolean moved = theirMouth.handOne(Purpose.KEEPSAKE, one -> {
                mouth().set(Purpose.KEEPSAKE, one);
                return true;
            });
            if (!moved) return false;
            grabbed(victim, "mouth");
            return true;
        }
        PlacedDollEntity loose = Keepsakes.nearestBeside(level(), victim, Keepsakes.WITH_RADIUS);
        if (loose == null || !mouth().canHold(Purpose.KEEPSAKE)) return false;
        snatchItem = loose;
        robbed = victim;
        phase = Phase.GRAB;
        elapsed = 0;
        noticeTicks = 0;
        picking = false;
        SurfaceApproach.halt(entity);
        entity.getLookControl().setLookAt(loose, 30, 30);
        return true;
    }

    private void tickGrab() {
        if (picking) {
            if (entity.motor().owner() == this && entity.motor().current() != null) return;
            picking = false;
            if (!carried().isEmpty()) { grabbed(robbed, "ground"); return; }
            stop();
            return;
        }
        PlacedDollEntity item = snatchItem;
        if (item == null || !item.isAlive()) { stop(); return; }
        entity.getLookControl().setLookAt(item, 30, 30);
        if (ContactGeometry.inMouthReach(entity, item)) {
            if (!mouth().canHold(Purpose.KEEPSAKE)) { stop(); return; }
            SurfaceApproach.stopWalking(entity);
            float yaw = SurfaceApproach.yaw(entity.position(), item.position());
            if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) > Face.FACE_ARRIVED) {
                if (entity.motor().owner() != this || entity.motor().current() == null) {
                    entity.motor().run(this, new Face(yaw));
                }
                return;
            }
            boolean started = entity.motor().run(this, new Pick(dollSource(item), one -> {
                if (!mouth().canHold(Purpose.KEEPSAKE)) return false;
                mouth().set(Purpose.KEEPSAKE, one);
                return true;
            }, YukkuriAction.MOUTH_ITEM_PICK.id()));
            if (started) picking = true; else stop();
            return;
        }
        Vec3 approach = itemStand.by(entity, item.position());
        if (approach == null || SurfaceApproach.walkResult(entity, approach, null, 1.0) == SurfaceApproach.Result.BLOCKED) stop();
    }

    /** The doll has changed holders: the victim's shared theft aftermath, then the taker's own smug beat as it walks off. */
    private void grabbed(YukkuriEntity victim, String where) {
        TreasureLife.aftermath(entity, victim, "doll");
        phase = Phase.CARRY_OFF;
        elapsed = 0;
        noticeTicks = 0;
        claimRival = null;
        carryTicks = 0;
        carryLogged = true;
        picking = false;
        dropSpot = null;
        snatchItem = null;
        robbed = null;
        leaveWait = LEAVE_DELAY;
        emitBeat("grab", "smug", "none", where, 100, "victim=" + victim.getUUID());
        victim.keepsake().robbedBy(entity, where);
    }

    /** The body was robbed of a keepsake it kept; it answers the taker after its own visible reaction has run. */
    public void robbedBy(YukkuriEntity thief, String where) {
        snatchThief = thief;
        answerWait = ANSWER_DELAY;
        setPendingBeat(new Beat("robbed", "doll_stolen", where, "", level().getGameTime()));
    }

    /** The robbed body's own answer, decided by {@link PeerDefense} from its esteem, wariness, size and fighting ability. */
    private void answer() {
        var thief = snatchThief;
        snatchThief = null;
        if (thief == null || !thief.isAlive()) return;
        String decision = Provocation.puffAt(thief, entity);
        if (decision.equals("none")) return;
        String line = "none";
        if (decision.equals("flee")) {
            // LONG replaces the robbed LONG hold so the panic face publishes cleanly and the fleeing cry speaks right after doll_stolen.
            String face = entity.panicFace();
            line = "doll_snatch_flee";
            String spokenEvent = line;
            entity.showWithDeferredLine(null, 0, face, spokenEvent, FaceRules.Tier.LONG, 2,
                    res -> GameplayLog.event(entity, "keepsake", "answer speech decision=flee event={} spoken={}", spokenEvent, res.spoken()));
        } else if (decision.equals("puff_back")) {
            // LONG replaces the robbed LONG hold and blocks PeerDefense.start()'s SHORT generic puff line so the doll-snatch retort speaks.
            String face = "puff_open";
            line = "doll_snatch_defy";
            String spokenEvent = line;
            entity.showWithDeferredLine(YukkuriAction.PUFF, YukkuriAction.PUFF.durationTicks(), face, spokenEvent, FaceRules.Tier.LONG, 2,
                    res -> GameplayLog.event(entity, "keepsake", "answer speech decision=puff_back event={} spoken={}", spokenEvent, res.spoken()));
        } else if (decision.equals("flinch") || decision.equals("cry")) {
            // PeerDefense.receive already showed the startle (a cry face for a young body) and spoke its "afraid".
            line = "afraid";
        }
        setPendingBeat(new Beat("answer", line, "peer", "decision=" + decision, level().getGameTime()));
    }

    /** The taker walks away with the doll it claimed. */
    private void leave() {
        if (carried().isEmpty()) return;
        emitBeat("leave", "happy", "none", "mouth", 100, "");
    }

    /** A doll this body was keeping disappeared without it seeing or hearing it: it looks where the doll had been. */
    private void discoverLoss(Vec3 place) {
        BlockPos at = BlockPos.containing(place);
        Motor.face(entity, SurfaceApproach.yaw(entity.position(), Vec3.atCenterOf(at)));
        String face = entity.life().personality().attachment() >= 60 ? "sad" : "confused";
        emitBeat("pickup_missed", face, "none", "ground", 80, "at=" + GameplayLog.at(Vec3.atCenterOf(at)));
    }

    /**
     * A player takes a placed doll this body keeps. If it sees or hears the take it answers at once: its own owner gets only a
     * teary look, a stranger costs it regard; a body that perceived nothing finds out when it next looks for the doll.
     */
    public static void dollTaken(Player player, PlacedDollEntity doll) {
        var level = (ServerLevel) player.level();
        for (var body : level.getEntitiesOfClass(YukkuriEntity.class, doll.getBoundingBox().inflate(Keepsakes.WITH_RADIUS),
                b -> b.isAlive() && !b.inert() && Keepsakes.fond(b, doll.doll()))) {
            if (Senses.perceives(body, doll.position(), null, Cue.PICKUP_ITEM) != null) body.keepsake().tookDoll(player, doll);
        }
    }

    private void tookDoll(Player player, PlacedDollEntity doll) {
        kept.forget(doll.getUUID());
        boolean owner = entity.pet().owned(player);
        String face = owner ? "teary" : EmotionCourse.onsetFace(entity.mind().feeling().wrongedKind());
        String line = owner ? "" : "treasure_stolen";
        if (!owner) {
            entity.life().personality().treasureTaken(player.getUUID());
            entity.mind().add(15, "treasure_taken");
            entity.mind().feeling().robbed(player.getUUID(), .5f);
        }
        if (!entity.showReaction(face, line, FaceRules.Tier.MEDIUM)) return;
        setPendingBeat(new Beat(owner ? "pickup_owner" : "pickup_taken", line.isEmpty() ? "none" : line, "ground",
                "player=" + player.getUUID(), level().getGameTime()));
    }

    /** The dolls kept beside this body now, by id and place. */
    private Map<UUID, Vec3> keptDolls() {
        var out = new HashMap<UUID, Vec3>();
        for (var doll : level().getEntitiesOfClass(PlacedDollEntity.class, entity.getBoundingBox().inflate(Keepsakes.WITH_RADIUS),
                d -> d.isAlive() && Keepsakes.fond(entity, d.doll()) && entity.distanceToSqr(d) <= Keepsakes.WITH_RADIUS * Keepsakes.WITH_RADIUS))
            out.put(doll.getUUID(), doll.position());
        return out;
    }

    private void tickFetch() {
        if (picking) {
            if (entity.motor().owner() == this && entity.motor().current() != null) return;
            picking = false;
            if (!carried().isEmpty()) {
                elapsed = 0;
                carryTicks = 0;
                carryLogged = false;
                emitBeat("pick_up", "happy", "mine", "mouth", PICK_FACE_TICKS, "doll=" + target.getUUID());
                target = null;
                entity.mind().feeling().resolve(EmotionEvent.TREASURE_STOLEN); // the doll it was robbed of is back in its mouth
                return;
            }
            if (entity.motor().last() instanceof Outcome outcome && outcome.reason() == Reason.NO_CONTACT
                    && target != null && target.isAlive()) {
                return; // item shifted slightly; approach again within elapsed budget
            }
            cooldown = REFUSED_COOLDOWN;
            stop();
            return;
        }
        if (target == null || !target.isAlive()) { stop(); return; }
        boolean claimSpeaking = claimRival != null && claimSpeaking();
        if (noticeTicks > 0 || claimSpeaking) {
            if (noticeTicks > 0) noticeTicks--;
            SurfaceApproach.halt(entity);
            var rival = claimRival == null ? null : level().getEntity(claimRival);
            if (rival instanceof YukkuriEntity body && body.isAlive()) {
                entity.getLookControl().setLookAt(body, 30, 30);
                if (noticeTicks == 0 && !claimSpeaking()) claimRival = null;
            } else {
                entity.getLookControl().setLookAt(target, 30, 30);
                if (noticeTicks == 0) claimRival = null;
            }
            return;
        }
        claimRival = null;
        entity.getLookControl().setLookAt(target, 30, 30);
        if (ContactGeometry.inMouthReach(entity, target)) {
            if (!mouth().freeForExternalWork()) { stop(); return; }
            // Two adults that both came for one ownerless doll settle it by a contest before either takes it.
            var rival = dollRival(target);
            if (rival != null && entity.groupInteraction().contest(rival, new DollPrize(target))) {
                stop();
                return;
            }
            SurfaceApproach.stopWalking(entity);
            float yaw = SurfaceApproach.yaw(entity.position(), target.position());
            if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) > Face.FACE_ARRIVED) {
                if (entity.motor().owner() != this || entity.motor().current() == null) {
                    entity.motor().run(this, new Face(yaw));
                }
                return;
            }
            // The mouth takes the doll only once the line it is to speak (a contest winner's claim) has been said.
            if (entity.hasDelayedLine() || entity.speechBusyUntil() > entity.level().getGameTime()) return;
            boolean started = entity.motor().run(this, new Pick(dollSource(target), one -> {
                if (!mouth().canHold(Purpose.KEEPSAKE)) return false;
                mouth().set(Purpose.KEEPSAKE, one);
                return true;
            }, YukkuriAction.MOUTH_ITEM_PICK.id()));
            if (started) {
                picking = true;
            } else {
                cooldown = REFUSED_COOLDOWN;
                stop();
            }
            return;
        }
        Vec3 approach = itemStand.by(entity, target.position());
        var result = approach == null ? SurfaceApproach.Result.BLOCKED : SurfaceApproach.walkResult(entity, approach, null, 1.0);
        if (result == SurfaceApproach.Result.BLOCKED) {
            cooldown = REFUSED_COOLDOWN;
            stop();
        }
    }

    private void tickCarryAndSetDown() {
        CareBlockEntity bed = ownBed();
        if (bed == null) { stop(); return; }
        carryTicks++;
        if (!carryLogged && carryTicks > PICK_FACE_TICKS) {
            carryLogged = true;
            // The pick's silent signal face is one moment only: the carry activity face takes over when the carry starts.
            if (entity.reactingTo("")) entity.cancelReaction();
            emitBeat("carry", carryFace(), "none", "mouth", 0, "");
        }
        if (dropSpot == null) {
            dropSpot = findDropSpot(bed);
            if (dropSpot == null) {
                cooldown = REFUSED_COOLDOWN;
                stop();
                return;
            }
        }
        if (placing) {
            if (entity.motor().owner() == this && entity.motor().current() != null) return;
            placing = false;
            // An alarm or theft can empty the mouth before the clip releases the doll.
            Entity drop = placeAction.released();
            if (drop != null) {
                if (!carryLogged) {
                    carryLogged = true;
                    emitBeat("carry", carryFace(), "none", "mouth", 0, "");
                }
                String face = entity.life().personality().attachment() >= 60 ? "satisfied" : "closed_smile";
                String line = entity.family().stage() == FamilyLife.Stage.BABY ? "toy" : "thing_san";
                // The evidence is the item that actually left her mouth: its own spot decides the rim distance and the hollow.
                double rimDist = Keepsakes.rimDistance(drop.position(), bed.getBlockPos(), NestDoorway.shape(bed).reach(), bed.centre());
                boolean hollow = NestDoorway.at(entity, drop.position()) != null;
                String detail = String.format(Locale.ROOT, "item=%s at=%s bed=%s bedDist=%.2f hollow=%s",
                        drop.getUUID(), GameplayLog.at(drop.position()), bed.getBlockPos().toShortString(), rimDist, hollow);
                emitForcedBeat("set_down", face, line, "bed", 60, detail);
                cooldown = DONE_COOLDOWN;
                finish();
                return;
            }
            dropRefused = true;
            cooldown = REFUSED_COOLDOWN;
            stop();
            return;
        }

        double dist = dropSpot.stand().subtract(entity.position()).horizontalDistance();
        if (dist > 0.35) {
            var result = SurfaceApproach.walkResult(entity, dropSpot.stand(), null, 1.0);
            if (result == SurfaceApproach.Result.BLOCKED) {
                // Try another rim side before giving up.
                dropSpot = findDropSpot(bed);
                if (dropSpot == null) {
                    cooldown = REFUSED_COOLDOWN;
                    stop();
                }
            }
            return;
        }

        SurfaceApproach.stopWalking(entity);
        float yaw = SurfaceApproach.yaw(entity.position(), dropSpot.dropPoint());
        if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) > Face.FACE_ARRIVED) {
            if (entity.motor().owner() != this || entity.motor().current() == null) {
                entity.motor().run(this, new Face(yaw));
            }
            return;
        }
        if (!carryLogged) {
            carryLogged = true;
            emitBeat("carry", carryFace(), "none", "mouth", 0, "");
            return;
        }
        // A taken doll is put down only after the taker has been shown leaving with it: a short route keeps it in its mouth
        // while the robbed body gives its answer.
        if (leaveWait > 0) return;
        placeAction = new PlaceMouthItem(Purpose.KEEPSAKE, new KeepsakeSite(bed, dropSpot.dropPoint()));
        if (entity.motor().run(this, placeAction)) {
            placing = true;
        } else {
            placeAction = null;
            cooldown = REFUSED_COOLDOWN;
            stop();
        }
    }

    private DropSpot findDropSpot(CareBlockEntity bed) {
        var shape = NestDoorway.shape(bed);
        Vec3 centre = bed.centre();
        double rimReach = shape.reach();
        double mouthOff = Math.max(0.18, MouthPlacement.position(entity).subtract(entity.position()).horizontalDistance());
        Direction front = shape.facing();
        Direction[] order = { front.getOpposite(), front.getClockWise(), front.getCounterClockWise(), front };
        for (Direction dir : order) {
            Vec3 normal = new Vec3(dir.getStepX(), 0, dir.getStepZ());
            Vec3 dropPoint = centre.add(normal.scale(rimReach + RIM_DROP_GAP));
            if (NestDoorway.at(entity, dropPoint) != null) continue;
            if (BlockPos.containing(dropPoint).equals(bed.getBlockPos())) continue;
            if (!ItemContact.hasReleaseSupport(entity, dropPoint.add(0, 0.25, 0))) continue;
            double rimDist = Keepsakes.rimDistance(dropPoint, bed.getBlockPos(), rimReach, centre);
            if (rimDist > SET_DOWN_MAX_RIM_DIST) continue;
            Vec3 rawStand = dropPoint.add(normal.scale(mouthOff));
            Vec3 stand = SurfaceApproach.restingFloor(entity, rawStand);
            if (stand == null || NestDoorway.at(entity, stand) != null || NestDoorway.rimAt(entity, stand) != null) continue;
            if (!SurfaceApproach.canApproach(entity, stand)) continue;
            return new DropSpot(stand, dropPoint);
        }
        return null;
    }

    /** Called by sleep entry (life sleep or fatigue sleep): put down any held doll first, turn to face a nearby doll, and ease unease while sleeping beside it. */
    public void releaseForSleep() {
        if (active()) stop();
        if (!carried().isEmpty()) releaseOnSpot(false);
    }

    public void onSleepTick(int sleepTicks, boolean waking) {
        if (sleepTicks == 1) {
            releaseForSleep();
        }
        if (sleepTicks >= 1 && sleepTicks < 20) {
            PlacedDollEntity doll = Keepsakes.nearestBeside(level(), entity, Keepsakes.BED_RADIUS);
            if (doll != null) {
                float yaw = SurfaceApproach.yaw(entity.position(), doll.position());
                Motor.face(entity, yaw);
                if (sleepTicks == 1) {
                    // Replace any lingering awake reaction (e.g. nuzzle_done) so the sleeping face is honestly "sleep".
                    Performances.play(entity, "body.doll_sleep", Facts.of(""));
                }
            }
            return;
        }
        if (sleepTicks == 20) {
            PlacedDollEntity doll = Keepsakes.nearestBeside(level(), entity, Keepsakes.BED_RADIUS);
            if (doll != null) {
                // The doll's own spot says whether it lies in the nest hollow or on open ground beside her.
                String where = NestDoorway.at(entity, doll.position()) != null ? "bed" : "ground";
                double dist = entity.position().subtract(doll.position()).horizontalDistance();
                float targetYaw = SurfaceApproach.yaw(entity.position(), doll.position());
                float yawDiff = Math.abs(Mth.wrapDegrees(targetYaw - entity.yBodyRot));
                String detail = String.format(Locale.ROOT, "dollDist=%.2f yawDiff=%.1f", dist, yawDiff);
                emitExternalBeat("sleep", "sleep", where, false, detail);
            }
            return;
        }
        if (sleepTicks > 20 && !waking && sleepTicks % 600 == 0) {
            if (Keepsakes.nearestBeside(level(), entity, Keepsakes.BED_RADIUS) != null) {
                entity.mind().soothe(1, "keepsake_sleep");
            }
        }
    }

    private void releaseOnSpot(boolean routeRefused) {
        if (carried().isEmpty() || !entity.isAlive() || entity.level().isClientSide) return;
        if (entity.blockPosition().equals(blockedDropAt)) return;
        if (releaseKeepsake()) {
            blockedDropAt = null;
            if (routeRefused) cooldown = REFUSED_COOLDOWN;
            else scanWait = Math.max(scanWait, 40);
        } else {
            blockedDropAt = entity.blockPosition();
        }
    }

    /**
     * Every doll in the mouth goes down as its placed form where the mouth lets go; a refusal keeps the rest in the mouth.
     * This is the one exit of a keepsake from the mouth ({@link MouthOccupancy}), so a doll never becomes a loose item.
     */
    public boolean releaseKeepsake() {
        while (!carried().isEmpty()) {
            var stack = carried();
            var doll = setDown(entity, stack);
            if (doll == null) return false;
            mouth().takeFirst(Purpose.KEEPSAKE);
            GameplayLog.event(entity, "body", "mouth drop item={} count={} purpose={} drop={}", stack.getItem(),
                    stack.getCount(), Purpose.KEEPSAKE, doll.getUUID());
        }
        return true;
    }

    /** One doll back into the world standing on the ground under the mouth; null when that ground refuses it. */
    private static PlacedDollEntity setDown(YukkuriEntity body, ItemStack stack) {
        Vec3 mouth = MouthPlacement.position(body);
        Vec3 ground = ItemContact.releaseSurface(body, mouth);
        return ground == null ? null : PlacedDollEntity.place((ServerLevel) body.level(), stack, ground,
                SurfaceApproach.yaw(ground, body.position()));
    }

    /** The mouth takes the placed doll itself: what it is, how far past the mouth it stands, and its removal. */
    private Pick.Source dollSource(PlacedDollEntity doll) {
        return new Pick.Source() {
            @Override public ItemStack item() { return doll.isAlive() ? doll.doll() : ItemStack.EMPTY; }
            @Override public double gap(YukkuriEntity body) {
                return ContactGeometry.inMouthReach(body, doll) ? 0
                        : Math.max(1E-3, ContactGeometry.mouthGap(body, doll) - ContactGeometry.GRAB_MARGIN);
            }
            @Override public void take() {
                var left = doll.doll().copy();
                left.shrink(1);
                kept.forget(doll.getUUID());
                if (left.isEmpty()) doll.discard();
                else doll.doll(left);
            }
            @Override public Vec3 at() { return doll.position(); }
        };
    }

    public void stop() {
        boolean refused = dropRefused || elapsed >= CARRY_LIMIT;
        if (!carried().isEmpty() && entity.isAlive() && !entity.level().isClientSide) {
            releaseOnSpot(refused);
        }
        if (entity.motor().owner() == this) entity.motor().cancel(this, "keepsake_stop");
        finish();
    }

    private void finish() {
        if (phase == Phase.TALK && !talkAddressed) {
            // A talk that never reached the doll waits the same gap: re-entering as soon as the body is free again is a loop beside it.
            talkCooldown = talkRepeatGap();
            GameplayLog.limited(entity, "keepsake", "talk_given_up", 200,
                    "talk gave up unaddressed elapsed={} gap={}", elapsed, talkCooldown);
        }
        phase = Phase.IDLE;
        target = null;
        itemStand.clear();
        dropSpot = null;
        elapsed = 0;
        noticeTicks = 0;
        claimRival = null;
        carryTicks = 0;
        talkTicks = 0;
        picking = false;
        placing = false;
        placeAction = null;
        carryLogged = false;
        dropRefused = false;
        talkAddressed = false;
        snatchItem = null;
        robbed = null;
        SurfaceApproach.stopWalking(entity);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Cooldown", cooldown);
        tag.putInt("TalkCooldown", talkCooldown);
        return tag;
    }

    public void load(CompoundTag tag) {
        finish();
        blockedDropAt = null;
        pendingBeat = null;
        cooldown = Math.clamp(tag.getInt("Cooldown"), 0, 24000);
        talkCooldown = Math.clamp(tag.getInt("TalkCooldown"), 0, 24000);
        snatchThief = null;
        leaveWait = 0;
        answerWait = 0;
        kept.clear();
    }

    /** The dry spot beside her own nest's rim: the mouth lets go anywhere but inside the nest hollow. */
    private final class KeepsakeSite implements PlaceMouthItem.Site {
        private final CareBlockEntity bed;
        private final Vec3 dropPoint;

        KeepsakeSite(CareBlockEntity bed, Vec3 dropPoint) {
            this.bed = bed;
            this.dropPoint = dropPoint;
        }

        @Override public Vec3 at() { return dropPoint; }

        @Override public Feasibility mouthAt(YukkuriEntity actor, Vec3 mouth) {
            return NestDoorway.at(actor, mouth) == null ? Feasibility.pass()
                    : Feasibility.of(Reason.NO_ROOM, 0, "mouth_inside_hollow");
        }

        @Override public Entity release(YukkuriEntity actor, ItemStack one) { return setDown(actor, one); }

        @Override public String detail() { return "bed=" + bed.getBlockPos(); }
    }
}
