package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.family.PentUpMath;
import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.FamilyConfig;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.ReproductionEffects;
import io.github.longshou.mcyukkuri.family.SukkiriTimeline;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import java.util.Comparator;
import java.util.EnumSet;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * Adult breeding-period presentation and Alice's rapem sequence, restored from the 八景 ver1.12
 * implementation (start.utf8.hsp label_2616..2624): gauge-driven hunt, target alarm and flight,
 * contact, the staged sukkiri act, reviews, buffet re-targeting and
 * attacker stamina-exhaustion death. FamilyLife owns the sole normal-period clock and all
 * accepted courtship/conception rules. The contact beats use the authored clip markers.
 */
public final class AgitationLife {
    /** ONSET and RELIEF remain readable only to migrate earlier saved presentations. */
    public enum Phase { IDLE, ONSET, RELIEF, HEAT, HEAT_RELIEVED, HEAT_UNMET, RECOVER,
        ALICE_WATCH, ALICE_APPROACH, ALICE_ACT, HELD }
    private enum ReliefRole {
        NONE, HEAT_FATHER, HEAT_MOTHER, FATHER, MOTHER, ALICE;
        boolean withoutHeat() { return this==FATHER||this==MOTHER; }
        boolean heat() { return this==HEAT_FATHER||this==HEAT_MOTHER; }
        boolean mother() { return this==MOTHER||this==HEAT_MOTHER; }
    }
    private static final int HEAT_COOLDOWN = 24_000, ALICE_COOLDOWN = 48_000;
    private static final int FRIGHT_COOLDOWN = 400, EPISODE_LIMIT = 420;
    private static final int RELIEF_TICKS = YukkuriAction.SUKKIRI_AFTER_DAZED.durationTicks();
    private static final int UNMET_TICKS = 100;
    private static final int WATCH_TICKS = 60, APPROACH_LIMIT = 360;
    private static final int MIN_ACT_LOOP = 100, MAX_ACT_LOOP = 160;
    private static final int SETTLE_CHANCE = 4, BUFFET_COOLDOWN = 600;
    /** Hunt is an ordinary want (SOFT); only the pinned act holds URGENT HARD (above corpse smell, below kin protection 85). */
    private static final double HUNT_DESIRE = 76, ACT_DESIRE = 82;
    private final YukkuriEntity entity;
    private Phase phase = Phase.IDLE;
    private int phaseTicks, cooldown, episodeTicks, frightCooldown;
    private int lostSightTicks, stalledTicks, threatCooldown;
    private int actLoopTicks;
    private long phaseStart;
    private boolean controlling, actSettled, rapistEpisode, buffet;
    private ReliefRole reliefRole=ReliefRole.NONE;
    private YukkuriEntity target;
    private Pin pin;
    private final MotorOwner motorOwner = new MotorOwner() {
        @Override public String ownerId() { return Behaviors.ALICE_ACT; }
        @Override public boolean active() {
            return controlling && (phase == Phase.ALICE_APPROACH || phase == Phase.ALICE_ACT || phase == Phase.HELD);
        }
    };
    private Vec3 lastPosition;
    /** The chase to the point behind the fleeing target: one walk through the shared GoTo, restarted when the target's stand moves on. */
    private final GoTo.Travel hunt = new GoTo.Travel();
    private String encounterDescription = "尚无素鸡立记录";

