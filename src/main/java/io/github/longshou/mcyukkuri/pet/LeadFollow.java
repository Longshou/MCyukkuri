package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.geom.LeadPace;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The body's own answers to a lead (docs/features/care-and-life.md), one executor of its chooser. The lead itself stays vanilla's: the
 * close-range follow and, past 6 blocks, the elastic pull and the break at 10; the offers here are only what the body chooses to do on
 * top of it, each made from facts the passive clock {@link #observe} keeps and read-only:
 * <ul>
 * <li>{@link Mode#PET_ON}, {@link Mode#HURRY}, {@link Mode#TURN}: an owner's pet answers the lead, hop-runs to catch up when it trails
 * beyond its comfort (a hurried face, an alarmed one when the rope goes taut, relief once it is close again; a frail or baked body
 * keeps its walk), and at a turn of the owner's way either waits or wanders a few steps aside;</li>
 * <li>{@link Mode#SNAP_ON}, {@link Mode#STRAIN}, {@link Mode#SPENT}, {@link Mode#LEAVE}: an unowned individual on a player's lead
 * answers the snap-on, strains in bouts (each bout costs energy, so the bouts get shorter, shorter-reaching and rarer, and end for good at
 * the tired line, after which the lead only tows it), and when the lead comes off the fearful bolts and looks back, the bold huffs off and
 * the friendly lingers.</li>
 * </ul>
 * Every run ends: the hop when it has caught up, a bout by its tick budget, the taut distance or an interruption, a turn by its clip
 * length, the leaving on arrival, a blocked step or {@link #LEAVE_TICKS}, everything when the lead comes off. A beat whose line cannot be
 * said inside its face hold is shown face-only; it is never dropped for a busy speech clock. While the executor holds the body, vanilla's
 * own follow is not run ({@link #holdsBody}). Bodies and positions are only ever driven through the navigation and shared faces.
 */
public final class LeadFollow extends DriveGoal {
    /** What the body is doing about the lead; each is one offer id of the pet's chooser. */
    enum Mode { PET_ON, HURRY, TURN, SNAP_ON, STRAIN, SPENT, LEAVE }

    private static final int FIRST_BOUT_DELAY = 35, HURRY_GAP = 100, ALARM_GAP = 80, HURRY_HOLD = 20, RETRY = 10, RELIEF_PATIENCE = 60, RELIEF_HARD_CAP = 200;
    private static final double ANSWER_WANT = 85, LEAD_WANT = 80, TAUT_WANT = 60;
    /** Past the elastic pull: at this distance the body is being dragged, not leaning on the lead. */
    private static final double BOUT_ABORT_DISTANCE = LeadPace.ELASTIC + .6;
    private static final double SUSTAINED_PULL_DISTANCE = LeadPace.ELASTIC + .5;
    private static final double TURN_RANGE_SQR = 16;
    /** Blocks a released body puts between itself and the lead holder, and ticks the leaving may take before it ends. */
    private static final double LEAVE_DISTANCE = 3;
    private static final int LEAVE_TICKS = 120;

    private final YukkuriEntity animal;

    // ---- facts the passive clock keeps (never a commit) ----
    private UUID holder;
    private boolean trailing, hopping, petAnswered;
    private int stillTicks;
    private Vec3 lastAt;
    private boolean turnPending;
    private Vec3 turnHeading;
    private long turnUntil;
    private boolean snapped, armed, struggled, spentSaid, strayAttached;
    private long nextBout, retryAt;
    private UUID strayHolder;
    private Vec3 strayPoint;
    private int leave;
    private long leaveUntil;
    private boolean leaveAnswered;
    private int ownLine = -1;
    private long ownLineAt = Long.MIN_VALUE / 2, hurryAt = Long.MIN_VALUE / 2, alarmAt = Long.MIN_VALUE / 2;

    // ---- the run in hand ----
    private Mode mode;
    private boolean hurried, alarmed, shown, waits, finished;
    private int reliefWaited, reliefTries;
    private long boutEnd;
    private double boutFrom, boutNow;
    private Vec3 stand, turnAside, leaveTarget;
    private String endReason;

    public LeadFollow(YukkuriEntity animal) {
        super(animal);
        this.animal = animal;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    // ---- the passive clock: facts only ----

    /** Per tick, whoever holds the lead (null: none): who it is, whether the body trails, and when a stray was leashed or let go. */
    void observe(Entity heldBy) {
        var player = heldBy instanceof Player p ? p : null;
        var id = player == null ? null : player.getUUID();
        if (!Objects.equals(id, holder)) {
            resetFacts();
            holder = id;
        }
        boolean stray = player != null && animal.status().identity().free();
        if (stray) {
            if (!strayAttached) {
                strayAttached = true;
                strayHolder = id;
                leave = 0;
            }
            strayPoint = player.position();
        } else if (strayAttached) released(heldBy);
        if (player != null && !stray && animal.pet().ownedBy(id)) follows(player);
        else trailing = hopping = false;
    }

    private void resetFacts() {
        trailing = hopping = petAnswered = snapped = armed = struggled = spentSaid = false;
        lastAt = null;
        stillTicks = 0;
        nextBout = retryAt = 0;
    }

    /** What the close-range follow of an owner's pet is doing: past its comfort it trails, until it has caught up or stood still. */
    private void follows(Player owner) {
        var personality = animal.life().personality();
        double comfort = LeadPace.comfort(BodyAbility.growthPace(animal), personality.attachment(), personality.boldness());
        // The exit that never depends on where vanilla's follow happens to stop: a body that has stood still has caught up as far as the lead lets it.
        var at = animal.position();
        if (lastAt == null || at.distanceToSqr(lastAt) >= 1e-4) stillTicks = 0;
        else if (trailing) stillTicks++; // waiting beside its owner is not standing still behind it
        lastAt = at;
        trailing = unoccupied() && !LeadPace.settled(stillTicks) && LeadPace.trailing(trailing, animal.distanceTo(owner), comfort);
        hopping = trailing && !BodyAbility.cannotSpring(animal) && animal.childhood().canJump();
    }

    /** The lead came off a stray (right-click, a broken lead or a pick-up): how it leaves is read here, done by {@link Mode#LEAVE}. */
    private void released(Entity heldBy) {
        strayAttached = false;
        if (heldBy instanceof Player) { leave = 0; strayHolder = null; return; } // ownership took the lead over
        var personality = animal.life().personality();
        var traits = personality.temperament();
        int fear = strayHolder == null ? 0 : personality.fear(strayHolder);
        boolean scared = traits.is(Gate.TIMID) || fear >= 50;
        boolean bold = personality.friendliness() < 60 && traits.is(Gate.BOLDISH);
        leave = scared ? 1 : bold ? 2 : 3;
        leaveTarget = leave == 3 ? null : awayStand();
        leaveUntil = animal.level().getGameTime() + LEAVE_TICKS;
        stand = null;
        leaveAnswered = leaveAnswer(); // said as the lead comes off: one that flees from the holder never gets to the walk
    }

    /** The owner turned at {@code direction}: an owner's pet at its side may answer it (the passive clock only records the turn). */
    void ownerTurned(Vec3 direction) {
        turnPending = true;
        turnHeading = direction;
    }

    /** Whether the owner's lead is still the pet's (a player or a resident; a fence knot only tethers it). */
    private LivingEntity ownerHolder() {
        return animal.getLeashHolder() instanceof LivingEntity who && animal.pet().care().walk().onOwnerLead() ? who : null;
    }

    /** Held by a body of its own accord: vanilla's follow stands aside. */
    public boolean holdsBody() {
        var held = animal.drive().held();
        return held != null && held.executor() == this;
    }

    /** What vanilla's close-range follow would already do: only while it is free to follow, never over a need, a meal, sleep, a lock or a panic.
     *  A hop's airborne ticks are still the same run. */
    private boolean unoccupied() {
        return !animal.life().hasUrgentNeed() && !animal.pet().busy() && animal.life().mealTicks() == 0 && !animal.isCommandPlaying()
                && !animal.operations().active() && !animal.isPanicking() && !animal.life().isSleeping()
                && !animal.isPassenger();
    }

    /** {@link #unoccupied} and standing on the ground (a bout, an answer or a turn start from the floor). */
    private boolean free() { return unoccupied() && animal.onGround(); }

    // ---- the offers ----

    private boolean strayOnLead() { return strayAttached && animal.getLeashHolder() instanceof Player; }

    /** The one thing the body would do about the lead now, or null; read-only. */
    private Mode wanted() {
        long now = animal.level().getGameTime();
        if (!strayAttached && leave != 0 && now < leaveUntil && animal.getLeashHolder() == null) return Mode.LEAVE;
        if (strayOnLead()) {
            var player = (Player) animal.getLeashHolder();
            if (now < retryAt) return null;
            if (!snapped) return Mode.SNAP_ON;
            if (BodyAbility.frail(animal)) return struggled && !spentSaid ? Mode.SPENT : null;
            return armed && now >= nextBout && free() && animal.distanceTo(player) <= BOUT_ABORT_DISTANCE ? Mode.STRAIN : null;
        }
        var owner = ownerHolder();
        if (owner == null) return null;
        if (trailing) return Mode.HURRY;
        if (!petAnswered && owner instanceof Player && free() && animal.distanceTo(owner) <= comfortOf()) return Mode.PET_ON;
        if (turnPending && now >= turnUntil && free() && !animal.life().pursuingFoodOnLead() && !owner.isPassenger() && !owner.isFallFlying()
                && animal.distanceToSqr(owner) < TURN_RANGE_SQR) return Mode.TURN;
        return null;
    }

    private double comfortOf() {
        var personality = animal.life().personality();
        return LeadPace.comfort(BodyAbility.growthPace(animal), personality.attachment(), personality.boldness());
    }

    @Override protected boolean eligible() { return holdsBody() || wanted() != null; }

    @Override protected List<Desire> wants() {
        var held = animal.drive().held();
        if (held != null && held.executor() == this) return List.of(held.desire());
        var next = wanted();
        var who = animal.getLeashHolder();
        // A body the rope is already pulling past its comfort answers it before any ordinary want (the rope is a real tether, not a mood), yet
        // below the other urgent answers (a retreat from danger is not overridden by a hurry).
        boolean taut = next == Mode.HURRY;
        double want = taut ? TAUT_WANT : next == Mode.STRAIN || next == Mode.TURN ? LEAD_WANT : ANSWER_WANT;
        return List.of(Desire.offer("pet", "lead_" + next.name().toLowerCase(java.util.Locale.ROOT), who == null ? holder : who.getUUID(), want,
                who == null ? 0 : animal.distanceTo(who), taut ? Tier.URGENT : Tier.ORDINARY, () -> List.of(next, retryAt, leave), () -> "mode=" + next));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var next = wanted();
        if (next == null) return false;
        mode = next;
        endReason = null;
        finished = false;
        long now = animal.level().getGameTime();
        switch (next) {
            case PET_ON -> { return petOn(now); }
            case HURRY -> { hurried = alarmed = shown = false; reliefWaited = reliefTries = 0; return true; }
            case TURN -> { return beginTurn(now); }
            case SNAP_ON -> { return snapOn(now); }
            case STRAIN -> { return beginBout(now); }
            case SPENT -> { return spent(now); }
            case LEAVE -> { return true; }
        }
        return false;
    }

    @Override public ExecutorGate.Step advance() {
        long now = animal.level().getGameTime();
        boolean done = switch (mode) {
            case PET_ON, SNAP_ON -> true;
            // The plea is said to its end before the worn-out body may doze off over it.
            case SPENT -> !strayOnLead() || !animal.hasWaitingLine() && !ownLineSounding();
            case HURRY -> hurryStep(now);
            case TURN -> turnStep(now);
            case STRAIN -> boutStep(now);
            case LEAVE -> leaveStep(now);
        };
        return done ? ExecutorGate.Step.DONE : ExecutorGate.Step.RUNNING;
    }

    @Override public void end(String reason) {
        if (mode == Mode.STRAIN && boutEnd != 0) endBout(endReason != null ? endReason : reason);
        if (mode != Mode.STRAIN) SurfaceApproach.stopWalking(animal);
        mode = null;
        stand = turnAside = null;
    }

    // ---- an owner's pet: answer, hop to catch up, hurry, alarm, relief, turn ----

    private boolean petOn(long now) {
        petAnswered = true;
        var owner = (Player) animal.getLeashHolder();
        var personality = animal.life().personality();
        double distance = animal.distanceTo(owner), comfort = comfortOf();
        boolean scaredOn = scared(owner);
        boolean warm = !scaredOn && (personality.attachment() >= 55 || personality.friendliness() >= 60);
        if (scaredOn) beat("lead_pet_on", null, "surprise", "lead_pet_on", FaceRules.Tier.SHORT, distance, comfort);
        else if (warm) beat("lead_pet_on", !BodyAbility.cannotSpring(animal) && animal.childhood().canJump()
                ? "joy.lead_pet_on_leap" : "joy.lead_pet_on", "lead_pet_on", distance, comfort);
        else beat("lead_pet_on", "joy.lead_pet_on_bond", "lead_pet_on", distance, comfort);
        return true;
    }

    /** The hop-run to the owner and the beats along it; true when the episode is over. */
    private boolean hurryStep(long now) {
        if (!(animal.getLeashHolder() instanceof Player owner)) return true;
        double distance = animal.distanceTo(owner);
        var personality = animal.life().personality();
        double comfort = comfortOf();
        if (!trailing) {
            // Caught up after a hurry or a pull: the relief waits for its line a little. An episode that ends with the body standing
            // still far out is a blocked body, not a relieved one: it is logged as stuck and gets no relief.
            if (shown && unoccupied()) {
                if (distance <= LeadPace.CAUGHT_UP) {
                    if (++reliefWaited > RELIEF_HARD_CAP) return true;
                    // Wait for this body's own queued or active hurry/alarm line before relieving, instead of cutting it off or losing relief to speakingFace().
                    if (animal.hasWaitingLine() || ownLineSounding()) return false;
                    return relief(owner, distance) || ++reliefTries > RELIEF_PATIENCE;
                }
                if (LeadPace.settled(stillTicks)) GameplayLog.event(animal, "lead", "hop ended reason=stuck distance={} still={}", String.format("%.2f", distance), stillTicks);
            }
            return true;
        }
        boolean scared = scared(owner);
        // A yank that finds it already past the taut point is one beat, the alarm; the hurry is never painted over in the same tick.
        double taut = LeadPace.tautAt(personality.boldness(), comfort, LeadPace.ELASTIC);
        if (!hurried && distance < taut && now - hurryAt >= HURRY_GAP) {
            String face = !hopping ? "teary_pant" : scared ? "afraid" : "surprise";
            if (beat("lead_hurry", null, face, "lead_hurry", FaceRules.Tier.MEDIUM, distance, comfort)) {
                hurried = shown = true;
                hurryAt = now;
            }
        }
        boolean sustainedPull = alarmed && distance >= SUSTAINED_PULL_DISTANCE;
        if ((!alarmed || sustainedPull) && distance >= taut && now - alarmAt >= ALARM_GAP && (!hurried || now - hurryAt >= HURRY_HOLD)
                && (!ownLineSounding() || now - ownLineAt >= HURRY_HOLD)) {
            String face = !hopping ? "teary_pant" : scared ? "horrified" : "afraid";
            if (beat("lead_alarm", null, face, "lead_alarm", FaceRules.Tier.MEDIUM, distance, comfort)) {
                alarmed = shown = hurried = true;
                alarmAt = now;
            }
        }
        var point = SurfaceApproach.floor(animal, owner.position());
        SurfaceApproach.walkResult(animal, point == null ? owner.position() : point, null, LeadPace.request(hopping));
        return false;
    }

    /** It is close again after hurrying or being pulled: a breath of relief, warmer in a clingy or frightened one. */
    private boolean relief(Player owner, double distance) {
        var personality = animal.life().personality();
        if (scared(owner) || personality.attachment() >= 50)
            return beat("lead_relief", null, "teary_smile", "lead_relief", FaceRules.Tier.MEDIUM, distance, 0);
        return beat("lead_relief", "joy.lead_relief", "lead_relief", distance, 0);
    }

    private boolean scared(Player holder) {
        var personality = animal.life().personality();
        if (personality.temperament().is(Gate.TIMID)) return true;
        if (animal.pet().ownedBy(holder.getUUID()))
            return io.github.longshou.mcyukkuri.social.SocialDisposition.ownerDread(animal, holder.getUUID()) >= io.github.longshou.mcyukkuri.social.OwnerFear.SHRINK_DREAD;
        return personality.fear(holder.getUUID()) >= 50;
    }

    /** The owner's way turned beside its pet: the pet waits for it or wanders a few steps along its old line, by its will. */
    private boolean beginTurn(long now) {
        var owner = ownerHolder();
        turnPending = false;
        if (owner == null) return false;
        double will = animal.skills().will();
        waits = animal.getRandom().nextDouble() < will;
        animal.pet().care().walk().mannersAre(waits);
        turnUntil = now + ClipMarkers.of("look_around").length();
        turnAside = waits ? null : aside(owner);
        Performances.play(animal, "sad.lead_turn", Facts.of(waits ? "wait_turn" : "harness_tug").band(waits ? "waiting" : "tugged"));
        GameplayLog.event(animal, "lesson", "lead turn owner={} waits={} aside={} will={}", owner.getUUID(), waits, turnAside != null, will);
        return true;
    }

    private boolean turnStep(long now) {
        var owner = ownerHolder();
        if (owner == null || now >= turnUntil || animal.distanceToSqr(owner) >= TURN_RANGE_SQR || !free()) return true;
        if (waits || turnAside == null) { animal.getNavigation().stop(); return false; }
        var result = SurfaceApproach.walkResult(animal, turnAside, null, LeadPace.WALK_REQUEST);
        if (result == SurfaceApproach.Result.ARRIVED) GameplayLog.event(animal, "lesson", "lead wandered at={} owner={}", GameplayLog.at(animal.position()), owner.getUUID());
        return result != SurfaceApproach.Result.MOVING && result != SurfaceApproach.Result.WAITING;
    }

    private Vec3 aside(LivingEntity owner) {
        // Keep going along the old line for two body widths, only on a safe stand inside the short lead.
        var spot = SurfaceApproach.floor(animal, animal.position().add(turnHeading.scale(2 * animal.getBbWidth())));
        return spot != null && owner.distanceToSqr(spot) < TURN_RANGE_SQR ? spot : null;
    }

    // ---- an unowned individual: answer the snap-on, strain in bouts until the energy runs out, leave ----

    private boolean snapOn(long now) {
        var holder = (Player) animal.getLeashHolder();
        var personality = animal.life().personality();
        var traits = personality.temperament();
        int fear = personality.fear(holder.getUUID());
        boolean scared = traits.is(Gate.TIMID) || fear >= 50;
        boolean friendly = personality.friendliness() >= 60;
        boolean bold = !friendly && traits.is(Gate.BOLDISH);
        String line = "lead_stranger_on";
        var facts = Facts.of(line).band(scared ? "scared" : bold ? "bold" : "plain");
        animal.ownerAction();
        // A refused answer (a held reaction) is asked again a few ticks on.
        if (!Performances.play(animal, "anger.stranger_lead_on", facts.whenSpoken(ends("stranger_leashed")))) { retryAt = now + RETRY; return false; }
        String face = Performances.face("anger.stranger_lead_on", facts);
        animal.beat("stranger_leashed", line);
        GameplayLog.event(animal, "lead", "beat=stranger_leashed face={} line={} fear={} timid={} bold={} friendly={} holder={}",
                face, line, fear, traits.is(Gate.TIMID), traits.is(Gate.BOLDISH), friendly, holder.getUUID());
        snapped = armed = true;
        nextBout = now + FIRST_BOUT_DELAY;
        return true;
    }

    private boolean spent(long now) {
        var holder = (Player) animal.getLeashHolder();
        if (!beat("lead_spent", YukkuriAction.DROOP, "teary_pant", "lead_spent", FaceRules.Tier.MEDIUM, animal.distanceTo(holder), 0)) {
            retryAt = now + RETRY;
            return false;
        }
        spentSaid = true;
        return true;
    }

    private boolean beginBout(long now) {
        var holder = (Player) animal.getLeashHolder();
        double distance = animal.distanceTo(holder);
        var personality = animal.life().personality();
        var traits = personality.temperament();
        boolean scared = scared(holder);
        boolean bold = !scared && personality.friendliness() < 60 && traits.is(Gate.BOLDISH);
        double reserve = LeadPace.reserve(animal.life().energy(), BodyAbility.TIRED_ENERGY);
        boolean winded = struggled && reserve <= .45;
        String face = winded ? (bold ? "angry" : "teary_pant")
                : scared ? "horrified" : bold ? "angry_stare" : "teary";
        String line = winded ? "lead_struggle_tired" : "lead_struggle";
        // Line style follows the same state that picked the face: a bold fresh puller is proud, a winded bold one plain,
        // every scared or timid one timid.
        String style = winded ? (bold ? "plain" : "timid") : scared ? "timid" : bold ? "proud" : "timid";
        double resist = LeadPace.resist(personality.friendliness());
        int ticks = LeadPace.boutTicks(reserve);
        animal.ownerAction();
        // The first bout starts inside the snap-on answer: its cry comes when those words are over.
        if (!animal.showWithDeferredLine(YukkuriAction.STRUGGLE, ticks, face, line, FaceRules.Tier.MEDIUM, 2, style, ownLineSounding() ? animal.speechEnd() : 0,
                result -> ends("lead_struggle").accept(result.spoken()))) { retryAt = now + RETRY; return false; }
        animal.beat("lead_struggle", line);
        double elastic = LeadPace.ELASTIC;
        // Always a visible pull outward from where it stands, still short of the elastic start.
        double reach = Math.min(Math.max(LeadPace.boutReach(reserve, elastic), distance + .6), elastic - .3);
        var away = animal.position().subtract(holder.position()).multiply(1, 0, 1);
        if (away.lengthSqr() < .01) away = Vec3.directionFromRotation(0, animal.getYRot()).multiply(1, 0, 1);
        stand = SurfaceApproach.floor(animal, holder.position().add(away.normalize().scale(reach)));
        boutEnd = now + ticks;
        boutFrom = boutNow = distance;
        struggled = true;
        GameplayLog.event(animal, "lead", "beat=lead_struggle face={} line={} distance={} reach={} ticks={} energy={} resist={} walk_out={}",
                face, line, String.format("%.2f", distance), String.format("%.2f", reach), ticks, animal.life().energy(),
                String.format("%.2f", resist), stand != null);
        return true;
    }

    /** The bout takes the place of vanilla's close-range follow: the body walks to its stand away from the holder (turning round first,
     *  as every walk does), then stands and digs in. True when it is over. */
    private boolean boutStep(long now) {
        if (!(animal.getLeashHolder() instanceof Player holder)) { endReason = "released"; return true; }
        double distance = animal.distanceTo(holder);
        boutNow = distance;
        if (BodyAbility.frail(animal)) { endReason = "exhausted"; return true; }
        if (!free() || distance > BOUT_ABORT_DISTANCE) { endReason = !free() ? "interrupted" : "taut"; return true; }
        if (now >= boutEnd) { endReason = "done"; return true; }
        if (stand != null) {
            var result = SurfaceApproach.walkResult(animal, stand, null, LeadPace.WALK_REQUEST);
            if (result != SurfaceApproach.Result.MOVING && result != SurfaceApproach.Result.WAITING) stand = null;
        }
        if (stand == null) SurfaceApproach.stopWalking(animal);
        return false;
    }

    private void endBout(String why) {
        SurfaceApproach.stopWalking(animal);
        long now = animal.level().getGameTime();
        var personality = animal.life().personality();
        // The effort is paid when it ends, so a bout that began with strength is never cut off by its own cost.
        animal.life().spendEnergy(LeadPace.boutCost(LeadPace.resist(personality.friendliness())));
        double reserve = LeadPace.reserve(animal.life().energy(), BodyAbility.TIRED_ENERGY);
        int gap = LeadPace.boutGap(reserve, LeadPace.resist(personality.friendliness()));
        boutEnd = 0;
        stand = null;
        nextBout = now + gap;
        GameplayLog.event(animal, "lead", "struggle ended reason={} energy={} next_in={} pulled={}", why, animal.life().energy(), gap,
                String.format("%.2f", boutNow - boutFrom));
    }

    /** The last beat in progress: its answer, then a few blocks of fleeing or walking off, or just lingering. True when it is over. */
    private boolean leaveStep(long now) {
        if (!strayAttached && animal.getLeashHolder() == null) {
            if (!leaveAnswered) {
                if (leaveAnswer()) leaveAnswered = true;
                else return now >= leaveUntil && finishLeave(false);
                return false;
            }
            if (leave == 3) return finishLeave(false); // it lingers where it is
            boolean walking = leaveTarget != null && animal.onGround() && !animal.isPassenger() && now < leaveUntil
                    && SurfaceApproach.walkResult(animal, leaveTarget, null, 1) != SurfaceApproach.Result.ARRIVED;
            return !walking && finishLeave(leave == 1);
        }
        return finishLeave(false); // a new lead ends an unfinished leave
    }

    private boolean finishLeave(boolean look) {
        SurfaceApproach.stopWalking(animal);
        leave = 0;
        strayHolder = null;
        finished = true;
        if (look) lookBack();
        return true;
    }

    private boolean leaveAnswer() {
        String line = "lead_stranger_off";
        var facts = Facts.of(line).band(leave == 1 ? "fled" : leave == 2 ? "flick" : "linger");
        clearOwnLine();
        animal.ownerAction();
        if (!Performances.play(animal, "anger.stranger_lead_off", facts.whenSpoken(ends("stranger_released")))) return false;
        String face = Performances.face("anger.stranger_lead_off", facts);
        animal.beat("stranger_released", line);
        GameplayLog.event(animal, "lead", "beat=stranger_released face={} line={} leave={}", face, line, leave);
        return true;
    }

    /** The frightened one stops a few blocks away and looks back at where the holder last stood. */
    private void lookBack() {
        if (strayPoint != null)
            animal.getLookControl().setLookAt(strayPoint.x, strayPoint.y + animal.getEyeHeight(), strayPoint.z, 30, 30);
        var facts = Facts.of("lead_stranger_look");
        if (!Performances.play(animal, "sad.stranger_look", facts)) return;
        String face = Performances.face("sad.stranger_look", facts);
        animal.beat("stranger_release_look", "lead_stranger_look");
        GameplayLog.event(animal, "lead", "beat=stranger_release_look face={} line={}", face, "lead_stranger_look");
    }

    /** A supported stand about {@link #LEAVE_DISTANCE} blocks from where the holder last stood, the way away first. */
    private Vec3 awayStand() {
        if (strayPoint == null) return null;
        var away = animal.position().subtract(strayPoint).multiply(1, 0, 1);
        if (away.lengthSqr() < .01) away = new Vec3(1, 0, 0);
        for (double angle : new double[]{0, Math.PI / 4, -Math.PI / 4, Math.PI / 2, -Math.PI / 2,
                3 * Math.PI / 4, -3 * Math.PI / 4, Math.PI}) {
            var direction = new Vec3(away.x * Math.cos(angle) - away.z * Math.sin(angle), 0,
                    away.x * Math.sin(angle) + away.z * Math.cos(angle)).normalize();
            var spot = SurfaceApproach.floor(animal, animal.position().add(direction.scale(LEAVE_DISTANCE)));
            if (spot != null) return spot;
        }
        return null;
    }

    // ---- the beats ----

    /**
     * A leash beat may cut only the body's own previous leash line (hurry, then alarm, then relief; the struggle, then the spent cry,
     * then the release answer), never another line, and every leash event ranks 2, so no hurt or distress line is ever refused or cut by it.
     * Each answers what the holder's hand does to this body ({@link YukkuriEntity#ownerAction}): others on a lead beside it never talk it down.
     */
    private void clearOwnLine() {
        if (ownLine == animal.speechSequence() && !animal.quiet()) animal.interruptSpeech();
    }
    private boolean ownLineSounding() {
        return ownLine == animal.speechSequence() && animal.level().getGameTime() < animal.speechEnd();
    }
    /** How the line of a beat ended; one that was said is the leash line a later beat may cut. */
    private Consumer<Boolean> ends(String beat) {
        return spoken -> {
            if (spoken) {
                ownLine = animal.speechSequence();
                ownLineAt = animal.level().getGameTime();
            }
            GameplayLog.event(animal, "lead", "beat_line={} spoken={}", beat, spoken);
        };
    }

    /** A lead beat whose face the row paints; the closed set of leash beats resolves here, so every id stays literal. A beat that would replace the
     *  body's own pending line is not begun. */
    private boolean beat(String name, String performance, String line, double distance, double comfort) {
        if (animal.hasWaitingLine()) return false;
        clearOwnLine();
        animal.ownerAction();
        var facts = Facts.of(line).whenSpoken(ends(name));
        boolean ok = switch (performance) {
            case "joy.lead_pet_on_leap" -> Performances.play(animal, "joy.lead_pet_on_leap", facts);
            case "joy.lead_pet_on" -> Performances.play(animal, "joy.lead_pet_on", facts);
            case "joy.lead_pet_on_bond" -> Performances.play(animal, "joy.lead_pet_on_bond", facts);
            case "joy.lead_relief" -> Performances.play(animal, "joy.lead_relief", facts);
            default -> throw new IllegalArgumentException(performance);
        };
        if (!ok) return false;
        String face = Performances.face(performance, facts);
        animal.beat(name, line);
        GameplayLog.event(animal, "lead", "beat={} face={} line={} distance={} comfort={} energy={} hop={}", name, face, line,
                String.format("%.2f", distance), String.format("%.2f", comfort), animal.life().energy(), hopping);
        return true;
    }

    private boolean beat(String name, YukkuriAction clip, String face, String line, FaceRules.Tier tier, double distance, double comfort) {
        // A leash beat is a call the owner should hear: its line waits for the first gap of the body's own speech clock, a later beat waits for
        // that line rather than replacing it unsaid, and when the gap would come after the hold the face is shown alone (the owner still sees it).
        if (animal.hasWaitingLine()) return false;
        clearOwnLine();
        animal.ownerAction();
        if (!animal.showWithDeferredLine(clip, clip == null ? 0 : clip.durationTicks(), face, line, tier, 2, null,
                result -> ends(name).accept(result.spoken()))) return false;
        animal.beat(name, line);
        GameplayLog.event(animal, "lead", "beat={} face={} line={} distance={} comfort={} energy={} hop={}", name, face, line,
                String.format("%.2f", distance), String.format("%.2f", comfort), animal.life().energy(), hopping);
        return true;
    }
}