    public AgitationLife(YukkuriEntity entity) { this.entity = entity; }
    public Phase phase() { return phase; }
    public int phaseTicks() { return phase == Phase.HEAT ? FamilyLife.BREEDING_PERIOD_TICKS - entity.family().sexDrive() : phaseTicks; }
    public long presentationStart() {
        if (phase == Phase.ALICE_ACT || phase == Phase.HELD) {
            var clock = phase == Phase.HELD ? target.agitation() : this;
            if (clock.climax()) return clock.phaseStart + clock.actLoopTicks;
        }
        return phaseStart;
    }
    public int cooldown() { return cooldown; }
    public String encounterDescription() { return encounterDescription; }
    public boolean active() { return phase != Phase.IDLE; }
    public boolean activePresentation() {
        // The completion clip is visible while ordinary family clocks and idle decisions continue.
        if (phase == Phase.HEAT_RELIEVED) return entity.isAlive()&&!entity.inert()&&!entity.body().dying()
                &&grounded()&&!entity.isPassenger()&&!entity.isVehicle()&&!entity.isPanicking()&&!entity.isOnFire()
                &&!entity.isInWaterOrBubble()&&!entity.operations().active()&&!entity.isCommandPlaying()
                &&!entity.life().isSleeping()&&entity.life().mealTicks()==0&&entity.motor().current()==null;
        if (phase == Phase.HEAT || phase == Phase.HEAT_UNMET || phase == Phase.RECOVER)
            return (phase != Phase.HEAT || entity.family().inBreedingPeriod()) && available()
                    && !entity.hasReaction() && !entity.mind().active() && !entity.social().active()
                    && !entity.settlement().active() && entity.getNavigation().isDone()
                    && entity.getDeltaMovement().horizontalDistanceSqr() < .000001;
        if (phase == Phase.HELD) return controlling && entity.motor().current() instanceof Pin.Held
                && target.agitation().phase == Phase.ALICE_ACT;
        return controlling && (alicePhase() || phase == Phase.ALICE_ACT);
    }
    public boolean blocksCourtship() {
        return alicePhase() || phase == Phase.ALICE_ACT || phase == Phase.HELD
                || phase == Phase.RECOVER || phase == Phase.HEAT_RELIEVED&&!reliefRole.withoutHeat() || phase == Phase.HEAT_UNMET;
    }
    /** A normal Alice, pending interrupted state or recovering Alice is not a threat. */
    public boolean agitated() { return activePresentation() && (alicePhase() || phase == Phase.ALICE_ACT); }
    private boolean alicePhase() { return phase == Phase.ALICE_WATCH || phase == Phase.ALICE_APPROACH; }
    public String activity() {
        return switch (phase) {
            case HEAT -> Behaviors.BREEDING_PERIOD;
            case HEAT_RELIEVED -> Behaviors.HEAT_RELIEF;
            case HEAT_UNMET -> Behaviors.HEAT_UNMET;
            case RECOVER -> Behaviors.AGITATION_RECOVER;
            case ALICE_WATCH -> Behaviors.ALICE_WATCH;
            case ALICE_APPROACH -> Behaviors.ALICE_APPROACH;
            case ALICE_ACT -> Behaviors.ALICE_ACT;
            case HELD -> Behaviors.RAPEM_HELD;
            default -> Behaviors.IDLE;
        };
    }
    public String expression() {
        return switch (phase) {
            case RECOVER -> entity.getVariant() == YukkuriVariant.ALICE ? "state_recover" : "sleepy";
            case HEAT_UNMET -> "sleepy";
            case ALICE_WATCH, ALICE_APPROACH -> "sukkiri_manic";
            default -> "neutral";
        };
    }
    public YukkuriAction action() {
        return switch (phase) {
            case RECOVER, HEAT_UNMET -> YukkuriAction.DROOP;
            // From the hunt declaration onward the peni stays out (1.12 op2 frames 24/28); the
            // presentation lean supplies the body language on top of the held anatomy pose.
            case ALICE_WATCH -> YukkuriAction.ANATOMY_PENI_EXTEND;
            case ALICE_APPROACH -> YukkuriAction.LOOK_AROUND;
            case ALICE_ACT -> climax() ? YukkuriAction.SUKKIRI_PAIR_CLIMAX : YukkuriAction.SUKKIRI_ALICE_LOOP;
            case HELD -> target.agitation().climax() ? YukkuriAction.SUKKIRI_HELD_CLIMAX : YukkuriAction.SUKKIRI_HELD_LOOP;
            case HEAT_RELIEVED -> reliefAction();
            default -> YukkuriAction.IDLE;
        };
    }
    private int actElapsed() { return (int)(entity.level().getGameTime() - phaseStart); }
    private boolean climax() { return actElapsed() >= actLoopTicks; }
    /** Contact states keep their exact clip even under collision micro-movement. */
    public boolean poseLocked() { return phase == Phase.ALICE_WATCH || phase == Phase.ALICE_ACT || phase == Phase.HELD; }
    private YukkuriAction reliefAction() {
        if(reliefRole==ReliefRole.ALICE)return YukkuriAction.SUKKIRI_AFTER_MANIC;
        if(reliefRole.mother())return YukkuriAction.SUKKIRI_AFTER_TENDER;
        return switch(entity.getVariant()){
            case ALICE -> YukkuriAction.SUKKIRI_AFTER_MANIC;
            case MARISA -> YukkuriAction.SUKKIRI_AFTER_PROUD;
            default -> YukkuriAction.SUKKIRI_AFTER_DAZED;
        };
    }
    /** FamilyLife records a conception that resolved a live heat period. */
    public void markRelieved(boolean mother) {
        if(phase==Phase.HEAT)reliefRole=mother?ReliefRole.HEAT_MOTHER:ReliefRole.HEAT_FATHER;
    }
    /** The completed contact supplies the same start tick to both roles. */
    public void completePair(boolean mother,boolean heat) {
        if(heat)cooldown=Math.max(cooldown,HEAT_COOLDOWN);
        reliefRole=heat?(mother?ReliefRole.HEAT_MOTHER:ReliefRole.HEAT_FATHER):(mother?ReliefRole.MOTHER:ReliefRole.FATHER);
        enter(Phase.HEAT_RELIEVED);
    }

    /** Common maintenance never replaces hunger, growth, pregnancy, body or care ticks. */
    public void clock() {
        if (entity.level().isClientSide) return;
        if (frightCooldown > 0) frightCooldown--;
        if (threatCooldown > 0) threatCooldown--;
        if (phase == Phase.HELD) { tickHeld(); return; }
        if (!entity.isAlive() || !eligible() || entity.inert()) { stop(); return; }
        if (cooldown > 0) cooldown--;
        if (phase == Phase.IDLE && entity.family().inBreedingPeriod()) beginHeat();
        if (!active() && !entity.family().inBreedingPeriod() && available()) {
            var family = entity.family();
            var temper = entity.life().personality().temperament();
            var episode = PentUpMath.episode(family.pentUp(), temper.patient(),
                    entity.getVariant() == YukkuriVariant.ALICE && temper.is(Gate.IMPULSIVE),
                    FamilyConfig.NATURAL_PAIRING.get() || family.partner() != null, cooldown, family.recovery());
            if (episode == PentUpMath.Episode.HEAT && family.beginBreedingPeriod()) beginHeat();
        }
        if (phase == Phase.HEAT) {
            // Meals, care, threats and handling hide this cue without clearing FamilyLife's timer.
            if (!entity.family().inBreedingPeriod()) {
                cooldown = Math.max(cooldown, HEAT_COOLDOWN);
                enter(reliefRole.heat() ? Phase.HEAT_RELIEVED : Phase.HEAT_UNMET);
            } else {
                phaseStart = entity.level().getGameTime() - phaseTicks();
                // While actually standing in the idle observation cue, the period occasionally voices itself.
                if (activePresentation() && entity.level().getGameTime() % 320 == 0 && entity.getRandom().nextInt(2) == 0)
                    entity.speak("heat_want");
            }
            return;
        }
        if (phase == Phase.HEAT_RELIEVED) {
            phaseTicks=(int)(entity.level().getGameTime()-phaseStart);
            if(phaseTicks>=RELIEF_TICKS){
                var finished=reliefRole;
                stop();
                if(finished==ReliefRole.MOTHER)Performances.play(entity, "joy.expecting_mother", Facts.of("expecting"));
                else if(finished==ReliefRole.FATHER)Performances.play(entity, "joy.expecting_father", Facts.of("expecting"));
            }
            return;
        }
        if (phase == Phase.HEAT_UNMET) {
            if (phaseTicks == 0) entity.speak("heat_unmet");
            if (++phaseTicks >= UNMET_TICKS) stop();
            return;
        }
        if (phase == Phase.RECOVER) {
            if (++phaseTicks >= 100) stop();
            return;
        }
        if (alicePhase() || phase == Phase.ALICE_ACT) {
            episodeTicks++;
            // Summoned and freshly loaded bodies may not have received their first grounded physics step.
            // Only that missing support gets a bounded grace period; water, handling, sleep and other danger do not.
            boolean landingGrace = !controlling && episodeTicks <= 40 && !grounded() && available(false);
            // A real pounce takes travel time; the act has its own bounded duration once contact succeeds.
            if (episodeTicks > EPISODE_LIMIT && phase != Phase.ALICE_ACT || !available() && !landingGrace) stop();
        }
    }

    /** The held victim is monitored from here even before its own goal claims the move flag. */
    private void tickHeld() {
        var attacker = target;
        if (!entity.isAlive() || attacker == null || !attacker.isAlive() || attacker.level() != entity.level()
                || attacker.agitation().phase() != Phase.ALICE_ACT || !heldAvailable()
                || !(entity.motor().current() instanceof Pin.Held)) { release(); return; }
        entity.getNavigation().stop();
    }

    private boolean heldAvailable() {
        return !entity.inert() && !entity.isPassenger() && !entity.isVehicle() && !entity.isInWaterOrBubble()
                && !entity.isOnFire() && !entity.operations().active() && !entity.isCommandPlaying()
                && !entity.pet().busy() && !entity.life().sedated() && !entity.life().isSleeping();
    }

    /** Goal-side held presentation: pinned face-forward, bobbing with each thrust (1.12 label_2624). */
    private void tickHeldGoal() {
        var attacker = target;
        if (attacker == null || !attacker.isAlive()) { release(); return; }
        entity.getNavigation().stop();
        // The pinned body keeps facing away from the hunter; no look-back.
        phaseTicks=attacker.agitation().actElapsed();
        // 1.12 struggles every ~20 frames; the 45-tick speech floor spaces the distress lines.
        if (!attacker.agitation().climax() && phaseTicks % 60 == 30) {
            entity.speak("rapem_victim");
            Pin.struggle(entity);
        }
    }

    /** Adult, not a predator, and not shop stock waiting for a buyer (stock never comes into heat; once sold the clock simply resumes). */
    private boolean eligible() {
        return entity.family().pressureEligible()
                && (!alicePhase() && phase != Phase.ALICE_ACT || entity.getVariant() == YukkuriVariant.ALICE);
    }
    private boolean grounded() {
        return entity.onGround() || Math.abs(entity.getDeltaMovement().y) < .09
                && entity.level().getBlockCollisions(entity, entity.getBoundingBox().move(0, -.025, 0)).iterator().hasNext();
    }
    private boolean available() { return available(true); }
    private String unavailable() { return unavailable(true); }
    private boolean available(boolean requireGround) { return unavailable(requireGround) == null; }
    /** The first gate that says this body may not start or keep an episode; null when everything is free. */
    private String unavailable(boolean requireGround) {
        var life = entity.life();
        var brood = entity.family().brood();
        // Mid-act only the hard safety gates apply: the 1.12 act runs to its own stamina cost.
        boolean acting = phase == Phase.ALICE_ACT;
        // A chase she is already running is not dropped for one of her own errands: only danger and the body end it.
        boolean hunting = phase == Phase.ALICE_APPROACH;
        if (!eligible()) return "ineligible";
        if (!entity.isAlive()) return "dead";
        if (entity.inert()) return "no_ai";
        if (entity.isPanicking()) return "panic";
        if (entity.body().dying()) return "dying";
        if (!entity.body().coreIntact()) return "core";
        if (entity.isPassenger() || entity.isVehicle()) return "vehicle";
        if (entity.isLeashed()) return "leashed";
        if (entity.isCommandPlaying()) return "command";
        if (entity.operations().active()) return "operation";
        if (entity.pet().busy()) return "pet_busy";
        String wear = FamilyData.mateWearRefusal(entity, null);
        if (wear != null) return wear;
        if (entity.isInWaterOrBubble()) return "water";
        if (entity.isOnFire()) return "fire";
        // Alice's own active pounce jump (Pin) is part of the chase, never an external airborne interruption.
        boolean pouncing = hunting && pin != null && pin.result() == null && entity.motor().current() == pin;
        if (!acting && !pouncing && requireGround && !grounded()) return "airborne";
        if (entity.waterDistress().active()) return "water_distress";
        if (!acting && entity.status().reactions().active()) return "reaction";
        if (!acting && entity.getHealth() < entity.getMaxHealth() * .8) return "health";
        if (!entity.body().condition().readyForAgitation()) return "condition";
        if (life.isSleeping()) return "sleep";
        if (life.sedated()) return "sedated";
        if (!acting && life.hasUrgentNeed()) return "urgent_need";
        if (!acting && (life.energy() < 30 || life.nutrition() < 40)) return "stamina";
        if (life.mealTicks() != 0) return "meal";
        if (!acting && !life.activity().equals(Behaviors.IDLE)) return "activity";
        if (life.temperature().unsafeSleep()) return "temperature";
        if (entity.family().active()) return "family";
        if (entity.family().awaitingLanding()) return "landing";
        if (entity.family().hasUrgentlyHungryChild()) return "hungry_child";
        if (entity.family().birthDuty()) return "birth_duty";
        if (!(brood == null || brood.cancelled || brood.complete())) return "brood";
        if (entity.careApproach().waiting()) return "care_approach";
        if (!hunting && entity.childhood().active()) return "childhood";
        if (!hunting && entity.house().active()) return "house";
        if (entity.woundComfort().active()) return "wound_comfort";
        if (!hunting && entity.independence().active()) return "independence";
        if (!hunting && entity.habitat().active()) return "habitat";
        if (!hunting && entity.settlement().duties().active()) return "duties";
        if (!hunting && entity.dailyLife().active()) return "daily";
        if (!hunting && entity.groupInteraction().active()) return "group";
        if (!hunting && entity.playLife().active()) return "play";
        if (WildEvents.reserved(entity)) return "wild_event";
        if (!hunting && HomeClaim.holds(entity)) return "home_claim";
        return null;
    }

    /** Pure read-only offers for the body Drive: never mutates state. HeldGoal owns {@link Phase#HELD}. */
    List<Desire> offers() {
        if (!available()) return List.of();
        // Keep the same intentId across ALICE_WATCH -> ALICE_APPROACH -> ALICE_ACT so Drive holds one unbroken execution
        // instead of stopping the pin as a replacement when the act starts; only the tier/strength rises while pinned.
        if (phase == Phase.ALICE_ACT)
            return List.of(Desire.offer("agitation", "hunt", null, ACT_DESIRE, 0, Tier.URGENT, () -> entity.blockPosition(), () -> "alice_act"));
        if (alicePhase())
            return List.of(Desire.offer("agitation", "hunt", null, HUNT_DESIRE, 0, Tier.ORDINARY, () -> entity.blockPosition(), () -> "alice_hunt"));
        if (active() && !reliefRole.withoutHeat() || entity.family().inBreedingPeriod()) return List.of();
        var family = entity.family();
        var temper = entity.life().personality().temperament();
        var episode = PentUpMath.episode(family.pentUp(), temper.patient(),
                entity.getVariant() == YukkuriVariant.ALICE && temper.is(Gate.IMPULSIVE),
                FamilyConfig.NATURAL_PAIRING.get() || family.partner() != null, cooldown, family.recovery());
        if (episode == PentUpMath.Episode.HUNT)
            return List.of(Desire.offer("agitation", "hunt", null, HUNT_DESIRE, 0, Tier.ORDINARY, () -> entity.blockPosition(), () -> "alice_hunt"));
        return List.of();
    }

    boolean begin(Desire offer) {
        if (!available()) return false;
        if (alicePhase() || phase == Phase.ALICE_ACT) {
            controlling = true;
            phaseStart = entity.level().getGameTime() - phaseTicks;
            entity.getNavigation().stop();
            return true;
        }
        if (!"hunt".equals(offer.intentId()) || active() && !reliefRole.withoutHeat() || entity.family().inBreedingPeriod()) return false;
        var family = entity.family();
        var temper = entity.life().personality().temperament();
        var episode = PentUpMath.episode(family.pentUp(), temper.patient(),
                entity.getVariant() == YukkuriVariant.ALICE && temper.is(Gate.IMPULSIVE),
                FamilyConfig.NATURAL_PAIRING.get() || family.partner() != null, cooldown, family.recovery());
        if (episode != PentUpMath.Episode.HUNT) return false;
        begin(Phase.ALICE_WATCH, ALICE_COOLDOWN);
        entity.speak("rapem_hunt");
        controlling = true;
        phaseStart = entity.level().getGameTime() - phaseTicks;
        entity.getNavigation().stop();
        return true;
    }

    boolean canContinueGoal() { return (alicePhase() || phase == Phase.ALICE_ACT) && available(); }
    boolean runningHunt() { return controlling && alicePhase(); }
    private void beginHeat() {
        begin(Phase.HEAT, HEAT_COOLDOWN);
        controlling = false;
        phaseStart = entity.level().getGameTime() - phaseTicks();
        entity.speak("heat_start");
    }
    private void begin(Phase next, int rest) {
        cooldown = Math.max(cooldown, rest);
        episodeTicks = 0;
        enter(next);
    }
    private void enter(Phase next) {
        Phase previous=phase; int previousTicks=phaseTicks;
        var previousTarget=target==null?null:target.getUUID();
        phase = next;
        if (next == Phase.ALICE_APPROACH) pin = null;
        hunt.stop();
        phaseTicks = lostSightTicks = stalledTicks = 0;
        phaseStart = entity.level().getGameTime();
        lastPosition = entity.position();
        if (next == Phase.ALICE_WATCH || next == Phase.ALICE_APPROACH || next == Phase.ALICE_ACT) rapistEpisode = true;
        else if (next == Phase.HEAT || next == Phase.IDLE) rapistEpisode = false;
        if (next != Phase.ALICE_APPROACH && next != Phase.ALICE_ACT) target = null;
        if (next != Phase.HEAT_RELIEVED) reliefRole=ReliefRole.NONE;
        if (controlling) entity.getNavigation().stop();
        if(previous!=next)GameplayLog.limited(entity,"agitation","phase."+next,1200,
                "phase={} -> {} previousTicks={} target={} controlling={} energy={} pentUp={}",
                previous,next,previousTicks,previousTarget,controlling,entity.life().energy(),entity.family().pentUp());
    }
    public void stop() {
        Phase previous=phase; int previousTicks=phaseTicks;
        var previousTarget=target==null?null:target.getUUID();
        // A hunt that dies without a rule of its own ending it names the gate that refused the body: never a catch-all alone.
        String gate = alicePhase() ? unavailable() : null;
        if (gate != null) GameplayLog.limited(entity, "agitation", "pursuit.gate." + gate, 200,
                "pursuit ended by gate={} phase={} ticks={} target={}", gate, phase, phaseTicks, previousTarget);
        if (phase == Phase.ALICE_ACT) interruptAct("素鸡立被打断");
        else if (alicePhase()) giveUpHunt("追击被危险或干预中断");
        if (buffet) buffet = false; // the settled hunter re-hunts almost immediately (1.12 attack_6)
        else if (active()&&!reliefRole.withoutHeat()) cooldown = Math.max(cooldown, rapistEpisode ? ALICE_COOLDOWN : HEAT_COOLDOWN);
        if (phase == Phase.HELD && entity.motor().current() instanceof Pin.Held)
            entity.motor().cancel(entity.motor().owner(), "held_interrupted");
        if (alicePhase()) entity.motor().cancel(motorOwner, "pursuit_interrupted");
        if (controlling) entity.getNavigation().stop();
        controlling = false;
        reliefRole=ReliefRole.NONE;
        // External interruption stops the presentation/active threat, never the normal period clock.
        phase = entity.isAlive() && eligible() && entity.family().inBreedingPeriod() ? Phase.HEAT : Phase.IDLE;
        phaseTicks = episodeTicks = 0;
        target = null;
        lastPosition = null;
        if (phase == Phase.HEAT) phaseStart = entity.level().getGameTime() - phaseTicks();
        if(previous!=Phase.IDLE)GameplayLog.limited(entity,"agitation","stopped."+previous,1200,
                "episode stopped phase={} -> {} target={} previousTicks={} energy={} alive={}",
                previous,phase,previousTarget,previousTicks,entity.life().energy(),entity.isAlive());
    }
    public void interruptContact() {
        if (phase == Phase.ALICE_ACT || phase == Phase.HELD) stop();
    }
    private void releaseGoal() {
        if (alicePhase() || phase == Phase.ALICE_ACT) { stop(); return; }
        // A held victim keeps its forced presentation until release(); the clock-side monitor owns that exit.
        if (phase == Phase.HELD) return;
        // An Alice goal that just entered recovery must release control without cancelling recovery.
        controlling = false;
        target = null;
        lastPosition = null;
    }
    private void tickGoal() {
        if (phase == Phase.HELD) { tickHeldGoal(); return; }
        if ((!alicePhase() && phase != Phase.ALICE_ACT) || !available()) { releaseGoal(); return; }
        phaseTicks = phase == Phase.ALICE_ACT ? actElapsed() : phaseTicks + 1;
        switch (phase) {
            case ALICE_WATCH -> {
                entity.getNavigation().stop();
                if (target == null || !validTarget(target)) target = findTarget();
                if (target != null) entity.getLookControl().setLookAt(target, 20, 20);
                if (phaseTicks >= WATCH_TICKS) {
                    if (target == null) enter(Phase.RECOVER);
                    else enter(Phase.ALICE_APPROACH);
                }
            }
            case ALICE_APPROACH -> approach();
            case ALICE_ACT -> act();
            default -> { }
        }
    }

    private boolean validTarget(YukkuriEntity other) {
        return other != entity && other.isAlive() && other.level() == entity.level() && other.family().adult()
                && !other.body().dying() && other.body().coreIntact()
                && !other.profile().dangerToYukkuri() && !other.inert() && !other.isPassenger() && !other.isVehicle()
                && !other.isCommandPlaying() && !other.operations().active() && !other.pet().busy() && FamilyData.mateWearRefusal(entity, other) == null
                && !other.family().laboring() && !other.family().birthDuty()
                && !other.life().sedated() && !other.life().isSleeping() && !other.isInWaterOrBubble()
                && !other.isOnFire() && !other.agitation().agitated() && !other.agitation().held()
                && entity.distanceToSqr(other) <= 144;
    }
    public boolean held() { return phase == Phase.HELD; }
    /** The victim is pinned: the one irreversible stretch, bound until it ends (the hunt before it is only a want and yields). */
    boolean pinned() { return controlling && phase == Phase.ALICE_ACT; }
    /** She is out after a target: her own errands and leisure wait until the hunt is over. */
    public boolean hunting() { return phase == Phase.ALICE_APPROACH; }
    private YukkuriEntity findTarget() {
        return entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(12), this::validTarget)
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }

    /** The victim notices the hunter and flees (1.12 rapo_1 alarm, rapo_2 flight). */
    public void threatenedBy(YukkuriEntity attacker) {
        if (entity.level().isClientSide || phase == Phase.HELD || threatCooldown > 0
                || !entity.isAlive() || attacker == null || !attacker.isAlive() || attacker.level() != entity.level()) return;
        boolean first = frightCooldown <= 0;
        frightCooldown = FRIGHT_COOLDOWN;
        threatCooldown = 120;
        if (first) entity.speak("rapem_alarm");
        else if (entity.getRandom().nextInt(3) == 0) entity.speak("rapem_flee");
        entity.frightenFrom(attacker); // panic and run
    }

    /** Attacker-side throttle around the victim's alarm; renews the flight while the chase lasts. */
    private void threaten(YukkuriEntity victim) {
        if (phaseTicks % 40 != 1) return;
        if (entity.distanceToSqr(victim) > 64 || !entity.hasLineOfSight(victim)) return;
        victim.agitation().threatenedBy(entity);
        // Adults in plain sight of the hunt startle and back off as well.
        for (var witness : entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8),
                other -> other != entity && other != victim && other.isAlive() && other.family().adult()
                        && !other.profile().dangerToYukkuri() && other.hasLineOfSight(entity)))
            witness.agitation().threatenedBy(entity);
    }

    /** Contact made: pin the victim face-forward and take it from behind (1.12 label_2623). */
    private void beginAct() {
        enter(Phase.ALICE_ACT);
        actLoopTicks = SukkiriTimeline.cycles(MIN_ACT_LOOP + entity.getRandom().nextInt(MAX_ACT_LOOP - MIN_ACT_LOOP + 1),
                SukkiriTimeline.ALICE_CYCLE);
        actSettled = false;
        entity.getNavigation().stop();
        target.agitation().holdBy(entity);
        entity.speak("rapem_act");
        GameplayLog.event(entity,"agitation","act timeline target={} loopTicks={} requiredTicks={}",
                target.getUUID(),actLoopTicks,actLoopTicks+SukkiriTimeline.PEAK_END);
        encounterDescription = "已从背后压制目标，素鸡立进行中";
    }

    private void approach() {
        if (target == null) target = findTarget(); // a restored episode never restores a stale entity reference
        if (target == null || !validTarget(target) || phaseTicks >= APPROACH_LIMIT) {
            giveUpHunt("目标脱离或追击超时，未接触");
            enter(Phase.RECOVER);
            return;
        }
        entity.getLookControl().setLookAt(target, 20, 20);
        if (pin != null && pin.result() == null) {
            if (pin.contact()) beginAct();
            return;
        }
        threaten(target);
        // The mount is taken from behind (1.12 pins the body and leans on its back): steer to the
        // point behind the fleeing target, or beside it when its back is to a wall, not to the target itself.
        var rear = Pin.stand(entity, target);
        var candidate = new Pin(entity, target, MAX_ACT_LOOP + SukkiriTimeline.PEAK_END);
        if (candidate.withinReach(entity) && (pin == null || pin.changed(entity))) {
            pin = candidate;
            hunt.stop();
            if (!entity.motor().run(motorOwner, pin)) {
                var refusal = entity.motor().refusal();
                pin.refused(entity, refusal != null ? refusal : new Outcome.Interrupted(entity.motor().startRefusal().reason()));
            }
            return;
        }
        if (entity.hasLineOfSight(target)) {
            lostSightTicks = 0;
            hunt.tickAgainst("hunt_rear", entity, rear, 1.7, () -> candidate.withinReach(entity), target);
            // No way up to it just now: the walk reopens when either body moves; the stall count ends a hunt that stays shut.
        } else {
            hunt.stop();
            entity.getNavigation().stop();
            if (++lostSightTicks >= 60) { giveUpHunt("追击中失去视线，未接触"); enter(Phase.RECOVER); }
            return;
        }
        if (phaseTicks % 20 == 0) {
            if (lastPosition != null && entity.position().distanceToSqr(lastPosition) < .04) stalledTicks += 20;
            else stalledTicks = 0;
            lastPosition = entity.position();
            if (stalledTicks >= 80) { giveUpHunt("追击停滞，未接触"); enter(Phase.RECOVER); }
        }
    }

    private void act() {
        if (target == null || !target.isAlive() || target.level() != entity.level() || !target.agitation().held()
                || pin == null || !pin.contact() || !target.agitation().heldAvailable()) {
            interruptAct("目标在动作中脱离");
            return;
        }
        entity.getNavigation().stop();
        // 1.12 spends 体力200 across the act; exhaustion death is checked at completion.
        int duration=actLoopTicks+SukkiriTimeline.PEAK_END;
        if (phaseTicks % 20 == 0) entity.life().spendEnergy(18f / (duration / 20));
        if (phaseTicks == actLoopTicks / 2) entity.speakCue("rapem_moan");
        int climaxTick=phaseTicks-actLoopTicks;
        var beat=SukkiriTimeline.beatAt(climaxTick);
        if (beat != null) {
            GameplayLog.event(entity,"agitation","finale beat={} line={} admitted={} ticks={} climaxTick={}",
                    beat.marker,beat.line,entity.speakSynchronizedCue(beat.line),phaseTicks,climaxTick);
            if (beat == SukkiriTimeline.Beat.BUILD) target.speakCue("rapem_victim_climax");
            if (beat == SukkiriTimeline.Beat.RELEASE && entity.level() instanceof ServerLevel level) {
                ReproductionEffects.release(level,entity,target);
                GameplayLog.event(entity,"agitation","act release effect target={} ticks={} droplets=8 hearts=2",target.getUUID(),phaseTicks);
            }
        }
        if (climaxTick == SukkiriTimeline.Beat.RELEASE.tick + 10) settle();
        if (phaseTicks >= duration) finishAct();
    }

    /** The single 1/4 draw (1.12 子作り roll) decides whether this act leaves a stem burden. */
    private void settle() {
        if (!(entity.level() instanceof ServerLevel level)) return;
        var data = FamilyData.get(level);
        String refusal = data.aftermathRefusal(target, entity);
        if (refusal != null) {
            encounterDescription = refusal;
            GameplayLog.event(entity,"agitation","outcome refused target={} reason={}",target==null?null:target.getUUID(),refusal);
            return;
        }
        int roll=entity.getRandom().nextInt(SETTLE_CHANCE);
        if (roll != 0) {
            encounterDescription = "本轮素鸡立未产生胎次";
            GameplayLog.event(entity,"agitation","outcome target={} roll={} denominator={} created=false",
                    target.getUUID(),roll,SETTLE_CHANCE);
            return;
        }
        // Fear is visible immediately. Running away ends the real pin, so that waits for release.
        actSettled = data.createAftermath(target, entity) != null;
        encounterDescription = actSettled ? "素鸡立已结算：受袭者获得茎生胎次" : "最终胎次或人口检查拒绝，未产生胎次";
        GameplayLog.event(entity,"agitation","outcome target={} roll={} denominator={} created={}",
                target.getUUID(),roll,SETTLE_CHANCE,actSettled);
    }

    private void finishAct() {
        boolean settled = actSettled;
        YukkuriEntity victim = target;
        entity.motor().cancel(motorOwner, "act_complete");
        entity.family().completedContact(victim, false);
        GameplayLog.event(entity,"agitation","contact ended target={} settled={} energy={} ticks={}",
                victim.getUUID(),settled,entity.life().energy(),phaseTicks);
        if (entity.getRandom().nextBoolean()) entity.speak(settled && entity.life().energy() >= 25f ? "rapem_review_good" : "rapem_review_bad");
        // A settled hunter can have a shorter cooldown; a new episode still needs fresh pressure.
        if (settled && entity.getRandom().nextInt(3) == 0) {
            entity.speak("rapem_buffet");
            buffet = true;
            cooldown = Math.min(cooldown, BUFFET_COOLDOWN);
        }
        reliefRole=ReliefRole.ALICE;
        enter(Phase.HEAT_RELIEVED);
        // 1.12 すっき死: an exhausted body does not survive its own completion.
        if (entity.isAlive() && entity.life().energy() < 12) {
            entity.markSukkiriExhaustion();
            entity.body().terminalKill(entity.level().damageSources().generic(), false, false);
        }
    }

    private void interruptAct(String reason) {
        encounterDescription = actSettled ? encounterDescription + "；" + reason : reason + "，未结算";
        YukkuriEntity victim = target;
        GameplayLog.limited(entity,"agitation","contact.interrupted",200,
                "contact interrupted target={} reason={} ticks={} settled={} pentUp={}",
                victim==null?null:victim.getUUID(),reason,phaseTicks,actSettled,entity.family().pentUp());
        // Cancel the owner's Pin. Its peer execution ends at the same boundary.
        entity.motor().cancel(motorOwner, "act_interrupted");
        entity.speak("heat_refuse"); // 1.12 発情10: anger at whoever spoiled the sukkiri time
        enter(Phase.RECOVER);
    }

    private void giveUpHunt(String reason) {
        encounterDescription = reason;
        GameplayLog.limited(entity,"agitation","pursuit.stopped",1200,
                "pursuit stopped target={} reason={} phase={} ticks={} lostSightTicks={} stalledTicks={} pentUp={}",
                target==null?null:target.getUUID(),reason,phase,phaseTicks,lostSightTicks,stalledTicks,entity.family().pentUp());
    }

    /** Victim-side entry: pinned face-forward by the hunter (1.12 相互れいぽうキャッチ). */
    public void holdBy(YukkuriEntity attacker) {
        if (entity.level().isClientSide || attacker == null || !attacker.isAlive()) return;
        phase = Phase.HELD;
        reliefRole=ReliefRole.NONE;
        controlling = true;
        target = attacker;
        phaseTicks = 0;
        phaseStart = entity.level().getGameTime();
        entity.getNavigation().stop();
        entity.speak("rapem_victim");
        GameplayLog.event(entity,"agitation","held attacker={} energy={}",attacker.getUUID(),entity.life().energy());
    }

    /** Victim-side release; a body left without a settled burden says it survived (1.12 発情9). */
    private void release() {
        if (phase != Phase.HELD) return;
        var attacker = target;
        // The victim reads the end from the hunter it sees: its act ran out (relieved) rather than being broken off.
        boolean completed = attacker != null && attacker.agitation().phase() == Phase.HEAT_RELIEVED;
        boolean settled = attacker != null && attacker.agitation().actSettled;
        float energyBefore=entity.life().energy();
        if (entity.motor().current() instanceof Pin.Held) entity.motor().cancel(entity.motor().owner(), "held_released");
        controlling = false;
        target = null;
        phase = entity.isAlive() && eligible() && entity.family().inBreedingPeriod() ? Phase.HEAT : Phase.IDLE;
        phaseTicks = 0;
        if (!settled) {
            entity.speak("rapem_victim_safe");
            entity.pet().addStress(8);
            entity.life().spendEnergy(6);
        } else if (ReactionSpeech.rapemVictimSpeaksAfter(entity.life().personality().temperament())) {
            entity.speak("rapem_victim_after");
        }
        GameplayLog.event(entity,"agitation","released attacker={} settled={} completed={} phase={} energy={} -> {}",
                attacker == null ? null : attacker.getUUID(),settled,completed,phase,energyBefore,entity.life().energy());
        if ((completed || settled) && attacker != null && attacker.isAlive() && attacker.level() == entity.level()) entity.frightenFrom(attacker);
    }

    /** Clients receive only a presentation phase, clock and currently visible target; decisions stay here. */
    public CompoundTag state() {
        var tag = new CompoundTag();
        tag.putString("Phase", activePresentation() ? phase.name() : Phase.IDLE.name());
        tag.putLong("Start", phaseStart);
        tag.putInt("TargetId", activePresentation() && target != null && (alicePhase() || phase == Phase.ALICE_ACT || phase == Phase.HELD)
                ? target.getId() : -1);
        return tag;
    }
    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Version", 5); tag.putString("Phase", phase.name()); tag.putInt("PhaseTicks", phaseTicks());
        tag.putInt("Cooldown", cooldown);
        tag.putInt("EpisodeTicks", episodeTicks); tag.putInt("FrightCooldown", frightCooldown);
        tag.putBoolean("ActSettled", actSettled); tag.putString("ReliefRole",reliefRole.name());
        tag.putString("EncounterDescription", encounterDescription);
        return tag;
    }
    public void load(CompoundTag tag) {
        controlling = false;
        pin = null;
        target = null;
        lastPosition = null;
        threatCooldown = 0;
        rapistEpisode = false;
        buffet = false;
        actSettled = tag.getBoolean("ActSettled");
        reliefRole=ReliefRole.NONE;
        String savedDescription = tag.getString("EncounterDescription");
        encounterDescription = savedDescription.isEmpty() ? "尚无素鸡立记录" : savedDescription.substring(0, Math.min(160, savedDescription.length()));
        try { phase = Phase.valueOf(tag.getString("Phase")); }
        catch (IllegalArgumentException ignored) { phase = Phase.IDLE; }
        // Brief resolution states from an interrupted session resume as ordinary recovery; the beats are missed, not replayed.
        if(phase==Phase.HEAT_RELIEVED){
            String savedRole=tag.getString("ReliefRole");
            phase=savedRole.equals("FATHER")||savedRole.equals("MOTHER")?Phase.IDLE:Phase.RECOVER;
        }
        if(phase==Phase.HEAT_UNMET)phase=Phase.RECOVER;
        // Neither side of an act is reconstructed from a saved pose; the visible hunt may resume.
        if (phase == Phase.ALICE_ACT || phase == Phase.HELD) phase = Phase.RECOVER;
        if (phase == Phase.ONSET || phase == Phase.RELIEF) {
            // Earlier versions saved an isolated short animation. Migrate it once into the sole
            // family timer, preserving any already-saved remaining time rather than restarting it.
            var brood = entity.family().brood();
            if (eligible() && entity.family().sexDrive() == 0 && entity.family().recovery() == 0
                    && (brood == null || brood.cancelled || brood.complete())) entity.family().beginBreedingPeriod();
            phase = entity.family().inBreedingPeriod() ? Phase.HEAT : Phase.IDLE;
        }
        if (phase == Phase.HEAT && !entity.family().inBreedingPeriod()) phase = Phase.IDLE;
        if (phase == Phase.IDLE && entity.family().inBreedingPeriod()) phase = Phase.HEAT;
        if (!eligible()) phase = Phase.IDLE;
        phaseTicks = Math.clamp(tag.getInt("PhaseTicks"), 0, 359);
        cooldown = Math.clamp(tag.getInt("Cooldown"), 0, ALICE_COOLDOWN);
        episodeTicks = Math.clamp(tag.getInt("EpisodeTicks"), 0, EPISODE_LIMIT);
        frightCooldown = Math.clamp(tag.getInt("FrightCooldown"), 0, FRIGHT_COOLDOWN);
        lostSightTicks = stalledTicks = 0;
        phaseStart = entity.level().getGameTime() - phaseTicks();
        if (active()) { rapistEpisode = alicePhase() || phase == Phase.ALICE_ACT; cooldown = Math.max(cooldown, rapistEpisode ? ALICE_COOLDOWN : HEAT_COOLDOWN); }
    }

    /** Drive executor for Alice's hunt and pinned act. Only the pinned act is bound HARD; the hunt before it yields. */
    public static final class BehaviorGoal extends DriveGoal {
        private final YukkuriEntity entity;
        public BehaviorGoal(YukkuriEntity entity) { super(entity); this.entity = entity; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override protected boolean eligible() { return true; }
        @Override protected List<Desire> wants() { return entity.agitation().offers(); }
        @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) { return entity.agitation().begin(offer.desire()); }
        @Override public boolean stillValid() { return entity.agitation().canContinueGoal(); }
        @Override protected boolean interruptible() { return BehaviorContinuity.emergency(entity) || !entity.agitation().pinned(); }
        @Override public Commitment commitment() {
            var life = entity.agitation();
            return life.pinned() ? Commitment.HARD : life.runningHunt() ? Commitment.SOFT : Commitment.NONE;
        }
        @Override public Step advance() { entity.agitation().tickGoal(); return Step.RUNNING; }
        @Override public void end(String reason) { entity.agitation().releaseGoal(); }
    }

    /** Claims MOVE/LOOK above family errands so a seized body cannot be walked away mid-act. */
    public static final class HeldGoal extends Goal {
        private final YukkuriEntity entity;
        public HeldGoal(YukkuriEntity entity) { this.entity = entity; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return entity.agitation().held(); }
        @Override public boolean canContinueToUse() { return entity.agitation().held(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() { entity.agitation().tickHeldGoal(); }
    }
}
